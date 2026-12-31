package dev.zophop.bridge

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.CredentialRepository
import dev.zophop.data.PeerLocationSharePolicy
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ExternalNotificationReplyRegistry
import dev.zophop.feature.chat.domain.ChatLiveLocationSession
import dev.zophop.feature.chat.domain.ChatTransportBridge
import dev.zophop.feature.location.engine.LiveLocationCoordinator
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.PreparedMediaAttachment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppChatTransportBridge
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val credentialRepository: CredentialRepository,
        private val chatRepository: ChatRepository,
        private val p2pServiceManager: P2pServiceManager,
        private val liveLocationCoordinator: LiveLocationCoordinator,
    ) : ChatTransportBridge {
        private val appContext = context.applicationContext ?: context
        private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

        override val liveLocationSessions: StateFlow<Map<String, ChatLiveLocationSession>> =
            liveLocationCoordinator.liveSessions
                .map { map ->
                    map.mapValues { (_, s) ->
                        ChatLiveLocationSession(
                            sessionId = s.sessionId,
                            chatId = s.chatId,
                            peerId = s.peerId,
                            isOutgoing = s.isOutgoing,
                            mode = s.mode,
                            isActive = s.isActive,
                            isApproximate = s.isApproximate,
                            latitude = s.latitude,
                            longitude = s.longitude,
                            accuracyMeters = s.accuracyMeters,
                            bearingDegrees = s.bearingDegrees,
                            speedMps = s.speedMps,
                            updatedAtMs = s.updatedAtMs,
                            expiresAtMs = s.expiresAtMs,
                            stoppedAtMs = s.stoppedAtMs,
                            status = s.status,
                        )
                    }
                }.stateIn(backgroundScope, SharingStarted.Eagerly, emptyMap())

        override val peerLocationPolicies: StateFlow<Map<String, PeerLocationSharePolicy>> =
            liveLocationCoordinator.policies

        override val liveLocationPermissionWarning: StateFlow<Boolean> =
            liveLocationCoordinator.permissionWarningState
                .map { it.hasAnyWarning }
                .stateIn(backgroundScope, SharingStarted.Eagerly, false)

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
            p2pServiceManager.deleteMessageForEveryone(messageId, deleteMedia = true)
        }

        override suspend fun deleteMessageForEveryone(
            messageId: String,
            deleteMedia: Boolean,
        ) {
            p2pServiceManager.deleteMessageForEveryone(messageId, deleteMedia = deleteMedia)
        }

        override suspend fun editChatMessage(
            messageId: String,
            newBody: String,
        ): Boolean = p2pServiceManager.editMessage(messageId, newBody)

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
                ChatNotificationHelper.publishConversationShortcut(appContext, chatId, chatTitle, peer.peerId)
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
                ChatNotificationHelper.publishConversationShortcut(appContext, chatId, chatTitle, peer.peerId)
            }
            val initialPayload = if (mediaBytes != null && mediaBytes.isNotEmpty()) {
                payload.copy(transferStatus = "IN_PROGRESS")
            } else {
                payload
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
                    payloadJson = ChatRichContentCodec.encodePayload(initialPayload),
                    replyToMessageId = replyTo?.id.orEmpty(),
                    replyToSender = replyTo?.sender?.ifBlank { chatTitle }.orEmpty(),
                    replyToPreview = replyTo?.let(ChatRichContentFormatter::formatReplyPreview).orEmpty(),
                    replyToType = replyTo?.messageType.orEmpty(),
                )
            chatRepository.saveMessageIfAbsent(message)

            if (
                messageType == dev.zophop.data.ChatMessageType.MINI_APP_CARD &&
                payload.miniAppId == dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.APP_ID
            ) {
                val cardPayload =
                    runCatching {
                        dev.zophop.domain.model.AppJson.decodeFromString<dev.zophop.plugin.appointments.AppointmentCardPayload>(
                            payload.miniAppPayloadJson,
                        )
                    }.getOrNull()
                if (cardPayload != null) {
                    dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.activeRepository?.linkToChat(
                        id = cardPayload.appointmentId,
                        chatId = chatId,
                        chatTitle = chatTitle,
                        peerId = peer.peerId,
                        messageId = message.id,
                    )
                }
            }

            backgroundScope.launch {
                if (mediaBytes != null && mediaBytes.isNotEmpty() && payload.mediaId.isNotBlank()) {
                    val saved = ChatMediaStore.saveEncryptedMedia(appContext, payload.mediaId, mediaBytes)
                    if (!saved) {
                        chatRepository.updateQueueState(message.id, ChatDeliveryStatus.FAILED, errorMessage = "Failed to save media")
                        return@launch
                    }
                } else if (payload.mediaId.isNotBlank() && !ChatMediaStore.hasMedia(appContext, payload.mediaId)) {
                    chatRepository.updateQueueState(message.id, ChatDeliveryStatus.FAILED, errorMessage = "Media attachment unavailable")
                    return@launch
                }
                val isLargeTransfer =
                    payload.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES &&
                        payload.blobId.isBlank()
                val readyStatus = if (isLargeTransfer) ChatTransferState.PREPARING else ChatTransferState.COMPLETED
                val completedPayloadJson = ChatRichContentCodec.encodePayload(payload.copy(transferStatus = readyStatus))
                chatRepository.updateMessagePayloadJson(message.id, completedPayloadJson)
                val completedMessage = message.copy(payloadJson = completedPayloadJson)
                p2pServiceManager.enqueueAndSyncOutgoingMessage(completedMessage)
            }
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
                ChatNotificationHelper.publishConversationShortcut(appContext, chatId, chatTitle, peer.peerId)
            }
            val messages = attachments.mapIndexed { idx, item ->
                val initialStatus = if (item.isStoredInMediaStore || item.mediaBytes.isEmpty()) "COMPLETED" else "IN_PROGRESS"
                val payloadWithAlbum = item.payload.copy(
                    albumId = albumId,
                    albumIndex = idx,
                    albumTotal = attachments.size,
                    transferStatus = initialStatus,
                )
                val activeReply = if (idx == 0) replyTo else null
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
            }

            messages.forEach { msg ->
                chatRepository.saveMessageIfAbsent(msg)
            }

            backgroundScope.launch {
                val semaphore = kotlinx.coroutines.sync.Semaphore(permits = 3)
                attachments.forEachIndexed { idx, item ->
                    launch {
                        semaphore.withPermit {
                            val msg = messages[idx]
                            val mediaId = item.payload.mediaId
                            if (mediaId.isNotBlank() && !item.isStoredInMediaStore && item.mediaBytes.isNotEmpty()) {
                                val saved = ChatMediaStore.saveEncryptedMedia(appContext, mediaId, item.mediaBytes)
                                if (!saved) {
                                    chatRepository.updateQueueState(msg.id, ChatDeliveryStatus.FAILED, errorMessage = "Failed to save photo")
                                    return@withPermit
                                }
                            } else if (mediaId.isNotBlank() && !ChatMediaStore.hasMedia(appContext, mediaId)) {
                                chatRepository.updateQueueState(
                                    msg.id,
                                    ChatDeliveryStatus.FAILED,
                                    errorMessage = "Photo attachment unavailable",
                                )
                                return@withPermit
                            }
                            val isLargeTransfer =
                                item.payload.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES &&
                                    item.payload.blobId.isBlank()
                            val readyStatus =
                                if (isLargeTransfer) ChatTransferState.PREPARING else ChatTransferState.COMPLETED
                            val completedPayloadJson =
                                ChatRichContentCodec.encodePayload(
                                    item.payload.copy(
                                        albumId = albumId,
                                        albumIndex = idx,
                                        albumTotal = attachments.size,
                                        transferStatus = readyStatus,
                                    ),
                                )
                            chatRepository.updateMessagePayloadJson(msg.id, completedPayloadJson)
                            val completedMsg = msg.copy(payloadJson = completedPayloadJson)
                            p2pServiceManager.enqueueAndSyncOutgoingMessage(completedMsg)
                        }
                    }
                }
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

        override suspend fun pauseChatTransfer(messageId: String) {
            p2pServiceManager.pauseChatTransfer(messageId)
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

        override suspend fun startTimedLiveLocation(
            peerId: String,
            chatId: String,
            durationMs: Long,
            isApproximate: Boolean,
        ): Result<String> =
            liveLocationCoordinator.startTimedSharing(
                peerId = peerId,
                chatId = chatId,
                durationMs = durationMs,
                isApproximate = isApproximate,
            )

        override suspend fun stopTimedLiveLocation(peerId: String) {
            liveLocationCoordinator.stopTimedSharing(peerId)
        }

        override suspend fun setAlwaysLiveLocation(
            peerId: String,
            chatId: String,
            enabled: Boolean,
            isApproximate: Boolean,
            sendAnchorMessage: Boolean,
        ) {
            liveLocationCoordinator.setAlwaysSharingPolicy(
                peerId = peerId,
                chatId = chatId,
                enabled = enabled,
                isApproximate = isApproximate,
                sendAnchorMessage = sendAnchorMessage,
            )
        }

        override suspend fun requestPeerLiveLocation(
            peerId: String,
            chatId: String,
            sessionId: String,
        ) {
            liveLocationCoordinator.requestPeerLocation(peerId, chatId, sessionId)
        }

        override suspend fun sendLiveLocationWatchHeartbeat(
            peerId: String,
            chatId: String,
            sessionId: String,
            isStart: Boolean,
        ) {
            liveLocationCoordinator.sendWatchHeartbeat(peerId, chatId, sessionId, isStart)
        }

        override suspend fun sendLiveLocationWatchStop(
            peerId: String,
            chatId: String,
            sessionId: String,
        ) {
            liveLocationCoordinator.sendWatchStop(peerId, chatId, sessionId)
        }

        override fun syncLiveLocationBackgroundEngines() {
            liveLocationCoordinator.syncBackgroundEngines()
        }

        override suspend fun ensureLocalIdentity(): P2pIdentity =
            P2pIdentityStore.ensureLocalIdentity(credentialRepository)

        override suspend fun updateLocalProfile(
            deviceName: String?,
            username: String?,
            avatarUri: String?,
            coverUri: String?,
        ): P2pIdentity {
            val updated =
                P2pIdentityStore.updateLocalProfile(
                    credentialRepository = credentialRepository,
                    deviceName = deviceName,
                    username = username,
                    avatarUri = avatarUri,
                    coverUri = coverUri,
                )
            backgroundScope.launch {
                p2pServiceManager.refreshLocalEndpoints()
                p2pServiceManager.syncLocalProfileToAllPeers()
            }
            return updated
        }
    }
