package dev.zophop.plugin.appointments

import kotlinx.serialization.Serializable

object AppointmentStatus {
    const val UPCOMING = "UPCOMING"
    const val COMPLETED = "COMPLETED"
    const val CANCELLED = "CANCELLED"
}

object AppointmentRsvpStatus {
    const val PENDING = "PENDING"
    const val ACCEPTED = "ACCEPTED"
    const val DECLINED = "DECLINED"
    const val TENTATIVE = "TENTATIVE"
}

object AppointmentRecurrenceRule {
    const val NONE = "NONE"
    const val DAILY = "DAILY"
    const val WEEKLY = "WEEKLY"
    const val MONTHLY = "MONTHLY"
    const val YEARLY = "YEARLY"

    val ALL = listOf(NONE, DAILY, WEEKLY, MONTHLY, YEARLY)
}

object AppointmentSyncAction {
    const val UPSERT = "UPSERT"
    const val STATUS_UPDATE = "STATUS_UPDATE"
    const val RSVP_UPDATE = "RSVP_UPDATE"
    const val RESCHEDULE = "RESCHEDULE"
    const val CANCEL_SERIES = "CANCEL_SERIES"
}

@Serializable
data class AppointmentRecord(
    val id: String,
    val messageId: String = "",
    val chatId: String = "",
    val chatTitle: String = "",
    val peerId: String = "",
    val title: String,
    val notes: String = "",
    val location: String = "",
    val startAtMs: Long,
    val endAtMs: Long = 0L,
    val reminderOffsetMinutes: Int = 15,
    val reminderAtMs: Long = 0L,
    val snoozedUntilMs: Long = 0L,
    val recurrenceRule: String = AppointmentRecurrenceRule.NONE,
    val recurrenceEndAtMs: Long = 0L,
    val status: String = AppointmentStatus.UPCOMING,
    val rsvpStatus: String = AppointmentRsvpStatus.PENDING,
    val isCreator: Boolean = true,
    val reminderDismissed: Boolean = false,
    val updatedAtMs: Long = 0L,
    val pendingSync: Boolean = false,
) {
    val isShared: Boolean
        get() = chatId.isNotBlank() || peerId.isNotBlank()

    val isRecurring: Boolean
        get() = !recurrenceRule.equals(AppointmentRecurrenceRule.NONE, ignoreCase = true) && recurrenceRule.isNotBlank()

    fun effectiveReminderTriggerAtMs(nowMs: Long): Long? {
        if (status != AppointmentStatus.UPCOMING) return null
        if (snoozedUntilMs > nowMs) return snoozedUntilMs
        if (reminderDismissed || reminderOffsetMinutes < 0) return null
        val computed =
            if (reminderAtMs > 0L) {
                reminderAtMs
            } else {
                startAtMs - reminderOffsetMinutes * 60_000L
            }
        return computed
    }

    fun toCardPayload(): AppointmentCardPayload =
        AppointmentCardPayload(
            appointmentId = id,
            title = title,
            notes = notes,
            location = location,
            startAtMs = startAtMs,
            endAtMs = endAtMs,
            reminderOffsetMinutes = reminderOffsetMinutes,
            recurrenceRule = recurrenceRule,
            recurrenceEndAtMs = recurrenceEndAtMs,
            status = status,
            rsvpStatus = rsvpStatus,
            updatedAtMs = updatedAtMs,
        )

    fun toSyncEnvelope(action: String): AppointmentSyncEnvelope =
        AppointmentSyncEnvelope(
            action = action,
            appointmentId = id,
            messageId = messageId,
            title = title,
            notes = notes,
            location = location,
            startAtMs = startAtMs,
            endAtMs = endAtMs,
            reminderOffsetMinutes = reminderOffsetMinutes,
            recurrenceRule = recurrenceRule,
            recurrenceEndAtMs = recurrenceEndAtMs,
            status = status,
            rsvpStatus = rsvpStatus,
            updatedAtMs = updatedAtMs,
        )
}

/**
 * Payload embedded inside `ChatRichPayload.miniAppPayloadJson` for `ChatMessageType.MINI_APP_CARD`.
 */
@Serializable
data class AppointmentCardPayload(
    val appointmentId: String,
    val title: String,
    val notes: String = "",
    val location: String = "",
    val startAtMs: Long,
    val endAtMs: Long = 0L,
    val reminderOffsetMinutes: Int = 15,
    val recurrenceRule: String = AppointmentRecurrenceRule.NONE,
    val recurrenceEndAtMs: Long = 0L,
    val status: String = AppointmentStatus.UPCOMING,
    val rsvpStatus: String = AppointmentRsvpStatus.PENDING,
    val updatedAtMs: Long = 0L,
)

/**
 * Sync delta exchanged via `P2pMiniAppEnvelope`.
 */
@Serializable
data class AppointmentSyncEnvelope(
    val action: String,
    val appointmentId: String,
    val messageId: String = "",
    val title: String = "",
    val notes: String = "",
    val location: String = "",
    val startAtMs: Long = 0L,
    val endAtMs: Long = 0L,
    val reminderOffsetMinutes: Int = 15,
    val recurrenceRule: String = AppointmentRecurrenceRule.NONE,
    val recurrenceEndAtMs: Long = 0L,
    val status: String = AppointmentStatus.UPCOMING,
    val rsvpStatus: String = AppointmentRsvpStatus.PENDING,
    val updatedAtMs: Long = 0L,
)

/**
 * Versioned backup payload serialized by `BackupSectionInterceptor`.
 */
@Serializable
data class AppointmentsBackupSnapshot(
    val schemaVersion: Int = 1,
    val records: List<AppointmentRecord> = emptyList(),
)
