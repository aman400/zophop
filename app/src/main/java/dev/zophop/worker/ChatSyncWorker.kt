package dev.zophop.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.zophop.p2p.P2pServiceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

@Suppress("ktlint:standard:annotation")
@HiltWorker
class ChatSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val p2pServiceManager: P2pServiceManager,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            try {
                val ignoreBackoff = inputData.getBoolean(KEY_IGNORE_BACKOFF, false)
                p2pServiceManager.syncPendingChatMessages(ignoreBackoff = ignoreBackoff)
                // syncPendingChatMessages already schedules the next bounded wakeup if any messages remain QUEUED
                Result.success()
            } catch (_: IOException) {
                Result.retry()
            } catch (_: IllegalStateException) {
                Result.retry()
            }
        }

    companion object {
        private const val UNIQUE_WORK_NAME = "zophop_chat_background_sync"
        private const val KEY_IGNORE_BACKOFF = "ignore_backoff"

        fun schedule(
            context: Context,
            delayMs: Long = 0L,
            ignoreBackoff: Boolean = false,
        ) {
            runCatching {
                val safeDelayMs = delayMs.coerceAtLeast(0L)
                val builder =
                    OneTimeWorkRequestBuilder<ChatSyncWorker>()
                        .setConstraints(
                            Constraints
                                .Builder()
                                .setRequiredNetworkType(NetworkType.CONNECTED)
                                .build(),
                        ).setInputData(workDataOf(KEY_IGNORE_BACKOFF to ignoreBackoff))
                if (safeDelayMs > 0L) {
                    builder.setInitialDelay(safeDelayMs, TimeUnit.MILLISECONDS)
                }
                WorkManager
                    .getInstance(context.applicationContext ?: context)
                    .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, builder.build())
            }
        }
    }
}
