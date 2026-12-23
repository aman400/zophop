package dev.zophop.plugin.ntfy

import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.plugin.api.CredentialSpec
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.HttpCredentialAdapter
import dev.zophop.plugin.api.HttpHeaderConfigHelper
import dev.zophop.plugin.api.NodeCategory
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.NodePluginManifest
import dev.zophop.plugin.api.NodePluginModule
import okhttp3.OkHttpClient
import okhttp3.Request

object NtfyPluginModule : NodePluginModule {
    override val moduleId: String = "ntfy-plugin-module"

    override fun validateConfig(
        typeId: String,
        configJson: String,
    ): String? {
        if (!typeId.contains("NTFY", ignoreCase = true)) return null
        val config = parseJsonObjectSafe(configJson)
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
