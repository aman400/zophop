package dev.zophop.p2p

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
import dev.zophop.receiver.FindMyDeviceStopReceiver
import dev.zophop.ui.p2p.FindMyDeviceActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * Plays a loud looping alarm (using USAGE_ALARM so it rings even in Silent/Vibrate mode)
 * with vibration and a high-priority notification so a user can locate their paired Android phone.
 */
object FindMyDeviceAlarmHelper {
    const val CHANNEL_FIND_MY_DEVICE = "zophop_find_my_device"
    const val ACTION_STOP_FIND_MY_DEVICE = "dev.zophop.ACTION_STOP_FIND_MY_DEVICE"
    const val AUTO_STOP_TIMEOUT_MS = 60_000L
    private const val NOTIFICATION_ID = 4401
    private const val WAKE_LOCK_TIMEOUT_MS = 65_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private val _isRingingFlow = MutableStateFlow(false)
    val isRingingFlow: StateFlow<Boolean> = _isRingingFlow.asStateFlow()

    private val _sourceDeviceNameFlow = MutableStateFlow("")
    val sourceDeviceNameFlow: StateFlow<String> = _sourceDeviceNameFlow.asStateFlow()

    private val _ringingStartedAtMsFlow = MutableStateFlow(0L)
    val ringingStartedAtMsFlow: StateFlow<Long> = _ringingStartedAtMsFlow.asStateFlow()

    @Volatile
    private var activeRingtone: Ringtone? = null

    @Volatile
    private var previousAlarmVolume: Int? = null

    @Volatile
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var autoStopJob: Job? = null

    @Volatile
    var isRinging: Boolean = false
        private set

    @Volatile
    var onStateChanged: ((isRinging: Boolean) -> Unit)? = null

    fun startRinging(
        context: Context,
        sourceDeviceName: String = "",
    ) {
        val appContext = context.applicationContext ?: context
        synchronized(lock) {
            stopInternal(appContext, resetFlows = false)
            isRinging = true
            _sourceDeviceNameFlow.value = sourceDeviceName
            _ringingStartedAtMsFlow.value = System.currentTimeMillis()
            _isRingingFlow.value = true

            // Acquire short partial wake lock so alarm keeps ringing if screen is off
            runCatching {
                val pm = appContext.getSystemService(PowerManager::class.java)
                val wl =
                    wakeLock
                        ?: pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZopHop:FindMyDeviceWakeLock")
                            ?.apply { setReferenceCounted(false) }
                            ?.also { wakeLock = it }
                wl?.acquire(WAKE_LOCK_TIMEOUT_MS)
            }

            // Temporarily raise alarm stream volume if muted/very low, restore on stop
            runCatching {
                val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (am != null) {
                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                    val curVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
                    val targetVol = (maxVol * 0.85f).toInt().coerceAtLeast(1)
                    if (curVol < targetVol) {
                        previousAlarmVolume = curVol
                        am.setStreamVolume(AudioManager.STREAM_ALARM, targetVol, 0)
                    }
                }
            }

            // Play alarm ringtone with USAGE_ALARM so it overrides Silent/Vibrate mode
            runCatching {
                val uri =
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val ringtone = RingtoneManager.getRingtone(appContext, uri)
                if (ringtone != null) {
                    ringtone.audioAttributes =
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ringtone.isLooping = true
                    }
                    ringtone.play()
                    activeRingtone = ringtone
                }
            }

            // Vibrate continuously
            runCatching {
                val pattern = longArrayOf(0L, 600L, 300L, 600L, 500L)
                val effect = VibrationEffect.createWaveform(pattern, 0)
                val vibrator =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
                    } else {
                        @Suppress("DEPRECATION")
                        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                    }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val attrs =
                        VibrationAttributes.Builder()
                            .setUsage(VibrationAttributes.USAGE_ALARM)
                            .build()
                    vibrator?.vibrate(effect, attrs)
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(effect)
                }
            }

            postNotification(appContext, sourceDeviceName)

            autoStopJob =
                scope.launch {
                    delay(AUTO_STOP_TIMEOUT_MS.milliseconds)
                    stopRinging(appContext)
                }
        }
        onStateChanged?.invoke(true)
    }

    fun stopRinging(context: Context) {
        val appContext = context.applicationContext ?: context
        val changed: Boolean
        synchronized(lock) {
            changed = isRinging
            stopInternal(appContext)
        }
        if (changed) {
            onStateChanged?.invoke(false)
        }
    }

    private fun stopInternal(
        appContext: Context,
        resetFlows: Boolean = true,
    ) {
        autoStopJob?.cancel()
        autoStopJob = null
        isRinging = false
        if (resetFlows) {
            _isRingingFlow.value = false
            _sourceDeviceNameFlow.value = ""
            _ringingStartedAtMsFlow.value = 0L
        }

        runCatching { activeRingtone?.stop() }
        activeRingtone = null

        runCatching {
            val vibrator =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
            vibrator?.cancel()
        }

        previousAlarmVolume?.let { prev ->
            runCatching {
                val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                am?.setStreamVolume(AudioManager.STREAM_ALARM, prev, 0)
            }
        }
        previousAlarmVolume = null

        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }

        runCatching {
            appContext.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }
    }

    private fun postNotification(
        context: Context,
        sourceDeviceName: String,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_FIND_MY_DEVICE) == null) {
            val channel =
                NotificationChannel(
                    CHANNEL_FIND_MY_DEVICE,
                    "Find My Device",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Alerts when a linked companion device rings this phone to help locate it"
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                }
            nm.createNotificationChannel(channel)
        }

        val stopIntent =
            Intent(context, FindMyDeviceStopReceiver::class.java).apply {
                action = ACTION_STOP_FIND_MY_DEVICE
            }
        val stopPendingIntent =
            PendingIntent.getBroadcast(
                context,
                4402,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val fullScreenIntent = FindMyDeviceActivity.createIntent(context, sourceDeviceName)
        val fullScreenPendingIntent =
            PendingIntent.getActivity(
                context,
                4403,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val contentText =
            if (sourceDeviceName.isNotBlank()) {
                "Ringing from $sourceDeviceName"
            } else {
                "Ringing from a linked companion device"
            }

        val canUseFullScreen =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || nm.canUseFullScreenIntent()
        val notification =
            NotificationCompat.Builder(context, CHANNEL_FIND_MY_DEVICE)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Find My Device")
                .setContentText(contentText)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setSound(null)
                .setContentIntent(fullScreenPendingIntent)
                .apply {
                    if (canUseFullScreen) {
                        setFullScreenIntent(fullScreenPendingIntent, true)
                    }
                }
                .setDeleteIntent(stopPendingIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Ringing", stopPendingIntent)
                .build()

        runCatching { nm.notify(NOTIFICATION_ID, notification) }
        val pm = context.getSystemService(PowerManager::class.java)
        if (pm?.isInteractive == true) {
            runCatching { context.startActivity(fullScreenIntent) }
        }
    }
}
