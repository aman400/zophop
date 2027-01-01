package dev.zophop.data

import dev.zophop.domain.model.AppJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class CryptoPurpose(
    val domain: String,
) {
    DB_CREDENTIALS("db-credentials"),
    DB_CHAT("db-chat"),
    DB_WORKFLOWS("db-workflows"),
    SETTINGS("settings"),
    MEDIA("media"),
    MINI_APP("miniapp"),
}

sealed interface DecryptResult {
    data class Success(
        val plainText: String,
    ) : DecryptResult

    data class LegacyPlaintext(
        val value: String,
    ) : DecryptResult

    data object KeyUnavailable : DecryptResult

    data class CorruptedOrTampered(
        val reason: String,
    ) : DecryptResult

    fun valueOrEmpty(): String =
        when (this) {
            is Success -> plainText
            is LegacyPlaintext -> value
            is KeyUnavailable, is CorruptedOrTampered -> ""
        }
}

object DatabaseEncryption {
    private const val PREFIX = "enc:v1:"
    const val PREFIX_V2 = "enc:v2:"
    private const val GCM_IV_LENGTH = 12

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

    internal const val MEDIA_MAGIC_LENGTH = 8
    internal val MEDIA_MAGIC = byteArrayOf(0x5A, 0x4D, 0x45, 0x44, 0x49, 0x41, 0x31, 0x00) // "ZMEDIA1\0"
    internal val ZMEDIA2_MAGIC = byteArrayOf(0x5A, 0x4D, 0x45, 0x44, 0x49, 0x41, 0x32, 0x00) // "ZMEDIA2\0"
    private val ZMEDIA2_AAD_PREFIX = "ZMEDIA2".encodeToByteArray()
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

    fun generateZMedia2FileNonce(): ByteArray = secureRandomBytes(ZMEDIA2_NONCE_BYTES)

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
        val out = ByteArray(ZMEDIA2_HEADER_BYTES)
        ZMEDIA2_MAGIC.copyInto(out, 0)
        writeIntBigEndian(out, MEDIA_MAGIC_LENGTH, blockPlainSize)
        writeLongBigEndian(out, MEDIA_MAGIC_LENGTH + 4, totalPlainBytes)
        fileNonce.copyInto(out, MEDIA_MAGIC_LENGTH + 12)
        return out
    }

    fun parseZMedia2Header(headerBytes: ByteArray): ZMedia2Header? {
        if (headerBytes.size < ZMEDIA2_HEADER_BYTES) return null
        val magic = headerBytes.copyOfRange(0, MEDIA_MAGIC_LENGTH)
        if (!isZMedia2Magic(magic)) return null
        val blockPlainSize = readIntBigEndian(headerBytes, MEDIA_MAGIC_LENGTH)
        val totalPlainBytes = readLongBigEndian(headerBytes, MEDIA_MAGIC_LENGTH + 4)
        val fileNonce = headerBytes.copyOfRange(MEDIA_MAGIC_LENGTH + 12, ZMEDIA2_HEADER_BYTES)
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
        if (totalPlainBytes <= 0L || blockPlainSize <= 0) return 0
        val bs = blockPlainSize.toLong()
        val blocks = (totalPlainBytes - 1L) / bs + 1L
        return blocks.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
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

    internal fun buildZMedia2Aad(
        fileNonce: ByteArray,
        blockIndex: Int,
        plainLen: Int,
    ): ByteArray {
        val out = ByteArray(ZMEDIA2_AAD_PREFIX.size + ZMEDIA2_NONCE_BYTES + 8)
        ZMEDIA2_AAD_PREFIX.copyInto(out, 0)
        fileNonce.copyInto(out, ZMEDIA2_AAD_PREFIX.size)
        writeIntBigEndian(out, ZMEDIA2_AAD_PREFIX.size + ZMEDIA2_NONCE_BYTES, blockIndex)
        writeIntBigEndian(out, ZMEDIA2_AAD_PREFIX.size + ZMEDIA2_NONCE_BYTES + 4, plainLen)
        return out
    }

    fun encryptZMedia2Block(
        plainBytes: ByteArray,
        offset: Int = 0,
        length: Int,
        blockIndex: Int,
        fileNonce: ByteArray,
    ): ByteArray {
        require(length >= 0 && offset >= 0 && offset + length <= plainBytes.size) { "Invalid block slice" }
        require(fileNonce.size == ZMEDIA2_NONCE_BYTES) { "Expected $ZMEDIA2_NONCE_BYTES-byte nonce" }
        val slice = if (offset == 0 && length == plainBytes.size) plainBytes else plainBytes.copyOfRange(offset, offset + length)
        return PlatformCrypto.encryptAesGcm(slice, buildZMedia2Aad(fileNonce, blockIndex, length))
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
        if (outPlain.size < expectedPlainLen) return -1
        val slice = if (slotLen == slotBytes.size) slotBytes else slotBytes.copyOfRange(0, slotLen)
        val plain = PlatformCrypto.decryptAesGcm(slice, buildZMedia2Aad(fileNonce, blockIndex, expectedPlainLen)) ?: return -1
        plain.copyInto(outPlain, 0)
        return plain.size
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

    fun encryptBytes(plainBytes: ByteArray): ByteArray {
        val ivAndCipher = PlatformCrypto.encryptAesGcm(plainBytes)
        val out = ByteArray(MEDIA_MAGIC_LENGTH + ivAndCipher.size)
        MEDIA_MAGIC.copyInto(out, 0)
        ivAndCipher.copyInto(out, MEDIA_MAGIC_LENGTH)
        return out
    }

    fun decryptBytes(cipherBytes: ByteArray): ByteArray? {
        if (cipherBytes.size <= MEDIA_MAGIC_LENGTH + GCM_IV_LENGTH) return null
        for (i in 0 until MEDIA_MAGIC_LENGTH) {
            if (cipherBytes[i] != MEDIA_MAGIC[i]) return null
        }
        return PlatformCrypto.decryptAesGcm(cipherBytes.copyOfRange(MEDIA_MAGIC_LENGTH, cipherBytes.size))
    }

    fun generateTransferKey(): ByteArray = secureRandomBytes(32)

    fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX) || value.startsWith(PREFIX_V2)

    fun isEncryptedV2(value: String): Boolean = value.startsWith(PREFIX_V2)

    private fun buildV2Aad(
        purpose: CryptoPurpose,
        aadContext: String,
    ): ByteArray = "zophop:v2:${purpose.domain}|$aadContext".encodeToByteArray()

    /**
     * Encrypts [plainText] using `enc:v2:` with domain-separated AAD (`purpose` + `aadContext`)
     * to prevent cross-row / cross-column ciphertext swapping.
     */
    fun encryptV2(
        plainText: String,
        purpose: CryptoPurpose,
        aadContext: String = "",
    ): String {
        if (plainText.isBlank() || isEncryptedV2(plainText)) return plainText
        val aad = buildV2Aad(purpose, aadContext)
        val combined = PlatformCrypto.encryptAesGcm(plainText.encodeToByteArray(), aad = aad)
        return "$PREFIX_V2${purpose.domain}:${base64Encode(combined)}"
    }

    /**
     * Fail-closed typed decryption supporting both `enc:v2:` (with AAD verification) and legacy `enc:v1:`.
     */
    fun decryptResult(
        cipherText: String,
        purpose: CryptoPurpose? = null,
        aadContext: String = "",
    ): DecryptResult {
        if (cipherText.startsWith(PREFIX_V2)) {
            val rest = cipherText.removePrefix(PREFIX_V2)
            val sep = rest.indexOf(':')
            if (sep <= 0 || sep == rest.lastIndex) {
                return DecryptResult.CorruptedOrTampered("Malformed enc:v2 envelope")
            }
            val domain = rest.substring(0, sep)
            val resolvedPurpose =
                purpose ?: CryptoPurpose.entries.firstOrNull { it.domain == domain }
                    ?: return DecryptResult.CorruptedOrTampered("Unknown enc:v2 purpose: $domain")
            if (resolvedPurpose.domain != domain) {
                return DecryptResult.CorruptedOrTampered("Purpose mismatch: expected ${resolvedPurpose.domain}, got $domain")
            }
            val combined =
                try {
                    base64Decode(rest.substring(sep + 1))
                } catch (_: IllegalArgumentException) {
                    return DecryptResult.CorruptedOrTampered("Malformed base64 in enc:v2 payload")
                }
            val aad = buildV2Aad(resolvedPurpose, aadContext)
            val decrypted =
                try {
                    PlatformCrypto.decryptAesGcm(combined, aad = aad)
                } catch (_: IllegalStateException) {
                    return DecryptResult.KeyUnavailable
                } ?: return DecryptResult.CorruptedOrTampered("AES-GCM authentication failed for enc:v2")
            return DecryptResult.Success(decrypted.decodeToString())
        }
        if (cipherText.startsWith(PREFIX)) {
            val raw = cipherText.removePrefix(PREFIX)
            val combined =
                try {
                    base64Decode(raw)
                } catch (_: IllegalArgumentException) {
                    return DecryptResult.CorruptedOrTampered("Malformed base64 in enc:v1 payload")
                }
            val decrypted =
                try {
                    PlatformCrypto.decryptAesGcm(combined)
                } catch (_: IllegalStateException) {
                    return DecryptResult.KeyUnavailable
                } ?: return DecryptResult.CorruptedOrTampered("AES-GCM authentication failed for enc:v1")
            return DecryptResult.Success(decrypted.decodeToString())
        }
        return DecryptResult.LegacyPlaintext(cipherText)
    }

    fun encrypt(plainText: String): String {
        if (plainText.isBlank() || isEncrypted(plainText)) return plainText
        val combined = PlatformCrypto.encryptAesGcm(plainText.encodeToByteArray())
        return PREFIX + base64Encode(combined)
    }

    fun decrypt(cipherText: String): String =
        decryptResult(cipherText).valueOrEmpty()

    fun encryptNodeConfig(configJson: String): String =
        transformSensitiveKeys(configJson) { value ->
            if (value.isNotBlank() && !isEncrypted(value)) encrypt(value) else value
        }

    fun decryptNodeConfig(configJson: String): String =
        transformSensitiveKeys(configJson) { value ->
            if (isEncrypted(value)) decrypt(value) else value
        }

    private fun transformSensitiveKeys(
        configJson: String,
        transform: (String) -> String,
    ): String {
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

    private fun writeIntBigEndian(
        out: ByteArray,
        offset: Int,
        value: Int,
    ) {
        out[offset] = ((value ushr 24) and 0xFF).toByte()
        out[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        out[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        out[offset + 3] = (value and 0xFF).toByte()
    }

    private fun writeLongBigEndian(
        out: ByteArray,
        offset: Int,
        value: Long,
    ) {
        for (i in 0 until 8) {
            out[offset + i] = ((value ushr (56 - i * 8)) and 0xFFL).toByte()
        }
    }

    private fun readIntBigEndian(
        bytes: ByteArray,
        offset: Int,
    ): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun readLongBigEndian(
        bytes: ByteArray,
        offset: Int,
    ): Long {
        var result = 0L
        for (i in 0 until 8) {
            result = (result shl 8) or (bytes[offset + i].toLong() and 0xFFL)
        }
        return result
    }
}
