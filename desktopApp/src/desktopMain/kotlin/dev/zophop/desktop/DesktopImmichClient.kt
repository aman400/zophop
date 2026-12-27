package dev.zophop.desktop

import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

internal data class DesktopImmichConnectionConfig(
    val credentialId: String,
    val name: String,
    val serverUrl: String,
    val apiKey: String,
)

internal data class DesktopImmichUserInfo(
    val id: String,
    val email: String,
    val name: String,
)

internal data class DesktopImmichAssetItem(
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
        get() =
            type.equals("VIDEO", ignoreCase = true) ||
                originalMimeType.startsWith("video/", ignoreCase = true)
}

internal object DesktopImmichClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaTypeOrNull()

    private val client: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.MINUTES)
            .build()
    }

    fun normalizeServerUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        val parsed = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (parsed.host.isNullOrBlank()) return null
        return trimmed
    }

    fun resolveConfigs(credentials: List<Credential>): List<DesktopImmichConnectionConfig> =
        credentials
            .filter { it.type.equals(CredentialType.IMMICH_AUTH, ignoreCase = true) }
            .mapNotNull { cred ->
                val serverUrl = normalizeServerUrl(cred.dataMap["serverUrl"].orEmpty()) ?: return@mapNotNull null
                val apiKey =
                    cred.dataMap["apiKey"]?.trim()?.takeIf { it.isNotBlank() }
                        ?: cred.dataMap["token"]?.trim()?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                DesktopImmichConnectionConfig(
                    credentialId = cred.id,
                    name = cred.name.ifBlank { "Immich" },
                    serverUrl = serverUrl,
                    apiKey = apiKey,
                )
            }

    fun resolveConfig(
        credentials: List<Credential>,
        preferredCredentialId: String = "",
    ): DesktopImmichConnectionConfig? {
        val configs = resolveConfigs(credentials)
        return preferredCredentialId
            .trim()
            .takeIf { it.isNotBlank() }
            ?.let { id -> configs.firstOrNull { it.credentialId == id } }
            ?: configs.firstOrNull()
    }

    fun verifyConnection(
        serverUrl: String,
        apiKey: String,
        httpClient: OkHttpClient = client,
    ): Result<DesktopImmichUserInfo> =
        runCatching {
            val cleanUrl = serverUrl.trim().trimEnd('/')
            val request =
                Request
                    .Builder()
                    .url("$cleanUrl/api/users/me")
                    .header("x-api-key", apiKey.trim())
                    .header("Accept", "application/json")
                    .get()
                    .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    error("HTTP ${response.code}: ${body.take(160).ifBlank { response.message }}")
                }
                val json = AppJson.parseToJsonElement(body).jsonObject
                DesktopImmichUserInfo(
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
        httpClient: OkHttpClient = client,
    ): Result<List<DesktopImmichAssetItem>> =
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
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("x-api-key", apiKey.trim())
                    .header("Accept", "application/json")
                    .post(bodyJson.toRequestBody(jsonMediaType))
                    .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Immich search failed (HTTP ${response.code})")
                }
                val root = AppJson.parseToJsonElement(response.body.string()).jsonObject
                val itemsArray = root["assets"]?.jsonObject?.get("items")?.jsonArray ?: JsonArray(emptyList())
                buildList {
                    for (elem in itemsArray) {
                        val obj = elem.jsonObject
                        val id = obj.optString("id").trim()
                        if (id.isBlank()) continue
                        val exif = obj["exifInfo"] as? JsonObject
                        val assetType = obj.optString("type", "IMAGE")
                        val fallbackExt = if (assetType.equals("VIDEO", ignoreCase = true)) "mp4" else "jpg"
                        add(
                            DesktopImmichAssetItem(
                                id = id,
                                type = assetType,
                                originalFileName = obj.optString("originalFileName", "$id.$fallbackExt"),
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
        httpClient: OkHttpClient = client,
    ): Result<ByteArray> =
        runCatching {
            val cleanUrl = serverUrl.trim().trimEnd('/')
            val request =
                Request
                    .Builder()
                    .url("$cleanUrl/api/assets/$assetId/thumbnail?size=thumbnail")
                    .header("x-api-key", apiKey.trim())
                    .header("Accept", "image/*")
                    .get()
                    .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val hint =
                        when (response.code) {
                            401 -> "Unauthorized (check API key)"
                            403 -> "Forbidden (ensure API key has asset.view permission)"
                            else -> response.message.ifBlank { "Request failed" }
                        }
                    error("HTTP ${response.code}: $hint")
                }
                val bytes = response.body.bytes()
                if (bytes.isEmpty()) error("Empty thumbnail response")
                bytes
            }
        }

    fun getThumbnailBytes(
        serverUrl: String,
        apiKey: String,
        assetId: String,
        httpClient: OkHttpClient = client,
    ): ByteArray? = getThumbnailResult(serverUrl, apiKey, assetId, httpClient).getOrNull()

    fun downloadOriginal(
        serverUrl: String,
        apiKey: String,
        assetId: String,
        destFile: File,
        httpClient: OkHttpClient = client,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): Boolean =
        runCatching {
            val cleanUrl = serverUrl.trim().trimEnd('/')
            val request =
                Request
                    .Builder()
                    .url("$cleanUrl/api/assets/$assetId/original")
                    .header("x-api-key", apiKey.trim())
                    .get()
                    .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching false
                val total = response.body.contentLength()
                destFile.parentFile?.mkdirs()
                var downloaded = 0L
                var lastReportNs = 0L
                val buf = ByteArray(64 * 1024)
                response.body.byteStream().use { input ->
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

    fun formatDuration(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed.equals("null", ignoreCase = true)) return ""
        val totalSeconds = parseDurationSeconds(trimmed) ?: return ""
        if (totalSeconds <= 0L) return ""
        val h = totalSeconds / 3600L
        val m = (totalSeconds % 3600L) / 60L
        val s = totalSeconds % 60L
        return if (h > 0L) {
            "%d:%02d:%02d".format(java.util.Locale.US, h, m, s)
        } else {
            "%d:%02d".format(java.util.Locale.US, m, s)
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
