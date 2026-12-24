package dev.zophop.receiver

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import android.widget.Toast
import androidx.core.app.RemoteInput
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRepository
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.domain.engine.executors.ExternalNotificationReplyRegistry
import dev.zophop.p2p.P2pServiceManager
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Handles "Mark as read", inline "Reply", and "Copy OTP" actions from chat notifications.
 */
class ChatNotificationActionReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun p2pServiceManager(): P2pServiceManager

        fun chatRepository(): ChatRepository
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
        val externalReplyKey =
            intent.getStringExtra(ChatNotificationHelper.EXTRA_EXTERNAL_REPLY_KEY).orEmpty()
        val notificationId = intent.getIntExtra(ChatNotificationHelper.EXTRA_CHAT_NOTIFICATION_ID, -1)

        if (action == ChatNotificationHelper.ACTION_COPY_OTP) {
            val otpCode = intent.getStringExtra(ChatNotificationHelper.EXTRA_OTP_CODE).orEmpty().trim()
            if (otpCode.isNotBlank()) {
                copyOtpSensitively(context, otpCode)
            }
        }

        val hadActiveBubble =
            ChatNotificationHelper.hasActiveBubbleNotification(
                context = context,
                identifiers = listOf(chatId, chatTitle),
                explicitNotificationId = notificationId,
            )

        ChatNotificationHelper.cancelChatNotifications(
            context = context,
            identifiers = listOf(chatId, chatTitle),
            explicitNotificationId = notificationId,
            preserveActiveBubbles = true,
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
        val entryPoint =
            EntryPointAccessors.fromApplication(appContext, ReceiverEntryPoint::class.java)
        val p2pServiceManager = entryPoint.p2pServiceManager()
        val chatRepository = entryPoint.chatRepository()

        val pendingResult = goAsync()
        val exceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                Log.w("ChatNotifActionReceiver", "Unhandled error in chat notification action: ${throwable.message}", throwable)
            }
        CoroutineScope(Dispatchers.IO + SupervisorJob() + exceptionHandler).launch {
            try {
                if (action == ChatNotificationHelper.ACTION_REPLY_CHAT && replyText.isNotBlank()) {
                    val replyMessage =
                        handleReplyFromNotification(
                            appContext = appContext,
                            p2pServiceManager = p2pServiceManager,
                            chatRepository = chatRepository,
                            chatId = chatId,
                            chatTitle = chatTitle,
                            peerId = peerId,
                            externalReplyKey = externalReplyKey,
                            replyText = replyText,
                        )
                    if (hadActiveBubble && replyMessage != null) {
                        val recentMessages =
                            runCatching { chatRepository.getMessagesForChatFlow(chatId).first().takeLast(10) }
                                .getOrDefault(listOf(replyMessage))
                        ChatNotificationHelper.postChatNotification(
                            context = appContext,
                            mode = ChatNotifyMode.HIGH,
                            chatId = chatId,
                            displayTitle = chatTitle.ifBlank { replyMessage.chatTitle },
                            latestMessage = replyMessage,
                            unreadMessages = recentMessages,
                            suppressBubbleNotification = true,
                            onlyAlertOnce = true,
                            externalReplyKey = externalReplyKey,
                        )
                    }
                } else {
                    p2pServiceManager.sendReadReceiptsForChat(chatId)
                }
            } catch (e: Exception) {
                Log.w("ChatNotificationAction", "Notification action failed for chat $chatId", e)
            } finally {
                pendingResult?.finish()
            }
        }
    }

    @Suppress("LongParameterList")
    private suspend fun handleReplyFromNotification(
        appContext: Context,
        p2pServiceManager: P2pServiceManager,
        chatRepository: ChatRepository,
        chatId: String,
        chatTitle: String,
        peerId: String,
        externalReplyKey: String,
        replyText: String,
    ): ChatMessageEntity? {
        val sentP2p =
            p2pServiceManager.sendReplyFromNotification(
                chatId = chatId,
                chatTitle = chatTitle,
                peerId = peerId,
                body = replyText,
            )
        return sentP2p ?: run {
            val existingMessages =
                runCatching { chatRepository.getMessagesForChatFlow(chatId).first() }.getOrDefault(emptyList())
            ExternalNotificationReplyRegistry
                .findTarget(
                    explicitKey = externalReplyKey,
                    chatId = chatId,
                    chatTitle = chatTitle,
                    messages = existingMessages,
                )?.let { target ->
                    val sendResult = ExternalNotificationReplyRegistry.sendReply(appContext, target.key, replyText)
                    val resolvedTitle = chatTitle.ifBlank { target.conversationTitle.ifBlank { chatId } }
                    val entity =
                        ChatMessageEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            chatId = chatId,
                            chatTitle = resolvedTitle,
                            sender = "You",
                            body = replyText,
                            topic = target.packageName,
                            sourceType = "NOTIFICATION",
                            direction = ChatDirection.OUTGOING,
                            isRead = true,
                            timestamp = System.currentTimeMillis(),
                            deliveryStatus =
                                if (sendResult.isSuccess) ChatDeliveryStatus.SENT else ChatDeliveryStatus.FAILED,
                            errorMessage = sendResult.exceptionOrNull()?.message.orEmpty(),
                        )
                    chatRepository.saveMessageIfAbsent(entity)
                    chatRepository.markChatAsRead(chatId)
                    ChatNotificationHelper.publishConversationShortcut(appContext, chatId, resolvedTitle, peerId)
                    entity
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
