package dev.zophop.plugin.appointments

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
 * First-class standalone KMP [MiniAppPlugin] for scheduling, sharing, and tracking
 * personal & collaborative appointment reminders across ZopHop chats.
 */
object AppointmentsMiniAppPlugin : MiniAppPlugin {
    const val APP_ID = "dev.zophop.miniapp.appointments"
    const val CARD_TYPE_APPOINTMENT = "APPOINTMENT"

    override val appId: String = APP_ID
    override val displayName: String = "Events"
    override val description: String =
        "Schedule personal or shared event reminders with recurrence, rescheduling, and RSVP sync."
    override val version: String = "1.0.0"
    override val apiVersion: Int = MiniAppPlugin.CURRENT_API_VERSION
    override val isLocalOnly: Boolean = false
    override val backupPolicy: MiniAppBackupPolicy = MiniAppBackupPolicy.INCLUDED_BY_DEFAULT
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
    var activeRepository: AppointmentRepository? = null

    override fun backupInterceptor(): BackupSectionInterceptor = AppointmentsBackupInterceptor

    override fun p2pEnvelopeInterceptors(): List<MiniAppP2pEnvelopeInterceptor> =
        listOf(AppointmentsP2pEnvelopeInterceptor)
}

internal object AppointmentsBackupInterceptor : BackupSectionInterceptor {
    override val appId: String = AppointmentsMiniAppPlugin.APP_ID
    override val schemaVersion: Int = 1
    override val policy: MiniAppBackupPolicy = MiniAppBackupPolicy.INCLUDED_BY_DEFAULT

    override suspend fun exportJson(storage: MiniAppStorage): String? {
        val keys = storage.listKeys(AppointmentRepository.KEY_PREFIX)
        if (keys.isEmpty()) return null
        val records =
            keys.mapNotNull { key ->
                val raw = storage.get(key) ?: return@mapNotNull null
                runCatching { AppJson.decodeFromString<AppointmentRecord>(raw) }.getOrNull()
            }
        if (records.isEmpty()) return null
        return AppJson.encodeToString(AppointmentsBackupSnapshot(schemaVersion = schemaVersion, records = records))
    }

    override suspend fun importJson(
        storage: MiniAppStorage,
        payloadJson: String,
        schemaVersion: Int,
    ) {
        val snapshot = runCatching { AppJson.decodeFromString<AppointmentsBackupSnapshot>(payloadJson) }.getOrNull() ?: return
        snapshot.records.forEach { record ->
            storage.put(AppointmentRepository.keyFor(record.id), AppJson.encodeToString(record))
        }
    }
}

internal object AppointmentsP2pEnvelopeInterceptor : MiniAppP2pEnvelopeInterceptor {
    override val id: String = "appointments_p2p_sync"
    override val appId: String = AppointmentsMiniAppPlugin.APP_ID

    override suspend fun intercept(
        chain: PipelineInterceptor.Chain<P2pMiniAppEnvelope, Boolean>,
    ): Boolean {
        val envelope = chain.request
        if (envelope.appId != AppointmentsMiniAppPlugin.APP_ID) return chain.proceed(envelope)
        val repo = AppointmentsMiniAppPlugin.activeRepository ?: return false
        val syncEnvelope =
            runCatching { AppJson.decodeFromString<AppointmentSyncEnvelope>(envelope.payloadJson) }
                .getOrNull() ?: return false
        repo.applyRemoteEnvelope(envelope.peerId, syncEnvelope)
        return true
    }
}
