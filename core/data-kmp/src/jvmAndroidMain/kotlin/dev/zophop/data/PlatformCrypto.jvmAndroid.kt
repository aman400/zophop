package dev.zophop.data

import java.security.GeneralSecurityException
import java.security.MessageDigest
import javax.crypto.Cipher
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

internal fun generateJvmTestAesKey(): SecretKey {
    val seed = "zophop_secure_app_database_encryption_master_seed_2026".toByteArray(Charsets.UTF_8)
    val sha256 = MessageDigest.getInstance("SHA-256")
    val keyBytes = sha256.digest(seed)
    return SecretKeySpec(keyBytes, "AES")
}

internal actual object PlatformCrypto {
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH = 128
    private const val GCM_IV_LENGTH = 12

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
        if (aad != null) {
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
            if (aad != null) {
                cipher.updateAAD(aad)
            }
            cipher.doFinal(ivAndCiphertext, GCM_IV_LENGTH, ivAndCiphertext.size - GCM_IV_LENGTH)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
