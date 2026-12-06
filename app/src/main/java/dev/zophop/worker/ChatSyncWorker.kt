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
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.zophop.p2p.P2pServiceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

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
                val remaining = p2pServiceManager.syncPendingChatMessages()
                if (remaining > 0) Result.retry() else Result.success()
            } catch (_: IOException) {
                Result.retry()
            } catch (_: IllegalStateException) {
                Result.retry()
            }
        }

    companion object {
        private const val UNIQUE_WORK_NAME = "zophop_chat_background_sync"

        fun schedule(context: Context) {
            runCatching {
                val request =
                    OneTimeWorkRequestBuilder<ChatSyncWorker>()
                        .setConstraints(
                            Constraints
                                .Builder()
                                .setRequiredNetworkType(NetworkType.CONNECTED)
                                .build(),
                        ).build()
                WorkManager
                    .getInstance(context.applicationContext ?: context)
                    .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
            }
        }
    }
}
