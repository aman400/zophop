package dev.zophop.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.zophop.core.ui.chat.widgets.ChatBubbleStyle
import dev.zophop.core.ui.chat.widgets.ChatCallHost
import dev.zophop.core.ui.chat.widgets.ChatCapabilities
import dev.zophop.core.ui.chat.widgets.ChatWidgetCapability
import dev.zophop.core.ui.chat.widgets.LocalChatCallHost
import dev.zophop.core.ui.chat.widgets.LocalChatCapabilities
import dev.zophop.core.ui.formatClockTime
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.desktop.widgets.DesktopChatLocationHost
import dev.zophop.desktop.widgets.DesktopChatMediaHost
import dev.zophop.desktop.widgets.DesktopChatTextHost
import dev.zophop.desktop.widgets.DesktopWidgetRegistry
import dev.zophop.desktop.widgets.LocalDesktopChatLocationHost
import dev.zophop.desktop.widgets.LocalDesktopChatMediaHost
import dev.zophop.desktop.widgets.LocalDesktopChatTextHost

@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongParameterList")
@Composable
internal fun DesktopPhotoAlbumBubble(
    container: DesktopAppContainer,
    album: DesktopTimelineItem.PhotoAlbum,
    reactions: List<ChatReactionEntity>,
    selfPeerId: String? = null,
    messagesById: Map<String, ChatMessageEntity>,
    palette: DesktopChatPalette,
    isDark: Boolean,
    isFirstInGroup: Boolean,
    isHighlighted: Boolean,
    use24Hour: Boolean,
    onTileClick: (Int) -> Unit,
    onScrollToQuotedMessage: (String) -> Unit,
    onReply: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onCopy: () -> Unit,
    onReact: (String) -> Unit,
    onTogglePin: () -> Unit,
    onToggleStar: () -> Unit,
    onForward: () -> Unit,
    onShowInfo: () -> Unit,
    onPushToImmich: (() -> Unit)? = null,
    onDelete: () -> Unit,
    onRetry: (ChatMessageEntity) -> Unit,
) {
    val lead = album.leadMessage
    val anchor = album.anchorMessage
    val isOut = anchor.direction == ChatDirection.OUTGOING
    val failedMsgs =
        album.items.map { it.first }.filter { it.direction == ChatDirection.OUTGOING && it.deliveryStatus == ChatDeliveryStatus.FAILED }
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    var showActionsMenu by remember { mutableStateOf(false) }
    var showReactionPicker by remember { mutableStateOf(false) }
    val showHoverControls = !LocalDesktopListScrolling.current && (isHovered || showActionsMenu || showReactionPicker)
    val bubbleColor = if (isOut) palette.outgoingBubbleBg else palette.incomingBubbleBg
    val bubbleBorder = BorderStroke(0.5.dp, if (isOut) palette.outgoingBorder else palette.incomingBorder)
    val textColor = if (isOut) palette.outgoingText else palette.incomingText
    val metaColor = if (isOut) palette.outgoingMeta else palette.incomingMeta
    val linkColor = if (isOut) palette.outgoingLink else palette.incomingLink
    val bubbleShape = resolveDesktopBubbleShape(isOutgoing = isOut, isFirstInGroup = isFirstInGroup)
    val highlightBg by
        animateColorAsState(
            targetValue = if (isHighlighted) palette.accent.copy(alpha = 0.22f) else Color.Transparent,
            animationSpec = tween(220),
            label = "AlbumHighlightBg",
        )

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (highlightBg.alpha > 0f) drawRect(highlightBg)
                }.hoverable(interactionSource),
        horizontalAlignment = if (isOut) Alignment.End else Alignment.Start,
    ) {
        Row(
            horizontalArrangement = if (isOut) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isOut) {
                DesktopEmojiReactionTrigger(
                    visible = showHoverControls,
                    expanded = showReactionPicker,
                    alignStart = false,
                    onTogglePicker = { showReactionPicker = !showReactionPicker },
                    onDismissPicker = { showReactionPicker = false },
                    onReact = { emoji ->
                        onReact(emoji)
                        showReactionPicker = false
                    },
                )
                Spacer(Modifier.width(6.dp))
            }
            val tailGroupPadding =
                if (isFirstInGroup) {
                    Modifier
                } else {
                    Modifier.padding(
                        start = if (!isOut) BUBBLE_TAIL_WIDTH else 0.dp,
                        end = if (isOut) BUBBLE_TAIL_WIDTH else 0.dp,
                    )
                }
            Surface(
                shape = bubbleShape,
                color = bubbleColor,
                border = bubbleBorder,
                shadowElevation = 1.dp,
                modifier = tailGroupPadding.widthIn(min = 240.dp, max = 380.dp),
            ) {
                Box {
                    Column(
                        modifier =
                            Modifier.padding(
                                start = if (!isOut && isFirstInGroup) 8.dp + BUBBLE_TAIL_WIDTH else 8.dp,
                                end = if (isOut && isFirstInGroup) 8.dp + BUBBLE_TAIL_WIDTH else 8.dp,
                                top = 6.dp,
                                bottom = 6.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (lead.replyToMessageId.isNotBlank()) {
                            val quotedMsg = messagesById[lead.replyToMessageId]
                            val quotedDeleted = quotedMsg?.isDeleted == true
                            DesktopBubbleReplyQuote(
                                sender = lead.replyToSender.ifBlank { if (isOut) "You" else lead.chatTitle },
                                preview =
                                    if (quotedDeleted) {
                                        ChatRichContentFormatter.formatDeletedLabel(quotedMsg.direction == ChatDirection.OUTGOING)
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
                        val albumWidget =
                            remember(album.items, onTileClick) {
                                dev.zophop.desktop.widgets.DesktopPhotoAlbumBubbleWidget(
                                    items = album.items,
                                    onTileClick = onTileClick,
                                )
                            }
                        val albumStyle =
                            remember(bubbleColor, textColor, metaColor, linkColor, palette.accent, isOut, isDark) {
                                ChatBubbleStyle(
                                    bubbleColor = bubbleColor,
                                    textColor = textColor,
                                    metaColor = metaColor,
                                    linkColor = linkColor,
                                    accentColor = palette.accent,
                                    isOutgoing = isOut,
                                    isDark = isDark,
                                )
                            }
                        CompositionLocalProvider(
                            LocalDesktopChatMediaHost provides
                                remember(container) {
                                    DesktopChatMediaHost(container = container)
                                },
                        ) {
                            albumWidget.Content(style = albumStyle, inlineFooter = null)
                        }
                        Row(
                            modifier =
                                Modifier
                                    .align(Alignment.End)
                                    .padding(bottom = if (reactions.isNotEmpty()) 6.dp else 0.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (anchor.isPinned) {
                                Icon(Icons.Default.PushPin, contentDescription = "Pinned", tint = metaColor, modifier = Modifier.size(11.dp))
                            }
                            if (anchor.isStarred) {
                                Icon(Icons.Default.Star, contentDescription = "Starred", tint = metaColor, modifier = Modifier.size(11.dp))
                            }
                            Text(
                                formatClockTime(anchor.timestamp, use24Hour = use24Hour),
                                style = MaterialTheme.typography.labelSmall,
                                color = metaColor,
                            )
                            if (isOut) {
                                DeliveryStatusIcon(anchor.deliveryStatus, palette)
                            }
                        }
                    }
                    if (!LocalDesktopListScrolling.current && (isHovered || showActionsMenu)) {
                        DesktopBubbleChevronAnchor(
                            bubbleColor = bubbleColor,
                            isPinned = anchor.isPinned,
                            isStarred = anchor.isStarred,
                            expanded = showActionsMenu,
                            onOpen = { showActionsMenu = true },
                            onDismiss = { showActionsMenu = false },
                            onReply = onReply,
                            onCopy = onCopy,
                            onTogglePin = onTogglePin,
                            onToggleStar = onToggleStar,
                            onForward = onForward,
                            onShowInfo = onShowInfo,
                            onPushToImmich = onPushToImmich,
                            onDelete = onDelete,
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 4.dp, end = if (isOut && isFirstInGroup) 4.dp + BUBBLE_TAIL_WIDTH else 4.dp),
                        )
                    }
                }
            }
            if (!isOut) {
                Spacer(Modifier.width(6.dp))
                DesktopEmojiReactionTrigger(
                    visible = showHoverControls,
                    expanded = showReactionPicker,
                    alignStart = true,
                    onTogglePicker = { showReactionPicker = !showReactionPicker },
                    onDismissPicker = { showReactionPicker = false },
                    onReact = { emoji ->
                        onReact(emoji)
                        showReactionPicker = false
                    },
                )
            }
        }
        if (reactions.isNotEmpty()) {
            Box(
                modifier =
                    Modifier.offset(
                        x = if (isOut) -(10.dp + BUBBLE_TAIL_WIDTH) else (10.dp + BUBBLE_TAIL_WIDTH),
                        y = (-6).dp,
                    ),
            ) {
                DesktopReactionChipsRow(
                    reactions = reactions,
                    palette = palette,
                    selfPeerId = selfPeerId,
                    onReact = onReact,
                )
            }
        }
        failedMsgs.firstOrNull()?.let { failed ->
            DesktopFailedRetryRow(errorMessage = failed.errorMessage, onRetry = { onRetry(failed) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongParameterList")
@Composable
internal fun DesktopMessageBubble(
    container: DesktopAppContainer,
    msg: ChatMessageEntity,
    parsedPayload: ChatRichPayload?,
    liveSession: DesktopLiveLocationSession?,
    markerTitle: String,
    markerAvatarUri: String,
    reactions: List<ChatReactionEntity>,
    selfPeerId: String? = null,
    messagesById: Map<String, ChatMessageEntity>,
    palette: DesktopChatPalette,
    isDark: Boolean,
    isFirstInGroup: Boolean,
    isHighlighted: Boolean,
    highlightQuery: String = "",
    use24Hour: Boolean,
    enableSmartChatActions: Boolean = true,
    canSyncMedia: Boolean = true,
    canViewLocation: Boolean = true,
    onOpenPhotoViewer: () -> Unit,
    onOpenVideoPlayer: (() -> Unit)? = null,
    onOpenLocationMap: () -> Unit,
    onStopLiveSharing: () -> Unit,
    onCallBack: (isVideo: Boolean) -> Unit,
    onNotice: (String) -> Unit,
    onScrollToQuotedMessage: (String) -> Unit,
    onReply: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onToggleChecklistItem: ((ChatMessageEntity, Int) -> Unit)? = null,
    onCopy: () -> Unit,
    onReact: (String) -> Unit,
    onTogglePin: () -> Unit,
    onToggleStar: () -> Unit,
    onForward: () -> Unit,
    onShowInfo: () -> Unit,
    onPushToImmich: (() -> Unit)? = null,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
) {
    val isOut = msg.direction == ChatDirection.OUTGOING
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    var showActionsMenu by remember { mutableStateOf(false) }
    var showReactionPicker by remember { mutableStateOf(false) }
    val showHoverControls = !LocalDesktopListScrolling.current && (isHovered || showActionsMenu || showReactionPicker)
    val bubbleColor = if (isOut) palette.outgoingBubbleBg else palette.incomingBubbleBg
    val bubbleBorder = BorderStroke(0.5.dp, if (isOut) palette.outgoingBorder else palette.incomingBorder)
    val textColor = if (isOut) palette.outgoingText else palette.incomingText
    val metaColor = if (isOut) palette.outgoingMeta else palette.incomingMeta
    val linkColor = if (isOut) palette.outgoingLink else palette.incomingLink
    val bubbleShape = resolveDesktopBubbleShape(isOutgoing = isOut, isFirstInGroup = isFirstInGroup)
    val highlightBg by
        animateColorAsState(
            targetValue = if (isHighlighted) palette.accent.copy(alpha = 0.22f) else Color.Transparent,
            animationSpec = tween(220),
            label = "BubbleHighlightBg",
        )
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (highlightBg.alpha > 0f) drawRect(highlightBg)
                }.hoverable(interactionSource),
        horizontalAlignment = if (isOut) Alignment.End else Alignment.Start,
    ) {
        Row(
            horizontalArrangement = if (isOut) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isOut) {
                DesktopEmojiReactionTrigger(
                    visible = showHoverControls && !msg.isDeleted,
                    expanded = showReactionPicker,
                    alignStart = false,
                    onTogglePicker = { showReactionPicker = !showReactionPicker },
                    onDismissPicker = { showReactionPicker = false },
                    onReact = { emoji ->
                        onReact(emoji)
                        showReactionPicker = false
                    },
                )
                Spacer(Modifier.width(6.dp))
            }
            val tailGroupPadding =
                if (isFirstInGroup) {
                    Modifier
                } else {
                    Modifier.padding(
                        start = if (!isOut) BUBBLE_TAIL_WIDTH else 0.dp,
                        end = if (isOut) BUBBLE_TAIL_WIDTH else 0.dp,
                    )
                }
            Surface(
                shape = bubbleShape,
                color = bubbleColor,
                border = bubbleBorder,
                shadowElevation = 1.dp,
                modifier = tailGroupPadding.widthIn(min = 90.dp, max = 560.dp),
            ) {
                Box {
                    Column(
                        modifier =
                            Modifier.padding(
                                start = if (!isOut && isFirstInGroup) 10.dp + BUBBLE_TAIL_WIDTH else 10.dp,
                                end = if (isOut && isFirstInGroup) 10.dp + BUBBLE_TAIL_WIDTH else 10.dp,
                                top = 6.dp,
                                bottom = 6.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val capabilities =
                            remember(canSyncMedia, canViewLocation) {
                                ChatCapabilities(
                                    canSyncMedia = canSyncMedia,
                                    canViewLocation = canViewLocation,
                                )
                            }
                        val widget =
                            remember(msg, parsedPayload) {
                                DesktopWidgetRegistry.default.resolve(msg, parsedPayload)
                            }
                        if (!msg.isDeleted && msg.replyToPreview.isNotBlank() || msg.replyToMessageId.isNotBlank()) {
                            if (!msg.isDeleted) {
                                val quotedMsg = messagesById[msg.replyToMessageId]
                                val quotedDeleted = quotedMsg?.isDeleted == true
                                DesktopBubbleReplyQuote(
                                    sender = msg.replyToSender.ifBlank { if (isOut) "You" else msg.chatTitle },
                                    preview =
                                        if (quotedDeleted) {
                                            ChatRichContentFormatter.formatDeletedLabel(quotedMsg.direction == ChatDirection.OUTGOING)
                                        } else {
                                            msg.replyToPreview
                                        },
                                    accentColor = palette.accent,
                                    bubbleColor = bubbleColor,
                                    textColor = textColor,
                                    metaColor = metaColor,
                                    isDark = isDark,
                                    isDeletedQuote = quotedDeleted,
                                    onClick = {
                                        if (msg.replyToMessageId.isNotBlank()) {
                                            onScrollToQuotedMessage(msg.replyToMessageId)
                                        }
                                    },
                                )
                            }
                        }
                        if (!capabilities.isAllowed(widget.requiredCapability)) {
                            val upperType = msg.messageType.uppercase()
                            DesktopRestrictedBubblePlaceholder(
                                icon =
                                    when (upperType) {
                                        ChatMessageType.LOCATION -> Icons.Default.LocationOn
                                        ChatMessageType.PHOTO -> Icons.Default.PhotoLibrary
                                        ChatMessageType.VIDEO -> Icons.Default.Videocam
                                        else -> Icons.AutoMirrored.Filled.InsertDriveFile
                                    },
                                label =
                                    if (widget.requiredCapability == ChatWidgetCapability.LOCATION_VIEW) {
                                        "Location viewing disabled on linked phone"
                                    } else {
                                        "Media sync disabled on linked phone"
                                    },
                                textColor = textColor,
                                metaColor = metaColor,
                            )
                        } else {
                            val desktopBubbleStyle =
                                remember(bubbleColor, textColor, metaColor, linkColor, palette.accent, isOut, isDark, highlightQuery) {
                                    ChatBubbleStyle(
                                        bubbleColor = bubbleColor,
                                        textColor = textColor,
                                        metaColor = metaColor,
                                        linkColor = linkColor,
                                        accentColor = palette.accent,
                                        isOutgoing = isOut,
                                        isDark = isDark,
                                        highlightQuery = highlightQuery,
                                    )
                                }
                            CompositionLocalProvider(
                                LocalChatCapabilities provides capabilities,
                                LocalDesktopChatMediaHost provides
                                    remember(container, onOpenPhotoViewer, onOpenVideoPlayer, onNotice) {
                                        DesktopChatMediaHost(
                                            container = container,
                                            onOpenPhotoViewer = onOpenPhotoViewer,
                                            onOpenVideoPlayer = onOpenVideoPlayer,
                                            onNotice = onNotice,
                                        )
                                    },
                                LocalDesktopChatLocationHost provides
                                    remember(liveSession, markerTitle, markerAvatarUri, onOpenLocationMap, onStopLiveSharing) {
                                        DesktopChatLocationHost(
                                            liveSession = liveSession,
                                            markerTitle = markerTitle,
                                            markerAvatarUri = markerAvatarUri,
                                            onOpenLocationMap = onOpenLocationMap,
                                            onStopLiveSharing = onStopLiveSharing,
                                        )
                                    },
                                LocalDesktopChatTextHost provides
                                    remember(highlightQuery, onToggleChecklistItem) {
                                        DesktopChatTextHost(
                                            highlightQuery = highlightQuery,
                                            onToggleChecklistItem = onToggleChecklistItem,
                                        )
                                    },
                                LocalChatCallHost provides
                                    remember(onCallBack) {
                                        ChatCallHost(onCallBack = onCallBack)
                                    },
                            ) {
                                widget.Content(
                                    style = desktopBubbleStyle,
                                    inlineFooter = null,
                                )
                            }
                        }
                        if (!msg.isDeleted) {
                            @Suppress("DEPRECATION")
                            val actionClipboard = LocalClipboardManager.current
                            val contextualActions =
                                remember(msg.id, msg.body, msg.messageType, msg.topic, msg.workflowName, msg.direction, enableSmartChatActions) {
                                    if (!enableSmartChatActions) {
                                        emptyList()
                                    } else {
                                        val parseBody =
                                            if (isDesktopWorkflowMessage(msg)) {
                                                formatDesktopWorkflowBody(msg.body)
                                            } else {
                                                msg.body
                                            }
                                        DesktopContextualActionEngine.extractActionsCached(msg, parseBody)
                                    }
                                }
                            DesktopContextualActionsRow(
                                actions = contextualActions,
                                isOutgoing = isOut,
                                isDark = isDark,
                                onActionClick = { action ->
                                    executeDesktopContextualAction(
                                        action = action,
                                        onCopyText = { text, notice ->
                                            actionClipboard.setText(AnnotatedString(text))
                                            onNotice(notice)
                                        },
                                        onNotice = onNotice,
                                    )
                                },
                            )
                        }
                        Row(
                            modifier =
                                Modifier
                                    .align(Alignment.End)
                                    .padding(
                                        top = 1.dp,
                                        bottom = if (!msg.isDeleted && reactions.isNotEmpty()) 6.dp else 0.dp,
                                    ),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (msg.isPinned) {
                                Icon(Icons.Default.PushPin, contentDescription = "Pinned", tint = metaColor, modifier = Modifier.size(11.dp))
                            }
                            if (msg.isStarred) {
                                Icon(Icons.Default.Star, contentDescription = "Starred", tint = metaColor, modifier = Modifier.size(11.dp))
                            }
                            if (msg.isEdited && !msg.isDeleted) {
                                Text(
                                    "Edited",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                    color = metaColor,
                                )
                            }
                            Text(
                                formatClockTime(msg.timestamp, use24Hour = use24Hour),
                                style = MaterialTheme.typography.labelSmall,
                                color = metaColor,
                            )
                            if (isOut && !msg.isDeleted) {
                                DeliveryStatusIcon(msg.deliveryStatus, palette)
                            }
                        }
                    }

                    if (!LocalDesktopListScrolling.current && (isHovered || showActionsMenu) && !msg.isDeleted) {
                        DesktopBubbleChevronAnchor(
                            bubbleColor = bubbleColor,
                            isPinned = msg.isPinned,
                            isStarred = msg.isStarred,
                            expanded = showActionsMenu,
                            onOpen = { showActionsMenu = true },
                            onDismiss = { showActionsMenu = false },
                            onReply = onReply,
                            onEdit = onEdit,
                            onCopy = onCopy,
                            onTogglePin = onTogglePin,
                            onToggleStar = onToggleStar,
                            onForward = onForward,
                            onShowInfo = onShowInfo,
                            onPushToImmich = onPushToImmich,
                            onDelete = onDelete,
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 2.dp, end = if (isOut && isFirstInGroup) 2.dp + BUBBLE_TAIL_WIDTH else 2.dp),
                        )
                    }
                }
            }
            if (!isOut) {
                Spacer(Modifier.width(6.dp))
                DesktopEmojiReactionTrigger(
                    visible = showHoverControls && !msg.isDeleted,
                    expanded = showReactionPicker,
                    alignStart = true,
                    onTogglePicker = { showReactionPicker = !showReactionPicker },
                    onDismissPicker = { showReactionPicker = false },
                    onReact = { emoji ->
                        onReact(emoji)
                        showReactionPicker = false
                    },
                )
            }
        }
        if (reactions.isNotEmpty() && !msg.isDeleted) {
            Box(
                modifier =
                    Modifier.offset(
                        x = if (isOut) -(10.dp + BUBBLE_TAIL_WIDTH) else (10.dp + BUBBLE_TAIL_WIDTH),
                        y = (-6).dp,
                    ),
            ) {
                DesktopReactionChipsRow(
                    reactions = reactions,
                    palette = palette,
                    selfPeerId = selfPeerId,
                    onReact = onReact,
                )
            }
        }
        if (isOut && !msg.isDeleted && msg.deliveryStatus == ChatDeliveryStatus.FAILED) {
            DesktopFailedRetryRow(errorMessage = msg.errorMessage, onRetry = onRetry)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopReactionChipsRow(
    reactions: List<ChatReactionEntity>,
    palette: DesktopChatPalette,
    selfPeerId: String?,
    onReact: (String) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        reactions.groupBy { it.emoji }.forEach { (emoji, list) ->
            val hasSelf =
                list.any {
                    it.reactorPeerId == ChatRichLimits.LOCAL_SELF_REACTOR_ID ||
                        (!selfPeerId.isNullOrBlank() && it.reactorPeerId == selfPeerId)
                }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (hasSelf) MaterialTheme.colorScheme.primaryContainer else palette.composerFieldBg,
                border =
                    BorderStroke(
                        width = 1.dp,
                        color = if (hasSelf) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else palette.incomingBorder,
                    ),
                shadowElevation = 2.dp,
                modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { onReact(emoji) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(emoji, style = MaterialTheme.typography.labelSmall)
                    if (list.size > 1) {
                        Text(
                            list.size.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color =
                                if (hasSelf) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopBubbleChevronAnchor(
    bubbleColor: Color,
    isPinned: Boolean,
    isStarred: Boolean,
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onReply: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onCopy: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleStar: () -> Unit,
    onForward: () -> Unit,
    onShowInfo: () -> Unit,
    onPushToImmich: (() -> Unit)? = null,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .background(
                    brush = Brush.horizontalGradient(colors = listOf(Color.Transparent, bubbleColor, bubbleColor)),
                    shape = RoundedCornerShape(topEnd = 10.dp, bottomStart = 8.dp),
                ).padding(start = 10.dp),
    ) {
        Box {
            IconButton(onClick = onOpen, modifier = Modifier.size(22.dp)) {
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = "Message options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            DesktopMessageActionsMenu(
                expanded = expanded,
                isPinned = isPinned,
                isStarred = isStarred,
                onDismiss = onDismiss,
                onReply = onReply,
                onEdit = onEdit,
                onCopy = onCopy,
                onTogglePin = onTogglePin,
                onToggleStar = onToggleStar,
                onForward = onForward,
                onShowInfo = onShowInfo,
                onPushToImmich = onPushToImmich,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
internal fun DesktopMessageActionsMenu(
    expanded: Boolean,
    isPinned: Boolean,
    isStarred: Boolean,
    onDismiss: () -> Unit,
    onReply: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onCopy: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleStar: () -> Unit,
    onForward: () -> Unit,
    onShowInfo: () -> Unit,
    onPushToImmich: (() -> Unit)? = null,
    onDelete: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        DropdownMenuItem(
            text = { Text("Reply") },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
                onDismiss()
                onReply()
            },
        )
        if (onEdit != null) {
            DropdownMenuItem(
                text = { Text("Edit") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onEdit()
                },
            )
        }
        DropdownMenuItem(
            text = { Text("Copy") },
            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
                onDismiss()
                onCopy()
            },
        )
        DropdownMenuItem(
            text = { Text("Forward") },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Forward, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
                onDismiss()
                onForward()
            },
        )
        DropdownMenuItem(
            text = { Text("Message Info") },
            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
                onDismiss()
                onShowInfo()
            },
        )
        DropdownMenuItem(
            text = { Text(if (isPinned) "Unpin" else "Pin") },
            leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
                onDismiss()
                onTogglePin()
            },
        )
        DropdownMenuItem(
            text = { Text(if (isStarred) "Unstar" else "Star") },
            leadingIcon = { Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
                onDismiss()
                onToggleStar()
            },
        )
        if (onPushToImmich != null) {
            DropdownMenuItem(
                text = { Text("Push to Immich") },
                leadingIcon = { Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onPushToImmich()
                },
            )
        }
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
            leadingIcon = {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
            },
            onClick = {
                onDismiss()
                onDelete()
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopEmojiReactionTrigger(
    visible: Boolean,
    expanded: Boolean,
    alignStart: Boolean,
    onTogglePicker: () -> Unit,
    onDismissPicker: () -> Unit,
    onReact: (String) -> Unit,
) {
    val density = LocalDensity.current
    var showMoreEmojis by remember(expanded) { mutableStateOf(false) }

    Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
        Surface(
            onClick = onTogglePicker,
            enabled = visible,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 2.dp,
            modifier =
                Modifier
                    .size(28.dp)
                    .graphicsLayer { alpha = if (visible) 1f else 0f },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Outlined.Mood,
                    contentDescription = "Add reaction",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
        if (expanded) {
            val verticalOffsetPx = with(density) { (if (showMoreEmojis) 128.dp else 50.dp).roundToPx() }
            Popup(
                alignment = if (alignStart) Alignment.TopStart else Alignment.TopEnd,
                offset = IntOffset(0, -verticalOffsetPx),
                onDismissRequest = onDismissPicker,
                properties = PopupProperties(focusable = true),
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 6.dp,
                    modifier = Modifier.widthIn(max = 280.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            QUICK_EMOJIS.forEach { emoji ->
                                Box(
                                    modifier =
                                        Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .clickable { onReact(emoji) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(emoji, fontSize = 20.sp)
                                }
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .clickable { showMoreEmojis = !showMoreEmojis },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = "More reactions",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        if (showMoreEmojis) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                EXTRA_REACTION_EMOJIS.forEach { emoji ->
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .clickable { onReact(emoji) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(emoji, fontSize = 20.sp)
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
