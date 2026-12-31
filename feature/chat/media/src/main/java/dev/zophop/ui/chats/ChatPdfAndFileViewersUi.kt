package dev.zophop.ui.chats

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Base64
import java.util.Locale
import kotlin.math.abs

private const val PDF_DOUBLE_TAP_SCALE = 2.2f
private const val PDF_RENDER_TARGET_WIDTH_PX = 1620
private const val PDF_SCROLL_OVERFLOW_EPSILON_PX = 0.5f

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
                    val pdfExternalLauncher = rememberMediaExternalActionLauncher()
                    val canExportPdf =
                        !ChatTransferState.isActiveTransfer(payload) &&
                            !ChatTransferState.isPaused(payload) &&
                            !ChatTransferState.isCancelledOrFailed(payload)
                    if (canExportPdf) {
                        IconButton(
                            onClick = {
                                pdfExternalLauncher.openExternally(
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
                                pdfExternalLauncher.shareExternally(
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
                        val fallbackExternalLauncher = rememberMediaExternalActionLauncher()
                        PdfViewerFallbackCard(
                            payload = payload,
                            onOpenExternally = {
                                fallbackExternalLauncher.openExternally(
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

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun ChatUnsupportedFileViewerDialog(
    payload: ChatRichPayload,
    caption: String = "",
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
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
    val fileExternalLauncher = rememberMediaExternalActionLauncher()
    val launchShareFile: () -> Unit = {
        fileExternalLauncher.shareExternally(
            mediaId = payload.mediaId,
            fileName = payload.fileName,
            mimeType = payload.mimeType,
        )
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
                                    fileExternalLauncher.openExternally(
                                        mediaId = payload.mediaId,
                                        fileName = payload.fileName,
                                        mimeType = payload.mimeType,
                                    )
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
