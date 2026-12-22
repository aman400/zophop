package dev.zophop.plugin.gotify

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

object GotifyPluginModule : NodePluginModule {
    override val moduleId: String = "gotify-plugin-module"

    override fun validateConfig(
        typeId: String,
        configJson: String,
    ): String? {
        if (!typeId.contains("GOTIFY", ignoreCase = true)) return null
        val config = parseJsonObjectSafe(configJson)
        val serverUrl = config.optString("serverUrl", "").trim()
        val appToken = config.optString("appToken", "").trim()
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
            appToken.isBlank() && credentialId.isBlank() ->
                "App Token or an attached credential must be provided."
            else ->
                null
        }
    }

    override fun getManifests(): List<NodePluginManifest> =
        listOf(
            NodePluginManifest(
                typeId = "dev.zophop.plugin.gotify.GOTIFY_ACTION",
                displayName = "Gotify Push Action",
                description = "Sends payload to a Gotify push server",
                category = NodeCategory.ACTION,
                iconResName = "ic_node_gotify",
                requiredCredentialType = "GOTIFY_AUTH",
                defaultConfigJson = """{"serverUrl":"https://gotify.example.com","priority":"5","title":"ZopHop Notification","template":"${'$'}{body}"}""",
                credentialSpec =
                    CredentialSpec(
                        typeId = "GOTIFY_AUTH",
                        displayName = "Gotify Server & App Token",
                        description = "Gotify server URL and application token credentials",
                        fields =
                            listOf(
                                ConfigFieldSpec.TextField(
                                    key = "serverUrl",
                                    label = "Gotify Server URL",
                                    placeholder = "https://gotify.example.com",
                                ),
                                ConfigFieldSpec.TextField(
                                    key = "appToken",
                                    label = "Gotify Application Token",
                                    isSecret = true,
                                ),
                            ),
                    ),
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "serverUrl",
                            label = "Gotify Server URL (Leave blank for credential default)",
                            placeholder = "https://gotify.example.com",
                        ),
                        ConfigFieldSpec.TextField(
                            key = "appToken",
                            label = "Gotify Application Token (Optional)",
                            placeholder = "Leave blank to use credential default",
                            tooltip = "Application token to authenticate with Gotify server",
                            singleLine = true,
                            isSecret = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "title",
                            label = "Notification Title",
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "priority",
                            label = "Priority (1-10)",
                            options =
                                listOf(
                                    "5" to "Default / Normal (5)",
                                    "10" to "Max / Urgent (10)",
                                    "8" to "High (8)",
                                    "3" to "Low (3)",
                                    "1" to "Min / Silent (1)",
                                ),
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
            typeId == "GOTIFY_ACTION" || typeId.endsWith(".GOTIFY_ACTION") -> GotifyActionExecutor(okHttpClient, credentialRepository)
            else -> null
        }

    override fun getHttpCredentialAdapters(): List<HttpCredentialAdapter> =
        listOf(GotifyHttpCredentialAdapter)
}

object GotifyHttpCredentialAdapter : HttpCredentialAdapter {
    override val supportedCredentialType: String = "GOTIFY_AUTH"

    override fun getSecretHeaderName(dataMap: Map<String, String>): String? =
        if (!dataMap["appToken"].isNullOrBlank()) "X-Gotify-Key" else null

    override fun configureHttpNode(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val sUrl = dataMap["serverUrl"]?.trim().orEmpty()
        val appToken = dataMap["appToken"]?.trim().orEmpty()

        if (sUrl.isNotBlank()) {
            result["url"] = "${sUrl.trimEnd('/')}/message"
        }
        result["method"] = "POST"
        if (appToken.isNotBlank()) {
            result["headers"] = HttpHeaderConfigHelper.ensureHeaderPresent(currentConfig["headers"], "X-Gotify-Key")
        }
        val currentBody = currentConfig["bodyTemplate"]?.trim().orEmpty()
        if (currentBody.isBlank() || currentBody == "https://example.com/health") {
            result["bodyTemplate"] = "{\"message\": \"\${body}\", \"title\": \"Notification\"}"
        }
        return result
    }

    override fun fillMissingHttpNodeConfig(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val sUrl = dataMap["serverUrl"]?.trim().orEmpty()
        val appToken = dataMap["appToken"]?.trim().orEmpty()

        val currentUrl = currentConfig["url"]?.trim().orEmpty()
        if (currentUrl.isBlank() || currentUrl == "https://example.com/health") {
            if (sUrl.isNotBlank()) {
                result["url"] = "${sUrl.trimEnd('/')}/message"
            }
        }
        if (currentConfig["method"].isNullOrBlank()) {
            result["method"] = "POST"
        }
        if (appToken.isNotBlank() && currentConfig["headers"].isNullOrBlank()) {
            result["headers"] = "X-Gotify-Key: "
        }
        if (currentConfig["bodyTemplate"].isNullOrBlank()) {
            result["bodyTemplate"] = "{\"message\": \"\${body}\", \"title\": \"Notification\"}"
        }
        return result
    }

    override fun applyToRequest(
        builder: Request.Builder,
        dataMap: Map<String, String>,
        context: ExecutionContext,
    ) {
        val appToken = context.interpolate(dataMap["appToken"] ?: "").trim()
        if (appToken.isNotBlank()) {
            builder.addHeader("X-Gotify-Key", appToken)
        }
    }
}
