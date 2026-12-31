package dev.zophop.feature.calls.domain

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CallCoordinatorTest {
    @Test
    fun outgoingCall_answerConnectAndHangup_logsCompletedCall() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            var now = 100_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall(
                peerId = "peer-remote",
                peerName = "Alice",
                chatId = "alice",
            )
            runCurrent()

            assertEquals(CallPhase.OUTGOING_RINGING, coordinator.sessionState.value.phase)
            val invite = bridge.sentSignals.last().second
            assertEquals(P2pCallSignalType.INVITE, invite.type)
            assertEquals("fake-offer-sdp", invite.sdp)

            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Alice",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = invite.callId,
                        type = P2pCallSignalType.ANSWER,
                        sdp = "fake-answer-sdp",
                        sentAt = now,
                    ),
            )
            runCurrent()
            assertEquals("fake-answer-sdp", media.lastRemoteAnswer)

            media.simulateConnected(CallTransportMode.DIRECT_LAN)
            runCurrent()
            assertEquals(CallPhase.ACTIVE, coordinator.sessionState.value.phase)
            assertEquals(CallTransportMode.DIRECT_LAN, coordinator.sessionState.value.transportMode)

            now += 15_000L
            coordinator.endCall()
            runCurrent()

            assertEquals(CallPhase.ENDED, coordinator.sessionState.value.phase)
            assertEquals(P2pCallSignalType.HANGUP, bridge.sentSignals.last().second.type)
            assertEquals(1, bridge.loggedCalls.size)
            assertEquals(CallEndReason.COMPLETED, bridge.loggedCalls.first().outcome)
            assertEquals(15L, bridge.loggedCalls.first().durationSeconds)
        }

    @Test
    fun incomingInvite_staleTimestamp_logsMissedWithoutRinging() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 200_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Bob",
                envelopeTimestamp = now - 60_000L,
                packet =
                    P2pCallSignalPacket(
                        callId = "stale-call-1",
                        type = P2pCallSignalType.INVITE,
                        sdp = "offer",
                        sentAt = now - 60_000L,
                    ),
            )
            runCurrent()

            assertEquals(CallPhase.IDLE, coordinator.sessionState.value.phase)
            assertEquals(0, notifier.incomingCount)
            assertEquals(1, bridge.loggedCalls.size)
            assertEquals(CallEndReason.MISSED, bridge.loggedCalls.first().outcome)
        }

    @Test
    fun incomingCall_acceptAndRejectFlow_updatesStateAndSignals() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 300_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Carol",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = "call-123",
                        type = P2pCallSignalType.INVITE,
                        sdp = "remote-offer",
                        sentAt = now,
                    ),
            )
            runCurrent()

            assertEquals(CallPhase.INCOMING_RINGING, coordinator.sessionState.value.phase)
            assertEquals(1, notifier.incomingCount)
            assertEquals(P2pCallSignalType.RINGING, bridge.sentSignals.first().second.type)

            coordinator.acceptIncomingCall()
            runCurrent()
            assertEquals("remote-offer", media.lastRemoteOffer)
            assertTrue(
                bridge.sentSignals.any {
                    it.second.type == P2pCallSignalType.ANSWER && it.second.sdp == "fake-answer-sdp"
                },
            )
        }

    @Test
    fun outgoingCall_unansweredAfterRingTimeout_logsTimeoutAndResets() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 350_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall("peer-remote", "Alice", "alice")
            runCurrent()
            assertEquals(CallPhase.OUTGOING_RINGING, coordinator.sessionState.value.phase)

            advanceTimeBy(CallCoordinator.RING_TIMEOUT_MS + 1L)
            runCurrent()
            assertEquals(CallPhase.ENDED, coordinator.sessionState.value.phase)
            assertEquals(CallEndReason.TIMEOUT, coordinator.sessionState.value.endReason)
            assertEquals(1, bridge.loggedCalls.size)
            assertEquals(CallEndReason.TIMEOUT, bridge.loggedCalls.first().outcome)
        }

    @Test
    fun glareResolution_higherLocalPeerYieldsToLowerRemotePeer() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 400_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-z")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall("peer-a", "Alice", "alice")
            runCurrent()
            assertEquals(CallPhase.OUTGOING_RINGING, coordinator.sessionState.value.phase)

            coordinator.onInboundSignal(
                senderPeerId = "peer-a",
                senderName = "Alice",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = "incoming-win-call",
                        type = P2pCallSignalType.INVITE,
                        sdp = "alice-offer",
                        sentAt = now,
                    ),
            )
            runCurrent()

            assertEquals(CallPhase.INCOMING_RINGING, coordinator.sessionState.value.phase)
            assertEquals("incoming-win-call", coordinator.sessionState.value.callId)
        }

    @Test
    fun selectAudioDevice_switchesBetweenBluetoothSpeakerAndPhone() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 500_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall("peer-remote", "Alice", "alice")
            runCurrent()

            val btDevice = CallAudioDevice(id = "bt_1", route = CallAudioRoute.BLUETOOTH, name = "Pixel Buds Pro")
            val phoneDevice = CallAudioDevice(id = CallAudioDevice.ID_EARPIECE, route = CallAudioRoute.EARPIECE, name = "Phone")
            val speakerDevice = CallAudioDevice(id = CallAudioDevice.ID_SPEAKER, route = CallAudioRoute.SPEAKER, name = "Speaker")
            val allDevices = listOf(btDevice, phoneDevice, speakerDevice)

            media.simulateAudioRouteChanged(
                activeRoute = CallAudioRoute.BLUETOOTH,
                availableRoutes = listOf(CallAudioRoute.BLUETOOTH, CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
                activeDevice = btDevice,
                availableDevices = allDevices,
            )
            runCurrent()

            assertEquals(CallAudioRoute.BLUETOOTH, coordinator.sessionState.value.audioRoute)
            assertEquals("Pixel Buds Pro", coordinator.sessionState.value.activeAudioDeviceName)
            assertEquals(3, coordinator.sessionState.value.availableAudioDevices.size)

            coordinator.selectAudioDevice(speakerDevice)
            runCurrent()
            assertEquals(CallAudioRoute.SPEAKER, coordinator.sessionState.value.audioRoute)
            assertEquals(CallAudioDevice.ID_SPEAKER, coordinator.sessionState.value.activeAudioDeviceId)
            assertEquals(speakerDevice, media.lastSelectedDevice)

            coordinator.selectAudioDevice(phoneDevice)
            runCurrent()
            assertEquals(CallAudioRoute.EARPIECE, coordinator.sessionState.value.audioRoute)
            assertEquals("Phone", coordinator.sessionState.value.activeAudioDeviceName)
            assertEquals(phoneDevice, media.lastSelectedDevice)
        }

    @Test
    fun outgoingCall_initialInviteFails_sendsWakePingAndRetriesWithIceConfig() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 600_000L
            val iceConfig =
                CallIceConfig(
                    iceServers = listOf(CallIceServer(urls = listOf("stun:stun.l.google.com:19302"))),
                    forceRelay = false,
                )
            val bridge =
                FakeCallTransportBridge(
                    localPeerId = "peer-local",
                    iceConfig = iceConfig,
                    failNextInvites = 1,
                    wakePingSuccess = true,
                )
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall("peer-remote", "Alice", "alice")
            runCurrent()

            assertEquals(1, bridge.wakePingsSent.size)
            assertEquals("Waking peer...", coordinator.sessionState.value.statusDetail)
            assertEquals(iceConfig, media.lastIceConfig)

            advanceTimeBy(CallCoordinator.WAKE_RETRY_DELAY_MS + 1L)
            runCurrent()

            assertEquals(CallPhase.OUTGOING_RINGING, coordinator.sessionState.value.phase)
            assertEquals("Ringing...", coordinator.sessionState.value.statusDetail)
            assertEquals(2, bridge.sentSignals.count { it.second.type == P2pCallSignalType.INVITE })
        }

    @Test
    fun activeCall_iceRestartRequested_renegotiatesAndResumesActive() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 700_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            connectOutgoingCall(coordinator, bridge, media, now)

            media.simulateIceRestartRequested("Connection interrupted")
            runCurrent()

            assertEquals(CallPhase.RECONNECTING, coordinator.sessionState.value.phase)
            assertEquals("Reconnecting...", coordinator.sessionState.value.statusDetail)
            val reconnectOffer =
                bridge.sentSignals.lastOrNull { it.second.type == P2pCallSignalType.RECONNECT_OFFER }?.second
            assertEquals("fake-ice-restart-offer-sdp", reconnectOffer?.sdp)

            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Alice",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = coordinator.sessionState.value.callId,
                        type = P2pCallSignalType.RECONNECT_ANSWER,
                        sdp = "fake-ice-restart-answer-sdp",
                        sentAt = now,
                    ),
            )
            runCurrent()
            assertEquals("fake-ice-restart-answer-sdp", media.lastIceRestartAnswer)

            media.simulateConnected(CallTransportMode.RELAY)
            runCurrent()
            assertEquals(CallPhase.ACTIVE, coordinator.sessionState.value.phase)
            assertEquals(CallTransportMode.RELAY, coordinator.sessionState.value.transportMode)
            assertEquals("", coordinator.sessionState.value.statusDetail)
        }

    @Test
    fun activeCall_networkChanged_refreshesEndpointsAndTriggersIceRestart() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 750_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            connectOutgoingCall(coordinator, bridge, media, now)

            media.simulateNetworkChanged()
            runCurrent()
            assertEquals(1, bridge.networkRefreshCount)
            assertEquals(CallPhase.RECONNECTING, coordinator.sessionState.value.phase)

            advanceTimeBy(CallCoordinator.NETWORK_CHANGE_DEBOUNCE_MS + 1L)
            runCurrent()
            assertEquals(1, bridge.sentSignals.count { it.second.type == P2pCallSignalType.RECONNECT_OFFER })

            media.simulateConnected(CallTransportMode.STUN)
            runCurrent()
            assertEquals(CallPhase.ACTIVE, coordinator.sessionState.value.phase)
            assertEquals(CallTransportMode.STUN, coordinator.sessionState.value.transportMode)
        }

    @Test
    fun activeCall_simultaneousReconnectOffers_glareYieldsForHigherLocalPeer() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 800_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-z")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            connectOutgoingCall(coordinator, bridge, media, now, peerId = "peer-a")

            media.simulateIceRestartRequested("Both switched")
            runCurrent()
            assertEquals(1, bridge.sentSignals.count { it.second.type == P2pCallSignalType.RECONNECT_OFFER })

            coordinator.onInboundSignal(
                senderPeerId = "peer-a",
                senderName = "Alice",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = coordinator.sessionState.value.callId,
                        type = P2pCallSignalType.RECONNECT_OFFER,
                        sdp = "remote-ice-restart-offer",
                        sentAt = now,
                    ),
            )
            runCurrent()

            assertEquals("remote-ice-restart-offer", media.lastRemoteReconnectOffer)
            assertTrue(
                bridge.sentSignals.any {
                    it.second.type == P2pCallSignalType.RECONNECT_ANSWER &&
                        it.second.sdp == "fake-ice-restart-answer-sdp"
                },
            )
        }

    @Test
    fun activeCall_reconnectingTimeout_endsCallAndLogsDuration() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            var now = 850_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            connectOutgoingCall(coordinator, bridge, media, now)

            now += 20_000L
            media.simulateReconnecting()
            runCurrent()
            assertEquals(CallPhase.RECONNECTING, coordinator.sessionState.value.phase)

            advanceTimeBy(CallCoordinator.DISCONNECT_ICE_RESTART_DELAY_MS + 1L)
            runCurrent()
            assertEquals(1, bridge.sentSignals.count { it.second.type == P2pCallSignalType.RECONNECT_OFFER })

            val remainingToTimeout =
                CallCoordinator.RECONNECT_TIMEOUT_MS - CallCoordinator.DISCONNECT_ICE_RESTART_DELAY_MS
            advanceTimeBy(remainingToTimeout)
            runCurrent()

            assertEquals(CallPhase.ENDED, coordinator.sessionState.value.phase)
            assertEquals(CallEndReason.FAILED, coordinator.sessionState.value.endReason)
            assertEquals("Connection lost", coordinator.sessionState.value.statusDetail)
            assertEquals(1, bridge.loggedCalls.size)
            assertEquals(CallEndReason.FAILED, bridge.loggedCalls.first().outcome)
            assertEquals(20L, bridge.loggedCalls.first().durationSeconds)
        }

    @Test
    fun activeCall_iceRestartSignalTransientFailure_retriesAndRecovers() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 900_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local", failNextMidCallSignals = 1)
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            connectOutgoingCall(coordinator, bridge, media, now)

            media.simulateIceRestartRequested("Brief drop")
            runCurrent()
            assertEquals(1, bridge.sentSignals.count { it.second.type == P2pCallSignalType.RECONNECT_OFFER })

            advanceTimeBy(1_000L)
            runCurrent()
            assertEquals(2, bridge.sentSignals.count { it.second.type == P2pCallSignalType.RECONNECT_OFFER })
        }

    @Test
    fun outgoingCall_cancelWhileInviteInFlight_endsImmediatelyAndSendsHangup() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 950_000L
            val inviteGate = CompletableDeferred<Result<String>>()
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local", inviteGate = inviteGate)
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall("peer-remote", "Alice", "alice")
            runCurrent()
            assertEquals(CallPhase.OUTGOING_RINGING, coordinator.sessionState.value.phase)

            // User cancels while INVITE network send is still suspended
            coordinator.endCall()
            runCurrent()
            assertEquals(CallPhase.ENDED, coordinator.sessionState.value.phase)
            assertEquals(CallEndReason.CANCELED, coordinator.sessionState.value.endReason)

            // Complete in-flight INVITE; CallCoordinator must still notify callee with HANGUP
            inviteGate.complete(Result.success("https://192.168.1.50:8443"))
            runCurrent()
            assertTrue(bridge.sentSignals.any { it.second.type == P2pCallSignalType.HANGUP })
        }

    @Test
    fun outgoingCall_localIceBufferedUntilInviteDelivered() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 960_000L
            val inviteGate = CompletableDeferred<Result<String>>()
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local", inviteGate = inviteGate)
            val media = FakeCallMediaEngine(emitIceDuringCreateOffer = true)
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall("peer-remote", "Alice", "alice")
            runCurrent()

            // Before INVITE completes, ICE candidate must NOT be sent yet
            assertEquals(0, bridge.sentSignals.count { it.second.type == P2pCallSignalType.ICE })

            inviteGate.complete(Result.success("https://192.168.1.50:8443"))
            runCurrent()

            val types = bridge.sentSignals.map { it.second.type }
            assertEquals(listOf(P2pCallSignalType.INVITE, P2pCallSignalType.ICE), types)
        }

    @Test
    fun incomingCall_iceBeforeInvite_bufferedAndFlushedOnAccept() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 970_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Alice",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = "early-ice-call",
                        type = P2pCallSignalType.ICE,
                        iceCandidate = "candidate:early-1",
                        iceSdpMid = "0",
                        iceSdpMLineIndex = 0,
                        sentAt = now,
                    ),
            )
            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Alice",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = "early-ice-call",
                        type = P2pCallSignalType.INVITE,
                        sdp = "remote-offer",
                        sentAt = now,
                    ),
            )
            runCurrent()
            assertEquals(0, media.addedRemoteCandidates.size)

            coordinator.acceptIncomingCall()
            runCurrent()
            assertEquals(listOf("candidate:early-1"), media.addedRemoteCandidates)
        }

    @Test
    fun connectingCall_timeoutEndsWithFailedAndSendsHangup() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 980_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Alice",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = "stalled-connect-call",
                        type = P2pCallSignalType.INVITE,
                        sdp = "remote-offer",
                        sentAt = now,
                    ),
            )
            runCurrent()
            coordinator.acceptIncomingCall()
            runCurrent()
            assertEquals(CallPhase.CONNECTING, coordinator.sessionState.value.phase)

            advanceTimeBy(CallCoordinator.CONNECT_TIMEOUT_MS + 1L)
            runCurrent()

            assertEquals(CallPhase.ENDED, coordinator.sessionState.value.phase)
            assertEquals(CallEndReason.FAILED, coordinator.sessionState.value.endReason)
            assertEquals("Connection timed out", coordinator.sessionState.value.statusDetail)
            assertTrue(bridge.sentSignals.any { it.second.type == P2pCallSignalType.HANGUP })
        }

    @Test
    fun outgoingVideoCall_sendsVideoInviteAndSyncsVideoStateAndCameraSwitch() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            var now = 990_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local", cameraGranted = true)
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall(
                peerId = "peer-remote",
                peerName = "Alice",
                chatId = "alice",
                mediaType = P2pCallMediaType.VIDEO,
            )
            runCurrent()

            val state = coordinator.sessionState.value
            assertTrue(state.isVideoCall)
            assertTrue(state.isLocalVideoEnabled)
            assertTrue(state.isFrontCamera)
            assertEquals(P2pCallMediaType.VIDEO, media.lastMediaType)
            val invite = bridge.sentSignals.last().second
            assertEquals(P2pCallMediaType.VIDEO, invite.mediaType)
            assertTrue(invite.videoEnabled)

            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Alice",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = invite.callId,
                        type = P2pCallSignalType.ANSWER,
                        mediaType = P2pCallMediaType.VIDEO,
                        sdp = "fake-answer-sdp",
                        videoEnabled = true,
                        sentAt = now,
                    ),
            )
            media.simulateConnected(CallTransportMode.DIRECT_LAN)
            runCurrent()

            coordinator.toggleVideo()
            runCurrent()
            assertFalse(coordinator.sessionState.value.isLocalVideoEnabled)
            assertFalse(media.lastLocalVideoEnabled)
            val pausePacket = bridge.sentSignals.last().second
            assertEquals(P2pCallSignalType.VIDEO_STATE, pausePacket.type)
            assertFalse(pausePacket.videoEnabled)

            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Alice",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = invite.callId,
                        type = P2pCallSignalType.VIDEO_STATE,
                        mediaType = P2pCallMediaType.VIDEO,
                        videoEnabled = false,
                        sentAt = now,
                    ),
            )
            runCurrent()
            assertFalse(coordinator.sessionState.value.isRemoteVideoEnabled)

            coordinator.toggleVideo()
            runCurrent()
            coordinator.switchCamera()
            runCurrent()
            assertEquals(1, media.switchCameraCount)
            media.simulateLocalCameraFacingChanged(isFront = false)
            runCurrent()
            assertFalse(coordinator.sessionState.value.isFrontCamera)

            now += 10_000L
            coordinator.endCall()
            runCurrent()
            assertEquals(P2pCallMediaType.VIDEO, bridge.loggedCalls.first().mediaType)
        }

    @Test
    fun outgoingVideoCall_withoutCameraPermission_startsWithLocalVideoDisabled() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local", cameraGranted = false)
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { 1_000_000L },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall(
                peerId = "peer-remote",
                peerName = "Alice",
                chatId = "alice",
                mediaType = P2pCallMediaType.VIDEO,
            )
            runCurrent()

            assertTrue(coordinator.sessionState.value.isVideoCall)
            assertFalse(coordinator.sessionState.value.isLocalVideoEnabled)
            assertFalse(bridge.sentSignals.last().second.videoEnabled)
        }

    @Test
    fun incomingVideoCall_receivesRemoteVideoFlagAndAnswersWithVideo() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 1_100_000L
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local", cameraGranted = true)
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Carol",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = "video-in-1",
                        type = P2pCallSignalType.INVITE,
                        mediaType = P2pCallMediaType.VIDEO,
                        sdp = "remote-video-offer",
                        videoEnabled = false,
                        sentAt = now,
                    ),
            )
            runCurrent()

            assertTrue(coordinator.sessionState.value.isVideoCall)
            assertFalse(coordinator.sessionState.value.isRemoteVideoEnabled)

            coordinator.acceptIncomingCall()
            runCurrent()
            assertEquals(P2pCallMediaType.VIDEO, media.lastMediaType)
            assertTrue(coordinator.sessionState.value.isLocalVideoEnabled)
            val answer = bridge.sentSignals.first { it.second.type == P2pCallSignalType.ANSWER }.second
            assertEquals(P2pCallMediaType.VIDEO, answer.mediaType)
            assertTrue(answer.videoEnabled)
        }

    @Test
    fun outgoingCallWhileCallInProgress_opensActiveCallScreenInsteadOfStartingSecondCall() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { 1_200_000L },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall("peer-1", "Alice", "alice")
            runCurrent()
            val openCountAfterFirstCall = notifier.openScreenCount

            coordinator.startOutgoingCall("peer-2", "Bob", "bob")
            runCurrent()

            assertEquals(openCountAfterFirstCall + 1, notifier.openScreenCount)
            assertEquals("peer-1", coordinator.sessionState.value.peerId)
        }

    @Test
    fun incomingVideoCall_videoToggledWhileAnswerSuspended_syncsVideoStateAfterAnswerSent() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val now = 1_300_000L
            val answerGate = CompletableDeferred<Result<String>>()
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local", cameraGranted = true, answerGate = answerGate)
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { now },
                    dispatcher = dispatcher,
                )

            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Carol",
                envelopeTimestamp = now,
                packet =
                    P2pCallSignalPacket(
                        callId = "video-sync-race",
                        type = P2pCallSignalType.INVITE,
                        mediaType = P2pCallMediaType.VIDEO,
                        sdp = "remote-video-offer",
                        videoEnabled = true,
                        sentAt = now,
                    ),
            )
            runCurrent()

            coordinator.acceptIncomingCall()
            runCurrent()
            coordinator.setLocalVideoEnabled(false)
            runCurrent()

            answerGate.complete(Result.success("https://192.168.1.50:8443"))
            runCurrent()

            val videoSync = bridge.sentSignals.lastOrNull { it.second.type == P2pCallSignalType.VIDEO_STATE }?.second
            assertEquals(false, videoSync?.videoEnabled)
        }

    @Test
    fun onCallUiForegrounded_reNotifiesOngoingCallUpdate() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator =
                CallCoordinator(
                    transportBridge = bridge,
                    mediaEngine = media,
                    uiNotifier = notifier,
                    clock = { 1_400_000L },
                    dispatcher = dispatcher,
                )

            coordinator.startOutgoingCall(
                peerId = "peer-remote",
                peerName = "Alice",
                chatId = "alice",
                mediaType = P2pCallMediaType.VIDEO,
            )
            runCurrent()
            val updatesBefore = notifier.outgoingOrActiveCount

            coordinator.onCallUiForegrounded()
            runCurrent()
            assertEquals(updatesBefore + 1, notifier.outgoingOrActiveCount)

            coordinator.setCameraCaptureSuspended(true)
            runCurrent()
            assertEquals(true, media.lastCameraSuspended)
        }

    @Test
    fun startAndStopScreenShareUpdatesStateAndSendsSignals() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bridge = FakeCallTransportBridge(localPeerId = "peer-local")
            val media = FakeCallMediaEngine()
            val notifier = FakeCallUiNotifier()
            val coordinator = CallCoordinator(bridge, media, notifier, clock = { 5_000L }, dispatcher = dispatcher)

            coordinator.startOutgoingCall("peer-remote", "Alice", "alice", mediaType = P2pCallMediaType.VIDEO)
            runCurrent()
            val invite = bridge.sentSignals.last().second
            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Alice",
                envelopeTimestamp = 5_000L,
                packet =
                    P2pCallSignalPacket(
                        callId = invite.callId,
                        type = P2pCallSignalType.ANSWER,
                        mediaType = P2pCallMediaType.VIDEO,
                        sdp = "fake-answer-sdp",
                        sentAt = 5_000L,
                    ),
            )
            runCurrent()
            media.simulateConnected(CallTransportMode.DIRECT_LAN)
            runCurrent()

            coordinator.startScreenShare("fake-projection-intent")
            runCurrent()

            assertTrue(coordinator.sessionState.value.isLocalScreenSharing)
            assertEquals(1, media.startScreenShareCount)
            val shareSignal = bridge.sentSignals.last().second
            assertEquals(P2pCallSignalType.SCREEN_SHARE_STATE, shareSignal.type)
            assertTrue(shareSignal.screenSharing)

            coordinator.stopScreenShare()
            runCurrent()

            assertFalse(coordinator.sessionState.value.isLocalScreenSharing)
            assertEquals(1, media.stopScreenShareCount)
            val stopSignal = bridge.sentSignals.last().second
            assertEquals(P2pCallSignalType.SCREEN_SHARE_STATE, stopSignal.type)
            assertFalse(stopSignal.screenSharing)

            // Also verify system-initiated MediaProjection stop callback
            coordinator.startScreenShare("fake-projection-intent")
            runCurrent()
            assertTrue(coordinator.sessionState.value.isLocalScreenSharing)
            media.simulateLocalScreenShareEnded()
            runCurrent()
            assertFalse(coordinator.sessionState.value.isLocalScreenSharing)

            // Verify inbound SCREEN_SHARE_STATE updates remote state
            coordinator.onInboundSignal(
                senderPeerId = "peer-remote",
                senderName = "Alice",
                envelopeTimestamp = 6_000L,
                packet =
                    P2pCallSignalPacket(
                        callId = invite.callId,
                        type = P2pCallSignalType.SCREEN_SHARE_STATE,
                        mediaType = P2pCallMediaType.VIDEO,
                        videoEnabled = true,
                        screenSharing = true,
                        sentAt = 6_000L,
                    ),
            )
            runCurrent()
            assertTrue(coordinator.sessionState.value.isRemoteScreenSharing)
            assertTrue(coordinator.sessionState.value.isRemoteVideoEnabled)
        }

    private suspend fun kotlinx.coroutines.test.TestScope.connectOutgoingCall(
        coordinator: CallCoordinator,
        bridge: FakeCallTransportBridge,
        media: FakeCallMediaEngine,
        now: Long,
        peerId: String = "peer-remote",
    ) {
        coordinator.startOutgoingCall(peerId, "Alice", "alice")
        runCurrent()
        val invite = bridge.sentSignals.last().second
        coordinator.onInboundSignal(
            senderPeerId = peerId,
            senderName = "Alice",
            envelopeTimestamp = now,
            packet =
                P2pCallSignalPacket(
                    callId = invite.callId,
                    type = P2pCallSignalType.ANSWER,
                    sdp = "fake-answer-sdp",
                    sentAt = now,
                ),
        )
        runCurrent()
        media.simulateConnected(CallTransportMode.DIRECT_LAN)
        runCurrent()
    }

    private data class LoggedCall(
        val callId: String,
        val mediaType: P2pCallMediaType,
        val outcome: CallEndReason,
        val durationSeconds: Long,
    )

    private class FakeCallTransportBridge(
        private val localPeerId: String,
        private val micGranted: Boolean = true,
        private val cameraGranted: Boolean = true,
        private val iceConfig: CallIceConfig = CallIceConfig(),
        private var failNextInvites: Int = 0,
        private var failNextMidCallSignals: Int = 0,
        private val wakePingSuccess: Boolean = false,
        private val inviteGate: CompletableDeferred<Result<String>>? = null,
        private val answerGate: CompletableDeferred<Result<String>>? = null,
    ) : CallTransportBridge {
        val sentSignals = mutableListOf<Pair<String, P2pCallSignalPacket>>()
        val loggedCalls = mutableListOf<LoggedCall>()
        val wakePingsSent = mutableListOf<Pair<String, String>>()
        var networkRefreshCount: Int = 0

        override suspend fun sendCallSignal(
            peerId: String,
            packet: P2pCallSignalPacket,
        ): Result<String> {
            sentSignals.add(peerId to packet)
            val isMidCall =
                packet.type == P2pCallSignalType.RECONNECT_OFFER ||
                    packet.type == P2pCallSignalType.RECONNECT_ANSWER ||
                    packet.type == P2pCallSignalType.ICE
            return when {
                packet.type == P2pCallSignalType.INVITE && inviteGate != null -> inviteGate.await()
                packet.type == P2pCallSignalType.ANSWER && answerGate != null -> answerGate.await()
                packet.type == P2pCallSignalType.INVITE && failNextInvites > 0 -> {
                    failNextInvites--
                    Result.failure(IllegalStateException("Peer sleeping"))
                }
                isMidCall && failNextMidCallSignals > 0 -> {
                    failNextMidCallSignals--
                    Result.failure(IllegalStateException("Transient network blip"))
                }
                else -> Result.success("https://192.168.1.50:8443")
            }
        }

        override suspend fun getLocalPeerId(): String = localPeerId

        override suspend fun resolvePeerDisplayName(
            peerId: String,
            fallbackName: String,
        ): String = fallbackName.ifBlank { peerId }

        override suspend fun resolveChatIdForPeer(
            peerId: String,
            fallbackName: String,
        ): String = fallbackName.lowercase()

        override suspend fun logCallHistoryEvent(
            peerId: String,
            peerName: String,
            chatId: String,
            callId: String,
            isOutgoing: Boolean,
            mediaType: P2pCallMediaType,
            outcome: CallEndReason,
            durationSeconds: Long,
        ) {
            loggedCalls.add(LoggedCall(callId, mediaType, outcome, durationSeconds))
        }

        override fun isRecordAudioPermissionGranted(): Boolean = micGranted

        override fun isCameraPermissionGranted(): Boolean = cameraGranted

        override suspend fun getIceConfig(): CallIceConfig = iceConfig

        override suspend fun sendWakePingIfConfigured(
            peerId: String,
            callId: String,
            mediaType: P2pCallMediaType,
        ): Boolean {
            wakePingsSent.add(peerId to callId)
            return wakePingSuccess
        }

        override suspend fun onNetworkChangedRefresh() {
            networkRefreshCount++
        }
    }

    private class FakeCallMediaEngine(
        private val emitIceDuringCreateOffer: Boolean = false,
    ) : CallMediaEngine {
        private var listener: CallMediaEngine.Listener? = null
        var lastRemoteOffer: String = ""
        var lastRemoteAnswer: String = ""
        var lastRemoteReconnectOffer: String = ""
        var lastIceRestartAnswer: String = ""
        var lastSelectedDevice: CallAudioDevice? = null
        var lastIceConfig: CallIceConfig? = null
        var lastMediaType: P2pCallMediaType = P2pCallMediaType.AUDIO
        var lastLocalVideoEnabled: Boolean = true
        var lastCameraSuspended: Boolean? = null
        var switchCameraCount: Int = 0
        val addedRemoteCandidates = mutableListOf<String>()

        override fun setListener(listener: CallMediaEngine.Listener?) {
            this.listener = listener
        }

        override suspend fun createOffer(
            callId: String,
            displayName: String,
            endpointHint: String,
            iceConfig: CallIceConfig,
            mediaType: P2pCallMediaType,
        ): Result<String> {
            lastIceConfig = iceConfig
            lastMediaType = mediaType
            if (emitIceDuringCreateOffer) {
                listener?.onLocalIceCandidate("candidate:local-1", "0", 0)
            }
            return Result.success("fake-offer-sdp")
        }

        override suspend fun acceptOfferAndCreateAnswer(
            callId: String,
            displayName: String,
            remoteOfferSdp: String,
            endpointHint: String,
            iceConfig: CallIceConfig,
            mediaType: P2pCallMediaType,
        ): Result<String> {
            lastIceConfig = iceConfig
            lastRemoteOffer = remoteOfferSdp
            lastMediaType = mediaType
            return Result.success("fake-answer-sdp")
        }

        override suspend fun setRemoteAnswer(remoteAnswerSdp: String): Result<Unit> {
            lastRemoteAnswer = remoteAnswerSdp
            return Result.success(Unit)
        }

        override suspend fun createIceRestartOffer(): Result<String> = Result.success("fake-ice-restart-offer-sdp")

        override suspend fun acceptIceRestartOfferAndCreateAnswer(remoteOfferSdp: String): Result<String> {
            lastRemoteReconnectOffer = remoteOfferSdp
            return Result.success("fake-ice-restart-answer-sdp")
        }

        override suspend fun applyIceRestartAnswer(remoteAnswerSdp: String): Result<Unit> {
            lastIceRestartAnswer = remoteAnswerSdp
            return Result.success(Unit)
        }

        override fun addRemoteIceCandidate(
            candidateSdp: String,
            sdpMid: String,
            sdpMLineIndex: Int,
        ) {
            addedRemoteCandidates.add(candidateSdp)
        }

        override fun setMuted(muted: Boolean) = Unit

        override fun setLocalVideoEnabled(enabled: Boolean) {
            lastLocalVideoEnabled = enabled
        }

        override fun setCameraCaptureSuspended(suspended: Boolean) {
            lastCameraSuspended = suspended
        }

        var startScreenShareCount = 0
        var stopScreenShareCount = 0

        override fun switchCamera() {
            switchCameraCount++
        }

        override suspend fun startScreenShare(permissionResultData: Any?): Result<Unit> {
            startScreenShareCount++
            return Result.success(Unit)
        }

        override fun stopScreenShare() {
            stopScreenShareCount++
        }

        fun simulateLocalScreenShareEnded() {
            listener?.onLocalScreenShareStateChanged(false)
        }

        override fun selectAudioRoute(route: CallAudioRoute) = Unit

        override fun selectAudioDevice(device: CallAudioDevice) {
            lastSelectedDevice = device
        }

        override fun close() = Unit

        fun simulateConnected(mode: CallTransportMode) {
            listener?.onConnected(mode)
        }

        fun simulateReconnecting() {
            listener?.onReconnecting()
        }

        fun simulateIceRestartRequested(reason: String) {
            listener?.onIceRestartRequested(reason)
        }

        fun simulateNetworkChanged() {
            listener?.onNetworkChanged()
        }

        fun simulateLocalCameraFacingChanged(isFront: Boolean) {
            listener?.onLocalCameraFacingChanged(isFront)
        }

        fun simulateAudioRouteChanged(
            activeRoute: CallAudioRoute,
            availableRoutes: List<CallAudioRoute>,
            activeDevice: CallAudioDevice?,
            availableDevices: List<CallAudioDevice>,
        ) {
            listener?.onAudioRouteChanged(
                activeRoute = activeRoute,
                availableRoutes = availableRoutes,
                activeDevice = activeDevice,
                availableDevices = availableDevices,
            )
        }
    }

    private class FakeCallUiNotifier : CallUiNotifier {
        var incomingCount: Int = 0
        var outgoingOrActiveCount: Int = 0
        var openScreenCount: Int = 0

        override fun onIncomingCallRinging(state: CallSessionState) {
            incomingCount++
        }

        override fun onOutgoingOrActiveCallUpdated(state: CallSessionState) {
            outgoingOrActiveCount++
        }

        override fun onCallEnded(state: CallSessionState) = Unit

        override fun openCallScreen() {
            openScreenCount++
        }
    }
}
