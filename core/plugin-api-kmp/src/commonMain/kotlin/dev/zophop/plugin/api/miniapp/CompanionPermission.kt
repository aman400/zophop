package dev.zophop.plugin.api.miniapp

import kotlin.concurrent.Volatile

/**
 * Pure-KMP descriptor for a granular Desktop Companion permission.
 *
 * Core features (Chat, Workflows, Calls, Location, Credentials, Settings, Apps) and
 * individual [MiniAppPlugin]s register [CompanionPermissionSpec] entries into
 * [CompanionPermissionRegistry] so both Android's permission management UI and
 * Desktop's capability enforcement stay modular and extensible.
 */
data class CompanionPermissionSpec(
    val key: String,
    val title: String,
    val description: String,
    val groupId: String,
    val groupTitle: String,
    val iconKey: String,
    val defaultGranted: Boolean = true,
    val appId: String? = null,
    val groupOrder: Int = 100,
)

/**
 * Ordered group of [CompanionPermissionSpec] entries rendered in companion permission UIs.
 */
data class CompanionPermissionGroup(
    val id: String,
    val title: String,
    val order: Int,
    val items: List<CompanionPermissionSpec>,
)

/**
 * Thread-safe, pure-KMP registry of desktop companion permissions.
 */
object CompanionPermissionRegistry {
    private data class GroupMeta(
        val id: String,
        val title: String,
        val order: Int,
    )

    @Volatile
    private var groupsById: Map<String, GroupMeta> = emptyMap()

    @Volatile
    private var specsByKey: Map<String, CompanionPermissionSpec> = emptyMap()

    fun registerGroup(
        id: String,
        title: String,
        order: Int = 100,
    ) {
        groupsById = groupsById + (id to GroupMeta(id = id, title = title, order = order))
    }

    fun registerPermission(spec: CompanionPermissionSpec) {
        if (!groupsById.containsKey(spec.groupId)) {
            registerGroup(id = spec.groupId, title = spec.groupTitle, order = spec.groupOrder)
        }
        specsByKey = specsByKey + (spec.key to spec)
    }

    fun registerPermissions(specs: List<CompanionPermissionSpec>) {
        specs.forEach { registerPermission(it) }
    }

    fun getGroups(): List<CompanionPermissionGroup> {
        val grouped = specsByKey.values.groupBy { it.groupId }
        return grouped.entries
            .map { (groupId, items) ->
                val meta = groupsById[groupId]
                CompanionPermissionGroup(
                    id = groupId,
                    title = meta?.title ?: items.firstOrNull()?.groupTitle ?: groupId,
                    order = meta?.order ?: items.firstOrNull()?.groupOrder ?: 100,
                    items = items,
                )
            }.sortedBy { it.order }
    }

    fun allKeys(): Set<String> = specsByKey.keys.toSet()

    fun defaultKeys(): Set<String> =
        specsByKey.values
            .filter { it.defaultGranted }
            .map { it.key }
            .toSet()

    fun isValid(key: String): Boolean = specsByKey.containsKey(key)

    fun permissionsForApp(appId: String): List<CompanionPermissionSpec> =
        specsByKey.values.filter { it.appId == appId }

    fun clear() {
        groupsById = emptyMap()
        specsByKey = emptyMap()
    }
}
