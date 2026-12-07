package dev.zophop.ui.chats

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.domain.engine.executors.ChatContextualAction
import dev.zophop.domain.engine.executors.ChatContextualActionEngine
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

private data class ChatWindowPalette(
    val wallpaperBg: Color,
    val wallpaperDot: Color,
    val outgoingBubbleBg: Color,
    val outgoingBorder: Color,
    val outgoingText: Color,
    val outgoingMeta: Color,
    val outgoingLink: Color,
    val incomingBubbleBg: Color,
    val incomingBorder: Color,
    val incomingText: Color,
    val incomingMeta: Color,
    val incomingLink: Color,
    val dateSeparatorBg: Color,
    val composerFieldBg: Color,
    val accent: Color,
    val onAccent: Color,
)

@Composable
internal fun chatDetailResolvedColorsForTest(): Map<String, Color> {
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val palette = resolveChatWindowPalette(isDark)
    return mapOf(
        "wallpaperBg" to palette.wallpaperBg,
        "outgoingBubbleBg" to palette.outgoingBubbleBg,
        "accent" to palette.accent,
        "onAccent" to palette.onAccent,
    )
}

@Composable
private fun resolveChatWindowPalette(isDark: Boolean): ChatWindowPalette {
    val cs = MaterialTheme.colorScheme
    return ChatWindowPalette(
        wallpaperBg =
            if (isDark) {
                lerp(cs.background, cs.surfaceVariant, 0.22f)
            } else {
                lerp(cs.surfaceContainerLow, cs.background, 0.50f)
            },
        wallpaperDot = cs.primary.copy(alpha = if (isDark) 0.08f else 0.07f),
        outgoingBubbleBg =
            if (isDark) {
                lerp(cs.primaryContainer, cs.primary, 0.08f)
            } else {
                lerp(cs.primaryContainer, cs.surface, 0.10f)
            },
        outgoingBorder = cs.primary.copy(alpha = if (isDark) 0.18f else 0.20f),
        outgoingText = cs.onPrimaryContainer,
        outgoingMeta = cs.onPrimaryContainer.copy(alpha = 0.72f),
        outgoingLink =
            if (isDark) {
                lerp(cs.primary, cs.onPrimaryContainer, 0.42f)
            } else {
                cs.primary
            },
        incomingBubbleBg = if (isDark) lerp(cs.surface, cs.surfaceVariant, 0.45f) else cs.surface,
        incomingBorder = cs.outlineVariant.copy(alpha = if (isDark) 0.45f else 0.75f),
        incomingText = cs.onSurface,
        incomingMeta = cs.onSurfaceVariant,
        incomingLink = cs.primary,
        dateSeparatorBg = if (isDark) lerp(cs.surface, cs.surfaceVariant, 0.50f) else cs.surface,
        composerFieldBg = if (isDark) lerp(cs.surface, cs.surfaceVariant, 0.50f) else cs.surface,
        accent = cs.primary,
        onAccent = cs.onPrimary,
    )
}

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatDetailScreen(
    chatId: String,
    chatTitle: String,
    messages: List<ChatMessageEntity>,
    connectedDevice: ConnectedChatDevice? = null,
    extraAliases: Set<String> = emptySet(),
    targetMessageId: String? = null,
    searchHighlightQuery: String = "",
    isRefreshingDevice: Boolean = false,
    enableContextualActions: Boolean = true,
    onRefreshDeviceStatus: (() -> Unit)? = null,
    onSendMessage: ((String) -> Unit)? = null,
    onRetryMessage: (String) -> Unit = {},
    onRetryAllQueued: (() -> Unit)? = null,
    onCancelQueuedMessage: ((String) -> Unit)? = null,
    onOpenDeliveryPolicy: (() -> Unit)? = null,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)? = null,
    isBubbleMode: Boolean = false,
    onBack: () -> Unit,
    onMarkAsRead: () -> Unit,
    onDeleteMessage: (String) -> Unit,
    onDeleteChat: () -> Unit,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val palette = resolveChatWindowPalette(isDark)
    var showDeleteChatDialog by remember { mutableStateOf(false) }
    var selectedMessageIds by remember { mutableStateOf(emptySet<String>()) }
    var textSelectionMessageId by remember { mutableStateOf<String?>(null) }
    var activeEntityForAction by remember { mutableStateOf<ChatDetectedEntity?>(null) }
    var infoMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var isSearchInChatActive by rememberSaveable(chatId) { mutableStateOf(false) }
    var inChatSearchQuery by rememberSaveable(chatId) { mutableStateOf("") }
    var inChatMatchCursor by remember(chatId, inChatSearchQuery) { mutableIntStateOf(0) }
    var highlightedMessageId by remember(chatId, targetMessageId) { mutableStateOf<String?>(null) }
    var scrolledToTarget by remember(chatId, targetMessageId) { mutableStateOf(false) }
    var previousMessageCount by remember(chatId) { mutableIntStateOf(0) }
    var draftMessage by rememberSaveable(chatId) { mutableStateOf("") }

    val selectedMessages =
        remember(selectedMessageIds, messages) {
            messages.filter { it.id in selectedMessageIds }
        }
    val textSelectionMessage =
        remember(textSelectionMessageId, messages) {
            textSelectionMessageId?.let { id -> messages.firstOrNull { it.id == id } }
        }
    val matchingIndices =
        remember(messages, inChatSearchQuery, isSearchInChatActive) {
            computeInChatMatchingIndices(messages, inChatSearchQuery, isSearchInChatActive)
        }
    val latestWorkflowMessage =
        remember(messages) {
            messages.lastOrNull(::isWorkflowMessage)
        }
    val resolvedPeerId =
        remember(connectedDevice, messages) {
            connectedDevice?.peer?.peerId?.ifBlank { null }
                ?: messages.lastOrNull { it.targetPeerId.isNotBlank() }?.targetPeerId.orEmpty()
        }
    val chatAliases =
        remember(chatId, chatTitle, connectedDevice, extraAliases, messages) {
            buildChatAliases(chatId, chatTitle, connectedDevice, extraAliases, messages)
        }

    ChatDetailBackHandler(
        isBubbleMode = isBubbleMode,
        hasActiveEntity = activeEntityForAction != null,
        hasInfoMessage = infoMessage != null,
        hasTextSelection = textSelectionMessage != null,
        hasSelectedMessages = selectedMessages.isNotEmpty(),
        isSearchActive = isSearchInChatActive,
        onClearActiveEntity = { activeEntityForAction = null },
        onClearInfoMessage = { infoMessage = null },
        onClearTextSelection = { textSelectionMessageId = null },
        onClearSelectedMessages = { selectedMessageIds = emptySet() },
        onCloseSearch = {
            isSearchInChatActive = false
            inChatSearchQuery = ""
        },
        onBack = onBack,
    )

    LaunchedEffect(chatId, chatTitle) {
        ChatNotificationHelper.publishConversationShortcut(context, chatId, chatTitle)
    }

    LaunchedEffect(chatAliases) {
        ChatNotificationHelper.cancelChatNotifications(
            context = context,
            identifiers = chatAliases,
            preserveActiveBubbles = true,
        )
    }

    ChatNotificationSuppressorEffect(
        context = context,
        chatAliases = chatAliases,
        peerId = resolvedPeerId,
        onMarkAsRead = onMarkAsRead,
    )

    LaunchedEffect(chatId, messages.size, targetMessageId) {
        ChatNotificationHelper.cancelChatNotifications(
            context = context,
            identifiers = chatAliases,
            preserveActiveBubbles = true,
        )
        if (messages.any { !it.isRead }) {
            onMarkAsRead()
        }
        if (messages.isNotEmpty()) {
            val targetIdx =
                if (!targetMessageId.isNullOrBlank() && !scrolledToTarget) {
                    messages.indexOfFirst { it.id == targetMessageId }
                } else {
                    -1
                }
            if (targetIdx >= 0) {
                listState.scrollToItem(targetIdx)
                scrolledToTarget = true
                highlightedMessageId = targetMessageId
            } else if (targetMessageId.isNullOrBlank()) {
                listState.scrollToItem(messages.lastIndex)
            } else if (scrolledToTarget && previousMessageCount in 1 until messages.size) {
                listState.scrollToItem(messages.lastIndex)
            }
            previousMessageCount = messages.size
        }
    }

    LaunchedEffect(isSearchInChatActive, inChatSearchQuery, inChatMatchCursor, matchingIndices) {
        if (isSearchInChatActive && matchingIndices.isNotEmpty()) {
            val safeIdx = inChatMatchCursor.coerceIn(0, matchingIndices.lastIndex)
            val msgIdx = matchingIndices[safeIdx]
            listState.scrollToItem(msgIdx)
            highlightedMessageId = messages[msgIdx].id
        }
    }

    LaunchedEffect(highlightedMessageId) {
        if (highlightedMessageId != null) {
            delay(1800.milliseconds)
            highlightedMessageId = null
        }
    }

    val handleEntityClick: (ChatDetectedEntity) -> Unit = { entity ->
        if (entity.type == ChatEntityType.URL) {
            openExternalUrl(context, entity.uri)
        } else {
            activeEntityForAction = entity
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(palette.wallpaperBg),
    ) {
        WhatsAppWallpaperPattern(dotColor = palette.wallpaperDot)

        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                ChatDetailScaffoldTopBar(
                    context = context,
                    chatTitle = chatTitle,
                    messageCount = messages.size,
                    connectedDevice = connectedDevice,
                    latestWorkflowMessage = latestWorkflowMessage,
                    isRefreshingDevice = isRefreshingDevice,
                    textSelectionMessage = textSelectionMessage,
                    selectedMessages = selectedMessages,
                    isSearchInChatActive = isSearchInChatActive,
                    inChatSearchQuery = inChatSearchQuery,
                    inChatMatchCursor = inChatMatchCursor,
                    matchingCount = matchingIndices.size,
                    onRefreshDeviceStatus = onRefreshDeviceStatus,
                    onOpenDeliveryPolicy = onOpenDeliveryPolicy,
                    onBack = onBack,
                    onDeleteChatClick = { showDeleteChatDialog = true },
                    onClearTextSelection = { textSelectionMessageId = null },
                    onClearSelectedMessages = { selectedMessageIds = emptySet() },
                    onSelectTextMessage = { id ->
                        textSelectionMessageId = id
                        selectedMessageIds = emptySet()
                    },
                    onShowMessageInfo = { msg ->
                        infoMessage = msg
                        selectedMessageIds = emptySet()
                    },
                    onRetryMessage = { id ->
                        onRetryMessage(id)
                        selectedMessageIds = emptySet()
                    },
                    onCancelQueuedMessage =
                        onCancelQueuedMessage?.let { cancelFn ->
                            { id ->
                                cancelFn(id)
                                selectedMessageIds = emptySet()
                            }
                        },
                    onDeleteMessages = { ids ->
                        ids.forEach(onDeleteMessage)
                        selectedMessageIds = emptySet()
                    },
                    onOpenSearch = {
                        isSearchInChatActive = true
                        inChatMatchCursor = 0
                    },
                    onSearchQueryChange = { q ->
                        inChatSearchQuery = q
                        inChatMatchCursor = 0
                    },
                    onSearchCursorChange = { newCursor ->
                        inChatMatchCursor = newCursor
                    },
                    onCloseSearch = {
                        isSearchInChatActive = false
                        inChatSearchQuery = ""
                    },
                )
            },
            bottomBar = {
                if (onSendMessage != null) {
                    WhatsAppReplyComposerBar(
                        palette = palette,
                        draftMessage = draftMessage,
                        onDraftChange = { draftMessage = it },
                        onSendClick = {
                            val textToSend = draftMessage.trim()
                            if (textToSend.isBlank()) return@WhatsAppReplyComposerBar
                            draftMessage = ""
                            onSendMessage(textToSend)
                        },
                    )
                }
            },
        ) { innerPadding ->
            ChatDetailBody(
                chatId = chatId,
                innerPadding = innerPadding,
                listState = listState,
                chatTitle = chatTitle,
                messages = messages,
                connectedDevice = connectedDevice,
                isDark = isDark,
                palette = palette,
                selectedMessageIds = selectedMessageIds,
                textSelectionMessageId = textSelectionMessageId,
                highlightedMessageId = highlightedMessageId,
                searchHighlightQuery =
                    if (isSearchInChatActive && inChatSearchQuery.isNotBlank()) {
                        inChatSearchQuery
                    } else {
                        searchHighlightQuery
                    },
                highlightAllMatches = isSearchInChatActive && inChatSearchQuery.isNotBlank(),
                targetMessageId = targetMessageId,
                onToggleSelectMessage = { msgId ->
                    textSelectionMessageId = null
                    selectedMessageIds =
                        if (msgId in selectedMessageIds) {
                            selectedMessageIds - msgId
                        } else {
                            selectedMessageIds + msgId
                        }
                },
                onClearTextSelection = { textSelectionMessageId = null },
                enableContextualActions = enableContextualActions,
                linkPreviewFetcher = linkPreviewFetcher,
                onEntityClick = handleEntityClick,
                onOpenPreviewUrl = { url -> openExternalUrl(context, url) },
                onRetryMessage = onRetryMessage,
                onRetryAllQueued = onRetryAllQueued,
            )
        }
    }

    ChatDetailDialogs(
        context = context,
        chatTitle = chatTitle,
        activeEntityForAction = activeEntityForAction,
        infoMessage = infoMessage,
        showDeleteChatDialog = showDeleteChatDialog,
        onDismissEntityDialog = { activeEntityForAction = null },
        onDismissInfoDialog = { infoMessage = null },
        onSelectTextFromInfo = { id -> textSelectionMessageId = id },
        onDismissDeleteDialog = { showDeleteChatDialog = false },
        onConfirmDeleteChat = {
            showDeleteChatDialog = false
            onDeleteChat()
            onBack()
        },
    )
}

@Suppress("LongParameterList")
@Composable
private fun ChatDetailBackHandler(
    isBubbleMode: Boolean,
    hasActiveEntity: Boolean,
    hasInfoMessage: Boolean,
    hasTextSelection: Boolean,
    hasSelectedMessages: Boolean,
    isSearchActive: Boolean,
    onClearActiveEntity: () -> Unit,
    onClearInfoMessage: () -> Unit,
    onClearTextSelection: () -> Unit,
    onClearSelectedMessages: () -> Unit,
    onCloseSearch: () -> Unit,
    onBack: () -> Unit,
) {
    val hasUiBackState =
        hasActiveEntity ||
            hasInfoMessage ||
            hasTextSelection ||
            hasSelectedMessages ||
            isSearchActive
    BackHandler(enabled = !isBubbleMode || hasUiBackState) {
        when {
            hasActiveEntity -> onClearActiveEntity()
            hasInfoMessage -> onClearInfoMessage()
            hasTextSelection -> onClearTextSelection()
            hasSelectedMessages -> onClearSelectedMessages()
            isSearchActive -> onCloseSearch()
            else -> onBack()
        }
    }
}

@Composable
private fun ChatDetailDialogs(
    context: Context,
    chatTitle: String,
    activeEntityForAction: ChatDetectedEntity?,
    infoMessage: ChatMessageEntity?,
    showDeleteChatDialog: Boolean,
    onDismissEntityDialog: () -> Unit,
    onDismissInfoDialog: () -> Unit,
    onSelectTextFromInfo: (String) -> Unit,
    onDismissDeleteDialog: () -> Unit,
    onConfirmDeleteChat: () -> Unit,
) {
    activeEntityForAction?.let { entity ->
        ChatEntityActionDialog(
            entity = entity,
            context = context,
            onDismiss = onDismissEntityDialog,
        )
    }

    infoMessage?.let { msg ->
        ChatMessageInfoDialog(
            message = msg,
            context = context,
            onSelectText = { onSelectTextFromInfo(msg.id) },
            onCopy = { copyMessagesToClipboard(context, listOf(msg.body)) },
            onShare = { shareChatText(context, msg.body) },
            onDismiss = onDismissInfoDialog,
        )
    }

    if (showDeleteChatDialog) {
        AlertDialog(
            onDismissRequest = onDismissDeleteDialog,
            title = { Text("Delete Conversation?") },
            text = { Text("Delete '$chatTitle' and all stored messages in this thread?") },
            confirmButton = {
                TextButton(
                    onClick = onConfirmDeleteChat,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteDialog) {
                    Text("Cancel")
                }
            },
        )
    }
}

private fun computeInChatMatchingIndices(
    messages: List<ChatMessageEntity>,
    query: String,
    isSearchActive: Boolean,
): List<Int> {
    val q = query.trim()
    if (!isSearchActive || q.isEmpty()) return emptyList()
    return messages.mapIndexedNotNull { idx, msg ->
        if (msg.body.contains(q, ignoreCase = true) || msg.sender.contains(q, ignoreCase = true)) {
            idx
        } else {
            null
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChatDetailScaffoldTopBar(
    context: Context,
    chatTitle: String,
    messageCount: Int,
    connectedDevice: ConnectedChatDevice?,
    latestWorkflowMessage: ChatMessageEntity?,
    isRefreshingDevice: Boolean,
    textSelectionMessage: ChatMessageEntity?,
    selectedMessages: List<ChatMessageEntity>,
    isSearchInChatActive: Boolean,
    inChatSearchQuery: String,
    inChatMatchCursor: Int,
    matchingCount: Int,
    onRefreshDeviceStatus: (() -> Unit)?,
    onOpenDeliveryPolicy: (() -> Unit)?,
    onBack: () -> Unit,
    onDeleteChatClick: () -> Unit,
    onClearTextSelection: () -> Unit,
    onClearSelectedMessages: () -> Unit,
    onSelectTextMessage: (String) -> Unit,
    onShowMessageInfo: (ChatMessageEntity) -> Unit,
    onRetryMessage: (String) -> Unit,
    onCancelQueuedMessage: ((String) -> Unit)?,
    onDeleteMessages: (List<String>) -> Unit,
    onOpenSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchCursorChange: (Int) -> Unit,
    onCloseSearch: () -> Unit,
) {
    when {
        textSelectionMessage != null ->
            ChatTextSelectionTopBar(
                onDone = onClearTextSelection,
                onCopyAll = {
                    copyMessagesToClipboard(context, listOf(textSelectionMessage.body))
                    onClearTextSelection()
                },
            )
        selectedMessages.isNotEmpty() ->
            ChatSelectionTopBar(
                selectedMessages = selectedMessages,
                onClearSelection = onClearSelectedMessages,
                onSelectText = { onSelectTextMessage(selectedMessages.first().id) },
                onCopy = {
                    copyMessagesToClipboard(context, selectedMessages.map { it.body })
                    onClearSelectedMessages()
                },
                onShare = {
                    shareChatText(context, selectedMessages.joinToString("\n\n") { it.body })
                    onClearSelectedMessages()
                },
                onMessageInfo = { selectedMessages.firstOrNull()?.let(onShowMessageInfo) },
                onRetry = { selectedMessages.firstOrNull()?.let { onRetryMessage(it.id) } },
                onCancelQueued =
                    onCancelQueuedMessage?.let { cancelFn ->
                        { selectedMessages.firstOrNull()?.let { cancelFn(it.id) } }
                    },
                onDelete = { onDeleteMessages(selectedMessages.map { it.id }) },
            )
        isSearchInChatActive ->
            ChatDetailSearchTopBar(
                query = inChatSearchQuery,
                matchCount = matchingCount,
                activeMatchIndex =
                    if (matchingCount == 0) 0 else inChatMatchCursor.coerceIn(0, matchingCount - 1),
                onQueryChange = onSearchQueryChange,
                onPreviousMatch = {
                    if (matchingCount > 0) {
                        val next = if (inChatMatchCursor <= 0) matchingCount - 1 else inChatMatchCursor - 1
                        onSearchCursorChange(next)
                    }
                },
                onNextMatch = {
                    if (matchingCount > 0) {
                        val next = if (inChatMatchCursor >= matchingCount - 1) 0 else inChatMatchCursor + 1
                        onSearchCursorChange(next)
                    }
                },
                onClose = onCloseSearch,
            )
        else ->
            ChatDetailTopBar(
                chatTitle = chatTitle,
                messageCount = messageCount,
                connectedDevice = connectedDevice,
                latestWorkflowMessage = latestWorkflowMessage,
                isRefreshingDevice = isRefreshingDevice,
                onRefreshDeviceStatus = onRefreshDeviceStatus,
                onOpenDeliveryPolicy = onOpenDeliveryPolicy,
                onOpenSearch = onOpenSearch,
                onBack = onBack,
                onDeleteClick = onDeleteChatClick,
            )
    }
}

@Composable
private fun ChatNotificationSuppressorEffect(
    context: Context,
    chatAliases: Set<String>,
    peerId: String,
    onMarkAsRead: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentAliases by rememberUpdatedState(chatAliases)
    val currentPeerId by rememberUpdatedState(peerId)
    val currentOnMarkAsRead by rememberUpdatedState(onMarkAsRead)

    LaunchedEffect(lifecycleOwner, chatAliases, peerId) {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            ChatNotificationHelper.setActiveOpenChat(chatAliases, peerId)
            ChatNotificationHelper.cancelChatNotifications(
                context = context,
                identifiers = chatAliases,
                preserveActiveBubbles = true,
            )
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    ctx: Context?,
                    intent: Intent?,
                ) {
                    if (intent?.action != ChatNotificationHelper.ACTION_SHOW_CHAT_NOTIFICATION) return
                    val incomingChatId = intent.getStringExtra(ChatNotificationHelper.EXTRA_CHAT_ID).orEmpty()
                    val incomingPeerId = intent.getStringExtra(ChatNotificationHelper.EXTRA_PEER_ID).orEmpty()
                    val normalizedAliases =
                        currentAliases.map(ChatNotificationHelper::normalizeChatKey).toSet()
                    val matchesChat =
                        incomingChatId.isNotBlank() &&
                            normalizedAliases.contains(ChatNotificationHelper.normalizeChatKey(incomingChatId))
                    val matchesPeer =
                        incomingPeerId.isNotBlank() &&
                            currentPeerId.isNotBlank() &&
                            incomingPeerId.equals(currentPeerId, ignoreCase = true)
                    if (matchesChat || matchesPeer) {
                        resultCode = Activity.RESULT_CANCELED
                        abortBroadcast()
                        ChatNotificationHelper.cancelChatNotifications(
                            context = ctx ?: context,
                            identifiers = currentAliases + incomingChatId,
                            preserveActiveBubbles = true,
                        )
                        currentOnMarkAsRead()
                    }
                }
            }

        var isRegistered = false
        val registerSuppressor = {
            if (!isRegistered) {
                val filter =
                    IntentFilter(ChatNotificationHelper.ACTION_SHOW_CHAT_NOTIFICATION).apply {
                        priority = ChatNotificationHelper.FOREGROUND_RECEIVER_PRIORITY
                    }
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                isRegistered = true
            }
            ChatNotificationHelper.setActiveOpenChat(currentAliases, currentPeerId)
            ChatNotificationHelper.cancelChatNotifications(
                context = context,
                identifiers = currentAliases,
                preserveActiveBubbles = true,
            )
        }
        val unregisterSuppressor = {
            ChatNotificationHelper.clearActiveOpenChat()
            if (isRegistered) {
                runCatching { context.unregisterReceiver(receiver) }
                isRegistered = false
            }
        }

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            registerSuppressor()
        } else if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            ChatNotificationHelper.setActiveOpenChat(currentAliases, currentPeerId)
            ChatNotificationHelper.cancelChatNotifications(
                context = context,
                identifiers = currentAliases,
                preserveActiveBubbles = true,
            )
        }

        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        ChatNotificationHelper.setActiveOpenChat(currentAliases, currentPeerId)
                        ChatNotificationHelper.cancelChatNotifications(
                            context = context,
                            identifiers = currentAliases,
                            preserveActiveBubbles = true,
                        )
                    }
                    Lifecycle.Event.ON_RESUME -> registerSuppressor()
                    Lifecycle.Event.ON_PAUSE -> unregisterSuppressor()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregisterSuppressor()
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChatDetailBody(
    chatId: String,
    innerPadding: PaddingValues,
    listState: LazyListState,
    chatTitle: String,
    messages: List<ChatMessageEntity>,
    connectedDevice: ConnectedChatDevice?,
    isDark: Boolean,
    palette: ChatWindowPalette,
    selectedMessageIds: Set<String>,
    textSelectionMessageId: String?,
    highlightedMessageId: String?,
    searchHighlightQuery: String,
    highlightAllMatches: Boolean = false,
    targetMessageId: String?,
    onToggleSelectMessage: (String) -> Unit,
    onClearTextSelection: () -> Unit,
    enableContextualActions: Boolean,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)?,
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onOpenPreviewUrl: (String) -> Unit,
    onRetryMessage: (String) -> Unit,
    onRetryAllQueued: (() -> Unit)? = null,
) {
    if (messages.isEmpty()) {
        ChatEmptyStateCard(
            innerPadding = innerPadding,
            connectedDevice = connectedDevice,
            palette = palette,
        )
        return
    }

    val queuedMessages =
        remember(messages) {
            messages.filter {
                it.direction == ChatDirection.OUTGOING && it.deliveryStatus == ChatDeliveryStatus.QUEUED
            }
        }

    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var previousViewportHeightPx by remember { mutableIntStateOf(0) }
    var pinnedToBottom by remember(chatId, targetMessageId) { mutableStateOf(targetMessageId == null) }

    LaunchedEffect(listState.isScrollInProgress, listState.canScrollForward, messages.size) {
        if (listState.isScrollInProgress || viewportHeightPx == previousViewportHeightPx) {
            pinnedToBottom = !listState.canScrollForward
        }
    }

    LaunchedEffect(viewportHeightPx) {
        val prev = previousViewportHeightPx
        val shrunkPx = if (prev > 0 && viewportHeightPx > 0) prev - viewportHeightPx else 0
        if (shrunkPx > 0 && pinnedToBottom && messages.isNotEmpty()) {
            listState.scrollBy(shrunkPx.toFloat())
        }
        previousViewportHeightPx = viewportHeightPx
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
    ) {
        if (queuedMessages.isNotEmpty()) {
            ChatQueueStatusBanner(
                queuedMessages = queuedMessages,
                isDark = isDark,
                onRetryAll = onRetryAllQueued ?: { queuedMessages.forEach { onRetryMessage(it.id) } },
            )
        }

        LazyColumn(
            state = listState,
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { viewportHeightPx = it.height },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
        ) {
            itemsIndexed(
                items = messages,
                key = { _, msg -> msg.id },
            ) { index, message ->
                val prevMessage = messages.getOrNull(index - 1)
                val showDateHeader =
                    prevMessage == null || !isSameCalendarDay(prevMessage.timestamp, message.timestamp)
                val isFirstInGroup =
                    showDateHeader ||
                        prevMessage.direction != message.direction ||
                        !prevMessage.sender.equals(message.sender, ignoreCase = true)

                if (showDateHeader) {
                    ChatDateSeparator(timestamp = message.timestamp, palette = palette)
                } else {
                    Spacer(modifier = Modifier.size(if (isFirstInGroup) 8.dp else 2.dp))
                }

                val bubbleHighlightQuery =
                    if (highlightAllMatches || targetMessageId == message.id) {
                        searchHighlightQuery
                    } else {
                        ""
                    }

                WhatsAppMessageBubble(
                    message = message,
                    chatTitle = chatTitle,
                    isDark = isDark,
                    palette = palette,
                    isFirstInGroup = isFirstInGroup,
                    isSelected = message.id in selectedMessageIds,
                    hasActiveSelection = selectedMessageIds.isNotEmpty(),
                    isTextSelectionActive = textSelectionMessageId == message.id,
                    isSearchHighlighted = highlightedMessageId == message.id,
                    highlightQuery = bubbleHighlightQuery,
                    enableContextualActions = enableContextualActions,
                    linkPreviewFetcher = linkPreviewFetcher,
                    onClick = {
                        when {
                            textSelectionMessageId != null -> onClearTextSelection()
                            selectedMessageIds.isNotEmpty() -> onToggleSelectMessage(message.id)
                            message.isRetryableOutgoing() -> onRetryMessage(message.id)
                        }
                    },
                    onLongClick = { onToggleSelectMessage(message.id) },
                    onEntityClick = { entity ->
                        if (selectedMessageIds.isNotEmpty()) {
                            onToggleSelectMessage(message.id)
                        } else {
                            onEntityClick(entity)
                        }
                    },
                    onOpenPreviewUrl = onOpenPreviewUrl,
                    onRetry = { onRetryMessage(message.id) },
                )
            }
        }
    }
}

private fun ChatMessageEntity.isRetryableOutgoing(): Boolean =
    direction == ChatDirection.OUTGOING &&
        (deliveryStatus == ChatDeliveryStatus.FAILED || deliveryStatus == ChatDeliveryStatus.QUEUED)

@Composable
private fun ChatEmptyStateCard(
    innerPadding: PaddingValues,
    connectedDevice: ConnectedChatDevice?,
    palette: ChatWindowPalette,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.incomingBubbleBg,
            border = BorderStroke(0.5.dp, palette.incomingBorder),
            shadowElevation = 1.dp,
        ) {
            Text(
                text =
                    if (connectedDevice != null) {
                        "Messages are end-to-end encrypted over P2P TLS. Send a message to ${connectedDevice.displayName}."
                    } else {
                        "No messages in this conversation."
                    },
                style = MaterialTheme.typography.bodySmall,
                color = palette.incomingMeta,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun WhatsAppWallpaperPattern(dotColor: Color) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val spacing = 32.dp.toPx()
        val radius = 1.4.dp.toPx()
        var y = spacing / 2f
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) spacing / 2f else spacing
            while (x < size.width) {
                drawCircle(color = dotColor, radius = radius, center = Offset(x, y))
                x += spacing
            }
            y += spacing
            row++
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatTextSelectionTopBar(
    onDone: () -> Unit,
    onCopyAll: () -> Unit,
) {
    TopAppBar(
        title = {
            Text(
                text = "Select text to copy",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        },
        navigationIcon = {
            IconButton(onClick = onDone) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Exit text selection",
                )
            }
        },
        actions = {
            TextButton(onClick = onCopyAll) {
                Text("Copy all")
            }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
    )
}

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatSelectionTopBar(
    selectedMessages: List<ChatMessageEntity>,
    onClearSelection: () -> Unit,
    onSelectText: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onMessageInfo: () -> Unit,
    onRetry: () -> Unit,
    onCancelQueued: (() -> Unit)? = null,
    onDelete: () -> Unit,
) {
    val singleMessage = selectedMessages.singleOrNull()
    var showOverflowMenu by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Text(
                text = "${selectedMessages.size} selected",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        },
        navigationIcon = {
            IconButton(onClick = onClearSelection) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear selection",
                )
            }
        },
        actions = {
            if (singleMessage?.isRetryableOutgoing() == true) {
                IconButton(onClick = onRetry) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Retry message",
                    )
                }
            }
            if (singleMessage != null) {
                IconButton(onClick = onSelectText) {
                    Icon(
                        imageVector = Icons.Default.SelectAll,
                        contentDescription = "Select text",
                    )
                }
            }
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy message",
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete message",
                )
            }
            IconButton(onClick = { showOverflowMenu = true }) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "More message actions",
                )
            }
            DropdownMenu(
                expanded = showOverflowMenu,
                onDismissRequest = { showOverflowMenu = false },
            ) {
                DropdownMenuItem(
                    text = { Text("Share") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        showOverflowMenu = false
                        onShare()
                    },
                )
                if (singleMessage != null) {
                    DropdownMenuItem(
                        text = { Text("Message info") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            onMessageInfo()
                        },
                    )
                    if (singleMessage.direction == ChatDirection.OUTGOING &&
                        singleMessage.deliveryStatus == ChatDeliveryStatus.QUEUED &&
                        onCancelQueued != null
                    ) {
                        DropdownMenuItem(
                            text = { Text("Stop auto-retry") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onCancelQueued()
                            },
                        )
                    }
                }
            }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
    )
}

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatDetailTopBar(
    chatTitle: String,
    messageCount: Int,
    connectedDevice: ConnectedChatDevice?,
    latestWorkflowMessage: ChatMessageEntity?,
    isRefreshingDevice: Boolean,
    onRefreshDeviceStatus: (() -> Unit)?,
    onOpenDeliveryPolicy: (() -> Unit)?,
    onOpenSearch: () -> Unit,
    onBack: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val initials = remember(chatTitle) { computeDetailInitials(chatTitle) }
    val workflowVisual =
        remember(connectedDevice, latestWorkflowMessage) {
            if (connectedDevice == null && latestWorkflowMessage != null) {
                resolveWorkflowSourceVisual(latestWorkflowMessage.sourceType)
            } else {
                null
            }
        }

    TopAppBar(
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(modifier = Modifier.size(36.dp)) {
                    if (workflowVisual != null) {
                        Box(
                            modifier =
                                Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(workflowVisual.accentColor.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = workflowVisual.icon,
                                contentDescription = "${workflowVisual.label} workflow",
                                tint = workflowVisual.accentColor,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier =
                                Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = initials,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    if (connectedDevice?.isOnline == true) {
                        Box(
                            modifier =
                                Modifier
                                    .size(10.dp)
                                    .align(Alignment.BottomEnd)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .padding(1.5.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = chatTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle =
                        when {
                            connectedDevice != null ->
                                buildString {
                                    append(if (connectedDevice.isOnline) "online" else "paired")
                                    if (connectedDevice.endpointLabel.isNotBlank()) {
                                        append(" • ")
                                        append(connectedDevice.endpointLabel)
                                    }
                                }
                            workflowVisual != null -> {
                                val detail =
                                    latestWorkflowMessage?.workflowName?.takeIf { it.isNotBlank() }
                                        ?: "$messageCount ${if (messageCount == 1) "message" else "messages"}"
                                "${workflowVisual.label} • $detail"
                            }
                            else -> "$messageCount ${if (messageCount == 1) "message" else "messages"}"
                        }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            when {
                                connectedDevice?.isOnline == true -> MaterialTheme.colorScheme.primary
                                workflowVisual != null -> workflowVisual.accentColor
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to Chats",
                )
            }
        },
        actions = {
            IconButton(onClick = onOpenSearch) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search in chat",
                )
            }
            if (connectedDevice != null && onRefreshDeviceStatus != null) {
                IconButton(
                    onClick = onRefreshDeviceStatus,
                    enabled = !isRefreshingDevice,
                ) {
                    if (isRefreshingDevice) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Check device connection",
                        )
                    }
                }
            }
            if (connectedDevice != null && onOpenDeliveryPolicy != null) {
                IconButton(onClick = onOpenDeliveryPolicy) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Queue & precondition rules",
                    )
                }
            }
            IconButton(onClick = onDeleteClick) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete conversation",
                )
            }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
    )
}

@Composable
private fun WhatsAppReplyComposerBar(
    palette: ChatWindowPalette,
    draftMessage: String,
    onDraftChange: (String) -> Unit,
    onSendClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                    ),
                )
                .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedTextField(
            value = draftMessage,
            onValueChange = onDraftChange,
            placeholder = {
                Text(
                    text = "Message",
                    color = palette.incomingMeta,
                )
            },
            maxLines = 5,
            shape = RoundedCornerShape(24.dp),
            colors =
                OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = palette.composerFieldBg,
                    unfocusedContainerColor = palette.composerFieldBg,
                    focusedTextColor = palette.incomingText,
                    unfocusedTextColor = palette.incomingText,
                    focusedBorderColor = palette.accent.copy(alpha = 0.45f),
                    unfocusedBorderColor = palette.incomingBorder,
                ),
            modifier = Modifier.weight(1f),
        )
        FilledIconButton(
            onClick = onSendClick,
            enabled = draftMessage.isNotBlank(),
            colors =
                IconButtonDefaults.filledIconButtonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent,
                    disabledContainerColor = palette.accent.copy(alpha = 0.38f),
                    disabledContentColor = palette.onAccent.copy(alpha = 0.72f),
                ),
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "Send message",
            )
        }
    }
}

@Composable
private fun ChatDateSeparator(
    timestamp: Long,
    palette: ChatWindowPalette,
) {
    val label = remember(timestamp) { formatDateSeparator(timestamp) }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = palette.dateSeparatorBg,
            border = BorderStroke(0.5.dp, palette.incomingBorder),
            shadowElevation = 0.5.dp,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.incomingMeta,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun WorkflowInnerMessageBubble(
    message: ChatMessageEntity,
    sourceVisual: WorkflowSourceVisual,
    detectedEntities: List<ChatDetectedEntity>,
    highlightQuery: String,
    highlightColor: Color,
    bubbleColor: Color,
    linkColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    isTextSelectionActive: Boolean,
    onEntityClick: (ChatDetectedEntity) -> Unit,
) {
    val accentTint =
        if (isDark) {
            lerp(sourceVisual.accentColor, Color.White, 0.48f)
        } else {
            sourceVisual.accentColor
        }
    val innerBgColor =
        if (isOutgoing) {
            lerp(bubbleColor, MaterialTheme.colorScheme.surface, if (isDark) 0.26f else 0.56f)
        } else {
            lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surface, if (isDark) 0.36f else 0.62f)
        }
    val workflowTitle =
        message.workflowName.ifBlank { "${sourceVisual.label} Workflow" }
    val rawShortId =
        message.executionId
            .ifBlank { message.workflowId }
            .trim()
            .removePrefix("#")
    val workflowIdTag = if (rawShortId.isNotBlank()) "#$rawShortId" else ""

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = innerBgColor,
        border = BorderStroke(0.75.dp, sourceVisual.accentColor.copy(alpha = if (isDark) 0.34f else 0.24f)),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 1.dp, bottom = 2.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
        ) {
            Box(
                modifier =
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(sourceVisual.accentColor),
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = sourceVisual.icon,
                            contentDescription = "${sourceVisual.label} workflow",
                            tint = accentTint,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = workflowTitle,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = accentTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (workflowIdTag.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = sourceVisual.accentColor.copy(alpha = if (isDark) 0.24f else 0.12f),
                        ) {
                            Text(
                                text = workflowIdTag,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = accentTint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = sourceVisual.accentColor.copy(alpha = if (isDark) 0.22f else 0.16f),
                )
                MessageBubbleBodyText(
                    body = message.body,
                    detectedEntities = detectedEntities,
                    highlightQuery = highlightQuery,
                    highlightColor = highlightColor,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    linkColor = linkColor,
                    isTextSelectionActive = isTextSelectionActive,
                    onEntityClick = onEntityClick,
                )
            }
        }
    }
}

@Composable
private fun WhatsAppMessageBubble(
    message: ChatMessageEntity,
    chatTitle: String,
    isDark: Boolean,
    palette: ChatWindowPalette,
    isFirstInGroup: Boolean,
    isSelected: Boolean,
    hasActiveSelection: Boolean = false,
    isTextSelectionActive: Boolean = false,
    isSearchHighlighted: Boolean = false,
    highlightQuery: String = "",
    enableContextualActions: Boolean = true,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onOpenPreviewUrl: (String) -> Unit = {},
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    val isOutgoing = message.direction == ChatDirection.OUTGOING
    val isFailed = isOutgoing && message.deliveryStatus == ChatDeliveryStatus.FAILED
    val isQueued = isOutgoing && message.deliveryStatus == ChatDeliveryStatus.QUEUED
    val isWorkflow = remember(message) { isWorkflowMessage(message) }
    val sourceVisual =
        remember(message.sourceType, isWorkflow) {
            if (isWorkflow) resolveWorkflowSourceVisual(message.sourceType) else null
        }
    val detectedEntities =
        remember(message.id, message.body) {
            detectChatEntities(message.body)
        }
    val contextualActions =
        rememberChatContextualActions(
            message = message,
            enabled = enableContextualActions,
        )
    val linkPreview =
        rememberChatLinkPreview(
            detectedEntities = detectedEntities,
            linkPreviewFetcher = linkPreviewFetcher,
        )
    val timeLabel = remember(message.timestamp) { formatMessageTime(message.timestamp) }
    val showIncomingSender =
        !isOutgoing &&
            isFirstInGroup &&
            message.sender.isNotBlank() &&
            !message.sender.equals(chatTitle, ignoreCase = true)

    val bubbleShape =
        resolveBubbleShape(
            isOutgoing = isOutgoing,
            isFirstInGroup = isFirstInGroup,
        )
    val bubbleColor = if (isOutgoing) palette.outgoingBubbleBg else palette.incomingBubbleBg
    val bubbleBorder =
        when {
            isTextSelectionActive -> BorderStroke(1.5.dp, palette.accent)
            isOutgoing -> BorderStroke(0.5.dp, palette.outgoingBorder)
            else -> BorderStroke(0.5.dp, palette.incomingBorder)
        }
    val textColor = if (isOutgoing) palette.outgoingText else palette.incomingText
    val metaColor = if (isOutgoing) palette.outgoingMeta else palette.incomingMeta
    val linkColor =
        if (isOutgoing && !isWorkflow) {
            palette.outgoingLink
        } else {
            palette.incomingLink
        }
    val selectionBg =
        when {
            isTextSelectionActive -> palette.accent.copy(alpha = 0.14f)
            isSelected -> palette.accent.copy(alpha = 0.18f)
            isSearchHighlighted -> palette.accent.copy(alpha = 0.22f)
            else -> Color.Transparent
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(selectionBg)
                .padding(horizontal = 4.dp),
        horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start,
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = if (isOutgoing) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            val maxBubbleWidth = (maxWidth * 0.80f).coerceAtLeast(160.dp).coerceAtMost(310.dp)
            val minBubbleWidth =
                if (isWorkflow || linkPreview != null || contextualActions.isNotEmpty()) {
                    210.dp.coerceAtMost(maxBubbleWidth)
                } else {
                    84.dp
                }
            val surfaceBaseModifier =
                Modifier
                    .widthIn(min = minBubbleWidth, max = maxBubbleWidth)
                    .clip(bubbleShape)
            val bubbleModifier =
                if (isTextSelectionActive) {
                    surfaceBaseModifier
                } else {
                    surfaceBaseModifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                }

            Surface(
                modifier = bubbleModifier,
                shape = bubbleShape,
                color = bubbleColor,
                border = bubbleBorder,
                shadowElevation = 0.8.dp,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (showIncomingSender) {
                        Text(
                            text = message.sender,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    WhatsAppBubbleContent(
                        message = message,
                        isWorkflow = isWorkflow,
                        sourceVisual = sourceVisual,
                        detectedEntities = detectedEntities,
                        contextualActions = contextualActions,
                        linkPreview = linkPreview,
                        highlightQuery = highlightQuery,
                        highlightColor = palette.accent,
                        bubbleColor = bubbleColor,
                        textColor = textColor,
                        metaColor = metaColor,
                        linkColor = linkColor,
                        isOutgoing = isOutgoing,
                        isDark = isDark,
                        hasActiveSelection = hasActiveSelection,
                        isTextSelectionActive = isTextSelectionActive,
                        onBubbleClick = onClick,
                        onBubbleLongClick = onLongClick,
                        onEntityClick = onEntityClick,
                        onContextualActionClick = { action -> executeChatContextualAction(context, action) },
                        onOpenPreviewUrl = onOpenPreviewUrl,
                    )

                    MessageBubbleFooter(
                        message = message,
                        isWorkflow = isWorkflow,
                        timeLabel = timeLabel,
                        metaColor = metaColor,
                        isOutgoing = isOutgoing,
                        modifier = Modifier.align(Alignment.End),
                    )
                }
            }
        }

        if (isFailed) {
            FailedMessageRetryRow(errorMessage = message.errorMessage, onRetry = onRetry)
        } else if (isQueued) {
            QueuedMessageStatusRow(message = message, isDark = isDark, onRetry = onRetry)
        }
    }
}

@Composable
private fun rememberChatContextualActions(
    message: ChatMessageEntity,
    enabled: Boolean,
): List<ChatContextualAction> {
    val context = LocalContext.current
    val initialActions =
        remember(
            message.id,
            message.body,
            message.sender,
            message.topic,
            message.workflowName,
            message.direction,
            enabled,
        ) {
            if (!enabled) {
                emptyList()
            } else {
                ChatContextualActionEngine.extractFastActions(
                    body = message.body,
                    sender = message.sender,
                    topic = message.topic,
                    workflowName = message.workflowName,
                    direction = message.direction,
                )
            }
        }
    val actionsState =
        produceState(
            initialValue = initialActions,
            key1 = message.id,
            key2 = message.body,
            key3 = enabled,
        ) {
            value =
                if (!enabled) {
                    emptyList()
                } else {
                    ChatContextualActionEngine.extractContextualActions(
                        context = context,
                        body = message.body,
                        sender = message.sender,
                        topic = message.topic,
                        workflowName = message.workflowName,
                        direction = message.direction,
                    )
                }
        }
    return actionsState.value
}

@Composable
private fun rememberChatLinkPreview(
    detectedEntities: List<ChatDetectedEntity>,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)?,
): ChatLinkPreview? {
    val context = LocalContext.current
    val previewUrl =
        remember(detectedEntities) {
            detectedEntities
                .firstOrNull { it.type == ChatEntityType.URL && isPublicPreviewableUrl(it.uri) }
                ?.uri
        }
    val initialPreview =
        remember(previewUrl, linkPreviewFetcher) {
            if (previewUrl != null && linkPreviewFetcher == null) {
                ChatLinkPreviewRepository.shared.getCachedPreview(previewUrl)
            } else {
                null
            }
        }
    val previewState =
        produceState(initialValue = initialPreview, key1 = previewUrl, key2 = linkPreviewFetcher) {
            if (previewUrl == null) {
                value = null
            } else if (value == null) {
                value =
                    if (linkPreviewFetcher != null) {
                        linkPreviewFetcher(previewUrl)
                    } else {
                        ChatLinkPreviewRepository.shared.getOrFetchPreview(context, previewUrl)
                    }
            }
        }
    return previewState.value
}

@Composable
private fun WhatsAppBubbleContent(
    message: ChatMessageEntity,
    isWorkflow: Boolean,
    sourceVisual: WorkflowSourceVisual?,
    detectedEntities: List<ChatDetectedEntity>,
    contextualActions: List<ChatContextualAction>,
    linkPreview: ChatLinkPreview?,
    highlightQuery: String,
    highlightColor: Color,
    bubbleColor: Color,
    textColor: Color,
    metaColor: Color,
    linkColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    hasActiveSelection: Boolean,
    isTextSelectionActive: Boolean,
    onBubbleClick: () -> Unit,
    onBubbleLongClick: () -> Unit,
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onContextualActionClick: (ChatContextualAction) -> Unit,
    onOpenPreviewUrl: (String) -> Unit,
) {
    val renderPreviewCard: @Composable () -> Unit = {
        linkPreview?.let { preview ->
            ChatLinkPreviewCard(
                preview = preview,
                isOutgoing = isOutgoing,
                isDark = isDark,
                textColor = textColor,
                metaColor = metaColor,
                isInteractionEnabled = !isTextSelectionActive,
                onClick = {
                    if (hasActiveSelection) {
                        onBubbleClick()
                    } else {
                        onOpenPreviewUrl(preview.url)
                    }
                },
                onLongClick = onBubbleLongClick,
            )
        }
    }

    if (isWorkflow && sourceVisual != null) {
        WorkflowInnerMessageBubble(
            message = message,
            sourceVisual = sourceVisual,
            detectedEntities = detectedEntities,
            highlightQuery = highlightQuery,
            highlightColor = highlightColor,
            bubbleColor = bubbleColor,
            linkColor = linkColor,
            isOutgoing = isOutgoing,
            isDark = isDark,
            isTextSelectionActive = isTextSelectionActive,
            onEntityClick = onEntityClick,
        )
        renderPreviewCard()
    } else {
        renderPreviewCard()
        MessageBubbleBodyText(
            body = message.body,
            detectedEntities = detectedEntities,
            highlightQuery = highlightQuery,
            highlightColor = highlightColor,
            textColor = textColor,
            linkColor = linkColor,
            isTextSelectionActive = isTextSelectionActive,
            onEntityClick = onEntityClick,
        )
    }

    ChatContextualActionsRow(
        actions = contextualActions,
        isOutgoing = isOutgoing,
        isDark = isDark,
        hasActiveSelection = hasActiveSelection,
        isTextSelectionActive = isTextSelectionActive,
        onActionClick = onContextualActionClick,
        onBubbleClick = onBubbleClick,
        onBubbleLongClick = onBubbleLongClick,
    )
}

private fun resolveBubbleShape(
    isOutgoing: Boolean,
    isFirstInGroup: Boolean,
): RoundedCornerShape =
    when {
        isOutgoing && isFirstInGroup ->
            RoundedCornerShape(topStart = 12.dp, topEnd = 2.dp, bottomEnd = 12.dp, bottomStart = 12.dp)
        !isOutgoing && isFirstInGroup ->
            RoundedCornerShape(topStart = 2.dp, topEnd = 12.dp, bottomEnd = 12.dp, bottomStart = 12.dp)
        else ->
            RoundedCornerShape(12.dp)
    }

@Composable
private fun MessageBubbleBodyText(
    body: String,
    detectedEntities: List<ChatDetectedEntity>,
    highlightQuery: String,
    highlightColor: Color,
    textColor: Color,
    linkColor: Color,
    isTextSelectionActive: Boolean,
    onEntityClick: (ChatDetectedEntity) -> Unit,
) {
    val styledBody =
        buildChatMessageAnnotatedText(
            body = body,
            entities = detectedEntities,
            highlightQuery = highlightQuery,
            linkColor = linkColor,
            enableLinkClicks = !isTextSelectionActive,
            highlightColor = highlightColor,
            highlightBackground = highlightColor.copy(alpha = 0.22f),
            onEntityClick = onEntityClick,
        )
    if (isTextSelectionActive) {
        SelectionContainer {
            Text(
                text = styledBody,
                style = MaterialTheme.typography.bodyMedium,
                color = textColor,
            )
        }
    } else {
        Text(
            text = styledBody,
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
        )
    }
}

@Composable
private fun MessageBubbleFooter(
    message: ChatMessageEntity,
    isWorkflow: Boolean,
    timeLabel: String,
    metaColor: Color,
    isOutgoing: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!isWorkflow && message.topic.isNotBlank() && message.topic != "chat") {
            Text(
                text = "#${message.topic}",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = metaColor,
            )
        }
        Text(
            text = timeLabel,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = metaColor,
        )
        if (isOutgoing) {
            ChatDeliveryStatusIcon(
                status = message.deliveryStatus,
                tintDefault = metaColor,
            )
        }
    }
}

@Composable
private fun ChatQueueStatusBanner(
    queuedMessages: List<ChatMessageEntity>,
    isDark: Boolean,
    onRetryAll: () -> Unit,
) {
    val latest = queuedMessages.lastOrNull()
    val bannerTint = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val bgColor =
        if (isDark) {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.70f)
        }
    val reasonSummary =
        latest?.errorMessage
            ?.substringAfter("•", latest.errorMessage)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "Waiting for preconditions / connection"

    Surface(
        color = bgColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = null,
                tint = bannerTint,
                modifier = Modifier.size(16.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${queuedMessages.size} queued for auto-retry",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = reasonSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onRetryAll) {
                Text("Retry all", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun QueuedMessageStatusRow(
    message: ChatMessageEntity,
    isDark: Boolean,
    onRetry: () -> Unit,
) {
    val tint = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val nextRetryLabel =
        remember(message.nextRetryAtMs) {
            if (message.nextRetryAtMs > System.currentTimeMillis()) {
                val timeStr = formatMessageTime(message.nextRetryAtMs)
                " (next $timeStr)"
            } else {
                ""
            }
        }
    val statusText =
        buildString {
            append(message.errorMessage.ifBlank { "Queued for retry" })
            append(nextRetryLabel)
            append(" • Tap to retry")
        }
    Row(
        modifier =
            Modifier
                .padding(top = 2.dp, end = 4.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onRetry)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Schedule,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            color = tint,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FailedMessageRetryRow(
    errorMessage: String = "",
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(top = 2.dp, end = 4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Row(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "Failed • Tap to retry",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Medium,
            )
        }
        val cleanReason = errorMessage.removeSuffix("• Tap to retry").trim()
        if (cleanReason.isNotBlank()) {
            Text(
                text = cleanReason,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
    }
}

private fun computeDetailInitials(title: String): String {
    val parts =
        title
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "CH"
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.getDefault())
        else -> (parts[0].take(1) + parts[1].take(1)).uppercase(Locale.getDefault())
    }
}

private fun copyMessagesToClipboard(
    context: Context,
    bodies: List<String>,
) {
    if (bodies.isEmpty()) return
    val text = bodies.joinToString("\n\n")
    val toastLabel = if (bodies.size == 1) "Message copied" else "${bodies.size} messages copied"
    copyTextToClipboard(context, text, toastLabel)
}

private fun isSameCalendarDay(
    firstMs: Long,
    secondMs: Long,
): Boolean {
    val c1 = Calendar.getInstance().apply { timeInMillis = firstMs }
    val c2 = Calendar.getInstance().apply { timeInMillis = secondMs }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
        c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

private fun formatDateSeparator(epochMillis: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = epochMillis }
    val yesterday =
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -1)
        }
    return when {
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> "Today"
        yesterday.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            yesterday.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> "Yesterday"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(epochMillis))
    }
}

private fun formatMessageTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMillis))
}

private fun buildChatAliases(
    chatId: String,
    chatTitle: String,
    connectedDevice: ConnectedChatDevice?,
    extraAliases: Set<String>,
    messages: List<ChatMessageEntity>,
): Set<String> =
    buildSet {
        add(chatId)
        if (chatTitle.isNotBlank()) add(chatTitle)
        extraAliases.filter { it.isNotBlank() }.forEach(::add)
        connectedDevice?.let { device ->
            add(device.chatId)
            if (device.displayName.isNotBlank()) add(device.displayName)
            if (device.peer.name.isNotBlank()) add(device.peer.name)
            if (device.peer.deviceName.isNotBlank()) add(device.peer.deviceName)
            if (device.peer.peerId.isNotBlank()) add(device.peer.peerId)
        }
        messages.forEach { msg ->
            if (msg.chatId.isNotBlank()) add(msg.chatId)
            if (msg.chatTitle.isNotBlank()) add(msg.chatTitle)
            if (msg.sender.isNotBlank() && msg.direction == ChatDirection.INCOMING) add(msg.sender)
            if (msg.targetPeerId.isNotBlank()) add(msg.targetPeerId)
        }
    }
