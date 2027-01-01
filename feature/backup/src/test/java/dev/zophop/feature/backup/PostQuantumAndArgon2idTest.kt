package dev.zophop.feature.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PostQuantumAndArgon2idTest {
    @Test
    fun passwordBasedEncryption_v3Argon2idRoundTrips() {
        val encrypted = PasswordBasedEncryption.encrypt("top-secret-token", "correct horse battery staple")
        assertTrue(encrypted.startsWith(PasswordBasedEncryption.PREFIX))
        assertFalse(PasswordBasedEncryption.needsUpgradeToV3(encrypted))
        assertEquals("top-secret-token", PasswordBasedEncryption.decrypt(encrypted, "correct horse battery staple"))
    }

    @Test(expected = SecurityException::class)
    fun passwordBasedEncryption_v3RejectsWrongPassword() {
        val encrypted = PasswordBasedEncryption.encrypt("secret", "right-pass")
        PasswordBasedEncryption.decrypt(encrypted, "wrong-pass")
    }

    @Test
    fun hybridPqc_backupKeySlotWrapAndUnwrapRoundTrips() {
        val brk = BackupEnvelopeCrypto.generateBackupRootKey()
        val keyPair = PostQuantumHybridCrypto.generateBackupHybridKeyPair()
        val slot =
            BackupEnvelopeCrypto.wrapKeySlotWithHybridPqc(
                brk = brk,
                recipientX25519Public = keyPair.x25519PublicEncoded,
                recipientMlKemPublic = keyPair.mlKemPublicEncoded,
            )
        assertEquals(BackupEnvelopeCrypto.SLOT_TYPE_HYBRID_PQC, slot.slotType)
        val recovered =
            BackupEnvelopeCrypto.unwrapKeySlotWithHybridPqc(
                slot = slot,
                recipientX25519Private = keyPair.x25519PrivateEncoded,
                recipientMlKemPrivate = keyPair.mlKemPrivateEncoded,
            )
        assertArrayEquals(brk, recovered)
    }

    @Test(expected = SecurityException::class)
    fun hybridPqc_rejectsWrongMlKemKey() {
        val brk = BackupEnvelopeCrypto.generateBackupRootKey()
        val kp1 = PostQuantumHybridCrypto.generateBackupHybridKeyPair()
        val kp2 = PostQuantumHybridCrypto.generateBackupHybridKeyPair()
        val slot =
            BackupEnvelopeCrypto.wrapKeySlotWithHybridPqc(
                brk = brk,
                recipientX25519Public = kp1.x25519PublicEncoded,
                recipientMlKemPublic = kp1.mlKemPublicEncoded,
            )
        BackupEnvelopeCrypto.unwrapKeySlotWithHybridPqc(
            slot = slot,
            recipientX25519Private = kp1.x25519PrivateEncoded,
            recipientMlKemPrivate = kp2.mlKemPrivateEncoded,
        )
    }
}
