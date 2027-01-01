package dev.zophop.data

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.DelicateCryptographyApi
import dev.whyoleg.cryptography.algorithms.AES
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.create
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal actual object PlatformCrypto {
    private const val KEYCHAIN_SERVICE = "dev.zophop.db"
    private const val KEYCHAIN_ACCOUNT = "zophop_db_encryption_key"
    private const val AES_KEY_BYTES = 32
    private const val GCM_IV_LENGTH = 12

    private val lock = platformCreateSynchronizedLock()
    private var cachedKey: AES.GCM.Key? = null

    private fun getOrInitKey(): AES.GCM.Key =
        platformSynchronized(lock) {
            cachedKey ?: loadOrCreateKeychainKey().also { cachedKey = it }
        }

    private fun loadOrCreateKeychainKey(): AES.GCM.Key {
        val rawKey =
            readFromKeychain() ?: run {
                val generated = secureRandomBytes(AES_KEY_BYTES)
                saveToKeychain(generated)
                generated
            }
        return CryptographyProvider.Default
            .get(AES.GCM)
            .keyDecoder()
            .decodeFromByteArrayBlocking(AES.Key.Format.RAW, rawKey)
    }

    private fun readFromKeychain(): ByteArray? =
        memScoped {
            val query = CFDictionaryCreateMutable(null, 5, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
            val serviceRef = CFBridgingRetain(KEYCHAIN_SERVICE)
            val accountRef = CFBridgingRetain(KEYCHAIN_ACCOUNT)
            try {
                CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
                CFDictionaryAddValue(query, kSecAttrService, serviceRef)
                CFDictionaryAddValue(query, kSecAttrAccount, accountRef)
                CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
                CFDictionaryAddValue(query, kSecMatchLimit, kSecMatchLimitOne)

                val result = alloc<CFTypeRefVar>()
                val status = SecItemCopyMatching(query, result.ptr)
                when (status) {
                    errSecSuccess -> {
                        val data = CFBridgingRelease(result.value) as? NSData ?: return null
                        data.toByteArray()
                    }
                    errSecItemNotFound -> null
                    else -> error("Keychain read failed with status $status")
                }
            } finally {
                if (serviceRef != null) CFRelease(serviceRef)
                if (accountRef != null) CFRelease(accountRef)
                if (query != null) CFRelease(query)
            }
        }

    private fun saveToKeychain(keyBytes: ByteArray) {
        val nsData =
            keyBytes.usePinned { pinned ->
                NSData.create(bytes = pinned.addressOf(0), length = keyBytes.size.toULong())
            }
        val query = CFDictionaryCreateMutable(null, 5, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        val serviceRef = CFBridgingRetain(KEYCHAIN_SERVICE)
        val accountRef = CFBridgingRetain(KEYCHAIN_ACCOUNT)
        val dataRef = CFBridgingRetain(nsData)
        try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, serviceRef)
            CFDictionaryAddValue(query, kSecAttrAccount, accountRef)
            CFDictionaryAddValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
            CFDictionaryAddValue(query, kSecValueData, dataRef)

            val status = SecItemAdd(query, null)
            check(status == errSecSuccess) { "Keychain write failed with status $status" }
        } finally {
            if (serviceRef != null) CFRelease(serviceRef)
            if (accountRef != null) CFRelease(accountRef)
            if (dataRef != null) CFRelease(dataRef)
            if (query != null) CFRelease(query)
        }
    }

    private fun NSData.toByteArray(): ByteArray {
        val len = length.toInt()
        val out = ByteArray(len)
        if (len > 0) {
            out.usePinned { pinned ->
                memcpy(pinned.addressOf(0), bytes, length)
            }
        }
        return out
    }

    @OptIn(DelicateCryptographyApi::class)
    actual fun encryptAesGcm(
        plainBytes: ByteArray,
        aad: ByteArray?,
    ): ByteArray {
        val cipher = getOrInitKey().cipher()
        val iv = secureRandomBytes(GCM_IV_LENGTH)
        val encrypted = cipher.encryptWithIvBlocking(iv, plainBytes, associatedData = aad)
        return iv + encrypted
    }

    @OptIn(DelicateCryptographyApi::class)
    actual fun decryptAesGcm(
        ivAndCiphertext: ByteArray,
        aad: ByteArray?,
    ): ByteArray? {
        if (ivAndCiphertext.size <= GCM_IV_LENGTH) return null
        return try {
            val iv = ivAndCiphertext.copyOfRange(0, GCM_IV_LENGTH)
            val ciphertext = ivAndCiphertext.copyOfRange(GCM_IV_LENGTH, ivAndCiphertext.size)
            val cipher = getOrInitKey().cipher()
            cipher.decryptWithIvBlocking(iv, ciphertext, associatedData = aad)
        } catch (_: Exception) {
            null
        }
    }

    @OptIn(DelicateCryptographyApi::class)
    actual fun encryptAesGcmWithKey(
        plainBytes: ByteArray,
        keyBytes: ByteArray,
        aad: ByteArray?,
    ): ByteArray {
        val key =
            CryptographyProvider.Default
                .get(AES.GCM)
                .keyDecoder()
                .decodeFromByteArrayBlocking(AES.Key.Format.RAW, keyBytes)
        val iv = secureRandomBytes(GCM_IV_LENGTH)
        return iv + key.cipher().encryptWithIvBlocking(iv, plainBytes, associatedData = aad)
    }

    @OptIn(DelicateCryptographyApi::class)
    actual fun decryptAesGcmWithKey(
        ivAndCiphertext: ByteArray,
        keyBytes: ByteArray,
        aad: ByteArray?,
    ): ByteArray? {
        if (keyBytes.size != AES_KEY_BYTES || ivAndCiphertext.size <= GCM_IV_LENGTH) return null
        return try {
            val key =
                CryptographyProvider.Default
                    .get(AES.GCM)
                    .keyDecoder()
                    .decodeFromByteArrayBlocking(AES.Key.Format.RAW, keyBytes)
            val iv = ivAndCiphertext.copyOfRange(0, GCM_IV_LENGTH)
            val ciphertext = ivAndCiphertext.copyOfRange(GCM_IV_LENGTH, ivAndCiphertext.size)
            key.cipher().decryptWithIvBlocking(iv, ciphertext, associatedData = aad)
        } catch (_: Exception) {
            null
        }
    }

    actual fun hkdfSha256(
        ikm: ByteArray,
        info: ByteArray,
        salt: ByteArray,
        outputBytes: Int,
    ): ByteArray {
        require(outputBytes in 1..(255 * 32)) { "Invalid HKDF output length: $outputBytes" }
        val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256Pure(effectiveSalt, ikm)
        val out = ByteArray(outputBytes)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < outputBytes) {
            t = hmacSha256Pure(prk, t + info + byteArrayOf(counter.toByte()))
            val toCopy = minOf(t.size, outputBytes - offset)
            t.copyInto(out, offset, 0, toCopy)
            offset += toCopy
            counter++
        }
        prk.fill(0)
        return out
    }

    private fun hmacSha256Pure(
        key: ByteArray,
        data: ByteArray,
    ): ByteArray {
        val blockSize = 64
        val normalizedKey = if (key.size > blockSize) sha256Bytes(key) else key
        val padded = ByteArray(blockSize)
        normalizedKey.copyInto(padded)
        val ipad = ByteArray(blockSize) { i -> (padded[i].toInt() xor 0x36).toByte() }
        val opad = ByteArray(blockSize) { i -> (padded[i].toInt() xor 0x5c).toByte() }
        return sha256Bytes(opad + sha256Bytes(ipad + data))
    }
}
