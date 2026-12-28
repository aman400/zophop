package dev.zophop.worker.blob

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.AppDatabase
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.RoomChatRepository
import dev.zophop.ui.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, sdk = [34])
class BlobTransferSecurityAndStoreTest {
    private lateinit var context: Application
    private lateinit var db: AppDatabase
    private lateinit var chatRepo: RoomChatRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db =
            Room
                .inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        chatRepo = RoomChatRepository(db.chatDao())
    }

    @After
    fun tearDown() {
        ChatMediaStore.clearAllMedia(context)
        db.close()
    }

    @Test
    fun blobUrlSecurity_allowsHttpsAndLocalhost_rejectsCleartextRemote() {
        assertEquals(
            "https://blob.zophop.example",
            BlobUrlSecurity.normalizeAndValidate("https://blob.zophop.example/", allowDebugHttp = false),
        )
        assertEquals(
            "http://127.0.0.1:8081",
            BlobUrlSecurity.normalizeAndValidate("http://127.0.0.1:8081/", allowDebugHttp = false),
        )
        assertEquals(
            "http://localhost:8081",
            BlobUrlSecurity.normalizeAndValidate("http://localhost:8081", allowDebugHttp = false),
        )
        assertNull(BlobUrlSecurity.normalizeAndValidate("http://100.64.0.13:8081/", allowDebugHttp = false))
        assertNull(BlobUrlSecurity.normalizeAndValidate("http://server.tailnet.ts.net:8081/", allowDebugHttp = false))
        assertEquals(
            "http://100.64.0.13:8081",
            BlobUrlSecurity.normalizeAndValidate("http://100.64.0.13:8081/", allowDebugHttp = true),
        )
        assertEquals(
            "http://server.tailnet.ts.net:8081",
            BlobUrlSecurity.normalizeAndValidate("http://server.tailnet.ts.net:8081/", allowDebugHttp = true),
        )
        assertNull(BlobUrlSecurity.normalizeAndValidate("http://blob.zophop.example", allowDebugHttp = true))
        assertNull(BlobUrlSecurity.normalizeAndValidate("ftp://blob.zophop.example", allowDebugHttp = true))
        assertNull(BlobUrlSecurity.normalizeAndValidate("", allowDebugHttp = true))
    }

    @Test
    fun chatMediaStore_streamSaveExportAndImportVerifyKeyAndSha256() {
        val raw = ByteArray(120_000) { (it * 29 + 5).toByte() }
        val expectedSha = ChatRichContentCodec.sha256Hex(raw)

        val saveResult = ChatMediaStore.saveEncryptedMediaFromStream(context, "src_vid_1", raw.inputStream())
        assertTrue(saveResult.success)
        assertEquals(raw.size.toLong(), saveResult.sizeBytes)
        assertEquals(expectedSha, saveResult.sha256)

        val exceeded = ChatMediaStore.saveEncryptedMediaFromStream(context, "too_big", raw.inputStream(), maxBytes = 1024L)
        assertFalse(exceeded.success)
        assertTrue(exceeded.sizeExceeded)
        assertFalse(ChatMediaStore.hasMedia(context, "too_big"))

        val transferKey = DatabaseEncryption.generateTransferKey()
        val transferFile = File(context.cacheDir, "tx_test.enc")
        try {
            assertTrue(ChatMediaStore.exportEncryptedForTransfer(context, "src_vid_1", transferFile, transferKey))
            assertTrue(transferFile.exists() && transferFile.length() > raw.size)

            // Wrong key rejected
            val wrongKey = DatabaseEncryption.generateTransferKey()
            assertFalse(
                ChatMediaStore.importEncryptedFromTransfer(
                    context = context,
                    mediaId = "dst_vid_bad_key",
                    transferFile = transferFile,
                    transferKey = wrongKey,
                    expectedSha256 = expectedSha,
                ),
            )
            assertFalse(ChatMediaStore.hasMedia(context, "dst_vid_bad_key"))

            // Wrong SHA rejected
            assertFalse(
                ChatMediaStore.importEncryptedFromTransfer(
                    context = context,
                    mediaId = "dst_vid_bad_sha",
                    transferFile = transferFile,
                    transferKey = transferKey,
                    expectedSha256 = "0".repeat(64),
                ),
            )
            assertFalse(ChatMediaStore.hasMedia(context, "dst_vid_bad_sha"))

            // Valid import round-trips plaintext
            assertTrue(
                ChatMediaStore.importEncryptedFromTransfer(
                    context = context,
                    mediaId = "dst_vid_ok",
                    transferFile = transferFile,
                    transferKey = transferKey,
                    expectedSha256 = expectedSha,
                ),
            )
            val decrypted = ChatMediaStore.readDecryptedMedia(context, "dst_vid_ok")
            assertArrayEquals(raw, decrypted)
        } finally {
            transferFile.delete()
        }
    }

    @Test
    fun roomChatRepo_saveMessagesIfAbsentAndUpdatePayload_preservesReadAndDeliveryStatus() =
        runBlocking {
            val initial =
                ChatMessageEntity(
                    id = "msg_1",
                    chatId = "alice",
                    chatTitle = "Alice",
                    sender = "Alice",
                    body = "Video",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                    messageType = ChatMessageType.VIDEO,
                    payloadJson = """{"mediaId":"m1","transferStatus":"DOWNLOADING"}""",
                )
            assertEquals(listOf(initial), chatRepo.saveMessagesIfAbsent(listOf(initial)))

            // Duplicate delivery must NOT overwrite isRead = true!
            val duplicate = initial.copy(isRead = false, body = "Tampered")
            val newlyInserted = chatRepo.saveMessagesIfAbsent(listOf(duplicate))
            assertTrue(newlyInserted.isEmpty())

            val storedAfterDup = chatRepo.getMessageById("msg_1")!!
            assertTrue(storedAfterDup.isRead)
            assertEquals("Video", storedAfterDup.body)

            // Updating payloadJson preserves deliveryStatus and isRead
            chatRepo.updateMessagePayloadJson("msg_1", """{"mediaId":"m1","transferStatus":"COMPLETED"}""")
            val storedAfterPayloadUpdate = chatRepo.getMessageById("msg_1")!!
            assertTrue(storedAfterPayloadUpdate.isRead)
            assertEquals(ChatDeliveryStatus.DELIVERED, storedAfterPayloadUpdate.deliveryStatus)
            assertTrue(storedAfterPayloadUpdate.payloadJson.contains("COMPLETED"))
        }

    @Test
    fun chatMediaStore_decryptToStreamAndFile_supportSmallAndZMedia2Streams() {
        val smallRaw = ByteArray(12_345) { (it * 11 + 3).toByte() }
        val largeRaw = ByteArray(DatabaseEncryption.ZMEDIA2_DEFAULT_BLOCK_SIZE + 5_432) { (it * 19 + 1).toByte() }

        assertTrue(ChatMediaStore.saveEncryptedMediaFromStream(context, "stream_small", smallRaw.inputStream()).success)
        assertTrue(ChatMediaStore.saveEncryptedMediaFromStream(context, "stream_large", largeRaw.inputStream()).success)

        val smallOut = java.io.ByteArrayOutputStream()
        assertTrue(ChatMediaStore.decryptToStream(context, "stream_small", smallOut))
        assertArrayEquals(smallRaw, smallOut.toByteArray())

        val largeOutFile = File(context.cacheDir, "decrypt_large_test.bin")
        try {
            assertTrue(ChatMediaStore.decryptToFile(context, "stream_large", largeOutFile))
            assertArrayEquals(largeRaw, largeOutFile.readBytes())
        } finally {
            largeOutFile.delete()
        }

        assertFalse(ChatMediaStore.decryptToStream(context, "missing_media_id", java.io.ByteArrayOutputStream()))
    }
}
