package dev.zophop.ui.chats

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Panorama
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.core.ui.formatClockTime
import dev.zophop.core.ui.rememberUse24HourTime
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.domain.engine.executors.ChatContextualAction
import dev.zophop.domain.engine.executors.ChatContextualActionEngine
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.plugin.p2p.P2pPeerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

val LocalAudioPlaybackState = compositionLocalOf { AudioPlaybackState() }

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
    return ChatWindowPalette(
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
    isPeerTyping: Boolean = false,
    enableContextualActions: Boolean = true,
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
    onCancelQueuedMessage: ((String) -> Unit)? = null,
    onOpenDeliveryPolicy: (() -> Unit)? = null,
    onStartVoiceCall: (() -> Unit)? = null,
    onStartVideoCall: (() -> Unit)? = null,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)? = null,
    isBubbleMode: Boolean = false,
    onBack: () -> Unit,
    onMarkAsRead: () -> Unit,
    onDeleteMessage: (String) -> Unit,
    onDeleteMessageForEveryone: ((String) -> Unit)? = null,
    onDeleteChat: () -> Unit,
    onUpdatePeerProfile: ((P2pPeerConfig) -> Unit)? = null,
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

    LaunchedEffect(messages) {
        if (optimisticPendingMessages.isNotEmpty()) {
            val dbIds = messages.mapTo(HashSet()) { it.id }
            val dbContentKeys = messages.mapTo(HashSet()) { "${it.direction}:${it.body.trim()}:${it.replyToMessageId}" }
            optimisticPendingMessages = optimisticPendingMessages.filter { pending ->
                pending.id !in dbIds && "${pending.direction}:${pending.body.trim()}:${pending.replyToMessageId}" !in dbContentKeys
            }
        }
    }

    val displayMessages =
        remember(messages, optimisticPendingMessages) {
            if (optimisticPendingMessages.isEmpty()) {
                messages
            } else {
                val dbIds = messages.mapTo(HashSet()) { it.id }
                val dbContentKeys = messages.mapTo(HashSet()) { "${it.direction}:${it.body.trim()}:${it.replyToMessageId}" }
                val pendingNotYetInDb =
                    optimisticPendingMessages.filter { pending ->
                        pending.id !in dbIds &&
                            "${pending.direction}:${pending.body.trim()}:${pending.replyToMessageId}" !in dbContentKeys
                    }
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
    var draftFieldValue by rememberSaveable(chatId, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    var isEmojiKeyboardOpen by rememberSaveable(chatId) { mutableStateOf(false) }
    val composerFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var replyTargetMessage by remember(chatId) { mutableStateOf<ChatMessageEntity?>(null) }
    var lastReplyTarget by remember(chatId) { mutableStateOf<ChatMessageEntity?>(null) }
    var lastQuickBarMessage by remember(chatId) { mutableStateOf<ChatMessageEntity?>(null) }
    var showEmojiPickerForMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var reactionDetailsForMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var viewerPhotoMessage by remember { mutableStateOf<Pair<ChatMessageEntity, ChatRichPayload>?>(null) }
    var viewerPdfMessage by remember { mutableStateOf<Pair<ChatMessageEntity, ChatRichPayload>?>(null) }
    var viewerUnsupportedMessage by remember { mutableStateOf<Pair<ChatMessageEntity, ChatRichPayload>?>(null) }
    var showAttachmentPicker by remember { mutableStateOf(false) }
    var pendingMediaPreview by remember { mutableStateOf<Pair<String, PreparedMediaAttachment>?>(null) }
    var pendingMultiPhotos by remember { mutableStateOf<List<PreparedMediaAttachment>>(emptyList()) }
    var appendMultiPhotosOnPick by remember { mutableStateOf(false) }
    var pendingContactSheet by remember { mutableStateOf<ChatRichPayload?>(null) }
    var pendingLocationSheet by remember { mutableStateOf<ChatRichPayload?>(null) }
    var pendingCameraUriAndFile by remember { mutableStateOf<Pair<Uri, File>?>(null) }

    val audioRecorder = remember(chatId, context) { ChatAudioRecorder(context, coroutineScope) }
    val audioPlayerController = remember(chatId, context) { ChatAudioPlayerController(context) }
    val recordingSnapshot by audioRecorder.snapshot.collectAsState()
    val audioPlaybackState by audioPlayerController.playbackState.collectAsState()
    var voiceRecordMode by remember(chatId) { mutableStateOf(VoiceRecordUiMode.IDLE) }
    var holdCancelFraction by remember(chatId) { mutableFloatStateOf(0f) }
    var holdLockFraction by remember(chatId) { mutableFloatStateOf(0f) }
    var draftPreviewAudio by remember(chatId) { mutableStateOf<Pair<ByteArray, Long>?>(null) }

    DisposableEffect(audioRecorder, audioPlayerController) {
        onDispose {
            audioRecorder.release()
            audioPlayerController.release()
        }
    }

    LaunchedEffect(audioPlaybackState.errorMessage) {
        val msg = audioPlaybackState.errorMessage
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    var pendingStarredToggles by remember(chatId) { mutableStateOf(emptyMap<String, Boolean>()) }
    var pendingPinnedId by remember(chatId) { mutableStateOf<String?>(null) }
    var pendingPinnedToggle by remember(chatId) { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(messages) {
        if (pendingStarredToggles.isNotEmpty()) {
            val confirmedIds = pendingStarredToggles.filter { (id, isStarred) ->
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
        remember(enhancedDisplayMessages, reactions) {
            buildChatTimelineItems(enhancedDisplayMessages).asReversed()
        }

    ChatVoiceLifecycleEffect(
        voiceRecordMode = voiceRecordMode,
        isRecordingPaused = recordingSnapshot.isPaused,
        onPauseAudioPlayback = { audioPlayerController.pauseIfPlaying() },
        onPauseLockedRecording = {
            if (audioRecorder.pause()) {
                draftPreviewAudio = audioRecorder.readPausedPreviewBytes()
            }
        },
        onCancelHoldRecording = {
            audioRecorder.cancel()
            voiceRecordMode = VoiceRecordUiMode.IDLE
            holdCancelFraction = 0f
            holdLockFraction = 0f
            draftPreviewAudio = null
        },
    )

    val sendPreparedVoiceAttachment: (AttachmentPrepResult<PreparedMediaAttachment>) -> Unit = { res ->
        voiceRecordMode = VoiceRecordUiMode.IDLE
        holdCancelFraction = 0f
        holdLockFraction = 0f
        draftPreviewAudio = null
        when (res) {
            is AttachmentPrepResult.Success -> {
                val replyMsg = replyTargetMessage
                replyTargetMessage = null

                val optimisticMsg = ChatMessageEntity(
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
                    replyToPreview = replyMsg?.let { ChatRichContentFormatter.formatReplyPreview(it) }.orEmpty()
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
        holdCancelFraction = 0f
        holdLockFraction = 0f
        val startResult =
            audioRecorder.start(
                onAutoLimitReached = { prepResult ->
                    coroutineScope.launch {
                        Toast.makeText(context, "Max voice note length reached", Toast.LENGTH_SHORT).show()
                        sendPreparedVoiceAttachment(prepResult)
                    }
                },
            )
        startResult.fold(
            onSuccess = {
                voiceRecordMode = VoiceRecordUiMode.HOLD_RECORDING
                true
            },
            onFailure = { err ->
                voiceRecordMode = VoiceRecordUiMode.IDLE
                if (err is SecurityException) {
                    permissionControllerRef?.onMicrophoneAccessDenied(err.message)
                } else {
                    Toast.makeText(context, err.message ?: "Unable to start voice recording", Toast.LENGTH_SHORT).show()
                }
                false
            },
        )
    }

    val canSendAnyMessage = onSendMessageWithReply != null || onSendMessage != null
    var matchingIndices by remember(chatId, searchHighlightQuery) { mutableStateOf<List<Int>>(emptyList()) }
    val reactionsByMessageId =
        remember(reactions) {
            reactions.groupBy { it.messageId }
        }

    val photoPickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)) { uris ->
            val shouldAppend = appendMultiPhotosOnPick
            appendMultiPhotosOnPick = false
            if (uris.isNotEmpty()) {
                coroutineScope.launch {
                    val prep = ChatAttachmentHelper.prepareMultiplePhotosFromUris(context, uris)
                    if (prep.hasPermissionError && prep.attachments.isEmpty()) {
                        permissionControllerRef?.onPhotoAccessDenied(prep.firstErrorReason.ifBlank { null })
                    } else if (prep.skippedCount > 0) {
                        val suffix =
                            prep.firstErrorReason.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
                        Toast.makeText(context, "${prep.skippedCount} photo(s) skipped$suffix", Toast.LENGTH_SHORT).show()
                    }
                    if (prep.attachments.isNotEmpty()) {
                        pendingMultiPhotos =
                            if (shouldAppend) {
                                (pendingMultiPhotos + prep.attachments).take(10)
                            } else {
                                prep.attachments
                            }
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
                        is AttachmentPrepResult.Success ->
                            pendingMultiPhotos = listOf(res.value)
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
                coroutineScope.launch {
                    when (val res = ChatAttachmentHelper.prepareVideoFromUri(context, captured.first)) {
                        is AttachmentPrepResult.Success ->
                            pendingMediaPreview = ChatMessageType.VIDEO to res.value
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
                coroutineScope.launch {
                    when (val res = ChatAttachmentHelper.prepareFileFromUri(context, uri)) {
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
        matchingIndices = computeInChatMatchingIndices(displayMessages, chatTitle, inChatSearchQuery, isSearchInChatActive)
    }
    val latestWorkflowMessage =
        remember(messages) {
            messages.lastOrNull(::isWorkflowMessage)
        }
    val resolvedPeerId =
        remember(connectedDevice, messages) {
            connectedDevice?.peer?.peerId?.ifBlank { null }
                ?: messages.lastOrNull { it.targetPeerId.isNotBlank() }?.targetPeerId.orEmpty()
        }
    val chatAliases =
        remember(chatId, chatTitle, connectedDevice, extraAliases, messages) {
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
            audioRecorder.cancel()
            voiceRecordMode = VoiceRecordUiMode.IDLE
            holdCancelFraction = 0f
            holdLockFraction = 0f
            draftPreviewAudio = null
        },
        onBack = onBack,
    )

    val peerId = connectedDevice?.peer?.peerId.orEmpty()
    LaunchedEffect(chatId, chatTitle, peerId) {
        ChatNotificationHelper.publishConversationShortcut(context, chatId, chatTitle, peerId)
    }

    LaunchedEffect(chatAliases) {
        ChatNotificationHelper.cancelChatNotifications(
            context = context,
            identifiers = chatAliases,
            preserveActiveBubbles = true,
        )
    }

    ChatNotificationSuppressorEffect(
        context = context,
        chatAliases = chatAliases,
        peerId = resolvedPeerId,
        onMarkAsRead = onMarkAsRead,
    )

    LaunchedEffect(chatId, displayMessages.size, displayMessages.lastOrNull()?.id, timelineItems.size, targetMessageId) {
        ChatNotificationHelper.cancelChatNotifications(
            context = context,
            identifiers = chatAliases,
            preserveActiveBubbles = true,
        )
        if (timelineItems.isNotEmpty()) {
            val targetIdx =
                if (!targetMessageId.isNullOrBlank() && !scrolledToTarget) {
                    timelineItems.indexOfFirst { targetMessageId in it.messageIds }
                } else {
                    -1
                }
            val currentLastMsg = displayMessages.lastOrNull()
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
                        kotlinx.coroutines.yield()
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

    LaunchedEffect(listState, messages.size, timelineItems.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisible ->
                if (timelineItems.isNotEmpty() && lastVisible >= timelineItems.lastIndex - 2 && onLoadMoreOlderMessages != null) {
                    onLoadMoreOlderMessages()
                }
            }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex <= 1
        }.collect { isNearBottom ->
            if (isNearBottom && messages.any { !it.isRead }) {
                onMarkAsRead()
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

    CompositionLocalProvider(LocalAudioPlaybackState provides audioPlaybackState) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(palette.wallpaperBg),
        ) {
            WhatsAppWallpaperPattern(dotColor = palette.wallpaperDot)

            LaunchedEffect(draftFieldValue.text) {
                onSendTypingSignal?.invoke(draftFieldValue.text.isNotEmpty())
            }

            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    ChatDetailScaffoldTopBar(
                        context = context,
                        chatTitle = chatTitle,
                        messageCount = messages.size,
                        connectedDevice = connectedDevice,
                        isPeerTyping = isPeerTyping,
                        latestWorkflowMessage = latestWorkflowMessage,
                        isRefreshingDevice = isRefreshingDevice,
                        textSelectionMessage = textSelectionMessage,
                        selectedMessages = selectedMessages,
                        isSearchInChatActive = isSearchInChatActive,
                        inChatSearchQuery = inChatSearchQuery,
                        inChatMatchCursor = inChatMatchCursor,
                        matchingCount = matchingIndices.size,
                        onRefreshDeviceStatus = onRefreshDeviceStatus,
                        onOpenDeliveryPolicy = onOpenDeliveryPolicy,
                        onStartVoiceCall = onStartVoiceCall,
                        onStartVideoCall = onStartVideoCall,
                        onOpenPeerProfile = { showPeerProfileSheet = true },
                        onOpenStarredSheet = { showStarredSheet = true },
                        onTogglePin = handleTogglePin,
                        onToggleStar = handleToggleStar,
                        onBack = onBack,
                        onDeleteChatClick = { showDeleteChatDialog = true },
                        onClearTextSelection = { textSelectionMessageId = null },
                        onClearSelectedMessages = { selectedMessageIds = emptySet() },
                        onReplyMessage =
                            if (canSendAnyMessage) {
                                { msg ->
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
                            saveAudioToDownloads(payload)
                            selectedMessageIds = emptySet()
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
                            if (onDeleteMessageForEveryone != null) {
                                pendingDeleteMessages = messages.filter { it.id in ids }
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
                        if (replyTargetMessage != null) {
                            lastReplyTarget = replyTargetMessage
                        }
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .windowInsetsPadding(
                                        WindowInsets.safeDrawing.only(
                                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                                        ),
                                    ),
                        ) {
                            AnimatedVisibility(
                                visible = replyTargetMessage != null,
                                enter =
                                    expandVertically(
                                        expandFrom = Alignment.Bottom,
                                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                                    ) + fadeIn(tween(150)),
                                exit =
                                    shrinkVertically(
                                        shrinkTowards = Alignment.Bottom,
                                        animationSpec = tween(120),
                                    ) + fadeOut(tween(100)),
                            ) {
                                lastReplyTarget?.let { replyMsg ->
                                    ChatComposerReplyBanner(
                                        replyTo = replyMsg,
                                        palette = palette,
                                        onDismiss = { replyTargetMessage = null },
                                    )
                                }
                            }
                            if (voiceRecordMode == VoiceRecordUiMode.LOCKED) {
                                ChatVoiceLockedComposerBar(
                                    snapshot = recordingSnapshot,
                                    playbackState = audioPlaybackState,
                                    hasPausedPreview = draftPreviewAudio != null,
                                    fieldBgColor = palette.composerFieldBg,
                                    accentColor = palette.accent,
                                    onAccentColor = palette.onAccent,
                                    textColor = palette.incomingText,
                                    metaColor = palette.incomingMeta,
                                    onDeleteRecording = {
                                        audioPlayerController.stop()
                                        audioRecorder.cancel()
                                        voiceRecordMode = VoiceRecordUiMode.IDLE
                                        draftPreviewAudio = null
                                    },
                                    onTogglePauseResume = {
                                        if (recordingSnapshot.isPaused) {
                                            audioPlayerController.stop()
                                            draftPreviewAudio = null
                                            audioRecorder.resume()
                                        } else {
                                            if (audioRecorder.pause()) {
                                                draftPreviewAudio = audioRecorder.readPausedPreviewBytes()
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
                                    onSendRecording = {
                                        audioPlayerController.stop()
                                        val prepared = audioRecorder.finishAndPrepare()
                                        sendPreparedVoiceAttachment(prepared)
                                    },
                                )
                            } else {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    WhatsAppReplyComposerBar(
                                        palette = palette,
                                        draftValue = draftFieldValue,
                                        onDraftValueChange = { updated ->
                                            draftFieldValue = updated
                                        },
                                        isEmojiKeyboardOpen = isEmojiKeyboardOpen,
                                        onToggleEmojiKeyboard = {
                                            if (isEmojiKeyboardOpen) {
                                                isEmojiKeyboardOpen = false
                                                composerFocusRequester.requestFocus()
                                                keyboardController?.show()
                                            } else {
                                                keyboardController?.hide()
                                                isEmojiKeyboardOpen = true
                                            }
                                        },
                                        onTextFieldTapped = {
                                            if (isEmojiKeyboardOpen) {
                                                isEmojiKeyboardOpen = false
                                                keyboardController?.show()
                                            }
                                        },
                                        focusRequester = composerFocusRequester,
                                        onAttachClick =
                                            if (onSendRichMessage != null) {
                                                {
                                                    isEmojiKeyboardOpen = false
                                                    showAttachmentPicker = true
                                                }
                                            } else {
                                                null
                                            },
                                        onCameraClick =
                                            if (onSendRichMessage != null) {
                                                {
                                                    isEmojiKeyboardOpen = false
                                                    permissionController.requestCamera()
                                                }
                                            } else {
                                                null
                                            },
                                        onSendClick = {
                                            val textToSend = draftFieldValue.text.trim()
                                            if (textToSend.isBlank()) return@WhatsAppReplyComposerBar
                                            val replyMsg = replyTargetMessage
                                            draftFieldValue = TextFieldValue("")
                                            replyTargetMessage = null

                                            val optimisticMsg = ChatMessageEntity(
                                                id = "opt_${java.util.UUID.randomUUID()}",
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
                                                replyToPreview = replyMsg?.let {
                                                    dev.zophop.data.ChatRichContentFormatter.formatReplyPreview(it)
                                                }.orEmpty()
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
                                        canRecordVoice = onSendRichMessage != null,
                                        isHoldRecording = voiceRecordMode == VoiceRecordUiMode.HOLD_RECORDING,
                                        onStartVoiceRecording = startVoiceRecording,
                                        onHoldDragProgress = { cancelFrac, lockFrac ->
                                            holdCancelFraction = cancelFrac
                                            holdLockFraction = lockFrac
                                        },
                                        onCancelVoiceRecording = {
                                            audioRecorder.cancel()
                                            voiceRecordMode = VoiceRecordUiMode.IDLE
                                            holdCancelFraction = 0f
                                            holdLockFraction = 0f
                                            draftPreviewAudio = null
                                        },
                                        onLockVoiceRecording = {
                                            voiceRecordMode = VoiceRecordUiMode.LOCKED
                                            holdCancelFraction = 0f
                                            holdLockFraction = 0f
                                        },
                                        onReleaseVoiceRecording = {
                                            if (voiceRecordMode == VoiceRecordUiMode.HOLD_RECORDING) {
                                                if (recordingSnapshot.elapsedMs < ChatAudioRecorder.MIN_VALID_RECORDING_MS) {
                                                    audioRecorder.cancel()
                                                    voiceRecordMode = VoiceRecordUiMode.IDLE
                                                    holdCancelFraction = 0f
                                                    holdLockFraction = 0f
                                                    Toast.makeText(
                                                        context,
                                                        "Hold to record, release to send",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                } else {
                                                    val prepared = audioRecorder.finishAndPrepare()
                                                    sendPreparedVoiceAttachment(prepared)
                                                }
                                            }
                                        },
                                        onClickLockVoiceRecording = {
                                            if (startVoiceRecording()) {
                                                voiceRecordMode = VoiceRecordUiMode.LOCKED
                                            }
                                        },
                                    )
                                    if (voiceRecordMode == VoiceRecordUiMode.HOLD_RECORDING) {
                                        ChatVoiceRecordingHoldBar(
                                            palette = palette,
                                            snapshot = recordingSnapshot,
                                            cancelFraction = holdCancelFraction,
                                            lockFraction = holdLockFraction,
                                            modifier = Modifier.align(Alignment.BottomCenter),
                                        )
                                    }
                                }
                            }
                            AnimatedVisibility(
                                visible = isEmojiKeyboardOpen && voiceRecordMode == VoiceRecordUiMode.IDLE,
                                enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(tween(150)),
                                exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
                            ) {
                                WhatsAppEmojiKeyboardPanel(
                                    palette = palette,
                                    isDark = isDark,
                                    canDelete = draftFieldValue.text.isNotEmpty(),
                                    onEmojiSelected = { emoji ->
                                        draftFieldValue = insertTextAtSelection(draftFieldValue, emoji)
                                    },
                                    onBackspaceClick = {
                                        draftFieldValue = deleteGraphemeBeforeSelection(draftFieldValue)
                                    },
                                    onSwitchToKeyboard = {
                                        isEmojiKeyboardOpen = false
                                        composerFocusRequester.requestFocus()
                                        keyboardController?.show()
                                    },
                                )
                            }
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
                        onOpenPhotoViewer = { msg, payload -> viewerPhotoMessage = msg to payload },
                        onOpenPdfViewer = { msg, payload ->
                            if (ChatAttachmentHelper.isPdfAttachment(payload)) {
                                viewerPdfMessage = msg to payload
                            } else {
                                viewerUnsupportedMessage = msg to payload
                            }
                        },
                        onToggleAudioPlay = { _, payload ->
                            audioPlayerController.togglePlayPause(payload.mediaId, payload.durationMs)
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
                    )

                    if (quickBarTarget != null) {
                        lastQuickBarMessage = quickBarTarget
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
                        lastQuickBarMessage?.let { singleMsg ->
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
            onDismissAttachmentPicker = { showAttachmentPicker = false },
            onSendMedia = { msgType, caption, attachment ->
                val replyMsg = replyTargetMessage
                replyTargetMessage = null
                pendingMediaPreview = null
                val optimisticMsg = ChatMessageEntity(
                    id = attachment.payload.mediaId.ifBlank { "opt_${java.util.UUID.randomUUID()}" },
                    chatId = chatId,
                    chatTitle = chatTitle,
                    sender = "You",
                    body = caption,
                    messageType = msgType,
                    payloadJson = dev.zophop.data.ChatRichContentCodec.encodePayload(attachment.payload),
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.PENDING,
                    timestamp = System.currentTimeMillis(),
                    isRead = true,
                    replyToMessageId = replyMsg?.id.orEmpty(),
                    replyToSender = replyMsg?.sender.orEmpty(),
                    replyToPreview = replyMsg?.let { dev.zophop.data.ChatRichContentFormatter.formatReplyPreview(it) }.orEmpty()
                )
                optimisticPendingMessages = optimisticPendingMessages + optimisticMsg
                coroutineScope.launch { listState.scrollToItem(0) }
                onSendRichMessage?.invoke(msgType, caption, attachment.payload, attachment.mediaBytes, replyMsg)
            },
            onDismissMediaPreview = { pendingMediaPreview = null },
            onRemoveMultiPhotoAt = { idx ->
                pendingMultiPhotos = pendingMultiPhotos.filterIndexed { i, _ -> i != idx }
            },
            onSendMultiPhotos = { caption ->
                val toSend = pendingMultiPhotos
                val replyMsg = replyTargetMessage
                pendingMultiPhotos = emptyList()
                replyTargetMessage = null
                if (toSend.isNotEmpty()) {
                    val albumId = if (toSend.size > 1) java.util.UUID.randomUUID().toString() else ""
                    val optimisticMsgs = toSend.mapIndexed { idx, item ->
                        val payloadWithAlbum = item.payload.copy(albumId = albumId, albumIndex = idx, albumTotal = toSend.size)
                        ChatMessageEntity(
                            id = payloadWithAlbum.mediaId.ifBlank { "opt_${java.util.UUID.randomUUID()}" },
                            chatId = chatId,
                            chatTitle = chatTitle,
                            sender = "You",
                            body = if (idx == 0) caption else "",
                            messageType = ChatMessageType.PHOTO,
                            payloadJson = dev.zophop.data.ChatRichContentCodec.encodePayload(payloadWithAlbum),
                            direction = ChatDirection.OUTGOING,
                            deliveryStatus = ChatDeliveryStatus.PENDING,
                            timestamp = System.currentTimeMillis() + idx,
                            isRead = true,
                            replyToMessageId = if (idx == 0) replyMsg?.id.orEmpty() else "",
                            replyToSender = if (idx == 0) replyMsg?.sender.orEmpty() else "",
                            replyToPreview = if (idx == 0 && replyMsg != null) dev.zophop.data.ChatRichContentFormatter.formatReplyPreview(replyMsg) else ""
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
            onDismissMultiPhotos = { pendingMultiPhotos = emptyList() },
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
            onDismissLocationSheet = { pendingLocationSheet = null },
        )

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
            onConfirmDeleteForMe = {
                val ids = pendingDeleteMessages.map { it.id }
                pendingDeleteMessages = emptyList()
                ids.forEach(onDeleteMessage)
                if (replyTargetMessage?.id in ids) {
                    replyTargetMessage = null
                }
                selectedMessageIds = emptySet()
            },
            onConfirmDeleteForEveryone = {
                val ids = pendingDeleteMessages.map { it.id }
                pendingDeleteMessages = emptyList()
                ids.forEach { id -> onDeleteMessageForEveryone?.invoke(id) }
                if (replyTargetMessage?.id in ids) {
                    replyTargetMessage = null
                }
                selectedMessageIds = emptySet()
            },
        )

        if (showPeerProfileSheet && connectedDevice != null && onUpdatePeerProfile != null) {
            PeerProfileSheet(
                connectedDevice = connectedDevice,
                onDismiss = { showPeerProfileSheet = false },
                onUpdatePeerProfile = { updated ->
                    onUpdatePeerProfile(updated)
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

@Suppress("LongParameterList")
@Composable
private fun ChatDetailRichOverlays(
    messages: List<ChatMessageEntity>,
    showEmojiPickerForMessage: ChatMessageEntity?,
    reactionDetailsForMessage: ChatMessageEntity?,
    reactionsByMessageId: Map<String, List<ChatReactionEntity>>,
    viewerPhotoMessage: Pair<ChatMessageEntity, ChatRichPayload>?,
    viewerPdfMessage: Pair<ChatMessageEntity, ChatRichPayload>?,
    viewerUnsupportedMessage: Pair<ChatMessageEntity, ChatRichPayload>?,
    showAttachmentPicker: Boolean,
    pendingMediaPreview: Pair<String, PreparedMediaAttachment>?,
    pendingMultiPhotos: List<PreparedMediaAttachment>,
    pendingContactSheet: ChatRichPayload?,
    pendingLocationSheet: ChatRichPayload?,
    onToggleReaction: ((ChatMessageEntity, String) -> Unit)?,
    onClearSelection: () -> Unit,
    onDismissEmojiPicker: () -> Unit,
    onDismissReactionDetails: () -> Unit,
    onDismissPhotoViewer: () -> Unit,
    onDismissPdfViewer: () -> Unit,
    onDismissUnsupportedViewer: () -> Unit,
    onPickPhoto: (append: Boolean) -> Unit,
    onTakePhoto: () -> Unit,
    onRecordVideo: () -> Unit = {},
    onPickFile: () -> Unit,
    onPickContact: () -> Unit,
    onShareLocation: () -> Unit,
    onDismissAttachmentPicker: () -> Unit,
    onSendMedia: (String, String, PreparedMediaAttachment) -> Unit,
    onDismissMediaPreview: () -> Unit,
    onRemoveMultiPhotoAt: (Int) -> Unit,
    onSendMultiPhotos: (String) -> Unit,
    onDismissMultiPhotos: () -> Unit,
    onSendContact: (ChatRichPayload) -> Unit,
    onDismissContactSheet: () -> Unit,
    onRefreshLocation: () -> Unit,
    onSendLocation: (ChatRichPayload, String) -> Unit,
    onDismissLocationSheet: () -> Unit,
) {
    showEmojiPickerForMessage?.let { targetMsg ->
        ChatFullEmojiPickerSheet(
            onPickEmoji = { emoji ->
                onToggleReaction?.invoke(targetMsg, emoji)
                onClearSelection()
            },
            onDismiss = onDismissEmojiPicker,
        )
    }

    reactionDetailsForMessage?.let { targetMsg ->
        ChatReactionDetailsSheet(
            reactions = reactionsByMessageId[targetMsg.id].orEmpty(),
            onToggleSelfEmoji = { emoji -> onToggleReaction?.invoke(targetMsg, emoji) },
            onDismiss = onDismissReactionDetails,
        )
    }

    viewerPhotoMessage?.let { (msg, payload) ->
        val galleryPhotos =
            remember(messages) {
                messages.mapNotNull { candidate ->
                    if (!candidate.isDeleted &&
                        (candidate.messageType.equals(ChatMessageType.PHOTO, ignoreCase = true) ||
                            candidate.messageType.equals(ChatMessageType.VIDEO, ignoreCase = true))
                    ) {
                        ChatRichContentCodec.parsePayload(candidate.payloadJson)?.let { parsed ->
                            candidate to parsed
                        }
                    } else {
                        null
                    }
                }
            }
        val viewerList =
            if (galleryPhotos.isNotEmpty()) {
                galleryPhotos.map { (m, p) -> p to m.body }
            } else {
                listOf(payload to msg.body)
            }
        val initialIdx = galleryPhotos.indexOfFirst { it.first.id == msg.id }.coerceAtLeast(0)
        ChatPhotoViewerDialog(
            photos = viewerList,
            initialIndex = initialIdx,
            onDismiss = onDismissPhotoViewer,
        )
    }

    viewerPdfMessage?.let { (msg, payload) ->
        ChatPdfViewerDialog(
            payload = payload,
            caption = msg.body,
            onDismiss = onDismissPdfViewer,
        )
    }

    viewerUnsupportedMessage?.let { (msg, payload) ->
        ChatUnsupportedFileViewerDialog(
            payload = payload,
            caption = msg.body,
            onDismiss = onDismissUnsupportedViewer,
        )
    }

    if (showAttachmentPicker) {
        ChatAttachmentPickerSheet(
            onPickPhoto = { onPickPhoto(false) },
            onTakePhoto = onTakePhoto,
            onRecordVideo = onRecordVideo,
            onPickFile = onPickFile,
            onPickContact = onPickContact,
            onShareLocation = onShareLocation,
            onDismiss = onDismissAttachmentPicker,
        )
    }

    pendingMediaPreview?.let { (msgType, attachment) ->
        ChatMediaPreviewSendSheet(
            messageType = msgType,
            attachment = attachment,
            onSend = { caption -> onSendMedia(msgType, caption, attachment) },
            onDismiss = onDismissMediaPreview,
        )
    }

    if (pendingMultiPhotos.isNotEmpty()) {
        ChatMultiPhotoSendSheet(
            attachments = pendingMultiPhotos,
            onAddMore = { onPickPhoto(true) },
            onRemoveAt = onRemoveMultiPhotoAt,
            onSend = onSendMultiPhotos,
            onDismiss = onDismissMultiPhotos,
        )
    }

    pendingContactSheet?.let { initialContact ->
        ChatContactSendSheet(
            initialPayload = initialContact,
            onPickFromPhone = onPickContact,
            onSend = onSendContact,
            onDismiss = onDismissContactSheet,
        )
    }

    pendingLocationSheet?.let { initialLocation ->
        ChatLocationSendSheet(
            initialPayload = initialLocation,
            onRefreshCurrentLocation = onRefreshLocation,
            onSend = onSendLocation,
            onDismiss = onDismissLocationSheet,
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChatDetailBackHandler(
    isBubbleMode: Boolean,
    hasActiveEntity: Boolean,
    hasInfoMessage: Boolean,
    hasTextSelection: Boolean,
    hasSelectedMessages: Boolean,
    isSearchActive: Boolean,
    isEmojiKeyboardOpen: Boolean,
    isVoiceRecording: Boolean,
    onClearActiveEntity: () -> Unit,
    onClearInfoMessage: () -> Unit,
    onClearTextSelection: () -> Unit,
    onClearSelectedMessages: () -> Unit,
    onCloseSearch: () -> Unit,
    onCloseEmojiKeyboard: () -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onBack: () -> Unit,
) {
    val hasUiBackState =
        hasActiveEntity ||
            hasInfoMessage ||
            hasTextSelection ||
            hasSelectedMessages ||
            isSearchActive ||
            isEmojiKeyboardOpen ||
            isVoiceRecording
    BackHandler(enabled = !isBubbleMode || hasUiBackState) {
        when {
            isVoiceRecording -> onCancelVoiceRecording()
            hasActiveEntity -> onClearActiveEntity()
            hasInfoMessage -> onClearInfoMessage()
            hasTextSelection -> onClearTextSelection()
            hasSelectedMessages -> onClearSelectedMessages()
            isSearchActive -> onCloseSearch()
            isEmojiKeyboardOpen -> onCloseEmojiKeyboard()
            else -> onBack()
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChatDetailDialogs(
    context: Context,
    chatTitle: String,
    activeEntityForAction: ChatDetectedEntity?,
    infoMessage: ChatMessageEntity?,
    showDeleteChatDialog: Boolean,
    pendingDeleteMessages: List<ChatMessageEntity> = emptyList(),
    canDeleteForEveryone: Boolean = false,
    onDismissEntityDialog: () -> Unit,
    onDismissInfoDialog: () -> Unit,
    onSelectTextFromInfo: (String) -> Unit,
    onDismissDeleteDialog: () -> Unit,
    onConfirmDeleteChat: () -> Unit,
    onDismissDeleteMessagesDialog: () -> Unit = {},
    onConfirmDeleteForMe: () -> Unit = {},
    onConfirmDeleteForEveryone: () -> Unit = {},
) {
    activeEntityForAction?.let { entity ->
        ChatEntityActionDialog(
            entity = entity,
            context = context,
            onDismiss = onDismissEntityDialog,
        )
    }

    infoMessage?.let { msg ->
        val fallbackBody = formatMessageCopyOrShareText(msg)
        ChatMessageInfoDialog(
            message = msg,
            context = context,
            onSelectText = { onSelectTextFromInfo(msg.id) },
            onCopy = { copyMessagesToClipboard(context, listOf(fallbackBody)) },
            onShare = { shareChatText(context, fallbackBody) },
            onDismiss = onDismissInfoDialog,
        )
    }

    if (showDeleteChatDialog) {
        AlertDialog(
            onDismissRequest = onDismissDeleteDialog,
            title = { Text("Delete Conversation?") },
            text = { Text("Delete '$chatTitle' and all stored messages in this thread?") },
            confirmButton = {
                TextButton(
                    onClick = onConfirmDeleteChat,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteDialog) {
                    Text("Cancel")
                }
            },
        )
    }

    if (pendingDeleteMessages.isNotEmpty()) {
        ChatDeleteMessagesDialog(
            count = pendingDeleteMessages.size,
            canDeleteForEveryone = canDeleteForEveryone,
            onDeleteForEveryone = onConfirmDeleteForEveryone,
            onDeleteForMe = onConfirmDeleteForMe,
            onDismiss = onDismissDeleteMessagesDialog,
        )
    }
}

@Composable
private fun ChatDeleteMessagesDialog(
    count: Int,
    canDeleteForEveryone: Boolean,
    onDeleteForEveryone: () -> Unit,
    onDeleteForMe: () -> Unit,
    onDismiss: () -> Unit,
) {
    val titleText = if (count == 1) "Delete message?" else "Delete $count messages?"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titleText) },
        text = {
            Text(
                text =
                    if (canDeleteForEveryone) {
                        "Delete for everyone removes the message for both devices, or delete only from this device."
                    } else {
                        "Remove the selected message${if (count == 1) "" else "s"} from this device?"
                    },
            )
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
            ) {
                if (canDeleteForEveryone) {
                    TextButton(
                        onClick = onDeleteForEveryone,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("Delete for everyone")
                    }
                }
                TextButton(
                    onClick = onDeleteForMe,
                    colors =
                        if (canDeleteForEveryone) {
                            ButtonDefaults.textButtonColors()
                        } else {
                            ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        },
                ) {
                    Text("Delete for me")
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
    )
}

private fun formatMessageCopyOrShareText(message: ChatMessageEntity): String =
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

private fun computeInChatMatchingIndices(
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

@Suppress("LongParameterList")
@Composable
private fun ChatDetailScaffoldTopBar(
    context: Context,
    chatTitle: String,
    messageCount: Int,
    connectedDevice: ConnectedChatDevice?,
    isPeerTyping: Boolean = false,
    latestWorkflowMessage: ChatMessageEntity?,
    isRefreshingDevice: Boolean,
    textSelectionMessage: ChatMessageEntity?,
    selectedMessages: List<ChatMessageEntity>,
    isSearchInChatActive: Boolean,
    inChatSearchQuery: String,
    inChatMatchCursor: Int,
    matchingCount: Int,
    onRefreshDeviceStatus: (() -> Unit)?,
    onOpenDeliveryPolicy: (() -> Unit)?,
    onStartVoiceCall: (() -> Unit)? = null,
    onStartVideoCall: (() -> Unit)? = null,
    onOpenPeerProfile: () -> Unit = {},
    onOpenStarredSheet: () -> Unit = {},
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
                    isPeerTyping = isPeerTyping,
                    latestWorkflowMessage = latestWorkflowMessage,
                    isRefreshingDevice = isRefreshingDevice,
                    onRefreshDeviceStatus = onRefreshDeviceStatus,
                    onOpenDeliveryPolicy = onOpenDeliveryPolicy,
                    onStartVoiceCall = onStartVoiceCall,
                    onStartVideoCall = onStartVideoCall,
                    onOpenPeerProfile = onOpenPeerProfile,
                    onOpenStarredSheet = onOpenStarredSheet,
                    onOpenSearch = onOpenSearch,
                    onBack = onBack,
                    onDeleteClick = onDeleteChatClick,
                )
        }
    }
}

@Composable
private fun ChatNotificationSuppressorEffect(
    context: Context,
    chatAliases: Set<String>,
    peerId: String,
    onMarkAsRead: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentAliases by rememberUpdatedState(chatAliases)
    val currentPeerId by rememberUpdatedState(peerId)
    val currentOnMarkAsRead by rememberUpdatedState(onMarkAsRead)

    LaunchedEffect(lifecycleOwner, chatAliases, peerId) {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            ChatNotificationHelper.setActiveOpenChat(chatAliases, peerId)
            ChatNotificationHelper.cancelChatNotifications(
                context = context,
                identifiers = chatAliases,
                preserveActiveBubbles = true,
            )
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    ctx: Context?,
                    intent: Intent?,
                ) {
                    if (intent?.action != ChatNotificationHelper.ACTION_SHOW_CHAT_NOTIFICATION) return
                    val incomingChatId = intent.getStringExtra(ChatNotificationHelper.EXTRA_CHAT_ID).orEmpty()
                    val incomingPeerId = intent.getStringExtra(ChatNotificationHelper.EXTRA_PEER_ID).orEmpty()
                    val normalizedAliases =
                        currentAliases.map(ChatNotificationHelper::normalizeChatKey).toSet()
                    val matchesChat =
                        incomingChatId.isNotBlank() &&
                            normalizedAliases.contains(ChatNotificationHelper.normalizeChatKey(incomingChatId))
                    val matchesPeer =
                        incomingPeerId.isNotBlank() &&
                            currentPeerId.isNotBlank() &&
                            incomingPeerId.equals(currentPeerId, ignoreCase = true)
                    if (matchesChat || matchesPeer) {
                        resultCode = Activity.RESULT_CANCELED
                        abortBroadcast()
                        ChatNotificationHelper.cancelChatNotifications(
                            context = ctx ?: context,
                            identifiers = currentAliases + incomingChatId,
                            preserveActiveBubbles = true,
                        )
                        currentOnMarkAsRead()
                    }
                }
            }

        var isRegistered = false
        val registerSuppressor = {
            if (!isRegistered) {
                val filter =
                    IntentFilter(ChatNotificationHelper.ACTION_SHOW_CHAT_NOTIFICATION).apply {
                        priority = ChatNotificationHelper.FOREGROUND_RECEIVER_PRIORITY
                    }
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                isRegistered = true
            }
            ChatNotificationHelper.setActiveOpenChat(currentAliases, currentPeerId)
            ChatNotificationHelper.cancelChatNotifications(
                context = context,
                identifiers = currentAliases,
                preserveActiveBubbles = true,
            )
        }
        val unregisterSuppressor = {
            ChatNotificationHelper.clearActiveOpenChat()
            if (isRegistered) {
                runCatching { context.unregisterReceiver(receiver) }
                isRegistered = false
            }
        }

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            registerSuppressor()
        } else if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            ChatNotificationHelper.setActiveOpenChat(currentAliases, currentPeerId)
            ChatNotificationHelper.cancelChatNotifications(
                context = context,
                identifiers = currentAliases,
                preserveActiveBubbles = true,
            )
        }

        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        ChatNotificationHelper.setActiveOpenChat(currentAliases, currentPeerId)
                        ChatNotificationHelper.cancelChatNotifications(
                            context = context,
                            identifiers = currentAliases,
                            preserveActiveBubbles = true,
                        )
                    }
                    Lifecycle.Event.ON_RESUME -> registerSuppressor()
                    Lifecycle.Event.ON_PAUSE -> unregisterSuppressor()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregisterSuppressor()
        }
    }
}

private const val PHOTO_CLUB_WINDOW_MS = 120_000L

private sealed interface ChatTimelineItem {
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
        isSameCalendarDay(prevMsg.timestamp, currMsg.timestamp) &&
            !isWorkflowMessage(prevMsg) &&
            !isWorkflowMessage(currMsg)
    val prevAlbumId = prevPayload.albumId.trim()
    val currAlbumId = currPayload.albumId.trim()
    val sameExplicitAlbum = prevAlbumId.isNotBlank() && prevAlbumId == currAlbumId
    val withinAutoWindow =
        prevAlbumId.isBlank() &&
            currAlbumId.isBlank() &&
            kotlin.math.abs(currMsg.timestamp - prevMsg.timestamp) <= PHOTO_CLUB_WINDOW_MS
    val replyCompatible = currMsg.replyToMessageId.isBlank() || sameExplicitAlbum
    return sameSenderAndDir && sameDayAndNotWorkflow && replyCompatible && (sameExplicitAlbum || withinAutoWindow)
}

private fun buildChatTimelineItems(messages: List<ChatMessageEntity>): List<ChatTimelineItem> {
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
                ChatRichContentCodec.parsePayload(msg.payloadJson)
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

private const val STICKY_DATE_AUTO_DISMISS_MS = 1400L
private const val STICKY_DATE_ARM_DELAY_MS = 120L

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
private fun ChatDetailBody(
    chatId: String,
    innerPadding: PaddingValues,
    listState: LazyListState,
    chatTitle: String,
    messages: List<ChatMessageEntity>,
    hasMoreHistory: Boolean,
    timelineItems: List<ChatTimelineItem>,
    reactionsByMessageId: Map<String, List<ChatReactionEntity>> = emptyMap(),
    connectedDevice: ConnectedChatDevice?,
    isDark: Boolean,
    palette: ChatWindowPalette,
    selectedMessageIds: Set<String>,
    textSelectionMessageId: String?,
    highlightedMessageId: String?,
    onHighlightMessage: (String) -> Unit = {},
    searchHighlightQuery: String,
    highlightAllMatches: Boolean = false,
    targetMessageId: String?,
    hasQuickReactionBar: Boolean = false,
    onToggleSelectMessage: (String) -> Unit,
    onClearTextSelection: () -> Unit,
    onSwipeReply: ((ChatMessageEntity) -> Unit)? = null,
    onScrollToQuotedMessage: (String) -> Unit = {},
    onToggleReaction: ((ChatMessageEntity, String) -> Unit)? = null,
    onShowReactionDetails: (ChatMessageEntity) -> Unit = {},
    onOpenPhotoViewer: (ChatMessageEntity, ChatRichPayload) -> Unit = { _, _ -> },
    onOpenPdfViewer: (ChatMessageEntity, ChatRichPayload) -> Unit = { _, _ -> },
    onToggleAudioPlay: (ChatMessageEntity, ChatRichPayload) -> Unit = { _, _ -> },
    onSeekAudio: (String, Float) -> Unit = { _, _ -> },
    onCycleAudioSpeed: () -> Unit = {},
    enableContextualActions: Boolean,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)?,
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onOpenPreviewUrl: (String) -> Unit,
    onRetryMessage: (String) -> Unit,
    onRetryAllQueued: (() -> Unit)? = null,
    unreadCountBelow: Int = 0,
    isLoadingInitialMessages: Boolean = false,
    pinnedMessage: ChatMessageEntity? = null,
    onTogglePin: (String) -> Unit = {},
    onLoadMoreOlderMessages: (() -> Unit)? = null,
    onScrollToBottom: () -> Unit = {},
    onClearNewMessagesBelow: () -> Unit = {},
) {
    if (isLoadingInitialMessages) {
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                color = palette.accent,
                modifier = Modifier.size(36.dp),
            )
        }
        return
    }

    if (messages.isEmpty()) {
        ChatEmptyStateCard(
            innerPadding = innerPadding,
            connectedDevice = connectedDevice,
            palette = palette,
        )
        return
    }

    val messagesById =
        remember(messages) {
            messages.associateBy { it.id }
        }
    val queuedMessages =
        remember(messages) {
            messages.filter {
                !it.isDeleted && it.direction == ChatDirection.OUTGOING && it.deliveryStatus == ChatDeliveryStatus.QUEUED
            }
        }

    val showScrollToBottom by remember(timelineItems.size) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 1
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.canScrollForward) {
            onClearNewMessagesBelow()
        }
    }

    var isFetchingOlder by remember(chatId) { mutableStateOf(false) }
    LaunchedEffect(messages) {
        isFetchingOlder = false
    }

    LaunchedEffect(listState, timelineItems.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisible ->
                val canLoadMoreOlder =
                    hasMoreHistory &&
                        timelineItems.isNotEmpty() &&
                        lastVisible >= timelineItems.lastIndex - 2 &&
                        onLoadMoreOlderMessages != null &&
                        !isFetchingOlder
                if (canLoadMoreOlder) {
                    isFetchingOlder = true
                    onLoadMoreOlderMessages()
                }
            }
    }

    val coroutineScope = rememberCoroutineScope()

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
    ) {
        AnimatedVisibility(
            visible = queuedMessages.isNotEmpty(),
            enter = expandVertically() + fadeIn(tween(180)),
            exit = shrinkVertically() + fadeOut(tween(150)),
        ) {
            ChatQueueStatusBanner(
                queuedMessages = queuedMessages,
                isDark = isDark,
                onRetryAll = onRetryAllQueued ?: { queuedMessages.forEach { onRetryMessage(it.id) } },
            )
        }

        if (pinnedMessage != null && !pinnedMessage.isDeleted) {
            PinnedMessageBanner(
                pinnedMessage = pinnedMessage,
                palette = palette,
                onClick = {
                    val targetIdx = timelineItems.indexOfFirst { pinnedMessage.id in it.messageIds }
                    if (targetIdx >= 0) {
                        coroutineScope.launch {
                            listState.animateScrollToItem(targetIdx, scrollOffset = -400)
                            onHighlightMessage(pinnedMessage.id)
                        }
                    }
                },
                onUnpin = { onTogglePin(pinnedMessage.id) },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
        ) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            ) {
                itemsIndexed(
                    items = timelineItems,
                    key = { _, item -> item.stableKey },
                    contentType = { _, item -> item::class.java.name },
                ) { index, item ->
                    val nextLead = timelineItems.getOrNull(index + 1)?.anchorMessage
                    val leadMessage = item.leadMessage
                    val showDateHeader =
                        nextLead == null || !isSameCalendarDay(nextLead.timestamp, leadMessage.timestamp)
                    val isFirstInGroup =
                        showDateHeader ||
                            nextLead.direction != leadMessage.direction ||
                            !nextLead.sender.equals(leadMessage.sender, ignoreCase = true)

                    Column {
                        if (showDateHeader) {
                            ChatDateSeparator(timestamp = leadMessage.timestamp, palette = palette)
                        } else {
                            Spacer(modifier = Modifier.size(if (isFirstInGroup) 8.dp else 2.dp))
                        }

                        ChatTimelineItemRow(
                            item = item,
                            isFirstInGroup = isFirstInGroup,
                            chatTitle = chatTitle,
                            isDark = isDark,
                            palette = palette,
                            messagesById = messagesById,
                            reactionsByMessageId = reactionsByMessageId,
                            selectedMessageIds = selectedMessageIds,
                            textSelectionMessageId = textSelectionMessageId,
                            highlightedMessageId = highlightedMessageId,
                            searchHighlightQuery = searchHighlightQuery,
                            highlightAllMatches = highlightAllMatches,
                            targetMessageId = targetMessageId,
                            enableContextualActions = enableContextualActions,
                            linkPreviewFetcher = linkPreviewFetcher,
                            onToggleSelectMessage = onToggleSelectMessage,
                            onClearTextSelection = onClearTextSelection,
                            onSwipeReply = onSwipeReply,
                            onScrollToQuotedMessage = onScrollToQuotedMessage,
                            onToggleReaction = onToggleReaction,
                            onShowReactionDetails = onShowReactionDetails,
                            onOpenPhotoViewer = onOpenPhotoViewer,
                            onOpenPdfViewer = onOpenPdfViewer,
                            onToggleAudioPlay = onToggleAudioPlay,
                            onSeekAudio = onSeekAudio,
                            onCycleAudioSpeed = onCycleAudioSpeed,
                            onEntityClick = onEntityClick,
                            onOpenPreviewUrl = onOpenPreviewUrl,
                            onRetryMessage = onRetryMessage,
                        )
                    }
                }
                if (isFetchingOlder && hasMoreHistory) {
                    item(key = "older_messages_loader") {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = palette.accent,
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                    }
                }
            }

            ChatScrollStickyDateOverlay(
                chatId = chatId,
                listState = listState,
                timelineItems = timelineItems,
                hasQuickReactionBar = hasQuickReactionBar,
                palette = palette,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp),
            )

            ChatScrollToBottomButton(
                visible = showScrollToBottom,
                unreadCount = unreadCountBelow,
                palette = palette,
                onClick = onScrollToBottom,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun ChatScrollStickyDateOverlay(
    chatId: String,
    listState: LazyListState,
    timelineItems: List<ChatTimelineItem>,
    hasQuickReactionBar: Boolean,
    palette: ChatWindowPalette,
    modifier: Modifier = Modifier,
) {
    var stickyDateVisible by remember(chatId) { mutableStateOf(false) }
    val stickyDateTimestamp by remember(timelineItems) {
        derivedStateOf {
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            val topIdx = visibleItems.lastOrNull()?.index ?: listState.firstVisibleItemIndex
            timelineItems.getOrNull(topIdx)?.leadMessage?.timestamp
        }
    }

    LaunchedEffect(listState, chatId) {
        var armed = false
        var lastIdx = listState.firstVisibleItemIndex
        var lastOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow {
            Triple(
                listState.isScrollInProgress,
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
            )
        }.collectLatest { (scrolling, idx, offset) ->
            if (!armed) {
                delay(STICKY_DATE_ARM_DELAY_MS.milliseconds)
                lastIdx = listState.firstVisibleItemIndex
                lastOffset = listState.firstVisibleItemScrollOffset
                armed = true
                return@collectLatest
            }
            val positionChanged = idx != lastIdx || offset != lastOffset
            lastIdx = idx
            lastOffset = offset
            if (scrolling || positionChanged) {
                stickyDateVisible = true
                if (!scrolling) {
                    delay(STICKY_DATE_AUTO_DISMISS_MS.milliseconds)
                    stickyDateVisible = false
                }
            } else if (stickyDateVisible) {
                delay(STICKY_DATE_AUTO_DISMISS_MS.milliseconds)
                stickyDateVisible = false
            }
        }
    }

    val isToday =
        stickyDateTimestamp?.let { isSameCalendarDay(it, System.currentTimeMillis()) } == true

    ChatStickyDateHeader(
        visible = stickyDateVisible && !hasQuickReactionBar && stickyDateTimestamp != null && !isToday,
        timestamp = stickyDateTimestamp ?: 0L,
        palette = palette,
        modifier = modifier,
    )
}

@Composable
private fun PinnedMessageBanner(
    pinnedMessage: ChatMessageEntity,
    palette: ChatWindowPalette,
    onClick: () -> Unit,
    onUnpin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        color = palette.composerFieldBg.copy(alpha = 0.96f),
        border = BorderStroke(0.5.dp, palette.incomingBorder.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.PushPin,
                contentDescription = "Pinned message",
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Pinned Message • ${pinnedMessage.sender}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pinnedMessage.body.ifBlank { "Media attachment" },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.incomingMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onUnpin,
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Unpin message",
                    tint = palette.incomingMeta,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StarredMessagesSheet(
    starredMessages: List<ChatMessageEntity>,
    palette: ChatWindowPalette,
    onOpenMessage: (ChatMessageEntity) -> Unit,
    onUnstar: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        tint = Color(0xFFEAB308),
                    )
                    Text(
                        text = "Starred Messages (${starredMessages.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
                }
            }

            if (starredMessages.isEmpty()) {
                Text(
                    text = "No starred messages in this chat yet. Long-press a message and tap the star ⭐ icon to bookmark it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                ) {
                    items(starredMessages, key = { it.id }) { msg ->
                        Surface(
                            onClick = {
                                onDismiss()
                                onOpenMessage(msg)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = msg.sender,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.accent,
                                    )
                                    Text(
                                        text = msg.body.ifBlank { "Media attachment" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { onUnstar(msg.id) }) {
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = "Unstar",
                                        tint = Color(0xFFEAB308),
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
private fun ChatScrollToBottomButton(
    visible: Boolean,
    unreadCount: Int,
    palette: ChatWindowPalette,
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
                modifier = Modifier.size(42.dp).semantics {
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
                            color = Color.White,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChatTimelineItemRow(
    item: ChatTimelineItem,
    isFirstInGroup: Boolean,
    chatTitle: String,
    isDark: Boolean,
    palette: ChatWindowPalette,
    messagesById: Map<String, ChatMessageEntity>,
    reactionsByMessageId: Map<String, List<ChatReactionEntity>>,
    selectedMessageIds: Set<String>,
    textSelectionMessageId: String?,
    highlightedMessageId: String?,
    searchHighlightQuery: String,
    highlightAllMatches: Boolean,
    targetMessageId: String?,
    enableContextualActions: Boolean,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)?,
    onToggleSelectMessage: (String) -> Unit,
    onClearTextSelection: () -> Unit,
    onSwipeReply: ((ChatMessageEntity) -> Unit)?,
    onScrollToQuotedMessage: (String) -> Unit,
    onToggleReaction: ((ChatMessageEntity, String) -> Unit)?,
    onShowReactionDetails: (ChatMessageEntity) -> Unit,
    onOpenPhotoViewer: (ChatMessageEntity, ChatRichPayload) -> Unit,
    onOpenPdfViewer: (ChatMessageEntity, ChatRichPayload) -> Unit,
    onToggleAudioPlay: (ChatMessageEntity, ChatRichPayload) -> Unit = { _, _ -> },
    onSeekAudio: (String, Float) -> Unit = { _, _ -> },
    onCycleAudioSpeed: () -> Unit = {},
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onOpenPreviewUrl: (String) -> Unit,
    onRetryMessage: (String) -> Unit,
) {
    when (item) {
        is ChatTimelineItem.UnreadDivider -> {
            UnreadMessagesDividerBanner(palette = palette)
        }
        is ChatTimelineItem.Single -> {
            val message = item.message
            val bubbleHighlightQuery =
                if (highlightAllMatches || targetMessageId == message.id) {
                    searchHighlightQuery
                } else {
                    ""
                }
            WhatsAppMessageBubble(
                message = message,
                chatTitle = chatTitle,
                isDark = isDark,
                palette = palette,
                messagesById = messagesById,
                isFirstInGroup = isFirstInGroup,
                isSelected = message.id in selectedMessageIds,
                hasActiveSelection = selectedMessageIds.isNotEmpty(),
                isTextSelectionActive = textSelectionMessageId == message.id,
                isSearchHighlighted = highlightedMessageId == message.id,
                highlightQuery = bubbleHighlightQuery,
                reactionsForMessage = reactionsByMessageId[message.id].orEmpty(),
                enableContextualActions = enableContextualActions,
                linkPreviewFetcher = linkPreviewFetcher,
                onClick = {
                    when {
                        textSelectionMessageId != null -> onClearTextSelection()
                        selectedMessageIds.isNotEmpty() -> onToggleSelectMessage(message.id)
                        message.isRetryableOutgoing() -> onRetryMessage(message.id)
                    }
                },
                onLongClick = { onToggleSelectMessage(message.id) },
                onSwipeReply =
                    if (!message.isDeleted && onSwipeReply != null) {
                        { onSwipeReply(message) }
                    } else {
                        null
                    },
                onScrollToQuotedMessage = onScrollToQuotedMessage,
                onToggleReaction =
                    onToggleReaction?.let { toggleFn ->
                        { emoji -> toggleFn(message, emoji) }
                    },
                onShowReactionDetails = { onShowReactionDetails(message) },
                onOpenPhotoViewer = { payload -> onOpenPhotoViewer(message, payload) },
                onOpenPdfViewer = { payload -> onOpenPdfViewer(message, payload) },
                onToggleAudioPlay = { payload -> onToggleAudioPlay(message, payload) },
                onSeekAudio = { fraction ->
                    val mediaId = ChatRichContentCodec.parsePayload(message.payloadJson)?.mediaId.orEmpty()
                    if (mediaId.isNotBlank()) {
                        onSeekAudio(mediaId, fraction)
                    }
                },
                onCycleAudioSpeed = onCycleAudioSpeed,
                onEntityClick = { entity ->
                    if (selectedMessageIds.isNotEmpty()) {
                        onToggleSelectMessage(message.id)
                    } else {
                        onEntityClick(entity)
                    }
                },
                onOpenPreviewUrl = onOpenPreviewUrl,
                onRetry = { onRetryMessage(message.id) },
            )
        }
        is ChatTimelineItem.PhotoAlbum -> {
            val anchor = item.anchorMessage
            val albumReactions =
                item.items.flatMap { (m, _) -> reactionsByMessageId[m.id].orEmpty() }
            val anySelected = item.messageIds.any { it in selectedMessageIds }
            val isHighlighted = highlightedMessageId in item.messageIds
            WhatsAppPhotoAlbumBubble(
                album = item,
                chatTitle = chatTitle,
                isDark = isDark,
                palette = palette,
                messagesById = messagesById,
                isFirstInGroup = isFirstInGroup,
                isSelected = anySelected,
                hasActiveSelection = selectedMessageIds.isNotEmpty(),
                isSearchHighlighted = isHighlighted,
                reactionsForAlbum = albumReactions,
                onTileClick = { tileIdx ->
                    val (tileMsg, tilePayload) = item.items[tileIdx]
                    when {
                        textSelectionMessageId != null -> onClearTextSelection()
                        selectedMessageIds.isNotEmpty() -> onToggleSelectMessage(tileMsg.id)
                        else -> onOpenPhotoViewer(tileMsg, tilePayload)
                    }
                },
                onTileLongClick = { tileIdx ->
                    onToggleSelectMessage(item.items[tileIdx].first.id)
                },
                onSwipeReply = onSwipeReply?.let { replyFn -> { replyFn(anchor) } },
                onScrollToQuotedMessage = onScrollToQuotedMessage,
                onToggleReaction =
                    onToggleReaction?.let { toggleFn ->
                        { emoji -> toggleFn(anchor, emoji) }
                    },
                onShowReactionDetails = { onShowReactionDetails(anchor) },
                onRetryMessage = onRetryMessage,
            )
        }
    }
}

private fun ChatMessageEntity.isRetryableOutgoing(): Boolean =
    !isDeleted &&
        direction == ChatDirection.OUTGOING &&
        (deliveryStatus == ChatDeliveryStatus.FAILED || deliveryStatus == ChatDeliveryStatus.QUEUED)

@Composable
private fun ChatEmptyStateCard(
    innerPadding: PaddingValues,
    connectedDevice: ConnectedChatDevice?,
    palette: ChatWindowPalette,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.incomingBubbleBg,
            border = BorderStroke(0.5.dp, palette.incomingBorder),
            shadowElevation = 1.dp,
        ) {
            Text(
                text =
                    if (connectedDevice != null) {
                        "Messages are end-to-end encrypted over P2P TLS. Send a message to ${connectedDevice.displayName}."
                    } else {
                        "No messages in this conversation."
                    },
                style = MaterialTheme.typography.bodySmall,
                color = palette.incomingMeta,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun WhatsAppWallpaperPattern(dotColor: Color) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val spacing = 32.dp.toPx()
        val radius = 1.4.dp.toPx()
        var y = spacing / 2f
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) spacing / 2f else spacing
            while (x < size.width) {
                drawCircle(color = dotColor, radius = radius, center = Offset(x, y))
                x += spacing
            }
            y += spacing
            row++
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatTextSelectionTopBar(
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatSelectionTopBar(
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
                if (singleMessage?.isRetryableOutgoing() == true) {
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
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Forward message",
                            modifier = compactIconModifier,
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
                        tint = if (singleMessage.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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
            if (singleMessage.direction == ChatDirection.OUTGOING &&
                singleMessage.deliveryStatus == ChatDeliveryStatus.QUEUED &&
                onCancelQueued != null
            ) {
                DropdownMenuItem(
                    text = { Text("Stop auto-retry") },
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
private fun ChatDetailTopBar(
    chatTitle: String,
    messageCount: Int,
    connectedDevice: ConnectedChatDevice?,
    isPeerTyping: Boolean = false,
    latestWorkflowMessage: ChatMessageEntity?,
    isRefreshingDevice: Boolean,
    onRefreshDeviceStatus: (() -> Unit)?,
    onOpenDeliveryPolicy: (() -> Unit)?,
    onStartVoiceCall: (() -> Unit)? = null,
    onStartVideoCall: (() -> Unit)? = null,
    onOpenPeerProfile: () -> Unit = {},
    onOpenStarredSheet: () -> Unit = {},
    onOpenSearch: () -> Unit,
    onBack: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val context = LocalContext.current
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val initials = remember(chatTitle) { computeDetailInitials(chatTitle) }
    val avatarPath = remember(connectedDevice, chatTitle) {
        PeerProfileImageStore.resolvePeerImagePath(
            context = context,
            pathOrUri = connectedDevice?.peer?.avatarUri.orEmpty(),
            peerId = connectedDevice?.peer?.peerId.orEmpty(),
            name = chatTitle,
        )
    }
    val avatarBitmap by produceState<ImageBitmap?>(initialValue = null, avatarPath) {
        value =
            if (avatarPath.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    PeerProfileImageStore.loadBitmap(context, avatarPath, maxDimPx = 128)?.asImageBitmap()
                }
            } else {
                null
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

    TopAppBar(
        title = {
            Row(
                modifier = Modifier.clickable { onOpenPeerProfile() },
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
                }
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = chatTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isPeerTyping) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "typing",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isDark) Color(0xFF4ADE80) else Color(0xFF25D366),
                            )
                            TypingDotsIndicator(
                                dotColor = if (isDark) Color(0xFF4ADE80) else Color(0xFF25D366),
                            )
                        }
                    } else {
                        val subtitle =
                            when {
                                connectedDevice != null ->
                                    buildString {
                                        append(if (connectedDevice.isOnline) "online" else "paired")
                                        if (connectedDevice.endpointLabel.isNotBlank()) {
                                            append(" • ")
                                            append(connectedDevice.endpointLabel)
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
                                        connectedDevice?.isOnline == true -> MaterialTheme.colorScheme.primary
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
            if (connectedDevice != null && onRefreshDeviceStatus != null) {
                IconButton(
                    onClick = onRefreshDeviceStatus,
                    enabled = !isRefreshingDevice,
                ) {
                    if (isRefreshingDevice) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Check device connection",
                        )
                    }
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
}

@Suppress("LongParameterList")
@Composable
private fun WhatsAppReplyComposerBar(
    palette: ChatWindowPalette,
    draftValue: TextFieldValue,
    onDraftValueChange: (TextFieldValue) -> Unit,
    isEmojiKeyboardOpen: Boolean,
    onToggleEmojiKeyboard: () -> Unit,
    onTextFieldTapped: () -> Unit,
    focusRequester: FocusRequester,
    onAttachClick: (() -> Unit)? = null,
    onCameraClick: (() -> Unit)? = null,
    onSendClick: () -> Unit,
    canRecordVoice: Boolean = false,
    isHoldRecording: Boolean = false,
    onStartVoiceRecording: () -> Boolean = { false },
    onHoldDragProgress: (cancelFraction: Float, lockFraction: Float) -> Unit = { _, _ -> },
    onCancelVoiceRecording: () -> Unit = {},
    onLockVoiceRecording: () -> Unit = {},
    onReleaseVoiceRecording: () -> Unit = {},
    onClickLockVoiceRecording: () -> Unit = {},
) {
    val hasDraft = draftValue.text.isNotBlank()
    val showMicMode = !hasDraft && canRecordVoice

    val textFieldInteractionSource = remember { MutableInteractionSource() }
    val latestOnTextFieldTapped by rememberUpdatedState(onTextFieldTapped)
    LaunchedEffect(textFieldInteractionSource) {
        textFieldInteractionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                latestOnTextFieldTapped()
            }
        }
    }
    val sendScale by
        animateFloatAsState(
            targetValue = if (hasDraft || showMicMode) 1f else 0.94f,
            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
            label = "SendButtonScale",
        )
    val sendContainerColor by
        animateColorAsState(
            targetValue =
                if (hasDraft || showMicMode) {
                    palette.accent
                } else {
                    palette.accent.copy(alpha = 0.38f)
                },
            animationSpec = tween(180),
            label = "SendButtonColor",
        )
    val fieldBorderColor by
        animateColorAsState(
            targetValue = if (hasDraft) palette.accent.copy(alpha = 0.35f) else palette.incomingBorder,
            animationSpec = tween(200),
            label = "ComposerFieldBorder",
        )

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = palette.composerFieldBg,
            border = BorderStroke(0.5.dp, fieldBorderColor),
            tonalElevation = 2.dp,
            shadowElevation = 1.dp,
            modifier =
                Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = if (isHoldRecording) 0f else 1f },
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(
                    onClick = onToggleEmojiKeyboard,
                    modifier =
                        Modifier
                            .padding(start = 6.dp, bottom = 8.dp)
                            .size(40.dp),
                ) {
                    Icon(
                        imageVector =
                            if (isEmojiKeyboardOpen) {
                                Icons.Default.Keyboard
                            } else {
                                Icons.Outlined.EmojiEmotions
                            },
                        contentDescription =
                            if (isEmojiKeyboardOpen) {
                                "Switch to keyboard"
                            } else {
                                "Open emoji picker"
                            },
                        tint = if (isEmojiKeyboardOpen) palette.accent else palette.incomingMeta,
                        modifier = Modifier.size(22.dp),
                    )
                }
                OutlinedTextField(
                    value = draftValue,
                    onValueChange = onDraftValueChange,
                    interactionSource = textFieldInteractionSource,
                    placeholder = {
                        Text(
                            text = "Message",
                            color = palette.incomingMeta,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = false,
                    minLines = 1,
                    maxLines = 4,
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = palette.incomingText,
                            unfocusedTextColor = palette.incomingText,
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                        ),
                    modifier =
                        Modifier
                            .weight(1f)
                            .focusRequester(focusRequester),
                )
                if (onAttachClick != null || onCameraClick != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .defaultMinSize(minHeight = 56.dp)
                                .padding(end = 6.dp),
                    ) {
                        if (onAttachClick != null) {
                            IconButton(
                                onClick = onAttachClick,
                                modifier = Modifier.size(38.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AttachFile,
                                    contentDescription = "Attach media or share",
                                    tint = palette.incomingMeta,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = !hasDraft && onCameraClick != null,
                            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.75f),
                            exit = fadeOut(tween(100)) + scaleOut(targetScale = 0.75f),
                        ) {
                            IconButton(
                                onClick = { onCameraClick?.invoke() },
                                modifier = Modifier.size(38.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CameraAlt,
                                    contentDescription = "Quick camera",
                                    tint = palette.incomingMeta,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        if (showMicMode) {
            ChatComposerMicButton(
                containerColor = sendContainerColor,
                onAccentColor = palette.onAccent,
                scale = sendScale,
                isHoldRecording = isHoldRecording,
                onStartVoiceRecording = onStartVoiceRecording,
                onHoldDragProgress = onHoldDragProgress,
                onCancelVoiceRecording = onCancelVoiceRecording,
                onLockVoiceRecording = onLockVoiceRecording,
                onReleaseVoiceRecording = onReleaseVoiceRecording,
                onClickLockVoiceRecording = onClickLockVoiceRecording,
            )
        } else {
            FilledIconButton(
                onClick = onSendClick,
                enabled = hasDraft,
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = sendContainerColor,
                        contentColor = palette.onAccent,
                        disabledContainerColor = sendContainerColor,
                        disabledContentColor = palette.onAccent.copy(alpha = 0.78f),
                    ),
                modifier =
                    Modifier
                        .padding(bottom = 4.dp)
                        .size(48.dp)
                        .graphicsLayer {
                            scaleX = sendScale
                            scaleY = sendScale
                        }.testTag("chat_send_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send message",
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChatDetailSelectionTopBarSlot(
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
    val singleMediaPayload = single?.takeIf { !it.isDeleted }?.let { msg ->
        val type = msg.messageType.uppercase()
        if (type in mediaPayloadTypes) {
            ChatRichContentCodec.parsePayload(msg.payloadJson)
        } else {
            null
        }
    }?.takeIf { it.mediaId.isNotBlank() }

    val hasNonDeleted = selectedMessages.any { !it.isDeleted }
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
            if (hasNonDeleted) {
                val intent = Intent("dev.zophop.ACTION_FORWARD").apply {
                    setPackage(context.packageName)
                    putStringArrayListExtra("message_ids", ArrayList(selectedMessages.filter { !it.isDeleted }.map { it.id }))
                }
                context.startActivity(intent)
            }
            onClearSelectedMessages()
        },
        onShareExternally = {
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
                        .filter { !it.isDeleted }
                        .joinToString("\n\n", transform = ::formatMessageCopyOrShareText),
                )
            }
            onClearSelectedMessages()
        },
        allowCopy = hasCopyableText,
        allowCopyAndShare = hasNonDeleted,
        onSaveMedia =
            if (singleMediaPayload != null && isSingleAudio && onSaveMediaMessage != null) {
                { onSaveMediaMessage(singleMediaPayload) }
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

@Composable
private fun UnreadMessagesDividerBanner(
    palette: ChatWindowPalette,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 16.dp),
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

@Suppress("LongParameterList")
@Composable
private fun ChatComposerMicButton(
    containerColor: Color,
    onAccentColor: Color,
    scale: Float,
    isHoldRecording: Boolean,
    onStartVoiceRecording: () -> Boolean,
    onHoldDragProgress: (cancelFraction: Float, lockFraction: Float) -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onLockVoiceRecording: () -> Unit,
    onReleaseVoiceRecording: () -> Unit,
    onClickLockVoiceRecording: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val cancelThresholdPx = with(density) { 96.dp.toPx() }
    val lockThresholdPx = with(density) { 72.dp.toPx() }

    val latestStartRec by rememberUpdatedState(onStartVoiceRecording)
    val latestDragProgress by rememberUpdatedState(onHoldDragProgress)
    val latestCancelRec by rememberUpdatedState(onCancelVoiceRecording)
    val latestLockRec by rememberUpdatedState(onLockVoiceRecording)
    val latestReleaseRec by rememberUpdatedState(onReleaseVoiceRecording)

    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = onAccentColor,
        modifier =
            Modifier
                .padding(bottom = 4.dp)
                .size(48.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    alpha = if (isHoldRecording) 0f else 1f
                }.semantics {
                    contentDescription = "Record voice message"
                    onClick(label = "Lock voice recording") {
                        onClickLockVoiceRecording()
                        true
                    }
                }.pointerInput(cancelThresholdPx, lockThresholdPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        if (!latestStartRec()) return@awaitEachGesture
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        var totalDx = 0f
                        var totalDy = 0f
                        var outcomeLocked = false
                        var outcomeCanceled = false
                        var tracking = true
                        while (tracking) {
                            val event = awaitPointerEvent()
                            val change =
                                event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                change?.consume()
                                tracking = false
                            } else {
                                val delta = change.position - change.previousPosition
                                totalDx += delta.x
                                totalDy += delta.y
                                change.consume()
                                val cancelFrac = (-totalDx / cancelThresholdPx).coerceIn(0f, 1f)
                                val lockFrac = (-totalDy / lockThresholdPx).coerceIn(0f, 1f)
                                latestDragProgress(cancelFrac, lockFrac)
                                if (cancelFrac >= 1f) {
                                    outcomeCanceled = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestCancelRec()
                                    tracking = false
                                } else if (lockFrac >= 1f) {
                                    outcomeLocked = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestLockRec()
                                    tracking = false
                                }
                            }
                        }
                        if (!outcomeLocked && !outcomeCanceled) {
                            latestReleaseRec()
                        }
                    }
                }.testTag("chat_mic_button"),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.Mic,
                contentDescription = null,
            )
        }
    }
}

@Composable
private fun WhatsAppEmojiKeyboardPanel(
    palette: ChatWindowPalette,
    isDark: Boolean,
    canDelete: Boolean,
    onEmojiSelected: (String) -> Unit,
    onBackspaceClick: () -> Unit,
    onSwitchToKeyboard: () -> Unit,
) {
    Surface(
        color = palette.composerFieldBg,
        tonalElevation = 2.dp,
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("chat_emoji_keyboard_panel"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = palette.incomingBorder)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Emoji",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.incomingMeta,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(
                        onClick = onSwitchToKeyboard,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Keyboard,
                            contentDescription = "Open keyboard",
                            tint = palette.incomingMeta,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onBackspaceClick,
                        enabled = canDelete,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                            contentDescription = "Delete emoji or character",
                            tint = if (canDelete) palette.incomingText else palette.incomingMeta.copy(alpha = 0.4f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            ChatEmojiPickerView(
                isDark = isDark,
                onEmojiPicked = onEmojiSelected,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(260.dp),
            )
        }
    }
}

@Composable
private fun ChatDateSeparator(
    timestamp: Long,
    palette: ChatWindowPalette,
) {
    val label = remember(timestamp) { formatDateSeparator(timestamp) }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        ChatDatePill(label = label, palette = palette)
    }
}

@Composable
private fun ChatStickyDateHeader(
    visible: Boolean,
    timestamp: Long,
    palette: ChatWindowPalette,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { -it / 2 },
        exit = fadeOut(tween(240)) + slideOutVertically(tween(240)) { -it / 2 },
        modifier = modifier,
    ) {
        val label = remember(timestamp) { formatDateSeparator(timestamp) }
        AnimatedContent(
            targetState = label,
            transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(100)) },
            label = "StickyDateLabel",
        ) { currentLabel ->
            if (currentLabel.isNotBlank()) {
                ChatDatePill(
                    label = currentLabel,
                    palette = palette,
                    isFloating = true,
                    modifier = Modifier.testTag("chat_sticky_date_header"),
                )
            }
        }
    }
}

@Composable
private fun ChatDatePill(
    label: String,
    palette: ChatWindowPalette,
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
private fun WorkflowInnerMessageBubble(
    message: ChatMessageEntity,
    sourceVisual: WorkflowSourceVisual,
    detectedEntities: List<ChatDetectedEntity>,
    highlightQuery: String,
    highlightColor: Color,
    bubbleColor: Color,
    linkColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    isTextSelectionActive: Boolean,
    onEntityClick: (ChatDetectedEntity) -> Unit,
) {
    val accentTint =
        if (isDark) {
            lerp(sourceVisual.accentColor, Color.White, 0.48f)
        } else {
            sourceVisual.accentColor
        }
    val innerBgColor =
        if (isOutgoing) {
            lerp(bubbleColor, MaterialTheme.colorScheme.surface, if (isDark) 0.26f else 0.56f)
        } else {
            lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surface, if (isDark) 0.36f else 0.62f)
        }
    val workflowTitle =
        message.workflowName.ifBlank { "${sourceVisual.label} Workflow" }
    val rawShortId =
        message.executionId
            .ifBlank { message.workflowId }
            .trim()
            .removePrefix("#")
    val workflowIdTag = if (rawShortId.isNotBlank()) "#$rawShortId" else ""

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = innerBgColor,
        border = BorderStroke(0.75.dp, sourceVisual.accentColor.copy(alpha = if (isDark) 0.34f else 0.24f)),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 1.dp, bottom = 2.dp),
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
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(sourceVisual.accentColor),
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = sourceVisual.icon,
                            contentDescription = "${sourceVisual.label} workflow",
                            tint = accentTint,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = workflowTitle,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = accentTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (workflowIdTag.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = sourceVisual.accentColor.copy(alpha = if (isDark) 0.24f else 0.12f),
                        ) {
                            Text(
                                text = workflowIdTag,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = accentTint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = sourceVisual.accentColor.copy(alpha = if (isDark) 0.22f else 0.16f),
                )
                MessageBubbleBodyText(
                    body = message.body,
                    detectedEntities = detectedEntities,
                    highlightQuery = highlightQuery,
                    highlightColor = highlightColor,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    linkColor = linkColor,
                    isTextSelectionActive = isTextSelectionActive,
                    onEntityClick = onEntityClick,
                )
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod")
@Composable
private fun WhatsAppPhotoAlbumBubble(
    album: ChatTimelineItem.PhotoAlbum,
    chatTitle: String,
    isDark: Boolean,
    palette: ChatWindowPalette,
    messagesById: Map<String, ChatMessageEntity>,
    isFirstInGroup: Boolean,
    isSelected: Boolean,
    hasActiveSelection: Boolean,
    isSearchHighlighted: Boolean,
    reactionsForAlbum: List<ChatReactionEntity>,
    onTileClick: (Int) -> Unit,
    onTileLongClick: (Int) -> Unit,
    onSwipeReply: (() -> Unit)?,
    onScrollToQuotedMessage: (String) -> Unit,
    onToggleReaction: ((String) -> Unit)?,
    onShowReactionDetails: () -> Unit,
    onRetryMessage: (String) -> Unit,
) {
    val lead = album.leadMessage
    val anchor = album.anchorMessage
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val dragOffsetX = remember(album.stableKey) { Animatable(0f) }
    val swipeThresholdPx = with(density) { 56.dp.toPx() }
    val swipeMaxPx = with(density) { 80.dp.toPx() }
    var triggeredSwipeHaptic by remember(album.stableKey) { mutableStateOf(false) }

    val isOutgoing = anchor.direction == ChatDirection.OUTGOING
    val failedMsgs = album.items.map { it.first }.filter { it.direction == ChatDirection.OUTGOING && it.deliveryStatus == ChatDeliveryStatus.FAILED }
    val queuedMsgs = album.items.map { it.first }.filter { it.direction == ChatDirection.OUTGOING && it.deliveryStatus == ChatDeliveryStatus.QUEUED }
    val showIncomingSender =
        !isOutgoing &&
            isFirstInGroup &&
            lead.sender.isNotBlank() &&
            !lead.sender.equals(chatTitle, ignoreCase = true)

    val bubbleShape = resolveBubbleShape(isOutgoing = isOutgoing, isFirstInGroup = isFirstInGroup)
    val bubbleColor = if (isOutgoing) palette.outgoingBubbleBg else palette.incomingBubbleBg
    val bubbleBorder =
        if (isOutgoing) {
            BorderStroke(0.5.dp, palette.outgoingBorder)
        } else {
            BorderStroke(0.5.dp, palette.incomingBorder)
        }
    val textColor = if (isOutgoing) palette.outgoingText else palette.incomingText
    val metaColor = if (isOutgoing) palette.outgoingMeta else palette.incomingMeta
    val selectionBg =
        when {
            isSelected -> palette.accent.copy(alpha = 0.18f)
            isSearchHighlighted -> palette.accent.copy(alpha = 0.22f)
            else -> Color.Transparent
        }
    val use24Hour = rememberUse24HourTime()
    val timeLabel = remember(anchor.timestamp, use24Hour) { formatMessageTime(anchor.timestamp, use24Hour) }

    val swipeModifier =
        if (onSwipeReply != null && !hasActiveSelection) {
            Modifier.pointerInput(album.stableKey, onSwipeReply) {
                detectHorizontalDragGestures(
                    onDragStart = { triggeredSwipeHaptic = false },
                    onHorizontalDrag = { _, dragAmount ->
                        val next = (dragOffsetX.value + dragAmount).coerceIn(0f, swipeMaxPx)
                        coroutineScope.launch { dragOffsetX.snapTo(next) }
                        if (!triggeredSwipeHaptic && next >= swipeThresholdPx) {
                            triggeredSwipeHaptic = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    onDragEnd = {
                        val shouldReply = dragOffsetX.value >= swipeThresholdPx
                        coroutineScope.launch { dragOffsetX.animateTo(0f, animationSpec = spring()) }
                        if (shouldReply) onSwipeReply()
                    },
                    onDragCancel = {
                        coroutineScope.launch { dragOffsetX.animateTo(0f, animationSpec = spring()) }
                    },
                )
            }
        } else {
            Modifier
        }

    val animatedSelectionBg by
        animateColorAsState(
            targetValue = selectionBg,
            animationSpec = tween(220),
            label = "AlbumSelectionBg",
        )

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(animatedSelectionBg)
                .padding(horizontal = 4.dp)
                .then(swipeModifier),
        horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start,
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = if (isOutgoing) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            if (dragOffsetX.value > 8f) {
                SwipeReplyBubbleIndicator(
                    dragOffsetPx = dragOffsetX.value,
                    thresholdPx = swipeThresholdPx,
                    accentColor = palette.accent,
                    modifier =
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 6.dp),
                )
            }
            val maxBubbleWidth = (maxWidth * 0.80f).coerceAtLeast(180.dp).coerceAtMost(310.dp)
            val minBubbleWidth = 220.dp.coerceAtMost(maxBubbleWidth)
            Box {
                Surface(
                    modifier =
                        Modifier
                            .offset { IntOffset(dragOffsetX.value.roundToInt(), 0) }
                            .widthIn(min = minBubbleWidth, max = maxBubbleWidth)
                            .clip(bubbleShape),
                    shape = bubbleShape,
                    color = bubbleColor,
                    border = bubbleBorder,
                    shadowElevation = 0.8.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (showIncomingSender) {
                            Text(
                                text = lead.sender,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (lead.replyToMessageId.isNotBlank()) {
                            val quotedMsg = messagesById[lead.replyToMessageId]
                            val quotedDeleted = quotedMsg?.isDeleted == true
                            ChatBubbleReplyQuote(
                                sender =
                                    lead.replyToSender.ifBlank {
                                        if (isOutgoing) "You" else chatTitle
                                    },
                                preview =
                                    if (quotedDeleted) {
                                        ChatRichContentFormatter.formatDeletedPreview(
                                            quotedMsg.direction == ChatDirection.OUTGOING,
                                        )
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
                        ChatPhotoAlbumBubbleContent(
                            items = album.items,
                            textColor = textColor,
                            metaColor = metaColor,
                            onTileClick = onTileClick,
                            onTileLongClick = onTileLongClick,
                        )
                        MessageBubbleFooter(
                            message = anchor,
                            isWorkflow = false,
                            timeLabel = timeLabel,
                            metaColor = metaColor,
                            isOutgoing = isOutgoing,
                            modifier = Modifier.align(Alignment.End),
                        )
                    }
                }
                if (reactionsForAlbum.isNotEmpty()) {
                    Box(
                        modifier =
                            Modifier
                                .align(if (isOutgoing) Alignment.BottomEnd else Alignment.BottomStart)
                                .offset(
                                    x = if (isOutgoing) (-6).dp else 6.dp,
                                    y = 24.dp,
                                ),
                    ) {
                        ChatReactionChipsRow(
                            reactions = reactionsForAlbum,
                            isOutgoing = isOutgoing,
                            onToggleReaction = { emoji -> onToggleReaction?.invoke(emoji) },
                            onShowDetails = onShowReactionDetails,
                        )
                    }
                }
            }
        }
        if (reactionsForAlbum.isNotEmpty()) {
            Spacer(modifier = Modifier.height(24.dp))
        }
        if (failedMsgs.isNotEmpty()) {
            FailedMessageRetryRow(
                errorMessage = failedMsgs.last().errorMessage,
                onRetry = { failedMsgs.forEach { onRetryMessage(it.id) } },
            )
        } else if (queuedMsgs.isNotEmpty()) {
            QueuedMessageStatusRow(
                message = queuedMsgs.last(),
                isDark = isDark,
                onRetry = { queuedMsgs.forEach { onRetryMessage(it.id) } },
            )
        }
    }
}

@Suppress("CyclomaticComplexMethod")
@Composable
private fun WhatsAppMessageBubble(
    message: ChatMessageEntity,
    chatTitle: String,
    isDark: Boolean,
    palette: ChatWindowPalette,
    messagesById: Map<String, ChatMessageEntity>,
    isFirstInGroup: Boolean,
    isSelected: Boolean,
    hasActiveSelection: Boolean = false,
    isTextSelectionActive: Boolean = false,
    isSearchHighlighted: Boolean = false,
    highlightQuery: String = "",
    reactionsForMessage: List<ChatReactionEntity> = emptyList(),
    enableContextualActions: Boolean = true,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSwipeReply: (() -> Unit)? = null,
    onScrollToQuotedMessage: (String) -> Unit = {},
    onToggleReaction: ((String) -> Unit)? = null,
    onShowReactionDetails: () -> Unit = {},
    onOpenPhotoViewer: (ChatRichPayload) -> Unit = {},
    onOpenPdfViewer: (ChatRichPayload) -> Unit = {},
    onToggleAudioPlay: (ChatRichPayload) -> Unit = {},
    onSeekAudio: (Float) -> Unit = {},
    onCycleAudioSpeed: () -> Unit = {},
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onOpenPreviewUrl: (String) -> Unit = {},
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val dragOffsetX = remember(message.id) { Animatable(0f) }
    val swipeThresholdPx = with(density) { 56.dp.toPx() }
    val swipeMaxPx = with(density) { 80.dp.toPx() }
    var triggeredSwipeHaptic by remember(message.id) { mutableStateOf(false) }

    val isDeleted = message.isDeleted
    val isOutgoing = message.direction == ChatDirection.OUTGOING
    val isFailed = !isDeleted && isOutgoing && message.deliveryStatus == ChatDeliveryStatus.FAILED
    val isQueued = !isDeleted && isOutgoing && message.deliveryStatus == ChatDeliveryStatus.QUEUED
    val isWorkflow = remember(message, isDeleted) { !isDeleted && isWorkflowMessage(message) }
    val richPayload =
        remember(message.id, isDeleted, message.messageType, message.payloadJson) {
            if (isDeleted || message.messageType.equals(ChatMessageType.TEXT, ignoreCase = true) || message.payloadJson.isBlank()) {
                null
            } else {
                ChatRichContentCodec.parsePayload(message.payloadJson)
            }
        }
    val sourceVisual =
        remember(message.sourceType, isWorkflow) {
            if (isWorkflow) resolveWorkflowSourceVisual(message.sourceType) else null
        }
    val detectedEntities =
        remember(message.id, isDeleted, message.body) {
            if (isDeleted) emptyList() else detectChatEntities(message.body)
        }
    val shouldRunContextualActions =
        !isDeleted &&
            enableContextualActions &&
            message.body.isNotBlank() &&
            !message.messageType.equals(ChatMessageType.CONTACT, ignoreCase = true) &&
            !message.messageType.equals(ChatMessageType.LOCATION, ignoreCase = true) &&
            !message.messageType.equals(ChatMessageType.AUDIO, ignoreCase = true)
    val contextualActions =
        rememberChatContextualActions(
            message = message,
            enabled = shouldRunContextualActions,
        )
    val linkPreview =
        rememberChatLinkPreview(
            detectedEntities = detectedEntities,
            linkPreviewFetcher = if (isDeleted) null else linkPreviewFetcher,
        )
    val use24Hour = rememberUse24HourTime()
    val timeLabel = remember(message.timestamp, use24Hour) { formatMessageTime(message.timestamp, use24Hour) }
    val showIncomingSender =
        !isOutgoing &&
            isFirstInGroup &&
            message.sender.isNotBlank() &&
            !message.sender.equals(chatTitle, ignoreCase = true)

    val bubbleShape =
        resolveBubbleShape(
            isOutgoing = isOutgoing,
            isFirstInGroup = isFirstInGroup,
        )
    val bubbleColor = if (isOutgoing) palette.outgoingBubbleBg else palette.incomingBubbleBg
    val bubbleBorder =
        when {
            isTextSelectionActive -> BorderStroke(1.5.dp, palette.accent)
            isOutgoing -> BorderStroke(0.5.dp, palette.outgoingBorder)
            else -> BorderStroke(0.5.dp, palette.incomingBorder)
        }
    val textColor = if (isOutgoing) palette.outgoingText else palette.incomingText
    val metaColor = if (isOutgoing) palette.outgoingMeta else palette.incomingMeta
    val linkColor =
        if (isOutgoing && !isWorkflow) {
            palette.outgoingLink
        } else {
            palette.incomingLink
        }
    val selectionBg =
        when {
            isTextSelectionActive -> palette.accent.copy(alpha = 0.14f)
            isSelected -> palette.accent.copy(alpha = 0.18f)
            isSearchHighlighted -> palette.accent.copy(alpha = 0.22f)
            else -> Color.Transparent
        }

    val swipeModifier =
        if (onSwipeReply != null && !isTextSelectionActive && !hasActiveSelection) {
            Modifier.pointerInput(message.id, onSwipeReply) {
                detectHorizontalDragGestures(
                    onDragStart = { triggeredSwipeHaptic = false },
                    onHorizontalDrag = { _, dragAmount ->
                        val next = (dragOffsetX.value + dragAmount).coerceIn(0f, swipeMaxPx)
                        coroutineScope.launch { dragOffsetX.snapTo(next) }
                        if (!triggeredSwipeHaptic && next >= swipeThresholdPx) {
                            triggeredSwipeHaptic = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    onDragEnd = {
                        val shouldReply = dragOffsetX.value >= swipeThresholdPx
                        coroutineScope.launch {
                            dragOffsetX.animateTo(0f, animationSpec = spring())
                        }
                        if (shouldReply) {
                            onSwipeReply()
                        }
                    },
                    onDragCancel = {
                        coroutineScope.launch {
                            dragOffsetX.animateTo(0f, animationSpec = spring())
                        }
                    },
                )
            }
        } else {
            Modifier
        }

    val animatedSelectionBg by
        animateColorAsState(
            targetValue = selectionBg,
            animationSpec = tween(220),
            label = "BubbleSelectionBg",
        )

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(animatedSelectionBg)
                .padding(horizontal = 4.dp)
                .then(swipeModifier),
        horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start,
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = if (isOutgoing) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            if (dragOffsetX.value > 8f) {
                SwipeReplyBubbleIndicator(
                    dragOffsetPx = dragOffsetX.value,
                    thresholdPx = swipeThresholdPx,
                    accentColor = palette.accent,
                    modifier =
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 6.dp),
                )
            }

            val maxBubbleWidth = (maxWidth * 0.80f).coerceAtLeast(160.dp).coerceAtMost(310.dp)
            val hasStructuredContent = isWorkflow || richPayload != null || message.replyToMessageId.isNotBlank()
            val hasRichExtras = linkPreview != null || contextualActions.isNotEmpty()
            val minBubbleWidth =
                if (hasStructuredContent || hasRichExtras) {
                    210.dp.coerceAtMost(maxBubbleWidth)
                } else {
                    84.dp
                }
            val surfaceBaseModifier =
                Modifier
                    .offset { IntOffset(dragOffsetX.value.roundToInt(), 0) }
                    .widthIn(min = minBubbleWidth, max = maxBubbleWidth)
                    .clip(bubbleShape)
            val bubbleModifier =
                if (isTextSelectionActive) {
                    surfaceBaseModifier
                } else {
                    surfaceBaseModifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                }

            Box {
                Surface(
                    modifier = bubbleModifier,
                    shape = bubbleShape,
                    color = bubbleColor,
                    border = bubbleBorder,
                    shadowElevation = 0.8.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (showIncomingSender) {
                            Text(
                                text = message.sender,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (!isDeleted && message.replyToMessageId.isNotBlank()) {
                            val quotedMsg = messagesById[message.replyToMessageId]
                            val quotedDeleted = quotedMsg?.isDeleted == true
                            ChatBubbleReplyQuote(
                                sender =
                                    message.replyToSender.ifBlank {
                                        if (isOutgoing) "You" else chatTitle
                                    },
                                preview =
                                    if (quotedDeleted) {
                                        ChatRichContentFormatter.formatDeletedPreview(
                                            quotedMsg.direction == ChatDirection.OUTGOING,
                                        )
                                    } else {
                                        message.replyToPreview
                                    },
                                accentColor = palette.accent,
                                bubbleColor = bubbleColor,
                                textColor = textColor,
                                metaColor = metaColor,
                                isDark = isDark,
                                isDeletedQuote = quotedDeleted,
                                onClick = { onScrollToQuotedMessage(message.replyToMessageId) },
                            )
                        }

                        if (isDeleted) {
                            DeletedMessageBubbleContent(
                                isOutgoing = isOutgoing,
                                metaColor = metaColor,
                            )
                        } else {
                            WhatsAppBubbleContent(
                                message = message,
                                richPayload = richPayload,
                                isWorkflow = isWorkflow,
                                sourceVisual = sourceVisual,
                                detectedEntities = detectedEntities,
                                contextualActions = contextualActions,
                                linkPreview = linkPreview,
                                highlightQuery = highlightQuery,
                                highlightColor = palette.accent,
                                bubbleColor = bubbleColor,
                                textColor = textColor,
                                metaColor = metaColor,
                                linkColor = linkColor,
                                isOutgoing = isOutgoing,
                                isDark = isDark,
                                hasActiveSelection = hasActiveSelection,
                                isTextSelectionActive = isTextSelectionActive,
                                onBubbleClick = onClick,
                                onBubbleLongClick = onLongClick,
                                onEntityClick = onEntityClick,
                                onContextualActionClick = { action -> executeChatContextualAction(context, action) },
                                onOpenPreviewUrl = onOpenPreviewUrl,
                                onOpenPhotoViewer = { richPayload?.let(onOpenPhotoViewer) },
                                onOpenPdfViewer = { richPayload?.let(onOpenPdfViewer) },
                                onToggleAudioPlay = onToggleAudioPlay,
                                onSeekAudio = onSeekAudio,
                                onCycleAudioSpeed = onCycleAudioSpeed,
                            )
                        }

                        MessageBubbleFooter(
                            message = message,
                            isWorkflow = isWorkflow,
                            timeLabel = timeLabel,
                            metaColor = metaColor,
                            isOutgoing = isOutgoing,
                            modifier = Modifier.align(Alignment.End),
                        )
                    }
                }

                if (!isDeleted && reactionsForMessage.isNotEmpty()) {
                    Box(
                        modifier =
                            Modifier
                                .align(if (isOutgoing) Alignment.BottomEnd else Alignment.BottomStart)
                                .offset(
                                    x = if (isOutgoing) (-6).dp else 6.dp,
                                    y = 24.dp,
                                ),
                    ) {
                        ChatReactionChipsRow(
                            reactions = reactionsForMessage,
                            isOutgoing = isOutgoing,
                            onToggleReaction = { emoji -> onToggleReaction?.invoke(emoji) },
                            onShowDetails = onShowReactionDetails,
                        )
                    }
                }
            }
        }

        if (!isDeleted && reactionsForMessage.isNotEmpty()) {
            Spacer(modifier = Modifier.height(24.dp))
        }

        if (isFailed) {
            FailedMessageRetryRow(errorMessage = message.errorMessage, onRetry = onRetry)
        } else if (isQueued) {
            QueuedMessageStatusRow(message = message, isDark = isDark, onRetry = onRetry)
        }
    }
}

@Composable
private fun DeletedMessageBubbleContent(
    isOutgoing: Boolean,
    metaColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(vertical = 2.dp),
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
private fun rememberChatContextualActions(
    message: ChatMessageEntity,
    enabled: Boolean,
): List<ChatContextualAction> {
    val context = LocalContext.current
    val initialActions =
        remember(
            message.id,
            message.body,
            message.sender,
            message.topic,
            message.workflowName,
            message.direction,
            enabled,
        ) {
            if (!enabled) {
                emptyList()
            } else {
                ChatContextualActionEngine.extractFastActions(
                    body = message.body,
                    sender = message.sender,
                    topic = message.topic,
                    workflowName = message.workflowName,
                    direction = message.direction,
                )
            }
        }
    val actionsState =
        produceState(
            initialValue = initialActions,
            key1 = message.id,
            key2 = message.body,
            key3 = enabled,
        ) {
            value =
                if (!enabled) {
                    emptyList()
                } else {
                    ChatContextualActionEngine.extractContextualActions(
                        context = context,
                        body = message.body,
                        sender = message.sender,
                        topic = message.topic,
                        workflowName = message.workflowName,
                        direction = message.direction,
                    )
                }
        }
    return actionsState.value
}

@Composable
private fun rememberChatLinkPreview(
    detectedEntities: List<ChatDetectedEntity>,
    linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)?,
): ChatLinkPreview? {
    val context = LocalContext.current
    val previewUrl =
        remember(detectedEntities) {
            detectedEntities
                .firstOrNull { it.type == ChatEntityType.URL && isPublicPreviewableUrl(it.uri) }
                ?.uri
        }
    val initialPreview =
        remember(previewUrl, linkPreviewFetcher) {
            if (previewUrl != null && linkPreviewFetcher == null) {
                ChatLinkPreviewRepository.shared.getCachedPreview(previewUrl)
            } else {
                null
            }
        }
    val previewState =
        produceState(initialValue = initialPreview, key1 = previewUrl, key2 = linkPreviewFetcher) {
            if (previewUrl == null) {
                value = null
            } else if (value == null) {
                value =
                    if (linkPreviewFetcher != null) {
                        linkPreviewFetcher(previewUrl)
                    } else {
                        ChatLinkPreviewRepository.shared.getOrFetchPreview(context, previewUrl)
                    }
            }
        }
    return previewState.value
}

@Composable
private fun WhatsAppBubbleContent(
    message: ChatMessageEntity,
    richPayload: ChatRichPayload?,
    isWorkflow: Boolean,
    sourceVisual: WorkflowSourceVisual?,
    detectedEntities: List<ChatDetectedEntity>,
    contextualActions: List<ChatContextualAction>,
    linkPreview: ChatLinkPreview?,
    highlightQuery: String,
    highlightColor: Color,
    bubbleColor: Color,
    textColor: Color,
    metaColor: Color,
    linkColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    hasActiveSelection: Boolean,
    isTextSelectionActive: Boolean,
    onBubbleClick: () -> Unit,
    onBubbleLongClick: () -> Unit,
    onEntityClick: (ChatDetectedEntity) -> Unit,
    onContextualActionClick: (ChatContextualAction) -> Unit,
    onOpenPreviewUrl: (String) -> Unit,
    onOpenPhotoViewer: () -> Unit,
    onOpenPdfViewer: () -> Unit = {},
    onToggleAudioPlay: (ChatRichPayload) -> Unit = {},
    onSeekAudio: (Float) -> Unit = {},
    onCycleAudioSpeed: () -> Unit = {},
) {
    val renderPreviewCard: @Composable () -> Unit = {
        linkPreview?.let { preview ->
            ChatLinkPreviewCard(
                preview = preview,
                isOutgoing = isOutgoing,
                isDark = isDark,
                textColor = textColor,
                metaColor = metaColor,
                isInteractionEnabled = !isTextSelectionActive,
                onClick = {
                    if (hasActiveSelection) {
                        onBubbleClick()
                    } else {
                        onOpenPreviewUrl(preview.url)
                    }
                },
                onLongClick = onBubbleLongClick,
            )
        }
    }

    if (isWorkflow && sourceVisual != null) {
        WorkflowInnerMessageBubble(
            message = message,
            sourceVisual = sourceVisual,
            detectedEntities = detectedEntities,
            highlightQuery = highlightQuery,
            highlightColor = highlightColor,
            bubbleColor = bubbleColor,
            linkColor = linkColor,
            isOutgoing = isOutgoing,
            isDark = isDark,
            isTextSelectionActive = isTextSelectionActive,
            onEntityClick = onEntityClick,
        )
        renderPreviewCard()
    } else if (richPayload != null && !message.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)) {
        ChatRichBubbleContent(
            message = message,
            payload = richPayload,
            textColor = textColor,
            metaColor = metaColor,
            accentColor = highlightColor,
            isOutgoing = isOutgoing,
            isDark = isDark,
            onOpenPhotoViewer = onOpenPhotoViewer,
            onOpenPdfViewer = onOpenPdfViewer,
            onToggleAudioPlay = onToggleAudioPlay,
            onSeekAudio = onSeekAudio,
            onCycleAudioSpeed = onCycleAudioSpeed,
        )
        renderPreviewCard()
    } else {
        val emojiOnlyStyle =
            remember(message.body, linkPreview) {
                if (linkPreview == null) analyzeEmojiOnlyMessage(message.body) else null
            }
        renderPreviewCard()
        MessageBubbleBodyText(
            body = message.body,
            detectedEntities = detectedEntities,
            highlightQuery = highlightQuery,
            highlightColor = highlightColor,
            textColor = textColor,
            linkColor = linkColor,
            isTextSelectionActive = isTextSelectionActive,
            emojiOnlyStyle = emojiOnlyStyle,
            onEntityClick = onEntityClick,
        )
    }

    ChatContextualActionsRow(
        actions = contextualActions,
        isOutgoing = isOutgoing,
        isDark = isDark,
        hasActiveSelection = hasActiveSelection,
        isTextSelectionActive = isTextSelectionActive,
        onActionClick = onContextualActionClick,
        onBubbleClick = onBubbleClick,
        onBubbleLongClick = onBubbleLongClick,
    )
}

@Composable
private fun SwipeReplyBubbleIndicator(
    dragOffsetPx: Float,
    thresholdPx: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val progress = (dragOffsetPx / thresholdPx).coerceIn(0f, 1f)
    val reachedThreshold = dragOffsetPx >= thresholdPx
    val indicatorScale by
        animateFloatAsState(
            targetValue = if (reachedThreshold) 1.18f else 0.72f + 0.28f * progress,
            animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMedium),
            label = "SwipeReplyIndicatorScale",
        )
    Surface(
        shape = CircleShape,
        color = accentColor.copy(alpha = 0.15f + 0.16f * progress),
        modifier =
            modifier
                .size(32.dp)
                .graphicsLayer {
                    scaleX = indicatorScale
                    scaleY = indicatorScale
                },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Reply,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun resolveBubbleShape(
    isOutgoing: Boolean,
    isFirstInGroup: Boolean,
): RoundedCornerShape =
    when {
        isOutgoing && isFirstInGroup ->
            RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomEnd = 16.dp, bottomStart = 16.dp)
        !isOutgoing && isFirstInGroup ->
            RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 16.dp)
        else ->
            RoundedCornerShape(16.dp)
    }

@Composable
private fun HeartbeatPulseText(
    styledBody: AnnotatedString,
    textStyle: TextStyle,
    textColor: Color,
    isTextSelectionActive: Boolean,
) {
    val heartScale = remember { Animatable(1f) }
    val coroutineScope = rememberCoroutineScope()
    var hasAnimated by rememberSaveable(styledBody.text) { mutableStateOf(false) }

    fun triggerHeartbeat() {
        coroutineScope.launch {
            repeat(2) {
                heartScale.animateTo(1.22f, tween(150))
                heartScale.animateTo(1.08f, tween(150))
                heartScale.animateTo(1.25f, tween(150))
                heartScale.animateTo(1.0f, tween(200))
                delay(120)
            }
        }
    }

    LaunchedEffect(styledBody.text) {
        if (!hasAnimated) {
            hasAnimated = true
            triggerHeartbeat()
        }
    }

    val modifier =
        Modifier
            .graphicsLayer {
                scaleX = heartScale.value
                scaleY = heartScale.value
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { triggerHeartbeat() }

    if (isTextSelectionActive) {
        SelectionContainer(modifier = modifier) {
            Text(text = styledBody, style = textStyle, color = textColor)
        }
    } else {
        Text(text = styledBody, style = textStyle, color = textColor, modifier = modifier)
    }
}

@Composable
private fun MessageBubbleBodyText(
    body: String,
    detectedEntities: List<ChatDetectedEntity>,
    highlightQuery: String,
    highlightColor: Color,
    textColor: Color,
    linkColor: Color,
    isTextSelectionActive: Boolean,
    emojiOnlyStyle: EmojiOnlyStyle? = null,
    onEntityClick: (ChatDetectedEntity) -> Unit,
) {
    val styledBody =
        remember(body, detectedEntities, highlightQuery, linkColor, highlightColor, isTextSelectionActive) {
            buildChatMessageAnnotatedText(
                body = body,
                entities = detectedEntities,
                highlightQuery = highlightQuery,
                linkColor = linkColor,
                enableLinkClicks = !isTextSelectionActive,
                highlightColor = highlightColor,
                highlightBackground = highlightColor.copy(alpha = 0.22f),
                onEntityClick = onEntityClick,
            )
        }

    val baseStyle =
        MaterialTheme.typography.bodyMedium.copy(
            fontSize = 15.sp,
            lineHeight = 21.5.sp,
            letterSpacing = 0.2.sp,
        )
    val textStyle =
        remember(emojiOnlyStyle, baseStyle) {
            if (emojiOnlyStyle != null) {
                baseStyle.copy(
                    fontSize = emojiOnlyStyle.fontSizeSp.sp,
                    lineHeight = emojiOnlyStyle.lineHeightSp.sp,
                )
            } else {
                baseStyle
            }
        }

    val isHeart = remember(body) { isSingleHeartEmoji(body) }
    if (isHeart) {
        HeartbeatPulseText(
            styledBody = styledBody,
            textStyle = textStyle,
            textColor = textColor,
            isTextSelectionActive = isTextSelectionActive,
        )
        return
    }

    var isExpanded by rememberSaveable(body) { mutableStateOf(false) }
    val isLongText = remember(body) { emojiOnlyStyle == null && (body.length > 280 || body.count { it == '\n' } >= 6) }
    val maxLinesToDisplay = if (isExpanded || emojiOnlyStyle != null || !isLongText) Int.MAX_VALUE else 7

    var hasAnimatedEmoji by rememberSaveable(body) { mutableStateOf(false) }
    val emojiScale = remember { Animatable(if (hasAnimatedEmoji) 1f else 0.35f) }
    LaunchedEffect(body) {
        if (emojiOnlyStyle != null && !hasAnimatedEmoji) {
            hasAnimatedEmoji = true
            emojiScale.animateTo(
                targetValue = 1f,
                animationSpec =
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow,
                    ),
            )
        }
    }

    val textModifier =
        if (emojiOnlyStyle != null) {
            Modifier.graphicsLayer {
                scaleX = emojiScale.value
                scaleY = emojiScale.value
            }
        } else {
            Modifier
        }

    Column(modifier = textModifier) {
        if (isTextSelectionActive) {
            SelectionContainer {
                Text(
                    text = styledBody,
                    style = textStyle,
                    color = textColor,
                    maxLines = maxLinesToDisplay,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Text(
                text = styledBody,
                style = textStyle,
                color = textColor,
                maxLines = maxLinesToDisplay,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (isLongText) {
            Text(
                text = if (isExpanded) "Read less ▲" else "Read more ▼",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = linkColor,
                modifier =
                    Modifier
                        .padding(top = 4.dp, bottom = 2.dp)
                        .clickable { isExpanded = !isExpanded },
            )
        }
    }
}

@Composable
private fun MessageBubbleFooter(
    message: ChatMessageEntity,
    isWorkflow: Boolean,
    timeLabel: String,
    metaColor: Color,
    isOutgoing: Boolean,
    modifier: Modifier = Modifier,
) {
    val hasVisibleTopic = message.topic.isNotBlank() && message.topic != "chat"
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!message.isDeleted && !isWorkflow && hasVisibleTopic) {
            Text(
                text = "#${message.topic}",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = metaColor,
            )
        }
        if (message.isStarred && !message.isDeleted) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = "Starred message",
                tint = Color(0xFFEAB308),
                modifier = Modifier.size(11.dp),
            )
        }
        Text(
            text = timeLabel,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = metaColor,
        )
        if (isOutgoing && !message.isDeleted) {
            ChatDeliveryStatusIcon(
                status = message.deliveryStatus,
                tintDefault = metaColor,
            )
        }
    }
}

@Composable
private fun ChatQueueStatusBanner(
    queuedMessages: List<ChatMessageEntity>,
    isDark: Boolean,
    onRetryAll: () -> Unit,
) {
    val latest = queuedMessages.lastOrNull()
    val bannerTint = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val bgColor =
        if (isDark) {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.70f)
        }
    val reasonSummary =
        latest?.errorMessage
            ?.substringAfter("•", latest.errorMessage)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "Waiting for preconditions / connection"

    Surface(
        color = bgColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = null,
                tint = bannerTint,
                modifier = Modifier.size(16.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${queuedMessages.size} queued for auto-retry",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = reasonSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onRetryAll) {
                Text("Retry all", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun QueuedMessageStatusRow(
    message: ChatMessageEntity,
    isDark: Boolean,
    onRetry: () -> Unit,
) {
    val tint = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val use24Hour = rememberUse24HourTime()
    val nextRetryLabel =
        remember(message.nextRetryAtMs, use24Hour) {
            if (message.nextRetryAtMs > System.currentTimeMillis()) {
                val timeStr = formatMessageTime(message.nextRetryAtMs, use24Hour)
                " (next $timeStr)"
            } else {
                ""
            }
        }
    val statusText =
        buildString {
            append(message.errorMessage.ifBlank { "Queued for retry" })
            append(nextRetryLabel)
            append(" • Tap to retry")
        }
    Row(
        modifier =
            Modifier
                .padding(top = 2.dp, end = 4.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onRetry)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Schedule,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            color = tint,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FailedMessageRetryRow(
    errorMessage: String = "",
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(top = 2.dp, end = 4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Row(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "Failed • Tap to retry",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Medium,
            )
        }
        val cleanReason = errorMessage.removeSuffix("• Tap to retry").trim()
        if (cleanReason.isNotBlank()) {
            Text(
                text = cleanReason,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
    }
}

private fun computeDetailInitials(title: String): String {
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

private fun copyMessagesToClipboard(
    context: Context,
    bodies: List<String>,
) {
    if (bodies.isEmpty()) return
    val text = bodies.joinToString("\n\n")
    val toastLabel = if (bodies.size == 1) "Message copied" else "${bodies.size} messages copied"
    copyTextToClipboard(context, text, toastLabel)
}

private fun isSameCalendarDay(
    firstMs: Long,
    secondMs: Long,
): Boolean {
    val c1 = Calendar.getInstance().apply { timeInMillis = firstMs }
    val c2 = Calendar.getInstance().apply { timeInMillis = secondMs }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
        c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

fun formatDateSeparator(
    epochMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
): String {
    if (epochMillis <= 0L) return ""
    val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val target = Calendar.getInstance().apply { timeInMillis = epochMillis }
    val yesterday =
        Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_YEAR, -1)
        }
    val weekStart =
        Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_YEAR, -6)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    return when {
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> "Today"
        yesterday.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            yesterday.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> "Yesterday"
        target.timeInMillis in weekStart.timeInMillis..now.timeInMillis ->
            SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(epochMillis))
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) ->
            SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(epochMillis))
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(epochMillis))
    }
}

private fun formatMessageTime(
    epochMillis: Long,
    use24Hour: Boolean = false,
): String = formatClockTime(epochMillis, use24Hour = use24Hour)

private fun buildChatAliases(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeerProfileSheet(
    connectedDevice: ConnectedChatDevice,
    onDismiss: () -> Unit,
    onUpdatePeerProfile: (P2pPeerConfig) -> Unit,
) {
    val context = LocalContext.current
    val peer = connectedDevice.peer
    val avatarBitmap by produceState<ImageBitmap?>(initialValue = null, peer.avatarUri) {
        value =
            if (peer.avatarUri.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    PeerProfileImageStore.loadBitmap(context, peer.avatarUri, maxDimPx = 256)?.asImageBitmap()
                }
            } else {
                null
            }
    }
    val coverBitmap by produceState<ImageBitmap?>(initialValue = null, peer.coverUri) {
        value =
            if (peer.coverUri.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    PeerProfileImageStore.loadBitmap(context, peer.coverUri, maxDimPx = 720)?.asImageBitmap()
                }
            } else {
                null
            }
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val path = PeerProfileImageStore.savePeerImage(context, peer.peerId, uri, isCover = false)
            onUpdatePeerProfile(peer.copy(avatarUri = path))
        }
    }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val path = PeerProfileImageStore.savePeerImage(context, peer.peerId, uri, isCover = true)
            onUpdatePeerProfile(peer.copy(coverUri = path))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 32.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer),
            ) {
                val currentCover = coverBitmap
                if (currentCover != null) {
                    Image(
                        bitmap = currentCover,
                        contentDescription = "Cover Image",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)),
                                ),
                            ),
                )
                IconButton(
                    onClick = {
                        coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = "Change Cover",
                        tint = Color.White,
                    )
                }
            }

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier =
                        Modifier
                            .offset(y = (-44).dp)
                            .size(96.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(96.dp)
                                .clip(CircleShape)
                                .border(3.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .clickable {
                                    avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        val currentAvatar = avatarBitmap
                        if (currentAvatar != null) {
                            Image(
                                bitmap = currentAvatar,
                                contentDescription = connectedDevice.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                text = computeDetailInitials(connectedDevice.displayName),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomEnd)
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit Profile Picture",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height((-32).dp))

                Text(
                    text = connectedDevice.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (peer.deviceName.isNotBlank()) {
                    Text(
                        text = peer.deviceName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Profile Photo")
                    }

                    OutlinedButton(
                        onClick = {
                            coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Panorama, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Cover Photo")
                    }
                }

                if (peer.avatarUri.isNotBlank() || peer.coverUri.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            if (peer.avatarUri.isNotBlank()) PeerProfileImageStore.deletePeerImage(peer.avatarUri)
                            if (peer.coverUri.isNotBlank()) PeerProfileImageStore.deletePeerImage(peer.coverUri)
                            onUpdatePeerProfile(peer.copy(avatarUri = "", coverUri = ""))
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Remove Custom Photos")
                    }
                }
            }
        }
    }
}
