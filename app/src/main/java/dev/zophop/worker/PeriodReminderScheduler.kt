package dev.zophop.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import dev.zophop.plugin.periods.PeriodRepository
import dev.zophop.receiver.PeriodReminderReceiver
import java.util.Calendar

/**
 * Schedules discreet local Android alarms for Cycle Tracker reminders
 * (upcoming period, late check-in, fertile window/ovulation, and optional daily log).
 */
object PeriodReminderScheduler {
    private const val TAG = "PeriodReminderSched"
    const val ACTION_PERIOD_REMINDER = "dev.zophop.ACTION_PERIOD_REMINDER"
    const val ACTION_OVULATION_REMINDER = "dev.zophop.ACTION_OVULATION_REMINDER"
    const val ACTION_PERIOD_LATE_CHECKIN = "dev.zophop.ACTION_PERIOD_LATE_CHECKIN"
    const val ACTION_PERIOD_DAILY_LOG = "dev.zophop.ACTION_PERIOD_DAILY_LOG"

    const val EXTRA_DISCREET = "extra_period_discreet"
    const val EXTRA_DAYS_BEFORE = "extra_period_days_before"

    const val REQUEST_CODE_PERIOD = 41_001
    const val REQUEST_CODE_OVULATION = 41_002
    const val REQUEST_CODE_LATE = 41_003
    const val REQUEST_CODE_DAILY_LOG = 41_004

    const val NOTIFICATION_ID_PERIOD = 91_001
    const val NOTIFICATION_ID_OVULATION = 91_002
    const val NOTIFICATION_ID_LATE = 91_003
    const val NOTIFICATION_ID_DAILY_LOG = 91_004

    fun schedulePeriodReminder(
        context: Context,
        triggerAtMs: Long,
        daysBefore: Int,
        discreet: Boolean,
    ) {
        scheduleOneShot(
            context = context,
            requestCode = REQUEST_CODE_PERIOD,
            action = ACTION_PERIOD_REMINDER,
            triggerAtMs = triggerAtMs,
            discreet = discreet,
            daysBefore = daysBefore,
        )
    }

    fun scheduleLateCheckIn(
        context: Context,
        triggerAtMs: Long,
        discreet: Boolean,
    ) {
        scheduleOneShot(
            context = context,
            requestCode = REQUEST_CODE_LATE,
            action = ACTION_PERIOD_LATE_CHECKIN,
            triggerAtMs = triggerAtMs,
            discreet = discreet,
        )
    }

    fun scheduleOvulationReminder(
        context: Context,
        triggerAtMs: Long,
        discreet: Boolean,
    ) {
        scheduleOneShot(
            context = context,
            requestCode = REQUEST_CODE_OVULATION,
            action = ACTION_OVULATION_REMINDER,
            triggerAtMs = triggerAtMs,
            discreet = discreet,
        )
    }

    fun scheduleDailyLogReminder(
        context: Context,
        hour: Int,
        minute: Int,
        discreet: Boolean,
    ) {
        val appCtx = context.applicationContext ?: context
        val cal =
            Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(Calendar.MINUTE, minute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
        runCatching {
            val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi =
                buildPendingIntent(
                    context = appCtx,
                    requestCode = REQUEST_CODE_DAILY_LOG,
                    action = ACTION_PERIOD_DAILY_LOG,
                    flags = PendingIntent.FLAG_UPDATE_CURRENT,
                    discreet = discreet,
                ) ?: return
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                cal.timeInMillis,
                AlarmManager.INTERVAL_DAY,
                pi,
            )
        }.onFailure { e ->
            Log.w(TAG, "Failed to schedule daily cycle log reminder: ${e.message}")
        }
    }

    fun cancelAll(context: Context) {
        val appCtx = context.applicationContext ?: context
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        listOf(
            REQUEST_CODE_PERIOD to ACTION_PERIOD_REMINDER,
            REQUEST_CODE_OVULATION to ACTION_OVULATION_REMINDER,
            REQUEST_CODE_LATE to ACTION_PERIOD_LATE_CHECKIN,
            REQUEST_CODE_DAILY_LOG to ACTION_PERIOD_DAILY_LOG,
        ).forEach { (code, action) ->
            runCatching {
                val pi =
                    buildPendingIntent(
                        context = appCtx,
                        requestCode = code,
                        action = action,
                        flags = PendingIntent.FLAG_NO_CREATE,
                        discreet = true,
                    )
                if (pi != null) {
                    am.cancel(pi)
                    pi.cancel()
                }
            }
        }
    }

    suspend fun rescheduleIfEnabled(
        context: Context,
        repository: PeriodRepository,
    ) {
        repository.hydrateIfNeeded()
        if (!repository.isEnabledProvider()) {
            cancelAll(context)
            return
        }
        repository.rescheduleReminders()
    }

    private fun scheduleOneShot(
        context: Context,
        requestCode: Int,
        action: String,
        triggerAtMs: Long,
        discreet: Boolean,
        daysBefore: Int = 0,
    ) {
        if (triggerAtMs <= System.currentTimeMillis()) return
        val appCtx = context.applicationContext ?: context
        runCatching {
            val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi =
                buildPendingIntent(
                    context = appCtx,
                    requestCode = requestCode,
                    action = action,
                    flags = PendingIntent.FLAG_UPDATE_CURRENT,
                    discreet = discreet,
                    daysBefore = daysBefore,
                ) ?: return
            val canScheduleExact =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    am.canScheduleExactAlarms()
            if (canScheduleExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to schedule $action: ${e.message}")
        }
    }

    private fun buildPendingIntent(
        context: Context,
        requestCode: Int,
        action: String,
        flags: Int,
        discreet: Boolean,
        daysBefore: Int = 0,
    ): PendingIntent? {
        val intent =
            Intent(context, PeriodReminderReceiver::class.java).apply {
                this.action = action
                data = android.net.Uri.parse("zophop://periods/$requestCode")
                putExtra(EXTRA_DISCREET, discreet)
                putExtra(EXTRA_DAYS_BEFORE, daysBefore)
            }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            flags or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
