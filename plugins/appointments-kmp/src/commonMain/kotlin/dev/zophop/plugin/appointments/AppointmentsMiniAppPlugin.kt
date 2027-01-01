package dev.zophop.plugin.appointments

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
 * First-class standalone KMP [MiniAppPlugin] for scheduling, sharing, and tracking
 * personal & collaborative appointment reminders across ZopHop chats.
 */
object AppointmentsMiniAppPlugin : MiniAppPlugin {
    const val APP_ID = "dev.zophop.miniapp.appointments"
    const val CARD_TYPE_APPOINTMENT = "APPOINTMENT"
    const val CAP_EVENTS_VIEW = "EVENTS_VIEW"
    const val CAP_EVENTS_MANAGE = "EVENTS_MANAGE"
    const val CAP_EVENTS_SHARE = "EVENTS_SHARE"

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

    override fun companionPermissions(): List<CompanionPermissionSpec> =
        listOf(
            CompanionPermissionSpec(
                key = CAP_EVENTS_VIEW,
                title = "View Events",
                description = "View upcoming, completed, and cancelled events on desktop",
                groupId = "miniapp_events",
                groupTitle = "Events",
                iconKey = "event",
                defaultGranted = true,
                appId = APP_ID,
                groupOrder = 60,
            ),
            CompanionPermissionSpec(
                key = CAP_EVENTS_MANAGE,
                title = "Create & Edit Events",
                description = "Create, reschedule, complete, or cancel events from desktop",
                groupId = "miniapp_events",
                groupTitle = "Events",
                iconKey = "edit",
                defaultGranted = true,
                appId = APP_ID,
                groupOrder = 60,
            ),
            CompanionPermissionSpec(
                key = CAP_EVENTS_SHARE,
                title = "Share & RSVP Events",
                description = "Share event cards in chat and send RSVP updates",
                groupId = "miniapp_events",
                groupTitle = "Events",
                iconKey = "share",
                defaultGranted = true,
                appId = APP_ID,
                groupOrder = 60,
            ),
        )
}

internal object AppointmentsBackupInterceptor : BackupSectionInterceptor {
    override val appId: String = AppointmentsMiniAppPlugin.APP_ID
    override val displayName: String = AppointmentsMiniAppPlugin.displayName
    override val schemaVersion: Int = 1
    override val policy: MiniAppBackupPolicy = MiniAppBackupPolicy.INCLUDED_BY_DEFAULT

    override suspend fun countItems(storage: MiniAppStorage): Int =
        storage.listKeys(AppointmentRepository.KEY_PREFIX).size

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
        importSection(storage, payloadJson, schemaVersion, MiniAppConflictStrategy.OVERWRITE)
    }

    override suspend fun importSection(
        storage: MiniAppStorage,
        payloadJson: String,
        schemaVersion: Int,
        strategy: MiniAppConflictStrategy,
    ): MiniAppBackupImportResult {
        val snapshot =
            runCatching { AppJson.decodeFromString<AppointmentsBackupSnapshot>(payloadJson) }
                .getOrElse { err ->
                    return MiniAppBackupImportResult(
                        importedCount = 0,
                        warnings = listOf("Failed to decode $displayName backup payload: ${err.message ?: "invalid JSON"}"),
                    )
                }
        val existingKeys = storage.listKeys(AppointmentRepository.KEY_PREFIX).toMutableSet()
        var imported = 0
        snapshot.records.forEach { record ->
            val targetKey = AppointmentRepository.keyFor(record.id)
            val exists = targetKey in existingKeys
            when (strategy) {
                MiniAppConflictStrategy.OVERWRITE -> {
                    storage.put(targetKey, AppJson.encodeToString(record))
                    existingKeys.add(targetKey)
                    imported++
                }
                MiniAppConflictStrategy.SKIP_EXISTING -> {
                    if (!exists) {
                        storage.put(targetKey, AppJson.encodeToString(record))
                        existingKeys.add(targetKey)
                        imported++
                    }
                }
                MiniAppConflictStrategy.KEEP_BOTH -> {
                    val finalRecord =
                        if (!exists) {
                            record
                        } else {
                            var copyIdx = 1
                            var newId = "${record.id}_copy_$copyIdx"
                            while (AppointmentRepository.keyFor(newId) in existingKeys) {
                                copyIdx++
                                newId = "${record.id}_copy_$copyIdx"
                            }
                            record.copy(id = newId, title = "${record.title} (Imported)")
                        }
                    val finalKey = AppointmentRepository.keyFor(finalRecord.id)
                    storage.put(finalKey, AppJson.encodeToString(finalRecord))
                    existingKeys.add(finalKey)
                    imported++
                }
            }
        }
        return MiniAppBackupImportResult(importedCount = imported)
    }

    override suspend fun onAfterRestore() {
        AppointmentsMiniAppPlugin.activeRepository?.rehydrateFromStorage()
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
