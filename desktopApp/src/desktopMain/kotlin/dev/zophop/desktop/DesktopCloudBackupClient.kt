package dev.zophop.desktop

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.SharedHttpClient
import dev.zophop.plugin.api.UrlSecurityValidator
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class DesktopCloudBackupClient(
    private val http: OkHttpClient =
        SharedHttpClient.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .writeTimeout(5, TimeUnit.MINUTES)
            .build(),
    private val allowInsecurePrivateHttp: () -> Boolean = { false },
) {
    private val json get() = AppJson
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val octetType = "application/octet-stream".toMediaType()

    fun normalizeServerUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        val allowPrivate = allowInsecurePrivateHttp()
        require(UrlSecurityValidator.isValidUrl(trimmed, allowPrivate)) {
            if (allowPrivate) {
                "Server URL must use https:// (http:// is only allowed for localhost/loopback or private/Tailscale hosts)"
            } else {
                "Server URL must use https:// (http:// is only allowed for localhost/loopback; enable \"Allow Private/Local HTTP (Self-Hosted)\" in Settings for private/Tailscale hosts)"
            }
        }
        return trimmed
    }

    fun verifyServerInfo(serverUrl: String, userToken: String): DesktopCloudServerInfo {
        val base = normalizeServerUrl(serverUrl)
        val req = Request.Builder().url("$base/backup/v1/server-info").header("X-Server-Token", userToken).get().build()
        return execJson(req, DesktopCloudServerInfo.serializer())
    }

    fun passwordLogin(serverUrl: String, userToken: String, password: String): DesktopCloudAuthResponse {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"password":${json.encodeToString(password)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/auth/password").header("X-Server-Token", userToken).post(body).build()
        return execJson(req, DesktopCloudAuthResponse.serializer())
    }

    fun recoverEmailBegin(serverUrl: String, userToken: String, handle: String) {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"handle":${json.encodeToString(handle)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/auth/recover/email/begin").header("X-Server-Token", userToken).post(body).build()
        execEmpty(req)
    }

    fun recoverEmailFinish(serverUrl: String, userToken: String, handle: String, code: String): DesktopCloudAuthResponse {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"handle":${json.encodeToString(handle)},"code":${json.encodeToString(code)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/auth/recover/email/finish").header("X-Server-Token", userToken).post(body).build()
        return execJson(req, DesktopCloudAuthResponse.serializer())
    }

    fun sendDeviceHeartbeat(serverUrl: String, userToken: String, deviceId: String, deviceName: String, platform: String) {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"device_id":${json.encodeToString(deviceId)},"device_name":${json.encodeToString(deviceName)},"platform":${json.encodeToString(platform)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/devices/heartbeat").header("X-Server-Token", userToken).put(body).build()
        execEmpty(req)
    }

    fun getEnvelope(serverUrl: String, sessionToken: String): DesktopCloudEnvelopeResponse? {
        val base = normalizeServerUrl(serverUrl)
        val req = Request.Builder().url("$base/backup/v1/envelope").header("Authorization", "Bearer $sessionToken").get().build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 404) return null
            val raw = resp.body.string()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: $raw")
            return json.decodeFromString(DesktopCloudEnvelopeResponse.serializer(), raw)
        }
    }

    fun putEnvelope(
        serverUrl: String,
        sessionToken: String,
        version: Int,
        envelopeJson: String,
        keyMode: String = DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
        serverBrkBase64: String? = null,
    ): DesktopCloudEnvelopeResponse {
        val base = normalizeServerUrl(serverUrl)
        val brkPart =
            if (!serverBrkBase64.isNullOrBlank()) {
                ""","server_brk_base64":${json.encodeToString(serverBrkBase64)}"""
            } else {
                ""
            }
        val body =
            """{"version":$version,"key_mode":${json.encodeToString(keyMode)},"envelope_json":${json.encodeToString(envelopeJson)}$brkPart}"""
                .toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/envelope").header("Authorization", "Bearer $sessionToken").put(body).build()
        return execJson(req, DesktopCloudEnvelopeResponse.serializer())
    }

    fun presignPut(serverUrl: String, sessionToken: String, items: List<DesktopPresignPutItem>): DesktopPresignPutResponse {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"objects":${json.encodeToString(items)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/objects/presign-put").header("Authorization", "Bearer $sessionToken").post(body).build()
        return execJson(req, DesktopPresignPutResponse.serializer())
    }

    fun presignGet(serverUrl: String, sessionToken: String, keys: List<String>): DesktopPresignGetResponse {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"keys":${json.encodeToString(keys)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/objects/presign-get").header("Authorization", "Bearer $sessionToken").post(body).build()
        return execJson(req, DesktopPresignGetResponse.serializer())
    }

    internal fun resolveTargetUrl(serverUrl: String, target: DesktopPresignedTarget): String {
        val base = normalizeServerUrl(serverUrl)
        return if (target.useRawPath) {
            val rel = target.url
            require(rel.startsWith("/") && !rel.startsWith("//") && !rel.contains("@") && !rel.contains("://")) {
                "Invalid raw upload/download path"
            }
            "$base$rel"
        } else {
            val allowPrivate = allowInsecurePrivateHttp()
            require(UrlSecurityValidator.isValidUrl(target.url, allowPrivate)) {
                if (allowPrivate) {
                    "Presigned target URL must use https:// (http:// only for localhost/loopback or private/Tailscale hosts)"
                } else {
                    "Presigned target URL must use https:// (http:// only for localhost/loopback; enable \"Allow Private/Local HTTP (Self-Hosted)\" in Settings for private/Tailscale hosts)"
                }
            }
            target.url
        }
    }

    fun uploadBytes(serverUrl: String, sessionToken: String, target: DesktopPresignedTarget, bytes: ByteArray) {
        val url = resolveTargetUrl(serverUrl, target)
        val builder = Request.Builder().url(url).put(bytes.toRequestBody(octetType))
        if (target.useRawPath) builder.header("Authorization", "Bearer $sessionToken")
        execEmpty(builder.build())
    }

    fun downloadBytes(serverUrl: String, sessionToken: String, target: DesktopPresignedTarget): ByteArray {
        val url = resolveTargetUrl(serverUrl, target)
        val builder = Request.Builder().url(url).get()
        if (target.useRawPath) builder.header("Authorization", "Bearer $sessionToken")
        http.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: ${resp.message}")
            return resp.body.bytes()
        }
    }

    fun commitSnapshot(
        serverUrl: String,
        sessionToken: String,
        manifestKey: String,
        payloadKey: String,
        chatBytes: Long,
        messageCount: Int,
    ): DesktopSnapshotRecord =
        commitSnapshotObjects(
            serverUrl = serverUrl,
            sessionToken = sessionToken,
            kind = "chats",
            manifestKey = manifestKey,
            objects =
                listOf(
                    DesktopCommitObjectInput(manifestKey, "manifest", 0L),
                    DesktopCommitObjectInput(payloadKey, "chats", chatBytes),
                ),
            chatBytes = chatBytes,
            mediaBytes = 0L,
            messageCount = messageCount,
            mediaCount = 0,
        )

    internal fun commitSnapshotObjects(
        serverUrl: String,
        sessionToken: String,
        kind: String,
        manifestKey: String,
        objects: List<DesktopCommitObjectInput>,
        chatBytes: Long,
        mediaBytes: Long,
        messageCount: Int,
        mediaCount: Int,
        workflowsCount: Int = 0,
        credentialsCount: Int = 0,
        preconditionsCount: Int = 0,
    ): DesktopSnapshotRecord {
        val base = normalizeServerUrl(serverUrl)
        val objsJson = json.encodeToString(objects)
        val body =
            """{"kind":${json.encodeToString(kind)},"manifest_object_key":${json.encodeToString(manifestKey)},"objects":$objsJson,"chat_bytes":$chatBytes,"media_bytes":$mediaBytes,"message_count":$messageCount,"media_count":$mediaCount,"workflows_count":$workflowsCount,"credentials_count":$credentialsCount,"preconditions_count":$preconditionsCount}"""
        val req = Request.Builder().url("$base/backup/v1/snapshots/commit").header("Authorization", "Bearer $sessionToken").post(body.toRequestBody(jsonType)).build()
        return execJson(req, DesktopSnapshotRecord.serializer())
    }

    fun listSnapshots(serverUrl: String, sessionToken: String): List<DesktopSnapshotRecord> {
        val base = normalizeServerUrl(serverUrl)
        val req = Request.Builder().url("$base/backup/v1/snapshots").header("Authorization", "Bearer $sessionToken").get().build()
        return execJson(req, SnapshotsWrapper.serializer()).snapshots.orEmpty()
    }

    fun listSnapshotsPage(
        serverUrl: String,
        sessionToken: String,
        page: Int = 1,
        pageSize: Int = 8,
    ): DesktopSnapshotPage {
        val safePage = page.coerceAtLeast(1)
        val safePageSize = pageSize.coerceIn(1, 100)
        val base = normalizeServerUrl(serverUrl)
        val req =
            Request.Builder()
                .url("$base/backup/v1/snapshots?page=$safePage&page_size=$safePageSize")
                .header("Authorization", "Bearer $sessionToken")
                .get()
                .build()
        val resp = execJson(req, SnapshotsWrapper.serializer())
        val items = resp.snapshots.orEmpty()
        return if (resp.total != null && resp.totalPages != null) {
            DesktopSnapshotPage(
                snapshots = items,
                total = resp.total,
                page = (resp.page ?: safePage).coerceAtLeast(1),
                pageSize = (resp.pageSize ?: safePageSize).coerceAtLeast(1),
                totalPages = resp.totalPages.coerceAtLeast(1),
                hasMore = resp.hasMore ?: ((resp.page ?: safePage) < resp.totalPages),
            )
        } else {
            val sorted = items.sortedWith(compareByDescending<DesktopSnapshotRecord> { it.createdAt }.thenByDescending { it.id })
            val total = sorted.size
            val totalPages = ((total + safePageSize - 1) / safePageSize).coerceAtLeast(1)
            val clampedPage = safePage.coerceAtMost(totalPages)
            val start = (clampedPage - 1) * safePageSize
            val end = (start + safePageSize).coerceAtMost(total)
            DesktopSnapshotPage(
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
        val req = Request.Builder().url("$base/backup/v1/snapshots/$encodedId").header("Authorization", "Bearer $sessionToken").delete().build()
        execEmpty(req)
    }

    fun getUsage(serverUrl: String, sessionToken: String): DesktopUsageResponse {
        val base = normalizeServerUrl(serverUrl)
        val req = Request.Builder().url("$base/backup/v1/usage").header("Authorization", "Bearer $sessionToken").get().build()
        return execJson(req, DesktopUsageResponse.serializer())
    }

    @Serializable
    private data class SnapshotsWrapper(
        @SerialName("snapshots") val snapshots: List<DesktopSnapshotRecord>? = emptyList(),
        @SerialName("total") val total: Int? = null,
        @SerialName("page") val page: Int? = null,
        @SerialName("page_size") val pageSize: Int? = null,
        @SerialName("total_pages") val totalPages: Int? = null,
        @SerialName("has_more") val hasMore: Boolean? = null,
    )

    private fun <T> execJson(req: Request, serializer: kotlinx.serialization.KSerializer<T>): T {
        http.newCall(req).execute().use { resp ->
            val raw = resp.body.string()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: ${raw.ifBlank { resp.message }}")
            return json.decodeFromString(serializer, raw)
        }
    }

    private fun execEmpty(req: Request) {
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: ${resp.body.string().ifBlank { resp.message }}")
        }
    }
}
