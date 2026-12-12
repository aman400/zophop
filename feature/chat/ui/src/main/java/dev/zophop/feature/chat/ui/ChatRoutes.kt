package dev.zophop.feature.chat.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatThreadSummary
import dev.zophop.feature.chat.domain.ChatsViewModel
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatSortOption
import dev.zophop.ui.chats.ChatThreadFilter
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.NewChatDevicesScreen
import dev.zophop.ui.chats.findConnectedDeviceForChat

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
    onOpenChat: (ChatThreadSummary) -> Unit,
    onOpenSearchedMessage: (ChatMessageEntity) -> Unit,
) {
    val threadsNullable by
        remember {
            chatsViewModel.chatThreads
        }.collectAsState(initial = null)
    val isChatsLoading = threadsNullable == null
    val threads = threadsNullable.orEmpty()
    val connectedDevices by chatsViewModel.connectedChatDevices.collectAsState()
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
        searchQuery = searchQuery,
        matchingMessages = matchingMessages,
        threadFilter = threadFilter,
        onThreadFilterChange = onThreadFilterChange,
        sortOption = sortOption,
        onSortOptionChange = onSortOptionChange,
        onResetFilters = onResetFilters,
        hasNotificationPermission = hasNotificationPermission,
        onRequestNotificationPermission = onRequestNotificationPermission,
        onOpenChat = onOpenChat,
        onOpenSearchedMessage = onOpenSearchedMessage,
        onDeleteChat = { chatId -> chatsViewModel.deleteChatThread(chatId) },
    )
}

@Composable
fun NewChatDevicesRoute(
    chatsViewModel: ChatsViewModel,
    onSelectDevice: (ConnectedChatDevice) -> Unit,
    onOpenPairing: () -> Unit = {},
    onBack: () -> Unit,
) {
    val connectedDevices by chatsViewModel.connectedChatDevices.collectAsState()
    val isRefreshing by chatsViewModel.isRefreshingConnectedDevices.collectAsState()

    NewChatDevicesScreen(
        devices = connectedDevices,
        isRefreshing = isRefreshing,
        onRefresh = { chatsViewModel.refreshConnectedDevicesStatus() },
        onSelectDevice = { device ->
            chatsViewModel.markChatAsRead(device.chatId)
            onSelectDevice(device)
        },
        onOpenPairing = onOpenPairing,
        onBack = onBack,
    )
}

@Suppress("LongParameterList")
@Composable
fun ChatDetailRoute(
    chatsViewModel: ChatsViewModel,
    chatId: String,
    chatTitle: String,
    targetMessageId: String? = null,
    searchHighlightQuery: String = "",
    enableContextualActions: Boolean = true,
    onOpenDeliveryPolicy: ((ConnectedChatDevice) -> Unit)? = null,
    onStartVoiceCall: ((ConnectedChatDevice) -> Unit)? = null,
    onStartVideoCall: ((ConnectedChatDevice) -> Unit)? = null,
    onBack: () -> Unit,
) {
    val connectedChatDevices by chatsViewModel.connectedChatDevices.collectAsState()
    val isRefreshingConnectedDevices by chatsViewModel.isRefreshingConnectedDevices.collectAsState()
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
        remember(effectiveChatId) {
            chatsViewModel.getChatReactions(effectiveChatId)
        }.collectAsState(initial = emptyList())
    val pinnedMessage by
        remember(effectiveChatId) {
            chatsViewModel.getPinnedMessage(effectiveChatId)
        }.collectAsState(initial = null)
    val starredMessages by
        remember(effectiveChatId) {
            chatsViewModel.getStarredMessages(effectiveChatId)
        }.collectAsState(initial = emptyList())

    val threads by chatsViewModel.chatThreads.collectAsState()
    val threadSummary = remember(effectiveChatId, threads) { threads.firstOrNull { it.chatId == effectiveChatId } }

    var lastLoadedCount by remember(effectiveChatId) { mutableIntStateOf(-1) }
    var reachedLocalEnd by remember(effectiveChatId) { mutableStateOf(false) }

    LaunchedEffect(chatMessages) {
        if (lastLoadedCount > 0 && chatMessages.size == lastLoadedCount) {
            reachedLocalEnd = true
        }
        lastLoadedCount = chatMessages.size
    }

    val hasMoreHistory =
        remember(chatMessages.size, threadSummary, reachedLocalEnd) {
            if (reachedLocalEnd) {
                false
            } else {
                val totalCount = threadSummary?.messageCount ?: 0
                chatMessages.size < totalCount || totalCount == 0
            }
        }

    val canReplyExternal =
        remember(effectiveChatId, effectiveChatTitle, chatMessages, externalReplyVersion, connectedDevice) {
            connectedDevice == null &&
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

    val remoteTypingState by chatsViewModel.remoteTypingState.collectAsState()
    val isPeerTyping =
        remember(connectedDevice, remoteTypingState) {
            val peerId = connectedDevice?.peer?.peerId.orEmpty()
            peerId.isNotBlank() && remoteTypingState[peerId] == true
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
        isRefreshingDevice = isRefreshingConnectedDevices,
        enableContextualActions = enableContextualActions,
        reactions = chatReactions,
        onTogglePin = { chatsViewModel.togglePinnedStatus(it) },
        onToggleStar = { chatsViewModel.toggleStarredStatus(it) },
        onSendTypingSignal = { isTyping ->
            connectedDevice?.peer?.let { peer ->
                chatsViewModel.sendTypingSignal(peer, effectiveChatId, isTyping)
            }
        },
        onRefreshDeviceStatus = { chatsViewModel.refreshConnectedDevicesStatus() },
        onUpdatePeerProfile = { chatsViewModel.updateP2pPeerConfig(it) },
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
        onCancelQueuedMessage = { msgId -> chatsViewModel.cancelQueuedChatMessage(msgId) },
        onOpenDeliveryPolicy =
            if (connectedDevice != null && onOpenDeliveryPolicy != null) {
                { onOpenDeliveryPolicy(connectedDevice) }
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
        onDeleteChat = { chatsViewModel.deleteChatThread(effectiveChatId) },
    )
}
