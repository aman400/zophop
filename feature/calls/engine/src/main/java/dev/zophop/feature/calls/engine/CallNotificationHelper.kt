package dev.zophop.feature.calls.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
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
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds

object CallNotificationHelper {
    private const val LEGACY_CHANNEL_INCOMING_CALLS = "zophop_calls_incoming"
    const val CHANNEL_INCOMING_CALLS = "zophop_calls_incoming_v2"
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
    private const val RINGBACK_SAMPLE_RATE = 24_000
    private const val RINGBACK_BURST_MS = 1_100
    private const val RINGBACK_PAUSE_MS = 2_600L
    private const val RINGBACK_MAX_CYCLES = 18
    private const val RINGBACK_AMPLITUDE = 0.11

    private val wakeLockLock = Any()
    private val ringbackLock = Any()
    private val ringbackScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeRingtone: Ringtone? = null

    @Volatile
    private var activeRingbackCallId: String? = null

    @Volatile
    private var ringbackJob: Job? = null

    @Volatile
    private var activeRingbackTrack: AudioTrack? = null

    @Volatile
    private var incomingCpuWakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var incomingScreenWakeLock: PowerManager.WakeLock? = null

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(LEGACY_CHANNEL_INCOMING_CALLS) != null) {
            manager.deleteNotificationChannel(LEGACY_CHANNEL_INCOMING_CALLS)
        }
        if (manager.getNotificationChannel(CHANNEL_INCOMING_CALLS) == null) {
            val incomingChannel =
                NotificationChannel(
                    CHANNEL_INCOMING_CALLS,
                    "Incoming P2P Calls",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Alerts for incoming encrypted P2P voice calls"
                    // Audio and vibration are managed explicitly by startRinging() so they
                    // loop cleanly, honor ringer mode, and stop immediately on answer/dismiss.
                    setSound(null, null)
                    enableVibration(false)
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
        val avatarBitmap = loadCircularPeerAvatar(context, state.avatarUri, state.peerId, callerName)
        val caller =
            Person.Builder()
                .setName(callerName)
                .setImportant(true)
                .apply {
                    if (avatarBitmap != null) {
                        setIcon(IconCompat.createWithBitmap(avatarBitmap))
                    }
                }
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
                .setSound(null)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setAutoCancel(false)
                .apply {
                    if (avatarBitmap != null) {
                        setLargeIcon(avatarBitmap)
                    }
                }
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
        peerId: String = "",
        avatarUri: String = "",
    ): Notification {
        ensureChannels(context)
        val safePeerName = peerName.ifBlank { "ZopHop Peer" }
        val avatarBitmap = loadCircularPeerAvatar(context, avatarUri, peerId, safePeerName)
        val caller =
            Person.Builder()
                .setName(safePeerName)
                .setImportant(true)
                .apply {
                    if (avatarBitmap != null) {
                        setIcon(IconCompat.createWithBitmap(avatarBitmap))
                    }
                }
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
                .apply {
                    if (avatarBitmap != null) {
                        setLargeIcon(avatarBitmap)
                    }
                }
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
        val safePeerName = state.peerName.ifBlank { "ZopHop Peer" }
        val avatarBitmap = loadCircularPeerAvatar(context, state.avatarUri, state.peerId, safePeerName)
        val notification =
            NotificationCompat.Builder(context, CHANNEL_MISSED_CALLS)
                .setSmallIcon(android.R.drawable.sym_call_missed)
                .setContentTitle(title)
                .setContentText(safePeerName)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
                .apply {
                    if (avatarBitmap != null) {
                        setLargeIcon(avatarBitmap)
                    }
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
        stopOutgoingRingback()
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

    fun startOutgoingRingback(callId: String) {
        if (callId.isBlank()) return
        synchronized(ringbackLock) {
            if (activeRingbackCallId == callId && ringbackJob?.isActive == true) return
            stopOutgoingRingbackLocked()
            activeRingbackCallId = callId
            val pcm = synthesizeRingbackBurst()
            ringbackJob =
                ringbackScope.launch {
                    var cycle = 0
                    while (isActive && cycle < RINGBACK_MAX_CYCLES && activeRingbackCallId == callId) {
                        playRingbackBurst(pcm, callId)
                        if (!isActive || activeRingbackCallId != callId) break
                        delay(RINGBACK_PAUSE_MS.milliseconds)
                        cycle++
                    }
                }
        }
    }

    fun stopOutgoingRingback() {
        synchronized(ringbackLock) {
            stopOutgoingRingbackLocked()
        }
    }

    private fun stopOutgoingRingbackLocked() {
        activeRingbackCallId = null
        ringbackJob?.cancel()
        ringbackJob = null
        runCatching {
            activeRingbackTrack?.pause()
            activeRingbackTrack?.flush()
            activeRingbackTrack?.release()
        }
        activeRingbackTrack = null
    }

    private fun synthesizeRingbackBurst(): ShortArray {
        val sampleCount = (RINGBACK_SAMPLE_RATE * RINGBACK_BURST_MS) / 1000
        val fadeInSamples = (RINGBACK_SAMPLE_RATE * 0.08).toInt().coerceAtLeast(1)
        val fadeOutSamples = (RINGBACK_SAMPLE_RATE * 0.14).toInt().coerceAtLeast(1)
        val samples = ShortArray(sampleCount)
        for (i in 0 until sampleCount) {
            val env =
                when {
                    i < fadeInSamples -> 0.5 * (1.0 - cos(PI * i / fadeInSamples))
                    i > sampleCount - fadeOutSamples -> {
                        val rem = (sampleCount - i).coerceAtLeast(0)
                        0.5 * (1.0 - cos(PI * rem / fadeOutSamples))
                    }
                    else -> 1.0
                }
            val wave =
                0.55 * sin(2.0 * PI * 440.0 * i / RINGBACK_SAMPLE_RATE) +
                    0.45 * sin(2.0 * PI * 480.0 * i / RINGBACK_SAMPLE_RATE)
            val value = wave * env * RINGBACK_AMPLITUDE * Short.MAX_VALUE
            samples[i] = value.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return samples
    }

    private fun playRingbackBurst(
        pcm: ShortArray,
        callId: String,
    ) {
        val track =
            runCatching {
                val minBuf =
                    AudioTrack.getMinBufferSize(
                        RINGBACK_SAMPLE_RATE,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    ).coerceAtLeast(pcm.size * 2)
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RINGBACK_SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(maxOf(minBuf, pcm.size * 2))
                    .build()
            }.getOrNull() ?: return
        synchronized(ringbackLock) {
            if (activeRingbackCallId != callId) {
                runCatching { track.release() }
                return
            }
            activeRingbackTrack = track
        }
        runCatching {
            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep(RINGBACK_BURST_MS.toLong() + 40L)
        }
        synchronized(ringbackLock) {
            if (activeRingbackTrack === track) {
                activeRingbackTrack = null
            }
        }
        runCatching {
            track.stop()
            track.release()
        }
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

    private fun loadCircularPeerAvatar(
        context: Context,
        avatarUri: String,
        peerId: String,
        peerName: String,
    ): Bitmap? {
        val resolvedPath =
            PeerProfileImageStore.resolvePeerImagePath(
                context = context,
                pathOrUri = avatarUri,
                peerId = peerId,
                name = peerName,
                isCover = false,
            )
        val source =
            resolvedPath
                .takeIf { it.isNotBlank() }
                ?.let { PeerProfileImageStore.loadBitmap(context, it, maxDimPx = 192) }
                ?: return null
        val sizePx = 128
        val srcWidth = source.width.coerceAtLeast(1)
        val srcHeight = source.height.coerceAtLeast(1)
        val cropSize = minOf(srcWidth, srcHeight)
        val srcLeft = (srcWidth - cropSize) / 2
        val srcTop = (srcHeight - cropSize) / 2
        val srcRect = Rect(srcLeft, srcTop, srcLeft + cropSize, srcTop + cropSize)
        val dstRect = Rect(0, 0, sizePx, sizePx)

        val square = createBitmap(sizePx, sizePx)
        val squareCanvas = Canvas(square)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        squareCanvas.drawBitmap(source, srcRect, dstRect, paint)

        val output = createBitmap(sizePx, sizePx)
        val outCanvas = Canvas(output)
        val ovalPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        outCanvas.drawOval(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), ovalPaint)
        ovalPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        outCanvas.drawBitmap(square, 0f, 0f, ovalPaint)
        return output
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
