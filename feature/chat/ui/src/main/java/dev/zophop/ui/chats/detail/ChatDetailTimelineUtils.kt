package dev.zophop.ui.chats.detail

import android.content.Context
import dev.zophop.core.ui.formatClockTime
import dev.zophop.core.ui.formatWithCachedPattern
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.copyTextToClipboard
import dev.zophop.ui.chats.isWorkflowMessage
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

internal const val PHOTO_CLUB_WINDOW_MS = 120_000L

private const val MAX_PARSED_PAYLOAD_CACHE = 256
private val parsedPayloadCache: MutableMap<String, ChatRichPayload?> =
    java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, ChatRichPayload?>(MAX_PARSED_PAYLOAD_CACHE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChatRichPayload?>?): Boolean =
                size > MAX_PARSED_PAYLOAD_CACHE
        },
    )

internal fun parsePayloadCached(payloadJson: String): ChatRichPayload? {
    if (payloadJson.isBlank()) return null
    parsedPayloadCache[payloadJson]?.let { return it }
    val parsed = ChatRichContentCodec.parsePayload(payloadJson)
    if (parsed != null) {
        parsedPayloadCache[payloadJson] = parsed
    }
    return parsed
}

internal class RefHolder<T>(
    var value: T,
)

internal sealed interface ChatTimelineItem {
    val stableKey: String
    val anchorMessage: ChatMessageEntity
    val leadMessage: ChatMessageEntity
    val messageIds: Set<String>

    data class Single(
        val message: ChatMessageEntity,
    ) : ChatTimelineItem {
        override val stableKey: String = message.id
        override val anchorMessage: ChatMessageEntity = message
        override val leadMessage: ChatMessageEntity = message
        override val messageIds: Set<String> = setOf(message.id)
    }

    data class PhotoAlbum(
        val items: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    ) : ChatTimelineItem {
        override val leadMessage: ChatMessageEntity = items.first().first
        override val anchorMessage: ChatMessageEntity = items.last().first
        override val stableKey: String = "album_${leadMessage.id}"
        override val messageIds: Set<String> = items.mapTo(mutableSetOf()) { it.first.id }
    }

    data class UnreadDivider(
        val firstUnreadMessage: ChatMessageEntity,
    ) : ChatTimelineItem {
        override val stableKey: String = "unread_divider_${firstUnreadMessage.id}"
        override val anchorMessage: ChatMessageEntity = firstUnreadMessage
        override val leadMessage: ChatMessageEntity = firstUnreadMessage
        override val messageIds: Set<String> = emptySet()
    }
}

internal fun canClubPhotos(
    prevMsg: ChatMessageEntity,
    prevPayload: ChatRichPayload,
    currMsg: ChatMessageEntity,
    currPayload: ChatRichPayload,
): Boolean {
    val sameSenderAndDir =
        prevMsg.direction == currMsg.direction &&
            prevMsg.sender.equals(currMsg.sender, ignoreCase = true)
    val sameDayAndNotWorkflow =
        isSameCalendarDay(prevMsg.timestamp, currMsg.timestamp) &&
            !isWorkflowMessage(prevMsg) &&
            !isWorkflowMessage(currMsg)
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

internal fun buildChatTimelineItems(messages: List<ChatMessageEntity>): List<ChatTimelineItem> {
    if (messages.isEmpty()) return emptyList()
    val uniqueMessages = messages.distinctBy { it.id }
    val result = mutableListOf<ChatTimelineItem>()
    val pendingAlbum = mutableListOf<Pair<ChatMessageEntity, ChatRichPayload>>()
    val firstUnreadIncoming = uniqueMessages.firstOrNull { !it.isRead && it.direction == ChatDirection.INCOMING }

    fun flushPendingAlbum() {
        if (pendingAlbum.size >= 2) {
            result += ChatTimelineItem.PhotoAlbum(pendingAlbum.toList())
        } else if (pendingAlbum.size == 1) {
            result += ChatTimelineItem.Single(pendingAlbum.first().first)
        }
        pendingAlbum.clear()
    }

    for (msg in uniqueMessages) {
        if (firstUnreadIncoming != null && msg.id == firstUnreadIncoming.id) {
            flushPendingAlbum()
            result += ChatTimelineItem.UnreadDivider(firstUnreadIncoming)
        }
        val photoPayload =
            if (!msg.isDeleted && msg.messageType.equals(ChatMessageType.PHOTO, ignoreCase = true)) {
                parsePayloadCached(msg.payloadJson)
            } else {
                null
            }
        if (photoPayload == null) {
            flushPendingAlbum()
            result += ChatTimelineItem.Single(msg)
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

internal fun formatMessageCopyOrShareText(message: ChatMessageEntity): String =
    if (message.isDeleted) {
        ChatRichContentFormatter.formatDeletedLabel(message.direction == ChatDirection.OUTGOING)
    } else {
        ChatRichContentFormatter
            .formatPreview(
                messageType = message.messageType,
                body = message.body,
                payloadJson = message.payloadJson,
            ).ifBlank { message.body }
    }

internal fun computeInChatMatchingIndices(
    messages: List<ChatMessageEntity>,
    chatTitle: String,
    query: String,
    isSearchActive: Boolean,
): List<Int> {
    val q = query.trim()
    if (!isSearchActive || q.isEmpty()) return emptyList()
    return messages.mapIndexedNotNull { idx, msg ->
        if (msg.isDeleted) return@mapIndexedNotNull null
        val isWorkflow = isWorkflowMessage(msg)
        val preview =
            if (msg.messageType != ChatMessageType.TEXT) {
                ChatRichContentFormatter.formatPreview(msg.messageType, msg.body, msg.payloadJson)
            } else {
                ""
            }
        val visibleSender =
            if (msg.direction != ChatDirection.OUTGOING &&
                msg.sender.isNotBlank() &&
                !msg.sender.equals(chatTitle, ignoreCase = true)
            ) {
                msg.sender
            } else {
                ""
            }
        val visibleWorkflowTitle = if (isWorkflow) msg.workflowName else ""
        val visibleWorkflowId =
            if (isWorkflow) {
                msg.executionId.ifBlank { msg.workflowId }.trim().removePrefix("#")
            } else {
                ""
            }
        val visibleTopic =
            if (!isWorkflow && msg.topic.isNotBlank() && !msg.topic.equals("chat", ignoreCase = true)) {
                msg.topic
            } else {
                ""
            }
        val searchableTerms =
            buildList {
                add(msg.body)
                add(preview)
                add(visibleSender)
                add(visibleWorkflowTitle)
                add(visibleWorkflowId)
                add(visibleTopic)
                addAll(ChatRichContentFormatter.extractSearchableFields(msg.payloadJson))
            }
        if (searchableTerms.any { it.contains(q, ignoreCase = true) }) {
            idx
        } else {
            null
        }
    }
}

internal fun ChatMessageEntity.isRetryableOutgoing(): Boolean =
    !isDeleted &&
        direction == ChatDirection.OUTGOING &&
        (deliveryStatus == ChatDeliveryStatus.FAILED || deliveryStatus == ChatDeliveryStatus.QUEUED)

internal fun ChatMessageEntity.isResumableOrRetryable(): Boolean {
    if (isRetryableOutgoing()) return true
    if (isDeleted || payloadJson.isBlank()) return false
    val payload = ChatRichContentCodec.parsePayload(payloadJson)
    return ChatTransferState.isResumableTransfer(
        payload = payload,
        isOutgoing = direction == ChatDirection.OUTGOING,
    )
}

internal fun ChatMessageEntity.isCancellableTransfer(): Boolean {
    if (isDeleted) return false
    val payload =
        if (payloadJson.isBlank()) null else ChatRichContentCodec.parsePayload(payloadJson)
    return ChatTransferState.isActiveTransfer(payload) ||
        ChatTransferState.isPaused(payload) ||
        (direction == ChatDirection.OUTGOING && deliveryStatus == ChatDeliveryStatus.QUEUED)
}

internal fun describeBlockedMediaMessage(
    message: ChatMessageEntity,
    payload: ChatRichPayload?,
): String =
    when {
        ChatTransferState.isCancelled(payload) -> "File transfer was cancelled"
        ChatTransferState.isPaused(payload) -> "Transfer is paused — resume to open"
        ChatTransferState.isFailed(payload) ||
            (message.direction == ChatDirection.OUTGOING && message.deliveryStatus == ChatDeliveryStatus.FAILED) ->
            "File transfer failed — retry to complete"
        else -> "File transfer is still in progress"
    }

internal fun computeDetailInitials(title: String): String {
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

internal fun copyMessagesToClipboard(
    context: Context,
    bodies: List<String>,
) {
    if (bodies.isEmpty()) return
    val text = bodies.joinToString("\n\n")
    val toastLabel = if (bodies.size == 1) "Message copied" else "${bodies.size} messages copied"
    copyTextToClipboard(context, text, toastLabel)
}

private val cachedCalendar =
    object : ThreadLocal<Calendar>() {
        override fun initialValue(): Calendar = Calendar.getInstance()
    }

private fun threadLocalCalendar(epochMillis: Long): Calendar {
    val cal = cachedCalendar.get() ?: Calendar.getInstance().also { cachedCalendar.set(it) }
    cal.timeInMillis = epochMillis
    return cal
}

internal fun isSameCalendarDay(
    firstMs: Long,
    secondMs: Long,
): Boolean {
    val c1 = threadLocalCalendar(firstMs)
    val y1 = c1.get(Calendar.YEAR)
    val d1 = c1.get(Calendar.DAY_OF_YEAR)
    val c2 = threadLocalCalendar(secondMs)
    return y1 == c2.get(Calendar.YEAR) && d1 == c2.get(Calendar.DAY_OF_YEAR)
}

internal fun formatDetailDateSeparator(
    epochMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
): String {
    if (epochMillis <= 0L) return ""
    val cal = threadLocalCalendar(nowMillis)
    val nowYear = cal.get(Calendar.YEAR)
    val nowDay = cal.get(Calendar.DAY_OF_YEAR)
    cal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterdayYear = cal.get(Calendar.YEAR)
    val yesterdayDay = cal.get(Calendar.DAY_OF_YEAR)
    cal.timeInMillis = nowMillis
    cal.add(Calendar.DAY_OF_YEAR, -6)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val weekStartMs = cal.timeInMillis

    val target = threadLocalCalendar(epochMillis)
    val targetYear = target.get(Calendar.YEAR)
    val targetDay = target.get(Calendar.DAY_OF_YEAR)
    return when {
        nowYear == targetYear && nowDay == targetDay -> "Today"
        yesterdayYear == targetYear && yesterdayDay == targetDay -> "Yesterday"
        epochMillis in weekStartMs..nowMillis ->
            formatWithCachedPattern(epochMillis, "EEEE")
        nowYear == targetYear ->
            formatWithCachedPattern(epochMillis, "MMM d")
        else -> formatWithCachedPattern(epochMillis, "MMM d, yyyy")
    }
}

internal fun formatMessageTime(
    epochMillis: Long,
    use24Hour: Boolean = false,
): String = formatClockTime(epochMillis, use24Hour = use24Hour)

internal fun buildChatAliases(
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
