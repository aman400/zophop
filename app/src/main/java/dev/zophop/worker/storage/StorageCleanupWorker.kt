package dev.zophop.worker.storage

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

object StorageCleanupPrefs {
    private const val PREFS_NAME = "zophop_storage_cleanup_prefs"
    private const val KEY_AUTO_CLEANUP_ENABLED = "auto_cleanup_enabled"
    private const val KEY_LAST_CLEANUP_EPOCH_MS = "last_cleanup_epoch_ms"
    private const val KEY_LAST_CLEANUP_BYTES = "last_cleanup_bytes"
    private const val KEY_LAST_CLEANUP_FILES = "last_cleanup_files"

    fun isAutoCleanupEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_CLEANUP_ENABLED, true)

    fun setAutoCleanupEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_CLEANUP_ENABLED, enabled)
            .apply()
    }

    fun recordLastCleanup(context: Context, filesRemoved: Int, bytesFreed: Long, nowMs: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_CLEANUP_EPOCH_MS, nowMs)
            .putInt(KEY_LAST_CLEANUP_FILES, filesRemoved)
            .putLong(KEY_LAST_CLEANUP_BYTES, bytesFreed)
            .apply()
    }

    fun getLastCleanupSummary(context: Context): LastCleanupSummary? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val epochMs = prefs.getLong(KEY_LAST_CLEANUP_EPOCH_MS, 0L)
        if (epochMs <= 0L) return null
        return LastCleanupSummary(
            timestampMs = epochMs,
            filesRemoved = prefs.getInt(KEY_LAST_CLEANUP_FILES, 0),
            bytesFreed = prefs.getLong(KEY_LAST_CLEANUP_BYTES, 0L),
        )
    }

    data class LastCleanupSummary(
        val timestampMs: Long,
        val filesRemoved: Int,
        val bytesFreed: Long,
    )
}

object StorageCleanupScheduler {
    private const val WORK_NAME = "zophop_periodic_storage_cleanup"

    fun ensureScheduledFromPrefs(context: Context) {
        if (StorageCleanupPrefs.isAutoCleanupEnabled(context)) {
            schedulePeriodic(context)
        } else {
            cancel(context)
        }
    }

    fun setAutoCleanupEnabled(context: Context, enabled: Boolean) {
        StorageCleanupPrefs.setAutoCleanupEnabled(context, enabled)
        ensureScheduledFromPrefs(context)
    }

    fun schedulePeriodic(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<StorageCleanupWorker>(1, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

@HiltWorker
class StorageCleanupWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val chatRepository: ChatRepository,
    ) : CoroutineWorker(appContext, workerParams) {

        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            if (!StorageCleanupPrefs.isAutoCleanupEnabled(applicationContext)) {
                return@withContext Result.success()
            }

            val nowMs = System.currentTimeMillis()
            var totalFiles = 0
            var totalBytes = 0L

            runCatching {
                val staleShareCutoffMs = nowMs - STALE_CACHE_AGE_MS
                for (dirName in listOf("chat_share", "backups", "immich_stage")) {
                    val dir = File(applicationContext.cacheDir, dirName)
                    val (files, bytes) = deleteStaleFilesInDir(dir, staleShareCutoffMs)
                    totalFiles += files
                    totalBytes += bytes
                }
                val appUpdatesDir = File(applicationContext.cacheDir, "app_updates")
                val (apkFiles, apkBytes) = deleteStaleFilesInDir(appUpdatesDir, nowMs - PARTIAL_TRANSFER_MIN_AGE_MS)
                totalFiles += apkFiles
                totalBytes += apkBytes

                val (partialFiles, partialBytes) = ChatMediaStore.cleanupPartialTransfers(
                    context = applicationContext,
                    minAgeMs = PARTIAL_TRANSFER_MIN_AGE_MS,
                    nowMs = nowMs,
                )
                totalFiles += partialFiles
                totalBytes += partialBytes

                val referencedIds = collectReferencedMediaIds(chatRepository)
                val (orphanFiles, orphanBytes) = ChatMediaStore.cleanupOrphanMedia(
                    context = applicationContext,
                    referencedMediaIds = referencedIds,
                    minAgeMs = ORPHAN_GRACE_AGE_MS,
                    nowMs = nowMs,
                )
                totalFiles += orphanFiles
                totalBytes += orphanBytes

                StorageCleanupPrefs.recordLastCleanup(
                    context = applicationContext,
                    filesRemoved = totalFiles,
                    bytesFreed = totalBytes,
                    nowMs = nowMs,
                )
                Log.i(TAG, "Scheduled storage cleanup finished: removed $totalFiles files ($totalBytes bytes)")
            }.onFailure { err ->
                Log.w(TAG, "Scheduled storage cleanup failed", err)
                return@withContext Result.retry()
            }

            Result.success()
        }

        private suspend fun collectReferencedMediaIds(repository: ChatRepository): Set<String> {
            val ids = HashSet<String>()
            var afterTimestamp = Long.MIN_VALUE
            var afterId = ""
            while (true) {
                val page = repository.getMessagesPageAfter(
                    afterTimestamp = afterTimestamp,
                    afterId = afterId,
                    limit = PAGE_SIZE,
                )
                if (page.isEmpty()) break
                for (msg in page) {
                    val payload = ChatRichContentCodec.parsePayload(msg.payloadJson) ?: continue
                    if (payload.mediaId.isNotBlank()) {
                        ids.add(payload.mediaId)
                    }
                }
                if (page.size < PAGE_SIZE) break
                val last = page.last()
                afterTimestamp = last.timestamp
                afterId = last.id
            }
            return ids
        }

        private fun deleteStaleFilesInDir(dir: File, cutoffMs: Long): Pair<Int, Long> {
            if (!dir.exists() || !dir.isDirectory) return 0 to 0L
            var filesRemoved = 0
            var bytesFreed = 0L
            val entries = dir.listFiles() ?: return 0 to 0L
            for (entry in entries) {
                if (entry.isDirectory) {
                    val (subFiles, subBytes) = deleteStaleFilesInDir(entry, cutoffMs)
                    filesRemoved += subFiles
                    bytesFreed += subBytes
                    if (entry.listFiles()?.isEmpty() == true) {
                        entry.delete()
                    }
                } else if (entry.lastModified() in 1 until cutoffMs) {
                    val len = entry.length()
                    if (entry.delete()) {
                        filesRemoved++
                        bytesFreed += len
                    }
                }
            }
            return filesRemoved to bytesFreed
        }

        private companion object {
            const val TAG = "StorageCleanupWorker"
            const val PAGE_SIZE = 500
            const val STALE_CACHE_AGE_MS = 60L * 60L * 1000L // 1 hour
            const val PARTIAL_TRANSFER_MIN_AGE_MS = 24L * 60L * 60L * 1000L // 24 hours
            const val ORPHAN_GRACE_AGE_MS = 60L * 60L * 1000L // 1 hour
        }
    }
