package dev.zophop.plugin.ntfy

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Process
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.INodePluginService
import dev.zophop.plugin.api.NodePluginManifest
import dev.zophop.plugin.api.UrlSecurityValidator
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class NtfyNodePluginService : Service() {
    private fun isInsecureHttpAllowed(): Boolean =
        runCatching {
            dev.zophop.data.EncryptedSettingsRepository(this).getSettings().allowInsecureHttp
        }.getOrDefault(false)

    private val okHttpClient =
        OkHttpClient
            .Builder()
            .dns(UrlSecurityValidator.createSsrfDns { isInsecureHttpAllowed() })
            .addNetworkInterceptor(UrlSecurityValidator.createSsrfNetworkInterceptor { isInsecureHttpAllowed() })
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

    private val binder =
        object : INodePluginService.Stub() {
            override fun getPluginApiVersion(): Int {
                if (!isTrustedCaller()) throw SecurityException("Unauthorized caller")
                return 1
            }

            override fun getManifests(): List<NodePluginManifest> {
                if (!isTrustedCaller()) throw SecurityException("Unauthorized caller")
                return NtfyPluginModule.getManifests()
            }

            override fun executeNode(
                nodeId: String,
                configJson: String,
                inputContextJson: String,
            ): String {
                if (!isTrustedCaller()) {
                    return fail("Unauthorized caller")
                }
                val params = parseNtfyServiceParams(configJson, inputContextJson)
                if (params.serverUrl.isBlank()) {
                    return fail("ntfy serverUrl is empty")
                }
                return dispatchNtfyRequest(params)
            }

            private fun dispatchNtfyRequest(params: NtfyServiceParams): String {
                val targetUrl =
                    if (params.topic.isNotBlank()) {
                        "${params.serverUrl}/${params.topic}"
                    } else {
                        params.serverUrl
                    }
                if (!UrlSecurityValidator.isValidUrl(targetUrl, allowInsecurePrivateHttp = isInsecureHttpAllowed())) {
                    return fail("Invalid or insecure ntfy URL")
                }
                val safeToken = sanitizeHeaderValue(params.token).trim()
                val safePriority = sanitizeHeaderValue(params.priority).trim()

                return try {
                    val requestBuilder =
                        Request
                            .Builder()
                            .url(targetUrl)
                            .post(params.payload.toRequestBody("text/plain; charset=utf-8".toMediaType()))

                    if (params.title.isNotBlank()) requestBuilder.addHeader("Title", toSafeHeaderValue(params.title))
                    if (safePriority.isNotBlank()) requestBuilder.addHeader("Priority", safePriority)
                    if (params.tags.isNotBlank()) requestBuilder.addHeader("Tags", toSafeHeaderValue(params.tags))
                    if (safeToken.isNotBlank()) requestBuilder.addHeader("Authorization", "Bearer $safeToken")

                    val response = okHttpClient.newCall(requestBuilder.build()).execute()
                    response.use { resp ->
                        val respBody = resp.body?.string() ?: ""
                        if (resp.isSuccessful) {
                            success("Delivered to ntfy topic '${params.topic}'")
                        } else {
                            fail("ntfy request failed: HTTP ${resp.code} - ${redactToken(respBody, safeToken)}")
                        }
                    }
                } catch (e: IOException) {
                    fail("ntfy dispatch failed: ${redactToken(e.message, safeToken)}")
                } catch (e: IllegalArgumentException) {
                    fail("ntfy dispatch failed: ${redactToken(e.message, safeToken)}")
                }
            }

            private fun success(msg: String) =
                buildJsonObject {
                    put("isSuccess", true)
                    put("outputPort", "main")
                    put("logMessage", msg)
                }.toString()

            private fun fail(reason: String) =
                buildJsonObject {
                    put("isSuccess", false)
                    put("errorReason", reason)
                }.toString()

            private fun sanitizeHeaderValue(value: String): String =
                value.replace("\r", "").replace("\n", "").replace("\u0000", "")

            private fun redactToken(text: String?, token: String): String {
                if (text.isNullOrBlank() || token.isBlank()) return text ?: ""
                return text.replace(token, "***")
            }

            private fun toSafeHeaderValue(value: String): String {
                val cleaned = sanitizeHeaderValue(value)
                return if (cleaned.any { it.code !in 32..126 }) {
                    "=?utf-8?B?" + android.util.Base64.encodeToString(cleaned.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP) + "?="
                } else {
                    cleaned
                }
            }
        }

    private fun isTrustedCaller(): Boolean {
        val callingUid = Binder.getCallingUid()
        val myUid = Process.myUid()
        if (callingUid == myUid) return true
        return packageManager.checkSignatures(myUid, callingUid) == PackageManager.SIGNATURE_MATCH
    }

    override fun onBind(intent: Intent?): IBinder = binder
}

private fun parseJsonConfig(configJson: String): JsonObject = parseJsonObjectSafe(configJson)

private data class NtfyServiceParams(
    val serverUrl: String,
    val topic: String,
    val token: String,
    val title: String,
    val priority: String,
    val tags: String,
    val payload: String,
)

private fun parseNtfyServiceParams(
    configJson: String,
    inputContextJson: String,
): NtfyServiceParams {
    val config = parseJsonConfig(configJson)
    val inputCtx = parseJsonConfig(inputContextJson)

    val credServerUrl =
        inputCtx.optString("_cred_serverUrl", "").ifBlank { inputCtx.optString("cred_serverUrl", "") }
    val credToken =
        inputCtx.optString("_cred_token", "").ifBlank { inputCtx.optString("cred_token", "") }
    val credTopic =
        inputCtx.optString("_cred_topic", "").ifBlank { inputCtx.optString("cred_topic", "") }

    val serverUrl =
        config
            .optString("serverUrl", "")
            .ifBlank { credServerUrl }
            .trim()
            .trimEnd('/')

    val topic = config.optString("topic", "").ifBlank { credTopic }.trim()
    val token = config.optString("token", "").ifBlank { credToken }.trim()
    val title = config.optString("title", "ZopHop Notification").trim()
    val priority = config.optString("priority", "3")
    val tags = config.optString("tags", "").trim()
    val payload = config.optString("template", inputCtx.optString("formatted_payload", inputCtx.optString("body", "")))

    return NtfyServiceParams(serverUrl, topic, token, title, priority, tags, payload)
}
