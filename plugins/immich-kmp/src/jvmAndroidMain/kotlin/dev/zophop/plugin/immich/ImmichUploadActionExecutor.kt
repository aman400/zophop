package dev.zophop.plugin.immich

import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.ExecutionLogFormatter
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.PlatformContext
import dev.zophop.plugin.api.UrlSecurityValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.net.URLConnection

/**
 * Workflow action executor for [ImmichPluginModule.ACTION_UPLOAD].
 * Uploads a local media file to an Immich server with optional SHA-1 deduplication.
 */
class ImmichUploadActionExecutor(
    private val okHttpClient: OkHttpClient,
    private val credentialRepository: Any? = null,
) : NodeExecutor {
    override suspend fun execute(
        node: WorkflowNode,
        context: ExecutionContext,
        appContext: PlatformContext?,
    ): NodeExecutionResult {
        val params = resolveParams(node, context)
        if (params.serverUrl.isBlank()) {
            return NodeExecutionResult.Failed("Immich serverUrl is empty")
        }
        if (params.apiKey.isBlank()) {
            return NodeExecutionResult.Failed("Immich apiKey is empty")
        }
        if (!UrlSecurityValidator.isValidUrl(params.serverUrl, allowInsecurePrivateHttp = true)) {
            return NodeExecutionResult.Failed("Invalid Immich serverUrl")
        }
        if (params.filePath.isBlank()) {
            return NodeExecutionResult.Failed("Immich filePath is empty")
        }
        val file = File(params.filePath)
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            return NodeExecutionResult.Failed("File not found or empty: ${params.filePath}")
        }

        val safeUrl = ExecutionLogFormatter.redactUrl(params.serverUrl)
        val fileName = params.fileName.ifBlank { file.name }
        val mimeType =
            params.mimeType.ifBlank {
                URLConnection.guessContentTypeFromName(fileName) ?: "application/octet-stream"
            }

        return withContext(Dispatchers.IO) {
            val idKey = "${file.name}_${file.length()}"
            if (params.deduplicate) {
                val sha1 = ImmichClient.computeSha1Hex(file)
                if (sha1 != null) {
                    val bulkCheck =
                        ImmichClient.checkBulkUpload(
                            serverUrl = params.serverUrl,
                            apiKey = params.apiKey,
                            items = listOf(ImmichBulkCheckItem(idKey, sha1)),
                            httpClient = okHttpClient,
                        )
                    val dup = bulkCheck.getOrNull()?.firstOrNull()
                    if (dup != null && dup.isDuplicate) {
                        return@withContext NodeExecutionResult.Success(
                            logMessage = "Immich ($safeUrl): Already saved ($fileName, assetId=${dup.assetId})",
                        )
                    }
                }
            }

            ImmichClient.uploadAsset(
                serverUrl = params.serverUrl,
                apiKey = params.apiKey,
                file = file,
                fileName = fileName,
                mimeType = mimeType,
                deviceAssetId = "zophop_wf_${idKey}",
                httpClient = okHttpClient,
            ).fold(
                onSuccess = { uploaded ->
                    NodeExecutionResult.Success(
                        logMessage = "Uploaded $fileName to Immich ($safeUrl, assetId=${uploaded.assetId}, status=${uploaded.status})",
                    )
                },
                onFailure = { err ->
                    val safeErr = ExecutionLogFormatter.redactSecrets(err.message.orEmpty(), listOf(params.apiKey))
                    NodeExecutionResult.Failed("Immich upload to $safeUrl failed: $safeErr")
                },
            )
        }
    }

    private suspend fun resolveParams(
        node: WorkflowNode,
        context: ExecutionContext,
    ): ImmichUploadParams {
        val config = parseJsonObjectSafe(node.configJson)
        var serverUrl = context.interpolate(config.optString("serverUrl", "")).trim()
        var apiKey = context.interpolate(config.optString("apiKey", "")).trim()
        val credentialId = config.optString("credentialId", "").trim()
        if (credentialId.isNotBlank() && credentialRepository is CredentialRepository) {
            val cred = credentialRepository.getCredentialById(credentialId)
            if (cred != null) {
                if (serverUrl.isBlank()) serverUrl = cred.dataMap["serverUrl"].orEmpty().trim()
                if (apiKey.isBlank()) {
                    apiKey =
                        cred.dataMap["apiKey"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: cred.dataMap["token"]?.trim().orEmpty()
                }
            }
        }
        val rawPath =
            config.optString("filePath", "").ifBlank {
                context.getString("filePath").ifBlank { context.getString("mediaPath") }
            }
        val filePath = context.interpolate(rawPath).trim()
        val fileName = context.interpolate(config.optString("fileName", "")).trim()
        val mimeType = context.interpolate(config.optString("mimeType", "")).trim()
        val deduplicate = !config.optString("deduplicate", "true").equals("false", ignoreCase = true)
        return ImmichUploadParams(
            serverUrl = ImmichClient.normalizeServerUrl(serverUrl, allowPrivateHttp = true).orEmpty(),
            apiKey = apiKey,
            filePath = filePath,
            fileName = fileName,
            mimeType = mimeType,
            deduplicate = deduplicate,
        )
    }

    private data class ImmichUploadParams(
        val serverUrl: String,
        val apiKey: String,
        val filePath: String,
        val fileName: String,
        val mimeType: String,
        val deduplicate: Boolean,
    )
}
