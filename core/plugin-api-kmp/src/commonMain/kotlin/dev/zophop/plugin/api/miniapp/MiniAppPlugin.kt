package dev.zophop.plugin.api.miniapp

import dev.zophop.plugin.api.CredentialSpec

/**
 * Lightweight resource/battery hints surfaced to users before enabling a mini app.
 */
data class MiniAppResourceHints(
    val requiresCamera: Boolean = false,
    val requiresMic: Boolean = false,
    val runsInBackground: Boolean = false,
    val usesNetwork: Boolean = false,
)

/**
 * Declares how a mini app's [MiniAppStorage] participates in portable backups.
 */
enum class MiniAppBackupPolicy {
    INCLUDED_BY_DEFAULT,
    OPT_IN_ENCRYPTED,
    EXCLUDED,
}

/**
 * Conflict resolution policy passed into [BackupSectionInterceptor.importSection].
 */
enum class MiniAppConflictStrategy {
    OVERWRITE,
    KEEP_BOTH,
    SKIP_EXISTING,
}

/**
 * Structured output returned by [BackupSectionInterceptor.exportSection].
 */
data class MiniAppBackupExportResult(
    val payloadJson: String,
    val itemCount: Int = 0,
    val schemaVersion: Int,
)

/**
 * Structured outcome returned by [BackupSectionInterceptor.importSection].
 */
data class MiniAppBackupImportResult(
    val importedCount: Int = 0,
    val warnings: List<String> = emptyList(),
)

/**
 * Versioned backup contribution contract implemented by mini apps with persistent state.
 */
interface BackupSectionInterceptor {
    val appId: String
    val schemaVersion: Int
    val policy: MiniAppBackupPolicy
    val displayName: String
        get() = appId

    suspend fun countItems(storage: MiniAppStorage): Int = 0

    suspend fun exportJson(storage: MiniAppStorage): String?

    suspend fun exportSection(storage: MiniAppStorage): MiniAppBackupExportResult? {
        val json = exportJson(storage) ?: return null
        return MiniAppBackupExportResult(
            payloadJson = json,
            itemCount = countItems(storage),
            schemaVersion = schemaVersion,
        )
    }

    suspend fun importJson(
        storage: MiniAppStorage,
        payloadJson: String,
        schemaVersion: Int,
    )

    suspend fun importSection(
        storage: MiniAppStorage,
        payloadJson: String,
        schemaVersion: Int,
        strategy: MiniAppConflictStrategy = MiniAppConflictStrategy.SKIP_EXISTING,
    ): MiniAppBackupImportResult {
        importJson(storage, payloadJson, schemaVersion)
        return MiniAppBackupImportResult()
    }

    /**
     * Optional hook called after [importSection] so stateful repositories can reload
     * in-memory StateFlows and reschedule background reminders.
     */
    suspend fun onAfterRestore() {}
}

/**
 * P2P envelope sync hook allowing collaborative mini apps (e.g., Appointments, Shared Checklists)
 * to exchange encrypted state deltas over ZopHop's existing P2P transport.
 */
data class P2pMiniAppEnvelope(
    val appId: String,
    val peerId: String,
    val payloadJson: String,
    val direction: String,
)

interface MiniAppP2pEnvelopeInterceptor : PipelineInterceptor<P2pMiniAppEnvelope, Boolean> {
    val appId: String
    val isLocalOnly: Boolean
        get() = false
}

/**
 * Pure-KMP descriptor for a ZopHop mini app.
 *
 * UI slot contributions (Compose pickers, message actions, bubble accessories, call overlays,
 * standalone screens) live in `:core:ui-kmp` to keep this contract module strictly UI-free.
 */
interface MiniAppPlugin {
    val appId: String
    val displayName: String
    val description: String
    val version: String
        get() = "1.0.0"
    val apiVersion: Int
        get() = CURRENT_API_VERSION
    val requiredPermissions: Set<MiniAppPermission>
        get() = emptySet()
    val ownedCredentialTypes: Set<String>
        get() = emptySet()
    val isLocalOnly: Boolean
        get() = false
    val defaultEnabled: Boolean
        get() = true
    val resourceHints: MiniAppResourceHints
        get() = MiniAppResourceHints()
    val backupPolicy: MiniAppBackupPolicy
        get() = MiniAppBackupPolicy.EXCLUDED

    fun credentialSpecs(): List<CredentialSpec> = emptyList()

    fun backupInterceptor(): BackupSectionInterceptor? = null

    fun p2pEnvelopeInterceptors(): List<MiniAppP2pEnvelopeInterceptor> = emptyList()

    /**
     * Granular Desktop Companion permissions introduced by this mini app.
     * Automatically registered in [CompanionPermissionRegistry] when [MiniAppRegistry.register] is called.
     */
    fun companionPermissions(): List<CompanionPermissionSpec> = emptyList()

    fun capabilityScope(
        grantedPermissions: Set<MiniAppPermission> = requiredPermissions,
    ): MiniAppCapabilityScope =
        MiniAppCapabilityScope(
            appId = appId,
            grantedPermissions = grantedPermissions,
            ownedCredentialTypes = ownedCredentialTypes,
            isLocalOnly = isLocalOnly,
        )

    companion object {
        const val CURRENT_API_VERSION = 1
    }
}
