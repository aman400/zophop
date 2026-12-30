package dev.zophop.desktop

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.zophop.core.ui.storage.StorageEntryItem
import dev.zophop.core.ui.storage.StorageFileFilter
import dev.zophop.core.ui.storage.StorageViewMode
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Rect as SkiaRect
import org.jetbrains.skia.Surface as SkiaSurface

internal data class DesktopStorageFileEntry(
    val file: File,
    val mediaId: String,
    override val fileName: String,
    override val messageType: String,
    override val isOutgoing: Boolean,
    override val isOrphaned: Boolean,
    override val chatTitle: String,
    override val timestamp: Long,
    override val sizeBytes: Long,
    val formattedDate: String = "",
    val formattedSize: String = "",
    val thumbnailBase64: String = "",
    override val sender: String = "",
) : StorageEntryItem

internal data class DesktopStorageSnapshot(
    val mediaBytes: Long = 0L,
    val mediaCount: Int = 0,
    val profileBytes: Long = 0L,
    val tempCacheBytes: Long = 0L,
    val files: List<DesktopStorageFileEntry> = emptyList(),
) {
    val sentBytes: Long get() = files.filter { !it.isOrphaned && it.isOutgoing }.sumOf { it.sizeBytes }
    val sentCount: Int get() = files.count { !it.isOrphaned && it.isOutgoing }
    val receivedBytes: Long get() = files.filter { !it.isOrphaned && !it.isOutgoing }.sumOf { it.sizeBytes }
    val receivedCount: Int get() = files.count { !it.isOrphaned && !it.isOutgoing }
    val orphanBytes: Long get() = files.filter { it.isOrphaned }.sumOf { it.sizeBytes }
    val orphanCount: Int get() = files.count { it.isOrphaned }
    val photoBytes: Long get() = files.filter { it.messageType == ChatMessageType.PHOTO }.sumOf { it.sizeBytes }
    val videoBytes: Long get() = files.filter { it.messageType == ChatMessageType.VIDEO }.sumOf { it.sizeBytes }
    val docBytes: Long get() = files.filter { it.messageType == ChatMessageType.FILE }.sumOf { it.sizeBytes }
    val totalUsedBytes: Long get() = mediaBytes + profileBytes + tempCacheBytes
}

internal typealias DesktopStorageFilter = StorageFileFilter
internal typealias DesktopStorageViewMode = StorageViewMode

internal fun desktopTempCacheDirs(container: DesktopAppContainer): List<File> =
    listOf(
        File(container.appDirRoot, "blob_tmp"),
        File(System.getProperty("java.io.tmpdir"), "zophop_immich_pick"),
    )

internal fun cleanupDesktopTempCache(container: DesktopAppContainer): Long {
    var freed = 0L
    desktopTempCacheDirs(container).forEach { dir ->
        if (dir.exists()) {
            freed += directorySizeBytes(dir)
            runCatching { dir.deleteRecursively() }
        }
    }
    return freed
}

internal data class DesktopCleanupResult(
    val filesRemoved: Int,
    val bytesFreed: Long,
)

internal fun cleanupStaleFilesInDirs(
    dirs: List<File>,
    cutoffMs: Long,
): DesktopCleanupResult {
    var filesRemoved = 0
    var bytesFreed = 0L
    for (dir in dirs) {
        if (!dir.exists() || !dir.isDirectory) continue
        val entries = dir.listFiles() ?: continue
        for (entry in entries) {
            if (entry.isDirectory) {
                val sub = cleanupStaleFilesInDirs(listOf(entry), cutoffMs)
                filesRemoved += sub.filesRemoved
                bytesFreed += sub.bytesFreed
                if (entry.listFiles()?.isEmpty() == true) {
                    runCatching { entry.delete() }
                }
            } else if (entry.lastModified() in 1 until cutoffMs) {
                val len = entry.length()
                if (runCatching { entry.delete() }.getOrDefault(false)) {
                    filesRemoved++
                    bytesFreed += len
                }
            }
        }
    }
    return DesktopCleanupResult(filesRemoved = filesRemoved, bytesFreed = bytesFreed)
}

internal suspend fun runDesktopScheduledCleanup(
    container: DesktopAppContainer,
    nowMs: Long = System.currentTimeMillis(),
): DesktopCleanupResult =
    withContext(Dispatchers.IO) {
        val cutoffMs = nowMs - 60L * 60L * 1000L
        val staleResult =
            cleanupStaleFilesInDirs(
                dirs = desktopTempCacheDirs(container),
                cutoffMs = cutoffMs,
            )
        val snapshot = loadDesktopStorageSnapshot(container)
        var orphanFiles = 0
        var orphanBytes = 0L
        for (entry in snapshot.files) {
            if (!entry.isOrphaned) continue
            if (entry.timestamp > 0L && entry.timestamp > cutoffMs) continue
            val len = entry.file.length()
            if (runCatching { entry.file.delete() }.getOrDefault(false)) {
                orphanFiles++
                orphanBytes += len
            }
        }
        val totalFiles = staleResult.filesRemoved + orphanFiles
        val totalBytes = staleResult.bytesFreed + orphanBytes
        container.settingsStorage.putString(KEY_LAST_CLEANUP_EPOCH_MS, nowMs.toString())
        container.settingsStorage.putString(KEY_LAST_CLEANUP_FILES, totalFiles.toString())
        container.settingsStorage.putString(KEY_LAST_CLEANUP_BYTES, totalBytes.toString())
        DesktopCleanupResult(filesRemoved = totalFiles, bytesFreed = totalBytes)
    }

internal const val KEY_AUTO_CLEANUP_ENABLED = "storage_auto_cleanup_enabled"
internal const val KEY_LAST_CLEANUP_EPOCH_MS = "storage_last_cleanup_epoch_ms"
internal const val KEY_LAST_CLEANUP_FILES = "storage_last_cleanup_files"
internal const val KEY_LAST_CLEANUP_BYTES = "storage_last_cleanup_bytes"
internal const val KEY_KEPT_MEDIA_IDS = "storage_kept_media_ids"
internal const val DESKTOP_THUMBNAIL_MAX_DIM = 160
internal const val DESKTOP_THUMBNAIL_RAW_CAP_BYTES = 8L * 1024L * 1024L
internal const val DESKTOP_MANUAL_ORPHAN_GRACE_MS = 60L * 1000L

internal fun getDesktopKeptMediaIds(container: DesktopAppContainer): Set<String> {
    val raw = container.settingsStorage.getString(KEY_KEPT_MEDIA_IDS)
    if (raw.isBlank()) return emptySet()
    return raw.split('\n').mapNotNull { it.trim().takeIf(String::isNotEmpty) }.toSet()
}

internal fun markDesktopMediaKept(
    container: DesktopAppContainer,
    mediaId: String,
) {
    val clean = mediaId.trim()
    if (clean.isEmpty()) return
    val updated = getDesktopKeptMediaIds(container) + clean
    container.settingsStorage.putString(KEY_KEPT_MEDIA_IDS, updated.joinToString("\n"))
}

internal fun unmarkDesktopMediaKept(
    container: DesktopAppContainer,
    mediaId: String,
) {
    val clean = mediaId.trim()
    if (clean.isEmpty()) return
    val current = getDesktopKeptMediaIds(container)
    if (clean !in current) return
    val updated = current - clean
    container.settingsStorage.putString(KEY_KEPT_MEDIA_IDS, updated.joinToString("\n"))
}

internal suspend fun isDesktopMediaReferencedElsewhere(
    container: DesktopAppContainer,
    mediaId: String,
    excludingMessageId: String,
): Boolean {
    val clean = mediaId.trim()
    if (clean.isEmpty()) return false
    var afterTs = -1L
    var afterId = ""
    while (true) {
        val page = container.chatRepository.getMessagesPageAfter(afterTs, afterId, 500)
        if (page.isEmpty()) break
        for (msg in page) {
            if (msg.id == excludingMessageId || msg.isDeleted || msg.payloadJson.isBlank()) continue
            val payload = ChatRichContentCodec.parsePayload(msg.payloadJson) ?: continue
            if (payload.mediaId.trim() == clean) return true
        }
        val last = page.last()
        afterTs = last.timestamp
        afterId = last.id
        if (page.size < 500) break
    }
    return false
}

internal fun decodeDesktopThumbnail(
    entry: DesktopStorageFileEntry,
    isImage: Boolean,
): ImageBitmap? {
    if (entry.thumbnailBase64.isNotBlank()) {
        val decoded =
            runCatching {
                val bytes = Base64.getDecoder().decode(entry.thumbnailBase64)
                downsampleSkiaImage(SkiaImage.makeFromEncoded(bytes))
            }.getOrNull()
        if (decoded != null) return decoded
    }
    if (!isImage || entry.sizeBytes > DESKTOP_THUMBNAIL_RAW_CAP_BYTES) return null
    return runCatching {
        val bytes = entry.file.readBytes()
        downsampleSkiaImage(SkiaImage.makeFromEncoded(bytes))
    }.getOrNull()
}

internal fun downsampleSkiaImage(src: SkiaImage): ImageBitmap {
    val w = src.width
    val h = src.height
    if (w <= DESKTOP_THUMBNAIL_MAX_DIM && h <= DESKTOP_THUMBNAIL_MAX_DIM) {
        return src.use { it.toComposeImageBitmap() }
    }
    val scale = DESKTOP_THUMBNAIL_MAX_DIM.toFloat() / maxOf(w, h).toFloat()
    val targetW = (w * scale).toInt().coerceAtLeast(1)
    val targetH = (h * scale).toInt().coerceAtLeast(1)
    return src.use { image ->
        SkiaSurface.makeRasterN32Premul(targetW, targetH).use { surface ->
            surface.canvas.drawImageRect(
                image,
                SkiaRect.makeWH(w.toFloat(), h.toFloat()),
                SkiaRect.makeWH(targetW.toFloat(), targetH.toFloat()),
            )
            surface.makeImageSnapshot().use { it.toComposeImageBitmap() }
        }
    }
}

internal const val CLEANUP_INTERVAL_MS = 24L * 60L * 60L * 1000L
internal const val CLEANUP_POLL_MS = 6L * 60L * 60L * 1000L

internal object DesktopStorageCleanupScheduler {
    private var started = false

    fun isEnabled(container: DesktopAppContainer): Boolean =
        container.settingsStorage.getBoolean(KEY_AUTO_CLEANUP_ENABLED, true)

    fun setEnabled(container: DesktopAppContainer, enabled: Boolean) {
        container.settingsStorage.putBoolean(KEY_AUTO_CLEANUP_ENABLED, enabled)
    }

    fun getLastCleanupSummary(container: DesktopAppContainer): Triple<Long, Int, Long>? {
        val epoch = container.settingsStorage.getString(KEY_LAST_CLEANUP_EPOCH_MS, "").toLongOrNull() ?: 0L
        if (epoch <= 0L) return null
        val files = container.settingsStorage.getString(KEY_LAST_CLEANUP_FILES, "0").toIntOrNull() ?: 0
        val bytes = container.settingsStorage.getString(KEY_LAST_CLEANUP_BYTES, "0").toLongOrNull() ?: 0L
        return Triple(epoch, files, bytes)
    }

    fun start(container: DesktopAppContainer) {
        if (started) return
        started = true
        container.scope.launch(Dispatchers.IO) {
            delay(30_000L)
            while (isActive) {
                if (isEnabled(container)) {
                    val nowMs = System.currentTimeMillis()
                    val lastMs = container.settingsStorage.getString(KEY_LAST_CLEANUP_EPOCH_MS, "").toLongOrNull() ?: 0L
                    if (nowMs - lastMs >= CLEANUP_INTERVAL_MS) {
                        runCatching { runDesktopScheduledCleanup(container, nowMs) }
                    }
                }
                delay(CLEANUP_POLL_MS)
            }
        }
    }
}

internal suspend fun loadDesktopStorageSnapshot(container: DesktopAppContainer): DesktopStorageSnapshot =
    withContext(Dispatchers.IO) {
        val dateFormat = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        val diskFiles = container.mediaDir.listFiles()?.filter { it.isFile }.orEmpty()
        val profileBytes = directorySizeBytes(container.profileDir)
        val tempCacheBytes = desktopTempCacheDirs(container).sumOf(::directorySizeBytes)

        val refsByMediaId = HashMap<String, DesktopStorageFileEntry>()
        val diskByKey = HashMap<String, File>()
        for (f in diskFiles) {
            val baseKey = f.nameWithoutExtension.ifBlank { f.name }
            diskByKey[f.name] = f
            diskByKey.putIfAbsent(baseKey, f)
        }

        val matchedFiles = HashSet<String>()
        var afterTs = Long.MIN_VALUE
        var afterId = ""
        val keptMediaIds = getDesktopKeptMediaIds(container)
        val keptByMediaId = linkedMapOf<String, DesktopStorageFileEntry>()
        while (true) {
            val page = container.chatRepository.getMessagesPageAfter(afterTs, afterId, 500)
            if (page.isEmpty()) break
            for (msg in page) {
                if (msg.payloadJson.isBlank()) continue
                val payload = ChatRichContentCodec.parsePayload(msg.payloadJson) ?: continue
                val mediaId = payload.mediaId.trim()
                if (mediaId.isBlank()) continue
                val resolved =
                    container.resolveMediaFile(mediaId, payload.fileName)
                        ?.takeIf { it.exists() && it.isFile }
                        ?: diskByKey[mediaId]
                        ?: continue
                if (msg.isDeleted) {
                    if (mediaId in keptMediaIds && mediaId !in refsByMediaId) {
                        matchedFiles.add(resolved.absolutePath)
                        val prev = keptByMediaId[mediaId]
                        if (prev == null || msg.timestamp > prev.timestamp) {
                            val fileSize = resolved.length()
                            keptByMediaId[mediaId] =
                                DesktopStorageFileEntry(
                                    file = resolved,
                                    mediaId = mediaId,
                                    fileName = payload.fileName.ifBlank { resolved.name },
                                    messageType = msg.messageType.uppercase(Locale.ROOT),
                                    isOutgoing = msg.direction == ChatDirection.OUTGOING,
                                    isOrphaned = false,
                                    chatTitle = msg.chatTitle.ifBlank { msg.sender.ifBlank { "Chat (kept)" } },
                                    timestamp = msg.timestamp,
                                    sizeBytes = fileSize,
                                    formattedDate = if (msg.timestamp > 0L) dateFormat.format(Date(msg.timestamp)) else "",
                                    formattedSize = formatDesktopByteSize(fileSize),
                                    thumbnailBase64 = payload.thumbnailBase64,
                                )
                        }
                    }
                    continue
                }
                matchedFiles.add(resolved.absolutePath)
                keptByMediaId.remove(mediaId)
                val prev = refsByMediaId[mediaId]
                if (prev == null || msg.timestamp > prev.timestamp) {
                    val fileSize = resolved.length()
                    refsByMediaId[mediaId] =
                        DesktopStorageFileEntry(
                            file = resolved,
                            mediaId = mediaId,
                            fileName = payload.fileName.ifBlank { resolved.name },
                            messageType = msg.messageType.uppercase(Locale.ROOT),
                            isOutgoing = msg.direction == ChatDirection.OUTGOING,
                            isOrphaned = false,
                            chatTitle = msg.chatTitle.ifBlank { msg.sender.ifBlank { "Chat" } },
                            timestamp = msg.timestamp,
                            sizeBytes = fileSize,
                            formattedDate = if (msg.timestamp > 0L) dateFormat.format(Date(msg.timestamp)) else "",
                            formattedSize = formatDesktopByteSize(fileSize),
                            thumbnailBase64 = payload.thumbnailBase64,
                        )
                }
            }
            val last = page.last()
            afterTs = last.timestamp
            afterId = last.id
            if (page.size < 500) break
        }

        val entries = mutableListOf<DesktopStorageFileEntry>()
        entries.addAll(refsByMediaId.values)
        entries.addAll(keptByMediaId.values)
        for (f in diskFiles) {
            if (f.absolutePath in matchedFiles) continue
            val ts = f.lastModified()
            val fileSize = f.length()
            val isKept = f.name in keptMediaIds || f.nameWithoutExtension in keptMediaIds
            entries.add(
                DesktopStorageFileEntry(
                    file = f,
                    mediaId = f.name,
                    fileName = f.name,
                    messageType = inferDesktopFileType(f.name),
                    isOutgoing = false,
                    isOrphaned = !isKept,
                    chatTitle = if (isKept) "Kept media" else "Deleted / unreferenced",
                    timestamp = ts,
                    sizeBytes = fileSize,
                    formattedDate = if (ts > 0L) dateFormat.format(Date(ts)) else "",
                    formattedSize = formatDesktopByteSize(fileSize),
                ),
            )
        }

        DesktopStorageSnapshot(
            mediaBytes = diskFiles.sumOf { it.length() },
            mediaCount = diskFiles.size,
            profileBytes = profileBytes,
            tempCacheBytes = tempCacheBytes,
            files = entries.sortedByDescending { it.timestamp },
        )
    }

internal fun inferDesktopFileType(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when (ext) {
        "jpg", "jpeg", "png", "webp", "gif", "heic" -> ChatMessageType.PHOTO
        "mp4", "mkv", "mov", "webm", "avi" -> ChatMessageType.VIDEO
        "mp3", "m4a", "ogg", "opus", "wav", "flac" -> ChatMessageType.AUDIO
        else -> ChatMessageType.FILE
    }
}
