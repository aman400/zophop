package dev.zophop.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import java.awt.Desktop
import java.io.File
import java.net.URI

internal data class ChatHeaderMenuActions(
    val onOpenContactInfo: (() -> Unit)?,
    val onRefresh: () -> Unit,
    val onToggleSearch: () -> Unit,
    val onToggleStarred: () -> Unit,
    val onMarkAsRead: (() -> Unit)?,
    val onOpenSharedMedia: () -> Unit,
    val onOpenLiveLocation: (() -> Unit)?,
    val onToggleFindMyPhone: (() -> Unit)?,
    val onOpenSettings: () -> Unit,
    val onClearHistory: () -> Unit,
)

@Composable
internal fun DesktopChatHeaderDropdownMenu(
    expanded: Boolean,
    isRefreshing: Boolean,
    starredCount: Int,
    sharedItemsCount: Int,
    isCompanionMode: Boolean,
    isRingingPhone: Boolean,
    actions: ChatHeaderMenuActions,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isMac = remember { System.getProperty("os.name").orEmpty().lowercase().contains("mac") }
    val starredAmber = Color(0xFFEAB308)
    val locationEmerald = Color(0xFF10B981)

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp),
        containerColor = cs.surfaceContainerHigh,
        shadowElevation = 8.dp,
        border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.widthIn(min = 256.dp, max = 300.dp),
    ) {
        MenuSectionLabel("Conversation")
        actions.onOpenContactInfo?.let { onInfo ->
            StyledMenuRow(
                icon = Icons.Outlined.Info,
                label = "Contact info",
                subtitle = "Profile, endpoints & peer details",
                badgeContainer = cs.primaryContainer.copy(alpha = 0.65f),
                iconTint = cs.primary,
                onClick = {
                    onDismiss()
                    onInfo()
                },
            )
        }
        StyledMenuRow(
            icon = Icons.Outlined.Refresh,
            label = if (isRefreshing) "Refreshing…" else "Refresh status",
            badgeContainer = cs.secondaryContainer.copy(alpha = 0.7f),
            iconTint = cs.secondary,
            enabled = !isRefreshing,
            onClick = {
                onDismiss()
                actions.onRefresh()
            },
        )
        StyledMenuRow(
            icon = Icons.Outlined.Search,
            label = "Search in chat",
            badgeContainer = cs.surfaceContainerHighest,
            iconTint = cs.onSurfaceVariant,
            trailingHint = if (isMac) "⌘F" else "Ctrl+F",
            onClick = {
                onDismiss()
                actions.onToggleSearch()
            },
        )
        StyledMenuRow(
            icon = Icons.Outlined.StarOutline,
            label = "Starred messages",
            badgeContainer = starredAmber.copy(alpha = 0.16f),
            iconTint = starredAmber,
            trailingBadgeCount = starredCount,
            onClick = {
                onDismiss()
                actions.onToggleStarred()
            },
        )
        actions.onMarkAsRead?.let { onRead ->
            StyledMenuRow(
                icon = Icons.Outlined.DoneAll,
                label = "Mark all as read",
                badgeContainer = cs.primaryContainer.copy(alpha = 0.55f),
                iconTint = cs.primary,
                onClick = {
                    onDismiss()
                    onRead()
                },
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            color = cs.outlineVariant.copy(alpha = 0.55f),
        )
        MenuSectionLabel("Media & device")

        StyledMenuRow(
            icon = Icons.Outlined.PhotoLibrary,
            label = "Media, files & links",
            badgeContainer = cs.tertiaryContainer.copy(alpha = 0.7f),
            iconTint = cs.tertiary,
            trailingBadgeCount = sharedItemsCount,
            onClick = {
                onDismiss()
                actions.onOpenSharedMedia()
            },
        )
        actions.onOpenLiveLocation?.let { onLocation ->
            StyledMenuRow(
                icon = Icons.Outlined.LocationOn,
                label = "View live location",
                badgeContainer = locationEmerald.copy(alpha = 0.16f),
                iconTint = locationEmerald,
                onClick = {
                    onDismiss()
                    onLocation()
                },
            )
        }
        if (isCompanionMode && actions.onToggleFindMyPhone != null) {
            StyledMenuRow(
                icon =
                    if (isRingingPhone) {
                        Icons.Outlined.NotificationsOff
                    } else {
                        Icons.Outlined.NotificationsActive
                    },
                label = if (isRingingPhone) "Stop ringing phone" else "Find my phone",
                subtitle = if (isRingingPhone) "Silence alarm on Android" else "Ring your linked Android phone",
                badgeContainer =
                    if (isRingingPhone) {
                        cs.errorContainer.copy(alpha = 0.8f)
                    } else {
                        cs.primaryContainer.copy(alpha = 0.65f)
                    },
                iconTint = if (isRingingPhone) cs.error else cs.primary,
                labelColor = if (isRingingPhone) cs.error else cs.onSurface,
                onClick = {
                    onDismiss()
                    actions.onToggleFindMyPhone.invoke()
                },
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            color = cs.outlineVariant.copy(alpha = 0.55f),
        )
        MenuSectionLabel("Settings")

        StyledMenuRow(
            icon = Icons.Outlined.Settings,
            label = "Chat settings",
            badgeContainer = cs.surfaceContainerHighest,
            iconTint = cs.onSurfaceVariant,
            onClick = {
                onDismiss()
                actions.onOpenSettings()
            },
        )
        StyledMenuRow(
            icon = Icons.Outlined.DeleteOutline,
            label = "Clear chat history",
            badgeContainer = cs.errorContainer.copy(alpha = 0.72f),
            iconTint = cs.error,
            labelColor = cs.error,
            onClick = {
                onDismiss()
                actions.onClearHistory()
            },
        )
    }
}

@Composable
private fun MenuSectionLabel(title: String) {
    Text(
        text = title.uppercase(),
        style =
            MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.7.sp,
                fontSize = 10.sp,
            ),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
    )
}

@Suppress("LongParameterList")
@Composable
private fun StyledMenuRow(
    icon: ImageVector,
    label: String,
    badgeContainer: Color,
    iconTint: Color,
    subtitle: String = "",
    trailingHint: String = "",
    trailingBadgeCount: Int = 0,
    labelColor: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val contentAlpha = if (enabled) 1f else 0.5f
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 1.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeContainer.copy(alpha = badgeContainer.alpha * contentAlpha)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint.copy(alpha = iconTint.alpha * contentAlpha),
                modifier = Modifier.size(16.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = labelColor.copy(alpha = labelColor.alpha * contentAlpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f * contentAlpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when {
            trailingBadgeCount > 0 -> {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeContainer,
                ) {
                    Text(
                        text = if (trailingBadgeCount > 99) "99+" else trailingBadgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 10.sp),
                        color = iconTint,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            trailingHint.isNotBlank() -> {
                Text(
                    text = trailingHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }
    }
}

private data class SharedAttachmentEntry(
    val message: ChatMessageEntity,
    val payload: ChatRichPayload,
)

@Composable
internal fun DesktopSharedMediaDialog(
    chatTitle: String,
    messages: List<ChatMessageEntity>,
    resolveFile: (ChatRichPayload) -> File?,
    onJumpToMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val mediaEntries =
        remember(messages) {
            messages
                .asReversed()
                .filter { !it.isDeleted && (it.messageType == ChatMessageType.PHOTO || it.messageType == ChatMessageType.VIDEO) }
                .mapNotNull { msg ->
                    ChatRichContentCodec.parsePayload(msg.payloadJson)?.let { SharedAttachmentEntry(msg, it) }
                }
        }
    val fileEntries =
        remember(messages) {
            messages
                .asReversed()
                .filter { !it.isDeleted && (it.messageType == ChatMessageType.FILE || it.messageType == ChatMessageType.AUDIO) }
                .mapNotNull { msg ->
                    ChatRichContentCodec.parsePayload(msg.payloadJson)?.let { SharedAttachmentEntry(msg, it) }
                }
        }
    val linkEntries =
        remember(messages) {
            val seen = LinkedHashSet<String>()
            val out = mutableListOf<Pair<ChatMessageEntity, String>>()
            messages.asReversed().filter { !it.isDeleted }.forEach { msg ->
                DesktopContextualActionEngine.extractUrls(msg.body).forEach { span ->
                    if (seen.add(span.url)) out.add(msg to span.url)
                }
            }
            out
        }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.widthIn(min = 440.dp, max = 560.dp).heightIn(max = 580.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Shared Media, Files & Links",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = chatTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close")
                    }
                }
                SecondaryTabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Media (${mediaEntries.size})") },
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Files (${fileEntries.size})") },
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Links (${linkEntries.size})") },
                    )
                }
                Box(modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 240.dp, max = 440.dp)) {
                    when (selectedTab) {
                        0 ->
                            SharedAttachmentList(
                                entries = mediaEntries,
                                emptyText = "No photos or videos shared yet",
                                resolveFile = resolveFile,
                                onJumpToMessage = {
                                    onDismiss()
                                    onJumpToMessage(it)
                                },
                            )
                        1 ->
                            SharedAttachmentList(
                                entries = fileEntries,
                                emptyText = "No documents or voice notes shared yet",
                                resolveFile = resolveFile,
                                onJumpToMessage = {
                                    onDismiss()
                                    onJumpToMessage(it)
                                },
                            )
                        else ->
                            SharedLinksList(
                                links = linkEntries,
                                onJumpToMessage = {
                                    onDismiss()
                                    onJumpToMessage(it)
                                },
                            )
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedAttachmentList(
    entries: List<SharedAttachmentEntry>,
    emptyText: String,
    resolveFile: (ChatRichPayload) -> File?,
    onJumpToMessage: (String) -> Unit,
) {
    if (entries.isEmpty()) {
        Box(modifier = Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
            Text(emptyText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(
                items = entries,
                key = { it.message.id },
                contentType = { it.message.messageType },
            ) { entry ->
                val file = remember(entry.payload.mediaId, entry.payload.fileName) { resolveFile(entry.payload) }
                val icon =
                    when (entry.message.messageType) {
                        ChatMessageType.VIDEO -> Icons.Outlined.Videocam
                        ChatMessageType.AUDIO -> Icons.Outlined.AudioFile
                        ChatMessageType.PHOTO -> Icons.Outlined.PhotoLibrary
                        else -> Icons.Outlined.Description
                    }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onJumpToMessage(entry.message.id) },
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.payload.fileName.ifBlank { entry.message.messageType },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${ChatRichContentFormatter.formatByteSize(entry.payload.sizeBytes)} • ${entry.message.sender}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (file != null && file.exists()) {
                            IconButton(
                                onClick = { runCatching { Desktop.getDesktop().open(file) } },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = "Open file",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedLinksList(
    links: List<Pair<ChatMessageEntity, String>>,
    onJumpToMessage: (String) -> Unit,
) {
    if (links.isEmpty()) {
        Box(modifier = Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
            Text("No links shared yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(
                items = links,
                key = { "${it.first.id}_${it.second}" },
                contentType = { "shared_link" },
            ) { (msg, url) ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onJumpToMessage(msg.id) },
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Outlined.Link,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = url,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = msg.sender,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { runCatching { Desktop.getDesktop().browse(URI(url)) } },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = "Open link",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
