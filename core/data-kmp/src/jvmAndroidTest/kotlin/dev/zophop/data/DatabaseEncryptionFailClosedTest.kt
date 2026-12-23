package dev.zophop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DatabaseEncryptionFailClosedTest {
    @Test
    fun decrypt_corruptedCiphertextFailsClosedAndDoesNotReturnRawCiphertext() {
        val corrupted = "enc:v1:bm90X3ZhbGlkX2djbV9wYXlsb2FkX2F0X2FsbA=="
        val result = DatabaseEncryption.decrypt(corrupted)
        assertEquals("", result)
        assertFalse(result.contains("enc:v1:"))
    }

    @Test
    fun decrypt_malformedBase64FailsClosed() {
        val malformed = "enc:v1:!!!not-base64!!!"
        assertEquals("", DatabaseEncryption.decrypt(malformed))
    }

    @Test
    fun decryptNodeConfig_clearsCorruptedEncryptedSecretInsteadOfLeakingCiphertext() {
        val config = """{"serverUrl":"https://ntfy.sh","token":"enc:v1:!!!corrupt!!!"}"""
        val decrypted = DatabaseEncryption.decryptNodeConfig(config)
        assertFalse(decrypted.contains("enc:v1:"))
        assertFalse(decrypted.contains("!!!corrupt!!!"))
    }

    @Test(expected = IllegalStateException::class)
    fun getOrInitSecretKey_failsClosedWhenKeyStoreMissingOutsideTestEnvironment() {
        DatabaseEncryption.getOrInitSecretKey(hasKeyStore = false, isTestEnv = false)
    }

    @Test
    fun messageEntity_encryptsAtRestAndPreservesLegacyPlaintextOnUpgrade() {
        val plain =
            MessageEntity(
                id = "m1",
                sender = "BANK",
                body = "Your OTP is 492817",
                receivedAt = 1000L,
                status = MessageStatus.QUEUED,
            )
        val encrypted = plain.withEncryptedBody()
        assertFalse(encrypted.body.orEmpty().contains("492817"))
        assertEquals("Your OTP is 492817", encrypted.withDecryptedBody().body)
        // Legacy unencrypted row upgrades seamlessly without migration
        assertEquals("Your OTP is 492817", plain.withDecryptedBody().body)
    }
}
