package dev.zophop.ui.chats

import android.graphics.drawable.Drawable
import android.widget.ImageView
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.LiveLocationMode
import dev.zophop.feature.chat.domain.ChatLiveLocationSession
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.feature.location.ui.MapLibreLocationView
import dev.zophop.feature.location.ui.formatLiveBadgeText
import dev.zophop.ui.chats.detail.describeBlockedMediaMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Base64
import java.util.Locale

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
internal fun ChatRichBubbleContent(
    message: ChatMessageEntity,
    payload: ChatRichPayload,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    onOpenPhotoViewer: () -> Unit,
    onOpenPdfViewer: () -> Unit = {},
    onToggleAudioPlay: (ChatRichPayload) -> Unit = {},
    onSeekAudio: (Float) -> Unit = {},
    onCycleAudioSpeed: () -> Unit = {},
    onPauseTransfer: (() -> Unit)? = null,
    onCancelTransfer: (() -> Unit)? = null,
    onResumeTransfer: (() -> Unit)? = null,
    isActiveAudio: Boolean? = null,
    isSelectionInterceptActive: Boolean = false,
    onSelectionInterceptClick: (() -> Unit)? = null,
    onBubbleLongClick: (() -> Unit)? = null,
    onCallBack: ((isVideo: Boolean) -> Unit)? = null,
    liveSession: ChatLiveLocationSession? = null,
    mapLibreStyleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    markerTitle: String = if (isOutgoing) "You" else message.sender,
    markerAvatarUri: String = "",
    markerPeerId: String = "",
    onOpenLiveMap: ((ChatRichPayload, ChatLiveLocationSession?) -> Unit)? = null,
    onStopLiveSharing: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val isMediaReady = ChatTransferState.isMediaTransferComplete(message, payload)
    val blockedReason = remember(message.id, payload, message.deliveryStatus) {
        describeBlockedMediaMessage(message, payload)
    }
    when (message.messageType.uppercase(Locale.ROOT)) {
        ChatMessageType.PHOTO ->
            ChatPhotoBubbleContent(
                payload = payload,
                caption = message.body,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                errorMessage = message.errorMessage,
                onPauseTransfer = onPauseTransfer,
                onCancelTransfer = onCancelTransfer,
                onResumeTransfer = onResumeTransfer,
                onLongClick = onBubbleLongClick,
                onOpenViewer = {
                    if (isSelectionInterceptActive && onSelectionInterceptClick != null) {
                        onSelectionInterceptClick()
                    } else if (!isMediaReady) {
                        Toast.makeText(context, blockedReason, Toast.LENGTH_SHORT).show()
                    } else {
                        onOpenPhotoViewer()
                    }
                },
            )
        ChatMessageType.VIDEO ->
            ChatVideoBubbleContent(
                payload = payload,
                caption = message.body,
                textColor = textColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                errorMessage = message.errorMessage,
                isMediaReady = isMediaReady,
                onPauseTransfer = onPauseTransfer,
                onCancelTransfer = onCancelTransfer,
                onResumeTransfer = onResumeTransfer,
                onLongClick = onBubbleLongClick,
                onOpenViewer = {
                    if (isSelectionInterceptActive && onSelectionInterceptClick != null) {
                        onSelectionInterceptClick()
                    } else if (!isMediaReady) {
                        Toast.makeText(context, blockedReason, Toast.LENGTH_SHORT).show()
                    } else {
                        onOpenPhotoViewer()
                    }
                },
            )
        ChatMessageType.FILE ->
            if (ChatAttachmentHelper.isVideoAttachment(payload)) {
                ChatVideoBubbleContent(
                    payload = payload,
                    caption = message.body,
                    textColor = textColor,
                    accentColor = accentColor,
                    isOutgoing = isOutgoing,
                    errorMessage = message.errorMessage,
                    isMediaReady = isMediaReady,
                    onPauseTransfer = onPauseTransfer,
                    onCancelTransfer = onCancelTransfer,
                    onResumeTransfer = onResumeTransfer,
                    onLongClick = onBubbleLongClick,
                    onOpenViewer = {
                        if (isSelectionInterceptActive && onSelectionInterceptClick != null) {
                            onSelectionInterceptClick()
                        } else if (!isMediaReady) {
                            Toast.makeText(context, blockedReason, Toast.LENGTH_SHORT).show()
                        } else {
                            onOpenPhotoViewer()
                        }
                    },
                )
            } else {
                ChatFileBubbleContent(
                    payload = payload,
                    caption = message.body,
                    textColor = textColor,
                    metaColor = metaColor,
                    accentColor = accentColor,
                    isOutgoing = isOutgoing,
                    isDark = isDark,
                    errorMessage = message.errorMessage,
                    onPauseTransfer = onPauseTransfer,
                    onCancelTransfer = onCancelTransfer,
                    onResumeTransfer = onResumeTransfer,
                    onLongClick = onBubbleLongClick,
                    onOpenFile = {
                        if (isSelectionInterceptActive && onSelectionInterceptClick != null) {
                            onSelectionInterceptClick()
                            return@ChatFileBubbleContent
                        }
                        if (!isMediaReady) {
                            Toast.makeText(context, blockedReason, Toast.LENGTH_SHORT).show()
                            return@ChatFileBubbleContent
                        }
                        if (ChatAttachmentHelper.isImageAttachment(payload)) {
                            onOpenPhotoViewer()
                        } else {
                            onOpenPdfViewer()
                        }
                    },
                )
            }
        ChatMessageType.AUDIO ->
            ChatAudioBubbleContent(
                payload = payload,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                errorMessage = message.errorMessage,
                isMediaReady = isMediaReady,
                onTogglePlay = {
                    if (isSelectionInterceptActive && onSelectionInterceptClick != null) {
                        onSelectionInterceptClick()
                    } else if (!isMediaReady) {
                        Toast.makeText(context, blockedReason, Toast.LENGTH_SHORT).show()
                    } else {
                        onToggleAudioPlay(payload)
                    }
                },
                onSeekFraction = onSeekAudio,
                onCycleSpeed = onCycleAudioSpeed,
                onPauseTransfer = onPauseTransfer,
                onCancelTransfer = onCancelTransfer,
                onResumeTransfer = onResumeTransfer,
                isActiveAudio = isActiveAudio,
            )
        ChatMessageType.CONTACT ->
            ChatContactBubbleContent(
                payload = payload,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                onSaveContact = { ChatAttachmentHelper.saveContactToPhone(context, payload) },
            )
        ChatMessageType.LOCATION ->
            ChatLocationBubbleContent(
                payload = payload,
                caption = message.body,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                liveSession = liveSession,
                styleConfig = mapLibreStyleConfig,
                markerTitle = markerTitle,
                markerAvatarUri = if (isOutgoing) "" else markerAvatarUri,
                markerPeerId = if (isOutgoing) "" else markerPeerId,
                onLongClick = onBubbleLongClick,
                onStopLiveSharing = onStopLiveSharing,
                onOpenMaps = {
                    val isLive = payload.liveSessionId.isNotBlank() || liveSession != null
                    if (isLive && onOpenLiveMap != null) {
                        onOpenLiveMap(payload, liveSession)
                    } else {
                        ChatAttachmentHelper.openLocationInMaps(context, payload)
                    }
                },
            )
        ChatMessageType.CALL ->
            ChatCallBubbleContent(
                payload = payload,
                fallbackBody = message.body,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                onCallBack =
                    if (isSelectionInterceptActive && onSelectionInterceptClick != null) {
                        { onSelectionInterceptClick() }
                    } else {
                        onCallBack
                    },
            )
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
private val VIDEO_BUBBLE_SHAPE = RoundedCornerShape(12.dp)

@Composable
internal fun ChatAudioBubbleContent(
    payload: ChatRichPayload,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    errorMessage: String = "",
    isMediaReady: Boolean = true,
    onTogglePlay: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    onCycleSpeed: () -> Unit,
    onPauseTransfer: (() -> Unit)? = null,
    onCancelTransfer: (() -> Unit)? = null,
    onResumeTransfer: (() -> Unit)? = null,
    isActiveAudio: Boolean? = null,
) {
    val playbackFlow = LocalAudioPlaybackStateFlow.current
    val playbackState =
        if (playbackFlow != null && isActiveAudio != false) {
            playbackFlow.collectAsState().value
        } else {
            LocalAudioPlaybackState.current
        }
    val isActive = isMediaReady && payload.mediaId.isNotBlank() && playbackState.activeMediaId == payload.mediaId
    val isPlaying = isActive && playbackState.isPlaying
    val isLoading = isActive && playbackState.isLoading
    val effectiveDurationMs =
        when {
            isActive && playbackState.durationMs > 0L -> playbackState.durationMs
            payload.durationMs > 0L -> payload.durationMs
            else -> 0L
        }
    val progressFraction =
        if (isActive && effectiveDurationMs > 0L) {
            (playbackState.positionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
    val timeText =
        if (isActive && (isPlaying || playbackState.positionMs > 0L)) {
            ChatAudioPlayerController.formatPlaybackClock(playbackState.positionMs)
        } else {
            ChatAudioPlayerController.formatPlaybackClock(effectiveDurationMs)
        }
    val cardBg =
        if (isOutgoing) {
            MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.24f else 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        }
    val hasTransferOverlay =
        ChatTransferState.isActiveTransfer(payload) ||
            ChatTransferState.isPaused(payload) ||
            ChatTransferState.isCancelledOrFailed(payload)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cardBg,
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("chat_audio_bubble_${payload.mediaId}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AudioBubblePlayButton(
                    mediaId = payload.mediaId,
                    isLoading = isLoading,
                    isPlaying = isPlaying,
                    isMediaReady = isMediaReady,
                    accentColor = accentColor,
                    metaColor = metaColor,
                    onTogglePlay = onTogglePlay,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ChatVoiceWaveformBars(
                        samples = payload.waveformSamples,
                        progressFraction = progressFraction,
                        activeColor = accentColor,
                        inactiveColor = metaColor.copy(alpha = 0.30f),
                        onSeekFraction = if (isActive && effectiveDurationMs > 0L) onSeekFraction else null,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(26.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor.copy(alpha = 0.85f),
                        )
                        if (payload.sizeBytes > 0L && !isActive) {
                            Text(
                                text = ChatRichContentFormatter.formatByteSize(payload.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                color = metaColor,
                            )
                        }
                    }
                }

                AudioBubbleTrailingBadge(
                    mediaId = payload.mediaId,
                    isActive = isActive,
                    speed = playbackState.speed,
                    accentColor = accentColor,
                    onCycleSpeed = onCycleSpeed,
                )
            }
            if (hasTransferOverlay) {
                ChatTransferProgressOverlay(
                    payload = payload,
                    accentColor = accentColor,
                    isOutgoing = isOutgoing,
                    errorMessage = errorMessage,
                    compact = false,
                    onPauseTransfer = onPauseTransfer,
                    onCancelTransfer = onCancelTransfer,
                    onResumeTransfer = onResumeTransfer,
                    modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun AudioBubblePlayButton(
    mediaId: String,
    isLoading: Boolean,
    isPlaying: Boolean,
    isMediaReady: Boolean,
    accentColor: Color,
    metaColor: Color,
    onTogglePlay: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = accentColor.copy(alpha = 0.16f),
        modifier =
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(enabled = mediaId.isNotBlank(), onClick = onTogglePlay)
                .testTag("audio_bubble_play_$mediaId"),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = accentColor,
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause voice message" else "Play voice message",
                    tint = if (isMediaReady) accentColor else metaColor.copy(alpha = 0.5f),
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun AudioBubbleTrailingBadge(
    mediaId: String,
    isActive: Boolean,
    speed: Float,
    accentColor: Color,
    onCycleSpeed: () -> Unit,
) {
    if (isActive) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = accentColor.copy(alpha = 0.16f),
            modifier =
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onCycleSpeed)
                    .testTag("audio_bubble_speed_$mediaId"),
        ) {
            Text(
                text = ChatAudioPlayerController.formatSpeedLabel(speed),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    } else {
        Icon(
            imageVector = Icons.Default.Mic,
            contentDescription = "Voice message",
            tint = accentColor.copy(alpha = 0.78f),
            modifier =
                Modifier
                    .padding(end = 2.dp)
                    .size(18.dp),
        )
    }
}

@Composable
private fun ChatCallBubbleContent(
    payload: ChatRichPayload,
    fallbackBody: String,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    onCallBack: ((isVideo: Boolean) -> Unit)? = null,
) {
    val outcome = payload.callOutcome.uppercase(Locale.ROOT)
    val isVideoCall =
        payload.callMediaType.equals("VIDEO", ignoreCase = true) ||
            fallbackBody.contains("video call", ignoreCase = true)
    val callKind = if (isVideoCall) "video call" else "voice call"
    val isMissedOrFailed = outcome == "MISSED" || outcome == "DECLINED" || outcome == "BUSY" || outcome == "FAILED"
    val icon =
        when {
            !isOutgoing && isMissedOrFailed -> Icons.AutoMirrored.Filled.CallMissed
            isVideoCall -> Icons.Default.Videocam
            isOutgoing -> Icons.AutoMirrored.Filled.CallMade
            outcome == "COMPLETED" || payload.callDurationSeconds > 0L -> Icons.AutoMirrored.Filled.CallReceived
            else -> Icons.Default.Call
        }
    val tintColor = if (!isOutgoing && isMissedOrFailed) MaterialTheme.colorScheme.error else accentColor
    val title =
        when (outcome) {
            "MISSED" -> if (isOutgoing) "Unanswered $callKind" else "Missed $callKind"
            "DECLINED" -> "Declined $callKind"
            "BUSY" -> "Line busy"
            "CANCELED" -> "Canceled $callKind"
            "FAILED" -> if (isVideoCall) "Video call failed" else "Call failed"
            else -> if (isOutgoing) "Outgoing $callKind" else "Incoming $callKind"
        }
    val subtitle =
        if (payload.callDurationSeconds > 0L) {
            ChatRichContentFormatter.formatCallDuration(payload.callDurationSeconds)
        } else {
            fallbackBody.ifBlank { "End-to-end encrypted" }
        }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color =
            if (isDark) {
                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f)
            },
        modifier =
            Modifier
                .fillMaxWidth()
                .then(
                    if (onCallBack != null) {
                        Modifier.clickable { onCallBack(isVideoCall) }
                    } else {
                        Modifier
                    },
                ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(tintColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tintColor,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = metaColor,
                )
            }
            if (onCallBack != null) {
                IconButton(
                    onClick = { onCallBack(isVideoCall) },
                    modifier =
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.14f))
                            .testTag("chat_call_bubble_callback_button"),
                ) {
                    Icon(
                        imageVector = if (isVideoCall) Icons.Default.Videocam else Icons.Default.Call,
                        contentDescription = if (isVideoCall) "Call back with video" else "Call back",
                        tint = accentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
internal fun ChatTransferProgressOverlay(
    payload: ChatRichPayload,
    accentColor: Color,
    modifier: Modifier = Modifier,
    isOutgoing: Boolean = true,
    errorMessage: String = "",
    compact: Boolean = false,
    onPauseTransfer: (() -> Unit)? = null,
    onCancelTransfer: (() -> Unit)? = null,
    onResumeTransfer: (() -> Unit)? = null,
) {
    val isTransferring = ChatTransferState.isActiveTransfer(payload)
    val isPaused = ChatTransferState.isPaused(payload)
    val isCancelled = ChatTransferState.isCancelled(payload)
    val isFailed = ChatTransferState.isFailed(payload)
    val hasOverlayState = isTransferring || isPaused || isCancelled || isFailed
    if (!hasOverlayState) return

    val progress =
        if (isTransferring || isPaused) {
            when {
                payload.sizeBytes > 0L && payload.bytesTransferred > 0L ->
                    (payload.bytesTransferred.toFloat() / payload.sizeBytes.toFloat()).coerceIn(0f, 1f)
                payload.totalChunks > 0 ->
                    (payload.completedChunks.toFloat() / payload.totalChunks.toFloat()).coerceIn(0f, 1f)
                else -> 0f
            }
        } else {
            0f
        }
    val canPause =
        isTransferring && ChatTransferState.isPausableTransfer(payload, isOutgoing)
    val canResumeOrRetry =
        (isPaused || isCancelled || isFailed) &&
            ChatTransferState.isResumableTransfer(payload, isOutgoing)
    val canCancel = isTransferring || isPaused

    val normalizedStatus = ChatTransferState.normalizeStatus(payload.transferStatus)
    val isConnectingStatus =
        normalizedStatus == ChatTransferState.NEGOTIATING ||
            normalizedStatus == ChatTransferState.CONNECTING
    val statusLabel =
        when {
            isCancelled -> "Cancelled"
            isFailed -> "Failed"
            isPaused ->
                if (progress > 0f) {
                    "Paused • ${(progress * 100).toInt()}%"
                } else {
                    "Paused"
                }
            normalizedStatus == ChatTransferState.RECONNECTING && progress <= 0f -> "Reconnecting..."
            isConnectingStatus && progress <= 0f -> "Connecting..."
            normalizedStatus == ChatTransferState.PREPARING && progress <= 0f -> "Preparing..."
            else -> "${(progress * 100).toInt()}%"
        }
    val containerColor =
        when {
            isCancelled || isFailed -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.94f)
            isPaused -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f)
            else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
        }
    val contentTint =
        when {
            isCancelled || isFailed -> MaterialTheme.colorScheme.onErrorContainer
            isPaused -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> accentColor
        }
    val cleanReason =
        errorMessage
            .removeSuffix("• Tap to retry")
            .removeSuffix("• Tap to resume")
            .trim()
    val showReasonLine =
        !compact &&
            (isCancelled || isFailed || isPaused) &&
            cleanReason.isNotBlank() &&
            !cleanReason.equals(statusLabel, ignoreCase = true)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        modifier = modifier.padding(4.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    isCancelled || isFailed -> {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = contentTint,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    isPaused -> {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(20.dp)) {
                            if (progress > 0f) {
                                CircularProgressIndicator(
                                    progress = { progress },
                                    color = contentTint,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Pause,
                                contentDescription = null,
                                tint = contentTint,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                    else -> {
                        val isScrolling = LocalChatListScrolling.current
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(20.dp)) {
                            if (progress > 0f) {
                                CircularProgressIndicator(
                                    progress = { progress },
                                    color = contentTint,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else if (isScrolling) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = contentTint,
                                    modifier = Modifier.size(14.dp),
                                )
                            } else {
                                CircularProgressIndicator(
                                    color = contentTint,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentTint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (!compact) Modifier.weight(1f, fill = false) else Modifier,
                )
                if (canPause && onPauseTransfer != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .semantics {
                                    contentDescription = "Pause transfer"
                                    role = Role.Button
                                }
                                .clickable(onClick = onPauseTransfer),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Pause,
                            contentDescription = null,
                            tint = contentTint,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (canResumeOrRetry && onResumeTransfer != null) {
                    val actionDesc = if (isPaused) "Resume transfer" else "Retry transfer"
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .semantics {
                                    contentDescription = actionDesc
                                    role = Role.Button
                                }
                                .clickable(onClick = onResumeTransfer),
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Refresh,
                            contentDescription = null,
                            tint = contentTint,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (canCancel && onCancelTransfer != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .semantics {
                                    contentDescription = "Cancel transfer"
                                    role = Role.Button
                                }
                                .clickable(onClick = onCancelTransfer),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                            tint = contentTint,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            if (showReasonLine) {
                Text(
                    text = cleanReason,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = contentTint.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
private fun ChatVideoBubbleContent(
    payload: ChatRichPayload,
    caption: String,
    textColor: Color,
    accentColor: Color = Color(0xFF00A884),
    isOutgoing: Boolean = true,
    errorMessage: String = "",
    isMediaReady: Boolean = true,
    onPauseTransfer: (() -> Unit)? = null,
    onCancelTransfer: (() -> Unit)? = null,
    onResumeTransfer: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onOpenViewer: () -> Unit = {},
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isPlaying by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var isPreparingVideo by remember { mutableStateOf(false) }
    var videoFile by remember { mutableStateOf<File?>(null) }

    DisposableEffect(payload.mediaId) {
        onDispose {
            runCatching { videoFile?.delete() }
        }
    }

    LaunchedEffect(isMediaReady) {
        if (!isMediaReady && isPlaying) {
            isPlaying = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(VIDEO_BUBBLE_SHAPE)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 190.dp, max = 250.dp)
                .background(Color.Black)
                .clip(VIDEO_BUBBLE_SHAPE)
                .combinedClickable(
                    enabled = !isMediaReady,
                    onClick = onOpenViewer,
                    onLongClick = onLongClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            val file = videoFile
            val canRenderVideoView = isMediaReady && isPlaying && file != null
            if (canRenderVideoView) {
                ActiveInlineVideoPlayer(
                    file = file,
                    initialDurationMs = payload.durationMs,
                    isMuted = isMuted,
                    onToggleMute = { isMuted = !isMuted },
                    onStopPlaying = { isPlaying = false },
                    onOpenViewer = onOpenViewer,
                    onLongClick = onLongClick,
                )
            } else {
                val hasThumb = payload.thumbnailBase64.isNotEmpty()
                val cachedThumb =
                    remember(payload.mediaId) {
                        ChatMediaBitmapCache.getCached(payload.mediaId, ChatMediaBitmapCache.BUBBLE_MAX_DIM_PX)
                    }
                val thumbBitmap by produceState<ImageBitmap?>(
                    initialValue = cachedThumb,
                    key1 = payload.mediaId,
                    key2 = hasThumb,
                ) {
                    if (value == null) {
                        value = withContext(Dispatchers.IO) {
                            ChatMediaBitmapCache.loadPayloadBitmap(
                                context = context,
                                payload = payload,
                                maxDimensionPx = ChatMediaBitmapCache.BUBBLE_MAX_DIM_PX,
                            )
                        }
                    }
                }
                if (thumbBitmap != null) {
                    Image(
                        bitmap = thumbBitmap!!,
                        contentDescription = "Video Thumbnail",
                        modifier = Modifier
                            .fillMaxSize()
                            .combinedClickable(onClick = onOpenViewer, onLongClick = onLongClick),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Videocam,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(56.dp)
                    )
                }

                if (isMediaReady) {
                    Surface(
                        onClick = {
                            if (isPreparingVideo) return@Surface
                            val existingFile = videoFile
                            if (existingFile?.exists() == true) {
                                isPlaying = true
                            } else {
                                isPreparingVideo = true
                                coroutineScope.launch {
                                    val exported =
                                        withContext(Dispatchers.IO) {
                                            ChatMediaStore.exportDecryptedToShareCache(
                                                context,
                                                payload.mediaId,
                                                payload.fileName.ifBlank { "video_${System.currentTimeMillis()}.mp4" },
                                            )
                                        }
                                    isPreparingVideo = false
                                    videoFile = exported
                                    if (exported?.exists() == true) {
                                        isPlaying = true
                                    } else {
                                        Toast.makeText(context, "Video file unavailable", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        },
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = CircleShape,
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isPreparingVideo) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(26.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Play Video",
                                    tint = Color.White,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                        }
                    }
                }

                if (payload.durationMs > 0L) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Videocam,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = ChatRichContentFormatter.formatAudioDuration(payload.durationMs),
                                style = TextStyle(fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Medium),
                            )
                        }
                    }
                }

                ChatTransferProgressOverlay(
                    payload = payload,
                    accentColor = accentColor,
                    isOutgoing = isOutgoing,
                    errorMessage = errorMessage,
                    compact = true,
                    onPauseTransfer = onPauseTransfer,
                    onCancelTransfer = onCancelTransfer,
                    onResumeTransfer = onResumeTransfer,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }

        if (caption.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = caption,
                style = TextStyle(fontSize = 14.sp, color = textColor),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ActiveInlineVideoPlayer(
    file: File,
    initialDurationMs: Long,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    onStopPlaying: () -> Unit,
    onOpenViewer: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    var isPrepared by remember(file.absolutePath) { mutableStateOf(false) }
    var currentPosMs by remember(file.absolutePath) { mutableLongStateOf(0L) }
    var durationMs by remember(file.absolutePath) { mutableLongStateOf(initialDurationMs) }
    var videoViewRef by remember(file.absolutePath) { mutableStateOf<android.widget.VideoView?>(null) }
    var mediaPlayerRef by remember(file.absolutePath) { mutableStateOf<android.media.MediaPlayer?>(null) }

    DisposableEffect(file.absolutePath) {
        onDispose {
            mediaPlayerRef = null
            runCatching { videoViewRef?.stopPlayback() }
        }
    }

    LaunchedEffect(isMuted, mediaPlayerRef) {
        val vol = if (isMuted) 0f else 1f
        runCatching { mediaPlayerRef?.setVolume(vol, vol) }
    }

    LaunchedEffect(isPrepared, videoViewRef) {
        if (isPrepared && videoViewRef != null) {
            while (isActive) {
                runCatching {
                    val pos = videoViewRef?.currentPosition?.toLong() ?: 0L
                    currentPosMs = pos.coerceAtLeast(0L)
                }
                delay(250)
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            android.widget.VideoView(ctx).apply {
                setVideoPath(file.absolutePath)
                setOnPreparedListener { mp ->
                    mediaPlayerRef = mp
                    isPrepared = true
                    if (durationMs <= 0L) {
                        durationMs = mp.duration.toLong().coerceAtLeast(0L)
                    }
                    mp.isLooping = true
                    val vol = if (isMuted) 0f else 1f
                    mp.setVolume(vol, vol)
                    start()
                }
                setOnErrorListener { _, _, _ ->
                    mediaPlayerRef = null
                    onStopPlaying()
                    onOpenViewer()
                    true
                }
                videoViewRef = this
            }
        },
        update = { vv -> videoViewRef = vv },
        modifier =
            Modifier
                .fillMaxSize()
                .combinedClickable(onClick = onOpenViewer, onLongClick = onLongClick),
    )

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.25f))
                .padding(8.dp),
    ) {
        ChatVideoPlaybackOverlay(
            isPlaying = true,
            isMuted = isMuted,
            currentPosMs = currentPosMs,
            durationMs = durationMs,
            onTogglePlay = {
                runCatching { videoViewRef?.pause() }
                onStopPlaying()
            },
            onToggleMute = onToggleMute,
            onSeek = { targetMs ->
                currentPosMs = targetMs
                videoViewRef?.seekTo(targetMs.toInt())
            },
            onOpenViewer = onOpenViewer,
        )
    }
}

@Composable
private fun ChatVideoPlaybackOverlay(
    isPlaying: Boolean,
    isMuted: Boolean,
    currentPosMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onToggleMute: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenViewer: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        IconButton(
            onClick = onTogglePlay,
            modifier =
                Modifier
                    .align(Alignment.Center)
                    .size(44.dp)
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape),
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Color.White,
                modifier = Modifier.size(28.dp),
            )
        }

        IconButton(
            onClick = onOpenViewer,
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .size(32.dp)
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape),
        ) {
            Icon(
                imageVector = Icons.Default.Fullscreen,
                contentDescription = "Full Screen",
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${ChatRichContentFormatter.formatAudioDuration(currentPosMs)} / ${ChatRichContentFormatter.formatAudioDuration(durationMs)}",
                    style = TextStyle(fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Medium),
                )
                IconButton(
                    onClick = onToggleMute,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                        contentDescription = "Mute Toggle",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (durationMs > 0L) {
                Slider(
                    value = (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { fraction ->
                        onSeek((fraction * durationMs).toLong())
                    },
                    colors =
                        SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color(0xFF00A884),
                            inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                        ),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(24.dp),
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ChatPhotoBubbleContent(
    payload: ChatRichPayload,
    caption: String,
    textColor: Color,
    metaColor: Color,
    accentColor: Color = Color(0xFF00A884),
    isOutgoing: Boolean = true,
    errorMessage: String = "",
    onPauseTransfer: (() -> Unit)? = null,
    onCancelTransfer: (() -> Unit)? = null,
    onResumeTransfer: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onOpenViewer: () -> Unit,
) {
    val context = LocalContext.current
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val initialBitmap =
        remember(payload.mediaId) {
            ChatMediaBitmapCache.getCached(payload.mediaId, ChatMediaBitmapCache.BUBBLE_MAX_DIM_PX)
        }
    val previewBitmap by produceState<ImageBitmap?>(
        initialValue = initialBitmap,
        key1 = payload.mediaId,
        key2 = hasThumb,
    ) {
        if (value == null) {
            value =
                withContext(Dispatchers.IO) {
                    ChatMediaBitmapCache.loadPayloadBitmap(
                        context = context,
                        payload = payload,
                        maxDimensionPx = ChatMediaBitmapCache.BUBBLE_MAX_DIM_PX,
                    )
                }
        }
    }

    val isAnimatedCandidate = remember(payload.mediaId, payload.mimeType) { ChatMediaBitmapCache.isAnimatedCandidate(payload) }
    val animatedDrawable by produceState<Drawable?>(
        initialValue = null,
        key1 = payload.mediaId,
        key2 = isAnimatedCandidate,
    ) {
        value =
            if (isAnimatedCandidate) {
                withContext(Dispatchers.IO) {
                    ChatMediaBitmapCache.loadAnimatedDrawable(context, payload)
                }
            } else {
                null
            }
    }

    val aspect =
        if (payload.width > 0 && payload.height > 0) {
            (payload.width.toFloat() / payload.height.toFloat()).coerceIn(0.65f, 1.8f)
        } else {
            4f / 3f
        }
    val isStickerOrGif =
        payload.mimeType.equals("image/webp", ignoreCase = true) ||
            payload.mimeType.equals("image/png", ignoreCase = true) ||
            payload.mimeType.equals("image/gif", ignoreCase = true)

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .heightIn(max = 260.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isStickerOrGif && (previewBitmap != null || animatedDrawable != null)) {
                            Color.Transparent
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    )
                    .combinedClickable(onClick = onOpenViewer, onLongClick = onLongClick),
            contentAlignment = Alignment.Center,
        ) {
            if (animatedDrawable != null) {
                ChatAnimatedMediaDrawableView(
                    drawable = animatedDrawable!!,
                    contentDescription = "Photo attachment",
                    scaleType = ImageView.ScaleType.CENTER_CROP,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap!!,
                    contentDescription = "Photo attachment",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = metaColor,
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        text = ChatRichContentFormatter.formatByteSize(payload.sizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = metaColor,
                    )
                }
            }
            ChatTransferProgressOverlay(
                payload = payload,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                errorMessage = errorMessage,
                compact = true,
                onPauseTransfer = onPauseTransfer,
                onCancelTransfer = onCancelTransfer,
                onResumeTransfer = onResumeTransfer,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
        if (caption.isNotBlank()) {
            Text(
                text = caption,
                style = MaterialTheme.typography.bodyMedium,
                color = textColor,
            )
        }
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
private fun ChatFileBubbleContent(
    payload: ChatRichPayload,
    caption: String,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    errorMessage: String = "",
    onPauseTransfer: (() -> Unit)? = null,
    onCancelTransfer: (() -> Unit)? = null,
    onResumeTransfer: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onOpenFile: () -> Unit,
) {
    val context = LocalContext.current
    val isPdf = remember(payload.mimeType, payload.fileName) { ChatAttachmentHelper.isPdfAttachment(payload) }
    val isApk = remember(payload.mimeType, payload.fileName) { ChatAttachmentHelper.isApkAttachment(payload) }
    val isAudio = remember(payload.mimeType, payload.fileName) { ChatAttachmentHelper.isAudioAttachment(payload) }
    val isImage = remember(payload.mimeType, payload.fileName) { ChatAttachmentHelper.isImageAttachment(payload) }
    val initialPdfPreview =
        remember(payload.mediaId, isPdf) {
            if (isPdf) {
                ChatMediaBitmapCache.getCached(payload.mediaId, ChatMediaBitmapCache.THUMB_MAX_DIM_PX)
            } else {
                null
            }
        }
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val pdfPreviewBitmap by produceState<ImageBitmap?>(
        initialValue = initialPdfPreview,
        key1 = payload.mediaId,
        key2 = hasThumb,
        key3 = isPdf,
    ) {
        if (!isPdf) {
            value = null
        } else if (value == null) {
            value =
                withContext(Dispatchers.IO) {
                    val decodedThumb =
                        payload.thumbnailBase64.takeIf { it.isNotBlank() }?.let { b64 ->
                            runCatching {
                                val bytes = Base64.getDecoder().decode(b64)
                                ChatMediaBitmapCache.decodeSampledBitmap(
                                    bytes,
                                    ChatMediaBitmapCache.THUMB_MAX_DIM_PX,
                                )
                            }.getOrNull()
                        }
                    val rendered =
                        decodedThumb
                            ?: ChatAttachmentHelper
                                .renderPdfFirstPageBitmap(context, payload.mediaId)
                                ?.asImageBitmap()
                    if (rendered != null && payload.mediaId.isNotBlank()) {
                        ChatMediaBitmapCache.cacheBitmap(
                            payload.mediaId,
                            ChatMediaBitmapCache.THUMB_MAX_DIM_PX,
                            rendered,
                        )
                    }
                    rendered
                }
        }
    }

    val ext =
        payload.fileName
            .substringAfterLast('.', "")
            .uppercase(Locale.ROOT)
            .take(5)
            .ifBlank { if (isPdf) "PDF" else "FILE" }
    val cardBg =
        if (isOutgoing) {
            MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.24f else 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        }
    val metaLabel =
        buildString {
            append(ext)
            append(" • ")
            append(ChatRichContentFormatter.formatByteSize(payload.sizeBytes))
            if (isPdf && payload.pageCount > 0) {
                append(" • ")
                append(payload.pageCount)
                append(if (payload.pageCount == 1) " page" else " pages")
            }
        }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = cardBg,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .combinedClickable(onClick = onOpenFile, onLongClick = onLongClick),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isPdf) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(124.dp)
                                .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (pdfPreviewBitmap != null) {
                            Image(
                                bitmap = pdfPreviewBitmap!!,
                                contentDescription = "PDF preview",
                                contentScale = ContentScale.Crop,
                                alignment = Alignment.TopCenter,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PictureAsPdf,
                                    contentDescription = null,
                                    tint = Color(0xFFDC2626),
                                    modifier = Modifier.size(34.dp),
                                )
                                Text(
                                    text = "PDF Preview",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF4B5563),
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color.Black.copy(alpha = 0.62f),
                            modifier =
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp),
                        ) {
                            Text(
                                text =
                                    if (payload.pageCount > 0) {
                                        "${payload.pageCount} ${if (payload.pageCount == 1) "page" else "pages"}"
                                    } else {
                                        "PDF"
                                    },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = metaColor.copy(alpha = 0.2f))
                }
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val iconTint =
                        when {
                            isPdf -> Color(0xFFDC2626)
                            isApk -> Color(0xFF16A34A)
                            else -> accentColor
                        }
                    val fileExtLower = payload.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    val isArchive = fileExtLower in setOf("zip", "rar", "7z", "tar", "gz")
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = iconTint.copy(alpha = 0.16f),
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector =
                                    when {
                                        isPdf -> Icons.Default.PictureAsPdf
                                        isApk -> Icons.Default.Android
                                        isAudio -> Icons.Default.AudioFile
                                        isImage -> Icons.Default.PhotoLibrary
                                        isArchive -> Icons.Default.FolderZip
                                        else -> Icons.AutoMirrored.Filled.InsertDriveFile
                                    },
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = payload.fileName.ifBlank { "Attachment" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = textColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = metaLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = metaColor,
                        )
                    }
                }
                val hasFileTransferOverlay =
                    ChatTransferState.isActiveTransfer(payload) ||
                        ChatTransferState.isPaused(payload) ||
                        ChatTransferState.isCancelledOrFailed(payload)
                if (hasFileTransferOverlay) {
                    val iconTint = if (isPdf) Color(0xFFDC2626) else accentColor
                    ChatTransferProgressOverlay(
                        payload = payload,
                        accentColor = iconTint,
                        isOutgoing = isOutgoing,
                        errorMessage = errorMessage,
                        compact = false,
                        onPauseTransfer = onPauseTransfer,
                        onCancelTransfer = onCancelTransfer,
                        onResumeTransfer = onResumeTransfer,
                        modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                    )
                }
            }
        }
        if (caption.isNotBlank()) {
            Text(
                text = caption,
                style = MaterialTheme.typography.bodyMedium,
                color = textColor,
            )
        }
    }
}

@Composable
private fun ChatContactBubbleContent(
    payload: ChatRichPayload,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    onSaveContact: () -> Unit,
) {
    val cardBg =
        if (isOutgoing) {
            MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.24f else 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        }
    val initial = payload.displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = cardBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = accentColor.copy(alpha = 0.18f),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = initial,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = payload.displayName.ifBlank { "Contact" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (payload.organization.isNotBlank()) {
                        Text(
                            text = payload.organization,
                            style = MaterialTheme.typography.labelSmall,
                            color = metaColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            payload.phones.forEach { phone ->
                Text(
                    text = if (phone.label.isNotBlank()) "${phone.label}: ${phone.value}" else phone.value,
                    style = MaterialTheme.typography.bodySmall,
                    color = textColor,
                )
            }
            payload.emails.forEach { email ->
                Text(
                    text = email.value,
                    style = MaterialTheme.typography.bodySmall,
                    color = metaColor,
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = metaColor.copy(alpha = 0.25f))
            TextButton(
                onClick = onSaveContact,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.align(Alignment.End),
            ) {
                Icon(
                    imageVector = Icons.Default.PersonAdd,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Save Contact", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
private fun ChatLocationBubbleContent(
    payload: ChatRichPayload,
    caption: String,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    liveSession: ChatLiveLocationSession? = null,
    styleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    markerTitle: String = if (isOutgoing) "You" else "",
    markerAvatarUri: String = "",
    markerPeerId: String = "",
    onLongClick: (() -> Unit)? = null,
    onStopLiveSharing: (() -> Unit)? = null,
    onOpenMaps: () -> Unit,
) {
    val cardBg =
        if (isOutgoing) {
            MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.24f else 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        }
    val effectiveLat = liveSession?.latitude?.takeIf { it != 0.0 } ?: payload.latitude
    val effectiveLng = liveSession?.longitude?.takeIf { it != 0.0 } ?: payload.longitude
    val effectiveAccuracy = liveSession?.accuracyMeters ?: payload.accuracyMeters
    val isLiveMessage = payload.liveSessionId.isNotBlank() || liveSession != null
    val effectiveMode = liveSession?.mode?.ifBlank { payload.liveMode } ?: payload.liveMode
    val effectiveExpiresAtMs = liveSession?.expiresAtMs?.takeIf { it > 0L } ?: payload.liveExpiresAtMs
    val isLiveActive =
        liveSession?.isEffectivelyActive()
            ?: (
                payload.isLiveActive &&
                    (effectiveMode != LiveLocationMode.TIMED || effectiveExpiresAtMs == 0L || System.currentTimeMillis() < effectiveExpiresAtMs)
            )
    val coords = ChatRichContentFormatter.formatCoordinates(effectiveLat, effectiveLng)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = cardBg,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .combinedClickable(onClick = onOpenMaps, onLongClick = onLongClick),
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (effectiveLat != 0.0 || effectiveLng != 0.0) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(136.dp)
                                .clip(RoundedCornerShape(8.dp)),
                    ) {
                        MapLibreLocationView(
                            latitude = effectiveLat,
                            longitude = effectiveLng,
                            accuracyMeters = effectiveAccuracy,
                            styleConfig = styleConfig,
                            interactive = false,
                            followTarget = true,
                            isLiveActive = isLiveActive,
                            markerTitle = markerTitle,
                            markerAvatarUri = markerAvatarUri,
                            markerPeerId = markerPeerId,
                            onMapClick = onOpenMaps,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val iconBgColor =
                        if (isLiveMessage && !isLiveActive) {
                            metaColor.copy(alpha = 0.14f)
                        } else {
                            accentColor.copy(alpha = 0.16f)
                        }
                    val iconTintColor =
                        if (isLiveMessage && !isLiveActive) metaColor else accentColor
                    Surface(
                        shape = CircleShape,
                        color = iconBgColor,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isLiveMessage) Icons.Default.LocationOn else Icons.Default.Place,
                                contentDescription = null,
                                tint = iconTintColor,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = payload.label.ifBlank { if (isLiveMessage) "Live Location" else "Shared Location" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitleText =
                            payload.address.takeIf { it.isNotBlank() && it != payload.label }
                                ?: if (isLiveMessage) {
                                    when {
                                        !isLiveActive -> "Location sharing ended"
                                        payload.isApproximate || liveSession?.isApproximate == true -> "Approximate (~1 km)"
                                        else -> "Live GPS"
                                    }
                                } else {
                                    coords
                                }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = metaColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (isLiveMessage) {
                        val badge =
                            formatLiveBadgeText(
                                mode = effectiveMode,
                                isLiveActive = isLiveActive,
                                expiresAtMs = effectiveExpiresAtMs,
                            )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color =
                                if (isLiveActive) {
                                    accentColor.copy(alpha = 0.18f)
                                } else {
                                    metaColor.copy(alpha = 0.14f)
                                },
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isLiveActive) accentColor else metaColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                if (payload.address.isNotBlank() && payload.address != payload.label) {
                    Text(
                        text = payload.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = metaColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (effectiveAccuracy > 0f) {
                    Text(
                        text =
                            if (payload.isApproximate || liveSession?.isApproximate == true) {
                                "Approximate (~1 km)"
                            } else {
                                "Accuracy ±${effectiveAccuracy.toInt()}m"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = metaColor,
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = metaColor.copy(alpha = 0.25f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val showStopButton =
                        isLiveMessage && isOutgoing && isLiveActive && onStopLiveSharing != null
                    if (showStopButton) {
                        TextButton(
                            onClick = onStopLiveSharing,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.testTag("live_location_bubble_stop"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Stop",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                    Text(
                        text =
                            when {
                                isLiveMessage && isLiveActive -> "View live map"
                                isLiveMessage -> "View on map"
                                else -> "Open in Maps"
                            },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isLiveMessage && !isLiveActive) metaColor else accentColor,
                    )
                }
            }
        }
        if (caption.isNotBlank()) {
            Text(
                text = caption,
                style = MaterialTheme.typography.bodyMedium,
                color = textColor,
            )
        }
    }
}
