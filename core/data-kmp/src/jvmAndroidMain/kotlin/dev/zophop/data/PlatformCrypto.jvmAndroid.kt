package dev.zophop.data

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal expect object PlatformKeyStore {
    fun getOrInitSecretKey(
        hasKeyStore: Boolean = defaultHasKeyStore(),
        isTestEnv: Boolean = isJvmTestRuntime(),
    ): SecretKey

    fun defaultHasKeyStore(): Boolean
}

internal fun isJvmTestRuntime(): Boolean {
    if (runCatching { Class.forName("org.robolectric.Robolectric") }.isSuccess) return true
    if (runCatching { Class.forName("org.junit.Test") }.isSuccess) return true
    val fingerprint =
        runCatching {
            val buildClass = Class.forName("android.os.Build")
            buildClass.getField("FINGERPRINT").get(null) as? String
        }.getOrNull()
    return fingerprint?.equals("robolectric", ignoreCase = true) == true
}

/**
 * Generates an ephemeral random 256-bit AES key strictly for JVM/Robolectric unit tests.
 * Never uses a hardcoded seed.
 */
internal fun generateJvmTestAesKey(): SecretKey {
    val keyBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
    return SecretKeySpec(keyBytes, "AES")
}

internal actual object PlatformCrypto {
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val HMAC_SHA256 = "HmacSHA256"
    private const val GCM_TAG_LENGTH = 128
    private const val GCM_IV_LENGTH = 12
    private val secureRandom = SecureRandom()

    actual fun encryptAesGcm(
        plainBytes: ByteArray,
        aad: ByteArray?,
    ): ByteArray {
        val secretKey = PlatformKeyStore.getOrInitSecretKey()
        val cipher = Cipher.getInstance(ALGORITHM)
        // AndroidKeyStore keys default to randomizedEncryptionRequired=true and forbid caller-provided IVs.
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        require(iv != null && iv.size == GCM_IV_LENGTH) {
            "Expected $GCM_IV_LENGTH-byte GCM IV, got ${iv?.size}"
        }
        if (aad != null && aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        val cipherText = cipher.doFinal(plainBytes)
        val combined = ByteArray(iv.size + cipherText.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherText, 0, combined, iv.size, cipherText.size)
        return combined
    }

    actual fun decryptAesGcm(
        ivAndCiphertext: ByteArray,
        aad: ByteArray?,
    ): ByteArray? {
        if (ivAndCiphertext.size <= GCM_IV_LENGTH) return null
        return try {
            val cipher = Cipher.getInstance(ALGORITHM)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH, ivAndCiphertext, 0, GCM_IV_LENGTH)
            cipher.init(Cipher.DECRYPT_MODE, PlatformKeyStore.getOrInitSecretKey(), spec)
            if (aad != null && aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            cipher.doFinal(ivAndCiphertext, GCM_IV_LENGTH, ivAndCiphertext.size - GCM_IV_LENGTH)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    actual fun encryptAesGcmWithKey(
        plainBytes: ByteArray,
        keyBytes: ByteArray,
        aad: ByteArray?,
    ): ByteArray {
        require(keyBytes.size == 32) { "Expected 32-byte AES-256 key" }
        val iv = ByteArray(GCM_IV_LENGTH).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_LENGTH, iv))
        if (aad != null && aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        val cipherText = cipher.doFinal(plainBytes)
        return ByteArray(iv.size + cipherText.size).also { out ->
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(cipherText, 0, out, iv.size, cipherText.size)
        }
    }

    actual fun decryptAesGcmWithKey(
        ivAndCiphertext: ByteArray,
        keyBytes: ByteArray,
        aad: ByteArray?,
    ): ByteArray? {
        if (keyBytes.size != 32 || ivAndCiphertext.size <= GCM_IV_LENGTH) return null
        return try {
            val cipher = Cipher.getInstance(ALGORITHM)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH, ivAndCiphertext, 0, GCM_IV_LENGTH)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), spec)
            if (aad != null && aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            cipher.doFinal(ivAndCiphertext, GCM_IV_LENGTH, ivAndCiphertext.size - GCM_IV_LENGTH)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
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
        val prk = hmacSha256(effectiveSalt, ikm)
        return try {
            val out = ByteArray(outputBytes)
            var t = ByteArray(0)
            var offset = 0
            var counter = 1
            while (offset < outputBytes) {
                val mac = Mac.getInstance(HMAC_SHA256)
                mac.init(SecretKeySpec(prk, HMAC_SHA256))
                if (t.isNotEmpty()) mac.update(t)
                mac.update(info)
                mac.update(counter.toByte())
                t = mac.doFinal()
                val toCopy = minOf(t.size, outputBytes - offset)
                System.arraycopy(t, 0, out, offset, toCopy)
                offset += toCopy
                counter++
            }
            out
        } finally {
            prk.fill(0)
        }
    }

    private fun hmacSha256(
        key: ByteArray,
        data: ByteArray,
    ): ByteArray {
        val mac = Mac.getInstance(HMAC_SHA256)
        mac.init(SecretKeySpec(key, HMAC_SHA256))
        return mac.doFinal(data)
    }
}
