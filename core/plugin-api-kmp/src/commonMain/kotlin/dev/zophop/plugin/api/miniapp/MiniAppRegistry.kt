package dev.zophop.plugin.api.miniapp

import kotlin.concurrent.Volatile

/**
 * Thread-safe, pure-KMP registry of active [MiniAppPlugin]s and their scoped cross-cutting hooks.
 *
 * Composition roots (`:app`, `:desktopApp`) register bundled plugins directly in-memory at startup;
 * a future Marketplace can dynamically register, enable, disable, or unregister plugins here.
 */
object MiniAppRegistry {
    @Volatile
    private var pluginsById: Map<String, MiniAppPlugin> = emptyMap()

    @Volatile
    private var disabledAppIds: Set<String> = emptySet()

    val circuitBreaker: InterceptorCircuitBreaker = InterceptorCircuitBreaker()

    fun register(plugin: MiniAppPlugin) {
        pluginsById = pluginsById + (plugin.appId to plugin)
        CompanionPermissionRegistry.registerPermissions(plugin.companionPermissions())
    }

    fun unregister(appId: String) {
        pluginsById = pluginsById - appId
        disabledAppIds = disabledAppIds - appId
    }

    fun setEnabled(
        appId: String,
        enabled: Boolean,
    ) {
        disabledAppIds =
            if (enabled) {
                disabledAppIds - appId
            } else {
                disabledAppIds + appId
            }
    }

    fun isEnabled(appId: String): Boolean =
        pluginsById.containsKey(appId) && !disabledAppIds.contains(appId)

    fun getAllPlugins(): List<MiniAppPlugin> = pluginsById.values.toList()

    fun getEnabledPlugins(): List<MiniAppPlugin> =
        pluginsById.values.filter { !disabledAppIds.contains(it.appId) }

    fun getPlugin(appId: String): MiniAppPlugin? = pluginsById[appId]

    fun getBackupInterceptors(): List<BackupSectionInterceptor> =
        getEnabledPlugins().mapNotNull { it.backupInterceptor() }

    /**
     * Returns backup interceptors for all registered plugins regardless of enabled state.
     * Used on restore (e.g., fresh-device restore for opt-in apps like Cycle Tracker) and
     * for inspecting all backup-capable apps in backup settings.
     */
    fun getAllBackupInterceptors(): List<BackupSectionInterceptor> =
        getAllPlugins().mapNotNull { it.backupInterceptor() }

    fun getBackupInterceptor(appId: String): BackupSectionInterceptor? =
        pluginsById[appId]?.backupInterceptor()

    /**
     * Returns only P2P envelope interceptors from enabled plugins where `isLocalOnly == false`.
     */
    fun getP2pEnvelopeInterceptors(): List<MiniAppP2pEnvelopeInterceptor> =
        getEnabledPlugins()
            .filter { !it.isLocalOnly }
            .flatMap { it.p2pEnvelopeInterceptors() }
            .filter { !it.isLocalOnly }

    fun clear() {
        pluginsById = emptyMap()
        disabledAppIds = emptySet()
        circuitBreaker.reset()
    }
}
