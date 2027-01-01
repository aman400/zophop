package dev.zophop.receiver

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.zophop.R
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.periods.PeriodsMiniAppPlugin
import dev.zophop.ui.MainActivity
import dev.zophop.worker.PeriodReminderScheduler

class PeriodReminderReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (!MiniAppRegistry.isEnabled(PeriodsMiniAppPlugin.APP_ID)) return
        val appContext = context.applicationContext ?: context
        val discreet = intent.getBooleanExtra(PeriodReminderScheduler.EXTRA_DISCREET, true)
        val daysBefore = intent.getIntExtra(PeriodReminderScheduler.EXTRA_DAYS_BEFORE, 2)

        val content = resolveNotificationContent(intent.action, discreet, daysBefore) ?: return
        val (notifId, title, body) = content

        ensureChannel(appContext)
        val openIntent =
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("notification_id", notifId)
                putExtra(EXTRA_OPEN_MINI_APP_ID, PeriodsMiniAppPlugin.APP_ID)
                putExtra(EXTRA_OPEN_PERIOD_LOG, true)
            }
        val contentPendingIntent =
            PendingIntent.getActivity(
                appContext,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val notification =
            NotificationCompat
                .Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(
                    if (discreet) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC,
                ).setContentIntent(contentPendingIntent)
                .setAutoCancel(true)
                .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                appContext,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            NotificationManagerCompat.from(appContext).notify(notifId, notification)
        }
    }

    private fun resolveNotificationContent(
        action: String?,
        discreet: Boolean,
        daysBefore: Int,
    ): Triple<Int, String, String>? =
        when (action) {
            PeriodReminderScheduler.ACTION_PERIOD_REMINDER ->
                Triple(
                    PeriodReminderScheduler.NOTIFICATION_ID_PERIOD,
                    if (discreet) "Daily check-in" else "Upcoming period reminder",
                    periodReminderBody(daysBefore, discreet),
                )
            PeriodReminderScheduler.ACTION_OVULATION_REMINDER ->
                Triple(
                    PeriodReminderScheduler.NOTIFICATION_ID_OVULATION,
                    if (discreet) "Daily check-in" else "Fertile window reminder",
                    if (discreet) "Tap to open your tracker." else "Your estimated fertile window begins today.",
                )
            PeriodReminderScheduler.ACTION_PERIOD_LATE_CHECKIN ->
                Triple(
                    PeriodReminderScheduler.NOTIFICATION_ID_LATE,
                    if (discreet) "Daily check-in" else "Cycle check-in",
                    if (discreet) {
                        "Tap to review your log."
                    } else {
                        "Your cycle may be starting soon — tap to log an update."
                    },
                )
            PeriodReminderScheduler.ACTION_PERIOD_DAILY_LOG ->
                Triple(
                    PeriodReminderScheduler.NOTIFICATION_ID_DAILY_LOG,
                    if (discreet) "Daily check-in" else "Log today's cycle update",
                    if (discreet) {
                        "Tap to add today's entry."
                    } else {
                        "Record your morning temperature, flow, or symptoms."
                    },
                )
            else -> null
        }

    private fun periodReminderBody(
        daysBefore: Int,
        discreet: Boolean,
    ): String {
        if (discreet) return "Tap to open your tracker."
        val suffix =
            if (daysBefore <= 0) "today" else "in $daysBefore day${if (daysBefore == 1) "" else "s"}"
        return "Your next cycle is expected $suffix."
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Cycle Tracker Reminders",
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = "Optional reminders for Cycle Tracker (discreet by default)."
                    },
                )
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "zophop_periods_reminders"
        const val EXTRA_OPEN_MINI_APP_ID = "open_mini_app_id"
        const val EXTRA_OPEN_PERIOD_LOG = "open_period_log"
    }
}
