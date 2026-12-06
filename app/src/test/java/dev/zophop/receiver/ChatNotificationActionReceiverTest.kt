package dev.zophop.receiver

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.RemoteInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ChatNotifyMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = HiltTestApplication::class)
class ChatNotificationActionReceiverTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject
    lateinit var chatRepository: ChatRepository

    @Inject
    lateinit var credentialRepository: CredentialRepository

    private lateinit var context: Context
    private lateinit var notificationManager: NotificationManager
    private lateinit var receiver: ChatNotificationActionReceiver

    @Before
    fun setUp() {
        hiltRule.inject()
        context = ApplicationProvider.getApplicationContext()
        notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancelAll()
        receiver = ChatNotificationActionReceiver()
        runBlocking {
            chatRepository.clearAllChats()
            credentialRepository.getAllCredentialsFlow().first().forEach {
                credentialRepository.deleteCredential(it.id)
            }
        }
    }

    @After
    fun tearDown() {
        notificationManager.cancelAll()
        runBlocking {
            chatRepository.clearAllChats()
            credentialRepository.getAllCredentialsFlow().first().forEach {
                credentialRepository.deleteCredential(it.id)
            }
        }
    }

    @Test
    fun onReceive_ignoresInvalidInputsSafely() {
        receiver.onReceive(null, null)
        receiver.onReceive(context, null)
        receiver.onReceive(context, Intent("android.intent.action.VIEW"))
        receiver.onReceive(
            context,
            Intent(ChatNotificationHelper.ACTION_MARK_CHAT_READ).apply {
                putExtra(ChatNotificationHelper.EXTRA_CHAT_ID, "")
            },
        )
    }

    @Test
    fun onReceive_markAsRead_cancelsNotificationAndMarksChatAsRead() =
        runBlocking {
            Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

            val msg =
                ChatMessageEntity(
                    id = "notif_msg_1",
                    chatId = "bank alerts",
                    chatTitle = "Bank Alerts",
                    sender = "HDFC",
                    body = "Your OTP is 555666",
                    isRead = false,
                    timestamp = 10_000L,
                )
            chatRepository.saveMessage(msg)
            ChatNotificationHelper.postChatNotification(
                context = context,
                mode = ChatNotifyMode.HIGH,
                chatId = "bank alerts",
                displayTitle = "Bank Alerts",
                latestMessage = msg,
                unreadMessages = listOf(msg),
            )

            val shadowNm = Shadows.shadowOf(notificationManager)
            val notifId = ChatNotificationHelper.notificationIdForChat("bank alerts")
            assertEquals(1, shadowNm.allNotifications.size)

            val actionIntent =
                Intent(ChatNotificationHelper.ACTION_MARK_CHAT_READ).apply {
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_ID, "bank alerts")
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_NOTIFICATION_ID, notifId)
                }
            receiver.onReceive(context, actionIntent)

            assertTrue(shadowNm.allNotifications.isEmpty())

            var unread = chatRepository.getUnreadCountFlow().first()
            var attempts = 0
            while (unread > 0 && attempts < 30) {
                delay(50.milliseconds)
                unread = chatRepository.getUnreadCountFlow().first()
                attempts++
            }
            assertEquals(0, unread)
        }

    @Test
    fun onReceive_replyAction_withRemoteInput_cancelsNotificationMarksReadAndEnqueuesReply() =
        runBlocking {
            Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

            val incoming =
                ChatMessageEntity(
                    id = "notif_p2p_in_1",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "Pixel 9",
                    body = "Ping!",
                    isRead = false,
                    timestamp = 20_000L,
                    targetPeerId = "peer-pixel-9",
                )
            chatRepository.saveMessage(incoming)
            ChatNotificationHelper.postChatNotification(
                context = context,
                mode = ChatNotifyMode.HIGH,
                chatId = "pixel 9",
                displayTitle = "Pixel 9",
                latestMessage = incoming,
                unreadMessages = listOf(incoming),
            )

            val shadowNm = Shadows.shadowOf(notificationManager)
            val notifId = ChatNotificationHelper.notificationIdForChat("pixel 9")
            assertEquals(1, shadowNm.allNotifications.size)

            val replyIntent =
                Intent(ChatNotificationHelper.ACTION_REPLY_CHAT).apply {
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_ID, "pixel 9")
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_TITLE, "Pixel 9")
                    putExtra(ChatNotificationHelper.EXTRA_PEER_ID, "peer-pixel-9")
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_NOTIFICATION_ID, notifId)
                }
            val remoteInput = RemoteInput.Builder(ChatNotificationHelper.EXTRA_REPLY_TEXT_KEY).build()
            val resultsBundle =
                Bundle().apply {
                    putCharSequence(ChatNotificationHelper.EXTRA_REPLY_TEXT_KEY, "Got it, thanks!")
                }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), replyIntent, resultsBundle)

            receiver.onReceive(context, replyIntent)

            assertTrue(shadowNm.allNotifications.isEmpty())

            var messages = chatRepository.getMessagesForChatFlow("pixel 9").first()
            var attempts = 0
            while (
                messages.none {
                    it.direction == ChatDirection.OUTGOING && it.deliveryStatus != ChatDeliveryStatus.PENDING
                } &&
                attempts < 40
            ) {
                delay(50.milliseconds)
                messages = chatRepository.getMessagesForChatFlow("pixel 9").first()
                attempts++
            }
            val outgoing = messages.firstOrNull { it.direction == ChatDirection.OUTGOING }
            assertEquals("Got it, thanks!", outgoing?.body)
            assertEquals("peer-pixel-9", outgoing?.targetPeerId)
            assertEquals(0, chatRepository.getUnreadCountFlow().first())
        }

    @Test
    fun onReceive_copyOtpAction_attachesNotificationActionCopiesSensitivelyAndMarksRead() =
        runBlocking {
            Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

            val otpMsg =
                ChatMessageEntity(
                    id = "notif_otp_copy_1",
                    chatId = "bank alerts",
                    chatTitle = "Bank Alerts",
                    sender = "HDFC",
                    body = "Your OTP is 555666. Valid for 5 mins.",
                    isRead = false,
                    timestamp = 30_000L,
                )
            chatRepository.saveMessage(otpMsg)
            ChatNotificationHelper.postChatNotification(
                context = context,
                mode = ChatNotifyMode.HIGH,
                chatId = "bank alerts",
                displayTitle = "Bank Alerts",
                latestMessage = otpMsg,
                unreadMessages = listOf(otpMsg),
            )

            val shadowNm = Shadows.shadowOf(notificationManager)
            val notifId = ChatNotificationHelper.notificationIdForChat("bank alerts")
            val posted = shadowNm.getNotification(notifId)
            assertEquals(2, posted.actions.size)
            assertEquals("Copy OTP 555666", posted.actions[0].title.toString())
            assertEquals("Mark as read", posted.actions[1].title.toString())

            val copyIntent =
                Intent(ChatNotificationHelper.ACTION_COPY_OTP).apply {
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_ID, "bank alerts")
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_TITLE, "Bank Alerts")
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_NOTIFICATION_ID, notifId)
                    putExtra(ChatNotificationHelper.EXTRA_OTP_CODE, "555666")
                }
            receiver.onReceive(context, copyIntent)

            assertTrue(shadowNm.allNotifications.isEmpty())

            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            assertEquals("555666", clip?.getItemAt(0)?.text?.toString())
            assertTrue(clip?.description?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true)

            var unread = chatRepository.getUnreadCountFlow().first()
            var attempts = 0
            while (unread > 0 && attempts < 30) {
                delay(50.milliseconds)
                unread = chatRepository.getUnreadCountFlow().first()
                attempts++
            }
            assertEquals(0, unread)
        }
}
