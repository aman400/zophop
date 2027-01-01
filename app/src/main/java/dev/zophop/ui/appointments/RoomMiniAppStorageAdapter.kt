package dev.zophop.ui.appointments

import dev.zophop.data.MiniAppStorageRepository
import dev.zophop.plugin.api.miniapp.MiniAppStorage

/**
 * Reusable adapter exposing ZopHop's encrypted [MiniAppStorageRepository] (`enc:v2` AAD/HKDF)
 * through the pure-KMP [MiniAppStorage] interface.
 */
class RoomMiniAppStorageAdapter(
    override val appId: String,
    private val repository: MiniAppStorageRepository,
) : MiniAppStorage {
    override suspend fun get(key: String): String? = repository.get(appId, key)

    override suspend fun put(
        key: String,
        valueJson: String,
    ) = repository.put(appId, key, valueJson)

    override suspend fun delete(key: String) = repository.delete(appId, key)

    override suspend fun clear() = repository.clearForApp(appId)

    override suspend fun listKeys(prefix: String): List<String> = repository.listKeys(appId, prefix)
}
