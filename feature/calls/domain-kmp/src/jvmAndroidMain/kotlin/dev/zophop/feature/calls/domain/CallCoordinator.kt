package dev.zophop.feature.calls.domain

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

class CallCoordinator(
    private val transportBridge: CallTransportBridge,
    private val mediaEngine: CallMediaEngine,
    private val uiNotifier: CallUiNotifier,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    constructor(
        transportBridge: CallTransportBridge,
        mediaEngine: CallMediaEngine,
        uiNotifier: CallUiNotifier,
    ) : this(
        transportBridge = transportBridge,
        mediaEngine = mediaEngine,
        uiNotifier = uiNotifier,
        clock = { System.currentTimeMillis() },
        dispatcher = Dispatchers.Default,
    )

    private val scopeExceptionHandler =
        CoroutineExceptionHandler { _, _ -> }
    private val scope = CoroutineScope(SupervisorJob() + dispatcher + scopeExceptionHandler)
    private val stateMutex = Mutex()
    private val _sessionState = MutableStateFlow(CallSessionState())
    val sessionState: StateFlow<CallSessionState> = _sessionState.asStateFlow()

    private val bufferedRemoteIceCandidates = CopyOnWriteArrayList<BufferedIceCandidate>()
    private val bufferedLocalIceCandidates = mutableListOf<BufferedIceCandidate>()
    private val preInviteRemoteIceCache = LinkedHashMap<String, MutableList<BufferedIceCandidate>>()
    private var canSendLocalIce: Boolean = false
    private var hasAppliedRemoteSdp: Boolean = false
    private var pendingIncomingOfferSdp: String = ""
    private var lastEndpointHint: String = ""
    private var ringTimeoutJob: Job? = null
    private var connectTimeoutJob: Job? = null
    private var reconnectTimeoutJob: Job? = null
    private var disconnectIceRestartJob: Job? = null
    private var networkChangeDebounceJob: Job? = null
    private var endedResetJob: Job? = null
    private var hasLoggedCurrentCall: Boolean = false
    private var iceRestartAttempts: Int = 0
    private var isIceRestartInFlight: Boolean = false
    private var lastIceRestartOfferAtMillis: Long = 0L

    init {
        mediaEngine.setListener(
            object : CallMediaEngine.Listener {
                override fun onLocalIceCandidate(
                    candidateSdp: String,
                    sdpMid: String,
                    sdpMLineIndex: Int,
                ) {
                    val snapshot = _sessionState.value
                    if (!snapshot.isCallInProgress || snapshot.callId.isBlank()) return
                    scope.launch {
                        val packetToSend =
                            stateMutex.withLock {
                                val current = _sessionState.value
                                if (!current.isCallInProgress || current.callId.isBlank()) {
                                    null
                                } else if (!canSendLocalIce) {
                                    bufferedLocalIceCandidates.add(
                                        BufferedIceCandidate(
                                            sdp = candidateSdp,
                                            sdpMid = sdpMid,
                                            sdpMLineIndex = sdpMLineIndex,
                                        ),
                                    )
                                    null
                                } else {
                                    P2pCallSignalPacket(
                                        callId = current.callId,
                                        type = P2pCallSignalType.ICE,
                                        mediaType = current.mediaType,
                                        iceCandidate = candidateSdp,
                                        iceSdpMid = sdpMid,
                                        iceSdpMLineIndex = sdpMLineIndex,
                                        sentAt = clock(),
                                    )
                                }
                            }
                        if (packetToSend != null) {
                            sendMidCallSignalWithRetry(
                                peerId = snapshot.peerId,
                                packet = packetToSend,
                            )
                        }
                    }
                }

                override fun onConnected(transportMode: CallTransportMode?) {
                    scope.launch {
                        stateMutex.withLock {
                            val current = _sessionState.value
                            if (!current.isCallInProgress) return@withLock
                            ringTimeoutJob?.cancel()
                            connectTimeoutJob?.cancel()
                            connectTimeoutJob = null
                            cancelRecoveryJobsLocked()
                            iceRestartAttempts = 0
                            isIceRestartInFlight = false
                            val now = clock()
                            val updated =
                                current.copy(
                                    phase = CallPhase.ACTIVE,
                                    transportMode = transportMode ?: current.transportMode ?: deriveTransportMode(lastEndpointHint),
                                    connectedAtMillis = current.connectedAtMillis.takeIf { it > 0L } ?: now,
                                    statusDetail = "",
                                )
                            _sessionState.value = updated
                            uiNotifier.onOutgoingOrActiveCallUpdated(updated)
                        }
                    }
                }

                override fun onReconnecting() {
                    scope.launch {
                        stateMutex.withLock {
                            val current = _sessionState.value
                            if (current.phase == CallPhase.ACTIVE) {
                                val updated = transitionToReconnectingLocked(current)
                                scheduleReconnectTimeoutLocked(updated.callId)
                                scheduleDisconnectIceRestartLocked(updated.callId)
                            }
                        }
                    }
                }

                override fun onIceRestartRequested(reason: String) {
                    scope.launch {
                        stateMutex.withLock {
                            val current = _sessionState.value
                            if (current.phase != CallPhase.ACTIVE && current.phase != CallPhase.RECONNECTING) {
                                return@withLock
                            }
                            val reconnecting = transitionToReconnectingLocked(current)
                            scheduleReconnectTimeoutLocked(reconnecting.callId)
                            val withinCooldown =
                                isIceRestartInFlight &&
                                    (clock() - lastIceRestartOfferAtMillis) < ICE_RESTART_COOLDOWN_MS
                            if (!withinCooldown) {
                                triggerIceRestartLocked(reconnecting, reason)
                            }
                        }
                    }
                }

                override fun onNetworkChanged() {
                    scope.launch {
                        runCatching { transportBridge.onNetworkChangedRefresh() }
                    }
                    scope.launch {
                        stateMutex.withLock {
                            val current = _sessionState.value
                            if (current.phase != CallPhase.ACTIVE && current.phase != CallPhase.RECONNECTING) {
                                return@withLock
                            }
                            val reconnecting = transitionToReconnectingLocked(current)
                            scheduleReconnectTimeoutLocked(reconnecting.callId)
                            scheduleNetworkChangeIceRestartLocked(reconnecting.callId)
                        }
                    }
                }

                override fun onFailed(reason: String) {
                    scope.launch {
                        stateMutex.withLock {
                            val current = _sessionState.value
                            if (!current.isCallInProgress) return@withLock
                            finishCallLocked(
                                current = current,
                                reason = CallEndReason.FAILED,
                                detail = reason.ifBlank { "Connection failed" },
                            )
                        }
                    }
                }

                override fun onAudioRouteChanged(
                    activeRoute: CallAudioRoute,
                    availableRoutes: List<CallAudioRoute>,
                    activeDevice: CallAudioDevice?,
                    availableDevices: List<CallAudioDevice>,
                ) {
                    scope.launch {
                        stateMutex.withLock {
                            val current = _sessionState.value
                            if (!current.isCallInProgress) return@withLock
                            val resolvedDevices = availableDevices.ifEmpty { current.availableAudioDevices }
                            val resolvedDevice =
                                activeDevice
                                    ?: resolvedDevices.firstOrNull { it.route == activeRoute }
                                    ?: CallAudioDevice(
                                        id = activeRoute.name,
                                        route = activeRoute,
                                        name = activeRoute.label,
                                    )
                            val updated =
                                current.copy(
                                    audioRoute = activeRoute,
                                    availableAudioRoutes = availableRoutes.ifEmpty { current.availableAudioRoutes },
                                    activeAudioDeviceId = resolvedDevice.id,
                                    activeAudioDeviceName = resolvedDevice.name,
                                    availableAudioDevices = resolvedDevices,
                                )
                            _sessionState.value = updated
                            if (updated.phase != CallPhase.INCOMING_RINGING) {
                                uiNotifier.onOutgoingOrActiveCallUpdated(updated)
                            }
                        }
                    }
                }

                override fun onRemoteVideoStateChanged(enabled: Boolean) {
                    scope.launch {
                        stateMutex.withLock {
                            val current = _sessionState.value
                            if (!current.isCallInProgress || !current.isVideoCall) return@withLock
                            if (current.isRemoteVideoEnabled != enabled) {
                                _sessionState.value = current.copy(isRemoteVideoEnabled = enabled)
                            }
                        }
                    }
                }

                override fun onRemoteSpeakingChanged(isSpeaking: Boolean) {
                    scope.launch {
                        stateMutex.withLock {
                            val current = _sessionState.value
                            if (!current.isCallInProgress) return@withLock
                            val effectiveSpeaking =
                                isSpeaking && !current.isRemoteMuted && current.phase == CallPhase.ACTIVE
                            if (current.isRemoteSpeaking != effectiveSpeaking) {
                                _sessionState.value = current.copy(isRemoteSpeaking = effectiveSpeaking)
                            }
                        }
                    }
                }

                override fun onLocalCameraFacingChanged(isFront: Boolean) {
                    scope.launch {
                        stateMutex.withLock {
                            val current = _sessionState.value
                            if (!current.isCallInProgress || !current.isVideoCall) return@withLock
                            if (current.isFrontCamera != isFront) {
                                _sessionState.value = current.copy(isFrontCamera = isFront)
                            }
                        }
                    }
                }

                override fun onLocalScreenShareStateChanged(active: Boolean) {
                    scope.launch {
                        val packetToSend =
                            stateMutex.withLock {
                                val current = _sessionState.value
                                if (!current.isCallInProgress || !current.isVideoCall) return@withLock null
                                if (current.isLocalScreenSharing == active) return@withLock null
                                val updated = current.copy(isLocalScreenSharing = active)
                                _sessionState.value = updated
                                if (updated.phase != CallPhase.INCOMING_RINGING) {
                                    uiNotifier.onOutgoingOrActiveCallUpdated(updated)
                                }
                                if (canSendLocalIce) {
                                    P2pCallSignalPacket(
                                        callId = updated.callId,
                                        type = P2pCallSignalType.SCREEN_SHARE_STATE,
                                        mediaType = updated.mediaType,
                                        videoEnabled = updated.isLocalVideoEnabled || active,
                                        screenSharing = active,
                                        sentAt = clock(),
                                    ) to updated.peerId
                                } else {
                                    null
                                }
                            }
                        if (packetToSend != null) {
                            sendMidCallSignalWithRetry(
                                peerId = packetToSend.second,
                                packet = packetToSend.first,
                            )
                        }
                    }
                }
            },
        )
    }

    fun startOutgoingCall(
        peerId: String,
        peerName: String,
        chatId: String,
        mediaType: P2pCallMediaType = P2pCallMediaType.AUDIO,
    ) {
        scope.launch {
            val cleanPeerId = peerId.trim()
            if (cleanPeerId.isBlank()) return@launch
            val setupContext =
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (current.isCallInProgress) {
                        uiNotifier.openCallScreen()
                        return@withLock null
                    }
                    if (!transportBridge.isRecordAudioPermissionGranted()) {
                        emitTransientFailure(cleanPeerId, peerName, chatId, "Microphone permission required")
                        return@withLock null
                    }

                    endedResetJob?.cancel()
                    cancelRecoveryJobsLocked()
                    iceRestartAttempts = 0
                    isIceRestartInFlight = false
                    lastIceRestartOfferAtMillis = 0L
                    bufferedRemoteIceCandidates.clear()
                    bufferedLocalIceCandidates.clear()
                    canSendLocalIce = false
                    hasAppliedRemoteSdp = false
                    pendingIncomingOfferSdp = ""
                    lastEndpointHint = ""
                    hasLoggedCurrentCall = false

                    val callId = UUID.randomUUID().toString()
                    val resolvedName = transportBridge.resolvePeerDisplayName(cleanPeerId, peerName)
                    val resolvedChatId =
                        chatId.ifBlank { transportBridge.resolveChatIdForPeer(cleanPeerId, resolvedName) }
                    val (avatarUri, coverUri) = transportBridge.resolvePeerProfileImages(cleanPeerId)
                    val isVideo = mediaType == P2pCallMediaType.VIDEO
                    val initialLocalVideoEnabled = isVideo && transportBridge.isCameraPermissionGranted()
                    val initial =
                        CallSessionState(
                            callId = callId,
                            peerId = cleanPeerId,
                            peerName = resolvedName,
                            chatId = resolvedChatId,
                            avatarUri = avatarUri,
                            coverUri = coverUri,
                            isOutgoing = true,
                            mediaType = mediaType,
                            phase = CallPhase.OUTGOING_RINGING,
                            startedAtMillis = clock(),
                            statusDetail = "Calling...",
                            isLocalVideoEnabled = initialLocalVideoEnabled,
                            isRemoteVideoEnabled = isVideo,
                        )
                    _sessionState.value = initial
                    uiNotifier.onOutgoingOrActiveCallUpdated(initial)
                    uiNotifier.openCallScreen()
                    initial to transportBridge.getIceConfig()
                } ?: return@launch

            val (initial, iceConfig) = setupContext
            val offerResult =
                mediaEngine.createOffer(
                    callId = initial.callId,
                    displayName = initial.peerName,
                    endpointHint = "",
                    iceConfig = iceConfig,
                    mediaType = mediaType,
                )

            val invitePacket =
                stateMutex.withLock {
                    val latest = _sessionState.value
                    if (!latest.isCallInProgress || latest.callId != initial.callId) {
                        mediaEngine.close()
                        return@withLock null
                    }
                    if (offerResult.isFailure) {
                        finishCallLocked(
                            current = latest,
                            reason = CallEndReason.FAILED,
                            detail = offerResult.exceptionOrNull()?.message ?: "Failed to initialize call",
                        )
                        return@withLock null
                    }
                    P2pCallSignalPacket(
                        callId = initial.callId,
                        type = P2pCallSignalType.INVITE,
                        mediaType = mediaType,
                        sdp = offerResult.getOrThrow(),
                        sentAt = clock(),
                        videoEnabled = latest.isLocalVideoEnabled,
                    )
                } ?: return@launch

            val sendOutcome = transportBridge.sendCallSignal(peerId = cleanPeerId, packet = invitePacket)
            val localIceToFlush =
                stateMutex.withLock {
                    val latest = _sessionState.value
                    if (!latest.isCallInProgress || latest.callId != initial.callId) {
                        if (sendOutcome.isSuccess) {
                            sendTerminalSignalAsync(cleanPeerId, initial.callId, P2pCallSignalType.HANGUP, mediaType)
                        }
                        return@withLock emptyList()
                    }
                    if (sendOutcome.isFailure) {
                        val waking = latest.copy(statusDetail = "Waking peer...")
                        _sessionState.value = waking
                        uiNotifier.onOutgoingOrActiveCallUpdated(waking)
                        scheduleWakePingAndRetryInvite(
                            peerId = cleanPeerId,
                            invitePacket = invitePacket,
                            initialError = sendOutcome.exceptionOrNull()?.message ?: "Peer unreachable",
                        )
                        return@withLock emptyList()
                    }

                    lastEndpointHint = sendOutcome.getOrDefault("")
                    canSendLocalIce = true
                    val withMode =
                        latest.copy(
                            transportMode = deriveTransportMode(lastEndpointHint),
                            statusDetail = "Ringing...",
                        )
                    _sessionState.value = withMode
                    uiNotifier.onOutgoingOrActiveCallUpdated(withMode)
                    scheduleRingTimeoutLocked(initial.callId, isOutgoing = true)
                    drainLocalIceBufferLocked()
                }
            flushLocalIceCandidates(cleanPeerId, initial.callId, mediaType, localIceToFlush)
        }
    }

    private fun scheduleWakePingAndRetryInvite(
        peerId: String,
        invitePacket: P2pCallSignalPacket,
        initialError: String,
    ) {
        scope.launch {
            val wakeSent =
                transportBridge.sendWakePingIfConfigured(
                    peerId = peerId,
                    callId = invitePacket.callId,
                    mediaType = invitePacket.mediaType,
                )
            val retryOutcome =
                if (wakeSent) {
                    delay(WAKE_RETRY_DELAY_MS)
                    val stillActive =
                        stateMutex.withLock {
                            val current = _sessionState.value
                            current.isCallInProgress && current.callId == invitePacket.callId
                        }
                    if (!stillActive) return@launch
                    transportBridge.sendCallSignal(peerId = peerId, packet = invitePacket)
                } else {
                    Result.failure(IllegalStateException(initialError))
                }
            val localIceToFlush =
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (!current.isCallInProgress || current.callId != invitePacket.callId) {
                        if (retryOutcome.isSuccess) {
                            sendTerminalSignalAsync(peerId, invitePacket.callId, P2pCallSignalType.HANGUP, invitePacket.mediaType)
                        }
                        return@withLock emptyList()
                    }
                    if (retryOutcome.isFailure) {
                        val err =
                            if (wakeSent) {
                                retryOutcome.exceptionOrNull()?.message ?: initialError
                            } else {
                                initialError
                            }
                        finishCallLocked(current, CallEndReason.FAILED, err)
                        emptyList()
                    } else {
                        lastEndpointHint = retryOutcome.getOrDefault("")
                        canSendLocalIce = true
                        val withMode =
                            current.copy(
                                transportMode = deriveTransportMode(lastEndpointHint),
                                statusDetail = "Ringing...",
                            )
                        _sessionState.value = withMode
                        uiNotifier.onOutgoingOrActiveCallUpdated(withMode)
                        scheduleRingTimeoutLocked(invitePacket.callId, isOutgoing = true)
                        drainLocalIceBufferLocked()
                    }
                }
            flushLocalIceCandidates(peerId, invitePacket.callId, invitePacket.mediaType, localIceToFlush)
        }
    }

    fun acceptIncomingCall() {
        scope.launch {
            val acceptContext =
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (current.phase != CallPhase.INCOMING_RINGING) return@withLock null
                    if (!transportBridge.isRecordAudioPermissionGranted()) {
                        _sessionState.value = current.copy(statusDetail = "Microphone permission required")
                        uiNotifier.openCallScreen()
                        return@withLock null
                    }
                    val offerSdp = pendingIncomingOfferSdp
                    if (offerSdp.isBlank()) {
                        finishCallLocked(current, CallEndReason.FAILED, "Missing call offer")
                        return@withLock null
                    }

                    ringTimeoutJob?.cancel()
                    canSendLocalIce = false
                    hasAppliedRemoteSdp = false
                    val localVideoEnabled = current.isVideoCall && transportBridge.isCameraPermissionGranted()
                    val connecting =
                        current.copy(
                            phase = CallPhase.CONNECTING,
                            statusDetail = "Connecting...",
                            isLocalVideoEnabled = localVideoEnabled,
                        )
                    _sessionState.value = connecting
                    uiNotifier.onOutgoingOrActiveCallUpdated(connecting)
                    scheduleConnectTimeoutLocked(connecting.callId)
                    Triple(connecting, offerSdp, transportBridge.getIceConfig())
                } ?: return@launch

            val (connecting, offerSdp, iceConfig) = acceptContext
            val answerResult =
                mediaEngine.acceptOfferAndCreateAnswer(
                    callId = connecting.callId,
                    displayName = connecting.peerName,
                    remoteOfferSdp = offerSdp,
                    endpointHint = lastEndpointHint,
                    iceConfig = iceConfig,
                    mediaType = connecting.mediaType,
                )

            val answerPacket =
                stateMutex.withLock {
                    val latest = _sessionState.value
                    if (!latest.isCallInProgress ||
                        latest.callId != connecting.callId ||
                        latest.phase != CallPhase.CONNECTING
                    ) {
                        mediaEngine.close()
                        return@withLock null
                    }
                    if (answerResult.isFailure) {
                        finishCallLocked(
                            current = latest,
                            reason = CallEndReason.FAILED,
                            detail = answerResult.exceptionOrNull()?.message ?: "Failed to answer call",
                        )
                        return@withLock null
                    }
                    hasAppliedRemoteSdp = true
                    flushBufferedIceCandidates()
                    P2pCallSignalPacket(
                        callId = connecting.callId,
                        type = P2pCallSignalType.ANSWER,
                        mediaType = connecting.mediaType,
                        sdp = answerResult.getOrThrow(),
                        sentAt = clock(),
                        videoEnabled = latest.isLocalVideoEnabled,
                    )
                } ?: return@launch

            val sendOutcome =
                transportBridge.sendCallSignal(
                    peerId = connecting.peerId,
                    packet = answerPacket,
                )
            val (videoSyncPacket, localIceToFlush) =
                stateMutex.withLock {
                    val latest = _sessionState.value
                    if (!latest.isCallInProgress || latest.callId != connecting.callId) {
                        if (sendOutcome.isSuccess) {
                            sendTerminalSignalAsync(
                                connecting.peerId,
                                connecting.callId,
                                P2pCallSignalType.HANGUP,
                                connecting.mediaType,
                            )
                        }
                        return@withLock null to emptyList()
                    }
                    if (sendOutcome.isFailure) {
                        finishCallLocked(
                            current = latest,
                            reason = CallEndReason.FAILED,
                            detail = sendOutcome.exceptionOrNull()?.message ?: "Failed to send answer",
                        )
                        null to emptyList()
                    } else {
                        canSendLocalIce = true
                        val videoSync =
                            if (latest.isVideoCall && latest.isLocalVideoEnabled != answerPacket.videoEnabled) {
                                P2pCallSignalPacket(
                                    callId = latest.callId,
                                    type = P2pCallSignalType.VIDEO_STATE,
                                    mediaType = latest.mediaType,
                                    videoEnabled = latest.isLocalVideoEnabled,
                                    sentAt = clock(),
                                )
                            } else {
                                null
                            }
                        videoSync to drainLocalIceBufferLocked()
                    }
                }
            if (videoSyncPacket != null) {
                sendMidCallSignalWithRetry(connecting.peerId, videoSyncPacket)
            }
            flushLocalIceCandidates(connecting.peerId, connecting.callId, connecting.mediaType, localIceToFlush)
        }
    }

    fun rejectIncomingCall() {
        scope.launch {
            stateMutex.withLock {
                val current = _sessionState.value
                if (current.phase != CallPhase.INCOMING_RINGING) return@withLock
                sendTerminalSignalAsync(current.peerId, current.callId, P2pCallSignalType.REJECT, current.mediaType)
                finishCallLocked(current, CallEndReason.DECLINED, "Declined")
            }
        }
    }

    /**
     * Dismisses a ringing incoming call locally (e.g. answered on a linked companion device)
     * without sending REJECT/HANGUP to the remote caller and without logging a missed/declined event.
     */
    fun dismissIncomingCallSilently(
        callId: String,
        statusDetail: String = DISMISSED_ELSEWHERE_DETAIL,
    ) {
        scope.launch {
            stateMutex.withLock {
                val current = _sessionState.value
                if (current.phase != CallPhase.INCOMING_RINGING) return@withLock
                if (callId.isNotBlank() && current.callId != callId) return@withLock
                hasLoggedCurrentCall = true
                finishCallLocked(current, CallEndReason.COMPLETED, statusDetail)
            }
        }
    }

    fun endCall() {
        scope.launch {
            stateMutex.withLock {
                val current = _sessionState.value
                if (!current.isCallInProgress) return@withLock
                when (current.phase) {
                    CallPhase.INCOMING_RINGING -> {
                        sendTerminalSignalAsync(current.peerId, current.callId, P2pCallSignalType.REJECT, current.mediaType)
                        finishCallLocked(current, CallEndReason.DECLINED, "Declined")
                    }
                    CallPhase.OUTGOING_RINGING -> {
                        sendTerminalSignalAsync(current.peerId, current.callId, P2pCallSignalType.HANGUP, current.mediaType)
                        finishCallLocked(current, CallEndReason.CANCELED, "Canceled")
                    }
                    else -> {
                        sendTerminalSignalAsync(current.peerId, current.callId, P2pCallSignalType.HANGUP, current.mediaType)
                        finishCallLocked(current, CallEndReason.COMPLETED, "Call ended")
                    }
                }
            }
        }
    }

    fun dismissEndedCall() {
        scope.launch {
            stateMutex.withLock {
                if (_sessionState.value.phase == CallPhase.ENDED) {
                    endedResetJob?.cancel()
                    endedResetJob = null
                    _sessionState.value = CallSessionState()
                }
            }
        }
    }

    fun toggleMute() {
        scope.launch {
            val packetToSend =
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (!current.isCallInProgress) return@withLock null
                    val nextMuted = !current.isMuted
                    mediaEngine.setMuted(nextMuted)
                    val updated = current.copy(isMuted = nextMuted)
                    _sessionState.value = updated
                    if (updated.phase != CallPhase.INCOMING_RINGING) {
                        uiNotifier.onOutgoingOrActiveCallUpdated(updated)
                    }
                    if (canSendLocalIce) {
                        P2pCallSignalPacket(
                            callId = updated.callId,
                            type = P2pCallSignalType.AUDIO_STATE,
                            mediaType = updated.mediaType,
                            audioMuted = nextMuted,
                            sentAt = clock(),
                        ) to updated.peerId
                    } else {
                        null
                    }
                }
            if (packetToSend != null) {
                sendMidCallSignalWithRetry(
                    peerId = packetToSend.second,
                    packet = packetToSend.first,
                )
            }
        }
    }

    fun toggleVideo() {
        val current = _sessionState.value
        if (!current.isCallInProgress || !current.isVideoCall) return
        setLocalVideoEnabled(!current.isLocalVideoEnabled)
    }

    fun setLocalVideoEnabled(enabled: Boolean) {
        scope.launch {
            val packetToSend =
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (!current.isCallInProgress || !current.isVideoCall) return@withLock null
                    val actualEnabled = enabled && transportBridge.isCameraPermissionGranted()
                    val stoppingScreenShare = current.isLocalScreenSharing && actualEnabled
                    if (stoppingScreenShare) {
                        mediaEngine.stopScreenShare()
                    }
                    mediaEngine.setLocalVideoEnabled(actualEnabled)
                    val updated =
                        current.copy(
                            isLocalVideoEnabled = actualEnabled,
                            isLocalScreenSharing = if (stoppingScreenShare) false else current.isLocalScreenSharing,
                        )
                    _sessionState.value = updated
                    if (updated.phase != CallPhase.INCOMING_RINGING) {
                        uiNotifier.onOutgoingOrActiveCallUpdated(updated)
                    }
                    if (canSendLocalIce) {
                        P2pCallSignalPacket(
                            callId = updated.callId,
                            type = P2pCallSignalType.VIDEO_STATE,
                            mediaType = updated.mediaType,
                            videoEnabled = actualEnabled,
                            screenSharing = updated.isLocalScreenSharing,
                            sentAt = clock(),
                        ) to updated.peerId
                    } else {
                        null
                    }
                }
            if (packetToSend != null) {
                sendMidCallSignalWithRetry(
                    peerId = packetToSend.second,
                    packet = packetToSend.first,
                )
            }
        }
    }

    fun startScreenShare(permissionResultData: Any? = null) {
        scope.launch {
            val callId =
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (!current.isCallInProgress || !current.isVideoCall || current.phase != CallPhase.ACTIVE) {
                        return@withLock null
                    }
                    if (current.isLocalScreenSharing) return@withLock null
                    current.callId
                } ?: return@launch

            val result = mediaEngine.startScreenShare(permissionResultData)
            if (result.isFailure) return@launch

            val packetToSend =
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (!current.isCallInProgress || current.callId != callId || !current.isVideoCall) {
                        return@withLock null
                    }
                    if (current.isLocalScreenSharing) return@withLock null
                    val updated = current.copy(isLocalScreenSharing = true)
                    _sessionState.value = updated
                    uiNotifier.onOutgoingOrActiveCallUpdated(updated)
                    if (canSendLocalIce) {
                        P2pCallSignalPacket(
                            callId = updated.callId,
                            type = P2pCallSignalType.SCREEN_SHARE_STATE,
                            mediaType = updated.mediaType,
                            videoEnabled = true,
                            screenSharing = true,
                            sentAt = clock(),
                        ) to updated.peerId
                    } else {
                        null
                    }
                }
            if (packetToSend != null) {
                sendMidCallSignalWithRetry(
                    peerId = packetToSend.second,
                    packet = packetToSend.first,
                )
            }
        }
    }

    fun stopScreenShare() {
        scope.launch {
            val packetToSend =
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (!current.isCallInProgress || !current.isVideoCall || !current.isLocalScreenSharing) {
                        return@withLock null
                    }
                    mediaEngine.stopScreenShare()
                    val updated = current.copy(isLocalScreenSharing = false)
                    _sessionState.value = updated
                    if (updated.phase != CallPhase.INCOMING_RINGING) {
                        uiNotifier.onOutgoingOrActiveCallUpdated(updated)
                    }
                    if (canSendLocalIce) {
                        P2pCallSignalPacket(
                            callId = updated.callId,
                            type = P2pCallSignalType.SCREEN_SHARE_STATE,
                            mediaType = updated.mediaType,
                            videoEnabled = updated.isLocalVideoEnabled,
                            screenSharing = false,
                            sentAt = clock(),
                        ) to updated.peerId
                    } else {
                        null
                    }
                }
            if (packetToSend != null) {
                sendMidCallSignalWithRetry(
                    peerId = packetToSend.second,
                    packet = packetToSend.first,
                )
            }
        }
    }

    fun switchCamera() {
        val current = _sessionState.value
        if (!current.isCallInProgress || !current.isVideoCall || !current.isLocalVideoEnabled || current.isLocalScreenSharing) {
            return
        }
        mediaEngine.switchCamera()
    }

    fun getEglBaseContext(): Any? = mediaEngine.getEglBaseContext()

    fun attachLocalVideoSink(sink: Any?) = mediaEngine.attachLocalVideoSink(sink)

    fun detachLocalVideoSink(sink: Any?) = mediaEngine.detachLocalVideoSink(sink)

    fun attachRemoteVideoSink(sink: Any?) = mediaEngine.attachRemoteVideoSink(sink)

    fun detachRemoteVideoSink(sink: Any?) = mediaEngine.detachRemoteVideoSink(sink)

    fun selectAudioRoute(route: CallAudioRoute) {
        scope.launch {
            stateMutex.withLock {
                val current = _sessionState.value
                if (!current.isCallInProgress) return@withLock
                mediaEngine.selectAudioRoute(route)
                val matchedDevice = current.availableAudioDevices.firstOrNull { it.route == route }
                val updated =
                    current.copy(
                        audioRoute = route,
                        activeAudioDeviceId = matchedDevice?.id ?: current.activeAudioDeviceId,
                        activeAudioDeviceName = matchedDevice?.name ?: route.label,
                    )
                _sessionState.value = updated
                if (updated.phase != CallPhase.INCOMING_RINGING) {
                    uiNotifier.onOutgoingOrActiveCallUpdated(updated)
                }
            }
        }
    }

    fun selectAudioDevice(device: CallAudioDevice) {
        scope.launch {
            stateMutex.withLock {
                val current = _sessionState.value
                if (!current.isCallInProgress) return@withLock
                mediaEngine.selectAudioDevice(device)
                val updated =
                    current.copy(
                        audioRoute = device.route,
                        activeAudioDeviceId = device.id,
                        activeAudioDeviceName = device.name,
                    )
                _sessionState.value = updated
                if (updated.phase != CallPhase.INCOMING_RINGING) {
                    uiNotifier.onOutgoingOrActiveCallUpdated(updated)
                }
            }
        }
    }

    fun refreshAudioRoutes() {
        if (_sessionState.value.isCallInProgress) {
            mediaEngine.refreshAudioRoutes()
        }
    }

    fun openCallUiIfActive() {
        if (_sessionState.value.isCallInProgress) {
            uiNotifier.openCallScreen()
        }
    }

    fun onCallUiForegrounded() {
        scope.launch {
            stateMutex.withLock {
                val current = _sessionState.value
                if (current.isCallInProgress && current.phase != CallPhase.INCOMING_RINGING) {
                    uiNotifier.onOutgoingOrActiveCallUpdated(current)
                }
            }
        }
    }

    fun setCameraCaptureSuspended(suspended: Boolean) {
        scope.launch {
            stateMutex.withLock {
                val current = _sessionState.value
                if (current.isCallInProgress && current.isVideoCall) {
                    mediaEngine.setCameraCaptureSuspended(suspended)
                }
            }
        }
    }

    suspend fun onInboundSignal(
        senderPeerId: String,
        senderName: String,
        envelopeTimestamp: Long,
        packet: P2pCallSignalPacket,
    ) {
        stateMutex.withLock {
            when (packet.type) {
                P2pCallSignalType.INVITE ->
                    handleInboundInviteLocked(senderPeerId, senderName, envelopeTimestamp, packet)
                P2pCallSignalType.RINGING ->
                    handleInboundRingingLocked(senderPeerId, packet)
                P2pCallSignalType.ANSWER ->
                    handleInboundAnswerLocked(senderPeerId, packet)
                P2pCallSignalType.RECONNECT_OFFER ->
                    handleInboundReconnectOfferLocked(senderPeerId, packet)
                P2pCallSignalType.RECONNECT_ANSWER ->
                    handleInboundReconnectAnswerLocked(senderPeerId, packet)
                P2pCallSignalType.ICE ->
                    handleInboundIceLocked(senderPeerId, packet)
                P2pCallSignalType.HANGUP ->
                    handleInboundHangupLocked(senderPeerId, packet)
                P2pCallSignalType.REJECT ->
                    handleInboundRejectLocked(senderPeerId, packet, CallEndReason.DECLINED, "Declined")
                P2pCallSignalType.BUSY ->
                    handleInboundRejectLocked(senderPeerId, packet, CallEndReason.BUSY, "Busy on another call")
                P2pCallSignalType.VIDEO_STATE ->
                    handleInboundVideoStateLocked(senderPeerId, packet)
                P2pCallSignalType.AUDIO_STATE ->
                    handleInboundAudioStateLocked(senderPeerId, packet)
                P2pCallSignalType.SCREEN_SHARE_STATE ->
                    handleInboundScreenShareStateLocked(senderPeerId, packet)
            }
        }
    }

    @Suppress("ReturnCount")
    private suspend fun handleInboundInviteLocked(
        senderPeerId: String,
        senderName: String,
        envelopeTimestamp: Long,
        packet: P2pCallSignalPacket,
    ) {
        val resolvedName = transportBridge.resolvePeerDisplayName(senderPeerId, senderName)
        val resolvedChatId = transportBridge.resolveChatIdForPeer(senderPeerId, resolvedName)
        val effectiveTimestamp = packet.sentAt.takeIf { it > 0L } ?: envelopeTimestamp
        if (effectiveTimestamp > 0L && (clock() - effectiveTimestamp) > STALE_INVITE_THRESHOLD_MS) {
            transportBridge.logCallHistoryEvent(
                peerId = senderPeerId,
                peerName = resolvedName,
                chatId = resolvedChatId,
                callId = packet.callId,
                isOutgoing = false,
                mediaType = packet.mediaType,
                outcome = CallEndReason.MISSED,
                durationSeconds = 0L,
            )
            return
        }

        val current = _sessionState.value
        val (avatarUri, coverUri) = transportBridge.resolvePeerProfileImages(senderPeerId)
        if (current.isCallInProgress) {
            handleConcurrentInviteLocked(current, senderPeerId, resolvedName, resolvedChatId, avatarUri, coverUri, packet)
            return
        }

        if (transportBridge.isNativeCallActive()) {
            sendTerminalSignalAsync(senderPeerId, packet.callId, P2pCallSignalType.BUSY, packet.mediaType)
            transportBridge.logCallHistoryEvent(
                peerId = senderPeerId,
                peerName = resolvedName,
                chatId = resolvedChatId,
                callId = packet.callId,
                isOutgoing = false,
                mediaType = packet.mediaType,
                outcome = CallEndReason.MISSED,
                durationSeconds = 0L,
            )
            return
        }

        acceptAsIncomingRingLocked(senderPeerId, resolvedName, resolvedChatId, avatarUri, coverUri, packet)
    }

    private suspend fun handleConcurrentInviteLocked(
        current: CallSessionState,
        senderPeerId: String,
        resolvedName: String,
        resolvedChatId: String,
        avatarUri: String,
        coverUri: String,
        packet: P2pCallSignalPacket,
    ) {
        val isGlare =
            current.phase == CallPhase.OUTGOING_RINGING &&
                current.peerId.equals(senderPeerId, ignoreCase = true)
        if (!isGlare) {
            sendTerminalSignalAsync(senderPeerId, packet.callId, P2pCallSignalType.BUSY, packet.mediaType)
            return
        }
        val localPeerId = runCatching { transportBridge.getLocalPeerId() }.getOrDefault("")
        val localWins = localPeerId.isNotBlank() && localPeerId.lowercase() < senderPeerId.lowercase()
        if (localWins) {
            sendTerminalSignalAsync(senderPeerId, packet.callId, P2pCallSignalType.BUSY, packet.mediaType)
            return
        }

        ringTimeoutJob?.cancel()
        connectTimeoutJob?.cancel()
        connectTimeoutJob = null
        mediaEngine.close()
        acceptAsIncomingRingLocked(senderPeerId, resolvedName, resolvedChatId, avatarUri, coverUri, packet)
    }

    private fun acceptAsIncomingRingLocked(
        senderPeerId: String,
        resolvedName: String,
        resolvedChatId: String,
        avatarUri: String,
        coverUri: String,
        packet: P2pCallSignalPacket,
    ) {
        endedResetJob?.cancel()
        cancelRecoveryJobsLocked()
        iceRestartAttempts = 0
        isIceRestartInFlight = false
        lastIceRestartOfferAtMillis = 0L
        bufferedRemoteIceCandidates.clear()
        preInviteRemoteIceCache.remove(preInviteCacheKey(senderPeerId, packet.callId))?.let { preBuffered ->
            bufferedRemoteIceCandidates.addAll(preBuffered)
        }
        bufferedLocalIceCandidates.clear()
        canSendLocalIce = false
        hasAppliedRemoteSdp = false
        pendingIncomingOfferSdp = packet.sdp
        hasLoggedCurrentCall = false

        val isVideo = packet.mediaType == P2pCallMediaType.VIDEO
        val incoming =
            CallSessionState(
                callId = packet.callId,
                peerId = senderPeerId,
                peerName = resolvedName,
                chatId = resolvedChatId,
                avatarUri = avatarUri,
                coverUri = coverUri,
                isOutgoing = false,
                mediaType = packet.mediaType,
                phase = CallPhase.INCOMING_RINGING,
                startedAtMillis = clock(),
                statusDetail = if (isVideo) "Incoming video call" else "Incoming voice call",
                isLocalVideoEnabled = isVideo && transportBridge.isCameraPermissionGranted(),
                isRemoteVideoEnabled = isVideo && packet.videoEnabled,
            )
        _sessionState.value = incoming
        uiNotifier.onIncomingCallRinging(incoming)
        scheduleRingTimeoutLocked(packet.callId, isOutgoing = false)

        scope.launch {
            transportBridge.sendCallSignal(
                peerId = senderPeerId,
                packet =
                    P2pCallSignalPacket(
                        callId = packet.callId,
                        type = P2pCallSignalType.RINGING,
                        mediaType = packet.mediaType,
                        sentAt = clock(),
                    ),
            )
        }
    }

    private fun handleInboundRingingLocked(
        senderPeerId: String,
        packet: P2pCallSignalPacket,
    ) {
        val current = _sessionState.value
        if (!matchesActiveCall(current, senderPeerId, packet.callId)) return
        if (current.phase == CallPhase.OUTGOING_RINGING) {
            val updated = current.copy(statusDetail = "Ringing...")
            _sessionState.value = updated
            uiNotifier.onOutgoingOrActiveCallUpdated(updated)
        }
    }

    private suspend fun handleInboundAnswerLocked(
        senderPeerId: String,
        packet: P2pCallSignalPacket,
    ) {
        val current = _sessionState.value
        if (!matchesActiveCall(current, senderPeerId, packet.callId) ||
            current.phase != CallPhase.OUTGOING_RINGING
        ) {
            return
        }

        ringTimeoutJob?.cancel()
        val connecting =
            current.copy(
                phase = CallPhase.CONNECTING,
                statusDetail = "Connecting...",
                isRemoteVideoEnabled = if (current.isVideoCall) packet.videoEnabled else false,
            )
        _sessionState.value = connecting
        uiNotifier.onOutgoingOrActiveCallUpdated(connecting)
        scheduleConnectTimeoutLocked(connecting.callId)

        val setAnswerResult = mediaEngine.setRemoteAnswer(packet.sdp)
        if (setAnswerResult.isFailure) {
            finishCallLocked(
                current = connecting,
                reason = CallEndReason.FAILED,
                detail = setAnswerResult.exceptionOrNull()?.message ?: "Failed to apply call answer",
            )
        } else {
            hasAppliedRemoteSdp = true
            flushBufferedIceCandidates()
        }
    }

    private suspend fun handleInboundReconnectOfferLocked(
        senderPeerId: String,
        packet: P2pCallSignalPacket,
    ) {
        val current = _sessionState.value
        val validPhase = current.phase == CallPhase.ACTIVE || current.phase == CallPhase.RECONNECTING
        if (!matchesActiveCall(current, senderPeerId, packet.callId) || !validPhase || packet.sdp.isBlank()) {
            return
        }

        if (isIceRestartInFlight) {
            val localPeerId = runCatching { transportBridge.getLocalPeerId() }.getOrDefault("")
            val localWins = localPeerId.isNotBlank() && localPeerId.lowercase() < senderPeerId.lowercase()
            if (localWins) return
            isIceRestartInFlight = false
        }

        disconnectIceRestartJob?.cancel()
        networkChangeDebounceJob?.cancel()
        val reconnecting = transitionToReconnectingLocked(current)
        scheduleReconnectTimeoutLocked(reconnecting.callId)

        val answerResult = mediaEngine.acceptIceRestartOfferAndCreateAnswer(packet.sdp)
        if (answerResult.isSuccess) {
            val answerPacket =
                P2pCallSignalPacket(
                    callId = reconnecting.callId,
                    type = P2pCallSignalType.RECONNECT_ANSWER,
                    mediaType = reconnecting.mediaType,
                    sdp = answerResult.getOrThrow(),
                    sentAt = clock(),
                )
            scope.launch {
                sendMidCallSignalWithRetry(reconnecting.peerId, answerPacket)
            }
        }
    }

    private suspend fun handleInboundReconnectAnswerLocked(
        senderPeerId: String,
        packet: P2pCallSignalPacket,
    ) {
        val current = _sessionState.value
        val validPhase = current.phase == CallPhase.ACTIVE || current.phase == CallPhase.RECONNECTING
        if (!matchesActiveCall(current, senderPeerId, packet.callId) || !validPhase || packet.sdp.isBlank()) {
            return
        }
        isIceRestartInFlight = false
        mediaEngine.applyIceRestartAnswer(packet.sdp)
    }

    private fun handleInboundIceLocked(
        senderPeerId: String,
        packet: P2pCallSignalPacket,
    ) {
        if (packet.iceCandidate.isBlank() || packet.callId.isBlank()) return
        val current = _sessionState.value
        val candidate =
            BufferedIceCandidate(
                sdp = packet.iceCandidate,
                sdpMid = packet.iceSdpMid,
                sdpMLineIndex = packet.iceSdpMLineIndex,
            )
        if (!current.isCallInProgress) {
            val key = preInviteCacheKey(senderPeerId, packet.callId)
            val list = preInviteRemoteIceCache.getOrPut(key) { mutableListOf() }
            if (list.size < MAX_PRE_INVITE_ICE_PER_CALL) {
                list.add(candidate)
            }
            while (preInviteRemoteIceCache.size > MAX_PRE_INVITE_CALL_ENTRIES) {
                val eldestKey = preInviteRemoteIceCache.keys.firstOrNull() ?: break
                preInviteRemoteIceCache.remove(eldestKey)
            }
            return
        }
        if (!matchesActiveCall(current, senderPeerId, packet.callId)) return
        val shouldBuffer =
            !hasAppliedRemoteSdp ||
                current.phase == CallPhase.INCOMING_RINGING ||
                current.phase == CallPhase.OUTGOING_RINGING
        if (shouldBuffer) {
            bufferedRemoteIceCandidates.add(candidate)
        } else {
            mediaEngine.addRemoteIceCandidate(packet.iceCandidate, packet.iceSdpMid, packet.iceSdpMLineIndex)
        }
    }

    private suspend fun handleInboundHangupLocked(
        senderPeerId: String,
        packet: P2pCallSignalPacket,
    ) {
        val current = _sessionState.value
        if (!matchesActiveCall(current, senderPeerId, packet.callId)) return
        val reason =
            when (current.phase) {
                CallPhase.INCOMING_RINGING -> CallEndReason.MISSED
                CallPhase.OUTGOING_RINGING -> CallEndReason.CANCELED
                else -> CallEndReason.COMPLETED
            }
        val detail = if (reason == CallEndReason.MISSED) "Missed call" else "Call ended"
        finishCallLocked(current, reason, detail)
    }

    private suspend fun handleInboundRejectLocked(
        senderPeerId: String,
        packet: P2pCallSignalPacket,
        reason: CallEndReason,
        detail: String,
    ) {
        val current = _sessionState.value
        if (!matchesActiveCall(current, senderPeerId, packet.callId)) return
        finishCallLocked(current, reason, detail)
    }

    private fun handleInboundVideoStateLocked(
        senderPeerId: String,
        packet: P2pCallSignalPacket,
    ) {
        val current = _sessionState.value
        if (!matchesActiveCall(current, senderPeerId, packet.callId) || !current.isVideoCall) return
        val effectiveVideoEnabled = packet.videoEnabled || current.isRemoteScreenSharing
        if (current.isRemoteVideoEnabled != effectiveVideoEnabled) {
            _sessionState.value = current.copy(isRemoteVideoEnabled = effectiveVideoEnabled)
        }
    }

    private fun handleInboundScreenShareStateLocked(
        senderPeerId: String,
        packet: P2pCallSignalPacket,
    ) {
        val current = _sessionState.value
        if (!matchesActiveCall(current, senderPeerId, packet.callId) || !current.isVideoCall) return
        val nextRemoteScreenSharing = packet.screenSharing
        val nextRemoteVideoEnabled = if (nextRemoteScreenSharing) true else packet.videoEnabled
        if (current.isRemoteScreenSharing != nextRemoteScreenSharing ||
            current.isRemoteVideoEnabled != nextRemoteVideoEnabled
        ) {
            _sessionState.value =
                current.copy(
                    isRemoteScreenSharing = nextRemoteScreenSharing,
                    isRemoteVideoEnabled = nextRemoteVideoEnabled,
                )
        }
    }

    private fun handleInboundAudioStateLocked(
        senderPeerId: String,
        packet: P2pCallSignalPacket,
    ) {
        val current = _sessionState.value
        if (!matchesActiveCall(current, senderPeerId, packet.callId)) return
        val nextSpeaking = if (packet.audioMuted) false else current.isRemoteSpeaking
        if (current.isRemoteMuted != packet.audioMuted || current.isRemoteSpeaking != nextSpeaking) {
            _sessionState.value =
                current.copy(
                    isRemoteMuted = packet.audioMuted,
                    isRemoteSpeaking = nextSpeaking,
                )
        }
    }

    private suspend fun finishCallLocked(
        current: CallSessionState,
        reason: CallEndReason,
        detail: String,
    ) {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        connectTimeoutJob?.cancel()
        connectTimeoutJob = null
        cancelRecoveryJobsLocked()
        iceRestartAttempts = 0
        isIceRestartInFlight = false
        lastIceRestartOfferAtMillis = 0L
        bufferedRemoteIceCandidates.clear()
        bufferedLocalIceCandidates.clear()
        canSendLocalIce = false
        hasAppliedRemoteSdp = false
        pendingIncomingOfferSdp = ""

        val durationSeconds =
            if (current.connectedAtMillis > 0L) {
                ((clock() - current.connectedAtMillis).coerceAtLeast(0L)) / 1000L
            } else {
                0L
            }
        val ended =
            current.copy(
                phase = CallPhase.ENDED,
                endReason = reason,
                statusDetail = detail,
                isRemoteSpeaking = false,
            )
        _sessionState.value = ended
        uiNotifier.onCallEnded(ended)
        mediaEngine.close()

        if (!hasLoggedCurrentCall && current.peerId.isNotBlank() && current.callId.isNotBlank()) {
            hasLoggedCurrentCall = true
            transportBridge.logCallHistoryEvent(
                peerId = current.peerId,
                peerName = current.peerName,
                chatId = current.chatId,
                callId = current.callId,
                isOutgoing = current.isOutgoing,
                mediaType = current.mediaType,
                outcome = reason,
                durationSeconds = durationSeconds,
            )
        }

        endedResetJob?.cancel()
        endedResetJob =
            scope.launch {
                delay(ENDED_STATE_LINGER_MS)
                stateMutex.withLock {
                    val latest = _sessionState.value
                    if (latest.phase == CallPhase.ENDED && latest.callId == ended.callId) {
                        _sessionState.value = CallSessionState()
                    }
                }
            }
    }

    private fun scheduleRingTimeoutLocked(
        callId: String,
        isOutgoing: Boolean,
    ) {
        ringTimeoutJob?.cancel()
        ringTimeoutJob =
            scope.launch {
                delay(RING_TIMEOUT_MS)
                stateMutex.withLock {
                    val current = _sessionState.value
                    val isMatchingRing =
                        current.callId == callId &&
                            (current.phase == CallPhase.OUTGOING_RINGING || current.phase == CallPhase.INCOMING_RINGING)
                    if (!isMatchingRing) return@withLock
                    if (isOutgoing) {
                        sendTerminalSignalAsync(current.peerId, current.callId, P2pCallSignalType.HANGUP, current.mediaType)
                        finishCallLocked(current, CallEndReason.TIMEOUT, "No answer")
                    } else {
                        finishCallLocked(current, CallEndReason.MISSED, "Missed call")
                    }
                }
            }
    }

    private fun emitTransientFailure(
        peerId: String,
        peerName: String,
        chatId: String,
        detail: String,
    ) {
        val callId = UUID.randomUUID().toString()
        val failed =
            CallSessionState(
                callId = callId,
                peerId = peerId,
                peerName = peerName,
                chatId = chatId,
                isOutgoing = true,
                phase = CallPhase.ENDED,
                endReason = CallEndReason.FAILED,
                statusDetail = detail,
            )
        _sessionState.value = failed
        uiNotifier.openCallScreen()
        endedResetJob?.cancel()
        endedResetJob =
            scope.launch {
                delay(ENDED_STATE_LINGER_MS)
                stateMutex.withLock {
                    if (_sessionState.value.callId == callId) {
                        _sessionState.value = CallSessionState()
                    }
                }
            }
    }

    private fun sendTerminalSignalAsync(
        peerId: String,
        callId: String,
        type: P2pCallSignalType,
        mediaType: P2pCallMediaType,
    ) {
        if (peerId.isBlank() || callId.isBlank()) return
        scope.launch {
            transportBridge.sendCallSignal(
                peerId = peerId,
                packet =
                    P2pCallSignalPacket(
                        callId = callId,
                        type = type,
                        mediaType = mediaType,
                        sentAt = clock(),
                    ),
            )
        }
    }

    private fun flushBufferedIceCandidates() {
        val snapshot = bufferedRemoteIceCandidates.toList()
        bufferedRemoteIceCandidates.clear()
        snapshot.forEach { candidate ->
            mediaEngine.addRemoteIceCandidate(candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex)
        }
    }

    private fun transitionToReconnectingLocked(current: CallSessionState): CallSessionState {
        if (current.phase == CallPhase.RECONNECTING) return current
        val updated =
            current.copy(
                phase = CallPhase.RECONNECTING,
                statusDetail = "Reconnecting...",
            )
        _sessionState.value = updated
        uiNotifier.onOutgoingOrActiveCallUpdated(updated)
        return updated
    }

    private fun scheduleReconnectTimeoutLocked(callId: String) {
        if (reconnectTimeoutJob?.isActive == true) return
        reconnectTimeoutJob =
            scope.launch {
                delay(RECONNECT_TIMEOUT_MS)
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (current.callId == callId && current.phase == CallPhase.RECONNECTING) {
                        finishCallLocked(current, CallEndReason.FAILED, "Connection lost")
                    }
                }
            }
    }

    private fun scheduleDisconnectIceRestartLocked(callId: String) {
        disconnectIceRestartJob?.cancel()
        disconnectIceRestartJob =
            scope.launch {
                delay(DISCONNECT_ICE_RESTART_DELAY_MS)
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (current.callId == callId &&
                        current.phase == CallPhase.RECONNECTING &&
                        !isIceRestartInFlight
                    ) {
                        triggerIceRestartLocked(current, "Connection interrupted")
                    }
                }
            }
    }

    private fun scheduleNetworkChangeIceRestartLocked(callId: String) {
        networkChangeDebounceJob?.cancel()
        networkChangeDebounceJob =
            scope.launch {
                delay(NETWORK_CHANGE_DEBOUNCE_MS)
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (current.callId == callId &&
                        (current.phase == CallPhase.ACTIVE || current.phase == CallPhase.RECONNECTING)
                    ) {
                        triggerIceRestartLocked(current, "Network changed")
                    }
                }
            }
    }

    private suspend fun triggerIceRestartLocked(
        current: CallSessionState,
        reason: String,
    ) {
        if (current.phase != CallPhase.ACTIVE && current.phase != CallPhase.RECONNECTING) return
        if (iceRestartAttempts >= MAX_ICE_RESTART_ATTEMPTS) {
            finishCallLocked(current, CallEndReason.FAILED, reason.ifBlank { "Connection lost" })
            return
        }
        iceRestartAttempts++
        isIceRestartInFlight = true
        lastIceRestartOfferAtMillis = clock()

        val offerResult = mediaEngine.createIceRestartOffer()
        if (offerResult.isFailure) {
            isIceRestartInFlight = false
            if (iceRestartAttempts >= MAX_ICE_RESTART_ATTEMPTS) {
                finishCallLocked(
                    current = current,
                    reason = CallEndReason.FAILED,
                    detail = offerResult.exceptionOrNull()?.message ?: "Connection lost",
                )
            }
            return
        }

        val packet =
            P2pCallSignalPacket(
                callId = current.callId,
                type = P2pCallSignalType.RECONNECT_OFFER,
                mediaType = current.mediaType,
                sdp = offerResult.getOrThrow(),
                sentAt = clock(),
            )
        scope.launch {
            val sent = sendMidCallSignalWithRetry(current.peerId, packet)
            if (sent.isFailure) {
                stateMutex.withLock {
                    if (_sessionState.value.callId == current.callId) {
                        isIceRestartInFlight = false
                    }
                }
            }
        }
    }

    private suspend fun sendMidCallSignalWithRetry(
        peerId: String,
        packet: P2pCallSignalPacket,
    ): Result<String> {
        var result: Result<String> = Result.failure(IllegalStateException("Signal not sent"))
        var attempt = 0
        while (attempt < SIGNAL_RETRY_MAX_ATTEMPTS) {
            val activeSameCall =
                stateMutex.withLock {
                    val current = _sessionState.value
                    current.isCallInProgress && current.callId == packet.callId
                }
            if (!activeSameCall) {
                result = Result.failure(IllegalStateException("Call ended"))
                break
            }
            result = transportBridge.sendCallSignal(peerId = peerId, packet = packet)
            if (result.isSuccess || attempt == SIGNAL_RETRY_MAX_ATTEMPTS - 1) {
                break
            }
            delay(SIGNAL_RETRY_BASE_DELAY_MS * (attempt + 1))
            attempt++
        }
        return result
    }

    private fun scheduleConnectTimeoutLocked(callId: String) {
        connectTimeoutJob?.cancel()
        connectTimeoutJob =
            scope.launch {
                delay(CONNECT_TIMEOUT_MS)
                stateMutex.withLock {
                    val current = _sessionState.value
                    if (current.callId == callId && current.phase == CallPhase.CONNECTING) {
                        sendTerminalSignalAsync(
                            current.peerId,
                            current.callId,
                            P2pCallSignalType.HANGUP,
                            current.mediaType,
                        )
                        finishCallLocked(current, CallEndReason.FAILED, "Connection timed out")
                    }
                }
            }
    }

    private fun drainLocalIceBufferLocked(): List<BufferedIceCandidate> {
        val snapshot = bufferedLocalIceCandidates.toList()
        bufferedLocalIceCandidates.clear()
        return snapshot
    }

    private suspend fun flushLocalIceCandidates(
        peerId: String,
        callId: String,
        mediaType: P2pCallMediaType,
        candidates: List<BufferedIceCandidate>,
    ) {
        candidates.forEach { candidate ->
            sendMidCallSignalWithRetry(
                peerId = peerId,
                packet =
                    P2pCallSignalPacket(
                        callId = callId,
                        type = P2pCallSignalType.ICE,
                        mediaType = mediaType,
                        iceCandidate = candidate.sdp,
                        iceSdpMid = candidate.sdpMid,
                        iceSdpMLineIndex = candidate.sdpMLineIndex,
                        sentAt = clock(),
                    ),
            )
        }
    }

    private fun preInviteCacheKey(
        peerId: String,
        callId: String,
    ): String = "${peerId.trim().lowercase()}:${callId.trim()}"

    private fun cancelRecoveryJobsLocked() {
        reconnectTimeoutJob?.cancel()
        reconnectTimeoutJob = null
        disconnectIceRestartJob?.cancel()
        disconnectIceRestartJob = null
        networkChangeDebounceJob?.cancel()
        networkChangeDebounceJob = null
    }

    private fun matchesActiveCall(
        current: CallSessionState,
        senderPeerId: String,
        callId: String,
    ): Boolean =
        current.isCallInProgress &&
            current.callId == callId &&
            current.peerId.equals(senderPeerId, ignoreCase = true)

    private fun deriveTransportMode(endpointHint: String): CallTransportMode? =
        when {
            endpointHint.isBlank() -> null
            endpointHint.startsWith("wss://", ignoreCase = true) ||
                endpointHint.startsWith("ws://", ignoreCase = true) -> CallTransportMode.RELAY
            endpointHint.contains("100.") -> CallTransportMode.VPN
            else -> CallTransportMode.DIRECT_LAN
        }

    private data class BufferedIceCandidate(
        val sdp: String,
        val sdpMid: String,
        val sdpMLineIndex: Int,
    )

    companion object {
        const val DISMISSED_ELSEWHERE_DETAIL = "Answered on another device"
        const val STALE_INVITE_THRESHOLD_MS = 35_000L
        const val RING_TIMEOUT_MS = 45_000L
        const val CONNECT_TIMEOUT_MS = 30_000L
        const val WAKE_RETRY_DELAY_MS = 2_500L
        const val RECONNECT_TIMEOUT_MS = 30_000L
        const val DISCONNECT_ICE_RESTART_DELAY_MS = 2_500L
        const val NETWORK_CHANGE_DEBOUNCE_MS = 600L
        const val ICE_RESTART_COOLDOWN_MS = 3_000L
        const val MAX_ICE_RESTART_ATTEMPTS = 3
        private const val SIGNAL_RETRY_BASE_DELAY_MS = 800L
        private const val SIGNAL_RETRY_MAX_ATTEMPTS = 3
        private const val ENDED_STATE_LINGER_MS = 1_600L
        private const val MAX_PRE_INVITE_CALL_ENTRIES = 8
        private const val MAX_PRE_INVITE_ICE_PER_CALL = 16
    }
}
