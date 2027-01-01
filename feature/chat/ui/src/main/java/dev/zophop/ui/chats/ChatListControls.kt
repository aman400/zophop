package dev.zophop.ui.chats

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterListOff
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatThreadSummary
import java.util.Locale

enum class ChatThreadFilter(
    val label: String,
) {
    ALL("All"),
    UNREAD("Unread"),
    PEERS("Peers"),
    WORKFLOWS("Workflows"),
    QUEUED("Queued"),
}

enum class ChatSortOption(
    val label: String,
    val shortLabel: String,
) {
    RECENT_DESC("Recent activity", "Recent"),
    OLDEST_ASC("Oldest activity", "Oldest"),
    UNREAD_FIRST("Unread first", "Unread"),
    NAME_ASC("Name (A–Z)", "A–Z"),
    NAME_DESC("Name (Z–A)", "Z–A"),
}

fun resolveThreadDisplayTitle(
    thread: ChatThreadSummary,
    connectedDevices: List<ConnectedChatDevice>,
    allThreadIds: Set<String>,
): String {
    val linkedDevice =
        findConnectedDeviceForChat(
            thread.chatId,
            thread.chatTitle,
            connectedDevices,
            allThreadIds,
        )
    return linkedDevice?.displayName?.ifBlank { thread.chatTitle } ?: thread.chatTitle
}

fun filterAndSortChatThreads(
    threads: List<ChatThreadSummary>,
    connectedDevices: List<ConnectedChatDevice> = emptyList(),
    allThreadIds: Set<String> = threads.map { normalizeChatThreadKey(it.chatId) }.toSet(),
    threadFilter: ChatThreadFilter = ChatThreadFilter.ALL,
    sortOption: ChatSortOption = ChatSortOption.RECENT_DESC,
): List<ChatThreadSummary> {
    val filtered =
        threads.filter { thread ->
            val linkedDevice =
                findConnectedDeviceForChat(
                    thread.chatId,
                    thread.chatTitle,
                    connectedDevices,
                    allThreadIds,
                )
            when (threadFilter) {
                ChatThreadFilter.ALL -> true
                ChatThreadFilter.UNREAD -> thread.unreadCount > 0
                ChatThreadFilter.PEERS -> !isWorkflowThread(thread, linkedDevice)
                ChatThreadFilter.WORKFLOWS -> isWorkflowThread(thread, linkedDevice)
                ChatThreadFilter.QUEUED -> thread.lastDeliveryStatus == ChatDeliveryStatus.QUEUED
            }
        }
    return filtered.sortedWith(chatThreadComparator(sortOption, connectedDevices, allThreadIds))
}

private fun chatThreadComparator(
    sortOption: ChatSortOption,
    connectedDevices: List<ConnectedChatDevice>,
    allThreadIds: Set<String>,
): Comparator<ChatThreadSummary> =
    when (sortOption) {
        ChatSortOption.RECENT_DESC ->
            compareByDescending<ChatThreadSummary> { it.lastTimestamp }.thenBy { it.chatId }
        ChatSortOption.OLDEST_ASC ->
            compareBy<ChatThreadSummary> { it.lastTimestamp }.thenBy { it.chatId }
        ChatSortOption.UNREAD_FIRST ->
            compareByDescending<ChatThreadSummary> { it.unreadCount > 0 }
                .thenByDescending { it.unreadCount }
                .thenByDescending { it.lastTimestamp }
                .thenBy { it.chatId }
        ChatSortOption.NAME_ASC ->
            compareBy<ChatThreadSummary> {
                resolveThreadDisplayTitle(it, connectedDevices, allThreadIds).lowercase(Locale.ROOT)
            }.thenByDescending { it.lastTimestamp }
        ChatSortOption.NAME_DESC ->
            compareByDescending<ChatThreadSummary> {
                resolveThreadDisplayTitle(it, connectedDevices, allThreadIds).lowercase(Locale.ROOT)
            }.thenByDescending { it.lastTimestamp }
    }

@Suppress("LongParameterList")
@Composable
fun ChatFilterStrip(
    unreadThreadCount: Int,
    hasPeerThreads: Boolean,
    hasWorkflowThreads: Boolean,
    hasQueuedThreads: Boolean,
    threadFilter: ChatThreadFilter,
    onThreadFilterChange: (ChatThreadFilter) -> Unit,
    sortOption: ChatSortOption,
    hasActiveControls: Boolean,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier,
    onSortOptionChange: ((ChatSortOption) -> Unit)? = null,
) {
    var showSortDropdown by remember { mutableStateOf(false) }

    val visibleFilters =
        buildList {
            add(ChatThreadFilter.ALL)
            if (unreadThreadCount > 0 || threadFilter == ChatThreadFilter.UNREAD) {
                add(ChatThreadFilter.UNREAD)
            }
            if ((hasPeerThreads && hasWorkflowThreads) || threadFilter == ChatThreadFilter.PEERS) {
                add(ChatThreadFilter.PEERS)
            }
            if ((hasPeerThreads && hasWorkflowThreads) || threadFilter == ChatThreadFilter.WORKFLOWS) {
                add(ChatThreadFilter.WORKFLOWS)
            }
            if (hasQueuedThreads || threadFilter == ChatThreadFilter.QUEUED) {
                add(ChatThreadFilter.QUEUED)
            }
        }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(
            items = visibleFilters,
            key = { "chat_filter_${it.name}" },
            contentType = { "chat_filter_pill" },
        ) { filter ->
            val label =
                if (filter == ChatThreadFilter.UNREAD && unreadThreadCount > 0) {
                    "Unread ($unreadThreadCount)"
                } else {
                    filter.label
                }
            ChatCompactPill(
                label = label,
                selected = threadFilter == filter,
                modifier = Modifier.animateItem(),
                onClick = {
                    val next =
                        if (threadFilter == filter && filter != ChatThreadFilter.ALL) {
                            ChatThreadFilter.ALL
                        } else {
                            filter
                        }
                    onThreadFilterChange(next)
                },
            )
        }

        if (onSortOptionChange != null && sortOption != ChatSortOption.RECENT_DESC) {
            item(key = "chat_sort_pill") {
                Box(modifier = Modifier.animateItem()) {
                    ChatCompactPill(
                        label = "Sort: ${sortOption.shortLabel}",
                        selected = true,
                        icon = Icons.AutoMirrored.Filled.Sort,
                        onClick = { showSortDropdown = true },
                    )
                    ChatSortDropdownMenu(
                        expanded = showSortDropdown,
                        selectedOption = sortOption,
                        onSelect = {
                            showSortDropdown = false
                            onSortOptionChange(it)
                        },
                        onDismiss = { showSortDropdown = false },
                    )
                }
            }
        }

        if (hasActiveControls) {
            item(key = "chat_reset_pill") {
                ChatCompactPill(
                    label = "Reset",
                    selected = false,
                    icon = Icons.Default.Close,
                    modifier = Modifier.animateItem(),
                    onClick = onResetFilters,
                )
            }
        }
    }
}

@Composable
private fun ChatCompactPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val containerColor by
        animateColorAsState(
            targetValue =
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
            animationSpec = tween(180),
            label = "FilterPillContainer",
        )
    val contentColor by
        animateColorAsState(
            targetValue =
                if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            animationSpec = tween(180),
            label = "FilterPillContent",
        )
    val borderColor by
        animateColorAsState(
            targetValue =
                if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                },
            animationSpec = tween(180),
            label = "FilterPillBorder",
        )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.height(30.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun ChatSortDropdownMenu(
    expanded: Boolean,
    selectedOption: ChatSortOption,
    onSelect: (ChatSortOption) -> Unit,
    onDismiss: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        ChatSortOption.entries.forEach { option ->
            val isSelected = option == selectedOption
            DropdownMenuItem(
                text = {
                    Text(
                        text = option.label,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color =
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                    )
                },
                trailingIcon =
                    if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        null
                    },
                onClick = { onSelect(option) },
            )
        }
    }
}

@Composable
fun ChatFilteredEmptyCard(
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.FilterListOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = "No matching conversations",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Try selecting another filter or resetting controls.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(2.dp))
            OutlinedButton(onClick = onResetFilters) {
                Text("Reset Filters")
            }
        }
    }
}
