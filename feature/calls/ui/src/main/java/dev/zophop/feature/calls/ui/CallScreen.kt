package dev.zophop.feature.calls.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.feature.calls.domain.CallAudioDevice
import dev.zophop.feature.calls.domain.CallAudioRoute
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import kotlinx.coroutines.delay
import java.util.Locale

@Suppress("LongParameterList")
@Composable
fun CallScreen(
    state: CallSessionState,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onSelectAudioRoute: (CallAudioRoute) -> Unit,
    onMinimize: () -> Unit,
    hasBluetoothPermission: Boolean = true,
    onRequestBluetoothPermission: () -> Unit = {},
    onSelectAudioDevice: (CallAudioDevice) -> Unit = { onSelectAudioRoute(it.route) },
) {
    val durationSeconds = rememberLiveCallDurationSeconds(state)
    val isRinging = state.phase == CallPhase.INCOMING_RINGING || state.phase == CallPhase.OUTGOING_RINGING

    val backgroundBrush =
        Brush.verticalGradient(
            colors =
                listOf(
                    MaterialTheme.colorScheme.surfaceContainerLowest,
                    MaterialTheme.colorScheme.surfaceContainerLow,
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                ),
        )

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(backgroundBrush)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CallTopHeader(
                state = state,
                onMinimize = onMinimize,
            )

            Spacer(modifier = Modifier.weight(1f))

            CallAvatarWithPulse(
                peerName = state.peerName.ifBlank { "ZopHop Peer" },
                isPulsing = isRinging,
            )

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = state.peerName.ifBlank { "ZopHop Peer" },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = formatCallStatusLine(state, durationSeconds),
                style = MaterialTheme.typography.titleMedium,
                color =
                    if (state.phase == CallPhase.RECONNECTING) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                modifier = Modifier.testTag("call_status_label"),
            )

            AnimatedVisibility(visible = !hasMicPermission && state.isCallInProgress) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.padding(top = 20.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Microphone access required for voice call",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Button(
                            onClick = onRequestMicPermission,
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

            Spacer(modifier = Modifier.weight(1.2f))

            if (state.phase == CallPhase.INCOMING_RINGING) {
                IncomingCallControls(
                    onDecline = onDecline,
                    onAccept = onAccept,
                )
            } else {
                ActiveCallControls(
                    state = state,
                    hasBluetoothPermission = hasBluetoothPermission,
                    onRequestBluetoothPermission = onRequestBluetoothPermission,
                    onToggleMute = onToggleMute,
                    onSelectAudioDevice = onSelectAudioDevice,
                    onEndCall = onEndCall,
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CallTopHeader(
    state: CallSessionState,
    onMinimize: () -> Unit,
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
            )
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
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
                    tint = MaterialTheme.colorScheme.primary,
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
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Spacer(modifier = Modifier.size(48.dp))
    }
}

@Composable
private fun CallAvatarWithPulse(
    peerName: String,
    isPulsing: Boolean,
) {
    val initials = remember(peerName) { computePeerInitials(peerName) }
    val pulseTransition = rememberInfiniteTransition(label = "CallRingPulse")
    val pulseScale by
        pulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = if (isPulsing) 1.24f else 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(1000),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "CallPulseScale",
        )

    Box(
        modifier = Modifier.size(156.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isPulsing) {
            Box(
                modifier =
                    Modifier
                        .size(124.dp)
                        .scale(pulseScale)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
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
            Text(
                text = initials,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun IncomingCallControls(
    onDecline: () -> Unit,
    onAccept: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FilledIconButton(
                onClick = onDecline,
                modifier =
                    Modifier
                        .size(72.dp)
                        .testTag("call_decline_button"),
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
            ) {
                Icon(
                    imageVector = Icons.Default.CallEnd,
                    contentDescription = "Decline call",
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Decline",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FilledIconButton(
                onClick = onAccept,
                modifier =
                    Modifier
                        .size(72.dp)
                        .testTag("call_accept_button"),
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
            ) {
                Icon(
                    imageVector = Icons.Default.Call,
                    contentDescription = "Answer call",
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Answer",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Suppress("LongMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActiveCallControls(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioOutputSelectionSheet(
    devices: List<CallAudioDevice>,
    state: CallSessionState,
    hasBluetoothPermission: Boolean,
    onSelectDevice: (CallAudioDevice) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Audio output",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 8.dp),
            )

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
                        Icon(
                            imageVector = Icons.Default.BluetoothAudio,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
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
private fun AudioOutputOptionRow(
    device: CallAudioDevice,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color =
            if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .testTag("audio_device_${device.id}"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = iconForAudioRoute(device.route),
                contentDescription = null,
                tint =
                    if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleMedium,
                    color =
                        if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitleForAudioRoute(device.route),
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary,
                )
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
                imageVector = Icons.Default.PhoneInTalk,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.peerName.ifBlank { "Voice call" },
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
private fun rememberLiveCallDurationSeconds(state: CallSessionState): Long {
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

private fun formatCallStatusLine(
    state: CallSessionState,
    durationSeconds: Long,
): String =
    when (state.phase) {
        CallPhase.INCOMING_RINGING -> "Incoming voice call"
        CallPhase.OUTGOING_RINGING -> state.statusDetail.ifBlank { "Ringing..." }
        CallPhase.CONNECTING -> "Connecting..."
        CallPhase.RECONNECTING -> "Reconnecting... (${formatTimer(durationSeconds)})"
        CallPhase.ACTIVE -> formatTimer(durationSeconds)
        CallPhase.ENDED -> state.statusDetail.ifBlank { "Call ended" }
        CallPhase.IDLE -> ""
    }

private fun formatTimer(totalSeconds: Long): String {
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

private fun iconForAudioRoute(route: CallAudioRoute): ImageVector =
    when (route) {
        CallAudioRoute.SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp
        CallAudioRoute.BLUETOOTH -> Icons.Default.BluetoothAudio
        CallAudioRoute.WIRED_HEADSET -> Icons.Default.Headset
        CallAudioRoute.EARPIECE -> Icons.Default.PhoneInTalk
    }

private fun subtitleForAudioRoute(route: CallAudioRoute): String =
    when (route) {
        CallAudioRoute.BLUETOOTH -> "Bluetooth device"
        CallAudioRoute.WIRED_HEADSET -> "Wired headset"
        CallAudioRoute.EARPIECE -> "Phone earpiece"
        CallAudioRoute.SPEAKER -> "Phone speaker"
    }

private fun computePeerInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.ROOT)
        else -> "${parts[0].first()}${parts[1].first()}".uppercase(Locale.ROOT)
    }
}
