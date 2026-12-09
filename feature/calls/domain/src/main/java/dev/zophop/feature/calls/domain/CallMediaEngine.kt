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
    }

    fun setListener(listener: Listener?)

    suspend fun createOffer(
        callId: String,
        displayName: String,
        endpointHint: String = "",
        iceConfig: CallIceConfig = CallIceConfig(),
    ): Result<String>

    suspend fun acceptOfferAndCreateAnswer(
        callId: String,
        displayName: String,
        remoteOfferSdp: String,
        endpointHint: String = "",
        iceConfig: CallIceConfig = CallIceConfig(),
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
