package dev.zophop.feature.calls.engine

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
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
        val peerId = intent?.getStringExtra(EXTRA_PEER_ID).orEmpty()
        val avatarUri = intent?.getStringExtra(EXTRA_AVATAR_URI).orEmpty()
        val isVideo = intent?.getBooleanExtra(EXTRA_IS_VIDEO, false) == true
        val isScreenSharing = intent?.getBooleanExtra(EXTRA_IS_SCREEN_SHARING, false) == true
        val fallbackLabel =
            when {
                isScreenSharing -> "Sharing screen"
                isVideo -> "Encrypted video call"
                else -> "Encrypted voice call"
            }
        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT).orEmpty().ifBlank { fallbackLabel }
        val isMuted = intent?.getBooleanExtra(EXTRA_IS_MUTED, false) == true
        val launchIntent = callScreenLauncher.createLaunchIntent(this)
        val notification =
            CallNotificationHelper.buildOngoingCallNotification(
                context = this,
                peerName = peerName,
                statusText = statusText,
                isMuted = isMuted,
                launchIntent = launchIntent,
                isVideo = isVideo,
                peerId = peerId,
                avatarUri = avatarUri,
            )

        val hasMicPermission =
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        val hasCameraPermission =
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!hasMicPermission) {
                pendingProjectionPromotion?.complete(false)
                pendingProjectionPromotion = null
                stopSelf()
                return START_NOT_STICKY
            }
            var serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (isVideo && hasCameraPermission) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            if (isScreenSharing) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            runCatching {
                ServiceCompat.startForeground(
                    this,
                    CallNotificationHelper.ONGOING_NOTIFICATION_ID,
                    notification,
                    serviceType,
                )
            }.onSuccess {
                if (isScreenSharing) {
                    pendingProjectionPromotion?.complete(true)
                    pendingProjectionPromotion = null
                }
            }.onFailure { error ->
                Log.w(TAG, "Failed to start foreground call service cleanly", error)
                pendingProjectionPromotion?.complete(false)
                pendingProjectionPromotion = null
                stopSelf()
            }
        } else {
            runCatching {
                startForeground(CallNotificationHelper.ONGOING_NOTIFICATION_ID, notification)
            }.onSuccess {
                if (isScreenSharing) {
                    pendingProjectionPromotion?.complete(true)
                    pendingProjectionPromotion = null
                }
            }.onFailure { error ->
                Log.w(TAG, "Failed to start legacy foreground call service cleanly", error)
                pendingProjectionPromotion?.complete(false)
                pendingProjectionPromotion = null
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        stopSelf()
    }

    companion object {
        private const val TAG = "CallForegroundService"
        private const val EXTRA_PEER_NAME = "extra_peer_name"
        private const val EXTRA_PEER_ID = "extra_peer_id"
        private const val EXTRA_AVATAR_URI = "extra_avatar_uri"
        private const val EXTRA_STATUS_TEXT = "extra_status_text"
        private const val EXTRA_IS_MUTED = "extra_is_muted"
        private const val EXTRA_IS_VIDEO = "extra_is_video"
        private const val EXTRA_IS_SCREEN_SHARING = "extra_is_screen_sharing"

        @Volatile
        private var pendingProjectionPromotion: CompletableDeferred<Boolean>? = null

        @Suppress("LongParameterList")
        fun startOrUpdate(
            context: Context,
            peerName: String,
            statusText: String,
            isMuted: Boolean,
            isVideo: Boolean = false,
            isScreenSharing: Boolean = false,
            peerId: String = "",
            avatarUri: String = "",
        ) {
            val appContext = context.applicationContext ?: context
            val hasMicPermission =
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            if (!hasMicPermission) return
            val intent =
                Intent(appContext, CallForegroundService::class.java).apply {
                    putExtra(EXTRA_PEER_NAME, peerName)
                    putExtra(EXTRA_PEER_ID, peerId)
                    putExtra(EXTRA_AVATAR_URI, avatarUri)
                    putExtra(EXTRA_STATUS_TEXT, statusText)
                    putExtra(EXTRA_IS_MUTED, isMuted)
                    putExtra(EXTRA_IS_VIDEO, isVideo)
                    putExtra(EXTRA_IS_SCREEN_SHARING, isScreenSharing)
                }
            runCatching {
                appContext.startForegroundService(intent)
            }.onFailure { error ->
                Log.w(TAG, "Unable to promote call foreground service cleanly", error)
            }
        }

        suspend fun promoteForMediaProjection(
            context: Context,
            peerName: String,
            statusText: String,
            isMuted: Boolean,
            isVideo: Boolean,
            peerId: String = "",
            avatarUri: String = "",
        ): Boolean {
            val deferred = CompletableDeferred<Boolean>()
            pendingProjectionPromotion = deferred
            startOrUpdate(
                context = context,
                peerName = peerName,
                statusText = statusText,
                isMuted = isMuted,
                isVideo = isVideo,
                isScreenSharing = true,
                peerId = peerId,
                avatarUri = avatarUri,
            )
            return withTimeoutOrNull(3_000L) { deferred.await() } ?: false
        }

        fun stop(context: Context) {
            pendingProjectionPromotion?.complete(false)
            pendingProjectionPromotion = null
            val appContext = context.applicationContext ?: context
            runCatching {
                appContext.stopService(Intent(appContext, CallForegroundService::class.java))
            }
        }
    }
}
