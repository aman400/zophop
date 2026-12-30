package dev.zophop.ui.chats

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.LiveLocationMode
import dev.zophop.data.LiveLocationPolicyStatus
import dev.zophop.data.PeerLocationSharePolicy
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.feature.chat.domain.ChatLiveLocationSession
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.feature.location.permission.rememberLiveLocationPermissionController
import dev.zophop.feature.location.ui.FullScreenLiveMapViewer
import dev.zophop.plugin.immich.ImmichAssetItem
import dev.zophop.plugin.immich.ImmichAssetPickerSheet
import dev.zophop.plugin.immich.ImmichClient
import dev.zophop.plugin.immich.ImmichConnectionConfig
import dev.zophop.plugin.immich.ImmichPushOutcome
import dev.zophop.plugin.immich.pushChatMediaToImmich
import dev.zophop.ui.chats.detail.ChatDetailBackHandler
import dev.zophop.ui.chats.detail.ChatDetailBody
import dev.zophop.ui.chats.detail.ChatDetailComposerHost
import dev.zophop.ui.chats.detail.ChatDetailDialogs
import dev.zophop.ui.chats.detail.ChatDetailRichOverlays
import dev.zophop.ui.chats.detail.ChatDetailScaffoldTopBar
import dev.zophop.ui.chats.detail.ChatNotificationSuppressorEffect
import dev.zophop.ui.chats.detail.ChatTimelineItem
import dev.zophop.ui.chats.detail.PeerProfileSheet
import dev.zophop.ui.chats.detail.RefHolder
import dev.zophop.ui.chats.detail.StarredMessagesSheet
import dev.zophop.ui.chats.detail.WhatsAppWallpaperPattern
import dev.zophop.ui.chats.detail.buildChatAliases
import dev.zophop.ui.chats.detail.buildChatTimelineItems
import dev.zophop.ui.chats.detail.computeInChatMatchingIndices
import dev.zophop.ui.chats.detail.formatDetailDateSeparator
import dev.zophop.ui.chats.detail.parsePayloadCached
import dev.zophop.ui.chats.detail.prewarmChatBubbleCaches
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

val LocalAudioPlaybackState = compositionLocalOf { AudioPlaybackState() }
val LocalAudioPlaybackStateFlow = compositionLocalOf<StateFlow<AudioPlaybackState>?> { null }

private data class PendingAttachmentProcessing(
    val fileName: String,
    val processedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val isVideo: Boolean = false,
    val job: Job? = null,
)

@Composable
private fun AttachmentProcessingBanner(
    state: PendingAttachmentProcessing?,
    palette: ChatWindowPalette,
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
                (current.processedBytes.toFloat() / current.totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
        val subtitle =
            if (current.totalBytes > 0L) {
                val pct = ((progress ?: 0f) * 100f).toInt()
                "${ChatRichContentFormatter.formatByteSize(current.processedBytes)} / ${
                    ChatRichContentFormatter.formatByteSize(current.totalBytes)
                } ($pct%)"
            } else {
                if (current.isVideo) "Processing video…" else "Processing file…"
            }
        Surface(
            color = palette.composerFieldBg,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = palette.incomingBorder.copy(alpha = 0.5f))
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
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
                                imageVector =
                                    if (current.isVideo) {
                                        Icons.Default.Videocam
                                    } else {
                                        Icons.Default.Description
                                    },
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = current.fileName.ifBlank { if (current.isVideo) "Preparing video…" else "Preparing file…" },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.incomingText,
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
                            color = palette.incomingMeta,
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

fun formatDateSeparator(
    epochMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
): String = formatDetailDateSeparator(epochMillis, nowMillis)

@Composable
fun chatDetailResolvedColorsForTest(): Map<String, Color> {
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val palette = resolveChatWindowPalette(isDark)
    return mapOf(
        "wallpaperBg" to palette.wallpaperBg,
        "outgoingBubbleBg" to palette.outgoingBubbleBg,
        "accent" to palette.accent,
        "onAccent" to palette.onAccent,
    )
}

@Composable
private fun resolveChatWindowPalette(isDark: Boolean): ChatWindowPalette {
    val cs = MaterialTheme.colorScheme
    return remember(isDark, cs) {
        ChatWindowPalette(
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

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatDetailScreen(
    chatId: String,
    chatTitle: String,
    messages: List<ChatMessageEntity>,
    hasMoreHistory: Boolean = true,
    isLoadingInitialMessages: Boolean = false,
    connectedDevice: ConnectedChatDevice? = null,
    extraAliases: Set<String> = emptySet(),
    targetMessageId: String? = null,
    searchHighlightQuery: String = "",
    isRefreshingDevice: Boolean = false,
    isRefreshingDeviceProvider: (() -> Boolean)? = null,
    isPeerTyping: Boolean = false,
    isPeerTypingProvider: (() -> Boolean)? = null,
    enableContextualActions: Boolean = true,
    enterToSend: Boolean = false,
    reactions: List<ChatReactionEntity> = emptyList(),
    onRefreshDeviceStatus: (() -> Unit)? = null,
    onSendTypingSignal: ((Boolean) -> Unit)? = null,
    onSendMessage: ((String) -> Unit)? = null,
    onSendMessageWithReply: ((String, ChatMessageEntity?) -> Unit)? = null,
    onSendRichMessage: ((messageType: String, body: String, payload: ChatRichPayload, mediaBytes: ByteArray?, replyTo: ChatMessageEntity?) -> Unit)? = null,
    onSendMultiPhotos: ((attachments: List<PreparedMediaAttachment>, caption: String, replyTo: ChatMessageEntity?) -> Unit)? = null,
    onToggleReaction: ((ChatMessageEntity, String) -> Unit)? = null,
    onRetryMessage: (String) -> Unit = {},
    onLoadMoreOlderMessages: (() -> Unit)? = null,
    pinnedMessage: ChatMessageEntity? = null,
    starredMessages: List<ChatMessageEntity> = emptyList(),
    onTogglePin: (String) -> Unit = {},
    onToggleStar: (String) -> Unit = {},
    onRetryAllQueued: (() -> Unit)? = null,
    onPauseTransfer: ((String) -> Unit)? = null,
    onCancelQueuedMessage: ((String) -> Unit)? = null,
    onOpenDeliveryPolicy: (() -> Unit)? = null,
    onOpenChatSettings: (() -> Unit)? = null,
    onOpenPairingSettings: (() -> Unit)? = null,
    onStartVoiceCall: (() -> Unit)? = null,
    onStartVideoCall: (() -> Unit)? = null,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)? = null,
    isBubbleMode: Boolean = false,
    onBack: () -> Unit,
    onMarkAsRead: () -> Unit,
    onDeleteMessage: (String) -> Unit,
    onDeleteMessageForEveryone: ((String) -> Unit)? = null,
    onDeleteMessageWithMedia: ((messageId: String, deleteMedia: Boolean) -> Unit)? = null,
    onDeleteMessageForEveryoneWithMedia: ((messageId: String, deleteMedia: Boolean) -> Unit)? = null,
    onEditMessage: ((messageId: String, newBody: String) -> Unit)? = null,
    onDeleteChat: () -> Unit,
    liveLocationSessions: Map<String, ChatLiveLocationSession> = emptyMap(),
    peerLocationPolicies: Map<String, PeerLocationSharePolicy> = emptyMap(),
    mapLibreStyleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    immichConfig: ImmichConnectionConfig? = null,
    onStartTimedLiveLocation: ((durationMs: Long, isApproximate: Boolean) -> Unit)? = null,
    onStopTimedLiveLocation: (() -> Unit)? = null,
    onSetAlwaysLiveLocation: ((enabled: Boolean, isApproximate: Boolean, sendAnchorMessage: Boolean) -> Unit)? = null,
    onRequestPeerLiveLocation: ((sessionId: String) -> Unit)? = null,
    onSendWatchHeartbeat: ((sessionId: String, isStart: Boolean) -> Unit)? = null,
    onSendWatchStop: ((sessionId: String) -> Unit)? = null,
    mentionCandidates: List<ChatMentionCandidate> = emptyList(),
    selfUsername: String = "",
    onOpenMyProfile: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val inChatSoundPlayer: InChatSoundPlayer = remember(context) { InChatSoundPlayer(context) }
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberSaveable(chatId, saver = LazyListState.Saver) { LazyListState() }
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val palette = resolveChatWindowPalette(isDark)
    var showPeerProfileSheet by remember { mutableStateOf(false) }
    var showStarredSheet by remember { mutableStateOf(false) }
    var showDeleteChatDialog by remember { mutableStateOf(false) }
    var pendingDeleteMessages by remember { mutableStateOf<List<ChatMessageEntity>>(emptyList()) }
    var selectedMessageIds by remember { mutableStateOf(emptySet<String>()) }
    var textSelectionMessageId by remember { mutableStateOf<String?>(null) }
    var activeEntityForAction by remember { mutableStateOf<ChatDetectedEntity?>(null) }
    var infoMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var isSearchInChatActive by rememberSaveable(chatId) { mutableStateOf(false) }
    var inChatSearchQuery by rememberSaveable(chatId) { mutableStateOf("") }
    var inChatMatchCursor by remember(chatId, inChatSearchQuery) { mutableIntStateOf(0) }
    var highlightedMessageId by remember(chatId, targetMessageId) { mutableStateOf<String?>(null) }
    var scrolledToTarget by remember(chatId, targetMessageId) { mutableStateOf(false) }
    var initializedScroll by remember(chatId, targetMessageId) { mutableStateOf(false) }
    var optimisticPendingMessages by remember(chatId) { mutableStateOf<List<ChatMessageEntity>>(emptyList()) }
    var liveMapViewerTarget by remember { mutableStateOf<Pair<ChatRichPayload, ChatLiveLocationSession?>?>(null) }
    var pendingLiveShareRequest by remember { mutableStateOf<Triple<Long, Boolean, Boolean>?>(null) }

    val peerIdForLive = connectedDevice?.peer?.peerId.orEmpty()
    val peerLocationPolicy = if (peerIdForLive.isNotBlank()) peerLocationPolicies[peerIdForLive] else null
    val activeSessionsForChat =
        remember(liveLocationSessions, chatId, peerIdForLive) {
            liveLocationSessions.values.filter {
                (it.chatId == chatId || (peerIdForLive.isNotBlank() && it.peerId == peerIdForLive)) &&
                    it.isEffectivelyActive()
            }
        }
    val incomingActiveSession = activeSessionsForChat.firstOrNull { !it.isOutgoing }
    val isLiveLocationActive =
        activeSessionsForChat.any { it.isOutgoing } || (peerLocationPolicy?.isActiveNow() == true)
    val isLiveLocationWarning =
        (peerLocationPolicy != null && peerLocationPolicy.isActiveNow() && peerLocationPolicy.status != LiveLocationPolicyStatus.ACTIVE) ||
            activeSessionsForChat.any { it.isOutgoing && it.status != LiveLocationPolicyStatus.ACTIVE }

    val liveLocationPermissionController =
        rememberLiveLocationPermissionController(
            onTimedGranted = {
                val req = pendingLiveShareRequest ?: return@rememberLiveLocationPermissionController
                pendingLiveShareRequest = null
                onStartTimedLiveLocation?.invoke(req.first, req.third)
            },
            onAlwaysGranted = {
                val req = pendingLiveShareRequest ?: return@rememberLiveLocationPermissionController
                pendingLiveShareRequest = null
                onSetAlwaysLiveLocation?.invoke(true, req.third, true)
            },
            onDenied = { isBackground ->
                pendingLiveShareRequest = null
                val msg =
                    if (isBackground) {
                        "Background location permission is required for Always-On sharing"
                    } else {
                        "Location permission is required to share live location"
                    }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            },
        )

    LaunchedEffect(messages) {
        if (optimisticPendingMessages.isNotEmpty()) {
            optimisticPendingMessages = filterUnmatchedOptimisticMessages(messages, optimisticPendingMessages)
        }
    }

    val displayMessages =
        remember(messages, optimisticPendingMessages) {
            if (optimisticPendingMessages.isEmpty()) {
                messages
            } else {
                val pendingNotYetInDb = filterUnmatchedOptimisticMessages(messages, optimisticPendingMessages)
                if (pendingNotYetInDb.isEmpty()) {
                    messages
                } else {
                    messages + pendingNotYetInDb
                }
            }
        }
    var hasNewMessagesBelow by remember(chatId) { mutableStateOf(false) }
    var unreadCountBelow by remember(chatId) { mutableIntStateOf(0) }
    var previousMessageCount by remember(chatId) { mutableIntStateOf(0) }
    var lastKnownBottomMessageId by remember(chatId) { mutableStateOf<String?>(null) }
    var isEmojiKeyboardOpen by rememberSaveable(chatId) { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    var replyTargetMessage by remember(chatId) { mutableStateOf<ChatMessageEntity?>(null) }
    var editingTargetMessage by remember(chatId) { mutableStateOf<ChatMessageEntity?>(null) }
    val lastQuickBarMessageHolder = remember(chatId) { RefHolder<ChatMessageEntity?>(null) }
    var showEmojiPickerForMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var reactionDetailsForMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var viewerPhotoMessage by remember { mutableStateOf<Pair<ChatMessageEntity, ChatRichPayload>?>(null) }
    var viewerPdfMessage by remember { mutableStateOf<Pair<ChatMessageEntity, ChatRichPayload>?>(null) }
    var viewerUnsupportedMessage by remember { mutableStateOf<Pair<ChatMessageEntity, ChatRichPayload>?>(null) }
    var showAttachmentPicker by remember { mutableStateOf(false) }
    var showImmichPicker by remember { mutableStateOf(false) }
    var pendingMediaPreview by remember { mutableStateOf<Pair<String, PreparedMediaAttachment>?>(null) }
    var pendingMultiPhotos by remember { mutableStateOf<List<PreparedMediaAttachment>>(emptyList()) }
    var pendingMultiPhotoUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var preparingMultiPhotoCount by remember { mutableIntStateOf(0) }
    var pendingMultiPhotoCaption by remember { mutableStateOf("") }
    var pendingMultiPhotoHd by remember { mutableStateOf(false) }
    var appendMultiPhotosOnPick by remember { mutableStateOf(false) }
    var multiPhotoPrepJob by remember(chatId) { mutableStateOf<Job?>(null) }
    var multiPhotoPrepGeneration by remember(chatId) { mutableIntStateOf(0) }
    var activeDropPermissions by remember(chatId) { mutableStateOf<android.view.DragAndDropPermissions?>(null) }
    var pendingContactSheet by remember { mutableStateOf<ChatRichPayload?>(null) }
    var pendingLocationSheet by remember { mutableStateOf<ChatRichPayload?>(null) }
    var pendingCameraUriAndFile by remember { mutableStateOf<Pair<Uri, File>?>(null) }
    var processingAttachment by remember(chatId) { mutableStateOf<PendingAttachmentProcessing?>(null) }

    DisposableEffect(chatId) {
        onDispose {
            processingAttachment?.job?.cancel()
            processingAttachment = null
            multiPhotoPrepJob?.cancel()
            multiPhotoPrepJob = null
            runCatching { activeDropPermissions?.release() }
            activeDropPermissions = null
        }
    }

    val startAttachmentPrep: (
        initialName: String,
        isVideo: Boolean,
        block: suspend (
            onMetadataReady: (String, Long) -> Unit,
            onProgress: (Long, Long) -> Unit,
        ) -> Unit,
    ) -> Unit = { initialName, isVideo, block ->
        processingAttachment?.job?.cancel()
        lateinit var activeJob: Job
        activeJob =
            coroutineScope.launch(start = CoroutineStart.LAZY) {
                val onMeta: (String, Long) -> Unit = { name, total ->
                    coroutineScope.launch(Dispatchers.Main.immediate) {
                        val current = processingAttachment
                        if (current?.job === activeJob) {
                            processingAttachment =
                                current.copy(
                                    fileName = name.ifBlank { current.fileName },
                                    totalBytes = total,
                                )
                        }
                    }
                }
                val onProg: (Long, Long) -> Unit = { copied, total ->
                    coroutineScope.launch(Dispatchers.Main.immediate) {
                        val current = processingAttachment
                        if (current?.job === activeJob) {
                            processingAttachment =
                                current.copy(
                                    processedBytes = copied,
                                    totalBytes = if (total > 0L) total else current.totalBytes,
                                )
                        }
                    }
                }
                try {
                    block(onMeta, onProg)
                } finally {
                    if (processingAttachment?.job === activeJob) {
                        processingAttachment = null
                    }
                }
            }
        processingAttachment =
            PendingAttachmentProcessing(
                fileName = initialName,
                processedBytes = 0L,
                totalBytes = -1L,
                isVideo = isVideo,
                job = activeJob,
            )
        activeJob.start()
    }

    val audioRecorder = remember(chatId, context) { ChatAudioRecorder(context, coroutineScope) }
    val audioPlayerController = remember(chatId, context) { ChatAudioPlayerController(context) }
    var voiceRecordMode by remember(chatId) { mutableStateOf(VoiceRecordUiMode.IDLE) }
    var draftPreviewAudio by remember(chatId) { mutableStateOf<Pair<ByteArray, Long>?>(null) }
    var isFinalizingVoice by remember(chatId) { mutableStateOf(false) }
    var holdPressStartElapsedMs by remember(chatId) { mutableLongStateOf(0L) }

    DisposableEffect(audioRecorder, audioPlayerController) {
        onDispose {
            audioRecorder.release()
            audioPlayerController.release()
        }
    }

    LaunchedEffect(audioPlayerController) {
        audioPlayerController.playbackState
            .map { it.errorMessage }
            .distinctUntilChanged()
            .collect { msg ->
                if (!msg.isNullOrBlank()) {
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
    }

    var pendingStarredToggles by remember(chatId) { mutableStateOf(emptyMap<String, Boolean>()) }
    var pendingPinnedId by remember(chatId) { mutableStateOf<String?>(null) }
    var pendingPinnedToggle by remember(chatId) { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(messages) {
        if (pendingStarredToggles.isNotEmpty()) {
            val confirmedIds =
                pendingStarredToggles.filter { (id, isStarred) ->
                    messages.any { it.id == id && it.isStarred == isStarred }
                }.keys
            if (confirmedIds.isNotEmpty()) {
                pendingStarredToggles = pendingStarredToggles - confirmedIds
            }
        }
        if (pendingPinnedId != null && pendingPinnedToggle != null) {
            if (messages.any { it.id == pendingPinnedId && it.isPinned == pendingPinnedToggle }) {
                pendingPinnedId = null
                pendingPinnedToggle = null
            }
        }
    }

    val enhancedDisplayMessages =
        remember(displayMessages, pendingStarredToggles, pendingPinnedId, pendingPinnedToggle) {
            if (pendingStarredToggles.isEmpty() && pendingPinnedId == null) return@remember displayMessages
            displayMessages.map { msg ->
                val starredOverride = pendingStarredToggles[msg.id]
                val pinnedOverride = if (msg.id == pendingPinnedId) pendingPinnedToggle else null

                val finalStarred = starredOverride ?: msg.isStarred
                val finalPinned = pinnedOverride ?: msg.isPinned

                if (finalStarred != msg.isStarred || finalPinned != msg.isPinned) {
                    msg.copy(isStarred = finalStarred, isPinned = finalPinned)
                } else {
                    msg
                }
            }
        }

    val effectivePinnedMessage =
        remember(enhancedDisplayMessages, pinnedMessage, pendingPinnedId, pendingPinnedToggle) {
            val pending = enhancedDisplayMessages.firstOrNull { it.id == pendingPinnedId && it.isPinned && !it.isDeleted }
            pending ?: pinnedMessage
        }

    val effectiveStarredMessages =
        remember(enhancedDisplayMessages, starredMessages) {
            (starredMessages + enhancedDisplayMessages.filter { it.isStarred }).distinctBy { it.id }
        }

    val handleToggleStar: (String) -> Unit = { msgId ->
        val msg = enhancedDisplayMessages.firstOrNull { it.id == msgId }
        val willBeStarred = msg?.isStarred != true
        pendingStarredToggles = pendingStarredToggles + (msgId to willBeStarred)
        onToggleStar(msgId)
        Toast.makeText(context, if (willBeStarred) "Message starred" else "Message unstarred", Toast.LENGTH_SHORT).show()
        selectedMessageIds = emptySet()
    }

    val handleTogglePin: (String) -> Unit = { msgId ->
        val msg = enhancedDisplayMessages.firstOrNull { it.id == msgId }
        val willBePinned = msg?.isPinned != true
        pendingPinnedId = msgId
        pendingPinnedToggle = willBePinned
        onTogglePin(msgId)
        Toast.makeText(context, if (willBePinned) "Message pinned" else "Message unpinned", Toast.LENGTH_SHORT).show()
        selectedMessageIds = emptySet()
    }

    val timelineItems =
        remember(enhancedDisplayMessages) {
            buildChatTimelineItems(enhancedDisplayMessages).asReversed()
        }

    ChatVoiceLifecycleEffect(
        voiceRecordMode = voiceRecordMode,
        snapshotFlow = audioRecorder.snapshot,
        onPauseAudioPlayback = { audioPlayerController.pauseIfPlaying() },
        onPauseLockedRecording = {
            coroutineScope.launch {
                val preview = audioRecorder.pauseAndReadPreviewAsync()
                if (preview != null) {
                    draftPreviewAudio = preview
                }
            }
        },
        onCancelHoldRecording = {
            voiceRecordMode = VoiceRecordUiMode.IDLE
            draftPreviewAudio = null
            coroutineScope.launch {
                audioRecorder.cancelAsync()
            }
        },
    )

    val sendPreparedVoiceAttachment: (AttachmentPrepResult<PreparedMediaAttachment>) -> Unit = { res ->
        voiceRecordMode = VoiceRecordUiMode.IDLE
        draftPreviewAudio = null
        when (res) {
            is AttachmentPrepResult.Success -> {
                val replyMsg = replyTargetMessage
                replyTargetMessage = null

                val optimisticMsg =
                    ChatMessageEntity(
                        id = res.value.payload.mediaId,
                        chatId = chatId,
                        chatTitle = chatTitle,
                        sender = "You",
                        body = "",
                        messageType = ChatMessageType.AUDIO,
                        payloadJson = ChatRichContentCodec.encodePayload(res.value.payload),
                        direction = ChatDirection.OUTGOING,
                        deliveryStatus = ChatDeliveryStatus.PENDING,
                        timestamp = System.currentTimeMillis(),
                        isRead = true,
                        replyToMessageId = replyMsg?.id.orEmpty(),
                        replyToSender = replyMsg?.sender.orEmpty(),
                        replyToPreview = replyMsg?.let { ChatRichContentFormatter.formatReplyPreview(it) }.orEmpty(),
                    )
                optimisticPendingMessages = optimisticPendingMessages + optimisticMsg

                coroutineScope.launch {
                    listState.scrollToItem(0)
                }

                onSendRichMessage?.invoke(
                    ChatMessageType.AUDIO,
                    "",
                    res.value.payload,
                    res.value.mediaBytes,
                    replyMsg,
                )
            }
            is AttachmentPrepResult.Failure ->
                Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
        }
    }

    var permissionControllerRef by remember { mutableStateOf<ChatAttachmentPermissionController?>(null) }
    val saveAudioToDownloads =
        rememberChatSaveMediaAction(
            permissionKind = ChatPermissionKind.FILES_AND_MEDIA,
            failureLabel = "Unable to save voice message",
        )

    val startVoiceRecording: () -> Boolean = startRec@{
        if (!hasMicrophonePermission(context)) {
            permissionControllerRef?.requestMicrophone()
            return@startRec false
        }
        isEmojiKeyboardOpen = false
        audioPlayerController.pauseIfPlaying()
        draftPreviewAudio = null
        holdPressStartElapsedMs = SystemClock.elapsedRealtime()
        voiceRecordMode = VoiceRecordUiMode.HOLD_RECORDING
        val sessionToken = audioRecorder.prepareStartToken()
        coroutineScope.launch {
            val startResult =
                audioRecorder.startAsync(
                    sessionToken = sessionToken,
                    onAutoLimitReached = { prepResult ->
                        coroutineScope.launch {
                            Toast.makeText(context, "Max voice note length reached", Toast.LENGTH_SHORT).show()
                            sendPreparedVoiceAttachment(prepResult)
                        }
                    },
                )
            startResult.onFailure { err ->
                voiceRecordMode = VoiceRecordUiMode.IDLE
                if (err is SecurityException) {
                    permissionControllerRef?.onMicrophoneAccessDenied(err.message)
                } else {
                    Toast.makeText(context, err.message ?: "Unable to start voice recording", Toast.LENGTH_SHORT).show()
                }
            }
        }
        true
    }

    val canSendAnyMessage = onSendMessageWithReply != null || onSendMessage != null
    var matchingIndices by remember(chatId, searchHighlightQuery) { mutableStateOf<List<Int>>(emptyList()) }
    val reactionsByMessageId =
        remember(reactions) {
            reactions.groupBy { it.messageId }
        }

    val photoPickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)) { uris ->
            val shouldAppend = appendMultiPhotosOnPick
            appendMultiPhotosOnPick = false
            if (uris.isNotEmpty()) {
                val cappedUris =
                    if (shouldAppend) {
                        val remaining = (30 - pendingMultiPhotos.size).coerceAtLeast(0)
                        uris.take(remaining)
                    } else {
                        uris.take(30)
                    }
                if (cappedUris.isEmpty()) {
                    Toast.makeText(context, "Maximum 30 photos per album", Toast.LENGTH_SHORT).show()
                    return@rememberLauncherForActivityResult
                }
                if (!shouldAppend) {
                    pendingMultiPhotos = emptyList()
                    pendingMultiPhotoUris = cappedUris
                    pendingMultiPhotoCaption = ""
                    pendingMultiPhotoHd = false
                } else {
                    pendingMultiPhotoUris = (pendingMultiPhotoUris + cappedUris).take(30)
                }
                val preserveHd = pendingMultiPhotoHd
                val baseList = if (shouldAppend) pendingMultiPhotos else emptyList()
                val slotResults = arrayOfNulls<PreparedMediaAttachment>(cappedUris.size)
                multiPhotoPrepJob?.cancel()
                val myGen = ++multiPhotoPrepGeneration
                preparingMultiPhotoCount = cappedUris.size
                multiPhotoPrepJob =
                    coroutineScope.launch {
                        val prep =
                            ChatAttachmentHelper.prepareMultiplePhotosFromUris(
                                context = context,
                                uris = cappedUris,
                                preserveOriginalQuality = preserveHd,
                                onPhotoPrepared = { idx, _, res ->
                                    coroutineScope.launch(Dispatchers.Main) {
                                        if (multiPhotoPrepGeneration != myGen) return@launch
                                        if (res is AttachmentPrepResult.Success && idx in slotResults.indices) {
                                            slotResults[idx] = res.value
                                            val ready = slotResults.filterNotNull()
                                            pendingMultiPhotos = (baseList + ready).take(30)
                                        }
                                        if (preparingMultiPhotoCount > 0) {
                                            preparingMultiPhotoCount--
                                        }
                                    }
                                },
                            )
                        if (multiPhotoPrepGeneration != myGen) return@launch
                        preparingMultiPhotoCount = 0
                        if (prep.hasPermissionError && prep.attachments.isEmpty()) {
                            permissionControllerRef?.onPhotoAccessDenied(prep.firstErrorReason.ifBlank { null })
                        } else if (prep.skippedCount > 0) {
                            val suffix =
                                prep.firstErrorReason.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
                            Toast.makeText(context, "${prep.skippedCount} photo(s) skipped$suffix", Toast.LENGTH_SHORT).show()
                        }
                        if (prep.attachments.isNotEmpty()) {
                            pendingMultiPhotos = (baseList + prep.attachments).take(30)
                        } else if (baseList.isEmpty()) {
                            pendingMultiPhotoUris = emptyList()
                        }
                    }
            }
        }

    val launchPhotoPicker = { append: Boolean ->
        appendMultiPhotosOnPick = append
        runCatching {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }.onFailure { err ->
            appendMultiPhotosOnPick = false
            if (err is SecurityException) {
                permissionControllerRef?.onPhotoAccessDenied(err.message)
            } else {
                Toast.makeText(context, "Unable to open photo picker", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val cameraLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            val captured = pendingCameraUriAndFile
            pendingCameraUriAndFile = null
            if (success && captured != null) {
                coroutineScope.launch {
                    when (val res = ChatAttachmentHelper.preparePhotoFromUri(context, captured.first)) {
                        is AttachmentPrepResult.Success -> {
                            pendingMultiPhotoUris = emptyList()
                            pendingMultiPhotoCaption = ""
                            pendingMultiPhotoHd = false
                            pendingMultiPhotos = listOf(res.value)
                        }
                        is AttachmentPrepResult.Failure ->
                            if (res.isPermissionError) {
                                permissionControllerRef?.onCameraPermissionDenied(res.reason)
                            } else {
                                Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                            }
                    }
                    runCatching { captured.second.delete() }
                }
            } else if (captured != null) {
                runCatching { captured.second.delete() }
            }
        }

    var pendingCameraVideoUriAndFile by remember { mutableStateOf<Pair<Uri, File>?>(null) }

    val cameraVideoLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { success ->
            val captured = pendingCameraVideoUriAndFile
            pendingCameraVideoUriAndFile = null
            if (success && captured != null) {
                startAttachmentPrep("Preparing video…", true) { onMeta, onProg ->
                    try {
                        when (
                            val res =
                                ChatAttachmentHelper.prepareVideoFromUri(
                                    context = context,
                                    uri = captured.first,
                                    onMetadataReady = onMeta,
                                    onProgress = onProg,
                                )
                        ) {
                            is AttachmentPrepResult.Success ->
                                pendingMediaPreview = ChatMessageType.VIDEO to res.value
                            is AttachmentPrepResult.Failure ->
                                if (res.isPermissionError) {
                                    permissionControllerRef?.onCameraPermissionDenied(res.reason)
                                } else {
                                    Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                                }
                        }
                    } finally {
                        runCatching { captured.second.delete() }
                    }
                }
            } else if (captured != null) {
                runCatching { captured.second.delete() }
            }
        }

    val launchCameraCapture = {
        val out = ChatAttachmentHelper.createCameraOutputUri(context)
        if (out != null) {
            pendingCameraUriAndFile = out
            runCatching { cameraLauncher.launch(out.first) }.onFailure { err ->
                pendingCameraUriAndFile = null
                runCatching { out.second.delete() }
                if (err is SecurityException) {
                    permissionControllerRef?.onCameraPermissionDenied(err.message)
                } else {
                    Toast.makeText(context, "Unable to launch camera", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            Toast.makeText(context, "Unable to open camera output file", Toast.LENGTH_SHORT).show()
        }
    }

    val launchCameraVideoCapture = {
        val out = ChatAttachmentHelper.createCameraOutputUri(context, isVideo = true)
        if (out != null) {
            pendingCameraVideoUriAndFile = out
            runCatching { cameraVideoLauncher.launch(out.first) }.onFailure { err ->
                pendingCameraVideoUriAndFile = null
                runCatching { out.second.delete() }
                if (err is SecurityException) {
                    permissionControllerRef?.onCameraPermissionDenied(err.message)
                } else {
                    Toast.makeText(context, "Unable to launch camera for video recording", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            Toast.makeText(context, "Unable to open camera video output file", Toast.LENGTH_SHORT).show()
        }
    }

    val filePickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                startAttachmentPrep("Preparing file…", false) { onMeta, onProg ->
                    when (
                        val res =
                            ChatAttachmentHelper.prepareFileFromUri(
                                context = context,
                                uri = uri,
                                onMetadataReady = onMeta,
                                onProgress = onProg,
                            )
                    ) {
                        is AttachmentPrepResult.Success ->
                            pendingMediaPreview = ChatMessageType.FILE to res.value
                        is AttachmentPrepResult.Failure ->
                            if (res.isPermissionError) {
                                permissionControllerRef?.onFileAccessDenied(res.reason)
                            } else {
                                Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                            }
                    }
                }
            }
        }

    val launchFilePicker = {
        runCatching {
            filePickerLauncher.launch(arrayOf("*/*"))
        }.onFailure { err ->
            if (err is SecurityException) {
                permissionControllerRef?.onFileAccessDenied(err.message)
            } else {
                Toast.makeText(context, "Unable to open file picker", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val contactPickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri = result.data?.data
            if (result.resultCode == Activity.RESULT_OK && uri != null) {
                when (val extracted = ChatAttachmentHelper.extractPickedContactResult(context, uri)) {
                    is AttachmentPrepResult.Success -> pendingContactSheet = extracted.value
                    is AttachmentPrepResult.Failure -> {
                        if (extracted.isPermissionError) {
                            permissionControllerRef?.onContactAccessDenied(extracted.reason)
                        } else {
                            Toast.makeText(context, "Unable to read selected contact; enter manually", Toast.LENGTH_SHORT).show()
                            pendingContactSheet = ChatRichPayload()
                        }
                    }
                }
            }
        }

    val fetchCurrentLocationIntoSheet = {
        coroutineScope.launch {
            when (val res = ChatAttachmentHelper.acquireCurrentLocation(context)) {
                is AttachmentPrepResult.Success -> pendingLocationSheet = res.value
                is AttachmentPrepResult.Failure -> {
                    Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                    if (pendingLocationSheet == null) {
                        pendingLocationSheet = ChatRichPayload(label = "Shared Location")
                    }
                }
            }
        }
    }

    val launchContactPicker = {
        val intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
        runCatching { contactPickerLauncher.launch(intent) }.onFailure { err ->
            if (err is SecurityException) {
                permissionControllerRef?.onContactAccessDenied(err.message)
            } else {
                pendingContactSheet = ChatRichPayload()
            }
        }
    }

    val permissionController =
        rememberChatAttachmentPermissionController(
            onLaunchCamera = { launchCameraCapture() },
            onLaunchCameraVideo = { launchCameraVideoCapture() },
            onMicrophoneGranted = {
                Toast.makeText(context, "Microphone enabled — hold mic to record", Toast.LENGTH_SHORT).show()
            },
            onFetchCurrentLocation = { fetchCurrentLocationIntoSheet() },
            onLaunchContactPicker = { launchContactPicker() },
            onRetryPhotoPick = { launchPhotoPicker(false) },
            onRetryFilePick = { launchFilePicker() },
            onOpenManualContact = { pendingContactSheet = ChatRichPayload() },
            onOpenManualLocation = { pendingLocationSheet = ChatRichPayload(label = "Shared Location") },
        )
    permissionControllerRef = permissionController

    val selectedMessages =
        remember(selectedMessageIds, messages) {
            messages.filter { it.id in selectedMessageIds }
        }
    val textSelectionMessage =
        remember(textSelectionMessageId, messages) {
            textSelectionMessageId?.let { id -> messages.firstOrNull { it.id == id } }
        }
    LaunchedEffect(displayMessages, chatTitle, inChatSearchQuery, isSearchInChatActive) {
        matchingIndices =
            if (!isSearchInChatActive || inChatSearchQuery.isBlank()) {
                emptyList()
            } else if (displayMessages.size <= 100) {
                computeInChatMatchingIndices(displayMessages, chatTitle, inChatSearchQuery, true)
            } else {
                withContext(Dispatchers.Default) {
                    computeInChatMatchingIndices(displayMessages, chatTitle, inChatSearchQuery, true)
                }
            }
    }
    val latestWorkflowMessage =
        remember(connectedDevice, messages) {
            if (connectedDevice == null) messages.lastOrNull(::isWorkflowMessage) else null
        }
    val resolvedPeerId =
        remember(connectedDevice, messages.size, messages.lastOrNull()?.targetPeerId) {
            connectedDevice?.peer?.peerId?.ifBlank { null }
                ?: messages.lastOrNull { it.targetPeerId.isNotBlank() }?.targetPeerId.orEmpty()
        }
    val chatAliases =
        remember(
            chatId,
            chatTitle,
            connectedDevice,
            extraAliases,
            messages.size,
            messages.firstOrNull()?.targetPeerId,
            messages.lastOrNull()?.targetPeerId,
        ) {
            buildChatAliases(chatId, chatTitle, connectedDevice, extraAliases, messages)
        }

    ChatDetailBackHandler(
        isBubbleMode = isBubbleMode,
        hasActiveEntity = activeEntityForAction != null,
        hasInfoMessage = infoMessage != null,
        hasTextSelection = textSelectionMessage != null,
        hasSelectedMessages = selectedMessages.isNotEmpty(),
        isSearchActive = isSearchInChatActive,
        isEmojiKeyboardOpen = isEmojiKeyboardOpen,
        isVoiceRecording = voiceRecordMode != VoiceRecordUiMode.IDLE,
        onClearActiveEntity = { activeEntityForAction = null },
        onClearInfoMessage = { infoMessage = null },
        onClearTextSelection = { textSelectionMessageId = null },
        onClearSelectedMessages = { selectedMessageIds = emptySet() },
        onCloseSearch = {
            isSearchInChatActive = false
            inChatSearchQuery = ""
            highlightedMessageId = null
        },
        onCloseEmojiKeyboard = { isEmojiKeyboardOpen = false },
        onCancelVoiceRecording = {
            audioPlayerController.stop()
            voiceRecordMode = VoiceRecordUiMode.IDLE
            draftPreviewAudio = null
            coroutineScope.launch {
                audioRecorder.cancelAsync()
            }
        },
        onBack = onBack,
    )

    val peerId = connectedDevice?.peer?.peerId.orEmpty()
    LaunchedEffect(chatId, chatTitle, peerId) {
        withContext(Dispatchers.IO) {
            ChatNotificationHelper.publishConversationShortcut(context, chatId, chatTitle, peerId)
        }
    }

    ChatNotificationSuppressorEffect(
        context = context,
        chatAliases = chatAliases,
        peerId = resolvedPeerId,
        onMarkAsRead = onMarkAsRead,
    )

    LaunchedEffect(chatId, displayMessages.size, displayMessages.lastOrNull()?.id, enableContextualActions) {
        if (displayMessages.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                prewarmChatBubbleCaches(displayMessages, enableContextualActions)
            }
        }
    }

    LaunchedEffect(chatId, displayMessages.size, displayMessages.lastOrNull()?.id, timelineItems.size, targetMessageId) {
        val currentLastMsg = displayMessages.lastOrNull()
        if (currentLastMsg != null && currentLastMsg.direction == ChatDirection.INCOMING && !currentLastMsg.isRead) {
            ChatNotificationHelper.cancelChatNotificationsAsync(
                context = context,
                identifiers = chatAliases,
                preserveActiveBubbles = true,
            )
        }
        if (timelineItems.isNotEmpty()) {
            val targetIdx =
                if (!targetMessageId.isNullOrBlank() && !scrolledToTarget) {
                    timelineItems.indexOfFirst { targetMessageId in it.messageIds }
                } else {
                    -1
                }
            val isNewBottomMessage =
                currentLastMsg != null &&
                    lastKnownBottomMessageId != null &&
                    currentLastMsg.id != lastKnownBottomMessageId

            if (!initializedScroll) {
                val firstUnreadTimelineIdx = timelineItems.indexOfFirst { it is ChatTimelineItem.UnreadDivider }
                if (targetIdx >= 0) {
                    listState.scrollToItem(targetIdx, scrollOffset = -400)
                    scrolledToTarget = true
                    highlightedMessageId = targetMessageId
                } else if (firstUnreadTimelineIdx >= 0) {
                    listState.scrollToItem(firstUnreadTimelineIdx, scrollOffset = -200)
                } else if (targetMessageId.isNullOrBlank()) {
                    listState.scrollToItem(0)
                }
                initializedScroll = true
            } else if (isNewBottomMessage) {
                val latestIsOutgoing = currentLastMsg.direction == ChatDirection.OUTGOING
                val firstVisibleIdx = listState.firstVisibleItemIndex
                val nearBottom = firstVisibleIdx <= 3
                val targetReady = targetMessageId.isNullOrBlank() || scrolledToTarget
                val shouldScrollToLatest = latestIsOutgoing || (nearBottom && targetReady)
                if (shouldScrollToLatest) {
                    coroutineScope.launch {
                        yield()
                        if (timelineItems.isNotEmpty()) {
                            listState.scrollToItem(0)
                        }
                    }
                    hasNewMessagesBelow = false
                    unreadCountBelow = 0
                    if (messages.any { !it.isRead }) {
                        onMarkAsRead()
                    }
                } else {
                    hasNewMessagesBelow = true
                    unreadCountBelow++
                }
                if (latestIsOutgoing) {
                    inChatSoundPlayer.playSentSound()
                } else {
                    inChatSoundPlayer.playReceivedSound()
                }
            }
            lastKnownBottomMessageId = currentLastMsg?.id
            previousMessageCount = messages.size
        }
    }

    val showTypingBubble by
        remember(isPeerTyping, isPeerTypingProvider) {
            derivedStateOf { isPeerTypingProvider?.invoke() ?: isPeerTyping }
        }
    LaunchedEffect(chatId, showTypingBubble) {
        if (showTypingBubble && initializedScroll && !listState.isScrollInProgress) {
            val nearBottom = listState.firstVisibleItemIndex <= 2 || !listState.canScrollForward
            if (nearBottom) {
                yield()
                listState.animateScrollToItem(0)
            }
        }
    }

    val latestMessages by rememberUpdatedState(messages)
    val latestOnMarkAsRead by rememberUpdatedState(onMarkAsRead)
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex <= 1 && latestMessages.any { !it.isRead }
        }.distinctUntilChanged()
            .collect { shouldMarkRead ->
                if (shouldMarkRead) {
                    latestOnMarkAsRead()
                }
            }
    }

    LaunchedEffect(isSearchInChatActive, inChatSearchQuery, inChatMatchCursor, matchingIndices, timelineItems) {
        if (isSearchInChatActive) {
            if (matchingIndices.isNotEmpty()) {
                val safeIdx = inChatMatchCursor.coerceIn(0, matchingIndices.lastIndex)
                val msgIdx = matchingIndices[safeIdx]
                val targetId = messages[msgIdx].id
                val timelineIdx = timelineItems.indexOfFirst { targetId in it.messageIds }.coerceAtLeast(0)
                listState.scrollToItem(timelineIdx, scrollOffset = -400)
                highlightedMessageId = targetId
            } else {
                highlightedMessageId = null
            }
        }
    }

    LaunchedEffect(highlightedMessageId) {
        if (highlightedMessageId != null) {
            delay(1800.milliseconds)
            highlightedMessageId = null
        }
    }

    val handleEntityClick: (ChatDetectedEntity) -> Unit = { entity ->
        if (entity.type == ChatEntityType.URL) {
            openExternalUrl(context, entity.uri)
        } else {
            activeEntityForAction = entity
        }
    }

    val mentionConfig =
        remember(mentionCandidates, selfUsername, connectedDevice) {
            ChatMentionConfig(
                knownUsernames = mentionCandidates.map { it.username }.filter { it.isNotBlank() }.toSet(),
                mentionDisplayNames =
                    mentionCandidates
                        .filter { it.username.isNotBlank() && it.displayName.isNotBlank() }
                        .associate { it.username to it.displayName },
                selfUsername = selfUsername,
                onMentionClick = { clickedUsername ->
                    if (selfUsername.isNotBlank() && clickedUsername.equals(selfUsername, ignoreCase = true)) {
                        onOpenMyProfile?.invoke()
                    } else if (connectedDevice != null && connectedDevice.peer.username.equals(clickedUsername, ignoreCase = true)) {
                        showPeerProfileSheet = true
                    }
                },
            )
        }
    var isDragOverChat by remember(chatId) { mutableStateOf(false) }
    val hostView = LocalView.current
    val canDropMedia = onSendRichMessage != null
    val latestCanDropMedia by rememberUpdatedState(canDropMedia)
    val latestOnSendRichMessage by rememberUpdatedState(onSendRichMessage)
    val chatDropTarget =
        remember(context, hostView, chatId) {
            object : DragAndDropTarget {
                override fun onEntered(event: DragAndDropEvent) {
                    if (latestCanDropMedia) isDragOverChat = true
                }

                override fun onExited(event: DragAndDropEvent) {
                    isDragOverChat = false
                }

                override fun onEnded(event: DragAndDropEvent) {
                    isDragOverChat = false
                }

                override fun onDrop(event: DragAndDropEvent): Boolean {
                    isDragOverChat = false
                    val androidEvent = event.toAndroidDragEvent()
                    val clipData = androidEvent.clipData
                    val canHandle =
                        latestCanDropMedia &&
                            latestOnSendRichMessage != null &&
                            clipData != null &&
                            clipData.itemCount > 0
                    return if (!canHandle) {
                        false
                    } else {
                        var curCtx: android.content.Context? = context
                        var activity: Activity? = null
                        while (curCtx is android.content.ContextWrapper) {
                            if (curCtx is Activity) {
                                activity = curCtx
                                break
                            }
                            curCtx = curCtx.baseContext
                        }
                        val dropPermissions =
                            if (activity != null) {
                                runCatching { activity.requestDragAndDropPermissions(androidEvent) }.getOrNull()
                            } else {
                                null
                            }
                        val imageUris = mutableListOf<Uri>()
                        val videoUris = mutableListOf<Uri>()
                        val otherUris = mutableListOf<Uri>()
                        val resolver = context.contentResolver
                        val description = clipData.description
                        val mimeCount = description?.mimeTypeCount ?: 0
                        for (i in 0 until clipData.itemCount) {
                            val uri = clipData.getItemAt(i)?.uri ?: continue
                            val mime = resolver.getType(uri).orEmpty().lowercase()
                            val descMime =
                                if (mimeCount > 0) {
                                    description?.getMimeType(i.coerceAtMost(mimeCount - 1)).orEmpty().lowercase()
                                } else {
                                    ""
                                }
                            val isSvg =
                                ChatAttachmentHelper.isSvgAttachment(mime) ||
                                    ChatAttachmentHelper.isSvgAttachment(descMime)
                            when {
                                !isSvg && (mime.startsWith("image/") || descMime.startsWith("image/")) -> imageUris += uri
                                mime.startsWith("video/") || descMime.startsWith("video/") -> videoUris += uri
                                else -> otherUris += uri
                            }
                        }
                        if (imageUris.isEmpty() && videoUris.isEmpty() && otherUris.isEmpty()) {
                            runCatching { dropPermissions?.release() }
                            false
                        } else {
                            if (imageUris.isNotEmpty()) {
                                val remaining = (30 - pendingMultiPhotos.size).coerceAtLeast(0)
                                val capped = imageUris.take(remaining)
                                if (capped.isNotEmpty()) {
                                    // Keep drop permissions alive until send/dismiss/replace so HD toggle can re-read URIs.
                                    if (dropPermissions != null) {
                                        runCatching { activeDropPermissions?.release() }
                                        activeDropPermissions = dropPermissions
                                    }
                                    val baseList = pendingMultiPhotos
                                    val shouldAppend = baseList.isNotEmpty()
                                    if (!shouldAppend) {
                                        pendingMultiPhotoUris = capped
                                        pendingMultiPhotoCaption = ""
                                        pendingMultiPhotoHd = false
                                    } else {
                                        pendingMultiPhotoUris = (pendingMultiPhotoUris + capped).take(30)
                                    }
                                    val slotResults = arrayOfNulls<PreparedMediaAttachment>(capped.size)
                                    multiPhotoPrepJob?.cancel()
                                    val myGen = ++multiPhotoPrepGeneration
                                    preparingMultiPhotoCount = capped.size
                                    multiPhotoPrepJob =
                                        coroutineScope.launch {
                                            val prep =
                                                ChatAttachmentHelper.prepareMultiplePhotosFromUris(
                                                    context = context,
                                                    uris = capped,
                                                    preserveOriginalQuality = pendingMultiPhotoHd,
                                                    onPhotoPrepared = { idx, _, res ->
                                                        coroutineScope.launch(Dispatchers.Main) {
                                                            if (multiPhotoPrepGeneration != myGen) return@launch
                                                            if (res is AttachmentPrepResult.Success && idx in slotResults.indices) {
                                                                slotResults[idx] = res.value
                                                                val ready = slotResults.filterNotNull()
                                                                pendingMultiPhotos = (baseList + ready).take(30)
                                                            }
                                                            if (preparingMultiPhotoCount > 0) {
                                                                preparingMultiPhotoCount--
                                                            }
                                                        }
                                                    },
                                                )
                                            if (multiPhotoPrepGeneration != myGen) return@launch
                                            preparingMultiPhotoCount = 0
                                            if (prep.attachments.isNotEmpty()) {
                                                pendingMultiPhotos = (baseList + prep.attachments).take(30)
                                            } else if (prep.skippedCount > 0) {
                                                Toast.makeText(
                                                    context,
                                                    "${prep.skippedCount} photo(s) skipped${prep.firstErrorReason.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()}",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        }
                                } else {
                                    runCatching { dropPermissions?.release() }
                                    Toast.makeText(context, "Maximum 30 photos per album", Toast.LENGTH_SHORT).show()
                                }
                            } else if (videoUris.isNotEmpty()) {
                                val firstVideoUri = videoUris.first()
                                startAttachmentPrep("Preparing video…", true) { onMeta, onProg ->
                                    try {
                                        when (
                                            val res =
                                                ChatAttachmentHelper.prepareVideoFromUri(
                                                    context = context,
                                                    uri = firstVideoUri,
                                                    onMetadataReady = onMeta,
                                                    onProgress = onProg,
                                                )
                                        ) {
                                            is AttachmentPrepResult.Success ->
                                                pendingMediaPreview = ChatMessageType.VIDEO to res.value
                                            is AttachmentPrepResult.Failure ->
                                                Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                                        }
                                    } finally {
                                        runCatching { dropPermissions?.release() }
                                    }
                                }
                            } else {
                                val firstFileUri = otherUris.first()
                                startAttachmentPrep("Preparing file…", false) { onMeta, onProg ->
                                    try {
                                        when (
                                            val res =
                                                ChatAttachmentHelper.prepareFileFromUri(
                                                    context = context,
                                                    uri = firstFileUri,
                                                    onMetadataReady = onMeta,
                                                    onProgress = onProg,
                                                )
                                        ) {
                                            is AttachmentPrepResult.Success ->
                                                pendingMediaPreview = ChatMessageType.FILE to res.value
                                            is AttachmentPrepResult.Failure ->
                                                Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                                        }
                                    } finally {
                                        runCatching { dropPermissions?.release() }
                                    }
                                }
                            }
                            true
                        }
                    }
                }
            }
        }
    CompositionLocalProvider(
        LocalAudioPlaybackStateFlow provides audioPlayerController.playbackState,
        LocalChatMentionConfig provides mentionConfig,
        LocalChatChecklistToggleHandler provides if (canSendAnyMessage) onEditMessage else null,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(palette.wallpaperBg)
                    .dragAndDropTarget(
                        shouldStartDragAndDrop = { event ->
                            latestCanDropMedia &&
                                event.mimeTypes().any { mime ->
                                    mime.startsWith("image/", ignoreCase = true) ||
                                        mime.startsWith("video/", ignoreCase = true) ||
                                        mime.startsWith("application/", ignoreCase = true) ||
                                        mime == "*/*"
                                }
                        },
                        target = chatDropTarget,
                    ),
        ) {
            WhatsAppWallpaperPattern(dotColor = palette.wallpaperDot)

            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    ChatDetailScaffoldTopBar(
                        context = context,
                        chatTitle = chatTitle,
                        messageCount = messages.size,
                        connectedDevice = connectedDevice,
                        latestWorkflowMessage = latestWorkflowMessage,
                        isRefreshingDevice = isRefreshingDevice,
                        isRefreshingDeviceProvider = isRefreshingDeviceProvider,
                        isPeerTyping = showTypingBubble,
                        textSelectionMessage = textSelectionMessage,
                        selectedMessages = selectedMessages,
                        isSearchInChatActive = isSearchInChatActive,
                        inChatSearchQuery = inChatSearchQuery,
                        inChatMatchCursor = inChatMatchCursor,
                        matchingCount = matchingIndices.size,
                        onRefreshDeviceStatus = onRefreshDeviceStatus,
                        onOpenDeliveryPolicy = onOpenDeliveryPolicy,
                        onOpenChatSettings = onOpenChatSettings,
                        onOpenPairingSettings = onOpenPairingSettings,
                        onStartVoiceCall = onStartVoiceCall,
                        onStartVideoCall = onStartVideoCall,
                        onOpenPeerProfile = { showPeerProfileSheet = true },
                        onOpenStarredSheet = { showStarredSheet = true },
                        isLiveLocationActive = isLiveLocationActive,
                        isAlwaysOnLocationActive = peerLocationPolicy?.mode == LiveLocationMode.ALWAYS,
                        isLiveLocationWarning = isLiveLocationWarning,
                        hasIncomingLiveLocation = incomingActiveSession != null,
                        incomingLiveLocationUpdatedAtMs = incomingActiveSession?.updatedAtMs ?: 0L,
                        onOpenIncomingLiveLocation =
                            incomingActiveSession?.let { session ->
                                {
                                    liveMapViewerTarget =
                                        ChatRichPayload(
                                            latitude = session.latitude,
                                            longitude = session.longitude,
                                            accuracyMeters = session.accuracyMeters,
                                            liveSessionId = session.sessionId,
                                            liveMode = session.mode,
                                            liveExpiresAtMs = session.expiresAtMs,
                                            isLiveActive = session.isActive,
                                            isApproximate = session.isApproximate,
                                            locationUpdatedAtMs = session.updatedAtMs,
                                        ) to session
                                }
                            },
                        onTogglePin = handleTogglePin,
                        onToggleStar = handleToggleStar,
                        onEditMessage =
                            if (canSendAnyMessage && onEditMessage != null) {
                                { msg ->
                                    replyTargetMessage = null
                                    editingTargetMessage = msg
                                    selectedMessageIds = emptySet()
                                }
                            } else {
                                null
                            },
                        onBack = onBack,
                        onDeleteChatClick = { showDeleteChatDialog = true },
                        onClearTextSelection = { textSelectionMessageId = null },
                        onClearSelectedMessages = { selectedMessageIds = emptySet() },
                        onReplyMessage =
                            if (canSendAnyMessage) {
                                { msg ->
                                    editingTargetMessage = null
                                    replyTargetMessage = msg
                                    selectedMessageIds = emptySet()
                                }
                            } else {
                                null
                            },
                        onSelectTextMessage = { id ->
                            textSelectionMessageId = id
                            selectedMessageIds = emptySet()
                        },
                        onShowMessageInfo = { msg ->
                            infoMessage = msg
                            selectedMessageIds = emptySet()
                        },
                        onSaveMediaMessage = { payload ->
                            if (!ChatTransferState.isActiveTransfer(payload) &&
                                !ChatTransferState.isPaused(payload) &&
                                !ChatTransferState.isCancelledOrFailed(payload)
                            ) {
                                saveAudioToDownloads(payload)
                            }
                            selectedMessageIds = emptySet()
                        },
                        onPushToImmich =
                            immichConfig?.let { activeImmichConfig ->
                                { items ->
                                    selectedMessageIds = emptySet()
                                    Toast.makeText(
                                        context,
                                        if (items.size == 1) "Pushing to Immich…" else "Pushing ${items.size} items to Immich…",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    coroutineScope.launch {
                                        var savedCount = 0
                                        var alreadySavedCount = 0
                                        var failedCount = 0
                                        items.forEach { (msg, payload) ->
                                            val res =
                                                ImmichClient.pushChatMediaToImmich(
                                                    context = context,
                                                    config = activeImmichConfig,
                                                    payload = payload,
                                                    createdAtMillis = msg.timestamp,
                                                )
                                            res.fold(
                                                onSuccess = { outcome ->
                                                    when (outcome) {
                                                        ImmichPushOutcome.SAVED -> savedCount++
                                                        ImmichPushOutcome.ALREADY_SAVED -> alreadySavedCount++
                                                    }
                                                },
                                                onFailure = { failedCount++ },
                                            )
                                        }
                                        val msg =
                                            when {
                                                items.size == 1 && savedCount == 1 -> "Saved to Immich"
                                                items.size == 1 && alreadySavedCount == 1 -> "Already saved in Immich"
                                                items.size == 1 -> "Failed to push to Immich"
                                                failedCount == 0 && savedCount > 0 -> "Saved $savedCount to Immich"
                                                failedCount == 0 -> "Already saved in Immich"
                                                else -> "Immich: $savedCount saved, $failedCount failed"
                                            }
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                        onRetryMessage = { id ->
                            onRetryMessage(id)
                            selectedMessageIds = emptySet()
                        },
                        onCancelQueuedMessage =
                            onCancelQueuedMessage?.let { cancelFn ->
                                { id ->
                                    cancelFn(id)
                                    selectedMessageIds = emptySet()
                                }
                            },
                        onDeleteMessages = { ids ->
                            val selected = messages.filter { it.id in ids }
                            val hasMedia =
                                selected.any { m ->
                                    m.messageType.equals(ChatMessageType.PHOTO, ignoreCase = true) ||
                                        m.messageType.equals(ChatMessageType.VIDEO, ignoreCase = true) ||
                                        m.messageType.equals(ChatMessageType.FILE, ignoreCase = true) ||
                                        m.messageType.equals(ChatMessageType.AUDIO, ignoreCase = true) ||
                                        parsePayloadCached(m.payloadJson)?.mediaId.orEmpty().isNotBlank()
                                }
                            if (onDeleteMessageForEveryone != null || hasMedia) {
                                pendingDeleteMessages = selected
                            } else {
                                ids.forEach(onDeleteMessage)
                                if (replyTargetMessage?.id in ids) {
                                    replyTargetMessage = null
                                }
                                selectedMessageIds = emptySet()
                            }
                        },
                        onOpenSearch = {
                            isSearchInChatActive = true
                            inChatMatchCursor = 0
                        },
                        onSearchQueryChange = { q ->
                            inChatSearchQuery = q
                            inChatMatchCursor = 0
                        },
                        onSearchCursorChange = { newCursor ->
                            inChatMatchCursor = newCursor
                        },
                        onCloseSearch = {
                            isSearchInChatActive = false
                            inChatSearchQuery = ""
                            highlightedMessageId = null
                        },
                    )
                },
                bottomBar = {
                    if (canSendAnyMessage) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AttachmentProcessingBanner(
                                state = processingAttachment,
                                palette = palette,
                                onCancel = {
                                    processingAttachment?.job?.cancel()
                                    processingAttachment = null
                                },
                            )
                            ChatDetailComposerHost(
                                chatId = chatId,
                                palette = palette,
                                isDark = isDark,
                                replyTargetMessage = replyTargetMessage,
                                editingTargetMessage = editingTargetMessage,
                                isEmojiKeyboardOpen = isEmojiKeyboardOpen,
                                voiceRecordMode = voiceRecordMode,
                                canSendRichMessage = onSendRichMessage != null,
                                enterToSend = enterToSend,
                                hasPausedPreview = draftPreviewAudio != null,
                                audioRecorder = audioRecorder,
                                audioPlayerController = audioPlayerController,
                                keyboardController = keyboardController,
                                onSendTypingSignal = onSendTypingSignal,
                                onDismissReply = { replyTargetMessage = null },
                                onDismissEdit = { editingTargetMessage = null },
                                onConfirmEdit = { editingMsg, newBody ->
                                    onEditMessage?.invoke(editingMsg.id, newBody)
                                },
                                onEmojiKeyboardOpenChange = { isEmojiKeyboardOpen = it },
                                onOpenAttachmentPicker = { showAttachmentPicker = true },
                                onOpenQuickCamera = { permissionController.requestCamera() },
                                onReceiveRichUris =
                                    onSendRichMessage?.let { sendRich ->
                                        { uris, fromKeyboard, retainToken ->
                                            startAttachmentPrep("Preparing attachment…", false) { onMeta, onProg ->
                                                val clipboardPhotos = mutableListOf<PreparedMediaAttachment>()

                                                fun dispatchDirectMedia(
                                                    msgType: String,
                                                    attachment: PreparedMediaAttachment,
                                                ) {
                                                    val replyMsg = replyTargetMessage
                                                    replyTargetMessage = null
                                                    val optimisticMsg =
                                                        ChatMessageEntity(
                                                            id =
                                                                attachment.payload.mediaId.ifBlank {
                                                                    "opt_${UUID.randomUUID()}"
                                                                },
                                                            chatId = chatId,
                                                            chatTitle = chatTitle,
                                                            sender = "You",
                                                            body = "",
                                                            messageType = msgType,
                                                            payloadJson =
                                                                ChatRichContentCodec.encodePayload(
                                                                    attachment.payload,
                                                                ),
                                                            direction = ChatDirection.OUTGOING,
                                                            deliveryStatus = ChatDeliveryStatus.PENDING,
                                                            timestamp = System.currentTimeMillis(),
                                                            isRead = true,
                                                            replyToMessageId = replyMsg?.id.orEmpty(),
                                                            replyToSender = replyMsg?.sender.orEmpty(),
                                                            replyToPreview =
                                                                replyMsg
                                                                    ?.let { ChatRichContentFormatter.formatReplyPreview(it) }
                                                                    .orEmpty(),
                                                        )
                                                    optimisticPendingMessages = optimisticPendingMessages + optimisticMsg
                                                    coroutineScope.launch { listState.scrollToItem(0) }
                                                    sendRich(
                                                        msgType,
                                                        "",
                                                        attachment.payload,
                                                        attachment.mediaBytes,
                                                        replyMsg,
                                                    )
                                                }

                                                for (uri in uris) {
                                                    val mime =
                                                        runCatching { context.contentResolver.getType(uri).orEmpty() }
                                                            .getOrDefault("")
                                                    val isVideo = mime.startsWith("video/", ignoreCase = true)
                                                    val isSvg = ChatAttachmentHelper.isSvgAttachment(mime)
                                                    val isImage =
                                                        !isSvg && (mime.startsWith("image/", ignoreCase = true) || mime.isBlank())
                                                    when {
                                                        isVideo -> {
                                                            when (
                                                                val res =
                                                                    ChatAttachmentHelper.prepareVideoFromUri(
                                                                        context = context,
                                                                        uri = uri,
                                                                        onMetadataReady = onMeta,
                                                                        onProgress = onProg,
                                                                    )
                                                            ) {
                                                                is AttachmentPrepResult.Success ->
                                                                    if (fromKeyboard) {
                                                                        dispatchDirectMedia(ChatMessageType.VIDEO, res.value)
                                                                    } else {
                                                                        pendingMediaPreview = ChatMessageType.VIDEO to res.value
                                                                    }
                                                                is AttachmentPrepResult.Failure ->
                                                                    Toast
                                                                        .makeText(context, res.reason, Toast.LENGTH_SHORT)
                                                                        .show()
                                                            }
                                                        }
                                                        isImage -> {
                                                            val photoRes =
                                                                ChatAttachmentHelper.preparePhotoFromUri(
                                                                    context = context,
                                                                    uri = uri,
                                                                    preserveAnimatedOrTransparent = true,
                                                                )
                                                            if (photoRes is AttachmentPrepResult.Success) {
                                                                if (fromKeyboard) {
                                                                    dispatchDirectMedia(ChatMessageType.PHOTO, photoRes.value)
                                                                } else {
                                                                    clipboardPhotos += photoRes.value
                                                                }
                                                            } else if (mime.isBlank()) {
                                                                when (
                                                                    val fileRes =
                                                                        ChatAttachmentHelper.prepareFileFromUri(
                                                                            context = context,
                                                                            uri = uri,
                                                                            onMetadataReady = onMeta,
                                                                            onProgress = onProg,
                                                                        )
                                                                ) {
                                                                    is AttachmentPrepResult.Success ->
                                                                        if (fromKeyboard) {
                                                                            dispatchDirectMedia(ChatMessageType.FILE, fileRes.value)
                                                                        } else {
                                                                            pendingMediaPreview =
                                                                                ChatMessageType.FILE to fileRes.value
                                                                        }
                                                                    is AttachmentPrepResult.Failure ->
                                                                        Toast
                                                                            .makeText(
                                                                                context,
                                                                                fileRes.reason,
                                                                                Toast.LENGTH_SHORT,
                                                                            ).show()
                                                                }
                                                            } else if (photoRes is AttachmentPrepResult.Failure) {
                                                                Toast
                                                                    .makeText(
                                                                        context,
                                                                        photoRes.reason,
                                                                        Toast.LENGTH_SHORT,
                                                                    ).show()
                                                            }
                                                        }
                                                        else -> {
                                                            when (
                                                                val fileRes =
                                                                    ChatAttachmentHelper.prepareFileFromUri(
                                                                        context = context,
                                                                        uri = uri,
                                                                        onMetadataReady = onMeta,
                                                                        onProgress = onProg,
                                                                    )
                                                            ) {
                                                                is AttachmentPrepResult.Success ->
                                                                    if (fromKeyboard) {
                                                                        dispatchDirectMedia(ChatMessageType.FILE, fileRes.value)
                                                                    } else {
                                                                        pendingMediaPreview =
                                                                            ChatMessageType.FILE to fileRes.value
                                                                    }
                                                                is AttachmentPrepResult.Failure ->
                                                                    Toast
                                                                        .makeText(context, fileRes.reason, Toast.LENGTH_SHORT)
                                                                        .show()
                                                            }
                                                        }
                                                    }
                                                }
                                                // Keep InputContentInfo Parcelable token alive until URI reads finish
                                                retainToken.hashCode()
                                                if (clipboardPhotos.isNotEmpty()) {
                                                    pendingMultiPhotoUris = emptyList()
                                                    pendingMultiPhotos = (pendingMultiPhotos + clipboardPhotos).take(30)
                                                }
                                            }
                                        }
                                    },
                                onSendTextMessage = { textToSend, replyMsg ->
                                    val optimisticMsg =
                                        ChatMessageEntity(
                                            id = "opt_${UUID.randomUUID()}",
                                            chatId = chatId,
                                            chatTitle = chatTitle,
                                            sender = "You",
                                            body = textToSend,
                                            direction = ChatDirection.OUTGOING,
                                            deliveryStatus = ChatDeliveryStatus.PENDING,
                                            timestamp = System.currentTimeMillis(),
                                            isRead = true,
                                            replyToMessageId = replyMsg?.id.orEmpty(),
                                            replyToSender = replyMsg?.sender.orEmpty(),
                                            replyToPreview =
                                                replyMsg?.let {
                                                    ChatRichContentFormatter.formatReplyPreview(it)
                                                }.orEmpty(),
                                        )
                                    optimisticPendingMessages = optimisticPendingMessages + optimisticMsg

                                    coroutineScope.launch {
                                        listState.scrollToItem(0)
                                    }

                                    if (onSendMessageWithReply != null) {
                                        onSendMessageWithReply(textToSend, replyMsg)
                                    } else {
                                        onSendMessage?.invoke(textToSend)
                                    }
                                },
                                onStartVoiceRecording = startVoiceRecording,
                                onCancelVoiceRecording = {
                                    voiceRecordMode = VoiceRecordUiMode.IDLE
                                    draftPreviewAudio = null
                                    coroutineScope.launch {
                                        audioRecorder.cancelAsync()
                                    }
                                },
                                onLockVoiceRecording = {
                                    voiceRecordMode = VoiceRecordUiMode.LOCKED
                                },
                                onReleaseVoiceRecording = {
                                    if (voiceRecordMode == VoiceRecordUiMode.HOLD_RECORDING && !isFinalizingVoice) {
                                        val pressDuration =
                                            (SystemClock.elapsedRealtime() - holdPressStartElapsedMs).coerceAtLeast(0L)
                                        val recordedElapsed = audioRecorder.snapshot.value.elapsedMs
                                        if (maxOf(pressDuration, recordedElapsed) < ChatAudioRecorder.MIN_VALID_RECORDING_MS) {
                                            voiceRecordMode = VoiceRecordUiMode.IDLE
                                            Toast.makeText(
                                                context,
                                                "Hold to record, release to send",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                            coroutineScope.launch {
                                                audioRecorder.cancelAsync()
                                            }
                                        } else {
                                            isFinalizingVoice = true
                                            voiceRecordMode = VoiceRecordUiMode.IDLE
                                            coroutineScope.launch {
                                                try {
                                                    val prepared = audioRecorder.finishAndPrepareAsync()
                                                    sendPreparedVoiceAttachment(prepared)
                                                } finally {
                                                    isFinalizingVoice = false
                                                }
                                            }
                                        }
                                    }
                                },
                                onClickLockVoiceRecording = {
                                    if (startVoiceRecording()) {
                                        voiceRecordMode = VoiceRecordUiMode.LOCKED
                                    }
                                },
                                onDeleteLockedRecording = {
                                    audioPlayerController.stop()
                                    voiceRecordMode = VoiceRecordUiMode.IDLE
                                    draftPreviewAudio = null
                                    coroutineScope.launch {
                                        audioRecorder.cancelAsync()
                                    }
                                },
                                onToggleLockedPauseResume = {
                                    if (!isFinalizingVoice) {
                                        isFinalizingVoice = true
                                        coroutineScope.launch {
                                            try {
                                                if (audioRecorder.snapshot.value.isPaused) {
                                                    audioPlayerController.stop()
                                                    draftPreviewAudio = null
                                                    audioRecorder.resumeAsync()
                                                } else {
                                                    val preview = audioRecorder.pauseAndReadPreviewAsync()
                                                    if (preview != null) {
                                                        draftPreviewAudio = preview
                                                    }
                                                }
                                            } finally {
                                                isFinalizingVoice = false
                                            }
                                        }
                                    }
                                },
                                onToggleDraftPreview = {
                                    draftPreviewAudio?.let { (bytes, durMs) ->
                                        audioPlayerController.togglePlayPausePreview(bytes, durMs)
                                    }
                                },
                                onSeekDraftPreview = { fraction ->
                                    audioPlayerController.seekToFraction(
                                        ChatAudioPlayerController.DRAFT_PREVIEW_MEDIA_ID,
                                        fraction,
                                    )
                                },
                                onSendLockedRecording = {
                                    if (!isFinalizingVoice) {
                                        isFinalizingVoice = true
                                        audioPlayerController.stop()
                                        voiceRecordMode = VoiceRecordUiMode.IDLE
                                        coroutineScope.launch {
                                            try {
                                                val prepared = audioRecorder.finishAndPrepareAsync()
                                                sendPreparedVoiceAttachment(prepared)
                                            } finally {
                                                isFinalizingVoice = false
                                            }
                                        }
                                    }
                                },
                                mentionCandidates = mentionCandidates,
                            )
                        }
                    }
                },
            ) { innerPadding ->
                val singleSelected = selectedMessages.singleOrNull()?.takeUnless { it.isDeleted }
                val canShowQuickBar = onToggleReaction != null || canSendAnyMessage
                val quickBarTarget = if (singleSelected != null && canShowQuickBar) singleSelected else null
                Box(modifier = Modifier.fillMaxSize()) {
                    ChatDetailBody(
                        chatId = chatId,
                        innerPadding = innerPadding,
                        listState = listState,
                        chatTitle = chatTitle,
                        messages = messages,
                        hasMoreHistory = hasMoreHistory,
                        timelineItems = timelineItems,
                        reactionsByMessageId = reactionsByMessageId,
                        connectedDevice = connectedDevice,
                        isDark = isDark,
                        palette = palette,
                        selectedMessageIds = selectedMessageIds,
                        textSelectionMessageId = textSelectionMessageId,
                        highlightedMessageId = highlightedMessageId,
                        searchHighlightQuery =
                            if (isSearchInChatActive && inChatSearchQuery.isNotBlank()) {
                                inChatSearchQuery
                            } else {
                                searchHighlightQuery
                            },
                        highlightAllMatches = isSearchInChatActive && inChatSearchQuery.isNotBlank(),
                        targetMessageId = targetMessageId,
                        hasQuickReactionBar = quickBarTarget != null,
                        onToggleSelectMessage = { msgId ->
                            textSelectionMessageId = null
                            selectedMessageIds =
                                if (msgId in selectedMessageIds) {
                                    selectedMessageIds - msgId
                                } else {
                                    selectedMessageIds + msgId
                                }
                        },
                        onClearTextSelection = { textSelectionMessageId = null },
                        onSwipeReply =
                            if (canSendAnyMessage) {
                                { msg -> if (!msg.isDeleted) replyTargetMessage = msg }
                            } else {
                                null
                            },
                        onScrollToQuotedMessage = { quotedId ->
                            val targetIdx = timelineItems.indexOfFirst { quotedId in it.messageIds }
                            if (targetIdx >= 0) {
                                coroutineScope.launch {
                                    listState.animateScrollToItem(targetIdx, scrollOffset = -400)
                                    highlightedMessageId = quotedId
                                }
                            } else {
                                Toast.makeText(context, "Original message not in thread", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onToggleReaction =
                            onToggleReaction?.let { toggleFn ->
                                { msg, emoji -> toggleFn(msg, emoji) }
                            },
                        onShowReactionDetails = { msg -> reactionDetailsForMessage = msg },
                        onOpenPhotoViewer = { msg, payload ->
                            if (ChatTransferState.isMediaTransferComplete(msg, payload)) {
                                viewerPhotoMessage = msg to payload
                            }
                        },
                        onOpenPdfViewer = { msg, payload ->
                            if (ChatTransferState.isMediaTransferComplete(msg, payload)) {
                                if (ChatAttachmentHelper.isPdfAttachment(payload)) {
                                    viewerPdfMessage = msg to payload
                                } else {
                                    viewerUnsupportedMessage = msg to payload
                                }
                            }
                        },
                        onToggleAudioPlay = { msg, payload ->
                            if (ChatTransferState.isMediaTransferComplete(msg, payload)) {
                                audioPlayerController.togglePlayPause(payload.mediaId, payload.durationMs)
                            }
                        },
                        onSeekAudio = { mediaId, fraction ->
                            audioPlayerController.seekToFraction(mediaId, fraction)
                        },
                        onCycleAudioSpeed = { audioPlayerController.cycleSpeed() },
                        enableContextualActions = enableContextualActions,
                        linkPreviewFetcher = linkPreviewFetcher,
                        onEntityClick = handleEntityClick,
                        onOpenPreviewUrl = { url -> openExternalUrl(context, url) },
                        onRetryMessage = onRetryMessage,
                        onRetryAllQueued = onRetryAllQueued,
                        onPauseTransfer = onPauseTransfer,
                        onCancelQueuedMessage = onCancelQueuedMessage,
                        unreadCountBelow = unreadCountBelow,
                        isLoadingInitialMessages = isLoadingInitialMessages,
                        pinnedMessage = effectivePinnedMessage,
                        onTogglePin = handleTogglePin,
                        onHighlightMessage = { highlightedMessageId = it },
                        onLoadMoreOlderMessages = onLoadMoreOlderMessages,
                        onScrollToBottom = {
                            hasNewMessagesBelow = false
                            unreadCountBelow = 0
                            if (messages.any { !it.isRead }) {
                                onMarkAsRead()
                            }
                            if (timelineItems.isNotEmpty()) {
                                coroutineScope.launch {
                                    if (listState.firstVisibleItemIndex > 6) {
                                        listState.scrollToItem(6)
                                    }
                                    listState.animateScrollToItem(0)
                                }
                            }
                        },
                        onClearNewMessagesBelow = { hasNewMessagesBelow = false },
                        isPeerTyping = showTypingBubble,
                        isPeerTypingProvider = null,
                        liveLocationSessions = liveLocationSessions,
                        mapLibreStyleConfig = mapLibreStyleConfig,
                        onOpenLiveMap = { payload, session ->
                            liveMapViewerTarget = payload to session
                        },
                        onStopLiveSharing = {
                            onStopTimedLiveLocation?.invoke()
                        },
                        onCallBack =
                            if (onStartVoiceCall != null || onStartVideoCall != null) {
                                { isVideo ->
                                    if (isVideo) {
                                        (onStartVideoCall ?: onStartVoiceCall)?.invoke()
                                    } else {
                                        (onStartVoiceCall ?: onStartVideoCall)?.invoke()
                                    }
                                }
                            } else {
                                null
                            },
                    )

                    if (quickBarTarget != null) {
                        lastQuickBarMessageHolder.value = quickBarTarget
                    }
                    AnimatedVisibility(
                        visible = quickBarTarget != null,
                        enter =
                            fadeIn(tween(150)) +
                                scaleIn(
                                    initialScale = 0.86f,
                                    animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                                ) +
                                slideInVertically(tween(150)) { -it / 3 },
                        exit =
                            fadeOut(tween(110)) +
                                scaleOut(targetScale = 0.90f, animationSpec = tween(110)),
                        modifier =
                            Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = innerPadding.calculateTopPadding() + 6.dp),
                    ) {
                        lastQuickBarMessageHolder.value?.let { singleMsg ->
                            ChatQuickReactionBar(
                                selectedMessage = singleMsg,
                                reactionsForMessage = reactionsByMessageId[singleMsg.id].orEmpty(),
                                onToggleEmoji = { emoji ->
                                    onToggleReaction?.invoke(singleMsg, emoji)
                                    selectedMessageIds = emptySet()
                                },
                                onOpenMoreEmojis = { showEmojiPickerForMessage = singleMsg },
                                onReply =
                                    if (canSendAnyMessage) {
                                        {
                                            replyTargetMessage = singleMsg
                                            selectedMessageIds = emptySet()
                                        }
                                    } else {
                                        null
                                    },
                            )
                        }
                    }
                }
            }
        }

        if (isDragOverChat && canDropMedia) {
            val dropAccent = MaterialTheme.colorScheme.primary
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0B141A).copy(alpha = 0.78f))
                        .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .drawWithContent {
                                drawContent()
                                drawRoundRect(
                                    color = dropAccent,
                                    cornerRadius = CornerRadius(20.dp.toPx(), 20.dp.toPx()),
                                    style =
                                        Stroke(
                                            width = 3.dp.toPx(),
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f),
                                        ),
                                )
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = dropAccent.copy(alpha = 0.2f),
                            modifier = Modifier.size(68.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.AddPhotoAlternate,
                                    contentDescription = null,
                                    tint = dropAccent,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                        }
                        Text(
                            text = "Drop photos or files to send",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        Text(
                            text = "Photos open in preview before sending",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.75f),
                        )
                    }
                }
            }
        }

        val hasActiveRichOverlay =
            showEmojiPickerForMessage != null ||
                reactionDetailsForMessage != null ||
                viewerPhotoMessage != null ||
                viewerPdfMessage != null ||
                viewerUnsupportedMessage != null ||
                (showAttachmentPicker && onSendRichMessage != null) ||
                pendingMediaPreview != null ||
                pendingMultiPhotos.isNotEmpty() ||
                preparingMultiPhotoCount > 0 ||
                pendingContactSheet != null ||
                pendingLocationSheet != null
        if (!isLoadingInitialMessages || hasActiveRichOverlay) {
            ChatDetailRichOverlays(
                messages = messages,
                showEmojiPickerForMessage = showEmojiPickerForMessage,
                reactionDetailsForMessage = reactionDetailsForMessage,
                reactionsByMessageId = reactionsByMessageId,
                viewerPhotoMessage = viewerPhotoMessage,
                viewerPdfMessage = viewerPdfMessage,
                viewerUnsupportedMessage = viewerUnsupportedMessage,
                showAttachmentPicker = showAttachmentPicker && onSendRichMessage != null,
                pendingMediaPreview = pendingMediaPreview,
                pendingMultiPhotos = pendingMultiPhotos,
                preparingMultiPhotoCount = preparingMultiPhotoCount,
                pendingMultiPhotoCaption = pendingMultiPhotoCaption,
                isMultiPhotoHd = pendingMultiPhotoHd,
                onMultiPhotoCaptionChange = { pendingMultiPhotoCaption = it },
                onToggleMultiPhotoHd =
                    if (pendingMultiPhotoUris.isNotEmpty() && preparingMultiPhotoCount == 0 && pendingMultiPhotoUris.size == pendingMultiPhotos.size) {
                        {
                            val nextHd = !pendingMultiPhotoHd
                            val urisToReencode = pendingMultiPhotoUris
                            multiPhotoPrepJob?.cancel()
                            val myGen = ++multiPhotoPrepGeneration
                            preparingMultiPhotoCount = urisToReencode.size
                            multiPhotoPrepJob =
                                coroutineScope.launch {
                                    val prep =
                                        ChatAttachmentHelper.prepareMultiplePhotosFromUris(
                                            context = context,
                                            uris = urisToReencode,
                                            preserveOriginalQuality = nextHd,
                                        )
                                    if (multiPhotoPrepGeneration != myGen) return@launch
                                    preparingMultiPhotoCount = 0
                                    if (prep.attachments.isNotEmpty()) {
                                        pendingMultiPhotoHd = nextHd
                                        pendingMultiPhotos = prep.attachments
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "Could not re-encode photos${prep.firstErrorReason.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()}",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                        }
                    } else {
                        null
                    },
                onMoveMultiPhoto = { fromIdx, toIdx ->
                    if (fromIdx in pendingMultiPhotos.indices && toIdx in pendingMultiPhotos.indices && fromIdx != toIdx) {
                        val mutable = pendingMultiPhotos.toMutableList()
                        val moved = mutable.removeAt(fromIdx)
                        mutable.add(toIdx, moved)
                        pendingMultiPhotos = mutable
                        if (pendingMultiPhotoUris.size == pendingMultiPhotos.size) {
                            val mutableUris = pendingMultiPhotoUris.toMutableList()
                            val movedUri = mutableUris.removeAt(fromIdx)
                            mutableUris.add(toIdx, movedUri)
                            pendingMultiPhotoUris = mutableUris
                        }
                    }
                },
                pendingContactSheet = pendingContactSheet,
                pendingLocationSheet = pendingLocationSheet,
                onToggleReaction = onToggleReaction,
                onClearSelection = { selectedMessageIds = emptySet() },
                onDismissEmojiPicker = { showEmojiPickerForMessage = null },
                onDismissReactionDetails = { reactionDetailsForMessage = null },
                onDismissPhotoViewer = { viewerPhotoMessage = null },
                onDismissPdfViewer = { viewerPdfMessage = null },
                onDismissUnsupportedViewer = { viewerUnsupportedMessage = null },
                onPickPhoto = { append -> launchPhotoPicker(append) },
                onTakePhoto = { permissionController.requestCamera() },
                onRecordVideo = { permissionController.requestCameraForVideo() },
                onPickFile = { launchFilePicker() },
                onPickContact = { permissionController.requestContacts() },
                onShareLocation = { permissionController.requestLocation() },
                onPickFromImmich = if (immichConfig != null) { { showImmichPicker = true } } else {
                    null
                },
                onDismissAttachmentPicker = { showAttachmentPicker = false },
                onSendMedia = { msgType, caption, attachment ->
                    val replyMsg = replyTargetMessage
                    replyTargetMessage = null
                    pendingMediaPreview = null
                    val optimisticMsg =
                        ChatMessageEntity(
                            id = attachment.payload.mediaId.ifBlank { "opt_${UUID.randomUUID()}" },
                            chatId = chatId,
                            chatTitle = chatTitle,
                            sender = "You",
                            body = caption,
                            messageType = msgType,
                            payloadJson = ChatRichContentCodec.encodePayload(attachment.payload),
                            direction = ChatDirection.OUTGOING,
                            deliveryStatus = ChatDeliveryStatus.PENDING,
                            timestamp = System.currentTimeMillis(),
                            isRead = true,
                            replyToMessageId = replyMsg?.id.orEmpty(),
                            replyToSender = replyMsg?.sender.orEmpty(),
                            replyToPreview = replyMsg?.let { ChatRichContentFormatter.formatReplyPreview(it) }.orEmpty(),
                        )
                    optimisticPendingMessages = optimisticPendingMessages + optimisticMsg
                    coroutineScope.launch { listState.scrollToItem(0) }
                    onSendRichMessage?.invoke(msgType, caption, attachment.payload, attachment.mediaBytes, replyMsg)
                },
                onDismissMediaPreview = { pendingMediaPreview = null },
                onRemoveMultiPhotoAt = { idx ->
                    pendingMultiPhotos = pendingMultiPhotos.filterIndexed { i, _ -> i != idx }
                    if (idx in pendingMultiPhotoUris.indices) {
                        pendingMultiPhotoUris = pendingMultiPhotoUris.filterIndexed { i, _ -> i != idx }
                    }
                },
                onSendMultiPhotos = { caption ->
                    multiPhotoPrepJob?.cancel()
                    multiPhotoPrepJob = null
                    multiPhotoPrepGeneration++
                    val toSend = pendingMultiPhotos
                    val replyMsg = replyTargetMessage
                    pendingMultiPhotos = emptyList()
                    pendingMultiPhotoUris = emptyList()
                    preparingMultiPhotoCount = 0
                    pendingMultiPhotoCaption = ""
                    pendingMultiPhotoHd = false
                    runCatching { activeDropPermissions?.release() }
                    activeDropPermissions = null
                    replyTargetMessage = null
                    if (toSend.isNotEmpty()) {
                        val albumId = if (toSend.size > 1) UUID.randomUUID().toString() else ""
                        val optimisticMsgs =
                            toSend.mapIndexed { idx, item ->
                                val payloadWithAlbum = item.payload.copy(albumId = albumId, albumIndex = idx, albumTotal = toSend.size)
                                ChatMessageEntity(
                                    id = payloadWithAlbum.mediaId.ifBlank { "opt_${UUID.randomUUID()}" },
                                    chatId = chatId,
                                    chatTitle = chatTitle,
                                    sender = "You",
                                    body = if (idx == 0) caption else "",
                                    messageType = ChatMessageType.PHOTO,
                                    payloadJson = ChatRichContentCodec.encodePayload(payloadWithAlbum),
                                    direction = ChatDirection.OUTGOING,
                                    deliveryStatus = ChatDeliveryStatus.PENDING,
                                    timestamp = System.currentTimeMillis() + idx,
                                    isRead = true,
                                    replyToMessageId = if (idx == 0) replyMsg?.id.orEmpty() else "",
                                    replyToSender = if (idx == 0) replyMsg?.sender.orEmpty() else "",
                                    replyToPreview =
                                        if (idx == 0 && replyMsg != null) {
                                            ChatRichContentFormatter.formatReplyPreview(replyMsg)
                                        } else {
                                            ""
                                        },
                                )
                            }
                        optimisticPendingMessages = optimisticPendingMessages + optimisticMsgs
                        coroutineScope.launch { listState.scrollToItem(0) }

                        if (onSendMultiPhotos != null) {
                            onSendMultiPhotos(toSend, caption, replyMsg)
                        } else if (onSendRichMessage != null) {
                            toSend.forEachIndexed { idx, item ->
                                val payloadWithAlbum = item.payload.copy(albumId = albumId, albumIndex = idx, albumTotal = toSend.size)
                                onSendRichMessage.invoke(
                                    ChatMessageType.PHOTO,
                                    if (idx == 0) caption else "",
                                    payloadWithAlbum,
                                    item.mediaBytes,
                                    if (idx == 0) replyMsg else null,
                                )
                            }
                        }
                    }
                },
                onDismissMultiPhotos = {
                    multiPhotoPrepJob?.cancel()
                    multiPhotoPrepJob = null
                    multiPhotoPrepGeneration++
                    pendingMultiPhotos = emptyList()
                    pendingMultiPhotoUris = emptyList()
                    preparingMultiPhotoCount = 0
                    pendingMultiPhotoCaption = ""
                    pendingMultiPhotoHd = false
                    runCatching { activeDropPermissions?.release() }
                    activeDropPermissions = null
                },
                onSendContact = { finalContact ->
                    val replyMsg = replyTargetMessage
                    replyTargetMessage = null
                    pendingContactSheet = null
                    onSendRichMessage?.invoke(ChatMessageType.CONTACT, "", finalContact, null, replyMsg)
                },
                onDismissContactSheet = { pendingContactSheet = null },
                onRefreshLocation = { permissionController.requestLocation() },
                onSendLocation = { finalLocation, caption ->
                    val replyMsg = replyTargetMessage
                    replyTargetMessage = null
                    pendingLocationSheet = null
                    onSendRichMessage?.invoke(ChatMessageType.LOCATION, caption, finalLocation, null, replyMsg)
                },
                onStartLiveLocation =
                    if (connectedDevice != null && (onStartTimedLiveLocation != null || onSetAlwaysLiveLocation != null)) {
                        { durationMs, isAlways, isApproximate ->
                            replyTargetMessage = null
                            pendingLocationSheet = null
                            pendingLiveShareRequest = Triple(durationMs, isAlways, isApproximate)
                            if (isAlways) {
                                liveLocationPermissionController.requestAlwaysPermissions()
                            } else {
                                liveLocationPermissionController.requestTimedPermissions()
                            }
                        }
                    } else {
                        null
                    },
                mapLibreStyleConfig = mapLibreStyleConfig,
                immichConfig = immichConfig,
                onDismissLocationSheet = { pendingLocationSheet = null },
            )
        }

        if (showImmichPicker && immichConfig != null) {
            val activeImmichConfig = immichConfig
            val remainingPhotos = (30 - pendingMultiPhotos.size).coerceAtLeast(1)
            ImmichAssetPickerSheet(
                config = activeImmichConfig,
                maxSelection = remainingPhotos,
                onAssetsSelected = { selectedAssets ->
                    showImmichPicker = false
                    if (selectedAssets.isEmpty()) return@ImmichAssetPickerSheet
                    val hasVideo = selectedAssets.any { it.isVideo }
                    val initialLabel =
                        if (selectedAssets.size == 1) {
                            "Downloading from Immich…"
                        } else {
                            "Downloading 1/${selectedAssets.size} from Immich…"
                        }
                    startAttachmentPrep(initialLabel, hasVideo) { onMeta, onProg ->
                        val dir = File(context.cacheDir, "immich_pick").apply { mkdirs() }
                        val downloadedPairs = mutableListOf<Pair<ImmichAssetItem, File>>()
                        try {
                            selectedAssets.forEachIndexed { index, asset ->
                                val prefix = if (selectedAssets.size > 1) "(${index + 1}/${selectedAssets.size}) " else ""
                                val displayName = asset.originalFileName.ifBlank { if (asset.isVideo) "video" else "photo" }
                                onMeta("Downloading $prefix$displayName", 0L)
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
                                val destFile = File(dir, "${asset.id}_$safeName")
                                val ok =
                                    withContext(Dispatchers.IO) {
                                        ImmichClient.downloadOriginal(
                                            serverUrl = activeImmichConfig.serverUrl,
                                            apiKey = activeImmichConfig.apiKey,
                                            assetId = asset.id,
                                            destFile = destFile,
                                            onProgress = { done, total ->
                                                if (total > 0L) {
                                                    onProg(done, total)
                                                }
                                            },
                                        )
                                    }
                                if (ok) {
                                    downloadedPairs += asset to destFile
                                } else {
                                    destFile.delete()
                                }
                            }

                            if (downloadedPairs.isEmpty()) {
                                Toast.makeText(context, "Failed to download from Immich", Toast.LENGTH_SHORT).show()
                                return@startAttachmentPrep
                            }
                            if (downloadedPairs.size < selectedAssets.size) {
                                val skipped = selectedAssets.size - downloadedPairs.size
                                Toast.makeText(
                                    context,
                                    "Could not download $skipped item(s) from Immich",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }

                            if (downloadedPairs.size == 1) {
                                val (asset, file) = downloadedPairs.first()
                                val uri = Uri.fromFile(file)
                                if (asset.isVideo) {
                                    onMeta("Preparing video…", file.length())
                                    when (
                                        val res =
                                            ChatAttachmentHelper.prepareVideoFromUri(
                                                context = context,
                                                uri = uri,
                                                onMetadataReady = onMeta,
                                                onProgress = onProg,
                                            )
                                    ) {
                                        is AttachmentPrepResult.Success ->
                                            pendingMediaPreview = ChatMessageType.VIDEO to res.value
                                        is AttachmentPrepResult.Failure ->
                                            Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    onMeta("Preparing photo…", file.length())
                                    when (
                                        val res =
                                            ChatAttachmentHelper.preparePhotoFromUri(
                                                context = context,
                                                uri = uri,
                                            )
                                    ) {
                                        is AttachmentPrepResult.Success ->
                                            pendingMediaPreview = ChatMessageType.PHOTO to res.value
                                        is AttachmentPrepResult.Failure ->
                                            Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            } else {
                                val photoPairs = downloadedPairs.filterNot { it.first.isVideo }
                                val videoPairs = downloadedPairs.filter { it.first.isVideo }
                                if (videoPairs.isEmpty()) {
                                    // All photos: open the multi-photo album preview sheet.
                                    onMeta("Preparing ${photoPairs.size} photos…", 0L)
                                    val uris = photoPairs.map { Uri.fromFile(it.second) }
                                    val prep =
                                        ChatAttachmentHelper.prepareMultiplePhotosFromUris(
                                            context = context,
                                            uris = uris,
                                            preserveOriginalQuality = false,
                                        )
                                    if (prep.attachments.isNotEmpty()) {
                                        pendingMultiPhotos = (pendingMultiPhotos + prep.attachments).take(30)
                                        pendingMultiPhotoUris = emptyList()
                                    } else {
                                        Toast.makeText(
                                            context,
                                            prep.firstErrorReason.ifBlank { "Failed to prepare photos" },
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                } else {
                                    // Mixed photos + videos or multiple videos: prepare & send sequentially with sender progress.
                                    val replyMsg = replyTargetMessage
                                    var sentAny = false
                                    if (photoPairs.isNotEmpty()) {
                                        onMeta("Preparing ${photoPairs.size} photo(s)…", 0L)
                                        val uris = photoPairs.map { Uri.fromFile(it.second) }
                                        val prep =
                                            ChatAttachmentHelper.prepareMultiplePhotosFromUris(
                                                context = context,
                                                uris = uris,
                                                preserveOriginalQuality = false,
                                            )
                                        if (prep.attachments.isNotEmpty()) {
                                            val albumId = if (prep.attachments.size > 1) UUID.randomUUID().toString() else ""
                                            val opts =
                                                prep.attachments.mapIndexed { idx, item ->
                                                    val payloadWithAlbum =
                                                        item.payload.copy(
                                                            albumId = albumId,
                                                            albumIndex = idx,
                                                            albumTotal = prep.attachments.size,
                                                        )
                                                    ChatMessageEntity(
                                                        id = payloadWithAlbum.mediaId.ifBlank { "opt_${UUID.randomUUID()}" },
                                                        chatId = chatId,
                                                        chatTitle = chatTitle,
                                                        sender = "You",
                                                        body = "",
                                                        messageType = ChatMessageType.PHOTO,
                                                        payloadJson = ChatRichContentCodec.encodePayload(payloadWithAlbum),
                                                        direction = ChatDirection.OUTGOING,
                                                        deliveryStatus = ChatDeliveryStatus.PENDING,
                                                        timestamp = System.currentTimeMillis() + idx,
                                                        isRead = true,
                                                        replyToMessageId = if (idx == 0) replyMsg?.id.orEmpty() else "",
                                                        replyToSender = if (idx == 0) replyMsg?.sender.orEmpty() else "",
                                                        replyToPreview =
                                                            if (idx == 0 && replyMsg != null) {
                                                                ChatRichContentFormatter.formatReplyPreview(replyMsg)
                                                            } else {
                                                                ""
                                                            },
                                                    )
                                                }
                                            optimisticPendingMessages = optimisticPendingMessages + opts
                                            if (onSendMultiPhotos != null) {
                                                onSendMultiPhotos(prep.attachments, "", replyMsg)
                                            } else {
                                                prep.attachments.forEachIndexed { idx, item ->
                                                    val payloadWithAlbum =
                                                        item.payload.copy(
                                                            albumId = albumId,
                                                            albumIndex = idx,
                                                            albumTotal = prep.attachments.size,
                                                        )
                                                    onSendRichMessage?.invoke(
                                                        ChatMessageType.PHOTO,
                                                        "",
                                                        payloadWithAlbum,
                                                        item.mediaBytes,
                                                        if (idx == 0) replyMsg else null,
                                                    )
                                                }
                                            }
                                            sentAny = true
                                        }
                                    }
                                    videoPairs.forEachIndexed { idx, (asset, file) ->
                                        val prefix = "(${idx + 1}/${videoPairs.size}) "
                                        onMeta("Preparing video $prefix${asset.originalFileName}", file.length())
                                        when (
                                            val res =
                                                ChatAttachmentHelper.prepareVideoFromUri(
                                                    context = context,
                                                    uri = Uri.fromFile(file),
                                                    onMetadataReady = { name, total -> onMeta("Preparing $prefix$name", total) },
                                                    onProgress = onProg,
                                                )
                                        ) {
                                            is AttachmentPrepResult.Success -> {
                                                val itemReply = if (!sentAny && idx == 0) replyMsg else null
                                                val optimisticMsg =
                                                    ChatMessageEntity(
                                                        id = res.value.payload.mediaId.ifBlank { "opt_${UUID.randomUUID()}" },
                                                        chatId = chatId,
                                                        chatTitle = chatTitle,
                                                        sender = "You",
                                                        body = "",
                                                        messageType = ChatMessageType.VIDEO,
                                                        payloadJson = ChatRichContentCodec.encodePayload(res.value.payload),
                                                        direction = ChatDirection.OUTGOING,
                                                        deliveryStatus = ChatDeliveryStatus.PENDING,
                                                        timestamp = System.currentTimeMillis() + idx,
                                                        isRead = true,
                                                        replyToMessageId = itemReply?.id.orEmpty(),
                                                        replyToSender = itemReply?.sender.orEmpty(),
                                                        replyToPreview =
                                                            itemReply?.let { ChatRichContentFormatter.formatReplyPreview(it) }.orEmpty(),
                                                    )
                                                optimisticPendingMessages = optimisticPendingMessages + optimisticMsg
                                                onSendRichMessage?.invoke(
                                                    ChatMessageType.VIDEO,
                                                    "",
                                                    res.value.payload,
                                                    res.value.mediaBytes,
                                                    itemReply,
                                                )
                                                sentAny = true
                                            }
                                            is AttachmentPrepResult.Failure -> {
                                                Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                    if (sentAny) {
                                        replyTargetMessage = null
                                        coroutineScope.launch { listState.scrollToItem(0) }
                                    }
                                }
                            }
                        } finally {
                            downloadedPairs.forEach { (_, file) -> file.delete() }
                        }
                    }
                },
                onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() },
                onDismiss = { showImmichPicker = false },
            )
        }

        ChatDetailDialogs(
            context = context,
            chatTitle = chatTitle,
            activeEntityForAction = activeEntityForAction,
            infoMessage = infoMessage,
            showDeleteChatDialog = showDeleteChatDialog,
            pendingDeleteMessages = pendingDeleteMessages,
            canDeleteForEveryone =
                onDeleteMessageForEveryone != null &&
                    pendingDeleteMessages.isNotEmpty() &&
                    pendingDeleteMessages.all {
                        !it.isDeleted &&
                            it.direction == ChatDirection.OUTGOING &&
                            it.targetPeerId.isNotBlank()
                    },
            onDismissEntityDialog = { activeEntityForAction = null },
            onDismissInfoDialog = { infoMessage = null },
            onSelectTextFromInfo = { id -> textSelectionMessageId = id },
            onDismissDeleteDialog = { showDeleteChatDialog = false },
            onConfirmDeleteChat = {
                showDeleteChatDialog = false
                onDeleteChat()
                onBack()
            },
            onDismissDeleteMessagesDialog = { pendingDeleteMessages = emptyList() },
            onConfirmDeleteForMe = { deleteMedia ->
                val ids = pendingDeleteMessages.map { it.id }
                pendingDeleteMessages = emptyList()
                ids.forEach { id ->
                    if (onDeleteMessageWithMedia != null) {
                        onDeleteMessageWithMedia(id, deleteMedia)
                    } else {
                        onDeleteMessage(id)
                    }
                }
                if (replyTargetMessage?.id in ids) {
                    replyTargetMessage = null
                }
                selectedMessageIds = emptySet()
            },
            onConfirmDeleteForEveryone = { deleteMedia ->
                val ids = pendingDeleteMessages.map { it.id }
                pendingDeleteMessages = emptyList()
                ids.forEach { id ->
                    if (onDeleteMessageForEveryoneWithMedia != null) {
                        onDeleteMessageForEveryoneWithMedia(id, deleteMedia)
                    } else {
                        onDeleteMessageForEveryone?.invoke(id)
                    }
                }
                if (replyTargetMessage?.id in ids) {
                    replyTargetMessage = null
                }
                selectedMessageIds = emptySet()
            },
        )

        if (showPeerProfileSheet && connectedDevice != null) {
            PeerProfileSheet(
                connectedDevice = connectedDevice,
                onDismiss = { showPeerProfileSheet = false },
                peerLocationPolicy = peerLocationPolicy,
                incomingLiveSession = incomingActiveSession,
                onToggleAlwaysLocation =
                    onSetAlwaysLiveLocation?.let { fn ->
                        { enabled, approx -> fn(enabled, approx, false) }
                    },
                onViewIncomingLocationOnMap =
                    incomingActiveSession?.let { session ->
                        {
                            showPeerProfileSheet = false
                            liveMapViewerTarget =
                                ChatRichPayload(
                                    latitude = session.latitude,
                                    longitude = session.longitude,
                                    accuracyMeters = session.accuracyMeters,
                                    liveSessionId = session.sessionId,
                                    liveMode = session.mode,
                                    liveExpiresAtMs = session.expiresAtMs,
                                    isLiveActive = session.isActive,
                                    isApproximate = session.isApproximate,
                                    locationUpdatedAtMs = session.updatedAtMs,
                                ) to session
                        }
                    },
                onOpenPairingSettings = onOpenPairingSettings,
                onOpenDeliveryPolicy = onOpenDeliveryPolicy,
                onStartVoiceCall = onStartVoiceCall,
                onStartVideoCall = onStartVideoCall,
                onOpenStarredSheet = { showStarredSheet = true },
                onOpenChatSettings = onOpenChatSettings,
            )
        }

        liveMapViewerTarget?.let { (initialPayload, initialSession) ->
            val sessionId = initialSession?.sessionId ?: initialPayload.liveSessionId
            val candidateById = sessionId.takeIf { it.isNotBlank() }?.let { liveLocationSessions[it] }
            val liveSession =
                if (candidateById != null && candidateById.isEffectivelyActive()) {
                    candidateById
                } else {
                    val targetOutgoing = initialSession?.isOutgoing == true
                    peerIdForLive
                        .takeIf { it.isNotBlank() }
                        ?.let { pid ->
                            liveLocationSessions.values
                                .filter { it.isOutgoing == targetOutgoing && it.peerId == pid && it.isEffectivelyActive() }
                                .maxByOrNull { it.updatedAtMs }
                        }
                        ?: candidateById
                        ?: initialSession
                }
            val lat = liveSession?.latitude?.takeIf { it != 0.0 } ?: initialPayload.latitude
            val lng = liveSession?.longitude?.takeIf { it != 0.0 } ?: initialPayload.longitude
            val acc = liveSession?.accuracyMeters ?: initialPayload.accuracyMeters
            val updatedAt = liveSession?.updatedAtMs?.takeIf { it > 0L } ?: initialPayload.locationUpdatedAtMs
            val mode = liveSession?.mode?.ifBlank { initialPayload.liveMode } ?: initialPayload.liveMode
            val expiresAt = liveSession?.expiresAtMs?.takeIf { it > 0L } ?: initialPayload.liveExpiresAtMs
            val isOutgoingSession = liveSession?.isOutgoing ?: (mode == LiveLocationMode.ALWAYS && peerLocationPolicy?.sessionId == sessionId)
            val active =
                liveSession?.isEffectivelyActive()
                    ?: (initialPayload.isLiveActive && (mode != LiveLocationMode.TIMED || expiresAt == 0L || System.currentTimeMillis() < expiresAt))
            val approx = liveSession?.isApproximate ?: initialPayload.isApproximate

            FullScreenLiveMapViewer(
                title = chatTitle,
                latitude = lat,
                longitude = lng,
                accuracyMeters = acc,
                updatedAtMs = updatedAt,
                mode = mode,
                isLiveActive = active,
                isOutgoing = isOutgoingSession,
                isApproximate = approx,
                expiresAtMs = expiresAt,
                styleConfig = mapLibreStyleConfig,
                markerTitle = if (isOutgoingSession) "You" else chatTitle,
                markerAvatarUri = if (isOutgoingSession) "" else connectedDevice?.peer?.avatarUri.orEmpty(),
                markerPeerId = if (isOutgoingSession) "" else peerIdForLive,
                onDismiss = { liveMapViewerTarget = null },
                onRefreshNow =
                    if (!isOutgoingSession && active && sessionId.isNotBlank()) {
                        { onRequestPeerLiveLocation?.invoke(sessionId) }
                    } else {
                        null
                    },
                onStopSharing =
                    if (isOutgoingSession && active) {
                        {
                            if (mode == LiveLocationMode.ALWAYS) {
                                onSetAlwaysLiveLocation?.invoke(false, approx, false)
                            } else {
                                onStopTimedLiveLocation?.invoke()
                            }
                            liveMapViewerTarget = null
                        }
                    } else {
                        null
                    },
                onSendWatchHeartbeat =
                    if (!isOutgoingSession && active && sessionId.isNotBlank()) {
                        { isStart -> onSendWatchHeartbeat?.invoke(sessionId, isStart) }
                    } else {
                        null
                    },
                onSendWatchStop =
                    if (!isOutgoingSession && active && sessionId.isNotBlank()) {
                        { onSendWatchStop?.invoke(sessionId) }
                    } else {
                        null
                    },
            )
        }

        if (showStarredSheet) {
            StarredMessagesSheet(
                starredMessages = effectiveStarredMessages,
                palette = palette,
                onOpenMessage = { msg ->
                    val targetIdx = timelineItems.indexOfFirst { msg.id in it.messageIds }
                    if (targetIdx >= 0) {
                        coroutineScope.launch {
                            listState.animateScrollToItem(targetIdx, scrollOffset = -400)
                            highlightedMessageId = msg.id
                        }
                    }
                },
                onUnstar = { handleToggleStar(it) },
                onDismiss = { showStarredSheet = false },
            )
        }
    }
}

private fun filterUnmatchedOptimisticMessages(
    dbMessages: List<ChatMessageEntity>,
    optimisticPending: List<ChatMessageEntity>,
): List<ChatMessageEntity> {
    if (optimisticPending.isEmpty()) return emptyList()
    val dbIds = dbMessages.mapTo(HashSet()) { it.id }
    val earliestPendingTs = optimisticPending.minOf { it.timestamp } - 5_000L
    val unmatchedRecentDb =
        dbMessages.filterTo(ArrayList()) { it.timestamp >= earliestPendingTs }
    return optimisticPending.filter { pending ->
        if (pending.id in dbIds) return@filter false
        val pendingMediaId =
            parsePayloadCached(pending.payloadJson)?.mediaId.orEmpty()
        val matchIdx =
            if (pendingMediaId.isNotBlank()) {
                unmatchedRecentDb.indexOfFirst { dbMsg ->
                    dbMsg.direction == pending.direction &&
                        dbMsg.messageType == pending.messageType &&
                        parsePayloadCached(dbMsg.payloadJson)?.mediaId == pendingMediaId
                }
            } else {
                unmatchedRecentDb.indexOfFirst { dbMsg ->
                    dbMsg.direction == pending.direction &&
                        dbMsg.messageType == pending.messageType &&
                        dbMsg.body.trim() == pending.body.trim() &&
                        dbMsg.replyToMessageId == pending.replyToMessageId &&
                        dbMsg.timestamp >= pending.timestamp - 5_000L
                }
            }
        if (matchIdx >= 0) {
            unmatchedRecentDb.removeAt(matchIdx)
            false
        } else {
            true
        }
    }
}
