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
        return DatabaseEncryption.decrypt(raw)
    }

    suspend fun put(
        appId: String,
        key: String,
        valueJson: String,
    ) {
        val encrypted = DatabaseEncryption.encrypt(valueJson)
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
            dao.listKeysWithPrefix(appId, prefix)
        }
}
