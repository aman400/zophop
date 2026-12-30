package dev.zophop.feature.chat.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatThreadSummary
import dev.zophop.feature.chat.domain.ChatsViewModel
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.plugin.immich.resolveValidatedConfig
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatSortOption
import dev.zophop.ui.chats.ChatThreadFilter
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.MyProfileSheet
import dev.zophop.ui.chats.NewChatDevicesScreen
import dev.zophop.ui.chats.buildChatMentionCandidates
import dev.zophop.ui.chats.findConnectedDeviceForChat
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@Suppress("LongParameterList")
@Composable
fun ChatsRoute(
    chatsViewModel: ChatsViewModel,
    searchQuery: String,
    threadFilter: ChatThreadFilter,
    onThreadFilterChange: (ChatThreadFilter) -> Unit,
    sortOption: ChatSortOption,
    onSortOptionChange: (ChatSortOption) -> Unit,
    onResetFilters: () -> Unit,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    hasFullScreenIntentPermission: Boolean = true,
    onRequestFullScreenIntentPermission: () -> Unit = {},
    onOpenChat: (ChatThreadSummary) -> Unit,
    onOpenSearchedMessage: (ChatMessageEntity) -> Unit,
    onOpenPairingSettings: ((ConnectedChatDevice) -> Unit)? = null,
    onOpenDeliveryPolicy: ((ConnectedChatDevice) -> Unit)? = null,
) {
    val threads by chatsViewModel.chatThreads.collectAsState()
    val isInitialThreadsLoaded by chatsViewModel.isInitialThreadsLoaded.collectAsState()
    val isChatsLoading = !isInitialThreadsLoaded
    val connectedDevices by chatsViewModel.connectedChatDevices.collectAsState()
    val liveLocationSessions by chatsViewModel.liveLocationSessions.collectAsState()
    val peerLocationPolicies by chatsViewModel.peerLocationPolicies.collectAsState()
    val mapLibreStyleConfig = rememberMapLibreStyleConfig(chatsViewModel)
    val matchingMessages by
        produceState<List<ChatMessageEntity>>(initialValue = emptyList(), key1 = searchQuery) {
            value = emptyList()
            if (searchQuery.isNotBlank()) {
                chatsViewModel.searchChatMessages(searchQuery).collect { value = it }
            }
        }

    ChatsScreen(
        threads = threads,
        isLoading = isChatsLoading,
        connectedDevices = connectedDevices,
        liveLocationSessions = liveLocationSessions,
        peerLocationPolicies = peerLocationPolicies,
        mapLibreStyleConfig = mapLibreStyleConfig,
        onSetAlwaysLiveLocation = { peerId, chatId, enabled, approx ->
            chatsViewModel.setAlwaysLiveLocation(
                peerId = peerId,
                chatId = chatId,
                enabled = enabled,
                isApproximate = approx,
                sendAnchorMessage = false,
            )
        },
        onRequestPeerLiveLocation = { peerId, chatId, sessionId ->
            chatsViewModel.requestPeerLiveLocation(peerId, chatId, sessionId)
        },
        onSendWatchHeartbeat = { peerId, chatId, sessionId, isStart ->
            chatsViewModel.sendLiveLocationWatchHeartbeat(peerId, chatId, sessionId, isStart)
        },
        onSendWatchStop = { peerId, chatId, sessionId ->
            chatsViewModel.sendLiveLocationWatchStop(peerId, chatId, sessionId)
        },
        searchQuery = searchQuery,
        matchingMessages = matchingMessages,
        threadFilter = threadFilter,
        onThreadFilterChange = onThreadFilterChange,
        sortOption = sortOption,
        onSortOptionChange = onSortOptionChange,
        onResetFilters = onResetFilters,
        hasNotificationPermission = hasNotificationPermission,
        onRequestNotificationPermission = onRequestNotificationPermission,
        hasFullScreenIntentPermission = hasFullScreenIntentPermission,
        onRequestFullScreenIntentPermission = onRequestFullScreenIntentPermission,
        onOpenChat = onOpenChat,
        onOpenSearchedMessage = onOpenSearchedMessage,
        onOpenPairingSettings = onOpenPairingSettings,
        onOpenDeliveryPolicy = onOpenDeliveryPolicy,
        onDeleteChat = { chatId -> chatsViewModel.deleteChatThread(chatId) },
    )
}

@Composable
fun NewChatDevicesRoute(
    chatsViewModel: ChatsViewModel,
    onSelectDevice: (ConnectedChatDevice) -> Unit,
    onOpenPairing: () -> Unit = {},
    onOpenChatSettings: () -> Unit = {},
    listenerBanner: (@Composable () -> Unit)? = null,
    onBack: () -> Unit,
) {
    val connectedDevices by chatsViewModel.connectedChatDevices.collectAsState()
    val isRefreshing by chatsViewModel.isRefreshingConnectedDevices.collectAsState()
    val liveLocationSessions by chatsViewModel.liveLocationSessions.collectAsState()
    val mapLibreStyleConfig = rememberMapLibreStyleConfig(chatsViewModel)

    NewChatDevicesScreen(
        devices = connectedDevices,
        isRefreshing = isRefreshing,
        onRefresh = { chatsViewModel.refreshConnectedDevicesStatus() },
        onSelectDevice = { device ->
            chatsViewModel.markChatAsRead(device.chatId)
            onSelectDevice(device)
        },
        liveLocationSessions = liveLocationSessions,
        mapLibreStyleConfig = mapLibreStyleConfig,
        onRequestPeerLiveLocation = { peerId, chatId, sessionId ->
            chatsViewModel.requestPeerLiveLocation(peerId, chatId, sessionId)
        },
        onSendWatchHeartbeat = { peerId, chatId, sessionId, isStart ->
            chatsViewModel.sendLiveLocationWatchHeartbeat(peerId, chatId, sessionId, isStart)
        },
        onSendWatchStop = { peerId, chatId, sessionId ->
            chatsViewModel.sendLiveLocationWatchStop(peerId, chatId, sessionId)
        },
        onOpenPairing = onOpenPairing,
        onOpenChatSettings = onOpenChatSettings,
        listenerBanner = listenerBanner,
        onBack = onBack,
    )
}

@Composable
private fun rememberMapLibreStyleConfig(chatsViewModel: ChatsViewModel): MapLibreStyleConfig {
    LaunchedEffect(Unit) {
        chatsViewModel.refreshSettings()
    }
    return remember {
        MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL)
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
fun ChatDetailRoute(
    chatsViewModel: ChatsViewModel,
    chatId: String,
    chatTitle: String,
    targetMessageId: String? = null,
    searchHighlightQuery: String = "",
    enableContextualActions: Boolean = true,
    enterToSend: Boolean = false,
    onOpenDeliveryPolicy: ((ConnectedChatDevice) -> Unit)? = null,
    onOpenChatSettings: (() -> Unit)? = null,
    onOpenCallSettings: (() -> Unit)? = null,
    onOpenPairingSettings: ((ConnectedChatDevice) -> Unit)? = null,
    onStartVoiceCall: ((ConnectedChatDevice) -> Unit)? = null,
    onStartVideoCall: ((ConnectedChatDevice) -> Unit)? = null,
    onBack: () -> Unit,
) {
    val connectedChatDevices by chatsViewModel.connectedChatDevices.collectAsState()
    val isRefreshingDevicesState = chatsViewModel.isRefreshingConnectedDevices.collectAsState()
    val externalReplyVersion by chatsViewModel.externalReplyTargetsVersion.collectAsState()

    val connectedDevice =
        remember(chatId, chatTitle, connectedChatDevices) {
            findConnectedDeviceForChat(chatId, chatTitle, connectedChatDevices)
        }
    val effectiveChatId = connectedDevice?.chatId ?: chatId
    val effectiveChatTitle = connectedDevice?.displayName?.ifBlank { chatTitle } ?: chatTitle
    val chatMessagesNullable by
        remember(effectiveChatId) {
            chatsViewModel.getChatMessages(effectiveChatId)
        }.collectAsState(initial = null)
    val isLoadingInitialMessages = chatMessagesNullable == null
    val chatMessages = chatMessagesNullable.orEmpty()
    val chatReactions by
        remember(effectiveChatId, isLoadingInitialMessages) {
            if (isLoadingInitialMessages) {
                flowOf(emptyList())
            } else {
                chatsViewModel.getChatReactions(effectiveChatId)
            }
        }.collectAsState(initial = emptyList())
    val pinnedMessage by
        remember(effectiveChatId, isLoadingInitialMessages) {
            if (isLoadingInitialMessages) {
                flowOf(null)
            } else {
                chatsViewModel.getPinnedMessage(effectiveChatId)
            }
        }.collectAsState(initial = null)
    val starredMessages by
        remember(effectiveChatId, isLoadingInitialMessages) {
            if (isLoadingInitialMessages) {
                flowOf(emptyList())
            } else {
                chatsViewModel.getStarredMessages(effectiveChatId)
            }
        }.collectAsState(initial = emptyList())

    val shouldCountMessages = chatMessages.size >= 50
    val totalMessageCount by
        remember(effectiveChatId, shouldCountMessages) {
            if (!shouldCountMessages) {
                flowOf(-1)
            } else {
                chatsViewModel.getChatMessageCount(effectiveChatId)
            }
        }.collectAsState(initial = -1)

    val hasMoreHistory =
        remember(chatMessages.size, totalMessageCount) {
            totalMessageCount > 0 && chatMessages.size < totalMessageCount
        }

    val canReplyExternal =
        remember(effectiveChatId, effectiveChatTitle, chatMessages, externalReplyVersion, connectedDevice, isLoadingInitialMessages) {
            !isLoadingInitialMessages &&
                connectedDevice == null &&
                chatMessages.isNotEmpty() &&
                chatsViewModel.hasExternalReplyTarget(
                    chatId = effectiveChatId,
                    chatTitle = effectiveChatTitle,
                    messages = chatMessages,
                )
        }
    val rawAliases =
        remember(chatId, chatTitle) {
            setOf(chatId, chatTitle)
                .filter { it.isNotBlank() }
                .toSet()
        }

    val peerId = connectedDevice?.peer?.peerId.orEmpty()
    val isPeerTyping by
        remember(peerId) {
            if (peerId.isBlank()) {
                flowOf(false)
            } else {
                chatsViewModel.remoteTypingState
                    .map { it[peerId] == true }
                    .distinctUntilChanged()
            }
        }.collectAsState(initial = false)

    val liveLocationSessions by chatsViewModel.liveLocationSessions.collectAsState()
    val peerLocationPolicies by chatsViewModel.peerLocationPolicies.collectAsState()
    val localIdentity by chatsViewModel.localIdentity.collectAsState()
    val credentials by chatsViewModel.credentials.collectAsState()
    val contextForImmich = androidx.compose.ui.platform.LocalContext.current
    val isDebugBuild =
        remember(contextForImmich) {
            (contextForImmich.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        }
    val immichConfig =
        remember(credentials, isDebugBuild) {
            dev.zophop.plugin.immich.ImmichClient.resolveValidatedConfig(
                credentials = credentials,
                allowDebugHttp = isDebugBuild,
            )
        }
    var showMyProfileSheet by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        chatsViewModel.refreshSettings()
        chatsViewModel.ensureLocalIdentity()
    }
    val mapLibreStyleConfig = remember { MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL) }
    val mentionCandidates =
        remember(connectedDevice, localIdentity) {
            buildChatMentionCandidates(connectedDevice, localIdentity)
        }

    ChatDetailScreen(
        chatId = effectiveChatId,
        chatTitle = effectiveChatTitle,
        messages = chatMessages,
        hasMoreHistory = hasMoreHistory,
        pinnedMessage = pinnedMessage,
        starredMessages = starredMessages,
        isLoadingInitialMessages = isLoadingInitialMessages,
        connectedDevice = connectedDevice,
        isPeerTyping = isPeerTyping,
        extraAliases = rawAliases,
        targetMessageId = targetMessageId,
        searchHighlightQuery = searchHighlightQuery,
        isRefreshingDeviceProvider = { isRefreshingDevicesState.value },
        enableContextualActions = enableContextualActions,
        enterToSend = enterToSend,
        reactions = chatReactions,
        onTogglePin = { chatsViewModel.togglePinnedStatus(it) },
        onToggleStar = { chatsViewModel.toggleStarredStatus(it) },
        onSendTypingSignal = { isTyping ->
            connectedDevice?.peer?.let { peer ->
                chatsViewModel.sendTypingSignal(peer, effectiveChatId, isTyping)
            }
        },
        onRefreshDeviceStatus = { chatsViewModel.refreshConnectedDevicesStatus() },
        onLoadMoreOlderMessages = { chatsViewModel.loadMoreOlderMessages(effectiveChatId) },
        onSendMessage =
            if (canReplyExternal) {
                { text ->
                    chatsViewModel.sendExternalNotificationReply(
                        chatId = effectiveChatId,
                        chatTitle = effectiveChatTitle,
                        messages = chatMessages,
                        body = text,
                    )
                }
            } else {
                null
            },
        onSendMessageWithReply =
            if (connectedDevice != null) {
                { text, replyTo ->
                    chatsViewModel.sendDirectChatMessageToPeer(
                        peer = connectedDevice.peer,
                        chatId = effectiveChatId,
                        chatTitle = effectiveChatTitle,
                        body = text,
                        replyTo = replyTo,
                    )
                }
            } else {
                null
            },
        onSendRichMessage =
            if (connectedDevice != null) {
                { messageType, body, payload, mediaBytes, replyTo ->
                    chatsViewModel.sendRichChatMessageToPeer(
                        peer = connectedDevice.peer,
                        chatId = effectiveChatId,
                        chatTitle = effectiveChatTitle,
                        messageType = messageType,
                        body = body,
                        payload = payload,
                        mediaBytes = mediaBytes,
                        replyTo = replyTo,
                    )
                }
            } else {
                null
            },
        onSendMultiPhotos =
            if (connectedDevice != null) {
                { attachments, caption, replyTo ->
                    chatsViewModel.sendPhotoAlbumToPeer(
                        peer = connectedDevice.peer,
                        chatId = effectiveChatId,
                        chatTitle = effectiveChatTitle,
                        attachments = attachments,
                        caption = caption,
                        replyTo = replyTo,
                    )
                }
            } else {
                null
            },
        onToggleReaction =
            if (connectedDevice != null) {
                { message, emoji ->
                    chatsViewModel.toggleChatMessageReaction(
                        message = message,
                        emoji = emoji,
                        targetPeerId = connectedDevice.peer.peerId,
                    )
                }
            } else {
                null
            },
        onRetryMessage = { msgId -> chatsViewModel.retryChatMessage(msgId) },
        onRetryAllQueued = { chatsViewModel.retryQueuedChatMessages(effectiveChatId) },
        onPauseTransfer = { msgId -> chatsViewModel.pauseChatTransfer(msgId) },
        onCancelQueuedMessage = { msgId -> chatsViewModel.cancelQueuedChatMessage(msgId) },
        onOpenDeliveryPolicy =
            if (connectedDevice != null && onOpenDeliveryPolicy != null) {
                { onOpenDeliveryPolicy(connectedDevice) }
            } else {
                null
            },
        onOpenChatSettings = onOpenChatSettings,
        onOpenCallSettings = onOpenCallSettings,
        onOpenPairingSettings =
            if (connectedDevice != null && onOpenPairingSettings != null) {
                { onOpenPairingSettings(connectedDevice) }
            } else {
                null
            },
        onStartVoiceCall =
            if (connectedDevice != null && onStartVoiceCall != null) {
                { onStartVoiceCall(connectedDevice) }
            } else {
                null
            },
        onStartVideoCall =
            if (connectedDevice != null && onStartVideoCall != null) {
                { onStartVideoCall(connectedDevice) }
            } else {
                null
            },
        onBack = onBack,
        onMarkAsRead = { chatsViewModel.markChatAsRead(effectiveChatId) },
        onDeleteMessage = { msgId -> chatsViewModel.deleteChatMessage(msgId) },
        onDeleteMessageForEveryone = { msgId -> chatsViewModel.deleteChatMessageForEveryone(msgId) },
        onDeleteMessageWithMedia = { msgId, deleteMedia -> chatsViewModel.deleteChatMessage(msgId, deleteMedia) },
        onDeleteMessageForEveryoneWithMedia = { msgId, deleteMedia ->
            chatsViewModel.deleteChatMessageForEveryone(msgId, deleteMedia)
        },
        onEditMessage = { msgId, newBody -> chatsViewModel.editChatMessage(msgId, newBody) },
        onDeleteChat = { chatsViewModel.deleteChatThread(effectiveChatId) },
        liveLocationSessions = liveLocationSessions,
        peerLocationPolicies = peerLocationPolicies,
        mapLibreStyleConfig = mapLibreStyleConfig,
        immichConfig = immichConfig,
        onStartTimedLiveLocation =
            if (connectedDevice != null) {
                { durationMs, isApproximate ->
                    chatsViewModel.startTimedLiveLocation(
                        peerId = connectedDevice.peer.peerId,
                        chatId = effectiveChatId,
                        durationMs = durationMs,
                        isApproximate = isApproximate,
                    )
                }
            } else {
                null
            },
        onStopTimedLiveLocation =
            if (connectedDevice != null) {
                { chatsViewModel.stopTimedLiveLocation(connectedDevice.peer.peerId) }
            } else {
                null
            },
        onSetAlwaysLiveLocation =
            if (connectedDevice != null) {
                { enabled, isApproximate, sendAnchor ->
                    chatsViewModel.setAlwaysLiveLocation(
                        peerId = connectedDevice.peer.peerId,
                        chatId = effectiveChatId,
                        enabled = enabled,
                        isApproximate = isApproximate,
                        sendAnchorMessage = sendAnchor,
                    )
                }
            } else {
                null
            },
        onRequestPeerLiveLocation =
            if (connectedDevice != null) {
                { sessionId ->
                    chatsViewModel.requestPeerLiveLocation(
                        peerId = connectedDevice.peer.peerId,
                        chatId = effectiveChatId,
                        sessionId = sessionId,
                    )
                }
            } else {
                null
            },
        onSendWatchHeartbeat =
            if (connectedDevice != null) {
                { sessionId, isStart ->
                    chatsViewModel.sendLiveLocationWatchHeartbeat(
                        peerId = connectedDevice.peer.peerId,
                        chatId = effectiveChatId,
                        sessionId = sessionId,
                        isStart = isStart,
                    )
                }
            } else {
                null
            },
        onSendWatchStop =
            if (connectedDevice != null) {
                { sessionId ->
                    chatsViewModel.sendLiveLocationWatchStop(
                        peerId = connectedDevice.peer.peerId,
                        chatId = effectiveChatId,
                        sessionId = sessionId,
                    )
                }
            } else {
                null
            },
        mentionCandidates = mentionCandidates,
        selfUsername = localIdentity?.username.orEmpty(),
        onOpenMyProfile = { showMyProfileSheet = true },
    )

    if (showMyProfileSheet) {
        MyProfileSheet(
            chatsViewModel = chatsViewModel,
            onDismiss = { showMyProfileSheet = false },
        )
    }
}
