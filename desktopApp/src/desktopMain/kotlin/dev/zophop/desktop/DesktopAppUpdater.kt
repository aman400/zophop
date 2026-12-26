package dev.zophop.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Properties
import java.util.concurrent.TimeUnit

data class DesktopReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val installerDownloadUrl: String?,
    val installerFileName: String?,
    val installerSizeBytes: Long,
)

sealed interface DesktopUpdateCheckResult {
    data class UpToDate(
        val currentVersion: String,
        val latestRelease: DesktopReleaseInfo,
    ) : DesktopUpdateCheckResult

    data class UpdateAvailable(
        val currentVersion: String,
        val latestRelease: DesktopReleaseInfo,
    ) : DesktopUpdateCheckResult
}

object DesktopAppUpdater {
    private const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/aman400/zophop/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/aman400/zophop/releases"
    private const val HTTP_TIMEOUT_SECONDS = 25L
    private const val HTTP_FORBIDDEN = 403
    private const val HTTP_TOO_MANY_REQUESTS = 429

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun currentVersion(): String {
        val resourceVersion =
            runCatching {
                DesktopAppUpdater::class.java.getResourceAsStream("/zophop-version.properties")?.use { stream ->
                    Properties().apply { load(stream) }.getProperty("version")?.trim()
                }
            }.getOrNull()
        return resourceVersion
            ?.takeIf { it.isNotBlank() }
            ?: System.getProperty("jpackage.app-version")?.trim()?.takeIf { it.isNotBlank() }
            ?: System.getProperty("zophop.app.version")?.trim()?.takeIf { it.isNotBlank() }
            ?: "0.0.0"
    }

    suspend fun checkForUpdate(
        currentVersion: String = currentVersion(),
        client: OkHttpClient = httpClient,
        apiUrl: String = LATEST_RELEASE_API_URL,
        osName: String = System.getProperty("os.name").orEmpty(),
        osArch: String = System.getProperty("os.arch").orEmpty(),
    ): Result<DesktopUpdateCheckResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request =
                    Request
                        .Builder()
                        .url(apiUrl)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "ZopHop-Desktop/$currentVersion")
                        .get()
                        .build()

                client.newCall(request).execute().use { response ->
                    if (response.code == HTTP_FORBIDDEN || response.code == HTTP_TOO_MANY_REQUESTS) {
                        throw IOException("GitHub API rate limit reached; try again later or open the Releases page")
                    }
                    if (!response.isSuccessful) {
                        throw IOException("GitHub API returned HTTP ${response.code}")
                    }
                    val body = response.body.string()
                    val release = parseLatestRelease(body, osName = osName, osArch = osArch)
                    if (isNewerVersion(release.versionName, currentVersion)) {
                        DesktopUpdateCheckResult.UpdateAvailable(currentVersion, release)
                    } else {
                        DesktopUpdateCheckResult.UpToDate(currentVersion, release)
                    }
                }
            }
        }

    internal fun parseLatestRelease(
        jsonBody: String,
        osName: String = System.getProperty("os.name").orEmpty(),
        osArch: String = System.getProperty("os.arch").orEmpty(),
    ): DesktopReleaseInfo {
        val obj = Json.parseToJsonElement(jsonBody).jsonObject
        val tagName = obj["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val versionName = normalizeVersion(tagName)
        val releaseName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { tagName }
        val releaseNotes = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val htmlUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { RELEASES_PAGE_URL }

        val assets = obj["assets"]?.jsonArray.orEmpty()
        val selected = selectInstallerAsset(assets, osName, osArch)
        return DesktopReleaseInfo(
            tagName = tagName,
            versionName = versionName,
            releaseName = releaseName,
            releaseNotes = releaseNotes,
            htmlUrl = htmlUrl,
            installerDownloadUrl = selected?.first,
            installerFileName = selected?.second,
            installerSizeBytes = selected?.third ?: 0L,
        )
    }

    internal fun installerExtensionForOs(osName: String): String? {
        val lower = osName.lowercase()
        return when {
            "mac" in lower || "darwin" in lower -> ".dmg"
            "win" in lower -> ".msi"
            "nux" in lower || "nix" in lower -> ".deb"
            else -> null
        }
    }

    private fun selectInstallerAsset(
        assets: List<JsonElement>,
        osName: String,
        osArch: String,
    ): Triple<String, String, Long>? {
        val ext = installerExtensionForOs(osName) ?: return null
        val candidates =
            assets.mapNotNull { element ->
                val asset = element.jsonObject
                val name = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                val url = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                if (!name.endsWith(ext, ignoreCase = true) || url.isBlank()) {
                    null
                } else {
                    Triple(url, name, asset["size"]?.jsonPrimitive?.longOrNull ?: 0L)
                }
            }
        if (candidates.size <= 1) return candidates.firstOrNull()
        val arch = osArch.lowercase()
        val isArm = "aarch64" in arch || "arm64" in arch
        val preferred =
            candidates.firstOrNull { (_, name, _) ->
                val lower = name.lowercase()
                if (isArm) {
                    "arm64" in lower || "aarch64" in lower
                } else {
                    "x86_64" in lower || "x64" in lower || "amd64" in lower || "intel" in lower
                }
            }
        return preferred ?: candidates.firstOrNull()
    }

    internal fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").trim()

    internal fun isNewerVersion(
        candidateVersion: String,
        currentVersion: String,
    ): Boolean {
        val candidate = parseSemVer(candidateVersion) ?: return false
        val current = parseSemVer(currentVersion) ?: return true
        val maxLen = maxOf(candidate.numbers.size, current.numbers.size)
        for (i in 0 until maxLen) {
            val c = candidate.numbers.getOrElse(i) { 0 }
            val cur = current.numbers.getOrElse(i) { 0 }
            if (c != cur) return c > cur
        }
        return candidate.preRelease.isEmpty() && current.preRelease.isNotEmpty()
    }

    private data class ParsedSemVer(
        val numbers: List<Int>,
        val preRelease: String,
    )

    private fun parseSemVer(raw: String): ParsedSemVer? {
        val normalized = normalizeVersion(raw).substringBefore('+')
        if (normalized.isBlank()) return null
        val core = normalized.substringBefore('-')
        val preRelease = normalized.substringAfter('-', missingDelimiterValue = "")
        val parts = core.split('.').map { it.toIntOrNull() ?: return null }
        if (parts.isEmpty()) return null
        return ParsedSemVer(numbers = parts, preRelease = preRelease)
    }
}
