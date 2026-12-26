package dev.zophop.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.ChatRichContentFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

internal const val DESKTOP_MAX_MEDIA_SELECTION = 30

@OptIn(ExperimentalComposeUiApi::class)
internal fun extractDroppedFiles(event: DragAndDropEvent): List<File> =
    runCatching {
        val transferable = event.awtTransferable
        if (!transferable.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
            return@runCatching emptyList()
        }
        @Suppress("UNCHECKED_CAST")
        val list =
            transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as? List<File>
        list.orEmpty().filter { it.exists() && it.isFile }
    }.getOrDefault(emptyList())

@OptIn(ExperimentalComposeUiApi::class)
internal fun hasDroppedFileFlavor(event: DragAndDropEvent): Boolean =
    runCatching {
        event.awtTransferable.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
    }.getOrDefault(false)

@Composable
internal fun DesktopMediaDropOverlay(
    visible: Boolean,
    title: String = "Drop photos, videos, or documents",
    subtitle: String = "Photos & videos open in preview before sending",
) {
    if (!visible) return
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0B141A).copy(alpha = 0.78f))
                .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        drawContent()
                        drawRoundRect(
                            color = accent,
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(20.dp.toPx(), 20.dp.toPx()),
                            style =
                                Stroke(
                                    width = 3.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f),
                                ),
                        )
                    },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(24.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.2f),
                    modifier = Modifier.size(68.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.AddPhotoAlternate,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.75f),
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DesktopMediaSendDialog(
    files: List<File>,
    caption: String,
    isHdEnabled: Boolean,
    onCaptionChange: (String) -> Unit,
    onToggleHd: () -> Unit,
    onAddMore: () -> Unit,
    onDropFiles: (List<File>) -> Unit = {},
    onRemoveAt: (Int) -> Unit,
    onMoveItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onSend: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (files.isEmpty()) return
    var activeIndex by remember { mutableIntStateOf(0) }
    var isDragOver by remember { mutableStateOf(false) }
    val safeIndex = activeIndex.coerceIn(0, files.lastIndex)
    val activeFile = files[safeIndex]
    val thumbListState = rememberLazyListState()
    val totalRawBytes = remember(files) { files.sumOf { it.length() } }
    val hasAnyImages = remember(files) { files.any { DesktopMediaHelper.isImageFile(it) } }
    val allImages = remember(files) { files.all { DesktopMediaHelper.isImageFile(it) } }
    val accentColor = MaterialTheme.colorScheme.primary
    val onAccentColor = MaterialTheme.colorScheme.onPrimary
    val dropTarget =
        remember(onDropFiles) {
            object : DragAndDropTarget {
                override fun onEntered(event: DragAndDropEvent) {
                    isDragOver = true
                }

                override fun onExited(event: DragAndDropEvent) {
                    isDragOver = false
                }

                override fun onEnded(event: DragAndDropEvent) {
                    isDragOver = false
                }

                override fun onDrop(event: DragAndDropEvent): Boolean {
                    isDragOver = false
                    val dropped =
                        extractDroppedFiles(event).filter {
                            it.extension.lowercase(Locale.ROOT) in PHOTO_VIDEO_EXTENSIONS
                        }
                    if (dropped.isNotEmpty()) {
                        onDropFiles(dropped)
                        return true
                    }
                    return false
                }
            }
        }

    LaunchedEffect(files.size) {
        if (activeIndex >= files.size) {
            activeIndex = files.lastIndex
        }
    }

    LaunchedEffect(safeIndex, files.size) {
        thumbListState.animateScrollToItem((safeIndex - 2).coerceAtLeast(0))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0B141A).copy(alpha = 0.96f))
                    .dragAndDropTarget(
                        shouldStartDragAndDrop = { event -> hasDroppedFileFlavor(event) },
                        target = dropTarget,
                    )
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.Escape -> {
                                onDismiss()
                                true
                            }
                            Key.DirectionLeft -> {
                                if (safeIndex > 0) activeIndex = safeIndex - 1
                                true
                            }
                            Key.DirectionRight -> {
                                if (safeIndex < files.lastIndex) activeIndex = safeIndex + 1
                                true
                            }
                            else -> false
                        }
                    },
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
            ) {
                // Top Header
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel",
                            tint = Color.White,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        val noun =
                            when {
                                allImages && files.size == 1 -> "Send Photo"
                                allImages -> "Send ${files.size} Photos"
                                files.size == 1 -> "Send Media"
                                else -> "Send ${files.size} Items"
                            }
                        Text(
                            text = noun,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val modeLabel =
                            when {
                                !hasAnyImages -> "Original quality"
                                isHdEnabled -> "HD quality (original)"
                                else -> "Standard (fast upload, max 1440px)"
                            }
                        Text(
                            text = "${ChatRichContentFormatter.formatByteSize(totalRawBytes)} • $modeLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (files.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = "${safeIndex + 1} / ${files.size}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }

                    if (hasAnyImages) {
                        Surface(
                            onClick = onToggleHd,
                            shape = RoundedCornerShape(10.dp),
                            color = if (isHdEnabled) accentColor else Color.White.copy(alpha = 0.12f),
                            border =
                                BorderStroke(
                                    1.dp,
                                    if (isHdEnabled) accentColor else Color.White.copy(alpha = 0.4f),
                                ),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Hd,
                                    contentDescription = if (isHdEnabled) "HD enabled" else "Enable HD",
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

                    if (files.size > 1) {
                        IconButton(onClick = { onRemoveAt(safeIndex) }) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Remove selected item",
                                tint = Color.White.copy(alpha = 0.88f),
                            )
                        }
                    }
                }

                // Main Preview Stage with Left / Right arrows
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val isImage = DesktopMediaHelper.isImageFile(activeFile)
                    val previewBitmap by produceState<ImageBitmap?>(
                        initialValue = null,
                        key1 = activeFile.absolutePath,
                        key2 = activeFile.lastModified(),
                    ) {
                        value =
                            if (isImage) {
                                withContext(Dispatchers.IO) {
                                    DesktopMediaHelper.loadFilePreviewBitmap(activeFile, maxDimPx = 1280)
                                }
                            } else {
                                null
                            }
                    }
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF111B21)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isImage) {
                            val bmp = previewBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = activeFile.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(8.dp),
                                )
                            } else {
                                CircularProgressIndicator(
                                    color = Color.White.copy(alpha = 0.72f),
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(24.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color.White.copy(alpha = 0.12f),
                                    modifier = Modifier.size(72.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Videocam,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(36.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = activeFile.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${activeFile.extension.uppercase(Locale.ROOT)} • ${ChatRichContentFormatter.formatByteSize(activeFile.length())}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.7f),
                                )
                            }
                        }

                        // Bottom filename / size pill inside stage
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.Black.copy(alpha = 0.56f),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                        ) {
                            Text(
                                text = "${activeFile.name} • ${ChatRichContentFormatter.formatByteSize(activeFile.length())}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                    }

                    if (files.size > 1 && safeIndex > 0) {
                        Surface(
                            onClick = { activeIndex = safeIndex - 1 },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.58f),
                            modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp).size(42.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = "Previous",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                    if (files.size > 1 && safeIndex < files.lastIndex) {
                        Surface(
                            onClick = { activeIndex = safeIndex + 1 },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.58f),
                            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(42.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Next",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                }

                // Bottom Dock: Reorder + Thumbnails + Caption + Send
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF111B21).copy(alpha = 0.98f))
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (files.size > 1) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                onClick = {
                                    if (safeIndex > 0) {
                                        onMoveItem(safeIndex, safeIndex - 1)
                                        activeIndex = safeIndex - 1
                                    }
                                },
                                enabled = safeIndex > 0,
                                shape = RoundedCornerShape(16.dp),
                                color = Color.White.copy(alpha = if (safeIndex > 0) 0.12f else 0.05f),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Icon(
                                        Icons.Default.ChevronLeft,
                                        contentDescription = "Move left",
                                        tint = Color.White.copy(alpha = if (safeIndex > 0) 0.9f else 0.35f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        "Move",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = if (safeIndex > 0) 0.9f else 0.35f),
                                    )
                                }
                            }
                            Text(
                                text = "Order ${safeIndex + 1} of ${files.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.65f),
                            )
                            val canMoveRight = safeIndex < files.lastIndex
                            Surface(
                                onClick = {
                                    if (canMoveRight) {
                                        onMoveItem(safeIndex, safeIndex + 1)
                                        activeIndex = safeIndex + 1
                                    }
                                },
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
                                        contentDescription = "Move right",
                                        tint = Color.White.copy(alpha = if (canMoveRight) 0.9f else 0.35f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    LazyRow(
                        state = thumbListState,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        itemsIndexed(
                            items = files,
                            key = { idx, file -> "${file.absolutePath}_$idx" },
                        ) { idx, file ->
                            val isActive = idx == safeIndex
                            val isImage = DesktopMediaHelper.isImageFile(file)
                            val scale by animateFloatAsState(
                                targetValue = if (isActive) 1.07f else 0.96f,
                                animationSpec = tween(140),
                                label = "desktop_thumb_scale",
                            )
                            val borderColor by animateColorAsState(
                                targetValue = if (isActive) accentColor else Color.White.copy(alpha = 0.25f),
                                animationSpec = tween(140),
                                label = "desktop_thumb_border",
                            )
                            val thumbBitmap by produceState<ImageBitmap?>(
                                initialValue = null,
                                key1 = file.absolutePath,
                                key2 = file.lastModified(),
                            ) {
                                value =
                                    if (isImage) {
                                        withContext(Dispatchers.IO) {
                                            DesktopMediaHelper.loadFilePreviewBitmap(file, maxDimPx = 160)
                                        }
                                    } else {
                                        null
                                    }
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .size(64.dp)
                                        .graphicsLayer {
                                            scaleX = scale
                                            scaleY = scale
                                        }
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(
                                            width = if (isActive) 2.5.dp else 1.dp,
                                            color = borderColor,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .background(Color(0xFF1F2C34))
                                        .clickable { activeIndex = idx },
                                contentAlignment = Alignment.Center,
                            ) {
                                val bmp = thumbBitmap
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = file.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else if (!isImage) {
                                    Icon(
                                        Icons.Default.Videocam,
                                        contentDescription = file.name,
                                        tint = Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                if (files.size > 1) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isActive) accentColor else Color.Black.copy(alpha = 0.7f),
                                        modifier = Modifier.align(Alignment.BottomStart).padding(3.dp).size(18.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                "${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                fontWeight = FontWeight.Bold,
                                                color = if (isActive) onAccentColor else Color.White,
                                            )
                                        }
                                    }
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.75f),
                                    modifier =
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(20.dp)
                                            .clickable { onRemoveAt(idx) },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Remove ${file.name}",
                                            tint = Color.White,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (files.size < DESKTOP_MAX_MEDIA_SELECTION) {
                            item(key = "desktop_add_more_media") {
                                Surface(
                                    onClick = onAddMore,
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color.White.copy(alpha = 0.1f),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                                    modifier = Modifier.size(64.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Default.AddPhotoAlternate,
                                            contentDescription = "Add more photos or videos",
                                            tint = Color.White,
                                            modifier = Modifier.size(26.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = caption,
                            onValueChange = onCaptionChange,
                            placeholder = {
                                Text("Add a caption (optional)", color = Color.White.copy(alpha = 0.56f))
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
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .onPreviewKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown &&
                                            event.key == Key.Enter &&
                                            !event.isShiftPressed
                                        ) {
                                            onSend()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                        )

                        Button(
                            onClick = onSend,
                            shape = RoundedCornerShape(24.dp),
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = accentColor,
                                    contentColor = onAccentColor,
                                ),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (files.size > 1) "Send (${files.size})" else "Send",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
            DesktopMediaDropOverlay(
                visible = isDragOver,
                title = "Drop to add photos or videos",
                subtitle = "Added to your current selection (max $DESKTOP_MAX_MEDIA_SELECTION)",
            )
        }
    }
}
