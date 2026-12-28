package dev.zophop.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.util.Base64
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.ui.chats.ChatAttachmentHelper
import dev.zophop.ui.chats.ChatPdfViewerDialog
import dev.zophop.ui.chats.ChatPhotoViewerDialog
import dev.zophop.ui.chats.ChatUnsupportedFileViewerDialog
import dev.zophop.ui.chats.rememberMediaExternalActionLauncher
import dev.zophop.worker.storage.StorageCleanupPrefs
import dev.zophop.worker.storage.StorageCleanupScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.lazy.grid.items as gridItems

internal data class StorageFileEntry(
    val mediaId: String,
    val fileName: String,
    val mimeType: String,
    val messageType: String,
    val isOutgoing: Boolean,
    val isOrphaned: Boolean,
    val chatTitle: String,
    val sender: String,
    val timestamp: Long,
    val sizeBytes: Long,
    val formattedDate: String,
    val formattedSize: String,
    val thumbnailBase64: String = "",
    val localFilePath: String? = null,
    val isUpdateApk: Boolean = false,
)

internal data class StorageSnapshot(
    val stats: ChatMediaStore.MediaStorageStats = ChatMediaStore.MediaStorageStats(),
    val files: List<StorageFileEntry> = emptyList(),
) {
    val sentBytes: Long get() = files.filter { !it.isOrphaned && it.isOutgoing }.sumOf { it.sizeBytes }
    val sentCount: Int get() = files.count { !it.isOrphaned && it.isOutgoing }
    val receivedBytes: Long get() = files.filter { !it.isOrphaned && !it.isOutgoing }.sumOf { it.sizeBytes }
    val receivedCount: Int get() = files.count { !it.isOrphaned && !it.isOutgoing }
    val orphanBytes: Long get() = files.filter { it.isOrphaned }.sumOf { it.sizeBytes }
    val orphanCount: Int get() = files.count { it.isOrphaned }
    val photoBytes: Long get() = files.filter { it.messageType == ChatMessageType.PHOTO }.sumOf { it.sizeBytes }
    val videoBytes: Long get() = files.filter { it.messageType == ChatMessageType.VIDEO }.sumOf { it.sizeBytes }
    val audioBytes: Long get() = files.filter { it.messageType == ChatMessageType.AUDIO }.sumOf { it.sizeBytes }
    val docBytes: Long get() = files.filter { it.messageType == ChatMessageType.FILE }.sumOf { it.sizeBytes }
}

private enum class StorageFileFilter(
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

private enum class StorageViewMode(
    val label: String
) {
    LIST("List"),
    GRID("Grid"),
    GALLERY("Gallery"),
}

internal suspend fun loadAndroidStorageSnapshot(
    context: Context,
    chatRepository: ChatRepository?,
): StorageSnapshot =
    withContext(Dispatchers.IO) {
        val dateFormat = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        val stats = ChatMediaStore.getStorageStats(context)
        val storedFiles = ChatMediaStore.listStoredMediaFiles(context)
        val keptIds = ChatMediaStore.getKeptMediaIds(context)
        val refsByMediaId =
            if (chatRepository != null) {
                collectChatMediaReferences(chatRepository, storedFiles, dateFormat)
            } else {
                emptyMap()
            }
        val entries = mutableListOf<StorageFileEntry>()
        for ((mediaId, size) in storedFiles) {
            entries.add(
                refsByMediaId[mediaId] ?: buildOrphanStorageEntry(context, mediaId, size, keptIds, dateFormat),
            )
        }
        for (apk in ChatMediaStore.listDownloadedUpdateApks(context)) {
            entries.add(buildUpdateApkEntry(apk, dateFormat))
        }
        StorageSnapshot(
            stats = stats,
            files = entries.sortedByDescending { it.timestamp },
        )
    }

private suspend fun collectChatMediaReferences(
    chatRepository: ChatRepository,
    storedFiles: Map<String, Long>,
    dateFormat: SimpleDateFormat,
): Map<String, StorageFileEntry> {
    val refsByMediaId = HashMap<String, StorageFileEntry>()
    var afterTs = Long.MIN_VALUE
    var afterId = ""
    var hasMore = true
    while (hasMore) {
        val page = chatRepository.getMessagesPageAfter(afterTs, afterId, 500)
        page.forEach { msg -> indexChatMediaMessage(msg, storedFiles, dateFormat, refsByMediaId) }
        if (page.size < 500) {
            hasMore = false
        } else {
            val last = page.last()
            afterTs = last.timestamp
            afterId = last.id
        }
    }
    return refsByMediaId
}

private fun indexChatMediaMessage(
    msg: dev.zophop.data.ChatMessageEntity,
    storedFiles: Map<String, Long>,
    dateFormat: SimpleDateFormat,
    refsByMediaId: MutableMap<String, StorageFileEntry>,
) {
    if (msg.payloadJson.isBlank()) return
    val payload = ChatRichContentCodec.parsePayload(msg.payloadJson) ?: return
    val mediaId = payload.mediaId.trim()
    val size = storedFiles[mediaId] ?: return
    val prev = refsByMediaId[mediaId]
    if (prev != null && msg.timestamp <= prev.timestamp) return
    refsByMediaId[mediaId] =
        StorageFileEntry(
            mediaId = mediaId,
            fileName = payload.fileName.ifBlank { mediaId },
            mimeType = payload.mimeType,
            messageType = msg.messageType.uppercase(Locale.ROOT),
            isOutgoing = msg.direction == ChatDirection.OUTGOING,
            isOrphaned = false,
            chatTitle =
                if (msg.isDeleted) {
                    "Kept from deleted message"
                } else {
                    msg.chatTitle.ifBlank { msg.sender.ifBlank { "Chat" } }
                },
            sender = msg.sender,
            timestamp = msg.timestamp,
            sizeBytes = size,
            formattedDate = if (msg.timestamp > 0L) dateFormat.format(Date(msg.timestamp)) else "",
            formattedSize = formatByteSize(size),
            thumbnailBase64 = payload.thumbnailBase64,
        )
}

private fun buildOrphanStorageEntry(
    context: Context,
    mediaId: String,
    size: Long,
    keptIds: Set<String>,
    dateFormat: SimpleDateFormat,
): StorageFileEntry {
    val file = ChatMediaStore.getMediaFile(context, mediaId)
    val ts = file?.lastModified() ?: 0L
    val isKept = mediaId in keptIds
    return StorageFileEntry(
        mediaId = mediaId,
        fileName = mediaId,
        mimeType = "",
        messageType = ChatMessageType.FILE,
        isOutgoing = false,
        isOrphaned = !isKept,
        chatTitle = if (isKept) "Kept from deleted message" else "Deleted / unreferenced",
        sender = "",
        timestamp = ts,
        sizeBytes = size,
        formattedDate = if (ts > 0L) dateFormat.format(Date(ts)) else "",
        formattedSize = formatByteSize(size),
    )
}

private fun buildUpdateApkEntry(
    apk: java.io.File,
    dateFormat: SimpleDateFormat,
): StorageFileEntry {
    val ts = apk.lastModified()
    val size = apk.length()
    return StorageFileEntry(
        mediaId = "app_update:${apk.name}",
        fileName = apk.name,
        mimeType = "application/vnd.android.package-archive",
        messageType = ChatMessageType.FILE,
        isOutgoing = false,
        isOrphaned = false,
        chatTitle = "App Update",
        sender = "",
        timestamp = ts,
        sizeBytes = size,
        formattedDate = if (ts > 0L) dateFormat.format(Date(ts)) else "",
        formattedSize = formatByteSize(size),
        localFilePath = apk.absolutePath,
        isUpdateApk = true,
    )
}

@Composable
internal fun StorageSettingsCard(
    chatRepository: ChatRepository?,
    onOpenFileManager: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<StorageSnapshot?>(null) }
    var isCleaning by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        snapshot = loadAndroidStorageSnapshot(context, chatRepository)
    }

    val cur = snapshot
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Storage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Storage & Files",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (cur == null) {
                            "Calculating storage usage…"
                        } else {
                            "${formatByteSize(cur.stats.totalUsedBytes)} used • ${cur.stats.mediaFileCount} file(s)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (cur != null) {
                StorageStatRow("Sent media", "${cur.sentCount} file(s) • ${formatByteSize(cur.sentBytes)}")
                StorageStatRow("Received media", "${cur.receivedCount} file(s) • ${formatByteSize(cur.receivedBytes)}")
                StorageStatRow("Temp cache", formatByteSize(cur.stats.totalCacheBytes))
                if (cur.orphanCount > 0 || cur.stats.partialFileCount > 0) {
                    StorageStatRow(
                        "Cleanable leftovers",
                        "${cur.orphanCount} orphan • ${cur.stats.partialFileCount} partial",
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = onOpenFileManager,
                    enabled = cur != null,
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Manage Files")
                }
                OutlinedButton(
                    enabled = cur != null && !isCleaning && (cur.stats.totalCacheBytes > 0L || cur.stats.partialFileCount > 0),
                    onClick = {
                        isCleaning = true
                        scope.launch {
                            val freed =
                                withContext(Dispatchers.IO) {
                                    val cacheFreed = ChatMediaStore.cleanupAllCaches(context)
                                    val (_, partFreed) =
                                        ChatMediaStore.cleanupPartialTransfers(
                                            context = context,
                                            minAgeMs = MANUAL_PARTIAL_MIN_AGE_MS,
                                        )
                                    cacheFreed + partFreed
                                }
                            snapshot = loadAndroidStorageSnapshot(context, chatRepository)
                            isCleaning = false
                            Toast.makeText(context, "Freed ${formatByteSize(freed)}", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isCleaning) "Cleaning…" else "Clean Cache")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StorageManagerDialog(
    chatRepository: ChatRepository?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<StorageSnapshot?>(null) }
    var isRefreshing by remember { mutableStateOf(true) }
    var selectedFilter by remember { mutableStateOf(StorageFileFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedMediaIds by remember { mutableStateOf(emptySet<String>()) }
    var sortByLargest by remember { mutableStateOf(false) }
    var viewMode by remember { mutableStateOf(StorageViewMode.LIST) }
    var pendingDeleteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var previewEntry by remember { mutableStateOf<StorageFileEntry?>(null) }
    var autoCleanupEnabled by remember { mutableStateOf(StorageCleanupPrefs.isAutoCleanupEnabled(context)) }
    val lastCleanupSummary = remember(snapshot) { StorageCleanupPrefs.getLastCleanupSummary(context) }
    val thumbnailCache = remember { LruCache<String, ImageBitmap>(64) }
    val externalLauncher = rememberMediaExternalActionLauncher()

    fun refresh() {
        isRefreshing = true
        scope.launch {
            snapshot = loadAndroidStorageSnapshot(context, chatRepository)
            isRefreshing = false
        }
    }

    fun openExternally(entry: StorageFileEntry) {
        val localPath = entry.localFilePath
        if (localPath != null) {
            ChatAttachmentHelper.openExportedFileWithSystemViewer(
                context = context,
                exported = java.io.File(localPath),
                fileName = entry.fileName,
                mimeType = entry.mimeType,
            )
            return
        }
        externalLauncher.openExternally(
            mediaId = entry.mediaId,
            fileName = entry.fileName,
            mimeType = entry.mimeType,
        )
    }

    fun shareEntry(entry: StorageFileEntry) {
        val localPath = entry.localFilePath
        if (localPath != null) {
            ChatAttachmentHelper.shareExportedFile(
                context = context,
                exported = java.io.File(localPath),
                fileName = entry.fileName,
                mimeType = entry.mimeType,
            )
            return
        }
        externalLauncher.shareExternally(
            mediaId = entry.mediaId,
            fileName = entry.fileName,
            mimeType = entry.mimeType,
        )
    }

    LaunchedEffect(Unit) { refresh() }

    val cur = snapshot
    val filteredFiles =
        remember(cur, selectedFilter, searchQuery, sortByLargest) {
            filterStorageFiles(cur?.files.orEmpty(), selectedFilter, searchQuery, sortByLargest)
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            topBar = {
                StorageManagerTopBar(
                    selectedCount = selectedMediaIds.size,
                    viewMode = viewMode,
                    sortByLargest = sortByLargest,
                    isRefreshing = isRefreshing && cur != null,
                    onBack = {
                        if (selectedMediaIds.isNotEmpty()) selectedMediaIds = emptySet() else onDismiss()
                    },
                    onDeleteSelected = { pendingDeleteIds = selectedMediaIds },
                    onCycleViewMode = {
                        viewMode =
                            when (viewMode) {
                                StorageViewMode.LIST -> StorageViewMode.GRID
                                StorageViewMode.GRID -> StorageViewMode.GALLERY
                                StorageViewMode.GALLERY -> StorageViewMode.LIST
                            }
                    },
                    onToggleSort = { sortByLargest = !sortByLargest },
                    onRefresh = ::refresh,
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
            ) {
                if (cur == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    StorageSearchAndFilterBar(
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        selectedFilter = selectedFilter,
                        onSelectFilter = { selectedFilter = it },
                    )

                    StorageManagerFilesCollection(
                        viewMode = viewMode,
                        filteredFiles = filteredFiles,
                        selectedMediaIds = selectedMediaIds,
                        thumbnailCache = thumbnailCache,
                        overviewContent = {
                            StorageBreakdownHeader(
                                snapshot = cur,
                                autoCleanupEnabled = autoCleanupEnabled,
                                lastCleanupSummary = lastCleanupSummary,
                                onToggleAutoCleanup = { enabled ->
                                    autoCleanupEnabled = enabled
                                    StorageCleanupScheduler.setAutoCleanupEnabled(context, enabled)
                                    Toast.makeText(
                                        context,
                                        if (enabled) "Daily auto-cleanup enabled" else "Daily auto-cleanup paused",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                onCleanCache = {
                                    scope.launch {
                                        val freed = withContext(Dispatchers.IO) { ChatMediaStore.cleanupAllCaches(context) }
                                        Toast.makeText(context, "Cleared cache (${formatByteSize(freed)})", Toast.LENGTH_SHORT).show()
                                        refresh()
                                    }
                                },
                                onCleanPartial = {
                                    scope.launch {
                                        val (count, freed) =
                                            withContext(Dispatchers.IO) {
                                                ChatMediaStore.cleanupPartialTransfers(
                                                    context = context,
                                                    minAgeMs = MANUAL_PARTIAL_MIN_AGE_MS,
                                                )
                                            }
                                        Toast.makeText(
                                            context,
                                            "Removed $count partial file(s) (${formatByteSize(freed)})",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        refresh()
                                    }
                                },
                                onCleanOrphans = {
                                    scope.launch {
                                        val (count, freed) =
                                            withContext(Dispatchers.IO) {
                                                val freshSnapshot = loadAndroidStorageSnapshot(context, chatRepository)
                                                val refs =
                                                    freshSnapshot.files
                                                        .filter { !it.isOrphaned }
                                                        .map { it.mediaId }
                                                        .toSet()
                                                ChatMediaStore.cleanupOrphanMedia(
                                                    context = context,
                                                    referencedMediaIds = refs,
                                                    minAgeMs = MANUAL_ORPHAN_GRACE_MS,
                                                )
                                            }
                                        Toast.makeText(
                                            context,
                                            "Removed $count orphan file(s) (${formatByteSize(freed)})",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        refresh()
                                    }
                                },
                            )
                        },
                        onToggleSelect = { mediaId ->
                            selectedMediaIds =
                                if (mediaId in selectedMediaIds) selectedMediaIds - mediaId else selectedMediaIds + mediaId
                        },
                        onPreview = { previewEntry = it },
                        onOpen = ::openExternally,
                        onDelete = { pendingDeleteIds = setOf(it.mediaId) },
                    )
                }
            }
        }
    }

    previewEntry?.let { entry ->
        StoragePreviewHost(
            entry = entry,
            allEntries = filteredFiles,
            onDismiss = { previewEntry = null },
            onOpenExternally = { openExternally(entry) },
            onShare = { shareEntry(entry) },
            onDelete = {
                previewEntry = null
                pendingDeleteIds = setOf(entry.mediaId)
            },
        )
    }

    if (pendingDeleteIds.isNotEmpty()) {
        val ids = pendingDeleteIds
        val targetEntries = cur?.files?.filter { it.mediaId in ids }.orEmpty()
        val bytesToFree = targetEntries.sumOf { it.sizeBytes }
        StorageDeleteConfirmDialog(
            fileCount = ids.size,
            bytesToFree = bytesToFree,
            onDismiss = { pendingDeleteIds = emptySet() },
            onConfirm = {
                pendingDeleteIds = emptySet()
                selectedMediaIds = emptySet()
                scope.launch {
                    withContext(Dispatchers.IO) {
                        ids.forEach { id ->
                            val localPath = targetEntries.firstOrNull { it.mediaId == id }?.localFilePath
                            if (localPath != null) {
                                runCatching { java.io.File(localPath).delete() }
                            } else {
                                ChatMediaStore.unmarkMediaKept(context, id)
                                ChatMediaStore.deleteMedia(context, id)
                            }
                        }
                    }
                    Toast.makeText(context, "Freed ${formatByteSize(bytesToFree)}", Toast.LENGTH_SHORT).show()
                    refresh()
                }
            },
        )
    }
}

@Composable
private fun StorageManagerFilesCollection(
    viewMode: StorageViewMode,
    filteredFiles: List<StorageFileEntry>,
    selectedMediaIds: Set<String>,
    thumbnailCache: LruCache<String, ImageBitmap>,
    overviewContent: @Composable () -> Unit,
    onToggleSelect: (String) -> Unit,
    onPreview: (StorageFileEntry) -> Unit,
    onOpen: (StorageFileEntry) -> Unit,
    onDelete: (StorageFileEntry) -> Unit,
) {
    val selectionActive = selectedMediaIds.isNotEmpty()
    if (viewMode == StorageViewMode.LIST) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "overview", contentType = "overview") { overviewContent() }
            if (filteredFiles.isEmpty()) {
                item(key = "empty", contentType = "empty") { StorageEmptyFilesPlaceholder() }
            } else {
                items(
                    items = filteredFiles,
                    key = { it.mediaId },
                    contentType = { "file_row" },
                ) { entry ->
                    val isSelected = entry.mediaId in selectedMediaIds
                    StorageFileRow(
                        entry = entry,
                        thumbnailCache = thumbnailCache,
                        isSelected = isSelected,
                        selectionActive = selectionActive,
                        onClick = {
                            if (selectionActive) onToggleSelect(entry.mediaId) else onPreview(entry)
                        },
                        onToggleSelect = { onToggleSelect(entry.mediaId) },
                        onOpen = { onOpen(entry) },
                        onDelete = { onDelete(entry) },
                    )
                }
            }
        }
    } else {
        val isGallery = viewMode == StorageViewMode.GALLERY
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = if (isGallery) 108.dp else 156.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = if (isGallery) 8.dp else 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isGallery) 4.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (isGallery) 4.dp else 10.dp),
        ) {
            item(
                key = "overview",
                span = { GridItemSpan(maxLineSpan) },
                contentType = "overview",
            ) { overviewContent() }
            if (filteredFiles.isEmpty()) {
                item(
                    key = "empty",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "empty",
                ) { StorageEmptyFilesPlaceholder() }
            } else {
                gridItems(
                    items = filteredFiles,
                    key = { it.mediaId },
                    contentType = { if (isGallery) "gallery_tile" else "grid_card" },
                ) { entry ->
                    val isSelected = entry.mediaId in selectedMediaIds
                    StorageFileGridItem(
                        entry = entry,
                        thumbnailCache = thumbnailCache,
                        isGallery = isGallery,
                        isSelected = isSelected,
                        selectionActive = selectionActive,
                        onClick = {
                            if (selectionActive) onToggleSelect(entry.mediaId) else onPreview(entry)
                        },
                        onToggleSelect = { onToggleSelect(entry.mediaId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageEmptyFilesPlaceholder() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "No files match this filter",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StorageSearchAndFilterBar(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    selectedFilter: StorageFileFilter,
    onSelectFilter: (StorageFileFilter) -> Unit,
) {
    OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchQueryChange,
        placeholder = { Text("Search files or chats…") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { onSearchQueryChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    )

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StorageFileFilter.entries.forEach { filter ->
            FilterChip(
                selected = selectedFilter == filter,
                onClick = { onSelectFilter(filter) },
                label = { Text(filter.label) },
            )
        }
    }
}

@Composable
private fun StorageDeleteConfirmDialog(
    fileCount: Int,
    bytesToFree: Long,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete $fileCount file${if (fileCount == 1) "" else "s"}?") },
        text = {
            Text(
                "Remove the local file${if (fileCount == 1) "" else "s"} " +
                    "(${formatByteSize(bytesToFree)})? Chat messages will stay intact.",
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

private fun filterStorageFiles(
    files: List<StorageFileEntry>,
    selectedFilter: StorageFileFilter,
    searchQuery: String,
    sortByLargest: Boolean,
): List<StorageFileEntry> {
    val q = searchQuery.trim().lowercase(Locale.ROOT)
    val base =
        files.filter { entry ->
            val matchesFilter =
                when (selectedFilter) {
                    StorageFileFilter.ALL -> true
                    StorageFileFilter.SENT -> !entry.isOrphaned && entry.isOutgoing
                    StorageFileFilter.RECEIVED -> !entry.isOrphaned && !entry.isOutgoing
                    StorageFileFilter.PHOTOS -> entry.messageType == ChatMessageType.PHOTO
                    StorageFileFilter.VIDEOS -> entry.messageType == ChatMessageType.VIDEO
                    StorageFileFilter.FILES -> entry.messageType == ChatMessageType.FILE && !entry.isOrphaned
                    StorageFileFilter.AUDIO -> entry.messageType == ChatMessageType.AUDIO
                    StorageFileFilter.ORPHANED -> entry.isOrphaned
                }
            val matchesQuery =
                q.isBlank() ||
                    entry.fileName.lowercase(Locale.ROOT).contains(q) ||
                    entry.chatTitle.lowercase(Locale.ROOT).contains(q) ||
                    entry.sender.lowercase(Locale.ROOT).contains(q)
            matchesFilter && matchesQuery
        }
    return if (sortByLargest) base.sortedByDescending { it.sizeBytes } else base.sortedByDescending { it.timestamp }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StorageManagerTopBar(
    selectedCount: Int,
    viewMode: StorageViewMode,
    sortByLargest: Boolean,
    isRefreshing: Boolean,
    onBack: () -> Unit,
    onDeleteSelected: () -> Unit,
    onCycleViewMode: () -> Unit,
    onToggleSort: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column {
        TopAppBar(
            title = {
                Text(
                    if (selectedCount == 0) "Storage & Files" else "$selectedCount selected",
                    fontWeight = FontWeight.SemiBold,
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                if (selectedCount > 0) {
                    IconButton(onClick = onDeleteSelected) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete selected")
                    }
                } else {
                    IconButton(onClick = onCycleViewMode) {
                        Icon(
                            imageVector =
                                when (viewMode) {
                                    StorageViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                                    StorageViewMode.GRID -> Icons.Default.GridView
                                    StorageViewMode.GALLERY -> Icons.Default.PhotoLibrary
                                },
                            contentDescription = "View mode: ${viewMode.label}",
                        )
                    }
                    TextButton(onClick = onToggleSort) {
                        Text(if (sortByLargest) "Largest" else "Newest")
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }
            },
        )
        if (isRefreshing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
        }
    }
}

@Composable
private fun StorageBreakdownHeader(
    snapshot: StorageSnapshot,
    autoCleanupEnabled: Boolean,
    lastCleanupSummary: StorageCleanupPrefs.LastCleanupSummary?,
    onToggleAutoCleanup: (Boolean) -> Unit,
    onCleanCache: () -> Unit,
    onCleanPartial: () -> Unit,
    onCleanOrphans: () -> Unit,
) {
    val total = snapshot.stats.totalUsedBytes.coerceAtLeast(1L)
    val sentFraction = (snapshot.sentBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val receivedFraction = (snapshot.receivedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val cacheFraction = (snapshot.stats.totalCacheBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val orphanFraction = (snapshot.orphanBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    Text(
                        "Total Used",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        formatByteSize(snapshot.stats.totalUsedBytes),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    "${snapshot.stats.mediaFileCount} file(s) • Cache ${formatByteSize(snapshot.stats.totalCacheBytes)}",
                    style = MaterialTheme.typography.labelMedium,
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

            Text(
                "Sent ${formatByteSize(snapshot.sentBytes)} • Received ${formatByteSize(snapshot.receivedBytes)} • " +
                    "Photos ${formatByteSize(snapshot.photoBytes)} • Videos ${formatByteSize(snapshot.videoBytes)} • " +
                    "Docs ${formatByteSize(snapshot.docBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onCleanCache,
                    enabled = snapshot.stats.totalCacheBytes > 0L,
                ) {
                    Text("Clear Cache (${formatByteSize(snapshot.stats.totalCacheBytes)})")
                }
                if (snapshot.stats.partialFileCount > 0) {
                    OutlinedButton(onClick = onCleanPartial) {
                        Text("Clean ${snapshot.stats.partialFileCount} Partial")
                    }
                }
                if (snapshot.orphanCount > 0) {
                    OutlinedButton(onClick = onCleanOrphans) {
                        Text("Clean ${snapshot.orphanCount} Orphaned (${formatByteSize(snapshot.orphanBytes)})")
                    }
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
                    val subtitle =
                        remember(lastCleanupSummary) {
                            if (lastCleanupSummary != null) {
                                val dateStr =
                                    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                                        .format(Date(lastCleanupSummary.timestampMs))
                                "Last auto-clean $dateStr • ${lastCleanupSummary.filesRemoved} file(s) " +
                                    "(${formatByteSize(lastCleanupSummary.bytesFreed)})"
                            } else {
                                "Removes old temp caches, 24h+ partial transfers, and unreferenced media"
                            }
                        }
                    Text(
                        subtitle,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StorageFileRow(
    entry: StorageFileEntry,
    thumbnailCache: LruCache<String, ImageBitmap>,
    isSelected: Boolean,
    selectionActive: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var thumbnail by remember(entry.mediaId) { mutableStateOf(thumbnailCache.get(entry.mediaId)) }
    val isImage =
        entry.messageType == ChatMessageType.PHOTO ||
            entry.mimeType.startsWith("image/", ignoreCase = true) ||
            entry.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) in
            setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    LaunchedEffect(entry.mediaId) {
        if (thumbnail != null) return@LaunchedEffect
        val hasThumb = entry.thumbnailBase64.isNotBlank()
        if (!hasThumb && (!isImage || entry.sizeBytes > 8L * 1024L * 1024L)) return@LaunchedEffect
        val decoded =
            withContext(Dispatchers.IO) {
                if (hasThumb) {
                    runCatching {
                        val bytes = Base64.decode(entry.thumbnailBase64, Base64.DEFAULT)
                        decodeSampledImageBitmap(bytes, maxDim = 160)
                    }.getOrNull()
                } else {
                    null
                } ?: if (isImage && entry.sizeBytes <= 8L * 1024L * 1024L) {
                    ChatMediaStore.readDecryptedMedia(context, entry.mediaId)?.let {
                        decodeSampledImageBitmap(it, maxDim = 160)
                    }
                } else {
                    null
                }
            }
        if (decoded != null) {
            thumbnailCache.put(entry.mediaId, decoded)
            thumbnail = decoded
        }
    }
    val icon: ImageVector =
        when {
            entry.isUpdateApk -> Icons.Default.Android
            entry.messageType == ChatMessageType.PHOTO -> Icons.Default.Image
            entry.messageType == ChatMessageType.VIDEO -> Icons.Default.VideoFile
            entry.messageType == ChatMessageType.AUDIO -> Icons.Default.AudioFile
            else -> Icons.AutoMirrored.Filled.InsertDriveFile
        }
    val badgeBg =
        when {
            entry.isOrphaned -> MaterialTheme.colorScheme.errorContainer
            entry.isUpdateApk -> MaterialTheme.colorScheme.secondaryContainer
            entry.messageType == ChatMessageType.PHOTO -> MaterialTheme.colorScheme.primaryContainer
            entry.messageType == ChatMessageType.VIDEO -> MaterialTheme.colorScheme.tertiaryContainer
            entry.messageType == ChatMessageType.AUDIO -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        }
    val badgeTint =
        when {
            entry.isOrphaned -> MaterialTheme.colorScheme.onErrorContainer
            entry.isUpdateApk -> MaterialTheme.colorScheme.onSecondaryContainer
            entry.messageType == ChatMessageType.PHOTO -> MaterialTheme.colorScheme.onPrimaryContainer
            entry.messageType == ChatMessageType.VIDEO -> MaterialTheme.colorScheme.onTertiaryContainer
            entry.messageType == ChatMessageType.AUDIO -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    val directionLabel =
        when {
            entry.isUpdateApk -> "Downloaded"
            entry.isOrphaned -> "Orphaned"
            entry.isOutgoing -> "Sent"
            else -> "Received"
        }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color =
            if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onToggleSelect,
                ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selectionActive) {
                Checkbox(checked = isSelected, onCheckedChange = { onToggleSelect() })
            } else {
                Box(
                    modifier =
                        Modifier
                            .size(42.dp)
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
                                        .padding(2.dp),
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
                        Icon(icon, contentDescription = null, tint = badgeTint, modifier = Modifier.size(20.dp))
                    }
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
                    "$directionLabel • ${entry.chatTitle}${if (entry.formattedDate.isNotBlank()) " • ${entry.formattedDate}" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                entry.formattedSize,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!selectionActive) {
                var menuExpanded by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "More options",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Open") },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                            },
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
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StorageFileGridItem(
    entry: StorageFileEntry,
    thumbnailCache: LruCache<String, ImageBitmap>,
    isGallery: Boolean,
    isSelected: Boolean,
    selectionActive: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
) {
    val context = LocalContext.current
    var thumbnail by remember(entry.mediaId) { mutableStateOf(thumbnailCache.get(entry.mediaId)) }
    val isImage =
        entry.messageType == ChatMessageType.PHOTO ||
            entry.mimeType.startsWith("image/", ignoreCase = true) ||
            entry.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) in
            setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    LaunchedEffect(entry.mediaId) {
        if (thumbnail != null) return@LaunchedEffect
        val hasThumb = entry.thumbnailBase64.isNotBlank()
        if (!hasThumb && (!isImage || entry.sizeBytes > 8L * 1024L * 1024L)) return@LaunchedEffect
        val decoded =
            withContext(Dispatchers.IO) {
                if (hasThumb) {
                    runCatching {
                        val bytes = Base64.decode(entry.thumbnailBase64, Base64.DEFAULT)
                        decodeSampledImageBitmap(bytes, maxDim = 240)
                    }.getOrNull()
                } else {
                    null
                } ?: if (isImage && entry.sizeBytes <= 8L * 1024L * 1024L) {
                    ChatMediaStore.readDecryptedMedia(context, entry.mediaId)?.let {
                        decodeSampledImageBitmap(it, maxDim = 240)
                    }
                } else {
                    null
                }
            }
        if (decoded != null) {
            thumbnailCache.put(entry.mediaId, decoded)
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
    val shape = RoundedCornerShape(if (isGallery) 8.dp else 14.dp)

    Surface(
        shape = shape,
        color =
            if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .combinedClickable(onClick = onClick, onLongClick = onToggleSelect),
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
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp),
                    )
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
                        Icon(
                            Icons.Default.VideoFile,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                if (isGallery) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)),
                                    ),
                                )
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        Text(
                            entry.formattedSize,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }

                if (selectionActive) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp),
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            if (!isGallery) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(
                        entry.fileName,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${entry.formattedSize} • ${entry.chatTitle}",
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
private fun StoragePreviewHost(
    entry: StorageFileEntry,
    allEntries: List<StorageFileEntry>,
    onDismiss: () -> Unit,
    onOpenExternally: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val ext = entry.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val isPhotoOrVideo =
        entry.localFilePath == null &&
            (
                entry.messageType == ChatMessageType.PHOTO ||
                    entry.messageType == ChatMessageType.VIDEO ||
                    entry.mimeType.startsWith("image/", ignoreCase = true) ||
                    entry.mimeType.startsWith("video/", ignoreCase = true) ||
                    ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "mp4", "mkv", "mov", "webm", "avi")
            )
    val isPdf =
        entry.localFilePath == null &&
            (entry.mimeType.equals("application/pdf", ignoreCase = true) || ext == "pdf")
    val isAudio =
        entry.messageType == ChatMessageType.AUDIO ||
            entry.mimeType.startsWith("audio/", ignoreCase = true) ||
            ext in setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    val isTextLike =
        entry.sizeBytes in 1L..(512L * 1024L) &&
            (
                entry.mimeType.startsWith("text/", ignoreCase = true) ||
                    ext in setOf("txt", "json", "md", "log", "csv", "xml", "yaml", "yml")
            )

    when {
        isPhotoOrVideo -> {
            val gallery =
                remember(allEntries) {
                    allEntries.filter { candidate ->
                        candidate.localFilePath == null &&
                            (
                                candidate.messageType == ChatMessageType.PHOTO ||
                                    candidate.messageType == ChatMessageType.VIDEO ||
                                    candidate.mimeType.startsWith("image/", ignoreCase = true) ||
                                    candidate.mimeType.startsWith("video/", ignoreCase = true)
                            )
                    }
                }
            val startIdx = gallery.indexOfFirst { it.mediaId == entry.mediaId }.coerceAtLeast(0)
            val items =
                remember(gallery, entry.mediaId) {
                    if (gallery.isEmpty()) {
                        listOf(entry.toChatRichPayload() to "${entry.formattedSize} • ${entry.chatTitle}")
                    } else {
                        gallery.map { it.toChatRichPayload() to "${it.formattedSize} • ${it.chatTitle}" }
                    }
                }
            ChatPhotoViewerDialog(
                photos = items,
                initialIndex = startIdx,
                onDismiss = onDismiss,
            )
        }
        isPdf -> {
            ChatPdfViewerDialog(
                payload = entry.toChatRichPayload(),
                caption = "${entry.formattedSize} • ${entry.chatTitle}",
                onDismiss = onDismiss,
            )
        }
        isAudio || isTextLike || entry.localFilePath != null -> {
            StorageFilePreviewDialog(
                entry = entry,
                isAudio = isAudio,
                onDismiss = onDismiss,
                onOpenExternally = onOpenExternally,
                onShare = onShare,
                onDelete = onDelete,
            )
        }
        else -> {
            ChatUnsupportedFileViewerDialog(
                payload = entry.toChatRichPayload(),
                caption = "${entry.formattedSize} • ${entry.chatTitle}",
                onDismiss = onDismiss,
            )
        }
    }
}

private fun StorageFileEntry.toChatRichPayload(): ChatRichPayload =
    ChatRichPayload(
        mediaId = mediaId,
        fileName = fileName,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        thumbnailBase64 = thumbnailBase64,
    )

private suspend fun loadStoragePreviewContent(
    context: android.content.Context,
    entry: StorageFileEntry,
    isImage: Boolean,
    isTextLike: Boolean,
): Pair<ImageBitmap?, String?> =
    withContext(Dispatchers.IO) {
        val rawBytes =
            if ((isImage && entry.sizeBytes <= 24L * 1024L * 1024L) || isTextLike) {
                entry.localFilePath?.let { path -> runCatching { java.io.File(path).readBytes() }.getOrNull() }
                    ?: ChatMediaStore.readDecryptedMedia(context, entry.mediaId)
            } else {
                null
            }
        when {
            isImage && rawBytes != null -> decodeSampledImageBitmap(rawBytes, maxDim = 1600) to null
            isTextLike && rawBytes != null -> null to rawBytes.toString(Charsets.UTF_8).take(16_000)
            entry.thumbnailBase64.isNotBlank() -> {
                val thumb =
                    runCatching {
                        val bytes = Base64.decode(entry.thumbnailBase64, Base64.DEFAULT)
                        decodeSampledImageBitmap(bytes, maxDim = 1600)
                    }.getOrNull()
                thumb to null
            }
            else -> null to null
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StorageFilePreviewDialog(
    entry: StorageFileEntry,
    isAudio: Boolean,
    onDismiss: () -> Unit,
    onOpenExternally: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var previewBitmap by remember(entry.mediaId) { mutableStateOf<ImageBitmap?>(null) }
    var previewText by remember(entry.mediaId) { mutableStateOf<String?>(null) }
    var isLoadingPreview by remember(entry.mediaId) { mutableStateOf(false) }

    val isImage =
        entry.messageType == ChatMessageType.PHOTO ||
            entry.mimeType.startsWith("image/", ignoreCase = true) ||
            entry.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) in
            setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    val isTextLike =
        !isImage &&
            entry.sizeBytes in 1L..(512L * 1024L) &&
            (
                entry.mimeType.startsWith("text/", ignoreCase = true) ||
                    entry.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) in
                    setOf("txt", "json", "md", "log", "csv", "xml", "yaml", "yml")
            )

    LaunchedEffect(entry.mediaId) {
        val hasThumb = entry.thumbnailBase64.isNotBlank()
        if (!isImage && !isTextLike && !hasThumb) return@LaunchedEffect
        isLoadingPreview = true
        val (bitmap, text) = loadStoragePreviewContent(context, entry, isImage, isTextLike)
        previewBitmap = bitmap
        previewText = text
        isLoadingPreview = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                entry.fileName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${entry.formattedSize} • ${entry.chatTitle}" +
                                    if (entry.formattedDate.isNotBlank()) " • ${entry.formattedDate}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close preview")
                        }
                    },
                )
            },
            bottomBar = {
                Surface(tonalElevation = 4.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = onOpenExternally,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open")
                        }
                        OutlinedButton(
                            onClick = onShare,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                        TextButton(
                            onClick = onDelete,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text("Delete")
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isLoadingPreview -> CircularProgressIndicator()
                    previewBitmap != null -> {
                        Image(
                            bitmap = previewBitmap!!,
                            contentDescription = entry.fileName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(8.dp),
                        )
                    }
                    isAudio -> {
                        StorageAudioPlayerBox(entry = entry)
                    }
                    previewText != null -> {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(16.dp),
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
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(24.dp),
                        ) {
                            val typeIcon =
                                when (entry.messageType) {
                                    ChatMessageType.VIDEO -> Icons.Default.VideoFile
                                    ChatMessageType.AUDIO -> Icons.Default.AudioFile
                                    else -> Icons.AutoMirrored.Filled.InsertDriveFile
                                }
                            Icon(
                                typeIcon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(64.dp),
                            )
                            Text(
                                "Tap Open to view this file in an external app",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageAudioPlayerBox(entry: StorageFileEntry) {
    val context = LocalContext.current
    var audioFile by remember(entry.mediaId) { mutableStateOf<java.io.File?>(null) }
    var isDecrypting by remember(entry.mediaId) { mutableStateOf(true) }
    var loadError by remember(entry.mediaId) { mutableStateOf(false) }
    var isPlaying by remember(entry.mediaId) { mutableStateOf(false) }
    var positionMs by remember(entry.mediaId) { mutableIntStateOf(0) }
    var durationMs by remember(entry.mediaId) { mutableIntStateOf(0) }
    val player = remember(entry.mediaId) { MediaPlayer() }
    val disposed = remember(entry.mediaId) { java.util.concurrent.atomic.AtomicBoolean(false) }
    var exportedTempFile by remember(entry.mediaId) { mutableStateOf<java.io.File?>(null) }

    LaunchedEffect(entry.mediaId) {
        isDecrypting = true
        loadError = false
        val file =
            withContext(Dispatchers.IO) {
                entry.localFilePath?.let { java.io.File(it) }
                    ?: ChatMediaStore.exportDecryptedToShareCache(context, entry.mediaId, entry.fileName)
                        ?.also { exportedTempFile = it }
            }
        if (disposed.get() || file == null || !file.exists()) {
            loadError = true
            isDecrypting = false
            return@LaunchedEffect
        }
        val prepared =
            withContext(Dispatchers.IO) {
                runCatching {
                    synchronized(player) {
                        if (disposed.get()) return@runCatching null
                        player.setDataSource(file.absolutePath)
                        player.prepare()
                        player.duration
                    }
                }.getOrNull()
            }
        if (disposed.get()) return@LaunchedEffect
        if (prepared == null) {
            loadError = true
        } else {
            audioFile = file
            durationMs = prepared.coerceAtLeast(1)
            player.setOnCompletionListener {
                isPlaying = false
                positionMs = 0
                runCatching { player.seekTo(0) }
            }
        }
        isDecrypting = false
    }

    LaunchedEffect(isPlaying, audioFile) {
        while (isPlaying && audioFile != null && !disposed.get()) {
            positionMs = runCatching { player.currentPosition }.getOrDefault(positionMs)
            delay(200)
        }
    }

    DisposableEffect(entry.mediaId) {
        onDispose {
            disposed.set(true)
            runCatching {
                synchronized(player) {
                    if (player.isPlaying) player.stop()
                    player.release()
                }
            }
            val temp = exportedTempFile
            if (temp != null && entry.localFilePath == null) {
                runCatching { temp.delete() }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.AudioFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(44.dp),
            )
        }
        when {
            isDecrypting -> CircularProgressIndicator()
            loadError -> {
                Text(
                    "Unable to play this audio file in-app. Tap Open below to try an external player.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> {
                FilledTonalButton(
                    onClick = {
                        if (isPlaying) {
                            runCatching { player.pause() }
                            isPlaying = false
                        } else {
                            runCatching { player.start() }
                            isPlaying = true
                        }
                    },
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isPlaying) "Pause" else "Play")
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                        onValueChange = { next ->
                            positionMs = next.toInt()
                            runCatching { player.seekTo(next.toInt()) }
                        },
                        valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(formatDurationMs(positionMs), style = MaterialTheme.typography.labelSmall)
                        Text(formatDurationMs(durationMs), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

private const val MANUAL_PARTIAL_MIN_AGE_MS = 15L * 60L * 1000L
private const val MANUAL_ORPHAN_GRACE_MS = 60L * 1000L

private fun formatDurationMs(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format(Locale.US, "%d:%02d", min, sec)
}

private fun decodeSampledImageBitmap(
    bytes: ByteArray,
    maxDim: Int,
): ImageBitmap? =
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    }.getOrNull()

@Composable
private fun StorageStatRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}
