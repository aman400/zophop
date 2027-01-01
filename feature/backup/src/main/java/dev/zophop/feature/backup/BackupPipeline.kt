package dev.zophop.feature.backup

import dev.zophop.plugin.api.miniapp.BackupSectionInterceptor
import dev.zophop.plugin.api.miniapp.InterceptorFailurePolicy
import dev.zophop.plugin.api.miniapp.InterceptorTelemetry
import dev.zophop.plugin.api.miniapp.MiniAppBackupPolicy
import dev.zophop.plugin.api.miniapp.MiniAppConflictStrategy
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.api.miniapp.MiniAppStorage
import dev.zophop.plugin.api.miniapp.PipelineInterceptor
import dev.zophop.plugin.api.miniapp.RealInterceptorChain

/**
 * Shared request context passed through [BackupExportChain] so mini apps
 * can contribute versioned state payloads alongside core backup sections.
 */
data class BackupExportContext(
    val isEncrypted: Boolean,
    val includeMiniApps: Boolean,
    val selectedMiniAppIds: Set<String>?,
    val storageProvider: (appId: String) -> MiniAppStorage?,
    val isEnabledProvider: (appId: String) -> Boolean = { MiniAppRegistry.isEnabled(it) },
    val allowOptInEncryptedUnencrypted: Boolean = false,
)

/**
 * Accumulated result produced by [BackupExportChain].
 */
data class BackupExportResult(
    val miniAppSections: MutableMap<String, MiniAppBackupPayload> = linkedMapOf(),
    val itemCountsByAppId: MutableMap<String, Int> = linkedMapOf(),
    val warnings: MutableList<String> = mutableListOf(),
)

/**
 * Shared request context passed through [BackupRestoreChain] so mini apps
 * can merge restored payloads and rehydrate live repositories.
 */
data class BackupRestoreContext(
    val strategy: ImportConflictStrategy,
    val restoreMiniApps: Boolean,
    val selectedMiniAppIds: Set<String>?,
    val incomingSections: Map<String, MiniAppBackupPayload>,
    val storageProvider: (appId: String) -> MiniAppStorage?,
    val isEnabledProvider: (appId: String) -> Boolean = { MiniAppRegistry.isEnabled(it) },
)

/**
 * Accumulated result produced by [BackupRestoreChain].
 */
data class BackupRestoreResult(
    val restoredCountsByAppId: MutableMap<String, Int> = linkedMapOf(),
    val warnings: MutableList<String> = mutableListOf(),
    val missingPluginAppIds: MutableList<String> = mutableListOf(),
    val disabledPluginAppIds: MutableList<String> = mutableListOf(),
) {
    val restoredAppsCount: Int get() = restoredCountsByAppId.size
}

/**
 * Maps backup [ImportConflictStrategy] onto the KMP [MiniAppConflictStrategy] contract.
 */
fun ImportConflictStrategy.toMiniAppStrategy(): MiniAppConflictStrategy =
    when (this) {
        ImportConflictStrategy.OVERWRITE -> MiniAppConflictStrategy.OVERWRITE
        ImportConflictStrategy.KEEP_BOTH -> MiniAppConflictStrategy.KEEP_BOTH
        ImportConflictStrategy.SKIP_EXISTING -> MiniAppConflictStrategy.SKIP_EXISTING
    }

/**
 * Adapts a [BackupSectionInterceptor] into a fault-isolated [PipelineInterceptor]
 * for [BackupChain.runExport].
 */
class MiniAppBackupPipelineAdapter(
    private val interceptor: BackupSectionInterceptor,
    override val timeoutMs: Long = DEFAULT_BACKUP_TIMEOUT_MS,
) : PipelineInterceptor<BackupExportContext, BackupExportResult> {
    override val id: String = "backup_export:${interceptor.appId}"
    override val failurePolicy: InterceptorFailurePolicy = InterceptorFailurePolicy.SKIP_AND_PROCEED

    override fun appliesTo(request: BackupExportContext): Boolean {
        val selected = request.selectedMiniAppIds
        val allowedBySelection =
            if (selected != null) {
                interceptor.appId in selected
            } else {
                interceptor.policy == MiniAppBackupPolicy.INCLUDED_BY_DEFAULT &&
                    request.isEnabledProvider(interceptor.appId)
            }
        val allowedByEncryption =
            interceptor.policy != MiniAppBackupPolicy.OPT_IN_ENCRYPTED ||
                request.isEncrypted ||
                request.allowOptInEncryptedUnencrypted
        return request.includeMiniApps &&
            interceptor.policy != MiniAppBackupPolicy.EXCLUDED &&
            allowedBySelection &&
            allowedByEncryption
    }

    override suspend fun intercept(
        chain: PipelineInterceptor.Chain<BackupExportContext, BackupExportResult>,
    ): BackupExportResult {
        val ctx = chain.request
        val storage = ctx.storageProvider(interceptor.appId)
        val result = chain.proceed(ctx)
        val exported = storage?.let { interceptor.exportSection(it) }
        if (exported != null && exported.payloadJson.isNotBlank()) {
            val count = exported.itemCount.coerceAtLeast(0)
            result.miniAppSections[interceptor.appId] =
                MiniAppBackupPayload(
                    schemaVersion = exported.schemaVersion,
                    payloadJson = exported.payloadJson,
                    itemCount = count,
                    displayName = interceptor.displayName,
                )
            result.itemCountsByAppId[interceptor.appId] = count
        }
        return result
    }

    companion object {
        const val DEFAULT_BACKUP_TIMEOUT_MS = 15_000L
    }
}

/**
 * Adapts a [BackupSectionInterceptor] into a fault-isolated [PipelineInterceptor]
 * for [BackupChain.runRestore].
 */
class MiniAppRestorePipelineAdapter(
    private val interceptor: BackupSectionInterceptor,
    override val timeoutMs: Long = MiniAppBackupPipelineAdapter.DEFAULT_BACKUP_TIMEOUT_MS,
) : PipelineInterceptor<BackupRestoreContext, BackupRestoreResult> {
    override val id: String = "backup_restore:${interceptor.appId}"
    override val failurePolicy: InterceptorFailurePolicy = InterceptorFailurePolicy.SKIP_AND_PROCEED

    override fun appliesTo(request: BackupRestoreContext): Boolean {
        if (!request.restoreMiniApps) return false
        val selected = request.selectedMiniAppIds
        if (selected != null && interceptor.appId !in selected) return false
        return request.incomingSections.containsKey(interceptor.appId)
    }

    override suspend fun intercept(
        chain: PipelineInterceptor.Chain<BackupRestoreContext, BackupRestoreResult>,
    ): BackupRestoreResult {
        val ctx = chain.request
        val payload = ctx.incomingSections[interceptor.appId]
        val result = chain.proceed(ctx)
        if (payload != null) {
            val storage = ctx.storageProvider(interceptor.appId)
            if (storage == null) {
                result.warnings.add("Skipped ${interceptor.displayName}: local mini-app storage unavailable.")
            } else {
                val importResult =
                    interceptor.importSection(
                        storage = storage,
                        payloadJson = payload.payloadJson,
                        schemaVersion = payload.schemaVersion,
                        strategy = ctx.strategy.toMiniAppStrategy(),
                    )
                result.restoredCountsByAppId[interceptor.appId] = importResult.importedCount
                result.warnings.addAll(importResult.warnings)
                interceptor.onAfterRestore()
                if (!ctx.isEnabledProvider(interceptor.appId)) {
                    result.disabledPluginAppIds.add(interceptor.appId)
                    result.warnings.add(
                        "Restored data for ${interceptor.displayName} (currently disabled — enable it in Apps to view).",
                    )
                }
            }
        }
        return result
    }
}

/**
 * Orchestrates fault-isolated mini-app backup export & restore chains using [RealInterceptorChain].
 */
object BackupChain {
    suspend fun runExport(
        context: BackupExportContext,
        interceptors: List<BackupSectionInterceptor> = MiniAppRegistry.getAllBackupInterceptors(),
    ): BackupExportResult {
        if (!context.includeMiniApps || interceptors.isEmpty()) return BackupExportResult()
        val result = BackupExportResult()
        // Record warnings for OPT_IN_ENCRYPTED apps skipped on unencrypted export when explicitly selected.
        context.selectedMiniAppIds?.let { selected ->
            interceptors
                .filter { shouldWarnSkippedOptIn(it, selected, context) }
                .forEach { interceptor ->
                    result.warnings.add(
                        "Skipped ${interceptor.displayName}: encrypted export required (or confirm unencrypted export).",
                    )
                }
        }
        val adapters = interceptors.map { MiniAppBackupPipelineAdapter(it) }
        val onTelemetry: (InterceptorTelemetry) -> Unit = { telemetry ->
            if (!telemetry.succeeded && !telemetry.skippedByPredicate) {
                val appId = telemetry.interceptorId.removePrefix("backup_export:")
                val label = interceptors.firstOrNull { it.appId == appId }?.displayName ?: appId
                result.warnings.add(
                    "Backup failed for $label (${telemetry.errorMessage ?: "unknown error"}); continuing with remaining data.",
                )
            }
        }
        return RealInterceptorChain.execute(
            interceptors = adapters,
            request = context,
            onTelemetry = onTelemetry,
            terminalHandler = { result },
        )
    }

    private fun shouldWarnSkippedOptIn(
        interceptor: BackupSectionInterceptor,
        selectedIds: Set<String>,
        context: BackupExportContext,
    ): Boolean {
        val isSelectedOptIn =
            interceptor.appId in selectedIds && interceptor.policy == MiniAppBackupPolicy.OPT_IN_ENCRYPTED
        return isSelectedOptIn && !context.isEncrypted && !context.allowOptInEncryptedUnencrypted
    }

    suspend fun runRestore(
        context: BackupRestoreContext,
        interceptors: List<BackupSectionInterceptor> = MiniAppRegistry.getAllBackupInterceptors(),
    ): BackupRestoreResult {
        if (!context.restoreMiniApps || context.incomingSections.isEmpty()) return BackupRestoreResult()
        val result = BackupRestoreResult()
        val registeredById = interceptors.associateBy { it.appId }
        val targetAppIds =
            context.selectedMiniAppIds?.let { sel -> context.incomingSections.keys.filter { it in sel } }
                ?: context.incomingSections.keys.toList()
        targetAppIds.forEach { appId ->
            if (appId !in registeredById) {
                val label = context.incomingSections[appId]?.displayName?.ifBlank { appId } ?: appId
                result.missingPluginAppIds.add(appId)
                result.warnings.add("Skipped backup data for $label (app not installed on this device).")
            }
        }
        val adapters = interceptors.map { MiniAppRestorePipelineAdapter(it) }
        val onTelemetry: (InterceptorTelemetry) -> Unit = { telemetry ->
            if (!telemetry.succeeded && !telemetry.skippedByPredicate) {
                val appId = telemetry.interceptorId.removePrefix("backup_restore:")
                val label = registeredById[appId]?.displayName ?: appId
                result.warnings.add(
                    "Restore failed for $label (${telemetry.errorMessage ?: "unknown error"}); continuing with remaining data.",
                )
            }
        }
        return RealInterceptorChain.execute(
            interceptors = adapters,
            request = context,
            onTelemetry = onTelemetry,
            terminalHandler = { result },
        )
    }

    /**
     * Collects metadata and current item counts for all backup-capable mini apps.
     */
    suspend fun collectAvailableMiniApps(
        storageProvider: (appId: String) -> MiniAppStorage?,
        interceptors: List<BackupSectionInterceptor> = MiniAppRegistry.getAllBackupInterceptors(),
        isEnabledProvider: (appId: String) -> Boolean = { MiniAppRegistry.isEnabled(it) },
    ): List<MiniAppBackupInfo> =
        interceptors
            .filter { it.policy != MiniAppBackupPolicy.EXCLUDED }
            .map { interceptor ->
                val count =
                    runCatching {
                        val storage = storageProvider(interceptor.appId) ?: return@runCatching 0
                        interceptor.countItems(storage)
                    }.getOrDefault(0)
                MiniAppBackupInfo(
                    appId = interceptor.appId,
                    displayName = interceptor.displayName,
                    policy = interceptor.policy,
                    itemCount = count,
                    isEnabled = isEnabledProvider(interceptor.appId),
                )
            }
}
