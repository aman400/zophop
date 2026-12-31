package dev.zophop.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import dev.zophop.plugin.appointments.AppointmentRecord
import dev.zophop.plugin.appointments.AppointmentRepository
import dev.zophop.receiver.AppointmentReminderReceiver
import kotlin.math.abs

/**
 * Schedules exact/inexact local Android alarms for upcoming appointments,
 * mirroring the reliability pattern in [WorkflowQueueScheduler].
 */
object AppointmentReminderScheduler {
    private const val TAG = "AppointmentReminderSched"
    const val ACTION_FIRE_REMINDER = "dev.zophop.ACTION_APPOINTMENT_REMINDER"
    const val ACTION_MARK_DONE = "dev.zophop.ACTION_APPOINTMENT_MARK_DONE"
    const val ACTION_SNOOZE = "dev.zophop.ACTION_APPOINTMENT_SNOOZE"
    const val EXTRA_APPOINTMENT_ID = "extra_appointment_id"
    const val EXTRA_SNOOZE_MINUTES = "extra_snooze_minutes"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    fun requestCodeFor(appointmentId: String): Int =
        31_000 + (abs(appointmentId.hashCode()) % 100_000)

    fun notificationIdFor(appointmentId: String): Int =
        81_000 + (abs(appointmentId.hashCode()) % 10_000)

    fun schedule(
        context: Context,
        record: AppointmentRecord,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val triggerAtMs = record.effectiveReminderTriggerAtMs(nowMs)
        if (triggerAtMs == null || triggerAtMs <= nowMs) {
            cancel(context, record.id)
        } else {
            val appCtx = context.applicationContext ?: context
            runCatching {
                val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                val pi = buildFirePendingIntent(appCtx, record.id, PendingIntent.FLAG_UPDATE_CURRENT)
                if (am != null && pi != null) {
                    val canScheduleExact =
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                            am.canScheduleExactAlarms()
                    if (canScheduleExact) {
                        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                    } else {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                    }
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed to schedule appointment alarm for ${record.id}: ${e.message}")
            }
        }
    }

    fun cancel(
        context: Context,
        appointmentId: String,
    ) {
        val appCtx = context.applicationContext ?: context
        runCatching {
            val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi =
                buildFirePendingIntent(
                    appCtx,
                    appointmentId,
                    PendingIntent.FLAG_NO_CREATE,
                )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to cancel appointment alarm for $appointmentId: ${e.message}")
        }
    }

    suspend fun rescheduleAllPending(
        context: Context,
        repository: AppointmentRepository,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val pending = repository.getPendingReminders(nowMs = nowMs)
        pending.forEach { record ->
            schedule(context, record, nowMs = nowMs)
        }
    }

    private fun buildFirePendingIntent(
        context: Context,
        appointmentId: String,
        flags: Int,
    ): PendingIntent? {
        val intent =
            Intent(context, AppointmentReminderReceiver::class.java).apply {
                action = ACTION_FIRE_REMINDER
                data = android.net.Uri.parse("zophop://event/$appointmentId/fire")
                putExtra(EXTRA_APPOINTMENT_ID, appointmentId)
            }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(appointmentId),
            intent,
            flags or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
