package dev.zophop.feature.calls.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.feature.calls.domain.CallAudioDevice
import dev.zophop.feature.calls.domain.CallAudioRoute
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val WhatsAppVideoDarkBg = Color(0xFF0B141A)
internal val WhatsAppVideoDarkAccent = Color(0xFF14262E)
internal val WhatsAppControlPillBg = Color(0xCC1A242B)
internal val WhatsAppAcceptGreen = Color(0xFF00A884)
internal val WhatsAppEndRed = Color(0xFFE53935)
internal val WhatsAppActiveToggleBg = Color(0xFFFFFFFF)
internal val WhatsAppInactiveToggleBg = Color(0x33FFFFFF)
internal const val HUD_AUTO_HIDE_DELAY_MS = 4_500L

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
    onDismissEnded: () -> Unit = onMinimize,
    hasCameraPermission: Boolean = true,
    onRequestCameraPermission: () -> Unit = {},
    onToggleVideo: () -> Unit = {},
    onSwitchCamera: () -> Unit = {},
    onToggleScreenShare: () -> Unit = {},
    isInPictureInPictureMode: Boolean = false,
    localVideoContent: (@Composable (Modifier, Boolean) -> Unit)? = null,
    remoteVideoContent: (@Composable (Modifier, Boolean, () -> Unit) -> Unit)? = null,
) {
    val isEnded = state.phase == CallPhase.ENDED
    AnimatedContent(
        targetState = isEnded,
        transitionSpec = {
            (fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.96f))
                .togetherWith(fadeOut(tween(180)))
        },
        label = "CallScreenEndedTransition",
    ) { ended ->
        if (ended) {
            CallEndedScreen(
                state = state,
                onDismiss = onDismissEnded,
            )
        } else if (state.isVideoCall) {
            VideoCallScreen(
                state = state,
                hasMicPermission = hasMicPermission,
                hasCameraPermission = hasCameraPermission,
                hasBluetoothPermission = hasBluetoothPermission,
                isInPictureInPictureMode = isInPictureInPictureMode,
                onRequestMicPermission = onRequestMicPermission,
                onRequestCameraPermission = onRequestCameraPermission,
                onRequestBluetoothPermission = onRequestBluetoothPermission,
                onAccept = onAccept,
                onDecline = onDecline,
                onEndCall = onEndCall,
                onToggleMute = onToggleMute,
                onToggleVideo = onToggleVideo,
                onSwitchCamera = onSwitchCamera,
                onToggleScreenShare = onToggleScreenShare,
                onSelectAudioDevice = onSelectAudioDevice,
                onMinimize = onMinimize,
                localVideoContent = localVideoContent,
                remoteVideoContent = remoteVideoContent,
            )
        } else {
            VoiceCallScreen(
                state = state,
                hasMicPermission = hasMicPermission,
                hasBluetoothPermission = hasBluetoothPermission,
                onRequestMicPermission = onRequestMicPermission,
                onRequestBluetoothPermission = onRequestBluetoothPermission,
                onAccept = onAccept,
                onDecline = onDecline,
                onEndCall = onEndCall,
                onToggleMute = onToggleMute,
                onSelectAudioDevice = onSelectAudioDevice,
                onMinimize = onMinimize,
            )
        }
    }
}

@Composable
private fun CallEndedScreen(
    state: CallSessionState,
    onDismiss: () -> Unit,
) {
    val isVideo = state.isVideoCall
    val bgColor = if (isVideo) Color(0xFF0B141A) else MaterialTheme.colorScheme.background
    val textPrimary = if (isVideo) Color.White else MaterialTheme.colorScheme.onBackground
    val textMuted =
        if (isVideo) Color.White.copy(alpha = 0.68f) else MaterialTheme.colorScheme.onSurfaceVariant
    val durationSeconds =
        remember(state.callId, state.connectedAtMillis, state.phase) {
            if (state.connectedAtMillis > 0L) {
                ((System.currentTimeMillis() - state.connectedAtMillis).coerceAtLeast(0L)) / 1000L
            } else {
                0L
            }
        }
    val rippleProgress = remember(state.callId) { Animatable(0f) }
    val badgeScale = remember(state.callId) { Animatable(0.5f) }
    LaunchedEffect(state.callId) {
        badgeScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        )
    }
    LaunchedEffect(state.callId) {
        rippleProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 700),
        )
    }
    val endedColor = MaterialTheme.colorScheme.error
    val statusText = state.statusDetail.ifBlank { "Call ended" }
    val peerDisplayName = state.peerName.ifBlank { state.peerId.take(8).ifBlank { "ZopHop Peer" } }

    Surface(
        color = bgColor,
        modifier =
            Modifier
                .fillMaxSize()
                .testTag("call_ended_screen"),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 28.dp, vertical = 32.dp),
        ) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(164.dp)
                            .drawBehind {
                                val p = rippleProgress.value
                                val radius = (size.minDimension / 2f) * (0.6f + 0.4f * p)
                                drawCircle(
                                    color = endedColor.copy(alpha = (1f - p) * 0.28f),
                                    radius = radius,
                                )
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    CallAvatarWithPulse(
                        peerName = peerDisplayName,
                        avatarUri = state.avatarUri,
                        isPulsing = false,
                        isSpeaking = false,
                    )
                    Surface(
                        shape = CircleShape,
                        color = endedColor,
                        border = BorderStroke(3.dp, bgColor),
                        modifier =
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(14.dp)
                                .size(38.dp)
                                .graphicsLayer {
                                    scaleX = badgeScale.value
                                    scaleY = badgeScale.value
                                },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.CallEnd,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
                Text(
                    text = peerDisplayName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = textMuted,
                )
                if (durationSeconds > 0L) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isVideo) Color.White.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = formatTimer(durationSeconds),
                            style = MaterialTheme.typography.labelLarge,
                            color = textPrimary.copy(alpha = 0.9f),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(999.dp),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor =
                            if (isVideo) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = textPrimary,
                    ),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("call_ended_done_button"),
            ) {
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun VoiceCallScreen(
    state: CallSessionState,
    hasMicPermission: Boolean,
    hasBluetoothPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onSelectAudioDevice: (CallAudioDevice) -> Unit,
    onMinimize: () -> Unit,
) {
    val context = LocalContext.current
    val durationSeconds = rememberLiveCallDurationSeconds(state)
    val isRinging = state.phase == CallPhase.INCOMING_RINGING || state.phase == CallPhase.OUTGOING_RINGING

    val coverBitmap by produceState<ImageBitmap?>(initialValue = null, state.coverUri) {
        value =
            if (state.coverUri.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    dev.zophop.data.PeerProfileImageStore.loadBitmap(context, state.coverUri, maxDimPx = 1080)?.asImageBitmap()
                }
            } else {
                null
            }
    }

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
        modifier = Modifier.fillMaxSize(),
    ) {
        val currentCover = coverBitmap
        if (currentCover != null) {
            Image(
                bitmap = currentCover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize().background(backgroundBrush),
            )
        }

        Box(
            modifier =
                Modifier
                    .fillMaxSize()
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
                    darkOverlayStyle = coverBitmap != null,
                )

                Spacer(modifier = Modifier.weight(1f))

                CallAvatarWithPulse(
                    peerName = state.peerName.ifBlank { "ZopHop Peer" },
                    avatarUri = state.avatarUri,
                    isPulsing = isRinging,
                    isSpeaking = state.phase == CallPhase.ACTIVE && state.isRemoteSpeaking,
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

                RemotePeerMediaStatusPills(
                    state = state,
                    darkOverlayStyle = coverBitmap != null,
                    modifier = Modifier.padding(top = 12.dp),
                )

                AnimatedVisibility(visible = !hasMicPermission && state.isCallInProgress) {
                    PermissionWarningCard(
                        message = "Microphone access required for voice call",
                        onGrant = onRequestMicPermission,
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }

                Spacer(modifier = Modifier.weight(1.2f))

                if (state.phase == CallPhase.INCOMING_RINGING) {
                    IncomingCallControls(
                        isVideoCall = false,
                        onDecline = onDecline,
                        onAccept = onAccept,
                    )
                } else {
                    ActiveVoiceCallControls(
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
}
