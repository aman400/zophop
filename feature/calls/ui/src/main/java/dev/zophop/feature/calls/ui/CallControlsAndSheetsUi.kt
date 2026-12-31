package dev.zophop.feature.calls.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.zophop.feature.calls.domain.CallAudioDevice
import dev.zophop.feature.calls.domain.CallAudioRoute
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun PermissionWarningCard(
    message: String,
    onGrant: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f, fill = false),
            )
            Button(
                onClick = onGrant,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
            ) {
                Text("Grant")
            }
        }
    }
}

@Composable
internal fun CallTopHeader(
    state: CallSessionState,
    onMinimize: () -> Unit,
    darkOverlayStyle: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(onClick = onMinimize) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Minimize call",
                tint = if (darkOverlayStyle) Color.White else MaterialTheme.colorScheme.onSurface,
            )
        }

        Surface(
            shape = RoundedCornerShape(50),
            color =
                if (darkOverlayStyle) {
                    Color.Black.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = if (darkOverlayStyle) WhatsAppAcceptGreen else MaterialTheme.colorScheme.primary,
                )
                val label =
                    buildString {
                        append("End-to-End Encrypted")
                        state.transportMode?.let { mode ->
                            append(" • ")
                            append(mode.label)
                        }
                    }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (darkOverlayStyle) Color.White else MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Spacer(modifier = Modifier.size(48.dp))
    }
}

@Composable
internal fun RemotePeerMediaStatusPills(
    state: CallSessionState,
    darkOverlayStyle: Boolean,
    modifier: Modifier = Modifier,
) {
    if (state.phase != CallPhase.ACTIVE) return
    val showSpeaking = state.isRemoteSpeaking && !state.isRemoteMuted
    val showAudioMuted = state.isRemoteMuted
    val showVideoMuted = state.isVideoCall && !state.isRemoteVideoEnabled
    if (!showSpeaking && !showAudioMuted && !showVideoMuted) return

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showSpeaking) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = WhatsAppAcceptGreen.copy(alpha = 0.22f),
                border = BorderStroke(1.dp, WhatsAppAcceptGreen.copy(alpha = 0.7f)),
                modifier = Modifier.testTag("call_remote_speaking_indicator"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Remote peer speaking",
                        tint = if (darkOverlayStyle) Color.White else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Speaking",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (darkOverlayStyle) Color.White else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (showAudioMuted) {
            val containerColor =
                if (darkOverlayStyle) {
                    Color.Black.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                }
            val contentColor =
                if (darkOverlayStyle) {
                    Color(0xFFFF8A80)
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = containerColor,
                border = BorderStroke(1.dp, contentColor.copy(alpha = 0.4f)),
                modifier = Modifier.testTag("call_remote_muted_indicator"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.MicOff,
                        contentDescription = "Remote audio muted",
                        tint = contentColor,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Muted",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor,
                    )
                }
            }
        }
        if (showVideoMuted) {
            val containerColor =
                if (darkOverlayStyle) {
                    Color.Black.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            val contentColor =
                if (darkOverlayStyle) {
                    Color.White.copy(alpha = 0.9f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = containerColor,
                border = BorderStroke(1.dp, contentColor.copy(alpha = 0.3f)),
                modifier = Modifier.testTag("call_remote_video_muted_indicator"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.VideocamOff,
                        contentDescription = "Remote video off",
                        tint = contentColor,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Video off",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor,
                    )
                }
            }
        }
    }
}

@Composable
internal fun CallAvatarWithPulse(
    peerName: String,
    avatarUri: String = "",
    isPulsing: Boolean,
    isSpeaking: Boolean = false,
) {
    val context = LocalContext.current
    val avatarBitmap by produceState<ImageBitmap?>(initialValue = null, avatarUri) {
        value =
            if (avatarUri.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    dev.zophop.data.PeerProfileImageStore.loadBitmap(context, avatarUri, maxDimPx = 256)?.asImageBitmap()
                }
            } else {
                null
            }
    }
    val initials = remember(peerName) { computePeerInitials(peerName) }
    val pulseTransition = rememberInfiniteTransition(label = "CallRingPulse")
    val animateRings = isPulsing || isSpeaking
    val pulseScale1State =
        pulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = if (animateRings) 1.34f else 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(if (isSpeaking && !isPulsing) 650 else 1100),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "CallPulseScale1",
        )
    val pulseScale2State =
        pulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = if (animateRings) 1.18f else 1.05f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(if (isSpeaking && !isPulsing) 650 else 1100, delayMillis = 220),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "CallPulseScale2",
        )
    val ringColor =
        if (isSpeaking && !isPulsing) {
            WhatsAppAcceptGreen
        } else {
            MaterialTheme.colorScheme.primary
        }

    Box(
        modifier = Modifier.size(168.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (animateRings) {
            Box(
                modifier =
                    Modifier
                        .size(124.dp)
                        .graphicsLayer {
                            val s = pulseScale1State.value
                            scaleX = s
                            scaleY = s
                        }
                        .clip(CircleShape)
                        .background(ringColor.copy(alpha = if (isSpeaking && !isPulsing) 0.18f else 0.12f)),
            )
            Box(
                modifier =
                    Modifier
                        .size(124.dp)
                        .graphicsLayer {
                            val s = pulseScale2State.value
                            scaleX = s
                            scaleY = s
                        }
                        .clip(CircleShape)
                        .background(ringColor.copy(alpha = if (isSpeaking && !isPulsing) 0.32f else 0.22f)),
            )
        }
        Box(
            modifier =
                Modifier
                    .size(116.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            val currentAvatar = avatarBitmap
            if (currentAvatar != null) {
                Image(
                    bitmap = currentAvatar,
                    contentDescription = peerName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
internal fun SwipeUpCallButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    containerColor: Color,
    contentColor: Color = Color.White,
    testTag: String,
    onClick: () -> Unit,
    onSwipeUp: () -> Unit,
    labelColor: Color,
) {
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val dragY = remember { Animatable(0f) }
    val density = LocalDensity.current
    val triggerThresholdPx = with(density) { -36.dp.toPx() }
    val maxDragPx = with(density) { -96.dp.toPx() }
    var triggeredHaptic by remember { mutableStateOf(false) }

    val chevronTransition = rememberInfiniteTransition(label = "SwipeUpChevron")
    val chevronOffsetYState =
        chevronTransition.animateFloat(
            initialValue = 0f,
            targetValue = -8f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(850),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "ChevronBob",
        )
    val chevronAlphaState =
        chevronTransition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1.0f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(850),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "ChevronAlpha",
        )

    val isDragThresholdMet by remember(triggerThresholdPx) {
        androidx.compose.runtime.derivedStateOf { dragY.value <= triggerThresholdPx }
    }
    val buttonScaleState =
        animateFloatAsState(
            targetValue = if (isDragThresholdMet) 1.12f else 1.0f,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "ButtonScale",
        )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(bottom = 6.dp),
    ) {
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier =
                Modifier
                    .width(84.dp)
                    .height(148.dp)
                    .clip(RoundedCornerShape(42.dp))
                    .drawBehind {
                        val dragProgress = (dragY.value / maxDragPx).coerceIn(0f, 1f)
                        drawRect(
                            brush =
                                Brush.verticalGradient(
                                    colors =
                                        listOf(
                                            containerColor.copy(alpha = 0.08f + 0.22f * dragProgress),
                                            containerColor.copy(alpha = 0.16f + 0.12f * dragProgress),
                                        ),
                                ),
                        )
                    }.padding(bottom = 6.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                        .offset { IntOffset(0, (chevronOffsetYState.value * density.density).roundToInt()) }
                        .graphicsLayer {
                            val dragProgress = (dragY.value / maxDragPx).coerceIn(0f, 1f)
                            alpha = (chevronAlphaState.value * (1f - dragProgress * 0.5f)).coerceIn(0f, 1f)
                        },
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = null,
                    tint = containerColor.copy(alpha = 0.95f),
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = "Swipe up",
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor.copy(alpha = 0.8f),
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    triggeredHaptic = false
                                },
                                onDragEnd = {
                                    val shouldTrigger = dragY.value <= triggerThresholdPx
                                    triggeredHaptic = false
                                    if (shouldTrigger) {
                                        onSwipeUp()
                                    }
                                    coroutineScope.launch {
                                        dragY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                    }
                                },
                                onDragCancel = {
                                    triggeredHaptic = false
                                    coroutineScope.launch {
                                        dragY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                    }
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    val newY = (dragY.value + dragAmount).coerceIn(maxDragPx, 0f)
                                    if (!triggeredHaptic && newY <= triggerThresholdPx) {
                                        triggeredHaptic = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    } else if (triggeredHaptic && newY > triggerThresholdPx) {
                                        triggeredHaptic = false
                                    }
                                    coroutineScope.launch {
                                        dragY.snapTo(newY)
                                    }
                                },
                            )
                        }.offset { IntOffset(0, dragY.value.roundToInt()) }
                        .graphicsLayer {
                            val s = buttonScaleState.value
                            scaleX = s
                            scaleY = s
                        },
            ) {
                FilledIconButton(
                    onClick = onClick,
                    modifier = Modifier
                        .size(72.dp)
                        .testTag(testTag),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = containerColor,
                        contentColor = contentColor,
                    ),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = contentDescription,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = labelColor,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun IncomingCallControls(
    isVideoCall: Boolean,
    onDecline: () -> Unit,
    onAccept: () -> Unit,
    lightLabelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SwipeUpCallButton(
            icon = Icons.Default.CallEnd,
            label = "Decline",
            contentDescription = "Decline call",
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
            testTag = "call_decline_button",
            onClick = onDecline,
            onSwipeUp = onDecline,
            labelColor = lightLabelColor,
        )

        SwipeUpCallButton(
            icon = if (isVideoCall) Icons.Default.Videocam else Icons.Default.Call,
            label = "Answer",
            contentDescription = if (isVideoCall) "Answer video call" else "Answer call",
            containerColor = if (isVideoCall) WhatsAppAcceptGreen else MaterialTheme.colorScheme.primary,
            contentColor = Color.White,
            testTag = "call_accept_button",
            onClick = onAccept,
            onSwipeUp = onAccept,
            labelColor = lightLabelColor,
        )
    }
}

@Suppress("LongMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActiveVoiceCallControls(
    state: CallSessionState,
    hasBluetoothPermission: Boolean,
    onRequestBluetoothPermission: () -> Unit,
    onToggleMute: () -> Unit,
    onSelectAudioDevice: (CallAudioDevice) -> Unit,
    onEndCall: () -> Unit,
) {
    var showAudioSheet by remember { mutableStateOf(false) }
    val devices = state.availableAudioDevices.ifEmpty { CallAudioDevice.defaultDevices() }
    val showSelectorSheet = devices.size > 2 || !hasBluetoothPermission
    val activeDeviceLabel =
        state.activeAudioDeviceName.ifBlank {
            devices.firstOrNull { it.route == state.audioRoute }?.name ?: state.audioRoute.label
        }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AudioOutputQuickSwitcher(
            devices = devices,
            state = state,
            hasBluetoothPermission = hasBluetoothPermission,
            darkSurface = false,
            onSelectDevice = onSelectAudioDevice,
            onRequestBluetoothPermission = onRequestBluetoothPermission,
        )
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledTonalIconButton(
                        onClick = onToggleMute,
                        modifier =
                            Modifier
                                .size(56.dp)
                                .testTag("call_mute_button"),
                        colors =
                            if (state.isMuted) {
                                IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            } else {
                                IconButtonDefaults.filledTonalIconButtonColors()
                            },
                    ) {
                        Icon(
                            imageVector = if (state.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = if (state.isMuted) "Unmute" else "Mute",
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (state.isMuted) "Muted" else "Mute",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledTonalIconButton(
                        onClick = {
                            if (showSelectorSheet) {
                                showAudioSheet = true
                            } else {
                                val nextRoute =
                                    if (state.audioRoute == CallAudioRoute.SPEAKER) {
                                        CallAudioRoute.EARPIECE
                                    } else {
                                        CallAudioRoute.SPEAKER
                                    }
                                val nextDevice =
                                    devices.firstOrNull { it.route == nextRoute }
                                        ?: CallAudioDevice(
                                            id = nextRoute.name,
                                            route = nextRoute,
                                            name = nextRoute.label,
                                        )
                                onSelectAudioDevice(nextDevice)
                            }
                        },
                        modifier =
                            Modifier
                                .size(56.dp)
                                .testTag("call_route_button"),
                        colors =
                            if (state.audioRoute == CallAudioRoute.SPEAKER ||
                                state.audioRoute == CallAudioRoute.BLUETOOTH ||
                                state.audioRoute == CallAudioRoute.WIRED_HEADSET
                            ) {
                                IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            } else {
                                IconButtonDefaults.filledTonalIconButtonColors()
                            },
                    ) {
                        Icon(
                            imageVector = iconForAudioRoute(state.audioRoute),
                            contentDescription = "Audio output route",
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.widthIn(max = 96.dp),
                    ) {
                        Text(
                            text = activeDeviceLabel,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (showSelectorSheet) {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledIconButton(
                        onClick = onEndCall,
                        modifier =
                            Modifier
                                .size(56.dp)
                                .testTag("call_end_button"),
                        colors =
                            IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "End call",
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "End",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }

    if (showAudioSheet) {
        AudioOutputSelectionSheet(
            devices = devices,
            state = state,
            hasBluetoothPermission = hasBluetoothPermission,
            onSelectDevice = { device ->
                showAudioSheet = false
                onSelectAudioDevice(device)
            },
            onRequestBluetoothPermission = {
                showAudioSheet = false
                onRequestBluetoothPermission()
            },
            onDismiss = { showAudioSheet = false },
        )
    }
}

@Composable
internal fun AudioOutputQuickSwitcher(
    devices: List<CallAudioDevice>,
    state: CallSessionState,
    hasBluetoothPermission: Boolean,
    darkSurface: Boolean,
    onSelectDevice: (CallAudioDevice) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
) {
    val containerColor =
        if (darkSurface) {
            WhatsAppControlPillBg
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val hasExplicitDevice =
        state.activeAudioDeviceId.isNotBlank() &&
            devices.any { it.id == state.activeAudioDeviceId }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        tonalElevation = if (darkSurface) 0.dp else 2.dp,
        border =
            if (darkSurface) {
                BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f))
            } else {
                BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            },
        modifier = Modifier.testTag("call_audio_quick_switcher"),
    ) {
        Row(
            modifier =
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            devices.forEach { device ->
                val isSelected =
                    if (hasExplicitDevice) {
                        device.id == state.activeAudioDeviceId
                    } else {
                        device.route == state.audioRoute
                    }
                val pillBg =
                    when {
                        isSelected && darkSurface -> WhatsAppActiveToggleBg
                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                        else -> Color.Transparent
                    }
                val pillFg =
                    when {
                        isSelected && darkSurface -> Color.Black
                        isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                        darkSurface -> Color.White.copy(alpha = 0.88f)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = pillBg,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onSelectDevice(device) }
                            .testTag("call_audio_quick_${device.id}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = iconForAudioRoute(device.route),
                            contentDescription = null,
                            tint = pillFg,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = device.name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = pillFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 112.dp),
                        )
                    }
                }
            }
            if (!hasBluetoothPermission) {
                val fg = if (darkSurface) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.primary
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Transparent,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onRequestBluetoothPermission)
                            .testTag("call_audio_quick_bt_permission"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.BluetoothAudio,
                            contentDescription = "Allow Bluetooth",
                            tint = fg,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Bluetooth",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioOutputSelectionSheet(
    devices: List<CallAudioDevice>,
    state: CallSessionState,
    hasBluetoothPermission: Boolean,
    onSelectDevice: (CallAudioDevice) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hasBluetoothDevice = devices.any { it.route == CallAudioRoute.BLUETOOTH }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("audio_output_sheet"),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Audio output",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Tap a device to switch immediately",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            devices.forEach { device ->
                val isSelected =
                    if (state.activeAudioDeviceId.isNotBlank() &&
                        devices.any { it.id == state.activeAudioDeviceId }
                    ) {
                        device.id == state.activeAudioDeviceId
                    } else {
                        device.route == state.audioRoute
                    }
                AudioOutputOptionRow(
                    device = device,
                    isSelected = isSelected,
                    onClick = { onSelectDevice(device) },
                )
            }

            if (hasBluetoothPermission && !hasBluetoothDevice) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.BluetoothAudio,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Connect a Bluetooth headset to see it here",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (!hasBluetoothPermission) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clickable(onClick = onRequestBluetoothPermission)
                            .testTag("audio_grant_bluetooth_row"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.BluetoothAudio,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Bluetooth devices",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "Allow Bluetooth access to select paired headsets",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = onRequestBluetoothPermission) {
                            Text("Allow")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AudioOutputOptionRow(
    device: CallAudioDevice,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) cs.primaryContainer else cs.surfaceContainerLow,
        border = if (isSelected) BorderStroke(1.dp, cs.primary.copy(alpha = 0.45f)) else null,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onClick)
                .testTag("audio_device_${device.id}"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = if (isSelected) cs.primary else cs.surfaceContainerHighest,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = iconForAudioRoute(device.route),
                        contentDescription = null,
                        tint = if (isSelected) cs.onPrimary else cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) cs.onPrimaryContainer else cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitleForAudioRoute(device.route),
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (isSelected) {
                            cs.onPrimaryContainer.copy(alpha = 0.8f)
                        } else {
                            cs.onSurfaceVariant
                        },
                )
            }
            if (isSelected) {
                Surface(
                    shape = CircleShape,
                    color = cs.primary.copy(alpha = 0.16f),
                    modifier = Modifier.size(28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = cs.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ActiveCallBanner(
    state: CallSessionState,
    onOpenCall: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.isCallInProgress) return
    val durationSeconds = rememberLiveCallDurationSeconds(state)
    val subtitle = formatCallStatusLine(state, durationSeconds)

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenCall)
                .testTag("active_call_banner"),
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (state.isVideoCall) Icons.Default.Videocam else Icons.Default.PhoneInTalk,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.peerName.ifBlank { if (state.isVideoCall) "Video call" else "Voice call" },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
            TextButton(onClick = onOpenCall) {
                Text("Return")
            }
            IconButton(onClick = onEndCall) {
                Icon(
                    imageVector = Icons.Default.CallEnd,
                    contentDescription = "End active call",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
internal fun rememberLiveCallDurationSeconds(state: CallSessionState): Long {
    var elapsed by remember(state.callId, state.connectedAtMillis) {
        mutableLongStateOf(
            if (state.connectedAtMillis > 0L) {
                ((System.currentTimeMillis() - state.connectedAtMillis).coerceAtLeast(0L)) / 1000L
            } else {
                0L
            },
        )
    }
    val shouldTick =
        (state.phase == CallPhase.ACTIVE || state.phase == CallPhase.RECONNECTING) &&
            state.connectedAtMillis > 0L
    LaunchedEffect(shouldTick, state.connectedAtMillis) {
        while (shouldTick) {
            elapsed = ((System.currentTimeMillis() - state.connectedAtMillis).coerceAtLeast(0L)) / 1000L
            delay(1000L)
        }
    }
    return elapsed
}

internal fun formatCallStatusLine(
    state: CallSessionState,
    durationSeconds: Long,
): String =
    when (state.phase) {
        CallPhase.INCOMING_RINGING ->
            if (state.isVideoCall) "Incoming video call" else "Incoming voice call"
        CallPhase.OUTGOING_RINGING -> state.statusDetail.ifBlank { "Ringing..." }
        CallPhase.CONNECTING -> "Connecting..."
        CallPhase.RECONNECTING -> "Reconnecting... (${formatTimer(durationSeconds)})"
        CallPhase.ACTIVE -> formatTimer(durationSeconds)
        CallPhase.ENDED -> state.statusDetail.ifBlank { "Call ended" }
        CallPhase.IDLE -> ""
    }

internal fun formatTimer(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val minutes = (safe % 3600L) / 60L
    val seconds = safe % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

internal fun iconForAudioRoute(route: CallAudioRoute): ImageVector =
    when (route) {
        CallAudioRoute.SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp
        CallAudioRoute.BLUETOOTH -> Icons.Default.BluetoothAudio
        CallAudioRoute.WIRED_HEADSET -> Icons.Default.Headset
        CallAudioRoute.EARPIECE -> Icons.Default.PhoneInTalk
    }

internal fun subtitleForAudioRoute(route: CallAudioRoute): String =
    when (route) {
        CallAudioRoute.BLUETOOTH -> "Bluetooth device"
        CallAudioRoute.WIRED_HEADSET -> "Wired headset"
        CallAudioRoute.EARPIECE -> "Phone earpiece"
        CallAudioRoute.SPEAKER -> "Phone speaker"
    }

internal fun computePeerInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.ROOT)
        else -> "${parts[0].first()}${parts[1].first()}".uppercase(Locale.ROOT)
    }
}
