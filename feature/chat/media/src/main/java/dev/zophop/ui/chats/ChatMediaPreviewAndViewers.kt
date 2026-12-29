package dev.zophop.ui.chats

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.plugin.immich.ImmichBulkCheckItem
import dev.zophop.plugin.immich.ImmichClient
import dev.zophop.plugin.immich.ImmichConnectionConfig
import dev.zophop.plugin.immich.ImmichMediaSyncStore
import dev.zophop.plugin.immich.ImmichPushOutcome
import dev.zophop.plugin.immich.pushChatMediaToImmich
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

internal const val MIN_ZOOM_SCALE = 1f
internal const val MAX_ZOOM_SCALE = 4f
internal const val ZOOM_ACTIVE_THRESHOLD = 1.02f
internal const val DOUBLE_TAP_RESET_THRESHOLD = 1.05f
internal const val PHOTO_DOUBLE_TAP_SCALE = 2.5f

@Suppress("CyclomaticComplexMethod")
@Composable
fun ChatPhotoViewerDialog(
    photos: List<Pair<ChatRichPayload, String>>,
    initialIndex: Int = 0,
    immichConfig: ImmichConnectionConfig? = null,
    onDismiss: () -> Unit,
) {
    if (photos.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savePhotoAction =
        rememberChatSaveMediaAction(
            permissionKind = ChatPermissionKind.PHOTOS,
            failureLabel = "Unable to save photo",
        )
    val safeInitialIndex = initialIndex.coerceIn(0, photos.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitialIndex) { photos.size }
    var activeScale by remember { mutableFloatStateOf(1f) }
    var activeOffset by remember { mutableStateOf(Offset.Zero) }
    var showChrome by remember { mutableStateOf(true) }
    var isSavingToImmich by remember { mutableStateOf(false) }
    val immichSyncVersion by ImmichMediaSyncStore.syncVersion.collectAsState()

    LaunchedEffect(pagerState.currentPage) {
        activeScale = 1f
        activeOffset = Offset.Zero
    }

    val (currentPayload, currentCaption) = photos[pagerState.currentPage]
    val isCurrentSavedToImmich =
        remember(currentPayload.mediaId, immichSyncVersion) {
            ImmichMediaSyncStore.isMediaSaved(context, currentPayload.mediaId)
        }

    LaunchedEffect(currentPayload.mediaId, immichConfig) {
        val cfg = immichConfig ?: return@LaunchedEffect
        val mediaId = currentPayload.mediaId
        if (mediaId.isBlank() || ImmichMediaSyncStore.isMediaSaved(context, mediaId)) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val sha1 =
                runCatching {
                    ImmichClient.computeSha1HexFrom { out ->
                        ChatMediaStore.decryptToStream(context, mediaId, out)
                    }
                }.getOrNull() ?: return@withContext
            val check =
                ImmichClient
                    .checkBulkUpload(
                        serverUrl = cfg.serverUrl,
                        apiKey = cfg.apiKey,
                        items = listOf(ImmichBulkCheckItem(id = mediaId, checksum = sha1)),
                    ).getOrNull()
                    ?.firstOrNull()
            if (check != null && check.isDuplicate) {
                ImmichMediaSyncStore.markMediaSaved(context, mediaId, check.assetId)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .testTag("chat_photo_viewer_dialog"),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = activeScale <= 1.02f,
                modifier = Modifier.fillMaxSize(),
            ) { pageIndex ->
                val pagePayload = photos[pageIndex].first
                val isCurrentPage = pageIndex == pagerState.currentPage
                val isVideo = pagePayload.mimeType.startsWith("video/", ignoreCase = true) ||
                    pagePayload.fileName.endsWith(".mp4", ignoreCase = true)
                if (isVideo) {
                    val pageCaption = photos[pageIndex].second
                    VideoViewerPage(
                        payload = pagePayload,
                        caption = pageCaption,
                        isCurrentPage = isCurrentPage,
                        showChrome = showChrome,
                        onTap = { showChrome = !showChrome },
                        onPopOut = { startPosMs, speed, autoEnterPip ->
                            val intent =
                                ChatVideoPlayerActivity.createIntent(
                                    context = context,
                                    payload = pagePayload,
                                    caption = pageCaption,
                                    startPositionMs = startPosMs,
                                    playbackSpeed = speed,
                                    autoEnterPip = autoEnterPip,
                                )
                            if (context !is android.app.Activity) {
                                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                            onDismiss()
                        },
                    )
                } else {
                    ZoomablePhotoPage(
                        payload = pagePayload,
                        scale = if (isCurrentPage) activeScale else 1f,
                        offset = if (isCurrentPage) activeOffset else Offset.Zero,
                        onTap = { showChrome = !showChrome },
                        onScaleAndOffsetChange = { nextScale, nextOffset ->
                            if (isCurrentPage) {
                                activeScale = nextScale
                                activeOffset = nextOffset
                            }
                        },
                    )
                }
            }

            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -it / 2 },
                exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 2 },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.56f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close viewer",
                                    tint = Color.White,
                                )
                            }
                            Column {
                                Text(
                                    text =
                                        if (photos.size > 1) {
                                            "${pagerState.currentPage + 1} / ${photos.size}"
                                        } else {
                                            currentPayload.fileName.ifBlank { "Photo" }
                                        },
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text =
                                        buildString {
                                            if (photos.size > 1 && currentPayload.fileName.isNotBlank()) {
                                                append(currentPayload.fileName)
                                                append(" • ")
                                            }
                                            append(ChatRichContentFormatter.formatByteSize(currentPayload.sizeBytes))
                                        },
                                    color = Color.White.copy(alpha = 0.78f),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        val canExportCurrent =
                            !ChatTransferState.isActiveTransfer(currentPayload) &&
                                !ChatTransferState.isPaused(currentPayload) &&
                                !ChatTransferState.isCancelledOrFailed(currentPayload)
                        if (canExportCurrent) {
                            Row {
                                if (immichConfig != null && !isCurrentSavedToImmich && currentPayload.mediaId.isNotBlank()) {
                                    IconButton(
                                        enabled = !isSavingToImmich,
                                        onClick = {
                                            if (isSavingToImmich) return@IconButton
                                            isSavingToImmich = true
                                            scope.launch {
                                                val pushRes =
                                                    ImmichClient.pushChatMediaToImmich(
                                                        context = context,
                                                        config = immichConfig,
                                                        payload = currentPayload,
                                                    )
                                                val resultMsg =
                                                    pushRes.fold(
                                                        onSuccess = { outcome ->
                                                            when (outcome) {
                                                                ImmichPushOutcome.ALREADY_SAVED -> "Already saved in Immich"
                                                                ImmichPushOutcome.SAVED -> "Saved to Immich"
                                                            }
                                                        },
                                                        onFailure = { it.message ?: "Immich upload failed" },
                                                    )
                                                isSavingToImmich = false
                                                Toast.makeText(context, resultMsg, Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                    ) {
                                        if (isSavingToImmich) {
                                            CircularProgressIndicator(
                                                color = Color.White,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.CloudUpload,
                                                contentDescription = "Save to Immich",
                                                tint = Color.White,
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { savePhotoAction(currentPayload) },
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = "Save photo",
                                        tint = Color.White,
                                    )
                                }
                                val photoExternalLauncher = rememberMediaExternalActionLauncher()
                                IconButton(
                                    onClick = {
                                        photoExternalLauncher.shareExternally(
                                            mediaId = currentPayload.mediaId,
                                            fileName = currentPayload.fileName,
                                            mimeType = currentPayload.mimeType,
                                        )
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = "Share photo",
                                        tint = Color.White,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showChrome && (currentCaption.isNotBlank() || photos.size > 1),
                enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 2 },
                exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 2 },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter),
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (currentCaption.isNotBlank()) {
                            Text(
                                text = currentCaption,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (photos.size > 1) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                photos.indices.forEach { idx ->
                                    val selected = idx == pagerState.currentPage
                                    val dotWidth by
                                        animateDpAsState(
                                            targetValue = if (selected) 18.dp else 6.dp,
                                            animationSpec = tween(200),
                                            label = "ViewerDotWidth",
                                        )
                                    val dotColor by
                                        animateColorAsState(
                                            targetValue =
                                                if (selected) Color.White else Color.White.copy(alpha = 0.42f),
                                            animationSpec = tween(200),
                                            label = "ViewerDotColor",
                                        )
                                    Box(
                                        modifier =
                                            Modifier
                                                .height(6.dp)
                                                .width(dotWidth)
                                                .clip(CircleShape)
                                                .background(dotColor),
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
private fun VideoViewerPage(
    payload: ChatRichPayload,
    caption: String,
    isCurrentPage: Boolean,
    showChrome: Boolean,
    onTap: () -> Unit,
    onPopOut: (startPosMs: Long, speed: Float, autoEnterPip: Boolean) -> Unit,
) {
    ChatYouTubeVideoPlayer(
        payload = payload,
        caption = caption,
        isCurrentPage = isCurrentPage,
        isInPipMode = false,
        isFullscreenWindow = false,
        externalShowChrome = showChrome,
        onToggleExternalChrome = onTap,
        onToggleFullscreen = { pos, speed -> onPopOut(pos, speed, false) },
        onRequestPip = { pos, speed -> onPopOut(pos, speed, true) },
    )
}

private val YOUTUBE_PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

private fun formatPlaybackSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}×" else "$speed×"

@Suppress("CyclomaticComplexMethod", "LongParameterList")
@Composable
fun ChatYouTubeVideoPlayer(
    payload: ChatRichPayload,
    caption: String = "",
    isCurrentPage: Boolean = true,
    isInPipMode: Boolean = false,
    isFullscreenWindow: Boolean = false,
    isLandscape: Boolean = false,
    initialPositionMs: Long = 0L,
    initialSpeed: Float = 1f,
    externalShowChrome: Boolean? = null,
    externalCommand: String? = null,
    onExternalCommandHandled: () -> Unit = {},
    onToggleExternalChrome: (() -> Unit)? = null,
    onPlaybackStateChanged: ((playing: Boolean, posMs: Long, durMs: Long, speed: Float, size: Pair<Int, Int>) -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    onToggleFullscreen: ((currentPosMs: Long, speed: Float) -> Unit)? = null,
    onRequestPip: ((currentPosMs: Long, speed: Float) -> Unit)? = null,
    onOpenExternal: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var isPlaying by remember(payload.mediaId) { mutableStateOf(true) }
    var isEnded by remember(payload.mediaId) { mutableStateOf(false) }
    var isMuted by remember(payload.mediaId) { mutableStateOf(false) }
    var playbackSpeed by remember(payload.mediaId) { mutableFloatStateOf(initialSpeed.coerceIn(0.5f, 2f)) }
    var isPrepared by remember(payload.mediaId) { mutableStateOf(false) }
    var isBuffering by remember(payload.mediaId) { mutableStateOf(false) }
    var hasVideoError by remember(payload.mediaId) { mutableStateOf(false) }
    var isOpeningExternal by remember(payload.mediaId) { mutableStateOf(false) }
    var durationMs by remember(payload.mediaId) { mutableLongStateOf(payload.durationMs) }
    var currentPosMs by remember(payload.mediaId) { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    var didApplyInitialSeek by remember(payload.mediaId) { mutableStateOf(false) }
    var streamDataSource by remember(payload.mediaId) { mutableStateOf<ZMedia2MediaDataSource?>(null) }
    var videoFile by remember(payload.mediaId) { mutableStateOf<File?>(null) }
    var videoSize by remember(payload.mediaId) { mutableStateOf(Pair(payload.width, payload.height)) }
    var videoViewRef by remember { mutableStateOf<android.widget.VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var streamInitialized by remember(payload.mediaId) { mutableStateOf(false) }

    var internalShowChrome by remember(payload.mediaId) { mutableStateOf(true) }
    var chromeInteractionTick by remember { mutableIntStateOf(0) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPreviewFraction by remember { mutableFloatStateOf(0f) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var doubleTapFeedback by remember { mutableStateOf<Int?>(null) }

    val controlsVisible = !isInPipMode && (externalShowChrome ?: internalShowChrome)

    fun seekToMs(targetMs: Long) {
        val clamped = if (durationMs > 0L) targetMs.coerceIn(0L, durationMs) else targetMs.coerceAtLeast(0L)
        currentPosMs = clamped
        isEnded = false
        val vv = videoViewRef
        if (vv != null) {
            runCatching { vv.seekTo(clamped.toInt()) }
        } else if (isPrepared) {
            runCatching { mediaPlayerRef?.seekTo(clamped.toInt()) }
        }
    }

    fun applySpeed(speed: Float) {
        playbackSpeed = speed
        val mp = mediaPlayerRef
        if (mp != null && isPrepared) {
            runCatching {
                val params = mp.playbackParams
                params.speed = speed
                mp.playbackParams = params
                if (!isPlaying) {
                    runCatching { mp.pause() }
                }
            }
        }
    }

    fun togglePlayPause() {
        chromeInteractionTick++
        if (isEnded) {
            seekToMs(0L)
            isPlaying = true
            isEnded = false
        } else {
            isPlaying = !isPlaying
        }
        val vv = videoViewRef
        if (vv != null) {
            runCatching { if (isPlaying) vv.start() else vv.pause() }
        } else if (isPrepared) {
            runCatching {
                if (isPlaying) mediaPlayerRef?.start() else mediaPlayerRef?.pause()
            }
        }
    }

    fun skipBy(deltaMs: Long) {
        chromeInteractionTick++
        seekToMs(currentPosMs + deltaMs)
        doubleTapFeedback = if (deltaMs < 0) -10 else 10
    }

    LaunchedEffect(doubleTapFeedback) {
        if (doubleTapFeedback != null) {
            delay(650)
            doubleTapFeedback = null
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, isScrubbing, showSpeedMenu, chromeInteractionTick, isFullscreenWindow) {
        val shouldAutoHide = isFullscreenWindow && controlsVisible
        val isActivePlayback = isPlaying && !isEnded && !isScrubbing && !showSpeedMenu
        if (shouldAutoHide && isActivePlayback) {
            delay(3200)
            internalShowChrome = false
        }
    }

    LaunchedEffect(externalCommand) {
        when (externalCommand) {
            "toggle_play" -> {
                togglePlayPause()
                onExternalCommandHandled()
            }
            "rewind_10" -> {
                skipBy(-10_000L)
                onExternalCommandHandled()
            }
            "forward_10" -> {
                skipBy(10_000L)
                onExternalCommandHandled()
            }
        }
    }

    LaunchedEffect(isPlaying, currentPosMs, durationMs, playbackSpeed, videoSize) {
        onPlaybackStateChanged?.invoke(isPlaying, currentPosMs, durationMs, playbackSpeed, videoSize)
    }

    LaunchedEffect(payload.mediaId, isCurrentPage) {
        val hasSource = streamDataSource != null || videoFile != null
        val needsLoad = isCurrentPage && !hasSource && !hasVideoError
        if (needsLoad) {
            val stream =
                withContext(Dispatchers.IO) {
                    ZMedia2MediaDataSource.open(context, payload.mediaId)
                }
            if (stream != null) {
                streamDataSource = stream
            } else {
                val exported =
                    withContext(Dispatchers.IO) {
                        ChatMediaStore.exportDecryptedToShareCache(
                            context,
                            payload.mediaId,
                            payload.fileName.ifBlank { "video_${System.currentTimeMillis()}.mp4" },
                        )
                    }
                if (exported?.exists() == true) {
                    videoFile = exported
                } else {
                    hasVideoError = true
                }
            }
        }
    }

    LaunchedEffect(isMuted, mediaPlayerRef) {
        val vol = if (isMuted) 0f else 1f
        runCatching { mediaPlayerRef?.setVolume(vol, vol) }
    }

    DisposableEffect(payload.mediaId) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            runCatching { mediaPlayerRef?.release() }
            mediaPlayerRef = null
            runCatching { streamDataSource?.close() }
            streamDataSource = null
            videoFile = null
        }
    }

    LaunchedEffect(isPlaying, isPrepared, isScrubbing, videoViewRef, mediaPlayerRef) {
        val hasPlayer = videoViewRef != null || mediaPlayerRef != null
        if (isPlaying && isPrepared && hasPlayer) {
            while (isActive) {
                if (!isScrubbing) {
                    runCatching {
                        val pos =
                            videoViewRef?.currentPosition?.toLong()
                                ?: mediaPlayerRef?.currentPosition?.toLong()
                                ?: 0L
                        currentPosMs = pos.coerceAtLeast(0L)
                    }
                }
                delay(200)
            }
        }
    }

    val handleSurfaceTap: () -> Unit = {
        chromeInteractionTick++
        if (onToggleExternalChrome != null) {
            onToggleExternalChrome()
        } else {
            internalShowChrome = !internalShowChrome
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(payload.mediaId, isInPipMode) {
                    if (!isInPipMode) {
                        detectTapGestures(
                            onTap = { handleSurfaceTap() },
                            onDoubleTap = { offset ->
                                val width = size.width.toFloat().coerceAtLeast(1f)
                                when {
                                    offset.x < width * 0.36f -> skipBy(-10_000L)
                                    offset.x > width * 0.64f -> skipBy(10_000L)
                                    else -> togglePlayPause()
                                }
                            },
                        )
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        val activeStream = streamDataSource
        val file = videoFile
        if (hasVideoError) {
            val videoExternalLauncher = rememberMediaExternalActionLauncher()
            VideoPlaybackErrorCard(
                payload = payload,
                isOpeningExternal = isOpeningExternal,
                onOpenExternally = {
                    if (onOpenExternal != null) {
                        onOpenExternal()
                    } else {
                        videoExternalLauncher.openExternally(
                            mediaId = payload.mediaId,
                            fileName = payload.fileName.ifBlank { "video_${System.currentTimeMillis()}.mp4" },
                            mimeType = payload.mimeType,
                        )
                    }
                },
            )
        } else if (activeStream != null && isCurrentPage) {
            StreamingVideoSurface(
                dataSource = activeStream,
                videoSize = videoSize,
                isMuted = isMuted,
                isBuffering = isBuffering,
                streamInitialized = streamInitialized,
                mediaPlayerRef = mediaPlayerRef,
                onStreamInitialized = { streamInitialized = true },
                onMediaPlayerCreated = { mp ->
                    mediaPlayerRef = mp
                    mp.setOnCompletionListener {
                        isPlaying = false
                        isEnded = true
                        internalShowChrome = true
                    }
                },
                onVideoSizeChanged = { w, h -> videoSize = w to h },
                onBufferingChanged = { isBuffering = it },
                onPrepared = { prepared ->
                    isPrepared = true
                    isBuffering = false
                    if (durationMs <= 0L) {
                        durationMs = prepared.duration.toLong().coerceAtLeast(0L)
                    }
                    if (!didApplyInitialSeek && initialPositionMs > 0L) {
                        didApplyInitialSeek = true
                        runCatching { prepared.seekTo(initialPositionMs.toInt()) }
                    }
                    if (playbackSpeed != 1f) {
                        applySpeed(playbackSpeed)
                    }
                    if (isPlaying) prepared.start()
                },
                onError = {
                    isPlaying = false
                    isBuffering = false
                    hasVideoError = true
                },
            )
        } else if (file != null && file.exists() && isCurrentPage) {
            LegacyVideoViewSurface(
                file = file,
                isMuted = isMuted,
                isPlaying = isPlaying,
                onVideoViewRef = { vv ->
                    videoViewRef = vv
                    vv.setOnCompletionListener {
                        isPlaying = false
                        isEnded = true
                        internalShowChrome = true
                    }
                },
                onMediaPlayerRef = { mediaPlayerRef = it },
                onPrepared = { mp ->
                    isPrepared = true
                    if (durationMs <= 0L) {
                        durationMs = mp.duration.toLong().coerceAtLeast(0L)
                    }
                    if (!didApplyInitialSeek && initialPositionMs > 0L) {
                        didApplyInitialSeek = true
                        runCatching { mp.seekTo(initialPositionMs.toInt()) }
                    }
                    if (playbackSpeed != 1f) {
                        applySpeed(playbackSpeed)
                    }
                    if (isPlaying) mp.start()
                },
                onError = {
                    isPlaying = false
                    hasVideoError = true
                    mediaPlayerRef = null
                },
            )
        } else {
            val initialThumb =
                remember(payload.mediaId) {
                    ChatMediaBitmapCache.getCached(payload.mediaId, 720)
                }
            val thumbBitmap by produceState<ImageBitmap?>(
                initialValue = initialThumb,
                key1 = payload.mediaId,
            ) {
                if (value == null && !ChatMediaBitmapCache.isKnownUndecodable(payload.mediaId, 720)) {
                    value =
                        withContext(Dispatchers.IO) {
                            ChatMediaBitmapCache.loadPayloadBitmap(context, payload, maxDimensionPx = 720)
                        }
                }
            }
            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap!!,
                    contentDescription = "Video preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                CircularProgressIndicator(color = Color.White)
            }
        }

        AnimatedVisibility(
            visible = doubleTapFeedback != null && !isInPipMode,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(220)),
            modifier =
                Modifier
                    .align(if ((doubleTapFeedback ?: 0) < 0) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 36.dp),
        ) {
            val isRewind = (doubleTapFeedback ?: 0) < 0
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.62f),
                modifier = Modifier.size(84.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (isRewind) Icons.Default.Replay10 else Icons.Default.Forward10,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                    Text(
                        text = if (isRewind) "-10s" else "+10s",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        val isPreparingPlayback = (isPlaying && !isPrepared) || isBuffering
        val showPreparingOverlay = isPreparingPlayback && !hasVideoError && !isInPipMode
        if (showPreparingOverlay && !controlsVisible) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Black.copy(alpha = 0.68f),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = if (isPrepared) "Buffering…" else "Preparing video…",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !hasVideoError,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.fillMaxSize(),
        ) {
            VideoViewerControlsOverlay(
                title = payload.fileName.ifBlank { "Video" },
                caption = caption,
                isPlaying = isPlaying,
                isPreparing = isPreparingPlayback,
                isEnded = isEnded,
                isMuted = isMuted,
                playbackSpeed = playbackSpeed,
                showSpeedMenu = showSpeedMenu,
                isScrubbing = isScrubbing,
                scrubFraction = scrubPreviewFraction,
                currentPosMs = currentPosMs,
                durationMs = durationMs,
                isFullscreenWindow = isFullscreenWindow,
                isLandscape = isLandscape,
                onClose = onClose,
                onTogglePlay = ::togglePlayPause,
                onRewind10 = { skipBy(-10_000L) },
                onForward10 = { skipBy(10_000L) },
                onToggleMute = {
                    chromeInteractionTick++
                    isMuted = !isMuted
                },
                onToggleSpeedMenu = {
                    chromeInteractionTick++
                    showSpeedMenu = !showSpeedMenu
                },
                onSelectSpeed = { speed ->
                    showSpeedMenu = false
                    chromeInteractionTick++
                    applySpeed(speed)
                },
                onScrubChange = { fraction ->
                    isScrubbing = true
                    scrubPreviewFraction = fraction
                    currentPosMs = (fraction * durationMs).toLong()
                },
                onScrubFinished = {
                    isScrubbing = false
                    chromeInteractionTick++
                    seekToMs((scrubPreviewFraction * durationMs).toLong())
                },
                onRequestPip = onRequestPip?.let { cb -> { cb(currentPosMs, playbackSpeed) } },
                onToggleFullscreen = onToggleFullscreen?.let { cb -> { cb(currentPosMs, playbackSpeed) } },
                onOpenExternal = onOpenExternal,
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun LegacyVideoViewSurface(
    file: File,
    isMuted: Boolean,
    isPlaying: Boolean,
    onVideoViewRef: (android.widget.VideoView) -> Unit,
    onMediaPlayerRef: (android.media.MediaPlayer) -> Unit,
    onPrepared: (android.media.MediaPlayer) -> Unit,
    onError: () -> Unit,
) {
    AndroidView(
        factory = { ctx ->
            android.widget.VideoView(ctx).apply {
                setVideoPath(file.absolutePath)
                setOnPreparedListener { mp ->
                    onMediaPlayerRef(mp)
                    mp.isLooping = true
                    val vol = if (isMuted) 0f else 1f
                    mp.setVolume(vol, vol)
                    onPrepared(mp)
                    if (isPlaying) start()
                }
                setOnErrorListener { _, _, _ ->
                    onError()
                    true
                }
                onVideoViewRef(this)
            }
        },
        update = { vv -> onVideoViewRef(vv) },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun StreamingVideoSurface(
    dataSource: ZMedia2MediaDataSource,
    videoSize: Pair<Int, Int>,
    isMuted: Boolean,
    isBuffering: Boolean,
    streamInitialized: Boolean,
    mediaPlayerRef: android.media.MediaPlayer?,
    onStreamInitialized: () -> Unit,
    onMediaPlayerCreated: (android.media.MediaPlayer) -> Unit,
    onVideoSizeChanged: (Int, Int) -> Unit,
    onBufferingChanged: (Boolean) -> Unit,
    onPrepared: (android.media.MediaPlayer) -> Unit,
    onError: () -> Unit,
) {
    val videoAspect =
        if (videoSize.first > 0 && videoSize.second > 0) {
            (videoSize.first.toFloat() / videoSize.second.toFloat()).coerceIn(0.4f, 2.5f)
        } else {
            16f / 9f
        }
    val latestStreamInitialized by rememberUpdatedState(streamInitialized)
    val latestMediaPlayerRef by rememberUpdatedState(mediaPlayerRef)
    val latestOnStreamInitialized by rememberUpdatedState(onStreamInitialized)
    val latestOnMediaPlayerCreated by rememberUpdatedState(onMediaPlayerCreated)
    val latestOnVideoSizeChanged by rememberUpdatedState(onVideoSizeChanged)
    val latestOnBufferingChanged by rememberUpdatedState(onBufferingChanged)
    val latestOnPrepared by rememberUpdatedState(onPrepared)
    val latestOnError by rememberUpdatedState(onError)
    val latestIsMuted by rememberUpdatedState(isMuted)
    val latestDataSource by rememberUpdatedState(dataSource)
    AndroidView(
        factory = { ctx ->
            android.view.SurfaceView(ctx).apply {
                holder.addCallback(
                    object : android.view.SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                            if (latestStreamInitialized) {
                                runCatching { latestMediaPlayerRef?.setDisplay(holder) }
                                return
                            }
                            latestOnStreamInitialized()
                            val mp = android.media.MediaPlayer()
                            val setupResult =
                                runCatching {
                                    mp.setDisplay(holder)
                                    mp.setDataSource(latestDataSource)
                                    mp.isLooping = true
                                    val vol = if (latestIsMuted) 0f else 1f
                                    mp.setVolume(vol, vol)
                                    mp.setOnVideoSizeChangedListener { _, w, h ->
                                        if (w > 0 && h > 0) latestOnVideoSizeChanged(w, h)
                                    }
                                    mp.setOnInfoListener { _, what, _ ->
                                        when (what) {
                                            android.media.MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                                                latestOnBufferingChanged(true)
                                                true
                                            }
                                            android.media.MediaPlayer.MEDIA_INFO_BUFFERING_END,
                                            android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START,
                                            -> {
                                                latestOnBufferingChanged(false)
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                                    mp.setOnPreparedListener { preparedMp -> latestOnPrepared(preparedMp) }
                                    mp.setOnErrorListener { _, _, _ ->
                                        latestOnError()
                                        true
                                    }
                                    latestOnBufferingChanged(true)
                                    mp.prepareAsync()
                                }
                            if (setupResult.isSuccess) {
                                latestOnMediaPlayerCreated(mp)
                            } else {
                                runCatching { mp.release() }
                                latestOnError()
                            }
                        }

                        override fun surfaceChanged(
                            holder: android.view.SurfaceHolder,
                            format: Int,
                            width: Int,
                            height: Int,
                        ) = Unit

                        override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                            runCatching { latestMediaPlayerRef?.setDisplay(null) }
                        }
                    },
                )
            }
        },
        modifier = Modifier.fillMaxWidth().aspectRatio(videoAspect),
    )
    if (isBuffering) {
        CircularProgressIndicator(
            color = Color.White,
            modifier = Modifier.size(44.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongParameterList")
@Composable
private fun VideoViewerControlsOverlay(
    title: String,
    caption: String,
    isPlaying: Boolean,
    isPreparing: Boolean,
    isEnded: Boolean,
    isMuted: Boolean,
    playbackSpeed: Float,
    showSpeedMenu: Boolean,
    isScrubbing: Boolean,
    scrubFraction: Float,
    currentPosMs: Long,
    durationMs: Long,
    isFullscreenWindow: Boolean,
    isLandscape: Boolean,
    onClose: (() -> Unit)?,
    onTogglePlay: () -> Unit,
    onRewind10: () -> Unit,
    onForward10: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeedMenu: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    onRequestPip: (() -> Unit)?,
    onToggleFullscreen: (() -> Unit)?,
    onOpenExternal: (() -> Unit)?,
) {
    val ytRed = Color(0xFFFF0033)
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.62f),
                        0.28f to Color.Black.copy(alpha = 0.14f),
                        0.68f to Color.Black.copy(alpha = 0.14f),
                        1f to Color.Black.copy(alpha = 0.80f),
                    ),
                ),
    ) {
        if (isFullscreenWindow) {
            VideoViewerTopBar(
                title = title,
                caption = caption,
                onClose = onClose,
                onRequestPip = onRequestPip,
                onOpenExternal = onOpenExternal,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }

        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onRewind10,
                modifier =
                    Modifier
                        .size(50.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
            ) {
                Icon(
                    imageVector = Icons.Default.Replay10,
                    contentDescription = "Rewind 10 seconds",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            IconButton(
                onClick = onTogglePlay,
                modifier =
                    Modifier
                        .size(72.dp)
                        .background(Color.Black.copy(alpha = 0.58f), CircleShape),
            ) {
                if (isPreparing) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp),
                    )
                } else {
                    Icon(
                        imageVector =
                            when {
                                isEnded -> Icons.Default.Replay
                                isPlaying -> Icons.Default.Pause
                                else -> Icons.Default.PlayArrow
                            },
                        contentDescription =
                            when {
                                isEnded -> "Replay"
                                isPlaying -> "Pause"
                                else -> "Play"
                            },
                        tint = Color.White,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }
            IconButton(
                onClick = onForward10,
                modifier =
                    Modifier
                        .size(50.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
            ) {
                Icon(
                    imageVector = Icons.Default.Forward10,
                    contentDescription = "Forward 10 seconds",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .then(
                        if (isFullscreenWindow) {
                            Modifier
                                .windowInsetsPadding(
                                    WindowInsets.navigationBarsIgnoringVisibility
                                        .union(WindowInsets.displayCutout)
                                        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                                ).padding(bottom = 14.dp, start = 16.dp, end = 16.dp)
                        } else {
                            Modifier.padding(bottom = 72.dp, start = 16.dp, end = 16.dp)
                        },
                    ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (isScrubbing && durationMs > 0L) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.8f),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(
                        text = ChatRichContentFormatter.formatAudioDuration((scrubFraction * durationMs).toLong()),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
            }

            if (durationMs > 0L) {
                val sliderFraction =
                    if (isScrubbing) {
                        scrubFraction.coerceIn(0f, 1f)
                    } else {
                        (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    }
                Slider(
                    value = sliderFraction,
                    onValueChange = onScrubChange,
                    onValueChangeFinished = onScrubFinished,
                    colors =
                        SliderDefaults.colors(
                            thumbColor = ytRed,
                            activeTrackColor = ytRed,
                            inactiveTrackColor = Color.White.copy(alpha = 0.34f),
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text =
                            "${ChatRichContentFormatter.formatAudioDuration(currentPosMs)} / " +
                                ChatRichContentFormatter.formatAudioDuration(durationMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    IconButton(onClick = onToggleMute, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (isMuted) "Unmute" else "Mute",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box {
                        Surface(
                            onClick = onToggleSpeedMenu,
                            shape = RoundedCornerShape(8.dp),
                            color = Color.White.copy(alpha = if (playbackSpeed != 1f) 0.24f else 0.14f),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Speed,
                                    contentDescription = "Playback speed",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = formatPlaybackSpeed(playbackSpeed),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showSpeedMenu,
                            onDismissRequest = onToggleSpeedMenu,
                        ) {
                            YOUTUBE_PLAYBACK_SPEEDS.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (option == 1f) "Normal (1×)" else formatPlaybackSpeed(option),
                                            fontWeight = if (option == playbackSpeed) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    },
                                    onClick = { onSelectSpeed(option) },
                                )
                            }
                        }
                    }

                    if (!isFullscreenWindow && onRequestPip != null) {
                        IconButton(onClick = onRequestPip, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Default.PictureInPictureAlt,
                                contentDescription = "Picture in picture",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    if (onToggleFullscreen != null) {
                        IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector =
                                    if (isFullscreenWindow && isLandscape) {
                                        Icons.Default.FullscreenExit
                                    } else {
                                        Icons.Default.Fullscreen
                                    },
                                contentDescription = if (isFullscreenWindow && isLandscape) "Exit fullscreen" else "Fullscreen",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoViewerTopBar(
    title: String,
    caption: String,
    onClose: (() -> Unit)?,
    onRequestPip: (() -> Unit)?,
    onOpenExternal: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.statusBarsIgnoringVisibility
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (onClose != null) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close player", tint = Color.White)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (caption.isNotBlank()) {
                Text(
                    text = caption,
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onRequestPip != null) {
            IconButton(onClick = onRequestPip) {
                Icon(
                    imageVector = Icons.Default.PictureInPictureAlt,
                    contentDescription = "Picture in picture",
                    tint = Color.White,
                )
            }
        }
        if (onOpenExternal != null) {
            IconButton(onClick = onOpenExternal) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Open in external player",
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun VideoPlaybackErrorCard(
    payload: ChatRichPayload,
    isOpeningExternal: Boolean,
    onOpenExternally: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF1E2328),
        modifier = Modifier.padding(24.dp),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Unable to preview this video in-app",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = ChatAttachmentHelper.resolveEffectiveMimeType(payload.fileName, payload.mimeType),
                color = Color(0xFF9CA3AF),
                style = MaterialTheme.typography.bodySmall,
            )
            Button(
                enabled = !isOpeningExternal,
                onClick = onOpenExternally,
            ) {
                if (isOpeningExternal) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open with external player")
            }
        }
    }
}

@Composable
private fun ZoomablePhotoPage(
    payload: ChatRichPayload,
    scale: Float,
    offset: Offset,
    onTap: () -> Unit,
    onScaleAndOffsetChange: (Float, Offset) -> Unit,
) {
    val context = LocalContext.current
    val initialBitmap =
        remember(payload.mediaId) {
            ChatMediaBitmapCache.getCached(payload.mediaId, ChatMediaBitmapCache.VIEWER_MAX_DIM_PX)
                ?: ChatMediaBitmapCache.getCached(payload.mediaId, ChatMediaBitmapCache.BUBBLE_MAX_DIM_PX)
        }
    val bitmap by produceState<ImageBitmap?>(
        initialValue = initialBitmap,
        key1 = payload.mediaId,
        key2 = payload.thumbnailBase64,
    ) {
        if (!ChatMediaBitmapCache.isKnownUndecodable(payload.mediaId, ChatMediaBitmapCache.VIEWER_MAX_DIM_PX)) {
            value =
                withContext(Dispatchers.IO) {
                    ChatMediaBitmapCache.loadPayloadBitmap(
                        context = context,
                        payload = payload,
                        maxDimensionPx = ChatMediaBitmapCache.VIEWER_MAX_DIM_PX,
                    )
                }
        }
    }

    val animatedDrawable by produceState<Drawable?>(
        initialValue = null,
        key1 = payload.mediaId,
        key2 = payload.mimeType,
    ) {
        value =
            if (ChatMediaBitmapCache.isAnimatedCandidate(payload)) {
                withContext(Dispatchers.IO) {
                    ChatMediaBitmapCache.loadAnimatedDrawable(context, payload)
                }
            } else {
                null
            }
    }

    val resolvedBitmap = bitmap
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .photoZoomGestures(
                    mediaId = payload.mediaId,
                    scale = scale,
                    offset = offset,
                    bitmap = resolvedBitmap,
                    onTap = onTap,
                    onScaleAndOffsetChange = onScaleAndOffsetChange,
                ),
        contentAlignment = Alignment.Center,
    ) {
        if (animatedDrawable != null) {
            ChatAnimatedMediaDrawableView(
                drawable = animatedDrawable!!,
                contentDescription = "Full photo",
                scaleType = ImageView.ScaleType.FIT_CENTER,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
            )
        } else if (resolvedBitmap != null) {
            Image(
                bitmap = resolvedBitmap,
                contentDescription = "Full photo",
                contentScale = ContentScale.Fit,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
            )
        } else {
            Text(
                text = "Photo unavailable",
                color = Color.White,
            )
        }
    }
}

@Composable
fun ChatAnimatedMediaDrawableView(
    drawable: Drawable,
    contentDescription: String?,
    scaleType: ImageView.ScaleType,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(drawable) {
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && drawable is AnimatedImageDrawable) {
                drawable.stop()
            }
        }
    }
    AndroidView(
        factory = { ctx ->
            ImageView(ctx).apply {
                this.scaleType = scaleType
                this.contentDescription = contentDescription
                isClickable = false
                isFocusable = false
                importantForAccessibility =
                    if (contentDescription.isNullOrBlank()) {
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    } else {
                        View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    }
                setImageDrawable(drawable)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && drawable is AnimatedImageDrawable) {
                    drawable.start()
                }
            }
        },
        update = { view ->
            if (view.drawable !== drawable) {
                view.setImageDrawable(drawable)
            }
            view.scaleType = scaleType
            view.contentDescription = contentDescription
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                drawable is AnimatedImageDrawable &&
                !drawable.isRunning
            ) {
                drawable.start()
            }
        },
        modifier = modifier,
    )
}

internal fun computeZoomedOffset(
    currentScale: Float,
    nextScale: Float,
    currentOffset: Offset,
    centroid: Offset,
    pan: Offset,
    containerSize: IntSize,
): Offset {
    if (nextScale <= ZOOM_ACTIVE_THRESHOLD) return Offset.Zero
    val safeCurrent = currentScale.coerceAtLeast(MIN_ZOOM_SCALE)
    val centerOffset = Offset(containerSize.width / 2f, containerSize.height / 2f)
    val focalPoint = centroid - centerOffset
    val zoomFactor = nextScale / safeCurrent
    return currentOffset + (focalPoint - currentOffset) * (1f - zoomFactor) + pan
}

internal fun clampPhotoZoomOffset(
    offset: Offset,
    scale: Float,
    containerSize: IntSize,
    bitmap: ImageBitmap?,
): Offset {
    if (scale <= ZOOM_ACTIVE_THRESHOLD || containerSize.width <= 0 || containerSize.height <= 0) {
        return Offset.Zero
    }
    val containerW = containerSize.width.toFloat()
    val containerH = containerSize.height.toFloat()
    val fittedW: Float
    val fittedH: Float
    if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
        val fitScale = min(containerW / bitmap.width.toFloat(), containerH / bitmap.height.toFloat())
        fittedW = bitmap.width * fitScale
        fittedH = bitmap.height * fitScale
    } else {
        fittedW = containerW
        fittedH = containerH
    }
    val maxPanX = ((fittedW * scale - containerW) / 2f).coerceAtLeast(0f)
    val maxPanY = ((fittedH * scale - containerH) / 2f).coerceAtLeast(0f)
    return Offset(
        x = offset.x.coerceIn(-maxPanX, maxPanX),
        y = offset.y.coerceIn(-maxPanY, maxPanY),
    )
}

@Composable
private fun Modifier.photoZoomGestures(
    mediaId: String,
    scale: Float,
    offset: Offset,
    bitmap: ImageBitmap?,
    onTap: () -> Unit,
    onScaleAndOffsetChange: (Float, Offset) -> Unit,
): Modifier {
    val currentScale by rememberUpdatedState(scale)
    val currentOffset by rememberUpdatedState(offset)
    val currentBitmap by rememberUpdatedState(bitmap)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnChange by rememberUpdatedState(onScaleAndOffsetChange)

    return this
        .pointerInput(mediaId) {
            detectTapGestures(
                onTap = { currentOnTap() },
                onDoubleTap = { tapOffset ->
                    val bmp = currentBitmap ?: return@detectTapGestures
                    if (currentScale > DOUBLE_TAP_RESET_THRESHOLD) {
                        currentOnChange(MIN_ZOOM_SCALE, Offset.Zero)
                    } else {
                        val rawOffset =
                            computeZoomedOffset(
                                currentScale = MIN_ZOOM_SCALE,
                                nextScale = PHOTO_DOUBLE_TAP_SCALE,
                                currentOffset = Offset.Zero,
                                centroid = tapOffset,
                                pan = Offset.Zero,
                                containerSize = size,
                            )
                        val clamped = clampPhotoZoomOffset(rawOffset, PHOTO_DOUBLE_TAP_SCALE, size, bmp)
                        currentOnChange(PHOTO_DOUBLE_TAP_SCALE, clamped)
                    }
                },
            )
        }
        .pointerInput(mediaId) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var localScale = currentScale
                var localOffset = currentOffset
                var panAccumulated = Offset.Zero
                var isTransforming = false
                val touchSlop = viewConfiguration.touchSlop

                do {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                    val bmp = currentBitmap ?: continue
                    val activePointers = event.changes.count { it.pressed }
                    val panChange = event.calculatePan()
                    if (!isTransforming && activePointers == 1 && localScale > ZOOM_ACTIVE_THRESHOLD) {
                        panAccumulated += panChange
                    }
                    val startedPan =
                        activePointers == 1 &&
                            localScale > ZOOM_ACTIVE_THRESHOLD &&
                            panAccumulated.getDistance() > touchSlop
                    if (activePointers >= 2 || startedPan) {
                        isTransforming = true
                    }
                    if (!isTransforming) continue

                    val zoomChange = if (activePointers >= 2) event.calculateZoom() else 1f
                    val rawCentroid =
                        if (activePointers >= 2) {
                            event.calculateCentroid(useCurrent = true)
                        } else {
                            Offset(size.width / 2f, size.height / 2f)
                        }
                    val centroid =
                        if (rawCentroid == Offset.Unspecified) {
                            Offset(size.width / 2f, size.height / 2f)
                        } else {
                            rawCentroid
                        }
                    val nextScale = (localScale * zoomChange).coerceIn(MIN_ZOOM_SCALE, MAX_ZOOM_SCALE)
                    val rawOffset =
                        computeZoomedOffset(
                            currentScale = localScale,
                            nextScale = nextScale,
                            currentOffset = localOffset,
                            centroid = centroid,
                            pan = panChange,
                            containerSize = size,
                        )
                    val nextOffset = clampPhotoZoomOffset(rawOffset, nextScale, size, bmp)
                    localScale = nextScale
                    localOffset = nextOffset
                    currentOnChange(nextScale, nextOffset)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })

                if (isTransforming && localScale <= ZOOM_ACTIVE_THRESHOLD) {
                    currentOnChange(MIN_ZOOM_SCALE, Offset.Zero)
                }
            }
        }
}
