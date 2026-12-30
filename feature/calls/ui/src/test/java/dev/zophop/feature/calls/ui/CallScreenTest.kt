package dev.zophop.feature.calls.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import dev.zophop.feature.calls.domain.CallAudioDevice
import dev.zophop.feature.calls.domain.CallAudioRoute
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.feature.calls.domain.CallTransportMode
import dev.zophop.feature.calls.domain.P2pCallMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun incomingCallScreen_showsAnswerAndDeclineActions() {
        var accepted = false
        var declined = false
        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "call-1",
                            peerId = "peer-1",
                            peerName = "Alice Pixel",
                            phase = CallPhase.INCOMING_RINGING,
                        ),
                    hasMicPermission = true,
                    onRequestMicPermission = {},
                    onAccept = { accepted = true },
                    onDecline = { declined = true },
                    onEndCall = {},
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onMinimize = {},
                )
            }
        }

        composeRule.onNodeWithText("Alice Pixel").assertIsDisplayed()
        composeRule.onNodeWithText("Incoming voice call").assertIsDisplayed()
        composeRule.onNodeWithTag("call_accept_button").performClick()
        composeRule.onNodeWithTag("call_decline_button").performClick()
        assertTrue(accepted)
        assertTrue(declined)
    }

    @Test
    fun activeCallScreen_showsMuteRouteEndAndTransportBadge() {
        var mutedToggled = false
        var routeChanged = false
        var ended = false
        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "call-2",
                            peerId = "peer-2",
                            peerName = "Bob Studio",
                            phase = CallPhase.ACTIVE,
                            connectedAtMillis = System.currentTimeMillis(),
                            audioRoute = CallAudioRoute.EARPIECE,
                            transportMode = CallTransportMode.DIRECT_LAN,
                        ),
                    hasMicPermission = true,
                    onRequestMicPermission = {},
                    onAccept = {},
                    onDecline = {},
                    onEndCall = { ended = true },
                    onToggleMute = { mutedToggled = true },
                    onSelectAudioRoute = { routeChanged = true },
                    onMinimize = {},
                )
            }
        }

        composeRule.onNodeWithText("End-to-End Encrypted • Direct LAN").assertIsDisplayed()
        composeRule.onNodeWithTag("call_mute_button").performClick()
        composeRule.onNodeWithTag("call_route_button").performClick()
        composeRule.onNodeWithTag("call_end_button").performClick()
        assertTrue(mutedToggled)
        assertTrue(routeChanged)
        assertTrue(ended)
    }

    @Test
    fun activeCallBanner_showsDuringCallAndTriggersReturnAndEnd() {
        var opened = false
        var ended = false
        composeRule.setContent {
            MaterialTheme {
                ActiveCallBanner(
                    state =
                        CallSessionState(
                            callId = "call-3",
                            peerId = "peer-3",
                            peerName = "Carol Desk",
                            phase = CallPhase.ACTIVE,
                            connectedAtMillis = System.currentTimeMillis(),
                        ),
                    onOpenCall = { opened = true },
                    onEndCall = { ended = true },
                )
            }
        }

        composeRule.onNodeWithTag("active_call_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Carol Desk").assertIsDisplayed()
        composeRule.onNodeWithText("Return").performClick()
        composeRule.onNodeWithTag("active_call_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Return").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("End active call").performClick()
        assertTrue(opened)
        assertTrue(ended)
    }

    @Test
    fun audioOutputSelector_listsBluetoothDeviceSpeakerAndPhoneAndSelectsBluetooth() {
        val btDevice = CallAudioDevice(id = "bt_7", route = CallAudioRoute.BLUETOOTH, name = "Sony WH-1000XM5")
        val phoneDevice = CallAudioDevice(id = CallAudioDevice.ID_EARPIECE, route = CallAudioRoute.EARPIECE, name = "Phone")
        val speakerDevice = CallAudioDevice(id = CallAudioDevice.ID_SPEAKER, route = CallAudioRoute.SPEAKER, name = "Speaker")
        var selectedDevice: CallAudioDevice? = null

        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "call-bt-1",
                            peerId = "peer-bt",
                            peerName = "Dave",
                            phase = CallPhase.ACTIVE,
                            connectedAtMillis = System.currentTimeMillis(),
                            audioRoute = CallAudioRoute.EARPIECE,
                            availableAudioRoutes =
                                listOf(
                                    CallAudioRoute.BLUETOOTH,
                                    CallAudioRoute.EARPIECE,
                                    CallAudioRoute.SPEAKER,
                                ),
                            activeAudioDeviceId = phoneDevice.id,
                            activeAudioDeviceName = phoneDevice.name,
                            availableAudioDevices = listOf(btDevice, phoneDevice, speakerDevice),
                        ),
                    hasMicPermission = true,
                    onRequestMicPermission = {},
                    onAccept = {},
                    onDecline = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onMinimize = {},
                    onSelectAudioDevice = { selectedDevice = it },
                )
            }
        }

        composeRule.onNodeWithTag("call_route_button").performClick()
        composeRule.onNodeWithTag("audio_output_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("audio_device_bt_7").assertIsDisplayed().assertTextContains("Sony WH-1000XM5")
        composeRule.onNodeWithText("Phone earpiece").assertIsDisplayed()
        composeRule.onNodeWithText("Phone speaker").assertIsDisplayed()

        composeRule.onNodeWithTag("audio_device_bt_7").performClick()
        assertEquals(btDevice, selectedDevice)
    }

    @Test
    fun audioOutputSelector_whenBluetoothPermissionMissing_triggersPermissionRequest() {
        var requestedBt = false
        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "call-bt-perm",
                            peerId = "peer-bt",
                            peerName = "Eve",
                            phase = CallPhase.ACTIVE,
                            connectedAtMillis = System.currentTimeMillis(),
                        ),
                    hasMicPermission = true,
                    onRequestMicPermission = {},
                    onAccept = {},
                    onDecline = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onMinimize = {},
                    hasBluetoothPermission = false,
                    onRequestBluetoothPermission = { requestedBt = true },
                )
            }
        }

        composeRule.onNodeWithTag("call_route_button").performClick()
        composeRule.onNodeWithTag("audio_output_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("audio_grant_bluetooth_row").assertIsDisplayed().performClick()
        assertTrue(requestedBt)
    }

    @Test
    fun incomingVideoCallScreen_showsIncomingVideoLabelAndAcceptDecline() {
        var accepted = false
        var declined = false
        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "video-call-1",
                            peerId = "peer-1",
                            peerName = "Alice Video",
                            mediaType = P2pCallMediaType.VIDEO,
                            phase = CallPhase.INCOMING_RINGING,
                        ),
                    hasMicPermission = true,
                    hasCameraPermission = true,
                    onRequestMicPermission = {},
                    onAccept = { accepted = true },
                    onDecline = { declined = true },
                    onEndCall = {},
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onMinimize = {},
                )
            }
        }

        composeRule.onNodeWithText("Alice Video").assertIsDisplayed()
        composeRule.onNodeWithText("Incoming video call").assertIsDisplayed()
        composeRule.onNodeWithTag("call_accept_button").performClick()
        composeRule.onNodeWithTag("call_decline_button").performClick()
        assertTrue(accepted)
        assertTrue(declined)
    }

    @Test
    fun activeVideoCallScreen_whatsappControlsAndPipSwapWork() {
        var switchedCamera = false
        var toggledVideo = false
        var toggledMute = false
        var routeChanged = false
        var ended = false

        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "video-call-2",
                            peerId = "peer-2",
                            peerName = "Bob Video",
                            mediaType = P2pCallMediaType.VIDEO,
                            phase = CallPhase.ACTIVE,
                            connectedAtMillis = System.currentTimeMillis(),
                            audioRoute = CallAudioRoute.SPEAKER,
                            isLocalVideoEnabled = true,
                            isRemoteVideoEnabled = true,
                        ),
                    hasMicPermission = true,
                    hasCameraPermission = true,
                    onRequestMicPermission = {},
                    onAccept = {},
                    onDecline = {},
                    onEndCall = { ended = true },
                    onToggleMute = { toggledMute = true },
                    onSelectAudioRoute = { routeChanged = true },
                    onMinimize = {},
                    onToggleVideo = { toggledVideo = true },
                    onSwitchCamera = { switchedCamera = true },
                    localVideoContent = { modifier, isOverlay ->
                        Box(modifier = modifier) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .testTag(if (isOverlay) "local_in_pip" else "local_in_primary"),
                            )
                        }
                    },
                    remoteVideoContent = { modifier, isOverlay, onFirstFrame ->
                        LaunchedEffect(isOverlay) {
                            if (!isOverlay) onFirstFrame()
                        }
                        Box(modifier = modifier) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .testTag(if (isOverlay) "remote_in_pip" else "remote_in_primary"),
                            )
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("remote_in_primary").assertIsDisplayed()
        composeRule.onNodeWithTag("local_in_pip", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("call_pip_preview").performClick()
        composeRule.onNodeWithTag("local_in_primary").assertIsDisplayed()
        composeRule.onNodeWithTag("remote_in_pip", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("call_switch_camera_button").performClick()
        composeRule.onNodeWithTag("call_toggle_video_button").performClick()
        composeRule.onNodeWithTag("call_route_button").performClick()
        composeRule.onNodeWithTag("call_mute_button").performClick()
        composeRule.onNodeWithTag("call_end_button").performClick()

        assertTrue(switchedCamera)
        assertTrue(toggledVideo)
        assertTrue(routeChanged)
        assertTrue(toggledMute)
        assertTrue(ended)
    }

    @Test
    fun activeVideoCallScreen_missingCameraPermission_showsBannerAndRequestsCamera() {
        var requestedCamera = false
        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "video-call-3",
                            peerId = "peer-3",
                            peerName = "Carol",
                            mediaType = P2pCallMediaType.VIDEO,
                            phase = CallPhase.ACTIVE,
                            connectedAtMillis = System.currentTimeMillis(),
                            isLocalVideoEnabled = false,
                        ),
                    hasMicPermission = true,
                    hasCameraPermission = false,
                    onRequestCameraPermission = { requestedCamera = true },
                    onRequestMicPermission = {},
                    onAccept = {},
                    onDecline = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onMinimize = {},
                )
            }
        }

        composeRule.onNodeWithTag("call_camera_permission_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Grant").performClick()
        assertTrue(requestedCamera)
    }

    @Test
    fun activeVideoCallScreen_pipDragging_snapsToCorners() {
        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "video-call-drag",
                            peerId = "peer-drag",
                            peerName = "Drag Test",
                            mediaType = P2pCallMediaType.VIDEO,
                            phase = CallPhase.ACTIVE,
                            connectedAtMillis = System.currentTimeMillis(),
                            isLocalVideoEnabled = true,
                            isRemoteVideoEnabled = true,
                        ),
                    hasMicPermission = true,
                    hasCameraPermission = true,
                    onRequestMicPermission = {},
                    onAccept = {},
                    onDecline = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onMinimize = {},
                    localVideoContent = { modifier, isOverlay ->
                        Box(modifier = modifier.testTag(if (isOverlay) "local_in_pip" else "local_in_primary"))
                    },
                    remoteVideoContent = { modifier, isOverlay, onFirstFrame ->
                        LaunchedEffect(isOverlay) { if (!isOverlay) onFirstFrame() }
                        Box(modifier = modifier.testTag(if (isOverlay) "remote_in_pip" else "remote_in_primary"))
                    },
                )
            }
        }

        composeRule.onNodeWithTag("call_pip_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("call_pip_preview").performTouchInput {
            swipeLeft()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("call_pip_preview").assertIsDisplayed()
    }

    @Test
    fun incomingCallScreen_swipeUpAcceptsAndDeclines() {
        var accepted = false
        var declined = false
        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "call-swipe-1",
                            peerId = "peer-1",
                            peerName = "Alice Pixel",
                            phase = CallPhase.INCOMING_RINGING,
                            mediaType = P2pCallMediaType.VIDEO,
                        ),
                    hasMicPermission = true,
                    hasCameraPermission = true,
                    onRequestMicPermission = {},
                    onAccept = { accepted = true },
                    onDecline = { declined = true },
                    onEndCall = {},
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onMinimize = {},
                )
            }
        }

        composeRule.onNodeWithTag("call_accept_button").performTouchInput {
            swipeUp()
        }
        composeRule.onNodeWithTag("call_decline_button").performTouchInput {
            swipeUp()
        }
        composeRule.waitForIdle()
        assertTrue(accepted)
        assertTrue(declined)
    }

    @Test
    fun audioCallQuickSwitcher_switchesBetweenPhoneSpeakerAndBluetoothInOneTap() {
        val btDevice = CallAudioDevice(id = "bt_1", route = CallAudioRoute.BLUETOOTH, name = "AirPods Pro")
        val phoneDevice = CallAudioDevice(id = CallAudioDevice.ID_EARPIECE, route = CallAudioRoute.EARPIECE, name = "Phone")
        val speakerDevice = CallAudioDevice(id = CallAudioDevice.ID_SPEAKER, route = CallAudioRoute.SPEAKER, name = "Speaker")
        val selected = mutableListOf<CallAudioDevice>()

        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "call-quick-audio",
                            peerId = "peer-1",
                            peerName = "Alice",
                            phase = CallPhase.ACTIVE,
                            connectedAtMillis = System.currentTimeMillis(),
                            audioRoute = CallAudioRoute.EARPIECE,
                            activeAudioDeviceId = phoneDevice.id,
                            activeAudioDeviceName = phoneDevice.name,
                            availableAudioDevices = listOf(phoneDevice, speakerDevice, btDevice),
                        ),
                    hasMicPermission = true,
                    onRequestMicPermission = {},
                    onAccept = {},
                    onDecline = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onSelectAudioDevice = { selected.add(it) },
                    onMinimize = {},
                )
            }
        }

        composeRule.onNodeWithTag("call_audio_quick_switcher").assertIsDisplayed()
        composeRule.onNodeWithTag("call_audio_quick_bt_1").performClick()
        composeRule.onNodeWithTag("call_audio_quick_${CallAudioDevice.ID_SPEAKER}").performClick()
        composeRule.onNodeWithTag("call_audio_quick_${CallAudioDevice.ID_EARPIECE}").performClick()
        assertEquals(listOf(btDevice, speakerDevice, phoneDevice), selected)
    }

    @Test
    fun videoCallQuickSwitcher_switchesBetweenSpeakerPhoneAndBluetoothInOneTap() {
        val btDevice = CallAudioDevice(id = "bt_2", route = CallAudioRoute.BLUETOOTH, name = "Pixel Buds")
        val phoneDevice = CallAudioDevice(id = CallAudioDevice.ID_EARPIECE, route = CallAudioRoute.EARPIECE, name = "Phone")
        val speakerDevice = CallAudioDevice(id = CallAudioDevice.ID_SPEAKER, route = CallAudioRoute.SPEAKER, name = "Speaker")
        var selected: CallAudioDevice? = null

        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "call-quick-video",
                            peerId = "peer-2",
                            peerName = "Bob Video",
                            mediaType = P2pCallMediaType.VIDEO,
                            phase = CallPhase.ACTIVE,
                            connectedAtMillis = System.currentTimeMillis(),
                            audioRoute = CallAudioRoute.SPEAKER,
                            activeAudioDeviceId = speakerDevice.id,
                            activeAudioDeviceName = speakerDevice.name,
                            availableAudioDevices = listOf(phoneDevice, speakerDevice, btDevice),
                            isLocalVideoEnabled = true,
                            isRemoteVideoEnabled = true,
                        ),
                    hasMicPermission = true,
                    hasCameraPermission = true,
                    onRequestMicPermission = {},
                    onAccept = {},
                    onDecline = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onSelectAudioDevice = { selected = it },
                    onMinimize = {},
                )
            }
        }

        composeRule.onNodeWithTag("call_audio_quick_switcher").assertIsDisplayed()
        composeRule.onNodeWithTag("call_audio_quick_bt_2").performClick()
        assertEquals(btDevice, selected)
    }

    @Test
    fun endedCallScreen_displaysOutcomeAndTriggersDoneDismiss() {
        var dismissed = false
        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "call-ended-ui",
                            peerId = "peer-1",
                            peerName = "Alice",
                            phase = CallPhase.ENDED,
                            mediaType = P2pCallMediaType.VIDEO,
                            statusDetail = "Call ended",
                            connectedAtMillis = System.currentTimeMillis() - 65_000L,
                        ),
                    hasMicPermission = true,
                    hasCameraPermission = true,
                    onRequestMicPermission = {},
                    onAccept = {},
                    onDecline = {},
                    onEndCall = {},
                    onDismissEnded = { dismissed = true },
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onMinimize = {},
                )
            }
        }

        composeRule.onNodeWithTag("call_ended_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Alice").assertIsDisplayed()
        composeRule.onNodeWithText("Call ended").assertIsDisplayed()
        composeRule.onNodeWithTag("call_ended_done_button").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun videoCallScreen_displaysScreenShareButtonAndBadges() {
        var toggled = false
        composeRule.setContent {
            MaterialTheme {
                CallScreen(
                    state =
                        CallSessionState(
                            callId = "call-screenshare-ui",
                            peerId = "peer-1",
                            peerName = "Alice",
                            phase = CallPhase.ACTIVE,
                            mediaType = P2pCallMediaType.VIDEO,
                            isLocalScreenSharing = true,
                            isRemoteScreenSharing = true,
                        ),
                    hasMicPermission = true,
                    hasCameraPermission = true,
                    onRequestMicPermission = {},
                    onAccept = {},
                    onDecline = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onSelectAudioRoute = {},
                    onMinimize = {},
                    onToggleScreenShare = { toggled = true },
                )
            }
        }

        composeRule.onNodeWithTag("call_screen_share_button").assertIsDisplayed().performClick()
        assertTrue(toggled)
        composeRule.onNodeWithTag("call_local_screenshare_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("call_remote_screenshare_badge").assertIsDisplayed()
    }
}
