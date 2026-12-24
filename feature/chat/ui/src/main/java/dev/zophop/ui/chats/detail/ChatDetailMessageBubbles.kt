package dev.zophop.ui.chats.detail

import android.content.Context
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.rememberUse24HourTime
import dev.zophop.data.ChatChecklistBlock
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.domain.engine.executors.ChatContextualAction
import dev.zophop.domain.engine.executors.ChatContextualActionEngine
import dev.zophop.feature.chat.domain.ChatLiveLocationSession
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.ui.chats.ChatBubbleReplyQuote
import dev.zophop.ui.chats.ChatContextualActionsRow
import dev.zophop.ui.chats.ChatDeliveryStatusIcon
import dev.zophop.ui.chats.ChatDetectedEntity
import dev.zophop.ui.chats.ChatEntityType
import dev.zophop.ui.chats.ChatLinkPreview
import dev.zophop.ui.chats.ChatLinkPreviewCard
import dev.zophop.ui.chats.ChatLinkPreviewRepository
import dev.zophop.ui.chats.ChatPhotoAlbumBubbleContent
import dev.zophop.ui.chats.ChatReactionChipsRow
import dev.zophop.ui.chats.ChatRichBubbleContent
import dev.zophop.ui.chats.ChatWindowPalette
import dev.zophop.ui.chats.EmojiOnlyStyle
import dev.zophop.ui.chats.LocalChatChecklistToggleHandler
import dev.zophop.ui.chats.LocalChatMentionConfig
import dev.zophop.ui.chats.WorkflowSourceVisual
import dev.zophop.ui.chats.analyzeEmojiOnlyMessage
import dev.zophop.ui.chats.buildChatMessageAnnotatedText
import dev.zophop.ui.chats.detectChatEntities
import dev.zophop.ui.chats.executeChatContextualAction
import dev.zophop.ui.chats.getCachedChatEntities
import dev.zophop.ui.chats.isPublicPreviewableUrl
import dev.zophop.ui.chats.isSingleHeartEmoji
import dev.zophop.ui.chats.isWorkflowMessage
import dev.zophop.ui.chats.resolveWorkflowSourceVisual
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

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
                    messageId = message.id,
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

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
internal fun WhatsAppPhotoAlbumBubble(
    album: ChatTimelineItem.PhotoAlbum,
    chatTitle: String,
    isDark: Boolean,
    palette: ChatWindowPalette,
    maxBubbleWidth: Dp,
    use24Hour: Boolean,
    haptic: HapticFeedback,
    density: Density,
    coroutineScope: CoroutineScope,
    messagesById: Map<String, ChatMessageEntity>,
    isFirstInGroup: Boolean,
    isSelected: Boolean,
    hasActiveSelection: Boolean,
    isSearchHighlighted: Boolean,
    reactionsForAlbum: List<ChatReactionEntity>,
    onTileClick: (Int) -> Unit,
    onTileLongClick: (Int) -> Unit,
    onRowClick: () -> Unit = {},
    onRowLongClick: () -> Unit = {},
    onSwipeReply: (() -> Unit)?,
    onScrollToQuotedMessage: (String) -> Unit,
    onToggleReaction: ((String) -> Unit)?,
    onShowReactionDetails: () -> Unit,
    onRetryMessage: (String) -> Unit,
) {
    val lead = album.leadMessage
    val anchor = album.anchorMessage
    val dragOffsetX = remember(album.stableKey) { Animatable(0f) }
    val swipeThresholdPx = with(density) { 56.dp.toPx() }
    val swipeMaxPx = with(density) { 80.dp.toPx() }
    var triggeredSwipeHaptic by remember(album.stableKey) { mutableStateOf(false) }

    val isOutgoing = anchor.direction == ChatDirection.OUTGOING
    val failedMsgs = album.items.map { it.first }.filter { it.direction == ChatDirection.OUTGOING && it.deliveryStatus == ChatDeliveryStatus.FAILED }
    val queuedMsgs = album.items.map { it.first }.filter { it.direction == ChatDirection.OUTGOING && it.deliveryStatus == ChatDeliveryStatus.QUEUED }
    val showIncomingSender =
        !isOutgoing &&
            isFirstInGroup &&
            lead.sender.isNotBlank() &&
            !lead.sender.equals(chatTitle, ignoreCase = true)

    val bubbleShape = resolveBubbleShape(isOutgoing = isOutgoing, isFirstInGroup = isFirstInGroup)
    val bubbleColor = if (isOutgoing) palette.outgoingBubbleBg else palette.incomingBubbleBg
    val bubbleBorder =
        if (isOutgoing) {
            BorderStroke(0.5.dp, palette.outgoingBorder)
        } else {
            BorderStroke(0.5.dp, palette.incomingBorder)
        }
    val textColor = if (isOutgoing) palette.outgoingText else palette.incomingText
    val metaColor = if (isOutgoing) palette.outgoingMeta else palette.incomingMeta
    val selectionBg =
        when {
            isSelected -> palette.accent.copy(alpha = 0.18f)
            isSearchHighlighted -> palette.accent.copy(alpha = 0.22f)
            else -> Color.Transparent
        }
    val timeLabel = remember(anchor.timestamp, use24Hour) { formatMessageTime(anchor.timestamp, use24Hour) }
    val latestOnSwipeReply by rememberUpdatedState(onSwipeReply)
    val swipeEnabled = onSwipeReply != null && !hasActiveSelection

    val swipeModifier =
        if (swipeEnabled) {
            Modifier.pointerInput(album.stableKey, swipeEnabled) {
                detectHorizontalDragGestures(
                    onDragStart = { triggeredSwipeHaptic = false },
                    onHorizontalDrag = { _, dragAmount ->
                        val next = (dragOffsetX.value + dragAmount).coerceIn(0f, swipeMaxPx)
                        coroutineScope.launch { dragOffsetX.snapTo(next) }
                        if (!triggeredSwipeHaptic && next >= swipeThresholdPx) {
                            triggeredSwipeHaptic = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    onDragEnd = {
                        val shouldReply = dragOffsetX.value >= swipeThresholdPx
                        coroutineScope.launch { dragOffsetX.animateTo(0f, animationSpec = spring()) }
                        if (shouldReply) latestOnSwipeReply?.invoke()
                    },
                    onDragCancel = {
                        coroutineScope.launch { dragOffsetX.animateTo(0f, animationSpec = spring()) }
                    },
                )
            }
        } else {
            Modifier
        }

    val animatedSelectionBgState =
        animateColorAsState(
            targetValue = selectionBg,
            animationSpec = tween(220),
            label = "AlbumSelectionBg",
        )
    val showSwipeIndicator by remember(dragOffsetX) {
        derivedStateOf { dragOffsetX.value > 8f }
    }
    val rowInteractionSource = remember { MutableInteractionSource() }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    val bgColor = animatedSelectionBgState.value
                    if (bgColor.alpha > 0f) {
                        drawRect(bgColor)
                    }
                }
                .combinedClickable(
                    interactionSource = rowInteractionSource,
                    indication = null,
                    onClick = onRowClick,
                    onLongClick = onRowLongClick,
                )
                .padding(horizontal = 14.dp)
                .then(swipeModifier),
        horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = if (isOutgoing) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            if (showSwipeIndicator) {
                SwipeReplyBubbleIndicator(
                    dragOffsetState = dragOffsetX.asState(),
                    thresholdPx = swipeThresholdPx,
                    accentColor = palette.accent,
                    modifier =
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 6.dp),
                )
            }
            val minBubbleWidth = 220.dp.coerceAtMost(maxBubbleWidth)
            val tailGroupPaddingModifier =
                if (isFirstInGroup) {
                    Modifier
                } else {
                    Modifier.padding(
                        start = if (!isOutgoing) BUBBLE_TAIL_WIDTH else 0.dp,
                        end = if (isOutgoing) BUBBLE_TAIL_WIDTH else 0.dp,
                    )
                }
            Box {
                Surface(
                    modifier =
                        Modifier
                            .offset { IntOffset(dragOffsetX.value.roundToInt(), 0) }
                            .then(tailGroupPaddingModifier)
                            .widthIn(min = minBubbleWidth, max = maxBubbleWidth)
                            .clip(bubbleShape),
                    shape = bubbleShape,
                    color = bubbleColor,
                    border = bubbleBorder,
                    shadowElevation = 1.dp,
                ) {
                    Column(
                        modifier =
                            Modifier.padding(
                                start = if (!isOutgoing && isFirstInGroup) 8.dp + BUBBLE_TAIL_WIDTH else 8.dp,
                                end = if (isOutgoing && isFirstInGroup) 8.dp + BUBBLE_TAIL_WIDTH else 8.dp,
                                top = 6.dp,
                                bottom = 6.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (showIncomingSender) {
                            Text(
                                text = lead.sender,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (lead.replyToMessageId.isNotBlank()) {
                            val quotedMsg = messagesById[lead.replyToMessageId]
                            val quotedDeleted = quotedMsg?.isDeleted == true
                            ChatBubbleReplyQuote(
                                sender =
                                    lead.replyToSender.ifBlank {
                                        if (isOutgoing) "You" else chatTitle
                                    },
                                preview =
                                    if (quotedDeleted) {
                                        ChatRichContentFormatter.formatDeletedPreview(
                                            quotedMsg.direction == ChatDirection.OUTGOING,
                                        )
                                    } else {
                                        lead.replyToPreview
                                    },
                                accentColor = palette.accent,
                                bubbleColor = bubbleColor,
                                textColor = textColor,
                                metaColor = metaColor,
                                isDark = isDark,
                                isDeletedQuote = quotedDeleted,
                                onClick = {
                                    if (hasActiveSelection) {
                                        onRowClick()
                                    } else {
                                        onScrollToQuotedMessage(lead.replyToMessageId)
                                    }
                                },
                            )
                        }
                        ChatPhotoAlbumBubbleContent(
                            items = album.items,
                            textColor = textColor,
                            metaColor = metaColor,
                            onTileClick = onTileClick,
                            onTileLongClick = onTileLongClick,
                        )
                        MessageBubbleFooter(
                            message = anchor,
                            isWorkflow = false,
                            timeLabel = timeLabel,
                            metaColor = metaColor,
                            isOutgoing = isOutgoing,
                            modifier = Modifier.align(Alignment.End),
                        )
                    }
                }
                if (reactionsForAlbum.isNotEmpty()) {
                    Box(
                        modifier =
                            Modifier
                                .align(if (isOutgoing) Alignment.BottomEnd else Alignment.BottomStart)
                                .offset(
                                    x = if (isOutgoing) (-8).dp else 8.dp,
                                    y = 14.dp,
                                ),
                    ) {
                        ChatReactionChipsRow(
                            reactions = reactionsForAlbum,
                            isOutgoing = isOutgoing,
                            onToggleReaction = { emoji -> onToggleReaction?.invoke(emoji) },
                            onShowDetails = onShowReactionDetails,
                        )
                    }
                }
            }
        }
        if (reactionsForAlbum.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
        }
        val pausedAlbumMsgs = album.items.filter { !it.first.isDeleted && ChatTransferState.isPaused(it.second) }
        val cancelledAlbumMsgs =
            album.items.filter { pair ->
                val msg = pair.first
                val payload = pair.second
                !msg.isDeleted &&
                    (ChatTransferState.isCancelled(payload) ||
                        (msg.direction == ChatDirection.OUTGOING &&
                            msg.deliveryStatus == ChatDeliveryStatus.FAILED &&
                            msg.errorMessage.contains("cancelled", ignoreCase = true)))
            }
        val failedTransferMsgs =
            album.items.filter { pair ->
                !pair.first.isDeleted && ChatTransferState.isFailed(pair.second)
            }
        when {
            pausedAlbumMsgs.isNotEmpty() -> {
                val canResumeAlbum =
                    pausedAlbumMsgs.any { pair ->
                        ChatTransferState.isResumableTransfer(
                            pair.second,
                            pair.first.direction == ChatDirection.OUTGOING,
                        )
                    }
                PausedTransferStatusRow(
                    errorMessage = pausedAlbumMsgs.last().first.errorMessage,
                    isDark = isDark,
                    canResume = canResumeAlbum,
                    onResume = { pausedAlbumMsgs.forEach { pair -> onRetryMessage(pair.first.id) } },
                )
            }
            cancelledAlbumMsgs.isNotEmpty() -> {
                val canRetryAlbum =
                    cancelledAlbumMsgs.any { pair ->
                        pair.first.direction == ChatDirection.OUTGOING ||
                            ChatTransferState.isResumableTransfer(pair.second, false)
                    }
                FailedMessageRetryRow(
                    errorMessage = cancelledAlbumMsgs.last().first.errorMessage.ifBlank { "Transfer cancelled" },
                    headline = if (canRetryAlbum) "Cancelled • Tap to retry" else "Transfer cancelled",
                    onRetry = if (canRetryAlbum) ({ cancelledAlbumMsgs.forEach { pair -> onRetryMessage(pair.first.id) } }) else null,
                )
            }
            failedMsgs.isNotEmpty() -> {
                FailedMessageRetryRow(
                    errorMessage = failedMsgs.last().errorMessage,
                    onRetry = { failedMsgs.forEach { onRetryMessage(it.id) } },
                )
            }
            failedTransferMsgs.isNotEmpty() -> {
                val canRetryAlbum =
                    failedTransferMsgs.any { pair ->
                        ChatTransferState.isResumableTransfer(
                            pair.second,
                            pair.first.direction == ChatDirection.OUTGOING,
                        )
                    }
                FailedMessageRetryRow(
                    errorMessage = failedTransferMsgs.last().first.errorMessage.ifBlank { "Transfer failed" },
                    headline = if (canRetryAlbum) "Failed • Tap to retry" else "Transfer failed",
                    onRetry = if (canRetryAlbum) ({ failedTransferMsgs.forEach { pair -> onRetryMessage(pair.first.id) } }) else null,
                )
            }
            queuedMsgs.isNotEmpty() -> {
                QueuedMessageStatusRow(
                    message = queuedMsgs.last(),
                    isDark = isDark,
                    use24Hour = use24Hour,
                    onRetry = { queuedMsgs.forEach { onRetryMessage(it.id) } },
                )
            }
        }
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
internal fun WhatsAppMessageBubble(
    message: ChatMessageEntity,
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
    isFirstInGroup: Boolean,
    isSelected: Boolean,
    hasActiveSelection: Boolean = false,
    isTextSelectionActive: Boolean = false,
    isSearchHighlighted: Boolean = false,
    highlightQuery: String = "",
    reactionsForMessage: List<ChatReactionEntity> = emptyList(),
    enableContextualActions: Boolean = true,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRowClick: () -> Unit = onClick,
    onSwipeReply: (() -> Unit)? = null,
    onScrollToQuotedMessage: (String) -> Unit = {},
    onToggleReaction: ((String) -> Unit)? = null,
    onShowReactionDetails: () -> Unit = {},
    onOpenPhotoViewer: (ChatRichPayload) -> Unit = {},
    onOpenPdfViewer: (ChatRichPayload) -> Unit = {},
    onToggleAudioPlay: (ChatRichPayload) -> Unit = {},
    onSeekAudio: (Float) -> Unit = {},
    onCycleAudioSpeed: () -> Unit = {},
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onOpenPreviewUrl: (String) -> Unit = {},
    onPauseTransfer: (() -> Unit)? = null,
    onCancelTransfer: (() -> Unit)? = null,
    onCallBack: ((isVideo: Boolean) -> Unit)? = null,
    liveLocationSessions: Map<String, ChatLiveLocationSession> = emptyMap(),
    mapLibreStyleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    peerAvatarUri: String = "",
    peerId: String = "",
    onOpenLiveMap: ((ChatRichPayload, ChatLiveLocationSession?) -> Unit)? = null,
    onStopLiveSharing: (() -> Unit)? = null,
    onRetry: () -> Unit,
) {
    val dragOffsetX = remember(message.id) { Animatable(0f) }
    val swipeThresholdPx = with(density) { 56.dp.toPx() }
    val swipeMaxPx = with(density) { 80.dp.toPx() }
    var triggeredSwipeHaptic by remember(message.id) { mutableStateOf(false) }

    val isDeleted = message.isDeleted
    val isOutgoing = message.direction == ChatDirection.OUTGOING
    val isFailed = !isDeleted && isOutgoing && message.deliveryStatus == ChatDeliveryStatus.FAILED
    val isQueued = !isDeleted && isOutgoing && message.deliveryStatus == ChatDeliveryStatus.QUEUED
    val isWorkflow = remember(message, isDeleted) { !isDeleted && isWorkflowMessage(message) }
    val richPayload =
        remember(message.id, isDeleted, message.messageType, message.payloadJson) {
            if (isDeleted || message.messageType.equals(ChatMessageType.TEXT, ignoreCase = true) || message.payloadJson.isBlank()) {
                null
            } else {
                ChatRichContentCodec.parsePayload(message.payloadJson)
            }
        }
    val isActiveTransfer = !isDeleted && ChatTransferState.isActiveTransfer(richPayload)
    val isTransferPaused = !isDeleted && ChatTransferState.isPaused(richPayload)
    val isTransferCancelled = !isDeleted && ChatTransferState.isCancelled(richPayload)
    val isTransferFailed = !isDeleted && ChatTransferState.isFailed(richPayload)
    val isResumableTransfer =
        !isDeleted && ChatTransferState.isResumableTransfer(richPayload, isOutgoing)
    val canRetryOrResume = isFailed || isQueued || isResumableTransfer
    val effectivePauseTransfer =
        if (isActiveTransfer &&
            onPauseTransfer != null &&
            ChatTransferState.isPausableTransfer(richPayload, isOutgoing)
        ) {
            onPauseTransfer
        } else {
            null
        }
    val isCancellableState = isActiveTransfer || isTransferPaused || isQueued
    val effectiveCancelTransfer =
        if (isCancellableState && onCancelTransfer != null) {
            onCancelTransfer
        } else {
            null
        }
    val isAudioMessage =
        remember(message.messageType, richPayload) {
            !isDeleted &&
                message.messageType.equals(ChatMessageType.AUDIO, ignoreCase = true) &&
                richPayload != null
        }
    val isActiveAudioBubble =
        if (isAudioMessage) {
            activeAudioMediaId != null && richPayload?.mediaId == activeAudioMediaId
        } else {
            false
        }
    val sourceVisual =
        remember(message.sourceType, isWorkflow) {
            if (isWorkflow) resolveWorkflowSourceVisual(message.sourceType) else null
        }
    val cachedEntities =
        remember(message.id, isDeleted, message.body) {
            if (isDeleted || message.body.isBlank()) {
                emptyList()
            } else {
                getCachedChatEntities(message.body)
            }
        }
    val detectedEntities by
        produceState(
            initialValue = cachedEntities ?: emptyList(),
            key1 = message.id,
            key2 = isDeleted,
            key3 = message.body,
        ) {
            if (isDeleted || message.body.isBlank()) {
                value = emptyList()
            } else if (cachedEntities != null) {
                value = cachedEntities
            } else {
                value =
                    withContext(Dispatchers.Default) {
                        detectChatEntities(message.body)
                    }
            }
        }
    val shouldRunContextualActions =
        !isDeleted &&
            enableContextualActions &&
            message.body.isNotBlank() &&
            !message.messageType.equals(ChatMessageType.CONTACT, ignoreCase = true) &&
            !message.messageType.equals(ChatMessageType.LOCATION, ignoreCase = true) &&
            !message.messageType.equals(ChatMessageType.AUDIO, ignoreCase = true)
    val contextualActions =
        rememberChatContextualActions(
            message = message,
            enabled = shouldRunContextualActions,
            context = context,
        )
    val linkPreview =
        rememberChatLinkPreview(
            detectedEntities = detectedEntities,
            linkPreviewFetcher = if (isDeleted) null else linkPreviewFetcher,
            context = context,
        )
    val timeLabel = remember(message.timestamp, use24Hour) { formatMessageTime(message.timestamp, use24Hour) }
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

    val latestOnSwipeReply by rememberUpdatedState(onSwipeReply)
    val swipeEnabled = onSwipeReply != null && !isTextSelectionActive && !hasActiveSelection

    val swipeModifier =
        if (swipeEnabled) {
            Modifier.pointerInput(message.id, swipeEnabled) {
                detectHorizontalDragGestures(
                    onDragStart = { triggeredSwipeHaptic = false },
                    onHorizontalDrag = { _, dragAmount ->
                        val next = (dragOffsetX.value + dragAmount).coerceIn(0f, swipeMaxPx)
                        coroutineScope.launch { dragOffsetX.snapTo(next) }
                        if (!triggeredSwipeHaptic && next >= swipeThresholdPx) {
                            triggeredSwipeHaptic = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    onDragEnd = {
                        val shouldReply = dragOffsetX.value >= swipeThresholdPx
                        coroutineScope.launch {
                            dragOffsetX.animateTo(0f, animationSpec = spring())
                        }
                        if (shouldReply) {
                            latestOnSwipeReply?.invoke()
                        }
                    },
                    onDragCancel = {
                        coroutineScope.launch {
                            dragOffsetX.animateTo(0f, animationSpec = spring())
                        }
                    },
                )
            }
        } else {
            Modifier
        }

    val animatedSelectionBgState =
        animateColorAsState(
            targetValue = selectionBg,
            animationSpec = tween(220),
            label = "BubbleSelectionBg",
        )
    val showSwipeIndicator by remember(dragOffsetX) {
        derivedStateOf { dragOffsetX.value > 8f }
    }
    val rowInteractionSource = remember { MutableInteractionSource() }
    val rowClickModifier =
        if (isTextSelectionActive) {
            Modifier
        } else {
            Modifier.combinedClickable(
                interactionSource = rowInteractionSource,
                indication = null,
                onClick = onRowClick,
                onLongClick = onLongClick,
            )
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    val bgColor = animatedSelectionBgState.value
                    if (bgColor.alpha > 0f) {
                        drawRect(bgColor)
                    }
                }
                .then(rowClickModifier)
                .padding(horizontal = 14.dp)
                .then(swipeModifier),
        horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = if (isOutgoing) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            if (showSwipeIndicator) {
                SwipeReplyBubbleIndicator(
                    dragOffsetState = dragOffsetX.asState(),
                    thresholdPx = swipeThresholdPx,
                    accentColor = palette.accent,
                    modifier =
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 6.dp),
                )
            }

            val hasStructuredContent = isWorkflow || richPayload != null || message.replyToMessageId.isNotBlank()
            val hasRichExtras = linkPreview != null || contextualActions.isNotEmpty()
            val minBubbleWidth =
                if (hasStructuredContent || hasRichExtras) {
                    210.dp.coerceAtMost(maxBubbleWidth)
                } else {
                    64.dp
                }
            val tailGroupPaddingModifier =
                if (isFirstInGroup) {
                    Modifier
                } else {
                    Modifier.padding(
                        start = if (!isOutgoing) BUBBLE_TAIL_WIDTH else 0.dp,
                        end = if (isOutgoing) BUBBLE_TAIL_WIDTH else 0.dp,
                    )
                }
            val surfaceBaseModifier =
                Modifier
                    .offset { IntOffset(dragOffsetX.value.roundToInt(), 0) }
                    .then(tailGroupPaddingModifier)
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

            val hasReplyQuote = !isDeleted && message.replyToMessageId.isNotBlank()
            val isPlainTextMessage =
                !isDeleted &&
                    !hasReplyQuote &&
                    !(isWorkflow && sourceVisual != null) &&
                    (richPayload == null || message.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)) &&
                    contextualActions.isEmpty()

            Box {
                Surface(
                    modifier = bubbleModifier,
                    shape = bubbleShape,
                    color = bubbleColor,
                    border = bubbleBorder,
                    shadowElevation = 1.dp,
                ) {
                    Column(
                        modifier =
                            Modifier.padding(
                                start = if (!isOutgoing && isFirstInGroup) 9.dp + BUBBLE_TAIL_WIDTH else 9.dp,
                                end = if (isOutgoing && isFirstInGroup) 9.dp + BUBBLE_TAIL_WIDTH else 9.dp,
                                top = 5.dp,
                                bottom = 5.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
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

                        if (!isDeleted && message.replyToMessageId.isNotBlank()) {
                            val quotedMsg = messagesById[message.replyToMessageId]
                            val quotedDeleted = quotedMsg?.isDeleted == true
                            ChatBubbleReplyQuote(
                                sender =
                                    message.replyToSender.ifBlank {
                                        if (isOutgoing) "You" else chatTitle
                                    },
                                preview =
                                    if (quotedDeleted) {
                                        ChatRichContentFormatter.formatDeletedPreview(
                                            quotedMsg.direction == ChatDirection.OUTGOING,
                                        )
                                    } else {
                                        dev.zophop.data.ChatMarkdownParser.stripToPlainPreview(message.replyToPreview)
                                    },
                                accentColor = palette.accent,
                                bubbleColor = bubbleColor,
                                textColor = textColor,
                                metaColor = metaColor,
                                isDark = isDark,
                                isDeletedQuote = quotedDeleted,
                                onClick = {
                                    if (hasActiveSelection) {
                                        onClick()
                                    } else {
                                        onScrollToQuotedMessage(message.replyToMessageId)
                                    }
                                },
                            )
                        }

                        val footerContent: @Composable () -> Unit = {
                            MessageBubbleFooter(
                                message = message,
                                isWorkflow = isWorkflow,
                                timeLabel = timeLabel,
                                metaColor = metaColor,
                                isOutgoing = isOutgoing,
                            )
                        }

                        if (isDeleted) {
                            DeletedMessageBubbleContent(
                                isOutgoing = isOutgoing,
                                metaColor = metaColor,
                                inlineFooter = footerContent,
                            )
                        } else {
                            WhatsAppBubbleContent(
                                message = message,
                                richPayload = richPayload,
                                isActiveAudio = isActiveAudioBubble,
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
                                inlineFooter = if (isPlainTextMessage) footerContent else null,
                                onBubbleClick = onClick,
                                onBubbleLongClick = onLongClick,
                                onEntityClick = onEntityClick,
                                onContextualActionClick = { action -> executeChatContextualAction(context, action) },
                                onOpenPreviewUrl = onOpenPreviewUrl,
                                onOpenPhotoViewer = { richPayload?.let(onOpenPhotoViewer) },
                                onOpenPdfViewer = { richPayload?.let(onOpenPdfViewer) },
                                onToggleAudioPlay = onToggleAudioPlay,
                                onSeekAudio = onSeekAudio,
                                onCycleAudioSpeed = onCycleAudioSpeed,
                                onPauseTransfer = effectivePauseTransfer,
                                onCancelTransfer = effectiveCancelTransfer,
                                onCallBack = onCallBack,
                                onRetryTransfer = if (canRetryOrResume) onRetry else null,
                                liveSession = richPayload?.liveSessionId?.takeIf { it.isNotBlank() }?.let { liveLocationSessions[it] },
                                mapLibreStyleConfig = mapLibreStyleConfig,
                                markerTitle = if (isOutgoing) "You" else chatTitle,
                                markerAvatarUri = if (isOutgoing) "" else peerAvatarUri,
                                markerPeerId = if (isOutgoing) "" else peerId,
                                onOpenLiveMap = onOpenLiveMap,
                                onStopLiveSharing = onStopLiveSharing,
                            )
                        }

                        if (!isDeleted && !isPlainTextMessage) {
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

                if (!isDeleted && reactionsForMessage.isNotEmpty()) {
                    Box(
                        modifier =
                            Modifier
                                .align(if (isOutgoing) Alignment.BottomEnd else Alignment.BottomStart)
                                .offset(
                                    x = if (isOutgoing) (-8).dp else 8.dp,
                                    y = 14.dp,
                                ),
                    ) {
                        ChatReactionChipsRow(
                            reactions = reactionsForMessage,
                            isOutgoing = isOutgoing,
                            onToggleReaction = { emoji -> onToggleReaction?.invoke(emoji) },
                            onShowDetails = onShowReactionDetails,
                        )
                    }
                }
            }
        }

        if (!isDeleted && reactionsForMessage.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
        }

        if (isTransferPaused) {
            PausedTransferStatusRow(
                errorMessage = message.errorMessage,
                isDark = isDark,
                canResume = canRetryOrResume,
                onResume = onRetry,
            )
        } else if (isTransferCancelled || (isFailed && message.errorMessage.contains("cancelled", ignoreCase = true))) {
            val cleanReason =
                message.errorMessage
                    .removeSuffix("• Tap to retry")
                    .trim()
                    .ifBlank { "Transfer cancelled" }
            FailedMessageRetryRow(
                errorMessage = cleanReason,
                headline = if (canRetryOrResume) "Cancelled • Tap to retry" else "Transfer cancelled",
                onRetry = if (canRetryOrResume) onRetry else null,
            )
        } else if (isFailed || isTransferFailed) {
            val cleanReason =
                message.errorMessage
                    .ifBlank { if (isTransferFailed) "Transfer failed" else "" }
            FailedMessageRetryRow(
                errorMessage = cleanReason,
                headline = if (canRetryOrResume) "Failed • Tap to retry" else "Transfer failed",
                onRetry = if (canRetryOrResume) onRetry else null,
            )
        } else if (isQueued) {
            QueuedMessageStatusRow(message = message, isDark = isDark, use24Hour = use24Hour, onRetry = onRetry)
        }
    }
}

@Composable
private fun DeletedMessageBubbleContent(
    isOutgoing: Boolean,
    metaColor: Color,
    inlineFooter: (@Composable () -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(vertical = 1.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Block,
            contentDescription = null,
            tint = metaColor,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = ChatRichContentFormatter.formatDeletedLabel(isOutgoing),
            style = MaterialTheme.typography.bodyMedium,
            fontStyle = FontStyle.Italic,
            color = metaColor,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (inlineFooter != null) {
            Spacer(modifier = Modifier.width(2.dp))
            inlineFooter()
        }
    }
}

private const val MAX_PREWARM_MESSAGES = 60

private val contextualActionsCache = object : LruCache<String, List<ChatContextualAction>>(256) {}

private fun buildContextualActionCacheKey(message: ChatMessageEntity): String =
    "${message.direction}|${message.topic}|${message.workflowName}|${message.sender}|${message.body}"

@Suppress("NestedBlockDepth")
internal fun prewarmChatBubbleCaches(
    messages: List<ChatMessageEntity>,
    enableContextualActions: Boolean,
) {
    messages.takeLast(MAX_PREWARM_MESSAGES).forEach { msg ->
        if (msg.isDeleted || msg.body.isBlank()) return@forEach
        if (getCachedChatEntities(msg.body) == null) {
            detectChatEntities(msg.body)
        }
        val allowActions =
            enableContextualActions &&
                !msg.messageType.equals(ChatMessageType.CONTACT, ignoreCase = true) &&
                !msg.messageType.equals(ChatMessageType.LOCATION, ignoreCase = true) &&
                !msg.messageType.equals(ChatMessageType.AUDIO, ignoreCase = true)
        if (allowActions) {
            val cacheKey = buildContextualActionCacheKey(msg)
            val alreadyCached = synchronized(contextualActionsCache) { contextualActionsCache.get(cacheKey) != null }
            if (!alreadyCached) {
                val fast =
                    ChatContextualActionEngine.extractFastActions(
                        body = msg.body,
                        sender = msg.sender,
                        topic = msg.topic,
                        workflowName = msg.workflowName,
                        direction = msg.direction,
                    )
                if (!ChatContextualActionEngine.mayNeedOsClassifier(msg.body, fast)) {
                    synchronized(contextualActionsCache) {
                        contextualActionsCache.put(cacheKey, fast)
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberChatContextualActions(
    message: ChatMessageEntity,
    enabled: Boolean,
    context: Context = LocalContext.current,
): List<ChatContextualAction> {
    val cacheKey =
        remember(message.id, message.body, message.sender, message.topic, message.workflowName, message.direction, enabled) {
            if (!enabled) "" else buildContextualActionCacheKey(message)
        }
    val initialActions =
        remember(cacheKey, enabled) {
            if (!enabled) {
                emptyList()
            } else {
                synchronized(contextualActionsCache) { contextualActionsCache.get(cacheKey) }.orEmpty()
            }
        }
    val actionsState =
        produceState(
            initialValue = initialActions,
            key1 = cacheKey,
            key2 = enabled,
        ) {
            if (!enabled) {
                value = emptyList()
            } else {
                val cached = synchronized(contextualActionsCache) { contextualActionsCache.get(cacheKey) }
                if (cached != null) {
                    value = cached
                } else {
                    val computed =
                        withContext(Dispatchers.Default) {
                            ChatContextualActionEngine.extractContextualActions(
                                context = context,
                                body = message.body,
                                sender = message.sender,
                                topic = message.topic,
                                workflowName = message.workflowName,
                                direction = message.direction,
                            )
                        }
                    synchronized(contextualActionsCache) {
                        contextualActionsCache.put(cacheKey, computed)
                    }
                    value = computed
                }
            }
        }
    return actionsState.value
}

@Composable
private fun rememberChatLinkPreview(
    detectedEntities: List<ChatDetectedEntity>,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)?,
    context: Context = LocalContext.current,
): ChatLinkPreview? {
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

@Suppress("LongParameterList")
@Composable
private fun WhatsAppBubbleContent(
    message: ChatMessageEntity,
    richPayload: ChatRichPayload?,
    isActiveAudio: Boolean,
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
    inlineFooter: (@Composable () -> Unit)? = null,
    onBubbleClick: () -> Unit,
    onBubbleLongClick: () -> Unit,
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onContextualActionClick: (ChatContextualAction) -> Unit,
    onOpenPreviewUrl: (String) -> Unit,
    onOpenPhotoViewer: () -> Unit,
    onOpenPdfViewer: () -> Unit = {},
    onToggleAudioPlay: (ChatRichPayload) -> Unit = {},
    onSeekAudio: (Float) -> Unit = {},
    onCycleAudioSpeed: () -> Unit = {},
    onPauseTransfer: (() -> Unit)? = null,
    onCancelTransfer: (() -> Unit)? = null,
    onCallBack: ((isVideo: Boolean) -> Unit)? = null,
    onRetryTransfer: (() -> Unit)? = null,
    liveSession: ChatLiveLocationSession? = null,
    mapLibreStyleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    markerTitle: String = if (isOutgoing) "You" else "",
    markerAvatarUri: String = "",
    markerPeerId: String = "",
    onOpenLiveMap: ((ChatRichPayload, ChatLiveLocationSession?) -> Unit)? = null,
    onStopLiveSharing: (() -> Unit)? = null,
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
    } else if (richPayload != null && !message.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)) {
        ChatRichBubbleContent(
            message = message,
            payload = richPayload,
            textColor = textColor,
            metaColor = metaColor,
            accentColor = highlightColor,
            isOutgoing = isOutgoing,
            isDark = isDark,
            onOpenPhotoViewer = onOpenPhotoViewer,
            onOpenPdfViewer = onOpenPdfViewer,
            onToggleAudioPlay = onToggleAudioPlay,
            onSeekAudio = onSeekAudio,
            onCycleAudioSpeed = onCycleAudioSpeed,
            onPauseTransfer = onPauseTransfer,
            onCancelTransfer = onCancelTransfer,
            onResumeTransfer = onRetryTransfer,
            isActiveAudio = isActiveAudio,
            isSelectionInterceptActive = hasActiveSelection || isTextSelectionActive,
            onSelectionInterceptClick = onBubbleClick,
            onBubbleLongClick = if (isTextSelectionActive) null else onBubbleLongClick,
            onCallBack = onCallBack,
            liveSession = liveSession,
            mapLibreStyleConfig = mapLibreStyleConfig,
            markerTitle = markerTitle,
            markerAvatarUri = markerAvatarUri,
            markerPeerId = markerPeerId,
            onOpenLiveMap = onOpenLiveMap,
            onStopLiveSharing = onStopLiveSharing,
        )
        renderPreviewCard()
    } else {
        val emojiOnlyStyle =
            remember(message.body, linkPreview) {
                if (linkPreview == null) analyzeEmojiOnlyMessage(message.body) else null
            }
        renderPreviewCard()
        MessageBubbleBodyText(
            messageId = message.id,
            body = message.body,
            detectedEntities = detectedEntities,
            highlightQuery = highlightQuery,
            highlightColor = highlightColor,
            textColor = textColor,
            linkColor = linkColor,
            isTextSelectionActive = isTextSelectionActive,
            emojiOnlyStyle = emojiOnlyStyle,
            inlineFooter = inlineFooter,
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

@Composable
private fun SwipeReplyBubbleIndicator(
    dragOffsetState: State<Float>,
    thresholdPx: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val reachedThreshold by remember(thresholdPx) {
        derivedStateOf { dragOffsetState.value >= thresholdPx }
    }
    val indicatorScale by
        animateFloatAsState(
            targetValue = if (reachedThreshold) 1.18f else 0.85f,
            animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMedium),
            label = "SwipeReplyIndicatorScale",
        )
    Surface(
        shape = CircleShape,
        color = accentColor.copy(alpha = 0.22f),
        modifier =
            modifier
                .size(32.dp)
                .graphicsLayer {
                    val progress = (dragOffsetState.value / thresholdPx).coerceIn(0f, 1f)
                    val s = if (reachedThreshold) indicatorScale else (0.72f + 0.28f * progress)
                    scaleX = s
                    scaleY = s
                    alpha = (0.35f + 0.65f * progress).coerceIn(0f, 1f)
                },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Reply,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

internal val BUBBLE_TAIL_WIDTH = 7.dp
private val BUBBLE_TAIL_HEIGHT = 11.dp
private val BUBBLE_CORNER_RADIUS = 11.dp

private class WhatsAppBubbleShape(
    private val isOutgoing: Boolean,
    private val hasTail: Boolean,
    private val cornerRadius: Dp = BUBBLE_CORNER_RADIUS,
    private val tailWidth: Dp = BUBBLE_TAIL_WIDTH,
    private val tailHeight: Dp = BUBBLE_TAIL_HEIGHT,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        if (!hasTail) {
            val r = with(density) { cornerRadius.toPx() }
            val path =
                Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 0f,
                            top = 0f,
                            right = size.width,
                            bottom = size.height,
                            radiusX = r,
                            radiusY = r,
                        ),
                    )
                }
            return Outline.Generic(path)
        }

        val w = size.width
        val h = size.height
        val tw = with(density) { tailWidth.toPx() }.coerceAtMost(w * 0.25f)
        val th = with(density) { tailHeight.toPx() }.coerceAtMost(h * 0.6f)
        val r = with(density) { cornerRadius.toPx() }.coerceAtMost(minOf((w - tw) / 2f, h / 2f))
        val tipR = with(density) { 2.dp.toPx() }

        val path =
            Path().apply {
                if (isOutgoing) {
                    val bodyRight = w - tw
                    moveTo(r, 0f)
                    lineTo(w - tipR, 0f)
                    quadraticTo(w, 0f, w - tipR * 0.6f, tipR * 1.1f)
                    cubicTo(
                        w - tw * 0.25f,
                        th * 0.45f,
                        bodyRight,
                        th * 0.72f,
                        bodyRight,
                        th,
                    )
                    lineTo(bodyRight, h - r)
                    arcTo(Rect(bodyRight - 2 * r, h - 2 * r, bodyRight, h), 0f, 90f, false)
                    arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f, 90f, false)
                    arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
                    close()
                } else {
                    val bodyLeft = tw
                    moveTo(bodyLeft, th)
                    cubicTo(
                        bodyLeft,
                        th * 0.72f,
                        tw * 0.25f,
                        th * 0.45f,
                        tipR * 0.6f,
                        tipR * 1.1f,
                    )
                    quadraticTo(0f, 0f, tipR, 0f)
                    lineTo(w - r, 0f)
                    arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f, 90f, false)
                    arcTo(Rect(w - 2 * r, h - 2 * r, w, h), 0f, 90f, false)
                    arcTo(Rect(bodyLeft, h - 2 * r, bodyLeft + 2 * r, h), 90f, 90f, false)
                    lineTo(bodyLeft, th)
                    close()
                }
            }
        return Outline.Generic(path)
    }
}

internal fun resolveBubbleShape(
    isOutgoing: Boolean,
    isFirstInGroup: Boolean,
): Shape =
    WhatsAppBubbleShape(
        isOutgoing = isOutgoing,
        hasTail = isFirstInGroup,
    )

@Composable
private fun HeartbeatPulseText(
    messageKey: String,
    styledBody: AnnotatedString,
    textStyle: TextStyle,
    textColor: Color,
    isTextSelectionActive: Boolean,
) {
    val heartScale = remember { Animatable(1f) }
    val coroutineScope = rememberCoroutineScope()
    var hasAnimated by rememberSaveable(messageKey) { mutableStateOf(false) }

    fun triggerHeartbeat() {
        coroutineScope.launch {
            repeat(2) {
                heartScale.animateTo(1.22f, tween(150))
                heartScale.animateTo(1.08f, tween(150))
                heartScale.animateTo(1.25f, tween(150))
                heartScale.animateTo(1.0f, tween(200))
                delay(120)
            }
        }
    }

    LaunchedEffect(messageKey) {
        if (!hasAnimated) {
            hasAnimated = true
            triggerHeartbeat()
        }
    }

    val modifier =
        Modifier
            .graphicsLayer {
                scaleX = heartScale.value
                scaleY = heartScale.value
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { triggerHeartbeat() }

    if (isTextSelectionActive) {
        SelectionContainer(modifier = modifier) {
            Text(text = styledBody, style = textStyle, color = textColor)
        }
    } else {
        Text(text = styledBody, style = textStyle, color = textColor, modifier = modifier)
    }
}

private const val COLLAPSE_LINE_BREAK_THRESHOLD = 6

private fun hasAtLeastSixLineBreaks(text: String): Boolean {
    var count = 0
    for (i in text.indices) {
        if (text[i] == '\n') {
            count++
            if (count >= COLLAPSE_LINE_BREAK_THRESHOLD) return true
        }
    }
    return false
}

@Composable
private fun EmojiPopScaledColumn(
    messageKey: String,
    content: @Composable (Modifier) -> Unit,
) {
    var hasAnimatedEmoji by rememberSaveable(messageKey) { mutableStateOf(false) }
    val emojiScale = remember(messageKey) { Animatable(if (hasAnimatedEmoji) 1f else 0.35f) }
    LaunchedEffect(messageKey) {
        if (!hasAnimatedEmoji) {
            hasAnimatedEmoji = true
            emojiScale.animateTo(
                targetValue = 1f,
                animationSpec =
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow,
                    ),
            )
        }
    }
    content(
        Modifier.graphicsLayer {
            scaleX = emojiScale.value
            scaleY = emojiScale.value
        },
    )
}

@Composable
private fun InlineFooterText(
    styledBody: AnnotatedString,
    textStyle: TextStyle,
    textColor: Color,
    isTextSelectionActive: Boolean,
    footer: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val gapPx = with(density) { 8.dp.roundToPx() }
    val rowGapPx = with(density) { 2.dp.roundToPx() }

    Layout(
        modifier = modifier,
        content = {
            if (isTextSelectionActive) {
                SelectionContainer {
                    Text(
                        text = styledBody,
                        style = textStyle,
                        color = textColor,
                    )
                }
            } else {
                Text(
                    text = styledBody,
                    style = textStyle,
                    color = textColor,
                )
            }
            footer()
        },
    ) { measurables, constraints ->
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val footerPlaceable = measurables[1].measure(looseConstraints)
        val textPlaceable = measurables[0].measure(looseConstraints)

        val measuredLayout =
            textMeasurer.measure(
                text = styledBody,
                style = textStyle,
                constraints = looseConstraints,
            )
        val lastLine = (measuredLayout.lineCount - 1).coerceAtLeast(0)
        val lastLineRight =
            if (measuredLayout.lineCount > 0) {
                measuredLayout.getLineRight(lastLine).roundToInt()
            } else {
                textPlaceable.width
            }
        val fitsInline = lastLineRight + gapPx + footerPlaceable.width <= constraints.maxWidth

        if (fitsInline) {
            val totalWidth = max(textPlaceable.width, lastLineRight + gapPx + footerPlaceable.width)
            val totalHeight = max(textPlaceable.height, footerPlaceable.height)
            layout(totalWidth, totalHeight) {
                textPlaceable.placeRelative(0, 0)
                footerPlaceable.placeRelative(
                    x = totalWidth - footerPlaceable.width,
                    y = totalHeight - footerPlaceable.height,
                )
            }
        } else {
            val totalWidth = max(textPlaceable.width, footerPlaceable.width)
            val totalHeight = textPlaceable.height + rowGapPx + footerPlaceable.height
            layout(totalWidth, totalHeight) {
                textPlaceable.placeRelative(0, 0)
                footerPlaceable.placeRelative(
                    x = totalWidth - footerPlaceable.width,
                    y = textPlaceable.height + rowGapPx,
                )
            }
        }
    }
}

@Composable
private fun MessageBubbleBodyText(
    messageId: String = "",
    body: String,
    detectedEntities: List<ChatDetectedEntity>,
    highlightQuery: String,
    highlightColor: Color,
    textColor: Color,
    linkColor: Color,
    isTextSelectionActive: Boolean,
    emojiOnlyStyle: EmojiOnlyStyle? = null,
    inlineFooter: (@Composable () -> Unit)? = null,
    onEntityClick: (ChatDetectedEntity) -> Unit,
) {
    val mentionConfig = LocalChatMentionConfig.current
    val checklistToggleHandler = LocalChatChecklistToggleHandler.current
    val baseStyle =
        MaterialTheme.typography.bodyMedium.copy(
            fontSize = 15.sp,
            lineHeight = 20.5.sp,
            letterSpacing = 0.15.sp,
        )
    val textStyle =
        remember(emojiOnlyStyle, baseStyle) {
            if (emojiOnlyStyle != null) {
                baseStyle.copy(
                    fontSize = emojiOnlyStyle.fontSizeSp.sp,
                    lineHeight = emojiOnlyStyle.lineHeightSp.sp,
                )
            } else {
                baseStyle
            }
        }

    val isChecklist = remember(body) { ChatMarkdownParser.containsChecklist(body) }
    if (isChecklist) {
        ChatChecklistBubbleContent(
            messageId = messageId,
            rawBody = body,
            highlightQuery = highlightQuery,
            textStyle = textStyle,
            textColor = textColor,
            linkColor = linkColor,
            highlightColor = highlightColor,
            isTextSelectionActive = isTextSelectionActive,
            mentionConfig = mentionConfig,
            checklistToggleHandler = checklistToggleHandler,
            onEntityClick = onEntityClick,
            inlineFooter = inlineFooter,
        )
    } else {
        val styledBody =
            remember(
                messageId,
                body,
                detectedEntities,
                highlightQuery,
                linkColor,
                highlightColor,
                isTextSelectionActive,
                mentionConfig,
                checklistToggleHandler,
            ) {
                val onChecklistToggle: ((Int) -> Unit)? =
                    if (checklistToggleHandler != null && messageId.isNotBlank()) {
                        { lineIdx ->
                            val toggled = ChatMarkdownParser.toggleChecklistItem(body, lineIdx)
                            if (toggled != null && toggled != body) {
                                checklistToggleHandler(messageId, toggled)
                            }
                        }
                    } else {
                        null
                    }
                buildChatMessageAnnotatedText(
                    body = body,
                    entities = detectedEntities,
                    highlightQuery = highlightQuery,
                    linkColor = linkColor,
                    enableLinkClicks = !isTextSelectionActive,
                    highlightColor = highlightColor,
                    highlightBackground = highlightColor.copy(alpha = 0.22f),
                    knownUsernames = mentionConfig.knownUsernames,
                    mentionDisplayNames = mentionConfig.mentionDisplayNames,
                    selfUsername = mentionConfig.selfUsername,
                    onMentionClick = mentionConfig.onMentionClick,
                    onChecklistToggle = onChecklistToggle,
                    onEntityClick = onEntityClick,
                )
            }

        val stateKey = remember(messageId, body) { messageId.ifBlank { body.hashCode().toString() } }
        val isHeart = remember(body) { isSingleHeartEmoji(body) }
        val isLongText =
            remember(body, emojiOnlyStyle) {
                emojiOnlyStyle == null && (body.length > 280 || hasAtLeastSixLineBreaks(body))
            }
        var isExpanded by rememberSaveable(stateKey) { mutableStateOf(false) }
        val maxLinesToDisplay = if (isExpanded || emojiOnlyStyle != null || !isLongText) Int.MAX_VALUE else 7

        if (isHeart) {
            Column(horizontalAlignment = Alignment.End) {
                HeartbeatPulseText(
                    messageKey = stateKey,
                    styledBody = styledBody,
                    textStyle = textStyle,
                    textColor = textColor,
                    isTextSelectionActive = isTextSelectionActive,
                )
                inlineFooter?.invoke()
            }
        } else if (inlineFooter != null && emojiOnlyStyle == null && !isLongText) {
            InlineFooterText(
                styledBody = styledBody,
                textStyle = textStyle,
                textColor = textColor,
                isTextSelectionActive = isTextSelectionActive,
                footer = inlineFooter,
            )
        } else {
            val renderContent: @Composable (Modifier) -> Unit = { containerModifier ->
                Column(modifier = containerModifier) {
                    if (isTextSelectionActive) {
                        SelectionContainer {
                            Text(
                                text = styledBody,
                                style = textStyle,
                                color = textColor,
                                maxLines = maxLinesToDisplay,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Text(
                            text = styledBody,
                            style = textStyle,
                            color = textColor,
                            maxLines = maxLinesToDisplay,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (isLongText) {
                        Text(
                            text = if (isExpanded) "Read less ▲" else "Read more ▼",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = linkColor,
                            modifier =
                                Modifier
                                    .padding(top = 4.dp, bottom = 2.dp)
                                    .clickable { isExpanded = !isExpanded },
                        )
                    }
                    if (inlineFooter != null) {
                        Box(modifier = Modifier.align(Alignment.End)) {
                            inlineFooter()
                        }
                    }
                }
            }

            if (emojiOnlyStyle != null) {
                EmojiPopScaledColumn(messageKey = stateKey, content = renderContent)
            } else {
                renderContent(Modifier)
            }
        }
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
    val hasVisibleTopic = message.topic.isNotBlank() && message.topic != "chat"
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!message.isDeleted && !isWorkflow && hasVisibleTopic) {
            Text(
                text = "#${message.topic}",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = metaColor,
            )
        }
        if (message.isStarred && !message.isDeleted) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = "Starred message",
                tint = Color(0xFFEAB308),
                modifier = Modifier.size(11.dp),
            )
        }
        if (message.isEdited && !message.isDeleted) {
            Text(
                text = "Edited",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                color = metaColor,
            )
        }
        Text(
            text = timeLabel,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = metaColor,
        )
        if (isOutgoing && !message.isDeleted) {
            ChatDeliveryStatusIcon(
                status = message.deliveryStatus,
                tintDefault = metaColor,
            )
        }
    }
}

@Composable
private fun QueuedMessageStatusRow(
    message: ChatMessageEntity,
    isDark: Boolean,
    use24Hour: Boolean = rememberUse24HourTime(),
    onRetry: () -> Unit,
) {
    val tint = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val nextRetryLabel =
        remember(message.nextRetryAtMs, use24Hour) {
            if (message.nextRetryAtMs > System.currentTimeMillis()) {
                val timeStr = formatMessageTime(message.nextRetryAtMs, use24Hour)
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
private fun PausedTransferStatusRow(
    errorMessage: String = "",
    isDark: Boolean,
    canResume: Boolean = true,
    onResume: () -> Unit,
) {
    val tint = if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
    val headline = if (canResume) "Paused • Tap to resume" else "Transfer paused"
    val cleanReason =
        errorMessage
            .removeSuffix("• Tap to resume")
            .removeSuffix("• Tap to retry")
            .trim()
    val showReason =
        cleanReason.isNotBlank() &&
            !cleanReason.equals("Transfer paused", ignoreCase = true) &&
            !cleanReason.equals("Paused", ignoreCase = true)

    Column(
        modifier = Modifier.padding(top = 2.dp, end = 4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Row(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (canResume) Modifier.clickable(onClick = onResume) else Modifier)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Pause,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = headline,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = tint,
                fontWeight = FontWeight.Medium,
            )
        }
        if (showReason) {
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

@Suppress("LongParameterList")
@Composable
private fun ChatChecklistBubbleContent(
    messageId: String,
    rawBody: String,
    highlightQuery: String,
    textStyle: TextStyle,
    textColor: Color,
    linkColor: Color,
    highlightColor: Color,
    isTextSelectionActive: Boolean,
    mentionConfig: dev.zophop.ui.chats.ChatMentionConfig,
    checklistToggleHandler: ((messageId: String, newBody: String) -> Unit)?,
    onEntityClick: (ChatDetectedEntity) -> Unit,
    inlineFooter: (@Composable () -> Unit)?,
) {
    val parsedBlocks = remember(rawBody) { ChatMarkdownParser.splitChecklistBlocks(rawBody) }
    var pendingToggles by remember(messageId) { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }
    var lastCommittedOverrides by remember(messageId) { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }
    val latestRawBody by rememberUpdatedState(rawBody)
    val latestParsedBlocks by rememberUpdatedState(parsedBlocks)
    val latestPendingToggles by rememberUpdatedState(pendingToggles)
    val latestToggleHandler by rememberUpdatedState(checklistToggleHandler)

    val confirmedKeys =
        remember(parsedBlocks, pendingToggles) {
            if (pendingToggles.isEmpty()) {
                emptySet()
            } else {
                pendingToggles.filter { (lineIdx, desired) ->
                    parsedBlocks.any { it is ChatChecklistBlock.Item && it.lineIndex == lineIdx && it.checked == desired }
                }.keys
            }
        }
    LaunchedEffect(confirmedKeys) {
        if (confirmedKeys.isNotEmpty()) {
            pendingToggles = pendingToggles - confirmedKeys
            lastCommittedOverrides = lastCommittedOverrides - confirmedKeys
        }
    }

    LaunchedEffect(messageId, pendingToggles) {
        if (pendingToggles.isEmpty() || pendingToggles == lastCommittedOverrides) return@LaunchedEffect
        delay(280L)
        flushPendingChecklistToggles(
            messageId = messageId,
            rawBody = latestRawBody,
            parsedBlocks = latestParsedBlocks,
            overrides = latestPendingToggles,
            committed = lastCommittedOverrides,
            onCommit = { lastCommittedOverrides = it },
            handler = latestToggleHandler,
        )
    }

    DisposableEffect(messageId) {
        onDispose {
            flushPendingChecklistToggles(
                messageId = messageId,
                rawBody = latestRawBody,
                parsedBlocks = latestParsedBlocks,
                overrides = latestPendingToggles,
                committed = lastCommittedOverrides,
                onCommit = {},
                handler = latestToggleHandler,
            )
        }
    }
    val blocks =
        remember(parsedBlocks, pendingToggles) {
            if (pendingToggles.isEmpty()) {
                parsedBlocks
            } else {
                parsedBlocks.map { block ->
                    if (block is ChatChecklistBlock.Item) {
                        pendingToggles[block.lineIndex]?.let { override -> block.copy(checked = override) } ?: block
                    } else {
                        block
                    }
                }
            }
        }
    val items = remember(blocks) { blocks.filterIsInstance<ChatChecklistBlock.Item>() }
    val totalCount = items.size
    val checkedCount = items.count { it.checked }
    val allDone = totalCount > 0 && checkedCount == totalCount
    val animatedProgress by animateFloatAsState(
        targetValue = if (totalCount > 0) checkedCount.toFloat() / totalCount.toFloat() else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "checklist_progress",
    )
    val accentDoneColor by animateColorAsState(
        targetValue = if (allDone) Color(0xFF16A34A) else linkColor,
        animationSpec = tween(durationMillis = 180),
        label = "checklist_accent",
    )
    val canToggle = !isTextSelectionActive && checklistToggleHandler != null && messageId.isNotBlank()
    val stateKey = remember(messageId) { messageId.ifBlank { "checklist_default" } }
    var isExpanded by rememberSaveable(stateKey) { mutableStateOf(false) }
    val hiddenItemCount = (totalCount - ChatMarkdownParser.DEFAULT_COLLAPSED_CHECKLIST_ITEMS).coerceAtLeast(0)
    val visibleBlocks =
        remember(blocks, isExpanded, totalCount) {
            if (isExpanded || hiddenItemCount == 0) {
                blocks
            } else {
                ChatMarkdownParser.takeChecklistBlocks(blocks, ChatMarkdownParser.DEFAULT_COLLAPSED_CHECKLIST_ITEMS)
            }
        }

    Column(
        modifier = Modifier.widthIn(min = 216.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (totalCount >= 2) {
            ChecklistProgressHeader(
                checkedCount = checkedCount,
                totalCount = totalCount,
                progressProvider = { animatedProgress },
                allDone = allDone,
                accentColor = accentDoneColor,
                textColor = textColor,
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = textColor.copy(alpha = 0.08f),
                modifier = Modifier.padding(top = 4.dp, bottom = 3.dp),
            )
        }
        visibleBlocks.forEachIndexed { idx, block ->
            val itemKey =
                when (block) {
                    is ChatChecklistBlock.TextBlock -> "txt_$idx"
                    is ChatChecklistBlock.Item -> "item_${block.lineIndex}"
                }
            key(itemKey) {
                val blockText =
                    when (block) {
                        is ChatChecklistBlock.TextBlock -> block.text
                        is ChatChecklistBlock.Item -> block.text
                    }
                val annotated =
                    remember(blockText, highlightQuery, linkColor, highlightColor, isTextSelectionActive, mentionConfig) {
                        buildChatMessageAnnotatedText(
                            body = blockText,
                            entities = getCachedChatEntities(blockText).orEmpty(),
                            highlightQuery = highlightQuery,
                            linkColor = linkColor,
                            enableLinkClicks = !isTextSelectionActive,
                            highlightColor = highlightColor,
                            highlightBackground = highlightColor.copy(alpha = 0.22f),
                            knownUsernames = mentionConfig.knownUsernames,
                            mentionDisplayNames = mentionConfig.mentionDisplayNames,
                            selfUsername = mentionConfig.selfUsername,
                            onMentionClick = mentionConfig.onMentionClick,
                            onEntityClick = onEntityClick,
                        )
                    }
                when (block) {
                    is ChatChecklistBlock.TextBlock ->
                        Text(
                            text = annotated,
                            style = textStyle,
                            color = textColor,
                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                        )
                    is ChatChecklistBlock.Item ->
                        ChecklistBubbleItemRow(
                            checked = block.checked,
                            annotatedText = annotated,
                            textStyle = textStyle,
                            textColor = textColor,
                            uncheckedBorderColor = linkColor.copy(alpha = 0.65f),
                            accentDoneColor = accentDoneColor,
                            canToggle = canToggle,
                            onToggle = {
                                val nextChecked = !block.checked
                                pendingToggles = pendingToggles + (block.lineIndex to nextChecked)
                            },
                        )
                }
            }
        }
        if (hiddenItemCount > 0) {
            ChecklistExpandToggleRow(
                isExpanded = isExpanded,
                hiddenItemCount = hiddenItemCount,
                linkColor = linkColor,
                onClick = { isExpanded = !isExpanded },
            )
        }
        if (inlineFooter != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                inlineFooter()
            }
        }
    }
}

@Composable
private fun ChecklistExpandToggleRow(
    isExpanded: Boolean,
    hiddenItemCount: Int,
    linkColor: Color,
    onClick: () -> Unit,
) {
    val label =
        when {
            isExpanded -> "Show less"
            hiddenItemCount == 1 -> "Show 1 more item"
            else -> "Show $hiddenItemCount more items"
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = linkColor,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = linkColor,
        )
    }
}

@Suppress("LongParameterList")
private fun flushPendingChecklistToggles(
    messageId: String,
    rawBody: String,
    parsedBlocks: List<ChatChecklistBlock>,
    overrides: Map<Int, Boolean>,
    committed: Map<Int, Boolean>,
    onCommit: (Map<Int, Boolean>) -> Unit,
    handler: ((messageId: String, newBody: String) -> Unit)?,
) {
    if (overrides.isEmpty() || overrides == committed) return
    val toggled = applyChecklistOverrides(rawBody, parsedBlocks, overrides)
    onCommit(overrides)
    if (toggled != null && toggled != rawBody) {
        handler?.invoke(messageId, toggled)
    }
}

private fun applyChecklistOverrides(
    rawBody: String,
    parsedBlocks: List<ChatChecklistBlock>,
    overrides: Map<Int, Boolean>,
): String? {
    var result: String? = rawBody
    for ((lineIdx, desiredChecked) in overrides) {
        val current = parsedBlocks.firstOrNull { it is ChatChecklistBlock.Item && it.lineIndex == lineIdx } as? ChatChecklistBlock.Item
        if (current != null && current.checked != desiredChecked) {
            val next = result?.let { ChatMarkdownParser.toggleChecklistItem(it, lineIdx) }
            if (next != null) {
                result = next
            }
        }
    }
    return result
}

@Suppress("LongParameterList")
@Composable
private fun ChecklistProgressHeader(
    checkedCount: Int,
    totalCount: Int,
    progressProvider: () -> Float,
    allDone: Boolean,
    accentColor: Color,
    textColor: Color,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (allDone) Icons.Default.CheckCircle else Icons.Default.Checklist,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = if (allDone) "All done" else "Checklist",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (allDone) accentColor else textColor.copy(alpha = 0.88f),
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accentColor.copy(alpha = if (allDone) 0.16f else 0.10f),
            ) {
                Text(
                    text = "$checkedCount/$totalCount",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 40.dp).padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(textColor.copy(alpha = 0.10f)),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .graphicsLayer {
                            scaleX = progressProvider().coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }.background(accentColor),
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChecklistBubbleItemRow(
    checked: Boolean,
    annotatedText: AnnotatedString,
    textStyle: TextStyle,
    textColor: Color,
    uncheckedBorderColor: Color,
    accentDoneColor: Color,
    canToggle: Boolean,
    onToggle: () -> Unit,
) {
    val boxFill by animateColorAsState(
        targetValue = if (checked) accentDoneColor else Color.Transparent,
        animationSpec = tween(durationMillis = 140),
        label = "check_fill",
    )
    val boxBorder by animateColorAsState(
        targetValue = if (checked) accentDoneColor else uncheckedBorderColor,
        animationSpec = tween(durationMillis = 140),
        label = "check_border",
    )
    val checkScale by animateFloatAsState(
        targetValue = if (checked) 1f else 0.5f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "check_scale",
    )
    val checkAlpha by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(durationMillis = 110),
        label = "check_alpha",
    )
    val rowBg by animateColorAsState(
        targetValue = if (checked) textColor.copy(alpha = 0.045f) else Color.Transparent,
        animationSpec = tween(durationMillis = 140),
        label = "check_row_bg",
    )
    val itemTextColor by animateColorAsState(
        targetValue = if (checked) textColor.copy(alpha = 0.52f) else textColor,
        animationSpec = tween(durationMillis = 140),
        label = "check_text_color",
    )
    val checkedTextStyle =
        remember(textStyle) {
            textStyle.copy(textDecoration = TextDecoration.LineThrough)
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(rowBg)
                .then(if (canToggle) Modifier.clickable(onClick = onToggle) else Modifier)
                .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = boxFill,
            border = BorderStroke(1.5.dp, boxBorder),
            modifier = Modifier.size(19.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = if (checked) "Checked" else null,
                    tint = Color.White,
                    modifier =
                        Modifier
                            .size(13.dp)
                            .graphicsLayer {
                                alpha = checkAlpha
                                scaleX = checkScale
                                scaleY = checkScale
                            },
                )
            }
        }
        Text(
            text = annotatedText,
            style = if (checked) checkedTextStyle else textStyle,
            color = itemTextColor,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun FailedMessageRetryRow(
    errorMessage: String = "",
    headline: String = "Failed • Tap to retry",
    onRetry: (() -> Unit)?,
) {
    Column(
        modifier = Modifier.padding(top = 2.dp, end = 4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Row(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (onRetry != null) Modifier.clickable(onClick = onRetry) else Modifier)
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
                text = headline,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Medium,
            )
        }
        val cleanReason = errorMessage.removeSuffix("• Tap to retry").trim()
        if (cleanReason.isNotBlank() && !cleanReason.equals(headline, ignoreCase = true)) {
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
