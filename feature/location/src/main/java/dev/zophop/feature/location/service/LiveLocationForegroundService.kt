package dev.zophop.feature.location.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.data.LiveLocationMode
import dev.zophop.feature.location.R
import dev.zophop.feature.location.engine.LiveLocationCoordinator
import dev.zophop.feature.location.engine.LocationProviderHelper
import dev.zophop.feature.location.engine.toLocationFix
import dev.zophop.feature.location.permission.LocationPermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class LiveLocationForegroundService : Service() {
    @Inject
    lateinit var coordinator: LiveLocationCoordinator

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val listeners = mutableListOf<LocationListener>()
    private var heartbeatJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) {
            serviceScope.launch {
                coordinator.stopAllTimedSharing(reason = "USER_STOPPED")
                stopSelf()
            }
        } else if (!LocationPermissionHelper.hasForegroundLocationPermission(this)) {
            coordinator.onRuntimeSecurityException(isBackground = false)
            stopSelf(startId)
        } else if (promoteToForeground(startId)) {
            startLocationUpdates()
            startHeartbeat()
        }
        return START_NOT_STICKY
    }

    private fun promoteToForeground(startId: Int): Boolean {
        ensureNotificationChannel()
        val notification = buildOngoingNotification()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: SecurityException) {
            coordinator.onRuntimeSecurityException(isBackground = false)
            stopSelf(startId)
            false
        } catch (_: IllegalStateException) {
            coordinator.onRuntimeSecurityException(isBackground = true)
            stopSelf(startId)
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        stopLocationUpdates()
        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (!LocationPermissionHelper.hasForegroundLocationPermission(this)) {
            coordinator.onRuntimeSecurityException(isBackground = false)
            stopSelf()
        } else if (lm != null) {
            val providers =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
                ) {
                    listOf(LocationManager.FUSED_PROVIDER)
                } else {
                    buildList {
                        if (LocationPermissionHelper.hasFineLocationPermission(this@LiveLocationForegroundService) &&
                            runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
                        ) {
                            add(LocationManager.GPS_PROVIDER)
                        }
                        if (runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
                            add(LocationManager.NETWORK_PROVIDER)
                        }
                    }
                }

            for (provider in providers) {
                val listener =
                    object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            val fix = location.toLocationFix()
                            serviceScope.launch {
                                coordinator.broadcastTimedFix(fix)
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(
                            provider: String?,
                            status: Int,
                            extras: Bundle?,
                        ) {}

                        override fun onProviderDisabled(provider: String) {}

                        override fun onProviderEnabled(provider: String) {}
                    }
                try {
                    lm.requestLocationUpdates(
                        provider,
                        MIN_TIME_MS,
                        MIN_DISTANCE_M,
                        listener,
                        Looper.getMainLooper(),
                    )
                    listeners.add(listener)
                } catch (_: SecurityException) {
                    coordinator.onRuntimeSecurityException(isBackground = false)
                    stopSelf()
                    break
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob =
            serviceScope.launch {
                while (true) {
                    delay(HEARTBEAT_INTERVAL_MS)
                    if (!LocationPermissionHelper.hasForegroundLocationPermission(this@LiveLocationForegroundService)) {
                        coordinator.onRuntimeSecurityException(isBackground = false)
                        stopSelf()
                        break
                    }
                    val activeTimed =
                        coordinator.policies.value.values.any {
                            it.mode == LiveLocationMode.TIMED && it.isActiveNow()
                        }
                    if (!activeTimed) {
                        stopSelf()
                        break
                    }
                    val fix =
                        LocationProviderHelper.fetchFreshFix(
                            this@LiveLocationForegroundService,
                            requireBackground = false,
                        )
                    if (fix != null) {
                        coordinator.broadcastTimedFix(fix)
                    }
                }
            }
    }

    private fun stopLocationUpdates() {
        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        listeners.forEach { listener ->
            runCatching { lm.removeUpdates(listener) }
        }
        listeners.clear()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    "Live Location Sharing",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Ongoing notification while sharing live location"
                }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildOngoingNotification(): Notification {
        val stopIntent =
            Intent(this, LiveLocationForegroundService::class.java).apply {
                action = ACTION_STOP
            }
        val stopPendingIntent =
            PendingIntent.getService(
                this,
                0,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val activeCount =
            coordinator.policies.value.values.count {
                it.mode == LiveLocationMode.TIMED && it.isActiveNow()
            }
        val contentText =
            if (activeCount > 1) {
                "Sharing live location with $activeCount chats"
            } else {
                "Sharing your live location"
            }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("ZopHop Live Location")
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPendingIntent)
            .build()
    }

    override fun onDestroy() {
        heartbeatJob?.cancel()
        stopLocationUpdates()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "dev.zophop.feature.location.action.START"
        const val ACTION_STOP = "dev.zophop.feature.location.action.STOP"
        private const val CHANNEL_ID = "live_location_sharing"
        private const val NOTIFICATION_ID = 7301
        private const val MIN_TIME_MS = 5_000L
        private const val MIN_DISTANCE_M = 10f
        private const val HEARTBEAT_INTERVAL_MS = 60_000L
    }
}
