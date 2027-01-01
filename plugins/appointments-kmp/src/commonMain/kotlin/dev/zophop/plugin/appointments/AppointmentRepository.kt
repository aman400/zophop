package dev.zophop.plugin.appointments

import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.miniapp.MiniAppEvent
import dev.zophop.plugin.api.miniapp.MiniAppEventBus
import dev.zophop.plugin.api.miniapp.MiniAppStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface AppointmentReminderHook {
    fun onSchedule(record: AppointmentRecord)

    fun onCancel(appointmentId: String)

    object NoOp : AppointmentReminderHook {
        override fun onSchedule(record: AppointmentRecord) {}

        override fun onCancel(appointmentId: String) {}
    }
}

interface AppointmentSyncHook {
    suspend fun onSendEnvelope(
        peerId: String,
        envelopeJson: String,
    ): Boolean

    suspend fun onUpdateCardMessage(
        messageId: String,
        cardPayload: AppointmentCardPayload,
    ) {}

    object NoOp : AppointmentSyncHook {
        override suspend fun onSendEnvelope(
            peerId: String,
            envelopeJson: String,
        ): Boolean = false
    }
}

/**
 * Pure-KMP repository storing encrypted [AppointmentRecord] JSON inside [MiniAppStorage]
 * under key prefix `appt:<id>`. Maintains a reactive [StateFlow] hydrated lazily from storage.
 */
class AppointmentRepository(
    private val storage: MiniAppStorage,
    private val nowMs: () -> Long = ::appointmentCurrentEpochMillis,
    private val eventBus: MiniAppEventBus = MiniAppEventBus.global,
) {
    private val mutex = Mutex()
    private var hydrated = false
    private val _records = MutableStateFlow<List<AppointmentRecord>>(emptyList())
    val records: StateFlow<List<AppointmentRecord>> = _records.asStateFlow()

    @kotlin.concurrent.Volatile
    var reminderHook: AppointmentReminderHook = AppointmentReminderHook.NoOp

    @kotlin.concurrent.Volatile
    var syncHook: AppointmentSyncHook = AppointmentSyncHook.NoOp

    suspend fun hydrateIfNeeded() {
        mutex.withLock {
            if (hydrated) return
            val keys = storage.listKeys(KEY_PREFIX)
            val loaded =
                keys.mapNotNull { key ->
                    val raw = storage.get(key) ?: return@mapNotNull null
                    runCatching { AppJson.decodeFromString<AppointmentRecord>(raw) }.getOrNull()
                }
            _records.value = loaded.sortedBy { it.startAtMs }
            hydrated = true
        }
    }

    /**
     * Reloads appointment state from [storage] after a backup restore and refreshes reminders.
     */
    suspend fun rehydrateFromStorage() {
        mutex.withLock {
            hydrated = false
        }
        hydrateIfNeeded()
        val now = nowMs()
        _records.value.forEach { record ->
            val trigger = record.effectiveReminderTriggerAtMs(now)
            if (record.status == AppointmentStatus.UPCOMING && !record.reminderDismissed && trigger != null && trigger > now) {
                reminderHook.onSchedule(record)
            } else {
                reminderHook.onCancel(record.id)
            }
        }
    }

    suspend fun getById(id: String): AppointmentRecord? {
        hydrateIfNeeded()
        return _records.value.firstOrNull { it.id == id }
    }

    suspend fun createOrUpdate(
        record: AppointmentRecord,
        syncToPeer: Boolean = false,
        syncAction: String = AppointmentSyncAction.UPSERT,
    ): AppointmentRecord {
        hydrateIfNeeded()
        val now = nowMs()
        val reminderAt =
            if (record.reminderAtMs > 0L) {
                record.reminderAtMs
            } else {
                AppointmentRecurrence.computeReminderAtMs(record.startAtMs, record.reminderOffsetMinutes)
            }
        val normalized =
            record.copy(
                reminderAtMs = reminderAt,
                updatedAtMs = if (record.updatedAtMs > 0L) record.updatedAtMs else now,
            )
        saveInternal(normalized)
        if (normalized.status == AppointmentStatus.UPCOMING && normalized.effectiveReminderTriggerAtMs(now)?.let { it > now } == true) {
            reminderHook.onSchedule(normalized)
        } else {
            reminderHook.onCancel(normalized.id)
        }
        emitEvent("appointment_upserted", normalized)
        if (syncToPeer && normalized.peerId.isNotBlank()) {
            sendSyncUpdate(normalized, syncAction)
        }
        return normalized
    }

    suspend fun completeOccurrence(
        id: String,
        syncToPeer: Boolean = true,
    ): AppointmentRecord? {
        hydrateIfNeeded()
        val current = _records.value.firstOrNull { it.id == id } ?: return null
        val now = nowMs()
        val nextWindow =
            if (current.isRecurring) {
                AppointmentRecurrence.computeNextOccurrence(
                    startAtMs = current.startAtMs,
                    endAtMs = current.endAtMs,
                    reminderOffsetMinutes = current.reminderOffsetMinutes,
                    rule = current.recurrenceRule,
                    recurrenceEndAtMs = current.recurrenceEndAtMs,
                )
            } else {
                null
            }
        val updated =
            if (nextWindow != null) {
                current.copy(
                    startAtMs = nextWindow.startAtMs,
                    endAtMs = nextWindow.endAtMs,
                    reminderAtMs = nextWindow.reminderAtMs,
                    snoozedUntilMs = 0L,
                    reminderDismissed = false,
                    status = AppointmentStatus.UPCOMING,
                    updatedAtMs = now,
                )
            } else {
                current.copy(
                    status = AppointmentStatus.COMPLETED,
                    snoozedUntilMs = 0L,
                    reminderDismissed = true,
                    updatedAtMs = now,
                )
            }
        saveInternal(updated)
        if (updated.status == AppointmentStatus.UPCOMING && updated.effectiveReminderTriggerAtMs(now)?.let { it > now } == true) {
            reminderHook.onSchedule(updated)
        } else {
            reminderHook.onCancel(updated.id)
        }
        emitEvent(
            if (nextWindow != null) "appointment_occurrence_advanced" else "appointment_completed",
            updated,
        )
        if (updated.messageId.isNotBlank()) {
            syncHook.onUpdateCardMessage(updated.messageId, updated.toCardPayload())
        }
        if (syncToPeer && updated.peerId.isNotBlank()) {
            sendSyncUpdate(updated, AppointmentSyncAction.STATUS_UPDATE)
        }
        return updated
    }

    suspend fun reschedule(
        id: String,
        startAtMs: Long,
        endAtMs: Long,
        reminderOffsetMinutes: Int,
        recurrenceRule: String,
        recurrenceEndAtMs: Long,
        location: String,
        notes: String,
        syncToPeer: Boolean = true,
    ): AppointmentRecord? {
        hydrateIfNeeded()
        val current = _records.value.firstOrNull { it.id == id } ?: return null
        val now = nowMs()
        val nextRsvp =
            if (current.isCreator) AppointmentRsvpStatus.ACCEPTED else AppointmentRsvpStatus.PENDING
        val updated =
            current.copy(
                startAtMs = startAtMs,
                endAtMs = endAtMs,
                reminderOffsetMinutes = reminderOffsetMinutes,
                reminderAtMs = AppointmentRecurrence.computeReminderAtMs(startAtMs, reminderOffsetMinutes),
                snoozedUntilMs = 0L,
                recurrenceRule = recurrenceRule,
                recurrenceEndAtMs = recurrenceEndAtMs,
                location = location.trim(),
                notes = notes.trim(),
                status = AppointmentStatus.UPCOMING,
                rsvpStatus = nextRsvp,
                reminderDismissed = false,
                updatedAtMs = now,
            )
        saveInternal(updated)
        reminderHook.onSchedule(updated)
        emitEvent("appointment_rescheduled", updated)
        if (updated.messageId.isNotBlank()) {
            syncHook.onUpdateCardMessage(updated.messageId, updated.toCardPayload())
        }
        if (syncToPeer && updated.peerId.isNotBlank()) {
            sendSyncUpdate(updated, AppointmentSyncAction.RESCHEDULE)
        }
        return updated
    }

    suspend fun updateRsvp(
        id: String,
        rsvpStatus: String,
        syncToPeer: Boolean = true,
    ): AppointmentRecord? {
        hydrateIfNeeded()
        val current = _records.value.firstOrNull { it.id == id } ?: return null
        val updated =
            current.copy(
                rsvpStatus = rsvpStatus.trim().uppercase(),
                updatedAtMs = nowMs(),
            )
        saveInternal(updated)
        emitEvent("appointment_rsvp_updated", updated)
        if (updated.messageId.isNotBlank()) {
            syncHook.onUpdateCardMessage(updated.messageId, updated.toCardPayload())
        }
        if (syncToPeer && updated.peerId.isNotBlank()) {
            sendSyncUpdate(updated, AppointmentSyncAction.RSVP_UPDATE)
        }
        return updated
    }

    suspend fun cancel(
        id: String,
        cancelSeries: Boolean = true,
        syncToPeer: Boolean = true,
    ): AppointmentRecord? {
        hydrateIfNeeded()
        val current = _records.value.firstOrNull { it.id == id } ?: return null
        if (!cancelSeries && current.isRecurring) {
            return completeOccurrence(id, syncToPeer = syncToPeer)
        }
        val updated =
            current.copy(
                status = AppointmentStatus.CANCELLED,
                snoozedUntilMs = 0L,
                reminderDismissed = true,
                updatedAtMs = nowMs(),
            )
        saveInternal(updated)
        reminderHook.onCancel(updated.id)
        emitEvent("appointment_cancelled", updated)
        if (updated.messageId.isNotBlank()) {
            syncHook.onUpdateCardMessage(updated.messageId, updated.toCardPayload())
        }
        if (syncToPeer && updated.peerId.isNotBlank()) {
            val action = if (current.isRecurring) AppointmentSyncAction.CANCEL_SERIES else AppointmentSyncAction.STATUS_UPDATE
            sendSyncUpdate(updated, action)
        }
        return updated
    }

    suspend fun snooze(
        id: String,
        snoozedUntilMs: Long,
    ): AppointmentRecord? {
        hydrateIfNeeded()
        val current = _records.value.firstOrNull { it.id == id } ?: return null
        val updated =
            current.copy(
                snoozedUntilMs = snoozedUntilMs,
                reminderDismissed = false,
                updatedAtMs = nowMs(),
            )
        saveInternal(updated)
        reminderHook.onSchedule(updated)
        return updated
    }

    suspend fun linkToChat(
        id: String,
        chatId: String,
        chatTitle: String,
        peerId: String,
        messageId: String,
    ): AppointmentRecord? {
        hydrateIfNeeded()
        val current = _records.value.firstOrNull { it.id == id } ?: return null
        val updated =
            current.copy(
                chatId = chatId,
                chatTitle = chatTitle,
                peerId = peerId,
                messageId = messageId,
                updatedAtMs = nowMs(),
            )
        saveInternal(updated)
        return updated
    }

    suspend fun markReminderFired(id: String): AppointmentRecord? {
        hydrateIfNeeded()
        val current = _records.value.firstOrNull { it.id == id } ?: return null
        val updated =
            current.copy(
                reminderDismissed = true,
                snoozedUntilMs = 0L,
            )
        saveInternal(updated)
        return updated
    }

    suspend fun flushPendingSync() {
        hydrateIfNeeded()
        val pending = _records.value.filter { it.pendingSync && it.peerId.isNotBlank() }
        pending.forEach { record ->
            val action =
                when (record.status) {
                    AppointmentStatus.CANCELLED ->
                        if (record.isRecurring) AppointmentSyncAction.CANCEL_SERIES else AppointmentSyncAction.STATUS_UPDATE
                    else -> AppointmentSyncAction.UPSERT
                }
            sendSyncUpdate(record, action)
        }
    }

    suspend fun delete(id: String) {
        hydrateIfNeeded()
        mutex.withLock {
            storage.delete(keyFor(id))
            _records.value = _records.value.filterNot { it.id == id }
        }
        reminderHook.onCancel(id)
    }

    suspend fun applyRemoteEnvelope(
        peerId: String,
        envelope: AppointmentSyncEnvelope,
    ): AppointmentRecord? {
        hydrateIfNeeded()
        val existing = _records.value.firstOrNull { it.id == envelope.appointmentId }
        if (existing != null && existing.peerId.isNotBlank() && !existing.peerId.equals(peerId, ignoreCase = true)) {
            return existing
        }
        if (existing != null && envelope.updatedAtMs > 0L && envelope.updatedAtMs < existing.updatedAtMs) {
            return existing
        }
        val merged =
            when {
                existing == null ->
                    AppointmentRecord(
                        id = envelope.appointmentId,
                        messageId = envelope.messageId,
                        chatId = peerChatIdFallback(peerId),
                        peerId = peerId,
                        title = envelope.title.ifBlank { "Event" },
                        notes = envelope.notes,
                        location = envelope.location,
                        startAtMs = envelope.startAtMs,
                        endAtMs = envelope.endAtMs,
                        reminderOffsetMinutes = envelope.reminderOffsetMinutes,
                        reminderAtMs =
                            AppointmentRecurrence.computeReminderAtMs(
                                envelope.startAtMs,
                                envelope.reminderOffsetMinutes,
                            ),
                        recurrenceRule = envelope.recurrenceRule,
                        recurrenceEndAtMs = envelope.recurrenceEndAtMs,
                        status = envelope.status,
                        rsvpStatus = envelope.rsvpStatus,
                        isCreator = false,
                        updatedAtMs = envelope.updatedAtMs.takeIf { it > 0L } ?: nowMs(),
                    )
                envelope.action == AppointmentSyncAction.RSVP_UPDATE ->
                    existing.copy(
                        rsvpStatus = envelope.rsvpStatus,
                        updatedAtMs = envelope.updatedAtMs.takeIf { it > 0L } ?: nowMs(),
                    )
                envelope.action == AppointmentSyncAction.CANCEL_SERIES ->
                    existing.copy(
                        status = AppointmentStatus.CANCELLED,
                        snoozedUntilMs = 0L,
                        reminderDismissed = true,
                        updatedAtMs = envelope.updatedAtMs.takeIf { it > 0L } ?: nowMs(),
                    )
                envelope.action == AppointmentSyncAction.RESCHEDULE ->
                    existing.copy(
                        title = envelope.title.ifBlank { existing.title },
                        notes = envelope.notes,
                        location = envelope.location,
                        startAtMs = envelope.startAtMs.takeIf { it > 0L } ?: existing.startAtMs,
                        endAtMs = envelope.endAtMs,
                        reminderOffsetMinutes = envelope.reminderOffsetMinutes,
                        reminderAtMs =
                            AppointmentRecurrence.computeReminderAtMs(
                                envelope.startAtMs.takeIf { it > 0L } ?: existing.startAtMs,
                                envelope.reminderOffsetMinutes,
                            ),
                        recurrenceRule = envelope.recurrenceRule,
                        recurrenceEndAtMs = envelope.recurrenceEndAtMs,
                        status = AppointmentStatus.UPCOMING,
                        rsvpStatus = if (existing.isCreator) existing.rsvpStatus else AppointmentRsvpStatus.PENDING,
                        snoozedUntilMs = 0L,
                        reminderDismissed = false,
                        updatedAtMs = envelope.updatedAtMs.takeIf { it > 0L } ?: nowMs(),
                    )
                else ->
                    existing.copy(
                        startAtMs = envelope.startAtMs.takeIf { it > 0L } ?: existing.startAtMs,
                        endAtMs = envelope.endAtMs,
                        reminderOffsetMinutes = envelope.reminderOffsetMinutes,
                        reminderAtMs =
                            AppointmentRecurrence.computeReminderAtMs(
                                envelope.startAtMs.takeIf { it > 0L } ?: existing.startAtMs,
                                envelope.reminderOffsetMinutes,
                            ),
                        status = envelope.status,
                        rsvpStatus = envelope.rsvpStatus,
                        snoozedUntilMs = if (envelope.status == AppointmentStatus.UPCOMING) existing.snoozedUntilMs else 0L,
                        reminderDismissed = envelope.status != AppointmentStatus.UPCOMING,
                        updatedAtMs = envelope.updatedAtMs.takeIf { it > 0L } ?: nowMs(),
                    )
            }
        saveInternal(merged)
        val now = nowMs()
        if (merged.status == AppointmentStatus.UPCOMING && merged.effectiveReminderTriggerAtMs(now)?.let { it > now } == true) {
            reminderHook.onSchedule(merged)
        } else {
            reminderHook.onCancel(merged.id)
        }
        if (merged.messageId.isNotBlank()) {
            syncHook.onUpdateCardMessage(merged.messageId, merged.toCardPayload())
        }
        emitEvent("appointment_remote_synced", merged)
        return merged
    }

    suspend fun getPendingReminders(nowMs: Long = this.nowMs()): List<AppointmentRecord> {
        hydrateIfNeeded()
        return _records.value.filter { record ->
            val trigger = record.effectiveReminderTriggerAtMs(nowMs)
            record.status == AppointmentStatus.UPCOMING && !record.reminderDismissed && trigger != null && trigger > nowMs
        }
    }

    private suspend fun sendSyncUpdate(
        record: AppointmentRecord,
        action: String,
    ) {
        val envelopeJson = AppJson.encodeToString(record.toSyncEnvelope(action))
        val sent = runCatching { syncHook.onSendEnvelope(record.peerId, envelopeJson) }.getOrDefault(false)
        if (!sent && !record.pendingSync) {
            saveInternal(record.copy(pendingSync = true))
        } else if (sent && record.pendingSync) {
            saveInternal(record.copy(pendingSync = false))
        }
    }

    private suspend fun saveInternal(record: AppointmentRecord) {
        mutex.withLock {
            storage.put(keyFor(record.id), AppJson.encodeToString(record))
            val updated = _records.value.filterNot { it.id == record.id } + record
            _records.value = updated.sortedBy { it.startAtMs }
            hydrated = true
        }
    }

    private fun emitEvent(
        eventType: String,
        record: AppointmentRecord,
    ) {
        eventBus.tryPublish(
            MiniAppEvent.Custom(
                sourceAppId = AppointmentsMiniAppPlugin.APP_ID,
                eventType = eventType,
                payloadJson = AppJson.encodeToString(record.toCardPayload()),
                timestampMs = nowMs(),
            ),
        )
    }

    private fun peerChatIdFallback(peerId: String): String =
        if (peerId.isBlank()) "" else "p2p:$peerId"

    companion object {
        const val KEY_PREFIX = "appt:"

        fun keyFor(id: String): String = "$KEY_PREFIX$id"
    }
}
