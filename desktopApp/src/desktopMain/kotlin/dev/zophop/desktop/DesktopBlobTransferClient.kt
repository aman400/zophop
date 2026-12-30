package dev.zophop.desktop

import dev.zophop.data.ChatRichLimits
import dev.zophop.data.CredentialRepository
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.decryptStreamWithKey
import dev.zophop.data.encryptStreamWithKey
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.api.SharedHttpClient
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal data class DesktopBlobServerConfig(
    val serverUrl: String,
    val authToken: String = "",
)

internal data class DesktopBlobUploadResult(
    val blobId: String,
    val encryptionKeyBase64: String,
)

private class DesktopFileChunkRequestBody(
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

/**
 * Desktop client for ZopHop's self-hosted resumable encrypted ZopHop Server (`deploy/zophop-server/`).
 * Uses the exact same ZMEDIA1 AES-256-GCM transfer stream format and HTTP routes as Android's
 * BlobUploadWorker and BlobDownloadWorker.
 */
internal object DesktopBlobTransferClient {
    const val COMPANION_SYNCED_BLOB_CRED_ID = "companion_synced_blob_auth"
    const val COMPANION_SYNCED_BLOB_CRED_NAME = "Synced Blob Server (Phone)"
    private const val CHUNK_SIZE_BYTES = ChatRichLimits.BLOB_CHUNK_SIZE_BYTES

    private val baseClient: OkHttpClient get() = SharedHttpClient.baseClient

    private fun uploadClient(): OkHttpClient =
        baseClient
            .newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.MINUTES)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

    private fun downloadClient(): OkHttpClient =
        baseClient
            .newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .build()

    fun normalizeAndValidateBlobUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        val uri = if (trimmed.isBlank()) null else runCatching { URI.create(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase(Locale.ROOT).orEmpty()
        val host = uri?.host?.lowercase(Locale.ROOT).orEmpty()
        val isLocalHost = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]"
        return when {
            uri == null -> null
            scheme == "https" && host.isNotBlank() -> trimmed
            scheme == "http" && isLocalHost -> trimmed
            else -> null
        }
    }

    fun deterministicBlobUuid(mediaId: String): String =
        UUID.nameUUIDFromBytes("zophop_blob_$mediaId".toByteArray(Charsets.UTF_8)).toString()

    suspend fun resolveBlobConfig(
        credentialRepository: CredentialRepository,
        peerBlobUrl: String = "",
    ): DesktopBlobServerConfig? {
        val credentials = credentialRepository.getAllCredentials()
        val blobCreds =
            credentials.filter { cred ->
                cred.type == CredentialType.BLOB_AUTH && !cred.dataMap["serverUrl"].isNullOrBlank()
            }
        val candidateUrl =
            peerBlobUrl.trim().ifBlank {
                blobCreds.firstOrNull()?.dataMap?.get("serverUrl").orEmpty().trim()
            }
        val safeUrl = normalizeAndValidateBlobUrl(candidateUrl) ?: return null
        val matchedToken =
            blobCreds
                .firstOrNull { cred ->
                    val serverUrl = cred.dataMap["serverUrl"].orEmpty().trim().trimEnd('/')
                    serverUrl.isNotBlank() && safeUrl.startsWith(serverUrl, ignoreCase = true)
                }?.dataMap
                ?.get("token")
                ?.trim()
                .orEmpty()
        return DesktopBlobServerConfig(serverUrl = safeUrl, authToken = matchedToken)
    }

    private fun validateUploadPreflight(
        sourceFile: File,
        stagingDir: File,
    ): String? {
        stagingDir.mkdirs()
        val sourceSize = sourceFile.length()
        val usable = stagingDir.usableSpace
        return when {
            !sourceFile.exists() || !sourceFile.isFile -> "Attachment file missing for blob upload"
            sourceSize > ChatRichLimits.MAX_ZMEDIA1_BLOB_BYTES ->
                "File exceeds 60 GiB Blob Server ZMEDIA1 encryption limit; connect on LAN/VPN to stream directly."
            usable in 1L until (sourceSize + ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES) ->
                "Not enough free disk space to stage encrypted blob upload"
            else -> null
        }
    }

    fun uploadEncryptedFile(
        sourceFile: File,
        mediaId: String,
        config: DesktopBlobServerConfig,
        stagingDir: File,
        existingTransferKeyBase64: String = "",
    ): Result<DesktopBlobUploadResult> {
        val preflightError = validateUploadPreflight(sourceFile, stagingDir)
        val keyBytes =
            if (preflightError != null) {
                null
            } else if (existingTransferKeyBase64.isNotBlank()) {
                runCatching { Base64.getDecoder().decode(existingTransferKeyBase64) }
                    .getOrNull()
                    ?.takeIf { it.size == 32 }
            } else {
                DatabaseEncryption.generateTransferKey()
            }
        return when {
            preflightError != null -> Result.failure(IllegalStateException(preflightError))
            keyBytes == null -> Result.failure(IllegalStateException("Invalid blob transfer encryption key"))
            else -> stageAndUploadEncryptedFile(sourceFile, mediaId, config, stagingDir, keyBytes)
        }
    }

    private fun stageAndUploadEncryptedFile(
        sourceFile: File,
        mediaId: String,
        config: DesktopBlobServerConfig,
        stagingDir: File,
        keyBytes: ByteArray,
    ): Result<DesktopBlobUploadResult> {
        val keyBase64 = Base64.getEncoder().encodeToString(keyBytes)
        val blobId = deterministicBlobUuid(mediaId)
        val stagingFile = File(stagingDir, "$blobId.tx")
        return try {
            val encrypted =
                sourceFile.inputStream().use { inStream ->
                    stagingFile.outputStream().use { outStream ->
                        DatabaseEncryption.encryptStreamWithKey(inStream, outStream, keyBytes)
                    }
                }
            if (!encrypted || !stagingFile.exists() || stagingFile.length() <= 0L) {
                Result.failure(IllegalStateException("Failed to encrypt attachment for blob upload"))
            } else {
                val client = uploadClient()
                val uploadedId =
                    if (stagingFile.length() <= CHUNK_SIZE_BYTES) {
                        uploadSingle(client, config, stagingFile)
                    } else {
                        uploadChunked(client, config, blobId, stagingFile)
                    }
                uploadedId.map { serverBlobId ->
                    DesktopBlobUploadResult(blobId = serverBlobId, encryptionKeyBase64 = keyBase64)
                }
            }
        } catch (ioe: IOException) {
            Result.failure(ioe)
        } finally {
            stagingFile.delete()
        }
    }

    @Suppress("LongParameterList")
    fun downloadAndDecryptFile(
        blobId: String,
        config: DesktopBlobServerConfig,
        transferKeyBase64: String,
        expectedSha256: String,
        targetFile: File,
        stagingDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
        activeCallRef: AtomicReference<Call?>? = null,
        preservePartialOnCancel: () -> Boolean = { false },
    ): Result<File> {
        val transferKey =
            runCatching { Base64.getDecoder().decode(transferKeyBase64) }
                .getOrNull()
                ?.takeIf { it.size == 32 }
        return if (transferKey == null) {
            Result.failure(IllegalArgumentException("Invalid blob decryption key"))
        } else {
            executeBlobDownloadAndDecrypt(
                blobId = blobId,
                config = config,
                transferKey = transferKey,
                expectedSha256 = expectedSha256,
                targetFile = targetFile,
                stagingDir = stagingDir,
                onProgress = onProgress,
                activeCallRef = activeCallRef,
                preservePartialOnCancel = preservePartialOnCancel,
            )
        }
    }

    @Suppress("LongParameterList")
    private fun executeBlobDownloadAndDecrypt(
        blobId: String,
        config: DesktopBlobServerConfig,
        transferKey: ByteArray,
        expectedSha256: String,
        targetFile: File,
        stagingDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        activeCallRef: AtomicReference<Call?>?,
        preservePartialOnCancel: () -> Boolean,
    ): Result<File> {
        stagingDir.mkdirs()
        val tempCipher = File(stagingDir, "$blobId.dl")
        val tempPlain = File(stagingDir, "$blobId.plain")
        var succeeded = false
        return try {
            val existingLen = if (tempCipher.exists() && tempCipher.length() > 0L) tempCipher.length() else 0L
            val reqBuilder =
                Request
                    .Builder()
                    .url("${config.serverUrl}/download/$blobId")
                    .applyBearer(config.authToken)
                    .get()
            if (existingLen > 0L) {
                reqBuilder.header("Range", "bytes=$existingLen-")
            }
            val dlError = streamBlobResponseToFile(reqBuilder.build(), tempCipher, existingLen, onProgress, activeCallRef)
            if (dlError != null) {
                Result.failure(dlError)
            } else {
                decryptAndPromoteTempFile(tempCipher, tempPlain, targetFile, transferKey, expectedSha256).also {
                    succeeded = it.isSuccess
                }
            }
        } catch (ioe: IOException) {
            Result.failure(ioe)
        } finally {
            if (succeeded || !preservePartialOnCancel()) {
                tempCipher.delete()
            }
            tempPlain.delete()
        }
    }

    private fun streamBlobResponseToFile(
        request: Request,
        destFile: File,
        existingOffset: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        activeCallRef: AtomicReference<Call?>?,
    ): IOException? {
        val call = downloadClient().newCall(request)
        activeCallRef?.set(call)
        return try {
            call.execute().use { resp ->
                if (resp.code == 416 && existingOffset > 0L) {
                    return null
                }
                val isPartial = resp.code == 206 && existingOffset > 0L
                val bodyLen = resp.body.contentLength()
                val totalExpected =
                    if (bodyLen > 0L) {
                        if (isPartial) existingOffset + bodyLen else bodyLen
                    } else {
                        -1L
                    }
                val usable = destFile.parentFile?.usableSpace ?: 0L
                when {
                    !resp.isSuccessful -> IOException("Blob download rejected (HTTP ${resp.code})")
                    bodyLen > 0L && usable in 1L until (bodyLen + ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES) ->
                        IOException("Not enough free disk space to download encrypted blob")
                    else -> {
                        var downloaded = if (isPartial) existingOffset else 0L
                        val buffer = ByteArray(64 * 1024)
                        resp.body.byteStream().use { input ->
                            FileOutputStream(destFile, isPartial).use { output ->
                                while (true) {
                                    if (Thread.currentThread().isInterrupted || call.isCanceled()) {
                                        throw IOException("Download cancelled")
                                    }
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    downloaded += read
                                    onProgress(downloaded, totalExpected)
                                }
                            }
                        }
                        null
                    }
                }
            }
        } finally {
            activeCallRef?.compareAndSet(call, null)
        }
    }

    private fun decryptAndPromoteTempFile(
        tempCipher: File,
        tempPlain: File,
        targetFile: File,
        transferKey: ByteArray,
        expectedSha256: String,
    ): Result<File> {
        val usable = tempPlain.parentFile?.usableSpace ?: 0L
        val needed = tempCipher.length() + ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES
        if (usable in 1L until needed) {
            return Result.failure(IllegalStateException("Not enough free disk space to decrypt downloaded blob"))
        }
        val actualSha =
            tempCipher.inputStream().use { input ->
                tempPlain.outputStream().use { output ->
                    DatabaseEncryption.decryptStreamWithKey(input, output, transferKey)
                }
            }
        val shaValid =
            expectedSha256.isBlank() ||
                actualSha?.equals(expectedSha256.trim(), ignoreCase = true) == true
        return if (actualSha == null || !shaValid) {
            Result.failure(IllegalStateException("Blob decryption or SHA-256 verification failed"))
        } else {
            targetFile.parentFile?.mkdirs()
            if (targetFile.exists()) targetFile.delete()
            if (!tempPlain.renameTo(targetFile)) {
                tempPlain.copyTo(targetFile, overwrite = true)
            }
            Result.success(targetFile)
        }
    }

    private fun uploadSingle(
        client: OkHttpClient,
        config: DesktopBlobServerConfig,
        stagingFile: File,
    ): Result<String> {
        val mediaType = "application/octet-stream".toMediaTypeOrNull()
        val req =
            Request
                .Builder()
                .url("${config.serverUrl}/upload")
                .applyBearer(config.authToken)
                .post(stagingFile.asRequestBody(mediaType))
                .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                Result.failure(IOException("Blob upload rejected (HTTP ${resp.code})"))
            } else {
                val bodyText = resp.body.string()
                val parsedId =
                    runCatching {
                        AppJson
                            .parseToJsonElement(bodyText)
                            .jsonObject["blob_id"]
                            ?.jsonPrimitive
                            ?.content
                            .orEmpty()
                            .trim()
                    }.getOrDefault("")
                if (parsedId.isBlank()) {
                    Result.failure(IllegalStateException("Blob server returned empty blob_id"))
                } else {
                    Result.success(parsedId)
                }
            }
        }
    }

    private fun uploadChunked(
        client: OkHttpClient,
        config: DesktopBlobServerConfig,
        blobId: String,
        stagingFile: File,
    ): Result<String> {
        val totalLength = stagingFile.length()
        val totalChunks = ((totalLength + CHUNK_SIZE_BYTES - 1L) / CHUNK_SIZE_BYTES).toInt()
        val mediaType = "application/octet-stream".toMediaTypeOrNull()
        for (chunkIdx in 0 until totalChunks) {
            val offset = chunkIdx.toLong() * CHUNK_SIZE_BYTES
            val length = minOf(CHUNK_SIZE_BYTES, totalLength - offset)
            val body = DesktopFileChunkRequestBody(stagingFile, offset, length, mediaType)
            val chunkReq =
                Request
                    .Builder()
                    .url("${config.serverUrl}/upload/chunk")
                    .applyBearer(config.authToken)
                    .addHeader("X-Blob-ID", blobId)
                    .addHeader("X-Chunk-Index", chunkIdx.toString())
                    .addHeader("X-Total-Chunks", totalChunks.toString())
                    .post(body)
                    .build()
            client.newCall(chunkReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IOException("Blob chunk $chunkIdx rejected (HTTP ${resp.code})"))
                }
            }
        }
        val completeReq =
            Request
                .Builder()
                .url("${config.serverUrl}/upload/complete")
                .applyBearer(config.authToken)
                .addHeader("X-Blob-ID", blobId)
                .addHeader("X-Total-Chunks", totalChunks.toString())
                .post("".toRequestBody("application/json".toMediaTypeOrNull()))
                .build()
        return client.newCall(completeReq).execute().use { resp ->
            if (resp.isSuccessful) {
                Result.success(blobId)
            } else {
                Result.failure(IOException("Blob assembly rejected (HTTP ${resp.code})"))
            }
        }
    }

    private fun Request.Builder.applyBearer(token: String): Request.Builder {
        if (token.isNotBlank()) {
            addHeader("Authorization", "Bearer $token")
        }
        return this
    }
}
