package dev.zophop.ui.chats

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ALBUM_TILE_SHAPE = RoundedCornerShape(8.dp)

/** Provided by the chat timeline LazyColumn so nested uploading/pending items pause heavy infinite animations while scrolling. */
val LocalChatListScrolling = compositionLocalOf { false }

/**
 * Static provider carrying a deferred scroll-state reader so parents wrapping a `LazyColumn`
 * never recompose the entire list on scroll start/stop.
 */
val LocalChatListScrollingProvider = androidx.compose.runtime.staticCompositionLocalOf<() -> Boolean> { { false } }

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
        if (value == null &&
            !ChatMediaBitmapCache.isKnownUndecodable(payload.mediaId, ChatMediaBitmapCache.THUMB_MAX_DIM_PX)
        ) {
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
                            } else {
                                ActiveIndeterminateTransferIcon()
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

@Composable
private fun ActiveIndeterminateTransferIcon() {
    val scrollingProvider = LocalChatListScrollingProvider.current
    val staticScrolling = LocalChatListScrolling.current
    val isListScrolling by
        remember(scrollingProvider, staticScrolling) {
            derivedStateOf { staticScrolling || scrollingProvider() }
        }
    if (isListScrolling) {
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
