package dev.zophop.receiver

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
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
import dev.zophop.domain.engine.executors.ExternalNotificationReplyRegistry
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
        ExternalNotificationReplyRegistry.clear()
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
        ExternalNotificationReplyRegistry.clear()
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
            while (unread > 0 && attempts < 100) {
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
                attempts < 100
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
            while (unread > 0 && attempts < 100) {
                delay(50.milliseconds)
                unread = chatRepository.getUnreadCountFlow().first()
                attempts++
            }
            assertEquals(0, unread)
        }

    @Test
    fun onReceive_replyAction_withExternalNotificationTarget_dispatchesRemoteInputAndStoresOutgoing() =
        runBlocking {
            Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

            val externalReplyPendingIntent =
                PendingIntent.getBroadcast(
                    context,
                    777,
                    Intent("dev.zophop.TEST_EXTERNAL_REPLY").setPackage(context.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
            val extRemoteInput = android.app.RemoteInput.Builder("wa_reply_key").setLabel("Reply").build()
            val extAction =
                Notification.Action
                    .Builder(null, "Reply", externalReplyPendingIntent)
                    .addRemoteInput(extRemoteInput)
                    .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                    .build()
            val extNotification =
                Notification
                    .Builder(context, ChatNotificationHelper.CHANNEL_ID_HIGH)
                    .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
                    .setContentTitle("Alice")
                    .setContentText("Dinner tonight?")
                    .addAction(extAction)
                    .build()

            @Suppress("DEPRECATION")
            val sbn =
                StatusBarNotification(
                    "com.whatsapp",
                    "com.whatsapp",
                    42,
                    null,
                    1001,
                    0,
                    0,
                    extNotification,
                    UserHandle.getUserHandleForUid(1001),
                    1000L,
                )
            val registeredTarget = ExternalNotificationReplyRegistry.registerFromNotification(sbn)
            assertTrue(registeredTarget != null)

            val incoming =
                ChatMessageEntity(
                    id = "ext_notif_in_1",
                    chatId = "alice",
                    chatTitle = "Alice",
                    sender = "Alice",
                    body = "Dinner tonight?",
                    topic = "com.whatsapp",
                    sourceType = "NOTIFICATION",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = 40_000L,
                )
            chatRepository.saveMessage(incoming)
            ChatNotificationHelper.postChatNotification(
                context = context,
                mode = ChatNotifyMode.HIGH,
                chatId = "alice",
                displayTitle = "Alice",
                latestMessage = incoming,
                unreadMessages = listOf(incoming),
            )

            val shadowNm = Shadows.shadowOf(notificationManager)
            val notifId = ChatNotificationHelper.notificationIdForChat("alice")
            val posted = shadowNm.getNotification(notifId)
            assertEquals(ChatNotificationHelper.shortcutIdForChat("alice"), posted.shortcutId)
            assertTrue(posted.bubbleMetadata != null)
            assertEquals("Reply", posted.actions[0].title.toString())
            assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_REPLY, posted.actions[0].semanticAction)

            val replyIntent =
                Intent(ChatNotificationHelper.ACTION_REPLY_CHAT).apply {
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_ID, "alice")
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_TITLE, "Alice")
                    putExtra(ChatNotificationHelper.EXTRA_EXTERNAL_REPLY_KEY, registeredTarget?.key.orEmpty())
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_NOTIFICATION_ID, notifId)
                }
            val remoteInput = RemoteInput.Builder(ChatNotificationHelper.EXTRA_REPLY_TEXT_KEY).build()
            val resultsBundle =
                Bundle().apply {
                    putCharSequence(ChatNotificationHelper.EXTRA_REPLY_TEXT_KEY, "Yes, at 8!")
                }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), replyIntent, resultsBundle)

            receiver.onReceive(context, replyIntent)

            var messages = chatRepository.getMessagesForChatFlow("alice").first()
            var attempts = 0
            while (messages.none { it.direction == ChatDirection.OUTGOING } && attempts < 100) {
                delay(50.milliseconds)
                messages = chatRepository.getMessagesForChatFlow("alice").first()
                attempts++
            }
            val outgoing = messages.firstOrNull { it.direction == ChatDirection.OUTGOING }
            assertEquals("Yes, at 8!", outgoing?.body)
            assertEquals("NOTIFICATION", outgoing?.sourceType)
            assertEquals("com.whatsapp", outgoing?.topic)
            assertEquals(ChatDeliveryStatus.SENT, outgoing?.deliveryStatus)
            assertEquals(0, chatRepository.getUnreadCountFlow().first())

            val shadowApp = Shadows.shadowOf(context as Application)
            val externalIntent =
                shadowApp.broadcastIntents.lastOrNull { it.action == "dev.zophop.TEST_EXTERNAL_REPLY" }
            assertTrue(externalIntent != null)
            val sentResults = android.app.RemoteInput.getResultsFromIntent(externalIntent)
            assertEquals("Yes, at 8!", sentResults?.getCharSequence("wa_reply_key")?.toString())
        }

    @Test
    fun cancelChatNotifications_preserveActiveBubbles_suppressesBadgeWithoutCancellingBubble() {
        Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val msg =
            ChatMessageEntity(
                id = "bubble_msg_1",
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                sender = "Pixel 9",
                body = "Active bubble",
                isRead = false,
                timestamp = 50_000L,
                targetPeerId = "peer-p9",
            )
        ChatNotificationHelper.postChatNotification(
            context = context,
            mode = ChatNotifyMode.HIGH,
            chatId = "pixel 9",
            displayTitle = "Pixel 9",
            latestMessage = msg,
            unreadMessages = listOf(msg),
        )
        val notifId = ChatNotificationHelper.notificationIdForChat("pixel 9")
        val shadowNm = Shadows.shadowOf(notificationManager)
        val posted = shadowNm.getNotification(notifId)
        posted.flags = posted.flags or Notification.FLAG_BUBBLE
        notificationManager.notify(notifId, posted)

        ChatNotificationHelper.cancelChatNotifications(
            context = context,
            identifiers = listOf("pixel 9"),
            preserveActiveBubbles = true,
        )

        val updated = shadowNm.getNotification(notifId)
        assertTrue("Active FLAG_BUBBLE notification must not be cancelled on open", updated != null)
        assertTrue(
            "Opening a bubbled chat should suppress its badge notification",
            updated.bubbleMetadata?.isNotificationSuppressed == true,
        )

        ChatNotificationHelper.cancelChatNotifications(
            context = context,
            identifiers = listOf("pixel 9"),
            preserveActiveBubbles = false,
        )
        assertTrue(shadowNm.allNotifications.isEmpty())
    }

    @Test
    fun onReceive_replyAction_withActiveBubble_refreshesSilentlyOnHighChannel() =
        runBlocking {
            Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

            val externalReplyPendingIntent =
                PendingIntent.getBroadcast(
                    context,
                    888,
                    Intent("dev.zophop.TEST_BUBBLE_EXTERNAL_REPLY").setPackage(context.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
            val extRemoteInput = android.app.RemoteInput.Builder("wa_bubble_key").setLabel("Reply").build()
            val extAction =
                Notification.Action
                    .Builder(null, "Reply", externalReplyPendingIntent)
                    .addRemoteInput(extRemoteInput)
                    .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                    .build()
            val extNotification =
                Notification
                    .Builder(context, ChatNotificationHelper.CHANNEL_ID_HIGH)
                    .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
                    .setContentTitle("Bob")
                    .setContentText("Quick check")
                    .addAction(extAction)
                    .build()

            @Suppress("DEPRECATION")
            val sbn =
                StatusBarNotification(
                    "com.whatsapp",
                    "com.whatsapp",
                    77,
                    null,
                    1002,
                    0,
                    0,
                    extNotification,
                    UserHandle.getUserHandleForUid(1002),
                    2000L,
                )
            val registeredTarget = ExternalNotificationReplyRegistry.registerFromNotification(sbn)
            assertTrue(registeredTarget != null)

            val incoming =
                ChatMessageEntity(
                    id = "bubble_reply_in_1",
                    chatId = "bob",
                    chatTitle = "Bob",
                    sender = "Bob",
                    body = "Quick check",
                    topic = "com.whatsapp",
                    sourceType = "NOTIFICATION",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = 60_000L,
                )
            chatRepository.saveMessage(incoming)
            ChatNotificationHelper.postChatNotification(
                context = context,
                mode = ChatNotifyMode.HIGH,
                chatId = "bob",
                displayTitle = "Bob",
                latestMessage = incoming,
                unreadMessages = listOf(incoming),
            )

            val notifId = ChatNotificationHelper.notificationIdForChat("bob")
            val shadowNm = Shadows.shadowOf(notificationManager)
            val posted = shadowNm.getNotification(notifId)
            posted.flags = posted.flags or Notification.FLAG_BUBBLE
            notificationManager.notify(notifId, posted)

            val replyIntent =
                Intent(ChatNotificationHelper.ACTION_REPLY_CHAT).apply {
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_ID, "bob")
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_TITLE, "Bob")
                    putExtra(ChatNotificationHelper.EXTRA_EXTERNAL_REPLY_KEY, registeredTarget?.key.orEmpty())
                    putExtra(ChatNotificationHelper.EXTRA_CHAT_NOTIFICATION_ID, notifId)
                }
            val remoteInput = RemoteInput.Builder(ChatNotificationHelper.EXTRA_REPLY_TEXT_KEY).build()
            val resultsBundle =
                Bundle().apply {
                    putCharSequence(ChatNotificationHelper.EXTRA_REPLY_TEXT_KEY, "Got it")
                }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), replyIntent, resultsBundle)

            receiver.onReceive(context, replyIntent)

            var messages = chatRepository.getMessagesForChatFlow("bob").first()
            var attempts = 0
            while (messages.none { it.direction == ChatDirection.OUTGOING } && attempts < 100) {
                delay(50.milliseconds)
                messages = chatRepository.getMessagesForChatFlow("bob").first()
                attempts++
            }
            assertTrue(messages.any { it.direction == ChatDirection.OUTGOING && it.body == "Got it" })

            val refreshed = shadowNm.getNotification(notifId)
            assertTrue(refreshed != null)
            assertEquals(ChatNotificationHelper.CHANNEL_ID_HIGH, refreshed.channelId)
            assertTrue(refreshed.bubbleMetadata?.isNotificationSuppressed == true)
            assertTrue((refreshed.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        }

    @Test
    fun bubbleMetadata_usesMutablePendingIntentOnApi31Plus_andFallbackClearsBubbleOnReject() {
        Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val msg =
            ChatMessageEntity(
                id = "bubble_mutable_1",
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                sender = "Pixel 9",
                body = "Testing mutable bubble PendingIntent",
                isRead = false,
                timestamp = 70_000L,
                targetPeerId = "peer-p9",
            )
        ChatNotificationHelper.postChatNotification(
            context = context,
            mode = ChatNotifyMode.HIGH,
            chatId = "pixel 9",
            displayTitle = "Pixel 9",
            latestMessage = msg,
            unreadMessages = listOf(msg),
        )
        val notifId = ChatNotificationHelper.notificationIdForChat("pixel 9")
        val posted = Shadows.shadowOf(notificationManager).getNotification(notifId)
        val bubbleIntent = posted?.bubbleMetadata?.intent
        assertTrue("Bubble PendingIntent should exist", bubbleIntent != null)
        val shadowBubblePi = Shadows.shadowOf(bubbleIntent)
        assertTrue(
            "PendingIntents attached to bubbles must be mutable on API 31+",
            (shadowBubblePi.flags and PendingIntent.FLAG_MUTABLE) != 0 &&
                (shadowBubblePi.flags and PendingIntent.FLAG_IMMUTABLE) == 0,
        )

        val builder =
            NotificationCompat
                .Builder(context, ChatNotificationHelper.CHANNEL_ID_HIGH)
                .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
                .setContentTitle("Pixel 9")
                .setContentText("Fallback")
                .setBubbleMetadata(NotificationCompat.BubbleMetadata.fromPlatform(posted.bubbleMetadata))
        var attempts = 0
        var deliveredWithoutBubble = false
        ChatNotificationHelper.notifyWithBubbleFallback(
            notificationId = notifId,
            builder = builder,
            hasBubble = true,
        ) { _, built ->
            attempts++
            require(built.bubbleMetadata == null) { "Bubble rejected in test" }
            deliveredWithoutBubble = true
        }
        assertEquals(2, attempts)
        assertTrue(deliveredWithoutBubble)
    }
}
