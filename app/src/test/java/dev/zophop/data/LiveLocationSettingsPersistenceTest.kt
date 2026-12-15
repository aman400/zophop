package dev.zophop.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LiveLocationSettingsPersistenceTest {
    @Test
    fun `EncryptedSettingsRepository persists MapLibre and Long-Term location settings`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = EncryptedSettingsRepository(context)
        val updated =
            repo.getSettings().copy(
                mapLibreStyleCredentialId = "maplibre-cred-1",
                mapLibreStyleUrl = "https://example.org/liberty.json",
                longTermLocationIdleMode = AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC,
                longTermLocationPeriodicMinutes = 60,
                longTermLocationMinDistanceMeters = 500,
            )
        repo.saveSettings(updated)

        val restored = repo.getSettings()
        assertEquals("maplibre-cred-1", restored.mapLibreStyleCredentialId)
        assertEquals("https://example.org/liberty.json", restored.mapLibreStyleUrl)
        assertEquals(AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC, restored.longTermLocationIdleMode)
        assertEquals(60, restored.longTermLocationPeriodicMinutes)
        assertEquals(500, restored.longTermLocationMinDistanceMeters)
    }

    @Test
    fun `EncryptedPeerLocationPolicyRepository persists and removes peer policies`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = EncryptedPeerLocationPolicyRepository(context)
        val policy =
            PeerLocationSharePolicy(
                peerId = "peer-xyz",
                mode = LiveLocationMode.ALWAYS,
                isApproximate = true,
                sessionId = "always-1",
            )
        repo.upsertPolicy(policy)
        assertEquals(policy, repo.getPolicy("peer-xyz"))

        repo.removePolicy("peer-xyz")
        assertNull(repo.getPolicy("peer-xyz"))
    }
}
