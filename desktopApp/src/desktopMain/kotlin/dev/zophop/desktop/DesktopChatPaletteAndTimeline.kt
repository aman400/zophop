package dev.zophop.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import java.util.Collections
import kotlin.math.abs

internal val BUBBLE_TAIL_WIDTH = 7.dp
private val BUBBLE_TAIL_HEIGHT = 11.dp
private val BUBBLE_CORNER_RADIUS = 11.dp
private const val PHOTO_CLUB_WINDOW_MS = 120_000L

internal data class DesktopChatPalette(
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
internal fun rememberDesktopChatPalette(isDark: Boolean): DesktopChatPalette {
    val cs = MaterialTheme.colorScheme
    return remember(isDark, cs) {
        DesktopChatPalette(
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
}

internal fun resolveDesktopBubbleShape(
    isOutgoing: Boolean,
    isFirstInGroup: Boolean,
): Shape = dev.zophop.core.ui.chat.widgets.resolveBubbleShape(isOutgoing = isOutgoing, isFirstInGroup = isFirstInGroup)

internal sealed interface DesktopTimelineItem {
    val stableKey: String
    val anchorMessage: ChatMessageEntity
    val leadMessage: ChatMessageEntity
    val messageIds: Set<String>

    data class Single(
        val message: ChatMessageEntity,
    ) : DesktopTimelineItem {
        override val stableKey: String = message.id
        override val anchorMessage: ChatMessageEntity = message
        override val leadMessage: ChatMessageEntity = message
        override val messageIds: Set<String> = setOf(message.id)
    }

    data class PhotoAlbum(
        val items: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    ) : DesktopTimelineItem {
        override val leadMessage: ChatMessageEntity = items.first().first
        override val anchorMessage: ChatMessageEntity = items.last().first
        override val stableKey: String = "album_${leadMessage.id}"
        override val messageIds: Set<String> = items.mapTo(mutableSetOf()) { it.first.id }
    }

    data class UnreadDivider(
        val firstUnreadMessage: ChatMessageEntity,
    ) : DesktopTimelineItem {
        override val stableKey: String = "unread_divider_${firstUnreadMessage.id}"
        override val anchorMessage: ChatMessageEntity = firstUnreadMessage
        override val leadMessage: ChatMessageEntity = firstUnreadMessage
        override val messageIds: Set<String> = emptySet()
    }
}

internal fun isDesktopWorkflowMessage(message: ChatMessageEntity): Boolean =
    message.workflowId.isNotBlank() ||
        message.workflowName.isNotBlank() ||
        message.executionId.isNotBlank() ||
        message.sourceType.equals("WORKFLOW", ignoreCase = true)

private fun canClubPhotos(
    prevMsg: ChatMessageEntity,
    prevPayload: ChatRichPayload,
    currMsg: ChatMessageEntity,
    currPayload: ChatRichPayload,
): Boolean {
    val sameSenderAndDir =
        prevMsg.direction == currMsg.direction &&
            prevMsg.sender.equals(currMsg.sender, ignoreCase = true)
    val sameDayAndNotWorkflow =
        isSameDesktopCalendarDay(prevMsg.timestamp, currMsg.timestamp) &&
            !isDesktopWorkflowMessage(prevMsg) &&
            !isDesktopWorkflowMessage(currMsg)
    val prevAlbumId = prevPayload.albumId.trim()
    val currAlbumId = currPayload.albumId.trim()
    val sameExplicitAlbum = prevAlbumId.isNotBlank() && prevAlbumId == currAlbumId
    val withinAutoWindow =
        prevAlbumId.isBlank() &&
            currAlbumId.isBlank() &&
            abs(currMsg.timestamp - prevMsg.timestamp) <= PHOTO_CLUB_WINDOW_MS
    val replyCompatible = currMsg.replyToMessageId.isBlank() || sameExplicitAlbum
    return sameSenderAndDir && sameDayAndNotWorkflow && replyCompatible && (sameExplicitAlbum || withinAutoWindow)
}

private const val MAX_PARSED_DESKTOP_PAYLOAD_CACHE = 256
private val parsedDesktopPayloadCache: MutableMap<String, ChatRichPayload?> =
    Collections.synchronizedMap(
        object : LinkedHashMap<String, ChatRichPayload?>(MAX_PARSED_DESKTOP_PAYLOAD_CACHE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChatRichPayload?>?): Boolean =
                size > MAX_PARSED_DESKTOP_PAYLOAD_CACHE
        },
    )

internal fun parseDesktopPayloadCached(payloadJson: String): ChatRichPayload? {
    if (payloadJson.isBlank()) return null
    parsedDesktopPayloadCache[payloadJson]?.let { return it }
    val parsed = ChatRichContentCodec.parsePayload(payloadJson)
    if (parsed != null) {
        parsedDesktopPayloadCache[payloadJson] = parsed
    }
    return parsed
}

internal fun buildDesktopTimelineItems(messages: List<ChatMessageEntity>): List<DesktopTimelineItem> {
    if (messages.isEmpty()) return emptyList()
    val uniqueMessages = messages.distinctBy { it.id }
    val result = mutableListOf<DesktopTimelineItem>()
    val pendingAlbum = mutableListOf<Pair<ChatMessageEntity, ChatRichPayload>>()
    val firstUnreadIncoming = uniqueMessages.firstOrNull { !it.isRead && it.direction == ChatDirection.INCOMING }

    fun flushPendingAlbum() {
        if (pendingAlbum.size >= 2) {
            result += DesktopTimelineItem.PhotoAlbum(pendingAlbum.toList())
        } else if (pendingAlbum.size == 1) {
            result += DesktopTimelineItem.Single(pendingAlbum.first().first)
        }
        pendingAlbum.clear()
    }

    for (msg in uniqueMessages) {
        if (firstUnreadIncoming != null && msg.id == firstUnreadIncoming.id) {
            flushPendingAlbum()
            result += DesktopTimelineItem.UnreadDivider(firstUnreadIncoming)
        }
        val photoPayload =
            if (!msg.isDeleted && msg.messageType.equals(ChatMessageType.PHOTO, ignoreCase = true)) {
                parseDesktopPayloadCached(msg.payloadJson)
            } else {
                null
            }
        if (photoPayload == null) {
            flushPendingAlbum()
            result += DesktopTimelineItem.Single(msg)
        } else if (pendingAlbum.isEmpty()) {
            pendingAlbum += msg to photoPayload
        } else {
            val (prevMsg, prevPayload) = pendingAlbum.last()
            if (canClubPhotos(prevMsg, prevPayload, msg, photoPayload)) {
                pendingAlbum += msg to photoPayload
            } else {
                flushPendingAlbum()
                pendingAlbum += msg to photoPayload
            }
        }
    }
    flushPendingAlbum()
    return result
}

@Composable
internal fun DesktopUnreadDividerBanner(
    palette: DesktopChatPalette,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 26.dp),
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
internal fun DesktopBubbleReplyQuote(
    sender: String,
    preview: String,
    accentColor: Color,
    bubbleColor: Color,
    textColor: Color,
    metaColor: Color,
    isDark: Boolean,
    isDeletedQuote: Boolean = false,
    onClick: () -> Unit,
) {
    val quoteBg = lerp(bubbleColor, MaterialTheme.colorScheme.surface, if (isDark) 0.25f else 0.55f)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = quoteBg,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        ) {
            Box(
                modifier = Modifier.width(3.5.dp).fillMaxHeight().background(accentColor),
            )
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = sender.ifBlank { "Message" },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text =
                        if (isDeletedQuote) {
                            preview.ifBlank { "Original message" }
                        } else {
                            ChatMarkdownParser.stripToPlainPreview(preview).ifBlank { "Original message" }
                        },
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 12.sp,
                    fontStyle = if (isDeletedQuote) FontStyle.Italic else FontStyle.Normal,
                    color = metaColor.takeIf { it != Color.Unspecified } ?: textColor.copy(alpha = 0.78f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun DesktopDeletedBubbleContent(
    isOutgoing: Boolean,
    metaColor: Color,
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
        )
    }
}

@Composable
internal fun DesktopRestrictedBubblePlaceholder(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    textColor: Color,
    metaColor: Color,
) {
    Row(
        modifier =
            Modifier
                .widthIn(min = 210.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(textColor.copy(alpha = 0.05f))
                .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = metaColor,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = metaColor,
        )
    }
}
