package dev.zophop.plugin.api.miniapp

/**
 * Namespaced per-`appId` key-value/JSON storage contract for stateful mini apps
 * (e.g., Appointments, Periods Tracker). Separate from `CredentialRepository`.
 */
interface MiniAppStorage {
    val appId: String

    suspend fun get(key: String): String?

    suspend fun put(
        key: String,
        valueJson: String,
    )

    suspend fun delete(key: String)

    suspend fun clear()

    suspend fun listKeys(prefix: String = ""): List<String>
}

/**
 * Simple in-memory [MiniAppStorage] implementation for unit tests and ephemeral mini apps.
 */
class InMemoryMiniAppStorage(
    override val appId: String,
) : MiniAppStorage {
    private val store = mutableMapOf<String, String>()

    override suspend fun get(key: String): String? = store[key]

    override suspend fun put(
        key: String,
        valueJson: String,
    ) {
        store[key] = valueJson
    }

    override suspend fun delete(key: String) {
        store.remove(key)
    }

    override suspend fun clear() {
        store.clear()
    }

    override suspend fun listKeys(prefix: String): List<String> =
        if (prefix.isEmpty()) store.keys.toList() else store.keys.filter { it.startsWith(prefix) }
}
