package dev.zophop.receiver

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.core.app.RemoteInput
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.p2p.P2pServiceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles "Mark as read", inline "Reply", and "Copy OTP" actions from chat notifications.
 */
class ChatNotificationActionReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun p2pServiceManager(): P2pServiceManager
    }

    @Suppress("TooGenericExceptionCaught")
    override fun onReceive(
        context: Context?,
        intent: Intent?,
    ) {
        if (intent == null || context == null) return
        val action = intent.action
        if (
            action != ChatNotificationHelper.ACTION_MARK_CHAT_READ &&
            action != ChatNotificationHelper.ACTION_REPLY_CHAT &&
            action != ChatNotificationHelper.ACTION_COPY_OTP
        ) {
            return
        }

        val chatId = intent.getStringExtra(ChatNotificationHelper.EXTRA_CHAT_ID).orEmpty()
        if (chatId.isBlank()) return
        val chatTitle = intent.getStringExtra(ChatNotificationHelper.EXTRA_CHAT_TITLE).orEmpty()
        val peerId = intent.getStringExtra(ChatNotificationHelper.EXTRA_PEER_ID).orEmpty()
        val notificationId = intent.getIntExtra(ChatNotificationHelper.EXTRA_CHAT_NOTIFICATION_ID, -1)

        if (action == ChatNotificationHelper.ACTION_COPY_OTP) {
            val otpCode = intent.getStringExtra(ChatNotificationHelper.EXTRA_OTP_CODE).orEmpty().trim()
            if (otpCode.isNotBlank()) {
                copyOtpSensitively(context, otpCode)
            }
        }

        ChatNotificationHelper.cancelChatNotifications(
            context = context,
            identifiers = listOf(chatId, chatTitle),
            explicitNotificationId = notificationId,
        )

        val replyText =
            if (action == ChatNotificationHelper.ACTION_REPLY_CHAT) {
                RemoteInput
                    .getResultsFromIntent(intent)
                    ?.getCharSequence(ChatNotificationHelper.EXTRA_REPLY_TEXT_KEY)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
            } else {
                ""
            }

        val appContext = context.applicationContext ?: context
        val p2pServiceManager =
            EntryPointAccessors
                .fromApplication(appContext, ReceiverEntryPoint::class.java)
                .p2pServiceManager()

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            try {
                if (action == ChatNotificationHelper.ACTION_REPLY_CHAT && replyText.isNotBlank()) {
                    p2pServiceManager.sendReplyFromNotification(
                        chatId = chatId,
                        chatTitle = chatTitle,
                        peerId = peerId,
                        body = replyText,
                    )
                } else {
                    p2pServiceManager.sendReadReceiptsForChat(chatId)
                }
            } catch (_: Exception) {
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private fun copyOtpSensitively(
        context: Context,
        otpCode: String,
    ) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip =
            ClipData.newPlainText("ZopHop OTP", otpCode).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    description.extras =
                        PersistableBundle().apply {
                            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                }
            }
        cm?.setPrimaryClip(clip)
        Toast.makeText(context, "OTP copied", Toast.LENGTH_SHORT).show()
    }
}
