package dev.zophop.desktop

import dev.zophop.data.LiveLocationMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class DesktopCompanionSyncAndFeaturesTest {
    @Test
    fun profileImageStore_saveAndClearUpdateVersionAndResolvePath() {
        val tempDir = Files.createTempDirectory("zophop_profile_test").toFile()
        try {
            val initialVersion = DesktopProfileImageStore.imageVersion.value
            val fakeBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)

            val savedPath =
                DesktopProfileImageStore.savePeerImageBytes(
                    profileDir = tempDir,
                    peerId = "peer-avatar-1",
                    imageBytes = fakeBytes,
                    isCover = false,
                )
            assertTrue(savedPath.isNotBlank())
            assertTrue(DesktopProfileImageStore.imageVersion.value > initialVersion)
            assertEquals(
                savedPath,
                DesktopProfileImageStore.resolvePeerImagePath(tempDir, "peer-avatar-1", isCover = false),
            )
            assertEquals(
                "",
                DesktopProfileImageStore.resolvePeerImagePath(tempDir, "peer-avatar-1", isCover = true),
            )

            val afterSaveVersion = DesktopProfileImageStore.imageVersion.value
            DesktopProfileImageStore.clearPeerImages(tempDir, "peer-avatar-1", isCover = false)
            assertTrue(DesktopProfileImageStore.imageVersion.value > afterSaveVersion)
            assertEquals(
                "",
                DesktopProfileImageStore.resolvePeerImagePath(tempDir, "peer-avatar-1", isCover = false),
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun liveLocationSession_isEffectivelyActiveHandlesTimedStoppedAndAlwaysOn() {
        val now = 1_000_000L
        val activeTimed =
            DesktopLiveLocationSession(
                sessionId = "s1",
                chatId = "p2p:peer1",
                peerId = "peer1",
                isOutgoing = false,
                mode = LiveLocationMode.TIMED,
                isActive = true,
                expiresAtMs = now + 60_000L,
            )
        assertTrue(activeTimed.isEffectivelyActive(now))
        assertFalse(activeTimed.isEffectivelyActive(now + 60_001L))

        val stopped = activeTimed.copy(isActive = false)
        assertFalse(stopped.isEffectivelyActive(now))

        val alwaysOn =
            activeTimed.copy(
                mode = LiveLocationMode.ALWAYS,
                expiresAtMs = now - 10_000L,
            )
        assertTrue(alwaysOn.isEffectivelyActive(now))
    }

    @Test
    fun callMediaEngine_preferredVideoDevicePersistsAndClearsBlank() {
        val engine = DesktopCallMediaEngine()
        assertNull(engine.getPreferredVideoDeviceName())

        engine.setPreferredVideoDeviceName("FaceTime HD Camera")
        assertEquals("FaceTime HD Camera", engine.getPreferredVideoDeviceName())

        engine.setPreferredVideoDeviceName("   ")
        assertNull(engine.getPreferredVideoDeviceName())

        engine.setPreferredVideoDeviceName(null)
        assertNull(engine.getPreferredVideoDeviceName())
    }
}
