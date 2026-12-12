package dev.zophop.worker.blob

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.CredentialType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

@HiltWorker
class BlobUploadWorker
    @AssistedInject
    constructor(
        @Assisted private val context: Context,
        @Assisted params: WorkerParameters,
        private val credentialRepository: CredentialRepository
    ) : CoroutineWorker(context, params) {

        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val mediaId = inputData.getString(KEY_MEDIA_ID) ?: return@withContext Result.failure()
            val blobUrl = inputData.getString(KEY_BLOB_URL) ?: return@withContext Result.failure()

            val authCreds = credentialRepository.getAllCredentials()
                .firstOrNull { it.type == CredentialType.BLOB_AUTH && blobUrl.startsWith(it.dataMap["serverUrl"].orEmpty()) }
            val authToken = authCreds?.dataMap?.get("token")

            val mediaBytes = ChatMediaStore.readEncryptedMedia(context, mediaId) ?: return@withContext Result.failure()

            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.MINUTES)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()

            val chunkSize = 512 * 1024
            if (mediaBytes.size <= chunkSize) {
                // Direct single upload
                val reqBuilder = Request.Builder()
                    .url("$blobUrl/upload")
                    .post(mediaBytes.toRequestBody("application/octet-stream".toMediaTypeOrNull()))

                if (!authToken.isNullOrBlank()) {
                    reqBuilder.addHeader("Authorization", "Bearer $authToken")
                }

                try {
                    val response = client.newCall(reqBuilder.build()).execute()
                    if (!response.isSuccessful) {
                        return@withContext if (response.code in 500..599) Result.retry() else Result.failure()
                    }
                    val body = response.body?.string() ?: return@withContext Result.failure()
                    val json = JSONObject(body)
                    val blobId = json.getString("blob_id")
                    android.util.Log.d("BlobUpload", "Uploaded single blobId: $blobId")
                    return@withContext Result.success()
                } catch (_: java.io.IOException) {
                    return@withContext Result.retry()
                } catch (_: org.json.JSONException) {
                    return@withContext Result.failure()
                }
            }

            // Resumable Chunked Upload
            val blobId = UUID.randomUUID().toString()
            val totalChunks = (mediaBytes.size + chunkSize - 1) / chunkSize

            for (i in 0 until totalChunks) {
                if (isStopped) {
                    android.util.Log.d("BlobUpload", "Upload cancelled by user for mediaId: $mediaId")
                    return@withContext Result.failure()
                }

                val start = i * chunkSize
                val end = minOf(start + chunkSize, mediaBytes.size)
                val chunkData = mediaBytes.copyOfRange(start, end)

                val reqBuilder = Request.Builder()
                    .url("$blobUrl/upload/chunk")
                    .addHeader("X-Blob-ID", blobId)
                    .addHeader("X-Chunk-Index", i.toString())
                    .addHeader("X-Total-Chunks", totalChunks.toString())
                    .post(chunkData.toRequestBody("application/octet-stream".toMediaTypeOrNull()))

                if (!authToken.isNullOrBlank()) {
                    reqBuilder.addHeader("Authorization", "Bearer $authToken")
                }

                try {
                    val response = client.newCall(reqBuilder.build()).execute()
                    if (!response.isSuccessful) {
                        return@withContext Result.retry()
                    }
                } catch (_: java.io.IOException) {
                    return@withContext Result.retry()
                }
            }

            // Complete upload
            val completeReqBuilder = Request.Builder()
                .url("$blobUrl/upload/complete")
                .addHeader("X-Blob-ID", blobId)
                .addHeader("X-Total-Chunks", totalChunks.toString())
                .post("".toRequestBody("application/json".toMediaTypeOrNull()))

            if (!authToken.isNullOrBlank()) {
                completeReqBuilder.addHeader("Authorization", "Bearer $authToken")
            }

            try {
                val response = client.newCall(completeReqBuilder.build()).execute()
                if (response.isSuccessful) {
                    android.util.Log.d("BlobUpload", "Completed chunked blobId: $blobId")
                    Result.success()
                } else {
                    Result.retry()
                }
            } catch (_: java.io.IOException) {
                Result.retry()
            }
        }

        companion object {
            const val KEY_MEDIA_ID = "media_id"
            const val KEY_BLOB_URL = "blob_url"
        }
    }
