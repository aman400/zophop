package dev.zophop.ui

import android.util.LruCache
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.grid.items as gridItems

@Stable
internal interface StorageItemHost {
    fun onToggleSelect(mediaId: String)

    fun onPreview(entry: StorageFileEntry)

    fun onOpen(entry: StorageFileEntry)

    fun onDelete(entry: StorageFileEntry)
}

@Immutable
internal data class StorageFileListState(
    val viewMode: StorageViewMode,
    val filteredFiles: List<StorageFileEntry>,
    val selectedMediaIds: Set<String>,
)

@Composable
internal fun StorageManagerFilesCollection(
    state: StorageFileListState,
    thumbnailCache: LruCache<String, ImageBitmap>,
    overviewContent: @Composable () -> Unit,
    host: StorageItemHost,
) {
    val selectionActive = state.selectedMediaIds.isNotEmpty()
    if (state.viewMode == StorageViewMode.LIST) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "overview", contentType = "overview") { overviewContent() }
            if (state.filteredFiles.isEmpty()) {
                item(key = "empty", contentType = "empty") { StorageEmptyFilesPlaceholder() }
            } else {
                items(
                    items = state.filteredFiles,
                    key = { it.mediaId },
                    contentType = { "file_row" },
                ) { entry ->
                    val isSelected = entry.mediaId in state.selectedMediaIds
                    StorageFileRow(
                        entry = entry,
                        thumbnailCache = thumbnailCache,
                        isSelected = isSelected,
                        selectionActive = selectionActive,
                        onClick = {
                            if (selectionActive) host.onToggleSelect(entry.mediaId) else host.onPreview(entry)
                        },
                        onToggleSelect = { host.onToggleSelect(entry.mediaId) },
                        onOpen = { host.onOpen(entry) },
                        onDelete = { host.onDelete(entry) },
                    )
                }
            }
        }
    } else {
        val isGallery = state.viewMode == StorageViewMode.GALLERY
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
            if (state.filteredFiles.isEmpty()) {
                item(
                    key = "empty",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "empty",
                ) { StorageEmptyFilesPlaceholder() }
            } else {
                gridItems(
                    items = state.filteredFiles,
                    key = { it.mediaId },
                    contentType = { if (isGallery) "gallery_tile" else "grid_card" },
                ) { entry ->
                    val isSelected = entry.mediaId in state.selectedMediaIds
                    StorageFileGridItem(
                        entry = entry,
                        thumbnailCache = thumbnailCache,
                        isGallery = isGallery,
                        isSelected = isSelected,
                        selectionActive = selectionActive,
                        onClick = {
                            if (selectionActive) host.onToggleSelect(entry.mediaId) else host.onPreview(entry)
                        },
                        onToggleSelect = { host.onToggleSelect(entry.mediaId) },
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
