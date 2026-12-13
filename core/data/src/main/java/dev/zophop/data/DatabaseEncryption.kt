package dev.zophop.data

import dev.zophop.domain.model.AppJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Security
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object DatabaseEncryption {
    private const val PREFIX = "enc:v1:"
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH = 128
    private const val GCM_IV_LENGTH = 12
    private const val KEY_ALIAS = "zophop_db_encryption_key"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"

    @Volatile
    private var cachedKeyStoreKey: SecretKey? = null

    @Volatile
    private var cachedTestKey: SecretKey? = null

    internal fun isTestRuntime(): Boolean {
        if (runCatching { Class.forName("org.robolectric.Robolectric") }.isSuccess) return true
        if (runCatching { Class.forName("org.junit.Test") }.isSuccess) return true
        val fingerprint =
            runCatching {
                val buildClass = Class.forName("android.os.Build")
                buildClass.getField("FINGERPRINT").get(null) as? String
            }.getOrNull()
        return fingerprint?.equals("robolectric", ignoreCase = true) == true
    }

    @Synchronized
    internal fun getOrInitSecretKey(
        hasKeyStore: Boolean = Security.getProvider(ANDROID_KEYSTORE) != null,
        isTestEnv: Boolean = isTestRuntime(),
    ): SecretKey =
        when {
            hasKeyStore -> cachedKeyStoreKey ?: getOrGenerateKeyStoreKey().also { cachedKeyStoreKey = it }
            isTestEnv -> cachedTestKey ?: generateJvmTestKey().also { cachedTestKey = it }
            else -> error("AndroidKeyStore provider is unavailable; refusing static key fallback")
        }

    private fun getOrGenerateKeyStoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
        keyStore.load(null)
        if (keyStore.containsAlias(KEY_ALIAS)) {
            val entry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (entry != null) {
                return entry.secretKey
            }
        }
        val keyGenerator = KeyGenerator.getInstance("AES", ANDROID_KEYSTORE)
        val builderClass = Class.forName("android.security.keystore.KeyGenParameterSpec\$Builder")
        val keyPropertiesClass = Class.forName("android.security.keystore.KeyProperties")

        val purposeField = keyPropertiesClass.getField("PURPOSE_ENCRYPT").getInt(null) or
            keyPropertiesClass.getField("PURPOSE_DECRYPT").getInt(null)
        val blockModeGcm = keyPropertiesClass.getField("BLOCK_MODE_GCM").get(null) as String
        val paddingNone = keyPropertiesClass.getField("ENCRYPTION_PADDING_NONE").get(null) as String

        val constructor = builderClass.getConstructor(String::class.java, Int::class.javaPrimitiveType)
        val builder = constructor.newInstance(KEY_ALIAS, purposeField)

        builderClass.getMethod("setBlockModes", Array<String>::class.java)
            .invoke(builder, arrayOf(blockModeGcm))
        builderClass.getMethod("setEncryptionPaddings", Array<String>::class.java)
            .invoke(builder, arrayOf(paddingNone))
        builderClass.getMethod("setKeySize", Int::class.javaPrimitiveType)
            .invoke(builder, 256)

        val spec = builderClass.getMethod("build").invoke(builder)
        keyGenerator.javaClass.getMethod("init", java.security.spec.AlgorithmParameterSpec::class.java)
            .invoke(keyGenerator, spec)

        return keyGenerator.generateKey()
    }

    private fun generateJvmTestKey(): SecretKey {
        val seed = "zophop_secure_app_database_encryption_master_seed_2026".toByteArray(Charsets.UTF_8)
        val sha256 = MessageDigest.getInstance("SHA-256")
        val keyBytes = sha256.digest(seed)
        return SecretKeySpec(keyBytes, "AES")
    }

    private val SENSITIVE_KEY_EXACT =
        setOf(
            "token",
            "apptoken",
            "app_token",
            "bottoken",
            "bot_token",
            "accesstoken",
            "access_token",
            "refreshtoken",
            "refresh_token",
            "password",
            "passwd",
            "pwd",
            "passphrase",
            "secret",
            "clientsecret",
            "client_secret",
            "apikey",
            "api_key",
            "x-api-key",
            "x_api_key",
            "headers",
            "headersjson",
            "headers_json",
            "authheader",
            "auth_header",
            "authorization",
            "cookie",
            "privatekey",
            "private_key",
            "privatekeypem",
            "private_key_pem",
            "pairingsecret",
            "pairing_secret",
            "sharedsecret",
            "shared_secret",
            "signingkey",
            "signing_key",
            "webhookurl",
            "webhook_url",
            "credential",
            "credentials",
            "certpem",
            "cert_pem",
            "previouscertpem",
            "previous_cert_pem",
            "pinsha256",
            "previouspinsha256",
            "primaryendpoint",
            "fallbackendpoint",
        )

    fun isSensitiveKey(key: String): Boolean {
        val lower = key.trim().lowercase()
        return lower in SENSITIVE_KEY_EXACT ||
            lower.endsWith("token") ||
            lower.endsWith("secret") ||
            lower.endsWith("password") ||
            lower.endsWith("passphrase") ||
            lower.endsWith("apikey") ||
            lower.endsWith("api_key") ||
            lower.endsWith("privatekey") ||
            lower.endsWith("private_key") ||
            lower.endsWith("privatekeypem") ||
            lower.endsWith("signingkey") ||
            lower.endsWith("signing_key")
    }

    private const val MEDIA_MAGIC_LENGTH = 8
    private val MEDIA_MAGIC = byteArrayOf(0x5A, 0x4D, 0x45, 0x44, 0x49, 0x41, 0x31, 0x00) // "ZMEDIA1\0"
    private val ZMEDIA2_MAGIC = byteArrayOf(0x5A, 0x4D, 0x45, 0x44, 0x49, 0x41, 0x32, 0x00) // "ZMEDIA2\0"
    private val ZMEDIA2_AAD_PREFIX = "ZMEDIA2".toByteArray(Charsets.US_ASCII)
    private const val GCM_TAG_BYTES = 16
    const val ZMEDIA2_HEADER_BYTES = 28
    const val ZMEDIA2_DEFAULT_BLOCK_SIZE = 262_144
    const val ZMEDIA2_NONCE_BYTES = 8
    const val ZMEDIA2_BLOCK_OVERHEAD_BYTES = GCM_IV_LENGTH + GCM_TAG_BYTES
    private const val ZMEDIA2_MIN_BLOCK_SIZE = 4_096
    private const val ZMEDIA2_MAX_BLOCK_SIZE = 4_194_304

    data class ZMedia2Header(
        val blockPlainSize: Int,
        val totalPlainBytes: Long,
        val fileNonce: ByteArray,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ZMedia2Header) return false
            return blockPlainSize == other.blockPlainSize &&
                totalPlainBytes == other.totalPlainBytes &&
                fileNonce.contentEquals(other.fileNonce)
        }

        override fun hashCode(): Int {
            var result = blockPlainSize
            result = 31 * result + totalPlainBytes.hashCode()
            result = 31 * result + fileNonce.contentHashCode()
            return result
        }
    }

    fun isZMedia1Magic(magic: ByteArray): Boolean = magic.size == MEDIA_MAGIC_LENGTH && magic.contentEquals(MEDIA_MAGIC)

    fun isZMedia2Magic(magic: ByteArray): Boolean = magic.size == MEDIA_MAGIC_LENGTH && magic.contentEquals(ZMEDIA2_MAGIC)

    fun generateZMedia2FileNonce(): ByteArray =
        ByteArray(ZMEDIA2_NONCE_BYTES).apply { SecureRandom().nextBytes(this) }

    fun buildZMedia2Header(
        blockPlainSize: Int = ZMEDIA2_DEFAULT_BLOCK_SIZE,
        totalPlainBytes: Long,
        fileNonce: ByteArray,
    ): ByteArray {
        require(blockPlainSize in ZMEDIA2_MIN_BLOCK_SIZE..ZMEDIA2_MAX_BLOCK_SIZE) {
            "Invalid ZMEDIA2 block size: $blockPlainSize"
        }
        require(totalPlainBytes >= 0L) { "Negative totalPlainBytes: $totalPlainBytes" }
        require(fileNonce.size == ZMEDIA2_NONCE_BYTES) { "Expected $ZMEDIA2_NONCE_BYTES-byte nonce" }
        return java.nio.ByteBuffer.allocate(ZMEDIA2_HEADER_BYTES)
            .put(ZMEDIA2_MAGIC)
            .putInt(blockPlainSize)
            .putLong(totalPlainBytes)
            .put(fileNonce)
            .array()
    }

    fun parseZMedia2Header(headerBytes: ByteArray): ZMedia2Header? {
        if (headerBytes.size < ZMEDIA2_HEADER_BYTES) return null
        val magic = headerBytes.copyOfRange(0, MEDIA_MAGIC_LENGTH)
        if (!isZMedia2Magic(magic)) return null
        val buf = java.nio.ByteBuffer.wrap(headerBytes, MEDIA_MAGIC_LENGTH, ZMEDIA2_HEADER_BYTES - MEDIA_MAGIC_LENGTH)
        val blockPlainSize = buf.getInt()
        val totalPlainBytes = buf.getLong()
        val fileNonce = ByteArray(ZMEDIA2_NONCE_BYTES).also { buf.get(it) }
        val validBlock = blockPlainSize in ZMEDIA2_MIN_BLOCK_SIZE..ZMEDIA2_MAX_BLOCK_SIZE
        return if (validBlock && totalPlainBytes >= 0L) {
            ZMedia2Header(blockPlainSize = blockPlainSize, totalPlainBytes = totalPlainBytes, fileNonce = fileNonce)
        } else {
            null
        }
    }

    fun zmedia2BlockOffset(
        blockIndex: Int,
        blockPlainSize: Int,
    ): Long = ZMEDIA2_HEADER_BYTES.toLong() + blockIndex.toLong() * (blockPlainSize.toLong() + ZMEDIA2_BLOCK_OVERHEAD_BYTES)

    fun zmedia2BlockCount(
        totalPlainBytes: Long,
        blockPlainSize: Int,
    ): Int {
        if (totalPlainBytes <= 0L) return 0
        return ((totalPlainBytes + blockPlainSize - 1L) / blockPlainSize.toLong()).toInt()
    }

    fun zmedia2BlockPlainLen(
        blockIndex: Int,
        totalPlainBytes: Long,
        blockPlainSize: Int,
    ): Int {
        val start = blockIndex.toLong() * blockPlainSize.toLong()
        val remaining = (totalPlainBytes - start).coerceAtLeast(0L)
        return minOf(blockPlainSize.toLong(), remaining).toInt()
    }

    private fun buildZMedia2Aad(
        fileNonce: ByteArray,
        blockIndex: Int,
        plainLen: Int,
    ): ByteArray =
        java.nio.ByteBuffer.allocate(ZMEDIA2_AAD_PREFIX.size + ZMEDIA2_NONCE_BYTES + 8)
            .put(ZMEDIA2_AAD_PREFIX)
            .put(fileNonce)
            .putInt(blockIndex)
            .putInt(plainLen)
            .array()

    fun encryptZMedia2Block(
        plainBytes: ByteArray,
        offset: Int = 0,
        length: Int,
        blockIndex: Int,
        fileNonce: ByteArray,
    ): ByteArray {
        require(length >= 0 && offset >= 0 && offset + length <= plainBytes.size) { "Invalid block slice" }
        require(fileNonce.size == ZMEDIA2_NONCE_BYTES) { "Expected $ZMEDIA2_NONCE_BYTES-byte nonce" }
        val secretKey = getOrInitSecretKey()
        val cipher = Cipher.getInstance(ALGORITHM)
        // Let KeyStore/JCE provider generate the 12-byte IV to satisfy AndroidKeyStore randomizedEncryptionRequired.
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        require(iv != null && iv.size == GCM_IV_LENGTH) {
            "Expected $GCM_IV_LENGTH-byte GCM IV, got ${iv?.size}"
        }
        cipher.updateAAD(buildZMedia2Aad(fileNonce, blockIndex, length))
        val slot = ByteArray(GCM_IV_LENGTH + cipher.getOutputSize(length))
        System.arraycopy(iv, 0, slot, 0, GCM_IV_LENGTH)
        val written = cipher.doFinal(plainBytes, offset, length, slot, GCM_IV_LENGTH)
        val totalLen = GCM_IV_LENGTH + written
        return if (totalLen == slot.size) slot else slot.copyOf(totalLen)
    }

    fun decryptZMedia2BlockInto(
        slotBytes: ByteArray,
        slotLen: Int,
        blockIndex: Int,
        fileNonce: ByteArray,
        outPlain: ByteArray,
    ): Int {
        if (slotLen <= ZMEDIA2_BLOCK_OVERHEAD_BYTES || slotLen > slotBytes.size) return -1
        if (fileNonce.size != ZMEDIA2_NONCE_BYTES) return -1
        val expectedPlainLen = slotLen - ZMEDIA2_BLOCK_OVERHEAD_BYTES
        return try {
            val cipher = Cipher.getInstance(ALGORITHM)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH, slotBytes, 0, GCM_IV_LENGTH)
            cipher.init(Cipher.DECRYPT_MODE, getOrInitSecretKey(), spec)
            cipher.updateAAD(buildZMedia2Aad(fileNonce, blockIndex, expectedPlainLen))
            cipher.doFinal(slotBytes, GCM_IV_LENGTH, slotLen - GCM_IV_LENGTH, outPlain, 0)
        } catch (_: GeneralSecurityException) {
            -1
        } catch (_: IllegalArgumentException) {
            -1
        }
    }

    fun decryptZMedia2Block(
        slotBytes: ByteArray,
        slotLen: Int,
        blockIndex: Int,
        fileNonce: ByteArray,
    ): ByteArray? {
        if (slotLen <= ZMEDIA2_BLOCK_OVERHEAD_BYTES || slotLen > slotBytes.size) return null
        val out = ByteArray(slotLen - ZMEDIA2_BLOCK_OVERHEAD_BYTES)
        val written = decryptZMedia2BlockInto(slotBytes, slotLen, blockIndex, fileNonce, out)
        return if (written >= 0) {
            if (written == out.size) out else out.copyOf(written)
        } else {
            null
        }
    }

    fun initZMedia1DecryptCipher(iv: ByteArray): Cipher {
        require(iv.size == GCM_IV_LENGTH) { "Expected $GCM_IV_LENGTH-byte GCM IV, got ${iv.size}" }
        return Cipher.getInstance(ALGORITHM).apply {
            init(Cipher.DECRYPT_MODE, getOrInitSecretKey(), GCMParameterSpec(GCM_TAG_LENGTH, iv))
        }
    }

    fun encryptBytes(plainBytes: ByteArray): ByteArray {
        val secretKey = getOrInitSecretKey()
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        require(iv != null && iv.size == GCM_IV_LENGTH) {
            "Expected $GCM_IV_LENGTH-byte GCM IV, got ${iv?.size}"
        }
        val maxOutputSize = MEDIA_MAGIC_LENGTH + iv.size + cipher.getOutputSize(plainBytes.size)
        val out = ByteArray(maxOutputSize)
        System.arraycopy(MEDIA_MAGIC, 0, out, 0, MEDIA_MAGIC_LENGTH)
        System.arraycopy(iv, 0, out, MEDIA_MAGIC_LENGTH, iv.size)
        val written = cipher.doFinal(plainBytes, 0, plainBytes.size, out, MEDIA_MAGIC_LENGTH + iv.size)
        val totalLength = MEDIA_MAGIC_LENGTH + iv.size + written
        return if (totalLength == out.size) out else out.copyOf(totalLength)
    }

    fun decryptBytes(cipherBytes: ByteArray): ByteArray? {
        if (cipherBytes.size <= MEDIA_MAGIC_LENGTH + GCM_IV_LENGTH) return null
        for (i in 0 until MEDIA_MAGIC_LENGTH) {
            if (cipherBytes[i] != MEDIA_MAGIC[i]) return null
        }
        return try {
            val cipher = Cipher.getInstance(ALGORITHM)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH, cipherBytes, MEDIA_MAGIC_LENGTH, GCM_IV_LENGTH)
            cipher.init(Cipher.DECRYPT_MODE, getOrInitSecretKey(), spec)
            val payloadOffset = MEDIA_MAGIC_LENGTH + GCM_IV_LENGTH
            val payloadLen = cipherBytes.size - payloadOffset
            cipher.doFinal(cipherBytes, payloadOffset, payloadLen)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun encryptStream(inputStream: java.io.InputStream, outputStream: java.io.OutputStream): Boolean = try {
        val secretKey = getOrInitSecretKey()
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        require(iv != null && iv.size == GCM_IV_LENGTH) {
            "Expected $GCM_IV_LENGTH-byte GCM IV, got ${iv?.size}"
        }
        outputStream.write(MEDIA_MAGIC)
        outputStream.write(iv)

        val buffer = ByteArray(64 * 1024)
        var bytesRead: Int
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            val cipherChunk = cipher.update(buffer, 0, bytesRead)
            if (cipherChunk != null && cipherChunk.isNotEmpty()) {
                outputStream.write(cipherChunk)
            }
        }
        val finalChunk = cipher.doFinal()
        if (finalChunk != null && finalChunk.isNotEmpty()) {
            outputStream.write(finalChunk)
        }
        outputStream.flush()
        true
    } catch (_: Exception) {
        false
    }

    fun decryptStream(
        inputStream: java.io.InputStream,
        outputStream: java.io.OutputStream,
    ): Boolean =
        try {
            val magic = readExactBytes(inputStream, MEDIA_MAGIC_LENGTH)
            when {
                magic != null && isZMedia1Magic(magic) -> {
                    val iv = readExactBytes(inputStream, GCM_IV_LENGTH)
                    if (iv != null) {
                        decryptStreamWithIv(inputStream, outputStream, iv)
                        true
                    } else {
                        false
                    }
                }
                magic != null && isZMedia2Magic(magic) -> {
                    decryptZMedia2Stream(inputStream, outputStream)
                }
                else -> false
            }
        } catch (_: Exception) {
            false
        }

    private fun decryptZMedia2Stream(
        inputStream: java.io.InputStream,
        outputStream: java.io.OutputStream,
    ): Boolean {
        val header = readZMedia2HeaderFromStream(inputStream) ?: return false
        val totalBlocks = zmedia2BlockCount(header.totalPlainBytes, header.blockPlainSize)
        val plainBuf = ByteArray(header.blockPlainSize)
        var ok = true
        for (blockIdx in 0 until totalBlocks) {
            val expectedPlain = zmedia2BlockPlainLen(blockIdx, header.totalPlainBytes, header.blockPlainSize)
            val slotLen = expectedPlain + ZMEDIA2_BLOCK_OVERHEAD_BYTES
            val slotBytes = readExactBytes(inputStream, slotLen)
            val decryptedLen =
                if (slotBytes != null) {
                    decryptZMedia2BlockInto(slotBytes, slotLen, blockIdx, header.fileNonce, plainBuf)
                } else {
                    -1
                }
            if (decryptedLen != expectedPlain) {
                ok = false
                break
            }
            outputStream.write(plainBuf, 0, decryptedLen)
        }
        if (ok) {
            outputStream.flush()
        }
        return ok
    }

    private fun readZMedia2HeaderFromStream(inputStream: java.io.InputStream): ZMedia2Header? {
        val restHeader = readExactBytes(inputStream, ZMEDIA2_HEADER_BYTES - MEDIA_MAGIC_LENGTH) ?: return null
        val fullHeader = ByteArray(ZMEDIA2_HEADER_BYTES)
        System.arraycopy(ZMEDIA2_MAGIC, 0, fullHeader, 0, MEDIA_MAGIC_LENGTH)
        System.arraycopy(restHeader, 0, fullHeader, MEDIA_MAGIC_LENGTH, restHeader.size)
        return parseZMedia2Header(fullHeader)
    }

    private fun decryptStreamWithIv(
        inputStream: java.io.InputStream,
        outputStream: java.io.OutputStream,
        iv: ByteArray,
    ) {
        val cipher = Cipher.getInstance(ALGORITHM)
        val spec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
        cipher.init(Cipher.DECRYPT_MODE, getOrInitSecretKey(), spec)

        val buffer = ByteArray(64 * 1024)
        var bytesRead: Int
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            val plainChunk = cipher.update(buffer, 0, bytesRead)
            if (plainChunk != null && plainChunk.isNotEmpty()) {
                outputStream.write(plainChunk)
            }
        }
        val finalChunk = cipher.doFinal()
        if (finalChunk != null && finalChunk.isNotEmpty()) {
            outputStream.write(finalChunk)
        }
        outputStream.flush()
    }

    private fun readExactBytes(inputStream: java.io.InputStream, count: Int): ByteArray? {
        val buffer = ByteArray(count)
        var totalRead = 0
        while (totalRead < count) {
            val read = inputStream.read(buffer, totalRead, count - totalRead)
            if (read == -1) break
            totalRead += read
        }
        return if (totalRead == count) buffer else null
    }

    fun generateTransferKey(): ByteArray =
        ByteArray(32).apply { SecureRandom().nextBytes(this) }

    fun encryptStreamWithKey(
        inputStream: java.io.InputStream,
        outputStream: java.io.OutputStream,
        rawKey: ByteArray,
    ): Boolean =
        try {
            val iv = ByteArray(GCM_IV_LENGTH).apply { SecureRandom().nextBytes(this) }
            val cipher = Cipher.getInstance(ALGORITHM)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(GCM_TAG_LENGTH, iv))
            outputStream.write(MEDIA_MAGIC)
            outputStream.write(iv)
            pipeSingleCipherStream(inputStream, outputStream, cipher)
            true
        } catch (_: Exception) {
            false
        }

    fun reencryptLocalToTransferStream(
        inputStream: java.io.InputStream,
        outputStream: java.io.OutputStream,
        transferKey: ByteArray,
    ): Boolean =
        try {
            val magic = readExactBytes(inputStream, MEDIA_MAGIC_LENGTH)
            when {
                magic != null && isZMedia1Magic(magic) -> {
                    val iv = readExactBytes(inputStream, GCM_IV_LENGTH)
                    if (iv != null) {
                        reencryptZMedia1ToTransfer(inputStream, outputStream, iv, transferKey)
                        true
                    } else {
                        false
                    }
                }
                magic != null && isZMedia2Magic(magic) -> {
                    reencryptZMedia2ToTransfer(inputStream, outputStream, transferKey)
                }
                else -> false
            }
        } catch (_: Exception) {
            false
        }

    private fun reencryptZMedia1ToTransfer(
        inputStream: java.io.InputStream,
        outputStream: java.io.OutputStream,
        iv: ByteArray,
        transferKey: ByteArray,
    ) {
        val decryptCipher = Cipher.getInstance(ALGORITHM)
        decryptCipher.init(Cipher.DECRYPT_MODE, getOrInitSecretKey(), GCMParameterSpec(GCM_TAG_LENGTH, iv))

        val transferIv = ByteArray(GCM_IV_LENGTH).apply { SecureRandom().nextBytes(this) }
        val encryptCipher = Cipher.getInstance(ALGORITHM)
        encryptCipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(transferKey, "AES"),
            GCMParameterSpec(GCM_TAG_LENGTH, transferIv),
        )
        outputStream.write(MEDIA_MAGIC)
        outputStream.write(transferIv)
        pipeCipherToCipher(inputStream, outputStream, decryptCipher, encryptCipher, digest = null)
    }

    private fun reencryptZMedia2ToTransfer(
        inputStream: java.io.InputStream,
        outputStream: java.io.OutputStream,
        transferKey: ByteArray,
    ): Boolean {
        val header = readZMedia2HeaderFromStream(inputStream) ?: return false

        val transferIv = ByteArray(GCM_IV_LENGTH).apply { SecureRandom().nextBytes(this) }
        val encryptCipher = Cipher.getInstance(ALGORITHM)
        encryptCipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(transferKey, "AES"),
            GCMParameterSpec(GCM_TAG_LENGTH, transferIv),
        )
        outputStream.write(MEDIA_MAGIC)
        outputStream.write(transferIv)

        val totalBlocks = zmedia2BlockCount(header.totalPlainBytes, header.blockPlainSize)
        val plainBuf = ByteArray(header.blockPlainSize)
        var ok = true
        for (blockIdx in 0 until totalBlocks) {
            val expectedPlain = zmedia2BlockPlainLen(blockIdx, header.totalPlainBytes, header.blockPlainSize)
            val slotLen = expectedPlain + ZMEDIA2_BLOCK_OVERHEAD_BYTES
            val slotBytes = readExactBytes(inputStream, slotLen)
            val decryptedLen =
                if (slotBytes != null) {
                    decryptZMedia2BlockInto(slotBytes, slotLen, blockIdx, header.fileNonce, plainBuf)
                } else {
                    -1
                }
            if (decryptedLen != expectedPlain) {
                ok = false
                break
            }
            val encrypted = encryptCipher.update(plainBuf, 0, decryptedLen)
            if (encrypted != null && encrypted.isNotEmpty()) {
                outputStream.write(encrypted)
            }
        }
        if (ok) {
            val finalEnc = encryptCipher.doFinal()
            if (finalEnc != null && finalEnc.isNotEmpty()) {
                outputStream.write(finalEnc)
            }
            outputStream.flush()
        }
        return ok
    }

    fun reencryptTransferToLocalStream(
        inputStream: java.io.InputStream,
        outputStream: java.io.OutputStream,
        transferKey: ByteArray,
    ): String? =
        try {
            val transferIv = readMediaHeaderIv(inputStream)
            if (transferIv != null) {
                val decryptCipher = Cipher.getInstance(ALGORITHM)
                decryptCipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(transferKey, "AES"),
                    GCMParameterSpec(GCM_TAG_LENGTH, transferIv),
                )

                val encryptCipher = Cipher.getInstance(ALGORITHM)
                encryptCipher.init(Cipher.ENCRYPT_MODE, getOrInitSecretKey())
                val localIv = encryptCipher.iv
                require(localIv != null && localIv.size == GCM_IV_LENGTH) {
                    "Expected $GCM_IV_LENGTH-byte GCM IV, got ${localIv?.size}"
                }
                outputStream.write(MEDIA_MAGIC)
                outputStream.write(localIv)

                val digest = MessageDigest.getInstance("SHA-256")
                pipeCipherToCipher(inputStream, outputStream, decryptCipher, encryptCipher, digest = digest)
                digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }

    private fun readMediaHeaderIv(inputStream: java.io.InputStream): ByteArray? {
        val magic = readExactBytes(inputStream, MEDIA_MAGIC_LENGTH)
        val isValidMagic = magic != null && magic.contentEquals(MEDIA_MAGIC)
        return if (isValidMagic) readExactBytes(inputStream, GCM_IV_LENGTH) else null
    }

    private fun pipeSingleCipherStream(
        inputStream: java.io.InputStream,
        outputStream: java.io.OutputStream,
        cipher: Cipher,
    ) {
        val buffer = ByteArray(64 * 1024)
        var bytesRead: Int
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            val outChunk = cipher.update(buffer, 0, bytesRead)
            if (outChunk != null && outChunk.isNotEmpty()) {
                outputStream.write(outChunk)
            }
        }
        val finalChunk = cipher.doFinal()
        if (finalChunk != null && finalChunk.isNotEmpty()) {
            outputStream.write(finalChunk)
        }
        outputStream.flush()
    }

    private fun pipeCipherToCipher(
        inputStream: java.io.InputStream,
        outputStream: java.io.OutputStream,
        decryptCipher: Cipher,
        encryptCipher: Cipher,
        digest: MessageDigest?,
    ) {
        val buffer = ByteArray(64 * 1024)
        var bytesRead: Int
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            val plain = decryptCipher.update(buffer, 0, bytesRead)
            writeTransformedPlain(plain, outputStream, encryptCipher, digest)
        }
        val finalPlain = decryptCipher.doFinal()
        writeTransformedPlain(finalPlain, outputStream, encryptCipher, digest)
        val finalEnc = encryptCipher.doFinal()
        if (finalEnc != null && finalEnc.isNotEmpty()) {
            outputStream.write(finalEnc)
        }
        outputStream.flush()
    }

    private fun writeTransformedPlain(
        plain: ByteArray?,
        outputStream: java.io.OutputStream,
        encryptCipher: Cipher,
        digest: MessageDigest?,
    ) {
        if (plain == null || plain.isEmpty()) return
        digest?.update(plain)
        val encrypted = encryptCipher.update(plain)
        if (encrypted != null && encrypted.isNotEmpty()) {
            outputStream.write(encrypted)
        }
    }

    fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

    fun encrypt(plainText: String): String {
        if (plainText.isBlank() || isEncrypted(plainText)) return plainText
        val secretKey = getOrInitSecretKey()

        val cipher = Cipher.getInstance(ALGORITHM)
        // AndroidKeyStore keys default to randomizedEncryptionRequired=true and forbid caller-provided IVs.
        // Letting the JCE/Keystore provider generate the GCM IV satisfies both AndroidKeyStore and JVM providers.
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        require(iv != null && iv.size == GCM_IV_LENGTH) {
            "Expected $GCM_IV_LENGTH-byte GCM IV, got ${iv?.size}"
        }

        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + cipherText.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherText, 0, combined, iv.size, cipherText.size)

        return PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    fun decrypt(cipherText: String): String {
        if (!isEncrypted(cipherText)) return cipherText
        return try {
            val raw = cipherText.removePrefix(PREFIX)
            val combined = Base64.getDecoder().decode(raw)
            if (combined.size <= GCM_IV_LENGTH) return ""

            val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
            val encryptedBytes = combined.copyOfRange(GCM_IV_LENGTH, combined.size)

            val cipher = Cipher.getInstance(ALGORITHM)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
            cipher.init(Cipher.DECRYPT_MODE, getOrInitSecretKey(), spec)

            val decryptedBytes = cipher.doFinal(encryptedBytes)
            String(decryptedBytes, Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            ""
        } catch (_: IllegalArgumentException) {
            ""
        }
    }

    fun encryptNodeConfig(configJson: String): String =
        transformSensitiveKeys(configJson) { value ->
            if (value.isNotBlank() && !isEncrypted(value)) encrypt(value) else value
        }

    fun decryptNodeConfig(configJson: String): String =
        transformSensitiveKeys(configJson) { value ->
            if (isEncrypted(value)) decrypt(value) else value
        }

    private fun transformSensitiveKeys(configJson: String, transform: (String) -> String): String {
        if (configJson.isBlank()) return configJson
        return try {
            val root = AppJson.parseToJsonElement(configJson) as? JsonObject
            if (root == null) {
                configJson
            } else {
                val (transformedObj, modified) = transformJsonObject(root, transform)
                if (modified) transformedObj.toString() else configJson
            }
        } catch (_: Exception) {
            configJson
        }
    }

    private fun transformJsonObject(
        obj: JsonObject,
        transform: (String) -> String,
    ): Pair<JsonObject, Boolean> {
        var modified = false
        val newMap = obj.toMutableMap()
        for ((key, value) in obj) {
            val (updated, changed) = transformEntry(key, value, transform)
            if (changed) {
                newMap[key] = updated
                modified = true
            }
        }
        return JsonObject(newMap) to modified
    }

    private fun transformEntry(
        key: String,
        value: JsonElement,
        transform: (String) -> String,
    ): Pair<JsonElement, Boolean> =
        when (value) {
            is JsonPrimitive -> {
                if (isSensitiveKey(key) && value.isString) {
                    val transformed = transform(value.content)
                    if (transformed != value.content) JsonPrimitive(transformed) to true else value to false
                } else {
                    value to false
                }
            }
            is JsonObject -> transformJsonObject(value, transform)
            is JsonArray -> transformJsonArray(key, value, transform)
        }

    private fun transformJsonArray(
        parentKey: String,
        arr: JsonArray,
        transform: (String) -> String,
    ): Pair<JsonArray, Boolean> {
        var modified = false
        val newList =
            arr.map { elem ->
                val (updated, changed) = transformEntry(parentKey, elem, transform)
                if (changed) modified = true
                updated
            }
        return JsonArray(newList) to modified
    }
}
