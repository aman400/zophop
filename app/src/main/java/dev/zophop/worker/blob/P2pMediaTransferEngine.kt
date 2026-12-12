package dev.zophop.worker.blob

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

enum class TransferDirection {
    UPLOAD,
    DOWNLOAD,
}

data class TransferProgressState(
    val mediaId: String,
    val direction: TransferDirection,
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isCompleted: Boolean = false,
    val isFailed: Boolean = false,
    val isCancelled: Boolean = false,
    val completedChunks: Int = 0,
    val totalChunks: Int = 0,
    val progressFraction: Float = 0f,
)

@Singleton
class P2pMediaTransferEngine
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val activeTransfers = ConcurrentHashMap<String, TransferProgressState>()

        fun enqueueUpload(
            mediaId: String,
            blobUrl: String,
        ): String {
            val workName = uploadWorkName(mediaId)
            val inputData =
                Data.Builder()
                    .putString(BlobUploadWorker.KEY_MEDIA_ID, mediaId)
                    .putString(BlobUploadWorker.KEY_BLOB_URL, blobUrl)
                    .build()

            val request =
                OneTimeWorkRequestBuilder<BlobUploadWorker>()
                    .setInputData(inputData)
                    .addTag(workName)
                    .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                workName,
                ExistingWorkPolicy.REPLACE,
                request,
            )

            activeTransfers[mediaId] =
                TransferProgressState(
                    mediaId = mediaId,
                    direction = TransferDirection.UPLOAD,
                    isRunning = true,
                )
            return workName
        }

        fun enqueueDownload(
            mediaId: String,
            blobId: String,
            blobUrl: String,
        ): String {
            val workName = downloadWorkName(mediaId)
            val inputData =
                Data.Builder()
                    .putString(BlobDownloadWorker.KEY_MEDIA_ID, mediaId)
                    .putString(BlobDownloadWorker.KEY_BLOB_ID, blobId)
                    .putString(BlobDownloadWorker.KEY_BLOB_URL, blobUrl)
                    .build()

            val request =
                OneTimeWorkRequestBuilder<BlobDownloadWorker>()
                    .setInputData(inputData)
                    .addTag(workName)
                    .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                workName,
                ExistingWorkPolicy.REPLACE,
                request,
            )

            activeTransfers[mediaId] =
                TransferProgressState(
                    mediaId = mediaId,
                    direction = TransferDirection.DOWNLOAD,
                    isRunning = true,
                )
            return workName
        }

        fun cancelTransfer(mediaId: String) {
            val uploadName = uploadWorkName(mediaId)
            val downloadName = downloadWorkName(mediaId)
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(uploadName)
            wm.cancelUniqueWork(downloadName)

            activeTransfers[mediaId] =
                TransferProgressState(
                    mediaId = mediaId,
                    direction = activeTransfers[mediaId]?.direction ?: TransferDirection.UPLOAD,
                    isCancelled = true,
                )
        }

        fun observeTransferProgress(mediaId: String): Flow<WorkInfo?> {
            val uploadName = uploadWorkName(mediaId)
            val wm = WorkManager.getInstance(context)
            return wm.getWorkInfosForUniqueWorkFlow(uploadName).map { list ->
                list.firstOrNull()
            }
        }

        companion object {
            fun uploadWorkName(mediaId: String): String = "blob_upload_$mediaId"

            fun downloadWorkName(mediaId: String): String = "blob_download_$mediaId"
        }
    }
