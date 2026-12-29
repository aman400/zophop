@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Base64
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.data.DatabaseEncryption
import dev.zophop.feature.backup.CloudBackupClient
import dev.zophop.feature.backup.CloudBackupSyncEngine
import dev.zophop.feature.backup.CloudSnapshotManifest
import dev.zophop.feature.backup.CloudSnapshotPage
import dev.zophop.feature.backup.CloudSnapshotRecord
import dev.zophop.worker.backup.CloudBackupPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Immutable
internal data class SnapshotRowUi(
    val key: String,
    val id: String,
    val kindLabel: String,
    val isLatest: Boolean,
    val relTime: String,
    val formattedDate: String,
    val statsText: String,
    val record: CloudSnapshotRecord,
)

@Suppress("CyclomaticComplexMethod", "TooGenericExceptionCaught")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemoteSnapshotHistoryDialog(
    context: Context,
    loadPage: suspend (page: Int, pageSize: Int) -> CloudSnapshotPage,
    onSelectSnapshot: suspend (CloudSnapshotRecord) -> Unit,
    onDismiss: () -> Unit,
) {
    val pageSize = 20
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()) }
    val latestLoadPage by rememberUpdatedState(loadPage)

    var reloadKey by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<SnapshotRowUi>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var nextPageToLoad by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var hasLoadedOnce by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var selectingSnapshotId by remember { mutableStateOf<String?>(null) }
    var selectError by remember { mutableStateOf<String?>(null) }

    val isSelecting = selectingSnapshotId != null
    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { !isSelecting },
        )

    fun mapSnapshotsToRows(
        snaps: List<CloudSnapshotRecord>,
        markFirstAsLatest: Boolean,
    ): List<SnapshotRowUi> =
        snaps.mapIndexed { idx, snap ->
            val createdMs = snapshotCreatedAtMs(snap.createdAt)
            SnapshotRowUi(
                key = snap.id.ifBlank { "${snap.createdAt}-${snap.manifestObjectKey}" },
                id = snap.id,
                kindLabel = snap.kind.uppercase(Locale.US),
                isLatest = markFirstAsLatest && idx == 0,
                relTime = if (createdMs > 0L) DateUtils.getRelativeTimeSpanString(createdMs).toString() else "Unknown date",
                formattedDate = if (createdMs > 0L) dateFmt.format(Date(createdMs)) else snap.id.take(12),
                statsText = formatSnapshotStats(context, snap),
                record = snap,
            )
        }

    LaunchedEffect(reloadKey) {
        isLoading = true
        isLoadingMore = false
        errorMsg = null
        loadMoreError = null
        hasMore = false
        nextPageToLoad = 1
        try {
            val resp = latestLoadPage(1, pageSize)
            val mapped =
                withContext(Dispatchers.Default) {
                    mapSnapshotsToRows(resp.snapshots, markFirstAsLatest = true)
                }
            rows = mapped
            total = resp.total.coerceAtLeast(mapped.size)
            hasLoadedOnce = true
            hasMore = resp.hasMore || (resp.page < resp.totalPages && resp.snapshots.isNotEmpty())
            nextPageToLoad = (resp.page.coerceAtLeast(1)) + 1
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Exception) {
            android.util.Log.w("CloudBackupDialog", "Failed to load backup history page 1", err)
            errorMsg = err.message ?: "Failed to load snapshots"
        } finally {
            isLoading = false
        }
    }

    fun loadNextPage() {
        if (isLoading || isLoadingMore || !hasMore) return
        val targetPage = nextPageToLoad
        val reloadSnapshot = reloadKey
        isLoadingMore = true
        loadMoreError = null
        scope.launch {
            try {
                val resp = latestLoadPage(targetPage, pageSize)
                if (reloadSnapshot != reloadKey) return@launch
                val existingKeys = rows.mapTo(HashSet()) { it.key }
                val newMapped =
                    withContext(Dispatchers.Default) {
                        mapSnapshotsToRows(resp.snapshots, markFirstAsLatest = false)
                            .filterNot { it.key in existingKeys }
                    }
                rows = rows + newMapped
                total = resp.total.coerceAtLeast(rows.size)
                nextPageToLoad = targetPage + 1
                hasMore =
                    newMapped.isNotEmpty() &&
                    (resp.hasMore || resp.page < resp.totalPages)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                android.util.Log.w("CloudBackupDialog", "Failed to load backup history page $targetPage", err)
                loadMoreError = err.message ?: "Failed to load more backups"
            } finally {
                if (reloadSnapshot == reloadKey) {
                    isLoadingMore = false
                }
            }
        }
    }

    LaunchedEffect(listState, rows.size, hasMore, isLoading, isLoadingMore) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItems > 0 && lastVisible >= totalItems - 5
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (hasMore && !isLoading && !isLoadingMore) {
                    loadNextPage()
                }
            }
    }

    val handleSelect: (CloudSnapshotRecord) -> Unit = { snap ->
        selectError = null
        selectingSnapshotId = snap.id
        scope.launch {
            runCatching { onSelectSnapshot(snap) }
                .onFailure { err ->
                    selectError = "Could not inspect snapshot: ${err.message}"
                }
            selectingSnapshotId = null
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSelecting) onDismiss() },
        sheetState = sheetState,
        sheetGesturesEnabled = !isSelecting,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = cs.surface,
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
            RemoteSnapshotHistoryHeader(
                hasPageData = hasLoadedOnce,
                total = total,
                canRefresh = !isLoading && !isSelecting,
                canDismiss = !isSelecting,
                onRefresh = { reloadKey++ },
                onDismiss = onDismiss,
            )

            HorizontalDivider()

            selectError?.let { err ->
                Surface(
                    color = cs.errorContainer,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            RemoteSnapshotHistoryBody(
                rows = rows,
                listState = listState,
                isLoading = isLoading,
                isLoadingMore = isLoadingMore,
                loadMoreError = loadMoreError,
                errorMsg = errorMsg,
                selectingSnapshotId = selectingSnapshotId,
                onRetry = { reloadKey++ },
                onRetryLoadMore = { loadNextPage() },
                onSelect = handleSelect,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            HorizontalDivider()

            RemoteSnapshotHistoryFooter(
                loadedCount = rows.size,
                total = total,
                hasMore = hasMore,
                canDismiss = !isSelecting,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
internal fun RemoteSnapshotHistoryHeader(
    hasPageData: Boolean,
    total: Int,
    canRefresh: Boolean,
    canDismiss: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Default.History,
            contentDescription = null,
            tint = cs.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Restore Cloud Backup",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text =
                    if (hasPageData) {
                        "$total backup${if (total == 1) "" else "s"} available • newest first"
                    } else {
                        "Choose a snapshot to restore"
                    },
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(enabled = canRefresh, onClick = onRefresh) {
            Icon(Icons.Default.Refresh, contentDescription = "Refresh history")
        }
        IconButton(enabled = canDismiss, onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = "Close")
        }
    }
}

@Composable
internal fun RemoteSnapshotHistoryBody(
    rows: List<SnapshotRowUi>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    loadMoreError: String?,
    errorMsg: String?,
    selectingSnapshotId: String?,
    onRetry: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onSelect: (CloudSnapshotRecord) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when {
            isLoading -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    Text(
                        text = "Loading backup history…",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            errorMsg != null -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = cs.error)
                    Text(
                        text = errorMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.error,
                    )
                    OutlinedButton(onClick = onRetry) {
                        Text("Retry")
                    }
                }
            }
            rows.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No cloud snapshots available yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = rows,
                        key = { it.key },
                        contentType = { "snapshot_row" },
                    ) { row ->
                        RemoteSnapshotHistoryRow(
                            row = row,
                            isRowBusy = selectingSnapshotId == row.id,
                            enabled = selectingSnapshotId == null,
                            onSelect = { onSelect(row.record) },
                        )
                    }
                    if (isLoadingMore || loadMoreError != null) {
                        item(key = "footer_loader", contentType = "footer") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isLoadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    TextButton(onClick = onRetryLoadMore) {
                                        Text(loadMoreError ?: "Retry loading more")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RemoteSnapshotHistoryRow(
    row: SnapshotRowUi,
    isRowBusy: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme

    OutlinedCard(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = cs.secondaryContainer,
                    ) {
                        Text(
                            text = row.kindLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSecondaryContainer,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (row.isLatest) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = cs.primaryContainer,
                        ) {
                            Text(
                                text = "Latest",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onPrimaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = row.relTime,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    text = row.formattedDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = row.statsText,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                enabled = enabled,
                onClick = onSelect,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (isRowBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Text("Select", maxLines = 1)
                }
            }
        }
    }
}

internal fun formatSnapshotStats(
    context: Context,
    snap: CloudSnapshotRecord,
): String {
    val totalBytes = (snap.chatBytes + snap.mediaBytes).coerceAtLeast(0L)
    return buildList {
        add("${snap.messageCount} msgs")
        if (snap.mediaCount > 0) add("${snap.mediaCount} media")
        if (snap.workflowsCount > 0) add("${snap.workflowsCount} workflows")
        if (snap.credentialsCount > 0) add("${snap.credentialsCount} creds")
        if (snap.preconditionsCount > 0) add("${snap.preconditionsCount} preconds")
        if (totalBytes > 0L) add(Formatter.formatShortFileSize(context, totalBytes))
    }.joinToString(" • ")
}

@Composable
internal fun RemoteSnapshotHistoryFooter(
    loadedCount: Int,
    total: Int,
    hasMore: Boolean,
    canDismiss: Boolean,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text =
                when {
                    loadedCount == 0 -> ""
                    hasMore && total > 0 -> "Showing $loadedCount of $total"
                    total > 0 -> "$loadedCount backup${if (loadedCount == 1) "" else "s"} loaded"
                    else -> "Showing $loadedCount"
                },
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            maxLines = 1,
        )
        TextButton(enabled = canDismiss, onClick = onDismiss) {
            Text("Close")
        }
    }
}

internal suspend fun fetchRemoteManifestForSnapshot(
    context: Context,
    prefs: android.content.SharedPreferences,
    client: CloudBackupClient,
    serverUrl: String,
    sessionToken: String,
    snapshot: CloudSnapshotRecord,
): CloudSnapshotManifest {
    val brk = Base64.decode(DatabaseEncryption.decrypt(prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty()), Base64.NO_WRAP)
    val scratch = File(context.cacheDir, "cloud_inspect_scratch_${System.currentTimeMillis()}")
    return try {
        withContext(Dispatchers.IO) {
            CloudBackupSyncEngine(client).fetchSnapshotManifest(
                serverUrl = serverUrl,
                sessionToken = sessionToken,
                brk = brk,
                snapshot = snapshot,
                scratchDir = scratch,
            )
        }
    } finally {
        brk.fill(0)
        scratch.deleteRecursively()
    }
}
