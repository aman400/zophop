package dev.zophop.feature.chat.transfer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

@AndroidEntryPoint
class WebRtcFileTransferService : Service() {
    @Inject
    lateinit var coordinator: FileTransferCoordinator

    private val scopeJob = SupervisorJob()
    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val serviceScope = CoroutineScope(scopeJob + Dispatchers.Main.immediate + exceptionHandler)

    private var observerJob: Job? = null
    private var idleStopJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastNotifyMs = 0L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        acquireTransferLocks()
        if (!promoteToForeground(buildNotification(emptyList()))) {
            coordinator.pauseAllActive("Foreground transfer service not permitted from background")
            stopSelf()
            return
        }
        observeTransfers()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                val transferId = intent.getStringExtra(EXTRA_TRANSFER_ID).orEmpty()
                if (transferId.isNotBlank()) {
                    coordinator.pauseTransfer(transferId)
                }
            }
            ACTION_CANCEL -> {
                val transferId = intent.getStringExtra(EXTRA_TRANSFER_ID).orEmpty()
                if (transferId.isNotBlank()) {
                    coordinator.cancelTransfer(transferId)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        coordinator.pauseAllActive("Paused at foreground service time limit")
        stopSelf()
    }

    private fun observeTransfers() {
        observerJob?.cancel()
        observerJob =
            serviceScope.launch {
                var hadTransfers = false
                coordinator.activeTransfers.collect { map ->
                    val list = map.values.toList()
                    if (list.isNotEmpty()) {
                        hadTransfers = true
                        idleStopJob?.cancel()
                        idleStopJob = null
                        val now = System.currentTimeMillis()
                        val remainingDelay = NOTIFY_THROTTLE_MS - (now - lastNotifyMs)
                        if (remainingDelay > 0L) {
                            delay(remainingDelay.milliseconds)
                        }
                        val latestList = coordinator.activeTransfers.value.values.toList()
                        if (latestList.isNotEmpty()) {
                            lastNotifyMs = System.currentTimeMillis()
                            val nm = getSystemService(NotificationManager::class.java)
                            nm?.notify(NOTIFICATION_ID, buildNotification(latestList))
                        }
                    } else if (idleStopJob == null) {
                        val graceMs = if (hadTransfers) IDLE_STOP_GRACE_MS else INITIAL_IDLE_GRACE_MS
                        idleStopJob =
                            serviceScope.launch {
                                delay(graceMs.milliseconds)
                                if (coordinator.activeTransfers.value.isEmpty()) {
                                    ServiceCompat.stopForeground(
                                        this@WebRtcFileTransferService,
                                        ServiceCompat.STOP_FOREGROUND_REMOVE,
                                    )
                                    stopSelf()
                                }
                            }
                    }
                }
            }
    }

    private fun promoteToForeground(notification: Notification): Boolean {
        val fgsType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            true
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun buildNotification(transfers: List<ActiveTransferSummary>): Notification {
        val primary = transfers.firstOrNull()
        val title =
            when {
                transfers.isEmpty() -> "Preparing P2P File Transfer"
                transfers.size == 1 ->
                    if (primary?.isSender == true) "Sending ${primary.fileName.ifBlank { "file" }}" else "Receiving ${primary?.fileName?.ifBlank { "file" } ?: "file"}"
                else -> "${transfers.size} active P2P file transfers"
            }
        val text =
            if (primary == null) {
                "Connecting to peer..."
            } else {
                val transferredMb = primary.bytesTransferred / BYTES_PER_MB
                val totalMb = primary.totalBytes.coerceAtLeast(1L) / BYTES_PER_MB
                val speedMb = primary.bytesPerSecond / BYTES_PER_MB
                String.format(
                    Locale.ROOT,
                    "%.1f / %.1f MB • %.1f MB/s (%s)",
                    transferredMb,
                    totalMb,
                    speedMb,
                    primary.status.lowercase(Locale.ROOT),
                )
            }
        val progressMax = if (primary != null && primary.totalBytes > 0L) 100 else 0
        val progressVal =
            if (primary != null && primary.totalBytes > 0L) {
                ((primary.bytesTransferred * 100L) / primary.totalBytes).toInt().coerceIn(0, 100)
            } else {
                0
            }

        val contentPendingIntent =
            packageManager.getLaunchIntentForPackage(packageName)?.let { launchIntent ->
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                PendingIntent.getActivity(
                    this,
                    REQUEST_CODE_CONTENT,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }

        val builder =
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(
                    if (primary?.isSender == false) {
                        android.R.drawable.stat_sys_download
                    } else {
                        android.R.drawable.stat_sys_upload
                    },
                )
                .setProgress(progressMax, progressVal, progressMax == 0)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .apply {
                    if (contentPendingIntent != null) {
                        setContentIntent(contentPendingIntent)
                    }
                }

        if (primary != null) {
            builder.addAction(
                android.R.drawable.ic_media_pause,
                "Pause",
                buildActionPendingIntent(
                    ACTION_PAUSE,
                    primary.transferId,
                    REQUEST_CODE_PAUSE + (primary.transferId.hashCode() and REQUEST_CODE_HASH_MASK),
                ),
            )
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                buildActionPendingIntent(
                    ACTION_CANCEL,
                    primary.transferId,
                    REQUEST_CODE_CANCEL + (primary.transferId.hashCode() and REQUEST_CODE_HASH_MASK),
                ),
            )
        }
        return builder.build()
    }

    private fun buildActionPendingIntent(
        action: String,
        transferId: String,
        requestCode: Int,
    ): PendingIntent {
        val intent =
            Intent(this, WebRtcFileTransferService::class.java).apply {
                this.action = action
                putExtra(EXTRA_TRANSFER_ID, transferId)
            }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(this, requestCode, intent, flags)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    "P2P File Transfers",
                    NotificationManager.IMPORTANCE_LOW,
                )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    @Suppress("DEPRECATION")
    private fun acquireTransferLocks() {
        runCatching {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock =
                pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZopHop:WebRtcFileTransferWake")?.apply {
                    setReferenceCounted(false)
                    acquire(MAX_WAKELOCK_MS)
                }
        }
        runCatching {
            val wm = applicationContext.getSystemService(WifiManager::class.java)
            val mode =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
            wifiLock =
                wm?.createWifiLock(mode, "ZopHop:WebRtcFileTransferWifi")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
        }
    }

    private fun releaseTransferLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wakeLock = null
        wifiLock = null
    }

    override fun onDestroy() {
        idleStopJob?.cancel()
        observerJob?.cancel()
        scopeJob.cancel()
        releaseTransferLocks()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 54321
        private const val CHANNEL_ID = "p2p_file_transfer_channel"
        private const val NOTIFY_THROTTLE_MS = 500L
        private const val IDLE_STOP_GRACE_MS = 1_000L
        private const val INITIAL_IDLE_GRACE_MS = 10_000L
        private const val MAX_WAKELOCK_MS = 60L * 60L * 1000L
        private const val BYTES_PER_MB = 1_048_576.0
        private const val REQUEST_CODE_CONTENT = 4000
        private const val REQUEST_CODE_PAUSE = 4100
        private const val REQUEST_CODE_CANCEL = 5100
        private const val REQUEST_CODE_HASH_MASK = 0x3FF

        const val ACTION_START = "dev.zophop.transfer.ACTION_START"
        const val ACTION_PAUSE = "dev.zophop.transfer.ACTION_PAUSE"
        const val ACTION_CANCEL = "dev.zophop.transfer.ACTION_CANCEL"
        const val EXTRA_TRANSFER_ID = "transfer_id"

        fun startForTransfers(context: Context) {
            val appCtx = context.applicationContext ?: context
            val intent =
                Intent(appCtx, WebRtcFileTransferService::class.java).apply {
                    action = ACTION_START
                }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            }
        }
    }
}
