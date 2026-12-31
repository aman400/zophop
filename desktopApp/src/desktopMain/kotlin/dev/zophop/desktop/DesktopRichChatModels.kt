package dev.zophop.desktop

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
