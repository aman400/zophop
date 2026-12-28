package dev.zophop.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.util.Locale

/**
 * Separate YouTube-style Desktop video player window with an always-on-top Mini PiP mode.
 *
 * Uses bundled JavaFX Media for in-app playback and falls back to the OS default player when needed.
 */
@Composable
internal fun DesktopVideoPlayerWindow(
    container: DesktopAppContainer,
    payload: ChatRichPayload,
    caption: String,
    onClose: () -> Unit,
    onNotice: (String) -> Unit,
) {
    var isPipMode by remember(payload.mediaId) { mutableStateOf(false) }
    val windowState =
        rememberWindowState(
            size = DpSize(900.dp, 580.dp),
            position = WindowPosition.Aligned(Alignment.Center),
        )

    LaunchedEffect(isPipMode) {
        if (isPipMode) {
            windowState.size = DpSize(400.dp, 260.dp)
            windowState.position = WindowPosition.Aligned(Alignment.BottomEnd)
        } else {
            windowState.size = DpSize(900.dp, 580.dp)
            windowState.position = WindowPosition.Aligned(Alignment.Center)
        }
    }

    val title = payload.fileName.ifBlank { "Video" }
    val hasThumb = payload.thumbnailBase64.isNotEmpty()
    val cachedThumb = remember(payload.mediaId) { DesktopMediaHelper.getCachedPayloadBitmap(payload, preferFull = true) }
    val previewBitmap by
        produceState<ImageBitmap?>(initialValue = cachedThumb, key1 = payload.mediaId, key2 = hasThumb) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { DesktopMediaHelper.loadPayloadBitmap(container, payload, preferFull = true) }
            }
        }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val videoFile by
        produceState<java.io.File?>(initialValue = null, key1 = payload.mediaId) {
            value = withContext(Dispatchers.IO) { container.resolveMediaFile(payload.mediaId, payload.fileName) }
        }
    val useEmbeddedPlayer = remember(videoFile) { videoFile?.exists() == true && DesktopJavaFxSupport.isAvailable() }
    val launchSystemPlayer: () -> Unit = {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { DesktopMediaHelper.openExternalFile(container, payload) }
            if (!ok) {
                onNotice("Video file not available locally")
            }
        }
    }

    val revealInFolder: () -> Unit = {
        scope.launch {
            val file = withContext(Dispatchers.IO) { container.resolveMediaFile(payload.mediaId, payload.fileName) }
            if (file != null && file.exists()) {
                val ok =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE_FILE_DIR)) {
                                Desktop.getDesktop().browseFileDirectory(file)
                            } else if (Desktop.isDesktopSupported() && file.parentFile != null) {
                                Desktop.getDesktop().open(file.parentFile)
                            }
                        }.isSuccess
                    }
                if (!ok) onNotice("Unable to open folder")
            } else {
                onNotice("Video file not available locally")
            }
        }
    }

    val ytRed = Color(0xFFFF0033)

    Window(
        onCloseRequest = onClose,
        state = windowState,
        title = if (isPipMode) "PiP • $title" else title,
        alwaysOnTop = isPipMode,
        resizable = true,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0F0F0F)),
        ) {
            val activeVideoFile = videoFile
            if (useEmbeddedPlayer && activeVideoFile != null) {
                DesktopEmbeddedVideoPlayer(
                    file = activeVideoFile,
                    fallbackThumbnail = previewBitmap,
                    compactMode = isPipMode,
                    onOpenExternal = launchSystemPlayer,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                // Stage thumbnail / video frame preview
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .clickable(onClick = launchSystemPlayer),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(if (isPipMode) 48.dp else 88.dp),
                        )
                    }

                    // YouTube-style scrim
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Black.copy(alpha = 0.65f),
                                        0.3f to Color.Black.copy(alpha = 0.14f),
                                        0.65f to Color.Black.copy(alpha = 0.18f),
                                        1f to Color.Black.copy(alpha = 0.88f),
                                    ),
                                ),
                    )

                    // Center YouTube Play Button
                    Surface(
                        onClick = launchSystemPlayer,
                        shape = RoundedCornerShape(if (isPipMode) 12.dp else 18.dp),
                        color = ytRed.copy(alpha = 0.92f),
                        modifier = Modifier.size(width = if (isPipMode) 56.dp else 82.dp, height = if (isPipMode) 38.dp else 56.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Play in system player",
                                tint = Color.White,
                                modifier = Modifier.size(if (isPipMode) 26.dp else 38.dp),
                            )
                        }
                    }
                }
            }

            // Top bar
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = if (isPipMode) 8.dp else 14.dp, vertical = if (isPipMode) 6.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = Color.White,
                        style = if (isPipMode) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!isPipMode) {
                        val meta =
                            buildString {
                                val ext = payload.fileName.substringAfterLast('.', "").uppercase(Locale.ROOT)
                                if (ext.isNotBlank()) append(ext)
                                if (payload.width > 0 && payload.height > 0) {
                                    if (isNotEmpty()) append(" • ")
                                    append("${payload.width}×${payload.height}")
                                }
                                if (payload.sizeBytes > 0L) {
                                    if (isNotEmpty()) append(" • ")
                                    append(ChatRichContentFormatter.formatByteSize(payload.sizeBytes))
                                }
                                if (caption.isNotBlank()) {
                                    if (isNotEmpty()) append(" • ")
                                    append(caption)
                                }
                            }
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { isPipMode = !isPipMode },
                    modifier = Modifier.size(if (isPipMode) 28.dp else 36.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape),
                ) {
                    Icon(
                        imageVector = if (isPipMode) Icons.Default.OpenInFull else Icons.Default.PictureInPictureAlt,
                        contentDescription = if (isPipMode) "Exit Mini PiP" else "Always-on-top Mini PiP",
                        tint = Color.White,
                        modifier = Modifier.size(if (isPipMode) 16.dp else 19.dp),
                    )
                }

                if (!isPipMode) {
                    IconButton(
                        onClick = revealInFolder,
                        modifier = Modifier.size(36.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape),
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "Show in folder", tint = Color.White, modifier = Modifier.size(19.dp))
                    }
                    IconButton(
                        onClick = {
                            if (DesktopMediaHelper.saveMediaAs(container, payload)) {
                                onNotice("Video saved")
                            }
                        },
                        modifier = Modifier.size(36.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape),
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "Save video", tint = Color.White, modifier = Modifier.size(19.dp))
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(if (isPipMode) 28.dp else 36.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close player", tint = Color.White, modifier = Modifier.size(if (isPipMode) 16.dp else 19.dp))
                }
            }

            // Bottom YouTube-style bar (shown when embedded JavaFX player is unavailable)
            if (!useEmbeddedPlayer) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = if (isPipMode) 10.dp else 18.dp, vertical = if (isPipMode) 8.dp else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isPipMode) 4.dp else 8.dp),
                ) {
                    // Visual YouTube red bar
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.25f)),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth(0.08f)
                                    .height(3.dp)
                                    .background(ytRed),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val durLabel =
                            if (payload.durationMs > 0L) {
                                ChatRichContentFormatter.formatAudioDuration(payload.durationMs)
                            } else {
                                ChatRichContentFormatter.formatByteSize(payload.sizeBytes)
                            }
                        if (!isPipMode) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = durLabel,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "Embedded video decoding isn't bundled on Desktop yet — click Play to open in your system player, or pin this window as PiP.",
                                    color = Color.White.copy(alpha = 0.62f),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Button(
                                onClick = launchSystemPlayer,
                                colors = ButtonDefaults.buttonColors(containerColor = ytRed, contentColor = Color.White),
                                shape = RoundedCornerShape(20.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Play in Player", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Text(
                                text = durLabel,
                                color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Surface(
                                onClick = launchSystemPlayer,
                                shape = RoundedCornerShape(12.dp),
                                color = ytRed,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    Text("Open", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
