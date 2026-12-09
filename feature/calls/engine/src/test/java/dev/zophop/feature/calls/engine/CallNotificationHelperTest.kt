package dev.zophop.feature.calls.engine

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.feature.calls.domain.CallTransportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallNotificationHelperTest {
    @Test
    fun ensureChannels_createsIncomingOngoingAndMissedChannels() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        CallNotificationHelper.ensureChannels(context)

        val manager = context.getSystemService(NotificationManager::class.java)
        assertNotNull(manager.getNotificationChannel(CallNotificationHelper.CHANNEL_INCOMING_CALLS))
        assertNotNull(manager.getNotificationChannel(CallNotificationHelper.CHANNEL_ONGOING_CALLS))
        assertNotNull(manager.getNotificationChannel(CallNotificationHelper.CHANNEL_MISSED_CALLS))
    }

    @Test
    fun buildCallNotifications_configureCallCategoryAndOngoingFlags() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launchIntent = Intent("dev.zophop.TEST_CALL_UI")
        val state =
            CallSessionState(
                callId = "call-notif-1",
                peerId = "peer-1",
                peerName = "Alice",
                phase = CallPhase.INCOMING_RINGING,
            )

        val incoming = CallNotificationHelper.buildIncomingCallNotification(context, state, launchIntent)
        assertEquals(Notification.CATEGORY_CALL, incoming.category)
        assertNotNull(incoming.fullScreenIntent)
        assertTrue((incoming.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        val answerAction = incoming.actions?.firstOrNull { it.title?.toString() == "Answer" }
        assertNotNull(answerAction)
        assertTrue(answerAction?.actionIntent?.isActivity == true)

        val ongoing =
            CallNotificationHelper.buildOngoingCallNotification(
                context = context,
                peerName = "Alice",
                statusText = "Connected",
                isMuted = true,
                launchIntent = launchIntent,
            )
        assertEquals(Notification.CATEGORY_CALL, ongoing.category)
        assertTrue((ongoing.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals("Unmute", ongoing.actions.lastOrNull()?.title?.toString())
    }

    @Test
    fun statusLabelForState_returnsReadableStatuses() {
        assertEquals(
            "Connected",
            CallNotificationHelper.statusLabelForState(CallSessionState(phase = CallPhase.ACTIVE)),
        )
        assertEquals(
            "Connecting...",
            CallNotificationHelper.statusLabelForState(CallSessionState(phase = CallPhase.CONNECTING)),
        )
        assertEquals(
            "Ringing...",
            CallNotificationHelper.statusLabelForState(CallSessionState(phase = CallPhase.OUTGOING_RINGING)),
        )
    }

    @Test
    fun resolveTransportModeFromCandidates_mapsRelayStunVpnAndLan() {
        assertEquals(
            CallTransportMode.RELAY,
            WebRtcCallMediaEngine.resolveTransportModeFromCandidates("relay", "host", "https://192.168.1.5:8443"),
        )
        assertEquals(
            CallTransportMode.RELAY,
            WebRtcCallMediaEngine.resolveTransportModeFromCandidates("srflx", "relay", "https://192.168.1.5:8443"),
        )
        assertEquals(
            CallTransportMode.STUN,
            WebRtcCallMediaEngine.resolveTransportModeFromCandidates("srflx", "prflx", "https://192.168.1.5:8443"),
        )
        assertEquals(
            CallTransportMode.VPN,
            WebRtcCallMediaEngine.resolveTransportModeFromCandidates("host", "host", "https://100.88.1.10:8443"),
        )
        assertEquals(
            CallTransportMode.DIRECT_LAN,
            WebRtcCallMediaEngine.resolveTransportModeFromCandidates("host", "host", "https://192.168.1.5:8443"),
        )
    }
}
