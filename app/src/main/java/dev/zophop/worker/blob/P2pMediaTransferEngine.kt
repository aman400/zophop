package dev.zophop.worker.blob

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID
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

        @Suppress("LongParameterList")
        fun enqueueUpload(
            mediaId: String,
            blobUrl: String,
            messageId: String = "",
            targetPeerId: String = "",
            blobId: String = "",
            blobEncryptionKey: String = "",
            replaceExisting: Boolean = false,
        ): String {
            val workName = uploadWorkName(mediaId)
            val resolvedBlobId =
                blobId.ifBlank {
                    deterministicBlobUuid(mediaId)
                }
            val inputData =
                Data.Builder()
                    .putString(BlobUploadWorker.KEY_MEDIA_ID, mediaId)
                    .putString(BlobUploadWorker.KEY_BLOB_URL, blobUrl)
                    .putString(BlobUploadWorker.KEY_MESSAGE_ID, messageId)
                    .putString(BlobUploadWorker.KEY_TARGET_PEER_ID, targetPeerId)
                    .putString(BlobUploadWorker.KEY_BLOB_ID, resolvedBlobId)
                    .putString(BlobUploadWorker.KEY_ENCRYPTION_KEY, blobEncryptionKey)
                    .build()

            val request =
                OneTimeWorkRequestBuilder<BlobUploadWorker>()
                    .setInputData(inputData)
                    .addTag(workName)
                    .build()

            val policy = if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            WorkManager.getInstance(context).enqueueUniqueWork(workName, policy, request)

            activeTransfers[mediaId] =
                TransferProgressState(
                    mediaId = mediaId,
                    direction = TransferDirection.UPLOAD,
                    isRunning = true,
                )
            return workName
        }

        @Suppress("LongParameterList")
        fun enqueueDownload(
            mediaId: String,
            blobId: String,
            blobUrl: String,
            messageId: String = "",
            blobEncryptionKey: String = "",
            expectedSha256: String = "",
            replaceExisting: Boolean = false,
        ): String {
            val workName = downloadWorkName(mediaId)
            val inputData =
                Data.Builder()
                    .putString(BlobDownloadWorker.KEY_MEDIA_ID, mediaId)
                    .putString(BlobDownloadWorker.KEY_BLOB_ID, blobId)
                    .putString(BlobDownloadWorker.KEY_BLOB_URL, blobUrl)
                    .putString(BlobDownloadWorker.KEY_MESSAGE_ID, messageId)
                    .putString(BlobDownloadWorker.KEY_ENCRYPTION_KEY, blobEncryptionKey)
                    .putString(BlobDownloadWorker.KEY_EXPECTED_SHA256, expectedSha256)
                    .build()

            val request =
                OneTimeWorkRequestBuilder<BlobDownloadWorker>()
                    .setInputData(inputData)
                    .addTag(workName)
                    .build()

            val policy = if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            WorkManager.getInstance(context).enqueueUniqueWork(workName, policy, request)

            activeTransfers[mediaId] =
                TransferProgressState(
                    mediaId = mediaId,
                    direction = TransferDirection.DOWNLOAD,
                    isRunning = true,
                )
            return workName
        }

        fun cancelTransfer(mediaId: String) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(uploadWorkName(mediaId))
            wm.cancelUniqueWork(downloadWorkName(mediaId))

            activeTransfers[mediaId] =
                TransferProgressState(
                    mediaId = mediaId,
                    direction = activeTransfers[mediaId]?.direction ?: TransferDirection.UPLOAD,
                    isCancelled = true,
                )
        }

        fun observeTransferProgress(mediaId: String): Flow<WorkInfo?> {
            val wm = WorkManager.getInstance(context)
            val uploadFlow = wm.getWorkInfosForUniqueWorkFlow(uploadWorkName(mediaId))
            val downloadFlow = wm.getWorkInfosForUniqueWorkFlow(downloadWorkName(mediaId))
            return combine(uploadFlow, downloadFlow) { uploads, downloads ->
                val upload = uploads.firstOrNull()
                val download = downloads.firstOrNull()
                when {
                    upload?.state == WorkInfo.State.RUNNING || upload?.state == WorkInfo.State.ENQUEUED -> upload
                    download?.state == WorkInfo.State.RUNNING || download?.state == WorkInfo.State.ENQUEUED -> download
                    else -> download ?: upload
                }
            }
        }

        companion object {
            fun uploadWorkName(mediaId: String): String = "blob_upload_$mediaId"

            fun downloadWorkName(mediaId: String): String = "blob_download_$mediaId"

            fun deterministicBlobUuid(mediaId: String): String =
                UUID.nameUUIDFromBytes("zophop_blob_$mediaId".toByteArray(Charsets.UTF_8)).toString()
        }
    }
