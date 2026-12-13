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
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.rememberUse24HourTime
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.domain.engine.executors.ChatContextualAction
import dev.zophop.domain.engine.executors.ChatContextualActionEngine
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
import dev.zophop.ui.chats.WorkflowSourceVisual
import dev.zophop.ui.chats.analyzeEmojiOnlyMessage
import dev.zophop.ui.chats.buildChatMessageAnnotatedText
import dev.zophop.ui.chats.detectChatEntities
import dev.zophop.ui.chats.executeChatContextualAction
import dev.zophop.ui.chats.isPublicPreviewableUrl
import dev.zophop.ui.chats.isSingleHeartEmoji
import dev.zophop.ui.chats.isWorkflowMessage
import dev.zophop.ui.chats.resolveWorkflowSourceVisual
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

    val swipeModifier =
        if (onSwipeReply != null && !hasActiveSelection) {
            Modifier.pointerInput(album.stableKey, onSwipeReply) {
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
                        if (shouldReply) onSwipeReply()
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
                .padding(horizontal = 4.dp)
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
            Box {
                Surface(
                    modifier =
                        Modifier
                            .offset { IntOffset(dragOffsetX.value.roundToInt(), 0) }
                            .widthIn(min = minBubbleWidth, max = maxBubbleWidth)
                            .clip(bubbleShape),
                    shape = bubbleShape,
                    color = bubbleColor,
                    border = bubbleBorder,
                    shadowElevation = 0.8.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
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
                                onClick = { onScrollToQuotedMessage(lead.replyToMessageId) },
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
                                    x = if (isOutgoing) (-6).dp else 6.dp,
                                    y = 24.dp,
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
            Spacer(modifier = Modifier.height(24.dp))
        }
        if (failedMsgs.isNotEmpty()) {
            FailedMessageRetryRow(
                errorMessage = failedMsgs.last().errorMessage,
                onRetry = { failedMsgs.forEach { onRetryMessage(it.id) } },
            )
        } else if (queuedMsgs.isNotEmpty()) {
            QueuedMessageStatusRow(
                message = queuedMsgs.last(),
                isDark = isDark,
                onRetry = { queuedMsgs.forEach { onRetryMessage(it.id) } },
            )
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
    val detectedEntities =
        remember(message.id, isDeleted, message.body) {
            if (isDeleted) emptyList() else detectChatEntities(message.body)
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

    val swipeModifier =
        if (onSwipeReply != null && !isTextSelectionActive && !hasActiveSelection) {
            Modifier.pointerInput(message.id, onSwipeReply) {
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
                            onSwipeReply()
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
                .padding(horizontal = 4.dp)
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
                    84.dp
                }
            val surfaceBaseModifier =
                Modifier
                    .offset { IntOffset(dragOffsetX.value.roundToInt(), 0) }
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

            Box {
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
                                        message.replyToPreview
                                    },
                                accentColor = palette.accent,
                                bubbleColor = bubbleColor,
                                textColor = textColor,
                                metaColor = metaColor,
                                isDark = isDark,
                                isDeletedQuote = quotedDeleted,
                                onClick = { onScrollToQuotedMessage(message.replyToMessageId) },
                            )
                        }

                        if (isDeleted) {
                            DeletedMessageBubbleContent(
                                isOutgoing = isOutgoing,
                                metaColor = metaColor,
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
                            )
                        }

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

                if (!isDeleted && reactionsForMessage.isNotEmpty()) {
                    Box(
                        modifier =
                            Modifier
                                .align(if (isOutgoing) Alignment.BottomEnd else Alignment.BottomStart)
                                .offset(
                                    x = if (isOutgoing) (-6).dp else 6.dp,
                                    y = 24.dp,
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
            Spacer(modifier = Modifier.height(24.dp))
        }

        if (isFailed) {
            FailedMessageRetryRow(errorMessage = message.errorMessage, onRetry = onRetry)
        } else if (isQueued) {
            QueuedMessageStatusRow(message = message, isDark = isDark, onRetry = onRetry)
        }
    }
}

@Composable
private fun DeletedMessageBubbleContent(
    isOutgoing: Boolean,
    metaColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(vertical = 2.dp),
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
        )
    }
}

private val contextualActionsCache = object : LruCache<String, List<ChatContextualAction>>(256) {}

@Composable
private fun rememberChatContextualActions(
    message: ChatMessageEntity,
    enabled: Boolean,
    context: Context = LocalContext.current,
): List<ChatContextualAction> {
    val cacheKey =
        remember(message.id, message.body, message.sender, message.topic, message.workflowName, message.direction, enabled) {
            if (!enabled) {
                ""
            } else {
                "${message.direction}|${message.topic}|${message.workflowName}|${message.sender}|${message.body}"
            }
        }
    val initialActions =
        remember(cacheKey, enabled) {
            if (!enabled) {
                emptyList()
            } else {
                synchronized(contextualActionsCache) {
                    contextualActionsCache.get(cacheKey)
                } ?: ChatContextualActionEngine.extractFastActions(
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
                        ChatContextualActionEngine.extractContextualActions(
                            context = context,
                            body = message.body,
                            sender = message.sender,
                            topic = message.topic,
                            workflowName = message.workflowName,
                            direction = message.direction,
                        )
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
            isActiveAudio = isActiveAudio,
        )
        renderPreviewCard()
    } else {
        val emojiOnlyStyle =
            remember(message.body, linkPreview) {
                if (linkPreview == null) analyzeEmojiOnlyMessage(message.body) else null
            }
        renderPreviewCard()
        MessageBubbleBodyText(
            body = message.body,
            detectedEntities = detectedEntities,
            highlightQuery = highlightQuery,
            highlightColor = highlightColor,
            textColor = textColor,
            linkColor = linkColor,
            isTextSelectionActive = isTextSelectionActive,
            emojiOnlyStyle = emojiOnlyStyle,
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

private fun resolveBubbleShape(
    isOutgoing: Boolean,
    isFirstInGroup: Boolean,
): RoundedCornerShape =
    when {
        isOutgoing && isFirstInGroup ->
            RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomEnd = 16.dp, bottomStart = 16.dp)
        !isOutgoing && isFirstInGroup ->
            RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 16.dp)
        else ->
            RoundedCornerShape(16.dp)
    }

@Composable
private fun HeartbeatPulseText(
    styledBody: AnnotatedString,
    textStyle: TextStyle,
    textColor: Color,
    isTextSelectionActive: Boolean,
) {
    val heartScale = remember { Animatable(1f) }
    val coroutineScope = rememberCoroutineScope()
    var hasAnimated by rememberSaveable(styledBody.text) { mutableStateOf(false) }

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

    LaunchedEffect(styledBody.text) {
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

@Composable
private fun MessageBubbleBodyText(
    body: String,
    detectedEntities: List<ChatDetectedEntity>,
    highlightQuery: String,
    highlightColor: Color,
    textColor: Color,
    linkColor: Color,
    isTextSelectionActive: Boolean,
    emojiOnlyStyle: EmojiOnlyStyle? = null,
    onEntityClick: (ChatDetectedEntity) -> Unit,
) {
    val styledBody =
        remember(body, detectedEntities, highlightQuery, linkColor, highlightColor, isTextSelectionActive) {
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
        }

    val baseStyle =
        MaterialTheme.typography.bodyMedium.copy(
            fontSize = 15.sp,
            lineHeight = 21.5.sp,
            letterSpacing = 0.2.sp,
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

    val isHeart = remember(body) { isSingleHeartEmoji(body) }
    if (isHeart) {
        HeartbeatPulseText(
            styledBody = styledBody,
            textStyle = textStyle,
            textColor = textColor,
            isTextSelectionActive = isTextSelectionActive,
        )
        return
    }

    var isExpanded by rememberSaveable(body) { mutableStateOf(false) }
    val isLongText = remember(body) { emojiOnlyStyle == null && (body.length > 280 || body.count { it == '\n' } >= 6) }
    val maxLinesToDisplay = if (isExpanded || emojiOnlyStyle != null || !isLongText) Int.MAX_VALUE else 7

    var hasAnimatedEmoji by rememberSaveable(body) { mutableStateOf(false) }
    val emojiScale = remember { Animatable(if (hasAnimatedEmoji) 1f else 0.35f) }
    LaunchedEffect(body) {
        if (emojiOnlyStyle != null && !hasAnimatedEmoji) {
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

    val textModifier =
        if (emojiOnlyStyle != null) {
            Modifier.graphicsLayer {
                scaleX = emojiScale.value
                scaleY = emojiScale.value
            }
        } else {
            Modifier
        }

    Column(modifier = textModifier) {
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
    onRetry: () -> Unit,
) {
    val tint = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val use24Hour = rememberUse24HourTime()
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
