package dev.zophop.bridge

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.CredentialRepository
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ExternalNotificationReplyRegistry
import dev.zophop.feature.chat.domain.ChatTransportBridge
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.PreparedMediaAttachment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppChatTransportBridge
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val credentialRepository: CredentialRepository,
        private val p2pServiceManager: P2pServiceManager,
    ) : ChatTransportBridge {
        private val appContext = context.applicationContext ?: context
        private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        private val _peerReachability = MutableStateFlow<Map<String, Boolean>>(emptyMap())
        override val peerReachability: StateFlow<Map<String, Boolean>> = _peerReachability.asStateFlow()

        private val _isRefreshingConnectedDevices = MutableStateFlow(false)
        override val isRefreshingConnectedDevices: StateFlow<Boolean> = _isRefreshingConnectedDevices.asStateFlow()

        override val discoveredMdnsPeers: StateFlow<List<DiscoveredMdnsPeer>> =
            p2pServiceManager.discoveredMdnsPeers

        override val externalReplyTargetsVersion: StateFlow<Long> =
            ExternalNotificationReplyRegistry.changes

        override val remoteTypingState: StateFlow<Map<String, Boolean>> =
            p2pServiceManager.remoteTypingState

        override suspend fun sendTypingSignal(
            peer: P2pPeerConfig,
            chatId: String,
            isTyping: Boolean,
        ) {
            p2pServiceManager.sendTypingSignal(peer, chatId, isTyping)
        }

        override suspend fun syncListenerState(forceRestart: Boolean) {
            p2pServiceManager.syncListenerState(forceRestart = forceRestart)
        }

        override suspend fun refreshConnectedDevicesStatus() {
            if (_isRefreshingConnectedDevices.value) return
            _isRefreshingConnectedDevices.value = true
            try {
                p2pServiceManager.startMdnsDiscovery()
                val peers = P2pIdentityStore.getAllPeers(credentialRepository)
                val updates = mutableMapOf<String, Boolean>()
                for (peer in peers) {
                    val reachable = p2pServiceManager.pingPeer(peer).isSuccess
                    updates[peer.peerId] = reachable
                    if (reachable) {
                        p2pServiceManager.syncPendingChatMessages(targetPeerId = peer.peerId, ignoreBackoff = true)
                    }
                }
                if (updates.isNotEmpty()) {
                    _peerReachability.value = _peerReachability.value + updates
                }
            } finally {
                _isRefreshingConnectedDevices.value = false
            }
        }

        override suspend fun sendReadReceiptsForChat(chatId: String) {
            p2pServiceManager.sendReadReceiptsForChat(chatId)
        }

        override suspend fun deleteMessageForEveryone(messageId: String) {
            p2pServiceManager.deleteMessageForEveryone(messageId)
        }

        override suspend fun sendDirectChatMessageToPeer(
            peer: P2pPeerConfig,
            chatId: String,
            chatTitle: String,
            body: String,
            replyTo: ChatMessageEntity?,
        ) {
            val trimmed = body.trim()
            if (trimmed.isBlank()) return
            val message =
                ChatMessageEntity(
                    id = UUID.randomUUID().toString(),
                    chatId = chatId,
                    chatTitle = chatTitle,
                    sender = "You",
                    body = trimmed,
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = peer.peerId,
                    deliveryStatus = ChatDeliveryStatus.PENDING,
                    replyToMessageId = replyTo?.id.orEmpty(),
                    replyToSender = replyTo?.sender?.ifBlank { chatTitle }.orEmpty(),
                    replyToPreview = replyTo?.let(ChatRichContentFormatter::formatReplyPreview).orEmpty(),
                    replyToType = replyTo?.messageType.orEmpty(),
                )
            backgroundScope.launch {
                backgroundScope.launch {
                    backgroundScope.launch {
                        ChatNotificationHelper.publishConversationShortcut(appContext, chatId, chatTitle, peer.peerId)
                    }
                }
            }
            p2pServiceManager.enqueueAndSyncOutgoingMessage(message)
        }

        @Suppress("LongParameterList")
        override suspend fun sendRichChatMessageToPeer(
            peer: P2pPeerConfig,
            chatId: String,
            chatTitle: String,
            messageType: String,
            body: String,
            payload: ChatRichPayload,
            mediaBytes: ByteArray?,
            replyTo: ChatMessageEntity?,
        ) {
            backgroundScope.launch {
                backgroundScope.launch {
                    ChatNotificationHelper.publishConversationShortcut(appContext, chatId, chatTitle, peer.peerId)
                }
            }
            if (mediaBytes != null && payload.mediaId.isNotBlank()) {
                val saved = ChatMediaStore.saveEncryptedMedia(appContext, payload.mediaId, mediaBytes)
                if (!saved) return
            }
            val message =
                ChatMessageEntity(
                    id = UUID.randomUUID().toString(),
                    chatId = chatId,
                    chatTitle = chatTitle,
                    sender = "You",
                    body = body.trim(),
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = peer.peerId,
                    deliveryStatus = ChatDeliveryStatus.PENDING,
                    messageType = messageType,
                    payloadJson = ChatRichContentCodec.encodePayload(payload),
                    replyToMessageId = replyTo?.id.orEmpty(),
                    replyToSender = replyTo?.sender?.ifBlank { chatTitle }.orEmpty(),
                    replyToPreview = replyTo?.let(ChatRichContentFormatter::formatReplyPreview).orEmpty(),
                    replyToType = replyTo?.messageType.orEmpty(),
                )
            p2pServiceManager.enqueueAndSyncOutgoingMessage(message)
        }

        @Suppress("LongParameterList")
        override suspend fun sendPhotoAlbumToPeer(
            peer: P2pPeerConfig,
            chatId: String,
            chatTitle: String,
            attachments: List<PreparedMediaAttachment>,
            caption: String,
            replyTo: ChatMessageEntity?,
        ) {
            if (attachments.isEmpty()) return
            val albumId = if (attachments.size > 1) UUID.randomUUID().toString() else ""
            val cleanCaption = caption.trim()
            val baseTimestamp = System.currentTimeMillis()
            backgroundScope.launch {
                backgroundScope.launch {
                    ChatNotificationHelper.publishConversationShortcut(appContext, chatId, chatTitle, peer.peerId)
                }
            }
            attachments.forEachIndexed { idx, item ->
                val payloadWithAlbum =
                    item.payload.copy(
                        albumId = albumId,
                        albumIndex = idx,
                        albumTotal = attachments.size,
                    )
                if (payloadWithAlbum.mediaId.isNotBlank()) {
                    val saved =
                        ChatMediaStore.saveEncryptedMedia(
                            appContext,
                            payloadWithAlbum.mediaId,
                            item.mediaBytes,
                        )
                    if (!saved) return@forEachIndexed
                }
                val activeReply = if (idx == 0) replyTo else null
                val message =
                    ChatMessageEntity(
                        id = UUID.randomUUID().toString(),
                        chatId = chatId,
                        chatTitle = chatTitle,
                        sender = "You",
                        body = if (idx == 0) cleanCaption else "",
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        sourceType = "P2P",
                        direction = ChatDirection.OUTGOING,
                        isRead = true,
                        timestamp = baseTimestamp + idx,
                        targetPeerId = peer.peerId,
                        deliveryStatus = ChatDeliveryStatus.PENDING,
                        messageType = ChatMessageType.PHOTO,
                        payloadJson = ChatRichContentCodec.encodePayload(payloadWithAlbum),
                        replyToMessageId = activeReply?.id.orEmpty(),
                        replyToSender = activeReply?.sender?.ifBlank { chatTitle }.orEmpty(),
                        replyToPreview = activeReply?.let(ChatRichContentFormatter::formatReplyPreview).orEmpty(),
                        replyToType = activeReply?.messageType.orEmpty(),
                    )
                p2pServiceManager.enqueueAndSyncOutgoingMessage(message)
            }
        }

        override suspend fun toggleChatMessageReaction(
            message: ChatMessageEntity,
            emoji: String,
            targetPeerId: String,
        ) {
            p2pServiceManager.toggleMessageReaction(
                message = message,
                emoji = emoji,
                targetPeerId = targetPeerId,
            )
        }

        override suspend fun retryChatMessage(messageId: String) {
            p2pServiceManager.retryChatMessage(messageId)
        }

        override suspend fun retryQueuedChatMessages(chatId: String?) {
            p2pServiceManager.retryQueuedChatMessages(chatId)
        }

        override suspend fun cancelQueuedChatMessage(messageId: String) {
            p2pServiceManager.cancelQueuedChatMessage(messageId)
        }

        override suspend fun updatePeerDeliveryPolicy(
            peerId: String,
            requireVpnOverride: Boolean?,
            requireHealthCheckOverride: Boolean?,
            preconditionIds: List<String>,
            maxAutoRetriesOverride: Int?,
        ) {
            p2pServiceManager.updatePeerDeliveryPolicy(
                peerId = peerId,
                requireVpnOverride = requireVpnOverride,
                requireHealthCheckOverride = requireHealthCheckOverride,
                preconditionIds = preconditionIds,
                maxAutoRetriesOverride = maxAutoRetriesOverride,
            )
        }

        override fun hasExternalReplyTarget(
            chatId: String,
            chatTitle: String,
            messages: List<ChatMessageEntity>,
            explicitKey: String,
        ): Boolean =
            ExternalNotificationReplyRegistry.findTarget(
                explicitKey = explicitKey,
                chatId = chatId,
                chatTitle = chatTitle,
                messages = messages,
            ) != null

        override fun sendExternalNotificationReply(
            chatId: String,
            chatTitle: String,
            messages: List<ChatMessageEntity>,
            body: String,
            explicitKey: String,
        ): ChatMessageEntity? {
            val trimmed = body.trim()
            val target =
                trimmed.takeIf { it.isNotBlank() }?.let {
                    ExternalNotificationReplyRegistry.findTarget(
                        explicitKey = explicitKey,
                        chatId = chatId,
                        chatTitle = chatTitle,
                        messages = messages,
                    )
                }
            return target?.let {
                val result = ExternalNotificationReplyRegistry.sendReply(appContext, it.key, trimmed)
                val resolvedTitle = chatTitle.ifBlank { it.conversationTitle.ifBlank { chatId } }
                backgroundScope.launch {
                    ChatNotificationHelper.publishConversationShortcut(appContext, chatId, resolvedTitle)
                }
                ChatMessageEntity(
                    id = UUID.randomUUID().toString(),
                    chatId = chatId,
                    chatTitle = resolvedTitle,
                    sender = "You",
                    body = trimmed,
                    topic = it.packageName,
                    sourceType = "NOTIFICATION",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    deliveryStatus =
                        if (result.isSuccess) ChatDeliveryStatus.SENT else ChatDeliveryStatus.FAILED,
                    errorMessage = result.exceptionOrNull()?.message.orEmpty(),
                )
            }
        }
    }
