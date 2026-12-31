package dev.zophop.feature.chat.domain

import android.app.Application
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.ChatTransferState
import dev.zophop.data.CredentialRepository
import dev.zophop.data.PeerLocationSharePolicy
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.PreparedMediaAttachment
import dev.zophop.ui.chats.buildConnectedChatDevices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

@Suppress("ktlint:standard:annotation", "LongParameterList")
@HiltViewModel
class ChatsViewModel @Inject constructor(
    application: Application,
    val chatRepository: ChatRepository,
    val credentialRepository: CredentialRepository,
    private val settingsRepo: SettingsRepository,
    private val chatTransportBridge: ChatTransportBridge,
) : AndroidViewModel(application) {
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    init {
        refreshSettings()
    }

    private val _isInitialThreadsLoaded = MutableStateFlow(false)
    val isInitialThreadsLoaded: StateFlow<Boolean> = _isInitialThreadsLoaded.asStateFlow()

    private val _isInitialCredentialsLoaded = MutableStateFlow(false)
    val isInitialCredentialsLoaded: StateFlow<Boolean> = _isInitialCredentialsLoaded.asStateFlow()

    val chatThreads: StateFlow<List<ChatThreadSummary>> =
        chatRepository
            .getChatThreadsFlow()
            .distinctUntilChanged()
            .onEach { _isInitialThreadsLoaded.value = true }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )

    val unreadChatCount: StateFlow<Int> =
        chatRepository
            .getUnreadCountFlow()
            .distinctUntilChanged()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0,
            )

    val queuedChatMessageCount: StateFlow<Int> =
        chatRepository
            .getQueuedOutgoingCountFlow()
            .distinctUntilChanged()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0,
            )

    val liveLocationSessions: StateFlow<Map<String, ChatLiveLocationSession>> =
        chatTransportBridge.liveLocationSessions

    val peerLocationPolicies: StateFlow<Map<String, PeerLocationSharePolicy>> =
        chatTransportBridge.peerLocationPolicies

    val liveLocationPermissionWarning: StateFlow<Boolean> =
        chatTransportBridge.liveLocationPermissionWarning

    val credentials: StateFlow<List<Credential>> =
        credentialRepository
            .getAllCredentialsFlow()
            .onEach { _isInitialCredentialsLoaded.value = true }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )

    val localIdentity: StateFlow<P2pIdentity?> =
        credentials
            .map { creds ->
                creds.firstOrNull {
                    it.id == P2pConstants.LOCAL_IDENTITY_CREDENTIAL_ID ||
                        it.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true)
                }?.let(P2pIdentityStore::credentialToIdentity)
            }.flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = null,
            )

    val discoveredMdnsPeers: StateFlow<List<DiscoveredMdnsPeer>> =
        chatTransportBridge.discoveredMdnsPeers

    val peerReachability: StateFlow<Map<String, Boolean>> =
        chatTransportBridge.peerReachability

    val isRefreshingConnectedDevices: StateFlow<Boolean> =
        chatTransportBridge.isRefreshingConnectedDevices

    val externalReplyTargetsVersion: StateFlow<Long> =
        chatTransportBridge.externalReplyTargetsVersion

    val remoteTypingState: StateFlow<Map<String, Boolean>> =
        chatTransportBridge.remoteTypingState

    fun sendTypingSignal(
        peer: P2pPeerConfig,
        chatId: String,
        isTyping: Boolean,
    ) {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            chatTransportBridge.sendTypingSignal(peer, chatId, isTyping)
        }
    }

    val connectedChatDevices: StateFlow<List<ConnectedChatDevice>> =
        combine(
            credentials,
            discoveredMdnsPeers,
            peerReachability,
            chatThreads,
        ) { creds, mdnsPeers, reachability, threads ->
            buildConnectedChatDevices(
                credentials = creds,
                discoveredMdnsPeers = mdnsPeers,
                peerReachability = reachability,
                chatThreads = threads,
            )
        }.flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )

    fun refreshSettings() {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            _settings.value = settingsRepo.getSettings()
        }
    }

    private val chatLimits = ConcurrentHashMap<String, MutableStateFlow<Int>>()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun getChatMessages(chatId: String, initialLimit: Int = 50): Flow<List<ChatMessageEntity>> {
        val limitFlow = chatLimits.computeIfAbsent(chatId) { MutableStateFlow(initialLimit) }
        return limitFlow.flatMapLatest { limit ->
            chatRepository.getMessagesForChatFlow(chatId, limit)
        }
    }

    fun loadMoreOlderMessages(chatId: String, increment: Int = 50) {
        val limitFlow = chatLimits[chatId] ?: return
        limitFlow.value = limitFlow.value + increment
    }

    fun getChatMessageCount(chatId: String): Flow<Int> =
        chatRepository.getMessageCountForChatFlow(chatId)

    fun getChatReactions(chatId: String): Flow<List<ChatReactionEntity>> =
        chatRepository.getReactionsForChatFlow(chatId)

    fun getPinnedMessage(chatId: String): Flow<ChatMessageEntity?> =
        chatRepository.getPinnedMessageForChatFlow(chatId)

    fun getStarredMessages(chatId: String): Flow<List<ChatMessageEntity>> =
        chatRepository.getStarredMessagesForChatFlow(chatId)

    fun getAllStarredMessages(): Flow<List<ChatMessageEntity>> =
        chatRepository.getAllStarredMessagesFlow()

    fun togglePinnedStatus(messageId: String) {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            chatRepository.togglePinnedStatus(messageId)
        }
    }

    fun toggleStarredStatus(messageId: String) {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            chatRepository.toggleStarredStatus(messageId)
        }
    }

    fun searchChatMessages(query: String): Flow<List<ChatMessageEntity>> =
        if (query.isBlank()) {
            flowOf(emptyList())
        } else {
            chatRepository.searchMessages(query)
        }

    fun syncP2pListenerAndService(forceRestart: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            chatTransportBridge.syncListenerState(forceRestart = forceRestart)
        }
    }

    fun refreshConnectedDevicesStatus() {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            chatTransportBridge.refreshConnectedDevicesStatus()
        }
    }

    fun hasExternalReplyTarget(
        chatId: String,
        chatTitle: String,
        messages: List<ChatMessageEntity>,
        explicitKey: String = "",
    ): Boolean =
        chatTransportBridge.hasExternalReplyTarget(
            chatId = chatId,
            chatTitle = chatTitle,
            messages = messages,
            explicitKey = explicitKey,
        )

    fun sendExternalNotificationReply(
        chatId: String,
        chatTitle: String,
        messages: List<ChatMessageEntity>,
        body: String,
        explicitKey: String = "",
    ) {
        val message =
            chatTransportBridge.sendExternalNotificationReply(
                chatId = chatId,
                chatTitle = chatTitle,
                messages = messages,
                body = body,
                explicitKey = explicitKey,
            ) ?: return
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatRepository.saveMessageIfAbsent(message)
                chatRepository.markChatAsRead(chatId)
            }
        }
    }

    fun markChatAsRead(chatId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                ChatNotificationHelper.cancelChatNotifications(
                    context = getApplication(),
                    identifiers = collectChatNotificationAliases(chatId),
                    preserveActiveBubbles = true,
                )
                chatTransportBridge.sendReadReceiptsForChat(chatId)
            }
        }
    }

    fun markAllChatsAsRead() {
        ChatNotificationHelper.cancelAllChatNotificationsAsync(getApplication())
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatRepository.markAllChatsAsRead()
            }
        }
    }

    fun deleteChatMessage(
        messageId: String,
        deleteMedia: Boolean = true,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                val msg = chatRepository.getMessageById(messageId)
                val mediaId = msg?.payloadJson?.let { ChatRichContentCodec.parsePayload(it)?.mediaId }.orEmpty()
                if (mediaId.isNotBlank()) {
                    if (deleteMedia) {
                        val referencedElsewhere = isMediaReferencedElsewhere(mediaId, excludingMessageId = messageId)
                        if (!referencedElsewhere) {
                            ChatMediaStore.unmarkMediaKept(getApplication(), mediaId)
                            ChatMediaStore.deleteMedia(getApplication(), mediaId)
                        }
                    } else {
                        ChatMediaStore.markMediaKept(getApplication(), mediaId)
                    }
                }
                chatRepository.deleteMessage(messageId)
            }
        }
    }

    private suspend fun isMediaReferencedElsewhere(
        mediaId: String,
        excludingMessageId: String,
    ): Boolean {
        var afterTs = Long.MIN_VALUE
        var afterId = ""
        var referenced = false
        do {
            val page = chatRepository.getMessagesPageAfter(afterTs, afterId, 500)
            referenced =
                page.any { candidate ->
                    candidate.id != excludingMessageId &&
                        !candidate.isDeleted &&
                        candidate.payloadJson.isNotBlank() &&
                        ChatRichContentCodec.parsePayload(candidate.payloadJson)?.mediaId == mediaId
                }
            if (!referenced && page.isNotEmpty()) {
                val last = page.last()
                afterTs = last.timestamp
                afterId = last.id
            }
        } while (!referenced && page.size >= 500)
        return referenced
    }

    fun deleteChatMessageForEveryone(
        messageId: String,
        deleteMedia: Boolean = true,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.deleteMessageForEveryone(messageId, deleteMedia = deleteMedia)
            }
        }
    }

    fun editChatMessage(
        messageId: String,
        newBody: String,
    ) {
        val trimmed = newBody.trim()
        if (trimmed.isBlank()) return
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.editChatMessage(messageId, trimmed)
            }
        }
    }

    fun deleteChatThread(chatId: String) {
        ChatNotificationHelper.cancelChatNotificationsAsync(
            getApplication(),
            collectChatNotificationAliases(chatId),
        )
        ChatNotificationHelper.removeConversationShortcut(getApplication(), chatId)
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                val msgs = chatRepository.getMessagesForChatFlow(chatId).firstOrNull().orEmpty()
                msgs.forEach { msg ->
                    val mediaId = ChatRichContentCodec.parsePayload(msg.payloadJson)?.mediaId.orEmpty()
                    if (mediaId.isNotBlank()) {
                        ChatMediaStore.deleteMedia(getApplication(), mediaId)
                    }
                }
                chatRepository.deleteChatThread(chatId)
            }
        }
    }

    fun clearAllChats() {
        ChatNotificationHelper.cancelAllChatNotificationsAsync(getApplication())
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                ChatMediaStore.clearAllMedia(getApplication())
                chatRepository.clearAllChats()
            }
        }
    }

    fun collectChatNotificationAliases(
        chatId: String,
        extraTitle: String = "",
    ): Set<String> {
        val normalizedId = ChatNotificationHelper.normalizeChatKey(chatId)
        val normalizedExtra = ChatNotificationHelper.normalizeChatKey(extraTitle)
        return buildSet {
            add(chatId)
            if (extraTitle.isNotBlank()) add(extraTitle)
            chatThreads.value
                .firstOrNull { it.chatId == normalizedId }
                ?.let { thread ->
                    add(thread.chatId)
                    if (thread.chatTitle.isNotBlank()) add(thread.chatTitle)
                }
            credentials.value
                .asSequence()
                .filter { it.type.equals(CredentialType.P2P_PEER, ignoreCase = true) }
                .map(P2pIdentityStore::credentialToPeer)
                .filter { peer ->
                    val peerKeys =
                        listOf(peer.name, peer.deviceName, peer.peerId)
                            .filter { it.isNotBlank() }
                            .map(ChatNotificationHelper::normalizeChatKey)
                    normalizedId in peerKeys || (normalizedExtra.isNotBlank() && normalizedExtra in peerKeys)
                }.forEach { peer ->
                    if (peer.name.isNotBlank()) add(peer.name)
                    if (peer.deviceName.isNotBlank()) add(peer.deviceName)
                    if (peer.peerId.isNotBlank()) add(peer.peerId)
                }
        }
    }

    fun sendDirectChatMessageToPeer(
        peer: P2pPeerConfig,
        chatId: String,
        chatTitle: String,
        body: String,
        replyTo: ChatMessageEntity? = null,
    ) {
        if (body.trim().isBlank()) return
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.sendDirectChatMessageToPeer(
                    peer = peer,
                    chatId = chatId,
                    chatTitle = chatTitle,
                    body = body,
                    replyTo = replyTo,
                )
            }
        }
    }

    @Suppress("LongParameterList")
    fun sendRichChatMessageToPeer(
        peer: P2pPeerConfig,
        chatId: String,
        chatTitle: String,
        messageType: String,
        body: String,
        payload: ChatRichPayload,
        mediaBytes: ByteArray? = null,
        replyTo: ChatMessageEntity? = null,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.sendRichChatMessageToPeer(
                    peer = peer,
                    chatId = chatId,
                    chatTitle = chatTitle,
                    messageType = messageType,
                    body = body,
                    payload = payload,
                    mediaBytes = mediaBytes,
                    replyTo = replyTo,
                )
            }
        }
    }

    fun forwardMessages(
        messageIds: List<String>,
        targetChatIds: List<String>,
    ) {
        if (messageIds.isEmpty() || targetChatIds.isEmpty()) return
        persistentMutationScope.launch {
            forwardEligibleMessages(
                messageIds = messageIds,
                targetChatIds = targetChatIds,
            )
        }
    }

    suspend fun forwardEligibleMessages(
        messageIds: List<String>,
        targetChatIds: List<String>,
    ): Int {
        if (messageIds.isEmpty() || targetChatIds.isEmpty()) return 0
        return withContext(NonCancellable) {
            val messages =
                chatRepository
                    .getMessagesByIds(messageIds)
                    .filter { msg ->
                        if (msg.isDeleted) return@filter false
                        val payload = ChatRichContentCodec.parsePayload(msg.payloadJson)
                        ChatTransferState.isMediaTransferComplete(msg, payload)
                    }.sortedBy { it.timestamp }
            if (messages.isEmpty()) return@withContext 0
            val allPeers = P2pIdentityStore.getAllPeers(credentialRepository)
            var forwardedCount = 0

            targetChatIds.forEach { targetKey ->
                val targetPeerConfig = resolvePeerForTargetKey(allPeers, targetKey) ?: return@forEach
                val targetChatTitle = targetPeerConfig.deviceName.ifBlank { targetPeerConfig.name }.ifBlank { targetPeerConfig.peerId }
                val canonicalChatId = dev.zophop.ui.chats.peerChatId(targetPeerConfig.peerId)

                for (msg in messages) {
                    val messageType = msg.messageType
                    val body = msg.body
                    val payload = ChatRichContentCodec.parsePayload(msg.payloadJson)

                    if (payload != null && payload.mediaId.isNotBlank()) {
                        val forwardPayload =
                            payload.copy(
                                blobId = "",
                                blobEncryptionKey = "",
                                transferId = UUID.randomUUID().toString(),
                                transferStatus = "COMPLETED",
                                bytesTransferred = 0L,
                                completedChunks = 0,
                                totalChunks = 0,
                            )
                        chatTransportBridge.sendRichChatMessageToPeer(
                            peer = targetPeerConfig,
                            chatId = canonicalChatId,
                            chatTitle = targetChatTitle,
                            messageType = messageType,
                            body = body,
                            payload = forwardPayload,
                            mediaBytes = null,
                            replyTo = null,
                        )
                    } else {
                        chatTransportBridge.sendDirectChatMessageToPeer(
                            peer = targetPeerConfig,
                            chatId = canonicalChatId,
                            chatTitle = targetChatTitle,
                            body = body,
                            replyTo = null,
                        )
                    }
                    forwardedCount++
                }
            }
            forwardedCount
        }
    }

    private fun resolvePeerForTargetKey(
        peers: List<P2pPeerConfig>,
        targetKey: String,
    ): P2pPeerConfig? {
        val cleanKey = targetKey.trim()
        if (cleanKey.isBlank()) return null
        val normalizedKey = ChatNotificationHelper.normalizeChatKey(cleanKey)
        return peers.firstOrNull {
            it.peerId.equals(cleanKey, ignoreCase = true) ||
                dev.zophop.ui.chats.peerChatId(it.peerId).equals(cleanKey, ignoreCase = true)
        }
            ?: peers.firstOrNull { peer ->
                val title = peer.deviceName.ifBlank { peer.name }
                ChatNotificationHelper.normalizeChatKey(title) == normalizedKey ||
                    ChatNotificationHelper.normalizeChatKey(peer.name) == normalizedKey
            }
    }

    @Suppress("LongParameterList")
    fun sendPhotoAlbumToPeer(
        peer: P2pPeerConfig,
        chatId: String,
        chatTitle: String,
        attachments: List<PreparedMediaAttachment>,
        caption: String,
        replyTo: ChatMessageEntity? = null,
    ) {
        if (attachments.isEmpty()) return
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.sendPhotoAlbumToPeer(
                    peer = peer,
                    chatId = chatId,
                    chatTitle = chatTitle,
                    attachments = attachments,
                    caption = caption,
                    replyTo = replyTo,
                )
            }
        }
    }

    fun toggleChatMessageReaction(
        message: ChatMessageEntity,
        emoji: String,
        targetPeerId: String,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.toggleChatMessageReaction(
                    message = message,
                    emoji = emoji,
                    targetPeerId = targetPeerId,
                )
            }
        }
    }

    fun retryChatMessage(messageId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.retryChatMessage(messageId)
            }
        }
    }

    fun retryQueuedChatMessages(chatId: String? = null) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.retryQueuedChatMessages(chatId)
            }
        }
    }

    fun cancelQueuedChatMessage(messageId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.cancelQueuedChatMessage(messageId)
            }
        }
    }

    fun pauseChatTransfer(messageId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.pauseChatTransfer(messageId)
            }
        }
    }

    fun updateP2pPeerConfig(peer: P2pPeerConfig) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                credentialRepository.saveCredential(P2pIdentityStore.peerToCredential(peer))
            }
        }
    }

    fun ensureLocalIdentity() {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                runCatching { chatTransportBridge.ensureLocalIdentity() }
            }
        }
    }

    fun validateUsernameAvailable(rawUsername: String): String? {
        val normalized = P2pIdentityStore.normalizeUsername(rawUsername)
        val conflictingPeer =
            if (P2pIdentityStore.isValidUsername(normalized)) {
                connectedChatDevices.value.firstOrNull {
                    it.peer.username.isNotBlank() &&
                        P2pIdentityStore.normalizeUsername(it.peer.username) == normalized
                }
            } else {
                null
            }
        return when {
            !P2pIdentityStore.isValidUsername(normalized) ->
                "3–24 chars: lowercase letters, digits, underscores; must start with a letter"
            conflictingPeer != null ->
                "@$normalized is already used by ${conflictingPeer.displayName}"
            else -> null
        }
    }

    fun updateMyProfile(
        deviceName: String? = null,
        username: String? = null,
        avatarUri: String? = null,
        coverUri: String? = null,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                if (avatarUri != null && avatarUri.isBlank()) {
                    PeerProfileImageStore.clearPeerImages(
                        getApplication(),
                        PeerProfileImageStore.SELF_PROFILE_ID,
                        isCover = false,
                    )
                }
                if (coverUri != null && coverUri.isBlank()) {
                    PeerProfileImageStore.clearPeerImages(
                        getApplication(),
                        PeerProfileImageStore.SELF_PROFILE_ID,
                        isCover = true,
                    )
                }
                runCatching {
                    chatTransportBridge.updateLocalProfile(
                        deviceName = deviceName,
                        username = username,
                        avatarUri = avatarUri,
                        coverUri = coverUri,
                    )
                }
            }
        }
    }

    fun updatePeerDeliveryPolicy(
        peerId: String,
        requireVpnOverride: Boolean?,
        requireHealthCheckOverride: Boolean?,
        preconditionIds: List<String>,
        maxAutoRetriesOverride: Int?,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.updatePeerDeliveryPolicy(
                    peerId = peerId,
                    requireVpnOverride = requireVpnOverride,
                    requireHealthCheckOverride = requireHealthCheckOverride,
                    preconditionIds = preconditionIds,
                    maxAutoRetriesOverride = maxAutoRetriesOverride,
                )
            }
        }
    }

    fun startTimedLiveLocation(
        peerId: String,
        chatId: String,
        durationMs: Long,
        isApproximate: Boolean,
    ) {
        persistentMutationScope.launch {
            chatTransportBridge.startTimedLiveLocation(
                peerId = peerId,
                chatId = chatId,
                durationMs = durationMs,
                isApproximate = isApproximate,
            )
        }
    }

    fun stopTimedLiveLocation(peerId: String) {
        persistentMutationScope.launch {
            chatTransportBridge.stopTimedLiveLocation(peerId)
        }
    }

    fun setAlwaysLiveLocation(
        peerId: String,
        chatId: String,
        enabled: Boolean,
        isApproximate: Boolean,
        sendAnchorMessage: Boolean = false,
    ) {
        persistentMutationScope.launch {
            chatTransportBridge.setAlwaysLiveLocation(
                peerId = peerId,
                chatId = chatId,
                enabled = enabled,
                isApproximate = isApproximate,
                sendAnchorMessage = sendAnchorMessage,
            )
        }
    }

    fun requestPeerLiveLocation(
        peerId: String,
        chatId: String,
        sessionId: String,
    ) {
        persistentMutationScope.launch {
            chatTransportBridge.requestPeerLiveLocation(peerId, chatId, sessionId)
        }
    }

    fun sendLiveLocationWatchHeartbeat(
        peerId: String,
        chatId: String,
        sessionId: String,
        isStart: Boolean,
    ) {
        persistentMutationScope.launch {
            chatTransportBridge.sendLiveLocationWatchHeartbeat(peerId, chatId, sessionId, isStart)
        }
    }

    fun sendLiveLocationWatchStop(
        peerId: String,
        chatId: String,
        sessionId: String,
    ) {
        persistentMutationScope.launch {
            chatTransportBridge.sendLiveLocationWatchStop(peerId, chatId, sessionId)
        }
    }

    fun syncLiveLocationBackgroundEngines() {
        chatTransportBridge.syncLiveLocationBackgroundEngines()
    }

    fun dispose() {
        viewModelScope.coroutineContext.cancelChildren()
    }

    @VisibleForTesting
    fun cancelViewModelScopeForTest() {
        dispose()
    }

    companion object {
        private const val TAG = "ChatsViewModel"
        private val backgroundExceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                if (throwable !is CancellationException) {
                    Log.e(TAG, "Unhandled background coroutine exception", throwable)
                }
            }
        private val persistentMutationScope =
            CoroutineScope(SupervisorJob() + Dispatchers.IO + backgroundExceptionHandler)

        @VisibleForTesting
        suspend fun awaitPendingMutationsForTest() {
            val children = persistentMutationScope.coroutineContext[Job]?.children?.toList().orEmpty()
            children.joinAll()
        }

        @VisibleForTesting
        suspend fun cancelPendingMutationsForTest() {
            val children = persistentMutationScope.coroutineContext[Job]?.children?.toList().orEmpty()
            children.forEach { it.cancel() }
            children.joinAll()
        }
    }
}
