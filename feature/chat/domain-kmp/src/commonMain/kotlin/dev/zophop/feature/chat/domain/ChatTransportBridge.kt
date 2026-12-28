package dev.zophop.feature.chat.domain

import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.LiveLocationMode
import dev.zophop.data.LiveLocationPolicyStatus
import dev.zophop.data.PeerLocationSharePolicy
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.PreparedMediaAttachment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class ChatLiveLocationSession(
    val sessionId: String,
    val chatId: String,
    val peerId: String,
    val isOutgoing: Boolean,
    val mode: String = LiveLocationMode.TIMED,
    val isActive: Boolean = true,
    val isApproximate: Boolean = false,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val bearingDegrees: Float = -1f,
    val speedMps: Float = -1f,
    val updatedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L,
    val stoppedAtMs: Long = 0L,
    val status: String = LiveLocationPolicyStatus.ACTIVE,
) {
    fun isEffectivelyActive(nowMs: Long = chatDomainCurrentEpochMillis()): Boolean {
        if (!isActive) return false
        if (mode == LiveLocationMode.TIMED && expiresAtMs > 0L && nowMs >= expiresAtMs) return false
        return true
    }
}

/**
 * Bridge connecting the :feature:chat modules to the host application's P2P transport
 * and notification reply infrastructure.
 */
interface ChatTransportBridge {
    val discoveredMdnsPeers: StateFlow<List<DiscoveredMdnsPeer>>
    val peerReachability: StateFlow<Map<String, Boolean>>
    val isRefreshingConnectedDevices: StateFlow<Boolean>
    val externalReplyTargetsVersion: StateFlow<Long>
    val remoteTypingState: StateFlow<Map<String, Boolean>>
    val liveLocationSessions: StateFlow<Map<String, ChatLiveLocationSession>>
        get() = MutableStateFlow(emptyMap())
    val peerLocationPolicies: StateFlow<Map<String, PeerLocationSharePolicy>>
        get() = MutableStateFlow(emptyMap())
    val liveLocationPermissionWarning: StateFlow<Boolean>
        get() = MutableStateFlow(false)

    suspend fun sendTypingSignal(
        peer: P2pPeerConfig,
        chatId: String,
        isTyping: Boolean,
    )

    suspend fun syncListenerState(forceRestart: Boolean = false)

    suspend fun refreshConnectedDevicesStatus()

    suspend fun sendReadReceiptsForChat(chatId: String)

    suspend fun deleteMessageForEveryone(messageId: String)

    suspend fun deleteMessageForEveryone(
        messageId: String,
        deleteMedia: Boolean,
    ) = deleteMessageForEveryone(messageId)

    suspend fun editChatMessage(
        messageId: String,
        newBody: String,
    ): Boolean = false

    suspend fun sendDirectChatMessageToPeer(
        peer: P2pPeerConfig,
        chatId: String,
        chatTitle: String,
        body: String,
        replyTo: ChatMessageEntity? = null,
    )

    @Suppress("LongParameterList")
    suspend fun sendRichChatMessageToPeer(
        peer: P2pPeerConfig,
        chatId: String,
        chatTitle: String,
        messageType: String,
        body: String,
        payload: ChatRichPayload,
        mediaBytes: ByteArray? = null,
        replyTo: ChatMessageEntity? = null,
    )

    @Suppress("LongParameterList")
    suspend fun sendPhotoAlbumToPeer(
        peer: P2pPeerConfig,
        chatId: String,
        chatTitle: String,
        attachments: List<PreparedMediaAttachment>,
        caption: String,
        replyTo: ChatMessageEntity? = null,
    )

    suspend fun toggleChatMessageReaction(
        message: ChatMessageEntity,
        emoji: String,
        targetPeerId: String,
    )

    suspend fun retryChatMessage(messageId: String)

    suspend fun retryQueuedChatMessages(chatId: String? = null)

    suspend fun cancelQueuedChatMessage(messageId: String)

    suspend fun pauseChatTransfer(messageId: String) {}

    suspend fun updatePeerDeliveryPolicy(
        peerId: String,
        requireVpnOverride: Boolean?,
        requireHealthCheckOverride: Boolean?,
        preconditionIds: List<String>,
        maxAutoRetriesOverride: Int?,
    )

    fun hasExternalReplyTarget(
        chatId: String,
        chatTitle: String,
        messages: List<ChatMessageEntity>,
        explicitKey: String = "",
    ): Boolean

    fun sendExternalNotificationReply(
        chatId: String,
        chatTitle: String,
        messages: List<ChatMessageEntity>,
        body: String,
        explicitKey: String = "",
    ): ChatMessageEntity?

    suspend fun startTimedLiveLocation(
        peerId: String,
        chatId: String,
        durationMs: Long,
        isApproximate: Boolean,
    ): Result<String> = Result.failure(UnsupportedOperationException("Live location unavailable"))

    suspend fun stopTimedLiveLocation(peerId: String) {}

    suspend fun setAlwaysLiveLocation(
        peerId: String,
        chatId: String,
        enabled: Boolean,
        isApproximate: Boolean,
        sendAnchorMessage: Boolean = false,
    ) {}

    suspend fun requestPeerLiveLocation(
        peerId: String,
        chatId: String,
        sessionId: String,
    ) {}

    suspend fun sendLiveLocationWatchHeartbeat(
        peerId: String,
        chatId: String,
        sessionId: String,
        isStart: Boolean,
    ) {}

    suspend fun sendLiveLocationWatchStop(
        peerId: String,
        chatId: String,
        sessionId: String,
    ) {}

    fun syncLiveLocationBackgroundEngines() {}

    suspend fun ensureLocalIdentity(): P2pIdentity =
        throw UnsupportedOperationException("Local identity unavailable")

    suspend fun updateLocalProfile(
        deviceName: String? = null,
        username: String? = null,
        avatarUri: String? = null,
        coverUri: String? = null,
    ): P2pIdentity = throw UnsupportedOperationException("Local identity unavailable")
}
