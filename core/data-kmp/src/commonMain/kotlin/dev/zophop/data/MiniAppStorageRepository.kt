package dev.zophop.data

/**
 * Room-backed namespaced storage for mini apps, encrypting payloads via [DatabaseEncryption].
 * Keeps mini-app state strictly isolated by `appId` and separate from `CredentialRepository`.
 */
class MiniAppStorageRepository(
    private val dao: MiniAppStorageDao,
    private val nowMs: () -> Long = ::currentEpochMillis,
) {
    suspend fun get(
        appId: String,
        key: String,
    ): String? {
        val raw = dao.get(appId, key) ?: return null
        return when (
            val result =
                DatabaseEncryption.decryptResult(
                    cipherText = raw,
                    purpose = CryptoPurpose.MINI_APP,
                    aadContext = "$appId:$key",
                )
        ) {
            is DecryptResult.Success -> result.plainText
            is DecryptResult.LegacyPlaintext -> result.value
            is DecryptResult.KeyUnavailable, is DecryptResult.CorruptedOrTampered -> null
        }
    }

    suspend fun put(
        appId: String,
        key: String,
        valueJson: String,
    ) {
        val encrypted =
            DatabaseEncryption.encryptV2(
                plainText = valueJson,
                purpose = CryptoPurpose.MINI_APP,
                aadContext = "$appId:$key",
            )
        dao.upsert(
            MiniAppStorageEntity(
                appId = appId,
                storageKey = key,
                valueJson = encrypted,
                updatedAt = nowMs(),
            ),
        )
    }

    suspend fun delete(
        appId: String,
        key: String,
    ) {
        dao.delete(appId, key)
    }

    suspend fun clearForApp(appId: String) {
        dao.clearForApp(appId)
    }

    suspend fun listKeys(
        appId: String,
        prefix: String = "",
    ): List<String> =
        if (prefix.isEmpty()) {
            dao.listKeys(appId)
        } else {
            val escapedPrefix =
                prefix
                    .replace("\\", "\\\\")
                    .replace("%", "\\%")
                    .replace("_", "\\_")
            dao.listKeysWithPrefix(appId, escapedPrefix)
        }
}
