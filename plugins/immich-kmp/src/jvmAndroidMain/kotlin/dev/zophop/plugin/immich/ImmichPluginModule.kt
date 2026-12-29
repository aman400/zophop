package dev.zophop.plugin.immich

import dev.zophop.domain.model.CredentialType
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

object ImmichPluginModule : NodePluginModule {
    const val ACTION_UPLOAD = "dev.zophop.plugin.immich.IMMICH_UPLOAD_ACTION"

    override val moduleId: String = "immich-plugin-module"

    override fun validateConfig(
        typeId: String,
        configJson: String,
    ): String? {
        if (!typeId.contains("IMMICH", ignoreCase = true)) return null
        val config = parseJsonObjectSafe(configJson)
        val serverUrl = config.optString("serverUrl", "").trim()
        val apiKey = config.optString("apiKey", "").trim()
        val credentialId = config.optString("credentialId", "").trim()
        val invalidUrl =
            serverUrl.isNotBlank() &&
                !serverUrl.startsWith("http://", ignoreCase = true) &&
                !serverUrl.startsWith("https://", ignoreCase = true)

        return when {
            serverUrl.isBlank() && credentialId.isBlank() ->
                "Server URL or an attached Immich credential must be provided."
            invalidUrl ->
                "Server URL must start with http:// or https://."
            apiKey.isBlank() && credentialId.isBlank() ->
                "API Key or an attached Immich credential must be provided."
            else -> null
        }
    }

    override fun getManifests(): List<NodePluginManifest> =
        listOf(
            NodePluginManifest(
                typeId = ACTION_UPLOAD,
                displayName = "Immich Upload",
                description = "Uploads a local image or video file to an Immich server with SHA-1 deduplication",
                category = NodeCategory.ACTION,
                iconResName = "ic_node_immich",
                requiredCredentialType = CredentialType.IMMICH_AUTH,
                defaultConfigJson = """{"filePath":"${'$'}{filePath}","deduplicate":"true"}""",
                credentialSpec =
                    CredentialSpec(
                        typeId = CredentialType.IMMICH_AUTH,
                        displayName = "Immich Server & API Key",
                        description = "Immich server URL and API key credentials",
                        fields =
                            listOf(
                                ConfigFieldSpec.TextField(
                                    key = "serverUrl",
                                    label = "Immich Server URL",
                                    placeholder = "https://immich.example.com",
                                ),
                                ConfigFieldSpec.TextField(
                                    key = "apiKey",
                                    label = "Immich API Key",
                                    isSecret = true,
                                ),
                            ),
                    ),
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "serverUrl",
                            label = "Immich Server URL (Leave blank for credential default)",
                            placeholder = "https://immich.example.com",
                        ),
                        ConfigFieldSpec.TextField(
                            key = "apiKey",
                            label = "Immich API Key (Optional)",
                            placeholder = "Leave blank to use credential default",
                            singleLine = true,
                            isSecret = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "filePath",
                            label = "File Path",
                            placeholder = "${'$'}{filePath}",
                            tooltip = "Local path to the image or video file to push to Immich",
                        ),
                        ConfigFieldSpec.TextField(
                            key = "fileName",
                            label = "Override File Name (Optional)",
                            placeholder = "Leave blank to use source file name",
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "deduplicate",
                            label = "Skip Duplicates (SHA-1 Check)",
                            options =
                                listOf(
                                    "true" to "Yes (Recommended)",
                                    "false" to "No (Always upload)",
                                ),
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
            typeId == "IMMICH_UPLOAD_ACTION" || typeId.endsWith(".IMMICH_UPLOAD_ACTION") ->
                ImmichUploadActionExecutor(okHttpClient, credentialRepository)
            else -> null
        }

    override fun getHttpCredentialAdapters(): List<HttpCredentialAdapter> =
        listOf(ImmichHttpCredentialAdapter)
}

object ImmichHttpCredentialAdapter : HttpCredentialAdapter {
    override val supportedCredentialType: String = CredentialType.IMMICH_AUTH

    override fun getSecretHeaderName(dataMap: Map<String, String>): String? =
        if (!dataMap["apiKey"].isNullOrBlank()) "x-api-key" else null

    override fun configureHttpNode(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val sUrl = dataMap["serverUrl"]?.trim().orEmpty()
        val apiKey = dataMap["apiKey"]?.trim().orEmpty()
        if (sUrl.isNotBlank()) {
            result["url"] = "${sUrl.trimEnd('/')}/api/assets"
        }
        if (apiKey.isNotBlank()) {
            result["headers"] = HttpHeaderConfigHelper.ensureHeaderPresent(currentConfig["headers"], "x-api-key")
        }
        return result
    }

    override fun fillMissingHttpNodeConfig(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val sUrl = dataMap["serverUrl"]?.trim().orEmpty()
        val apiKey = dataMap["apiKey"]?.trim().orEmpty()
        val currentUrl = currentConfig["url"]?.trim().orEmpty()
        if ((currentUrl.isBlank() || currentUrl == "https://example.com/health") && sUrl.isNotBlank()) {
            result["url"] = "${sUrl.trimEnd('/')}/api/assets"
        }
        if (apiKey.isNotBlank() && currentConfig["headers"].isNullOrBlank()) {
            result["headers"] = "x-api-key: "
        }
        return result
    }

    override fun applyToRequest(
        builder: Request.Builder,
        dataMap: Map<String, String>,
        context: ExecutionContext,
    ) {
        val apiKey = context.interpolate(dataMap["apiKey"] ?: "").trim()
        if (apiKey.isNotBlank()) {
            builder.addHeader("x-api-key", apiKey)
        }
    }
}
