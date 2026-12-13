package dev.zophop.ui.chats

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

@Composable
internal fun ChatVoiceLifecycleEffect(
    voiceRecordMode: VoiceRecordUiMode,
    snapshotFlow: StateFlow<AudioRecordingSnapshot>,
    onPauseAudioPlayback: () -> Unit,
    onPauseLockedRecording: () -> Unit,
    onCancelHoldRecording: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestMode by rememberUpdatedState(voiceRecordMode)
    val latestSnapshotFlow by rememberUpdatedState(snapshotFlow)
    val latestPausePlayback by rememberUpdatedState(onPauseAudioPlayback)
    val latestPauseLocked by rememberUpdatedState(onPauseLockedRecording)
    val latestCancelHold by rememberUpdatedState(onCancelHoldRecording)

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> latestPausePlayback()
                    Lifecycle.Event.ON_STOP -> {
                        latestPausePlayback()
                        if (latestMode == VoiceRecordUiMode.HOLD_RECORDING) {
                            latestCancelHold()
                        } else if (latestMode == VoiceRecordUiMode.LOCKED && !latestSnapshotFlow.value.isPaused) {
                            latestPauseLocked()
                        }
                    }
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
internal fun ChatVoiceRecordingHoldBarHost(
    palette: ChatWindowPalette,
    snapshotFlow: StateFlow<AudioRecordingSnapshot>,
    cancelFractionState: State<Float>,
    lockFractionState: State<Float>,
    modifier: Modifier = Modifier,
) {
    val snapshot by snapshotFlow.collectAsState()
    ChatVoiceRecordingHoldBar(
        palette = palette,
        snapshot = snapshot,
        cancelFraction = cancelFractionState.value,
        lockFraction = lockFractionState.value,
        modifier = modifier,
    )
}

@Composable
internal fun ChatVoiceRecordingHoldBar(
    palette: ChatWindowPalette,
    snapshot: AudioRecordingSnapshot,
    cancelFraction: Float,
    lockFraction: Float,
    modifier: Modifier = Modifier,
) {
    val pulseTransition = rememberInfiniteTransition(label = "VoiceHoldPulse")
    val dotAlpha by
        pulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(550), RepeatMode.Reverse),
            label = "VoiceDotAlpha",
        )
    val micHaloScale by
        pulseTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.18f,
            animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
            label = "VoiceMicHalo",
        )
    val timerText = ChatAudioPlayerController.formatPlaybackClock(snapshot.elapsedMs)
    val slideOffsetPx = -(cancelFraction * 36f).roundToInt()

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag("chat_voice_hold_bar"),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f)),
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 6.dp, bottom = 68.dp)
                    .offset { IntOffset(0, -(lockFraction * 12f).roundToInt()) }
                    .testTag("chat_voice_lock_pill"),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(
                    imageVector = if (lockFraction >= 0.7f) Icons.Default.Lock else Icons.Default.LockOpen,
                    contentDescription = "Slide up to lock recording",
                    tint = if (lockFraction >= 0.5f) palette.accent else palette.incomingMeta,
                    modifier = Modifier.size(18.dp),
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = null,
                    tint = palette.incomingMeta.copy(alpha = (1f - lockFraction * 0.4f).coerceIn(0.3f, 1f)),
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = palette.composerFieldBg,
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                tonalElevation = 2.dp,
                shadowElevation = 2.dp,
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(10.dp)
                                    .graphicsLayer { alpha = dotAlpha }
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error),
                        )
                        Text(
                            text = timerText,
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.incomingText,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .offset { IntOffset(slideOffsetPx, 0) }
                                .graphicsLayer {
                                    alpha = (1f - cancelFraction * 0.65f).coerceIn(0.25f, 1f)
                                },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = null,
                            tint =
                                if (cancelFraction > 0.55f) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    palette.incomingMeta
                                },
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Slide to cancel",
                            style = MaterialTheme.typography.bodyMedium,
                            color =
                                if (cancelFraction > 0.55f) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    palette.incomingMeta
                                },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(56.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(54.dp)
                            .graphicsLayer {
                                scaleX = micHaloScale
                                scaleY = micHaloScale
                            }
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.22f)),
                )
                Surface(
                    shape = CircleShape,
                    color = palette.accent,
                    shadowElevation = 4.dp,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Recording audio",
                            tint = palette.onAccent,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
internal fun ChatVoiceLockedComposerBarHost(
    snapshotFlow: StateFlow<AudioRecordingSnapshot>,
    playbackStateFlow: StateFlow<AudioPlaybackState>,
    hasPausedPreview: Boolean,
    onDeleteRecording: () -> Unit,
    onTogglePauseResume: () -> Unit,
    onToggleDraftPreview: () -> Unit,
    onSeekDraftPreview: (Float) -> Unit,
    onSendRecording: () -> Unit,
    modifier: Modifier = Modifier,
    fieldBgColor: Color = MaterialTheme.colorScheme.surface,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onAccentColor: Color = MaterialTheme.colorScheme.onPrimary,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    metaColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val snapshot by snapshotFlow.collectAsState()
    val emptyPlaybackFlow = remember { MutableStateFlow(AudioPlaybackState()) }
    val playbackState by remember(playbackStateFlow, emptyPlaybackFlow, snapshot.isPaused, hasPausedPreview) {
        if (snapshot.isPaused && hasPausedPreview) {
            playbackStateFlow
        } else {
            emptyPlaybackFlow
        }
    }.collectAsState()

    ChatVoiceLockedComposerBar(
        snapshot = snapshot,
        playbackState = playbackState,
        hasPausedPreview = hasPausedPreview,
        onDeleteRecording = onDeleteRecording,
        onTogglePauseResume = onTogglePauseResume,
        onToggleDraftPreview = onToggleDraftPreview,
        onSeekDraftPreview = onSeekDraftPreview,
        onSendRecording = onSendRecording,
        modifier = modifier,
        fieldBgColor = fieldBgColor,
        accentColor = accentColor,
        onAccentColor = onAccentColor,
        textColor = textColor,
        metaColor = metaColor,
    )
}

@Suppress("LongParameterList")
@Composable
fun ChatVoiceLockedComposerBar(
    snapshot: AudioRecordingSnapshot,
    playbackState: AudioPlaybackState,
    hasPausedPreview: Boolean,
    onDeleteRecording: () -> Unit,
    onTogglePauseResume: () -> Unit,
    onToggleDraftPreview: () -> Unit,
    onSeekDraftPreview: (Float) -> Unit,
    onSendRecording: () -> Unit,
    modifier: Modifier = Modifier,
    fieldBgColor: Color = MaterialTheme.colorScheme.surface,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onAccentColor: Color = MaterialTheme.colorScheme.onPrimary,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    metaColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val isPreviewActive =
        hasPausedPreview &&
            snapshot.isPaused &&
            playbackState.activeMediaId == ChatAudioPlayerController.DRAFT_PREVIEW_MEDIA_ID
    val isPreviewPlaying = isPreviewActive && playbackState.isPlaying
    val previewDuration =
        if (isPreviewActive && playbackState.durationMs > 0L) {
            playbackState.durationMs
        } else {
            snapshot.elapsedMs
        }
    val previewFraction =
        if (isPreviewActive && previewDuration > 0L) {
            (playbackState.positionMs.toFloat() / previewDuration.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
    val displayTimeMs =
        if (isPreviewActive && (isPreviewPlaying || playbackState.positionMs > 0L)) {
            playbackState.positionMs
        } else {
            snapshot.elapsedMs
        }

    val pulseTransition = rememberInfiniteTransition(label = "LockedPulse")
    val dotAlpha by
        pulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
            label = "LockedDotAlpha",
        )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = fieldBgColor,
        border = BorderStroke(0.6.dp, accentColor.copy(alpha = 0.35f)),
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag("chat_voice_locked_bar"),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (snapshot.isPaused && hasPausedPreview) {
                    IconButton(
                        onClick = onToggleDraftPreview,
                        modifier =
                            Modifier
                                .size(34.dp)
                                .testTag("voice_locked_preview_play"),
                    ) {
                        Icon(
                            imageVector = if (isPreviewPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPreviewPlaying) "Pause preview" else "Play preview",
                            tint = accentColor,
                        )
                    }
                } else {
                    Box(
                        modifier =
                            Modifier
                                .size(10.dp)
                                .graphicsLayer {
                                    alpha = if (snapshot.isPaused) 0.45f else dotAlpha
                                }
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error),
                    )
                }

                Text(
                    text = ChatAudioPlayerController.formatPlaybackClock(displayTimeMs),
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                )

                val bars =
                    if (snapshot.liveAmplitudes.isNotEmpty()) {
                        snapshot.liveAmplitudes
                    } else {
                        DEFAULT_WAVEFORM_PLACEHOLDER
                    }
                ChatVoiceWaveformBars(
                    samples = bars,
                    progressFraction = if (snapshot.isPaused) previewFraction else 1f,
                    activeColor = accentColor,
                    inactiveColor = metaColor.copy(alpha = 0.28f),
                    onSeekFraction =
                        if (snapshot.isPaused && isPreviewActive) {
                            onSeekDraftPreview
                        } else {
                            null
                        },
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(28.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onDeleteRecording,
                    modifier =
                        Modifier
                            .size(42.dp)
                            .testTag("voice_locked_delete"),
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete voice recording",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }

                IconButton(
                    onClick = onTogglePauseResume,
                    modifier =
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .testTag("voice_locked_pause_resume"),
                ) {
                    Icon(
                        imageVector = if (snapshot.isPaused) Icons.Default.Mic else Icons.Default.Pause,
                        contentDescription = if (snapshot.isPaused) "Resume recording" else "Pause recording",
                        tint = if (snapshot.isPaused) MaterialTheme.colorScheme.error else accentColor,
                    )
                }

                FilledIconButton(
                    onClick = onSendRecording,
                    colors =
                        IconButtonDefaults.filledIconButtonColors(
                            containerColor = accentColor,
                            contentColor = onAccentColor,
                        ),
                    modifier =
                        Modifier
                            .size(44.dp)
                            .testTag("voice_locked_send"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send voice message",
                    )
                }
            }
        }
    }
}

@Composable
internal fun ChatVoiceWaveformBars(
    samples: List<Int>,
    progressFraction: Float,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
    onSeekFraction: ((Float) -> Unit)? = null,
) {
    val bars = samples.ifEmpty { DEFAULT_WAVEFORM_PLACEHOLDER }
    val clampedProgress = progressFraction.coerceIn(0f, 1f)
    val latestOnSeek by rememberUpdatedState(onSeekFraction)

    val seekModifier =
        if (onSeekFraction != null) {
            Modifier
                .pointerInput(bars.size) {
                    detectTapGestures { offset ->
                        if (size.width > 0) {
                            latestOnSeek?.invoke((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
                .pointerInput(bars.size) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        if (size.width > 0) {
                            latestOnSeek?.invoke((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
        } else {
            Modifier
        }

    Canvas(modifier = modifier.then(seekModifier)) {
        val count = bars.size.coerceAtLeast(1)
        val slotWidth = size.width / count.toFloat()
        val barWidth = (slotWidth * 0.56f).coerceIn(2.dp.toPx(), 4.5.dp.toPx())
        val cornerRadius = barWidth / 2f
        val minBarHeight = 4.dp.toPx()
        val maxBarHeight = size.height.coerceAtLeast(minBarHeight)

        for (i in 0 until count) {
            val amplitude = bars[i].coerceIn(8, 100) / 100f
            val barHeight = (minBarHeight + (maxBarHeight - minBarHeight) * amplitude)
            val x = i * slotWidth + (slotWidth - barWidth) / 2f
            val y = (size.height - barHeight) / 2f
            val barFraction = (i + 0.5f) / count.toFloat()
            val color = if (barFraction <= clampedProgress) activeColor else inactiveColor
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(cornerRadius, cornerRadius),
            )
        }
    }
}

private val DEFAULT_WAVEFORM_PLACEHOLDER =
    listOf(18, 28, 42, 24, 58, 72, 38, 26, 64, 48, 30, 52, 76, 40, 22, 46, 62, 34, 24, 38, 28, 18)
