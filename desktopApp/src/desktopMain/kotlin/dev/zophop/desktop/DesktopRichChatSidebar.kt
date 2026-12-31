package dev.zophop.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.formatClockTime
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichContentFormatter
import kotlinx.coroutines.launch

@Composable
internal fun DesktopChatsSidebarPane(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    chatFilter: DesktopChatFilter,
    onChatFilterChange: (DesktopChatFilter) -> Unit,
    unreadThreadCount: Int,
    chatSort: DesktopChatSortOption,
    onChatSortChange: (DesktopChatSortOption) -> Unit,
    filteredStarredGlobal: List<ChatMessageEntity>,
    filteredChatItems: List<DesktopChatListItem>,
    selectedChatId: String?,
    remoteTypingState: Map<String, Boolean>,
    liveSessions: Map<String, DesktopLiveLocationSession>,
    use24Hour: Boolean,
    onSelectChat: (String) -> Unit,
    onJumpToStarredMessage: (chatId: String, messageId: String) -> Unit,
    onOpenLiveSession: (chatId: String, session: DesktopLiveLocationSession) -> Unit,
    onOpenPairDialog: () -> Unit,
    palette: DesktopChatPalette,
    scope: kotlinx.coroutines.CoroutineScope,
    canReadChats: Boolean,
    container: DesktopAppContainer,
) {
    var showChatSortMenu by remember { mutableStateOf(false) }
    // Left WhatsApp-style Chats Sidebar
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.width(360.dp).fillMaxHeight(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Chats", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                IconButton(onClick = onOpenPairDialog) {
                    Icon(Icons.Default.QrCode2, contentDescription = "Pair New Device")
                }
            }
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search or start a chat", style = MaterialTheme.typography.bodySmall) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors =
                    OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedBorderColor = Color.Transparent,
                    ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = chatFilter == DesktopChatFilter.ALL,
                    onClick = { onChatFilterChange(DesktopChatFilter.ALL) },
                    label = { Text("All") },
                )
                FilterChip(
                    selected = chatFilter == DesktopChatFilter.UNREAD,
                    onClick = { onChatFilterChange(DesktopChatFilter.UNREAD) },
                    label = { Text(if (unreadThreadCount > 0) "Unread ($unreadThreadCount)" else "Unread") },
                )
                FilterChip(
                    selected = chatFilter == DesktopChatFilter.STARRED,
                    onClick = { onChatFilterChange(DesktopChatFilter.STARRED) },
                    label = { Text("Starred") },
                )
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(
                        onClick = { showChatSortMenu = true },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            Icons.Default.SwapVert,
                            contentDescription = "Sort chats",
                            tint =
                                if (chatSort != DesktopChatSortOption.RECENT) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = showChatSortMenu,
                        onDismissRequest = { showChatSortMenu = false },
                    ) {
                        DesktopChatSortOption.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = option.label,
                                        color =
                                            if (chatSort == option) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                    )
                                },
                                onClick = {
                                    onChatSortChange(option)
                                    showChatSortMenu = false
                                },
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            if (chatFilter == DesktopChatFilter.STARRED) {
                if (filteredStarredGlobal.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(36.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("No starred messages yet", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Use a message's dropdown menu to star important messages.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize().graphicsLayer()) {
                        itemsIndexed(
                            filteredStarredGlobal,
                            key = { _, m -> "star_${m.id}" },
                            contentType = { _, _ -> "starred_row" },
                        ) { index, msg ->
                            val preview = remember(msg) { formatDesktopMessagePreview(msg).replace('\n', ' ') }
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onJumpToStarredMessage(msg.chatId, msg.id)
                                        }.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.padding(top = 3.dp).size(16.dp),
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            msg.chatTitle.ifBlank { msg.sender }.ifBlank { "Chat" },
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            formatClockTime(msg.timestamp, use24Hour = use24Hour),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        preview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { scope.launch { container.toggleStarWithSync(msg) } },
                                    modifier = Modifier.size(26.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Unstar",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            if (index < filteredStarredGlobal.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 40.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                )
                            }
                        }
                    }
                }
            } else if (!canReadChats) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Chat access is disabled",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Enable Chat Read permission on your linked phone to view conversations.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (filteredChatItems.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val trimmedQuery = searchQuery.trim()
                    Text(
                        when {
                            trimmedQuery.isNotEmpty() -> "No chats matching \"$trimmedQuery\""
                            chatFilter == DesktopChatFilter.UNREAD -> "No unread chats"
                            else -> "No chats or paired devices yet"
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    if (trimmedQuery.isNotEmpty()) {
                        TextButton(onClick = { onSearchQueryChange("") }) {
                            Text("Clear search")
                        }
                    } else if (chatFilter == DesktopChatFilter.ALL) {
                        Button(onClick = onOpenPairDialog) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pair Device")
                        }
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize().graphicsLayer()) {
                    itemsIndexed(
                        filteredChatItems,
                        key = { _, item -> item.chatId },
                        contentType = { _, item -> if (item is DesktopChatListItem.PeerItem) "peer_row" else "sink_row" },
                    ) { index, item ->
                        val isSelected = selectedChatId == item.chatId
                        val thread = item.thread
                        val unread = item.unreadCount

                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        } else {
                                            Color.Transparent
                                        },
                                    ).clickable { onSelectChat(item.chatId) }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box {
                                when (item) {
                                    is DesktopChatListItem.PeerItem -> {
                                        PeerAvatar(name = item.title, sizeDp = 46, avatarUri = item.peer.avatarUri)
                                        if (item.isNearby) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .size(12.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary)
                                                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                                        .align(Alignment.BottomEnd),
                                            )
                                        }
                                    }
                                    is DesktopChatListItem.SinkItem -> {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.size(46.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Default.AccountTree,
                                                    contentDescription = "Workflow Sink",
                                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.size(22.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        item.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    val ts = thread?.lastTimestamp ?: 0L
                                    if (ts > 0L) {
                                        Text(
                                            formatClockTime(ts, use24Hour = use24Hour),
                                            style = MaterialTheme.typography.labelSmall,
                                            color =
                                                if (unread > 0) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        val peerIsTyping =
                                            item is DesktopChatListItem.PeerItem &&
                                                remoteTypingState[item.peer.peerId] == true
                                        if (peerIsTyping) {
                                            Text(
                                                "typing...",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        } else {
                                            if (thread?.lastDirection == ChatDirection.OUTGOING) {
                                                DeliveryStatusIcon(thread.lastDeliveryStatus)
                                            }
                                            val isSinkItem = item is DesktopChatListItem.SinkItem
                                            val formattedLast =
                                                remember(
                                                    thread?.lastMessageType,
                                                    thread?.lastBody,
                                                    thread?.lastPayloadJson,
                                                    isSinkItem,
                                                ) {
                                                    thread?.let {
                                                        val rawPreview =
                                                            ChatRichContentFormatter.formatPreview(
                                                                messageType = it.lastMessageType,
                                                                body = it.lastBody,
                                                                payloadJson = it.lastPayloadJson,
                                                            )
                                                        if (isSinkItem) {
                                                            formatDesktopWorkflowBody(rawPreview)
                                                        } else {
                                                            rawPreview
                                                        }
                                                    }
                                                }
                                            val fallbackText =
                                                when (item) {
                                                    is DesktopChatListItem.PeerItem ->
                                                        if (item.isNearby) "Online on LAN" else "Tap to message"
                                                    is DesktopChatListItem.SinkItem ->
                                                        item.thread.lastWorkflowName.ifBlank {
                                                            item.thread.lastSourceType.ifBlank { "Workflow feed" }
                                                        }
                                                }
                                            Text(
                                                formattedLast?.takeIf { it.isNotBlank() } ?: fallbackText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    val rowIncomingLive =
                                        if (item is DesktopChatListItem.PeerItem) {
                                            liveSessions.values.firstOrNull { session ->
                                                !session.isOutgoing &&
                                                    session.isEffectivelyActive() &&
                                                    (
                                                        session.chatId == item.chatId ||
                                                            session.peerId.equals(item.peer.peerId, ignoreCase = true)
                                                    )
                                            }
                                        } else {
                                            null
                                        }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (rowIncomingLive != null) {
                                            DesktopLiveLocationFreshnessIcon(
                                                updatedAtMs = rowIncomingLive.updatedAtMs,
                                                containerHeight = 22.dp,
                                                iconSize = 18.dp,
                                                modifier =
                                                    Modifier
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .clickable {
                                                            onOpenLiveSession(item.chatId, rowIncomingLive)
                                                        },
                                            )
                                        }
                                        if (unread > 0) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .size(20.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    unread.toString(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (index < filteredChatItems.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 72.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                            )
                        }
                    }
                }
            }
        }
    }
}
