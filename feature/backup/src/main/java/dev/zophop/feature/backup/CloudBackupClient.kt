package dev.zophop.feature.backup

import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.SharedHttpClient
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class CloudServerInfo(
    @SerialName("storage_backend") val storageBackend: String = "",
    @SerialName("rp_id") val rpId: String = "",
    @SerialName("default_user_quota_bytes") val defaultUserQuotaBytes: Long = 0L,
    @SerialName("smtp_recovery_enabled") val smtpRecoveryEnabled: Boolean = false,
    @SerialName("server_managed_keys_enabled") val serverManagedKeysEnabled: Boolean = false,
    @SerialName("user_id") val userId: String = "",
    @SerialName("handle") val handle: String = "",
    @SerialName("email") val email: String = "",
    @SerialName("quota_bytes") val quotaBytes: Long = 0L,
    @SerialName("used_bytes") val usedBytes: Long = 0L,
)

@Serializable
data class CloudAuthSessionResponse(
    @SerialName("user_id") val userId: String,
    @SerialName("handle") val handle: String = "",
    @SerialName("session_token") val sessionToken: String,
    @SerialName("quota_bytes") val quotaBytes: Long = 0L,
)

@Serializable
data class CloudEnvelopeResponse(
    @SerialName("user_id") val userId: String = "",
    @SerialName("version") val version: Int = 0,
    @SerialName("key_mode") val keyMode: String = KEY_MODE_PASSPHRASE,
    @SerialName("envelope_json") val envelopeJson: String = "",
    @SerialName("server_brk_base64") val serverBrkBase64: String = "",
    @SerialName("updated_at") val updatedAt: Long = 0L,
) {
    companion object {
        const val KEY_MODE_PASSPHRASE = "passphrase"
        const val KEY_MODE_SERVER_MANAGED = "server_managed"
    }
}

@Serializable
data class CloudPresignPutItem(
    @SerialName("key") val key: String,
    @SerialName("size_bytes") val sizeBytes: Long,
)

@Serializable
data class CloudPresignedTarget(
    @SerialName("key") val key: String,
    @SerialName("url") val url: String,
    @SerialName("use_raw_path") val useRawPath: Boolean = false,
)

@Serializable
data class CloudPresignPutResponse(
    @SerialName("existing_keys") val existingKeys: List<String> = emptyList(),
    @SerialName("upload_urls") val uploadUrls: List<CloudPresignedTarget> = emptyList(),
)

@Serializable
data class CloudPresignGetResponse(
    @SerialName("download_urls") val downloadUrls: List<CloudPresignedTarget> = emptyList(),
)

@Serializable
data class CloudCommitObjectInput(
    @SerialName("object_key") val objectKey: String,
    @SerialName("kind") val kind: String,
    @SerialName("size_bytes") val sizeBytes: Long,
)

@Serializable
data class CloudSnapshotRecord(
    @SerialName("id") val id: String = "",
    @SerialName("kind") val kind: String = "full",
    @SerialName("manifest_object_key") val manifestObjectKey: String = "",
    @SerialName("object_keys") val objectKeys: List<String> = emptyList(),
    @SerialName("chat_bytes") val chatBytes: Long = 0L,
    @SerialName("media_bytes") val mediaBytes: Long = 0L,
    @SerialName("message_count") val messageCount: Int = 0,
    @SerialName("media_count") val mediaCount: Int = 0,
    @SerialName("workflows_count") val workflowsCount: Int = 0,
    @SerialName("credentials_count") val credentialsCount: Int = 0,
    @SerialName("preconditions_count") val preconditionsCount: Int = 0,
    @SerialName("created_at") val createdAt: Long = 0L,
)

@Serializable
data class CloudSnapshotPage(
    @SerialName("snapshots") val snapshots: List<CloudSnapshotRecord> = emptyList(),
    @SerialName("total") val total: Int = 0,
    @SerialName("page") val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 10,
    @SerialName("total_pages") val totalPages: Int = 1,
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
data class CloudUsageResponse(
    @SerialName("user_id") val userId: String = "",
    @SerialName("handle") val handle: String = "",
    @SerialName("quota_bytes") val quotaBytes: Long = 0L,
    @SerialName("used_bytes") val usedBytes: Long = 0L,
)

/**
 * HTTP client for ZopHop's upgraded blob-server backup API (`/backup/v1`)
 * and direct S3/MinIO presigned URL transfers.
 */
class CloudBackupClient(
    private val httpClient: OkHttpClient =
        SharedHttpClient.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .writeTimeout(90, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build(),
) {
    private val json get() = AppJson
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val octetStreamType = "application/octet-stream".toMediaType()

    fun normalizeServerUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        val uri = runCatching { URI.create(trimmed) }.getOrNull()
            ?: throw IllegalArgumentException("Invalid backup server URL")
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        val isLocal = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]"
        val allowCleartext = BuildConfig.DEBUG && scheme == "http" && host.isNotBlank()
        require((scheme == "https" && host.isNotBlank()) || (scheme == "http" && isLocal) || allowCleartext) {
            "Backup server URL must use HTTPS (or localhost HTTP for testing)"
        }
        return trimmed
    }

    fun verifyServerInfo(serverUrl: String, serverToken: String): CloudServerInfo {
        val base = normalizeServerUrl(serverUrl)
        val req =
            Request.Builder()
                .url("$base/backup/v1/server-info")
                .header("X-Server-Token", serverToken)
                .get()
                .build()
        return executeJson(req, CloudServerInfo.serializer())
    }

    fun getEnvelope(serverUrl: String, sessionToken: String): CloudEnvelopeResponse {
        val base = normalizeServerUrl(serverUrl)
        val req =
            Request.Builder()
                .url("$base/backup/v1/envelope")
                .header("Authorization", "Bearer $sessionToken")
                .get()
                .build()
        return executeJson(req, CloudEnvelopeResponse.serializer())
    }

    fun getEnvelopeOrNull(serverUrl: String, sessionToken: String): CloudEnvelopeResponse? {
        val base = normalizeServerUrl(serverUrl)
        val req =
            Request.Builder()
                .url("$base/backup/v1/envelope")
                .header("Authorization", "Bearer $sessionToken")
                .get()
                .build()
        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 404) return null
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${raw.ifBlank { resp.message }}")
            }
            return json.decodeFromString(CloudEnvelopeResponse.serializer(), raw)
        }
    }

    fun putEnvelope(
        serverUrl: String,
        sessionToken: String,
        version: Int,
        envelopeJson: String,
        keyMode: String = CloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
        serverBrkBase64: String? = null,
    ): CloudEnvelopeResponse {
        val base = normalizeServerUrl(serverUrl)
        val brkPart =
            if (!serverBrkBase64.isNullOrBlank()) {
                ""","server_brk_base64":${json.encodeToString(serverBrkBase64)}"""
            } else {
                ""
            }
        val payload =
            """{"version":$version,"key_mode":${json.encodeToString(keyMode)},"envelope_json":${json.encodeToString(envelopeJson)}$brkPart}"""
        val req =
            Request.Builder()
                .url("$base/backup/v1/envelope")
                .header("Authorization", "Bearer $sessionToken")
                .put(payload.toRequestBody(jsonMediaType))
                .build()
        return executeJson(req, CloudEnvelopeResponse.serializer())
    }

    fun presignPut(
        serverUrl: String,
        sessionToken: String,
        items: List<CloudPresignPutItem>,
    ): CloudPresignPutResponse {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"objects":${json.encodeToString(items)}}""".toRequestBody(jsonMediaType)
        val req =
            Request.Builder()
                .url("$base/backup/v1/objects/presign-put")
                .header("Authorization", "Bearer $sessionToken")
                .post(body)
                .build()
        return executeJson(req, CloudPresignPutResponse.serializer())
    }

    fun presignGet(
        serverUrl: String,
        sessionToken: String,
        keys: List<String>,
    ): CloudPresignGetResponse {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"keys":${json.encodeToString(keys)}}""".toRequestBody(jsonMediaType)
        val req =
            Request.Builder()
                .url("$base/backup/v1/objects/presign-get")
                .header("Authorization", "Bearer $sessionToken")
                .post(body)
                .build()
        return executeJson(req, CloudPresignGetResponse.serializer())
    }

    private fun resolveTargetUrl(
        serverUrl: String,
        target: CloudPresignedTarget,
    ): String {
        val base = normalizeServerUrl(serverUrl)
        return if (target.useRawPath) {
            val rel = target.url
            require(rel.startsWith("/") && !rel.startsWith("//") && !rel.contains("@") && !rel.contains("://")) {
                "Invalid raw upload/download path"
            }
            "$base$rel"
        } else {
            val uri =
                runCatching { URI.create(target.url) }.getOrNull()
                    ?: throw IllegalArgumentException("Invalid presigned target URL")
            val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
            val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
            val isLocal = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]"
            val allowCleartext = BuildConfig.DEBUG && scheme == "http" && host.isNotBlank()
            require((scheme == "https" && host.isNotBlank()) || (scheme == "http" && isLocal) || allowCleartext) {
                "Presigned target URL must use HTTPS (or localhost HTTP for testing)"
            }
            target.url
        }
    }

    private class ProgressFileRequestBody(
        private val file: File,
        private val mediaType: MediaType,
        private val onBytesWritten: ((writtenBytes: Long, totalBytes: Long) -> Unit)?,
    ) : RequestBody() {
        private val totalLength: Long = file.length()

        override fun contentType(): MediaType = mediaType

        override fun contentLength(): Long = totalLength

        override fun isOneShot(): Boolean = false

        override fun writeTo(sink: BufferedSink) {
            val buffer = ByteArray(64 * 1024)
            var written = 0L
            var lastReportNs = 0L
            onBytesWritten?.invoke(0L, totalLength)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    sink.write(buffer, 0, read)
                    written += read
                    lastReportNs = maybeReportProgress(written, lastReportNs)
                }
            }
            onBytesWritten?.invoke(written, totalLength)
        }

        private fun maybeReportProgress(
            written: Long,
            lastReportNs: Long,
        ): Long {
            val callback = onBytesWritten ?: return lastReportNs
            val now = System.nanoTime()
            if (now - lastReportNs < 120_000_000L) return lastReportNs
            callback(written, totalLength)
            return now
        }
    }

    fun uploadObjectToTarget(
        serverUrl: String,
        sessionToken: String,
        target: CloudPresignedTarget,
        file: File,
        onBytesWritten: ((writtenBytes: Long, totalBytes: Long) -> Unit)? = null,
    ) {
        val fullUrl = resolveTargetUrl(serverUrl, target)
        val maxAttempts = 3
        var lastError: IOException? = null
        for (attempt in 1..maxAttempts) {
            try {
                val body = ProgressFileRequestBody(file, octetStreamType, onBytesWritten)
                val builder = Request.Builder().url(fullUrl).put(body)
                if (target.useRawPath) {
                    builder.header("Authorization", "Bearer $sessionToken")
                }
                executeEmpty(builder.build())
                return
            } catch (e: IOException) {
                lastError = e
                val code = Regex("^HTTP (\\d{3})").find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                val retryable = code == null || code == 429 || code in 500..599
                if (!retryable || attempt >= maxAttempts) throw e
                try {
                    Thread.sleep(1000L * attempt)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
        throw lastError ?: IOException("Upload failed")
    }

    fun downloadObjectFromTarget(
        serverUrl: String,
        sessionToken: String,
        target: CloudPresignedTarget,
        outFile: File,
    ) {
        val fullUrl = resolveTargetUrl(serverUrl, target)
        val builder = Request.Builder().url(fullUrl).get()
        if (target.useRawPath) {
            builder.header("Authorization", "Bearer $sessionToken")
        }
        httpClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Download failed (${resp.code})")
            }
            val body = resp.body ?: throw IOException("Empty download body")
            outFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            body.byteStream().use { inStream ->
                outFile.outputStream().use { outStream ->
                    inStream.copyTo(outStream)
                }
            }
        }
    }

    fun commitSnapshot(
        serverUrl: String,
        sessionToken: String,
        kind: String,
        manifestObjectKey: String,
        objects: List<CloudCommitObjectInput>,
        chatBytes: Long,
        mediaBytes: Long,
        messageCount: Int,
        mediaCount: Int,
        workflowsCount: Int = 0,
        credentialsCount: Int = 0,
        preconditionsCount: Int = 0,
    ): CloudSnapshotRecord {
        val base = normalizeServerUrl(serverUrl)
        val payload =
            """{"kind":${json.encodeToString(kind)},"manifest_object_key":${json.encodeToString(manifestObjectKey)},"objects":${json.encodeToString(objects)},"chat_bytes":$chatBytes,"media_bytes":$mediaBytes,"message_count":$messageCount,"media_count":$mediaCount,"workflows_count":$workflowsCount,"credentials_count":$credentialsCount,"preconditions_count":$preconditionsCount}"""
        val req =
            Request.Builder()
                .url("$base/backup/v1/snapshots/commit")
                .header("Authorization", "Bearer $sessionToken")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
        return executeJson(req, CloudSnapshotRecord.serializer())
    }

    fun listSnapshots(serverUrl: String, sessionToken: String): List<CloudSnapshotRecord> {
        val base = normalizeServerUrl(serverUrl)
        val req =
            Request.Builder()
                .url("$base/backup/v1/snapshots")
                .header("Authorization", "Bearer $sessionToken")
                .get()
                .build()
        val resp = executeJson(req, SnapshotsListWrapper.serializer())
        return resp.snapshots.orEmpty()
    }

    fun listSnapshotsPage(
        serverUrl: String,
        sessionToken: String,
        page: Int = 1,
        pageSize: Int = 10,
    ): CloudSnapshotPage {
        val safePage = page.coerceAtLeast(1)
        val safePageSize = pageSize.coerceIn(1, 100)
        val base = normalizeServerUrl(serverUrl)
        val req =
            Request.Builder()
                .url("$base/backup/v1/snapshots?page=$safePage&page_size=$safePageSize")
                .header("Authorization", "Bearer $sessionToken")
                .get()
                .build()
        val resp = executeJson(req, SnapshotsListWrapper.serializer())
        val items = resp.snapshots.orEmpty()
        // Backward compatibility with older servers that ignore pagination params and omit metadata.
        return if (resp.total != null && resp.totalPages != null) {
            CloudSnapshotPage(
                snapshots = items,
                total = resp.total,
                page = (resp.page ?: safePage).coerceAtLeast(1),
                pageSize = (resp.pageSize ?: safePageSize).coerceAtLeast(1),
                totalPages = resp.totalPages.coerceAtLeast(1),
                hasMore = resp.hasMore ?: ((resp.page ?: safePage) < resp.totalPages),
            )
        } else {
            val sorted = items.sortedWith(compareByDescending<CloudSnapshotRecord> { it.createdAt }.thenByDescending { it.id })
            val total = sorted.size
            val totalPages = ((total + safePageSize - 1) / safePageSize).coerceAtLeast(1)
            val clampedPage = safePage.coerceAtMost(totalPages)
            val start = (clampedPage - 1) * safePageSize
            val end = (start + safePageSize).coerceAtMost(total)
            CloudSnapshotPage(
                snapshots = if (start < end) sorted.subList(start, end) else emptyList(),
                total = total,
                page = clampedPage,
                pageSize = safePageSize,
                totalPages = totalPages,
                hasMore = end < total,
            )
        }
    }

    fun deleteSnapshot(serverUrl: String, sessionToken: String, snapshotId: String) {
        val base = normalizeServerUrl(serverUrl)
        val encodedId = java.net.URLEncoder.encode(snapshotId, "UTF-8").replace("+", "%20")
        val req =
            Request.Builder()
                .url("$base/backup/v1/snapshots/$encodedId")
                .header("Authorization", "Bearer $sessionToken")
                .delete()
                .build()
        executeEmpty(req)
    }

    fun getUsage(serverUrl: String, sessionToken: String): CloudUsageResponse {
        val base = normalizeServerUrl(serverUrl)
        val req =
            Request.Builder()
                .url("$base/backup/v1/usage")
                .header("Authorization", "Bearer $sessionToken")
                .get()
                .build()
        return executeJson(req, CloudUsageResponse.serializer())
    }

    fun sendDeviceHeartbeat(
        serverUrl: String,
        userToken: String,
        deviceId: String,
        deviceName: String,
        platform: String,
        spkiFingerprint: String = "",
        appVersion: String = "",
    ) {
        val base = normalizeServerUrl(serverUrl)
        val payload =
            """{"device_id":${json.encodeToString(deviceId)},"device_name":${json.encodeToString(deviceName)},"platform":${json.encodeToString(platform)},"spki_fingerprint":${json.encodeToString(spkiFingerprint)},"app_version":${json.encodeToString(appVersion)}}"""
        val req =
            Request.Builder()
                .url("$base/backup/v1/devices/heartbeat")
                .header("X-Server-Token", userToken)
                .put(payload.toRequestBody(jsonMediaType))
                .build()
        executeEmpty(req)
    }

    @Serializable
    private data class SnapshotsListWrapper(
        @SerialName("snapshots") val snapshots: List<CloudSnapshotRecord>? = emptyList(),
        @SerialName("total") val total: Int? = null,
        @SerialName("page") val page: Int? = null,
        @SerialName("page_size") val pageSize: Int? = null,
        @SerialName("total_pages") val totalPages: Int? = null,
        @SerialName("has_more") val hasMore: Boolean? = null,
    )

    private fun <T> executeJson(
        request: Request,
        serializer: kotlinx.serialization.KSerializer<T>,
    ): T {
        httpClient.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${raw.ifBlank { resp.message }}")
            }
            return json.decodeFromString(serializer, raw)
        }
    }

    private fun executeEmpty(request: Request) {
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                val raw = resp.body?.string().orEmpty()
                throw IOException("HTTP ${resp.code}: ${raw.ifBlank { resp.message }}")
            }
        }
    }
}
