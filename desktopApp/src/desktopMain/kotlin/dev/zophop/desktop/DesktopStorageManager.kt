package dev.zophop.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.io.File
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.lazy.grid.items as gridItems
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Rect as SkiaRect
import org.jetbrains.skia.Surface as SkiaSurface

internal data class DesktopStorageFileEntry(
    val file: File,
    val mediaId: String,
    val fileName: String,
    val messageType: String,
    val isOutgoing: Boolean,
    val isOrphaned: Boolean,
    val chatTitle: String,
    val timestamp: Long,
    val sizeBytes: Long,
    val formattedDate: String = "",
    val formattedSize: String = "",
    val thumbnailBase64: String = "",
)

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

private enum class DesktopStorageFilter(
    val label: String
) {
    ALL("All"),
    SENT("Sent"),
    RECEIVED("Received"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    FILES("Files"),
    AUDIO("Audio"),
    ORPHANED("Orphaned"),
}

private enum class DesktopStorageViewMode(
    val label: String
) {
    LIST("List"),
    GRID("Grid"),
    GALLERY("Gallery"),
}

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

private const val KEY_AUTO_CLEANUP_ENABLED = "storage_auto_cleanup_enabled"
private const val KEY_LAST_CLEANUP_EPOCH_MS = "storage_last_cleanup_epoch_ms"
private const val KEY_LAST_CLEANUP_FILES = "storage_last_cleanup_files"
private const val KEY_LAST_CLEANUP_BYTES = "storage_last_cleanup_bytes"
private const val KEY_KEPT_MEDIA_IDS = "storage_kept_media_ids"
private const val DESKTOP_THUMBNAIL_MAX_DIM = 160
private const val DESKTOP_THUMBNAIL_RAW_CAP_BYTES = 8L * 1024L * 1024L
private const val DESKTOP_MANUAL_ORPHAN_GRACE_MS = 60L * 1000L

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

private fun decodeDesktopThumbnail(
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

private fun downsampleSkiaImage(src: SkiaImage): ImageBitmap {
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

private const val CLEANUP_INTERVAL_MS = 24L * 60L * 60L * 1000L
private const val CLEANUP_POLL_MS = 6L * 60L * 60L * 1000L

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

private fun inferDesktopFileType(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when (ext) {
        "jpg", "jpeg", "png", "webp", "gif", "heic" -> ChatMessageType.PHOTO
        "mp4", "mkv", "mov", "webm", "avi" -> ChatMessageType.VIDEO
        "mp3", "m4a", "ogg", "opus", "wav", "flac" -> ChatMessageType.AUDIO
        else -> ChatMessageType.FILE
    }
}

@Composable
internal fun DesktopStorageManagerDialog(
    container: DesktopAppContainer,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<DesktopStorageSnapshot?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var selectedFilter by remember { mutableStateOf(DesktopStorageFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var sortByLargest by remember { mutableStateOf(false) }
    var viewMode by remember { mutableStateOf(DesktopStorageViewMode.LIST) }
    var selectedPaths by remember { mutableStateOf(emptySet<String>()) }
    var pendingDeleteFiles by remember { mutableStateOf<List<DesktopStorageFileEntry>>(emptyList()) }
    var previewEntry by remember { mutableStateOf<DesktopStorageFileEntry?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var autoCleanupEnabled by remember { mutableStateOf(DesktopStorageCleanupScheduler.isEnabled(container)) }
    val lastCleanup = remember(snapshot) { DesktopStorageCleanupScheduler.getLastCleanupSummary(container) }
    val thumbnailCache = remember {
        object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean = size > 64
        }
    }

    fun refresh() {
        isLoading = true
        scope.launch {
            snapshot = loadDesktopStorageSnapshot(container)
            isLoading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val cur = snapshot
    val filtered =
        remember(cur, selectedFilter, searchQuery, sortByLargest) {
            val q = searchQuery.trim().lowercase(Locale.ROOT)
            val base =
                cur?.files.orEmpty().filter { entry ->
                    val matchesFilter =
                        when (selectedFilter) {
                            DesktopStorageFilter.ALL -> true
                            DesktopStorageFilter.SENT -> !entry.isOrphaned && entry.isOutgoing
                            DesktopStorageFilter.RECEIVED -> !entry.isOrphaned && !entry.isOutgoing
                            DesktopStorageFilter.PHOTOS -> entry.messageType == ChatMessageType.PHOTO
                            DesktopStorageFilter.VIDEOS -> entry.messageType == ChatMessageType.VIDEO
                            DesktopStorageFilter.FILES -> entry.messageType == ChatMessageType.FILE && !entry.isOrphaned
                            DesktopStorageFilter.AUDIO -> entry.messageType == ChatMessageType.AUDIO
                            DesktopStorageFilter.ORPHANED -> entry.isOrphaned
                        }
                    val matchesQuery =
                        q.isBlank() ||
                            entry.fileName.lowercase(Locale.ROOT).contains(q) ||
                            entry.chatTitle.lowercase(Locale.ROOT).contains(q)
                    matchesFilter && matchesQuery
                }
            if (sortByLargest) base.sortedByDescending { it.sizeBytes } else base.sortedByDescending { it.timestamp }
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier =
                Modifier
                    .fillMaxWidth(0.92f)
                    .fillMaxHeight(0.9f)
                    .padding(8.dp),
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (selectedPaths.isEmpty()) "Storage & File Manager" else "${selectedPaths.size} selected",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (selectedPaths.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    pendingDeleteFiles = cur?.files?.filter { it.file.absolutePath in selectedPaths }.orEmpty()
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Delete Selected")
                            }
                            TextButton(onClick = { selectedPaths = emptySet() }) {
                                Text("Clear")
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    viewMode =
                                        when (viewMode) {
                                            DesktopStorageViewMode.LIST -> DesktopStorageViewMode.GRID
                                            DesktopStorageViewMode.GRID -> DesktopStorageViewMode.GALLERY
                                            DesktopStorageViewMode.GALLERY -> DesktopStorageViewMode.LIST
                                        }
                                },
                            ) {
                                Icon(
                                    imageVector =
                                        when (viewMode) {
                                            DesktopStorageViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                                            DesktopStorageViewMode.GRID -> Icons.Default.GridView
                                            DesktopStorageViewMode.GALLERY -> Icons.Default.PhotoLibrary
                                        },
                                    contentDescription = "View mode: ${viewMode.label}",
                                )
                            }
                            TextButton(onClick = { sortByLargest = !sortByLargest }) {
                                Text(if (sortByLargest) "Sort: Largest" else "Sort: Newest")
                            }
                            IconButton(onClick = ::refresh) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }
                }

                if (isLoading && cur != null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                }

                if (isLoading && cur == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (cur != null) {
                    notice?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search files or chats…") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DesktopStorageFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = { Text(filter.label) },
                            )
                        }
                    }

                    val summaryItem: @Composable () -> Unit = {
                        DesktopStorageSummaryCard(
                            cur = cur,
                            autoCleanupEnabled = autoCleanupEnabled,
                            lastCleanup = lastCleanup,
                            onCleanCache = {
                                scope.launch {
                                    val freed = withContext(Dispatchers.IO) { cleanupDesktopTempCache(container) }
                                    notice = "Cleared temp cache (${formatDesktopByteSize(freed)})."
                                    refresh()
                                    onChanged()
                                }
                            },
                            onCleanOrphans = {
                                val cutoff = System.currentTimeMillis() - DESKTOP_MANUAL_ORPHAN_GRACE_MS
                                pendingDeleteFiles =
                                    cur.files.filter { it.isOrphaned && (it.timestamp <= 0L || it.timestamp <= cutoff) }
                            },
                            onOpenFolder = {
                                runCatching {
                                    container.mediaDir.mkdirs()
                                    Desktop.getDesktop().open(container.mediaDir)
                                }
                            },
                            onToggleAutoCleanup = { enabled ->
                                autoCleanupEnabled = enabled
                                DesktopStorageCleanupScheduler.setEnabled(container, enabled)
                                notice =
                                    if (enabled) {
                                        "Daily auto-cleanup enabled."
                                    } else {
                                        "Daily auto-cleanup paused."
                                    }
                            },
                        )
                    }

                    if (viewMode == DesktopStorageViewMode.LIST) {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            item(key = "summary", contentType = "summary") { summaryItem() }

                            if (filtered.isEmpty()) {
                                item(key = "empty", contentType = "empty") {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "No files match this filter",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            } else {
                                items(
                                    items = filtered,
                                    key = { it.file.absolutePath },
                                    contentType = { "file_row" },
                                ) { entry ->
                                    val isSelected = entry.file.absolutePath in selectedPaths
                                    DesktopStorageFileRow(
                                        entry = entry,
                                        thumbnailCache = thumbnailCache,
                                        isSelected = isSelected,
                                        onToggleSelect = {
                                            selectedPaths =
                                                if (isSelected) {
                                                    selectedPaths - entry.file.absolutePath
                                                } else {
                                                    selectedPaths + entry.file.absolutePath
                                                }
                                        },
                                        onPreview = { previewEntry = entry },
                                        onOpen = {
                                            runCatching { Desktop.getDesktop().open(entry.file) }
                                        },
                                        onDelete = { pendingDeleteFiles = listOf(entry) },
                                    )
                                }
                            }
                        }
                    } else {
                        val isGallery = viewMode == DesktopStorageViewMode.GALLERY
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = if (isGallery) 128.dp else 176.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (isGallery) 6.dp else 10.dp),
                            verticalArrangement = Arrangement.spacedBy(if (isGallery) 6.dp else 10.dp),
                        ) {
                            item(
                                key = "summary",
                                span = { GridItemSpan(maxLineSpan) },
                                contentType = "summary",
                            ) { summaryItem() }
                            if (filtered.isEmpty()) {
                                item(
                                    key = "empty",
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = "empty",
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "No files match this filter",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            } else {
                                gridItems(
                                    items = filtered,
                                    key = { it.file.absolutePath },
                                    contentType = { if (isGallery) "gallery_tile" else "grid_card" },
                                ) { entry ->
                                    val isSelected = entry.file.absolutePath in selectedPaths
                                    DesktopStorageGridItem(
                                        entry = entry,
                                        thumbnailCache = thumbnailCache,
                                        isGallery = isGallery,
                                        isSelected = isSelected,
                                        onToggleSelect = {
                                            selectedPaths =
                                                if (isSelected) {
                                                    selectedPaths - entry.file.absolutePath
                                                } else {
                                                    selectedPaths + entry.file.absolutePath
                                                }
                                        },
                                        onPreview = { previewEntry = entry },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    previewEntry?.let { entry ->
        DesktopStorageFilePreviewDialog(
            entry = entry,
            onDismiss = { previewEntry = null },
            onOpen = { runCatching { Desktop.getDesktop().open(entry.file) } },
            onShowInFolder = {
                runCatching {
                    entry.file.parentFile?.let { Desktop.getDesktop().open(it) }
                }
            },
            onDelete = {
                previewEntry = null
                pendingDeleteFiles = listOf(entry)
            },
        )
    }

    if (pendingDeleteFiles.isNotEmpty()) {
        val targets = pendingDeleteFiles
        val bytesToFree = targets.sumOf { it.sizeBytes }
        AlertDialog(
            onDismissRequest = { pendingDeleteFiles = emptyList() },
            title = { Text("Delete ${targets.size} file${if (targets.size == 1) "" else "s"}?") },
            text = {
                Text(
                    "Remove the local file${if (targets.size == 1) "" else "s"} " +
                        "(${formatDesktopByteSize(bytesToFree)})? Chat messages will remain intact.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteFiles = emptyList()
                        selectedPaths = emptySet()
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                targets.forEach { entry ->
                                    runCatching { entry.file.delete() }
                                    unmarkDesktopMediaKept(container, entry.mediaId)
                                }
                            }
                            notice = "Deleted ${targets.size} file(s), freed ${formatDesktopByteSize(bytesToFree)}."
                            refresh()
                            onChanged()
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteFiles = emptyList() }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopStorageSummaryCard(
    cur: DesktopStorageSnapshot,
    autoCleanupEnabled: Boolean,
    lastCleanup: Triple<Long, Int, Long>?,
    onCleanCache: () -> Unit,
    onCleanOrphans: () -> Unit,
    onOpenFolder: () -> Unit,
    onToggleAutoCleanup: (Boolean) -> Unit,
) {
    val total = cur.totalUsedBytes.coerceAtLeast(1L)
    val sentFraction = (cur.sentBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val receivedFraction = (cur.receivedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val cacheFraction = (cur.tempCacheBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val orphanFraction = (cur.orphanBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "${formatDesktopByteSize(cur.totalUsedBytes)} total • ${cur.mediaCount} file(s)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Sent ${formatDesktopByteSize(cur.sentBytes)} • Received ${formatDesktopByteSize(cur.receivedBytes)} • " +
                        "Cache ${formatDesktopByteSize(cur.tempCacheBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                if (sentFraction > 0.005f) {
                    Box(Modifier.weight(sentFraction).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                }
                if (receivedFraction > 0.005f) {
                    Box(Modifier.weight(receivedFraction).fillMaxHeight().background(MaterialTheme.colorScheme.tertiary))
                }
                if (cacheFraction > 0.005f) {
                    Box(Modifier.weight(cacheFraction).fillMaxHeight().background(MaterialTheme.colorScheme.secondary))
                }
                if (orphanFraction > 0.005f) {
                    Box(Modifier.weight(orphanFraction).fillMaxHeight().background(MaterialTheme.colorScheme.error))
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    enabled = cur.tempCacheBytes > 0L,
                    onClick = onCleanCache,
                ) {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clean Cache")
                }
                if (cur.orphanCount > 0) {
                    OutlinedButton(onClick = onCleanOrphans) {
                        Text("Clean ${cur.orphanCount} Orphaned (${formatDesktopByteSize(cur.orphanBytes)})")
                    }
                }
                OutlinedButton(onClick = onOpenFolder) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Folder")
                }
            }
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        "Auto-clean cache & orphaned files daily",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    val sub =
                        remember(lastCleanup) {
                            if (lastCleanup != null) {
                                val dateStr =
                                    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                                        .format(Date(lastCleanup.first))
                                "Last auto-clean $dateStr • ${lastCleanup.second} file(s) " +
                                    "(${formatDesktopByteSize(lastCleanup.third)})"
                            } else {
                                "Removes stale temp caches and unreferenced media files"
                            }
                        }
                    Text(
                        sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = autoCleanupEnabled,
                    onCheckedChange = onToggleAutoCleanup,
                )
            }
        }
    }
}

@Composable
private fun DesktopStorageFileRow(
    entry: DesktopStorageFileEntry,
    thumbnailCache: MutableMap<String, ImageBitmap>,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onPreview: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val cacheKey = entry.file.absolutePath
    var thumbnail by remember(cacheKey) { mutableStateOf(synchronized(thumbnailCache) { thumbnailCache[cacheKey] }) }
    val ext = entry.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val isImage = entry.messageType == ChatMessageType.PHOTO || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    LaunchedEffect(cacheKey) {
        if (thumbnail != null) return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) { decodeDesktopThumbnail(entry, isImage) }
        if (decoded != null) {
            synchronized(thumbnailCache) { thumbnailCache[cacheKey] = decoded }
            thumbnail = decoded
        }
    }
    val icon: ImageVector =
        when (entry.messageType) {
            ChatMessageType.PHOTO -> Icons.Default.Image
            ChatMessageType.VIDEO -> Icons.Default.VideoFile
            ChatMessageType.AUDIO -> Icons.Default.AudioFile
            else -> Icons.AutoMirrored.Filled.InsertDriveFile
        }
    val badgeBg =
        when {
            entry.isOrphaned -> MaterialTheme.colorScheme.errorContainer
            entry.messageType == ChatMessageType.PHOTO -> MaterialTheme.colorScheme.primaryContainer
            entry.messageType == ChatMessageType.VIDEO -> MaterialTheme.colorScheme.tertiaryContainer
            entry.messageType == ChatMessageType.AUDIO -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        }
    val badgeTint =
        when {
            entry.isOrphaned -> MaterialTheme.colorScheme.onErrorContainer
            entry.messageType == ChatMessageType.PHOTO -> MaterialTheme.colorScheme.onPrimaryContainer
            entry.messageType == ChatMessageType.VIDEO -> MaterialTheme.colorScheme.onTertiaryContainer
            entry.messageType == ChatMessageType.AUDIO -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    val directionLabel =
        when {
            entry.isOrphaned -> "Orphaned"
            entry.isOutgoing -> "Sent"
            else -> "Received"
        }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color =
            if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onPreview),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Checkbox(checked = isSelected, onCheckedChange = { onToggleSelect() })
            Box(
                modifier =
                    Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                val thumb = thumbnail
                if (thumb != null) {
                    Image(
                        bitmap = thumb,
                        contentDescription = entry.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (entry.messageType == ChatMessageType.VIDEO) {
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(2.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .padding(1.dp),
                        ) {
                            Icon(
                                Icons.Default.VideoFile,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(10.dp),
                            )
                        }
                    }
                } else {
                    Icon(icon, contentDescription = null, tint = badgeTint, modifier = Modifier.size(18.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    entry.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "$directionLabel • ${entry.chatTitle}" +
                        if (entry.formattedDate.isNotBlank()) " • ${entry.formattedDate}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                entry.formattedSize.ifBlank { formatDesktopByteSize(entry.sizeBytes) },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            var menuExpanded by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "More options", modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Preview") },
                        leadingIcon = { Icon(Icons.Default.Visibility, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onPreview()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Open") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpen()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopStorageGridItem(
    entry: DesktopStorageFileEntry,
    thumbnailCache: MutableMap<String, ImageBitmap>,
    isGallery: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onPreview: () -> Unit,
) {
    val cacheKey = entry.file.absolutePath
    var thumbnail by remember(cacheKey) { mutableStateOf(synchronized(thumbnailCache) { thumbnailCache[cacheKey] }) }
    val ext = entry.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val isImage = entry.messageType == ChatMessageType.PHOTO || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    LaunchedEffect(cacheKey) {
        if (thumbnail != null) return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) { decodeDesktopThumbnail(entry, isImage) }
        if (decoded != null) {
            synchronized(thumbnailCache) { thumbnailCache[cacheKey] = decoded }
            thumbnail = decoded
        }
    }

    val icon: ImageVector =
        when (entry.messageType) {
            ChatMessageType.PHOTO -> Icons.Default.Image
            ChatMessageType.VIDEO -> Icons.Default.VideoFile
            ChatMessageType.AUDIO -> Icons.Default.AudioFile
            else -> Icons.AutoMirrored.Filled.InsertDriveFile
        }
    val shape = RoundedCornerShape(if (isGallery) 8.dp else 12.dp)

    Surface(
        shape = shape,
        color =
            if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        modifier = Modifier.fillMaxWidth().clip(shape).clickable(onClick = onPreview),
    ) {
        Column {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                val thumb = thumbnail
                if (thumb != null) {
                    Image(
                        bitmap = thumb,
                        contentDescription = entry.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                }

                if (entry.messageType == ChatMessageType.VIDEO) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Default.VideoFile, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }

                IconButton(
                    onClick = onToggleSelect,
                    modifier = Modifier.align(Alignment.TopStart).size(28.dp),
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "Select",
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(18.dp),
                    )
                }

                if (isGallery) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))))
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        Text(
                            entry.formattedSize.ifBlank { formatDesktopByteSize(entry.sizeBytes) },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (!isGallery) {
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(
                        entry.fileName,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${entry.formattedSize.ifBlank { formatDesktopByteSize(entry.sizeBytes) }} • ${entry.chatTitle}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopStorageFilePreviewDialog(
    entry: DesktopStorageFileEntry,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onShowInFolder: () -> Unit,
    onDelete: () -> Unit,
) {
    var previewImage by remember(entry.file.absolutePath) { mutableStateOf<ImageBitmap?>(null) }
    var previewText by remember(entry.file.absolutePath) { mutableStateOf<String?>(null) }
    var isLoading by remember(entry.file.absolutePath) { mutableStateOf(false) }

    val ext = entry.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val isImage = entry.messageType == ChatMessageType.PHOTO || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    val isVideo = entry.messageType == ChatMessageType.VIDEO || ext in setOf("mp4", "mkv", "mov", "webm", "avi")
    val isAudio = entry.messageType == ChatMessageType.AUDIO || ext in setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    val isTextLike = !isImage && !isVideo && !isAudio && entry.sizeBytes in 1L..(512L * 1024L) && ext in setOf("txt", "json", "md", "log", "csv", "xml", "yaml", "yml")

    LaunchedEffect(entry.file.absolutePath) {
        val hasThumb = entry.thumbnailBase64.isNotBlank()
        if (!isImage && !isTextLike && !hasThumb) return@LaunchedEffect
        isLoading = true
        withContext(Dispatchers.IO) {
            if (isImage && entry.sizeBytes <= 24L * 1024L * 1024L) {
                previewImage =
                    runCatching {
                        val bytes = entry.file.readBytes()
                        SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
                    }.getOrNull()
            } else if (isTextLike) {
                previewText =
                    runCatching {
                        entry.file.readText(Charsets.UTF_8).take(16_000)
                    }.getOrNull()
            } else if (hasThumb) {
                previewImage =
                    runCatching {
                        val bytes = Base64.getDecoder().decode(entry.thumbnailBase64)
                        SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
                    }.getOrNull()
            }
        }
        isLoading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxSize().padding(16.dp),
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            entry.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${entry.formattedSize.ifBlank { formatDesktopByteSize(entry.sizeBytes) }} • ${entry.chatTitle}" +
                                if (entry.formattedDate.isNotBlank()) " • ${entry.formattedDate}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close preview")
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        isLoading -> CircularProgressIndicator()
                        isVideo -> {
                            DesktopEmbeddedVideoPlayer(
                                file = entry.file,
                                fallbackThumbnail = previewImage,
                                onOpenExternal = onOpen,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        isAudio -> {
                            DesktopEmbeddedAudioPlayer(
                                file = entry.file,
                                onOpenExternal = onOpen,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        previewImage != null -> {
                            Image(
                                bitmap = previewImage!!,
                                contentDescription = entry.fileName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize().padding(8.dp),
                            )
                        }
                        previewText != null -> {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(12.dp),
                            ) {
                                Text(
                                    previewText!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                        else -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(24.dp),
                            ) {
                                val typeIcon =
                                    when (entry.messageType) {
                                        ChatMessageType.VIDEO -> Icons.Default.VideoFile
                                        ChatMessageType.AUDIO -> Icons.Default.AudioFile
                                        else -> Icons.AutoMirrored.Filled.InsertDriveFile
                                    }
                                Icon(typeIcon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                                Text(
                                    entry.file.absolutePath,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onOpen) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open")
                    }
                    OutlinedButton(onClick = onShowInFolder) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Show in Folder")
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("Delete")
                    }
                }
            }
        }
    }
}
