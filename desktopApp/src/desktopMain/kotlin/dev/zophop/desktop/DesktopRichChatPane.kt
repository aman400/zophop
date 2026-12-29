package dev.zophop.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.core.ui.chat.widgets.ChatBubbleStyle
import dev.zophop.core.ui.chat.widgets.ChatCallHost
import dev.zophop.core.ui.chat.widgets.ChatCapabilities
import dev.zophop.core.ui.chat.widgets.ChatWidgetCapability
import dev.zophop.core.ui.chat.widgets.LocalChatCallHost
import dev.zophop.core.ui.chat.widgets.LocalChatCapabilities
import dev.zophop.core.ui.formatClockTime
import dev.zophop.core.ui.formatWithCachedPattern
import dev.zophop.core.ui.rememberUse24HourTime
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.ChatTransferState
import dev.zophop.desktop.widgets.DesktopChatLocationHost
import dev.zophop.desktop.widgets.DesktopChatMediaHost
import dev.zophop.desktop.widgets.DesktopChatTextHost
import dev.zophop.desktop.widgets.DesktopWidgetRegistry
import dev.zophop.desktop.widgets.LocalDesktopChatLocationHost
import dev.zophop.desktop.widgets.LocalDesktopChatMediaHost
import dev.zophop.desktop.widgets.LocalDesktopChatTextHost
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.calls.domain.P2pCallMediaType
import dev.zophop.plugin.immich.DesktopImmichAssetPickerDialog
import dev.zophop.plugin.immich.ImmichClient
import dev.zophop.plugin.immich.ImmichPushOutcome
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.util.Calendar
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

private val QUICK_EMOJIS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")
private val WHITESPACE_REGEX = Regex("\\s+")
internal val LocalDesktopListScrolling = compositionLocalOf { false }
private val EXTRA_REACTION_EMOJIS =
    listOf("🔥", "🎉", "👏", "💯", "😍", "🤔", "👀", "🥳", "✅", "❌", "🚀", "🤝")
private const val INITIAL_MESSAGE_LIMIT = 50
private const val MESSAGE_PAGE_INCREMENT = 50
private const val STICKY_DATE_AUTO_DISMISS_MS = 1400L
private const val STICKY_DATE_ARM_DELAY_MS = 120L
private const val TYPING_REFRESH_INTERVAL_MS = 2500L
private const val COPY_NOTICE_DISMISS_MS = 1500L
private const val TYPING_DOT_ANIM_MS = 320
private const val TYPING_DOT2_DELAY_MS = 110
private const val TYPING_DOT3_DELAY_MS = 220
private const val DESKTOP_FILE_COPY_BUFFER_BYTES = 262_144
private const val DESKTOP_FILE_PROGRESS_INTERVAL_NS = 60_000_000L

private data class DesktopPendingFileCopy(
    val fileName: String,
    val copiedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val queueIndex: Int = 1,
    val queueCount: Int = 1,
    val job: Job? = null,
)

@Composable
private fun DesktopAttachmentProcessingBanner(
    state: DesktopPendingFileCopy?,
    palette: DesktopChatPalette,
    onCancel: () -> Unit,
) {
    AnimatedVisibility(
        visible = state != null,
        enter = fadeIn(tween(140)) + slideInVertically { it / 2 },
        exit = fadeOut(tween(110)),
    ) {
        val current = state ?: return@AnimatedVisibility
        val progress =
            if (current.totalBytes > 0L) {
                (current.copiedBytes.toFloat() / current.totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
        val subtitle =
            buildString {
                if (current.queueCount > 1) {
                    append("File ${current.queueIndex}/${current.queueCount} • ")
                }
                if (current.totalBytes > 0L) {
                    val pct = ((progress ?: 0f) * 100f).toInt()
                    append(
                        "${ChatRichContentFormatter.formatByteSize(current.copiedBytes)} / ${
                            ChatRichContentFormatter.formatByteSize(current.totalBytes)
                        } ($pct%)",
                    )
                } else {
                    append("Processing file…")
                }
            }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(palette.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = palette.accent,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Default.Description,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = current.fileName.ifBlank { "Preparing file…" },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                color = palette.accent,
                                trackColor = palette.accent.copy(alpha = 0.18f),
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                color = palette.accent,
                                trackColor = palette.accent.copy(alpha = 0.18f),
                            )
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onCancel) {
                        Text("Cancel", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

private suspend fun copyFileWithProgress(
    source: File,
    target: File,
    onProgress: (copiedBytes: Long, totalBytes: Long) -> Unit,
) = withContext(Dispatchers.IO) {
    val ctx = coroutineContext
    val total = source.length().coerceAtLeast(0L)
    val buffer = ByteArray(DESKTOP_FILE_COPY_BUFFER_BYTES)
    var copied = 0L
    var lastEmitNs = 0L
    source.inputStream().use { input ->
        target.outputStream().use { output ->
            while (true) {
                ctx.ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                copied += read
                val now = System.nanoTime()
                if (lastEmitNs == 0L || (now - lastEmitNs) >= DESKTOP_FILE_PROGRESS_INTERVAL_NS) {
                    lastEmitNs = now
                    onProgress(copied, total)
                }
            }
            output.flush()
        }
    }
    onProgress(copied, total)
}

private enum class DesktopChatFilter {
    ALL,
    UNREAD,
    STARRED,
}

private enum class DesktopChatSortOption(
    val label: String,
) {
    RECENT("Most Recent"),
    UNREAD_FIRST("Unread First"),
    NAME_ASC("Name (A–Z)"),
}

private sealed interface DesktopChatListItem {
    val chatId: String
    val title: String
    val timestamp: Long
    val unreadCount: Int
    val thread: ChatThreadSummary?

    data class PeerItem(
        val peer: P2pPeerConfig,
        override val chatId: String,
        override val title: String,
        override val timestamp: Long,
        override val unreadCount: Int,
        override val thread: ChatThreadSummary?,
        val isNearby: Boolean,
    ) : DesktopChatListItem

    data class SinkItem(
        override val thread: ChatThreadSummary,
    ) : DesktopChatListItem {
        override val chatId: String get() = thread.chatId
        override val title: String
            get() = thread.chatTitle.ifBlank { thread.lastSender }.ifBlank { thread.chatId }
        override val timestamp: Long get() = thread.lastTimestamp
        override val unreadCount: Int get() = thread.unreadCount
    }
}

@Composable
fun DesktopChatsPane(
    container: DesktopAppContainer,
    onOpenPairDialog: () -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val credentials by container.credentialRepository.getAllCredentialsFlow().collectAsState(emptyList())
    val threads by container.chatRepository.getChatThreadsFlow().collectAsState(emptyList())
    val mdnsPeers by container.mdnsManager.discoveredPeers.collectAsState()
    val remoteTypingState by container.remoteTypingState.collectAsState()
    val liveSessions by container.locationManager.liveSessions.collectAsState()
    val localIdentity by container.localIdentity.collectAsState()
    val syncedCompanionPeers by container.companionClient.syncedPeers.collectAsState()
    val companionState by container.companionClient.state.collectAsState()
    val companionHasMoreOlderByChat by container.companionClient.hasMoreOlderByChat.collectAsState()
    val companionLoadingOlderChatIds by container.companionClient.loadingOlderChatIds.collectAsState()
    val profileImageVersion by DesktopProfileImageStore.imageVersion.collectAsState()
    val peers =
        remember(
            credentials,
            syncedCompanionPeers,
            companionState.operatingMode,
            companionState.primaryPeerId,
            profileImageVersion,
        ) {
            val localPeers = parsePeers(credentials)
            if (companionState.operatingMode == dev.zophop.data.AppSettings.DESKTOP_MODE_COMPANION) {
                val mappedSynced =
                    syncedCompanionPeers.map { sp ->
                        P2pPeerConfig(
                            peerId = sp.peerId,
                            name = sp.name.ifBlank { sp.deviceName },
                            deviceName = sp.deviceName,
                            username = sp.username,
                            primaryEndpoint = sp.primaryEndpoint,
                            fallbackEndpoint = sp.fallbackEndpoint,
                            lastSeenAt = sp.lastSeenAt,
                            avatarUri =
                                DesktopProfileImageStore.resolvePeerImagePath(
                                    container.profileDir,
                                    sp.peerId,
                                    isCover = false,
                                ),
                            coverUri =
                                DesktopProfileImageStore.resolvePeerImagePath(
                                    container.profileDir,
                                    sp.peerId,
                                    isCover = true,
                                ),
                        )
                    }
                val combined = LinkedHashMap<String, P2pPeerConfig>()
                mappedSynced.forEach { combined[it.peerId] = it }
                localPeers
                    .filter { !it.peerId.equals(companionState.primaryPeerId, ignoreCase = true) }
                    .forEach { combined.putIfAbsent(it.peerId, it) }
                combined.values.toList()
            } else {
                localPeers
            }
        }

    val allChatItems =
        remember(peers, threads, mdnsPeers) {
            val threadById = threads.associateBy { it.chatId }
            val peerChatIds = peers.map { peerChatId(it.peerId) }.toSet()
            val peerItems =
                peers.map { peer ->
                    val cid = peerChatId(peer.peerId)
                    val thread = threadById[cid]
                    DesktopChatListItem.PeerItem(
                        peer = peer,
                        chatId = cid,
                        title = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId },
                        timestamp = thread?.lastTimestamp ?: peer.lastSeenAt,
                        unreadCount = thread?.unreadCount ?: 0,
                        thread = thread,
                        isNearby = mdnsPeers.any { it.peerId == peer.peerId },
                    )
                }
            val unmatchedThreads = threads.filter { it.chatId !in peerChatIds }
            val inferredPeerItems =
                unmatchedThreads
                    .filter { thread ->
                        thread.chatId.startsWith("p2p:") ||
                            thread.lastSourceType.equals("P2P", ignoreCase = true)
                    }.map { thread ->
                        val inferredPeerId =
                            if (thread.chatId.startsWith("p2p:")) {
                                thread.chatId.removePrefix("p2p:").trim()
                            } else {
                                thread.chatId
                            }
                        val displayTitle =
                            thread.chatTitle.ifBlank {
                                thread.lastSender.takeIf { !it.equals("You", ignoreCase = true) }.orEmpty()
                            }.ifBlank { inferredPeerId.take(8) }
                        DesktopChatListItem.PeerItem(
                            peer =
                                P2pPeerConfig(
                                    peerId = inferredPeerId,
                                    name = displayTitle,
                                    deviceName = displayTitle,
                                    lastSeenAt = thread.lastTimestamp,
                                ),
                            chatId = thread.chatId,
                            title = displayTitle,
                            timestamp = thread.lastTimestamp,
                            unreadCount = thread.unreadCount,
                            thread = thread,
                            isNearby = mdnsPeers.any { it.peerId == inferredPeerId },
                        )
                    }
            val sinkItems =
                unmatchedThreads
                    .filterNot { thread ->
                        thread.chatId.startsWith("p2p:") ||
                            thread.lastSourceType.equals("P2P", ignoreCase = true)
                    }.map { DesktopChatListItem.SinkItem(thread = it) }
            (peerItems + inferredPeerItems + sinkItems).sortedByDescending { it.timestamp }
        }

    var searchQuery by remember { mutableStateOf("") }
    var chatFilter by remember { mutableStateOf(DesktopChatFilter.ALL) }
    var chatSort by remember { mutableStateOf(DesktopChatSortOption.RECENT) }
    var showChatSortMenu by remember { mutableStateOf(false) }
    var selectedChatId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(allChatItems) {
        if (selectedChatId == null || allChatItems.none { it.chatId == selectedChatId }) {
            selectedChatId = allChatItems.firstOrNull()?.chatId
        }
    }

    val activeItem = allChatItems.firstOrNull { it.chatId == selectedChatId }
    val selectedPeer = (activeItem as? DesktopChatListItem.PeerItem)?.peer
    val activeSinkThread = (activeItem as? DesktopChatListItem.SinkItem)?.thread
    val activeChatId = activeItem?.chatId.orEmpty()
    val isPeerTyping = selectedPeer?.let { remoteTypingState[it.peerId] == true } ?: false

    var messageSearchQuery by remember { mutableStateOf("") }
    var showMessageSearch by remember { mutableStateOf(false) }
    var inChatMatchCursor by remember { mutableStateOf(0) }
    var replyTarget by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var editTarget by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var pendingDeleteMessages by remember { mutableStateOf<Pair<List<ChatMessageEntity>, P2pPeerConfig?>?>(null) }
    var pendingDeleteChatId by remember { mutableStateOf<Pair<String, String>?>(null) }
    var forwardTarget by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var messageInfoTarget by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var peerProfileToShow by remember { mutableStateOf<P2pPeerConfig?>(null) }
    var showHeaderMenu by remember { mutableStateOf(false) }
    var showSharedMediaDialog by remember { mutableStateOf(false) }
    var isRefreshingChat by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var copyNotice by remember { mutableStateOf<String?>(null) }
    var pendingMediaFiles by remember(activeChatId) { mutableStateOf<List<File>>(emptyList()) }
    var pendingMediaCaption by remember(activeChatId) { mutableStateOf("") }
    var pendingMediaHd by remember(activeChatId) { mutableStateOf(false) }
    var showImmichPicker by remember(activeChatId) { mutableStateOf(false) }
    val immichConfigs = remember(credentials) { ImmichClient.resolveConfigs(credentials) }
    var isDragOverChatPane by remember(activeChatId) { mutableStateOf(false) }
    var processingDocument by remember(activeChatId) { mutableStateOf<DesktopPendingFileCopy?>(null) }

    DisposableEffect(activeChatId) {
        onDispose {
            processingDocument?.job?.cancel()
            processingDocument = null
        }
    }

    LaunchedEffect(activeChatId) {
        showMessageSearch = false
        messageSearchQuery = ""
        inChatMatchCursor = 0
    }

    val messageLimitFlow = remember(activeChatId) { MutableStateFlow(INITIAL_MESSAGE_LIMIT) }
    val messageLimit by messageLimitFlow.collectAsState()
    val isSearchingFlow = remember(activeChatId) { MutableStateFlow(false) }
    LaunchedEffect(activeChatId, showMessageSearch, messageSearchQuery) {
        isSearchingFlow.value = showMessageSearch && messageSearchQuery.isNotBlank()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val rawMessages by
        remember(activeChatId) {
            combine(messageLimitFlow, isSearchingFlow) { limit, searching ->
                if (searching) 0 else limit
            }.distinctUntilChanged()
                .flatMapLatest { effectiveLimit ->
                    if (activeChatId.isBlank()) {
                        flowOf(emptyList())
                    } else {
                        container.chatRepository.getMessagesForChatFlow(activeChatId, effectiveLimit)
                    }
                }
        }.collectAsState(emptyList())
    val totalMessageCount by
        remember(activeChatId) {
            if (activeChatId.isBlank()) {
                flowOf(0)
            } else {
                container.chatRepository.getMessageCountForChatFlow(activeChatId)
            }
        }.collectAsState(0)
    val reactions by
        remember(activeChatId) {
            container.chatRepository.getReactionsForChatFlow(activeChatId)
        }.collectAsState(emptyList())
    val reactionsByMessageId =
        remember(reactions) {
            reactions.filter { !it.isRemoved }.groupBy { it.messageId }
        }
    var localPeerId by remember(container) { mutableStateOf<String?>(null) }
    LaunchedEffect(container) {
        localPeerId = withContext(Dispatchers.IO) { P2pIdentityStore.ensureLocalIdentity(container.credentialRepository).peerId }
    }
    val pinnedMessage by
        remember(activeChatId) {
            if (activeChatId.isBlank()) {
                flowOf(null)
            } else {
                container.chatRepository.getPinnedMessageForChatFlow(activeChatId)
            }
        }.collectAsState(null)
    val starredMessages by
        remember(activeChatId) {
            if (activeChatId.isBlank()) {
                flowOf(emptyList())
            } else {
                container.chatRepository.getStarredMessagesForChatFlow(activeChatId)
            }
        }.collectAsState(emptyList())
    val allStarredMessages by
        remember(container) {
            container.chatRepository.getAllStarredMessagesFlow()
        }.collectAsState(emptyList())
    var showStarredPanel by remember(activeChatId) { mutableStateOf(false) }
    var pendingScrollMessageId by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val use24Hour = rememberUse24HourTime()
    val enableSmartChatActions by
        produceState(initialValue = true, key1 = activeChatId) {
            value =
                withContext(Dispatchers.IO) {
                    container.settingsRepository.getSettings().enableSmartChatActions
                }
        }
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val palette = rememberDesktopChatPalette(isDark)

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val listState = remember(activeChatId) { LazyListState() }
    var unreadCountBelow by remember(activeChatId) { mutableIntStateOf(0) }
    var initializedScroll by remember(activeChatId) { mutableStateOf(false) }
    var lastKnownBottomMessageId by remember(activeChatId) { mutableStateOf<String?>(null) }
    var highlightedMessageId by remember(activeChatId) { mutableStateOf<String?>(null) }
    var viewerState by remember(activeChatId) { mutableStateOf<Pair<List<Pair<ChatMessageEntity, ChatRichPayload>>, Int>?>(null) }
    var videoWindowTarget by remember { mutableStateOf<Pair<ChatRichPayload, String>?>(null) }
    var activeLocationMap by remember(activeChatId) { mutableStateOf<Pair<ChatMessageEntity, ChatRichPayload>?>(null) }
    var pendingOpenLiveSession by remember { mutableStateOf<DesktopLiveLocationSession?>(null) }

    LaunchedEffect(activeChatId, pendingOpenLiveSession) {
        val pending = pendingOpenLiveSession ?: return@LaunchedEffect
        val targetPeer = selectedPeer ?: return@LaunchedEffect
        if (pending.chatId == activeChatId || pending.peerId.equals(targetPeer.peerId, ignoreCase = true)) {
            val peerTitle = activeItem.title.ifBlank { targetPeer.name.ifBlank { targetPeer.deviceName }.ifBlank { targetPeer.peerId } }
            val matchingMsg =
                rawMessages.lastOrNull {
                    it.messageType.equals(ChatMessageType.LOCATION, ignoreCase = true) &&
                        ChatRichContentCodec.parsePayload(it.payloadJson)?.liveSessionId == pending.sessionId
                }
            val payload =
                matchingMsg?.let { ChatRichContentCodec.parsePayload(it.payloadJson) }
                    ?: ChatRichPayload(
                        latitude = pending.latitude,
                        longitude = pending.longitude,
                        accuracyMeters = pending.accuracyMeters,
                        liveSessionId = pending.sessionId,
                        liveMode = pending.mode,
                        liveExpiresAtMs = pending.expiresAtMs,
                        locationUpdatedAtMs = pending.updatedAtMs,
                        isLiveActive = true,
                        isApproximate = pending.isApproximate,
                    )
            activeLocationMap =
                (
                    matchingMsg ?: ChatMessageEntity(
                        id = pending.sessionId,
                        chatId = activeChatId,
                        chatTitle = peerTitle,
                        sender = if (pending.isOutgoing) "You" else peerTitle,
                        body = "",
                        direction = if (pending.isOutgoing) ChatDirection.OUTGOING else ChatDirection.INCOMING,
                        messageType = ChatMessageType.LOCATION,
                    )
                ) to payload
            pendingOpenLiveSession = null
        }
    }

    LaunchedEffect(highlightedMessageId) {
        if (highlightedMessageId != null) {
            delay(1600L.milliseconds)
            highlightedMessageId = null
        }
    }

    LaunchedEffect(copyNotice) {
        if (copyNotice != null) {
            delay(COPY_NOTICE_DISMISS_MS.milliseconds)
            copyNotice = null
        }
    }

    LaunchedEffect(activeChatId) {
        if (activeChatId.isNotBlank()) {
            container.markChatAsReadWithSync(activeChatId)
        }
        replyTarget = null
    }

    val latestSelectedPeer by rememberUpdatedState(selectedPeer)
    LaunchedEffect(activeChatId) {
        var lastSentActive = false
        var lastActiveSignalAtMs = 0L
        snapshotFlow { draft.isNotEmpty() to draft.length }
            .collect { (isTypingNow, _) ->
                val targetPeer = latestSelectedPeer ?: return@collect
                val now = System.currentTimeMillis()
                if (isTypingNow) {
                    if (!lastSentActive || now - lastActiveSignalAtMs >= TYPING_REFRESH_INTERVAL_MS) {
                        scope.launch { container.sendTypingSignal(targetPeer, activeChatId, true) }
                        lastSentActive = true
                        lastActiveSignalAtMs = now
                    }
                } else if (lastSentActive) {
                    scope.launch { container.sendTypingSignal(targetPeer, activeChatId, false) }
                    lastSentActive = false
                    lastActiveSignalAtMs = 0L
                }
            }
    }

    val canReadChats = companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_READ)
    val canReadWorkflowSinks = companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.WORKFLOW_SINK_READ)
    val unreadThreadCount = remember(allChatItems, canReadChats, canReadWorkflowSinks) {
        if (!canReadChats) {
            0
        } else {
            allChatItems.count {
                it.unreadCount > 0 && (canReadWorkflowSinks || it !is DesktopChatListItem.SinkItem)
            }
        }
    }
    val filteredChatItems =
        remember(allChatItems, searchQuery, chatFilter, chatSort, canReadChats, canReadWorkflowSinks) {
            if (!canReadChats) return@remember emptyList()
            val q = searchQuery.trim().lowercase()
            val matched =
                allChatItems.filter { item ->
                    if (!canReadWorkflowSinks && item is DesktopChatListItem.SinkItem) return@filter false
                    val matchesFilter =
                        when (chatFilter) {
                            DesktopChatFilter.ALL, DesktopChatFilter.STARRED -> true
                            DesktopChatFilter.UNREAD -> item.unreadCount > 0
                        }
                    val matchesSearch =
                        when (item) {
                            is DesktopChatListItem.PeerItem ->
                                q.isBlank() ||
                                    item.title.lowercase().contains(q) ||
                                    item.peer.deviceName.lowercase().contains(q) ||
                                    item.peer.username.lowercase().contains(q) ||
                                    item.peer.peerId.lowercase().contains(q) ||
                                    item.thread?.lastBody.orEmpty().lowercase().contains(q) ||
                                    item.thread?.lastSender.orEmpty().lowercase().contains(q)
                            is DesktopChatListItem.SinkItem ->
                                q.isBlank() ||
                                    item.title.lowercase().contains(q) ||
                                    item.thread.lastWorkflowName.lowercase().contains(q) ||
                                    item.thread.lastSourceType.lowercase().contains(q) ||
                                    item.thread.lastTopic.lowercase().contains(q) ||
                                    item.thread.lastBody.lowercase().contains(q)
                        }
                    matchesFilter && matchesSearch
                }
            when (chatSort) {
                DesktopChatSortOption.RECENT -> matched.sortedByDescending { it.timestamp }
                DesktopChatSortOption.UNREAD_FIRST ->
                    matched.sortedWith(compareByDescending<DesktopChatListItem> { it.unreadCount > 0 }.thenByDescending { it.timestamp })
                DesktopChatSortOption.NAME_ASC -> matched.sortedBy { it.title.lowercase() }
            }
        }
    val starredPreviewPairs =
        remember(allStarredMessages) {
            allStarredMessages.map { msg -> msg to formatDesktopMessagePreview(msg).lowercase() }
        }
    val filteredStarredGlobal =
        remember(starredPreviewPairs, searchQuery) {
            val q = searchQuery.trim().lowercase()
            if (q.isBlank()) {
                starredPreviewPairs.map { it.first }
            } else {
                starredPreviewPairs
                    .filter { (msg, previewLower) ->
                        msg.chatTitle.lowercase().contains(q) ||
                            msg.sender.lowercase().contains(q) ||
                            previewLower.contains(q)
                    }.map { it.first }
            }
        }

    val isSearching = showMessageSearch && messageSearchQuery.isNotBlank()
    val isCompanionMode = companionState.operatingMode == dev.zophop.data.AppSettings.DESKTOP_MODE_COMPANION
    val companionHasMoreOlder = isCompanionMode && (companionHasMoreOlderByChat[activeChatId] == true)
    val companionIsLoadingOlder = isCompanionMode && (activeChatId in companionLoadingOlderChatIds)
    val remainingOlderCount = (totalMessageCount - rawMessages.size).coerceAtLeast(0)
    val hasMoreHistory = !isSearching && (remainingOlderCount > 0 || companionHasMoreOlder)
    val canShowLess = !isSearching && messageLimit > INITIAL_MESSAGE_LIMIT && rawMessages.size > INITIAL_MESSAGE_LIMIT
    val visibleMessages = rawMessages
    val matchingMessageIds =
        remember(rawMessages, showMessageSearch, messageSearchQuery) {
            val q = messageSearchQuery.trim().lowercase()
            if (!showMessageSearch || q.isBlank()) {
                emptyList()
            } else {
                rawMessages
                    .filter { msg ->
                        msg.body.lowercase().contains(q) ||
                            msg.sender.lowercase().contains(q) ||
                            formatDesktopMessagePreview(msg).lowercase().contains(q)
                    }.map { it.id }
            }
        }
    val messagesById = remember(rawMessages) { rawMessages.associateBy { it.id } }
    val timelineItems = remember(visibleMessages) { buildDesktopTimelineItems(visibleMessages) }
    val reversedTimelineItems = remember(timelineItems) { timelineItems.asReversed() }
    val scrollToMessage: (String) -> Unit = { targetId ->
        val idx = reversedTimelineItems.indexOfFirst { targetId in it.messageIds }
        if (idx >= 0) {
            scope.launch {
                listState.animateScrollToItem(idx + if (isPeerTyping) 1 else 0)
                highlightedMessageId = targetId
            }
        } else {
            // Message is older than the current page; load full history and jump once loaded.
            messageLimitFlow.value = 0
            pendingScrollMessageId = targetId
        }
    }

    LaunchedEffect(showMessageSearch, messageSearchQuery, matchingMessageIds) {
        if (!showMessageSearch || messageSearchQuery.isBlank() || matchingMessageIds.isEmpty()) {
            inChatMatchCursor = 0
            return@LaunchedEffect
        }
        val latestIdx = matchingMessageIds.lastIndex
        inChatMatchCursor = latestIdx
        val targetId = matchingMessageIds[latestIdx]
        val itemIdx = reversedTimelineItems.indexOfFirst { targetId in it.messageIds }
        if (itemIdx >= 0) {
            listState.animateScrollToItem(itemIdx + if (isPeerTyping) 1 else 0)
            highlightedMessageId = targetId
        }
    }

    LaunchedEffect(activeChatId, reversedTimelineItems, pendingScrollMessageId) {
        val targetId = pendingScrollMessageId ?: return@LaunchedEffect
        val idx = reversedTimelineItems.indexOfFirst { targetId in it.messageIds }
        if (idx >= 0) {
            pendingScrollMessageId = null
            listState.animateScrollToItem(idx + if (isPeerTyping) 1 else 0)
            highlightedMessageId = targetId
        }
    }
    val showScrollToBottom by
        remember(listState) {
            derivedStateOf {
                listState.firstVisibleItemIndex > 1
            }
        }

    val latestRawMessages by rememberUpdatedState(rawMessages)
    LaunchedEffect(listState, activeChatId) {
        snapshotFlow { !listState.canScrollBackward }
            .distinctUntilChanged()
            .collect { atBottom ->
                if (atBottom) {
                    unreadCountBelow = 0
                    if (activeChatId.isNotBlank() && latestRawMessages.any { !it.isRead }) {
                        container.markChatAsReadWithSync(activeChatId)
                    }
                }
            }
    }

    LaunchedEffect(activeChatId, rawMessages.lastOrNull()?.id) {
        val currentLastMsg = rawMessages.lastOrNull()
        if (reversedTimelineItems.isNotEmpty() && currentLastMsg != null) {
            val isNewBottomMessage =
                lastKnownBottomMessageId != null && currentLastMsg.id != lastKnownBottomMessageId
            if (!initializedScroll) {
                listState.scrollToItem(0)
                initializedScroll = true
            } else if (isNewBottomMessage) {
                val latestIsOutgoing = currentLastMsg.direction == ChatDirection.OUTGOING
                val nearBottom = listState.firstVisibleItemIndex <= 3
                val shouldScrollToLatest = latestIsOutgoing || nearBottom
                if (shouldScrollToLatest) {
                    scope.launch {
                        yield()
                        if (reversedTimelineItems.isNotEmpty()) {
                            listState.scrollToItem(0)
                        }
                    }
                    unreadCountBelow = 0
                    if (activeChatId.isNotBlank() && rawMessages.any { !it.isRead }) {
                        container.markChatAsReadWithSync(activeChatId)
                    }
                } else {
                    unreadCountBelow++
                }
            }
            lastKnownBottomMessageId = currentLastMsg.id
        }
    }

    LaunchedEffect(activeChatId, isPeerTyping) {
        if (isPeerTyping && initializedScroll && !listState.isScrollInProgress) {
            val nearBottom = listState.firstVisibleItemIndex <= 2 || !listState.canScrollBackward
            if (nearBottom) {
                yield()
                listState.animateScrollToItem(0)
            }
        }
    }

    Row(modifier = Modifier.fillMaxSize()) {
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
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search or start a chat", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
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
                        onClick = { chatFilter = DesktopChatFilter.ALL },
                        label = { Text("All") },
                    )
                    FilterChip(
                        selected = chatFilter == DesktopChatFilter.UNREAD,
                        onClick = { chatFilter = DesktopChatFilter.UNREAD },
                        label = { Text(if (unreadThreadCount > 0) "Unread ($unreadThreadCount)" else "Unread") },
                    )
                    FilterChip(
                        selected = chatFilter == DesktopChatFilter.STARRED,
                        onClick = { chatFilter = DesktopChatFilter.STARRED },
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
                                        chatSort = option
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
                                                selectedChatId = msg.chatId
                                                showStarredPanel = false
                                                messageLimitFlow.value = 0
                                                pendingScrollMessageId = msg.id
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
                            TextButton(onClick = { searchQuery = "" }) {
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
                                        ).clickable { selectedChatId = item.chatId }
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
                                                                selectedChatId = item.chatId
                                                                pendingOpenLiveSession = rowIncomingLive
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
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Right WhatsApp-style Active Conversation Pane
        val canDropFiles =
            selectedPeer != null &&
                companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND)
        val latestSelectedPeer by rememberUpdatedState(selectedPeer)
        val latestReplyTarget by rememberUpdatedState(replyTarget)
        val latestCanDrop by rememberUpdatedState(canDropFiles)
        val sendDocumentsHelper: (P2pPeerConfig, List<File>) -> Unit = { targetPeer, files ->
            val cleanFiles = files.filter { it.exists() && it.isFile }
            if (cleanFiles.isNotEmpty()) {
                val currentReply = latestReplyTarget
                replyTarget = null
                processingDocument?.job?.cancel()
                val first = cleanFiles.first()
                lateinit var activeJob: Job
                activeJob =
                    scope.launch(start = CoroutineStart.LAZY) {
                        try {
                            cleanFiles.forEachIndexed { idx, chosen ->
                                val totalBytes = chosen.length().coerceAtLeast(0L)
                                processingDocument =
                                    DesktopPendingFileCopy(
                                        fileName = chosen.name,
                                        copiedBytes = 0L,
                                        totalBytes = totalBytes,
                                        queueIndex = idx + 1,
                                        queueCount = cleanFiles.size,
                                        job = activeJob,
                                    )
                                val mediaId = UUID.randomUUID().toString()
                                val cachedTarget = container.mediaTargetFile(mediaId, chosen.name)
                                val copyRes =
                                    try {
                                        withContext(Dispatchers.IO) {
                                            container.mediaDir.mkdirs()
                                            val usable = container.mediaDir.usableSpace
                                            val needed = totalBytes + ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES
                                            if (usable in 1L until needed) {
                                                throw java.io.IOException("Not enough free disk space to stage attachment")
                                            }
                                        }
                                        copyFileWithProgress(
                                            source = chosen,
                                            target = cachedTarget,
                                            onProgress = { copied, total ->
                                                scope.launch(Dispatchers.Main.immediate) {
                                                    val current = processingDocument
                                                    if (current?.job === activeJob) {
                                                        processingDocument =
                                                            current.copy(
                                                                copiedBytes = copied,
                                                                totalBytes = total,
                                                            )
                                                    }
                                                }
                                            },
                                        )
                                        Result.success(Unit)
                                    } catch (ce: CancellationException) {
                                        cachedTarget.delete()
                                        throw ce
                                    } catch (t: Throwable) {
                                        cachedTarget.delete()
                                        Result.failure(t)
                                    }
                                if (copyRes.isFailure) {
                                    statusMessage = copyRes.exceptionOrNull()?.message ?: "Failed to stage attachment"
                                    return@forEachIndexed
                                }
                                val rawBytes =
                                    withContext(Dispatchers.IO) {
                                        chosen.takeIf { totalBytes <= ChatRichLimits.MAX_INLINE_TRANSFER_BYTES }
                                            ?.let { runCatching { it.readBytes() }.getOrNull() }
                                    }
                                val payload =
                                    ChatRichPayload(
                                        mediaId = mediaId,
                                        fileName = chosen.name,
                                        mimeType = DesktopMediaHelper.guessMimeType(chosen.name),
                                        sizeBytes = totalBytes,
                                        transferStatus = ChatTransferState.COMPLETED,
                                    )
                                val res =
                                    container.sendChatMessage(
                                        peer = targetPeer,
                                        body = chosen.name,
                                        replyTo = if (idx == 0) currentReply else null,
                                        messageType = ChatMessageType.FILE,
                                        payloadJson = ChatRichContentCodec.encodePayload(payload),
                                        mediaBytes = rawBytes,
                                    )
                                statusMessage = res.exceptionOrNull()?.message
                            }
                        } finally {
                            if (processingDocument?.job === activeJob) {
                                processingDocument = null
                            }
                        }
                    }
                processingDocument =
                    DesktopPendingFileCopy(
                        fileName = first.name,
                        copiedBytes = 0L,
                        totalBytes = first.length().coerceAtLeast(0L),
                        queueIndex = 1,
                        queueCount = cleanFiles.size,
                        job = activeJob,
                    )
                activeJob.start()
            }
        }
        val latestSendDocumentsHelper by rememberUpdatedState(sendDocumentsHelper)
        val chatDropTarget =
            remember(activeChatId) {
                @OptIn(ExperimentalComposeUiApi::class)
                object : DragAndDropTarget {
                    override fun onEntered(event: DragAndDropEvent) {
                        if (latestCanDrop) isDragOverChatPane = true
                    }

                    override fun onExited(event: DragAndDropEvent) {
                        isDragOverChatPane = false
                    }

                    override fun onEnded(event: DragAndDropEvent) {
                        isDragOverChatPane = false
                    }

                    override fun onDrop(event: DragAndDropEvent): Boolean {
                        isDragOverChatPane = false
                        if (!latestCanDrop) return false
                        val dropped = extractDroppedFiles(event)
                        if (dropped.isEmpty()) return false
                        val (media, docs) =
                            dropped.partition {
                                it.extension.lowercase(java.util.Locale.ROOT) in PHOTO_VIDEO_EXTENSIONS
                            }
                        if (media.isNotEmpty()) {
                            pendingMediaFiles = (pendingMediaFiles + media).take(DESKTOP_MAX_MEDIA_SELECTION)
                        }
                        if (docs.isNotEmpty()) {
                            latestSelectedPeer?.let { targetPeer ->
                                latestSendDocumentsHelper(targetPeer, docs)
                            }
                        }
                        return true
                    }
                }
            }
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .dragAndDropTarget(
                        shouldStartDragAndDrop = { event ->
                            @OptIn(ExperimentalComposeUiApi::class)
                            (latestCanDrop && hasDroppedFileFlavor(event))
                        },
                        target = chatDropTarget,
                    ),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                val item = activeItem
                val peer = selectedPeer
                val isHiddenSink = item is DesktopChatListItem.SinkItem && !canReadWorkflowSinks
                if (!canReadChats) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp),
                            )
                            Text("Chat reading disabled", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Enable Chat Read permission on your linked phone to view messages.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else if (isHiddenSink) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp),
                            )
                            Text("Workflow feeds disabled", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Enable Workflow Sink Read permission on your linked phone to view this feed.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else if (item == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp),
                            )
                            Text("ZopHop for Desktop", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Select a chat or Message Sink thread to view messages.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    val peerName = item.title
                    val chatId = item.chatId
                    val isNearby = peer != null && mdnsPeers.any { it.peerId == peer.peerId }
                    val canViewLocation = companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.LOCATION_VIEW)
                    val activeLiveForChat =
                        if (peer != null && canViewLocation) {
                            liveSessions.values.firstOrNull {
                                (it.chatId == chatId || it.peerId.equals(peer.peerId, ignoreCase = true)) && it.isEffectivelyActive()
                            }
                        } else {
                            null
                        }
                    val activeIncomingLiveForChat = activeLiveForChat?.takeIf { !it.isOutgoing }
                    val openLiveSessionMap: (DesktopLiveLocationSession) -> Unit = { activeSession ->
                        val matchingMsg =
                            rawMessages.lastOrNull {
                                it.messageType.equals(ChatMessageType.LOCATION, ignoreCase = true) &&
                                    ChatRichContentCodec.parsePayload(it.payloadJson)?.liveSessionId == activeSession.sessionId
                            }
                        val payload =
                            matchingMsg?.let { ChatRichContentCodec.parsePayload(it.payloadJson) }
                                ?: ChatRichPayload(
                                    latitude = activeSession.latitude,
                                    longitude = activeSession.longitude,
                                    accuracyMeters = activeSession.accuracyMeters,
                                    liveSessionId = activeSession.sessionId,
                                    liveMode = activeSession.mode,
                                    liveExpiresAtMs = activeSession.expiresAtMs,
                                    locationUpdatedAtMs = activeSession.updatedAtMs,
                                    isLiveActive = true,
                                    isApproximate = activeSession.isApproximate,
                                )
                        activeLocationMap =
                            (
                                matchingMsg ?: ChatMessageEntity(
                                    id = activeSession.sessionId,
                                    chatId = chatId,
                                    chatTitle = peerName,
                                    sender = if (activeSession.isOutgoing) "You" else peerName,
                                    body = "",
                                    direction = if (activeSession.isOutgoing) ChatDirection.OUTGOING else ChatDirection.INCOMING,
                                    messageType = ChatMessageType.LOCATION,
                                )
                            ) to payload
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier =
                                        if (peer != null) {
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { peerProfileToShow = peer }
                                                .padding(end = 8.dp, top = 2.dp, bottom = 2.dp)
                                        } else {
                                            Modifier
                                        },
                                ) {
                                    if (peer != null) {
                                        PeerAvatar(name = peerName, sizeDp = 40, avatarUri = peer.avatarUri)
                                    } else {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.size(40.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Default.AccountTree,
                                                    contentDescription = "Workflow Sink",
                                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    }
                                    Column {
                                        Text(peerName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        val subtitleText =
                                            when {
                                                peer != null && isPeerTyping -> "typing..."
                                                peer != null && isNearby -> "online • LAN"
                                                peer != null -> peer.primaryEndpoint.ifBlank { "end-to-end encrypted" }
                                                else -> {
                                                    val sinkSource =
                                                        activeSinkThread?.lastWorkflowName?.takeIf { it.isNotBlank() }
                                                            ?: activeSinkThread?.lastSourceType?.takeIf { it.isNotBlank() }
                                                            ?: "Message Sink"
                                                    val count = activeSinkThread?.messageCount ?: rawMessages.size
                                                    "$sinkSource • $count message${if (count == 1) "" else "s"}"
                                                }
                                            }
                                        Text(
                                            subtitleText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color =
                                                if (peer != null && (isPeerTyping || isNearby)) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    if (activeIncomingLiveForChat != null) {
                                        Box(
                                            modifier =
                                                Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { openLiveSessionMap(activeIncomingLiveForChat) }
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            DesktopLiveLocationFreshnessIcon(
                                                updatedAtMs = activeIncomingLiveForChat.updatedAtMs,
                                                containerHeight = 26.dp,
                                                iconSize = 22.dp,
                                            )
                                        }
                                    }
                                    val sharedItemsCount =
                                        remember(rawMessages) {
                                            rawMessages.count { msg ->
                                                !msg.isDeleted &&
                                                    (
                                                        msg.messageType == ChatMessageType.PHOTO ||
                                                            msg.messageType == ChatMessageType.VIDEO ||
                                                            msg.messageType == ChatMessageType.FILE ||
                                                            msg.messageType == ChatMessageType.AUDIO ||
                                                            (
                                                                msg.body.contains('.') &&
                                                                    DesktopContextualActionEngine.extractUrls(msg.body).isNotEmpty()
                                                            )
                                                    )
                                            }
                                        }
                                    val activeUnreadCount = activeItem.unreadCount
                                    if (peer != null) {
                                        val canCallMedia =
                                            companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_CONTROL) &&
                                                companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_MEDIA)
                                        val callTint =
                                            if (canCallMedia) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                            }
                                        IconButton(
                                            enabled = canCallMedia,
                                            onClick = {
                                                container.callCoordinator.startOutgoingCall(
                                                    peerId = peer.peerId,
                                                    peerName = peerName,
                                                    chatId = chatId,
                                                    mediaType = P2pCallMediaType.VIDEO,
                                                )
                                            },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                Icons.Outlined.Videocam,
                                                contentDescription = if (canCallMedia) "Video Call" else "Video Call (disabled by phone)",
                                                tint = callTint,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            enabled = canCallMedia,
                                            onClick = {
                                                container.callCoordinator.startOutgoingCall(
                                                    peerId = peer.peerId,
                                                    peerName = peerName,
                                                    chatId = chatId,
                                                    mediaType = P2pCallMediaType.AUDIO,
                                                )
                                            },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                Icons.Outlined.Call,
                                                contentDescription = if (canCallMedia) "Audio Call" else "Audio Call (disabled by phone)",
                                                tint = callTint,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { showStarredPanel = !showStarredPanel },
                                        modifier =
                                            Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (showStarredPanel) {
                                                        Color(0xFFEAB308).copy(alpha = 0.16f)
                                                    } else {
                                                        Color.Transparent
                                                    },
                                                ),
                                    ) {
                                        Icon(
                                            if (showStarredPanel || starredMessages.isNotEmpty()) Icons.Default.Star else Icons.Outlined.StarOutline,
                                            contentDescription = "Starred Messages",
                                            tint =
                                                if (showStarredPanel || starredMessages.isNotEmpty()) {
                                                    Color(0xFFEAB308)
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (showMessageSearch) {
                                                showMessageSearch = false
                                                messageSearchQuery = ""
                                                inChatMatchCursor = 0
                                            } else {
                                                showMessageSearch = true
                                            }
                                        },
                                        modifier =
                                            Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (showMessageSearch) {
                                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                                    } else {
                                                        Color.Transparent
                                                    },
                                                ),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Search,
                                            contentDescription = "Search Messages",
                                            tint =
                                                if (showMessageSearch) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Box {
                                        IconButton(
                                            onClick = { showHeaderMenu = true },
                                            modifier =
                                                Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (showHeaderMenu) {
                                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                                        } else {
                                                            Color.Transparent
                                                        },
                                                    ),
                                        ) {
                                            Icon(
                                                Icons.Outlined.MoreVert,
                                                contentDescription = "More options",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        DesktopChatHeaderDropdownMenu(
                                            expanded = showHeaderMenu,
                                            isRefreshing = isRefreshingChat,
                                            starredCount = starredMessages.size,
                                            sharedItemsCount = sharedItemsCount,
                                            actions =
                                                ChatHeaderMenuActions(
                                                    onOpenContactInfo = peer?.let { target -> { peerProfileToShow = target } },
                                                    onRefresh = {
                                                        if (!isRefreshingChat) {
                                                            isRefreshingChat = true
                                                            scope.launch {
                                                                if (isCompanionMode) {
                                                                    container.companionClient.requestInitialOrCatchUpSync()
                                                                    container.companionClient.requestPeerProfiles()
                                                                    statusMessage = "Synced with linked phone."
                                                                } else {
                                                                    val me = localIdentity
                                                                    if (me != null) {
                                                                        container.registerMdnsForIdentity(me, container.serverPort.value)
                                                                    }
                                                                    statusMessage = "Refreshed nearby devices."
                                                                }
                                                                isRefreshingChat = false
                                                            }
                                                        }
                                                    },
                                                    onToggleSearch = {
                                                        if (showMessageSearch) {
                                                            showMessageSearch = false
                                                            messageSearchQuery = ""
                                                            inChatMatchCursor = 0
                                                        } else {
                                                            showMessageSearch = true
                                                        }
                                                    },
                                                    onToggleStarred = { showStarredPanel = !showStarredPanel },
                                                    onMarkAsRead =
                                                        if (activeUnreadCount > 0) {
                                                            { scope.launch { container.markChatAsReadWithSync(chatId) } }
                                                        } else {
                                                            null
                                                        },
                                                    onOpenSharedMedia = { showSharedMediaDialog = true },
                                                    onOpenLiveLocation =
                                                        if (companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.LOCATION_VIEW)) {
                                                            activeIncomingLiveForChat?.let { live -> { openLiveSessionMap(live) } }
                                                        } else {
                                                            null
                                                        },
                                                    onOpenSettings = onOpenSettings,
                                                    onClearHistory = { pendingDeleteChatId = chatId to peerName },
                                                ),
                                            onDismiss = { showHeaderMenu = false },
                                        )
                                    }
                                }
                            }
                            if (isRefreshingChat) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                            }
                            if (showStarredPanel) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(0.5.dp, palette.incomingBorder.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(Icons.Default.Star, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                                Text(
                                                    "Starred Messages (${starredMessages.size})",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                            IconButton(onClick = { showStarredPanel = false }, modifier = Modifier.size(24.dp)) {
                                                Icon(Icons.Default.Close, contentDescription = "Close starred", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                        if (starredMessages.isEmpty()) {
                                            Text(
                                                "No starred messages in this chat yet.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        } else {
                                            starredMessages.take(8).forEach { starred ->
                                                val preview = remember(starred) { formatDesktopMessagePreview(starred).replace('\n', ' ') }
                                                Surface(
                                                    color = MaterialTheme.colorScheme.surface,
                                                    shape = RoundedCornerShape(10.dp),
                                                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                                    modifier =
                                                        Modifier.fillMaxWidth().clickable {
                                                            showStarredPanel = false
                                                            scrollToMessage(starred.id)
                                                        },
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                            ) {
                                                                Text(
                                                                    starred.sender,
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = palette.accent,
                                                                )
                                                                Text(
                                                                    formatClockTime(starred.timestamp, use24Hour = use24Hour),
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                )
                                                            }
                                                            Text(
                                                                preview,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                        IconButton(
                                                            onClick = { scope.launch { container.toggleStarWithSync(starred) } },
                                                            modifier = Modifier.size(22.dp),
                                                        ) {
                                                            Icon(Icons.Default.Close, contentDescription = "Unstar", modifier = Modifier.size(14.dp))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (showMessageSearch) {
                                Surface(
                                    color = palette.composerFieldBg,
                                    border = BorderStroke(0.5.dp, palette.incomingBorder.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        OutlinedTextField(
                                            value = messageSearchQuery,
                                            onValueChange = { messageSearchQuery = it },
                                            placeholder = { Text("Search in chat…", style = MaterialTheme.typography.bodySmall) },
                                            leadingIcon = {
                                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                            },
                                            trailingIcon = {
                                                if (messageSearchQuery.isNotEmpty()) {
                                                    IconButton(
                                                        onClick = {
                                                            messageSearchQuery = ""
                                                            inChatMatchCursor = 0
                                                        },
                                                        modifier = Modifier.size(28.dp),
                                                    ) {
                                                        Icon(Icons.Default.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                            },
                                            singleLine = true,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (messageSearchQuery.isNotBlank()) {
                                            Text(
                                                text =
                                                    if (matchingMessageIds.isEmpty()) {
                                                        "No matches"
                                                    } else {
                                                        "${inChatMatchCursor.coerceIn(0, matchingMessageIds.lastIndex) + 1} / ${matchingMessageIds.size}"
                                                    },
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            IconButton(
                                                enabled = matchingMessageIds.isNotEmpty(),
                                                onClick = {
                                                    val prev =
                                                        if (inChatMatchCursor <= 0) matchingMessageIds.lastIndex else inChatMatchCursor - 1
                                                    inChatMatchCursor = prev
                                                    scrollToMessage(matchingMessageIds[prev])
                                                },
                                            ) {
                                                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Older match")
                                            }
                                            IconButton(
                                                enabled = matchingMessageIds.isNotEmpty(),
                                                onClick = {
                                                    val next =
                                                        if (inChatMatchCursor >= matchingMessageIds.lastIndex) 0 else inChatMatchCursor + 1
                                                    inChatMatchCursor = next
                                                    scrollToMessage(matchingMessageIds[next])
                                                },
                                            ) {
                                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Newer match")
                                            }
                                        }
                                        IconButton(onClick = {
                                            showMessageSearch = false
                                            messageSearchQuery = ""
                                            inChatMatchCursor = 0
                                        }) {
                                            Icon(Icons.Default.Close, contentDescription = "Close search")
                                        }
                                    }
                                }
                            }
                            pinnedMessage?.let { pinned ->
                                val pinnedPreview = remember(pinned) { formatDesktopMessagePreview(pinned).replace('\n', ' ') }
                                Surface(
                                    color = palette.composerFieldBg,
                                    border = BorderStroke(0.5.dp, palette.incomingBorder.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth().clickable { scrollToMessage(pinned.id) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(Icons.Default.PushPin, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                            Text(
                                                "Pinned Message • ${pinned.sender}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = palette.accent,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                pinnedPreview,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = palette.incomingMeta,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconButton(
                                            onClick = { scope.launch { container.togglePinWithSync(pinned) } },
                                            modifier = Modifier.size(22.dp),
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = "Unpin", tint = palette.incomingMeta, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                            activeLiveForChat?.let { activeSession ->
                                val bannerBadge =
                                    formatDesktopLiveBadgeText(
                                        mode = activeSession.mode,
                                        isLiveActive = activeSession.isEffectivelyActive(),
                                        expiresAtMs = activeSession.expiresAtMs,
                                    )
                                Surface(
                                    color = palette.accent.copy(alpha = 0.12f),
                                    modifier = Modifier.fillMaxWidth().clickable { openLiveSessionMap(activeSession) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Default.LocationOn, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                        Text(
                                            if (activeSession.isOutgoing) "Sharing live location" else "$peerName is sharing live location",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.accent,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = palette.accent.copy(alpha = 0.18f),
                                        ) {
                                            Text(
                                                text = bannerBadge,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.accent,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                        if (activeSession.isOutgoing) {
                                            TextButton(
                                                onClick = { scope.launch { container.locationManager.stopLiveLocationShare(activeSession.sessionId) } },
                                            ) {
                                                Text("Stop", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val isListScrolling by remember(listState) { derivedStateOf { listState.isScrollInProgress } }
                        CompositionLocalProvider(LocalDesktopListScrolling provides isListScrolling) {
                            LazyColumn(
                                state = listState,
                                reverseLayout = true,
                                modifier = Modifier.fillMaxSize().graphicsLayer().padding(horizontal = 24.dp),
                                contentPadding = PaddingValues(vertical = 14.dp),
                            ) {
                                if (isPeerTyping) {
                                    item(
                                        key = "peer_typing_bubble",
                                        contentType = "typing_bubble",
                                    ) {
                                        DesktopTypingIndicatorBubble(
                                            palette = palette,
                                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                                        )
                                    }
                                }
                                itemsIndexed(
                                    items = reversedTimelineItems,
                                    key = { _, item -> item.stableKey },
                                    contentType = { _, item ->
                                        when (item) {
                                            is DesktopTimelineItem.UnreadDivider -> "unread_divider"
                                            is DesktopTimelineItem.PhotoAlbum -> "album_${item.items.size.coerceAtMost(4)}"
                                            is DesktopTimelineItem.Single -> {
                                                val msg = item.message
                                                when {
                                                    msg.isDeleted -> "deleted"
                                                    isDesktopWorkflowMessage(msg) -> "workflow"
                                                    else -> "msg_${msg.messageType}_${msg.direction}"
                                                }
                                            }
                                        }
                                    },
                                ) { idx, item ->
                                    when (item) {
                                        is DesktopTimelineItem.UnreadDivider ->
                                            DesktopUnreadDividerBanner(palette = palette)
                                        is DesktopTimelineItem.PhotoAlbum -> {
                                            val olderItem = reversedTimelineItems.getOrNull(idx + 1)
                                            val olderMsg = olderItem?.anchorMessage
                                            val leadMsg = item.leadMessage
                                            val showDateHeader =
                                                olderMsg == null || !isSameDesktopCalendarDay(olderMsg.timestamp, leadMsg.timestamp)
                                            val isFirstInGroup =
                                                showDateHeader ||
                                                    olderMsg.direction != leadMsg.direction ||
                                                    !olderMsg.sender.equals(leadMsg.sender, ignoreCase = true)
                                            val albumReactions =
                                                remember(item.messageIds, reactionsByMessageId) {
                                                    item.messageIds.flatMap { reactionsByMessageId[it].orEmpty() }
                                                }
                                            Column {
                                                if (showDateHeader) {
                                                    DesktopDateSeparator(timestamp = leadMsg.timestamp, palette = palette)
                                                } else {
                                                    Spacer(Modifier.height(if (isFirstInGroup) 8.dp else 2.dp))
                                                }
                                                DesktopPhotoAlbumBubble(
                                                    container = container,
                                                    album = item,
                                                    reactions = albumReactions,
                                                    selfPeerId = localPeerId,
                                                    messagesById = messagesById,
                                                    palette = palette,
                                                    isDark = isDark,
                                                    isFirstInGroup = isFirstInGroup,
                                                    isHighlighted = item.messageIds.any { it == highlightedMessageId },
                                                    use24Hour = use24Hour,
                                                    onTileClick = { tileIndex -> viewerState = item.items to tileIndex },
                                                    onScrollToQuotedMessage = scrollToMessage,
                                                    onReply = { replyTarget = item.anchorMessage },
                                                    onCopy = {
                                                        val text =
                                                            item.items.joinToString("\n\n") { (m, _) ->
                                                                ChatRichContentFormatter.formatPreview(m.messageType, m.body, m.payloadJson)
                                                            }
                                                        clipboard.setText(AnnotatedString(text))
                                                        copyNotice = "Album details copied"
                                                    },
                                                    onReact = { emoji ->
                                                        if (companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND)) {
                                                            scope.launch { container.toggleReaction(item.anchorMessage, emoji, peer) }
                                                        } else {
                                                            copyNotice = "Read-only companion • Reactions disabled on linked phone"
                                                        }
                                                    },
                                                    onTogglePin = {
                                                        if (companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND)) {
                                                            scope.launch { container.togglePinWithSync(item.anchorMessage) }
                                                        } else {
                                                            copyNotice = "Read-only companion • Pinning disabled on linked phone"
                                                        }
                                                    },
                                                    onToggleStar = {
                                                        if (companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND)) {
                                                            scope.launch { container.toggleStarWithSync(item.anchorMessage) }
                                                        } else {
                                                            copyNotice = "Read-only companion • Starring disabled on linked phone"
                                                        }
                                                    },
                                                    onForward = {
                                                        forwardTarget = item.anchorMessage
                                                    },
                                                    onShowInfo = {
                                                        messageInfoTarget = item.anchorMessage
                                                    },
                                                    onPushToImmich =
                                                        immichConfigs.firstOrNull()?.let { activeImmichConfig ->
                                                            val pushable =
                                                                item.items.mapNotNull { (m, p) ->
                                                                    val f =
                                                                        p.mediaId.takeIf { it.isNotBlank() }?.let {
                                                                            container.resolveMediaFile(it, p.fileName)
                                                                        }?.takeIf { it.exists() }
                                                                    if (f != null) Triple(m, p, f) else null
                                                                }
                                                            if (pushable.isEmpty()) {
                                                                null
                                                            } else {
                                                                {
                                                                    copyNotice =
                                                                        if (pushable.size == 1) {
                                                                            "Pushing to Immich…"
                                                                        } else {
                                                                            "Pushing ${pushable.size} items to Immich…"
                                                                        }
                                                                    scope.launch {
                                                                        var saved = 0
                                                                        var alreadySaved = 0
                                                                        var failed = 0
                                                                        pushable.forEach { (m, p, f) ->
                                                                            val res =
                                                                                ImmichClient.pushFileToImmich(
                                                                                    config = activeImmichConfig,
                                                                                    file = f,
                                                                                    mediaId = p.mediaId,
                                                                                    fileName = p.fileName,
                                                                                    mimeType = p.mimeType,
                                                                                    createdAtMillis = m.timestamp,
                                                                                )
                                                                            res.fold(
                                                                                onSuccess = { outcome ->
                                                                                    if (outcome == ImmichPushOutcome.SAVED) {
                                                                                        saved++
                                                                                    } else {
                                                                                        alreadySaved++
                                                                                    }
                                                                                },
                                                                                onFailure = { failed++ },
                                                                            )
                                                                        }
                                                                        copyNotice =
                                                                            when {
                                                                                pushable.size == 1 && saved == 1 -> "Saved to Immich"
                                                                                pushable.size == 1 && alreadySaved == 1 -> "Already saved in Immich"
                                                                                pushable.size == 1 -> "Failed to push to Immich"
                                                                                failed == 0 && saved > 0 -> "Saved $saved to Immich"
                                                                                failed == 0 -> "Already saved in Immich"
                                                                                else -> "Immich: $saved saved, $failed failed"
                                                                            }
                                                                    }
                                                                }
                                                            }
                                                        },
                                                    onDelete = {
                                                        if (companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND)) {
                                                            pendingDeleteMessages = item.items.map { it.first } to peer
                                                        } else {
                                                            copyNotice = "Read-only companion • Deleting disabled on linked phone"
                                                        }
                                                    },
                                                    onRetry = { msgToRetry ->
                                                        if (peer != null) {
                                                            scope.launch {
                                                                val res = container.retryChatMessage(peer, msgToRetry)
                                                                statusMessage = res.exceptionOrNull()?.message
                                                            }
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                        is DesktopTimelineItem.Single -> {
                                            val msg = item.message
                                            val olderItem = reversedTimelineItems.getOrNull(idx + 1)
                                            val olderMsg = olderItem?.anchorMessage
                                            val showDateHeader =
                                                olderMsg == null || !isSameDesktopCalendarDay(olderMsg.timestamp, msg.timestamp)
                                            val isFirstInGroup =
                                                showDateHeader ||
                                                    olderMsg.direction != msg.direction ||
                                                    !olderMsg.sender.equals(msg.sender, ignoreCase = true)
                                            val msgReactions = reactionsByMessageId[msg.id].orEmpty()
                                            val parsedPayload =
                                                if (msg.payloadJson.isBlank()) null else ChatRichContentCodec.parsePayload(msg.payloadJson)
                                            Column {
                                                if (showDateHeader) {
                                                    DesktopDateSeparator(timestamp = msg.timestamp, palette = palette)
                                                } else {
                                                    Spacer(Modifier.height(if (isFirstInGroup) 8.dp else 2.dp))
                                                }
                                                DesktopMessageBubble(
                                                    container = container,
                                                    msg = msg,
                                                    parsedPayload = parsedPayload,
                                                    liveSession =
                                                        parsedPayload
                                                            ?.liveSessionId
                                                            ?.takeIf { it.isNotBlank() }
                                                            ?.let { liveSessions[it] },
                                                    markerTitle =
                                                        if (msg.direction == ChatDirection.OUTGOING) {
                                                            localIdentity?.deviceName.orEmpty().ifBlank { "You" }
                                                        } else {
                                                            peerName
                                                        },
                                                    markerAvatarUri =
                                                        if (msg.direction == ChatDirection.OUTGOING) {
                                                            localIdentity?.avatarUri.orEmpty()
                                                        } else {
                                                            peer?.avatarUri.orEmpty()
                                                        },
                                                    reactions = msgReactions,
                                                    selfPeerId = localPeerId,
                                                    messagesById = messagesById,
                                                    palette = palette,
                                                    isDark = isDark,
                                                    isFirstInGroup = isFirstInGroup,
                                                    isHighlighted = msg.id == highlightedMessageId,
                                                    highlightQuery = if (showMessageSearch) messageSearchQuery else "",
                                                    use24Hour = use24Hour,
                                                    enableSmartChatActions = enableSmartChatActions,
                                                    canSyncMedia = companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.MEDIA_SYNC),
                                                    canViewLocation = canViewLocation,
                                                    onOpenPhotoViewer = {
                                                        if (parsedPayload != null) {
                                                            viewerState = listOf(msg to parsedPayload) to 0
                                                        }
                                                    },
                                                    onOpenVideoPlayer =
                                                        parsedPayload?.let { vp ->
                                                            { videoWindowTarget = vp to msg.body }
                                                        },
                                                    onOpenLocationMap = {
                                                        if (!companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.LOCATION_VIEW)) {
                                                            copyNotice = "Location viewing is disabled on your linked phone"
                                                        } else if (parsedPayload != null) {
                                                            activeLocationMap = msg to parsedPayload
                                                        }
                                                    },
                                                    onStopLiveSharing = {
                                                        parsedPayload?.liveSessionId?.takeIf { it.isNotBlank() }?.let { sessionId ->
                                                            scope.launch { container.locationManager.stopLiveLocationShare(sessionId) }
                                                        }
                                                    },
                                                    onCallBack = { isVideo ->
                                                        val canCallMedia =
                                                            companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_CONTROL) &&
                                                                companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_MEDIA)
                                                        if (!canCallMedia) {
                                                            copyNotice = "Calls are disabled on your linked phone"
                                                        } else if (peer != null) {
                                                            container.callCoordinator.startOutgoingCall(
                                                                peerId = peer.peerId,
                                                                peerName = peerName,
                                                                chatId = chatId,
                                                                mediaType = if (isVideo) P2pCallMediaType.VIDEO else P2pCallMediaType.AUDIO,
                                                            )
                                                        }
                                                    },
                                                    onNotice = { copyNotice = it },
                                                    onScrollToQuotedMessage = scrollToMessage,
                                                    onReply = {
                                                        editTarget = null
                                                        replyTarget = msg
                                                    },
                                                    onEdit =
                                                        if (peer != null &&
                                                            companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND) &&
                                                            msg.direction == ChatDirection.OUTGOING &&
                                                            !msg.isDeleted &&
                                                            msg.messageType.equals(ChatMessageType.TEXT, ignoreCase = true) &&
                                                            !isDesktopWorkflowMessage(msg)
                                                        ) {
                                                            {
                                                                replyTarget = null
                                                                editTarget = msg
                                                                draft = msg.body
                                                            }
                                                        } else {
                                                            null
                                                        },
                                                    onToggleChecklistItem =
                                                        if (companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND) &&
                                                            !msg.isDeleted &&
                                                            msg.messageType.equals(ChatMessageType.TEXT, ignoreCase = true) &&
                                                            !isDesktopWorkflowMessage(msg)
                                                        ) {
                                                            { targetMsg, lineIdx ->
                                                                scope.launch(Dispatchers.IO) {
                                                                    val toggled = ChatMarkdownParser.toggleChecklistItem(targetMsg.body, lineIdx)
                                                                    if (toggled != null && toggled != targetMsg.body) {
                                                                        val res = container.editMessageWithSync(targetMsg, toggled, peer)
                                                                        res.onFailure { err ->
                                                                            copyNotice = err.message ?: "Could not update checklist item"
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        } else {
                                                            null
                                                        },
                                                    onCopy = {
                                                        val text = formatDesktopMessagePreview(msg)
                                                        clipboard.setText(AnnotatedString(text))
                                                        copyNotice = "Message copied"
                                                    },
                                                    onReact = { emoji ->
                                                        if (companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND)) {
                                                            scope.launch { container.toggleReaction(msg, emoji, peer) }
                                                        } else {
                                                            copyNotice = "Read-only companion • Reactions disabled on linked phone"
                                                        }
                                                    },
                                                    onTogglePin = {
                                                        if (companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND)) {
                                                            scope.launch { container.togglePinWithSync(msg) }
                                                        } else {
                                                            copyNotice = "Read-only companion • Pinning disabled on linked phone"
                                                        }
                                                    },
                                                    onToggleStar = {
                                                        if (companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND)) {
                                                            scope.launch { container.toggleStarWithSync(msg) }
                                                        } else {
                                                            copyNotice = "Read-only companion • Starring disabled on linked phone"
                                                        }
                                                    },
                                                    onForward = {
                                                        forwardTarget = msg
                                                    },
                                                    onShowInfo = {
                                                        messageInfoTarget = msg
                                                    },
                                                    onPushToImmich =
                                                        immichConfigs.firstOrNull()?.let { activeImmichConfig ->
                                                            val isPhotoOrVideo =
                                                                msg.messageType.equals(ChatMessageType.PHOTO, ignoreCase = true) ||
                                                                    msg.messageType.equals(ChatMessageType.VIDEO, ignoreCase = true)
                                                            val localFile =
                                                                if (isPhotoOrVideo && parsedPayload != null && parsedPayload.mediaId.isNotBlank()) {
                                                                    container.resolveMediaFile(parsedPayload.mediaId, parsedPayload.fileName)?.takeIf { it.exists() }
                                                                } else {
                                                                    null
                                                                }
                                                            if (localFile != null && parsedPayload != null) {
                                                                {
                                                                    copyNotice = "Pushing to Immich…"
                                                                    scope.launch {
                                                                        val res =
                                                                            ImmichClient.pushFileToImmich(
                                                                                config = activeImmichConfig,
                                                                                file = localFile,
                                                                                mediaId = parsedPayload.mediaId,
                                                                                fileName = parsedPayload.fileName,
                                                                                mimeType = parsedPayload.mimeType,
                                                                                createdAtMillis = msg.timestamp,
                                                                            )
                                                                        copyNotice =
                                                                            res.fold(
                                                                                onSuccess = { outcome ->
                                                                                    when (outcome) {
                                                                                        ImmichPushOutcome.SAVED -> "Saved to Immich"
                                                                                        ImmichPushOutcome.ALREADY_SAVED -> "Already saved in Immich"
                                                                                    }
                                                                                },
                                                                                onFailure = { it.message ?: "Failed to push to Immich" },
                                                                            )
                                                                    }
                                                                }
                                                            } else {
                                                                null
                                                            }
                                                        },
                                                    onDelete = {
                                                        if (companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND)) {
                                                            pendingDeleteMessages = listOf(msg) to peer
                                                        } else {
                                                            copyNotice = "Read-only companion • Deleting disabled on linked phone"
                                                        }
                                                    },
                                                    onRetry = {
                                                        if (peer != null) {
                                                            scope.launch {
                                                                val res = container.retryChatMessage(peer, msg)
                                                                statusMessage = res.exceptionOrNull()?.message
                                                            }
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                                if (hasMoreHistory || canShowLess) {
                                    item(key = "history_controls", contentType = "history_controls") {
                                        DesktopHistoryControlsRow(
                                            hasMoreHistory = hasMoreHistory,
                                            canShowLess = canShowLess,
                                            remainingOlderCount = remainingOlderCount,
                                            isLoadingFromPhone = companionIsLoadingOlder,
                                            onShowMore = {
                                                if (remainingOlderCount > 0) {
                                                    messageLimitFlow.value += MESSAGE_PAGE_INCREMENT
                                                } else if (isCompanionMode && companionHasMoreOlder) {
                                                    val oldestTs = rawMessages.minOfOrNull { it.timestamp } ?: 0L
                                                    messageLimitFlow.value += MESSAGE_PAGE_INCREMENT
                                                    scope.launch {
                                                        container.companionClient.requestOlderMessages(activeChatId, oldestTs)
                                                    }
                                                }
                                            },
                                            onShowLess = {
                                                messageLimitFlow.value = INITIAL_MESSAGE_LIMIT
                                                scope.launch {
                                                    listState.scrollToItem(0)
                                                }
                                            },
                                        )
                                    }
                                }
                                item(key = "e2e_notice") {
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
                                                    if (peer != null) Icons.Default.Lock else Icons.Default.AccountTree,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(12.dp),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                                Text(
                                                    if (peer != null) {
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
                            chatId = activeChatId,
                            listState = listState,
                            reversedTimelineItems = reversedTimelineItems,
                            hasTypingBubble = isPeerTyping,
                            palette = palette,
                            modifier =
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 8.dp),
                        )

                        DesktopScrollToBottomButton(
                            visible = showScrollToBottom,
                            unreadCount = unreadCountBelow,
                            palette = palette,
                            onClick = {
                                unreadCountBelow = 0
                                scope.launch {
                                    if (activeChatId.isNotBlank() && rawMessages.any { !it.isRead }) {
                                        container.markChatAsReadWithSync(activeChatId)
                                    }
                                    if (reversedTimelineItems.isNotEmpty()) {
                                        if (listState.firstVisibleItemIndex > 6) {
                                            listState.scrollToItem(6)
                                        }
                                        listState.animateScrollToItem(0)
                                    }
                                }
                            },
                            modifier =
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 18.dp, bottom = 14.dp),
                        )
                    }

                    viewerState?.let { (items, startIndex) ->
                        DesktopMediaViewerDialog(
                            container = container,
                            items = items,
                            initialIndex = startIndex,
                            onDismiss = { viewerState = null },
                            onNotice = { copyNotice = it },
                        )
                    }

                    videoWindowTarget?.let { (videoPayload, videoCaption) ->
                        DesktopVideoPlayerWindow(
                            container = container,
                            payload = videoPayload,
                            caption = videoCaption,
                            onClose = { videoWindowTarget = null },
                            onNotice = { copyNotice = it },
                        )
                    }

                    if (showImmichPicker && immichConfigs.isNotEmpty() && peer != null) {
                        val remaining = (DESKTOP_MAX_MEDIA_SELECTION - pendingMediaFiles.size).coerceAtLeast(1)
                        DesktopImmichAssetPickerDialog(
                            configs = immichConfigs,
                            maxSelection = remaining,
                            onAssetsSelected = { selectedConfig, selectedAssets ->
                                showImmichPicker = false
                                if (selectedAssets.isEmpty()) return@DesktopImmichAssetPickerDialog
                                processingDocument?.job?.cancel()
                                lateinit var downloadJob: Job
                                downloadJob =
                                    scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                                        val cacheDir =
                                            File(System.getProperty("java.io.tmpdir"), "zophop_immich_pick")
                                                .apply { mkdirs() }
                                        val downloaded = mutableListOf<File>()
                                        val failedCount = intArrayOf(0)
                                        try {
                                            selectedAssets.forEachIndexed { index, asset ->
                                                val displayName =
                                                    asset.originalFileName.ifBlank { if (asset.isVideo) "video" else "photo" }
                                                processingDocument =
                                                    DesktopPendingFileCopy(
                                                        fileName = "Immich: $displayName",
                                                        copiedBytes = 0L,
                                                        totalBytes = -1L,
                                                        queueIndex = index + 1,
                                                        queueCount = selectedAssets.size,
                                                        job = downloadJob,
                                                    )
                                                val fallbackExt =
                                                    when (asset.originalMimeType.lowercase(java.util.Locale.ROOT)) {
                                                        "image/png" -> "png"
                                                        "image/webp" -> "webp"
                                                        "image/gif" -> "gif"
                                                        "image/bmp" -> "bmp"
                                                        "image/jpeg", "image/jpg" -> "jpg"
                                                        "video/quicktime" -> "mov"
                                                        "video/webm" -> "webm"
                                                        "video/x-matroska" -> "mkv"
                                                        else -> if (asset.isVideo) "mp4" else "jpg"
                                                    }
                                                val sanitizedName =
                                                    asset.originalFileName
                                                        .replace(Regex("[^A-Za-z0-9._-]"), "_")
                                                        .ifBlank { "${asset.id}.$fallbackExt" }
                                                val safeName =
                                                    if (sanitizedName.contains('.')) sanitizedName else "$sanitizedName.$fallbackExt"
                                                val destFile = File(cacheDir, "${asset.id}_$safeName")
                                                val ok =
                                                    withContext(Dispatchers.IO) {
                                                        if (destFile.exists() && destFile.length() > 0L) {
                                                            true
                                                        } else {
                                                            ImmichClient.downloadOriginal(
                                                                serverUrl = selectedConfig.serverUrl,
                                                                apiKey = selectedConfig.apiKey,
                                                                assetId = asset.id,
                                                                destFile = destFile,
                                                                onProgress = { done, total ->
                                                                    scope.launch {
                                                                        if (processingDocument?.job === downloadJob) {
                                                                            processingDocument =
                                                                                DesktopPendingFileCopy(
                                                                                    fileName = "Immich: $displayName",
                                                                                    copiedBytes = done,
                                                                                    totalBytes = total,
                                                                                    queueIndex = index + 1,
                                                                                    queueCount = selectedAssets.size,
                                                                                    job = downloadJob,
                                                                                )
                                                                        }
                                                                    }
                                                                },
                                                            )
                                                        }
                                                    }
                                                if (ok) {
                                                    downloaded += destFile
                                                } else {
                                                    destFile.delete()
                                                    failedCount[0]++
                                                }
                                            }
                                            if (failedCount[0] > 0) {
                                                statusMessage =
                                                    "Failed to download ${failedCount[0]} item${if (failedCount[0] == 1) "" else "s"} from Immich"
                                            }
                                            if (downloaded.isNotEmpty()) {
                                                pendingMediaFiles =
                                                    (pendingMediaFiles + downloaded).take(DESKTOP_MAX_MEDIA_SELECTION)
                                            }
                                        } finally {
                                            if (processingDocument?.job === downloadJob) {
                                                processingDocument = null
                                            }
                                        }
                                    }
                                downloadJob.start()
                            },
                            onError = { statusMessage = it },
                            onDismiss = { showImmichPicker = false },
                        )
                    }

                    if (pendingMediaFiles.isNotEmpty() && peer != null) {
                        DesktopMediaSendDialog(
                            files = pendingMediaFiles,
                            caption = pendingMediaCaption,
                            isHdEnabled = pendingMediaHd,
                            onCaptionChange = { pendingMediaCaption = it },
                            onToggleHd = { pendingMediaHd = !pendingMediaHd },
                            onAddMore = {
                                val remaining = (DESKTOP_MAX_MEDIA_SELECTION - pendingMediaFiles.size).coerceAtLeast(0)
                                if (remaining > 0) {
                                    val extra = pickMultipleDesktopFiles("Add Photos or Videos", PHOTO_VIDEO_EXTENSIONS)
                                    if (extra.isNotEmpty()) {
                                        pendingMediaFiles = (pendingMediaFiles + extra).take(DESKTOP_MAX_MEDIA_SELECTION)
                                    }
                                }
                            },
                            onDropFiles = { extra ->
                                pendingMediaFiles = (pendingMediaFiles + extra).take(DESKTOP_MAX_MEDIA_SELECTION)
                            },
                            onRemoveAt = { idx ->
                                pendingMediaFiles = pendingMediaFiles.filterIndexed { i, _ -> i != idx }
                            },
                            onMoveItem = { fromIdx, toIdx ->
                                if (fromIdx in pendingMediaFiles.indices && toIdx in pendingMediaFiles.indices && fromIdx != toIdx) {
                                    val mutable = pendingMediaFiles.toMutableList()
                                    val moved = mutable.removeAt(fromIdx)
                                    mutable.add(toIdx, moved)
                                    pendingMediaFiles = mutable
                                }
                            },
                            onSend = {
                                val filesToSend = pendingMediaFiles
                                val captionToSend = pendingMediaCaption
                                val hdToSend = pendingMediaHd
                                val currentReply = replyTarget
                                pendingMediaFiles = emptyList()
                                pendingMediaCaption = ""
                                pendingMediaHd = false
                                replyTarget = null
                                scope.launch {
                                    val res =
                                        container.sendMediaBatch(
                                            peer = peer,
                                            files = filesToSend,
                                            caption = captionToSend,
                                            preserveOriginal = hdToSend,
                                            replyTo = currentReply,
                                        )
                                    statusMessage = res.exceptionOrNull()?.message
                                }
                            },
                            onDismiss = {
                                pendingMediaFiles = emptyList()
                                pendingMediaCaption = ""
                                pendingMediaHd = false
                            },
                        )
                    }

                    activeLocationMap?.let { (locMsg, locPayload) ->
                        if (peer != null) {
                            val isLocOut = locMsg.direction == ChatDirection.OUTGOING
                            DesktopLiveLocationMapDialog(
                                container = container,
                                peer = peer,
                                chatId = chatId,
                                payload = locPayload,
                                liveSession = locPayload.liveSessionId.takeIf { it.isNotBlank() }?.let { liveSessions[it] },
                                isOutgoing = isLocOut,
                                markerTitle =
                                    if (isLocOut) {
                                        localIdentity?.deviceName.orEmpty().ifBlank { "You" }
                                    } else {
                                        peerName
                                    },
                                markerAvatarUri =
                                    if (isLocOut) {
                                        localIdentity?.avatarUri.orEmpty()
                                    } else {
                                        peer.avatarUri
                                    },
                                onCopyCoordinates = { coords ->
                                    clipboard.setText(AnnotatedString(coords))
                                    copyNotice = "Coordinates copied"
                                },
                                onDismiss = { activeLocationMap = null },
                            )
                        }
                    }

                    copyNotice?.let { notice ->
                        Text(
                            notice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                        )
                    }
                    statusMessage?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                        )
                    }
                    if (peer != null) {
                        editTarget?.let { target ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Editing message",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.accent,
                                        )
                                        Text(
                                            dev.zophop.data.ChatMarkdownParser.stripToPlainPreview(target.body),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            editTarget = null
                                            draft = ""
                                        },
                                        modifier = Modifier.size(22.dp),
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Cancel Edit", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                        replyTarget?.takeIf { editTarget == null }?.let { target ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .width(4.dp)
                                                .height(30.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(MaterialTheme.colorScheme.primary),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            target.sender,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.accent,
                                        )
                                        Text(
                                            ChatRichContentFormatter.formatReplyPreview(target),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(onClick = { replyTarget = null }, modifier = Modifier.size(22.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "Cancel Reply", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                    if (peer == null) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AccountTree,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Workflow feed • New messages arrive automatically via Message Sink",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else if (!companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND)) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = "Read-only companion • Sending messages is disabled on your linked phone",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        val desktopEnterToSend =
                            remember { container.settingsStorage.getBoolean("desktop_enter_to_send", true) }
                        DesktopAttachmentProcessingBanner(
                            state = processingDocument,
                            palette = palette,
                            onCancel = {
                                processingDocument?.job?.cancel()
                                processingDocument = null
                            },
                        )
                        DesktopChatComposer(
                            chatId = activeChatId,
                            draft = draft,
                            onDraftChange = { draft = it },
                            palette = palette,
                            scope = scope,
                            enterToSend = desktopEnterToSend,
                            isEditing = editTarget != null,
                            onSendText = {
                                val text = draft.trim()
                                if (text.isNotEmpty()) {
                                    val currentEdit = editTarget
                                    if (currentEdit != null) {
                                        draft = ""
                                        editTarget = null
                                        scope.launch {
                                            val res = container.editMessageWithSync(currentEdit, text, peer)
                                            statusMessage = res.exceptionOrNull()?.message
                                        }
                                    } else {
                                        val currentReply = replyTarget
                                        draft = ""
                                        replyTarget = null
                                        scope.launch {
                                            val res = container.sendChatMessage(peer, text, replyTo = currentReply)
                                            statusMessage = res.exceptionOrNull()?.message
                                        }
                                    }
                                }
                            },
                            onSendMediaFiles = { files ->
                                val clean = files.filter { it.exists() && it.isFile }.take(DESKTOP_MAX_MEDIA_SELECTION)
                                if (clean.isNotEmpty()) {
                                    pendingMediaFiles = (pendingMediaFiles + clean).take(DESKTOP_MAX_MEDIA_SELECTION)
                                }
                            },
                            onSendDocumentFile = { chosen ->
                                sendDocumentsHelper(peer, listOf(chosen))
                            },
                            onSendVoiceNote = { note ->
                                val currentReply = replyTarget
                                replyTarget = null
                                scope.launch {
                                    val mediaId = UUID.randomUUID().toString()
                                    val payload =
                                        ChatRichPayload(
                                            mediaId = mediaId,
                                            fileName = "voice_${System.currentTimeMillis()}.wav",
                                            mimeType = "audio/wav",
                                            sizeBytes = note.wavBytes.size.toLong(),
                                            durationMs = note.durationMs,
                                            waveformSamples = note.waveformSamples,
                                            transferStatus = ChatTransferState.COMPLETED,
                                        )
                                    val res =
                                        container.sendChatMessage(
                                            peer = peer,
                                            body = "",
                                            replyTo = currentReply,
                                            messageType = ChatMessageType.AUDIO,
                                            payloadJson = ChatRichContentCodec.encodePayload(payload),
                                            mediaBytes = note.wavBytes,
                                        )
                                    statusMessage = res.exceptionOrNull()?.message
                                }
                            },
                            onError = { statusMessage = it },
                            onPickFromImmich = if (immichConfigs.isNotEmpty()) ({ showImmichPicker = true }) else null,
                        )
                    }
                }
            }
            DesktopMediaDropOverlay(visible = isDragOverChatPane && canDropFiles)
        }
    }

    pendingDeleteMessages?.let { (messagesToDelete, targetPeer) ->
        val count = messagesToDelete.size
        val mediaMessages =
            messagesToDelete.filter { m ->
                val payload = ChatRichContentCodec.parsePayload(m.payloadJson) ?: return@filter false
                val mediaId = payload.mediaId.trim()
                mediaId.isNotEmpty() &&
                    container.resolveMediaFile(mediaId, payload.fileName)?.exists() == true
            }
        val mediaCount = mediaMessages.size
        var deleteLocalMedia by remember(messagesToDelete) { mutableStateOf(mediaCount > 0) }
        AlertDialog(
            onDismissRequest = { pendingDeleteMessages = null },
            title = { Text(if (count == 1) "Delete Message?" else "Delete $count Messages?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (count == 1) {
                            "Are you sure you want to delete this message? This action cannot be undone."
                        } else {
                            "Are you sure you want to delete these $count messages? This action cannot be undone."
                        },
                    )
                    if (mediaCount > 0) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { deleteLocalMedia = !deleteLocalMedia }
                                    .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(
                                checked = deleteLocalMedia,
                                onCheckedChange = { deleteLocalMedia = it },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (mediaCount == 1) {
                                        "Also delete media file from this computer"
                                    } else {
                                        "Also delete $mediaCount media files from this computer"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    "Uncheck to keep the file in local storage.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteMessages = null
                        val removeMedia = deleteLocalMedia
                        scope.launch {
                            val failures =
                                messagesToDelete.mapNotNull { m ->
                                    container.deleteMessageWithSync(m, targetPeer, deleteLocalMedia = removeMedia)
                                        .exceptionOrNull()?.message
                                }
                            if (failures.isNotEmpty()) {
                                statusMessage = failures.first()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteMessages = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    peerProfileToShow?.let { targetPeer ->
        val peerName = targetPeer.name.ifBlank { targetPeer.deviceName }.ifBlank { targetPeer.peerId }
        val targetChatId = peerChatId(targetPeer.peerId)
        val targetIsNearby = mdnsPeers.any { it.peerId == targetPeer.peerId }
        Dialog(onDismissRequest = { peerProfileToShow = null }) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.widthIn(max = 560.dp),
            ) {
                DesktopCallPeerProfileView(
                    peer = targetPeer,
                    isNearby = targetIsNearby,
                    onAudioCall = {
                        peerProfileToShow = null
                        val canCallMedia =
                            companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_CONTROL) &&
                                companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_MEDIA)
                        if (canCallMedia) {
                            container.callCoordinator.startOutgoingCall(
                                peerId = targetPeer.peerId,
                                peerName = peerName,
                                chatId = targetChatId,
                                mediaType = P2pCallMediaType.AUDIO,
                            )
                        } else {
                            statusMessage = "Calls are disabled on your linked phone"
                        }
                    },
                    onVideoCall = {
                        peerProfileToShow = null
                        val canCallMedia =
                            companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_CONTROL) &&
                                companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CALL_MEDIA)
                        if (canCallMedia) {
                            container.callCoordinator.startOutgoingCall(
                                peerId = targetPeer.peerId,
                                peerName = peerName,
                                chatId = targetChatId,
                                mediaType = P2pCallMediaType.VIDEO,
                            )
                        } else {
                            statusMessage = "Calls are disabled on your linked phone"
                        }
                    },
                    onClose = { peerProfileToShow = null },
                )
            }
        }
    }

    if (showSharedMediaDialog && activeItem != null) {
        DesktopSharedMediaDialog(
            chatTitle = activeItem.title,
            messages = rawMessages,
            resolveFile = { payload -> container.resolveMediaFile(payload.mediaId, payload.fileName) },
            onJumpToMessage = { msgId -> scrollToMessage(msgId) },
            onDismiss = { showSharedMediaDialog = false },
        )
    }

    pendingDeleteChatId?.let { (targetChatId, title) ->
        AutomationDeleteConfirmDialog(
            title = "Clear Chat History?",
            message = "Are you sure you want to delete all local messages in '$title'? This cannot be undone.",
            onConfirm = {
                pendingDeleteChatId = null
                scope.launch {
                    container.chatRepository.deleteChatThread(targetChatId)
                    if (selectedChatId == targetChatId) {
                        selectedChatId = null
                    }
                    statusMessage = "Cleared chat history for $title"
                }
            },
            onDismiss = { pendingDeleteChatId = null },
        )
    }

    forwardTarget?.let { msgToForward ->
        val preview = remember(msgToForward) { formatDesktopMessagePreview(msgToForward).replace('\n', ' ') }
        Dialog(onDismissRequest = { forwardTarget = null }) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.widthIn(min = 340.dp, max = 460.dp),
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Forward Message", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { forwardTarget = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(18.dp))
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = preview.ifBlank { msgToForward.body },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    if (peers.isEmpty()) {
                        Text(
                            "No paired peers available to forward to.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            peers.forEach { targetPeer ->
                                val targetName =
                                    targetPeer.name.ifBlank { targetPeer.deviceName }.ifBlank { targetPeer.peerId }
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                val forwardBody =
                                                    if (msgToForward.messageType == ChatMessageType.TEXT) {
                                                        msgToForward.body
                                                    } else {
                                                        formatDesktopMessagePreview(msgToForward)
                                                    }
                                                forwardTarget = null
                                                scope.launch {
                                                    val res =
                                                        container.sendChatMessage(
                                                            peer = targetPeer,
                                                            body = forwardBody,
                                                        )
                                                    statusMessage =
                                                        res.exceptionOrNull()?.message ?: "Forwarded to $targetName"
                                                }
                                            }.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    PeerAvatar(name = targetName, sizeDp = 34, avatarUri = targetPeer.avatarUri)
                                    Text(
                                        targetName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(
                                        Icons.AutoMirrored.Filled.Forward,
                                        contentDescription = "Forward to $targetName",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    messageInfoTarget?.let { infoMsg ->
        Dialog(onDismissRequest = { messageInfoTarget = null }) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.widthIn(min = 340.dp, max = 460.dp),
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Message Info", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { messageInfoTarget = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(18.dp))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    val formattedTime = formatClockTime(infoMsg.timestamp, use24Hour = use24Hour)
                    val infoRows =
                        listOfNotNull(
                            "Sender" to infoMsg.sender.ifBlank { "Unknown" },
                            "Direction" to infoMsg.direction,
                            "Type" to infoMsg.messageType,
                            "Status" to infoMsg.deliveryStatus.ifBlank { "UNKNOWN" },
                            "Timestamp" to "$formattedTime (${infoMsg.timestamp})",
                            infoMsg.takeIf { it.isEdited && it.editedAt > 0L }?.let {
                                "Edited at" to formatClockTime(it.editedAt, use24Hour = use24Hour)
                            },
                            infoMsg.errorMessage.takeIf { it.isNotBlank() }?.let { "Error" to it },
                            "Pinned" to if (infoMsg.isPinned) "Yes" else "No",
                            "Starred" to if (infoMsg.isStarred) "Yes" else "No",
                            "Message ID" to infoMsg.id,
                        )
                    infoRows.forEach { (k, v) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                k,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(12.dp))
                            SelectionContainer {
                                Text(
                                    v,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongParameterList")
@Composable
private fun DesktopPhotoAlbumBubble(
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
private fun DesktopMessageBubble(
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
private fun DesktopReactionChipsRow(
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
private fun DesktopBubbleChevronAnchor(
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
private fun DesktopMessageActionsMenu(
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
private fun DesktopEmojiReactionTrigger(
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

@Composable
private fun DeliveryStatusIcon(
    status: String,
    palette: DesktopChatPalette? = null,
) {
    val icon =
        when (status) {
            ChatDeliveryStatus.DELIVERED, ChatDeliveryStatus.READ -> Icons.Default.DoneAll
            ChatDeliveryStatus.SENT -> Icons.Default.Check
            else -> Icons.Default.Schedule
        }
    val tint =
        if (status == ChatDeliveryStatus.READ) {
            palette?.accent ?: MaterialTheme.colorScheme.primary
        } else {
            palette?.outgoingMeta ?: MaterialTheme.colorScheme.onSurfaceVariant
        }
    Icon(icon, contentDescription = status, tint = tint, modifier = Modifier.size(14.dp))
}

@Composable
fun PeerAvatar(
    name: String,
    sizeDp: Int,
    avatarUri: String = "",
    imageVersion: Int? = null,
) {
    val resolvedVersion =
        imageVersion ?: DesktopProfileImageStore.imageVersion.collectAsState().value
    val avatarBitmap by
        produceState<ImageBitmap?>(initialValue = null, key1 = avatarUri, key2 = resolvedVersion) {
            value =
                if (avatarUri.isNotBlank()) {
                    withContext(Dispatchers.IO) { DesktopProfileImageStore.loadBitmap(avatarUri) }
                } else {
                    null
                }
        }
    val initials =
        remember(name) {
            name
                .trim()
                .split(WHITESPACE_REGEX)
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercase() }
                .ifBlank { "?" }
        }
    Box(
        modifier =
            Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (avatarBitmap != null) {
            Image(
                bitmap = avatarBitmap!!,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                initials,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

fun parsePeers(credentials: List<Credential>): List<P2pPeerConfig> =
    credentials
        .filter { it.type == CredentialType.P2P_PEER }
        .map { P2pIdentityStore.credentialToPeer(it) }

private val cachedCalendar =
    object : ThreadLocal<Calendar>() {
        override fun initialValue(): Calendar = Calendar.getInstance()
    }

private fun threadLocalCalendar(epochMillis: Long): Calendar {
    val cal = cachedCalendar.get() ?: Calendar.getInstance().also { cachedCalendar.set(it) }
    cal.timeInMillis = epochMillis
    return cal
}

internal fun isSameDesktopCalendarDay(
    firstMs: Long,
    secondMs: Long,
): Boolean {
    val c1 = threadLocalCalendar(firstMs)
    val y1 = c1.get(Calendar.YEAR)
    val d1 = c1.get(Calendar.DAY_OF_YEAR)
    val c2 = threadLocalCalendar(secondMs)
    return y1 == c2.get(Calendar.YEAR) && d1 == c2.get(Calendar.DAY_OF_YEAR)
}

private fun formatDetailDateSeparator(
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

@Composable
private fun DesktopScrollStickyDateOverlay(
    chatId: String,
    listState: LazyListState,
    reversedTimelineItems: List<DesktopTimelineItem>,
    palette: DesktopChatPalette,
    hasTypingBubble: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var stickyDateVisible by remember(chatId) { mutableStateOf(false) }
    val currentItems by rememberUpdatedState(reversedTimelineItems)
    val currentHasTypingBubble by rememberUpdatedState(hasTypingBubble)
    val stickyDateTimestamp by
        remember(listState) {
            derivedStateOf {
                val visibleItems = listState.layoutInfo.visibleItemsInfo
                val topItemIndex =
                    visibleItems
                        .filter {
                            val key = it.key.toString()
                            key != "e2e_notice" &&
                                key != "peer_typing_bubble" &&
                                key != "history_controls" &&
                                !key.startsWith("unread_divider_")
                        }
                        .maxOfOrNull { it.index }
                        ?: listState.firstVisibleItemIndex
                val itemIndex = (topItemIndex - if (currentHasTypingBubble) 1 else 0).coerceAtLeast(0)
                currentItems.getOrNull(itemIndex)?.leadMessage?.timestamp
            }
        }

    LaunchedEffect(listState, chatId) {
        var armed = false
        snapshotFlow {
            listState.isScrollInProgress to listState.firstVisibleItemIndex
        }.distinctUntilChanged()
            .collectLatest { (scrolling, _) ->
                if (!armed) {
                    delay(STICKY_DATE_ARM_DELAY_MS.milliseconds)
                    armed = true
                    return@collectLatest
                }
                if (scrolling) {
                    stickyDateVisible = true
                } else if (stickyDateVisible) {
                    delay(STICKY_DATE_AUTO_DISMISS_MS.milliseconds)
                    stickyDateVisible = false
                }
            }
    }

    val isToday =
        remember(stickyDateTimestamp) {
            stickyDateTimestamp?.let { isSameDesktopCalendarDay(it, System.currentTimeMillis()) } == true
        }

    DesktopStickyDateHeader(
        visible = stickyDateVisible && stickyDateTimestamp != null && !isToday,
        timestamp = stickyDateTimestamp ?: 0L,
        palette = palette,
        modifier = modifier,
    )
}

@Composable
private fun DesktopHistoryControlsRow(
    hasMoreHistory: Boolean,
    canShowLess: Boolean,
    remainingOlderCount: Int,
    isLoadingFromPhone: Boolean = false,
    onShowMore: () -> Unit,
    onShowLess: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasMoreHistory) {
            OutlinedButton(
                onClick = onShowMore,
                enabled = !isLoadingFromPhone,
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    when {
                        isLoadingFromPhone -> "Loading older messages…"
                        remainingOlderCount > 0 -> "Show more ($remainingOlderCount older)"
                        else -> "Load older messages from phone"
                    },
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (canShowLess) {
            TextButton(
                onClick = onShowLess,
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    "Show less",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun DesktopDateSeparator(
    timestamp: Long,
    palette: DesktopChatPalette,
) {
    val label = remember(timestamp) { formatDetailDateSeparator(timestamp) }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        DesktopDatePill(label = label, palette = palette)
    }
}

@Composable
private fun DesktopStickyDateHeader(
    visible: Boolean,
    timestamp: Long,
    palette: DesktopChatPalette,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { -it / 2 },
        exit = fadeOut(tween(240)) + slideOutVertically(tween(240)) { -it / 2 },
        modifier = modifier,
    ) {
        val label = remember(timestamp) { formatDetailDateSeparator(timestamp) }
        AnimatedContent(
            targetState = label,
            transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(100)) },
            label = "DesktopStickyDateLabel",
        ) { currentLabel ->
            if (currentLabel.isNotBlank()) {
                DesktopDatePill(
                    label = currentLabel,
                    palette = palette,
                    isFloating = true,
                )
            }
        }
    }
}

@Composable
private fun DesktopDatePill(
    label: String,
    palette: DesktopChatPalette,
    modifier: Modifier = Modifier,
    isFloating: Boolean = false,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = palette.dateSeparatorBg.copy(alpha = if (isFloating) 0.96f else 0.92f),
        border = BorderStroke(0.5.dp, palette.incomingBorder),
        tonalElevation = if (isFloating) 2.dp else 0.dp,
        shadowElevation = if (isFloating) 3.dp else 0.5.dp,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.incomingMeta,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DesktopScrollToBottomButton(
    visible: Boolean,
    unreadCount: Int,
    palette: DesktopChatPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter =
            fadeIn(tween(150)) +
                scaleIn(initialScale = 0.78f, animationSpec = spring(dampingRatio = 0.72f)) +
                slideInVertically(tween(150)) { it / 2 },
        exit =
            fadeOut(tween(120)) +
                scaleOut(targetScale = 0.8f, animationSpec = tween(120)) +
                slideOutVertically(tween(120)) { it / 2 },
        modifier = modifier,
    ) {
        Box {
            Surface(
                onClick = onClick,
                shape = CircleShape,
                color = palette.composerFieldBg,
                border = BorderStroke(0.6.dp, palette.incomingBorder),
                tonalElevation = 3.dp,
                shadowElevation = 4.dp,
                modifier =
                    Modifier
                        .size(42.dp)
                        .semantics {
                            contentDescription = "Scroll to latest message"
                        },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.KeyboardDoubleArrowDown,
                        contentDescription = null,
                        tint = palette.incomingMeta,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (unreadCount > 0) {
                val badgeText = if (unreadCount > 99) "99+" else "$unreadCount"
                Surface(
                    shape = CircleShape,
                    color = palette.accent,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-4).dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.onAccent,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopTypingIndicatorBubble(
    palette: DesktopChatPalette,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(
            shape = resolveDesktopBubbleShape(isOutgoing = false, isFirstInGroup = true),
            color = palette.incomingBubbleBg,
            border = BorderStroke(0.5.dp, palette.incomingBorder),
            tonalElevation = 1.dp,
            shadowElevation = 1.dp,
        ) {
            DesktopTypingDotsIndicator(
                dotColor = palette.accent,
                dotSize = 7.dp,
                modifier =
                    Modifier.padding(
                        start = 10.dp + BUBBLE_TAIL_WIDTH,
                        end = 12.dp,
                        top = 11.dp,
                        bottom = 11.dp,
                    ),
            )
        }
    }
}

@Composable
private fun DesktopTypingDotsIndicator(
    dotColor: Color,
    dotSize: Dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val transition = rememberInfiniteTransition(label = "DesktopTypingDotsTransition")
    val dot1OffsetState =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = -3f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(TYPING_DOT_ANIM_MS, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "DesktopDot1Offset",
        )
    val dot2OffsetState =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = -3f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(TYPING_DOT_ANIM_MS, delayMillis = TYPING_DOT2_DELAY_MS, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "DesktopDot2Offset",
        )
    val dot3OffsetState =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = -3f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(TYPING_DOT_ANIM_MS, delayMillis = TYPING_DOT3_DELAY_MS, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "DesktopDot3Offset",
        )
    val dotOffsetStates = remember(dot1OffsetState, dot2OffsetState, dot3OffsetState) { listOf(dot1OffsetState, dot2OffsetState, dot3OffsetState) }

    Row(
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        dotOffsetStates.forEach { offsetState ->
            Box(
                modifier =
                    Modifier
                        .graphicsLayer { translationY = offsetState.value * density }
                        .size(dotSize)
                        .background(dotColor, CircleShape),
            )
        }
    }
}
