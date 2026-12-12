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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@HiltWorker
class BlobDownloadWorker
    @AssistedInject
    constructor(
        @Assisted private val context: Context,
        @Assisted params: WorkerParameters,
        private val credentialRepository: CredentialRepository
    ) : CoroutineWorker(context, params) {

        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val mediaId = inputData.getString(KEY_MEDIA_ID) ?: return@withContext Result.failure()
            val blobUrl = inputData.getString(KEY_BLOB_URL) ?: return@withContext Result.failure()
            val blobId = inputData.getString(KEY_BLOB_ID) ?: return@withContext Result.failure()

            // Find matching BLOB_AUTH credential if one exists for this URL
            val authCreds = credentialRepository.getAllCredentials()
                .firstOrNull { it.type == CredentialType.BLOB_AUTH && blobUrl.startsWith(it.dataMap["serverUrl"].orEmpty()) }
            val authToken = authCreds?.dataMap?.get("token")

            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.MINUTES)
                .build()

            val reqBuilder = Request.Builder()
                .url("$blobUrl/download/$blobId")
                .get()

            if (!authToken.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $authToken")
            }

            if (isStopped) {
                android.util.Log.d("BlobDownload", "Download cancelled by user for mediaId: $mediaId")
                return@withContext Result.failure()
            }

            try {
                val response = client.newCall(reqBuilder.build()).execute()
                if (!response.isSuccessful) {
                    if (response.code == 404) return@withContext Result.failure()
                    return@withContext if (response.code in 500..599) Result.retry() else Result.failure()
                }

                val bytes = response.body.bytes()

                val saved = ChatMediaStore.saveEncryptedMedia(context, mediaId, bytes)
                if (saved) {
                    android.util.Log.d("BlobDownload", "Downloaded and saved mediaId: $mediaId")
                    Result.success()
                } else {
                    Result.failure()
                }
            } catch (ioe: java.io.IOException) {
                android.util.Log.e("BlobDownload", "Download failed", ioe)
                Result.retry()
            }
        }

        companion object {
            const val KEY_MEDIA_ID = "media_id"
            const val KEY_BLOB_URL = "blob_url"
            const val KEY_BLOB_ID = "blob_id"
        }
    }
