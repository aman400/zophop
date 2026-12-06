package dev.zophop.ui.chats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatThreadSummary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val P2P_WORKFLOW_ACCENT = Color(0xFF059669)
private val DEFAULT_SEARCH_HIGHLIGHT = Color(0xFF059669)
private const val SNIPPET_LOOKBACK_CHARS = 24
private const val SNIPPET_TRIGGER_INDEX = 40

internal data class WorkflowSourceVisual(
    val label: String,
    val icon: ImageVector,
    val accentColor: Color,
)

internal fun resolveWorkflowSourceVisual(sourceType: String): WorkflowSourceVisual =
    when (sourceType.trim().uppercase(Locale.ROOT)) {
        "SMS" -> WorkflowSourceVisual("SMS", Icons.Default.Sms, Color(0xFF0284C7))
        "NOTIFICATION" -> WorkflowSourceVisual("Notification", Icons.Default.NotificationsActive, Color(0xFF7C3AED))
        "CALL" -> WorkflowSourceVisual("Call", Icons.Default.Call, Color(0xFFEA580C))
        "HTTP" -> WorkflowSourceVisual("HTTP", Icons.Default.Public, Color(0xFF0D9488))
        "P2P" -> WorkflowSourceVisual("Workflow", Icons.Default.AccountTree, P2P_WORKFLOW_ACCENT)
        else -> WorkflowSourceVisual("Workflow", Icons.Default.AccountTree, Color(0xFF2563EB))
    }

private val DEDICATED_WORKFLOW_SOURCES = setOf("SMS", "NOTIFICATION", "CALL", "HTTP", "WEBHOOK")

internal fun isWorkflowThread(
    thread: ChatThreadSummary,
    linkedDevice: ConnectedChatDevice?,
): Boolean {
    if (linkedDevice != null) return false
    val hasWorkflowMeta =
        thread.lastExecutionId.isNotBlank() || thread.lastWorkflowName.isNotBlank()
    val isDedicatedSource =
        thread.lastSourceType.trim().uppercase(Locale.ROOT) in DEDICATED_WORKFLOW_SOURCES
    return hasWorkflowMeta || isDedicatedSource
}

internal fun isWorkflowMessage(message: ChatMessageEntity): Boolean =
    message.executionId.isNotBlank() ||
        message.workflowId.isNotBlank() ||
        message.workflowName.isNotBlank()

@Composable
fun ChatDeliveryStatusIcon(
    status: String,
    tintDefault: Color,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val readTint = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
    when (status) {
        ChatDeliveryStatus.PENDING ->
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = "Pending",
                tint = tintDefault,
                modifier = modifier.size(14.dp),
            )
        ChatDeliveryStatus.SENT ->
            Icon(
                imageVector = Icons.Default.Done,
                contentDescription = "Sent",
                tint = tintDefault,
                modifier = modifier.size(15.dp),
            )
        ChatDeliveryStatus.DELIVERED ->
            Icon(
                imageVector = Icons.Default.DoneAll,
                contentDescription = "Delivered",
                tint = tintDefault,
                modifier = modifier.size(15.dp),
            )
        ChatDeliveryStatus.READ ->
            Icon(
                imageVector = Icons.Default.DoneAll,
                contentDescription = "Read",
                tint = readTint,
                modifier = modifier.size(15.dp),
            )
        ChatDeliveryStatus.FAILED ->
            Icon(
                imageVector = Icons.Default.Error,
                contentDescription = "Delivery failed",
                tint = MaterialTheme.colorScheme.error,
                modifier = modifier.size(15.dp),
            )
    }
}

@Composable
fun ChatsScreen(
    threads: List<ChatThreadSummary>,
    connectedDevices: List<ConnectedChatDevice> = emptyList(),
    searchQuery: String = "",
    matchingMessages: List<ChatMessageEntity> = emptyList(),
    onOpenChat: (ChatThreadSummary) -> Unit,
    onOpenSearchedMessage: (ChatMessageEntity) -> Unit = { msg ->
        onOpenChat(
            ChatThreadSummary(
                chatId = msg.chatId,
                chatTitle = msg.chatTitle,
                lastSender = msg.sender,
                lastBody = msg.body,
                lastTopic = msg.topic,
                lastSourceType = msg.sourceType,
                lastWorkflowName = msg.workflowName,
                lastTimestamp = msg.timestamp,
                messageCount = 1,
                unreadCount = 0,
                lastDirection = msg.direction,
                lastDeliveryStatus = msg.deliveryStatus,
            ),
        )
    },
    onDeleteChat: (String) -> Unit,
) {
    var pendingDeleteThread by remember { mutableStateOf<ChatThreadSummary?>(null) }
    val normalizedQuery = searchQuery.trim()
    val isSearching = normalizedQuery.isNotEmpty()

    val matchingThreads =
        remember(threads, connectedDevices, normalizedQuery) {
            if (normalizedQuery.isBlank()) {
                threads
            } else {
                threads.filter { thread ->
                    val linkedDevice =
                        findConnectedDeviceForChat(thread.chatId, thread.chatTitle, connectedDevices)
                    val displayTitle =
                        linkedDevice?.displayName?.ifBlank { thread.chatTitle } ?: thread.chatTitle
                    displayTitle.contains(normalizedQuery, ignoreCase = true) ||
                        thread.chatTitle.contains(normalizedQuery, ignoreCase = true) ||
                        thread.lastSender.contains(normalizedQuery, ignoreCase = true) ||
                        thread.lastTopic.contains(normalizedQuery, ignoreCase = true)
                }
            }
        }

    when {
        isSearching ->
            ChatsSearchResultsContent(
                query = normalizedQuery,
                matchingThreads = matchingThreads,
                matchingMessages = matchingMessages,
                connectedDevices = connectedDevices,
                onOpenChat = onOpenChat,
                onLongClickThread = { pendingDeleteThread = it },
                onOpenSearchedMessage = onOpenSearchedMessage,
            )
        threads.isEmpty() -> ChatsEmptyState(hasConnectedDevices = connectedDevices.isNotEmpty())
        else ->
            ChatsThreadListContent(
                threads = threads,
                connectedDevices = connectedDevices,
                onOpenChat = onOpenChat,
                onLongClickThread = { pendingDeleteThread = it },
            )
    }

    pendingDeleteThread?.let { thread ->
        val displayTitle =
            findConnectedDeviceForChat(thread.chatId, thread.chatTitle, connectedDevices)
                ?.displayName
                ?.ifBlank { thread.chatTitle }
                ?: thread.chatTitle
        AlertDialog(
            onDismissRequest = { pendingDeleteThread = null },
            title = { Text("Delete Conversation?") },
            text = {
                Text(
                    "Delete '$displayTitle' and all ${thread.messageCount} stored message(s)?",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteChat(thread.chatId)
                        pendingDeleteThread = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteThread = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun ChatsSearchResultsContent(
    query: String,
    matchingThreads: List<ChatThreadSummary>,
    matchingMessages: List<ChatMessageEntity>,
    connectedDevices: List<ConnectedChatDevice>,
    onOpenChat: (ChatThreadSummary) -> Unit,
    onLongClickThread: (ChatThreadSummary) -> Unit,
    onOpenSearchedMessage: (ChatMessageEntity) -> Unit,
) {
    if (matchingThreads.isEmpty() && matchingMessages.isEmpty()) {
        SearchEmptyState(query = query)
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
    ) {
        if (matchingThreads.isNotEmpty()) {
            item(key = "search_header_chats") {
                SearchSectionHeader(title = "Chats")
            }
            items(
                items = matchingThreads,
                key = { "thread_${it.chatId}" },
            ) { thread ->
                val linkedDevice =
                    remember(thread.chatId, connectedDevices) {
                        findConnectedDeviceForChat(
                            thread.chatId,
                            thread.chatTitle,
                            connectedDevices,
                        )
                    }
                WhatsAppThreadListItem(
                    thread = thread,
                    linkedDevice = linkedDevice,
                    highlightQuery = query,
                    onClick = { onOpenChat(thread) },
                    onLongClick = { onLongClickThread(thread) },
                )
            }
        }

        if (matchingMessages.isNotEmpty()) {
            item(key = "search_header_messages") {
                SearchSectionHeader(title = "Messages")
            }
            items(
                items = matchingMessages,
                key = { "msg_${it.id}" },
            ) { msg ->
                val linkedDevice =
                    remember(msg.chatId, msg.chatTitle, connectedDevices) {
                        findConnectedDeviceForChat(msg.chatId, msg.chatTitle, connectedDevices)
                    }
                WhatsAppSearchedMessageRow(
                    message = msg,
                    linkedDevice = linkedDevice,
                    searchQuery = query,
                    onClick = { onOpenSearchedMessage(msg) },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
            }
        }
    }
}

@Composable
private fun ChatsThreadListContent(
    threads: List<ChatThreadSummary>,
    connectedDevices: List<ConnectedChatDevice>,
    onOpenChat: (ChatThreadSummary) -> Unit,
    onLongClickThread: (ChatThreadSummary) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 88.dp),
    ) {
        items(
            items = threads,
            key = { it.chatId },
        ) { thread ->
            val linkedDevice =
                remember(thread.chatId, connectedDevices) {
                    findConnectedDeviceForChat(thread.chatId, thread.chatTitle, connectedDevices)
                }
            WhatsAppThreadListItem(
                thread = thread,
                linkedDevice = linkedDevice,
                highlightQuery = "",
                onClick = { onOpenChat(thread) },
                onLongClick = { onLongClickThread(thread) },
            )
        }
    }
}

@Composable
private fun WhatsAppThreadListItem(
    thread: ChatThreadSummary,
    linkedDevice: ConnectedChatDevice?,
    highlightQuery: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    if (isWorkflowThread(thread, linkedDevice)) {
        WorkflowThreadCard(
            thread = thread,
            highlightQuery = highlightQuery,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    } else {
        WhatsAppThreadRow(
            thread = thread,
            linkedDevice = linkedDevice,
            highlightQuery = highlightQuery,
            onClick = onClick,
            onLongClick = onLongClick,
        )
        HorizontalDivider(
            modifier = Modifier.padding(start = 78.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
    }
}

@Composable
private fun WorkflowThreadCard(
    thread: ChatThreadSummary,
    highlightQuery: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val sourceVisual = remember(thread.lastSourceType) { resolveWorkflowSourceVisual(thread.lastSourceType) }
    val timeLabel = remember(thread.lastTimestamp) { formatChatThreadTime(thread.lastTimestamp) }
    val isOutgoing = thread.lastDirection == ChatDirection.OUTGOING
    val previewPrefix =
        if (!isOutgoing &&
            thread.lastSender.isNotBlank() &&
            !thread.lastSender.equals(thread.chatTitle, ignoreCase = true)
        ) {
            "${thread.lastSender}: "
        } else {
            ""
        }
    val hasMetadataRow =
        thread.lastWorkflowName.isNotBlank() ||
            (thread.lastTopic.isNotBlank() && thread.lastTopic != "chat")

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 5.dp)
                .clip(RoundedCornerShape(16.dp))
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border =
            BorderStroke(
                width = 1.dp,
                color =
                    sourceVisual.accentColor.copy(
                        alpha = if (thread.unreadCount > 0) 0.45f else 0.18f,
                    ),
            ),
        tonalElevation = 1.dp,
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
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(sourceVisual.accentColor),
            )
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(sourceVisual.accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = sourceVisual.icon,
                        contentDescription = "${sourceVisual.label} workflow",
                        tint = sourceVisual.accentColor,
                        modifier = Modifier.size(23.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val highlightAccent = MaterialTheme.colorScheme.primary
                            Text(
                                text =
                                    buildHighlightedText(
                                        text = thread.chatTitle,
                                        query = highlightQuery,
                                        highlightColor = highlightAccent,
                                        highlightBackground = highlightAccent.copy(alpha = 0.18f),
                                    ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (thread.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = sourceVisual.accentColor.copy(alpha = 0.12f),
                            ) {
                                Text(
                                    text = sourceVisual.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = sourceVisual.accentColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            text = timeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color =
                                if (thread.unreadCount > 0) {
                                    sourceVisual.accentColor
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            fontWeight = if (thread.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isOutgoing) {
                            ChatDeliveryStatusIcon(
                                status = thread.lastDeliveryStatus,
                                tintDefault = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val bodyHighlightAccent = MaterialTheme.colorScheme.primary
                        Text(
                            text =
                                buildHighlightedText(
                                    text = previewPrefix + thread.lastBody,
                                    query = highlightQuery,
                                    highlightColor = bodyHighlightAccent,
                                    highlightBackground = bodyHighlightAccent.copy(alpha = 0.18f),
                                ),
                            style = MaterialTheme.typography.bodyMedium,
                            color =
                                if (thread.unreadCount > 0) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (thread.unreadCount > 0) {
                            Box(
                                modifier =
                                    Modifier
                                        .clip(CircleShape)
                                        .background(sourceVisual.accentColor)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (thread.unreadCount > 99) "99+" else thread.unreadCount.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    if (hasMetadataRow) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (thread.lastWorkflowName.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.weight(1f, fill = false),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AccountTree,
                                        contentDescription = null,
                                        tint = sourceVisual.accentColor,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = thread.lastWorkflowName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (thread.lastTopic.isNotBlank() && thread.lastTopic != "chat") {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Text(
                                        text = "#${thread.lastTopic}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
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
private fun SearchSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun WhatsAppSearchedMessageRow(
    message: ChatMessageEntity,
    linkedDevice: ConnectedChatDevice?,
    searchQuery: String,
    onClick: () -> Unit,
) {
    val displayTitle = linkedDevice?.displayName?.ifBlank { message.chatTitle } ?: message.chatTitle
    val timeLabel = remember(message.timestamp) { formatChatThreadTime(message.timestamp) }
    val isOutgoing = message.direction == ChatDirection.OUTGOING
    val snippet =
        remember(message.body, searchQuery) {
            buildSearchSnippet(message.body, searchQuery)
        }
    val senderPrefix =
        when {
            isOutgoing -> "You: "
            message.sender.isNotBlank() && !message.sender.equals(displayTitle, ignoreCase = true) ->
                "${message.sender}: "
            else -> ""
        }

    val workflowTag =
        if (isWorkflowMessage(message)) {
            val rawTag = message.executionId.ifBlank { message.workflowId }.trim().removePrefix("#")
            if (rawTag.isNotBlank()) "#$rawTag" else message.workflowName
        } else {
            ""
        }

    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val highlightAccent = MaterialTheme.colorScheme.primary
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.88f else 0.94f))
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text =
                        buildHighlightedText(
                            text = displayTitle,
                            query = searchQuery,
                            highlightColor = highlightAccent,
                            highlightBackground = highlightAccent.copy(alpha = 0.18f),
                        ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (workflowTag.isNotBlank()) {
                    val visual = resolveWorkflowSourceVisual(message.sourceType)
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = visual.accentColor.copy(alpha = 0.12f),
                    ) {
                        Text(
                            text = workflowTag,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = visual.accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isOutgoing) {
                ChatDeliveryStatusIcon(
                    status = message.deliveryStatus,
                    tintDefault = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text =
                    buildHighlightedText(
                        text = senderPrefix + snippet,
                        query = searchQuery,
                        highlightColor = highlightAccent,
                        highlightBackground = highlightAccent.copy(alpha = 0.18f),
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun WhatsAppThreadRow(
    thread: ChatThreadSummary,
    linkedDevice: ConnectedChatDevice?,
    highlightQuery: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val displayTitle = linkedDevice?.displayName?.ifBlank { thread.chatTitle } ?: thread.chatTitle
    val initials = remember(displayTitle) { computeChatInitials(displayTitle) }
    val timeLabel = remember(thread.lastTimestamp) { formatChatThreadTime(thread.lastTimestamp) }
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val isOutgoing = thread.lastDirection == ChatDirection.OUTGOING
    val highlightAccent = MaterialTheme.colorScheme.primary
    val previewPrefix =
        if (!isOutgoing && thread.lastSender.isNotBlank() && !thread.lastSender.equals(displayTitle, ignoreCase = true)) {
            "${thread.lastSender}: "
        } else {
            ""
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.88f else 0.94f))
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                ).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.size(50.dp)) {
            Box(
                modifier =
                    Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (linkedDevice != null) {
                val dotColor =
                    if (linkedDevice.isOnline) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    }
                Box(
                    modifier =
                        Modifier
                            .size(13.dp)
                            .align(Alignment.BottomEnd)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text =
                        buildHighlightedText(
                            text = displayTitle,
                            query = highlightQuery,
                            highlightColor = highlightAccent,
                            highlightBackground = highlightAccent.copy(alpha = 0.18f),
                        ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (thread.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        if (thread.unreadCount > 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    fontWeight = if (thread.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isOutgoing) {
                    ChatDeliveryStatusIcon(
                        status = thread.lastDeliveryStatus,
                        tintDefault = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text =
                        buildHighlightedText(
                            text = previewPrefix + thread.lastBody,
                            query = highlightQuery,
                            highlightColor = highlightAccent,
                            highlightBackground = highlightAccent.copy(alpha = 0.18f),
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color =
                        if (thread.unreadCount > 0) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (thread.unreadCount > 0) {
                    Box(
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (thread.unreadCount > 99) "99+" else thread.unreadCount.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchEmptyState(query: String) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        OutlinedCard(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.SearchOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    text = "No Matching Chats or Messages",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "No conversations or stored messages matched '$query'.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun ChatsEmptyState(hasConnectedDevices: Boolean) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        OutlinedCard(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    text = "No Chat Messages Yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text =
                        if (hasConnectedDevices) {
                            "Tap the New Chat button below to message any connected device, or add a Message Sink node to any workflow."
                        } else {
                            "Add a Message Sink node to any workflow to store incoming SMS, notifications, P2P messages, or formatted payloads as organized chat threads."
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

internal fun buildHighlightedText(
    text: String,
    query: String,
    highlightColor: Color = DEFAULT_SEARCH_HIGHLIGHT,
    highlightBackground: Color = DEFAULT_SEARCH_HIGHLIGHT.copy(alpha = 0.18f),
): AnnotatedString {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var startIndex = 0
        while (startIndex < text.length) {
            val matchIndex = text.indexOf(trimmed, startIndex = startIndex, ignoreCase = true)
            if (matchIndex < 0) break
            val endIndex = matchIndex + trimmed.length
            addStyle(
                style =
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        color = highlightColor,
                        background = highlightBackground,
                    ),
                start = matchIndex,
                end = endIndex,
            )
            startIndex = endIndex
        }
    }
}

internal fun buildSearchSnippet(
    body: String,
    query: String,
): String {
    val trimmed = query.trim()
    val matchIndex = if (trimmed.isNotEmpty()) body.indexOf(trimmed, ignoreCase = true) else -1
    if (matchIndex <= SNIPPET_TRIGGER_INDEX) return body
    val rawStart = (matchIndex - SNIPPET_LOOKBACK_CHARS).coerceAtLeast(0)
    val spaceIdx = body.lastIndexOf(' ', startIndex = matchIndex).takeIf { it >= rawStart }
    val sliceStart = if (spaceIdx != null) spaceIdx + 1 else rawStart
    return if (sliceStart > 0) "…${body.substring(sliceStart)}" else body
}

internal fun computeChatInitials(title: String): String {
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

private fun formatChatThreadTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return ""
    val nowCal = Calendar.getInstance()
    val msgCal = Calendar.getInstance().apply { timeInMillis = epochMillis }
    val sameDay =
        nowCal.get(Calendar.YEAR) == msgCal.get(Calendar.YEAR) &&
            nowCal.get(Calendar.DAY_OF_YEAR) == msgCal.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "HH:mm" else "MMM d"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(epochMillis))
}
