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
            val iv =
                if (magic != null && magic.contentEquals(MEDIA_MAGIC)) {
                    readExactBytes(inputStream, GCM_IV_LENGTH)
                } else {
                    null
                }
            if (iv != null) {
                decryptStreamWithIv(inputStream, outputStream, iv)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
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
            val iv = readMediaHeaderIv(inputStream)
            if (iv != null) {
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
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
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
