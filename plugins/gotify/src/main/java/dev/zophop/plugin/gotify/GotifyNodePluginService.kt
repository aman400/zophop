package dev.zophop.plugin.gotify

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Process
import dev.zophop.domain.model.optInt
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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class GotifyNodePluginService : Service() {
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
                return GotifyPluginModule.getManifests()
            }

            override fun executeNode(
                nodeId: String,
                configJson: String,
                inputContextJson: String,
            ): String {
                if (!isTrustedCaller()) {
                    return fail("Unauthorized caller")
                }
                val params = parseGotifyServiceParams(configJson, inputContextJson)
                if (params.serverUrl.isBlank()) {
                    return fail("Gotify serverUrl is empty")
                }
                return dispatchGotifyRequest(params)
            }

            private fun dispatchGotifyRequest(params: GotifyServiceParams): String {
                val safeToken = params.appToken.replace("\r", "").replace("\n", "").replace("\u0000", "").trim()
                val encodedToken =
                    if (safeToken.isNotBlank()) {
                        URLEncoder.encode(safeToken, Charsets.UTF_8.name())
                    } else {
                        ""
                    }
                val targetUrl = "${params.serverUrl}/message"
                if (!UrlSecurityValidator.isValidUrl(targetUrl, allowInsecurePrivateHttp = isInsecureHttpAllowed())) {
                    return fail("Invalid or insecure Gotify URL")
                }
                val jsonBody =
                    buildJsonObject {
                        put("title", params.title)
                        put("message", params.payload)
                        put("priority", params.priority)
                    }.toString()

                return try {
                    val requestBuilder =
                        Request
                            .Builder()
                            .url(targetUrl)
                            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    if (safeToken.isNotBlank()) requestBuilder.addHeader("X-Gotify-Key", safeToken)

                    val response = okHttpClient.newCall(requestBuilder.build()).execute()
                    response.use { resp ->
                        val respBody = resp.body?.string() ?: ""
                        if (resp.isSuccessful) {
                            success("Delivered to Gotify server")
                        } else {
                            fail("Gotify request failed: HTTP ${resp.code} - ${redactToken(respBody, safeToken, encodedToken)}")
                        }
                    }
                } catch (e: IOException) {
                    fail("Gotify dispatch failed: ${redactToken(e.message, safeToken, encodedToken)}")
                } catch (e: IllegalArgumentException) {
                    fail("Gotify dispatch failed: ${redactToken(e.message, safeToken, encodedToken)}")
                }
            }

            private fun redactToken(text: String?, rawToken: String, encodedToken: String): String {
                var result = text ?: ""
                if (rawToken.isNotBlank()) result = result.replace(rawToken, "***")
                if (encodedToken.isNotBlank()) result = result.replace(encodedToken, "***")
                return result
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
        }

    private fun isTrustedCaller(): Boolean {
        val callingUid = Binder.getCallingUid()
        val myUid = Process.myUid()
        return if (callingUid == myUid) {
            true
        } else {
            val sigMatch = packageManager.checkSignatures(myUid, callingUid) == PackageManager.SIGNATURE_MATCH
            val callingPackages = if (sigMatch) packageManager.getPackagesForUid(callingUid) else null
            !callingPackages.isNullOrEmpty() &&
                callingPackages.all { pkg ->
                    packageManager.checkSignatures(packageName, pkg) == PackageManager.SIGNATURE_MATCH
                }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder
}

private fun parseConfig(configJson: String): JsonObject = parseJsonObjectSafe(configJson)

private data class GotifyServiceParams(
    val serverUrl: String,
    val appToken: String,
    val title: String,
    val priority: Int,
    val payload: String,
)

private fun parseGotifyServiceParams(
    configJson: String,
    inputContextJson: String,
): GotifyServiceParams {
    val config = parseConfig(configJson)
    val inputCtx = parseConfig(inputContextJson)

    val credServerUrl =
        inputCtx.optString("_cred_serverUrl", "").ifBlank { inputCtx.optString("cred_serverUrl", "") }
    val credAppToken =
        inputCtx.optString("_cred_appToken", "").ifBlank { inputCtx.optString("cred_appToken", "") }

    val serverUrl =
        config
            .optString("serverUrl", "")
            .ifBlank { credServerUrl }
            .trim()
            .trimEnd('/')

    val appToken = config.optString("appToken", "").ifBlank { credAppToken }.trim()
    val title = config.optString("title", "ZopHop Notification").trim()
    val priority = config.optInt("priority", 5)
    val payload = config.optString("template", inputCtx.optString("formatted_payload", inputCtx.optString("body", "")))

    return GotifyServiceParams(serverUrl, appToken, title, priority, payload)
}
