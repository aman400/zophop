package dev.zophop.feature.calls.domain

interface CallTransportBridge {
    suspend fun sendCallSignal(
        peerId: String,
        packet: P2pCallSignalPacket,
    ): Result<String>

    suspend fun getLocalPeerId(): String

    suspend fun resolvePeerDisplayName(
        peerId: String,
        fallbackName: String,
    ): String

    suspend fun resolveChatIdForPeer(
        peerId: String,
        fallbackName: String,
    ): String

    suspend fun resolvePeerProfileImages(peerId: String): Pair<String, String> = "" to ""

    @Suppress("LongParameterList")
    suspend fun logCallHistoryEvent(
        peerId: String,
        peerName: String,
        chatId: String,
        callId: String,
        isOutgoing: Boolean,
        mediaType: P2pCallMediaType,
        outcome: CallEndReason,
        durationSeconds: Long,
    )

    fun isRecordAudioPermissionGranted(): Boolean

    fun isCameraPermissionGranted(): Boolean = false

    suspend fun getIceConfig(): CallIceConfig = CallIceConfig()

    suspend fun sendWakePingIfConfigured(
        peerId: String,
        callId: String,
        mediaType: P2pCallMediaType = P2pCallMediaType.AUDIO,
    ): Boolean = false

    fun isNativeCallActive(): Boolean = false

    suspend fun onNetworkChangedRefresh() {}
}
