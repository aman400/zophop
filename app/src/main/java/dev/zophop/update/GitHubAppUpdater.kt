package dev.zophop.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import dev.zophop.plugin.api.SharedHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long,
    val selectedAbi: String? = null,
)

sealed interface AppUpdateCheckResult {
    data class UpToDate(
        val currentVersion: String,
        val latestRelease: AppReleaseInfo,
    ) : AppUpdateCheckResult

    data class UpdateAvailable(
        val currentVersion: String,
        val latestRelease: AppReleaseInfo,
    ) : AppUpdateCheckResult
}

object GitHubAppUpdater {
    private const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/aman400/zophop/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/aman400/zophop/releases"
    private const val HTTP_TIMEOUT_SECONDS = 25L
    private const val DOWNLOAD_BUFFER_SIZE = 16 * 1024

    private val httpClient: OkHttpClient by lazy {
        SharedHttpClient.newBuilder()
            .connectTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun checkForUpdate(
        currentVersion: String,
        client: OkHttpClient = httpClient,
        apiUrl: String = LATEST_RELEASE_API_URL,
        supportedAbis: List<String> = defaultSupportedAbis(),
    ): Result<AppUpdateCheckResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request =
                    Request.Builder()
                        .url(apiUrl)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "ZopHop-Android/$currentVersion")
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
                    val release = parseLatestRelease(body, supportedAbis = supportedAbis)
                    if (isNewerVersion(release.versionName, currentVersion)) {
                        AppUpdateCheckResult.UpdateAvailable(currentVersion, release)
                    } else {
                        AppUpdateCheckResult.UpToDate(currentVersion, release)
                    }
                }
            }
        }

    internal fun parseLatestRelease(
        jsonBody: String,
        supportedAbis: List<String> = defaultSupportedAbis(),
    ): AppReleaseInfo {
        val obj = Json.parseToJsonElement(jsonBody).jsonObject
        val tagName = obj["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val versionName = normalizeVersion(tagName)
        val releaseName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { tagName }
        val releaseNotes = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val htmlUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { RELEASES_PAGE_URL }

        val assets = obj["assets"]?.jsonArray.orEmpty()
        val selectedAsset = selectAppApkAsset(assets, supportedAbis)
        val apkUrl = selectedAsset?.downloadUrl
        val apkName = selectedAsset?.name
        val apkSize = selectedAsset?.sizeBytes ?: 0L

        return AppReleaseInfo(
            tagName = tagName,
            versionName = versionName,
            releaseName = releaseName,
            releaseNotes = releaseNotes,
            htmlUrl = htmlUrl,
            apkDownloadUrl = apkUrl,
            apkFileName = apkName,
            apkSizeBytes = apkSize,
            selectedAbi = selectedAsset?.abi,
        )
    }

    private data class ApkAssetCandidate(
        val name: String,
        val downloadUrl: String,
        val sizeBytes: Long,
        val abi: String?,
        val abiPriority: Int,
        val namePriority: Int,
    )

    private fun selectAppApkAsset(
        assets: List<kotlinx.serialization.json.JsonElement>,
        supportedAbis: List<String>,
    ): ApkAssetCandidate? {
        val candidates =
            assets.mapNotNull { element ->
                val asset = element.jsonObject
                val name = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                val downloadUrl = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                if (!name.endsWith(".apk", ignoreCase = true) || downloadUrl.isBlank()) {
                    return@mapNotNull null
                }
                val lower = name.lowercase()
                val isExcludedApk =
                    lower.contains("plugin") ||
                        lower.contains("smtp") ||
                        lower.contains("telegram") ||
                        lower.contains("-debug")
                if (isExcludedApk) {
                    return@mapNotNull null
                }
                val assetAbi = detectAbiFromFileName(lower)
                val abiPriority =
                    if (assetAbi != null) {
                        val rank = supportedAbis.indexOfFirst { it.equals(assetAbi, ignoreCase = true) }
                        if (rank < 0) return@mapNotNull null
                        rank
                    } else {
                        UNIVERSAL_ABI_PRIORITY
                    }
                val namePriority =
                    when {
                        lower.startsWith("zophop-") -> 0
                        lower.startsWith("zophop") -> 1
                        else -> 2
                    }
                ApkAssetCandidate(
                    name = name,
                    downloadUrl = downloadUrl,
                    sizeBytes = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                    abi = assetAbi,
                    abiPriority = abiPriority,
                    namePriority = namePriority,
                )
            }
        return candidates.minWithOrNull(compareBy<ApkAssetCandidate> { it.abiPriority }.thenBy { it.namePriority })
    }

    internal fun detectAbiFromFileName(lowerFileName: String): String? =
        KNOWN_ABIS.firstOrNull { abi ->
            lowerFileName.contains("-$abi") || lowerFileName.contains("_$abi")
        }

    private fun defaultSupportedAbis(): List<String> =
        Build.SUPPORTED_ABIS?.toList().orEmpty()

    private const val UNIVERSAL_ABI_PRIORITY = 100
    private val KNOWN_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    internal fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").trim()

    internal fun isNewerVersion(
        remoteVersion: String,
        currentVersion: String,
    ): Boolean {
        val remoteParts = parseNumericVersionParts(remoteVersion)
        val currentParts = parseNumericVersionParts(currentVersion)
        if (remoteParts.isEmpty() || currentParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        var result = false
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) {
                result = r > c
                break
            }
        }
        return result
    }

    private fun parseNumericVersionParts(version: String): List<Int> {
        val core = normalizeVersion(version).substringBefore('-').substringBefore('+')
        if (core.isBlank()) return emptyList()
        return core.split('.').mapNotNull { it.trim().toIntOrNull() }
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        fileName: String,
        onProgress: (Float) -> Unit,
    ): Result<File> =
        withContext(Dispatchers.IO) {
            val updatesDir = File(context.cacheDir, "app_updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old ->
                if (!old.delete()) {
                    old.deleteOnExit()
                }
            }
            val safeName =
                fileName
                    .replace(SAFE_APK_FILENAME_REGEX, "_")
                    .ifBlank { "zophop-update.apk" }
            val outFile = File(updatesDir, safeName)
            try {
                val request =
                    Request.Builder()
                        .url(downloadUrl)
                        .header("Accept", "application/octet-stream")
                        .get()
                        .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Download failed: HTTP ${response.code}")
                    }
                    val body = response.body
                    val totalBytes = body.contentLength()
                    var downloaded = 0L
                    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                    body.byteStream().use { input ->
                        outFile.outputStream().use { output ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (totalBytes > 0L) {
                                    onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                                }
                            }
                        }
                    }
                }
                if (!outFile.exists() || outFile.length() == 0L) {
                    throw IOException("Downloaded APK is empty")
                }
                if (!verifyApkMatchesInstalledApp(context, outFile)) {
                    throw SecurityException("Downloaded APK does not match installed ZopHop app package or signature")
                }
                Result.success(outFile)
            } catch (e: kotlinx.coroutines.CancellationException) {
                outFile.delete()
                throw e
            } catch (e: IOException) {
                outFile.delete()
                Result.failure(e)
            } catch (e: SecurityException) {
                outFile.delete()
                Result.failure(e)
            }
        }

    @Suppress("DEPRECATION")
    private fun verifyApkMatchesInstalledApp(
        context: Context,
        apkFile: File,
    ): Boolean {
        val pm = context.packageManager
        val installedDigests =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                pkgInfo.signingInfo?.apkContentsSigners?.map(::sha256Hex).orEmpty().toSet()
            } else {
                val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                pkgInfo.signatures?.map(::sha256Hex).orEmpty().toSet()
            }
        val archiveInfo =
            if (installedDigests.isEmpty()) {
                null
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNATURES)
            }
        val archiveDigests =
            if (archiveInfo == null || archiveInfo.packageName != context.packageName) {
                emptySet()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.signingInfo?.apkContentsSigners?.map(::sha256Hex).orEmpty().toSet()
            } else {
                archiveInfo.signatures?.map(::sha256Hex).orEmpty().toSet()
            }
        return archiveDigests.any { it in installedDigests }
    }

    private fun sha256Hex(signature: android.content.pm.Signature): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        val intent =
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri(),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        context.startActivity(intent)
    }

    fun launchApkInstaller(
        context: Context,
        apkFile: File,
    ) {
        val uri =
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
        val intent =
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        context.startActivity(intent)
    }

    private val SAFE_APK_FILENAME_REGEX = Regex("[^a-zA-Z0-9._-]")
    private const val HTTP_FORBIDDEN = 403
    private const val HTTP_TOO_MANY_REQUESTS = 429
}
