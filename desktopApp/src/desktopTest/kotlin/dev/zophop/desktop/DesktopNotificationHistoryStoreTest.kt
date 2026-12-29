package dev.zophop.desktop

import dev.zophop.plugin.p2p.CompanionNotificationPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopNotificationHistoryStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `extractOtpCode prefers explicit otp and otherwise detects keyword or numeric otp`() {
        assertEquals(
            "654321",
            DesktopNotificationHistoryStore.extractOtpCode(
                title = "Bank",
                body = "Your OTP is 111222",
                explicitOtp = "654321",
            ),
        )
        assertEquals(
            "482910",
            DesktopNotificationHistoryStore.extractOtpCode(
                title = "Login Alert",
                body = "Your verification code is 482910. Do not share it.",
            ),
        )
        assertEquals(
            "9012",
            DesktopNotificationHistoryStore.extractOtpCode(
                title = "SMS",
                body = "Use 9012 to sign in.",
            ),
        )
    }

    @Test
    fun `record persists across reload and supports read delete and clear`() {
        val dir = tempFolder.newFolder("history")
        val store = DesktopNotificationHistoryStore(dir)

        store.record(
            CompanionNotificationPayload(
                notificationId = "n-1",
                title = "Bank OTP",
                body = "Your OTP is 774411",
                workflowName = "SMS OTP",
                sourceDeviceName = "Pixel 9",
                timestampMs = 1_000L,
            ),
        )
        store.record(
            CompanionNotificationPayload(
                notificationId = "n-2",
                title = "Server Alert",
                body = "CPU at 95%",
                timestampMs = 2_000L,
            ),
        )

        assertEquals(2, store.unreadCount.value)
        assertEquals("n-2", store.notifications.value.first().id)
        assertEquals("774411", store.notifications.value.last().otpCode)

        val reloaded = DesktopNotificationHistoryStore(dir)
        assertEquals(2, reloaded.notifications.value.size)
        assertEquals(2, reloaded.unreadCount.value)

        reloaded.markRead("n-1")
        assertEquals(1, reloaded.unreadCount.value)
        assertTrue(reloaded.notifications.value.first { it.id == "n-1" }.isRead)
        assertFalse(reloaded.notifications.value.first { it.id == "n-2" }.isRead)

        reloaded.markAllRead()
        assertEquals(0, reloaded.unreadCount.value)

        reloaded.delete("n-1")
        assertEquals(1, reloaded.notifications.value.size)

        reloaded.clearAll()
        assertTrue(reloaded.notifications.value.isEmpty())
    }
}
