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
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatTransferState
import dev.zophop.data.CredentialRepository
import dev.zophop.data.DatabaseEncryption
import dev.zophop.domain.model.CredentialType
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.api.SharedHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Provider

private class FileChunkRequestBody(
    private val file: File,
    private val offset: Long,
    private val length: Long,
    private val mediaType: MediaType?,
) : RequestBody() {
    override fun contentType(): MediaType? = mediaType

    override fun contentLength(): Long = length

    override fun writeTo(sink: BufferedSink) {
        val buffer = ByteArray(64 * 1024)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            var remaining = length
            while (remaining > 0L) {
                val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                val read = raf.read(buffer, 0, toRead)
                if (read < 0) break
                sink.write(buffer, 0, read)
                remaining -= read
            }
        }
    }
}

internal object BlobUrlSecurity {
    fun normalizeAndValidate(
        rawUrl: String,
        allowDebugHttp: Boolean = dev.zophop.BuildConfig.DEBUG,
    ): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        val uri = if (trimmed.isBlank()) null else runCatching { URI.create(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase(Locale.ROOT).orEmpty()
        val host = uri?.host?.lowercase(Locale.ROOT).orEmpty()
        val isLocalHost = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]"
        val isPrivateLanHost =
            host.endsWith(".local") ||
                host.endsWith(".ts.net") ||
                PRIVATE_IPV4_REGEX.matches(host)
        val allowPrivateHttp = allowDebugHttp && scheme == "http" && isPrivateLanHost
        return when {
            uri == null -> null
            scheme == "https" && host.isNotBlank() -> trimmed
            scheme == "http" && isLocalHost -> trimmed
            allowPrivateHttp -> trimmed
            else -> null
        }
    }

    private val PRIVATE_IPV4_REGEX =
        Regex(
            "^(10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|192\\.168\\.\\d{1,3}\\.\\d{1,3}|172\\.(1[6-9]|2\\d|3[0-1])\\.\\d{1,3}\\.\\d{1,3}|100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\.\\d{1,3}\\.\\d{1,3})$",
        )
}

internal object BlobWorkerHttpClients {
    private val sharedBaseClient: OkHttpClient get() = SharedHttpClient.baseClient

    fun uploadClient(): OkHttpClient =
        sharedBaseClient
            .newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.MINUTES)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

    fun downloadClient(): OkHttpClient =
        sharedBaseClient
            .newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .build()
}

@HiltWorker
class BlobUploadWorker
    @AssistedInject
    constructor(
        @Assisted private val context: Context,
        @Assisted params: WorkerParameters,
        private val credentialRepository: CredentialRepository,
        private val chatRepository: ChatRepository,
        private val p2pServiceManagerProvider: Provider<P2pServiceManager>,
    ) : CoroutineWorker(context, params) {
        private sealed interface UploadOutcome {
            data class Success(
                val blobId: String,
                val encryptionKeyBase64: String,
            ) : UploadOutcome

            data class TransientFailure(
                val reason: String,
            ) : UploadOutcome

            data class PermanentFailure(
                val reason: String,
            ) : UploadOutcome
        }

        override suspend fun doWork(): Result =
            withContext(Dispatchers.IO) {
                val mediaId = inputData.getString(KEY_MEDIA_ID).orEmpty().trim()
                val rawBlobUrl = inputData.getString(KEY_BLOB_URL).orEmpty()
                val messageId = inputData.getString(KEY_MESSAGE_ID).orEmpty().trim()
                val targetPeerId = inputData.getString(KEY_TARGET_PEER_ID).orEmpty().trim()
                val blobId =
                    inputData.getString(KEY_BLOB_ID).orEmpty().trim()
                        .ifBlank { P2pMediaTransferEngine.deterministicBlobUuid(mediaId) }
                val transferKeyBase64 = resolveTransferKeyBase64()

                val safeUrl = BlobUrlSecurity.normalizeAndValidate(rawBlobUrl)
                val outcome =
                    when {
                        mediaId.isBlank() || transferKeyBase64 == null ->
                            UploadOutcome.PermanentFailure("Missing mediaId or encryption key")
                        safeUrl == null ->
                            UploadOutcome.PermanentFailure(
                                "Blob server URL must use HTTPS (or http://localhost for local testing)",
                            )
                        else -> executeUpload(mediaId, safeUrl, blobId, transferKeyBase64)
                    }

                when (outcome) {
                    is UploadOutcome.Success -> {
                        persistCompletedMetadata(messageId, outcome.blobId, outcome.encryptionKeyBase64)
                        if (targetPeerId.isNotBlank()) {
                            runCatching {
                                p2pServiceManagerProvider.get().syncPendingChatMessages(
                                    targetPeerId = targetPeerId,
                                    ignoreBackoff = true,
                                )
                            }
                        }
                        Result.success()
                    }
                    is UploadOutcome.TransientFailure -> {
                        Log.w(TAG, "Transient blob upload error for $mediaId: ${outcome.reason}")
                        Result.retry()
                    }
                    is UploadOutcome.PermanentFailure -> {
                        Log.e(TAG, "Permanent blob upload failure for $mediaId: ${outcome.reason}")
                        persistFailedMetadata(messageId, outcome.reason)
                        Result.failure()
                    }
                }
            }

        private fun resolveTransferKeyBase64(): String? {
            val rawKey = inputData.getString(KEY_ENCRYPTION_KEY).orEmpty().trim()
            val keyBytes =
                if (rawKey.isNotBlank()) {
                    runCatching { Base64.getDecoder().decode(rawKey) }.getOrNull()
                } else {
                    DatabaseEncryption.generateTransferKey()
                }
            return keyBytes?.takeIf { it.size == 32 }?.let { Base64.getEncoder().encodeToString(it) }
        }

        private fun prepareStagingFile(
            mediaId: String,
            stagingDir: File,
            stagingFile: File,
            transferKey: ByteArray,
        ): UploadOutcome.PermanentFailure? {
            val sourceSize = ChatMediaStore.getMediaFile(context, mediaId)?.length() ?: 0L
            val usable = stagingDir.usableSpace
            return when {
                sourceSize > ChatRichLimits.MAX_ZMEDIA1_BLOB_BYTES ->
                    UploadOutcome.PermanentFailure("File exceeds 60 GiB Blob Server ZMEDIA1 encryption limit; use direct LAN or WebRTC P2P")
                sourceSize > 0L && usable in 1L until (sourceSize + ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES) ->
                    UploadOutcome.PermanentFailure("Not enough free storage space to stage encrypted upload")
                else -> {
                    val exported = ChatMediaStore.exportEncryptedForTransfer(context, mediaId, stagingFile, transferKey)
                    if (!exported || !stagingFile.exists() || stagingFile.length() <= 0L) {
                        stagingFile.delete()
                        UploadOutcome.PermanentFailure("Local attachment could not be prepared for upload")
                    } else {
                        null
                    }
                }
            }
        }

        private suspend fun executeUpload(
            mediaId: String,
            blobUrl: String,
            blobId: String,
            transferKeyBase64: String,
        ): UploadOutcome {
            val authToken = resolveAuthToken(blobUrl)
            val transferKey = Base64.getDecoder().decode(transferKeyBase64)
            val stagingDir = File(context.cacheDir, STAGING_DIR_NAME).apply { mkdirs() }
            val stagingFile = File(stagingDir, "$blobId.tx")
            val reusedStagingFile = stagingFile.exists() && stagingFile.length() > 0L
            val prepError =
                if (!reusedStagingFile) {
                    prepareStagingFile(mediaId, stagingDir, stagingFile, transferKey)
                } else {
                    null
                }
            return if (prepError != null) {
                prepError
            } else {
                val client = BlobWorkerHttpClients.uploadClient()
                val outcome =
                    uploadViaS3PresignIfSupported(client, blobUrl, authToken, blobId, stagingFile, transferKeyBase64)
                        ?: if (stagingFile.length() <= CHUNK_SIZE_BYTES) {
                            uploadSingle(client, blobUrl, authToken, stagingFile, transferKeyBase64)
                        } else {
                            uploadChunked(client, blobUrl, authToken, blobId, stagingFile, reusedStagingFile, transferKeyBase64)
                        }
                if (outcome is UploadOutcome.Success || outcome is UploadOutcome.PermanentFailure) {
                    stagingFile.delete()
                }
                outcome
            }
        }

        private suspend fun uploadViaS3PresignIfSupported(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
            stagingFile: File,
            transferKeyBase64: String,
        ): UploadOutcome? {
            val totalLength = stagingFile.length()
            val reqJson =
                JSONObject()
                    .put("blob_id", blobId)
                    .put("size", totalLength)
                    .toString()
            val reqBuilder =
                Request.Builder()
                    .url("$blobUrl/blob/v1/presign-put")
                    .post(reqJson.toRequestBody("application/json".toMediaTypeOrNull()))
            if (!authToken.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $authToken")
            }

            var earlyFailure: UploadOutcome? = null
            var unsupportedPresign = false
            val initJson =
                try {
                    client.newCall(reqBuilder.build()).execute().use { resp ->
                        when {
                            resp.code == 404 || resp.code == 501 -> {
                                unsupportedPresign = true
                                null
                            }
                            resp.isSuccessful -> JSONObject(resp.body.string())
                            isRetryableHttpCode(resp.code) -> {
                                earlyFailure = UploadOutcome.TransientFailure("S3 presign-put HTTP ${resp.code}")
                                null
                            }
                            else -> {
                                earlyFailure =
                                    UploadOutcome.PermanentFailure("Blob server rejected S3 presign-put (HTTP ${resp.code})")
                                null
                            }
                        }
                    }
                } catch (ioe: IOException) {
                    earlyFailure = UploadOutcome.TransientFailure(ioe.message ?: "S3 presign network error")
                    null
                }

            return when {
                unsupportedPresign -> null
                initJson == null -> earlyFailure
                else -> {
                    val resolvedBlobId = initJson.optString("blob_id").trim().ifBlank { blobId }
                    when (initJson.optString("mode").trim()) {
                        "single" -> {
                            val uploadUrl = initJson.optString("upload_url").trim()
                            if (uploadUrl.isBlank()) {
                                UploadOutcome.PermanentFailure("Blob server returned empty S3 upload_url")
                            } else {
                                uploadSingleToPresignedUrl(client, uploadUrl, resolvedBlobId, stagingFile, transferKeyBase64)
                            }
                        }
                        "multipart" -> {
                            uploadMultipartToPresignedUrls(
                                client = client,
                                blobUrl = blobUrl,
                                authToken = authToken,
                                blobId = resolvedBlobId,
                                initJson = initJson,
                                stagingFile = stagingFile,
                                totalLength = totalLength,
                                transferKeyBase64 = transferKeyBase64,
                            )
                        }
                        else -> null
                    }
                }
            }
        }

        private fun uploadSingleToPresignedUrl(
            client: OkHttpClient,
            uploadUrl: String,
            blobId: String,
            stagingFile: File,
            transferKeyBase64: String,
        ): UploadOutcome {
            val mediaType = "application/octet-stream".toMediaTypeOrNull()
            val req =
                Request.Builder()
                    .url(uploadUrl)
                    .put(stagingFile.asRequestBody(mediaType))
                    .build()
            return try {
                client.newCall(req).execute().use { resp ->
                    when {
                        resp.isSuccessful -> UploadOutcome.Success(blobId, transferKeyBase64)
                        isRetryableHttpCode(resp.code) -> UploadOutcome.TransientFailure("S3 PUT HTTP ${resp.code}")
                        else -> UploadOutcome.PermanentFailure("S3 rejected upload (HTTP ${resp.code})")
                    }
                }
            } catch (ioe: IOException) {
                UploadOutcome.TransientFailure(ioe.message ?: "S3 PUT network error")
            }
        }

        @Suppress("LongParameterList")
        private suspend fun uploadMultipartToPresignedUrls(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
            initJson: JSONObject,
            stagingFile: File,
            totalLength: Long,
            transferKeyBase64: String,
        ): UploadOutcome {
            val uploadId = initJson.optString("upload_id").trim()
            val partSize = initJson.optLong("part_size_bytes", 5L * 1024L * 1024L).coerceAtLeast(1L)
            val totalParts = initJson.optInt("total_parts", 0)
            if (uploadId.isBlank() || totalParts <= 0) {
                return UploadOutcome.PermanentFailure("Invalid multipart presign response")
            }

            val partUrls = mutableMapOf<Int, String>()
            initJson.optJSONObject("part_urls")?.let { obj ->
                obj.keys().forEach { k ->
                    k.toIntOrNull()?.let { partNum ->
                        partUrls[partNum] = obj.optString(k)
                    }
                }
            }

            val completedParts = JSONArray()
            var failureOutcome: UploadOutcome? = null
            var partNumber = 1
            while (partNumber <= totalParts && failureOutcome == null) {
                failureOutcome =
                    processNextMultipartPart(
                        client = client,
                        blobUrl = blobUrl,
                        authToken = authToken,
                        blobId = blobId,
                        uploadId = uploadId,
                        partNumber = partNumber,
                        totalParts = totalParts,
                        partSize = partSize,
                        totalLength = totalLength,
                        stagingFile = stagingFile,
                        partUrls = partUrls,
                        completedParts = completedParts,
                    )
                partNumber++
            }

            return if (failureOutcome != null) {
                failureOutcome
            } else {
                completeMultipartUpload(
                    client = client,
                    blobUrl = blobUrl,
                    authToken = authToken,
                    blobId = blobId,
                    uploadId = uploadId,
                    completedParts = completedParts,
                    transferKeyBase64 = transferKeyBase64,
                )
            }
        }

        @Suppress("LongParameterList")
        private suspend fun processNextMultipartPart(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
            uploadId: String,
            partNumber: Int,
            totalParts: Int,
            partSize: Long,
            totalLength: Long,
            stagingFile: File,
            partUrls: MutableMap<Int, String>,
            completedParts: JSONArray,
        ): UploadOutcome? {
            if (isStopped) return UploadOutcome.TransientFailure("Upload interrupted")
            val partUrl =
                partUrls[partNumber]
                    ?: fetchAdditionalPartUrls(client, blobUrl, authToken, blobId, uploadId, partNumber, totalParts, partUrls)
                    ?: return UploadOutcome.TransientFailure("Failed to presign S3 part $partNumber")
            val partResult =
                uploadSingleMultipartPart(
                    client = client,
                    blobUrl = blobUrl,
                    authToken = authToken,
                    blobId = blobId,
                    uploadId = uploadId,
                    partNumber = partNumber,
                    partUrl = partUrl,
                    partSize = partSize,
                    totalLength = totalLength,
                    stagingFile = stagingFile,
                )
            if (partResult.failure != null) return partResult.failure
            completedParts.put(
                JSONObject()
                    .put("part_number", partNumber)
                    .put("etag", partResult.etag),
            )
            val pct = ((partNumber.toFloat() / totalParts.toFloat()) * 100f).toInt().coerceIn(0, 99)
            setProgress(workDataOf(KEY_PROGRESS_PERCENT to pct))
            return null
        }

        @Suppress("LongParameterList")
        private fun completeMultipartUpload(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
            uploadId: String,
            completedParts: JSONArray,
            transferKeyBase64: String,
        ): UploadOutcome {
            val completeJson =
                JSONObject()
                    .put("blob_id", blobId)
                    .put("upload_id", uploadId)
                    .put("parts", completedParts)
                    .toString()
            val completeReq =
                Request.Builder()
                    .url("$blobUrl/blob/v1/multipart/complete")
                    .post(completeJson.toRequestBody("application/json".toMediaTypeOrNull()))
                    .apply {
                        if (!authToken.isNullOrBlank()) {
                            addHeader("Authorization", "Bearer $authToken")
                        }
                    }.build()

            return try {
                client.newCall(completeReq).execute().use { resp ->
                    when {
                        resp.isSuccessful -> UploadOutcome.Success(blobId, transferKeyBase64)
                        isRetryableHttpCode(resp.code) ->
                            UploadOutcome.TransientFailure("S3 complete HTTP ${resp.code}")
                        else ->
                            UploadOutcome.PermanentFailure("S3 multipart assembly rejected (HTTP ${resp.code})")
                    }
                }
            } catch (ioe: IOException) {
                UploadOutcome.TransientFailure(ioe.message ?: "S3 complete network error")
            }
        }

        private class MultipartPartResult(
            val etag: String = "",
            val failure: UploadOutcome? = null,
        )

        @Suppress("LongParameterList")
        private fun uploadSingleMultipartPart(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
            uploadId: String,
            partNumber: Int,
            partUrl: String,
            partSize: Long,
            totalLength: Long,
            stagingFile: File,
        ): MultipartPartResult {
            val offset = (partNumber - 1).toLong() * partSize
            val length = minOf(partSize, totalLength - offset)
            val body = FileChunkRequestBody(stagingFile, offset, length, "application/octet-stream".toMediaTypeOrNull())
            val putReq = Request.Builder().url(partUrl).put(body).build()
            return try {
                client.newCall(putReq).execute().use { resp ->
                    when {
                        resp.isSuccessful -> MultipartPartResult(etag = resp.header("ETag").orEmpty().trim())
                        isRetryableHttpCode(resp.code) ->
                            MultipartPartResult(
                                failure = UploadOutcome.TransientFailure("S3 part $partNumber HTTP ${resp.code}"),
                            )
                        else -> {
                            abortS3Multipart(client, blobUrl, authToken, blobId, uploadId)
                            MultipartPartResult(
                                failure =
                                    UploadOutcome.PermanentFailure(
                                        "S3 rejected part $partNumber (HTTP ${resp.code})",
                                    ),
                            )
                        }
                    }
                }
            } catch (ioe: IOException) {
                MultipartPartResult(
                    failure = UploadOutcome.TransientFailure(ioe.message ?: "S3 part $partNumber network error"),
                )
            }
        }

        @Suppress("LongParameterList")
        private fun fetchAdditionalPartUrls(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
            uploadId: String,
            startPart: Int,
            totalParts: Int,
            cache: MutableMap<Int, String>,
        ): String? {
            val endPart = minOf(totalParts, startPart + 127)
            val body =
                JSONObject()
                    .put("blob_id", blobId)
                    .put("upload_id", uploadId)
                    .put("start_part", startPart)
                    .put("end_part", endPart)
                    .toString()
            val req =
                Request.Builder()
                    .url("$blobUrl/blob/v1/multipart/parts")
                    .post(body.toRequestBody("application/json".toMediaTypeOrNull()))
                    .apply {
                        if (!authToken.isNullOrBlank()) {
                            addHeader("Authorization", "Bearer $authToken")
                        }
                    }.build()
            return runCatching {
                client.newCall(req).execute().use { resp ->
                    val obj =
                        if (resp.isSuccessful) {
                            JSONObject(resp.body.string()).optJSONObject("part_urls")
                        } else {
                            null
                        }
                    obj?.keys()?.forEach { k ->
                        k.toIntOrNull()?.let { partNum ->
                            cache[partNum] = obj.optString(k)
                        }
                    }
                    if (obj != null) cache[startPart] else null
                }
            }.getOrNull()
        }

        private fun abortS3Multipart(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
            uploadId: String,
        ) {
            val body =
                JSONObject()
                    .put("blob_id", blobId)
                    .put("upload_id", uploadId)
                    .toString()
            val req =
                Request.Builder()
                    .url("$blobUrl/blob/v1/multipart/abort")
                    .post(body.toRequestBody("application/json".toMediaTypeOrNull()))
                    .apply {
                        if (!authToken.isNullOrBlank()) {
                            addHeader("Authorization", "Bearer $authToken")
                        }
                    }.build()
            runCatching { client.newCall(req).execute().close() }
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

        private fun uploadSingle(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            stagingFile: File,
            transferKeyBase64: String,
        ): UploadOutcome {
            val mediaType = "application/octet-stream".toMediaTypeOrNull()
            val reqBuilder =
                Request.Builder()
                    .url("$blobUrl/upload")
                    .post(stagingFile.asRequestBody(mediaType))
            if (!authToken.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $authToken")
            }

            return runCatching {
                client.newCall(reqBuilder.build()).execute().use { response ->
                    when {
                        response.isSuccessful -> {
                            val json = JSONObject(response.body.string())
                            val serverBlobId = json.optString("blob_id").trim()
                            if (serverBlobId.isBlank()) {
                                UploadOutcome.PermanentFailure("Blob server returned empty blob_id")
                            } else {
                                UploadOutcome.Success(serverBlobId, transferKeyBase64)
                            }
                        }
                        isRetryableHttpCode(response.code) ->
                            UploadOutcome.TransientFailure("HTTP ${response.code}")
                        else ->
                            UploadOutcome.PermanentFailure("Blob server rejected upload (HTTP ${response.code})")
                    }
                }
            }.getOrElse { err ->
                if (err is IOException) {
                    UploadOutcome.TransientFailure(err.message ?: "Network error")
                } else {
                    UploadOutcome.PermanentFailure(err.message ?: "Malformed blob server response")
                }
            }
        }

        @Suppress("LongParameterList")
        private suspend fun uploadChunked(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
            stagingFile: File,
            reusedStagingFile: Boolean,
            transferKeyBase64: String,
        ): UploadOutcome {
            val totalLength = stagingFile.length()
            val totalChunks = ((totalLength + CHUNK_SIZE_BYTES - 1L) / CHUNK_SIZE_BYTES).toInt()
            val completedChunks =
                if (reusedStagingFile) {
                    val statusResult = fetchUploadStatus(client, blobUrl, authToken, blobId)
                    if (statusResult.alreadyComplete) {
                        return UploadOutcome.Success(blobId, transferKeyBase64)
                    }
                    statusResult.completedChunks
                } else {
                    emptySet()
                }

            val uploadErr =
                uploadRemainingChunks(
                    client = client,
                    blobUrl = blobUrl,
                    authToken = authToken,
                    blobId = blobId,
                    stagingFile = stagingFile,
                    totalLength = totalLength,
                    totalChunks = totalChunks,
                    completedChunks = completedChunks,
                )
            return uploadErr ?: completeChunkedUpload(client, blobUrl, authToken, blobId, totalChunks, transferKeyBase64)
        }

        private data class UploadStatusInfo(
            val alreadyComplete: Boolean = false,
            val completedChunks: Set<Int> = emptySet(),
        )

        private fun fetchUploadStatus(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
        ): UploadStatusInfo {
            val reqBuilder = Request.Builder().url("$blobUrl/upload/status/$blobId").get()
            if (!authToken.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $authToken")
            }
            return runCatching {
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        UploadStatusInfo()
                    } else {
                        val json = JSONObject(resp.body.string())
                        val isComplete = json.optBoolean("is_complete", false)
                        val arr = json.optJSONArray("completed_chunks")
                        val set = HashSet<Int>()
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                set.add(arr.optInt(i, -1))
                            }
                        }
                        UploadStatusInfo(alreadyComplete = isComplete, completedChunks = set)
                    }
                }
            }.getOrDefault(UploadStatusInfo())
        }

        @Suppress("LongParameterList")
        private suspend fun uploadRemainingChunks(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
            stagingFile: File,
            totalLength: Long,
            totalChunks: Int,
            completedChunks: Set<Int>,
        ): UploadOutcome? {
            val mediaType = "application/octet-stream".toMediaTypeOrNull()
            var failure: UploadOutcome? = null
            var chunkIdx = 0
            while (chunkIdx < totalChunks && failure == null) {
                if (isStopped) {
                    failure = UploadOutcome.TransientFailure("Upload interrupted")
                } else if (chunkIdx !in completedChunks) {
                    val offset = chunkIdx.toLong() * CHUNK_SIZE_BYTES
                    val length = minOf(CHUNK_SIZE_BYTES, totalLength - offset)
                    val body = FileChunkRequestBody(stagingFile, offset, length, mediaType)
                    val reqBuilder =
                        Request.Builder()
                            .url("$blobUrl/upload/chunk")
                            .addHeader("X-Blob-ID", blobId)
                            .addHeader("X-Chunk-Index", chunkIdx.toString())
                            .addHeader("X-Total-Chunks", totalChunks.toString())
                            .post(body)
                    if (!authToken.isNullOrBlank()) {
                        reqBuilder.addHeader("Authorization", "Bearer $authToken")
                    }

                    failure = executeChunkPost(client, reqBuilder.build())
                    if (failure == null) {
                        val pct = (((chunkIdx + 1).toFloat() / totalChunks.toFloat()) * 100f).toInt().coerceIn(0, 99)
                        setProgress(workDataOf(KEY_PROGRESS_PERCENT to pct))
                    }
                }
                chunkIdx++
            }
            return failure
        }

        private fun executeChunkPost(
            client: OkHttpClient,
            request: Request,
        ): UploadOutcome? =
            try {
                client.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> null
                        isRetryableHttpCode(response.code) ->
                            UploadOutcome.TransientFailure("Chunk HTTP ${response.code}")
                        else ->
                            UploadOutcome.PermanentFailure("Blob server rejected chunk (HTTP ${response.code})")
                    }
                }
            } catch (ioe: IOException) {
                UploadOutcome.TransientFailure(ioe.message ?: "Chunk upload network error")
            }

        @Suppress("LongParameterList")
        private fun completeChunkedUpload(
            client: OkHttpClient,
            blobUrl: String,
            authToken: String?,
            blobId: String,
            totalChunks: Int,
            transferKeyBase64: String,
        ): UploadOutcome {
            val completeReq =
                Request.Builder()
                    .url("$blobUrl/upload/complete")
                    .addHeader("X-Blob-ID", blobId)
                    .addHeader("X-Total-Chunks", totalChunks.toString())
                    .post("".toRequestBody("application/json".toMediaTypeOrNull()))
                    .apply {
                        if (!authToken.isNullOrBlank()) {
                            addHeader("Authorization", "Bearer $authToken")
                        }
                    }.build()

            return try {
                client.newCall(completeReq).execute().use { response ->
                    when {
                        response.isSuccessful -> {
                            Log.d(TAG, "Completed chunked blobId: $blobId")
                            UploadOutcome.Success(blobId, transferKeyBase64)
                        }
                        isRetryableHttpCode(response.code) ->
                            UploadOutcome.TransientFailure("Complete HTTP ${response.code}")
                        else ->
                            UploadOutcome.PermanentFailure("Blob assembly rejected (HTTP ${response.code})")
                    }
                }
            } catch (ioe: IOException) {
                UploadOutcome.TransientFailure(ioe.message ?: "Complete upload network error")
            }
        }

        private suspend fun persistCompletedMetadata(
            messageId: String,
            blobId: String,
            transferKeyBase64: String,
        ) {
            if (messageId.isBlank()) return
            val existing = chatRepository.getMessageById(messageId) ?: return
            val payload = ChatRichContentCodec.parsePayload(existing.payloadJson) ?: return
            val updated =
                payload.copy(
                    blobId = blobId,
                    blobEncryptionKey = transferKeyBase64,
                    transferStatus = "COMPLETED",
                )
            chatRepository.updateMessagePayloadJson(messageId, ChatRichContentCodec.encodePayload(updated))
        }

        private suspend fun persistFailedMetadata(
            messageId: String,
            reason: String,
        ) {
            if (messageId.isBlank()) return
            val existing = chatRepository.getMessageById(messageId)
            val payload = existing?.let { ChatRichContentCodec.parsePayload(it.payloadJson) }
            if (payload != null &&
                ChatTransferState.normalizeStatus(payload.transferStatus) in ChatTransferState.COMPLETED_STATUSES
            ) {
                return
            }
            if (payload != null) {
                val updated = payload.copy(transferStatus = "FAILED")
                chatRepository.updateMessagePayloadJson(messageId, ChatRichContentCodec.encodePayload(updated))
            }
            if (existing != null) {
                chatRepository.updateQueueState(
                    messageId = messageId,
                    status = ChatDeliveryStatus.FAILED,
                    errorMessage = "$reason • Tap to retry",
                    retryAttemptCount = existing.retryAttemptCount,
                    nextRetryAtMs = 0L,
                    queueDeadlineMs = existing.queueDeadlineMs,
                )
            }
        }

        private fun isRetryableHttpCode(code: Int): Boolean = code == 408 || code == 429 || code in 500..599

        companion object {
            private const val TAG = "BlobUploadWorker"
            private const val STAGING_DIR_NAME = "blob_upload_tmp"
            private const val CHUNK_SIZE_BYTES = ChatRichLimits.BLOB_CHUNK_SIZE_BYTES

            const val KEY_MEDIA_ID = "media_id"
            const val KEY_BLOB_URL = "blob_url"
            const val KEY_MESSAGE_ID = "message_id"
            const val KEY_TARGET_PEER_ID = "target_peer_id"
            const val KEY_BLOB_ID = "blob_id"
            const val KEY_ENCRYPTION_KEY = "encryption_key"
            const val KEY_PROGRESS_PERCENT = "progress_percent"
        }
    }
