package dev.zophop.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatThreadSummary
import dev.zophop.plugin.p2p.P2pPeerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

internal val LocalDesktopListScrolling = compositionLocalOf { false }

private const val DESKTOP_FILE_COPY_BUFFER_BYTES = 64 * 1024
private const val DESKTOP_FILE_PROGRESS_INTERVAL_NS = 75_000_000L

internal data class DesktopPendingFileCopy(
    val fileName: String,
    val copiedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val queueIndex: Int = 1,
    val queueCount: Int = 1,
    val job: Job? = null,
)

@Composable
internal fun DesktopAttachmentProcessingBanner(
    state: DesktopPendingFileCopy?,
    palette: DesktopChatPalette,
    onCancel: () -> Unit,
) {
    AnimatedVisibility(
        visible = state != null,
        enter = fadeIn(tween(140)) + slideInVertically { it / 2 },
        exit = fadeOut(tween(110)),
    ) {
        val current = state ?: return@AnimatedVisibility
        val progress =
            if (current.totalBytes > 0L) {
                (current.copiedBytes.toFloat() / current.totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
        val subtitle =
            buildString {
                if (current.queueCount > 1) {
                    append("File ${current.queueIndex}/${current.queueCount} • ")
                }
                if (current.totalBytes > 0L) {
                    val pct = ((progress ?: 0f) * 100f).toInt()
                    append(
                        "${ChatRichContentFormatter.formatByteSize(current.copiedBytes)} / ${
                            ChatRichContentFormatter.formatByteSize(current.totalBytes)
                        } ($pct%)",
                    )
                } else {
                    append("Processing file…")
                }
            }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(palette.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = palette.accent,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Default.Description,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = current.fileName.ifBlank { "Preparing file…" },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                color = palette.accent,
                                trackColor = palette.accent.copy(alpha = 0.18f),
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                color = palette.accent,
                                trackColor = palette.accent.copy(alpha = 0.18f),
                            )
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onCancel) {
                        Text("Cancel", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

internal suspend fun copyFileWithProgress(
    source: File,
    target: File,
    onProgress: (copiedBytes: Long, totalBytes: Long) -> Unit,
) = withContext(Dispatchers.IO) {
    val ctx = coroutineContext
    val total = source.length().coerceAtLeast(0L)
    val buffer = ByteArray(DESKTOP_FILE_COPY_BUFFER_BYTES)
    var copied = 0L
    var lastEmitNs = 0L
    source.inputStream().use { input ->
        target.outputStream().use { output ->
            while (true) {
                ctx.ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                copied += read
                val now = System.nanoTime()
                if (lastEmitNs == 0L || (now - lastEmitNs) >= DESKTOP_FILE_PROGRESS_INTERVAL_NS) {
                    lastEmitNs = now
                    onProgress(copied, total)
                }
            }
            output.flush()
        }
    }
    onProgress(copied, total)
}

internal enum class DesktopChatFilter {
    ALL,
    UNREAD,
    STARRED,
}

internal enum class DesktopChatSortOption(
    val label: String,
) {
    RECENT("Most Recent"),
    UNREAD_FIRST("Unread First"),
    NAME_ASC("Name (A–Z)"),
}

internal sealed interface DesktopChatListItem {
    val chatId: String
    val title: String
    val timestamp: Long
    val unreadCount: Int
    val thread: ChatThreadSummary?

    data class PeerItem(
        val peer: P2pPeerConfig,
        override val chatId: String,
        override val title: String,
        override val timestamp: Long,
        override val unreadCount: Int,
        override val thread: ChatThreadSummary?,
        val isNearby: Boolean,
    ) : DesktopChatListItem

    data class SinkItem(
        override val thread: ChatThreadSummary,
    ) : DesktopChatListItem {
        override val chatId: String get() = thread.chatId
        override val title: String
            get() = thread.chatTitle.ifBlank { thread.lastSender }.ifBlank { thread.chatId }
        override val timestamp: Long get() = thread.lastTimestamp
        override val unreadCount: Int get() = thread.unreadCount
    }
}
