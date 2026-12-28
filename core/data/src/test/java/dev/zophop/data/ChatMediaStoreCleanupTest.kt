package dev.zophop.data

import android.content.Context
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatMediaStoreCleanupTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeStorageContext(
        private val filesRoot: File,
        private val cacheRoot: File,
    ) : ContextWrapper(null) {
        override fun getFilesDir(): File = filesRoot

        override fun getCacheDir(): File = cacheRoot

        override fun getApplicationContext(): Context = this
    }

    @Test
    fun cleanupPartialTransfers_respectsMinAgeMs() {
        val filesRoot = tempFolder.newFolder("files")
        val cacheRoot = tempFolder.newFolder("cache")
        val ctx = FakeStorageContext(filesRoot, cacheRoot)
        val mediaDir = File(filesRoot, "chat_media").apply { mkdirs() }

        val nowMs = 1_000_000_000L
        val oldPartial = File(mediaDir, "old.enc.part").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
            setLastModified(nowMs - 48L * 60L * 60L * 1000L)
        }
        val freshPartial = File(mediaDir, "fresh.enc.part").apply {
            writeBytes(byteArrayOf(5, 6, 7))
            setLastModified(nowMs - 5L * 60L * 1000L)
        }
        val completeFile = File(mediaDir, "keep.enc").apply {
            writeBytes(byteArrayOf(8, 9))
            setLastModified(nowMs - 48L * 60L * 60L * 1000L)
        }

        val (count, freed) =
            ChatMediaStore.cleanupPartialTransfers(
                context = ctx,
                minAgeMs = 24L * 60L * 60L * 1000L,
                nowMs = nowMs,
            )

        assertEquals(1, count)
        assertEquals(4L, freed)
        assertFalse(oldPartial.exists())
        assertTrue(freshPartial.exists())
        assertTrue(completeFile.exists())
    }

    @Test
    fun cleanupOrphanMedia_removesOnlyUnreferencedMediaFiles() {
        val filesRoot = tempFolder.newFolder("files2")
        val cacheRoot = tempFolder.newFolder("cache2")
        val ctx = FakeStorageContext(filesRoot, cacheRoot)
        val mediaDir = File(filesRoot, "chat_media").apply { mkdirs() }

        val referenced = File(mediaDir, "media-keep.enc").apply { writeBytes(ByteArray(10)) }
        val orphan = File(mediaDir, "media-orphan.enc").apply { writeBytes(ByteArray(16)) }
        val partial = File(mediaDir, "media-active.enc.part").apply { writeBytes(ByteArray(8)) }

        val (count, freed) =
            ChatMediaStore.cleanupOrphanMedia(
                context = ctx,
                referencedMediaIds = setOf("media-keep"),
            )

        assertEquals(1, count)
        assertEquals(16L, freed)
        assertTrue(referenced.exists())
        assertFalse(orphan.exists())
        assertTrue(partial.exists())
    }

    @Test
    fun cleanupAllCaches_clearsShareBackupsAndImmichStageDirs() {
        val filesRoot = tempFolder.newFolder("files3")
        val cacheRoot = tempFolder.newFolder("cache3")
        val ctx = FakeStorageContext(filesRoot, cacheRoot)

        val shareFile = File(File(cacheRoot, "chat_share").apply { mkdirs() }, "a.jpg").apply {
            writeBytes(ByteArray(12))
        }
        val backupFile = File(File(cacheRoot, "backups").apply { mkdirs() }, "b.zbak").apply {
            writeBytes(ByteArray(20))
        }
        val stageFile = File(File(cacheRoot, "immich_stage").apply { mkdirs() }, "c.png").apply {
            writeBytes(ByteArray(8))
        }
        val apkFile = File(File(cacheRoot, "app_updates").apply { mkdirs() }, "zophop-v4.5.0.apk").apply {
            writeBytes(ByteArray(30))
            setLastModified(System.currentTimeMillis() - 48L * 60L * 60L * 1000L)
        }
        val freshApkFile = File(File(cacheRoot, "app_updates"), "zophop-v4.5.1.apk").apply {
            writeBytes(ByteArray(25))
            setLastModified(System.currentTimeMillis())
        }

        assertEquals(2, ChatMediaStore.listDownloadedUpdateApks(ctx).size)
        val freed = ChatMediaStore.cleanupAllCaches(ctx)

        assertEquals(70L, freed)
        assertFalse(shareFile.exists())
        assertFalse(backupFile.exists())
        assertFalse(stageFile.exists())
        assertFalse(apkFile.exists())
        assertTrue(freshApkFile.exists())
    }
}
