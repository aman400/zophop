package dev.zophop.feature.chat.transfer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import org.webrtc.IceCandidate
import org.webrtc.SessionDescription
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class WebRtcFileTransferService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())
    private var transferEngine: WebRtcFileTransferEngine? = null

    companion object {
        private const val NOTIFICATION_ID = 54321
        private const val CHANNEL_ID = "file_transfer_channel"

        const val ACTION_START_SENDER = "START_SENDER"
        const val ACTION_START_RECEIVER = "START_RECEIVER"
        const val EXTRA_PAYLOAD_JSON = "payload_json"

        fun startSender(context: Context, payload: ChatRichPayload) {
            val intent = Intent(context, WebRtcFileTransferService::class.java).apply {
                action = ACTION_START_SENDER
                putExtra(EXTRA_PAYLOAD_JSON, ChatRichContentCodec.encodePayload(payload))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val payloadJson = intent?.getStringExtra(EXTRA_PAYLOAD_JSON) ?: return START_NOT_STICKY
        val payload = ChatRichContentCodec.parsePayload(payloadJson) ?: return START_NOT_STICKY
        val action = intent.action

        val notification = buildNotification("Connecting...", 0, 100)
        startForeground(NOTIFICATION_ID, notification)

        val isSender = action == ACTION_START_SENDER

        transferEngine = WebRtcFileTransferEngine(
            context = this,
            isSender = isSender,
            payload = payload,
            callback = object : WebRtcTransferCallback {
                override fun onIceCandidate(candidate: IceCandidate) {
                    // Send candidate via P2pServiceManager signal
                }
                override fun onOfferCreated(sdp: SessionDescription) {
                    // Send offer via P2pServiceManager
                }
                override fun onAnswerCreated(sdp: SessionDescription) {
                    // Send answer via P2pServiceManager
                }
                override fun onTransferProgress(completedChunks: Int, totalChunks: Int) {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIFICATION_ID, buildNotification("Transferring file...", completedChunks, totalChunks))
                }
                override fun onTransferComplete() {
                    stopSelf()
                }
                override fun onTransferFailed(reason: String) {
                    stopSelf()
                }
            }
        )

        if (isSender) {
            transferEngine?.startTransferAsSender()
        }

        return START_NOT_STICKY
    }

    private fun buildNotification(text: String, progress: Int, max: Int): android.app.Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("P2P File Transfer")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setProgress(max, progress, max == 0)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "File Transfers",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        transferEngine?.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
