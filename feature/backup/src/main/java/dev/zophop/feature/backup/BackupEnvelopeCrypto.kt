package dev.zophop.feature.backup

import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.decryptStreamWithKey
import dev.zophop.data.encryptStreamWithKey
import dev.zophop.data.encryptZMedia2StreamWithKey
import kotlinx.serialization.Serializable
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class BackupKeySlot(
    val slotId: String,
    val slotType: String, // "recovery" or "hybrid_x25519_mlkem1024"
    val credentialIdBase64: String = "",
    val saltBase64: String = "",
    val ivBase64: String,
    val wrappedBrkBase64: String,
    val iterations: Int = 0,
    val kdf: String = "pbkdf2",
    val x25519EphemeralPubBase64: String = "",
    val mlKemCiphertextBase64: String = "",
)

@Serializable
data class BackupKeyEnvelope(
    val version: Int = BackupCompatibility.CURRENT_ENVELOPE_VERSION,
    val slots: List<BackupKeySlot> = emptyList(),
)

/**
 * Envelope encryption and key derivation for ZopHop v2 local and cloud backups.
 *
 * Hierarchy:
 * - Backup Root Key (BRK, 32 random bytes)
 * - Key slots wrap BRK using a Recovery Key/Passphrase (PBKDF2 600k).
 * - Subkeys derived from BRK via HKDF-SHA256:
 *   - "zophop-backup-config-v1"
 *   - "zophop-backup-chat-v1"
 *   - "zophop-backup-media-index-v1" (for blind HMAC-SHA256 object keys)
 *   - "zophop-backup-media-wrap-v1" (for wrapping per-file DEKs)
 */
object BackupEnvelopeCrypto {
    const val SLOT_TYPE_RECOVERY = "recovery"
    const val SLOT_TYPE_HYBRID_PQC = "hybrid_x25519_mlkem1024"
    const val INFO_CONFIG = "zophop-backup-config-v1"
    const val INFO_CHAT = "zophop-backup-chat-v1"
    const val INFO_MEDIA_INDEX = "zophop-backup-media-index-v1"
    const val INFO_MEDIA_WRAP = "zophop-backup-media-wrap-v1"

    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val HMAC_SHA256 = "HmacSHA256"
    private const val KDF_PBKDF2 = "PBKDF2WithHmacSHA256"
    private const val KEY_BYTES = 32
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val SALT_BYTES = 16
    private const val PBKDF2_ITERATIONS = 600_000

    private val secureRandom = SecureRandom()

    fun generateBackupRootKey(): ByteArray =
        ByteArray(KEY_BYTES).also { secureRandom.nextBytes(it) }

    fun generateRecoveryKeyString(): String {
        // 32 random bytes (256-bit entropy) maintains ~128-bit post-quantum resistance under Grover's algorithm.
        val raw = ByteArray(KEY_BYTES).also { secureRandom.nextBytes(it) }
        val hex = raw.joinToString("") { "%02X".format(Locale.ROOT, it) }
        return hex.chunked(4).joinToString("-")
    }

    /**
     * RFC 5869 HKDF-SHA256 (extract + expand to 32 bytes).
     */
    fun deriveSubkey(
        ikm: ByteArray,
        info: String,
        salt: ByteArray = ByteArray(32),
    ): ByteArray {
        val prk = hmacSha256(salt, ikm)
        return try {
            val mac = Mac.getInstance(HMAC_SHA256)
            mac.init(SecretKeySpec(prk, HMAC_SHA256))
            mac.update(info.toByteArray(Charsets.UTF_8))
            mac.update(0x01.toByte())
            mac.doFinal().copyOf(KEY_BYTES)
        } finally {
            prk.fill(0)
        }
    }

    /**
     * Computes a per-user blind object key from a plaintext file SHA-256 hex digest.
     * Never exposes the raw plaintext SHA-256 to S3 or the relay server.
     */
    fun computeBlindMediaKey(
        mediaIndexKey: ByteArray,
        plaintextSha256Hex: String,
    ): String {
        val normalized = plaintextSha256Hex.trim().lowercase(Locale.ROOT)
        require(normalized.isNotBlank()) { "plaintextSha256Hex must not be blank" }
        val digest = hmacSha256(mediaIndexKey, normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    fun wrapKeySlotWithPassphrase(
        brk: ByteArray,
        passphrase: CharSequence,
        slotId: String = "recovery",
    ): BackupKeySlot {
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val kek = derivePbkdf2Key(passphrase.toString().toCharArray(), salt, PBKDF2_ITERATIONS)
        return try {
            val aad = slotAad(slotId, SLOT_TYPE_RECOVERY)
            val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
            val wrapped = aesGcmEncrypt(brk, kek, iv, aad)
            BackupKeySlot(
                slotId = slotId,
                slotType = SLOT_TYPE_RECOVERY,
                saltBase64 = Base64.getEncoder().encodeToString(salt),
                ivBase64 = Base64.getEncoder().encodeToString(iv),
                wrappedBrkBase64 = Base64.getEncoder().encodeToString(wrapped),
                iterations = PBKDF2_ITERATIONS,
            )
        } finally {
            kek.fill(0)
        }
    }

    fun unwrapKeySlotWithPassphrase(
        slot: BackupKeySlot,
        passphrase: CharSequence,
    ): ByteArray {
        require(slot.slotType == SLOT_TYPE_RECOVERY) { "Expected recovery slot" }
        val salt = Base64.getDecoder().decode(slot.saltBase64)
        val iv = Base64.getDecoder().decode(slot.ivBase64)
        val wrapped = Base64.getDecoder().decode(slot.wrappedBrkBase64)
        val iterations = if (slot.iterations > 0) slot.iterations else PBKDF2_ITERATIONS
        require(iterations in 100_000..5_000_000) { "Invalid PBKDF2 iteration count: $iterations" }
        val kek = derivePbkdf2Key(passphrase.toString().toCharArray(), salt, iterations)
        return try {
            aesGcmDecrypt(wrapped, kek, iv, slotAad(slot.slotId, slot.slotType))
        } catch (e: GeneralSecurityException) {
            throw SecurityException("Incorrect recovery key or passphrase", e)
        } finally {
            kek.fill(0)
        }
    }

    /**
     * Wraps the Backup Root Key (BRK) using hybrid **X25519 + ML-KEM-1024** encapsulation.
     * Protects cloud/portable backups against post-quantum "Harvest Now, Decrypt Later" attacks.
     */
    fun wrapKeySlotWithHybridPqc(
        brk: ByteArray,
        recipientX25519Public: ByteArray,
        recipientMlKemPublic: ByteArray,
        slotId: String = "pqc-hybrid",
    ): BackupKeySlot {
        val encap = PostQuantumHybridCrypto.encapsulate(recipientX25519Public, recipientMlKemPublic)
        return try {
            val aad = slotAad(slotId, SLOT_TYPE_HYBRID_PQC)
            val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
            val wrapped = aesGcmEncrypt(brk, encap.sharedKey, iv, aad)
            BackupKeySlot(
                slotId = slotId,
                slotType = SLOT_TYPE_HYBRID_PQC,
                ivBase64 = Base64.getEncoder().encodeToString(iv),
                wrappedBrkBase64 = Base64.getEncoder().encodeToString(wrapped),
                kdf = "hkdf-sha256",
                x25519EphemeralPubBase64 = Base64.getEncoder().encodeToString(encap.x25519EphemeralPublic),
                mlKemCiphertextBase64 = Base64.getEncoder().encodeToString(encap.mlKemCiphertext),
            )
        } finally {
            encap.sharedKey.fill(0)
        }
    }

    fun unwrapKeySlotWithHybridPqc(
        slot: BackupKeySlot,
        recipientX25519Private: ByteArray,
        recipientMlKemPrivate: ByteArray,
    ): ByteArray {
        require(slot.slotType == SLOT_TYPE_HYBRID_PQC) { "Expected hybrid PQC slot" }
        val x25519Eph = Base64.getDecoder().decode(slot.x25519EphemeralPubBase64)
        val kemCt = Base64.getDecoder().decode(slot.mlKemCiphertextBase64)
        val iv = Base64.getDecoder().decode(slot.ivBase64)
        val wrapped = Base64.getDecoder().decode(slot.wrappedBrkBase64)
        val kek =
            PostQuantumHybridCrypto.decapsulate(
                recipientX25519Private = recipientX25519Private,
                recipientMlKemPrivate = recipientMlKemPrivate,
                x25519EphemeralPublic = x25519Eph,
                mlKemCiphertext = kemCt,
            )
        return try {
            aesGcmDecrypt(wrapped, kek, iv, slotAad(slot.slotId, slot.slotType))
        } catch (e: GeneralSecurityException) {
            throw SecurityException("Hybrid PQC backup key unwrap failed", e)
        } finally {
            kek.fill(0)
        }
    }

    fun encryptBytesWithKey(
        plain: ByteArray,
        key: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray {
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val ct = aesGcmEncrypt(plain, key, iv, aad)
        return ByteArray(IV_BYTES + ct.size).also { out ->
            System.arraycopy(iv, 0, out, 0, IV_BYTES)
            System.arraycopy(ct, 0, out, IV_BYTES, ct.size)
        }
    }

    fun decryptBytesWithKey(
        cipherBlob: ByteArray,
        key: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray {
        require(cipherBlob.size > IV_BYTES) { "Ciphertext blob too short" }
        val iv = cipherBlob.copyOfRange(0, IV_BYTES)
        val ct = cipherBlob.copyOfRange(IV_BYTES, cipherBlob.size)
        return try {
            aesGcmDecrypt(ct, key, iv, aad)
        } catch (e: GeneralSecurityException) {
            throw SecurityException("Decryption failed: invalid key or corrupted data", e)
        }
    }

    fun encryptStreamWithKey(
        input: InputStream,
        output: OutputStream,
        key: ByteArray,
    ): Boolean = DatabaseEncryption.encryptStreamWithKey(input, output, key)

    fun encryptZMedia2StreamWithKey(
        input: InputStream,
        output: OutputStream,
        key: ByteArray,
        totalPlainBytes: Long,
        blockPlainSize: Int = DatabaseEncryption.ZMEDIA2_DEFAULT_BLOCK_SIZE,
        onProgress: ((processedPlainBytes: Long, totalPlainBytes: Long) -> Unit)? = null,
    ): Boolean =
        DatabaseEncryption.encryptZMedia2StreamWithKey(
            inputStream = input,
            outputStream = output,
            rawKey = key,
            totalPlainBytes = totalPlainBytes,
            blockPlainSize = blockPlainSize,
            onProgress = onProgress,
        )

    fun decryptStreamWithKey(
        input: InputStream,
        output: OutputStream,
        key: ByteArray,
    ): Boolean = DatabaseEncryption.decryptStreamWithKey(input, output, key) != null

    private fun slotAad(
        slotId: String,
        slotType: String,
    ): ByteArray = "$slotId:$slotType".toByteArray(Charsets.UTF_8)

    private fun hmacSha256(
        key: ByteArray,
        data: ByteArray,
    ): ByteArray {
        val mac = Mac.getInstance(HMAC_SHA256)
        mac.init(SecretKeySpec(key, HMAC_SHA256))
        return mac.doFinal(data)
    }

    private fun derivePbkdf2Key(
        password: CharArray,
        salt: ByteArray,
        iterations: Int,
    ): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance(KDF_PBKDF2).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            password.fill('\u0000')
        }
    }

    private fun aesGcmEncrypt(
        plain: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(plain)
    }

    private fun aesGcmDecrypt(
        cipherText: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(cipherText)
    }
}
