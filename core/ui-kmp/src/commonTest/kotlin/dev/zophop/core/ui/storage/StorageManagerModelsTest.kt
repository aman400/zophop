package dev.zophop.core.ui.storage

import dev.zophop.data.ChatMessageType
import kotlin.test.Test
import kotlin.test.assertEquals

class StorageManagerModelsTest {
    private data class FakeStorageEntry(
        override val fileName: String,
        override val messageType: String,
        override val isOutgoing: Boolean,
        override val isOrphaned: Boolean,
        override val chatTitle: String,
        override val sender: String,
        override val timestamp: Long,
        override val sizeBytes: Long,
    ) : StorageEntryItem

    private val sampleEntries =
        listOf(
            FakeStorageEntry(
                fileName = "vacation_photo.jpg",
                messageType = ChatMessageType.PHOTO,
                isOutgoing = true,
                isOrphaned = false,
                chatTitle = "Family",
                sender = "Alice",
                timestamp = 100L,
                sizeBytes = 500L,
            ),
            FakeStorageEntry(
                fileName = "clip.mp4",
                messageType = ChatMessageType.VIDEO,
                isOutgoing = false,
                isOrphaned = false,
                chatTitle = "Work",
                sender = "Bob",
                timestamp = 300L,
                sizeBytes = 2_000L,
            ),
            FakeStorageEntry(
                fileName = "invoice.pdf",
                messageType = ChatMessageType.FILE,
                isOutgoing = false,
                isOrphaned = false,
                chatTitle = "Billing",
                sender = "Carol",
                timestamp = 200L,
                sizeBytes = 1_200L,
            ),
            FakeStorageEntry(
                fileName = "voice_note.m4a",
                messageType = ChatMessageType.AUDIO,
                isOutgoing = true,
                isOrphaned = false,
                chatTitle = "Family",
                sender = "Alice",
                timestamp = 400L,
                sizeBytes = 300L,
            ),
            FakeStorageEntry(
                fileName = "orphan_doc.pdf",
                messageType = ChatMessageType.FILE,
                isOutgoing = true,
                isOrphaned = true,
                chatTitle = "Old Chat",
                sender = "Dave",
                timestamp = 500L,
                sizeBytes = 900L,
            ),
        )

    @Test
    fun `filterStorageEntries filters by all categories`() {
        assertEquals(
            listOf("orphan_doc.pdf", "voice_note.m4a", "clip.mp4", "invoice.pdf", "vacation_photo.jpg"),
            filterStorageEntries(sampleEntries, StorageFileFilter.ALL, "", sortByLargest = false)
                .map { it.fileName },
        )
        assertEquals(
            listOf("voice_note.m4a", "vacation_photo.jpg"),
            filterStorageEntries(sampleEntries, StorageFileFilter.SENT, "", sortByLargest = false)
                .map { it.fileName },
        )
        assertEquals(
            listOf("clip.mp4", "invoice.pdf"),
            filterStorageEntries(sampleEntries, StorageFileFilter.RECEIVED, "", sortByLargest = false)
                .map { it.fileName },
        )
        assertEquals(
            listOf("vacation_photo.jpg"),
            filterStorageEntries(sampleEntries, StorageFileFilter.PHOTOS, "", sortByLargest = false)
                .map { it.fileName },
        )
        assertEquals(
            listOf("clip.mp4"),
            filterStorageEntries(sampleEntries, StorageFileFilter.VIDEOS, "", sortByLargest = false)
                .map { it.fileName },
        )
        assertEquals(
            listOf("invoice.pdf"),
            filterStorageEntries(sampleEntries, StorageFileFilter.FILES, "", sortByLargest = false)
                .map { it.fileName },
        )
        assertEquals(
            listOf("voice_note.m4a"),
            filterStorageEntries(sampleEntries, StorageFileFilter.AUDIO, "", sortByLargest = false)
                .map { it.fileName },
        )
        assertEquals(
            listOf("orphan_doc.pdf"),
            filterStorageEntries(sampleEntries, StorageFileFilter.ORPHANED, "", sortByLargest = false)
                .map { it.fileName },
        )
    }

    @Test
    fun `filterStorageEntries matches query across fileName, chatTitle, and sender and sorts by largest`() {
        assertEquals(
            listOf("voice_note.m4a", "vacation_photo.jpg"),
            filterStorageEntries(sampleEntries, StorageFileFilter.ALL, "  family ", sortByLargest = false)
                .map { it.fileName },
        )
        assertEquals(
            listOf("clip.mp4"),
            filterStorageEntries(sampleEntries, StorageFileFilter.ALL, "BOB", sortByLargest = false)
                .map { it.fileName },
        )
        assertEquals(
            listOf("clip.mp4", "invoice.pdf", "orphan_doc.pdf", "vacation_photo.jpg", "voice_note.m4a"),
            filterStorageEntries(sampleEntries, StorageFileFilter.ALL, "", sortByLargest = true)
                .map { it.fileName },
        )
    }
}
