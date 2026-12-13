package dev.zophop.feature.chat.transfer

import android.content.Context
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRichLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

object ChunkedFileIOManager {

    // Reads up to length bytes starting from offset from the decrypted version of mediaId.
    // In a fully optimized implementation, this would use RandomAccessFile over an unencrypted
    // cache or stream-decrypt random offsets. Since we encrypt the whole file with AES-GCM
    // natively, we read/decrypt the whole stream and return the chunk.
    suspend fun readDecryptedChunk(
        context: Context,
        mediaId: String,
        offset: Long,
        length: Int,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val fullBytes = ChatMediaStore.readDecryptedMedia(context, mediaId) ?: return@withContext null
        if (offset >= fullBytes.size) return@withContext null
        val actualLength = minOf(length, fullBytes.size - offset.toInt())
        val chunk = ByteArray(actualLength)
        System.arraycopy(fullBytes, offset.toInt(), chunk, 0, actualLength)
        chunk
    }

    suspend fun assembleEncryptedMedia(
        context: Context,
        mediaId: String,
        chunks: List<ByteArray>,
    ): Boolean = withContext(Dispatchers.IO) {
        if (chunks.isEmpty()) return@withContext false
        val out = ByteArrayOutputStream()
        for (chunk in chunks) {
            out.write(chunk)
        }
        val fullBytes = out.toByteArray()
        if (fullBytes.size > ChatRichLimits.MAX_ATTACHMENT_BYTES) return@withContext false
        ChatMediaStore.saveEncryptedMedia(context, mediaId, fullBytes)
    }
}
