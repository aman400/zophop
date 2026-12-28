package dev.zophop.worker.blob

import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.CredentialType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object BlobServerCapabilities {
    private const val CACHE_TTL_MS = 60_000L
    private const val ZERO_UUID = "00000000-0000-0000-0000-000000000000"

    private data class CachedCapability(
        val supported: Boolean,
        val checkedAtMs: Long,
    )

    private val cache = ConcurrentHashMap<String, CachedCapability>()

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    suspend fun isBlobSupported(
        credentialRepository: CredentialRepository,
        rawServerUrl: String,
        forceRefresh: Boolean = false,
    ): Boolean {
        val safeUrl = BlobUrlSecurity.normalizeAndValidate(rawServerUrl) ?: return false
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = cache[safeUrl]
            if (cached != null && now - cached.checkedAtMs < CACHE_TTL_MS) {
                return cached.supported
            }
        }

        val authToken =
            credentialRepository
                .getAllCredentials()
                .firstOrNull { cred ->
                    val serverUrl = cred.dataMap["serverUrl"].orEmpty().trim().trimEnd('/')
                    cred.type == CredentialType.BLOB_AUTH &&
                        serverUrl.isNotBlank() &&
                        safeUrl.startsWith(serverUrl, ignoreCase = true)
                }?.dataMap?.get("token")?.trim()?.takeIf { it.isNotBlank() }

        val supported =
            withContext(Dispatchers.IO) {
                probeCapabilitiesEndpoint(safeUrl, authToken)
                    ?: probeLegacyBlobEndpoint(safeUrl, authToken)
                    ?: false
            }

        cache[safeUrl] = CachedCapability(supported = supported, checkedAtMs = System.currentTimeMillis())
        return supported
    }

    fun clearCache() {
        cache.clear()
    }

    private fun probeCapabilitiesEndpoint(
        serverUrl: String,
        authToken: String?,
    ): Boolean? {
        val reqBuilder = Request.Builder().url("$serverUrl/blob/v1/capabilities").get()
        if (!authToken.isNullOrBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer $authToken")
        }
        return runCatching {
            probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                when {
                    resp.isSuccessful -> {
                        val json = JSONObject(resp.body.string())
                        json.optBoolean("blob_enabled", false)
                    }
                    resp.code == 404 || resp.code == 501 -> null
                    else -> false
                }
            }
        }.getOrNull()
    }

    private fun probeLegacyBlobEndpoint(
        serverUrl: String,
        authToken: String?,
    ): Boolean? {
        val reqBuilder = Request.Builder().url("$serverUrl/upload/status/$ZERO_UUID").get()
        if (!authToken.isNullOrBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer $authToken")
        }
        return runCatching {
            probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                when (resp.code) {
                    200, 401, 403 -> true
                    404 -> false
                    else -> false
                }
            }
        }.getOrNull()
    }
}
