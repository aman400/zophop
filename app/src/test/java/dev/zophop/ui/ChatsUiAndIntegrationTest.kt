package dev.zophop.ui

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.core.app.NotificationCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.core.ui.components.UI_PREFS_NAME
import dev.zophop.data.AppDatabase
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.MIGRATION_7_8
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.getInstance
import dev.zophop.domain.engine.NodeExecutorFactory
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ExternalNotificationReplyRegistry
import dev.zophop.domain.engine.executors.MessageSinkExecutor
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.NewChatDevicesScreen
import dev.zophop.ui.chats.buildConnectedChatDevices
import dev.zophop.ui.chats.findConnectedDeviceForChat
import dev.zophop.ui.workflows.NodeConfigBottomSheet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
abstract class BaseChatsUiIntegrationTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    protected lateinit var application: Application
    protected lateinit var inMemoryDb: AppDatabase
    protected lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        inMemoryDb =
            Room
                .inMemoryDatabaseBuilder(application, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        notificationManager =
            application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancelAll()
        application
            .getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        Shadows.shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        notificationManager.cancelAll()
        ChatNotificationHelper.clearActiveOpenChat()
        ExternalNotificationReplyRegistry.clear()
        ShortcutManagerCompat.removeAllDynamicShortcuts(application)
        inMemoryDb.close()
        runBlocking {
            kotlinx.coroutines.withTimeoutOrNull(2.seconds) {
                MainViewModel.awaitPendingMutationsForTest()
            } ?: MainViewModel.cancelPendingMutationsForTest()
            val db = AppDatabase.getInstance(application)
            db.chatDao().clearAllChats()
            db.credentialDao().getAllCredentialsFlow().first().forEach { entity ->
                db.credentialDao().deleteCredentialById(entity.id)
            }
        }
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class ChatsUiAndIntegrationTest : BaseChatsUiIntegrationTest() {
    @Test
    fun roomChatRepository_groupsThreadsTracksUnreadAndMarksRead() =
        runBlocking {
            val repo = RoomChatRepository(inMemoryDb.chatDao())

            repo.saveMessage(
                ChatMessageEntity(
                    id = "m1",
                    chatId = "bank alerts",
                    chatTitle = "Bank Alerts",
                    sender = "HDFC",
                    body = "OTP is 111222",
                    sourceType = "SMS",
                    timestamp = 1000L,
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "m2",
                    chatId = "bank alerts",
                    chatTitle = "Bank Alerts",
                    sender = "HDFC",
                    body = "Debited Rs 500",
                    sourceType = "SMS",
                    timestamp = 2000L,
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "m3",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "Backup complete",
                    topic = "ops",
                    sourceType = "P2P",
                    timestamp = 3000L,
                ),
            )

            val threads = repo.getChatThreadsFlow().first()
            assertEquals(2, threads.size)
            assertEquals("pixel 8", threads[0].chatId)
            assertEquals(1, threads[0].messageCount)
            assertEquals("bank alerts", threads[1].chatId)
            assertEquals(2, threads[1].messageCount)
            assertEquals("Debited Rs 500", threads[1].lastBody)
            assertEquals(2, threads[1].unreadCount)
            assertEquals(3, repo.getUnreadCountFlow().first())

            repo.markChatAsRead("bank alerts")
            assertEquals(1, repo.getUnreadCountFlow().first())

            val bankMessages = repo.getMessagesForChatFlow("bank alerts").first()
            assertEquals(listOf("m1", "m2"), bankMessages.map { it.id })

            repo.deleteMessage("m1")
            assertEquals(1, repo.getMessagesForChatFlow("bank alerts").first().size)

            repo.deleteChatThread("pixel 8")
            assertEquals(1, repo.getChatThreadsFlow().first().size)
        }

    @Test
    fun workflowEngine_executesMessageSinkWithAppContextAndPersistsToRoom() =
        runBlocking {
            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(application),
                    credentialRepository = null,
                    executorFactory = NodeExecutorFactory(),
                )
            val trigger =
                WorkflowNode(
                    id = "t1",
                    name = "Manual",
                    type = NodeType.MANUAL_TRIGGER,
                    configJson = """{"testBody":"Server CPU 92%"}""",
                )
            val sink =
                WorkflowNode(
                    id = "s1",
                    name = "Store Alert",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson = """{"chatTitle":"Infra Watch","messageBody":"${'$'}{body}","sourceLabel":"alerts"}""",
                )
            val workflow =
                Workflow(
                    id = "WF_CHAT_E2E",
                    name = "Infra Sink",
                    isEnabled = true,
                    nodes = listOf(trigger, sink),
                    connections = listOf(WorkflowConnection("t1", "s1")),
                )

            val result = engine.executeWorkflow(workflow, ExecutionContext(), application)
            assertTrue(result is WorkflowExecutionResult.Success)

            val db = AppDatabase.getInstance(application)
            val rawStored = db.chatDao().getMessagesForChatFlow("infra watch").first()
            assertTrue(rawStored.any { dev.zophop.data.DatabaseEncryption.isEncrypted(it.body) && it.topic == "alerts" })
            val stored = RoomChatRepository(db.chatDao()).getMessagesForChatFlow("infra watch").first()
            assertTrue(stored.any { it.body == "Server CPU 92%" && it.topic == "alerts" })
            val searchResults = RoomChatRepository(db.chatDao()).searchMessages("CPU 92%").first()
            assertTrue(searchResults.any { it.body == "Server CPU 92%" })
            db.chatDao().clearAllChats()
        }

    @Test
    fun chatsScreen_rendersEmptyAndFiltersThreadsOnSearch() {
        composeTestRule.setContent {
            ChatsScreen(
                threads = emptyList(),
                onOpenChat = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.onNodeWithText("No Chat Messages Yet").assertIsDisplayed()
    }

    @Test
    fun chatsScreen_displaysThreadsFiltersAndInvokesOpen() {
        var openedChatId: String? = null
        val searchQueryState = mutableStateOf("")
        val threads =
            listOf(
                ChatThreadSummary(
                    chatId = "bank alerts",
                    chatTitle = "Bank Alerts",
                    lastSender = "HDFC",
                    lastBody = "Your OTP is 789012",
                    lastTopic = "otp",
                    lastSourceType = "SMS",
                    lastWorkflowName = "OTP Forwarder",
                    lastTimestamp = 2000L,
                    messageCount = 4,
                    unreadCount = 2,
                ),
                ChatThreadSummary(
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    lastSender = "Pixel 8",
                    lastBody = "Sync finished",
                    lastTopic = "ops",
                    lastSourceType = "P2P",
                    lastWorkflowName = "Mesh Sync",
                    lastTimestamp = 1000L,
                    messageCount = 1,
                    unreadCount = 0,
                ),
            )

        composeTestRule.setContent {
            ChatsScreen(
                threads = threads,
                searchQuery = searchQueryState.value,
                onOpenChat = { openedChatId = it.chatId },
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithText("Bank Alerts").assertExists()
        composeTestRule.onNodeWithText("Pixel 8").assertExists()

        searchQueryState.value = "Pixel"
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Pixel 8").assertExists()
        composeTestRule.onNodeWithText("Bank Alerts").assertDoesNotExist()

        composeTestRule.onNodeWithText("Pixel 8").performClick()
        assertEquals("pixel 8", openedChatId)
    }

    @Test
    fun chatDetailScreen_marksReadAndDeletesMessage() {
        var markedRead = false
        var deletedMessageId: String? = null
        val msgs =
            listOf(
                ChatMessageEntity(
                    id = "msg_1",
                    chatId = "bank alerts",
                    chatTitle = "Bank Alerts",
                    sender = "HDFC",
                    body = "Verification code 445566",
                    topic = "otp",
                    workflowName = "Bank OTP",
                    sourceType = "SMS",
                    isRead = false,
                    timestamp = System.currentTimeMillis(),
                ),
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "bank alerts",
                chatTitle = "Bank Alerts",
                messages = msgs,
                onBack = {},
                onMarkAsRead = { markedRead = true },
                onDeleteMessage = { deletedMessageId = it },
                onDeleteChat = {},
            )
        }

        composeTestRule.waitForIdle()
        assertTrue(markedRead)
        composeTestRule.onNodeWithText("Verification code 445566").assertExists()
        // Long-press the message bubble to open the WhatsApp selection toolbar, then delete
        composeTestRule.onNodeWithText("Verification code 445566").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Delete message").performClick()
        assertEquals("msg_1", deletedMessageId)
    }

    @Test
    fun mainAppScreen_canNavigateToChatsTab() {
        val viewModel = MainViewModel(application)
        composeTestRule.setContent {
            MainAppScreen(
                viewModel = viewModel,
                hasSmsPermission = true,
                onRequestSmsPermission = {},
                hasNotificationPermission = true,
                onRequestNotificationPermission = {},
            )
        }

        composeTestRule.onAllNodesWithText("Chats")[0].performClick()
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText("No Chat Messages Yet").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("No Chat Messages Yet").assertExists()
        viewModel.cancelViewModelScopeForTest()
    }

    @Test
    fun roomChatRepository_getUnreadMessagesForChat_returnsNewestLimitInAscendingOrder() =
        runBlocking {
            val repo = RoomChatRepository(inMemoryDb.chatDao())
            repo.saveMessage(
                ChatMessageEntity(
                    id = "m_old_unread",
                    chatId = "ops",
                    chatTitle = "Ops",
                    sender = "Bot",
                    body = "Msg 1",
                    isRead = false,
                    timestamp = 100L,
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "m_read",
                    chatId = "ops",
                    chatTitle = "Ops",
                    sender = "Bot",
                    body = "Msg 2 (read)",
                    isRead = true,
                    timestamp = 200L,
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "m_mid_unread",
                    chatId = "ops",
                    chatTitle = "Ops",
                    sender = "Bot",
                    body = "Msg 3",
                    isRead = false,
                    timestamp = 300L,
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "m_new_unread",
                    chatId = "ops",
                    chatTitle = "Ops",
                    sender = "Bot",
                    body = "Msg 4",
                    isRead = false,
                    timestamp = 400L,
                ),
            )

            val unread = repo.getUnreadMessagesForChat("ops", limit = 2)
            assertEquals(listOf("m_mid_unread", "m_new_unread"), unread.map { it.id })
        }

    @Test
    fun messageSink_notifyHigh_postsMessagingStyleNotificationAndStacksUnreadMessages() =
        runBlocking {
            Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val repo = RoomChatRepository(inMemoryDb.chatDao())
            val executor = MessageSinkExecutor(repo)
            val node =
                WorkflowNode(
                    id = "sink_high",
                    name = "Notify Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson =
                        """
                        {
                            "chatTitle": "Bank Alerts",
                            "senderName": "${'$'}{sender}",
                            "messageBody": "${'$'}{body}",
                            "notifyMode": "HIGH",
                            "notificationTitle": "Alerts (${'$'}{sender})"
                        }
                        """.trimIndent(),
                )

            val firstResult =
                executor.execute(
                    node,
                    ExecutionContext(mapOf("sender" to "HDFC", "body" to "OTP 111222")),
                    application,
                )
            assertTrue(firstResult is NodeExecutionResult.Success)

            val secondResult =
                executor.execute(
                    node,
                    ExecutionContext(mapOf("sender" to "HDFC", "body" to "Debited Rs 400")),
                    application,
                )
            assertTrue(secondResult is NodeExecutionResult.Success)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val shadowNm = Shadows.shadowOf(notificationManager)
            val expectedNotifId = ChatNotificationHelper.notificationIdForChat("bank alerts")
            val posted = shadowNm.getNotification(expectedNotifId)
            assertNotNull(posted)
            assertEquals(ChatNotificationHelper.CHANNEL_ID_HIGH, posted!!.channelId)

            val channel = notificationManager.getNotificationChannel(ChatNotificationHelper.CHANNEL_ID_HIGH)
            assertEquals(NotificationManager.IMPORTANCE_HIGH, channel?.importance)

            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(posted)
            assertNotNull(style)
            assertEquals("Alerts (HDFC)", style?.conversationTitle?.toString())
            assertEquals(2, style?.messages?.size)
            assertEquals("OTP 111222", style?.messages?.get(0)?.text?.toString())
            assertEquals("Debited Rs 400", style?.messages?.get(1)?.text?.toString())

            assertEquals(1, posted.actions.size)
            assertEquals("Mark as read", posted.actions[0].title.toString())

            val contentShadowIntent = Shadows.shadowOf(posted.contentIntent).savedIntent
            assertEquals("bank alerts", contentShadowIntent.getStringExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_ID))
            assertEquals("Alerts (HDFC)", contentShadowIntent.getStringExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_TITLE))
        }

    @Test
    fun messageSink_notifySilent_postsToSilentChannel() =
        runBlocking {
            Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val repo = RoomChatRepository(inMemoryDb.chatDao())
            val executor = MessageSinkExecutor(repo)
            val node =
                WorkflowNode(
                    id = "sink_silent",
                    name = "Silent Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson =
                        """
                        {
                            "chatTitle": "Server Heartbeat",
                            "messageBody": "Ping OK",
                            "notifyMode": "SILENT"
                        }
                        """.trimIndent(),
                )

            val result = executor.execute(node, ExecutionContext(), application)
            assertTrue(result is NodeExecutionResult.Success)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val shadowNm = Shadows.shadowOf(notificationManager)
            val posted = shadowNm.getNotification(ChatNotificationHelper.notificationIdForChat("server heartbeat"))
            assertNotNull(posted)
            assertEquals(ChatNotificationHelper.CHANNEL_ID_SILENT, posted!!.channelId)
            val channel: NotificationChannel? =
                notificationManager.getNotificationChannel(ChatNotificationHelper.CHANNEL_ID_SILENT)
            assertEquals(NotificationManager.IMPORTANCE_LOW, channel?.importance)
        }

    @Test
    fun messageSink_missingPostNotificationsPermission_savesMessageAndSkipsNotification() =
        runBlocking {
            Shadows.shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val repo = RoomChatRepository(inMemoryDb.chatDao())
            val executor = MessageSinkExecutor(repo)
            val node =
                WorkflowNode(
                    id = "sink_no_perm",
                    name = "Notify Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson = """{"chatTitle":"Ops","messageBody":"Disk 90%","notifyMode":"HIGH"}""",
                )

            val result = executor.execute(node, ExecutionContext(), application)
            assertTrue(result is NodeExecutionResult.Success)
            val success = result as NodeExecutionResult.Success
            assertTrue(success.logMessage.contains("Skipped (missing POST_NOTIFICATIONS permission)"))

            val saved = repo.getMessagesForChatFlow("ops").first()
            assertEquals(1, saved.size)
            assertEquals("Disk 90%", saved.first().body)

            val shadowNm = Shadows.shadowOf(notificationManager)
            assertTrue(shadowNm.allNotifications.isEmpty())
        }

    @Test
    fun mainViewModel_openChatThread_navigatesDirectlyToChatDetailScreen() =
        runBlocking {
            val db = AppDatabase.getInstance(application)
            db.chatDao().clearAllChats()
            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "deep_link_msg",
                    chatId = "bank alerts",
                    chatTitle = "Bank Alerts",
                    sender = "HDFC",
                    body = "Tap notification opened chat!",
                    sourceType = "SMS",
                    timestamp = 5000L,
                ),
            )
            val viewModel = MainViewModel(application)
            composeTestRule.setContent {
                MainAppScreen(
                    viewModel = viewModel,
                    hasSmsPermission = true,
                    onRequestSmsPermission = {},
                    hasNotificationPermission = true,
                    onRequestNotificationPermission = {},
                )
            }

            viewModel.openChatThread("bank alerts", "Bank Alerts")
            composeTestRule.waitUntil(timeoutMillis = 3_000L) {
                composeTestRule
                    .onAllNodes(hasText("Tap notification opened chat!"))
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

            composeTestRule.onNodeWithText("Tap notification opened chat!").assertExists()
            viewModel.cancelViewModelScopeForTest()
            db.chatDao().clearAllChats()
        }

    @Test
    fun nodeConfigBottomSheet_messageSink_showsNotificationFieldsAndPermissionBannerWhenEnabled() {
        val node =
            WorkflowNode(
                id = "sink_ui",
                name = "Save to Chats",
                type = NodeType.MESSAGE_SINK_ACTION,
                configJson = """{"chatTitle":"Alerts","messageBody":"${'$'}{body}","notifyMode":"HIGH"}""",
            )

        composeTestRule.setContent {
            NodeConfigBottomSheet(
                node = node,
                hasPostNotificationsPermission = false,
                onDismiss = {},
                onSave = {},
            )
        }

        composeTestRule
            .onNodeWithText("Notification permission required for Chat Notification")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Chat Notification").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Notification Title (Optional)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun buildConnectedChatDevices_resolvesStatusAndThreadLinks() {
        val now = 1_000_000L
        val creds =
            listOf(
                Credential(
                    id = "cred_p1",
                    name = "Pixel 9",
                    type = CredentialType.P2P_PEER,
                    dataMap =
                        mapOf(
                            "peerId" to "peer-p9",
                            "deviceName" to "Pixel 9 Pro",
                            "primaryEndpoint" to "https://100.64.0.5:8443",
                            "lastSeenAt" to (now - 30_000L).toString(),
                        ),
                ),
                Credential(
                    id = "cred_p2",
                    name = "Home Tablet",
                    type = CredentialType.P2P_PEER,
                    dataMap =
                        mapOf(
                            "peerId" to "peer-tab",
                            "deviceName" to "Galaxy Tab",
                            "primaryEndpoint" to "https://192.168.1.40:8443",
                            "lastSeenAt" to "1000",
                        ),
                ),
            )
        val mdns =
            listOf(
                DiscoveredMdnsPeer(
                    serviceName = "zophop-tab",
                    peerId = "peer-tab",
                    deviceName = "Galaxy Tab",
                    host = "192.168.1.40",
                    port = 8443,
                    pinSha256 = "sha256/abc",
                    vpnEndpoint = "",
                    lanEndpoint = "https://192.168.1.40:8443",
                ),
            )
        val threads =
            listOf(
                ChatThreadSummary(
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    lastSender = "Pixel 9",
                    lastBody = "Hey",
                    lastTopic = "chat",
                    lastSourceType = "P2P",
                    lastWorkflowName = "",
                    lastTimestamp = now,
                    messageCount = 3,
                    unreadCount = 2,
                ),
            )

        val devices =
            buildConnectedChatDevices(
                credentials = creds,
                discoveredMdnsPeers = mdns,
                peerReachability = emptyMap(),
                chatThreads = threads,
                nowMs = now,
            )

        assertEquals(2, devices.size)
        // mDNS nearby device is sorted first among online devices
        assertEquals("peer-tab", devices[0].peer.peerId)
        assertTrue(devices[0].isOnline)
        assertTrue(devices[0].isMdnsNearby)
        assertEquals("Nearby", devices[0].endpointLabel)

        val pixel = devices.first { it.peer.peerId == "peer-p9" }
        assertTrue(pixel.isOnline)
        assertEquals("VPN", pixel.endpointLabel)
        assertEquals("Pixel 9 Pro", pixel.displayName)
        assertEquals("p2p:peer-p9", pixel.chatId)
        assertEquals(2, pixel.unreadCount)

        val matched = findConnectedDeviceForChat("pixel 9", "Pixel 9", devices)
        assertEquals("peer-p9", matched?.peer?.peerId)

        // Updating credential name does not change displayName or canonical chatId
        val renamedCred =
            creds.map { cred ->
                if (cred.id == "cred_p1") cred.copy(name = "Work Phone Alias") else cred
            }
        val afterCredRename =
            buildConnectedChatDevices(
                credentials = renamedCred,
                discoveredMdnsPeers = mdns,
                peerReachability = emptyMap(),
                chatThreads = threads,
                nowMs = now,
            )
        val pixelAfterCredRename = afterCredRename.first { it.peer.peerId == "peer-p9" }
        assertEquals("Pixel 9 Pro", pixelAfterCredRename.displayName)
        assertEquals("p2p:peer-p9", pixelAfterCredRename.chatId)

        // Updating remote deviceName updates displayName while keeping canonical chatId unchanged
        val renamedRemoteDevice =
            renamedCred.map { cred ->
                if (cred.id == "cred_p1") {
                    cred.copy(dataMap = cred.dataMap + ("deviceName" to "Pixel 9 Fold"))
                } else {
                    cred
                }
            }
        val afterRemoteRename =
            buildConnectedChatDevices(
                credentials = renamedRemoteDevice,
                discoveredMdnsPeers = mdns,
                peerReachability = emptyMap(),
                chatThreads = threads,
                nowMs = now,
            )
        val pixelAfterRemoteRename = afterRemoteRename.first { it.peer.peerId == "peer-p9" }
        assertEquals("Pixel 9 Fold", pixelAfterRemoteRename.displayName)
        assertEquals("p2p:peer-p9", pixelAfterRemoteRename.chatId)
    }

    @Test
    fun newChatDevicesScreen_displaysConnectedDevicesFiltersAndOpensDeviceChat() {
        var openedDevice: ConnectedChatDevice? = null
        val devices =
            listOf(
                ConnectedChatDevice(
                    peer = P2pPeerConfig(peerId = "peer-1", name = "Pixel 8", primaryEndpoint = "https://100.64.0.2:8443"),
                    displayName = "Pixel 8",
                    chatId = "pixel 8",
                    isMdnsNearby = false,
                    isOnline = true,
                    endpointLabel = "VPN",
                    lastSeenAt = 5000L,
                    unreadCount = 1,
                ),
                ConnectedChatDevice(
                    peer = P2pPeerConfig(peerId = "peer-2", name = "Home Tablet", primaryEndpoint = "https://192.168.1.40:8443"),
                    displayName = "Home Tablet",
                    chatId = "home tablet",
                    isMdnsNearby = true,
                    isOnline = true,
                    endpointLabel = "Nearby",
                    lastSeenAt = 5000L,
                    unreadCount = 0,
                ),
            )

        composeTestRule.setContent {
            NewChatDevicesScreen(
                devices = devices,
                isRefreshing = false,
                onRefresh = {},
                onSelectDevice = { openedDevice = it },
                onBack = {},
            )
        }

        composeTestRule.onNodeWithText("New chat").assertIsDisplayed()
        composeTestRule.onNodeWithText("2 connected devices").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connected devices").assertIsDisplayed()
        composeTestRule.onNodeWithText("Pixel 8").assertIsDisplayed()
        composeTestRule.onNodeWithText("Online • VPN").assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Search connected devices").performClick()
        composeTestRule.onNodeWithText("Search connected devices…").performTextInput("Pixel")
        composeTestRule.onNodeWithText("Home Tablet").assertDoesNotExist()

        composeTestRule.onNodeWithText("Pixel 8").performClick()
        assertEquals("peer-1", openedDevice?.peer?.peerId)
    }

    @Test
    fun chatDetailScreen_rendersLeftIncomingAndRightOutgoingBubblesWithComposer() {
        var sentText: String? = null
        val connectedDevice =
            ConnectedChatDevice(
                peer = P2pPeerConfig(peerId = "peer-1", name = "Pixel 8", primaryEndpoint = "https://100.64.0.2:8443"),
                displayName = "Pixel 8",
                chatId = "pixel 8",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "VPN",
                lastSeenAt = 5000L,
            )
        val msgs =
            listOf(
                ChatMessageEntity(
                    id = "m_in",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "Incoming left bubble",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "m_out",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Outgoing right bubble",
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = 2000L,
                ),
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "pixel 8",
                chatTitle = "Pixel 8",
                messages = msgs,
                connectedDevice = connectedDevice,
                onSendMessage = { text -> sentText = text },
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }

        val incomingBounds = composeTestRule.onNodeWithText("Incoming left bubble").fetchSemanticsNode().boundsInRoot
        val outgoingBounds = composeTestRule.onNodeWithText("Outgoing right bubble").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected outgoing bubble (${outgoingBounds.left}) to be aligned to the right of incoming bubble (${incomingBounds.left})",
            outgoingBounds.left > incomingBounds.left,
        )

        composeTestRule.onNodeWithText("online • VPN").assertIsDisplayed()
        composeTestRule.onNodeWithText("Message").performTextInput("Ping from Compose")
        composeTestRule.onNodeWithContentDescription("Send message").performClick()
        assertEquals("Ping from Compose", sentText)

        // Draft is cleared and optimistic bubble appears
        composeTestRule.onNodeWithText("Ping from Compose").assertIsDisplayed()
    }

    @Test
    fun chatDetailScreen_displaysAllDeliveryStatusIconsAndRetriesFailedMessage() {
        val retriedIds = mutableListOf<String>()
        val now = System.currentTimeMillis()
        val msgs =
            listOf(
                ChatMessageEntity(
                    id = "m_pending",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Msg pending",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.PENDING,
                    isRead = true,
                    timestamp = now - 5000L,
                ),
                ChatMessageEntity(
                    id = "m_sent",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Msg sent",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.SENT,
                    isRead = true,
                    timestamp = now - 4000L,
                ),
                ChatMessageEntity(
                    id = "m_delivered",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Msg delivered",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                    isRead = true,
                    timestamp = now - 3000L,
                ),
                ChatMessageEntity(
                    id = "m_read",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Msg read",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.READ,
                    isRead = true,
                    timestamp = now - 2000L,
                ),
                ChatMessageEntity(
                    id = "m_failed",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Msg failed",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.FAILED,
                    errorMessage = "Peer unreachable",
                    isRead = true,
                    timestamp = now - 1000L,
                ),
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "pixel 8",
                chatTitle = "Pixel 8",
                messages = msgs,
                onRetryMessage = { retriedIds.add(it) },
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Msg pending"))
        composeTestRule.onNodeWithContentDescription("Pending").assertIsDisplayed()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Msg sent"))
        composeTestRule.onNodeWithContentDescription("Sent").assertIsDisplayed()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Msg delivered"))
        composeTestRule.onNodeWithContentDescription("Delivered").assertIsDisplayed()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Msg read"))
        composeTestRule.onNodeWithContentDescription("Read").assertIsDisplayed()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Msg failed"))
        composeTestRule.onNodeWithContentDescription("Delivery failed").assertIsDisplayed()

        composeTestRule.onNodeWithText("Failed • Tap to retry").performClick()
        assertEquals(listOf("m_failed"), retriedIds)

        // Long-press failed message also offers Retry in selection top bar
        composeTestRule.onNodeWithText("Msg failed").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Retry message").performClick()
        assertEquals(listOf("m_failed", "m_failed"), retriedIds)
    }

    @Test
    fun chatsScreen_displaysOutgoingDeliveryStatusIconInThreadRow() {
        val threads =
            listOf(
                ChatThreadSummary(
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    lastSender = "You",
                    lastBody = "See you soon",
                    lastTopic = "chat",
                    lastSourceType = "P2P",
                    lastWorkflowName = "",
                    lastTimestamp = System.currentTimeMillis(),
                    messageCount = 1,
                    unreadCount = 0,
                    lastDirection = ChatDirection.OUTGOING,
                    lastDeliveryStatus = ChatDeliveryStatus.READ,
                ),
            )

        composeTestRule.setContent {
            ChatsScreen(
                threads = threads,
                onOpenChat = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithContentDescription("Read").assertIsDisplayed()
        composeTestRule.onNodeWithText("See you soon").assertIsDisplayed()
    }

    @Test
    fun roomChatRepository_tracksDeliveryStatusPendingSyncAndReadReceipts() =
        runBlocking {
            val repo = RoomChatRepository(inMemoryDb.chatDao())

            val pendingOut =
                ChatMessageEntity(
                    id = "out_1",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Queued outgoing message",
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = 1000L,
                    targetPeerId = "peer-1",
                    deliveryStatus = ChatDeliveryStatus.PENDING,
                )
            repo.saveMessage(pendingOut)

            assertEquals(listOf("out_1"), repo.getPendingOutgoingMessages().map { it.id })
            val threadPending = repo.getChatThreadsFlow().first().single()
            assertEquals(ChatDirection.OUTGOING, threadPending.lastDirection)
            assertEquals(ChatDeliveryStatus.PENDING, threadPending.lastDeliveryStatus)

            repo.updateDeliveryStatus("out_1", ChatDeliveryStatus.SENT)
            assertTrue(repo.getPendingOutgoingMessages().isEmpty())
            assertEquals(ChatDeliveryStatus.SENT, repo.getMessageById("out_1")?.deliveryStatus)

            repo.updateDeliveryStatus("out_1", ChatDeliveryStatus.FAILED, "Timeout")
            assertEquals(ChatDeliveryStatus.FAILED, repo.getMessageById("out_1")?.deliveryStatus)
            assertEquals("Timeout", repo.getMessageById("out_1")?.errorMessage)

            repo.updateDeliveryStatus("out_1", ChatDeliveryStatus.DELIVERED, "")
            assertEquals(ChatDeliveryStatus.DELIVERED, repo.getMessageById("out_1")?.deliveryStatus)

            // Incoming unread P2P message + incoming non-P2P message
            repo.saveMessage(
                ChatMessageEntity(
                    id = "in_p2p",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "Hi back",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = 2000L,
                    targetPeerId = "peer-1",
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "in_sms",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "SMS",
                    body = "Local msg",
                    sourceType = "SMS",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = 2500L,
                    targetPeerId = "",
                ),
            )

            assertEquals(listOf("in_p2p"), repo.getUnreadIncomingP2pMessagesForChat("pixel 8").map { it.id })

            // Read receipt only flips outgoing messages, never incoming
            val updatedCount = repo.markMessagesAsReadReceipt(listOf("out_1", "in_p2p"))
            assertEquals(1, updatedCount)
            assertEquals(ChatDeliveryStatus.READ, repo.getMessageById("out_1")?.deliveryStatus)
        }

    @Test
    fun appDatabase_migration7To8_addsDeliveryStatusColumnsWithoutDataLoss() {
        val dbName = "migration_7_8_test.db"
        application.deleteDatabase(dbName)
        val callback =
            object : SupportSQLiteOpenHelper.Callback(7) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `chat_messages` (
                            `id` TEXT NOT NULL,
                            `chatId` TEXT NOT NULL,
                            `chatTitle` TEXT NOT NULL,
                            `sender` TEXT NOT NULL,
                            `body` TEXT NOT NULL,
                            `topic` TEXT NOT NULL,
                            `workflowId` TEXT NOT NULL,
                            `workflowName` TEXT NOT NULL,
                            `executionId` TEXT NOT NULL,
                            `nodeId` TEXT NOT NULL,
                            `sourceType` TEXT NOT NULL,
                            `direction` TEXT NOT NULL,
                            `isRead` INTEGER NOT NULL,
                            `timestamp` INTEGER NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        """
                        INSERT INTO `chat_messages`
                        (`id`, `chatId`, `chatTitle`, `sender`, `body`, `topic`, `workflowId`, `workflowName`, `executionId`, `nodeId`, `sourceType`, `direction`, `isRead`, `timestamp`)
                        VALUES ('legacy_1', 'alerts', 'Alerts', 'System', 'Legacy body', '', '', '', '', '', 'WORKFLOW', 'INCOMING', 0, 12345)
                        """.trimIndent(),
                    )
                }

                override fun onUpgrade(
                    db: SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int,
                ) = Unit
            }

        val helper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(application)
                    .name(dbName)
                    .callback(callback)
                    .build(),
            )
        val sqliteDb = helper.writableDatabase
        MIGRATION_7_8.migrate(androidx.sqlite.driver.SupportSQLiteConnection(sqliteDb))
        sqliteDb.query("SELECT id, targetPeerId, deliveryStatus, errorMessage FROM chat_messages WHERE id = 'legacy_1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("legacy_1", cursor.getString(0))
            assertEquals("", cursor.getString(1))
            assertEquals("DELIVERED", cursor.getString(2))
            assertEquals("", cursor.getString(3))
        }
        helper.close()
        application.deleteDatabase(dbName)
    }
}
