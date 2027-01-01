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
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.plugin.appointments.AppointmentRecord
import dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin
import dev.zophop.ui.MainActivity
import dev.zophop.worker.AppointmentReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AppointmentReminderReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val appContext = context.applicationContext ?: context
        val appointmentId = intent.getStringExtra(AppointmentReminderScheduler.EXTRA_APPOINTMENT_ID).orEmpty()
        if (appointmentId.isBlank()) return

        val repo = AppointmentsMiniAppPlugin.activeRepository ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            try {
                when (intent.action) {
                    AppointmentReminderScheduler.ACTION_FIRE_REMINDER -> {
                        val record = repo.getById(appointmentId) ?: return@launch
                        if (record.status != dev.zophop.plugin.appointments.AppointmentStatus.UPCOMING) return@launch
                        repo.markReminderFired(appointmentId)
                        showReminderNotification(appContext, record)
                    }
                    AppointmentReminderScheduler.ACTION_MARK_DONE -> {
                        cancelNotification(appContext, appointmentId)
                        repo.completeOccurrence(appointmentId, syncToPeer = true)
                    }
                    AppointmentReminderScheduler.ACTION_SNOOZE -> {
                        val minutes = intent.getIntExtra(AppointmentReminderScheduler.EXTRA_SNOOZE_MINUTES, 10)
                        cancelNotification(appContext, appointmentId)
                        repo.snooze(appointmentId, System.currentTimeMillis() + minutes * 60_000L)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun showReminderNotification(
        context: Context,
        record: AppointmentRecord,
    ) {
        ensureChannel(context)
        val notifId = AppointmentReminderScheduler.notificationIdFor(record.id)
        val timeText = SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault()).format(Date(record.startAtMs))
        val bodyParts =
            buildList {
                add(timeText)
                if (record.location.isNotBlank()) add(record.location)
                if (record.chatTitle.isNotBlank()) add("Chat: ${record.chatTitle}")
            }
        val bodyText = bodyParts.joinToString(" • ")

        val openIntent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (record.chatId.isNotBlank()) {
                    putExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_ID, record.chatId)
                    putExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_TITLE, record.chatTitle)
                }
            }
        val contentPendingIntent =
            PendingIntent.getActivity(
                context,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val doneIntent =
            PendingIntent.getBroadcast(
                context,
                notifId,
                Intent(context, AppointmentReminderReceiver::class.java).apply {
                    action = AppointmentReminderScheduler.ACTION_MARK_DONE
                    data = android.net.Uri.parse("zophop://event/${record.id}/done")
                    putExtra(AppointmentReminderScheduler.EXTRA_APPOINTMENT_ID, record.id)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val snooze10Intent =
            PendingIntent.getBroadcast(
                context,
                notifId,
                Intent(context, AppointmentReminderReceiver::class.java).apply {
                    action = AppointmentReminderScheduler.ACTION_SNOOZE
                    data = android.net.Uri.parse("zophop://event/${record.id}/snooze/10")
                    putExtra(AppointmentReminderScheduler.EXTRA_APPOINTMENT_ID, record.id)
                    putExtra(AppointmentReminderScheduler.EXTRA_SNOOZE_MINUTES, 10)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val snooze30Intent =
            PendingIntent.getBroadcast(
                context,
                notifId,
                Intent(context, AppointmentReminderReceiver::class.java).apply {
                    action = AppointmentReminderScheduler.ACTION_SNOOZE
                    data = android.net.Uri.parse("zophop://event/${record.id}/snooze/30")
                    putExtra(AppointmentReminderScheduler.EXTRA_APPOINTMENT_ID, record.id)
                    putExtra(AppointmentReminderScheduler.EXTRA_SNOOZE_MINUTES, 30)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(record.title)
                .setContentText(bodyText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(contentPendingIntent)
                .addAction(0, "Mark Done", doneIntent)
                .addAction(0, "Snooze 10m", snooze10Intent)
                .addAction(0, "Snooze 30m", snooze30Intent)
                .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }

    private fun cancelNotification(
        context: Context,
        appointmentId: String,
    ) {
        NotificationManagerCompat
            .from(context)
            .cancel(AppointmentReminderScheduler.notificationIdFor(appointmentId))
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                "Event Reminders",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "High-priority alerts for scheduled events and recurring reminders."
                enableVibration(true)
            }
        nm.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "appointment_reminders"
    }
}
