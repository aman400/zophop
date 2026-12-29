package dev.zophop.plugin.immich

import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ImmichConnectionConfig(
    val credentialId: String,
    val name: String,
    val serverUrl: String,
    val apiKey: String,
)

data class ImmichUserInfo(
    val id: String,
    val email: String,
    val name: String,
)

data class ImmichAssetItem(
    val id: String,
    val type: String,
    val originalFileName: String,
    val originalMimeType: String,
    val fileCreatedAt: String,
    val duration: String = "",
    val width: Int = 0,
    val height: Int = 0,
) {
    val isVideo: Boolean
        get() = type.equals("VIDEO", ignoreCase = true)
}

data class ImmichBulkCheckItem(
    val id: String,
    val checksum: String,
)

data class ImmichBulkCheckResult(
    val id: String,
    val action: String,
    val reason: String,
    val assetId: String,
) {
    val isDuplicate: Boolean
        get() = action.equals("reject", ignoreCase = true) && reason.equals("duplicate", ignoreCase = true)
}

data class ImmichUploadResult(
    val assetId: String,
    val status: String,
)

enum class ImmichPushOutcome {
    SAVED,
    ALREADY_SAVED,
}

object ImmichUrlSecurity {
    fun normalizeAndValidate(
        rawUrl: String,
        allowDebugHttp: Boolean = false,
    ): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (scheme == "https") return trimmed
        if (scheme != "http") return null
        val isLocalhost = host == "localhost" || host == "127.0.0.1" || host == "::1"
        if (isLocalhost) return trimmed
        if (!allowDebugHttp) return null
        val isTailscale =
            host.endsWith(".ts.net") ||
                runCatching {
                    val parts = host.split(".")
                    parts.size == 4 &&
                        parts[0].toInt() == 100 &&
                        parts[1].toInt() in 64..127
                }.getOrDefault(false)
        return if (isTailscale) trimmed else null
    }
}

/**
 * Shared Immich REST API client used by both ZopHop workflow actions and chat media features
 * across Android and Desktop.
 */
object ImmichClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaTypeOrNull()

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun normalizeServerUrl(
        rawUrl: String,
        allowPrivateHttp: Boolean = true,
    ): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && !(allowPrivateHttp && scheme == "http")) return null
        if (uri.host.isNullOrBlank()) return null
        return trimmed
    }

    fun resolveConfigs(
        credentials: List<Credential>,
        allowPrivateHttp: Boolean = true,
    ): List<ImmichConnectionConfig> =
        credentials
            .filter { it.type.equals(CredentialType.IMMICH_AUTH, ignoreCase = true) }
            .mapNotNull { cred ->
                val url = normalizeServerUrl(cred.dataMap["serverUrl"].orEmpty(), allowPrivateHttp) ?: return@mapNotNull null
                val apiKey =
                    cred.dataMap["apiKey"]?.trim()?.takeIf { it.isNotBlank() }
                        ?: cred.dataMap["token"]?.trim()?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                ImmichConnectionConfig(
                    credentialId = cred.id,
                    name = cred.name.ifBlank { "Immich" },
                    serverUrl = url,
                    apiKey = apiKey,
                )
            }

    fun resolveConfig(
        credentials: List<Credential>,
        preferredCredentialId: String = "",
        allowPrivateHttp: Boolean = true,
    ): ImmichConnectionConfig? {
        val configs = resolveConfigs(credentials, allowPrivateHttp)
        if (configs.isEmpty()) return null
        val preferred = preferredCredentialId.trim()
        return if (preferred.isNotBlank()) {
            configs.firstOrNull { it.credentialId == preferred } ?: configs.first()
        } else {
            configs.first()
        }
    }

    fun verifyConnection(
        serverUrl: String,
        apiKey: String,
        httpClient: OkHttpClient = defaultClient,
    ): Result<ImmichUserInfo> =
        runCatching {
            val cleanUrl = serverUrl.trim().trimEnd('/')
            val req =
                Request
                    .Builder()
                    .url("$cleanUrl/api/users/me")
                    .addHeader("x-api-key", apiKey.trim())
                    .addHeader("Accept", "application/json")
                    .get()
                    .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Immich returned HTTP ${resp.code}")
                }
                val json = AppJson.parseToJsonElement(resp.body.string()).jsonObject
                ImmichUserInfo(
                    id = json.optString("id"),
                    email = json.optString("email"),
                    name = json.optString("name"),
                )
            }
        }

    fun listAssets(
        serverUrl: String,
        apiKey: String,
        page: Int = 1,
        size: Int = 60,
        query: String = "",
        type: String? = null,
        httpClient: OkHttpClient = defaultClient,
    ): Result<List<ImmichAssetItem>> =
        runCatching {
            val cleanUrl = serverUrl.trim().trimEnd('/')
            val trimmedQuery = query.trim()
            val endpoint =
                if (trimmedQuery.isNotBlank()) {
                    "$cleanUrl/api/search/smart"
                } else {
                    "$cleanUrl/api/search/metadata"
                }
            val bodyJson =
                buildJsonObject {
                    put("page", page.coerceAtLeast(1))
                    put("size", size.coerceIn(1, 100))
                    put("order", "desc")
                    if (trimmedQuery.isNotBlank()) {
                        put("query", trimmedQuery)
                    }
                    if (!type.isNullOrBlank()) {
                        put("type", type)
                    }
                }.toString()
            val req =
                Request
                    .Builder()
                    .url(endpoint)
                    .addHeader("x-api-key", apiKey.trim())
                    .addHeader("Accept", "application/json")
                    .post(bodyJson.toRequestBody(jsonMediaType))
                    .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Immich search failed (HTTP ${resp.code})")
                }
                val root = AppJson.parseToJsonElement(resp.body.string()).jsonObject
                val itemsArray = root["assets"]?.jsonObject?.get("items")?.jsonArray ?: JsonArray(emptyList())
                buildList {
                    for (elem in itemsArray) {
                        val obj = elem.jsonObject
                        val id = obj.optString("id").trim()
                        if (id.isBlank()) continue
                        val exif = obj["exifInfo"] as? JsonObject
                        add(
                            ImmichAssetItem(
                                id = id,
                                type = obj.optString("type", "IMAGE"),
                                originalFileName = obj.optString("originalFileName", "$id.jpg"),
                                originalMimeType = obj.optString("originalMimeType", ""),
                                fileCreatedAt = obj.optString("fileCreatedAt", ""),
                                duration = obj.optString("duration", ""),
                                width = exif?.get("exifImageWidth")?.jsonPrimitive?.intOrNull ?: 0,
                                height = exif?.get("exifImageHeight")?.jsonPrimitive?.intOrNull ?: 0,
                            ),
                        )
                    }
                }
            }
        }

    fun getThumbnailResult(
        serverUrl: String,
        apiKey: String,
        assetId: String,
        httpClient: OkHttpClient = defaultClient,
    ): Result<ByteArray> =
        runCatching {
            val cleanUrl = serverUrl.trim().trimEnd('/')
            val req =
                Request
                    .Builder()
                    .url("$cleanUrl/api/assets/$assetId/thumbnail?size=thumbnail")
                    .addHeader("x-api-key", apiKey.trim())
                    .addHeader("Accept", "image/*")
                    .get()
                    .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val hint =
                        when (resp.code) {
                            401 -> "Unauthorized (check API key)"
                            403 -> "Forbidden (ensure API key has asset.view permission)"
                            else -> resp.message.ifBlank { "Request failed" }
                        }
                    error("HTTP ${resp.code}: $hint")
                }
                val bytes = resp.body.bytes()
                if (bytes.isEmpty()) error("Empty thumbnail response")
                bytes
            }
        }

    fun getThumbnailBytes(
        serverUrl: String,
        apiKey: String,
        assetId: String,
        httpClient: OkHttpClient = defaultClient,
    ): ByteArray? = getThumbnailResult(serverUrl, apiKey, assetId, httpClient).getOrNull()

    fun downloadOriginal(
        serverUrl: String,
        apiKey: String,
        assetId: String,
        destFile: File,
        httpClient: OkHttpClient = defaultClient,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): Boolean =
        runCatching {
            val cleanUrl = serverUrl.trim().trimEnd('/')
            val req =
                Request
                    .Builder()
                    .url("$cleanUrl/api/assets/$assetId/original")
                    .addHeader("x-api-key", apiKey.trim())
                    .get()
                    .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching false
                val total = resp.body.contentLength()
                destFile.parentFile?.mkdirs()
                var downloaded = 0L
                var lastReportNs = 0L
                val buf = ByteArray(64 * 1024)
                resp.body.byteStream().use { input ->
                    destFile.outputStream().use { out ->
                        onProgress?.invoke(0L, total)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            downloaded += read
                            if (onProgress != null) {
                                val now = System.nanoTime()
                                if (now - lastReportNs >= 80_000_000L) {
                                    lastReportNs = now
                                    onProgress(downloaded, total)
                                }
                            }
                        }
                        onProgress?.invoke(downloaded, total)
                    }
                }
                destFile.exists() && destFile.length() > 0L
            }
        }.getOrDefault(false)

    fun checkBulkUpload(
        serverUrl: String,
        apiKey: String,
        items: List<ImmichBulkCheckItem>,
        httpClient: OkHttpClient = defaultClient,
    ): Result<List<ImmichBulkCheckResult>> =
        runCatching {
            if (items.isEmpty()) return@runCatching emptyList()
            val cleanUrl = serverUrl.trim().trimEnd('/')
            val bodyJson =
                buildJsonObject {
                    put(
                        "assets",
                        buildJsonArray {
                            items.forEach { item ->
                                add(
                                    buildJsonObject {
                                        put("id", item.id)
                                        put("checksum", item.checksum)
                                    },
                                )
                            }
                        },
                    )
                }.toString()
            val req =
                Request
                    .Builder()
                    .url("$cleanUrl/api/assets/bulk-upload-check")
                    .addHeader("x-api-key", apiKey.trim())
                    .addHeader("Accept", "application/json")
                    .post(bodyJson.toRequestBody(jsonMediaType))
                    .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Immich bulk-upload-check failed (HTTP ${resp.code})")
                }
                val root = AppJson.parseToJsonElement(resp.body.string()).jsonObject
                val arr = root["results"]?.jsonArray ?: JsonArray(emptyList())
                buildList {
                    for (elem in arr) {
                        val obj = elem.jsonObject
                        add(
                            ImmichBulkCheckResult(
                                id = obj.optString("id"),
                                action = obj.optString("action"),
                                reason = obj.optString("reason"),
                                assetId = obj.optString("assetId"),
                            ),
                        )
                    }
                }
            }
        }

    fun uploadAsset(
        serverUrl: String,
        apiKey: String,
        file: File,
        fileName: String,
        mimeType: String,
        deviceAssetId: String,
        deviceId: String = "ZopHop",
        createdAtMillis: Long = System.currentTimeMillis(),
        httpClient: OkHttpClient = defaultClient,
    ): Result<ImmichUploadResult> =
        runCatching {
            val cleanUrl = serverUrl.trim().trimEnd('/')
            val isoTime =
                DateTimeFormatter.ISO_INSTANT.format(
                    Instant.ofEpochMilli(createdAtMillis.coerceAtLeast(0L)).atOffset(ZoneOffset.UTC),
                )
            val resolvedMime = mimeType.ifBlank { "application/octet-stream" }.toMediaTypeOrNull()
            val multipartBody =
                MultipartBody
                    .Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("deviceAssetId", deviceAssetId)
                    .addFormDataPart("deviceId", deviceId)
                    .addFormDataPart("fileCreatedAt", isoTime)
                    .addFormDataPart("fileModifiedAt", isoTime)
                    .addFormDataPart("isFavorite", "false")
                    .addFormDataPart("assetData", fileName.ifBlank { file.name }, file.asRequestBody(resolvedMime))
                    .build()
            val req =
                Request
                    .Builder()
                    .url("$cleanUrl/api/assets")
                    .addHeader("x-api-key", apiKey.trim())
                    .addHeader("Accept", "application/json")
                    .post(multipartBody)
                    .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Immich upload failed (HTTP ${resp.code})")
                }
                val json = AppJson.parseToJsonElement(resp.body.string()).jsonObject
                ImmichUploadResult(
                    assetId = json.optString("id"),
                    status = json.optString("status", "created"),
                )
            }
        }

    suspend fun pushFileToImmich(
        config: ImmichConnectionConfig,
        file: File,
        mediaId: String,
        fileName: String,
        mimeType: String,
        deviceId: String = "ZopHop",
        createdAtMillis: Long = System.currentTimeMillis(),
        httpClient: OkHttpClient = defaultClient,
    ): Result<ImmichPushOutcome> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!file.exists() || !file.isFile || file.length() <= 0L) {
                    error("Media file unavailable locally")
                }
                val idKey = mediaId.ifBlank { file.name }
                val sha1 = computeSha1Hex(file) ?: error("Failed to hash media file")
                val bulkCheck =
                    checkBulkUpload(
                        serverUrl = config.serverUrl,
                        apiKey = config.apiKey,
                        items = listOf(ImmichBulkCheckItem(idKey, sha1)),
                        httpClient = httpClient,
                    ).getOrNull()?.firstOrNull()
                if (bulkCheck != null && bulkCheck.isDuplicate) {
                    return@runCatching ImmichPushOutcome.ALREADY_SAVED
                }
                uploadAsset(
                    serverUrl = config.serverUrl,
                    apiKey = config.apiKey,
                    file = file,
                    fileName = fileName.ifBlank { file.name },
                    mimeType = mimeType,
                    deviceAssetId = "zophop_$idKey",
                    deviceId = deviceId,
                    createdAtMillis = createdAtMillis,
                    httpClient = httpClient,
                ).getOrThrow()
                ImmichPushOutcome.SAVED
            }
        }

    fun computeSha1Hex(file: File): String? =
        runCatching {
            val digest = MessageDigest.getInstance("SHA-1")
            val buf = ByteArray(64 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()

    inline fun computeSha1HexFrom(writeToStream: (OutputStream) -> Boolean): String? {
        val digest = MessageDigest.getInstance("SHA-1")
        val digestStream =
            object : OutputStream() {
                override fun write(b: Int) {
                    digest.update(b.toByte())
                }

                override fun write(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ) {
                    digest.update(b, off, len)
                }
            }
        if (!writeToStream(digestStream)) return null
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun formatDuration(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed.equals("null", ignoreCase = true)) return ""
        val totalSeconds = parseDurationSeconds(trimmed) ?: return ""
        if (totalSeconds <= 0L) return ""
        val h = totalSeconds / 3600L
        val m = (totalSeconds % 3600L) / 60L
        val s = totalSeconds % 60L
        return if (h > 0L) {
            "%d:%02d:%02d".format(Locale.US, h, m, s)
        } else {
            "%d:%02d".format(Locale.US, m, s)
        }
    }

    private fun parseDurationSeconds(value: String): Long? {
        val numericMs = value.toDoubleOrNull()
        if (numericMs != null && numericMs.isFinite()) {
            return if (numericMs <= 0.0) 0L else maxOf(1L, kotlin.math.round(numericMs / 1000.0).toLong())
        }
        if (value.contains(':')) {
            val withoutMillis = value.substringBefore('.')
            val parts = withoutMillis.split(':')
            val frac = value.substringAfter('.', "").let { if (it.isNotEmpty()) ("0.$it".toDoubleOrNull() ?: 0.0) else 0.0 }
            val wholeSeconds =
                when (parts.size) {
                    3 -> {
                        val h = parts[0].toLongOrNull() ?: return null
                        val m = parts[1].toLongOrNull() ?: return null
                        val s = parts[2].toLongOrNull() ?: return null
                        h * 3600L + m * 60L + s
                    }
                    2 -> {
                        val m = parts[0].toLongOrNull() ?: return null
                        val s = parts[1].toLongOrNull() ?: return null
                        m * 60L + s
                    }
                    else -> return null
                }
            val exact = wholeSeconds + frac
            return if (exact <= 0.0) 0L else maxOf(1L, kotlin.math.round(exact).toLong())
        }
        if (value.startsWith("P", ignoreCase = true)) {
            val seconds =
                runCatching {
                    val d = java.time.Duration.parse(value)
                    d.seconds + d.nano / 1_000_000_000.0
                }.getOrNull() ?: return null
            return if (seconds <= 0.0) 0L else maxOf(1L, kotlin.math.round(seconds).toLong())
        }
        return null
    }

    private fun JsonObject.optString(
        key: String,
        default: String = "",
    ): String = this[key]?.jsonPrimitive?.contentOrNull ?: default
}
