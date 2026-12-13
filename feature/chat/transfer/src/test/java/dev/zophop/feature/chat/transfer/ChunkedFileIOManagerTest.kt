package dev.zophop.feature.chat.transfer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.DatabaseEncryption
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ChunkedFileIOManagerTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        ChatMediaStore.clearAllMedia(context)
    }

    @Test
    fun blockReader_randomAccessReadsZMedia2BlocksOutOfOrder() {
        val blockSize = ChatRichLimits.WEBRTC_BLOCK_SIZE_BYTES
        val raw = ByteArray(blockSize * 2 + 42_000) { ((it * 19 + 3) and 0xFF).toByte() }
        val mediaId = "zmedia2_reader_test"
        val saved = ChatMediaStore.saveEncryptedMediaFromStream(context, mediaId, raw.inputStream())
        assertTrue(saved.success)

        val reader = ChunkedFileIOManager.openBlockReader(context, mediaId, raw.size.toLong())
        assertNotNull(reader)
        reader!!.use { br ->
            assertEquals(3, br.totalBlocks)
            val buf = ByteArray(br.blockPlainSize)

            // Read tail block 2 first, then block 0, then block 1
            val len2 = br.readBlock(2, buf)
            assertEquals(42_000, len2)
            assertArrayEquals(raw.copyOfRange(blockSize * 2, raw.size), buf.copyOf(len2))

            val len0 = br.readBlock(0, buf)
            assertEquals(blockSize, len0)
            assertArrayEquals(raw.copyOfRange(0, blockSize), buf.copyOf(len0))

            val len1 = br.readBlock(1, buf)
            assertEquals(blockSize, len1)
            assertArrayEquals(raw.copyOfRange(blockSize, blockSize * 2), buf.copyOf(len1))
        }
    }

    @Test
    fun blockReader_supportsLegacyZMedia1Files() {
        val raw = ByteArray(100_000) { ((it * 11) and 0xFF).toByte() }
        val mediaId = "zmedia1_reader_test"
        assertTrue(ChatMediaStore.saveEncryptedMedia(context, mediaId, raw))

        val reader = ChunkedFileIOManager.openBlockReader(context, mediaId)
        assertNotNull(reader)
        reader!!.use { br ->
            assertEquals(1, br.totalBlocks)
            val buf = ByteArray(br.blockPlainSize)
            val readLen = br.readBlock(0, buf)
            assertEquals(raw.size, readLen)
            assertArrayEquals(raw, buf.copyOf(readLen))
        }
    }

    @Test
    fun resumableBlockWriter_persistsBitmapAcrossReopenAndCommitsVerifiedZMedia2() {
        val blockSize = DatabaseEncryption.ZMEDIA2_DEFAULT_BLOCK_SIZE
        val raw = ByteArray(blockSize * 2 + 12_345) { ((it * 29 + 1) and 0xFF).toByte() }
        val expectedSha = ChatRichContentCodec.sha256Hex(raw)
        val mediaId = "resumable_writer_test"
        val transferId = "tx_resume_1"

        // First session: write block 2 and block 0 out of order, then close (simulate crash/disconnect)
        val writer1 =
            ChunkedFileIOManager.openResumableWriter(
                context = context,
                transferId = transferId,
                mediaId = mediaId,
                totalPlainBytes = raw.size.toLong(),
                expectedFileSha256 = expectedSha,
                blockPlainSize = blockSize,
            )!!
        writer1.use { w ->
            val block2 = raw.copyOfRange(blockSize * 2, raw.size)
            assertTrue(w.writeBlock(2, block2, block2.size))
            val block0 = raw.copyOfRange(0, blockSize)
            assertTrue(w.writeBlock(0, block0, block0.size))
        }

        // Second session: reopen with same transferId and verify state was preserved
        val writer2 =
            ChunkedFileIOManager.openResumableWriter(
                context = context,
                transferId = transferId,
                mediaId = mediaId,
                totalPlainBytes = raw.size.toLong(),
                expectedFileSha256 = expectedSha,
                blockPlainSize = blockSize,
            )!!
        writer2.use { w ->
            assertEquals(1, w.getContiguousCompletedBlocks())
            assertEquals(listOf(2), w.getReceivedAboveContiguous())
            assertEquals(1, w.getNextMissingBlockIndex())

            val target = ChatMediaStore.getMediaFile(context, mediaId)!!
            assertFalse(w.commitIfComplete(target))

            val block1 = raw.copyOfRange(blockSize, blockSize * 2)
            assertTrue(w.writeBlock(1, block1, block1.size))
            assertTrue(w.commitIfComplete(target))
        }

        val parts = ChatMediaStore.getPartFiles(context, mediaId)!!
        assertFalse(parts.first.exists())
        assertFalse(parts.second.exists())
        assertTrue(ChatMediaStore.hasMedia(context, mediaId))
        assertArrayEquals(raw, ChatMediaStore.readDecryptedMedia(context, mediaId))
    }

    @Test
    fun resumableBlockWriter_rejectsCommitOnSha256Mismatch() {
        val blockSize = DatabaseEncryption.ZMEDIA2_DEFAULT_BLOCK_SIZE
        val raw = ByteArray(16_000) { 0x5A }
        val mediaId = "bad_sha_test"
        val writer =
            ChunkedFileIOManager.openResumableWriter(
                context = context,
                transferId = "tx_bad_sha",
                mediaId = mediaId,
                totalPlainBytes = raw.size.toLong(),
                expectedFileSha256 = "0".repeat(64),
                blockPlainSize = blockSize,
            )!!
        writer.use { w ->
            assertTrue(w.writeBlock(0, raw, raw.size))
            val target = ChatMediaStore.getMediaFile(context, mediaId)!!
            assertFalse(w.commitIfComplete(target))
        }
        assertFalse(ChatMediaStore.hasMedia(context, mediaId))
    }
}
