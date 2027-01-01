package dev.zophop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseEncryptionV2Test {
    @Test
    fun encryptV2_roundTripsWithPurposeAndAad() {
        val ct = DatabaseEncryption.encryptV2("super-secret", CryptoPurpose.MINI_APP, "appA:key1")
        assertTrue(ct.startsWith(DatabaseEncryption.PREFIX_V2))
        val res = DatabaseEncryption.decryptResult(ct, CryptoPurpose.MINI_APP, "appA:key1")
        assertEquals(DecryptResult.Success("super-secret"), res)
    }

    @Test
    fun encryptV2_rejectsSwappedAadOrMismatchedPurpose() {
        val ct = DatabaseEncryption.encryptV2("health-data", CryptoPurpose.MINI_APP, "periods:cycle1")
        val wrongAad = DatabaseEncryption.decryptResult(ct, CryptoPurpose.MINI_APP, "otherApp:cycle1")
        assertTrue(wrongAad is DecryptResult.CorruptedOrTampered)
        val wrongPurpose = DatabaseEncryption.decryptResult(ct, CryptoPurpose.DB_CREDENTIALS, "periods:cycle1")
        assertTrue(wrongPurpose is DecryptResult.CorruptedOrTampered)
    }

    @Test
    fun decryptResult_preservesLegacyV1AndPlaintextDistinction() {
        val v1 = DatabaseEncryption.encrypt("legacy-secret")
        assertEquals(DecryptResult.Success("legacy-secret"), DatabaseEncryption.decryptResult(v1))
        assertEquals(DecryptResult.LegacyPlaintext("raw"), DatabaseEncryption.decryptResult("raw"))
        val bad = DatabaseEncryption.decryptResult("enc:v2:miniapp:!!!bad!!!")
        assertTrue(bad is DecryptResult.CorruptedOrTampered)
    }

    @Test
    fun hkdfSha256_isDeterministicAndDomainSeparated() {
        val ikm = ByteArray(32) { it.toByte() }
        val k1 = PlatformCrypto.hkdfSha256(ikm, "zophop-a".encodeToByteArray())
        val k1Again = PlatformCrypto.hkdfSha256(ikm, "zophop-a".encodeToByteArray())
        val k2 = PlatformCrypto.hkdfSha256(ikm, "zophop-b".encodeToByteArray())
        assertTrue(k1.contentEquals(k1Again))
        assertFalse(k1.contentEquals(k2))
    }

    @Test
    fun generateJvmTestAesKey_usesRandomEntropyNotStaticSeed() {
        val a = generateJvmTestAesKey().encoded
        val b = generateJvmTestAesKey().encoded
        assertFalse("Test keys must not be derived from a static seed", a.contentEquals(b))
    }
}
