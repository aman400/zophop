package dev.zophop.ui.chats.composer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.chat.composer.ChatComposerState
import dev.zophop.core.ui.chat.composer.ChatComposerStyle
import dev.zophop.core.ui.chat.composer.ComposerCapability
import dev.zophop.core.ui.chat.composer.ComposerModePlugin
import dev.zophop.core.ui.chat.composer.ComposerPrimaryAction
import dev.zophop.ui.chats.ChatAudioPlayerController
import dev.zophop.ui.chats.ChatAudioRecorder
import dev.zophop.ui.chats.ChatVoiceLockedComposerBarHost
import dev.zophop.ui.chats.ChatVoiceRecordingHoldBarHost
import dev.zophop.ui.chats.ChatWindowPalette
import dev.zophop.ui.chats.VoiceRecordUiMode

@Immutable
internal data class VoiceComposerBindings(
    val mode: VoiceRecordUiMode,
    val hasPausedPreview: Boolean,
    val audioRecorder: ChatAudioRecorder,
    val audioPlayerController: ChatAudioPlayerController,
    val onStartRecording: () -> Boolean,
    val onCancelRecording: () -> Unit,
    val onLockRecording: () -> Unit,
    val onReleaseRecording: () -> Unit,
    val onClickLockRecording: () -> Unit,
    val onDeleteLockedRecording: () -> Unit,
    val onToggleLockedPauseResume: () -> Unit,
    val onToggleDraftPreview: () -> Unit,
    val onSeekDraftPreview: (Float) -> Unit,
    val onSendLockedRecording: () -> Unit,
)

internal class VoiceComposerModePlugin(
    private val bindings: VoiceComposerBindings,
    private val palette: ChatWindowPalette,
) : ComposerModePlugin {
    override val id: String = "voice_locked"
    override val requiredCapability: ComposerCapability = ComposerCapability.VOICE_RECORDING
    override val priority: Int = 100

    override fun isActive(state: ChatComposerState): Boolean = bindings.mode == VoiceRecordUiMode.LOCKED

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        ChatVoiceLockedComposerBarHost(
            snapshotFlow = bindings.audioRecorder.snapshot,
            playbackStateFlow = bindings.audioPlayerController.playbackState,
            hasPausedPreview = bindings.hasPausedPreview,
            fieldBgColor = style.fieldBg,
            accentColor = style.accentColor,
            onAccentColor = style.onAccentColor,
            textColor = style.textColor,
            metaColor = style.metaColor,
            onDeleteRecording = bindings.onDeleteLockedRecording,
            onTogglePauseResume = bindings.onToggleLockedPauseResume,
            onToggleDraftPreview = bindings.onToggleDraftPreview,
            onSeekDraftPreview = bindings.onSeekDraftPreview,
            onSendRecording = bindings.onSendLockedRecording,
            modifier = modifier,
        )
    }

    @Composable
    override fun Overlay(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        if (bindings.mode == VoiceRecordUiMode.HOLD_RECORDING) {
            ChatVoiceRecordingHoldBarHost(
                palette = palette,
                snapshotFlow = bindings.audioRecorder.snapshot,
                cancelFractionState = state.holdCancelFraction,
                lockFractionState = state.holdLockFraction,
                modifier = modifier,
            )
        }
    }
}

internal class MicPrimaryAction(
    private val bindings: VoiceComposerBindings,
) : ComposerPrimaryAction {
    override val id: String = "mic_action"
    override val transitionKey: String = "mic"
    override val requiredCapability: ComposerCapability = ComposerCapability.VOICE_RECORDING
    override val priority: Int = 100

    override fun isActive(state: ChatComposerState): Boolean = state.draft.isBlank && !state.isEditing

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        ChatComposerMicButton(
            containerColor = style.accentColor,
            onAccentColor = style.onAccentColor,
            scale = 1f,
            isHoldRecording = bindings.mode == VoiceRecordUiMode.HOLD_RECORDING,
            onStartVoiceRecording = bindings.onStartRecording,
            onHoldDragProgress = { cancelFrac, lockFrac ->
                state.holdCancelFraction.floatValue = cancelFrac
                state.holdLockFraction.floatValue = lockFrac
            },
            onCancelVoiceRecording = {
                state.resetHoldProgress()
                bindings.onCancelRecording()
            },
            onLockVoiceRecording = {
                state.resetHoldProgress()
                bindings.onLockRecording()
            },
            onReleaseVoiceRecording = {
                state.resetHoldProgress()
                bindings.onReleaseRecording()
            },
            onClickLockVoiceRecording = bindings.onClickLockRecording,
            modifier = modifier,
        )
    }
}

@Composable
internal fun ChatComposerMicButton(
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
    modifier: Modifier = Modifier,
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
            modifier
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
