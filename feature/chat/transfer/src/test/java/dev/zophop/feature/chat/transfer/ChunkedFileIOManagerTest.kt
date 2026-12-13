package dev.zophop.feature.chat.transfer

import org.junit.Assert.assertEquals
import org.junit.Test

class ChunkedFileIOManagerTest {

    @Test
    fun testChunkMath() {
        val totalBytes = 1_500_000L
        val chunkSize = 65_536
        val expectedChunks = (totalBytes.toFloat() / chunkSize).toInt() + (if (totalBytes % chunkSize > 0) 1 else 0)
        assertEquals(23, expectedChunks)

        val lastChunkSize = (totalBytes % chunkSize).toInt()
        assertEquals(58208, lastChunkSize)
    }
}
