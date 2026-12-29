package dev.zophop.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun formatBytesDesktop(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KiB", "MiB", "GiB", "TiB")
    var v = bytes.toDouble() / 1024.0
    var idx = 0
    while (v >= 1024.0 && idx < units.lastIndex) {
        v /= 1024.0
        idx++
    }
    return String.format(Locale.US, "%.1f %s", v, units[idx])
}

internal fun desktopSnapshotCreatedAtMs(createdAt: Long): Long =
    if (createdAt in 1L until 10_000_000_000L) createdAt * 1000L else createdAt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopSnapshotHistoryDialog(
    loadPage: suspend (page: Int, pageSize: Int) -> DesktopSnapshotPage,
    onRestoreSnapshot: suspend (DesktopSnapshotRecord) -> String,
    onRestoreComplete: (String) -> Unit,
    onDeleteSnapshot: suspend (DesktopSnapshotRecord) -> Unit,
    onDismiss: () -> Unit,
) {
    val pageSize = 8
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    var currentPage by remember { mutableIntStateOf(1) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var pageData by remember { mutableStateOf<DesktopSnapshotPage?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var actionSnapshotId by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<DesktopSnapshotRecord?>(null) }

    LaunchedEffect(currentPage, reloadKey) {
        isLoading = true
        errorMsg = null
        runCatching { loadPage(currentPage, pageSize) }
            .onSuccess { resp ->
                pageData = resp
                if (resp.page != currentPage) currentPage = resp.page
            }.onFailure { err ->
                errorMsg = err.message ?: "Failed to load snapshots"
            }
        isLoading = false
    }

    val total = pageData?.total ?: 0
    val totalPages = (pageData?.totalPages ?: 1).coerceAtLeast(1)
    val itemsList = pageData?.snapshots.orEmpty()
    val isActionBusy = actionSnapshotId != null

    Dialog(onDismissRequest = { if (!isActionBusy) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = cs.surface,
            tonalElevation = 6.dp,
            modifier =
                Modifier
                    .widthIn(min = 480.dp, max = 680.dp)
                    .heightIn(min = 280.dp, max = 560.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Default.History, contentDescription = null, tint = cs.primary)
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
                                if (pageData != null) {
                                    "$total backup${if (total == 1) "" else "s"} available • newest first"
                                } else {
                                    "Choose a snapshot to restore"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(enabled = !isLoading && !isActionBusy, onClick = { reloadKey++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh history")
                    }
                    IconButton(enabled = !isActionBusy, onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                HorizontalDivider()

                actionError?.let { err ->
                    Surface(
                        color = cs.errorContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 180.dp),
                ) {
                    when {
                        isLoading -> {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                Text("Loading backup history…", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                        }
                        errorMsg != null -> {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(errorMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = cs.error)
                                OutlinedButton(onClick = { reloadKey++ }) {
                                    Text("Retry")
                                }
                            }
                        }
                        itemsList.isEmpty() -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("No cloud snapshots available yet.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                itemsIndexed(itemsList, key = { _, s -> s.id.ifBlank { "${s.createdAt}-${s.manifestObjectKey}" } }) { idx, snap ->
                                    val isLatest = currentPage == 1 && idx == 0
                                    val isRowBusy = actionSnapshotId == snap.id
                                    val totalBytes = (snap.chatBytes + snap.mediaBytes).coerceAtLeast(0L)
                                    val createdMs = desktopSnapshotCreatedAtMs(snap.createdAt)
                                    val dateText = if (createdMs > 0L) dateFmt.format(Date(createdMs)) else snap.id.take(12)
                                    val stats =
                                        buildList {
                                            add("${snap.messageCount} msgs")
                                            if (snap.mediaCount > 0) add("${snap.mediaCount} media")
                                            if (snap.workflowsCount > 0) add("${snap.workflowsCount} workflows")
                                            if (snap.credentialsCount > 0) add("${snap.credentialsCount} creds")
                                            if (snap.preconditionsCount > 0) add("${snap.preconditionsCount} preconds")
                                            if (totalBytes > 0L) add(formatBytesDesktop(totalBytes))
                                        }

                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = cs.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth(),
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
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Surface(shape = RoundedCornerShape(6.dp), color = cs.secondaryContainer) {
                                                        Text(
                                                            snap.kind.uppercase(Locale.US),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = cs.onSecondaryContainer,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        )
                                                    }
                                                    if (isLatest) {
                                                        Surface(shape = RoundedCornerShape(6.dp), color = cs.primaryContainer) {
                                                            Text(
                                                                "Latest",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = cs.onPrimaryContainer,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        dateText,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                                Text(
                                                    text = stats.joinToString(" • "),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = cs.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            OutlinedButton(
                                                enabled = !isActionBusy,
                                                onClick = {
                                                    actionError = null
                                                    actionSnapshotId = snap.id
                                                    scope.launch {
                                                        runCatching { onRestoreSnapshot(snap) }
                                                            .onSuccess { msg -> onRestoreComplete(msg) }
                                                            .onFailure { err -> actionError = "Restore failed: ${err.message}" }
                                                        actionSnapshotId = null
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            ) {
                                                if (isRowBusy) {
                                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                                } else {
                                                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Restore")
                                                }
                                            }
                                            IconButton(
                                                enabled = !isActionBusy,
                                                onClick = { pendingDelete = snap },
                                            ) {
                                                Icon(Icons.Default.Delete, contentDescription = "Delete snapshot")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (totalPages > 1 || currentPage > 1) {
                        TextButton(
                            enabled = !isLoading && !isActionBusy && currentPage > 1,
                            onClick = { currentPage = (currentPage - 1).coerceAtLeast(1) },
                        ) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("Prev")
                        }
                        Text(
                            text = "Page $currentPage of $totalPages ($total total)",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                        TextButton(
                            enabled = !isLoading && !isActionBusy && currentPage < totalPages,
                            onClick = { currentPage = (currentPage + 1).coerceAtMost(totalPages) },
                        ) {
                            Text("Next")
                            Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                        TextButton(enabled = !isActionBusy, onClick = onDismiss) {
                            Text("Close")
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { delSnap ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete Backup Snapshot?") },
            text = {
                Text("This permanently deletes snapshot ${delSnap.id.take(12)} and any unreferenced encrypted chunks from the server.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error),
                    onClick = {
                        pendingDelete = null
                        actionError = null
                        actionSnapshotId = delSnap.id
                        scope.launch {
                            runCatching { onDeleteSnapshot(delSnap) }
                                .onSuccess { reloadKey++ }
                                .onFailure { err -> actionError = "Failed to delete snapshot: ${err.message}" }
                            actionSnapshotId = null
                        }
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}
