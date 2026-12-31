package dev.zophop.feature.calls.domain

import dev.zophop.domain.model.AppJson
import kotlinx.serialization.Serializable

@Serializable
enum class P2pCallSignalType {
    INVITE,
    RINGING,
    ANSWER,
    RECONNECT_OFFER,
    RECONNECT_ANSWER,
    ICE,
    HANGUP,
    REJECT,
    BUSY,
    VIDEO_STATE,
    AUDIO_STATE,
    SCREEN_SHARE_STATE,
}

@Serializable
enum class P2pCallMediaType {
    AUDIO,
    VIDEO,
}

@Serializable
data class P2pCallSignalPacket(
    val v: Int = 1,
    val callId: String,
    val type: P2pCallSignalType,
    val mediaType: P2pCallMediaType = P2pCallMediaType.AUDIO,
    val sdp: String = "",
    val iceCandidate: String = "",
    val iceSdpMid: String = "",
    val iceSdpMLineIndex: Int = 0,
    val reason: String = "",
    val sentAt: Long = 0L,
    val videoEnabled: Boolean = true,
    val audioMuted: Boolean = false,
    val screenSharing: Boolean = false,
)

object CallSignalCodec {
    fun encode(packet: P2pCallSignalPacket): String = AppJson.encodeToString(packet)

    fun decode(rawBody: String): P2pCallSignalPacket? =
        runCatching { AppJson.decodeFromString<P2pCallSignalPacket>(rawBody) }
            .getOrNull()
            ?.takeIf { it.callId.isNotBlank() }
}

enum class CallPhase {
    IDLE,
    OUTGOING_RINGING,
    INCOMING_RINGING,
    CONNECTING,
    ACTIVE,
    RECONNECTING,
    ENDED,
}

enum class CallAudioRoute(
    val label: String,
) {
    EARPIECE("Phone"),
    SPEAKER("Speaker"),
    BLUETOOTH("Bluetooth"),
    WIRED_HEADSET("Headset"),
}

data class CallAudioDevice(
    val id: String,
    val route: CallAudioRoute,
    val name: String,
) {
    companion object {
        const val ID_EARPIECE = "route_earpiece"
        const val ID_SPEAKER = "route_speaker"

        fun defaultDevices(): List<CallAudioDevice> =
            listOf(
                CallAudioDevice(id = ID_EARPIECE, route = CallAudioRoute.EARPIECE, name = CallAudioRoute.EARPIECE.label),
                CallAudioDevice(id = ID_SPEAKER, route = CallAudioRoute.SPEAKER, name = CallAudioRoute.SPEAKER.label),
            )
    }
}

enum class CallEndReason {
    COMPLETED,
    DECLINED,
    BUSY,
    MISSED,
    TIMEOUT,
    CANCELED,
    FAILED,
}

enum class CallTransportMode(
    val label: String,
) {
    DIRECT_LAN("Direct LAN"),
    VPN("VPN"),
    DIRECT_P2P("Direct P2P"),
    STUN("Direct STUN"),
    RELAY("Relay"),
}

data class CallSessionState(
    val callId: String = "",
    val peerId: String = "",
    val peerName: String = "",
    val chatId: String = "",
    val avatarUri: String = "",
    val coverUri: String = "",
    val isOutgoing: Boolean = false,
    val mediaType: P2pCallMediaType = P2pCallMediaType.AUDIO,
    val phase: CallPhase = CallPhase.IDLE,
    val isMuted: Boolean = false,
    val audioRoute: CallAudioRoute = CallAudioRoute.EARPIECE,
    val availableAudioRoutes: List<CallAudioRoute> = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
    val activeAudioDeviceId: String = CallAudioDevice.ID_EARPIECE,
    val activeAudioDeviceName: String = CallAudioRoute.EARPIECE.label,
    val availableAudioDevices: List<CallAudioDevice> = CallAudioDevice.defaultDevices(),
    val transportMode: CallTransportMode? = null,
    val startedAtMillis: Long = 0L,
    val connectedAtMillis: Long = 0L,
    val endReason: CallEndReason? = null,
    val statusDetail: String = "",
    val isLocalVideoEnabled: Boolean = true,
    val isRemoteVideoEnabled: Boolean = true,
    val isRemoteMuted: Boolean = false,
    val isRemoteSpeaking: Boolean = false,
    val isFrontCamera: Boolean = true,
    val isLocalScreenSharing: Boolean = false,
    val isRemoteScreenSharing: Boolean = false,
) {
    val isVideoCall: Boolean
        get() = mediaType == P2pCallMediaType.VIDEO

    val isCallInProgress: Boolean
        get() =
            phase == CallPhase.OUTGOING_RINGING ||
                phase == CallPhase.INCOMING_RINGING ||
                phase == CallPhase.CONNECTING ||
                phase == CallPhase.ACTIVE ||
                phase == CallPhase.RECONNECTING
}

data class CallIceServer(
    val urls: List<String>,
    val username: String = "",
    val credential: String = "",
) {
    override fun toString(): String =
        "CallIceServer(urls=$urls, username=$username, credential=${if (credential.isBlank()) "<empty>" else "***"})"
}

enum class CallVideoQualityPreset(
    val key: String,
    val label: String,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxFps: Int,
    val minBitrateBps: Int,
    val maxBitrateBps: Int,
    val dataUsageSummary: String,
) {
    DATA_SAVER(
        key = "DATA_SAVER",
        label = "Data Saver (360p)",
        maxWidth = 640,
        maxHeight = 360,
        maxFps = 15,
        minBitrateBps = 120_000,
        maxBitrateBps = 350_000,
        dataUsageSummary = "Up to ~2.6 MB/min (~155 MB/hr)",
    ),
    BALANCED(
        key = "BALANCED",
        label = "Balanced (480p)",
        maxWidth = 854,
        maxHeight = 480,
        maxFps = 24,
        minBitrateBps = 200_000,
        maxBitrateBps = 900_000,
        dataUsageSummary = "Up to ~6.8 MB/min (~405 MB/hr)",
    ),
    HD(
        key = "HD",
        label = "HD (720p)",
        maxWidth = 1280,
        maxHeight = 720,
        maxFps = 30,
        minBitrateBps = 300_000,
        maxBitrateBps = 2_500_000,
        dataUsageSummary = "Up to ~18.8 MB/min (~1.1 GB/hr)",
    ),
    ;

    companion object {
        fun fromKey(raw: String): CallVideoQualityPreset =
            entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) } ?: HD
    }
}

enum class CallAudioQualityPreset(
    val key: String,
    val label: String,
    val maxBitrateBps: Int,
    val dataUsageSummary: String,
) {
    DATA_SAVER(
        key = "DATA_SAVER",
        label = "Data Saver (16 kbps)",
        maxBitrateBps = 16_000,
        dataUsageSummary = "~0.12 MB/min (~7 MB/hr)",
    ),
    STANDARD(
        key = "STANDARD",
        label = "Standard (32 kbps)",
        maxBitrateBps = 32_000,
        dataUsageSummary = "~0.24 MB/min (~14 MB/hr)",
    ),
    HIGH(
        key = "HIGH",
        label = "High (64 kbps)",
        maxBitrateBps = 64_000,
        dataUsageSummary = "~0.48 MB/min (~29 MB/hr)",
    ),
    ;

    companion object {
        fun fromKey(raw: String): CallAudioQualityPreset =
            entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) } ?: STANDARD
    }
}

data class CallIceConfig(
    val iceServers: List<CallIceServer> = emptyList(),
    val forceRelay: Boolean = false,
    val videoQuality: CallVideoQualityPreset = CallVideoQualityPreset.HD,
    val audioQuality: CallAudioQualityPreset = CallAudioQualityPreset.STANDARD,
)
