package dev.zophop.feature.backup

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Utility for encrypting and decrypting sensitive strings using a user-specified PIN or password.
 *
 * - `enc:pw:v3:` (default): **Argon2id** (64 MiB memory, 3 iterations, parallelism 1) + AES-256-GCM
 * - `enc:pw:v2:` (read support): PBKDF2-HMAC-SHA256 (600,000 iterations) + AES-256-GCM
 * - `enc:pw:v1:` (legacy read support): PBKDF2-HMAC-SHA256 (50,000 iterations) + AES-256-GCM
 */
object PasswordBasedEncryption {
    const val LEGACY_PREFIX_V1 = "enc:pw:v1:"
    const val LEGACY_PREFIX_V2 = "enc:pw:v2:"
    const val PREFIX = "enc:pw:v3:"

    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val GCM_TAG_LENGTH = 128
    private const val GCM_IV_LENGTH = 12
    private const val SALT_LENGTH = 16
    private const val KEY_LENGTH_BITS = 256
    private const val KEY_LENGTH_BYTES = 32
    private const val ITERATIONS_V1 = 50_000
    private const val ITERATIONS_V2 = 600_000

    private const val ARGON2_MEMORY_KB = 65_536 // 64 MiB
    private const val ARGON2_ITERATIONS = 3
    private const val ARGON2_PARALLELISM = 1

    private val secureRandom = SecureRandom()

    private fun deriveKeyPbkdf2(
        password: CharArray,
        salt: ByteArray,
        iterations: Int,
    ): SecretKey {
        val spec = PBEKeySpec(password, salt, iterations, KEY_LENGTH_BITS)
        var keyBytes: ByteArray? = null
        return try {
            val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
            val generated = factory.generateSecret(spec).encoded
            keyBytes = generated
            SecretKeySpec(generated, "AES")
        } finally {
            spec.clearPassword()
            password.fill('\u0000')
            keyBytes?.fill(0)
        }
    }

    private fun deriveKeyArgon2id(
        password: CharArray,
        salt: ByteArray,
    ): SecretKey {
        val byteBuffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(password))
        val passwordBytes = ByteArray(byteBuffer.remaining()).also { byteBuffer.get(it) }
        val derived = ByteArray(KEY_LENGTH_BYTES)
        return try {
            val params =
                Argon2Parameters
                    .Builder(Argon2Parameters.ARGON2_id)
                    .withSalt(salt)
                    .withMemoryAsKB(ARGON2_MEMORY_KB)
                    .withIterations(ARGON2_ITERATIONS)
                    .withParallelism(ARGON2_PARALLELISM)
                    .build()
            val generator = Argon2BytesGenerator()
            generator.init(params)
            generator.generateBytes(passwordBytes, derived, 0, derived.size)
            SecretKeySpec(derived, "AES")
        } finally {
            password.fill('\u0000')
            passwordBytes.fill(0)
            derived.fill(0)
        }
    }

    /**
     * Encrypts [plainText] using **Argon2id** + AES-256-GCM (`enc:pw:v3:`).
     */
    fun encrypt(
        plainText: String,
        password: CharSequence,
    ): String {
        if (plainText.isBlank()) return plainText
        val salt = ByteArray(SALT_LENGTH).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(GCM_IV_LENGTH).also { secureRandom.nextBytes(it) }
        val key = deriveKeyArgon2id(password.toString().toCharArray(), salt)

        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH, iv))
        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

        val saltB64 = Base64.getEncoder().encodeToString(salt)
        val ivB64 = Base64.getEncoder().encodeToString(iv)
        val ctB64 = Base64.getEncoder().encodeToString(cipherText)
        return "$PREFIX$saltB64:$ivB64:$ctB64"
    }

    /**
     * Decrypts an encrypted string produced by v3 (Argon2id), v2 (PBKDF2 600k), or legacy v1 (PBKDF2 50k).
     */
    fun decrypt(
        encryptedString: String,
        password: CharSequence,
    ): String {
        val prefix =
            when {
                encryptedString.startsWith(PREFIX) -> PREFIX
                encryptedString.startsWith(LEGACY_PREFIX_V2) -> LEGACY_PREFIX_V2
                encryptedString.startsWith(LEGACY_PREFIX_V1) -> LEGACY_PREFIX_V1
                else -> return encryptedString
            }
        val parts = encryptedString.removePrefix(prefix).split(":")
        require(parts.size == 3) { "Invalid encrypted payload format: expected salt:iv:ciphertext" }

        val (salt, iv, cipherText) =
            try {
                Triple(
                    Base64.getDecoder().decode(parts[0]),
                    Base64.getDecoder().decode(parts[1]),
                    Base64.getDecoder().decode(parts[2]),
                )
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("Malformed base64 in encrypted payload", e)
            }

        return try {
            val key =
                when (prefix) {
                    PREFIX -> deriveKeyArgon2id(password.toString().toCharArray(), salt)
                    LEGACY_PREFIX_V2 -> deriveKeyPbkdf2(password.toString().toCharArray(), salt, ITERATIONS_V2)
                    else -> deriveKeyPbkdf2(password.toString().toCharArray(), salt, ITERATIONS_V1)
                }
            val cipher = Cipher.getInstance(ALGORITHM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH, iv))
            val plainBytes = cipher.doFinal(cipherText)
            String(plainBytes, Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            throw SecurityException("Incorrect PIN or password, or corrupted ciphertext", e)
        }
    }

    fun isEncryptedWithPassword(value: String): Boolean =
        value.startsWith(PREFIX) || value.startsWith(LEGACY_PREFIX_V2) || value.startsWith(LEGACY_PREFIX_V1)

    fun needsUpgradeToV3(value: String): Boolean =
        value.startsWith(LEGACY_PREFIX_V1) || value.startsWith(LEGACY_PREFIX_V2)

    fun containsEncryptedPasswordPayload(value: String): Boolean =
        value.contains(PREFIX) || value.contains(LEGACY_PREFIX_V2) || value.contains(LEGACY_PREFIX_V1)
}
