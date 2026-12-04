package dev.zophop.plugin.ntfy

import android.content.Context
import dev.zophop.data.CredentialRepository
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.ExecutionLogFormatter
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.UrlSecurityValidator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Preset action executor for [NodeType.NTFY_ACTION].
 * Formats ntfy HTTP push requests with title, priority, tags, and credential resolution.
 */
class NtfyActionExecutor(
    private val okHttpClient: OkHttpClient,
    private val credentialRepository: Any? = null,
) : NodeExecutor {
    override suspend fun execute(
        node: WorkflowNode,
        context: ExecutionContext,
        appContext: Context?,
    ): NodeExecutionResult {
        val params = resolveNtfyParams(node, context, credentialRepository)
        if (params.serverUrl.isBlank() || params.topic.isBlank()) {
            return NodeExecutionResult.Failed("Ntfy serverUrl or topic is empty")
        }
        val allowPrivateHttp =
            appContext?.let {
                runCatching { EncryptedSettingsRepository(it).getSettings().allowInsecureHttp }.getOrDefault(false)
            } ?: false
        return sendNtfyMessage(params, allowPrivateHttp)
    }

    private fun sendNtfyMessage(
        params: NtfyParams,
        allowPrivateHttp: Boolean,
    ): NodeExecutionResult {
        val targetUrl = "${params.serverUrl}/${params.topic}"
        if (!UrlSecurityValidator.isValidUrl(targetUrl, allowPrivateHttp)) {
            return NodeExecutionResult.Failed(
                "Invalid or insecure ntfy URL (HTTPS required, no embedded credentials or restricted addresses)",
            )
        }
        val cleanToken = sanitizeControlChars(params.token)
        val explicitSecrets = listOfNotNull(cleanToken.takeIf { it.isNotBlank() }, params.token.takeIf { it.isNotBlank() }).distinct()
        val safeTargetUrl = ExecutionLogFormatter.redactUrl(targetUrl)
        val authMode = if (cleanToken.isNotBlank()) "Bearer ***" else "None"

        return try {
            val requestBuilder =
                Request
                    .Builder()
                    .url(targetUrl)
                    .post(params.payload.toRequestBody("text/plain; charset=utf-8".toMediaType()))

            if (params.title.isNotBlank()) requestBuilder.addHeader("Title", toSafeHeaderValue(params.title))
            if (params.priority.isNotBlank()) requestBuilder.addHeader("Priority", sanitizeControlChars(params.priority))
            if (params.tags.isNotBlank()) requestBuilder.addHeader("Tags", toSafeHeaderValue(params.tags))
            if (cleanToken.isNotBlank()) requestBuilder.addHeader("Authorization", "Bearer $cleanToken")

            val response = okHttpClient.newCall(requestBuilder.build()).execute()
            response.use { resp -> buildNtfyResponseResult(resp, safeTargetUrl, explicitSecrets, authMode, params) }
        } catch (e: IOException) {
            val msg = ExecutionLogFormatter.redactSecrets(e.message.orEmpty(), explicitSecrets)
            NodeExecutionResult.Failed("ntfy dispatch to $safeTargetUrl failed: $msg")
        } catch (e: IllegalArgumentException) {
            val msg = ExecutionLogFormatter.redactSecrets(e.message.orEmpty(), explicitSecrets)
            NodeExecutionResult.Failed("ntfy dispatch to $safeTargetUrl failed: $msg")
        }
    }

    private fun buildNtfyResponseResult(
        resp: okhttp3.Response,
        safeTargetUrl: String,
        explicitSecrets: List<String>,
        authMode: String,
        params: NtfyParams,
    ): NodeExecutionResult {
        val respBody = resp.body?.string() ?: ""
        val safeResp = ExecutionLogFormatter.redactSecrets(respBody, explicitSecrets)
        val safePayload = ExecutionLogFormatter.redactSecrets(params.payload, explicitSecrets)
        val details =
            "URL: $safeTargetUrl\nTopic: ${params.topic}\nTitle: ${params.title}\n" +
                "Priority: ${params.priority}\nTags: ${params.tags}\nAuth: $authMode\nStatus: ${resp.code} ${resp.message}"
        return if (resp.isSuccessful) {
            val sections = mutableListOf(
                "ntfy Request Details" to details,
                "Body" to ExecutionLogFormatter.previewText(safePayload, 1000),
            )
            if (safeResp.isNotBlank()) {
                sections.add("Response Body" to ExecutionLogFormatter.previewText(safeResp, 1000))
            }
            val detailedLog =
                ExecutionLogFormatter.buildStructuredLog(
                    summary = "Delivered to ntfy topic '${params.topic}' (HTTP ${resp.code})",
                    sections = sections,
                )
            NodeExecutionResult.Success(outputPort = "main", logMessage = detailedLog)
        } else {
            val failedLog =
                ExecutionLogFormatter.buildStructuredLog(
                    summary = "ntfy request failed: HTTP ${resp.code} ${resp.message}",
                    sections =
                        listOfNotNull(
                            "ntfy Request Details" to details,
                            safeResp.takeIf { it.isNotBlank() }?.let { "Response Body" to ExecutionLogFormatter.previewText(it, 1000) },
                        ),
                )
            NodeExecutionResult.Failed(failedLog)
        }
    }

    private fun sanitizeControlChars(value: String): String =
        value.replace(Regex("[\\r\\n\\u0000]"), "").trim()

    private fun toSafeHeaderValue(value: String): String {
        val cleaned = sanitizeControlChars(value)
        return if (cleaned.any { it.code !in 32..126 }) {
            "=?utf-8?B?" + android.util.Base64.encodeToString(cleaned.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP) + "?="
        } else {
            cleaned
        }
    }
}

private data class NtfyParams(
    val serverUrl: String,
    val topic: String,
    val token: String,
    val title: String,
    val priority: String,
    val tags: String,
    val payload: String,
)

private suspend fun resolveNtfyParams(
    node: WorkflowNode,
    context: ExecutionContext,
    credentialRepository: Any?,
): NtfyParams {
    val credRepo = credentialRepository as? CredentialRepository
    val config = parseJsonObjectSafe(node.configJson)
    val credentialId = config.optString("credentialId", "")
    val resolvedCred =
        if (credentialId.isNotBlank() && credRepo != null) {
            credRepo.getCredentialById(credentialId)
        } else {
            null
        }

    val credServerUrl = resolvedCred?.dataMap?.get("serverUrl") ?: ""
    val credTopic = resolvedCred?.dataMap?.get("topic") ?: ""
    val credToken = resolvedCred?.dataMap?.get("token") ?: ""

    val serverUrl = context.interpolate(config.optString("serverUrl", "").ifBlank { credServerUrl }).trim().trimEnd('/')
    val topic = context.interpolate(config.optString("topic", "").ifBlank { credTopic }).trim()
    val token = context.interpolate(config.optString("token", "").ifBlank { credToken }).trim()
    val title = context.interpolate(config.optString("title", "ZopHop Notification")).trim()
    val priority = config.optString("priority", "3")
    val tags = config.optString("tags", "otp,sms")
    val customTemplate = config.optString("template", "")

    val payload =
        if (customTemplate.isNotBlank()) {
            context.interpolate(customTemplate)
        } else {
            context.getString("formatted_payload", "").ifEmpty {
                context.getString("payload", "").ifEmpty {
                    context.getString("body", "")
                }
            }
        }

    return NtfyParams(serverUrl, topic, token, title, priority, tags, payload)
}
