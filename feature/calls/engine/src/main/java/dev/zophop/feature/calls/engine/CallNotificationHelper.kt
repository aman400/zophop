package dev.zophop.feature.calls.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState

object CallNotificationHelper {
    const val CHANNEL_INCOMING_CALLS = "zophop_calls_incoming"
    const val CHANNEL_ONGOING_CALLS = "zophop_calls_ongoing"
    const val CHANNEL_MISSED_CALLS = "zophop_calls_missed"

    const val INCOMING_NOTIFICATION_ID = 4201
    const val ONGOING_NOTIFICATION_ID = 4202
    const val MISSED_NOTIFICATION_BASE_ID = 4300

    const val ACTION_CALL_ANSWER = "dev.zophop.ACTION_CALL_ANSWER"
    const val ACTION_CALL_DECLINE = "dev.zophop.ACTION_CALL_DECLINE"
    const val ACTION_CALL_HANGUP = "dev.zophop.ACTION_CALL_HANGUP"
    const val ACTION_CALL_TOGGLE_MUTE = "dev.zophop.ACTION_CALL_TOGGLE_MUTE"

    private const val INCOMING_CPU_WAKE_LOCK_TIMEOUT_MS = 50_000L
    private const val INCOMING_SCREEN_WAKE_LOCK_TIMEOUT_MS = 20_000L

    private val wakeLockLock = Any()

    @Volatile
    private var activeRingtone: Ringtone? = null

    @Volatile
    private var incomingCpuWakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var incomingScreenWakeLock: PowerManager.WakeLock? = null

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_INCOMING_CALLS) == null) {
            val incomingChannel =
                NotificationChannel(
                    CHANNEL_INCOMING_CALLS,
                    "Incoming P2P Calls",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Alerts for incoming encrypted P2P voice calls"
                    val audioAttributes = AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .build()
                    setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), audioAttributes)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 1000, 1000, 1000)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            manager.createNotificationChannel(incomingChannel)
        }
        if (manager.getNotificationChannel(CHANNEL_ONGOING_CALLS) == null) {
            val ongoingChannel =
                NotificationChannel(
                    CHANNEL_ONGOING_CALLS,
                    "Ongoing P2P Calls",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Ongoing encrypted P2P voice call controls"
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            manager.createNotificationChannel(ongoingChannel)
        }
        if (manager.getNotificationChannel(CHANNEL_MISSED_CALLS) == null) {
            val missedChannel =
                NotificationChannel(
                    CHANNEL_MISSED_CALLS,
                    "Missed P2P Calls",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Missed encrypted P2P voice calls"
                }
            manager.createNotificationChannel(missedChannel)
        }
    }

    fun buildIncomingCallNotification(
        context: Context,
        state: CallSessionState,
        fullScreenLaunchIntent: Intent?,
    ): Notification {
        ensureChannels(context)
        val callerName = state.peerName.ifBlank { "ZopHop Peer" }
        val incomingSubtitle = if (state.isVideoCall) "Incoming video call" else "Incoming voice call"
        val caller =
            Person.Builder()
                .setName(callerName)
                .setImportant(true)
                .build()

        val answerPendingIntent =
            if (fullScreenLaunchIntent != null) {
                val answerIntent =
                    Intent(fullScreenLaunchIntent).apply {
                        action = ACTION_CALL_ANSWER
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP,
                        )
                    }
                PendingIntent.getActivity(
                    context,
                    101,
                    answerIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            } else {
                actionPendingIntent(context, ACTION_CALL_ANSWER, 101)
            }
        val declinePendingIntent =
            actionPendingIntent(context, ACTION_CALL_DECLINE, 102)
        val contentIntent =
            fullScreenLaunchIntent?.let { intent ->
                val tapIntent =
                    Intent(intent).apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP,
                        )
                    }
                PendingIntent.getActivity(
                    context,
                    103,
                    tapIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
        val fullScreenPendingIntent =
            fullScreenLaunchIntent?.let { intent ->
                val fsiIntent =
                    Intent(intent).apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_NO_USER_ACTION,
                        )
                    }
                PendingIntent.getActivity(
                    context,
                    104,
                    fsiIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }

        val builder =
            NotificationCompat.Builder(context, CHANNEL_INCOMING_CALLS)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle(callerName)
                .setContentText(incomingSubtitle)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
                .setOngoing(true)
                .setAutoCancel(false)
                .addPerson(caller)
                .setStyle(
                    NotificationCompat.CallStyle.forIncomingCall(
                        caller,
                        declinePendingIntent,
                        answerPendingIntent,
                    ),
                )
        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
        }
        if (fullScreenPendingIntent != null) {
            builder.setFullScreenIntent(fullScreenPendingIntent, true)
        }
        return builder.build()
    }

    @Suppress("LongParameterList")
    fun buildOngoingCallNotification(
        context: Context,
        peerName: String,
        statusText: String,
        isMuted: Boolean,
        launchIntent: Intent?,
        isVideo: Boolean = false,
    ): Notification {
        ensureChannels(context)
        val caller =
            Person.Builder()
                .setName(peerName.ifBlank { "ZopHop Peer" })
                .setImportant(true)
                .build()
        val hangupPendingIntent = actionPendingIntent(context, ACTION_CALL_HANGUP, 201)
        val mutePendingIntent = actionPendingIntent(context, ACTION_CALL_TOGGLE_MUTE, 202)
        val contentIntent =
            launchIntent?.let { intent ->
                PendingIntent.getActivity(
                    context,
                    203,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
        val fallbackStatus = if (isVideo) "Encrypted video call" else "Encrypted voice call"

        val builder =
            NotificationCompat.Builder(context, CHANNEL_ONGOING_CALLS)
                .setSmallIcon(android.R.drawable.stat_sys_phone_call)
                .setContentTitle(peerName.ifBlank { "ZopHop Peer" })
                .setContentText(statusText.ifBlank { fallbackStatus })
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setUsesChronometer(statusText.equals("Connected", ignoreCase = true))
                .setStyle(NotificationCompat.CallStyle.forOngoingCall(caller, hangupPendingIntent))
                .addAction(
                    android.R.drawable.ic_btn_speak_now,
                    if (isMuted) "Unmute" else "Mute",
                    mutePendingIntent,
                )
        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
        }
        return builder.build()
    }

    fun postIncomingNotification(
        context: Context,
        state: CallSessionState,
        fullScreenLaunchIntent: Intent?,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notification = buildIncomingCallNotification(context, state, fullScreenLaunchIntent)
        runCatching {
            manager.notify(INCOMING_NOTIFICATION_ID, notification)
        }
    }

    fun cancelIncomingNotification(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(INCOMING_NOTIFICATION_ID)
    }

    fun postMissedCallNotification(
        context: Context,
        state: CallSessionState,
    ) {
        ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val contentIntent =
            launchIntent?.let { intent ->
                PendingIntent.getActivity(
                    context,
                    301,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
        val title = if (state.isVideoCall) "Missed video call" else "Missed voice call"
        val notification =
            NotificationCompat.Builder(context, CHANNEL_MISSED_CALLS)
                .setSmallIcon(android.R.drawable.sym_call_missed)
                .setContentTitle(title)
                .setContentText(state.peerName.ifBlank { "ZopHop Peer" })
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
                .apply {
                    if (contentIntent != null) {
                        setContentIntent(contentIntent)
                    }
                }
                .build()
        val id = MISSED_NOTIFICATION_BASE_ID + (state.callId.hashCode() and 0xFF)
        runCatching {
            manager.notify(id, notification)
        }
    }

    @Suppress("DEPRECATION")
    fun acquireIncomingWakeLocks(context: Context) {
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return
        synchronized(wakeLockLock) {
            runCatching {
                val cpuLock =
                    incomingCpuWakeLock
                        ?: powerManager
                            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZopHop:IncomingCallCpuWakeLock")
                            .apply { setReferenceCounted(false) }
                            .also { incomingCpuWakeLock = it }
                cpuLock.acquire(INCOMING_CPU_WAKE_LOCK_TIMEOUT_MS)
            }
            runCatching {
                val screenLock =
                    incomingScreenWakeLock
                        ?: powerManager
                            .newWakeLock(
                                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                                "ZopHop:IncomingCallScreenWakeLock",
                            )
                            .apply { setReferenceCounted(false) }
                            .also { incomingScreenWakeLock = it }
                screenLock.acquire(INCOMING_SCREEN_WAKE_LOCK_TIMEOUT_MS)
            }
        }
    }

    fun releaseIncomingWakeLocks() {
        synchronized(wakeLockLock) {
            runCatching {
                if (incomingScreenWakeLock?.isHeld == true) {
                    incomingScreenWakeLock?.release()
                }
            }
            runCatching {
                if (incomingCpuWakeLock?.isHeld == true) {
                    incomingCpuWakeLock?.release()
                }
            }
        }
    }

    fun startRinging(context: Context) {
        stopRingingAudioAndVibration(context)
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val ringtone = RingtoneManager.getRingtone(context.applicationContext, uri)
                if (ringtone != null) {
                    ringtone.audioAttributes =
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ringtone.isLooping = true
                    }
                    ringtone.play()
                    activeRingtone = ringtone
                }
            }
        }
        if (ringerMode != AudioManager.RINGER_MODE_SILENT) {
            runCatching {
                val pattern = longArrayOf(0L, 800L, 900L)
                val effect = VibrationEffect.createWaveform(pattern, 0)
                val vibrator =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
                    } else {
                        @Suppress("DEPRECATION")
                        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                    }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val attrs =
                        VibrationAttributes.Builder()
                            .setUsage(VibrationAttributes.USAGE_RINGTONE)
                            .build()
                    vibrator?.vibrate(effect, attrs)
                } else {
                    vibrator?.vibrate(effect)
                }
            }
        }
    }

    fun stopRinging(context: Context) {
        stopRingingAudioAndVibration(context)
        releaseIncomingWakeLocks()
    }

    private fun stopRingingAudioAndVibration(context: Context) {
        runCatching {
            activeRingtone?.stop()
        }
        activeRingtone = null
        runCatching {
            val vibrator =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
            vibrator?.cancel()
        }
    }

    fun statusLabelForState(state: CallSessionState): String =
        when (state.phase) {
            CallPhase.OUTGOING_RINGING -> state.statusDetail.ifBlank { "Ringing..." }
            CallPhase.CONNECTING -> "Connecting..."
            CallPhase.ACTIVE -> "Connected"
            CallPhase.RECONNECTING -> "Reconnecting..."
            CallPhase.INCOMING_RINGING ->
                if (state.isVideoCall) "Incoming video call" else "Incoming voice call"
            else ->
                if (state.isVideoCall) "Encrypted video call" else "Encrypted voice call"
        }

    private fun actionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
    ): PendingIntent {
        val intent =
            Intent(context, CallNotificationActionReceiver::class.java).apply {
                this.action = action
            }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
