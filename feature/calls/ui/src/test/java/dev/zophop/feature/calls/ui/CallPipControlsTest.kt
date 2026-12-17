package dev.zophop.feature.calls.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.feature.calls.domain.P2pCallMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallPipControlsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun activeVideoState(
        isMuted: Boolean = false,
        isLocalVideoEnabled: Boolean = true,
    ): CallSessionState =
        CallSessionState(
            callId = "call-1",
            peerId = "peer-1",
            peerName = "Alice",
            mediaType = P2pCallMediaType.VIDEO,
            phase = CallPhase.ACTIVE,
            isMuted = isMuted,
            isLocalVideoEnabled = isLocalVideoEnabled,
        )

    @Test
    fun buildRemoteActions_unmutedVideoOn_returnsMuteCameraOffAndEndCall() {
        val actions =
            CallPipActions.buildRemoteActions(
                context = context,
                state = activeVideoState(isMuted = false, isLocalVideoEnabled = true),
            )

        assertEquals(3, actions.size)
        assertEquals("Mute", actions[0].title.toString())
        assertEquals("Mute microphone", actions[0].contentDescription.toString())
        assertEquals(
            CallPipActions.ACTION_PIP_TOGGLE_MUTE,
            shadowOf(actions[0].actionIntent).savedIntent.action,
        )

        assertEquals("Camera off", actions[1].title.toString())
        assertEquals("Turn off camera", actions[1].contentDescription.toString())
        assertEquals(
            CallPipActions.ACTION_PIP_TOGGLE_VIDEO,
            shadowOf(actions[1].actionIntent).savedIntent.action,
        )

        assertEquals("End call", actions[2].title.toString())
        assertEquals("End call", actions[2].contentDescription.toString())
        assertEquals(
            CallPipActions.ACTION_PIP_END_CALL,
            shadowOf(actions[2].actionIntent).savedIntent.action,
        )
    }

    @Test
    fun buildRemoteActions_mutedVideoOff_returnsUnmuteCameraOnAndEndCall() {
        val actions =
            CallPipActions.buildRemoteActions(
                context = context,
                state = activeVideoState(isMuted = true, isLocalVideoEnabled = false),
            )

        assertEquals(3, actions.size)
        assertEquals("Unmute", actions[0].title.toString())
        assertEquals("Unmute microphone", actions[0].contentDescription.toString())
        assertEquals("Camera on", actions[1].title.toString())
        assertEquals("Turn on camera", actions[1].contentDescription.toString())
        assertEquals("End call", actions[2].title.toString())
    }

    @Test
    fun buildPictureInPictureParams_buildsWithActions() {
        val params =
            CallPipActions.buildPictureInPictureParams(
                context = context,
                state = activeVideoState(),
                autoEnterEnabled = true,
            )
        assertNotNull(params)
    }
}
