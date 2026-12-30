package dev.zophop.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.chat.widgets.parseChatPayloadCached
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.desktop.widgets.DesktopWidgetRegistry
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pPeerConfig
import java.io.File

@Immutable
internal data class DesktopChatTimelineState(
    val activeChatId: String,
    val peer: P2pPeerConfig?,
    val peerName: String,
    val localIdentity: P2pIdentity?,
    val localPeerId: String,
    val reversedTimelineItems: List<DesktopTimelineItem>,
    val reactionsByMessageId: Map<String, List<ChatReactionEntity>>,
    val messagesById: Map<String, ChatMessageEntity>,
    val liveSessions: Map<String, DesktopLiveLocationSession>,
    val hasImmichConfig: Boolean,
    val canSend: Boolean,
    val canSyncMedia: Boolean,
    val canViewLocation: Boolean,
    val palette: DesktopChatPalette,
    val isDark: Boolean,
    val isPeerTyping: Boolean,
    val highlightedMessageId: String?,
    val showMessageSearch: Boolean,
    val messageSearchQuery: String,
    val use24Hour: Boolean,
    val enableSmartChatActions: Boolean,
    val hasMoreHistory: Boolean,
    val canShowLess: Boolean,
    val remainingOlderCount: Int,
    val companionIsLoadingOlder: Boolean,
    val showScrollToBottom: Boolean,
    val unreadCountBelow: Int,
)

@Stable
internal interface DesktopChatTimelineHost {
    val container: DesktopAppContainer
    val listState: LazyListState

    fun onNotice(notice: String)

    fun onCopyText(text: String, notice: String)

    fun onScrollToQuotedMessage(messageId: String)

    fun onReply(message: ChatMessageEntity)

    fun onStartEdit(message: ChatMessageEntity)

    fun onToggleChecklistItem(message: ChatMessageEntity, lineIndex: Int)

    fun onReact(message: ChatMessageEntity, emoji: String)

    fun onTogglePin(message: ChatMessageEntity)

    fun onToggleStar(message: ChatMessageEntity)

    fun onForward(message: ChatMessageEntity)

    fun onShowInfo(message: ChatMessageEntity)

    fun onDeleteMessages(messages: List<ChatMessageEntity>)

    fun onRetryMessage(message: ChatMessageEntity)

    fun onOpenPhotoViewer(items: List<Pair<ChatMessageEntity, ChatRichPayload>>, index: Int)

    fun onOpenVideoPlayer(payload: ChatRichPayload, caption: String)

    fun onOpenLocationMap(message: ChatMessageEntity, payload: ChatRichPayload)

    fun onStopLiveSharing(sessionId: String)

    fun onCallBack(isVideo: Boolean)

    fun onPushToImmich(items: List<Triple<ChatMessageEntity, ChatRichPayload, File>>)

    fun onShowMoreHistory()

    fun onShowLessHistory()

    fun onScrollToBottomClick()
}

@Composable
internal fun DesktopChatTimelineSection(
    state: DesktopChatTimelineState,
    host: DesktopChatTimelineHost,
    modifier: Modifier = Modifier,
) {
    val listState = host.listState

    Box(modifier = modifier) {
        val isListScrolling by remember(listState) { derivedStateOf { listState.isScrollInProgress } }
        CompositionLocalProvider(LocalDesktopListScrolling provides isListScrolling) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize().graphicsLayer().padding(horizontal = 24.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
            ) {
                if (state.isPeerTyping) {
                    item(
                        key = "peer_typing_bubble",
                        contentType = "typing_bubble",
                    ) {
                        DesktopTypingIndicatorBubble(
                            palette = state.palette,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                        )
                    }
                }
                itemsIndexed(
                    items = state.reversedTimelineItems,
                    key = { _, item -> item.stableKey },
                    contentType = { _, item ->
                        when (item) {
                            is DesktopTimelineItem.UnreadDivider -> "unread_divider"
                            is DesktopTimelineItem.PhotoAlbum -> "album_${item.items.size.coerceAtMost(4)}"
                            is DesktopTimelineItem.Single -> {
                                val msg = item.message
                                val payload = parseChatPayloadCached(msg.payloadJson)
                                DesktopWidgetRegistry.default.resolve(msg, payload)?.contentType
                                    ?: "msg_${msg.messageType}_${msg.direction}"
                            }
                        }
                    },
                ) { idx, item ->
                    when (item) {
                        is DesktopTimelineItem.UnreadDivider ->
                            DesktopUnreadDividerBanner(palette = state.palette)
                        is DesktopTimelineItem.PhotoAlbum ->
                            DesktopTimelineAlbumRow(
                                item = item,
                                olderItem = state.reversedTimelineItems.getOrNull(idx + 1),
                                state = state,
                                host = host,
                            )
                        is DesktopTimelineItem.Single ->
                            DesktopTimelineSingleRow(
                                msg = item.message,
                                olderItem = state.reversedTimelineItems.getOrNull(idx + 1),
                                state = state,
                                host = host,
                            )
                    }
                }
                if (state.hasMoreHistory || state.canShowLess) {
                    item(key = "history_controls", contentType = "history_controls") {
                        DesktopHistoryControlsRow(
                            hasMoreHistory = state.hasMoreHistory,
                            canShowLess = state.canShowLess,
                            remainingOlderCount = state.remainingOlderCount,
                            isLoadingFromPhone = state.companionIsLoadingOlder,
                            onShowMore = host::onShowMoreHistory,
                            onShowLess = host::onShowLessHistory,
                        )
                    }
                }
                item(key = "e2e_notice", contentType = "e2e_notice") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    if (state.peer != null) Icons.Default.Lock else Icons.Default.AccountTree,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    if (state.peer != null) {
                                        "Messages and calls are end-to-end mTLS encrypted."
                                    } else {
                                        "Saved locally by Message Sink workflow."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        DesktopScrollStickyDateOverlay(
            chatId = state.activeChatId,
            listState = listState,
            reversedTimelineItems = state.reversedTimelineItems,
            hasTypingBubble = state.isPeerTyping,
            palette = state.palette,
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp),
        )

        DesktopScrollToBottomButton(
            visible = state.showScrollToBottom,
            unreadCount = state.unreadCountBelow,
            palette = state.palette,
            onClick = host::onScrollToBottomClick,
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 14.dp),
        )
    }
}

@Composable
private fun DesktopTimelineAlbumRow(
    item: DesktopTimelineItem.PhotoAlbum,
    olderItem: DesktopTimelineItem?,
    state: DesktopChatTimelineState,
    host: DesktopChatTimelineHost,
) {
    val olderMsg = olderItem?.anchorMessage
    val leadMsg = item.leadMessage
    val showDateHeader = olderMsg == null || !isSameDesktopCalendarDay(olderMsg.timestamp, leadMsg.timestamp)
    val isFirstInGroup =
        showDateHeader ||
            olderMsg.direction != leadMsg.direction ||
            !olderMsg.sender.equals(leadMsg.sender, ignoreCase = true)
    val albumReactions =
        remember(item.messageIds, state.reactionsByMessageId) {
            item.messageIds.flatMap { state.reactionsByMessageId[it].orEmpty() }
        }
    Column {
        if (showDateHeader) {
            DesktopDateSeparator(timestamp = leadMsg.timestamp, palette = state.palette)
        } else {
            Spacer(Modifier.height(if (isFirstInGroup) 8.dp else 2.dp))
        }
        DesktopPhotoAlbumBubble(
            container = host.container,
            album = item,
            reactions = albumReactions,
            selfPeerId = state.localPeerId,
            messagesById = state.messagesById,
            palette = state.palette,
            isDark = state.isDark,
            isFirstInGroup = isFirstInGroup,
            isHighlighted = item.messageIds.any { it == state.highlightedMessageId },
            use24Hour = state.use24Hour,
            onTileClick = { tileIndex -> host.onOpenPhotoViewer(item.items, tileIndex) },
            onScrollToQuotedMessage = host::onScrollToQuotedMessage,
            onReply = { host.onReply(item.anchorMessage) },
            onCopy = {
                val text =
                    item.items.joinToString("\n\n") { (m, _) ->
                        ChatRichContentFormatter.formatPreview(m.messageType, m.body, m.payloadJson)
                    }
                host.onCopyText(text, "Album details copied")
            },
            onReact = { emoji ->
                if (state.canSend) {
                    host.onReact(item.anchorMessage, emoji)
                } else {
                    host.onNotice("Read-only companion • Reactions disabled on linked phone")
                }
            },
            onTogglePin = {
                if (state.canSend) {
                    host.onTogglePin(item.anchorMessage)
                } else {
                    host.onNotice("Read-only companion • Pinning disabled on linked phone")
                }
            },
            onToggleStar = {
                if (state.canSend) {
                    host.onToggleStar(item.anchorMessage)
                } else {
                    host.onNotice("Read-only companion • Starring disabled on linked phone")
                }
            },
            onForward = { host.onForward(item.anchorMessage) },
            onShowInfo = { host.onShowInfo(item.anchorMessage) },
            onPushToImmich =
                if (state.hasImmichConfig) {
                    val pushable =
                        item.items.mapNotNull { (m, p) ->
                            val f =
                                p.mediaId.takeIf { it.isNotBlank() }?.let {
                                    host.container.resolveMediaFile(it, p.fileName)
                                }?.takeIf { it.exists() }
                            if (f != null) Triple(m, p, f) else null
                        }
                    if (pushable.isEmpty()) {
                        null
                    } else { { host.onPushToImmich(pushable) } }
                } else {
                    null
                },
            onDelete = {
                if (state.canSend) {
                    host.onDeleteMessages(item.items.map { it.first })
                } else {
                    host.onNotice("Read-only companion • Deleting disabled on linked phone")
                }
            },
            onRetry = host::onRetryMessage,
        )
    }
}

@Composable
private fun DesktopTimelineSingleRow(
    msg: ChatMessageEntity,
    olderItem: DesktopTimelineItem?,
    state: DesktopChatTimelineState,
    host: DesktopChatTimelineHost,
) {
    val olderMsg = olderItem?.anchorMessage
    val showDateHeader = olderMsg == null || !isSameDesktopCalendarDay(olderMsg.timestamp, msg.timestamp)
    val isFirstInGroup =
        showDateHeader ||
            olderMsg.direction != msg.direction ||
            !olderMsg.sender.equals(msg.sender, ignoreCase = true)
    val msgReactions = state.reactionsByMessageId[msg.id].orEmpty()
    val parsedPayload =
        remember(msg.id, msg.payloadJson) {
            parseChatPayloadCached(msg.payloadJson)
        }
    Column {
        if (showDateHeader) {
            DesktopDateSeparator(timestamp = msg.timestamp, palette = state.palette)
        } else {
            Spacer(Modifier.height(if (isFirstInGroup) 8.dp else 2.dp))
        }
        DesktopMessageBubble(
            container = host.container,
            msg = msg,
            parsedPayload = parsedPayload,
            liveSession =
                parsedPayload
                    ?.liveSessionId
                    ?.takeIf { it.isNotBlank() }
                    ?.let { state.liveSessions[it] },
            markerTitle =
                if (msg.direction == ChatDirection.OUTGOING) {
                    state.localIdentity?.deviceName.orEmpty().ifBlank { "You" }
                } else {
                    state.peerName
                },
            markerAvatarUri =
                if (msg.direction == ChatDirection.OUTGOING) {
                    state.localIdentity?.avatarUri.orEmpty()
                } else {
                    state.peer?.avatarUri.orEmpty()
                },
            reactions = msgReactions,
            selfPeerId = state.localPeerId,
            messagesById = state.messagesById,
            palette = state.palette,
            isDark = state.isDark,
            isFirstInGroup = isFirstInGroup,
            isHighlighted = msg.id == state.highlightedMessageId,
            highlightQuery = if (state.showMessageSearch) state.messageSearchQuery else "",
            use24Hour = state.use24Hour,
            enableSmartChatActions = state.enableSmartChatActions,
            canSyncMedia = state.canSyncMedia,
            canViewLocation = state.canViewLocation,
            onOpenPhotoViewer = {
                if (parsedPayload != null) {
                    host.onOpenPhotoViewer(listOf(msg to parsedPayload), 0)
                }
            },
            onOpenVideoPlayer =
                parsedPayload?.let { vp ->
                    { host.onOpenVideoPlayer(vp, msg.body) }
                },
            onOpenLocationMap = {
                if (!state.canViewLocation) {
                    host.onNotice("Location viewing is disabled on your linked phone")
                } else if (parsedPayload != null) {
                    host.onOpenLocationMap(msg, parsedPayload)
                }
            },
            onStopLiveSharing = {
                parsedPayload?.liveSessionId?.takeIf { it.isNotBlank() }?.let(host::onStopLiveSharing)
            },
            onCallBack = host::onCallBack,
            onNotice = host::onNotice,
            onScrollToQuotedMessage = host::onScrollToQuotedMessage,
            onReply = { host.onReply(msg) },
            onEdit =
                if (state.peer != null &&
                    state.canSend &&
                    msg.direction == ChatDirection.OUTGOING &&
                    !msg.isDeleted &&
                    msg.messageType.equals(ChatMessageType.TEXT, ignoreCase = true) &&
                    !isDesktopWorkflowMessage(msg)
                ) {
                    { host.onStartEdit(msg) }
                } else {
                    null
                },
            onToggleChecklistItem =
                if (state.canSend &&
                    !msg.isDeleted &&
                    msg.messageType.equals(ChatMessageType.TEXT, ignoreCase = true) &&
                    !isDesktopWorkflowMessage(msg)
                ) {
                    host::onToggleChecklistItem
                } else {
                    null
                },
            onCopy = {
                host.onCopyText(formatDesktopMessagePreview(msg), "Message copied")
            },
            onReact = { emoji ->
                if (state.canSend) {
                    host.onReact(msg, emoji)
                } else {
                    host.onNotice("Read-only companion • Reactions disabled on linked phone")
                }
            },
            onTogglePin = {
                if (state.canSend) {
                    host.onTogglePin(msg)
                } else {
                    host.onNotice("Read-only companion • Pinning disabled on linked phone")
                }
            },
            onToggleStar = {
                if (state.canSend) {
                    host.onToggleStar(msg)
                } else {
                    host.onNotice("Read-only companion • Starring disabled on linked phone")
                }
            },
            onForward = { host.onForward(msg) },
            onShowInfo = { host.onShowInfo(msg) },
            onPushToImmich =
                if (state.hasImmichConfig) {
                    val isPhotoOrVideo =
                        msg.messageType.equals(ChatMessageType.PHOTO, ignoreCase = true) ||
                            msg.messageType.equals(ChatMessageType.VIDEO, ignoreCase = true)
                    val localFile =
                        if (isPhotoOrVideo && parsedPayload != null && parsedPayload.mediaId.isNotBlank()) {
                            host.container.resolveMediaFile(parsedPayload.mediaId, parsedPayload.fileName)?.takeIf { it.exists() }
                        } else {
                            null
                        }
                    if (localFile != null && parsedPayload != null) {
                        { host.onPushToImmich(listOf(Triple(msg, parsedPayload, localFile))) }
                    } else {
                        null
                    }
                } else {
                    null
                },
            onDelete = {
                if (state.canSend) {
                    host.onDeleteMessages(listOf(msg))
                } else {
                    host.onNotice("Read-only companion • Deleting disabled on linked phone")
                }
            },
            onRetry = { host.onRetryMessage(msg) },
        )
    }
}
