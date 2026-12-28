package dev.zophop.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopStorageCleanupTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun cleanupStaleFilesInDirs_removesOnlyFilesOlderThanCutoff() {
        val root = tempFolder.newFolder("blob_tmp")
        val nowMs = 1_000_000_000L
        val cutoffMs = nowMs - 60L * 60L * 1000L

        val stale = File(root, "stale.tmp").apply {
            writeBytes(ByteArray(15))
            setLastModified(cutoffMs - 10_000L)
        }
        val fresh = File(root, "fresh.tmp").apply {
            writeBytes(ByteArray(9))
            setLastModified(cutoffMs + 10_000L)
        }
        val nestedDir = File(root, "sub").apply { mkdirs() }
        val nestedStale = File(nestedDir, "old.bin").apply {
            writeBytes(ByteArray(5))
            setLastModified(cutoffMs - 5_000L)
        }

        val result = cleanupStaleFilesInDirs(listOf(root), cutoffMs)

        assertEquals(2, result.filesRemoved)
        assertEquals(20L, result.bytesFreed)
        assertFalse(stale.exists())
        assertFalse(nestedStale.exists())
        assertFalse(nestedDir.exists())
        assertTrue(fresh.exists())
    }
}
