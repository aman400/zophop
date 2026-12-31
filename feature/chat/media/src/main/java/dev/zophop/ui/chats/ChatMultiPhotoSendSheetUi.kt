package dev.zophop.ui.chats

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import dev.zophop.core.ui.components.UI_PREFS_NAME
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Base64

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
