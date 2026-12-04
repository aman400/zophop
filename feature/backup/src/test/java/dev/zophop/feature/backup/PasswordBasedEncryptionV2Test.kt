package dev.zophop.feature.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class PasswordBasedEncryptionV2Test {
    @Test
    fun encrypt_usesV2PrefixAndRoundTrips() {
        val secret = "super_secret_token_2026"
        val encrypted = PasswordBasedEncryption.encrypt(secret, "StrongPin!99")
        assertTrue(encrypted.startsWith(PasswordBasedEncryption.PREFIX))
        assertEquals("enc:pw:v2:", PasswordBasedEncryption.PREFIX)
        assertTrue(PasswordBasedEncryption.isEncryptedWithPassword(encrypted))
        assertTrue(PasswordBasedEncryption.containsEncryptedPasswordPayload(encrypted))
        assertEquals(secret, PasswordBasedEncryption.decrypt(encrypted, "StrongPin!99"))
    }

    @Test
    fun decrypt_wrongPasswordThrowsSecurityException() {
        val encrypted = PasswordBasedEncryption.encrypt("my-secret", "correct-password")
        assertThrows(SecurityException::class.java) {
            PasswordBasedEncryption.decrypt(encrypted, "wrong-password")
        }
    }

    @Test
    fun decrypt_supportsLegacyV1PayloadsWith50kIterations() {
        val password = "legacy-pin-123"
        val plain = "legacy-secret-value"
        val rng = SecureRandom()
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }

        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password.toCharArray(), salt, 50_000, 256)
        val key = SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val cipherBytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))

        val v1Payload =
            PasswordBasedEncryption.LEGACY_PREFIX_V1 +
                Base64.getEncoder().encodeToString(salt) + ":" +
                Base64.getEncoder().encodeToString(iv) + ":" +
                Base64.getEncoder().encodeToString(cipherBytes)

        assertTrue(PasswordBasedEncryption.isEncryptedWithPassword(v1Payload))
        assertTrue(PasswordBasedEncryption.containsEncryptedPasswordPayload(v1Payload))
        assertEquals(plain, PasswordBasedEncryption.decrypt(v1Payload, password))
    }
}
