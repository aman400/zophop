package dev.zophop.feature.calls.engine

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import dev.zophop.feature.calls.domain.CallEndReason
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.feature.calls.domain.CallTransportMode
import dev.zophop.feature.calls.domain.P2pCallMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallNotificationHelperTest {
    @Test
    fun ensureChannels_createsIncomingOngoingAndMissedChannels() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            android.app.NotificationChannel("zophop_calls_incoming", "Legacy Incoming", NotificationManager.IMPORTANCE_HIGH),
        )

        CallNotificationHelper.ensureChannels(context)

        val incomingChannel = manager.getNotificationChannel(CallNotificationHelper.CHANNEL_INCOMING_CALLS)
        assertNotNull(incomingChannel)
        assertEquals(null, incomingChannel?.sound)
        assertFalse(incomingChannel?.shouldVibrate() ?: true)
        assertEquals(null, manager.getNotificationChannel("zophop_calls_incoming"))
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
        assertEquals(
            "Incoming video call",
            CallNotificationHelper.statusLabelForState(
                CallSessionState(phase = CallPhase.INCOMING_RINGING, mediaType = P2pCallMediaType.VIDEO),
            ),
        )
        assertEquals(
            "Encrypted video call",
            CallNotificationHelper.statusLabelForState(
                CallSessionState(phase = CallPhase.ENDED, mediaType = P2pCallMediaType.VIDEO),
            ),
        )
    }

    @Test
    fun videoCallMissedAndOngoingNotifications_useVideoCopy() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val state =
            CallSessionState(
                callId = "video-missed-1",
                peerId = "peer-1",
                peerName = "Alice",
                mediaType = P2pCallMediaType.VIDEO,
                phase = CallPhase.ENDED,
            )

        CallNotificationHelper.postMissedCallNotification(context, state)
        val manager = shadowOf(context.getSystemService(NotificationManager::class.java))
        val missedNotification = manager.allNotifications.lastOrNull()
        assertNotNull(missedNotification)
        assertEquals(
            "Missed video call",
            missedNotification?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
        )

        val ongoingVideo =
            CallNotificationHelper.buildOngoingCallNotification(
                context = context,
                peerName = "Alice",
                statusText = "",
                isMuted = false,
                launchIntent = Intent("dev.zophop.TEST_CALL_UI"),
                isVideo = true,
            )
        assertEquals(
            "Encrypted video call",
            ongoingVideo.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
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

    @Test
    fun incomingCallRinging_acquiresCpuAndScreenWakeLocksAndReleasesOnEnd() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launcher =
            object : CallScreenLauncher {
                override fun createLaunchIntent(context: Context): Intent =
                    Intent("dev.zophop.TEST_CALL_UI").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
                    }

                override fun launchCallScreen(context: Context) = Unit
            }
        val notifier = AndroidCallNotifier(context, launcher)
        val state =
            CallSessionState(
                callId = "call-wake-1",
                peerId = "peer-wake",
                peerName = "Bob Locked",
                phase = CallPhase.INCOMING_RINGING,
            )

        notifier.onIncomingCallRinging(state)

        val latestWakeLock = org.robolectric.shadows.ShadowPowerManager.getLatestWakeLock()
        assertNotNull(latestWakeLock)
        assertTrue(latestWakeLock.isHeld)
        val notifManager = shadowOf(context.getSystemService(NotificationManager::class.java))
        val posted = notifManager.getNotification(CallNotificationHelper.INCOMING_NOTIFICATION_ID)
        assertNotNull(posted)
        assertNotNull(posted?.fullScreenIntent)
        val fsiIntent = shadowOf(posted?.fullScreenIntent).savedIntent
        assertTrue((fsiIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((fsiIntent.flags and Intent.FLAG_ACTIVITY_NO_USER_ACTION) != 0)
        assertEquals("Bob Locked", posted?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString())

        notifier.onCallEnded(state.copy(phase = CallPhase.ENDED, endReason = CallEndReason.MISSED))
        assertFalse(latestWakeLock.isHeld)
    }
}
