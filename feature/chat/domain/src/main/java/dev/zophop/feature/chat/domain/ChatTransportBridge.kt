package dev.zophop.feature.chat.domain

import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichPayload
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.PreparedMediaAttachment
import kotlinx.coroutines.flow.StateFlow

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

    suspend fun sendTypingSignal(
        peer: P2pPeerConfig,
        chatId: String,
        isTyping: Boolean,
    )

    suspend fun syncListenerState(forceRestart: Boolean = false)

    suspend fun refreshConnectedDevicesStatus()

    suspend fun sendReadReceiptsForChat(chatId: String)

    suspend fun deleteMessageForEveryone(messageId: String)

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
}
