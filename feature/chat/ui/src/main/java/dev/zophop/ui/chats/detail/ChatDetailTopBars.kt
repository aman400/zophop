package dev.zophop.ui.chats.detail

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.feature.location.ui.LiveLocationFreshnessIcon
import dev.zophop.ui.chats.ChatAttachmentHelper
import dev.zophop.ui.chats.ChatDetailSearchTopBar
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.resolveWorkflowSourceVisual
import dev.zophop.ui.chats.shareChatText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Suppress("LongParameterList")
@Composable
internal fun ChatDetailScaffoldTopBar(
    context: Context,
    chatTitle: String,
    messageCount: Int,
    connectedDevice: ConnectedChatDevice?,
    latestWorkflowMessage: ChatMessageEntity?,
    isRefreshingDevice: Boolean,
    isRefreshingDeviceProvider: (() -> Boolean)? = null,
    isPeerTyping: Boolean = false,
    textSelectionMessage: ChatMessageEntity?,
    selectedMessages: List<ChatMessageEntity>,
    isSearchInChatActive: Boolean,
    inChatSearchQuery: String,
    inChatMatchCursor: Int,
    matchingCount: Int,
    onRefreshDeviceStatus: (() -> Unit)?,
    onOpenDeliveryPolicy: (() -> Unit)?,
    onOpenChatSettings: (() -> Unit)? = null,
    onOpenPairingSettings: (() -> Unit)? = null,
    onStartVoiceCall: (() -> Unit)? = null,
    onStartVideoCall: (() -> Unit)? = null,
    onOpenPeerProfile: () -> Unit = {},
    onOpenStarredSheet: () -> Unit = {},
    isLiveLocationActive: Boolean = false,
    isAlwaysOnLocationActive: Boolean = false,
    isLiveLocationWarning: Boolean = false,
    hasIncomingLiveLocation: Boolean = false,
    incomingLiveLocationUpdatedAtMs: Long = 0L,
    onOpenIncomingLiveLocation: (() -> Unit)? = null,
    onTogglePin: (String) -> Unit = {},
    onToggleStar: (String) -> Unit = {},
    onBack: () -> Unit,
    onDeleteChatClick: () -> Unit,
    onClearTextSelection: () -> Unit,
    onClearSelectedMessages: () -> Unit,
    onReplyMessage: ((ChatMessageEntity) -> Unit)? = null,
    onSelectTextMessage: (String) -> Unit,
    onShowMessageInfo: (ChatMessageEntity) -> Unit,
    onSaveMediaMessage: ((ChatRichPayload) -> Unit)? = null,
    onRetryMessage: (String) -> Unit,
    onCancelQueuedMessage: ((String) -> Unit)?,
    onDeleteMessages: (List<String>) -> Unit,
    onOpenSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchCursorChange: (Int) -> Unit,
    onCloseSearch: () -> Unit,
) {
    val topBarMode =
        when {
            textSelectionMessage != null -> "text_selection"
            selectedMessages.isNotEmpty() -> "selection"
            isSearchInChatActive -> "search"
            else -> "default"
        }
    AnimatedContent(
        targetState = topBarMode,
        transitionSpec = {
            (fadeIn(tween(170)) + slideInVertically(tween(170)) { -it / 5 }) togetherWith
                (fadeOut(tween(120)))
        },
        label = "ChatDetailTopBarMode",
    ) { mode ->
        when (mode) {
            "text_selection" ->
                textSelectionMessage?.let { msg ->
                    ChatTextSelectionTopBar(
                        onDone = onClearTextSelection,
                        onCopyAll = {
                            copyMessagesToClipboard(context, listOf(formatMessageCopyOrShareText(msg)))
                            onClearTextSelection()
                        },
                    )
                }
            "selection" ->
                if (selectedMessages.isNotEmpty()) {
                    ChatDetailSelectionTopBarSlot(
                        context = context,
                        selectedMessages = selectedMessages,
                        onClearSelectedMessages = onClearSelectedMessages,
                        onReplyMessage = onReplyMessage,
                        onSelectTextMessage = onSelectTextMessage,
                        onShowMessageInfo = onShowMessageInfo,
                        onSaveMediaMessage = onSaveMediaMessage,
                        onRetryMessage = onRetryMessage,
                        onCancelQueuedMessage = onCancelQueuedMessage,
                        onDeleteMessages = onDeleteMessages,
                        onTogglePin = onTogglePin,
                        onToggleStar = onToggleStar,
                    )
                }
            "search" ->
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
                    isRefreshingDeviceProvider = isRefreshingDeviceProvider,
                    isPeerTyping = isPeerTyping,
                    onRefreshDeviceStatus = onRefreshDeviceStatus,
                    onOpenDeliveryPolicy = onOpenDeliveryPolicy,
                    onOpenChatSettings = onOpenChatSettings,
                    onOpenPairingSettings = onOpenPairingSettings,
                    onStartVoiceCall = onStartVoiceCall,
                    onStartVideoCall = onStartVideoCall,
                    onOpenPeerProfile = onOpenPeerProfile,
                    onOpenStarredSheet = onOpenStarredSheet,
                    isLiveLocationActive = isLiveLocationActive,
                    isAlwaysOnLocationActive = isAlwaysOnLocationActive,
                    isLiveLocationWarning = isLiveLocationWarning,
                    hasIncomingLiveLocation = hasIncomingLiveLocation,
                    incomingLiveLocationUpdatedAtMs = incomingLiveLocationUpdatedAtMs,
                    onOpenIncomingLiveLocation = onOpenIncomingLiveLocation,
                    onOpenSearch = onOpenSearch,
                    onBack = onBack,
                    onDeleteClick = onDeleteChatClick,
                )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatTextSelectionTopBar(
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
@Composable
internal fun ChatDetailSelectionTopBarSlot(
    context: Context,
    selectedMessages: List<ChatMessageEntity>,
    onClearSelectedMessages: () -> Unit,
    onReplyMessage: ((ChatMessageEntity) -> Unit)?,
    onSelectTextMessage: (String) -> Unit,
    onShowMessageInfo: (ChatMessageEntity) -> Unit,
    onSaveMediaMessage: ((ChatRichPayload) -> Unit)?,
    onRetryMessage: (String) -> Unit,
    onCancelQueuedMessage: ((String) -> Unit)?,
    onDeleteMessages: (List<String>) -> Unit,
    onTogglePin: (String) -> Unit = {},
    onToggleStar: (String) -> Unit = {},
) {
    val single = selectedMessages.singleOrNull()
    val isSingleAudio = single?.messageType.equals(ChatMessageType.AUDIO, ignoreCase = true)

    val mediaPayloadTypes =
        setOf(
            ChatMessageType.AUDIO,
            ChatMessageType.PHOTO,
            ChatMessageType.VIDEO,
            ChatMessageType.FILE,
            ChatMessageType.CONTACT,
            ChatMessageType.LOCATION,
        )
    val singleMediaPayload =
        single
            ?.takeIf { !it.isDeleted }
            ?.let { msg ->
                val type = msg.messageType.uppercase()
                if (type in mediaPayloadTypes) {
                    ChatRichContentCodec.parsePayload(msg.payloadJson)
                } else {
                    null
                }
            }?.takeIf { it.mediaId.isNotBlank() }

    val hasNonDeleted = selectedMessages.any { !it.isDeleted }
    val hasIncompleteOrFailedFile =
        selectedMessages.any { msg ->
            !msg.isDeleted && !ChatTransferState.isMediaTransferComplete(msg)
        }
    val allowForwardAndShare = hasNonDeleted && !hasIncompleteOrFailedFile
    val hasCopyableText =
        selectedMessages.any {
            !it.isDeleted && !it.messageType.equals(ChatMessageType.AUDIO, ignoreCase = true)
        }
    ChatSelectionTopBar(
        selectedMessages = selectedMessages,
        onClearSelection = onClearSelectedMessages,
        onReply =
            if (single != null && !single.isDeleted && onReplyMessage != null) {
                { onReplyMessage(single) }
            } else {
                null
            },
        onSelectText = { single?.takeIf { !it.isDeleted }?.id?.let(onSelectTextMessage) },
        onCopy = {
            copyMessagesToClipboard(
                context,
                selectedMessages.filter { !it.isDeleted }.map(::formatMessageCopyOrShareText),
            )
            onClearSelectedMessages()
        },
        onShare = {
            val forwardableIds =
                selectedMessages
                    .filter { !it.isDeleted && ChatTransferState.isMediaTransferComplete(it) }
                    .map { it.id }
            if (!hasIncompleteOrFailedFile && forwardableIds.isNotEmpty()) {
                val intent =
                    Intent("dev.zophop.ACTION_FORWARD").apply {
                        setPackage(context.packageName)
                        putStringArrayListExtra(
                            "message_ids",
                            ArrayList(forwardableIds),
                        )
                    }
                context.startActivity(intent)
            }
            onClearSelectedMessages()
        },
        onShareExternally = {
            if (!hasIncompleteOrFailedFile) {
                if (singleMediaPayload != null && singleMediaPayload.mediaId.isNotBlank()) {
                    ChatAttachmentHelper.shareMediaFile(
                        context = context,
                        mediaId = singleMediaPayload.mediaId,
                        fileName = singleMediaPayload.fileName,
                        mimeType = singleMediaPayload.mimeType,
                    )
                } else {
                    shareChatText(
                        context,
                        selectedMessages
                            .filter { !it.isDeleted && ChatTransferState.isMediaTransferComplete(it) }
                            .joinToString("\n\n", transform = ::formatMessageCopyOrShareText),
                    )
                }
            }
            onClearSelectedMessages()
        },
        allowCopy = hasCopyableText,
        allowCopyAndShare = allowForwardAndShare,
        onSaveMedia =
            if (singleMediaPayload != null && isSingleAudio && !hasIncompleteOrFailedFile) {
                onSaveMediaMessage?.let { saveFn -> { saveFn(singleMediaPayload) } }
            } else {
                null
            },
        onMessageInfo = { selectedMessages.firstOrNull()?.let(onShowMessageInfo) },
        onRetry = { selectedMessages.firstOrNull()?.let { onRetryMessage(it.id) } },
        onCancelQueued =
            onCancelQueuedMessage?.let { cancelFn ->
                { selectedMessages.firstOrNull()?.let { cancelFn(it.id) } }
            },
        onDelete = { onDeleteMessages(selectedMessages.map { it.id }) },
        onTogglePin = onTogglePin,
        onToggleStar = onToggleStar,
    )
}

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatSelectionTopBar(
    selectedMessages: List<ChatMessageEntity>,
    onClearSelection: () -> Unit,
    onReply: (() -> Unit)? = null,
    onSelectText: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onShareExternally: () -> Unit,
    allowCopy: Boolean = true,
    allowCopyAndShare: Boolean = true,
    onSaveMedia: (() -> Unit)? = null,
    onMessageInfo: () -> Unit,
    onRetry: () -> Unit,
    onCancelQueued: (() -> Unit)? = null,
    onDelete: () -> Unit,
    onTogglePin: (String) -> Unit = {},
    onToggleStar: (String) -> Unit = {},
) {
    val singleMessage = selectedMessages.singleOrNull()
    var showOverflowMenu by remember { mutableStateOf(false) }
    val compactIconButtonModifier = Modifier.size(34.dp)
    val compactIconModifier = Modifier.size(20.dp)
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 34.dp) {
        TopAppBar(
            title = {
                Text(
                    text = "${selectedMessages.size} selected",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onClearSelection,
                    modifier = compactIconButtonModifier,
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear selection",
                        modifier = compactIconModifier,
                    )
                }
            },
            actions = {
                if (singleMessage != null && !singleMessage.isDeleted && onReply != null) {
                    IconButton(
                        onClick = onReply,
                        modifier = compactIconButtonModifier,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Reply,
                            contentDescription = "Reply to message",
                            modifier = compactIconModifier,
                        )
                    }
                }
                if (singleMessage?.isResumableOrRetryable() == true) {
                    IconButton(
                        onClick = onRetry,
                        modifier = compactIconButtonModifier,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Retry message",
                            modifier = compactIconModifier,
                        )
                    }
                }
                if (singleMessage != null && !singleMessage.isDeleted && singleMessage.body.isNotBlank()) {
                    IconButton(
                        onClick = onSelectText,
                        modifier = compactIconButtonModifier,
                    ) {
                        Icon(
                            imageVector = Icons.Default.SelectAll,
                            contentDescription = "Select text",
                            modifier = compactIconModifier,
                        )
                    }
                }
                if (onSaveMedia != null) {
                    IconButton(
                        onClick = onSaveMedia,
                        modifier = compactIconButtonModifier,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Save to Downloads",
                            modifier = compactIconModifier,
                        )
                    }
                }
                if (allowCopyAndShare) {
                    IconButton(
                        onClick = onShare,
                        modifier = compactIconButtonModifier,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Reply,
                            contentDescription = "Forward message",
                            modifier = compactIconModifier.graphicsLayer { scaleX = -1f },
                        )
                    }
                }
                if (allowCopyAndShare && allowCopy) {
                    IconButton(
                        onClick = onCopy,
                        modifier = compactIconButtonModifier,
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy message",
                            modifier = compactIconModifier,
                        )
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = compactIconButtonModifier,
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete message",
                        modifier = compactIconModifier,
                    )
                }
                IconButton(
                    onClick = { showOverflowMenu = true },
                    modifier = compactIconButtonModifier,
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More message actions",
                        modifier = compactIconModifier,
                    )
                }
                ChatSelectionOverflowMenu(
                    expanded = showOverflowMenu,
                    onDismiss = { showOverflowMenu = false },
                    singleMessage = singleMessage,
                    allowCopyAndShare = allowCopyAndShare,
                    onTogglePin = onTogglePin,
                    onToggleStar = onToggleStar,
                    onShareExternally = onShareExternally,
                    onSaveMedia = onSaveMedia,
                    onMessageInfo = onMessageInfo,
                    onCancelQueued = onCancelQueued,
                )
            },
            colors =
                TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChatSelectionOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    singleMessage: ChatMessageEntity?,
    allowCopyAndShare: Boolean,
    onTogglePin: (String) -> Unit,
    onToggleStar: (String) -> Unit,
    onShareExternally: () -> Unit,
    onSaveMedia: (() -> Unit)?,
    onMessageInfo: () -> Unit,
    onCancelQueued: (() -> Unit)?,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        if (singleMessage != null && !singleMessage.isDeleted) {
            DropdownMenuItem(
                text = { Text(if (singleMessage.isPinned) "Unpin message" else "Pin message") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = null,
                        tint =
                            if (singleMessage.isPinned) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                    )
                },
                onClick = {
                    onDismiss()
                    onTogglePin(singleMessage.id)
                },
            )
            DropdownMenuItem(
                text = { Text(if (singleMessage.isStarred) "Unstar message" else "Star message") },
                leadingIcon = {
                    Icon(
                        imageVector = if (singleMessage.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = null,
                        tint = if (singleMessage.isStarred) Color(0xFFEAB308) else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = {
                    onDismiss()
                    onToggleStar(singleMessage.id)
                },
            )
        }
        if (allowCopyAndShare) {
            DropdownMenuItem(
                text = { Text("Share via external app") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = {
                    onDismiss()
                    onShareExternally()
                },
            )
        }
        if (onSaveMedia != null) {
            DropdownMenuItem(
                text = { Text("Save to Downloads") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                    )
                },
                onClick = {
                    onDismiss()
                    onSaveMedia()
                },
            )
        }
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
                    onDismiss()
                    onMessageInfo()
                },
            )
            if (singleMessage.isCancellableTransfer() && onCancelQueued != null) {
                val cancelLabel =
                    if (singleMessage.direction == ChatDirection.OUTGOING &&
                        singleMessage.deliveryStatus == ChatDeliveryStatus.QUEUED
                    ) {
                        "Stop auto-retry"
                    } else {
                        "Cancel transfer"
                    }
                DropdownMenuItem(
                    text = { Text(cancelLabel) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        onDismiss()
                        onCancelQueued()
                    },
                )
            }
        }
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatDetailTopBar(
    chatTitle: String,
    messageCount: Int,
    connectedDevice: ConnectedChatDevice?,
    latestWorkflowMessage: ChatMessageEntity?,
    isRefreshingDevice: Boolean,
    isRefreshingDeviceProvider: (() -> Boolean)? = null,
    isPeerTyping: Boolean = false,
    onRefreshDeviceStatus: (() -> Unit)?,
    onOpenDeliveryPolicy: (() -> Unit)?,
    onOpenChatSettings: (() -> Unit)? = null,
    onOpenPairingSettings: (() -> Unit)? = null,
    onStartVoiceCall: (() -> Unit)? = null,
    onStartVideoCall: (() -> Unit)? = null,
    onOpenPeerProfile: () -> Unit = {},
    onOpenStarredSheet: () -> Unit = {},
    isLiveLocationActive: Boolean = false,
    isAlwaysOnLocationActive: Boolean = false,
    isLiveLocationWarning: Boolean = false,
    hasIncomingLiveLocation: Boolean = false,
    incomingLiveLocationUpdatedAtMs: Long = 0L,
    onOpenIncomingLiveLocation: (() -> Unit)? = null,
    onOpenSearch: () -> Unit,
    onBack: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val context = LocalContext.current
    val initials = remember(chatTitle) { computeDetailInitials(chatTitle) }
    val peerAvatarUri = connectedDevice?.peer?.avatarUri.orEmpty()
    val peerId = connectedDevice?.peer?.peerId.orEmpty()
    val initialAvatarBitmap =
        remember(peerAvatarUri, peerId, chatTitle) {
            PeerProfileImageStore
                .getCachedBitmapForPeer(
                    pathOrUri = peerAvatarUri,
                    peerId = peerId,
                    name = chatTitle,
                    maxDimPx = 128,
                )?.asImageBitmap()
        }
    val avatarBitmap by produceState<ImageBitmap?>(
        initialValue = initialAvatarBitmap,
        peerAvatarUri,
        peerId,
        chatTitle,
    ) {
        value =
            withContext(Dispatchers.IO) {
                val path =
                    PeerProfileImageStore.resolvePeerImagePath(
                        context = context,
                        pathOrUri = peerAvatarUri,
                        peerId = peerId,
                        name = chatTitle,
                    )
                if (path.isNotBlank()) {
                    PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 128)?.asImageBitmap()
                } else {
                    null
                }
            }
    }
    val workflowVisual =
        remember(connectedDevice, latestWorkflowMessage) {
            if (connectedDevice == null && latestWorkflowMessage != null) {
                resolveWorkflowSourceVisual(latestWorkflowMessage.sourceType)
            } else {
                null
            }
        }

    var showOverflowMenu by remember { mutableStateOf(false) }
    val effectiveIsRefreshing =
        connectedDevice != null && (isRefreshingDeviceProvider?.invoke() ?: isRefreshingDevice)

    Column(modifier = Modifier.fillMaxWidth()) {
        TopAppBar(
            title = {
                Row(
                    modifier =
                        Modifier
                            .clip(MaterialTheme.shapes.large)
                            .clickable { onOpenPeerProfile() }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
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
                                val currentAvatar = avatarBitmap
                                if (currentAvatar != null) {
                                    Image(
                                        bitmap = currentAvatar,
                                        contentDescription = chatTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Text(
                                        text = initials,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = connectedDevice?.isOnline == true,
                            enter = scaleIn(spring(dampingRatio = 0.65f)) + fadeIn(),
                            exit = scaleOut() + fadeOut(),
                            modifier = Modifier.align(Alignment.BottomEnd),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .padding(1.5.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = isLiveLocationActive || isLiveLocationWarning,
                            enter = scaleIn(spring(dampingRatio = 0.65f)) + fadeIn(),
                            exit = scaleOut() + fadeOut(),
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .testTag("chat_detail_avatar_location_badge"),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .padding(1.5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isLiveLocationWarning -> MaterialTheme.colorScheme.error
                                                isAlwaysOnLocationActive -> MaterialTheme.colorScheme.secondary
                                                else -> MaterialTheme.colorScheme.primary
                                            },
                                        ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription =
                                        when {
                                            isLiveLocationWarning -> "Location sharing paused"
                                            isAlwaysOnLocationActive -> "Always-On location active"
                                            else -> "Live location active"
                                        },
                                    tint =
                                        when {
                                            isLiveLocationWarning -> MaterialTheme.colorScheme.onError
                                            isAlwaysOnLocationActive -> MaterialTheme.colorScheme.onSecondary
                                            else -> MaterialTheme.colorScheme.onPrimary
                                        },
                                    modifier = Modifier.size(8.dp),
                                )
                            }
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
                                isPeerTyping && connectedDevice != null -> "typing..."
                                connectedDevice != null ->
                                    buildString {
                                        append(if (connectedDevice.isOnline) "online" else "paired")
                                        if (connectedDevice.endpointLabel.isNotBlank()) {
                                            append(" • ")
                                            append(connectedDevice.endpointLabel)
                                        }
                                        when {
                                            isLiveLocationWarning -> append(" • Location paused")
                                            isAlwaysOnLocationActive -> append(" • Always-On")
                                            isLiveLocationActive -> append(" • Live")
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
                        val subtitleColor by
                            animateColorAsState(
                                targetValue =
                                    when {
                                        isPeerTyping || connectedDevice?.isOnline == true -> MaterialTheme.colorScheme.primary
                                        workflowVisual != null -> workflowVisual.accentColor
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                animationSpec = tween(220),
                                label = "TopBarSubtitleColor",
                            )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = subtitleColor,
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
                if (hasIncomingLiveLocation && onOpenIncomingLiveLocation != null) {
                    IconButton(
                        onClick = onOpenIncomingLiveLocation,
                        modifier = Modifier.testTag("chat_detail_live_location_button"),
                    ) {
                        LiveLocationFreshnessIcon(
                            updatedAtMs = incomingLiveLocationUpdatedAtMs,
                            containerHeight = 26.dp,
                            iconSize = 22.dp,
                        )
                    }
                }
                if (connectedDevice != null && onStartVideoCall != null) {
                    IconButton(onClick = onStartVideoCall) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = "Video call",
                        )
                    }
                }
                if (connectedDevice != null && onStartVoiceCall != null) {
                    IconButton(onClick = onStartVoiceCall) {
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = "Voice call",
                        )
                    }
                }
                Box {
                    IconButton(onClick = { showOverflowMenu = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Chat options",
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                    ) {
                        if (connectedDevice != null && onRefreshDeviceStatus != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (effectiveIsRefreshing) {
                                            "Checking connection…"
                                        } else {
                                            "Check device connection"
                                        },
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = null,
                                    )
                                },
                                enabled = !effectiveIsRefreshing,
                                onClick = {
                                    showOverflowMenu = false
                                    onRefreshDeviceStatus()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Search in chat") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onOpenSearch()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Starred messages") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = Color(0xFFEAB308),
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onOpenStarredSheet()
                            },
                        )
                        if (connectedDevice != null && onOpenDeliveryPolicy != null) {
                            DropdownMenuItem(
                                text = { Text("Queue & precondition rules") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onOpenDeliveryPolicy()
                                },
                            )
                        }
                        if (onOpenPairingSettings != null) {
                            DropdownMenuItem(
                                text = { Text("Pairing settings") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onOpenPairingSettings()
                                },
                            )
                        } else if (onOpenChatSettings != null) {
                            DropdownMenuItem(
                                text = { Text("Chat settings") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onOpenChatSettings()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Delete conversation",
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onDeleteClick()
                            },
                        )
                    }
                }
            },
            colors =
                TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
        )
        androidx.compose.animation.AnimatedVisibility(
            visible = effectiveIsRefreshing,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            LinearProgressIndicator(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .testTag("chat_detail_refresh_loader"),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}
