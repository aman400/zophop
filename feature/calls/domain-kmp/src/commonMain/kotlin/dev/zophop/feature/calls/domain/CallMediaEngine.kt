package dev.zophop.feature.calls.domain

interface CallMediaEngine {
    interface Listener {
        fun onLocalIceCandidate(
            candidateSdp: String,
            sdpMid: String,
            sdpMLineIndex: Int,
        )

        fun onConnected(transportMode: CallTransportMode?)

        fun onReconnecting()

        fun onIceRestartRequested(reason: String = "Connection interrupted") {}

        fun onNetworkChanged() {}

        fun onFailed(reason: String)

        fun onAudioRouteChanged(
            activeRoute: CallAudioRoute,
            availableRoutes: List<CallAudioRoute>,
            activeDevice: CallAudioDevice? = null,
            availableDevices: List<CallAudioDevice> = emptyList(),
        )

        fun onRemoteVideoStateChanged(enabled: Boolean) {}

        fun onRemoteSpeakingChanged(isSpeaking: Boolean) {}

        fun onLocalCameraFacingChanged(isFront: Boolean) {}

        fun onLocalScreenShareStateChanged(active: Boolean) {}
    }

    fun setListener(listener: Listener?)

    suspend fun createOffer(
        callId: String,
        displayName: String,
        endpointHint: String = "",
        iceConfig: CallIceConfig = CallIceConfig(),
        mediaType: P2pCallMediaType = P2pCallMediaType.AUDIO,
    ): Result<String>

    suspend fun acceptOfferAndCreateAnswer(
        callId: String,
        displayName: String,
        remoteOfferSdp: String,
        endpointHint: String = "",
        iceConfig: CallIceConfig = CallIceConfig(),
        mediaType: P2pCallMediaType = P2pCallMediaType.AUDIO,
    ): Result<String>

    suspend fun setRemoteAnswer(remoteAnswerSdp: String): Result<Unit>

    suspend fun createIceRestartOffer(): Result<String> =
        Result.failure(UnsupportedOperationException("ICE restart not supported"))

    suspend fun acceptIceRestartOfferAndCreateAnswer(remoteOfferSdp: String): Result<String> =
        Result.failure(UnsupportedOperationException("ICE restart not supported"))

    suspend fun applyIceRestartAnswer(remoteAnswerSdp: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("ICE restart not supported"))

    fun addRemoteIceCandidate(
        candidateSdp: String,
        sdpMid: String,
        sdpMLineIndex: Int,
    )

    fun setMuted(muted: Boolean)

    fun setLocalVideoEnabled(enabled: Boolean) {}

    fun setCameraCaptureSuspended(suspended: Boolean) {}

    fun switchCamera() {}

    suspend fun startScreenShare(permissionResultData: Any? = null): Result<Unit> =
        Result.failure(UnsupportedOperationException("Screen sharing not supported"))

    fun stopScreenShare() {}

    fun attachLocalVideoSink(sink: Any?) {}

    fun detachLocalVideoSink(sink: Any?) {
        attachLocalVideoSink(null)
    }

    fun attachRemoteVideoSink(sink: Any?) {}

    fun detachRemoteVideoSink(sink: Any?) {
        attachRemoteVideoSink(null)
    }

    fun getEglBaseContext(): Any? = null

    fun selectAudioRoute(route: CallAudioRoute)

    fun selectAudioDevice(device: CallAudioDevice) {
        selectAudioRoute(device.route)
    }

    fun refreshAudioRoutes() {}

    fun close()
}

interface CallUiNotifier {
    fun onIncomingCallRinging(state: CallSessionState)

    fun onOutgoingOrActiveCallUpdated(state: CallSessionState)

    fun onCallEnded(state: CallSessionState)

    fun openCallScreen()
}
