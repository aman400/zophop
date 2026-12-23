package dev.zophop.feature.calls.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.filled.Cameraswitch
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
import androidx.compose.ui.draw.shadow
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

private val WhatsAppVideoDarkBg = Color(0xFF0B141A)
private val WhatsAppVideoDarkAccent = Color(0xFF14262E)
private val WhatsAppControlPillBg = Color(0xCC1A242B)
private val WhatsAppAcceptGreen = Color(0xFF00A884)
private val WhatsAppEndRed = Color(0xFFE53935)
private val WhatsAppActiveToggleBg = Color(0xFFFFFFFF)
private val WhatsAppInactiveToggleBg = Color(0x33FFFFFF)
private const val HUD_AUTO_HIDE_DELAY_MS = 4_500L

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

@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
@Composable
private fun VideoCallScreen(
    state: CallSessionState,
    hasMicPermission: Boolean,
    hasCameraPermission: Boolean,
    hasBluetoothPermission: Boolean,
    isInPictureInPictureMode: Boolean,
    onRequestMicPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleVideo: () -> Unit,
    onSwitchCamera: () -> Unit,
    onSelectAudioDevice: (CallAudioDevice) -> Unit,
    onMinimize: () -> Unit,
    localVideoContent: (@Composable (Modifier, Boolean) -> Unit)?,
    remoteVideoContent: (@Composable (Modifier, Boolean, () -> Unit) -> Unit)?,
) {
    val context = LocalContext.current
    val durationSeconds = rememberLiveCallDurationSeconds(state)
    val peerDisplayName = state.peerName.ifBlank { "ZopHop Peer" }
    val isIncomingRinging = state.phase == CallPhase.INCOMING_RINGING
    val isPreRemoteVideoPhase =
        state.phase == CallPhase.OUTGOING_RINGING || state.phase == CallPhase.CONNECTING
    val isActiveOrReconnecting =
        state.phase == CallPhase.ACTIVE || state.phase == CallPhase.RECONNECTING

    val resolvedAvatarUri =
        remember(state.avatarUri, state.peerId, peerDisplayName) {
            state.avatarUri.ifBlank {
                dev.zophop.data.PeerProfileImageStore.resolvePeerImagePath(
                    context = context,
                    peerId = state.peerId,
                    name = peerDisplayName,
                    isCover = false,
                )
            }
        }
    val coverBitmap by produceState<ImageBitmap?>(initialValue = null, state.coverUri, state.peerId, peerDisplayName) {
        value =
            withContext(Dispatchers.IO) {
                val resolvedCoverPath =
                    state.coverUri.ifBlank {
                        dev.zophop.data.PeerProfileImageStore.resolvePeerImagePath(
                            context = context,
                            peerId = state.peerId,
                            name = peerDisplayName,
                            isCover = true,
                        )
                    }
                if (resolvedCoverPath.isNotBlank()) {
                    dev.zophop.data.PeerProfileImageStore.loadBitmap(context, resolvedCoverPath, maxDimPx = 1080)?.asImageBitmap()
                } else {
                    null
                }
            }
    }

    var hasRemoteFirstFrame by remember(state.callId) { mutableStateOf(false) }
    var isSwapped by remember(state.callId) { mutableStateOf(false) }
    val pipSwapScale = remember(state.callId) { Animatable(1f) }
    var controlsVisible by remember(state.callId) { mutableStateOf(true) }
    var showAudioSheet by remember { mutableStateOf(false) }

    LaunchedEffect(state.isRemoteVideoEnabled) {
        if (!state.isRemoteVideoEnabled) {
            hasRemoteFirstFrame = false
        }
    }

    LaunchedEffect(controlsVisible, state.phase, hasRemoteFirstFrame, isInPictureInPictureMode) {
        val shouldAutoHide =
            controlsVisible &&
                state.phase == CallPhase.ACTIVE &&
                hasRemoteFirstFrame &&
                !isInPictureInPictureMode
        if (shouldAutoHide) {
            delay(HUD_AUTO_HIDE_DELAY_MS)
            controlsVisible = false
        }
    }

    val effectiveControlsVisible =
        !isInPictureInPictureMode &&
            (controlsVisible || !hasRemoteFirstFrame || state.phase != CallPhase.ACTIVE)

    val backgroundInteraction = remember { MutableInteractionSource() }

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(WhatsAppVideoDarkBg),
    ) {
        val density = LocalDensity.current
        val pipWidthDp = 108.dp
        val pipHeightDp = 164.dp
        val edgeMarginPx = with(density) { 16.dp.toPx() }
        val bottomReservedPx = with(density) { if (effectiveControlsVisible) 138.dp.toPx() else 28.dp.toPx() }
        val maxWidthPx = with(density) { (maxWidth - pipWidthDp).toPx().coerceAtLeast(0f) }
        val maxHeightPx = with(density) { (maxHeight - pipHeightDp).toPx().coerceAtLeast(0f) }

        val coroutineScope = rememberCoroutineScope()
        val pipAnimX = remember(state.callId) {
            Animatable((maxWidthPx - edgeMarginPx).coerceAtLeast(0f))
        }
        val pipAnimY = remember(state.callId) {
            Animatable((maxHeightPx - bottomReservedPx).coerceAtLeast(0f))
        }

        var hasInitializedPipPos by remember(state.callId) { mutableStateOf(false) }

        LaunchedEffect(maxWidthPx, maxHeightPx, effectiveControlsVisible) {
            val minX = edgeMarginPx
            val maxX = (maxWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            val minY = edgeMarginPx
            val maxY = (maxHeightPx - bottomReservedPx).coerceAtLeast(edgeMarginPx)

            val currentX = pipAnimX.value.coerceIn(minX, maxX)
            val currentY = pipAnimY.value.coerceIn(minY, maxY)

            val targetX = if (currentX < (minX + maxX) / 2f) minX else maxX
            val targetY = if (currentY < (minY + maxY) / 2f) minY else maxY

            if (!hasInitializedPipPos) {
                pipAnimX.snapTo(targetX)
                pipAnimY.snapTo(targetY)
                hasInitializedPipPos = true
            } else {
                launch {
                    pipAnimX.animateTo(
                        targetX,
                        spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                    )
                }
                launch {
                    pipAnimY.animateTo(
                        targetY,
                        spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                    )
                }
            }
        }

        VideoPrimaryLayer(
            state = state,
            peerDisplayName = peerDisplayName,
            avatarUri = resolvedAvatarUri,
            coverBitmap = coverBitmap,
            hasCameraPermission = hasCameraPermission,
            isIncomingRinging = isIncomingRinging,
            isPreRemoteVideoPhase = isPreRemoteVideoPhase,
            hasRemoteFirstFrame = hasRemoteFirstFrame,
            isSwapped = isSwapped,
            onRemoteFirstFrame = { hasRemoteFirstFrame = true },
            localVideoContent = localVideoContent,
            remoteVideoContent = remoteVideoContent,
        )

        if (isActiveOrReconnecting && hasRemoteFirstFrame && !isInPictureInPictureMode) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = backgroundInteraction,
                            indication = null,
                        ) {
                            controlsVisible = !controlsVisible
                        },
            )
        }

        val showHudScrim = effectiveControlsVisible && !isIncomingRinging
        if (showHudScrim) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        Color.Black.copy(alpha = 0.60f),
                                        Color.Transparent,
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.72f),
                                    ),
                            ),
                        ),
            )
        }

        val showFloatingPip =
            !isInPictureInPictureMode &&
                isActiveOrReconnecting &&
                (hasRemoteFirstFrame || isSwapped || !state.isRemoteVideoEnabled)

        if (showFloatingPip) {
            Box(
                modifier =
                    Modifier
                        .offset { IntOffset(pipAnimX.value.roundToInt(), pipAnimY.value.roundToInt()) }
                        .size(width = pipWidthDp, height = pipHeightDp)
                        .graphicsLayer {
                            scaleX = pipSwapScale.value
                            scaleY = pipSwapScale.value
                        }
                        .shadow(10.dp, RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .background(WhatsAppVideoDarkAccent)
                        .clickable {
                            isSwapped = !isSwapped
                            coroutineScope.launch {
                                pipSwapScale.snapTo(0.88f)
                                pipSwapScale.animateTo(
                                    1f,
                                    spring(
                                        stiffness = Spring.StiffnessMediumLow,
                                        dampingRatio = Spring.DampingRatioLowBouncy,
                                    ),
                                )
                            }
                        }
                        .pointerInput(maxWidthPx, maxHeightPx, bottomReservedPx) {
                            detectDragGestures(
                                onDragEnd = {
                                    val minX = edgeMarginPx
                                    val maxX = (maxWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                                    val minY = edgeMarginPx
                                    val maxY = (maxHeightPx - bottomReservedPx).coerceAtLeast(edgeMarginPx)

                                    val targetX = if (pipAnimX.value < (minX + maxX) / 2f) minX else maxX
                                    val targetY = if (pipAnimY.value < (minY + maxY) / 2f) minY else maxY

                                    coroutineScope.launch {
                                        pipAnimX.animateTo(
                                            targetX,
                                            spring(
                                                stiffness = Spring.StiffnessMediumLow,
                                                dampingRatio = Spring.DampingRatioLowBouncy,
                                            ),
                                        )
                                    }
                                    coroutineScope.launch {
                                        pipAnimY.animateTo(
                                            targetY,
                                            spring(
                                                stiffness = Spring.StiffnessMediumLow,
                                                dampingRatio = Spring.DampingRatioLowBouncy,
                                            ),
                                        )
                                    }
                                },
                                onDragCancel = {
                                    val minX = edgeMarginPx
                                    val maxX = (maxWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                                    val minY = edgeMarginPx
                                    val maxY = (maxHeightPx - bottomReservedPx).coerceAtLeast(edgeMarginPx)

                                    val targetX = if (pipAnimX.value < (minX + maxX) / 2f) minX else maxX
                                    val targetY = if (pipAnimY.value < (minY + maxY) / 2f) minY else maxY

                                    coroutineScope.launch {
                                        pipAnimX.animateTo(
                                            targetX,
                                            spring(
                                                stiffness = Spring.StiffnessMediumLow,
                                                dampingRatio = Spring.DampingRatioLowBouncy,
                                            ),
                                        )
                                    }
                                    coroutineScope.launch {
                                        pipAnimY.animateTo(
                                            targetY,
                                            spring(
                                                stiffness = Spring.StiffnessMediumLow,
                                                dampingRatio = Spring.DampingRatioLowBouncy,
                                            ),
                                        )
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val minX = edgeMarginPx
                                    val maxX = (maxWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                                    val minY = edgeMarginPx
                                    val maxY = (maxHeightPx - bottomReservedPx).coerceAtLeast(edgeMarginPx)

                                    val newX = (pipAnimX.value + dragAmount.x).coerceIn(minX, maxX)
                                    val newY = (pipAnimY.value + dragAmount.y).coerceIn(minY, maxY)

                                    coroutineScope.launch {
                                        pipAnimX.snapTo(newX)
                                        pipAnimY.snapTo(newY)
                                    }
                                },
                            )
                        }.testTag("call_pip_preview"),
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.30f)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    AnimatedContent(
                        targetState = isSwapped,
                        transitionSpec = {
                            (fadeIn(tween(220)) + scaleIn(initialScale = 0.92f, animationSpec = tween(220)))
                                .togetherWith(fadeOut(tween(180)) + scaleOut(targetScale = 0.92f, animationSpec = tween(180)))
                        },
                        label = "PipSwapTransition",
                    ) { swapped ->
                        VideoPipContent(
                            state = state,
                            peerDisplayName = peerDisplayName,
                            hasCameraPermission = hasCameraPermission,
                            isSwapped = swapped,
                            onRemoteFirstFrame = { hasRemoteFirstFrame = true },
                            localVideoContent = localVideoContent,
                            remoteVideoContent = remoteVideoContent,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = effectiveControlsVisible,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            VideoTopHudOverlay(
                state = state,
                peerDisplayName = peerDisplayName,
                durationSeconds = durationSeconds,
                hasMicPermission = hasMicPermission,
                hasCameraPermission = hasCameraPermission,
                showHeaderIdentity = !isIncomingRinging && (isPreRemoteVideoPhase || hasRemoteFirstFrame || isSwapped),
                isIncomingRinging = isIncomingRinging,
                onRequestMicPermission = onRequestMicPermission,
                onRequestCameraPermission = onRequestCameraPermission,
                onMinimize = onMinimize,
            )
        }

        if (!effectiveControlsVisible && !isInPictureInPictureMode && state.phase == CallPhase.ACTIVE) {
            RemotePeerMediaStatusPills(
                state = state,
                darkOverlayStyle = true,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 14.dp),
            )
        }

        if (isIncomingRinging && !isInPictureInPictureMode) {
            VideoIncomingCenterStage(
                peerDisplayName = peerDisplayName,
                avatarUri = resolvedAvatarUri,
                statusLine = formatCallStatusLine(state, durationSeconds),
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
            )
        }

        AnimatedVisibility(
            visible = effectiveControlsVisible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 22.dp),
        ) {
            if (isIncomingRinging) {
                IncomingCallControls(
                    isVideoCall = true,
                    onDecline = onDecline,
                    onAccept = onAccept,
                    lightLabelColor = Color.White.copy(alpha = 0.85f),
                )
            } else {
                val quickDevices = state.availableAudioDevices.ifEmpty { CallAudioDevice.defaultDevices() }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AudioOutputQuickSwitcher(
                        devices = quickDevices,
                        state = state,
                        hasBluetoothPermission = hasBluetoothPermission,
                        darkSurface = true,
                        onSelectDevice = onSelectAudioDevice,
                        onRequestBluetoothPermission = onRequestBluetoothPermission,
                    )
                    WhatsAppVideoControlsBar(
                        state = state,
                        hasCameraPermission = hasCameraPermission,
                        hasBluetoothPermission = hasBluetoothPermission,
                        onSwitchCamera = onSwitchCamera,
                        onToggleVideo = {
                            if (!hasCameraPermission) {
                                onRequestCameraPermission()
                            } else {
                                onToggleVideo()
                            }
                        },
                        onAudioButtonClick = {
                            val showSheet = quickDevices.size > 2 || !hasBluetoothPermission
                            if (showSheet) {
                                showAudioSheet = true
                            } else {
                                val nextRoute =
                                    if (state.audioRoute == CallAudioRoute.SPEAKER) {
                                        CallAudioRoute.EARPIECE
                                    } else {
                                        CallAudioRoute.SPEAKER
                                    }
                                val nextDevice =
                                    quickDevices.firstOrNull { it.route == nextRoute }
                                        ?: CallAudioDevice(nextRoute.name, nextRoute, nextRoute.label)
                                onSelectAudioDevice(nextDevice)
                            }
                        },
                        onToggleMute = onToggleMute,
                        onEndCall = onEndCall,
                    )
                }
            }
        }
    }

    if (showAudioSheet) {
        val devices = state.availableAudioDevices.ifEmpty { CallAudioDevice.defaultDevices() }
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

@Suppress("LongParameterList")
@Composable
private fun VideoTopHudOverlay(
    state: CallSessionState,
    peerDisplayName: String,
    durationSeconds: Long,
    hasMicPermission: Boolean,
    hasCameraPermission: Boolean,
    showHeaderIdentity: Boolean,
    isIncomingRinging: Boolean,
    onRequestMicPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onMinimize: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        CallTopHeader(
            state = state,
            onMinimize = onMinimize,
            darkOverlayStyle = true,
        )

        if (showHeaderIdentity) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = peerDisplayName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = formatCallStatusLine(state, durationSeconds),
                style = MaterialTheme.typography.bodyMedium,
                color =
                    if (state.phase == CallPhase.RECONNECTING) {
                        Color(0xFFFF8A80)
                    } else {
                        Color.White.copy(alpha = 0.85f)
                    },
                modifier = Modifier.testTag("call_status_label"),
            )
            RemotePeerMediaStatusPills(
                state = state,
                darkOverlayStyle = true,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        if (!hasMicPermission && state.isCallInProgress) {
            PermissionWarningCard(
                message = "Microphone access required for call",
                onGrant = onRequestMicPermission,
                modifier = Modifier.padding(top = 14.dp),
            )
        } else if (!hasCameraPermission && state.isCallInProgress && !isIncomingRinging) {
            PermissionWarningCard(
                message = "Camera permission needed to share video",
                onGrant = onRequestCameraPermission,
                modifier =
                    Modifier
                        .padding(top = 14.dp)
                        .testTag("call_camera_permission_banner"),
            )
        }
    }
}

@Composable
private fun VideoIncomingCenterStage(
    peerDisplayName: String,
    avatarUri: String,
    statusLine: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CallAvatarWithPulse(
            peerName = peerDisplayName,
            avatarUri = avatarUri,
            isPulsing = true,
        )
        Spacer(modifier = Modifier.height(22.dp))
        Text(
            text = peerDisplayName,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Videocam,
                contentDescription = null,
                tint = WhatsAppAcceptGreen,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = statusLine,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.testTag("call_status_label"),
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun VideoPrimaryLayer(
    state: CallSessionState,
    peerDisplayName: String,
    avatarUri: String,
    coverBitmap: ImageBitmap?,
    hasCameraPermission: Boolean,
    isIncomingRinging: Boolean,
    isPreRemoteVideoPhase: Boolean,
    hasRemoteFirstFrame: Boolean,
    isSwapped: Boolean,
    onRemoteFirstFrame: () -> Unit,
    localVideoContent: (@Composable (Modifier, Boolean) -> Unit)?,
    remoteVideoContent: (@Composable (Modifier, Boolean, () -> Unit) -> Unit)?,
) {
    val canShowLocal = state.isLocalVideoEnabled && hasCameraPermission && localVideoContent != null
    val canShowRemote = state.isRemoteVideoEnabled && remoteVideoContent != null

    when {
        isIncomingRinging -> {
            Box(modifier = Modifier.fillMaxSize()) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.55f)),
                    )
                } else {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(WhatsAppVideoDarkAccent, WhatsAppVideoDarkBg),
                                    ),
                                ),
                    )
                }
            }
        }
        isPreRemoteVideoPhase -> {
            if (canShowLocal) {
                localVideoContent(
                    Modifier
                        .fillMaxSize()
                        .testTag("call_local_video_primary"),
                    false,
                )
            } else {
                VideoFallbackAvatarStage(
                    name = peerDisplayName,
                    avatarUri = avatarUri,
                    subtitle = if (state.isLocalVideoEnabled) "" else "Camera off",
                    isPulsing = state.phase == CallPhase.OUTGOING_RINGING,
                )
            }
        }
        else -> {
            AnimatedContent(
                targetState = isSwapped,
                transitionSpec = {
                    fadeIn(tween(240)).togetherWith(fadeOut(tween(200)))
                },
                label = "PrimaryVideoSwapTransition",
            ) { swapped ->
                if (swapped) {
                    if (canShowLocal) {
                        localVideoContent(
                            Modifier
                                .fillMaxSize()
                                .testTag("call_local_video_primary"),
                            false,
                        )
                    } else {
                        VideoFallbackAvatarStage(
                            name = "You",
                            subtitle = "Your camera is off",
                            isPulsing = false,
                        )
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (canShowRemote) {
                            remoteVideoContent(
                                Modifier
                                    .fillMaxSize()
                                    .testTag("call_remote_video_primary"),
                                false,
                                onRemoteFirstFrame,
                            )
                        }
                        val showRemotePlaceholder = !state.isRemoteVideoEnabled || !hasRemoteFirstFrame || remoteVideoContent == null
                        if (showRemotePlaceholder) {
                            val subtitle =
                                if (!state.isRemoteVideoEnabled) {
                                    "$peerDisplayName turned off camera"
                                } else {
                                    "Connecting video..."
                                }
                            VideoFallbackAvatarStage(
                                name = peerDisplayName,
                                avatarUri = avatarUri,
                                subtitle = subtitle,
                                isPulsing = state.isRemoteVideoEnabled,
                                isSpeaking = state.phase == CallPhase.ACTIVE && state.isRemoteSpeaking,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun VideoPipContent(
    state: CallSessionState,
    peerDisplayName: String,
    hasCameraPermission: Boolean,
    isSwapped: Boolean,
    onRemoteFirstFrame: () -> Unit,
    localVideoContent: (@Composable (Modifier, Boolean) -> Unit)?,
    remoteVideoContent: (@Composable (Modifier, Boolean, () -> Unit) -> Unit)?,
) {
    if (isSwapped) {
        if (state.isRemoteVideoEnabled && remoteVideoContent != null) {
            remoteVideoContent(Modifier.fillMaxSize(), true, onRemoteFirstFrame)
        } else {
            PipCameraOffBadge(
                initials = computePeerInitials(peerDisplayName),
                label = "Camera off",
            )
        }
    } else if (state.isLocalVideoEnabled && hasCameraPermission && localVideoContent != null) {
        localVideoContent(Modifier.fillMaxSize(), true)
    } else {
        PipCameraOffBadge(
            initials = null,
            label = "Camera off",
        )
    }
}

@Composable
private fun PipCameraOffBadge(
    initials: String?,
    label: String,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(WhatsAppVideoDarkAccent),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (initials != null) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            } else {
                Icon(
                    imageVector = Icons.Default.VideocamOff,
                    contentDescription = label,
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun VideoFallbackAvatarStage(
    name: String,
    avatarUri: String = "",
    subtitle: String,
    isPulsing: Boolean,
    isSpeaking: Boolean = false,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(WhatsAppVideoDarkAccent, WhatsAppVideoDarkBg),
                    ),
                ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CallAvatarWithPulse(
                peerName = name,
                avatarUri = avatarUri,
                isPulsing = isPulsing,
                isSpeaking = isSpeaking,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f),
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun WhatsAppVideoControlsBar(
    state: CallSessionState,
    hasCameraPermission: Boolean,
    hasBluetoothPermission: Boolean,
    onSwitchCamera: () -> Unit,
    onToggleVideo: () -> Unit,
    onAudioButtonClick: () -> Unit,
    onToggleMute: () -> Unit,
    onEndCall: () -> Unit,
) {
    val isCameraOn = state.isLocalVideoEnabled && hasCameraPermission
    val isSpeakerOrExternal =
        state.audioRoute == CallAudioRoute.SPEAKER ||
            state.audioRoute == CallAudioRoute.BLUETOOTH ||
            state.audioRoute == CallAudioRoute.WIRED_HEADSET
    val showAudioSheetChevron = state.availableAudioDevices.size > 2 || !hasBluetoothPermission

    Surface(
        shape = RoundedCornerShape(32.dp),
        color = WhatsAppControlPillBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(
                onClick = onSwitchCamera,
                enabled = isCameraOn,
                modifier =
                    Modifier
                        .size(48.dp)
                        .testTag("call_switch_camera_button"),
                colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = WhatsAppInactiveToggleBg,
                        contentColor = Color.White,
                        disabledContainerColor = Color.White.copy(alpha = 0.08f),
                        disabledContentColor = Color.White.copy(alpha = 0.35f),
                    ),
            ) {
                Icon(
                    imageVector = Icons.Default.Cameraswitch,
                    contentDescription = "Flip camera",
                )
            }

            FilledTonalIconButton(
                onClick = onToggleVideo,
                modifier =
                    Modifier
                        .size(48.dp)
                        .testTag("call_toggle_video_button"),
                colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (isCameraOn) WhatsAppInactiveToggleBg else WhatsAppActiveToggleBg,
                        contentColor = if (isCameraOn) Color.White else Color.Black,
                    ),
            ) {
                Icon(
                    imageVector = if (isCameraOn) Icons.Default.Videocam else Icons.Default.VideocamOff,
                    contentDescription = if (isCameraOn) "Turn off camera" else "Turn on camera",
                )
            }

            FilledTonalIconButton(
                onClick = onAudioButtonClick,
                modifier =
                    Modifier
                        .size(48.dp)
                        .testTag("call_route_button"),
                colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (isSpeakerOrExternal) WhatsAppActiveToggleBg else WhatsAppInactiveToggleBg,
                        contentColor = if (isSpeakerOrExternal) Color.Black else Color.White,
                    ),
            ) {
                Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = iconForAudioRoute(state.audioRoute),
                        contentDescription =
                            if (showAudioSheetChevron) "Choose audio output" else "Audio output route",
                    )
                    if (showAudioSheetChevron) {
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp)
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.72f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }

            FilledTonalIconButton(
                onClick = onToggleMute,
                modifier =
                    Modifier
                        .size(48.dp)
                        .testTag("call_mute_button"),
                colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (state.isMuted) WhatsAppActiveToggleBg else WhatsAppInactiveToggleBg,
                        contentColor = if (state.isMuted) Color.Black else Color.White,
                    ),
            ) {
                Icon(
                    imageVector = if (state.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                    contentDescription = if (state.isMuted) "Unmute" else "Mute",
                )
            }

            FilledIconButton(
                onClick = onEndCall,
                modifier =
                    Modifier
                        .size(52.dp)
                        .testTag("call_end_button"),
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = WhatsAppEndRed,
                        contentColor = Color.White,
                    ),
            ) {
                Icon(
                    imageVector = Icons.Default.CallEnd,
                    contentDescription = "End call",
                )
            }
        }
    }
}

@Composable
private fun PermissionWarningCard(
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
private fun CallTopHeader(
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
private fun RemotePeerMediaStatusPills(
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
private fun CallAvatarWithPulse(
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
private fun SwipeUpCallButton(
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
private fun IncomingCallControls(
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
private fun ActiveVoiceCallControls(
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
private fun AudioOutputQuickSwitcher(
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
private fun AudioOutputSelectionSheet(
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
private fun AudioOutputOptionRow(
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
        CallPhase.INCOMING_RINGING ->
            if (state.isVideoCall) "Incoming video call" else "Incoming voice call"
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
