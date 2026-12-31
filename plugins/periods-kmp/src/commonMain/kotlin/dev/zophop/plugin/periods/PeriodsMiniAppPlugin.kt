package dev.zophop.plugin.periods

import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.miniapp.BackupSectionInterceptor
import dev.zophop.plugin.api.miniapp.MiniAppBackupPolicy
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
}

internal object PeriodsBackupInterceptor : BackupSectionInterceptor {
    override val appId: String = PeriodsMiniAppPlugin.APP_ID
    override val schemaVersion: Int = 1
    override val policy: MiniAppBackupPolicy = MiniAppBackupPolicy.OPT_IN_ENCRYPTED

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
        if (cycles.isEmpty() && logs.isEmpty() && shares.isEmpty()) return null
        return AppJson.encodeToString(
            PeriodsBackupSnapshot(
                schemaVersion = schemaVersion,
                cycles = cycles,
                dailyLogs = logs,
                settings = settings,
                partnerShares = shares,
            ),
        )
    }

    override suspend fun importJson(
        storage: MiniAppStorage,
        payloadJson: String,
        schemaVersion: Int,
    ) {
        val snapshot =
            runCatching { AppJson.decodeFromString<PeriodsBackupSnapshot>(payloadJson) }.getOrNull() ?: return
        snapshot.cycles.forEach { cycle ->
            storage.put(PeriodRepository.keyForCycle(cycle.id), AppJson.encodeToString(cycle))
        }
        snapshot.dailyLogs.forEach { log ->
            storage.put(PeriodRepository.keyForLog(log.epochDay), AppJson.encodeToString(log))
        }
        snapshot.partnerShares.forEach { share ->
            storage.put(PeriodRepository.keyForPartner(share.peerId), AppJson.encodeToString(share))
        }
        storage.put(PeriodRepository.KEY_SETTINGS, AppJson.encodeToString(snapshot.settings))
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
