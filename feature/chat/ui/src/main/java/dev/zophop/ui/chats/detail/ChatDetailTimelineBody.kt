package dev.zophop.ui.chats.detail

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Panorama
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.core.ui.rememberUse24HourTime
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.LiveLocationMode
import dev.zophop.data.LiveLocationPolicyStatus
import dev.zophop.data.PeerLocationSharePolicy
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.feature.chat.domain.ChatLiveLocationSession
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.feature.location.permission.LocationPermissionHelper
import dev.zophop.feature.location.permission.rememberLiveLocationPermissionController
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.ChatDetectedEntity
import dev.zophop.ui.chats.ChatLinkPreview
import dev.zophop.ui.chats.ChatWindowPalette
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.LocalAudioPlaybackStateFlow
import dev.zophop.ui.chats.TypingDotsIndicator
import dev.zophop.ui.chats.isWorkflowMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

private const val STICKY_DATE_AUTO_DISMISS_MS = 1400L
private const val STICKY_DATE_ARM_DELAY_MS = 120L

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
internal fun ChatDetailBody(
    chatId: String,
    innerPadding: PaddingValues,
    listState: LazyListState,
    chatTitle: String,
    messages: List<ChatMessageEntity>,
    hasMoreHistory: Boolean,
    timelineItems: List<ChatTimelineItem>,
    reactionsByMessageId: Map<String, List<ChatReactionEntity>> = emptyMap(),
    connectedDevice: ConnectedChatDevice?,
    isDark: Boolean,
    palette: ChatWindowPalette,
    selectedMessageIds: Set<String>,
    textSelectionMessageId: String?,
    highlightedMessageId: String?,
    onHighlightMessage: (String) -> Unit = {},
    searchHighlightQuery: String,
    highlightAllMatches: Boolean = false,
    targetMessageId: String?,
    hasQuickReactionBar: Boolean = false,
    onToggleSelectMessage: (String) -> Unit,
    onClearTextSelection: () -> Unit,
    onSwipeReply: ((ChatMessageEntity) -> Unit)? = null,
    onScrollToQuotedMessage: (String) -> Unit = {},
    onToggleReaction: ((ChatMessageEntity, String) -> Unit)? = null,
    onShowReactionDetails: (ChatMessageEntity) -> Unit = {},
    onOpenPhotoViewer: (ChatMessageEntity, ChatRichPayload) -> Unit = { _, _ -> },
    onOpenPdfViewer: (ChatMessageEntity, ChatRichPayload) -> Unit = { _, _ -> },
    onToggleAudioPlay: (ChatMessageEntity, ChatRichPayload) -> Unit = { _, _ -> },
    onSeekAudio: (String, Float) -> Unit = { _, _ -> },
    onCycleAudioSpeed: () -> Unit = {},
    enableContextualActions: Boolean,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)?,
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onOpenPreviewUrl: (String) -> Unit,
    onRetryMessage: (String) -> Unit,
    onRetryAllQueued: (() -> Unit)? = null,
    onPauseTransfer: ((String) -> Unit)? = null,
    onCancelQueuedMessage: ((String) -> Unit)? = null,
    unreadCountBelow: Int = 0,
    isLoadingInitialMessages: Boolean = false,
    pinnedMessage: ChatMessageEntity? = null,
    onTogglePin: (String) -> Unit = {},
    onLoadMoreOlderMessages: (() -> Unit)? = null,
    onScrollToBottom: () -> Unit = {},
    onClearNewMessagesBelow: () -> Unit = {},
    isPeerTyping: Boolean = false,
    isPeerTypingProvider: (() -> Boolean)? = null,
    onCallBack: ((isVideo: Boolean) -> Unit)? = null,
    liveLocationSessions: Map<String, ChatLiveLocationSession> = emptyMap(),
    mapLibreStyleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    onOpenLiveMap: ((ChatRichPayload, ChatLiveLocationSession?) -> Unit)? = null,
    onStopLiveSharing: (() -> Unit)? = null,
) {
    val showTypingBubble = isPeerTypingProvider?.invoke() ?: isPeerTyping
    if (isLoadingInitialMessages) {
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                color = palette.accent,
                modifier = Modifier.size(36.dp),
            )
        }
        return
    }

    if (messages.isEmpty() && !showTypingBubble) {
        ChatEmptyStateCard(
            innerPadding = innerPadding,
            connectedDevice = connectedDevice,
            palette = palette,
        )
        return
    }

    val messagesById =
        remember(messages) {
            messages.associateBy { it.id }
        }
    val queuedMessages =
        remember(messages) {
            messages.filter {
                !it.isDeleted && it.direction == ChatDirection.OUTGOING && it.deliveryStatus == ChatDeliveryStatus.QUEUED
            }
        }

    val showScrollToBottom by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 1
        }
    }

    val currentOnClearNewMessagesBelow by rememberUpdatedState(onClearNewMessagesBelow)
    LaunchedEffect(listState) {
        snapshotFlow { !listState.canScrollForward }
            .distinctUntilChanged()
            .collect { atBottom ->
                if (atBottom) {
                    currentOnClearNewMessagesBelow()
                }
            }
    }

    var isFetchingOlder by remember(chatId) { mutableStateOf(false) }
    LaunchedEffect(messages) {
        isFetchingOlder = false
    }

    val currentTimelineSize by rememberUpdatedState(timelineItems.size)
    val currentHasMoreHistory by rememberUpdatedState(hasMoreHistory)
    val currentOnLoadMoreOlderMessages by rememberUpdatedState(onLoadMoreOlderMessages)
    LaunchedEffect(listState) {
        snapshotFlow {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            currentHasMoreHistory &&
                currentTimelineSize > 0 &&
                lastVisible >= currentTimelineSize - 2
        }.distinctUntilChanged()
            .collect { shouldLoadMore ->
                if (shouldLoadMore && currentOnLoadMoreOlderMessages != null && !isFetchingOlder) {
                    isFetchingOlder = true
                    currentOnLoadMoreOlderMessages?.invoke()
                }
            }
    }

    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val use24Hour = rememberUse24HourTime()
    val playbackFlow = LocalAudioPlaybackStateFlow.current
    val activeAudioMediaId by remember(playbackFlow) {
        playbackFlow?.map { it.activeMediaId }?.distinctUntilChanged() ?: flowOf(null)
    }.collectAsState(initial = null)

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
    ) {
        AnimatedVisibility(
            visible = queuedMessages.isNotEmpty(),
            enter = expandVertically() + fadeIn(tween(180)),
            exit = shrinkVertically() + fadeOut(tween(150)),
        ) {
            ChatQueueStatusBanner(
                queuedMessages = queuedMessages,
                isDark = isDark,
                onRetryAll = onRetryAllQueued ?: { queuedMessages.forEach { onRetryMessage(it.id) } },
            )
        }

        if (pinnedMessage != null && !pinnedMessage.isDeleted) {
            PinnedMessageBanner(
                pinnedMessage = pinnedMessage,
                palette = palette,
                onClick = {
                    val targetIdx = timelineItems.indexOfFirst { pinnedMessage.id in it.messageIds }
                    if (targetIdx >= 0) {
                        coroutineScope.launch {
                            listState.animateScrollToItem(targetIdx, scrollOffset = -400)
                            onHighlightMessage(pinnedMessage.id)
                        }
                    }
                },
                onUnpin = { onTogglePin(pinnedMessage.id) },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        BoxWithConstraints(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
        ) {
            val maxBubbleWidth = (maxWidth * 0.80f).coerceAtLeast(160.dp).coerceAtMost(310.dp)
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 10.dp),
            ) {
                if (showTypingBubble) {
                    item(
                        key = "peer_typing_bubble",
                        contentType = "typing_bubble",
                    ) {
                        ChatTypingIndicatorBubble(
                            palette = palette,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                        )
                    }
                }
                itemsIndexed(
                    items = timelineItems,
                    key = { _, item -> item.stableKey },
                    contentType = { _, item ->
                        when (item) {
                            is ChatTimelineItem.UnreadDivider -> "unread_divider"
                            is ChatTimelineItem.PhotoAlbum -> "album_${item.items.size.coerceAtMost(4)}"
                            is ChatTimelineItem.Single -> {
                                val msg = item.message
                                when {
                                    msg.isDeleted -> "deleted"
                                    isWorkflowMessage(msg) -> "workflow"
                                    else -> "msg_${msg.messageType}_${msg.direction}"
                                }
                            }
                        }
                    },
                ) { index, item ->
                    val nextLead = timelineItems.getOrNull(index + 1)?.anchorMessage
                    val leadMessage = item.leadMessage
                    val showDateHeader =
                        nextLead == null || !isSameCalendarDay(nextLead.timestamp, leadMessage.timestamp)
                    val isFirstInGroup =
                        showDateHeader ||
                            nextLead.direction != leadMessage.direction ||
                            !nextLead.sender.equals(leadMessage.sender, ignoreCase = true)

                    Column {
                        if (showDateHeader) {
                            ChatDateSeparator(timestamp = leadMessage.timestamp, palette = palette)
                        } else {
                            Spacer(modifier = Modifier.size(if (isFirstInGroup) 8.dp else 2.dp))
                        }

                        ChatTimelineItemRow(
                            item = item,
                            isFirstInGroup = isFirstInGroup,
                            chatTitle = chatTitle,
                            isDark = isDark,
                            palette = palette,
                            maxBubbleWidth = maxBubbleWidth,
                            use24Hour = use24Hour,
                            activeAudioMediaId = activeAudioMediaId,
                            context = context,
                            haptic = haptic,
                            density = density,
                            coroutineScope = coroutineScope,
                            messagesById = messagesById,
                            reactionsByMessageId = reactionsByMessageId,
                            selectedMessageIds = selectedMessageIds,
                            textSelectionMessageId = textSelectionMessageId,
                            highlightedMessageId = highlightedMessageId,
                            searchHighlightQuery = searchHighlightQuery,
                            highlightAllMatches = highlightAllMatches,
                            targetMessageId = targetMessageId,
                            enableContextualActions = enableContextualActions,
                            linkPreviewFetcher = linkPreviewFetcher,
                            onToggleSelectMessage = onToggleSelectMessage,
                            onClearTextSelection = onClearTextSelection,
                            onSwipeReply = onSwipeReply,
                            onScrollToQuotedMessage = onScrollToQuotedMessage,
                            onToggleReaction = onToggleReaction,
                            onShowReactionDetails = onShowReactionDetails,
                            onOpenPhotoViewer = onOpenPhotoViewer,
                            onOpenPdfViewer = onOpenPdfViewer,
                            onToggleAudioPlay = onToggleAudioPlay,
                            onSeekAudio = onSeekAudio,
                            onCycleAudioSpeed = onCycleAudioSpeed,
                            onEntityClick = onEntityClick,
                            onOpenPreviewUrl = onOpenPreviewUrl,
                            onRetryMessage = onRetryMessage,
                            onPauseTransfer = onPauseTransfer,
                            onCancelQueuedMessage = onCancelQueuedMessage,
                            onCallBack = onCallBack,
                            liveLocationSessions = liveLocationSessions,
                            mapLibreStyleConfig = mapLibreStyleConfig,
                            onOpenLiveMap = onOpenLiveMap,
                            onStopLiveSharing = onStopLiveSharing,
                        )
                    }
                }
                if (isFetchingOlder && hasMoreHistory) {
                    item(key = "older_messages_loader") {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = palette.accent,
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                    }
                }
            }

            ChatScrollStickyDateOverlay(
                chatId = chatId,
                listState = listState,
                timelineItems = timelineItems,
                hasQuickReactionBar = hasQuickReactionBar,
                palette = palette,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp),
            )

            ChatScrollToBottomButton(
                visible = showScrollToBottom,
                unreadCount = unreadCountBelow,
                palette = palette,
                onClick = onScrollToBottom,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun ChatScrollStickyDateOverlay(
    chatId: String,
    listState: LazyListState,
    timelineItems: List<ChatTimelineItem>,
    hasQuickReactionBar: Boolean,
    palette: ChatWindowPalette,
    modifier: Modifier = Modifier,
) {
    var stickyDateVisible by remember(chatId) { mutableStateOf(false) }
    val currentTimelineItems by rememberUpdatedState(timelineItems)
    val stickyDateTimestamp by remember(listState) {
        derivedStateOf {
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            val topIdx = visibleItems.lastOrNull()?.index ?: listState.firstVisibleItemIndex
            currentTimelineItems.getOrNull(topIdx)?.leadMessage?.timestamp
        }
    }

    LaunchedEffect(listState, chatId) {
        var armed = false
        var lastIdx = listState.firstVisibleItemIndex
        var lastOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow {
            Triple(
                listState.isScrollInProgress,
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
            )
        }.collectLatest { (scrolling, idx, offset) ->
            if (!armed) {
                delay(STICKY_DATE_ARM_DELAY_MS.milliseconds)
                lastIdx = listState.firstVisibleItemIndex
                lastOffset = listState.firstVisibleItemScrollOffset
                armed = true
                return@collectLatest
            }
            val positionChanged = idx != lastIdx || offset != lastOffset
            lastIdx = idx
            lastOffset = offset
            if (scrolling || positionChanged) {
                stickyDateVisible = true
                if (!scrolling) {
                    delay(STICKY_DATE_AUTO_DISMISS_MS.milliseconds)
                    stickyDateVisible = false
                }
            } else if (stickyDateVisible) {
                delay(STICKY_DATE_AUTO_DISMISS_MS.milliseconds)
                stickyDateVisible = false
            }
        }
    }

    val isToday =
        remember(stickyDateTimestamp) {
            stickyDateTimestamp?.let { isSameCalendarDay(it, System.currentTimeMillis()) } == true
        }

    ChatStickyDateHeader(
        visible = stickyDateVisible && !hasQuickReactionBar && stickyDateTimestamp != null && !isToday,
        timestamp = stickyDateTimestamp ?: 0L,
        palette = palette,
        modifier = modifier,
    )
}

@Composable
private fun PinnedMessageBanner(
    pinnedMessage: ChatMessageEntity,
    palette: ChatWindowPalette,
    onClick: () -> Unit,
    onUnpin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        color = palette.composerFieldBg.copy(alpha = 0.96f),
        border = BorderStroke(0.5.dp, palette.incomingBorder.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.PushPin,
                contentDescription = "Pinned message",
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Pinned Message • ${pinnedMessage.sender}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pinnedMessage.body.ifBlank { "Media attachment" },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.incomingMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onUnpin,
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Unpin message",
                    tint = palette.incomingMeta,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StarredMessagesSheet(
    starredMessages: List<ChatMessageEntity>,
    palette: ChatWindowPalette,
    onOpenMessage: (ChatMessageEntity) -> Unit,
    onUnstar: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        tint = Color(0xFFEAB308),
                    )
                    Text(
                        text = "Starred Messages (${starredMessages.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
                }
            }

            if (starredMessages.isEmpty()) {
                Text(
                    text = "No starred messages in this chat yet. Long-press a message and tap the star ⭐ icon to bookmark it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                ) {
                    items(starredMessages, key = { it.id }) { msg ->
                        Surface(
                            onClick = {
                                onDismiss()
                                onOpenMessage(msg)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = msg.sender,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.accent,
                                    )
                                    Text(
                                        text = msg.body.ifBlank { "Media attachment" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { onUnstar(msg.id) }) {
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = "Unstar",
                                        tint = Color(0xFFEAB308),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatScrollToBottomButton(
    visible: Boolean,
    unreadCount: Int,
    palette: ChatWindowPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter =
            fadeIn(tween(150)) +
                scaleIn(initialScale = 0.78f, animationSpec = spring(dampingRatio = 0.72f)) +
                slideInVertically(tween(150)) { it / 2 },
        exit =
            fadeOut(tween(120)) +
                scaleOut(targetScale = 0.8f, animationSpec = tween(120)) +
                slideOutVertically(tween(120)) { it / 2 },
        modifier = modifier,
    ) {
        Box {
            Surface(
                onClick = onClick,
                shape = CircleShape,
                color = palette.composerFieldBg,
                border = BorderStroke(0.6.dp, palette.incomingBorder),
                tonalElevation = 3.dp,
                shadowElevation = 4.dp,
                modifier = Modifier.size(42.dp).semantics {
                    contentDescription = "Scroll to latest message"
                },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.KeyboardDoubleArrowDown,
                        contentDescription = null,
                        tint = palette.incomingMeta,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (unreadCount > 0) {
                val badgeText = if (unreadCount > 99) "99+" else "$unreadCount"
                Surface(
                    shape = CircleShape,
                    color = palette.accent,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-4).dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChatTimelineItemRow(
    item: ChatTimelineItem,
    isFirstInGroup: Boolean,
    chatTitle: String,
    isDark: Boolean,
    palette: ChatWindowPalette,
    maxBubbleWidth: Dp,
    use24Hour: Boolean,
    activeAudioMediaId: String?,
    context: Context,
    haptic: HapticFeedback,
    density: Density,
    coroutineScope: CoroutineScope,
    messagesById: Map<String, ChatMessageEntity>,
    reactionsByMessageId: Map<String, List<ChatReactionEntity>>,
    selectedMessageIds: Set<String>,
    textSelectionMessageId: String?,
    highlightedMessageId: String?,
    searchHighlightQuery: String,
    highlightAllMatches: Boolean,
    targetMessageId: String?,
    enableContextualActions: Boolean,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)?,
    onToggleSelectMessage: (String) -> Unit,
    onClearTextSelection: () -> Unit,
    onSwipeReply: ((ChatMessageEntity) -> Unit)?,
    onScrollToQuotedMessage: (String) -> Unit,
    onToggleReaction: ((ChatMessageEntity, String) -> Unit)?,
    onShowReactionDetails: (ChatMessageEntity) -> Unit,
    onOpenPhotoViewer: (ChatMessageEntity, ChatRichPayload) -> Unit,
    onOpenPdfViewer: (ChatMessageEntity, ChatRichPayload) -> Unit,
    onToggleAudioPlay: (ChatMessageEntity, ChatRichPayload) -> Unit = { _, _ -> },
    onSeekAudio: (String, Float) -> Unit = { _, _ -> },
    onCycleAudioSpeed: () -> Unit = {},
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onOpenPreviewUrl: (String) -> Unit,
    onRetryMessage: (String) -> Unit,
    onPauseTransfer: ((String) -> Unit)? = null,
    onCancelQueuedMessage: ((String) -> Unit)? = null,
    onCallBack: ((isVideo: Boolean) -> Unit)? = null,
    liveLocationSessions: Map<String, ChatLiveLocationSession> = emptyMap(),
    mapLibreStyleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    onOpenLiveMap: ((ChatRichPayload, ChatLiveLocationSession?) -> Unit)? = null,
    onStopLiveSharing: (() -> Unit)? = null,
) {
    when (item) {
        is ChatTimelineItem.UnreadDivider -> {
            UnreadMessagesDividerBanner(palette = palette)
        }
        is ChatTimelineItem.Single -> {
            val message = item.message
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
                maxBubbleWidth = maxBubbleWidth,
                use24Hour = use24Hour,
                activeAudioMediaId = activeAudioMediaId,
                context = context,
                haptic = haptic,
                density = density,
                coroutineScope = coroutineScope,
                messagesById = messagesById,
                isFirstInGroup = isFirstInGroup,
                isSelected = message.id in selectedMessageIds,
                hasActiveSelection = selectedMessageIds.isNotEmpty(),
                isTextSelectionActive = textSelectionMessageId == message.id,
                isSearchHighlighted = highlightedMessageId == message.id,
                highlightQuery = bubbleHighlightQuery,
                reactionsForMessage = reactionsByMessageId[message.id].orEmpty(),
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
                onRowClick = {
                    when {
                        textSelectionMessageId != null -> onClearTextSelection()
                        selectedMessageIds.isNotEmpty() -> onToggleSelectMessage(message.id)
                    }
                },
                onSwipeReply =
                    if (!message.isDeleted && onSwipeReply != null) {
                        { onSwipeReply(message) }
                    } else {
                        null
                    },
                onScrollToQuotedMessage = onScrollToQuotedMessage,
                onToggleReaction =
                    onToggleReaction?.let { toggleFn ->
                        { emoji -> toggleFn(message, emoji) }
                    },
                onShowReactionDetails = { onShowReactionDetails(message) },
                onOpenPhotoViewer = { payload ->
                    when {
                        textSelectionMessageId != null -> onClearTextSelection()
                        selectedMessageIds.isNotEmpty() -> onToggleSelectMessage(message.id)
                        !ChatTransferState.isMediaTransferComplete(message, payload) ->
                            Toast.makeText(
                                context,
                                describeBlockedMediaMessage(message, payload),
                                Toast.LENGTH_SHORT,
                            ).show()
                        else -> onOpenPhotoViewer(message, payload)
                    }
                },
                onOpenPdfViewer = { payload ->
                    when {
                        textSelectionMessageId != null -> onClearTextSelection()
                        selectedMessageIds.isNotEmpty() -> onToggleSelectMessage(message.id)
                        !ChatTransferState.isMediaTransferComplete(message, payload) ->
                            Toast.makeText(
                                context,
                                describeBlockedMediaMessage(message, payload),
                                Toast.LENGTH_SHORT,
                            ).show()
                        else -> onOpenPdfViewer(message, payload)
                    }
                },
                onToggleAudioPlay = { payload ->
                    when {
                        textSelectionMessageId != null -> onClearTextSelection()
                        selectedMessageIds.isNotEmpty() -> onToggleSelectMessage(message.id)
                        !ChatTransferState.isMediaTransferComplete(message, payload) ->
                            Toast.makeText(
                                context,
                                describeBlockedMediaMessage(message, payload),
                                Toast.LENGTH_SHORT,
                            ).show()
                        else -> onToggleAudioPlay(message, payload)
                    }
                },
                onSeekAudio = { fraction ->
                    val mediaId =
                        activeAudioMediaId?.takeIf { it.isNotBlank() }
                            ?: ChatRichContentCodec.parsePayload(message.payloadJson)?.mediaId.orEmpty()
                    if (mediaId.isNotBlank()) {
                        onSeekAudio(mediaId, fraction)
                    }
                },
                onCycleAudioSpeed = onCycleAudioSpeed,
                onEntityClick = { entity ->
                    when {
                        textSelectionMessageId != null -> onClearTextSelection()
                        selectedMessageIds.isNotEmpty() -> onToggleSelectMessage(message.id)
                        else -> onEntityClick(entity)
                    }
                },
                onOpenPreviewUrl = onOpenPreviewUrl,
                onPauseTransfer = onPauseTransfer?.let { pauseFn -> { pauseFn(message.id) } },
                onCancelTransfer = onCancelQueuedMessage?.let { cancelFn -> { cancelFn(message.id) } },
                onCallBack = onCallBack,
                liveLocationSessions = liveLocationSessions,
                mapLibreStyleConfig = mapLibreStyleConfig,
                onOpenLiveMap = onOpenLiveMap,
                onStopLiveSharing = onStopLiveSharing,
                onRetry = { onRetryMessage(message.id) },
            )
        }
        is ChatTimelineItem.PhotoAlbum -> {
            val anchor = item.anchorMessage
            val albumReactions =
                item.items.flatMap { (m, _) -> reactionsByMessageId[m.id].orEmpty() }
            val anySelected = item.messageIds.any { it in selectedMessageIds }
            val isHighlighted = highlightedMessageId in item.messageIds
            val toggleAlbumSelection = {
                val targetIds =
                    if (anySelected) {
                        item.messageIds.filter { it in selectedMessageIds }
                    } else {
                        item.messageIds
                    }
                targetIds.forEach(onToggleSelectMessage)
            }
            WhatsAppPhotoAlbumBubble(
                album = item,
                chatTitle = chatTitle,
                isDark = isDark,
                palette = palette,
                maxBubbleWidth = maxBubbleWidth,
                use24Hour = use24Hour,
                haptic = haptic,
                density = density,
                coroutineScope = coroutineScope,
                messagesById = messagesById,
                isFirstInGroup = isFirstInGroup,
                isSelected = anySelected,
                hasActiveSelection = selectedMessageIds.isNotEmpty(),
                isSearchHighlighted = isHighlighted,
                reactionsForAlbum = albumReactions,
                onTileClick = { tileIdx ->
                    val (tileMsg, tilePayload) = item.items[tileIdx]
                    when {
                        textSelectionMessageId != null -> onClearTextSelection()
                        selectedMessageIds.isNotEmpty() -> onToggleSelectMessage(tileMsg.id)
                        !ChatTransferState.isMediaTransferComplete(tileMsg, tilePayload) ->
                            Toast.makeText(
                                context,
                                describeBlockedMediaMessage(tileMsg, tilePayload),
                                Toast.LENGTH_SHORT,
                            ).show()
                        else -> onOpenPhotoViewer(tileMsg, tilePayload)
                    }
                },
                onTileLongClick = { tileIdx ->
                    onToggleSelectMessage(item.items[tileIdx].first.id)
                },
                onRowClick = {
                    when {
                        textSelectionMessageId != null -> onClearTextSelection()
                        selectedMessageIds.isNotEmpty() -> toggleAlbumSelection()
                    }
                },
                onRowLongClick = toggleAlbumSelection,
                onSwipeReply = onSwipeReply?.let { replyFn -> { replyFn(anchor) } },
                onScrollToQuotedMessage = onScrollToQuotedMessage,
                onToggleReaction =
                    onToggleReaction?.let { toggleFn ->
                        { emoji -> toggleFn(anchor, emoji) }
                    },
                onShowReactionDetails = { onShowReactionDetails(anchor) },
                onRetryMessage = onRetryMessage,
            )
        }
    }
}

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
internal fun WhatsAppWallpaperPattern(dotColor: Color) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val spacing = 32.dp.toPx()
                    val radius = 1.4.dp.toPx()
                    val dotPath = Path()
                    var y = spacing / 2f
                    var row = 0
                    while (y < size.height) {
                        var x = if (row % 2 == 0) spacing / 2f else spacing
                        while (x < size.width) {
                            dotPath.addOval(
                                Rect(
                                    left = x - radius,
                                    top = y - radius,
                                    right = x + radius,
                                    bottom = y + radius,
                                ),
                            )
                            x += spacing
                        }
                        y += spacing
                        row++
                    }
                    onDrawBehind {
                        drawPath(path = dotPath, color = dotColor)
                    }
                },
    )
}

@Composable
private fun UnreadMessagesDividerBanner(
    palette: ChatWindowPalette,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 26.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = palette.accent.copy(alpha = 0.35f),
            thickness = 1.dp,
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.composerFieldBg,
            border = BorderStroke(0.8.dp, palette.accent.copy(alpha = 0.45f)),
            shadowElevation = 1.dp,
        ) {
            Text(
                text = "UNREAD MESSAGES",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = palette.accent,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = palette.accent.copy(alpha = 0.35f),
            thickness = 1.dp,
        )
    }
}

@Composable
private fun ChatDateSeparator(
    timestamp: Long,
    palette: ChatWindowPalette,
) {
    val label = remember(timestamp) { formatDetailDateSeparator(timestamp) }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        ChatDatePill(label = label, palette = palette)
    }
}

@Composable
private fun ChatStickyDateHeader(
    visible: Boolean,
    timestamp: Long,
    palette: ChatWindowPalette,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { -it / 2 },
        exit = fadeOut(tween(240)) + slideOutVertically(tween(240)) { -it / 2 },
        modifier = modifier,
    ) {
        val label = remember(timestamp) { formatDetailDateSeparator(timestamp) }
        AnimatedContent(
            targetState = label,
            transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(100)) },
            label = "StickyDateLabel",
        ) { currentLabel ->
            if (currentLabel.isNotBlank()) {
                ChatDatePill(
                    label = currentLabel,
                    palette = palette,
                    isFloating = true,
                    modifier = Modifier.testTag("chat_sticky_date_header"),
                )
            }
        }
    }
}

@Composable
private fun ChatDatePill(
    label: String,
    palette: ChatWindowPalette,
    modifier: Modifier = Modifier,
    isFloating: Boolean = false,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = palette.dateSeparatorBg.copy(alpha = if (isFloating) 0.96f else 0.92f),
        border = BorderStroke(0.5.dp, palette.incomingBorder),
        tonalElevation = if (isFloating) 2.dp else 0.dp,
        shadowElevation = if (isFloating) 3.dp else 0.5.dp,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.incomingMeta,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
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

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList", "CyclomaticComplexMethod", "LongMethod")
@Composable
internal fun PeerProfileSheet(
    connectedDevice: ConnectedChatDevice,
    onDismiss: () -> Unit,
    onUpdatePeerProfile: (P2pPeerConfig) -> Unit,
    peerLocationPolicy: PeerLocationSharePolicy? = null,
    incomingLiveSession: ChatLiveLocationSession? = null,
    onToggleAlwaysLocation: ((enabled: Boolean, isApproximate: Boolean) -> Unit)? = null,
    onViewIncomingLocationOnMap: (() -> Unit)? = null,
    onOpenPairingSettings: (() -> Unit)? = null,
    onOpenDeliveryPolicy: (() -> Unit)? = null,
    onStartVoiceCall: (() -> Unit)? = null,
    onStartVideoCall: (() -> Unit)? = null,
    onOpenStarredSheet: (() -> Unit)? = null,
    onOpenChatSettings: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val sheetScope = rememberCoroutineScope()
    val peer = connectedDevice.peer
    val avatarBitmap by produceState<ImageBitmap?>(initialValue = null, peer.avatarUri) {
        value =
            if (peer.avatarUri.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    PeerProfileImageStore.loadBitmap(context, peer.avatarUri, maxDimPx = 256)?.asImageBitmap()
                }
            } else {
                null
            }
    }
    val coverBitmap by produceState<ImageBitmap?>(initialValue = null, peer.coverUri) {
        value =
            if (peer.coverUri.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    PeerProfileImageStore.loadBitmap(context, peer.coverUri, maxDimPx = 720)?.asImageBitmap()
                }
            } else {
                null
            }
    }

    val avatarPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                sheetScope.launch {
                    val path =
                        withContext(Dispatchers.IO) {
                            PeerProfileImageStore.savePeerImage(context, peer.peerId, uri, isCover = false)
                        }
                    onUpdatePeerProfile(peer.copy(avatarUri = path))
                }
            }
        }

    val coverPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                sheetScope.launch {
                    val path =
                        withContext(Dispatchers.IO) {
                            PeerProfileImageStore.savePeerImage(context, peer.peerId, uri, isCover = true)
                        }
                    onUpdatePeerProfile(peer.copy(coverUri = path))
                }
            }
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Scaffold(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag("full_screen_peer_profile"),
            topBar = {
                TopAppBar(
                    modifier = Modifier.statusBarsPadding(),
                    title = {
                        Text(
                            text = connectedDevice.displayName.ifBlank { "Profile" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    },
                )
            },
        ) { innerPadding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 32.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                ) {
                    val currentCover = coverBitmap
                    if (currentCover != null) {
                        Image(
                            bitmap = currentCover,
                            contentDescription = "Cover Image",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)),
                                    ),
                                ),
                    )
                    IconButton(
                        onClick = {
                            coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = "Change Cover",
                            tint = Color.White,
                        )
                    }
                }

                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .offset(y = (-44).dp)
                                .size(96.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(96.dp)
                                    .clip(CircleShape)
                                    .border(3.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .clickable {
                                        avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                            contentAlignment = Alignment.Center,
                        ) {
                            val currentAvatar = avatarBitmap
                            if (currentAvatar != null) {
                                Image(
                                    bitmap = currentAvatar,
                                    contentDescription = connectedDevice.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Text(
                                    text = computeDetailInitials(connectedDevice.displayName),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit Profile Picture",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    Text(
                        text = connectedDevice.displayName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color =
                                if (connectedDevice.isOnline) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                        ) {
                            Text(
                                text = if (connectedDevice.isOnline) "Online" else "Paired",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color =
                                    if (connectedDevice.isOnline) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        if (connectedDevice.endpointLabel.isNotBlank()) {
                            Text(
                                text = connectedDevice.endpointLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (peer.deviceName.isNotBlank() && peer.deviceName != connectedDevice.displayName) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = peer.deviceName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    if (onStartVoiceCall != null || onStartVideoCall != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (onStartVoiceCall != null) {
                                OutlinedButton(
                                    onClick = {
                                        onDismiss()
                                        onStartVoiceCall()
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Voice Call")
                                }
                            }
                            if (onStartVideoCall != null) {
                                OutlinedButton(
                                    onClick = {
                                        onDismiss()
                                        onStartVideoCall()
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Video Call")
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Profile Photo")
                        }

                        OutlinedButton(
                            onClick = {
                                coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Default.Panorama, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Cover Photo")
                        }
                    }

                    if (peer.avatarUri.isNotBlank() || peer.coverUri.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = {
                                val avatarToDelete = peer.avatarUri
                                val coverToDelete = peer.coverUri
                                onUpdatePeerProfile(peer.copy(avatarUri = "", coverUri = ""))
                                sheetScope.launch(Dispatchers.IO) {
                                    if (avatarToDelete.isNotBlank()) PeerProfileImageStore.deletePeerImage(avatarToDelete)
                                    if (coverToDelete.isNotBlank()) PeerProfileImageStore.deletePeerImage(coverToDelete)
                                }
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Remove Custom Photos")
                        }
                    }

                    val hasChatSettingsRows =
                        onOpenPairingSettings != null ||
                            onOpenDeliveryPolicy != null ||
                            onOpenStarredSheet != null ||
                            onOpenChatSettings != null
                    if (hasChatSettingsRows) {
                        Spacer(modifier = Modifier.height(14.dp))
                        androidx.compose.material3.OutlinedCard(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .testTag("peer_profile_device_settings_card"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (onOpenPairingSettings != null) {
                                    PeerProfileSettingRow(
                                        icon = Icons.Default.Key,
                                        title = "Device Credential & Pairing",
                                        subtitle = "Edit peer endpoints, keys, and trust",
                                        onClick = {
                                            onDismiss()
                                            onOpenPairingSettings()
                                        },
                                    )
                                }
                                if (onOpenDeliveryPolicy != null) {
                                    if (onOpenPairingSettings != null) HorizontalDivider()
                                    PeerProfileSettingRow(
                                        icon = Icons.Default.Tune,
                                        title = "Delivery & Queue Rules",
                                        subtitle = "VPN requirement, preconditions, and retries",
                                        onClick = {
                                            onDismiss()
                                            onOpenDeliveryPolicy()
                                        },
                                    )
                                }
                                if (onOpenStarredSheet != null) {
                                    if (onOpenPairingSettings != null || onOpenDeliveryPolicy != null) HorizontalDivider()
                                    PeerProfileSettingRow(
                                        icon = Icons.Default.Star,
                                        title = "Starred Messages",
                                        subtitle = "View starred messages in this chat",
                                        onClick = {
                                            onDismiss()
                                            onOpenStarredSheet()
                                        },
                                    )
                                }
                                if (onOpenChatSettings != null) {
                                    if (onOpenPairingSettings != null || onOpenDeliveryPolicy != null || onOpenStarredSheet != null) {
                                        HorizontalDivider()
                                    }
                                    PeerProfileSettingRow(
                                        icon = Icons.Default.Settings,
                                        title = "Chat & P2P Settings",
                                        subtitle = "Relay, MapLibre, and global location options",
                                        onClick = {
                                            onDismiss()
                                            onOpenChatSettings()
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (peer.peerId.isNotBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        androidx.compose.material3.OutlinedCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "Device Peer ID",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = peer.peerId,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                if (onToggleAlwaysLocation != null) {
                    val isAlwaysEnabled = peerLocationPolicy?.mode == LiveLocationMode.ALWAYS
                    val isApprox = peerLocationPolicy?.isApproximate ?: false
                    var pendingEnableApprox by remember { mutableStateOf(isApprox) }
                    val permissionController =
                        rememberLiveLocationPermissionController(
                            onTimedGranted = {},
                            onAlwaysGranted = {
                                onToggleAlwaysLocation(true, pendingEnableApprox)
                            },
                        )
                    val hasPermissionIssue =
                        isAlwaysEnabled &&
                            (
                                peerLocationPolicy?.status == LiveLocationPolicyStatus.PAUSED_PERMISSION_REVOKED ||
                                    peerLocationPolicy?.status == LiveLocationPolicyStatus.BACKGROUND_PERMISSION_MISSING ||
                                    !LocationPermissionHelper.hasBackgroundLocationPermission(context)
                            )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    androidx.compose.material3.OutlinedCard(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("peer_profile_always_location_section"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint =
                                        when {
                                            hasPermissionIssue -> MaterialTheme.colorScheme.error
                                            isAlwaysEnabled -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                )
                                Text(
                                    text = "Always-On Location",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color =
                                        when {
                                            hasPermissionIssue -> MaterialTheme.colorScheme.errorContainer
                                            isAlwaysEnabled -> MaterialTheme.colorScheme.primaryContainer
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                        },
                                ) {
                                    Text(
                                        text =
                                            when {
                                                hasPermissionIssue -> "PAUSED"
                                                isAlwaysEnabled -> "ACTIVE"
                                                else -> "OFF"
                                            },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color =
                                            when {
                                                hasPermissionIssue -> MaterialTheme.colorScheme.onErrorContainer
                                                isAlwaysEnabled -> MaterialTheme.colorScheme.onPrimaryContainer
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            Text(
                                text = "Let ${connectedDevice.displayName} view your location anytime — even when this chat is closed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Always share my location",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    val lastSharedText =
                                        peerLocationPolicy?.lastSentAtMs?.takeIf { it > 0L }?.let { ts ->
                                            val mins = ((System.currentTimeMillis() - ts) / 60_000L).coerceAtLeast(0L)
                                            if (mins == 0L) "Last shared just now" else "Last shared ${mins}m ago"
                                        } ?: if (isAlwaysEnabled) "Ready for peer requests" else "Not enabled"
                                    Text(
                                        text = lastSharedText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = isAlwaysEnabled,
                                    onCheckedChange = { enable ->
                                        if (!enable) {
                                            onToggleAlwaysLocation(false, isApprox)
                                        } else if (LocationPermissionHelper.hasBackgroundLocationPermission(context)) {
                                            onToggleAlwaysLocation(true, isApprox)
                                        } else {
                                            pendingEnableApprox = isApprox
                                            permissionController.requestAlwaysPermissions()
                                        }
                                    },
                                    modifier = Modifier.testTag("peer_profile_always_location_switch"),
                                )
                            }

                            AnimatedVisibility(visible = isAlwaysEnabled) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = !isApprox,
                                        onClick = { onToggleAlwaysLocation(true, false) },
                                        label = { Text("Exact") },
                                    )
                                    FilterChip(
                                        selected = isApprox,
                                        onClick = { onToggleAlwaysLocation(true, true) },
                                        label = { Text("Approximate (~1 km)") },
                                    )
                                }
                            }

                            if (hasPermissionIssue) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .testTag("peer_profile_location_permission_warning"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Grant \"Allow all the time\" location access to keep Always-On sharing active.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            onClick = { LocationPermissionHelper.openAppLocationSettings(context) },
                                        ) {
                                            Text("Settings")
                                        }
                                    }
                                }
                            }

                            if (incomingLiveSession != null && incomingLiveSession.isEffectivelyActive()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "${connectedDevice.displayName} is sharing live location with you",
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (onViewIncomingLocationOnMap != null) {
                                            TextButton(onClick = onViewIncomingLocationOnMap) {
                                                Text("View on Map")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeerProfileSettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun ChatTypingIndicatorBubble(
    palette: ChatWindowPalette,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(
            shape = resolveBubbleShape(isOutgoing = false, isFirstInGroup = true),
            color = palette.incomingBubbleBg,
            border = BorderStroke(0.5.dp, palette.incomingBorder),
            tonalElevation = 1.dp,
            shadowElevation = 1.dp,
            modifier = Modifier.testTag("chat_typing_indicator_bubble"),
        ) {
            TypingDotsIndicator(
                dotColor = palette.accent,
                dotSize = 7.dp,
                modifier =
                    Modifier.padding(
                        start = 10.dp + BUBBLE_TAIL_WIDTH,
                        end = 12.dp,
                        top = 11.dp,
                        bottom = 11.dp,
                    ),
            )
        }
    }
}

@Composable
private fun ChatTypingIndicatorBubble(
    palette: ChatWindowPalette,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(
            shape =
                RoundedCornerShape(
                    topStart = 4.dp,
                    topEnd = 16.dp,
                    bottomEnd = 16.dp,
                    bottomStart = 16.dp,
                ),
            color = palette.incomingBubbleBg,
            border = BorderStroke(0.5.dp, palette.incomingBorder),
            tonalElevation = 1.dp,
            shadowElevation = 1.dp,
            modifier = Modifier.testTag("chat_typing_indicator_bubble"),
        ) {
            TypingDotsIndicator(
                dotColor = palette.accent,
                dotSize = 7.dp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
    }
}
