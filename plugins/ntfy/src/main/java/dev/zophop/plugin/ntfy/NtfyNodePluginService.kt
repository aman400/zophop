package dev.zophop.plugin.ntfy

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Process
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.plugin.api.CredentialSpec
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.HttpCredentialAdapter
import dev.zophop.plugin.api.HttpHeaderConfigHelper
import dev.zophop.plugin.api.INodePluginService
import dev.zophop.plugin.api.NodeCategory
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.NodePluginManifest
import dev.zophop.plugin.api.NodePluginModule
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

object NtfyPluginModule : NodePluginModule {
    override val moduleId: String = "ntfy-plugin-module"

    override fun validateConfig(
        typeId: String,
        configJson: String,
    ): String? {
        if (!typeId.contains("NTFY", ignoreCase = true)) return null
        val config = parseJsonConfig(configJson)
        val serverUrl = config.optString("serverUrl", "").trim()
        val topic = config.optString("topic", "").trim()
        val credentialId = config.optString("credentialId", "").trim()
        val invalidUrl =
            serverUrl.isNotBlank() &&
                !serverUrl.startsWith("http://", ignoreCase = true) &&
                !serverUrl.startsWith("https://", ignoreCase = true)

        return when {
            serverUrl.isBlank() && credentialId.isBlank() ->
                "Server URL or an attached credential must be provided."
            invalidUrl ->
                "Server URL must start with http:// or https://."
            topic.isBlank() ->
                "Topic name cannot be blank."
            else ->
                null
        }
    }

    override fun getManifests(): List<NodePluginManifest> =
        listOf(
            NodePluginManifest(
                typeId = "dev.zophop.plugin.ntfy.NTFY_ACTION",
                displayName = "ntfy Push Action",
                description = "Sends payload to a ntfy.sh or self-hosted server",
                category = NodeCategory.ACTION,
                iconResName = "ic_node_ntfy",
                requiredCredentialType = "NTFY_AUTH",
                defaultConfigJson = """{"serverUrl":"https://ntfy.sh","topic":"my-topic","priority":"3","title":"ZopHop Notification","template":"${'$'}{body}"}""",
                credentialSpec =
                    CredentialSpec(
                        typeId = "NTFY_AUTH",
                        displayName = "ntfy Server & Token",
                        description = "ntfy server URL, topic name, and access token credentials",
                        fields =
                            listOf(
                                ConfigFieldSpec.TextField(
                                    key = "serverUrl",
                                    label = "ntfy Server URL",
                                    placeholder = "https://ntfy.sh",
                                ),
                                ConfigFieldSpec.TextField(
                                    key = "topic",
                                    label = "ntfy Topic Name",
                                    placeholder = "my-topic",
                                ),
                                ConfigFieldSpec.TextField(
                                    key = "token",
                                    label = "ntfy Access Token (Optional)",
                                ),
                            ),
                    ),
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "serverUrl",
                            label = "Server URL (Leave blank to use credential default)",
                            placeholder = "https://ntfy.sh",
                        ),
                        ConfigFieldSpec.TextField(
                            key = "topic",
                            label = "Topic",
                        ),
                        ConfigFieldSpec.TextField(
                            key = "token",
                            label = "Access Token (Optional)",
                            placeholder = "Leave blank to use credential default",
                            tooltip = "Override access token. If left blank, token from attached credential is used.",
                            singleLine = true,
                            isSecret = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "title",
                            label = "Title",
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "priority",
                            label = "Priority (1-5)",
                            options =
                                listOf(
                                    "3" to "Default / Normal (3)",
                                    "5" to "Max / Urgent (5)",
                                    "4" to "High (4)",
                                    "2" to "Low (2)",
                                    "1" to "Min / Silent (1)",
                                ),
                        ),
                        ConfigFieldSpec.TextField(
                            key = "tags",
                            label = "Tags (comma separated)",
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "template",
                            label = "Message Template",
                        ),
                    ),
            ),
        )

    override fun getCredentialSpecs(): List<CredentialSpec> = getManifests().mapNotNull { it.credentialSpec }

    override fun createExecutor(
        typeId: String,
        okHttpClient: OkHttpClient,
        credentialRepository: Any?,
    ): NodeExecutor? =
        when {
            typeId == "NTFY_ACTION" || typeId.endsWith(".NTFY_ACTION") -> NtfyActionExecutor(okHttpClient, credentialRepository)
            else -> null
        }

    override fun getHttpCredentialAdapters(): List<HttpCredentialAdapter> =
        listOf(NtfyHttpCredentialAdapter)
}

object NtfyHttpCredentialAdapter : HttpCredentialAdapter {
    override val supportedCredentialType: String = "NTFY_AUTH"

    override fun getSecretHeaderName(dataMap: Map<String, String>): String? =
        if (!dataMap["token"].isNullOrBlank()) "Authorization" else null

    override fun configureHttpNode(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val sUrl = dataMap["serverUrl"]?.trim().orEmpty()
        val topic = dataMap["topic"]?.trim().orEmpty()
        val token = dataMap["token"]?.trim().orEmpty()

        if (sUrl.isNotBlank()) {
            val base = sUrl.trimEnd('/')
            result["url"] = if (topic.isNotBlank()) "$base/${topic.trimStart('/')}" else base
        } else if (topic.isNotBlank()) {
            result["url"] = "https://ntfy.sh/${topic.trimStart('/')}"
        }
        result["method"] = "POST"
        if (token.isNotBlank()) {
            result["headers"] = HttpHeaderConfigHelper.ensureHeaderPresent(currentConfig["headers"], "Authorization")
        }
        val currentBody = currentConfig["bodyTemplate"]?.trim().orEmpty()
        if (currentBody.isBlank() || currentBody == "https://example.com/health") {
            result["bodyTemplate"] = "\${body}"
        }
        return result
    }

    override fun fillMissingHttpNodeConfig(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val sUrl = dataMap["serverUrl"]?.trim().orEmpty()
        val topic = dataMap["topic"]?.trim().orEmpty()
        val token = dataMap["token"]?.trim().orEmpty()

        val currentUrl = currentConfig["url"]?.trim().orEmpty()
        if (currentUrl.isBlank() || currentUrl == "https://example.com/health") {
            if (sUrl.isNotBlank()) {
                val base = sUrl.trimEnd('/')
                result["url"] = if (topic.isNotBlank()) "$base/${topic.trimStart('/')}" else base
            } else if (topic.isNotBlank()) {
                result["url"] = "https://ntfy.sh/${topic.trimStart('/')}"
            }
        }
        if (currentConfig["method"].isNullOrBlank()) {
            result["method"] = "POST"
        }
        if (token.isNotBlank() && currentConfig["headers"].isNullOrBlank()) {
            result["headers"] = "Authorization: "
        }
        val currentBody = currentConfig["bodyTemplate"]?.trim().orEmpty()
        if (currentBody.isBlank() || currentBody == "https://example.com/health") {
            result["bodyTemplate"] = "\${body}"
        }
        return result
    }

    override fun applyToRequest(
        builder: Request.Builder,
        dataMap: Map<String, String>,
        context: ExecutionContext,
    ) {
        val token = context.interpolate(dataMap["token"] ?: "").trim()
        if (token.isNotBlank()) {
            builder.addHeader("Authorization", "Bearer $token")
        }
    }
}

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
