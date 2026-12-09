package dev.zophop.feature.calls.engine

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class CallForegroundService : Service() {
    @Inject
    lateinit var callScreenLauncher: CallScreenLauncher

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val peerName = intent?.getStringExtra(EXTRA_PEER_NAME).orEmpty().ifBlank { "ZopHop Peer" }
        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT).orEmpty().ifBlank { "Encrypted voice call" }
        val isMuted = intent?.getBooleanExtra(EXTRA_IS_MUTED, false) == true
        val launchIntent = callScreenLauncher.createLaunchIntent(this)
        val notification =
            CallNotificationHelper.buildOngoingCallNotification(
                context = this,
                peerName = peerName,
                statusText = statusText,
                isMuted = isMuted,
                launchIntent = launchIntent,
            )

        val hasMicPermission =
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasMicPermission) {
            ServiceCompat.startForeground(
                this,
                CallNotificationHelper.ONGOING_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(CallNotificationHelper.ONGOING_NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val EXTRA_PEER_NAME = "extra_peer_name"
        private const val EXTRA_STATUS_TEXT = "extra_status_text"
        private const val EXTRA_IS_MUTED = "extra_is_muted"

        fun startOrUpdate(
            context: Context,
            peerName: String,
            statusText: String,
            isMuted: Boolean,
        ) {
            val hasMicPermission =
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            if (!hasMicPermission) return
            val intent =
                Intent(context, CallForegroundService::class.java).apply {
                    putExtra(EXTRA_PEER_NAME, peerName)
                    putExtra(EXTRA_STATUS_TEXT, statusText)
                    putExtra(EXTRA_IS_MUTED, isMuted)
                }
            runCatching {
                context.startForegroundService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, CallForegroundService::class.java))
            }
        }
    }
}
