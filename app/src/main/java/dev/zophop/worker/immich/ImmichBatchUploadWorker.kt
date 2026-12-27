package dev.zophop.worker.immich

import android.content.Context
import android.util.Log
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
import dev.zophop.BuildConfig
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageType
import dev.zophop.data.CredentialRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.ui.chats.ImmichApiClient
import dev.zophop.ui.chats.ImmichBulkCheckItem
import dev.zophop.ui.chats.ImmichMediaSyncStore
import dev.zophop.ui.chats.ImmichPendingUpload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

object ImmichUploadScheduler {
    private const val UNIQUE_WORK_NAME = "immich_batch_upload"
    private const val AUTO_SAVE_DEBOUNCE_SECONDS = 15L

    fun enqueueAutoSaveIfEnabled(
        context: Context,
        settingsRepository: SettingsRepository,
        mediaId: String,
        fileName: String,
        mimeType: String,
        messageType: String,
        createdAtMillis: Long = System.currentTimeMillis(),
    ) {
        if (mediaId.isBlank()) return
        val settings = settingsRepository.getSettings()
        val isPhoto =
            messageType.equals(ChatMessageType.PHOTO, ignoreCase = true) ||
                mimeType.startsWith("image/", ignoreCase = true)
        val isVideo =
            messageType.equals(ChatMessageType.VIDEO, ignoreCase = true) ||
                mimeType.startsWith("video/", ignoreCase = true)
        val shouldAutoSave =
            (isPhoto && settings.immichAutoSaveImages) ||
                (isVideo && settings.immichAutoSaveVideos)
        if (!shouldAutoSave) return
        if (ImmichMediaSyncStore.isMediaSaved(context, mediaId)) return

        ImmichMediaSyncStore.enqueuePendingUpload(
            context,
            ImmichPendingUpload(
                mediaId = mediaId,
                fileName = fileName,
                mimeType = mimeType,
                messageType = messageType,
                createdAtMillis = createdAtMillis,
            ),
        )
        scheduleBatchUpload(
            context = context,
            wifiOnly = settings.immichAutoSaveWifiOnly,
            delaySeconds = AUTO_SAVE_DEBOUNCE_SECONDS,
        )
    }

    fun enqueueManualBatch(
        context: Context,
        items: List<ImmichPendingUpload>,
    ) {
        if (items.isEmpty()) return
        items.forEach { item ->
            ImmichMediaSyncStore.enqueuePendingUpload(context, item)
        }
        scheduleBatchUpload(
            context = context,
            wifiOnly = false,
            delaySeconds = 0L,
        )
    }

    private fun scheduleBatchUpload(
        context: Context,
        wifiOnly: Boolean,
        delaySeconds: Long,
    ) {
        val constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
        val reqBuilder =
            OneTimeWorkRequestBuilder<ImmichBatchUploadWorker>()
                .setConstraints(constraints)
                .addTag(UNIQUE_WORK_NAME)
        if (delaySeconds > 0L) {
            reqBuilder.setInitialDelay(delaySeconds, TimeUnit.SECONDS)
        }
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            reqBuilder.build(),
        )
    }
}

@HiltWorker
class ImmichBatchUploadWorker
    @AssistedInject
    constructor(
        @Assisted private val context: Context,
        @Assisted params: WorkerParameters,
        private val credentialRepository: CredentialRepository,
        private val settingsRepository: SettingsRepository,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result =
            withContext(Dispatchers.IO) {
                val pending = ImmichMediaSyncStore.listPendingUploads(context)
                if (pending.isEmpty()) return@withContext Result.success()

                val settings = settingsRepository.getSettings()
                val config =
                    ImmichApiClient.resolveConfig(
                        credentials = credentialRepository.getAllCredentials(),
                        preferredCredentialId = settings.immichCredentialId,
                        allowDebugHttp = BuildConfig.DEBUG,
                    )
                if (config == null) {
                    Log.w(TAG, "Immich credential not configured or invalid; skipping batch upload")
                    return@withContext Result.success()
                }

                var hasTransientFailure = false
                val completedIds = mutableSetOf<String>()
                val stageDir = File(context.cacheDir, "immich_stage").apply { mkdirs() }
                val batches = pending.chunked(BATCH_SIZE)
                for (batch in batches) {
                    if (isStopped) {
                        hasTransientFailure = true
                        break
                    }
                    val itemsById = mutableMapOf<String, ImmichPendingUpload>()
                    val checkItems = mutableListOf<ImmichBulkCheckItem>()
                    for (item in batch) {
                        if (ImmichMediaSyncStore.isMediaSaved(context, item.mediaId)) {
                            completedIds += item.mediaId
                            continue
                        }
                        val sha1 =
                            runCatching {
                                ImmichApiClient.computeSha1HexFrom { out ->
                                    ChatMediaStore.decryptToStream(context, item.mediaId, out)
                                }
                            }.getOrNull()
                        if (sha1 == null) {
                            // Local media missing/deleted; drop from pending queue
                            completedIds += item.mediaId
                            continue
                        }
                        itemsById[item.mediaId] = item
                        checkItems += ImmichBulkCheckItem(id = item.mediaId, checksum = sha1)
                    }

                    if (checkItems.isEmpty()) continue

                    val bulkRes =
                        ImmichApiClient.checkBulkUpload(
                            serverUrl = config.serverUrl,
                            apiKey = config.apiKey,
                            items = checkItems,
                        )
                    if (bulkRes.isFailure) {
                        hasTransientFailure = true
                        continue
                    }

                    val resultsById = bulkRes.getOrThrow().associateBy { it.id }
                    for ((mediaId, item) in itemsById) {
                        if (isStopped) {
                            hasTransientFailure = true
                            break
                        }
                        val check = resultsById[mediaId]
                        if (check != null && check.isDuplicate) {
                            ImmichMediaSyncStore.markMediaSaved(context, mediaId, check.assetId)
                            completedIds += mediaId
                            continue
                        }
                        if (check != null && check.action.equals("reject", ignoreCase = true)) {
                            // Unsupported format or permanently rejected
                            completedIds += mediaId
                            continue
                        }
                        val rawName = item.fileName.ifBlank { "$mediaId.bin" }
                        val ext = rawName.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 10 }
                        val tempFile =
                            File.createTempFile(
                                "immich_",
                                if (ext != null) ".$ext" else ".bin",
                                stageDir,
                            )
                        try {
                            if (!ChatMediaStore.decryptToFile(context, mediaId, tempFile) || tempFile.length() <= 0L) {
                                completedIds += mediaId
                                continue
                            }
                            val uploadRes =
                                ImmichApiClient.uploadAsset(
                                    serverUrl = config.serverUrl,
                                    apiKey = config.apiKey,
                                    file = tempFile,
                                    fileName = rawName,
                                    mimeType = item.mimeType,
                                    deviceAssetId = "zophop_$mediaId",
                                    createdAtMillis = item.createdAtMillis,
                                )
                            if (uploadRes.isSuccess) {
                                ImmichMediaSyncStore.markMediaSaved(
                                    context,
                                    mediaId,
                                    uploadRes.getOrThrow().assetId,
                                )
                                completedIds += mediaId
                            } else {
                                Log.w(TAG, "Failed uploading $mediaId to Immich", uploadRes.exceptionOrNull())
                                hasTransientFailure = true
                            }
                        } finally {
                            tempFile.delete()
                        }
                    }
                }

                ImmichMediaSyncStore.removePendingUploads(context, completedIds)
                if (hasTransientFailure) Result.retry() else Result.success()
            }

        companion object {
            private const val TAG = "ImmichBatchUploadWorker"
            private const val BATCH_SIZE = 50
        }
    }
