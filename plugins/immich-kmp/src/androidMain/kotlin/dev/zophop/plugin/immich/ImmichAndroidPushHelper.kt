package dev.zophop.plugin.immich

import android.content.Context
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRichPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

suspend fun ImmichClient.pushChatMediaToImmich(
    context: Context,
    config: ImmichConnectionConfig,
    payload: ChatRichPayload,
    createdAtMillis: Long = System.currentTimeMillis(),
): Result<ImmichPushOutcome> =
    withContext(Dispatchers.IO) {
        runCatching {
            val mediaId = payload.mediaId.trim()
            if (mediaId.isBlank()) error("Media file unavailable")
            val sha1 =
                computeSha1HexFrom { out ->
                    ChatMediaStore.decryptToStream(context, mediaId, out)
                } ?: error("Media file unavailable")
            val bulkCheck =
                checkBulkUpload(
                    serverUrl = config.serverUrl,
                    apiKey = config.apiKey,
                    items = listOf(ImmichBulkCheckItem(mediaId, sha1)),
                ).getOrNull()?.firstOrNull()
            if (bulkCheck != null && bulkCheck.isDuplicate) {
                ImmichMediaSyncStore.markMediaSaved(context, mediaId, bulkCheck.assetId)
                return@runCatching ImmichPushOutcome.ALREADY_SAVED
            }
            val stageDir = File(context.cacheDir, "immich_stage").apply { mkdirs() }
            val rawName = payload.fileName.ifBlank { "${mediaId}.bin" }
            val ext = rawName.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 10 }
            val tempFile = File.createTempFile("immich_", if (ext != null) ".$ext" else ".bin", stageDir)
            try {
                if (!ChatMediaStore.decryptToFile(context, mediaId, tempFile)) {
                    error("Media file unavailable")
                }
                val uploadRes =
                    uploadAsset(
                        serverUrl = config.serverUrl,
                        apiKey = config.apiKey,
                        file = tempFile,
                        fileName = rawName,
                        mimeType = payload.mimeType,
                        deviceAssetId = "zophop_$mediaId",
                        createdAtMillis = createdAtMillis,
                    ).getOrThrow()
                ImmichMediaSyncStore.markMediaSaved(context, mediaId, uploadRes.assetId)
                ImmichPushOutcome.SAVED
            } finally {
                tempFile.delete()
            }
        }
    }

fun ImmichClient.resolveValidatedConfig(
    credentials: List<dev.zophop.domain.model.Credential>,
    preferredCredentialId: String = "",
    allowDebugHttp: Boolean = false,
): ImmichConnectionConfig? {
    val configs =
        credentials
            .filter { it.type.equals(dev.zophop.domain.model.CredentialType.IMMICH_AUTH, ignoreCase = true) }
            .mapNotNull { cred ->
                val url = ImmichUrlSecurity.normalizeAndValidate(cred.dataMap["serverUrl"].orEmpty(), allowDebugHttp) ?: return@mapNotNull null
                val apiKey =
                    cred.dataMap["apiKey"]?.trim()?.takeIf { it.isNotBlank() }
                        ?: cred.dataMap["token"]?.trim()?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                ImmichConnectionConfig(
                    credentialId = cred.id,
                    name = cred.name.ifBlank { "Immich" },
                    serverUrl = url,
                    apiKey = apiKey,
                )
            }
    if (configs.isEmpty()) return null
    val preferred = preferredCredentialId.trim()
    return if (preferred.isNotBlank()) {
        configs.firstOrNull { it.credentialId == preferred } ?: configs.first()
    } else {
        configs.first()
    }
}
