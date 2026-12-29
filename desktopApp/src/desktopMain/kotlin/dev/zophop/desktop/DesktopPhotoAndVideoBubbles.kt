package dev.zophop.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DesktopPhotoBubbleContent(
    container: DesktopAppContainer,
    message: ChatMessageEntity,
    payload: ChatRichPayload,
    caption: String,
    textColor: Color,
    metaColor: Color,
    linkColor: Color,
    onOpenViewer: () -> Unit,
) {
    val hasLocalFile =
        remember(payload.mediaId, payload.fileName, payload.transferStatus) {
            payload.mediaId.isNotBlank() && container.resolveMediaFile(payload.mediaId, payload.fileName)?.exists() == true
        }
    val canDownloadInP2p =
        !container.isCompanionMode &&
            !hasLocalFile &&
            payload.blobId.isNotBlank() &&
            payload.blobEncryptionKey.isNotBlank()
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val cachedBitmap = remember(payload.mediaId) { DesktopMediaHelper.getCachedPayloadBitmap(payload) }
    val bitmap by
        produceState<ImageBitmap?>(initialValue = cachedBitmap, key1 = payload.mediaId, key2 = hasThumb, key3 = hasLocalFile) {
            if (value == null || hasLocalFile) {
                value = withContext(Dispatchers.IO) { DesktopMediaHelper.loadPayloadBitmap(container, payload) }
            }
        }
    val aspect =
        if (payload.width > 0 && payload.height > 0) {
            (payload.width.toFloat() / payload.height.toFloat()).coerceIn(0.65f, 1.8f)
        } else {
            4f / 3f
        }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .widthIn(min = 200.dp, max = 340.dp)
                    .aspectRatio(aspect)
                    .heightIn(max = 260.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable {
                        if (canDownloadInP2p && !ChatTransferState.isActiveTransfer(payload)) {
                            container.startBlobDownload(message)
                        } else {
                            onOpenViewer()
                        }
                    },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!,
                    contentDescription = payload.fileName.ifBlank { "Photo attachment" },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = metaColor, modifier = Modifier.size(32.dp))
                    Text(
                        ChatRichContentFormatter.formatByteSize(payload.sizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = metaColor,
                    )
                }
            }
            if (canDownloadInP2p) {
                DesktopBlobTransferOverlay(
                    payload = payload,
                    onStartOrResume = { container.startBlobDownload(message) },
                    onPause = { container.pauseBlobDownload(message) },
                    onCancel = { container.cancelBlobDownload(message) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            } else if (ChatTransferState.isActiveTransfer(payload) || ChatTransferState.isFailed(payload)) {
                DesktopTransferBadge(
                    payload = payload,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            }
        }
        if (caption.isNotBlank()) {
            DesktopLinkifiedText(text = caption, textColor = textColor, linkColor = linkColor)
        }
    }
}

@Composable
internal fun DesktopPhotoAlbumBubbleContent(
    container: DesktopAppContainer,
    items: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    textColor: Color,
    metaColor: Color,
    linkColor: Color,
    onTileClick: (Int) -> Unit,
) {
    val captionText =
        remember(items) {
            items
                .mapNotNull { (msg, _) -> msg.body.trim().takeIf { it.isNotBlank() } }
                .distinct()
                .joinToString("\n")
        }
    Column(
        modifier = Modifier.widthIn(min = 240.dp, max = 360.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        when (items.size) {
            2 ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    DesktopAlbumPhotoTile(container, items[0].second, metaColor, { onTileClick(0) }, Modifier.weight(1f).aspectRatio(1f))
                    DesktopAlbumPhotoTile(container, items[1].second, metaColor, { onTileClick(1) }, Modifier.weight(1f).aspectRatio(1f))
                }
            3 ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    DesktopAlbumPhotoTile(container, items[0].second, metaColor, { onTileClick(0) }, Modifier.fillMaxWidth().aspectRatio(1.65f))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        DesktopAlbumPhotoTile(container, items[1].second, metaColor, { onTileClick(1) }, Modifier.weight(1f).aspectRatio(1f))
                        DesktopAlbumPhotoTile(container, items[2].second, metaColor, { onTileClick(2) }, Modifier.weight(1f).aspectRatio(1f))
                    }
                }
            else -> {
                val extraOverlay = if (items.size > 4) "+${items.size - 3}" else ""
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        DesktopAlbumPhotoTile(container, items[0].second, metaColor, { onTileClick(0) }, Modifier.weight(1f).aspectRatio(1f))
                        DesktopAlbumPhotoTile(container, items[1].second, metaColor, { onTileClick(1) }, Modifier.weight(1f).aspectRatio(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        DesktopAlbumPhotoTile(container, items[2].second, metaColor, { onTileClick(2) }, Modifier.weight(1f).aspectRatio(1f))
                        DesktopAlbumPhotoTile(
                            container = container,
                            payload = items[3].second,
                            metaColor = metaColor,
                            onClick = { onTileClick(3) },
                            overlayText = extraOverlay,
                            modifier = Modifier.weight(1f).aspectRatio(1f),
                        )
                    }
                }
            }
        }
        if (captionText.isNotBlank()) {
            DesktopLinkifiedText(text = captionText, textColor = textColor, linkColor = linkColor)
        }
    }
}

@Composable
private fun DesktopAlbumPhotoTile(
    container: DesktopAppContainer,
    payload: ChatRichPayload,
    metaColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    overlayText: String = "",
) {
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val cachedBitmap = remember(payload.mediaId) { DesktopMediaHelper.getCachedPayloadBitmap(payload) }
    val bitmap by
        produceState<ImageBitmap?>(initialValue = cachedBitmap, key1 = payload.mediaId, key2 = hasThumb) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { DesktopMediaHelper.loadPayloadBitmap(container, payload) }
            }
        }
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = payload.fileName.ifBlank { "Photo" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = metaColor, modifier = Modifier.size(24.dp))
        }
        if (overlayText.isNotBlank()) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(overlayText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
            }
        } else if (ChatTransferState.isActiveTransfer(payload) || ChatTransferState.isFailed(payload) || ChatTransferState.isPaused(payload)) {
            val isActive = ChatTransferState.isActiveTransfer(payload)
            val isFailed = ChatTransferState.isFailed(payload)
            val pct =
                if (payload.totalChunks > 0) {
                    ((payload.completedChunks * 100) / payload.totalChunks).coerceIn(0, 100)
                } else {
                    0
                }
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (isActive) 0.28f else 0.42f)),
                contentAlignment = Alignment.Center,
            ) {
                if (isActive) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.62f),
                        modifier = Modifier.size(42.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (payload.totalChunks > 0 && pct > 0) {
                                CircularProgressIndicator(
                                    progress = { pct / 100f },
                                    color = Color.White,
                                    trackColor = Color.White.copy(alpha = 0.28f),
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(32.dp),
                                )
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            } else if (LocalDesktopListScrolling.current) {
                                Icon(
                                    imageVector = Icons.Default.CloudUpload,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(18.dp),
                                )
                            } else {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    trackColor = Color.White.copy(alpha = 0.24f),
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isFailed) Color(0xFFB91C1C).copy(alpha = 0.88f) else Color(0xFF92400E).copy(alpha = 0.88f),
                    ) {
                        Text(
                            text = if (isFailed) "Failed" else "Paused",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopVideoBubbleContent(
    container: DesktopAppContainer,
    message: ChatMessageEntity,
    payload: ChatRichPayload,
    caption: String,
    textColor: Color,
    metaColor: Color,
    linkColor: Color,
    onOpenVideo: () -> Unit,
) {
    val hasLocalFile =
        remember(payload.mediaId, payload.fileName, payload.transferStatus) {
            payload.mediaId.isNotBlank() && container.resolveMediaFile(payload.mediaId, payload.fileName)?.exists() == true
        }
    val canDownloadInP2p =
        !container.isCompanionMode &&
            !hasLocalFile &&
            payload.blobId.isNotBlank() &&
            payload.blobEncryptionKey.isNotBlank()
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val cachedThumb = remember(payload.mediaId) { DesktopMediaHelper.getCachedPayloadBitmap(payload) }
    val thumb by
        produceState<ImageBitmap?>(initialValue = cachedThumb, key1 = payload.mediaId, key2 = hasThumb, key3 = hasLocalFile) {
            if (value == null || hasLocalFile) {
                value = withContext(Dispatchers.IO) { DesktopMediaHelper.loadPayloadBitmap(container, payload) }
            }
        }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier =
                Modifier
                    .widthIn(min = 240.dp, max = 340.dp)
                    .height(190.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black)
                    .clickable {
                        if (canDownloadInP2p && !ChatTransferState.isActiveTransfer(payload)) {
                            container.startBlobDownload(message)
                        } else {
                            onOpenVideo()
                        }
                    },
            contentAlignment = Alignment.Center,
        ) {
            if (thumb != null) {
                Image(bitmap = thumb!!, contentDescription = "Video thumbnail", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Default.Videocam, contentDescription = null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(40.dp))
            }
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.58f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (canDownloadInP2p && !ChatTransferState.isActiveTransfer(payload)) Icons.Default.Download else Icons.Default.PlayArrow,
                    contentDescription = if (canDownloadInP2p) "Download video" else "Play video",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
            Row(
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Videocam, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                val label =
                    buildString {
                        if (payload.durationMs > 0L) append(ChatRichContentFormatter.formatAudioDuration(payload.durationMs))
                        if (payload.durationMs > 0L && payload.sizeBytes > 0L) append(" • ")
                        if (payload.sizeBytes > 0L) append(ChatRichContentFormatter.formatByteSize(payload.sizeBytes))
                    }.ifBlank { payload.fileName.ifBlank { "Video" } }
                Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
            if (canDownloadInP2p) {
                DesktopBlobTransferOverlay(
                    payload = payload,
                    onStartOrResume = { container.startBlobDownload(message) },
                    onPause = { container.pauseBlobDownload(message) },
                    onCancel = { container.cancelBlobDownload(message) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            } else if (ChatTransferState.isActiveTransfer(payload) || ChatTransferState.isFailed(payload)) {
                DesktopTransferBadge(payload = payload, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
        }
        if (caption.isNotBlank()) {
            DesktopLinkifiedText(text = caption, textColor = textColor, linkColor = linkColor)
        } else if (thumb == null && payload.fileName.isNotBlank()) {
            Text(payload.fileName, style = MaterialTheme.typography.labelSmall, color = metaColor)
        }
    }
}

@Composable
internal fun DesktopMediaViewerDialog(
    container: DesktopAppContainer,
    items: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onNotice: (String) -> Unit,
) {
    var index by remember(items, initialIndex) { mutableStateOf(initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))) }
    val current = items.getOrNull(index) ?: return
    val (msg, payload) = current
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val fullBitmap by
        produceState<ImageBitmap?>(initialValue = DesktopMediaHelper.getCachedPayloadBitmap(payload, preferFull = true), key1 = payload.mediaId, key2 = hasThumb) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { DesktopMediaHelper.loadPayloadBitmap(container, payload, preferFull = true) }
            }
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = Color.Black.copy(alpha = 0.94f),
            modifier =
                Modifier
                    .fillMaxSize()
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.Escape -> {
                                    onDismiss()
                                    true
                                }
                                Key.DirectionLeft -> {
                                    if (index > 0) index--
                                    true
                                }
                                Key.DirectionRight -> {
                                    if (index < items.lastIndex) index++
                                    true
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    },
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (fullBitmap != null) {
                    Image(
                        bitmap = fullBitmap!!,
                        contentDescription = payload.fileName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(56.dp),
                    )
                } else {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.align(Alignment.Center).size(64.dp),
                    )
                }
                Row(
                    modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = {
                        if (DesktopMediaHelper.saveMediaAs(container, payload)) {
                            onNotice("Image saved")
                        }
                    }) {
                        Icon(Icons.Default.Download, contentDescription = "Save image", tint = Color.White)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close viewer", tint = Color.White)
                    }
                }
                if (items.size > 1) {
                    Text(
                        "${index + 1} / ${items.size}",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        modifier = Modifier.align(Alignment.TopStart).padding(22.dp),
                    )
                    if (index > 0) {
                        IconButton(
                            onClick = { index-- },
                            modifier = Modifier.align(Alignment.CenterStart).padding(16.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous", tint = Color.White)
                        }
                    }
                    if (index < items.lastIndex) {
                        IconButton(
                            onClick = { index++ },
                            modifier = Modifier.align(Alignment.CenterEnd).padding(16.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next", tint = Color.White)
                        }
                    }
                }
                if (msg.body.isNotBlank()) {
                    Text(
                        msg.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 24.dp, start = 32.dp, end = 32.dp),
                    )
                }
            }
        }
    }
}
