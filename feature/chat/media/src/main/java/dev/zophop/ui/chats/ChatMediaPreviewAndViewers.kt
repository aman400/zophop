package dev.zophop.ui.chats

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import dev.zophop.core.ui.components.UI_PREFS_NAME
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Base64
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

private const val MIN_ZOOM_SCALE = 1f
private const val MAX_ZOOM_SCALE = 4f
private const val ZOOM_ACTIVE_THRESHOLD = 1.02f
private const val DOUBLE_TAP_RESET_THRESHOLD = 1.05f
private const val PHOTO_DOUBLE_TAP_SCALE = 2.5f
private const val PDF_DOUBLE_TAP_SCALE = 2.2f
private const val PDF_RENDER_TARGET_WIDTH_PX = 1620
private const val PDF_SCROLL_OVERFLOW_EPSILON_PX = 0.5f
private val ALBUM_TILE_SHAPE = RoundedCornerShape(8.dp)

/** Provided by the chat timeline LazyColumn so nested uploading/pending items pause heavy infinite animations while scrolling. */
val LocalChatListScrolling = compositionLocalOf { false }

@Composable
fun ChatPhotoAlbumBubbleContent(
    items: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    textColor: Color,
    metaColor: Color,
    onTileClick: (Int) -> Unit,
    onTileLongClick: (Int) -> Unit,
) {
    val captionText =
        remember(items) {
            items
                .mapNotNull { (msg, _) -> msg.body.trim().takeIf { it.isNotBlank() } }
                .distinct()
                .joinToString("\n")
        }

    Column(
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.testTag("chat_photo_album_grid"),
    ) {
        when (items.size) {
            2 -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    AlbumPhotoTile(
                        payload = items[0].second,
                        metaColor = metaColor,
                        onClick = { onTileClick(0) },
                        onLongClick = { onTileLongClick(0) },
                        modifier =
                            Modifier
                                .weight(1f)
                                .aspectRatio(1f),
                    )
                    AlbumPhotoTile(
                        payload = items[1].second,
                        metaColor = metaColor,
                        onClick = { onTileClick(1) },
                        onLongClick = { onTileLongClick(1) },
                        modifier =
                            Modifier
                                .weight(1f)
                                .aspectRatio(1f),
                    )
                }
            }
            3 -> {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    AlbumPhotoTile(
                        payload = items[0].second,
                        metaColor = metaColor,
                        onClick = { onTileClick(0) },
                        onLongClick = { onTileLongClick(0) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.65f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        AlbumPhotoTile(
                            payload = items[1].second,
                            metaColor = metaColor,
                            onClick = { onTileClick(1) },
                            onLongClick = { onTileLongClick(1) },
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                        )
                        AlbumPhotoTile(
                            payload = items[2].second,
                            metaColor = metaColor,
                            onClick = { onTileClick(2) },
                            onLongClick = { onTileLongClick(2) },
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                        )
                    }
                }
            }
            else -> {
                val extraOverlay = if (items.size > 4) "+${items.size - 3}" else ""
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        AlbumPhotoTile(
                            payload = items[0].second,
                            metaColor = metaColor,
                            onClick = { onTileClick(0) },
                            onLongClick = { onTileLongClick(0) },
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                        )
                        AlbumPhotoTile(
                            payload = items[1].second,
                            metaColor = metaColor,
                            onClick = { onTileClick(1) },
                            onLongClick = { onTileLongClick(1) },
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        AlbumPhotoTile(
                            payload = items[2].second,
                            metaColor = metaColor,
                            onClick = { onTileClick(2) },
                            onLongClick = { onTileLongClick(2) },
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                        )
                        AlbumPhotoTile(
                            payload = items[3].second,
                            metaColor = metaColor,
                            overlayText = extraOverlay,
                            onClick = { onTileClick(3) },
                            onLongClick = { onTileLongClick(3) },
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                        )
                    }
                }
            }
        }
        if (captionText.isNotBlank()) {
            Text(
                text = captionText,
                style =
                    MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp,
                        lineHeight = 21.5.sp,
                        letterSpacing = 0.2.sp,
                    ),
                color = textColor,
            )
        }
    }
}

@Composable
private fun AlbumPhotoTile(
    payload: ChatRichPayload,
    metaColor: Color,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    overlayText: String = "",
) {
    val context = LocalContext.current
    val isListScrolling = LocalChatListScrolling.current
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val initialCached =
        remember(payload.mediaId) {
            ChatMediaBitmapCache.getCached(payload.mediaId, ChatMediaBitmapCache.THUMB_MAX_DIM_PX)
        }
    val bitmap by produceState<ImageBitmap?>(
        initialValue = initialCached,
        key1 = payload.mediaId,
        key2 = hasThumb,
    ) {
        if (value == null) {
            value =
                withContext(Dispatchers.IO) {
                    ChatMediaBitmapCache.loadPayloadBitmap(
                        context = context,
                        payload = payload,
                        maxDimensionPx = ChatMediaBitmapCache.THUMB_MAX_DIM_PX,
                    )
                }
        }
    }

    val tileDescription = payload.fileName.ifBlank { "Album photo" }

    Box(
        modifier =
            modifier
                .clip(ALBUM_TILE_SHAPE)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .semantics { contentDescription = tileDescription }
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Default.PhotoLibrary,
                contentDescription = null,
                tint = metaColor,
                modifier = Modifier.size(28.dp),
            )
        }

        val isCancelled = ChatTransferState.isCancelled(payload)
        val isFailed = ChatTransferState.isFailed(payload)
        val isPaused = ChatTransferState.isPaused(payload)
        val isActive = ChatTransferState.isActiveTransfer(payload)
        val showTransferOverlay = isCancelled || isFailed || isPaused || isActive

        if (overlayText.isNotBlank()) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = overlayText,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        } else if (showTransferOverlay) {
            val pct =
                if (payload.totalChunks > 0) {
                    ((payload.completedChunks * 100) / payload.totalChunks).coerceIn(0, 100)
                } else {
                    0
                }
            val badgeBg =
                when {
                    isCancelled || isFailed -> Color(0xFFB91C1C).copy(alpha = 0.88f)
                    isPaused -> Color(0xFF92400E).copy(alpha = 0.88f)
                    else -> Color.Black.copy(alpha = 0.62f)
                }
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = if (isActive) 0.28f else 0.38f)),
                contentAlignment = Alignment.Center,
            ) {
                if (isActive) {
                    Surface(
                        shape = CircleShape,
                        color = badgeBg,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (payload.totalChunks > 0 && pct > 0) {
                                CircularProgressIndicator(
                                    progress = { pct / 100f },
                                    color = Color.White,
                                    trackColor = Color.White.copy(alpha = 0.28f),
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(34.dp),
                                )
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            } else if (isListScrolling) {
                                Icon(
                                    imageVector = Icons.Default.CloudUpload,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(20.dp),
                                )
                            } else {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    trackColor = Color.White.copy(alpha = 0.25f),
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                } else {
                    val badgeLabel =
                        when {
                            isCancelled -> "Cancelled"
                            isFailed -> "Failed"
                            isPaused && pct > 0 -> "Paused • $pct%"
                            else -> "Paused"
                        }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = badgeBg,
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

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
                    ImmichApiClient.computeSha1HexFrom { out ->
                        ChatMediaStore.decryptToStream(context, mediaId, out)
                    }
                }.getOrNull() ?: return@withContext
            val check =
                ImmichApiClient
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
                                            val targetPayload = currentPayload
                                            scope.launch {
                                                val resultMsg =
                                                    withContext(Dispatchers.IO) {
                                                        val sha1 =
                                                            runCatching {
                                                                ImmichApiClient.computeSha1HexFrom { out ->
                                                                    ChatMediaStore.decryptToStream(context, targetPayload.mediaId, out)
                                                                }
                                                            }.getOrNull() ?: return@withContext "Media file unavailable"
                                                        val bulkCheck =
                                                            ImmichApiClient
                                                                .checkBulkUpload(
                                                                    serverUrl = immichConfig.serverUrl,
                                                                    apiKey = immichConfig.apiKey,
                                                                    items = listOf(ImmichBulkCheckItem(targetPayload.mediaId, sha1)),
                                                                ).getOrNull()
                                                                ?.firstOrNull()
                                                        if (bulkCheck != null && bulkCheck.isDuplicate) {
                                                            ImmichMediaSyncStore.markMediaSaved(
                                                                context,
                                                                targetPayload.mediaId,
                                                                bulkCheck.assetId,
                                                            )
                                                            return@withContext "Already saved in Immich"
                                                        }
                                                        val stageDir = java.io.File(context.cacheDir, "immich_stage").apply { mkdirs() }
                                                        val rawName = targetPayload.fileName.ifBlank { "${targetPayload.mediaId}.jpg" }
                                                        val ext = rawName.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 10 }
                                                        val tempFile =
                                                            java.io.File.createTempFile(
                                                                "immich_",
                                                                if (ext != null) ".$ext" else ".bin",
                                                                stageDir,
                                                            )
                                                        try {
                                                            if (!ChatMediaStore.decryptToFile(context, targetPayload.mediaId, tempFile)) {
                                                                return@withContext "Media file unavailable"
                                                            }
                                                            val uploadRes =
                                                                ImmichApiClient.uploadAsset(
                                                                    serverUrl = immichConfig.serverUrl,
                                                                    apiKey = immichConfig.apiKey,
                                                                    file = tempFile,
                                                                    fileName = rawName,
                                                                    mimeType = targetPayload.mimeType,
                                                                    deviceAssetId = "zophop_${targetPayload.mediaId}",
                                                                )
                                                            uploadRes.fold(
                                                                onSuccess = {
                                                                    ImmichMediaSyncStore.markMediaSaved(
                                                                        context,
                                                                        targetPayload.mediaId,
                                                                        it.assetId,
                                                                    )
                                                                    "Saved to Immich"
                                                                },
                                                                onFailure = { it.message ?: "Immich upload failed" },
                                                            )
                                                        } finally {
                                                            tempFile.delete()
                                                        }
                                                    }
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
                                IconButton(
                                    onClick = {
                                        ChatAttachmentHelper.shareMediaFile(
                                            context = context,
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
    val coroutineScope = rememberCoroutineScope()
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
            VideoPlaybackErrorCard(
                payload = payload,
                isOpeningExternal = isOpeningExternal,
                onOpenExternally = {
                    if (onOpenExternal != null) {
                        onOpenExternal()
                    } else {
                        isOpeningExternal = true
                        coroutineScope.launch {
                            val exported =
                                withContext(Dispatchers.IO) {
                                    ChatMediaStore.exportDecryptedToShareCache(
                                        context,
                                        payload.mediaId,
                                        payload.fileName.ifBlank { "video_${System.currentTimeMillis()}.mp4" },
                                    )
                                }
                            isOpeningExternal = false
                            if (exported != null) {
                                ChatAttachmentHelper.openExportedFileWithSystemViewer(
                                    context = context,
                                    exported = exported,
                                    fileName = payload.fileName,
                                    mimeType = payload.mimeType,
                                )
                            } else {
                                Toast.makeText(context, "Attachment unavailable on device", Toast.LENGTH_SHORT).show()
                            }
                        }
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
                if (value == null) {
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
        value =
            withContext(Dispatchers.IO) {
                ChatMediaBitmapCache.loadPayloadBitmap(
                    context = context,
                    payload = payload,
                    maxDimensionPx = ChatMediaBitmapCache.VIEWER_MAX_DIM_PX,
                )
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

internal fun clampPdfZoomOffset(
    offset: Offset,
    scale: Float,
    containerSize: IntSize,
): Offset {
    if (scale <= ZOOM_ACTIVE_THRESHOLD || containerSize.width <= 0 || containerSize.height <= 0) {
        return Offset.Zero
    }
    val maxPanX = ((containerSize.width * (scale - 1f)) / 2f).coerceAtLeast(0f)
    val maxPanY = ((containerSize.height * (scale - 1f)) / 2f).coerceAtLeast(0f)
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

@Composable
private fun Modifier.pdfZoomGestures(
    mediaId: String,
    listState: LazyListState,
    zoomScale: Float,
    zoomOffset: Offset,
    onZoomChange: (Float, Offset) -> Unit,
): Modifier {
    val currentScale by rememberUpdatedState(zoomScale)
    val currentOffset by rememberUpdatedState(zoomOffset)
    val currentOnZoomChange by rememberUpdatedState(onZoomChange)

    return this
        .pointerInput(mediaId) {
            detectTapGestures(
                onDoubleTap = { tapOffset ->
                    if (currentScale > DOUBLE_TAP_RESET_THRESHOLD) {
                        currentOnZoomChange(MIN_ZOOM_SCALE, Offset.Zero)
                    } else {
                        val rawOffset =
                            computeZoomedOffset(
                                currentScale = MIN_ZOOM_SCALE,
                                nextScale = PDF_DOUBLE_TAP_SCALE,
                                currentOffset = Offset.Zero,
                                centroid = tapOffset,
                                pan = Offset.Zero,
                                containerSize = size,
                            )
                        val clamped = clampPdfZoomOffset(rawOffset, PDF_DOUBLE_TAP_SCALE, size)
                        currentOnZoomChange(PDF_DOUBLE_TAP_SCALE, clamped)
                    }
                },
            )
        }
        .pointerInput(mediaId, listState) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var localScale = currentScale
                var localOffset = currentOffset
                var panAccumulated = Offset.Zero
                var isTransforming = false
                val touchSlop = viewConfiguration.touchSlop

                do {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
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
                    val nextOffset = clampPdfZoomOffset(rawOffset, nextScale, size)
                    val verticalOverflow = rawOffset.y - nextOffset.y
                    if (nextScale > ZOOM_ACTIVE_THRESHOLD && abs(verticalOverflow) > PDF_SCROLL_OVERFLOW_EPSILON_PX) {
                        listState.dispatchRawDelta(verticalOverflow / nextScale)
                    }
                    localScale = nextScale
                    localOffset = nextOffset
                    currentOnZoomChange(nextScale, nextOffset)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })

                if (isTransforming && localScale <= ZOOM_ACTIVE_THRESHOLD) {
                    currentOnZoomChange(MIN_ZOOM_SCALE, Offset.Zero)
                }
            }
        }
}

@Composable
fun ChatPdfViewerDialog(
    payload: ChatRichPayload,
    caption: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val savePdfAction =
        rememberChatSaveMediaAction(
            permissionKind = ChatPermissionKind.FILES_AND_MEDIA,
            failureLabel = "Unable to save PDF",
        )
    var session by remember(payload.mediaId) { mutableStateOf<ChatPdfViewerSession?>(null) }
    var loadFinished by remember(payload.mediaId) { mutableStateOf(false) }

    LaunchedEffect(payload.mediaId) {
        loadFinished = false
        val opened =
            withContext(Dispatchers.IO) {
                ChatAttachmentHelper.openPdfViewerSession(context, payload.mediaId)
            }
        session = opened
        loadFinished = true
    }

    DisposableEffect(session) {
        val currentSession = session
        onDispose {
            currentSession?.close()
        }
    }

    val listState = rememberLazyListState()
    val totalPages = (session?.pageCount ?: payload.pageCount).coerceAtLeast(0)
    val currentPageNumber by remember(totalPages) {
        derivedStateOf {
            if (totalPages > 0) {
                (listState.firstVisibleItemIndex + 1).coerceIn(1, totalPages)
            } else {
                0
            }
        }
    }
    var zoomScale by remember(payload.mediaId) { mutableFloatStateOf(MIN_ZOOM_SCALE) }
    var zoomOffset by remember(payload.mediaId) { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFF14171A))
                    .testTag("chat_pdf_viewer_dialog"),
        ) {
            Surface(
                color = Color(0xFF1E2328),
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close PDF viewer",
                            tint = Color.White,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = payload.fileName.ifBlank { "PDF Document" },
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle =
                            buildString {
                                if (totalPages > 0) {
                                    append("Page $currentPageNumber / $totalPages • ")
                                }
                                append(ChatRichContentFormatter.formatByteSize(payload.sizeBytes))
                            }
                        Text(
                            text = subtitle,
                            color = Color.White.copy(alpha = 0.74f),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val canExportPdf =
                        !ChatTransferState.isActiveTransfer(payload) &&
                            !ChatTransferState.isPaused(payload) &&
                            !ChatTransferState.isCancelledOrFailed(payload)
                    if (canExportPdf) {
                        IconButton(
                            onClick = {
                                ChatAttachmentHelper.openFileWithSystemViewer(
                                    context = context,
                                    mediaId = payload.mediaId,
                                    fileName = payload.fileName,
                                    mimeType = payload.mimeType,
                                )
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Open externally",
                                tint = Color.White,
                            )
                        }
                        IconButton(
                            onClick = { savePdfAction(payload) },
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Save PDF",
                                tint = Color.White,
                            )
                        }
                        IconButton(
                            onClick = {
                                ChatAttachmentHelper.shareMediaFile(
                                    context = context,
                                    mediaId = payload.mediaId,
                                    fileName = payload.fileName,
                                    mimeType = payload.mimeType,
                                )
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share PDF",
                                tint = Color.White,
                            )
                        }
                    }
                }
            }

            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .pdfZoomGestures(
                            mediaId = payload.mediaId,
                            listState = listState,
                            zoomScale = zoomScale,
                            zoomOffset = zoomOffset,
                            onZoomChange = { nextScale, nextOffset ->
                                zoomScale = nextScale
                                zoomOffset = nextOffset
                            },
                        ),
                contentAlignment = Alignment.Center,
            ) {
                val activeSession = session
                when {
                    activeSession != null && activeSession.pageCount > 0 -> {
                        LazyColumn(
                            state = listState,
                            userScrollEnabled = zoomScale <= ZOOM_ACTIVE_THRESHOLD,
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(
                                        scaleX = zoomScale,
                                        scaleY = zoomScale,
                                        translationX = zoomOffset.x,
                                        translationY = zoomOffset.y,
                                    ),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(
                                count = activeSession.pageCount,
                                key = { idx -> "${payload.mediaId}_$idx" },
                            ) { pageIndex ->
                                PdfRenderedPageCard(
                                    session = activeSession,
                                    pageIndex = pageIndex,
                                    totalPages = activeSession.pageCount,
                                )
                            }
                        }
                    }
                    !loadFinished -> {
                        CircularProgressIndicator(color = Color.White)
                    }
                    else -> {
                        PdfViewerFallbackCard(
                            payload = payload,
                            onOpenExternally = {
                                ChatAttachmentHelper.openFileWithSystemViewer(
                                    context = context,
                                    mediaId = payload.mediaId,
                                    fileName = payload.fileName,
                                    mimeType = payload.mimeType,
                                )
                            },
                        )
                    }
                }
            }

            if (caption.isNotBlank()) {
                Surface(
                    color = Color(0xFF1E2328),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = caption,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfRenderedPageCard(
    session: ChatPdfViewerSession,
    pageIndex: Int,
    totalPages: Int,
) {
    val pageBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = session,
        key2 = pageIndex,
    ) {
        value =
            withContext(Dispatchers.IO) {
                session.renderPage(pageIndex, targetWidthPx = PDF_RENDER_TARGET_WIDTH_PX)?.asImageBitmap()
            }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color.White,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (pageBitmap != null) {
                Image(
                    bitmap = pageBitmap!!,
                    contentDescription = "PDF page ${pageIndex + 1}",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }
            }
            Surface(
                color = Color(0xFFF3F4F6),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Page ${pageIndex + 1} of $totalPages",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF4B5563),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun PdfViewerFallbackCard(
    payload: ChatRichPayload,
    onOpenExternally: () -> Unit,
) {
    val initialThumb =
        remember(payload.mediaId) {
            ChatMediaBitmapCache.getCached(payload.mediaId, ChatMediaBitmapCache.THUMB_MAX_DIM_PX)
        }
    val thumbBitmap by produceState<ImageBitmap?>(
        initialValue = initialThumb,
        key1 = payload.mediaId,
        key2 = payload.thumbnailBase64,
    ) {
        if (value == null) {
            value =
                payload.thumbnailBase64.takeIf { it.isNotBlank() }?.let { b64 ->
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val bytes = Base64.getDecoder().decode(b64)
                            ChatMediaBitmapCache.decodeSampledBitmap(
                                bytes,
                                ChatMediaBitmapCache.THUMB_MAX_DIM_PX,
                            )
                        }.getOrNull()
                    }
                }
        }
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF232930),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val resolvedThumb = thumbBitmap
            if (resolvedThumb != null) {
                Image(
                    bitmap = resolvedThumb,
                    contentDescription = "PDF page 1 thumbnail",
                    contentScale = ContentScale.Fit,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White),
                )
            } else {
                Icon(
                    imageVector = Icons.Default.PictureAsPdf,
                    contentDescription = null,
                    tint = Color(0xFFEF4444),
                    modifier = Modifier.size(48.dp),
                )
            }
            Text(
                text = payload.fileName.ifBlank { "PDF Document" },
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta =
                buildString {
                    if (payload.pageCount > 0) {
                        append("${payload.pageCount} ${if (payload.pageCount == 1) "page" else "pages"} • ")
                    }
                    append(ChatRichContentFormatter.formatByteSize(payload.sizeBytes))
                }
            Text(
                text = meta,
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = onOpenExternally) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Open in external app")
            }
        }
    }
}

const val MAX_MULTI_PHOTO_SELECTION = 30

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatMultiPhotoSendSheet(
    attachments: List<PreparedMediaAttachment>,
    onAddMore: () -> Unit,
    onRemoveAt: (Int) -> Unit,
    onSend: (caption: String) -> Unit,
    onDismiss: () -> Unit,
    preparingCount: Int = 0,
    caption: String? = null,
    onCaptionChange: ((String) -> Unit)? = null,
    isHdEnabled: Boolean = false,
    onToggleHd: (() -> Unit)? = null,
    onMoveItem: ((fromIndex: Int, toIndex: Int) -> Unit)? = null,
    maxSelection: Int = MAX_MULTI_PHOTO_SELECTION,
) {
    if (attachments.isEmpty() && preparingCount <= 0) return
    var localCaption by remember { mutableStateOf("") }
    val activeCaption = caption ?: localCaption
    val updateCaption: (String) -> Unit = { next ->
        if (onCaptionChange != null) onCaptionChange(next) else localCaption = next
    }
    val pageCount = attachments.size.coerceAtLeast(1)
    val pagerState = rememberPagerState(initialPage = 0) { pageCount }
    val thumbListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val totalBytes = remember(attachments) { attachments.sumOf { it.payload.sizeBytes } }
    val totalCount = attachments.size + preparingCount
    val canSend = attachments.isNotEmpty() && preparingCount == 0
    val accentColor = MaterialTheme.colorScheme.primary
    val onAccentColor = MaterialTheme.colorScheme.onPrimary

    LaunchedEffect(attachments.size) {
        if (attachments.isNotEmpty() && pagerState.currentPage >= attachments.size) {
            pagerState.scrollToPage(attachments.lastIndex)
        }
    }

    LaunchedEffect(pagerState.currentPage, attachments.size) {
        if (attachments.isNotEmpty()) {
            val target = pagerState.currentPage.coerceIn(0, attachments.lastIndex)
            thumbListState.animateScrollToItem((target - 1).coerceAtLeast(0))
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0B141A))
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .testTag("chat_multi_photo_send_sheet"),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                MultiPhotoSheetHeader(
                    attachmentsCount = attachments.size,
                    preparingCount = preparingCount,
                    totalBytes = totalBytes,
                    currentPage = pagerState.currentPage,
                    isHdEnabled = isHdEnabled,
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                    onDismiss = onDismiss,
                    onToggleHd = onToggleHd,
                    onRemoveCurrent = { onRemoveAt(pagerState.currentPage) },
                )

                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (attachments.isEmpty()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                color = accentColor,
                                trackColor = Color.White.copy(alpha = 0.18f),
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(38.dp),
                            )
                            Text(
                                text = "Optimizing $totalCount photo${if (totalCount == 1) "" else "s"}…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.82f),
                            )
                        }
                    } else {
                        MultiPhotoPager(
                            attachments = attachments,
                            pagerState = pagerState,
                        )
                    }
                }

                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF111B21).copy(alpha = 0.96f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (attachments.size > 1 && onMoveItem != null) {
                        MultiPhotoReorderBar(
                            currentIndex = pagerState.currentPage.coerceIn(0, attachments.lastIndex),
                            totalAttachments = attachments.size,
                            onMove = { from, to ->
                                onMoveItem(from, to)
                                scope.launch { pagerState.animateScrollToPage(to) }
                            },
                        )
                    }

                    MultiPhotoThumbnailStrip(
                        attachments = attachments,
                        currentPage = pagerState.currentPage,
                        preparingCount = preparingCount,
                        totalCount = totalCount,
                        maxSelection = maxSelection,
                        thumbListState = thumbListState,
                        accentColor = accentColor,
                        onAccentColor = onAccentColor,
                        onSelectIndex = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
                        onRemoveAt = onRemoveAt,
                        onAddMore = onAddMore,
                    )

                    MultiPhotoComposerRow(
                        activeCaption = activeCaption,
                        onCaptionChange = updateCaption,
                        attachmentsCount = attachments.size,
                        preparingCount = preparingCount,
                        canSend = canSend,
                        accentColor = accentColor,
                        onAccentColor = onAccentColor,
                        onSend = { onSend(activeCaption.trim()) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MultiPhotoSheetHeader(
    attachmentsCount: Int,
    preparingCount: Int,
    totalBytes: Long,
    currentPage: Int,
    isHdEnabled: Boolean,
    accentColor: Color,
    onAccentColor: Color,
    onDismiss: () -> Unit,
    onToggleHd: (() -> Unit)?,
    onRemoveCurrent: () -> Unit,
) {
    val titleText =
        when {
            attachmentsCount == 0 && preparingCount > 0 ->
                "Preparing $preparingCount Photo${if (preparingCount == 1) "" else "s"}…"
            attachmentsCount == 1 -> "Send Photo"
            else -> "Send $attachmentsCount Photos"
        }
    val subtitle =
        buildString {
            if (attachmentsCount > 0) {
                append(ChatRichContentFormatter.formatByteSize(totalBytes))
            }
            if (preparingCount > 0) {
                if (isNotEmpty()) append(" • ")
                append("Preparing $preparingCount more…")
            } else {
                append(" • End-to-end encrypted")
            }
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Close",
                tint = Color.White,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = titleText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (attachmentsCount > 1) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.White.copy(alpha = 0.14f),
            ) {
                Text(
                    text = "${currentPage + 1} / $attachmentsCount",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        if (onToggleHd != null) {
            Surface(
                onClick = onToggleHd,
                shape = RoundedCornerShape(10.dp),
                color = if (isHdEnabled) accentColor else Color.White.copy(alpha = 0.14f),
                border =
                    androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (isHdEnabled) accentColor else Color.White.copy(alpha = 0.45f),
                    ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Hd,
                        contentDescription = if (isHdEnabled) "HD quality enabled" else "Switch to HD quality",
                        tint = if (isHdEnabled) onAccentColor else Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (isHdEnabled) "HD" else "SD",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isHdEnabled) onAccentColor else Color.White,
                    )
                }
            }
        }
        if (attachmentsCount > 0) {
            IconButton(onClick = onRemoveCurrent) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Remove current photo",
                    tint = Color.White.copy(alpha = 0.88f),
                )
            }
        }
    }
}

@Composable
private fun MultiPhotoPager(
    attachments: List<PreparedMediaAttachment>,
    pagerState: androidx.compose.foundation.pager.PagerState,
) {
    HorizontalPager(
        state = pagerState,
        pageSpacing = 12.dp,
        modifier = Modifier.fillMaxSize(),
    ) { pageIndex ->
        val item = attachments[pageIndex]
        val previewBitmap = rememberPreparedPhotoBitmap(item, ChatMediaBitmapCache.BUBBLE_MAX_DIM_PX, preferThumbnail = false)
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF111B21)),
            contentAlignment = Alignment.Center,
        ) {
            if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap,
                    contentDescription = "Selected photo ${pageIndex + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                CircularProgressIndicator(
                    color = Color.White.copy(alpha = 0.7f),
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(28.dp),
                )
            }
            val metaLabel =
                buildString {
                    if (item.payload.width > 0 && item.payload.height > 0) {
                        append("${item.payload.width}×${item.payload.height}")
                        append(" • ")
                    }
                    append(ChatRichContentFormatter.formatByteSize(item.payload.sizeBytes))
                }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.Black.copy(alpha = 0.56f),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp),
            ) {
                Text(
                    text = metaLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun MultiPhotoReorderBar(
    currentIndex: Int,
    totalAttachments: Int,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
) {
    val canMoveLeft = currentIndex > 0
    val canMoveRight = currentIndex < totalAttachments - 1
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = { if (canMoveLeft) onMove(currentIndex, currentIndex - 1) },
            enabled = canMoveLeft,
            shape = RoundedCornerShape(16.dp),
            color = Color.White.copy(alpha = if (canMoveLeft) 0.12f else 0.05f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Icon(
                    Icons.Default.ChevronLeft,
                    contentDescription = "Move photo left",
                    tint = Color.White.copy(alpha = if (canMoveLeft) 0.9f else 0.35f),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    "Move",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = if (canMoveLeft) 0.9f else 0.35f),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = "Order ${currentIndex + 1} of $totalAttachments",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.65f),
        )
        Spacer(Modifier.width(10.dp))
        Surface(
            onClick = { if (canMoveRight) onMove(currentIndex, currentIndex + 1) },
            enabled = canMoveRight,
            shape = RoundedCornerShape(16.dp),
            color = Color.White.copy(alpha = if (canMoveRight) 0.12f else 0.05f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    "Move",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = if (canMoveRight) 0.9f else 0.35f),
                )
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = "Move photo right",
                    tint = Color.White.copy(alpha = if (canMoveRight) 0.9f else 0.35f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun MultiPhotoThumbnailStrip(
    attachments: List<PreparedMediaAttachment>,
    currentPage: Int,
    preparingCount: Int,
    totalCount: Int,
    maxSelection: Int,
    thumbListState: androidx.compose.foundation.lazy.LazyListState,
    accentColor: Color,
    onAccentColor: Color,
    onSelectIndex: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onAddMore: () -> Unit,
) {
    LazyRow(
        state = thumbListState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(
            items = attachments,
            key = { _, item -> item.payload.mediaId },
        ) { idx, item ->
            val isActive = idx == currentPage
            val thumbScale by animateFloatAsState(
                targetValue = if (isActive) 1.06f else 0.96f,
                animationSpec = tween(150),
                label = "thumb_scale",
            )
            val borderColor by animateColorAsState(
                targetValue = if (isActive) accentColor else Color.White.copy(alpha = 0.24f),
                animationSpec = tween(150),
                label = "thumb_border",
            )
            val resolvedThumb = rememberPreparedPhotoBitmap(item, ChatMediaBitmapCache.THUMB_MAX_DIM_PX, preferThumbnail = true)
            Box(
                modifier =
                    Modifier
                        .size(60.dp)
                        .graphicsLayer {
                            scaleX = thumbScale
                            scaleY = thumbScale
                        }
                        .clip(RoundedCornerShape(10.dp))
                        .border(
                            width = if (isActive) 2.5.dp else 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .background(Color(0xFF1F2C34))
                        .clickable { onSelectIndex(idx) },
            ) {
                if (resolvedThumb != null) {
                    Image(
                        bitmap = resolvedThumb,
                        contentDescription = "Thumbnail ${idx + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (attachments.size > 1) {
                    Surface(
                        shape = CircleShape,
                        color = if (isActive) accentColor else Color.Black.copy(alpha = 0.68f),
                        modifier =
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(3.dp)
                                .size(18.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.Bold,
                                color = if (isActive) onAccentColor else Color.White,
                            )
                        }
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.72f),
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(3.dp)
                            .size(20.dp)
                            .clickable { onRemoveAt(idx) },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove photo ${idx + 1}",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
        }
        if (preparingCount > 0) {
            items(preparingCount.coerceAtMost(6)) {
                Box(
                    modifier =
                        Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                            .background(Color(0xFF1F2C34)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = Color.White.copy(alpha = 0.75f),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (totalCount < maxSelection) {
            item(key = "add_more_photos_tile") {
                Surface(
                    onClick = onAddMore,
                    shape = RoundedCornerShape(10.dp),
                    color = Color.White.copy(alpha = 0.1f),
                    border =
                        androidx.compose.foundation.BorderStroke(
                            1.dp,
                            Color.White.copy(alpha = 0.28f),
                        ),
                    modifier = Modifier.size(60.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.AddPhotoAlternate,
                            contentDescription = "Add more photos",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiPhotoComposerRow(
    activeCaption: String,
    onCaptionChange: (String) -> Unit,
    attachmentsCount: Int,
    preparingCount: Int,
    canSend: Boolean,
    accentColor: Color,
    onAccentColor: Color,
    onSend: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = activeCaption,
            onValueChange = onCaptionChange,
            placeholder = {
                Text(
                    "Add a caption (optional)",
                    color = Color.White.copy(alpha = 0.56f),
                )
            },
            singleLine = false,
            maxLines = 3,
            shape = RoundedCornerShape(24.dp),
            colors =
                OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = Color(0xFF202C33),
                    unfocusedContainerColor = Color(0xFF202C33),
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.18f),
                    cursorColor = accentColor,
                ),
            modifier = Modifier.weight(1f),
        )
        Button(
            onClick = onSend,
            enabled = canSend,
            shape = RoundedCornerShape(24.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = onAccentColor,
                ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        ) {
            if (preparingCount > 0) {
                CircularProgressIndicator(
                    color = onAccentColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                )
            } else {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (attachmentsCount > 1) "Send ($attachmentsCount)" else "Send",
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun rememberPreparedPhotoBitmap(
    item: PreparedMediaAttachment,
    maxDimPx: Int,
    preferThumbnail: Boolean,
): ImageBitmap? {
    val cached =
        remember(item.payload.mediaId, maxDimPx) {
            ChatMediaBitmapCache.getCached(item.payload.mediaId, maxDimPx)
        }
    val bitmap by produceState<ImageBitmap?>(
        initialValue = cached,
        key1 = item.payload.mediaId,
        key2 = maxDimPx,
    ) {
        if (value == null) {
            value =
                withContext(Dispatchers.IO) {
                    val thumbDecoded =
                        item.payload.thumbnailBase64.takeIf { it.isNotBlank() }?.let { b64 ->
                            runCatching {
                                ChatMediaBitmapCache.decodeSampledBitmap(
                                    Base64.getDecoder().decode(b64),
                                    maxDimPx,
                                )
                            }.getOrNull()
                        }
                    if (preferThumbnail) {
                        thumbDecoded ?: ChatMediaBitmapCache.warmFromBytes(item.payload.mediaId, item.mediaBytes, maxDimPx)
                    } else {
                        if (item.mediaBytes.isNotEmpty()) {
                            ChatMediaBitmapCache.warmFromBytes(item.payload.mediaId, item.mediaBytes, maxDimPx)
                        } else {
                            thumbDecoded
                        }
                    }
                }
        }
    }
    return bitmap
}

@Composable
fun rememberChatSaveMediaAction(
    permissionKind: ChatPermissionKind,
    failureLabel: String,
): (ChatRichPayload) -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val uiPrefs = remember(context) { context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE) }
    var pendingSavePayload by remember { mutableStateOf<ChatRichPayload?>(null) }
    var rationaleState by remember { mutableStateOf<ChatPermissionRationaleState?>(null) }

    val executeSave: (ChatRichPayload) -> Unit = { target ->
        scope.launch {
            when (
                val res =
                    ChatAttachmentHelper.saveMediaToDownloadsResult(
                        context = context,
                        mediaId = target.mediaId,
                        fileName = target.fileName,
                        mimeType = target.mimeType,
                    )
            ) {
                is SaveMediaResult.Saved ->
                    Toast.makeText(context, "Saved to Downloads/ZopHop", Toast.LENGTH_SHORT).show()
                is SaveMediaResult.PermissionDenied -> {
                    rationaleState =
                        ChatPermissionRationaleState(
                            kind = permissionKind,
                            isPermanentlyDenied = false,
                            customReason = res.reason,
                        )
                }
                is SaveMediaResult.Failed ->
                    Toast.makeText(context, failureLabel, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val writeStorageLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val target = pendingSavePayload
            pendingSavePayload = null
            if (granted) {
                clearChatPermissionRequested(uiPrefs, permissionKind)
                rationaleState = null
                if (target != null) {
                    executeSave(target)
                }
            } else {
                rationaleState =
                    resolveChatPermissionRejectionState(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = permissionKind,
                        permissions = listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                        customReason = "Storage permission is required to save files to Downloads.",
                    )
            }
        }

    rationaleState?.let { activeRationale ->
        ChatPermissionRationaleDialog(
            state = activeRationale,
            onDismiss = {
                pendingSavePayload = null
                rationaleState = null
            },
            onOpenSettings = {
                pendingSavePayload = null
                rationaleState = null
                openChatAppSettings(context)
            },
            onRetryPermission = {
                rationaleState = null
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    markChatPermissionRequested(uiPrefs, permissionKind)
                    writeStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    pendingSavePayload?.let(executeSave)
                }
            },
        )
    }

    return { payload ->
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingSavePayload = payload
            if (shouldShowChatPermissionRationaleBeforeRequest(
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = permissionKind,
                    permissions = listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                )
            ) {
                rationaleState =
                    resolveChatPermissionRejectionState(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = permissionKind,
                        permissions = listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                        customReason = "Storage permission is required to save files to Downloads.",
                    )
            } else {
                markChatPermissionRequested(uiPrefs, permissionKind)
                writeStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        } else {
            clearChatPermissionRequested(uiPrefs, permissionKind)
            pendingSavePayload = payload
            executeSave(payload)
        }
    }
}

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun ChatUnsupportedFileViewerDialog(
    payload: ChatRichPayload,
    caption: String = "",
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val saveMediaAction =
        rememberChatSaveMediaAction(
            permissionKind = ChatPermissionKind.FILES_AND_MEDIA,
            failureLabel = "Unable to save file",
        )
    var isOpeningExternal by remember(payload.mediaId) { mutableStateOf(false) }

    val canExportFile =
        !ChatTransferState.isActiveTransfer(payload) &&
            !ChatTransferState.isPaused(payload) &&
            !ChatTransferState.isCancelledOrFailed(payload)
    val ext = remember(payload.fileName) {
        payload.fileName
            .substringAfterLast('.', "")
            .uppercase(Locale.ROOT)
            .take(6)
            .ifBlank { "FILE" }
    }
    val effectiveMime = remember(payload.fileName, payload.mimeType) {
        ChatAttachmentHelper.resolveEffectiveMimeType(payload.fileName, payload.mimeType)
    }
    val isApk = remember(payload.fileName, payload.mimeType) {
        ChatAttachmentHelper.isApkAttachment(payload)
    }
    val isAudio = remember(payload.fileName, payload.mimeType) {
        ChatAttachmentHelper.isAudioAttachment(payload)
    }
    val isArchive = remember(ext) {
        ext in setOf("ZIP", "RAR", "7Z", "TAR", "GZ")
    }
    val iconVector =
        when {
            isApk -> Icons.Default.Android
            isAudio -> Icons.Default.AudioFile
            isArchive -> Icons.Default.FolderZip
            else -> Icons.AutoMirrored.Filled.InsertDriveFile
        }
    val iconTint =
        if (isApk) Color(0xFF22C55E) else MaterialTheme.colorScheme.primary
    val primaryActionLabel =
        when {
            isApk -> "Install APK"
            isAudio -> "Play with audio app"
            else -> "Open with external app"
        }
    val descriptionText =
        when {
            !canExportFile ->
                "This file transfer is not complete yet. Wait for it to finish or retry the transfer before opening, saving, or sharing it."
            isApk ->
                "Android app package ($effectiveMime). Tap Install APK to launch Android's package installer, or save/share the file."
            isAudio ->
                "Audio file ($effectiveMime). Open it with a music or audio player on your device, save it to Downloads, or share it."
            else ->
                "No in-app preview available for $effectiveMime. You can open it using a compatible app on your device, save it to Downloads, or share it."
        }
    val launchShareFile: () -> Unit = {
        coroutineScope.launch {
            val exported = withContext(Dispatchers.IO) {
                ChatMediaStore.exportDecryptedToShareCache(
                    context,
                    payload.mediaId,
                    payload.fileName,
                )
            }
            if (exported != null) {
                ChatAttachmentHelper.shareExportedFile(
                    context = context,
                    exported = exported,
                    fileName = payload.fileName,
                    mimeType = payload.mimeType,
                )
            } else {
                Toast.makeText(context, "Attachment unavailable on device", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF14171A))
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("chat_unsupported_file_viewer_dialog"),
        ) {
            Surface(
                color = Color(0xFF1E2328),
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close viewer",
                            tint = Color.White,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                    ) {
                        Text(
                            text = payload.fileName.ifBlank { "Attachment" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${ChatRichContentFormatter.formatByteSize(payload.sizeBytes)} • $effectiveMime",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9CA3AF),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (canExportFile) {
                        IconButton(onClick = launchShareFile) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share File",
                                tint = Color.White,
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFF1E2328),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = iconTint.copy(alpha = 0.18f),
                            modifier = Modifier.size(60.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = iconVector,
                                    contentDescription = null,
                                    tint = iconTint,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        }

                        Text(
                            text = payload.fileName.ifBlank { "Attachment" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF2A2F35),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = ext,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = iconTint,
                                )
                                Text(
                                    text = "•",
                                    color = Color.Gray,
                                )
                                Text(
                                    text = ChatRichContentFormatter.formatByteSize(payload.sizeBytes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.LightGray,
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color(0xFF252A30),
                        ) {
                            Text(
                                text = effectiveMime,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFD1D5DB),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }

                        Text(
                            text = descriptionText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF9CA3AF),
                            textAlign = TextAlign.Center,
                        )

                        if (canExportFile) {
                            Spacer(modifier = Modifier.height(4.dp))

                            Button(
                                enabled = !isOpeningExternal,
                                onClick = {
                                    isOpeningExternal = true
                                    coroutineScope.launch {
                                        val exported = withContext(Dispatchers.IO) {
                                            ChatMediaStore.exportDecryptedToShareCache(
                                                context,
                                                payload.mediaId,
                                                payload.fileName,
                                            )
                                        }
                                        isOpeningExternal = false
                                        if (exported != null) {
                                            ChatAttachmentHelper.openExportedFileWithSystemViewer(
                                                context = context,
                                                exported = exported,
                                                fileName = payload.fileName,
                                                mimeType = payload.mimeType,
                                            )
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Attachment unavailable on device",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                },
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .testTag("unsupported_file_open_external_button"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                if (isOpeningExternal) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(primaryActionLabel)
                            }

                            if (isApk && !ChatAttachmentHelper.canRequestPackageInstalls(context)) {
                                TextButton(
                                    onClick = {
                                        ChatAttachmentHelper.openUnknownAppInstallSettings(context)
                                    },
                                ) {
                                    Text("Allow unknown app installs in Settings")
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = launchShareFile,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Share")
                                }

                                OutlinedButton(
                                    onClick = { saveMediaAction(payload) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Save")
                                }
                            }
                        }
                    }
                }
            }

            if (caption.isNotBlank()) {
                Surface(
                    color = Color(0xFF1E2328),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = caption,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}
