package dev.zophop.core.ui.storage

import dev.zophop.data.ChatMessageType

interface StorageEntryItem {
    val fileName: String
    val messageType: String
    val isOutgoing: Boolean
    val isOrphaned: Boolean
    val chatTitle: String
    val sender: String
    val timestamp: Long
    val sizeBytes: Long
}

enum class StorageFileFilter(
    val label: String,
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

enum class StorageViewMode(
    val label: String,
) {
    LIST("List"),
    GRID("Grid"),
    GALLERY("Gallery"),
}

fun <T : StorageEntryItem> filterStorageEntries(
    files: List<T>,
    selectedFilter: StorageFileFilter,
    searchQuery: String,
    sortByLargest: Boolean,
): List<T> {
    val q = searchQuery.trim().lowercase()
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
                    entry.fileName.lowercase().contains(q) ||
                    entry.chatTitle.lowercase().contains(q) ||
                    entry.sender.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    return if (sortByLargest) {
        base.sortedByDescending { it.sizeBytes }
    } else {
        base.sortedByDescending { it.timestamp }
    }
}
