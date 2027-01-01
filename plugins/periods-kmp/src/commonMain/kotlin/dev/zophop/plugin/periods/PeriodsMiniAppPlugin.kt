package dev.zophop.plugin.periods

import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.miniapp.BackupSectionInterceptor
import dev.zophop.plugin.api.miniapp.CompanionPermissionSpec
import dev.zophop.plugin.api.miniapp.MiniAppBackupImportResult
import dev.zophop.plugin.api.miniapp.MiniAppBackupPolicy
import dev.zophop.plugin.api.miniapp.MiniAppConflictStrategy
import dev.zophop.plugin.api.miniapp.MiniAppP2pEnvelopeInterceptor
import dev.zophop.plugin.api.miniapp.MiniAppPermission
import dev.zophop.plugin.api.miniapp.MiniAppPlugin
import dev.zophop.plugin.api.miniapp.MiniAppResourceHints
import dev.zophop.plugin.api.miniapp.MiniAppStorage
import dev.zophop.plugin.api.miniapp.P2pMiniAppEnvelope
import dev.zophop.plugin.api.miniapp.PipelineInterceptor

/**
 * Privacy-first KMP [MiniAppPlugin] for period & ovulation tracking.
 * Disabled by default; users opt in and complete onboarding to start.
 */
object PeriodsMiniAppPlugin : MiniAppPlugin {
    const val APP_ID = "dev.zophop.miniapp.periods"
    const val CARD_TYPE_CYCLE_SHARE = "CYCLE_SHARE"
    const val CAP_PERIODS_VIEW = "PERIODS_VIEW"
    const val CAP_PERIODS_LOG = "PERIODS_LOG"
    const val CAP_PERIODS_SHARE = "PERIODS_SHARE"

    override val appId: String = APP_ID
    override val displayName: String = "Cycle Tracker"
    override val description: String =
        "Private period & ovulation tracker with BBT shift detection, discreet reminders, and opt-in partner sharing."
    override val version: String = "1.0.0"
    override val apiVersion: Int = MiniAppPlugin.CURRENT_API_VERSION
    override val isLocalOnly: Boolean = false
    override val defaultEnabled: Boolean = false
    override val backupPolicy: MiniAppBackupPolicy = MiniAppBackupPolicy.OPT_IN_ENCRYPTED
    override val resourceHints: MiniAppResourceHints =
        MiniAppResourceHints(
            requiresCamera = false,
            requiresMic = false,
            runsInBackground = true,
            usesNetwork = true,
        )
    override val requiredPermissions: Set<MiniAppPermission> =
        setOf(
            MiniAppPermission.PRIVATE_LOCAL_STORAGE,
            MiniAppPermission.CHAT_COMPOSER_ATTACH,
            MiniAppPermission.CHAT_RENDER_WIDGET,
            MiniAppPermission.CHAT_SEND_MESSAGE,
            MiniAppPermission.P2P_ENVELOPE_SYNC,
            MiniAppPermission.BACKUP_CONTRIBUTION,
        )

    @kotlin.concurrent.Volatile
    var activeRepository: PeriodRepository? = null

    override fun backupInterceptor(): BackupSectionInterceptor = PeriodsBackupInterceptor

    override fun p2pEnvelopeInterceptors(): List<MiniAppP2pEnvelopeInterceptor> =
        listOf(PeriodsP2pEnvelopeInterceptor)

    override fun companionPermissions(): List<CompanionPermissionSpec> =
        listOf(
            CompanionPermissionSpec(
                key = CAP_PERIODS_VIEW,
                title = "View Cycle Tracker",
                description = "View cycle calendar, predictions, and history on desktop",
                groupId = "miniapp_periods",
                groupTitle = "Cycle Tracker",
                iconKey = "spa",
                defaultGranted = false,
                appId = APP_ID,
                groupOrder = 50,
            ),
            CompanionPermissionSpec(
                key = CAP_PERIODS_LOG,
                title = "Log & Edit Cycles",
                description = "Log daily symptoms, BBT, and edit cycle settings on desktop",
                groupId = "miniapp_periods",
                groupTitle = "Cycle Tracker",
                iconKey = "edit",
                defaultGranted = false,
                appId = APP_ID,
                groupOrder = 50,
            ),
            CompanionPermissionSpec(
                key = CAP_PERIODS_SHARE,
                title = "Partner Cycle Sharing",
                description = "Configure and send partner cycle sharing updates",
                groupId = "miniapp_periods",
                groupTitle = "Cycle Tracker",
                iconKey = "share",
                defaultGranted = false,
                appId = APP_ID,
                groupOrder = 50,
            ),
        )
}

internal object PeriodsBackupInterceptor : BackupSectionInterceptor {
    override val appId: String = PeriodsMiniAppPlugin.APP_ID
    override val displayName: String = PeriodsMiniAppPlugin.displayName
    override val schemaVersion: Int = 1
    override val policy: MiniAppBackupPolicy = MiniAppBackupPolicy.OPT_IN_ENCRYPTED

    override suspend fun countItems(storage: MiniAppStorage): Int =
        storage.listKeys(PeriodRepository.KEY_CYCLE_PREFIX).size +
            storage.listKeys(PeriodRepository.KEY_LOG_PREFIX).size +
            storage.listKeys(PeriodRepository.KEY_PARTNER_PREFIX).size +
            storage.listKeys(PeriodRepository.KEY_INCOMING_PREFIX).size

    override suspend fun exportJson(storage: MiniAppStorage): String? {
        val cycles =
            storage.listKeys(PeriodRepository.KEY_CYCLE_PREFIX).mapNotNull { key ->
                storage.get(key)?.let { runCatching { AppJson.decodeFromString<PeriodCycleRecord>(it) }.getOrNull() }
            }
        val logs =
            storage.listKeys(PeriodRepository.KEY_LOG_PREFIX).mapNotNull { key ->
                storage.get(key)?.let { runCatching { AppJson.decodeFromString<DailyCycleLog>(it) }.getOrNull() }
            }
        val settings =
            storage.get(PeriodRepository.KEY_SETTINGS)?.let {
                runCatching { AppJson.decodeFromString<PeriodSettings>(it) }.getOrNull()
            } ?: PeriodSettings()
        val shares =
            storage.listKeys(PeriodRepository.KEY_PARTNER_PREFIX).mapNotNull { key ->
                storage.get(key)?.let { runCatching { AppJson.decodeFromString<PartnerShareConfig>(it) }.getOrNull() }
            }
        val incoming =
            storage.listKeys(PeriodRepository.KEY_INCOMING_PREFIX).mapNotNull { key ->
                storage.get(key)?.let { runCatching { AppJson.decodeFromString<SharedCycleSnapshot>(it) }.getOrNull() }
            }
        if (cycles.isEmpty() && logs.isEmpty() && shares.isEmpty() && incoming.isEmpty()) return null
        return AppJson.encodeToString(
            PeriodsBackupSnapshot(
                schemaVersion = schemaVersion,
                cycles = cycles,
                dailyLogs = logs,
                settings = settings,
                partnerShares = shares,
                incomingPartnerSnapshots = incoming,
            ),
        )
    }

    override suspend fun importJson(
        storage: MiniAppStorage,
        payloadJson: String,
        schemaVersion: Int,
    ) {
        importSection(storage, payloadJson, schemaVersion, MiniAppConflictStrategy.OVERWRITE)
    }

    override suspend fun importSection(
        storage: MiniAppStorage,
        payloadJson: String,
        schemaVersion: Int,
        strategy: MiniAppConflictStrategy,
    ): MiniAppBackupImportResult {
        val snapshot =
            runCatching { AppJson.decodeFromString<PeriodsBackupSnapshot>(payloadJson) }
                .getOrElse { err ->
                    return MiniAppBackupImportResult(
                        importedCount = 0,
                        warnings = listOf("Failed to decode $displayName backup payload: ${err.message ?: "invalid JSON"}"),
                    )
                }
        val warnings = mutableListOf<String>()
        var imported = 0
        var skippedDateLogs = 0

        val existingCycleKeys = storage.listKeys(PeriodRepository.KEY_CYCLE_PREFIX).toMutableSet()
        snapshot.cycles.forEach { cycle ->
            val key = PeriodRepository.keyForCycle(cycle.id)
            val exists = key in existingCycleKeys
            when (strategy) {
                MiniAppConflictStrategy.OVERWRITE -> {
                    storage.put(key, AppJson.encodeToString(cycle))
                    existingCycleKeys.add(key)
                    imported++
                }
                MiniAppConflictStrategy.SKIP_EXISTING -> {
                    if (!exists) {
                        storage.put(key, AppJson.encodeToString(cycle))
                        existingCycleKeys.add(key)
                        imported++
                    }
                }
                MiniAppConflictStrategy.KEEP_BOTH -> {
                    val finalCycle =
                        if (!exists) {
                            cycle
                        } else {
                            var copyIdx = 1
                            var newId = "${cycle.id}_copy_$copyIdx"
                            while (PeriodRepository.keyForCycle(newId) in existingCycleKeys) {
                                copyIdx++
                                newId = "${cycle.id}_copy_$copyIdx"
                            }
                            cycle.copy(id = newId)
                        }
                    val finalKey = PeriodRepository.keyForCycle(finalCycle.id)
                    storage.put(finalKey, AppJson.encodeToString(finalCycle))
                    existingCycleKeys.add(finalKey)
                    imported++
                }
            }
        }

        val existingLogKeys = storage.listKeys(PeriodRepository.KEY_LOG_PREFIX).toMutableSet()
        snapshot.dailyLogs.forEach { log ->
            val key = PeriodRepository.keyForLog(log.epochDay)
            val exists = key in existingLogKeys
            if (strategy == MiniAppConflictStrategy.OVERWRITE || !exists) {
                storage.put(key, AppJson.encodeToString(log))
                existingLogKeys.add(key)
                imported++
            } else if (strategy == MiniAppConflictStrategy.KEEP_BOTH) {
                // Daily logs are uniquely keyed by calendar day, so keep the local entry.
                skippedDateLogs++
            }
        }
        if (skippedDateLogs > 0) {
            warnings.add(
                "$displayName: kept local entries for $skippedDateLogs existing daily log(s) (date-keyed).",
            )
        }

        val existingShareKeys = storage.listKeys(PeriodRepository.KEY_PARTNER_PREFIX).toMutableSet()
        snapshot.partnerShares.forEach { share ->
            val key = PeriodRepository.keyForPartner(share.peerId)
            val exists = key in existingShareKeys
            if (strategy == MiniAppConflictStrategy.OVERWRITE || !exists) {
                storage.put(key, AppJson.encodeToString(share))
                existingShareKeys.add(key)
                imported++
            }
        }

        val existingIncomingKeys = storage.listKeys(PeriodRepository.KEY_INCOMING_PREFIX).toMutableSet()
        snapshot.incomingPartnerSnapshots.forEach { inc ->
            val key = PeriodRepository.keyForIncoming(inc.peerId)
            val exists = key in existingIncomingKeys
            if (strategy == MiniAppConflictStrategy.OVERWRITE || !exists) {
                storage.put(key, AppJson.encodeToString(inc))
                existingIncomingKeys.add(key)
                imported++
            }
        }

        val hasExistingSettings = storage.get(PeriodRepository.KEY_SETTINGS) != null
        if (strategy == MiniAppConflictStrategy.OVERWRITE || !hasExistingSettings) {
            storage.put(PeriodRepository.KEY_SETTINGS, AppJson.encodeToString(snapshot.settings))
        }

        return MiniAppBackupImportResult(importedCount = imported, warnings = warnings)
    }

    override suspend fun onAfterRestore() {
        PeriodsMiniAppPlugin.activeRepository?.rehydrateFromStorage()
    }
}

internal object PeriodsP2pEnvelopeInterceptor : MiniAppP2pEnvelopeInterceptor {
    override val id: String = "periods_p2p_sync"
    override val appId: String = PeriodsMiniAppPlugin.APP_ID

    override suspend fun intercept(
        chain: PipelineInterceptor.Chain<P2pMiniAppEnvelope, Boolean>,
    ): Boolean {
        val envelope = chain.request
        if (envelope.appId != PeriodsMiniAppPlugin.APP_ID) return chain.proceed(envelope)
        val repo = PeriodsMiniAppPlugin.activeRepository ?: return false
        val syncEnvelope =
            runCatching { AppJson.decodeFromString<CycleSyncEnvelope>(envelope.payloadJson) }
                .getOrNull() ?: return false
        repo.applyRemoteEnvelope(envelope.peerId, syncEnvelope)
        return true
    }
}
