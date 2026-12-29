package dev.zophop.ui

import android.Manifest
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.core.app.NotificationCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.AppDatabase
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.DefaultWorkflowInitializer
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.RoomWorkflowRepository
import dev.zophop.data.getInstance
import dev.zophop.domain.engine.NodeExecutorFactory
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.findConnectedDeviceForChat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class ChatsSyncPermissionsAndSearchEdgeTest : BaseChatsUiIntegrationTest() {
    @Test
    fun roomChatRepository_renamePeerChatThread_migratesOrphanedPeerMessagesAndKeepsActivePeersSeparate() =
        runBlocking {
            val repo = RoomChatRepository(inMemoryDb.chatDao())
            repo.saveMessage(
                ChatMessageEntity(
                    id = "orphan_old_1",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "Pixel 9",
                    body = "Before delete and re-pair",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                    targetPeerId = "peer-deleted-old",
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "active_other_1",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "Pixel 9",
                    body = "Another active peer message",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1500L,
                    targetPeerId = "peer-still-active",
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "new_peer_1",
                    chatId = "work phone",
                    chatTitle = "Work Phone",
                    sender = "You",
                    body = "After re-pair",
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = 2000L,
                    targetPeerId = "peer-repaired-new",
                ),
            )

            repo.renamePeerChatThread(
                peerId = "peer-repaired-new",
                oldChatIds = listOf("pixel 9"),
                newChatId = "work phone",
                newChatTitle = "Work Phone",
                activePeerIds = listOf("peer-repaired-new", "peer-still-active"),
            )

            val workMessages = repo.getMessagesForChatFlow("work phone").first()
            assertEquals(listOf("orphan_old_1", "new_peer_1"), workMessages.map { it.id })
            assertEquals("peer-repaired-new", workMessages[0].targetPeerId)
            assertEquals("Work Phone", workMessages[0].sender)

            val otherActiveMessages = repo.getMessagesForChatFlow("pixel 9").first()
            assertEquals(listOf("active_other_1"), otherActiveMessages.map { it.id })
            assertEquals("peer-still-active", otherActiveMessages[0].targetPeerId)
        }

    @Test
    fun mainViewModel_deleteOldPeerAndRepairWithNewPeerId_mergesOrphanedChatIntoSingleThread() =
        runBlocking {
            val db = AppDatabase.getInstance(application)
            db.chatDao().clearAllChats()
            val oldCredId = "cred_p2p_old_deleted"
            val newCredId = "cred_p2p_new_repaired"
            db.credentialDao().deleteCredentialById(oldCredId)
            db.credentialDao().deleteCredentialById(newCredId)

            val viewModel = MainViewModel(application)
            viewModel.saveCredential(
                Credential(
                    id = oldCredId,
                    name = "Pixel 9",
                    type = CredentialType.P2P_PEER,
                    dataMap =
                        mapOf(
                            "peerId" to "peer-old-reinstall",
                            "deviceName" to "Pixel 9",
                            "primaryEndpoint" to "https://100.64.0.21:8443",
                        ),
                ),
            )
            MainViewModel.awaitPendingMutationsForTest()

            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "old_peer_msg_1",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "Pixel 9",
                    body = "Stale message from deleted pairing",
                    topic = "chat",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                    targetPeerId = "peer-old-reinstall",
                ),
            )

            viewModel.deleteCredential(oldCredId, deletePeerChatHistory = false)
            MainViewModel.awaitPendingMutationsForTest()

            viewModel.saveCredential(
                Credential(
                    id = newCredId,
                    name = "Pixel 9 Home",
                    type = CredentialType.P2P_PEER,
                    dataMap =
                        mapOf(
                            "peerId" to "peer-new-uri",
                            "deviceName" to "Pixel 9",
                            "primaryEndpoint" to "https://100.64.0.21:8443",
                        ),
                ),
            )
            MainViewModel.awaitPendingMutationsForTest()

            val threads =
                withTimeout(5.seconds) {
                    db.chatDao().getChatThreadsFlow().first { list ->
                        list.size == 1 && list.single().chatId == "p2p:peer-new-uri" && list.single().messageCount == 1
                    }
                }
            assertEquals("Pixel 9", threads.single().chatTitle)
            val mergedMessages = db.chatDao().getMessagesForChatFlow("p2p:peer-new-uri").first()
            assertEquals("peer-new-uri", mergedMessages.single().targetPeerId)
            assertEquals("Pixel 9", mergedMessages.single().sender)

            viewModel.cancelViewModelScopeForTest()
            db.chatDao().clearAllChats()
            db.credentialDao().deleteCredentialById(oldCredId)
            db.credentialDao().deleteCredentialById(newCredId)
        }

    @Test
    fun findConnectedDeviceForChat_doesNotBindSingleDeviceToDuplicateThreadWhenClaimed() {
        val device =
            ConnectedChatDevice(
                peer = P2pPeerConfig(peerId = "peer-new", name = "Work Phone", deviceName = "Pixel 9"),
                displayName = "Work Phone",
                chatId = "work phone",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "LAN",
                lastSeenAt = 1000L,
            )
        val claimedIds = setOf("work phone", "pixel 9")

        assertEquals(device, findConnectedDeviceForChat("work phone", "Work Phone", listOf(device), claimedIds))
        assertNull(findConnectedDeviceForChat("pixel 9", "Pixel 9", listOf(device), claimedIds))
        assertEquals(device, findConnectedDeviceForChat("pixel 9", "Pixel 9", listOf(device), setOf("pixel 9")))
    }

    @Test
    fun p2pServiceManager_handleInboundMessage_workflowMessageWithoutTriggerOrSink_storesInPeerChatWindow() =
        runBlocking {
            val chatRepo = RoomChatRepository(inMemoryDb.chatDao())
            val credRepo = RoomCredentialRepository(inMemoryDb.credentialDao())
            val workflowRepo = RoomWorkflowRepository(inMemoryDb.workflowDao(), inMemoryDb.preconditionDao())
            val settingsRepo = EncryptedSettingsRepository(application)
            settingsRepo.saveSettings(AppSettings(p2pServerEnabled = true))

            P2pIdentityStore.upsertPeer(
                credRepo,
                P2pPeerConfig(
                    credentialId = "cred_p2p_inbound_1",
                    name = "Sender Phone",
                    peerId = "peer-sender-1",
                    deviceName = "Pixel 9",
                ),
            )

            // Active workflow with P2P trigger -> HTTP action (no MESSAGE_SINK_ACTION) AND another with non-matching topic filter -> sink
            workflowRepo.saveWorkflow(
                Workflow(
                    id = "wf_p2p_no_sink",
                    name = "Forward to Webhook",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode("n1", "P2P Trigger", NodeType.P2P_MESSAGE_TRIGGER, configJson = "{}"),
                            WorkflowNode("n2", "HTTP", NodeType.HTTP_ACTION, configJson = """{"url":"http://127.0.0.1:1/noop"}"""),
                        ),
                    connections = listOf(WorkflowConnection(fromNodeId = "n1", toNodeId = "n2")),
                ),
            )
            workflowRepo.saveWorkflow(
                Workflow(
                    id = "wf_p2p_filtered_sink",
                    name = "Only Alerts Sink",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode("t1", "P2P Alerts", NodeType.P2P_MESSAGE_TRIGGER, configJson = """{"topicFilter":"^alerts$"}"""),
                            WorkflowNode("s1", "Sink", NodeType.MESSAGE_SINK_ACTION, configJson = """{"notifyMode":"NONE"}"""),
                        ),
                    connections = listOf(WorkflowConnection(fromNodeId = "t1", toNodeId = "s1")),
                ),
            )

            val manager =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepo,
                    credentialRepository = credRepo,
                    workflowRepository = workflowRepo,
                    workflowEngine = WorkflowEngine(PreconditionEvaluator(application, credentialRepository = credRepo), credRepo),
                    chatRepository = chatRepo,
                )

            manager.handleInboundMessage(
                P2pInboundMessage(
                    messageId = "p2p_exec_1_node_1",
                    peerId = "peer-sender-1",
                    peerName = "Pixel 9",
                    peerIp = "100.64.0.10",
                    vpnInterface = "tun0",
                    topic = "message",
                    body = "Your verification code is 918273",
                    timestamp = 5000L,
                    keyVersion = 1,
                    credentialId = "cred_p2p_inbound_1",
                ),
            )

            val messages = chatRepo.getMessagesForChatFlow("p2p:peer-sender-1").first()
            assertEquals(1, messages.size)
            assertEquals("p2p_exec_1_node_1", messages.single().id)
            assertEquals("Your verification code is 918273", messages.single().body)
            assertEquals("message", messages.single().topic)
            assertEquals("peer-sender-1", messages.single().targetPeerId)
            assertEquals("Pixel 9", messages.single().sender)
        }

    @Test
    fun p2pServiceManager_handleInboundMessage_withMatchingTriggerAndReachableSink_doesNotDuplicateMessage() =
        runBlocking {
            val chatRepo = RoomChatRepository(inMemoryDb.chatDao())
            val credRepo = RoomCredentialRepository(inMemoryDb.credentialDao())
            val workflowRepo = RoomWorkflowRepository(inMemoryDb.workflowDao(), inMemoryDb.preconditionDao())
            val settingsRepo = EncryptedSettingsRepository(application)
            settingsRepo.saveSettings(AppSettings(p2pServerEnabled = true))

            P2pIdentityStore.upsertPeer(
                credRepo,
                P2pPeerConfig(
                    credentialId = "cred_p2p_inbound_2",
                    name = "Office Phone",
                    peerId = "peer-sender-2",
                    deviceName = "Pixel 8",
                ),
            )

            val sinkWorkflow =
                Workflow(
                    id = "wf_p2p_matching_sink",
                    name = "Store OTP Sink",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode("t1", "P2P OTP", NodeType.P2P_MESSAGE_TRIGGER, configJson = """{"topicFilter":"^otp$"}"""),
                            WorkflowNode("s1", "Sink", NodeType.MESSAGE_SINK_ACTION, configJson = """{"notifyMode":"NONE"}"""),
                        ),
                    connections = listOf(WorkflowConnection(fromNodeId = "t1", toNodeId = "s1")),
                )
            workflowRepo.saveWorkflow(sinkWorkflow)

            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(application, credentialRepository = credRepo),
                    credentialRepository = credRepo,
                    executorFactory =
                        NodeExecutorFactory(
                            credentialRepository = credRepo,
                            chatRepository = chatRepo,
                        ),
                )
            val manager =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepo,
                    credentialRepository = credRepo,
                    workflowRepository = workflowRepo,
                    workflowEngine = engine,
                    chatRepository = chatRepo,
                )

            val launched =
                manager.handleInboundMessage(
                    P2pInboundMessage(
                        messageId = "p2p_exec_2_node_2",
                        peerId = "peer-sender-2",
                        peerName = "Pixel 8",
                        peerIp = "100.64.0.12",
                        vpnInterface = "tun0",
                        topic = "otp",
                        body = "Login OTP 771122",
                        timestamp = 6000L,
                        keyVersion = 1,
                        credentialId = "cred_p2p_inbound_2",
                    ),
                )
            assertEquals(1, launched)

            val stored =
                withTimeout(5.seconds) {
                    chatRepo.getMessagesForChatFlow("p2p:peer-sender-2").first { it.isNotEmpty() }
                }
            assertEquals(1, stored.size)
            assertEquals("p2p_exec_2_node_2", stored.single().id)
            assertEquals("Login OTP 771122", stored.single().body)
            assertEquals("wf_p2p_matching_sink", stored.single().workflowId)
        }

    @Test
    fun deletedStarterWorkflow_isNotRecreatedByInboundP2pMessageOrRestart() =
        runBlocking {
            val chatRepo = RoomChatRepository(inMemoryDb.chatDao())
            val credRepo = RoomCredentialRepository(inMemoryDb.credentialDao())
            val workflowRepo = RoomWorkflowRepository(inMemoryDb.workflowDao(), inMemoryDb.preconditionDao())
            val settingsRepo = EncryptedSettingsRepository(application)
            settingsRepo.saveSettings(AppSettings(p2pServerEnabled = true))

            val firstRunInitializer = DefaultWorkflowInitializer(workflowRepo, application)
            firstRunInitializer.checkAndInitialize()
            assertEquals(1, workflowRepo.getWorkflowCount())

            // Simulate user deleting the starter workflow
            firstRunInitializer.markInitialized()
            workflowRepo.deleteWorkflow(DefaultWorkflowInitializer.DEFAULT_WORKFLOW_ID)
            assertEquals(0, workflowRepo.getWorkflowCount())

            P2pIdentityStore.upsertPeer(
                credRepo,
                P2pPeerConfig(
                    credentialId = "cred_p2p_starter_test",
                    name = "Peer Phone",
                    peerId = "peer-starter-1",
                    deviceName = "Pixel 9",
                ),
            )

            val manager =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepo,
                    credentialRepository = credRepo,
                    workflowRepository = workflowRepo,
                    workflowEngine = WorkflowEngine(PreconditionEvaluator(application, credentialRepository = credRepo), credRepo),
                    chatRepository = chatRepo,
                )

            manager.handleInboundMessage(
                P2pInboundMessage(
                    messageId = "p2p_remote_1",
                    peerId = "peer-starter-1",
                    peerName = "Pixel 9",
                    peerIp = "100.64.0.10",
                    vpnInterface = "tun0",
                    topic = "message",
                    body = "Hello after deleting starter workflow",
                    timestamp = 7000L,
                    keyVersion = 1,
                    credentialId = "cred_p2p_starter_test",
                ),
            )

            // Remote P2P message still lands in chat, and starter workflow stays deleted
            val chatMessages = chatRepo.getMessagesForChatFlow("p2p:peer-starter-1").first()
            assertEquals(1, chatMessages.size)
            assertEquals(0, workflowRepo.getWorkflowCount())

            // Simulating app restart with a fresh DefaultWorkflowInitializer instance must also keep it deleted
            val restartInitializer = DefaultWorkflowInitializer(workflowRepo, application)
            restartInitializer.checkAndInitialize()
            assertEquals(0, workflowRepo.getWorkflowCount())
        }

    @Test
    fun chatsScreen_whenNotificationPermissionMissing_showsBannerAndRequestsNativePermissionFirst() {
        val hasNotifPermission = mutableStateOf(false)
        var nativePermissionRequests = 0
        val threads =
            listOf(
                ChatThreadSummary(
                    chatId = "bank",
                    chatTitle = "Bank",
                    lastSender = "HDFC",
                    lastBody = "Your OTP is 445566",
                    lastTopic = "otp",
                    lastSourceType = "SMS",
                    lastWorkflowName = "",
                    lastTimestamp = 1_700_000_000_000L,
                    messageCount = 1,
                    unreadCount = 1,
                ),
            )

        composeTestRule.setContent {
            ChatsScreen(
                threads = threads,
                hasNotificationPermission = hasNotifPermission.value,
                onRequestNotificationPermission = {
                    nativePermissionRequests++
                    hasNotifPermission.value = true
                },
                onOpenChat = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithTag("chats_notification_permission_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Enable App Notifications").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chats_enable_notifications_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, nativePermissionRequests)
        composeTestRule.onNodeWithText("Notification Permission Required").assertDoesNotExist()
        composeTestRule.onNodeWithTag("chats_notification_permission_banner").assertDoesNotExist()
    }

    @Test
    fun chatsScreen_subsequentClickAfterDenial_opensNotificationRationaleDialog() {
        var nativePermissionRequests = 0

        composeTestRule.setContent {
            ChatsScreen(
                threads = emptyList(),
                hasNotificationPermission = false,
                onRequestNotificationPermission = { nativePermissionRequests++ },
                onOpenChat = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithTag("chats_notification_permission_banner").assertIsDisplayed()

        // First click launches Android native permission prompt (simulated denial)
        composeTestRule.onNodeWithTag("chats_enable_notifications_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, nativePermissionRequests)
        composeTestRule.onNodeWithText("Notification Permission Required").assertDoesNotExist()

        // Second click opens rationale dialog instead of re-invoking native prompt
        composeTestRule.onNodeWithTag("chats_enable_notifications_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, nativePermissionRequests)
        composeTestRule.onNodeWithText("Notification Permission Required").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open Settings").assertIsDisplayed()

        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Notification Permission Required").assertDoesNotExist()
        composeTestRule.onNodeWithTag("chats_notification_permission_banner").assertIsDisplayed()
    }

    @Test
    fun chatsScreen_whenNotificationPermissionGranted_hidesBannerAndDismissWorks() {
        val hasNotifPermission = mutableStateOf(true)

        composeTestRule.setContent {
            ChatsScreen(
                threads = emptyList(),
                hasNotificationPermission = hasNotifPermission.value,
                onRequestNotificationPermission = {},
                onOpenChat = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithTag("chats_notification_permission_banner").assertDoesNotExist()

        hasNotifPermission.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chats_notification_permission_banner").assertIsDisplayed()

        composeTestRule.onNodeWithTag("chats_dismiss_notifications_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chats_notification_permission_banner").assertDoesNotExist()
    }

    @Test
    fun chatNotificationHelper_publishesLongLivedShortcutLocusIdAndBubbleMetadata() {
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val msg =
            ChatMessageEntity(
                id = "bubble_meta_1",
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                sender = "Pixel 9",
                body = "Hey, free to chat?",
                sourceType = "P2P",
                direction = ChatDirection.INCOMING,
                isRead = false,
                timestamp = 12_000L,
                targetPeerId = "peer-pixel-9",
            )

        ChatNotificationHelper.postChatNotification(
            context = application,
            mode = ChatNotifyMode.HIGH,
            chatId = "pixel 9",
            displayTitle = "Pixel 9",
            latestMessage = msg,
            unreadMessages = listOf(msg),
        )

        val shadowNm = Shadows.shadowOf(notificationManager)
        val posted = shadowNm.getNotification(ChatNotificationHelper.notificationIdForChat("pixel 9"))
        assertNotNull(posted)

        val expectedShortcutId = ChatNotificationHelper.shortcutIdForChat("peer-pixel-9")
        assertEquals(expectedShortcutId, posted!!.shortcutId)
        assertEquals(expectedShortcutId, NotificationCompat.getLocusId(posted)?.id)

        val bubbleMetadata = NotificationCompat.getBubbleMetadata(posted)
        assertNotNull(bubbleMetadata)
        assertEquals(600, bubbleMetadata?.desiredHeight)
        assertFalse(bubbleMetadata?.isNotificationSuppressed ?: true)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val shadowBubblePi = Shadows.shadowOf(bubbleMetadata?.intent)
            assertTrue(
                "PendingIntents attached to bubbles must be mutable on API 31+",
                (shadowBubblePi.flags and android.app.PendingIntent.FLAG_MUTABLE) != 0 &&
                    (shadowBubblePi.flags and android.app.PendingIntent.FLAG_IMMUTABLE) == 0,
            )
        }

        val bubbleTargetIntent = Shadows.shadowOf(bubbleMetadata!!.intent!!).savedIntent
        assertEquals(
            "dev.zophop.ui.chats.ChatBubbleActivity",
            bubbleTargetIntent.component?.className,
        )
        assertEquals("pixel 9", bubbleTargetIntent.getStringExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_ID))
        assertEquals("Pixel 9", bubbleTargetIntent.getStringExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_TITLE))
        assertEquals("peer-pixel-9", bubbleTargetIntent.getStringExtra(ChatNotificationHelper.EXTRA_PEER_ID))

        val shortcuts = ShortcutManagerCompat.getDynamicShortcuts(application)
        val publishedShortcut = shortcuts.firstOrNull { it.id == expectedShortcutId }
        assertNotNull(publishedShortcut)
        assertEquals("Pixel 9", publishedShortcut?.shortLabel?.toString())
        assertEquals(expectedShortcutId, publishedShortcut?.locusId?.id)
    }

    @Test
    fun chatDetailScreen_bubbleMode_rendersComposerWithoutConnectedDeviceForExternalReply() {
        var sentReply = ""
        val msg =
            ChatMessageEntity(
                id = "ext_bubble_ui_1",
                chatId = "alice",
                chatTitle = "Alice",
                sender = "Alice",
                body = "Ping from WhatsApp",
                topic = "com.whatsapp",
                sourceType = "NOTIFICATION",
                direction = ChatDirection.INCOMING,
                isRead = false,
                timestamp = 20_000L,
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "alice",
                chatTitle = "Alice",
                messages = listOf(msg),
                connectedDevice = null,
                isBubbleMode = true,
                onSendMessage = { sentReply = it },
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithText("Ping from WhatsApp").assertIsDisplayed()
        composeTestRule.onNodeWithText("Message").performTextInput("On my way")
        composeTestRule.onNodeWithContentDescription("Send message").performClick()
        composeTestRule.waitForIdle()
        assertEquals("On my way", sentReply)
    }

    @Test
    fun chatBubbleActivity_manifestConfigAllowsEmbeddedDocumentBubble() {
        val activityInfo =
            application.packageManager.getActivityInfo(
                ComponentName(application, dev.zophop.ui.chats.ChatBubbleActivity::class.java),
                0,
            )
        assertFalse(activityInfo.exported)
        assertEquals(ActivityInfo.DOCUMENT_LAUNCH_ALWAYS, activityInfo.documentLaunchMode)
    }

    @Test
    fun chatDetailScreen_queuedMessages_showsBannerRetryAllAndBubbleStatus() {
        val retriedIds = mutableListOf<String>()
        var retryAllClicks = 0
        val now = System.currentTimeMillis()
        val queuedMsg =
            ChatMessageEntity(
                id = "m_queued_1",
                chatId = "pixel 8",
                chatTitle = "Pixel 8",
                sender = "You",
                body = "Waiting for VPN",
                sourceType = "P2P",
                direction = ChatDirection.OUTGOING,
                deliveryStatus = ChatDeliveryStatus.QUEUED,
                retryAttemptCount = 1,
                nextRetryAtMs = now + 60_000L,
                queueDeadlineMs = now + 3_600_000L,
                errorMessage = "Queued (attempt 1/5) • VPN offline",
                isRead = true,
                timestamp = now - 1000L,
                targetPeerId = "peer-p8",
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "pixel 8",
                chatTitle = "Pixel 8",
                messages = listOf(queuedMsg),
                onRetryMessage = { retriedIds.add(it) },
                onRetryAllQueued = { retryAllClicks++ },
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 queued for auto-retry").assertIsDisplayed()
        composeTestRule.onNodeWithText("Retry all").assertIsDisplayed()
        composeTestRule.onNodeWithText("Queued • Tap to retry").assertIsDisplayed()

        composeTestRule.onNodeWithText("Retry all").performClick()
        assertEquals(1, retryAllClicks)

        composeTestRule.onNodeWithText("Queued • Tap to retry").performClick()
        assertEquals(listOf("m_queued_1"), retriedIds)
    }

    @Test
    fun roomChatRepository_searchMessages_ignoresPayloadJsonInternalsAndDefaultP2pMetadata() =
        runBlocking {
            val repo = RoomChatRepository(inMemoryDb.chatDao())
            repo.saveMessage(
                ChatMessageEntity(
                    id = "rich_photo_1",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "You",
                    body = "Sunset beach",
                    topic = "chat",
                    direction = ChatDirection.OUTGOING,
                    messageType = ChatMessageType.PHOTO,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                mediaId = "media-uuid-999",
                                fileName = "vacation_pic.jpg",
                                mimeType = "image/jpeg",
                                sha256 = "deadbeef12345678",
                                thumbnailBase64 = "ZmFrZUJhc2U2NFRoaXNTaG91bGROb3RNYXRjaA==",
                            ),
                        ),
                    timestamp = 1000L,
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "rich_call_1",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "Pixel 9",
                    body = "",
                    topic = "chat",
                    direction = ChatDirection.INCOMING,
                    messageType = ChatMessageType.CALL,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                callId = "call-secret-123",
                                callMediaType = "VIDEO",
                                callOutcome = "COMPLETED",
                                callDurationSeconds = 45L,
                            ),
                        ),
                    timestamp = 2000L,
                ),
            )

            // Non-matching queries must NOT hit internal JSON keys, Base64, hashes, "chat" topic, or default "You" sender
            assertTrue(repo.searchMessages("thumbnailBase64").first().isEmpty())
            assertTrue(repo.searchMessages("Base64ThisShouldNotMatch").first().isEmpty())
            assertTrue(repo.searchMessages("deadbeef").first().isEmpty())
            assertTrue(repo.searchMessages("media-uuid").first().isEmpty())
            assertTrue(repo.searchMessages("call-secret").first().isEmpty())
            assertTrue(repo.searchMessages("chat").first().isEmpty())
            assertTrue(repo.searchMessages("you").first().isEmpty())
            assertTrue(repo.searchMessages("zzzz_nothing_matches").first().isEmpty())

            // Human-visible caption, fileName, and formatted call preview still match
            assertEquals(listOf("rich_photo_1"), repo.searchMessages("Sunset").first().map { it.id })
            assertEquals(listOf("rich_photo_1"), repo.searchMessages("vacation_pic.jpg").first().map { it.id })
            assertEquals(listOf("rich_call_1"), repo.searchMessages("Video call").first().map { it.id })
        }

    @Test
    fun chatsScreen_search_ignoresDefaultChatTopicAndOutgoingSenderAndShowsEmptyState() {
        val thread =
            ChatThreadSummary(
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                lastSender = "You",
                lastBody = "Hello there",
                lastTopic = "chat",
                lastSourceType = "P2P",
                lastWorkflowName = "",
                lastTimestamp = 5000L,
                messageCount = 1,
                unreadCount = 0,
                lastDirection = ChatDirection.OUTGOING,
            )
        val searchQueryState = mutableStateOf("chat")

        composeTestRule.setContent {
            ChatsScreen(
                threads = listOf(thread),
                searchQuery = searchQueryState.value,
                matchingMessages = emptyList(),
                onOpenChat = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithText("No Matching Chats or Messages").assertIsDisplayed()

        searchQueryState.value = "you"
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("No Matching Chats or Messages").assertIsDisplayed()

        searchQueryState.value = "Pixel"
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Chats").assertIsDisplayed()
    }

    @Test
    fun chatDetailScreen_searchInChat_focusesInputAndHandlesNoMatchesCleanly() {
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "m1",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Lunch at noon",
                    topic = "chat",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "m2",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "Sounds good",
                    topic = "chat",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 2000L,
                ),
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "pixel 8",
                chatTitle = "Pixel 8",
                messages = messages,
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithContentDescription("Chat options").performClick()
        composeTestRule.onNodeWithText("Search in chat").performClick()
        composeTestRule.waitForIdle()

        // Search input is focused automatically when search opens
        composeTestRule.onNode(hasSetTextAction() and hasText("Search in chat")).assertIsFocused()

        // Query matching only internal "You" sender or chatTitle must return 0/0 matches
        composeTestRule.onNodeWithText("Search in chat").performTextInput("you")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("0/0").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Next match").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Previous match").assertDoesNotExist()

        composeTestRule.onNode(hasSetTextAction()).performTextClearance()
        composeTestRule.onNode(hasSetTextAction()).performTextInput("pixel")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("0/0").assertIsDisplayed()

        // Matching query shows 1/1, then adding non-matching suffix transitions cleanly back to 0/0
        composeTestRule.onNode(hasSetTextAction()).performTextClearance()
        composeTestRule.onNode(hasSetTextAction()).performTextInput("noon")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1/1").assertIsDisplayed()

        composeTestRule.onNode(hasSetTextAction()).performTextInput("zzz")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("0/0").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Next match").assertDoesNotExist()
    }

    @Test
    fun chatsScreen_showsFullScreenCallAlertBannerWhenDevicesConnectedAndPermissionMissing() {
        var requestedFsi = false
        val device =
            ConnectedChatDevice(
                peer =
                    P2pPeerConfig(
                        peerId = "peer-fsi-1",
                        deviceName = "Pixel 8",
                        primaryEndpoint = "https://192.168.1.25:8443",
                        sharedSecret = "secret",
                    ),
                displayName = "Pixel 8",
                chatId = "pixel 8",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "192.168.1.25:8443",
                lastSeenAt = 1000L,
            )

        composeTestRule.setContent {
            ChatsScreen(
                threads = emptyList(),
                connectedDevices = listOf(device),
                hasNotificationPermission = true,
                hasFullScreenIntentPermission = false,
                onRequestFullScreenIntentPermission = { requestedFsi = true },
                onOpenChat = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithTag("chats_full_screen_call_permission_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chats_enable_full_screen_call_button").performClick()
        assertTrue(requestedFsi)

        composeTestRule.onNodeWithTag("chats_dismiss_full_screen_call_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chats_full_screen_call_permission_banner").assertDoesNotExist()
    }

    @Test
    fun chatDetailScreen_typingIndicator_scrollsIntoViewAndShowsTopBarStatus() {
        val peerTyping = mutableStateOf(false)
        val device =
            ConnectedChatDevice(
                peer =
                    P2pPeerConfig(
                        peerId = "peer-typing-1",
                        deviceName = "Pixel 8",
                        primaryEndpoint = "https://192.168.1.25:8443",
                        sharedSecret = "secret",
                    ),
                displayName = "Pixel 8",
                chatId = "pixel 8",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "192.168.1.25:8443",
                lastSeenAt = 1000L,
            )
        val messages =
            (1..25).map { idx ->
                ChatMessageEntity(
                    id = "m-$idx",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = if (idx % 2 == 0) "You" else "Pixel 8",
                    body = "Message #$idx with enough text to test scrolling and inline footer layout",
                    direction = if (idx % 2 == 0) ChatDirection.OUTGOING else ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = idx * 1000L,
                )
            }

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "pixel 8",
                chatTitle = "Pixel 8",
                messages = messages,
                connectedDevice = device,
                isPeerTypingProvider = { peerTyping.value },
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_typing_indicator_bubble").assertDoesNotExist()
        composeTestRule.onNodeWithText("typing...").assertDoesNotExist()

        composeTestRule.runOnIdle {
            peerTyping.value = true
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("typing...").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat_typing_indicator_bubble").assertIsDisplayed()

        composeTestRule.runOnIdle {
            peerTyping.value = false
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_typing_indicator_bubble").assertDoesNotExist()
        composeTestRule.onNodeWithText("typing...").assertDoesNotExist()
    }
}
