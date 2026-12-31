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
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import kotlin.math.roundToInt

@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
@Composable
internal fun VideoCallScreen(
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
    onToggleScreenShare: () -> Unit = {},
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
        val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
        val navBarBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        val topReservedPx =
            statusBarTopPx + with(density) { if (effectiveControlsVisible) 124.dp.toPx() else 16.dp.toPx() }
        val bottomReservedPx =
            navBarBottomPx + with(density) { if (effectiveControlsVisible) 168.dp.toPx() else 28.dp.toPx() }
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

        LaunchedEffect(maxWidthPx, maxHeightPx, effectiveControlsVisible, topReservedPx, bottomReservedPx) {
            val minX = edgeMarginPx
            val maxX = (maxWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            val minY = topReservedPx
            val maxY = (maxHeightPx - bottomReservedPx).coerceAtLeast(topReservedPx)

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
                                    val minY = topReservedPx
                                    val maxY = (maxHeightPx - bottomReservedPx).coerceAtLeast(topReservedPx)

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
                                    val minY = topReservedPx
                                    val maxY = (maxHeightPx - bottomReservedPx).coerceAtLeast(topReservedPx)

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
                                    val minY = topReservedPx
                                    val maxY = (maxHeightPx - bottomReservedPx).coerceAtLeast(topReservedPx)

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
                        onToggleScreenShare = onToggleScreenShare,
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
internal fun VideoTopHudOverlay(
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

        if (state.isLocalScreenSharing) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = WhatsAppAcceptGreen.copy(alpha = 0.88f),
                modifier =
                    Modifier
                        .padding(top = 8.dp)
                        .testTag("call_local_screenshare_badge"),
            ) {
                Text(
                    text = "You are sharing your screen",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        if (state.isRemoteScreenSharing) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.68f),
                modifier =
                    Modifier
                        .padding(top = 8.dp)
                        .testTag("call_remote_screenshare_badge"),
            ) {
                Text(
                    text = "$peerDisplayName is sharing screen",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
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
internal fun VideoIncomingCenterStage(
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
internal fun VideoPrimaryLayer(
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
    val canShowLocal =
        !state.isLocalScreenSharing &&
            state.isLocalVideoEnabled &&
            hasCameraPermission &&
            localVideoContent != null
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
internal fun VideoPipContent(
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
    } else if (state.isLocalScreenSharing) {
        PipCameraOffBadge(
            initials = null,
            label = "Sharing screen",
        )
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
internal fun PipCameraOffBadge(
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
internal fun VideoFallbackAvatarStage(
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
internal fun WhatsAppVideoControlsBar(
    state: CallSessionState,
    hasCameraPermission: Boolean,
    hasBluetoothPermission: Boolean,
    onSwitchCamera: () -> Unit,
    onToggleVideo: () -> Unit,
    onToggleScreenShare: () -> Unit = {},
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
                    .padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(
                onClick = onSwitchCamera,
                enabled = isCameraOn && !state.isLocalScreenSharing,
                modifier =
                    Modifier
                        .size(44.dp)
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
                        .size(44.dp)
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
                onClick = onToggleScreenShare,
                enabled = state.phase == CallPhase.ACTIVE,
                modifier =
                    Modifier
                        .size(44.dp)
                        .testTag("call_screen_share_button"),
                colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor =
                            if (state.isLocalScreenSharing) WhatsAppActiveToggleBg else WhatsAppInactiveToggleBg,
                        contentColor = if (state.isLocalScreenSharing) Color.Black else Color.White,
                        disabledContainerColor = Color.White.copy(alpha = 0.08f),
                        disabledContentColor = Color.White.copy(alpha = 0.35f),
                    ),
            ) {
                Icon(
                    imageVector =
                        if (state.isLocalScreenSharing) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                    contentDescription =
                        if (state.isLocalScreenSharing) "Stop screen share" else "Share screen",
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
