package dev.zophop.desktop

import dev.zophop.data.JvmSettingsStorage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopVaultAuthManagerTest {
    private fun newStorage(): JvmSettingsStorage {
        val dir = Files.createTempDirectory("zophop-vault-auth-test").toFile()
        dir.deleteOnExit()
        return JvmSettingsStorage(File(dir, "settings.properties"))
    }

    @Test
    fun startsLockedWhenOsAuthAvailable_andUnlocksOnSuccess() =
        runTest {
            val storage = newStorage()
            var nextResult: DesktopAuthResult = DesktopAuthResult.Cancelled
            val manager =
                DesktopVaultAuthManager(
                    settingsStorage = storage,
                    osAuthDetector = { true },
                    osAuthRunner = { nextResult },
                )

            assertTrue(manager.isOsAuthAvailable)
            assertTrue(manager.isOsAuthEnabled.value)
            assertTrue(manager.isAuthConfigured())
            assertFalse(manager.isVaultUnlocked.value)

            assertEquals(DesktopAuthResult.Cancelled, manager.authenticateWithOs("Unlock"))
            assertFalse(manager.isVaultUnlocked.value)

            nextResult = DesktopAuthResult.Failed("Denied")
            assertTrue(manager.authenticateWithOs("Unlock") is DesktopAuthResult.Failed)
            assertFalse(manager.isVaultUnlocked.value)

            nextResult = DesktopAuthResult.Success
            assertEquals(DesktopAuthResult.Success, manager.authenticateWithOs("Unlock"))
            assertTrue(manager.isVaultUnlocked.value)

            manager.lockVault()
            assertFalse(manager.isVaultUnlocked.value)
        }

    @Test
    fun fallbackPasscodeUsesSaltedPbkdf2AndEnforcesMinLength() {
        val storage = newStorage()
        val manager =
            DesktopVaultAuthManager(
                settingsStorage = storage,
                osAuthDetector = { false },
            )

        assertFalse(manager.isOsAuthAvailable)
        assertFalse(manager.isAuthConfigured())
        assertTrue(manager.isVaultUnlocked.value)

        var threw = false
        try {
            manager.setPasscode("12345")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected short passcode (<6 chars) to be rejected", threw)

        manager.setPasscode("432199")
        val storedFirst = storage.getString(DesktopVaultAuthManager.VAULT_PASSCODE_HASH_KEY, "")
        assertTrue(storedFirst.startsWith("pbkdf2$"))
        assertFalse(storedFirst.contains("432199"))
        assertTrue(manager.isAuthConfigured())

        manager.setPasscode("432199")
        val storedSecond = storage.getString(DesktopVaultAuthManager.VAULT_PASSCODE_HASH_KEY, "")
        assertNotEquals("Salted PBKDF2 hashes must differ per call", storedFirst, storedSecond)

        manager.lockVault()
        assertFalse(manager.isVaultUnlocked.value)
        assertFalse(manager.unlockWithPasscode("999999"))
        assertFalse(manager.isVaultUnlocked.value)
        assertTrue(manager.unlockWithPasscode("432199"))
        assertTrue(manager.isVaultUnlocked.value)

        // Brute-force lockout after 5 consecutive failures
        manager.lockVault()
        repeat(5) {
            assertFalse(manager.unlockWithPasscode("000000"))
        }
        assertFalse("Expected passcode verification to be temporarily locked out", manager.unlockWithPasscode("432199"))
    }

    @Test
    fun legacySha256PasscodeUpgradesToPbkdf2OnVerify() {
        val storage = newStorage()
        val legacyHash = DesktopVaultAuthManager.sha256Hex("secret99")
        storage.putString(DesktopVaultAuthManager.VAULT_PASSCODE_HASH_KEY, legacyHash)

        val manager =
            DesktopVaultAuthManager(
                settingsStorage = storage,
                osAuthDetector = { false },
            )

        assertTrue(manager.isAuthConfigured())
        assertFalse(manager.isVaultUnlocked.value)
        assertFalse(manager.unlockWithPasscode("wrong"))
        assertEquals(legacyHash, storage.getString(DesktopVaultAuthManager.VAULT_PASSCODE_HASH_KEY, ""))

        assertTrue(manager.unlockWithPasscode("secret99"))
        assertTrue(manager.isVaultUnlocked.value)
        val upgraded = storage.getString(DesktopVaultAuthManager.VAULT_PASSCODE_HASH_KEY, "")
        assertTrue("Expected legacy SHA-256 hash to be migrated to PBKDF2", upgraded.startsWith("pbkdf2$"))
    }
}
