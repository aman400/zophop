package dev.zophop.worker.blob

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatTransferState
import dev.zophop.data.CredentialRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.model.CredentialType
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.worker.immich.ImmichUploadScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Base64

@HiltWorker
class BlobDownloadWorker
    @AssistedInject
    constructor(
        @Assisted private val context: Context,
        @Assisted params: WorkerParameters,
        private val credentialRepository: CredentialRepository,
        private val chatRepository: ChatRepository,
        private val settingsRepository: SettingsRepository,
        private val p2pServiceManager: P2pServiceManager,
    ) : CoroutineWorker(context, params) {
        private sealed interface DownloadOutcome {
            data object Success : DownloadOutcome

            data class TransientFailure(
                val reason: String,
            ) : DownloadOutcome

            data class PermanentFailure(
                val reason: String,
            ) : DownloadOutcome
        }

        override suspend fun doWork(): Result =
            withContext(Dispatchers.IO) {
                val mediaId = inputData.getString(KEY_MEDIA_ID).orEmpty().trim()
                val rawBlobUrl = inputData.getString(KEY_BLOB_URL).orEmpty()
                val blobId = inputData.getString(KEY_BLOB_ID).orEmpty().trim()
                val messageId = inputData.getString(KEY_MESSAGE_ID).orEmpty().trim()
                val keyBase64 = inputData.getString(KEY_ENCRYPTION_KEY).orEmpty().trim()
                val expectedSha256 = inputData.getString(KEY_EXPECTED_SHA256).orEmpty().trim()

                val safeUrl = BlobUrlSecurity.normalizeAndValidate(rawBlobUrl)
                val transferKey = runCatching { Base64.getDecoder().decode(keyBase64) }.getOrNull()

                val outcome =
                    when {
                        mediaId.isBlank() || blobId.isBlank() ->
                            DownloadOutcome.PermanentFailure("Missing mediaId or blobId")
                        safeUrl == null ->
                            DownloadOutcome.PermanentFailure("Invalid or insecure Blob Server URL")
                        transferKey == null || transferKey.size != 32 ->
                            DownloadOutcome.PermanentFailure("Missing or invalid blob decryption key")
                        else -> executeDownload(mediaId, blobId, safeUrl, messageId, transferKey, expectedSha256)
                    }

                when (outcome) {
                    DownloadOutcome.Success -> {
                        updateTransferStatus(messageId, "COMPLETED", clearError = true)
                        runCatching {
                            val msg = if (messageId.isNotBlank()) chatRepository.getMessageById(messageId) else null
                            if (msg != null && msg.isRead) {
                                if (msg.direction == ChatDirection.INCOMING && msg.targetPeerId.isNotBlank()) {
                                    p2pServiceManager.sendReadReceiptForMessage(
                                        peerId = msg.targetPeerId,
                                        messageId = msg.id,
                                    )
                                }
                            }
                            val payload = msg?.let { ChatRichContentCodec.parsePayload(it.payloadJson) }
                            ImmichUploadScheduler.enqueueAutoSaveIfEnabled(
                                context = context,
                                settingsRepository = settingsRepository,
                                mediaId = mediaId,
                                fileName = payload?.fileName.orEmpty(),
                                mimeType = payload?.mimeType.orEmpty(),
                                messageType = msg?.messageType.orEmpty(),
                                createdAtMillis = msg?.timestamp ?: System.currentTimeMillis(),
                            )
                        }
                        Result.success()
                    }
                    is DownloadOutcome.TransientFailure -> {
                        Log.w(TAG, "Transient blob download error for $mediaId: ${outcome.reason}")
                        Result.retry()
                    }
                    is DownloadOutcome.PermanentFailure -> {
                        Log.e(TAG, "Permanent blob download failure for $mediaId: ${outcome.reason}")
                        updateTransferStatus(messageId, "FAILED", errorReason = outcome.reason)
                        Result.failure()
                    }
                }
            }

        @Suppress("LongParameterList")
        private suspend fun executeDownload(
            mediaId: String,
            blobId: String,
            blobUrl: String,
            messageId: String,
            transferKey: ByteArray,
            expectedSha256: String,
        ): DownloadOutcome {
            val authToken = resolveAuthToken(blobUrl)
            val client = BlobWorkerHttpClients.downloadClient()

            val presignedUrl = resolvePresignedDownloadUrl(client, blobUrl, authToken, blobId)
            val reqBuilder =
                if (!presignedUrl.isNullOrBlank()) {
                    Request.Builder().url(presignedUrl).get()
                } else {
                    Request.Builder().url("$blobUrl/download/$blobId").get().apply {
                        if (!authToken.isNullOrBlank()) {
                            addHeader("Authorization", "Bearer $authToken")
                        }
                    }
                }

            if (isStopped) {
                return DownloadOutcome.TransientFailure("Download interrupted")
            }

            updateTransferStatus(messageId, "DOWNLOADING")

            val tempDir = File(context.cacheDir, DOWNLOAD_TMP_DIR).apply { mkdirs() }
            val tempFile = File(tempDir, "$blobId.dl")
            return try {
                val streamOutcome = downloadToTempFile(client, reqBuilder.build(), tempFile)
                streamOutcome ?: importToLocalStore(mediaId, tempFile, transferKey, expectedSha256)
            } finally {
                tempFile.delete()
            }
        }

        private suspend fun downloadToTempFile(
            client: OkHttpClient,
            request: Request,
            tempFile: File,
        ): DownloadOutcome? =
            try {
                client.newCall(request).execute().use { response ->
                    handleDownloadResponse(response, tempFile)
                }
            } catch (ioe: IOException) {
                DownloadOutcome.TransientFailure(ioe.message ?: "Network error")
            }

        private suspend fun handleDownloadResponse(
            response: okhttp3.Response,
            tempFile: File,
        ): DownloadOutcome? {
            if (!response.isSuccessful) {
                val code = response.code
                return if (code == 408 || code == 429 || code in 500..599) {
                    DownloadOutcome.TransientFailure("HTTP $code")
                } else {
                    DownloadOutcome.PermanentFailure("HTTP $code")
                }
            }
            val body = response.body
            return tempFile.outputStream().use { out ->
                copyStreamWithProgress(body.byteStream(), out, body.contentLength())
            }
        }

        private suspend fun copyStreamWithProgress(
            input: InputStream,
            out: java.io.OutputStream,
            contentLength: Long,
        ): DownloadOutcome? {
            var totalRead = 0L
            var lastPct = -1
            var failure: DownloadOutcome? = null
            val buf = ByteArray(64 * 1024)
            while (failure == null) {
                if (isStopped) {
                    failure = DownloadOutcome.TransientFailure("Download interrupted")
                } else {
                    val read = input.read(buf)
                    if (read < 0) break
                    out.write(buf, 0, read)
                    totalRead += read
                    lastPct = reportDownloadProgress(totalRead, contentLength, lastPct)
                }
            }
            return failure
        }

        private suspend fun reportDownloadProgress(
            totalRead: Long,
            contentLength: Long,
            lastPct: Int,
        ): Int {
            if (contentLength <= 0L) return lastPct
            val pct = ((totalRead.toFloat() / contentLength.toFloat()) * 100f).toInt().coerceIn(0, 99)
            if (pct != lastPct) {
                setProgress(workDataOf(KEY_PROGRESS_PERCENT to pct))
            }
            return pct
        }

        private fun importToLocalStore(
            mediaId: String,
            tempFile: File,
            transferKey: ByteArray,
            expectedSha256: String,
        ): DownloadOutcome {
            val saved =
                ChatMediaStore.importEncryptedFromTransfer(
                    context = context,
                    mediaId = mediaId,
                    transferFile = tempFile,
                    transferKey = transferKey,
                    expectedSha256 = expectedSha256,
                )
            return if (saved) {
                Log.d(TAG, "Downloaded, decrypted, and verified mediaId: $mediaId")
                DownloadOutcome.Success
            } else {
                DownloadOutcome.PermanentFailure("Blob decryption or SHA-256 verification failed")
            }
        }

        private fun resolvePresignedDownloadUrl(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
        ): String? {
            val reqBuilder = Request.Builder().url("$blobUrl/blob/v1/presign-get/$blobId").get()
            if (!authToken.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $authToken")
            }
            return runCatching {
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        null
                    } else {
                        JSONObject(resp.body.string()).optString("download_url").trim().takeIf { it.isNotBlank() }
                    }
                }
            }.getOrNull()
        }

        private suspend fun resolveAuthToken(blobUrl: String): String? {
            val normalizedTarget = blobUrl.trimEnd('/')
            return credentialRepository
                .getCredentialsByType(CredentialType.BLOB_AUTH)
                .firstOrNull { cred ->
                    val serverUrl = cred.dataMap["serverUrl"].orEmpty().trim().trimEnd('/')
                    serverUrl.isNotBlank() && normalizedTarget.startsWith(serverUrl, ignoreCase = true)
                }?.dataMap?.get("token")?.trim()?.takeIf { it.isNotBlank() }
        }

        private suspend fun updateTransferStatus(
            messageId: String,
            status: String,
            errorReason: String = "",
            clearError: Boolean = false,
        ) {
            if (messageId.isBlank()) return
            val existing = chatRepository.getMessageById(messageId) ?: return
            val payload = ChatRichContentCodec.parsePayload(existing.payloadJson) ?: return
            val existingNorm = ChatTransferState.normalizeStatus(payload.transferStatus)
            val targetNorm = ChatTransferState.normalizeStatus(status)
            if (existingNorm in ChatTransferState.COMPLETED_STATUSES &&
                targetNorm !in ChatTransferState.COMPLETED_STATUSES
            ) {
                return
            }
            if (payload.transferStatus != status) {
                val updated = payload.copy(transferStatus = status)
                chatRepository.updateMessagePayloadJson(messageId, ChatRichContentCodec.encodePayload(updated))
            }
            when {
                status == "FAILED" -> {
                    chatRepository.updateQueueState(
                        messageId = messageId,
                        status = ChatDeliveryStatus.FAILED,
                        errorMessage = errorReason.ifBlank { "Download failed • Tap to retry" },
                        retryAttemptCount = existing.retryAttemptCount,
                        nextRetryAtMs = 0L,
                        queueDeadlineMs = existing.queueDeadlineMs,
                    )
                }
                clearError && (existing.deliveryStatus == ChatDeliveryStatus.FAILED || existing.errorMessage.isNotBlank()) -> {
                    chatRepository.updateQueueState(
                        messageId = messageId,
                        status = ChatDeliveryStatus.DELIVERED,
                        errorMessage = "",
                        retryAttemptCount = existing.retryAttemptCount,
                        nextRetryAtMs = 0L,
                        queueDeadlineMs = existing.queueDeadlineMs,
                    )
                }
            }
        }

        companion object {
            private const val TAG = "BlobDownloadWorker"
            private const val DOWNLOAD_TMP_DIR = "blob_download_tmp"

            const val KEY_MEDIA_ID = "media_id"
            const val KEY_BLOB_URL = "blob_url"
            const val KEY_BLOB_ID = "blob_id"
            const val KEY_MESSAGE_ID = "message_id"
            const val KEY_ENCRYPTION_KEY = "encryption_key"
            const val KEY_EXPECTED_SHA256 = "expected_sha256"
            const val KEY_PROGRESS_PERCENT = "progress_percent"
        }
    }
