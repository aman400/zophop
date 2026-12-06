package dev.zophop.ui

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.core.app.NotificationCompat
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.data.AppDatabase
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.MIGRATION_7_8
import dev.zophop.data.RoomChatRepository
import dev.zophop.domain.engine.NodeExecutorFactory
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ChatNotifyMode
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
import dev.zophop.ui.chats.ChatEntityType
import dev.zophop.ui.chats.ChatLinkPreview
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.NewChatDevicesScreen
import dev.zophop.ui.chats.buildConnectedChatDevices
import dev.zophop.ui.chats.chatDetailResolvedColorsForTest
import dev.zophop.ui.chats.detectChatEntities
import dev.zophop.ui.chats.findConnectedDeviceForChat
import dev.zophop.ui.chats.isPublicPreviewableUrl
import dev.zophop.ui.chats.parseLinkPreviewHtml
import dev.zophop.ui.workflows.NodeConfigBottomSheet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class ChatsUiAndIntegrationTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application
    private lateinit var inMemoryDb: AppDatabase
    private lateinit var notificationManager: NotificationManager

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
        Shadows.shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        notificationManager.cancelAll()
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
            val stored = db.chatDao().getMessagesForChatFlow("infra watch").first()
            assertTrue(stored.any { it.body == "Server CPU 92%" && it.topic == "alerts" })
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
            composeTestRule.waitForIdle()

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
        assertEquals("pixel 9", pixel.chatId)
        assertEquals(2, pixel.unreadCount)

        val matched = findConnectedDeviceForChat("pixel 9", "Pixel 9", devices)
        assertEquals("peer-p9", matched?.peer?.peerId)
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
        // Draft is cleared immediately upon tapping Send for instant feedback
        composeTestRule.onNodeWithText("Ping from Compose").assertDoesNotExist()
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
        MIGRATION_7_8.migrate(sqliteDb)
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

    @Test
    fun roomChatRepository_saveMessageIfAbsent_ignoresDuplicateIdAndPreservesExistingState() =
        runBlocking {
            val repo = RoomChatRepository(inMemoryDb.chatDao())
            val first =
                ChatMessageEntity(
                    id = "unique-id-1",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "Original body",
                    isRead = true,
                    timestamp = 1000L,
                )
            val duplicate =
                first.copy(
                    body = "Duplicate overwrite attempt",
                    isRead = false,
                    timestamp = 2000L,
                )

            assertTrue(repo.saveMessageIfAbsent(first))
            assertEquals(false, repo.saveMessageIfAbsent(duplicate))

            val stored = repo.getMessageById("unique-id-1")
            assertNotNull(stored)
            assertEquals("Original body", stored?.body)
            assertEquals(true, stored?.isRead)
            assertEquals(1, repo.getMessagesForChatFlow("pixel 8").first().size)
        }

    @Test
    fun chatDetailScreen_openWindow_suppressesOrderedBroadcastForSameChatOrPeerAndMarksRead() {
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        var markedReadCount = 0
        val device =
            ConnectedChatDevice(
                peer =
                    P2pPeerConfig(
                        peerId = "peer-pixel-9",
                        name = "Pixel 9",
                        deviceName = "Pixel 9 Pro",
                        primaryEndpoint = "https://100.64.0.5:8443",
                    ),
                displayName = "Pixel 9",
                chatId = "pixel 9",
                isMdnsNearby = true,
                isOnline = true,
                endpointLabel = "Nearby",
                lastSeenAt = 1000L,
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                messages = emptyList(),
                connectedDevice = device,
                onBack = {},
                onMarkAsRead = { markedReadCount++ },
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.waitForIdle()

        val incoming =
            ChatMessageEntity(
                id = "p2p_suppressed_1",
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                sender = "Pixel 9",
                body = "Are you there?",
                sourceType = "P2P",
                direction = ChatDirection.INCOMING,
                isRead = false,
                timestamp = 2000L,
                targetPeerId = "peer-pixel-9",
            )
        ChatNotificationHelper.dispatchChatNotification(
            context = application,
            mode = ChatNotifyMode.HIGH,
            chatId = "pixel 9",
            displayTitle = "Pixel 9",
            latestMessage = incoming,
            unreadMessages = listOf(incoming),
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()

        val shadowNm = Shadows.shadowOf(notificationManager)
        assertNull(shadowNm.getNotification(ChatNotificationHelper.notificationIdForChat("pixel 9")))
        assertTrue(shadowNm.allNotifications.isEmpty())
        assertEquals(1, markedReadCount)
    }

    @Test
    fun chatDetailScreen_openWindow_allowsOrderedBroadcastForDifferentChat() {
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        var markedReadCount = 0

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                messages = emptyList(),
                onBack = {},
                onMarkAsRead = { markedReadCount++ },
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.waitForIdle()

        val otherMessage =
            ChatMessageEntity(
                id = "other_msg_1",
                chatId = "bank alerts",
                chatTitle = "Bank Alerts",
                sender = "HDFC",
                body = "OTP 998877",
                sourceType = "SMS",
                direction = ChatDirection.INCOMING,
                isRead = false,
                timestamp = 3000L,
            )
        ChatNotificationHelper.dispatchChatNotification(
            context = application,
            mode = ChatNotifyMode.HIGH,
            chatId = "bank alerts",
            displayTitle = "Bank Alerts",
            latestMessage = otherMessage,
            unreadMessages = listOf(otherMessage),
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()

        val shadowNm = Shadows.shadowOf(notificationManager)
        val posted = shadowNm.getNotification(ChatNotificationHelper.notificationIdForChat("bank alerts"))
        assertNotNull(posted)
        assertEquals(ChatNotificationHelper.CHANNEL_ID_HIGH, posted!!.channelId)
        assertEquals(0, markedReadCount)
    }

    @Test
    fun chatDetailScreen_onOpen_dismissesExistingNotificationForChat() {
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val existingMsg =
            ChatMessageEntity(
                id = "existing_notif_msg",
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                sender = "Pixel 9",
                body = "Ping before opening chat",
                sourceType = "P2P",
                direction = ChatDirection.INCOMING,
                isRead = false,
                timestamp = 4000L,
                targetPeerId = "peer-pixel-9",
            )
        ChatNotificationHelper.postChatNotification(
            context = application,
            mode = ChatNotifyMode.HIGH,
            chatId = "pixel 9",
            displayTitle = "Pixel 9",
            latestMessage = existingMsg,
            unreadMessages = listOf(existingMsg),
        )
        val shadowNm = Shadows.shadowOf(notificationManager)
        assertNotNull(shadowNm.getNotification(ChatNotificationHelper.notificationIdForChat("pixel 9")))

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                messages = listOf(existingMsg),
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.waitForIdle()

        assertTrue(shadowNm.allNotifications.isEmpty())
    }

    @Test
    fun chatNotificationHelper_p2pMessage_includesInlineReplyRemoteInputAndHeadsUpChannel() {
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val p2pMsg =
            ChatMessageEntity(
                id = "p2p_reply_notif_1",
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                sender = "Pixel 9",
                body = "Coffee at 5?",
                sourceType = "P2P",
                direction = ChatDirection.INCOMING,
                isRead = false,
                timestamp = 5000L,
                targetPeerId = "peer-pixel-9",
            )
        ChatNotificationHelper.postChatNotification(
            context = application,
            mode = ChatNotifyMode.HIGH,
            chatId = "pixel 9",
            displayTitle = "Pixel 9",
            latestMessage = p2pMsg,
            unreadMessages = listOf(p2pMsg),
        )

        val shadowNm = Shadows.shadowOf(notificationManager)
        val posted = shadowNm.getNotification(ChatNotificationHelper.notificationIdForChat("pixel 9"))
        assertNotNull(posted)
        assertEquals(ChatNotificationHelper.CHANNEL_ID_HIGH, posted!!.channelId)
        assertEquals(2, posted.actions.size)
        assertEquals("Reply", posted.actions[0].title.toString())
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_REPLY, posted.actions[0].semanticAction)
        assertEquals("Mark as read", posted.actions[1].title.toString())
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ, posted.actions[1].semanticAction)
        val remoteInputs = posted.actions[0].remoteInputs
        assertNotNull(remoteInputs)
        assertEquals(1, remoteInputs!!.size)
        assertEquals(ChatNotificationHelper.EXTRA_REPLY_TEXT_KEY, remoteInputs[0].resultKey)
    }

    @Test
    fun roomChatRepository_renamePeerChatThread_updatesChatIdTitleAndIncomingSender() =
        runBlocking {
            val repo = RoomChatRepository(inMemoryDb.chatDao())
            repo.saveMessage(
                ChatMessageEntity(
                    id = "rename_in_1",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "Pixel 9",
                    body = "Hello there",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = 1000L,
                    targetPeerId = "peer-p9",
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "rename_out_1",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "You",
                    body = "Hi back",
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = 2000L,
                    targetPeerId = "peer-p9",
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                ),
            )

            repo.renamePeerChatThread(
                peerId = "peer-p9",
                oldChatIds = listOf("pixel 9"),
                newChatId = "work phone",
                newChatTitle = "Work Phone",
            )

            val threads = repo.getChatThreadsFlow().first()
            assertEquals(1, threads.size)
            assertEquals("work phone", threads[0].chatId)
            assertEquals("Work Phone", threads[0].chatTitle)

            val renamedMessages = repo.getMessagesForChatFlow("work phone").first()
            assertEquals(2, renamedMessages.size)
            assertEquals("Work Phone", renamedMessages[0].sender)
            assertEquals("You", renamedMessages[1].sender)
            assertTrue(repo.getMessagesForChatFlow("pixel 9").first().isEmpty())
        }

    @Test
    fun mainViewModel_saveCredential_forP2pPeer_renamesExistingChatThread() =
        runBlocking {
            val db = AppDatabase.getInstance(application)
            db.chatDao().clearAllChats()
            val credId = "cred_p2p_rename_test"
            db.credentialDao().deleteCredentialById(credId)

            val viewModel = MainViewModel(application)
            val initialCred =
                Credential(
                    id = credId,
                    name = "Pixel 9",
                    type = CredentialType.P2P_PEER,
                    dataMap =
                        mapOf(
                            "peerId" to "peer-rename-1",
                            "deviceName" to "Pixel 9 Pro",
                            "primaryEndpoint" to "https://100.64.0.9:8443",
                        ),
                )
            viewModel.saveCredential(initialCred)
            MainViewModel.awaitPendingMutationsForTest()

            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "vm_rename_msg_1",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "Pixel 9",
                    body = "Before rename",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = 1500L,
                    targetPeerId = "peer-rename-1",
                ),
            )

            val updatedCred = initialCred.copy(name = "Work Phone")
            viewModel.saveCredential(updatedCred)
            MainViewModel.awaitPendingMutationsForTest()

            val threads =
                withTimeout(5.seconds) {
                    db.chatDao().getChatThreadsFlow().first { list ->
                        list.any { it.chatId == "work phone" }
                    }
                }
            assertEquals("Work Phone", threads.first { it.chatId == "work phone" }.chatTitle)
            assertTrue(threads.none { it.chatId == "pixel 9" })

            viewModel.cancelViewModelScopeForTest()
            db.chatDao().clearAllChats()
            db.credentialDao().deleteCredentialById(credId)
        }

    @Test
    fun chatsScreen_displaysUpdatedConnectedDeviceDisplayNameAndSearchMatches() {
        val thread =
            ChatThreadSummary(
                chatId = "pixel 9",
                chatTitle = "Pixel 9",
                lastSender = "Pixel 9",
                lastBody = "See you soon",
                lastTopic = "chat",
                lastSourceType = "P2P",
                lastWorkflowName = "",
                lastTimestamp = System.currentTimeMillis(),
                messageCount = 1,
                unreadCount = 0,
            )
        val connectedDevice =
            ConnectedChatDevice(
                peer =
                    P2pPeerConfig(
                        peerId = "peer-p9",
                        name = "Work Phone",
                        deviceName = "Pixel 9",
                        primaryEndpoint = "https://100.64.0.9:8443",
                    ),
                displayName = "Work Phone",
                chatId = "pixel 9",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "VPN",
                lastSeenAt = System.currentTimeMillis(),
            )

        val searchQueryState = mutableStateOf("")
        composeTestRule.setContent {
            ChatsScreen(
                threads = listOf(thread),
                connectedDevices = listOf(connectedDevice),
                searchQuery = searchQueryState.value,
                onOpenChat = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.onAllNodesWithText("Work Phone").assertCountEquals(1)
        searchQueryState.value = "Work"
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("Work Phone").assertCountEquals(1)
    }

    @Test
    fun chatDetailScreen_onOpen_withRenamedDeviceOrDifferentChatKey_dismissesNotificationByExtras() {
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val staleMsg =
            ChatMessageEntity(
                id = "stale_alias_msg_1",
                chatId = "legacy thread key",
                chatTitle = "Legacy Device Name",
                sender = "Legacy Device Name",
                body = "Notification from before rename",
                sourceType = "P2P",
                direction = ChatDirection.INCOMING,
                isRead = false,
                timestamp = 6000L,
                targetPeerId = "peer-alias-99",
            )
        ChatNotificationHelper.postChatNotification(
            context = application,
            mode = ChatNotifyMode.HIGH,
            chatId = "legacy thread key",
            displayTitle = "Legacy Device Name",
            latestMessage = staleMsg,
            unreadMessages = listOf(staleMsg),
        )
        val shadowNm = Shadows.shadowOf(notificationManager)
        assertEquals(1, shadowNm.allNotifications.size)

        val renamedDevice =
            ConnectedChatDevice(
                peer =
                    P2pPeerConfig(
                        peerId = "peer-alias-99",
                        name = "Work Phone",
                        deviceName = "Pixel 9",
                        primaryEndpoint = "https://100.64.0.9:8443",
                    ),
                displayName = "Work Phone",
                chatId = "work phone",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "VPN",
                lastSeenAt = 6000L,
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "work phone",
                chatTitle = "Work Phone",
                messages = emptyList(),
                connectedDevice = renamedDevice,
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.waitForIdle()

        assertTrue(shadowNm.allNotifications.isEmpty())
    }

    @Test
    fun messageSink_threadWithExistingPeerId_includesReplyActionFirstInHeadsUpNotification() =
        runBlocking {
            Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val repo = RoomChatRepository(inMemoryDb.chatDao())
            repo.saveMessage(
                ChatMessageEntity(
                    id = "existing_p2p_seed",
                    chatId = "work phone",
                    chatTitle = "Work Phone",
                    sender = "Work Phone",
                    body = "Previous P2P message",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                    targetPeerId = "peer-work-1",
                ),
            )

            val executor = MessageSinkExecutor(repo)
            val node =
                WorkflowNode(
                    id = "sink_p2p_reply",
                    name = "Notify Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson =
                        """
                        {
                            "chatTitle": "Work Phone",
                            "messageBody": "Incoming sink follow-up",
                            "notifyMode": "HIGH"
                        }
                        """.trimIndent(),
                )
            val result = executor.execute(node, ExecutionContext(), application)
            assertTrue(result is NodeExecutionResult.Success)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val shadowNm = Shadows.shadowOf(notificationManager)
            val posted = shadowNm.getNotification(ChatNotificationHelper.notificationIdForChat("work phone"))
            assertNotNull(posted)
            assertEquals(2, posted!!.actions.size)
            assertEquals("Reply", posted.actions[0].title.toString())
            assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_REPLY, posted.actions[0].semanticAction)
            assertNotNull(posted.actions[0].remoteInputs)
            assertEquals("Mark as read", posted.actions[1].title.toString())
        }

    @Test
    fun roomChatRepository_searchMessages_filtersAcrossFieldsAndEscapesWildcards() =
        runBlocking {
            val repo = RoomChatRepository(inMemoryDb.chatDao())
            repo.saveMessage(
                ChatMessageEntity(
                    id = "s_1",
                    chatId = "bank alerts",
                    chatTitle = "Bank Alerts",
                    sender = "HDFC",
                    body = "Discount 50% cashback unlocked",
                    topic = "promo",
                    timestamp = 1000L,
                ),
            )
            repo.saveMessage(
                ChatMessageEntity(
                    id = "s_2",
                    chatId = "ops",
                    chatTitle = "Ops Watch",
                    sender = "Monitor",
                    body = "CPU at 500 percent",
                    topic = "ops_alert",
                    timestamp = 2000L,
                ),
            )

            val pctMatches = repo.searchMessages("50%").first()
            assertEquals(listOf("s_1"), pctMatches.map { it.id })

            val underscoreMatches = repo.searchMessages("ops_alert").first()
            assertEquals(listOf("s_2"), underscoreMatches.map { it.id })

            assertTrue(repo.searchMessages("   ").first().isEmpty())
        }

    @Test
    fun chatsScreen_searchShowsHighlightedChatsAndMessagesAndInvokesMessageOpen() {
        var openedMsg: ChatMessageEntity? = null
        val thread =
            ChatThreadSummary(
                chatId = "ops watch",
                chatTitle = "Ops Watch",
                lastSender = "DeployBot",
                lastBody = "Production healthy",
                lastTopic = "deploy",
                lastSourceType = "WEBHOOK",
                lastWorkflowName = "",
                lastTimestamp = 5000L,
                messageCount = 10,
                unreadCount = 0,
            )
        val matchedMessage =
            ChatMessageEntity(
                id = "msg_canary_7",
                chatId = "ops watch",
                chatTitle = "Ops Watch",
                sender = "DeployBot",
                body = "Canary build #42 passed smoke verification",
                sourceType = "WEBHOOK",
                direction = ChatDirection.INCOMING,
                timestamp = 2000L,
            )

        composeTestRule.setContent {
            ChatsScreen(
                threads = listOf(thread),
                searchQuery = "canary",
                matchingMessages = listOf(matchedMessage),
                onOpenChat = {},
                onOpenSearchedMessage = { openedMsg = it },
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithText("Messages").assertIsDisplayed()
        val msgNode =
            composeTestRule
                .onNodeWithText("DeployBot: Canary build #42 passed smoke verification")
                .assertIsDisplayed()
                .fetchSemanticsNode()
        val highlightedBodyText =
            msgNode.config[SemanticsProperties.Text]
                .first { it.text.contains("Canary") }
        assertTrue(highlightedBodyText.spanStyles.isNotEmpty())

        composeTestRule
            .onNodeWithText("DeployBot: Canary build #42 passed smoke verification")
            .performClick()
        assertEquals("msg_canary_7", openedMsg?.id)
    }

    @Test
    fun chatDetailScreen_targetMessageId_scrollsToTargetMessageAndHighlightsText() {
        val baseTime = 1_000_000L
        val messages =
            (0 until 30).map { idx ->
                ChatMessageEntity(
                    id = "msg_$idx",
                    chatId = "ops",
                    chatTitle = "Ops",
                    sender = "Ops",
                    body =
                        if (idx == 4) {
                            "Target canary alert #$idx"
                        } else {
                            "Routine log line #$idx"
                        },
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = baseTime + idx * 1000L,
                )
            }

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "ops",
                chatTitle = "Ops",
                messages = messages,
                targetMessageId = "msg_4",
                searchHighlightQuery = "canary",
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.waitForIdle()

        val targetNode =
            composeTestRule
                .onNodeWithText("Target canary alert #4")
                .assertIsDisplayed()
                .fetchSemanticsNode()
        val annotated =
            targetNode.config[SemanticsProperties.Text]
                .first { it.text.contains("canary") }
        assertTrue(annotated.spanStyles.isNotEmpty())
        composeTestRule.onNodeWithText("Routine log line #29").assertDoesNotExist()
    }

    @Test
    fun mainAppScreen_chatsTab_hidesCountsAndUsesOverflowClearAllWithConfirmation() =
        runBlocking {
            val db = AppDatabase.getInstance(application)
            db.chatDao().clearAllChats()
            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "clear_1",
                    chatId = "alerts",
                    chatTitle = "Alerts",
                    sender = "System",
                    body = "Disk OK",
                    isRead = false,
                    timestamp = 1000L,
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

            composeTestRule.onAllNodesWithText("Chats")[0].performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText("Alerts").assertIsDisplayed()
            composeTestRule.onNodeWithText("1 Threads • 1 Messages • 1 Unread").assertDoesNotExist()
            composeTestRule.onNodeWithText("1 Unread").assertDoesNotExist()
            composeTestRule.onNodeWithText("1 Chats").assertDoesNotExist()

            composeTestRule.onNodeWithContentDescription("More options").performClick()
            composeTestRule.onNodeWithText("Clear all chats").performClick()
            composeTestRule.onNodeWithText("Clear All Chats?").assertIsDisplayed()

            composeTestRule.onNodeWithText("Cancel").performClick()
            composeTestRule.onNodeWithText("Alerts").assertIsDisplayed()

            composeTestRule.onNodeWithContentDescription("More options").performClick()
            composeTestRule.onNodeWithText("Clear all chats").performClick()
            composeTestRule.onNodeWithText("Clear All").performClick()
            MainViewModel.awaitPendingMutationsForTest()
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithText("No Chat Messages Yet")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

            composeTestRule.onNodeWithText("No Chat Messages Yet").assertIsDisplayed()
            viewModel.cancelViewModelScopeForTest()
            db.chatDao().clearAllChats()
        }

    @Test
    fun mainAppScreen_chatsTab_iconifiedTopSearchFiltersMessagesAndAutoScrollsToTarget() =
        runBlocking {
            val db = AppDatabase.getInstance(application)
            db.chatDao().clearAllChats()
            val baseTime = 2_000_000L
            (0 until 30).forEach { idx ->
                db.chatDao().insertMessage(
                    ChatMessageEntity(
                        id = "jump_$idx",
                        chatId = "deploy ops",
                        chatTitle = "Deploy Ops",
                        sender = "DeployBot",
                        body = if (idx == 3) "Alpha canary rollout ready" else "Heartbeat log #$idx",
                        direction = ChatDirection.INCOMING,
                        isRead = true,
                        timestamp = baseTime + idx * 1000L,
                    ),
                )
            }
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
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithContentDescription("Search chats")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

            composeTestRule.onNodeWithContentDescription("Search chats").performClick()
            composeTestRule.onNodeWithText("Search chats or messages").performTextInput("canary")
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithText("DeployBot: Alpha canary rollout ready")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

            composeTestRule.onNodeWithText("Messages").assertIsDisplayed()
            composeTestRule.onNodeWithText("DeployBot: Alpha canary rollout ready").performClick()
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithText("Alpha canary rollout ready")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

            composeTestRule.onNodeWithText("Alpha canary rollout ready").assertIsDisplayed()
            viewModel.cancelViewModelScopeForTest()
            db.chatDao().clearAllChats()
        }

    @Test
    fun mainAppScreen_chatsTab_fabOpensNewChatConnectedDevicesAndStartsChat() =
        runBlocking {
            val db = AppDatabase.getInstance(application)
            db.chatDao().clearAllChats()
            val credId = "cred_new_chat_fab_test"
            db.credentialDao().deleteCredentialById(credId)

            val viewModel = MainViewModel(application)
            viewModel.saveCredential(
                Credential(
                    id = credId,
                    name = "Work Pixel",
                    type = CredentialType.P2P_PEER,
                    dataMap =
                        mapOf(
                            "peerId" to "peer-fab-1",
                            "deviceName" to "Pixel 9",
                            "primaryEndpoint" to "https://100.64.0.22:8443",
                        ),
                ),
            )
            MainViewModel.awaitPendingMutationsForTest()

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

            composeTestRule.onNodeWithContentDescription("New chat").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText("New chat").assertIsDisplayed()
            composeTestRule.onNodeWithText("Connected devices").assertIsDisplayed()
            composeTestRule.onNodeWithText("Work Pixel").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText("Work Pixel").assertIsDisplayed()
            composeTestRule.onNodeWithText("Message").assertIsDisplayed()

            viewModel.cancelViewModelScopeForTest()
            db.chatDao().clearAllChats()
            db.credentialDao().deleteCredentialById(credId)
        }

    @Test
    fun chatsScreen_displaysWorkflowThreadCardForWorkflowMessagesSeparatelyFromP2pChats() {
        val threads =
            listOf(
                ChatThreadSummary(
                    chatId = "bank alerts",
                    chatTitle = "Bank Alerts",
                    lastSender = "HDFC",
                    lastBody = "Debited INR 1,250 at Grocery Store",
                    lastTopic = "bank",
                    lastSourceType = "SMS",
                    lastWorkflowName = "SMS Forwarder",
                    lastTimestamp = 2000L,
                    messageCount = 3,
                    unreadCount = 2,
                ),
                ChatThreadSummary(
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    lastSender = "You",
                    lastBody = "Direct P2P message",
                    lastTopic = "chat",
                    lastSourceType = "P2P",
                    lastWorkflowName = "",
                    lastTimestamp = 1000L,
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

        composeTestRule.onNodeWithText("Bank Alerts").assertIsDisplayed()
        composeTestRule.onNodeWithText("SMS").assertIsDisplayed()
        composeTestRule.onNodeWithText("SMS Forwarder").assertIsDisplayed()
        composeTestRule.onNodeWithText("#bank").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("SMS workflow").assertIsDisplayed()

        composeTestRule.onNodeWithText("Pixel 8").assertIsDisplayed()
        composeTestRule.onNodeWithText("Direct P2P message").assertIsDisplayed()
    }

    @Test
    fun chatsScreen_searchResultsDisplayExecutionIdTagOnlyOnWorkflowMessages() {
        val workflowMessage =
            ChatMessageEntity(
                id = "wf_search_1",
                chatId = "bank alerts",
                chatTitle = "Bank Alerts",
                sender = "HDFC",
                body = "OTP 482910 for login",
                sourceType = "SMS",
                workflowId = "wf_sms",
                workflowName = "SMS Forwarder",
                executionId = "exec_4829",
                direction = ChatDirection.INCOMING,
                timestamp = 2000L,
            )
        val directMessage =
            ChatMessageEntity(
                id = "direct_search_1",
                chatId = "pixel 8",
                chatTitle = "Pixel 8",
                sender = "Pixel 8",
                body = "Direct code 482910",
                sourceType = "P2P",
                direction = ChatDirection.INCOMING,
                timestamp = 1000L,
            )

        composeTestRule.setContent {
            ChatsScreen(
                threads = emptyList(),
                searchQuery = "482910",
                matchingMessages = listOf(workflowMessage, directMessage),
                onOpenChat = {},
                onDeleteChat = {},
            )
        }

        composeTestRule.onNodeWithText("Messages").assertIsDisplayed()
        composeTestRule.onNodeWithText("#exec_4829").assertIsDisplayed()
        composeTestRule.onNodeWithText("SMS Forwarder").assertDoesNotExist()
        composeTestRule.onNodeWithText("HDFC: OTP 482910 for login").assertIsDisplayed()
        composeTestRule.onNodeWithText("Direct code 482910").assertIsDisplayed()
    }

    @Test
    fun chatDetailScreen_rendersWorkflowInnerBubbleWithTitleIdBadgeTopRightAndBody() {
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "direct_1",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "Direct hello",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "legacy_default_source",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Plain message without execution",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = 1500L,
                ),
                ChatMessageEntity(
                    id = "wf_detail_1",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "HDFC",
                    body = "OTP 918273 for card verification",
                    sourceType = "SMS",
                    workflowId = "wf_sms",
                    workflowName = "SMS Forwarder",
                    executionId = "exec_9182",
                    topic = "otp",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 2000L,
                ),
                ChatMessageEntity(
                    id = "wf_detail_fallback_id",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Forwarded backup alert",
                    sourceType = "WORKFLOW",
                    workflowId = "WF77",
                    workflowName = "Backup Sync",
                    executionId = "",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = 2500L,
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

        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Direct hello"))
        composeTestRule.onNodeWithText("Direct hello").assertIsDisplayed()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Plain message without execution"))
        composeTestRule.onNodeWithText("Plain message without execution").assertIsDisplayed()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("OTP 918273 for card verification"))
        composeTestRule.onNodeWithText("OTP 918273 for card verification").assertIsDisplayed()
        composeTestRule.onNodeWithText("SMS Forwarder").assertIsDisplayed()
        composeTestRule.onNodeWithText("#exec_9182").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("#otp").assertCountEquals(0)

        // Verify #XXXX badge is positioned to the right of workflow title and above body in the inner bubble
        val titleBounds =
            composeTestRule
                .onNodeWithText("SMS Forwarder", useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot
        val idBounds =
            composeTestRule
                .onNodeWithText("#exec_9182", useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot
        val bodyBounds =
            composeTestRule
                .onNodeWithText("OTP 918273 for card verification", useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot
        assertTrue(
            "Expected workflow ID badge (${idBounds.left}) to the right of title (${titleBounds.right})",
            idBounds.left >= titleBounds.right,
        )
        assertTrue(
            "Expected workflow body (${bodyBounds.top}) below header (${idBounds.bottom})",
            bodyBounds.top >= idBounds.bottom,
        )

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Forwarded backup alert"))
        composeTestRule.onNodeWithText("Backup Sync").assertIsDisplayed()
        composeTestRule.onNodeWithText("#WF77").assertIsDisplayed()
        composeTestRule.onNodeWithText("Forwarded backup alert").assertIsDisplayed()
    }

    @Test
    fun chatDetailScreen_supportsMultiSelectCopyAndSelectTextMode() {
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "copy_1",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "First msg code 1234",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "copy_2",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "You",
                    body = "Second msg confirmed",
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
                messages = messages,
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }

        val clipboard = application.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        // Multi-select two messages and copy them together
        composeTestRule.onNodeWithText("First msg code 1234").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Select text").assertIsDisplayed()

        composeTestRule.onNodeWithText("Second msg confirmed").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Select text").assertDoesNotExist()

        composeTestRule.onNodeWithContentDescription("Copy message").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            "First msg code 1234\n\nSecond msg confirmed",
            clipboard.primaryClip?.getItemAt(0)?.text?.toString(),
        )

        // Single-select and enter free text selection mode
        composeTestRule.onNodeWithText("First msg code 1234").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Select text").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Select text to copy").assertIsDisplayed()
        composeTestRule.onNodeWithText("Copy all").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            "First msg code 1234",
            clipboard.primaryClip?.getItemAt(0)?.text?.toString(),
        )
        composeTestRule.onNodeWithText("Select text to copy").assertDoesNotExist()
    }

    @Test
    fun mainViewModel_reconcilePeerChatThreads_mergesSplitDirectAndWorkflowThreadsIntoSingleChat() =
        runBlocking {
            val db = AppDatabase.getInstance(application)
            db.chatDao().clearAllChats()
            val credId = "cred_p2p_merge_test"
            db.credentialDao().deleteCredentialById(credId)

            val viewModel = MainViewModel(application)
            viewModel.saveCredential(
                Credential(
                    id = credId,
                    name = "Work Phone",
                    type = CredentialType.P2P_PEER,
                    dataMap =
                        mapOf(
                            "peerId" to "peer-merge-1",
                            "deviceName" to "Pixel 9 Pro",
                            "primaryEndpoint" to "https://100.64.0.15:8443",
                        ),
                ),
            )
            MainViewModel.awaitPendingMutationsForTest()

            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "merge_direct_1",
                    chatId = "work phone",
                    chatTitle = "Work Phone",
                    sender = "Work Phone",
                    body = "Direct ping",
                    topic = "chat",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                    targetPeerId = "peer-merge-1",
                ),
            )
            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "merge_wf_1",
                    chatId = "pixel 9 pro",
                    chatTitle = "Pixel 9 Pro",
                    sender = "Pixel 9 Pro",
                    body = "Workflow alert",
                    topic = "alerts",
                    workflowId = "wf_p2p",
                    workflowName = "P2P Alert",
                    executionId = "exec_wf_1",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = 2000L,
                    targetPeerId = "peer-merge-1",
                ),
            )

            val threads =
                withTimeout(5.seconds) {
                    db.chatDao().getChatThreadsFlow().first { list ->
                        list.size == 1 && list.single().chatId == "work phone" && list.single().messageCount == 2
                    }
                }
            assertEquals("Work Phone", threads.single().chatTitle)

            val mergedMessages = db.chatDao().getMessagesForChatFlow("work phone").first()
            assertEquals(listOf("merge_direct_1", "merge_wf_1"), mergedMessages.map { it.id })
            assertEquals("", mergedMessages[0].executionId)
            assertEquals("exec_wf_1", mergedMessages[1].executionId)

            viewModel.cancelViewModelScopeForTest()
            db.chatDao().clearAllChats()
            db.credentialDao().deleteCredentialById(credId)
        }

    @Test
    fun detectChatEntities_extractsUrlsPhonesAndEmailsWithoutFalsePositivesOnOtpsOrDates() {
        val text =
            "Check https://zophop.dev/docs?a=1 or call +1 555-234-5678, " +
                "email help@zophop.dev. OTP 482910 on 2026-12-06 at 14:30:00."
        val entities = detectChatEntities(text)

        assertTrue(entities.any { it.type == ChatEntityType.URL && it.uri == "https://zophop.dev/docs?a=1" })
        assertTrue(entities.any { it.type == ChatEntityType.PHONE && it.uri == "tel:+15552345678" })
        assertTrue(entities.any { it.type == ChatEntityType.EMAIL && it.uri == "mailto:help@zophop.dev" })
        assertTrue(entities.none { it.displayText.contains("482910") })
        assertTrue(entities.none { it.displayText.contains("2026-12-06") })
        assertTrue(entities.none { it.displayText.contains("14:30") })
    }

    @Test
    fun chatDetailScreen_clickingUrlPhoneAndEmailTriggersExpectedActions() {
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "entity_url",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "https://zophop.dev/status",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "entity_phone",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "+1 555-234-5678",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 2000L,
                ),
                ChatMessageEntity(
                    id = "entity_email",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "help@zophop.dev",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 3000L,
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

        val shadowApp = Shadows.shadowOf(application)
        val clipboard = application.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        // Clicking URL opens external browser/viewer
        composeTestRule.onNodeWithText("https://zophop.dev/status", useUnmergedTree = true).performTouchInput { click() }
        composeTestRule.waitForIdle()
        val urlIntent = shadowApp.nextStartedActivity
        assertNotNull(urlIntent)
        assertEquals(Intent.ACTION_VIEW, urlIntent.action)
        assertEquals("https://zophop.dev/status", urlIntent.dataString)

        // Clicking phone number opens Phone number actions dialog
        composeTestRule.onNodeWithText("+1 555-234-5678", useUnmergedTree = true).performTouchInput { click() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Phone number").assertIsDisplayed()
        composeTestRule.onNodeWithText("Call").assertIsDisplayed()
        composeTestRule.onNodeWithText("Send SMS").assertIsDisplayed()
        composeTestRule.onNodeWithText("Copy phone number").performClick()
        composeTestRule.waitForIdle()
        assertEquals("+1 555-234-5678", clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // Clicking Call on phone dialog launches ACTION_DIAL
        composeTestRule.onNodeWithText("+1 555-234-5678", useUnmergedTree = true).performTouchInput { click() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Call").performClick()
        composeTestRule.waitForIdle()
        val dialIntent = shadowApp.nextStartedActivity
        assertNotNull(dialIntent)
        assertEquals(Intent.ACTION_DIAL, dialIntent.action)
        assertEquals("tel:+15552345678", dialIntent.dataString)

        // Clicking email opens Email actions dialog
        composeTestRule.onNodeWithText("help@zophop.dev", useUnmergedTree = true).performTouchInput { click() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Email address").assertIsDisplayed()
        composeTestRule.onNodeWithText("Send email").assertIsDisplayed()
        composeTestRule.onNodeWithText("Copy email address").performClick()
        composeTestRule.waitForIdle()
        assertEquals("help@zophop.dev", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun chatDetailScreen_supportsShareMessageInfoAndInChatSearch() {
        val baseTime = 1_000_000L
        val messages =
            (0 until 15).map { idx ->
                ChatMessageEntity(
                    id = "msg_$idx",
                    chatId = "ops",
                    chatTitle = "Ops",
                    sender = "Ops",
                    body =
                        when (idx) {
                            2 -> "Canary deploy at https://status.zophop.dev call +1 555-010-9999"
                            13 -> "Canary rollback finished"
                            else -> "Heartbeat line #$idx"
                        },
                    sourceType = "WORKFLOW",
                    workflowName = "Deploy Bot",
                    executionId = "EX_$idx",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = baseTime + idx * 1000L,
                )
            }

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "ops",
                chatTitle = "Ops",
                messages = messages,
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }

        val shadowApp = Shadows.shadowOf(application)

        // In-chat search finds both matches and jumps to earlier match
        composeTestRule.onNodeWithContentDescription("Search in chat").performClick()
        composeTestRule.onNodeWithText("Search in chat").performTextInput("Canary")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1/2").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("Canary deploy at https://status.zophop.dev call +1 555-010-9999")
            .assertIsDisplayed()

        // Navigate to next match
        composeTestRule.onNodeWithContentDescription("Next match").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2/2").assertIsDisplayed()
        composeTestRule.onNodeWithText("Canary rollback finished").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Close chat search").performClick()
        composeTestRule.waitForIdle()

        // Long-press message -> Share action triggers chooser
        composeTestRule.onNodeWithText("Canary rollback finished").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("More message actions").performClick()
        composeTestRule.onNodeWithText("Share").performClick()
        composeTestRule.waitForIdle()
        val shareChooser = shadowApp.nextStartedActivity
        assertNotNull(shareChooser)
        assertEquals(Intent.ACTION_CHOOSER, shareChooser.action)

        // Long-press message with URL + phone -> Message info shows detected links & numbers
        composeTestRule.onNodeWithContentDescription("Search in chat").performClick()
        composeTestRule.onNodeWithText("Search in chat").performTextInput("status.zophop.dev")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Close chat search").performClick()
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("Canary deploy at https://status.zophop.dev call +1 555-010-9999")
            .performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("More message actions").performClick()
        composeTestRule.onNodeWithText("Message info").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Message info").assertIsDisplayed()
        composeTestRule.onNodeWithText("Detected Links & Numbers").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("https://status.zophop.dev").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("+1 555-010-9999").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Close").performClick()
    }

    @Test
    fun parseLinkPreviewHtml_extractsOpenGraphFallbacksRelativeImageAndHtmlEntities() {
        val ogHtml =
            """
            <html>
              <head>
                <meta property="og:title" content="ZopHop &amp; Co&#39;s &quot;Docs&quot;" />
                <meta property="og:description" content="Encrypted P2P &amp; automation" />
                <meta property="og:site_name" content="ZopHop" />
                <meta property="og:image:secure_url" content="/assets/preview.png" />
              </head>
            </html>
            """.trimIndent()
        val ogPreview = parseLinkPreviewHtml("https://www.zophop.dev/docs", ogHtml)
        assertNotNull(ogPreview)
        assertEquals("ZopHop & Co's \"Docs\"", ogPreview?.title)
        assertEquals("Encrypted P2P & automation", ogPreview?.description)
        assertEquals("ZopHop", ogPreview?.siteName)
        assertEquals("zophop.dev", ogPreview?.host)
        assertEquals("https://www.zophop.dev/assets/preview.png", ogPreview?.imageUrl)

        val fallbackHtml =
            """
            <html>
              <head>
                <title>Fallback Page Title</title>
                <meta name="description" content="Plain meta description" />
                <link rel="icon" href="/favicon.ico" />
              </head>
            </html>
            """.trimIndent()
        val fallbackPreview = parseLinkPreviewHtml("https://example.org/guide", fallbackHtml)
        assertNotNull(fallbackPreview)
        assertEquals("Fallback Page Title", fallbackPreview?.title)
        assertEquals("Plain meta description", fallbackPreview?.description)
        assertEquals("https://example.org/favicon.ico", fallbackPreview?.imageUrl)

        assertNull(parseLinkPreviewHtml("https://example.org/empty", "<html><body>Hello</body></html>"))
    }

    @Test
    fun isPublicPreviewableUrl_allowsPublicWebUrlsAndRejectsPrivateAndLocalTargets() {
        assertTrue(isPublicPreviewableUrl("https://zophop.dev/docs?a=1"))
        assertTrue(isPublicPreviewableUrl("http://example.com"))

        assertFalse(isPublicPreviewableUrl("http://localhost:8080"))
        assertFalse(isPublicPreviewableUrl("https://printer.local"))
        assertFalse(isPublicPreviewableUrl("http://127.0.0.1:8080"))
        assertFalse(isPublicPreviewableUrl("http://192.168.1.10"))
        assertFalse(isPublicPreviewableUrl("http://10.0.0.5"))
        assertFalse(isPublicPreviewableUrl("http://172.16.0.1"))
        assertFalse(isPublicPreviewableUrl("https://100.64.0.2:8443/p2p"))
        assertFalse(isPublicPreviewableUrl("ftp://example.com/file"))
    }

    @Test
    fun chatDetailScreen_rendersWhatsAppLinkPreviewCardAndSkipsPrivateUrls() {
        val requestedUrls = mutableListOf<String>()
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "preview_public",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "Check release notes https://zophop.dev/release",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "preview_private",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "Peer endpoint https://100.64.0.2:8443/status",
                    sourceType = "P2P",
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
                linkPreviewFetcher = { url ->
                    requestedUrls += url
                    ChatLinkPreview(
                        url = url,
                        host = "zophop.dev",
                        title = "ZopHop Release 3.3",
                        description = "Peer-to-peer workflow engine & encrypted chat",
                        siteName = "ZopHop",
                        thumbnail = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap(),
                    )
                },
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.waitForIdle()

        assertEquals(listOf("https://zophop.dev/release"), requestedUrls)
        composeTestRule.onNodeWithText("ZopHop Release 3.3").assertIsDisplayed()
        composeTestRule.onNodeWithText("Peer-to-peer workflow engine & encrypted chat").assertIsDisplayed()
        composeTestRule.onNodeWithText("ZopHop").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Link preview image").assertIsDisplayed()

        val shadowApp = Shadows.shadowOf(application)
        composeTestRule.onNodeWithText("ZopHop Release 3.3").performClick()
        composeTestRule.waitForIdle()
        val viewIntent = shadowApp.nextStartedActivity
        assertNotNull(viewIntent)
        assertEquals(Intent.ACTION_VIEW, viewIntent.action)
        assertEquals("https://zophop.dev/release", viewIntent.dataString)
    }

    @Test
    fun chatWindow_respectsSelectedAppThemeModeAndPalette() {
        var crimsonDarkIsDark: Boolean? = null
        var crimsonDarkColors: Map<String, Color>? = null
        var oceanLightIsDark: Boolean? = null
        var oceanLightColors: Map<String, Color>? = null
        var slateDarkColors: Map<String, Color>? = null

        val themeModeState = mutableStateOf(AppThemeMode.DARK)
        val themePaletteState = mutableStateOf(AppThemePalette.CRIMSON_CORAL)

        val device =
            ConnectedChatDevice(
                peer = P2pPeerConfig(peerId = "peer-theme", name = "Pixel 9", deviceName = "Pixel 9"),
                displayName = "Pixel 9",
                chatId = "pixel 9",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "LAN",
                lastSeenAt = 1000L,
            )
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "theme_in",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "Pixel 9",
                    body = "Incoming themed message",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "theme_out",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "You",
                    body = "Outgoing themed message",
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.READ,
                    isRead = true,
                    timestamp = 2000L,
                ),
                ChatMessageEntity(
                    id = "theme_wf",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "You",
                    body = "Workflow themed body",
                    sourceType = "WORKFLOW",
                    workflowName = "Sync Flow",
                    executionId = "EX12",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = 3000L,
                ),
            )

        composeTestRule.setContent {
            ZopHopTheme(
                themeMode = themeModeState.value,
                themePalette = themePaletteState.value,
            ) {
                val appDark = LocalAppIsDark.current ?: false
                val chatColors = chatDetailResolvedColorsForTest()
                when {
                    themeModeState.value == AppThemeMode.DARK &&
                        themePaletteState.value == AppThemePalette.CRIMSON_CORAL -> {
                        crimsonDarkIsDark = appDark
                        crimsonDarkColors = chatColors
                    }
                    themeModeState.value == AppThemeMode.LIGHT &&
                        themePaletteState.value == AppThemePalette.OCEAN_CYAN -> {
                        oceanLightIsDark = appDark
                        oceanLightColors = chatColors
                    }
                    themeModeState.value == AppThemeMode.DARK &&
                        themePaletteState.value == AppThemePalette.SLATE_GRAPHITE -> {
                        slateDarkColors = chatColors
                    }
                }
                ChatDetailScreen(
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    messages = messages,
                    connectedDevice = device,
                    onSendMessage = {},
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(true, crimsonDarkIsDark)
        assertTrue(
            crimsonDarkColors?.get("accent") == AppThemePalette.CRIMSON_CORAL.darkColorScheme.primary,
        )
        assertTrue(
            crimsonDarkColors?.get("onAccent") == AppThemePalette.CRIMSON_CORAL.darkColorScheme.onPrimary,
        )
        composeTestRule.onNodeWithText("Incoming themed message").assertIsDisplayed()
        composeTestRule.onNodeWithText("Outgoing themed message").assertIsDisplayed()
        composeTestRule.onNodeWithText("Workflow themed body").assertIsDisplayed()

        composeTestRule.runOnUiThread {
            themeModeState.value = AppThemeMode.LIGHT
            themePaletteState.value = AppThemePalette.OCEAN_CYAN
        }
        composeTestRule.waitForIdle()

        assertEquals(false, oceanLightIsDark)
        assertTrue(
            oceanLightColors?.get("accent") == AppThemePalette.OCEAN_CYAN.lightColorScheme.primary,
        )
        assertTrue(crimsonDarkColors?.get("wallpaperBg") != oceanLightColors?.get("wallpaperBg"))
        assertTrue(crimsonDarkColors?.get("outgoingBubbleBg") != oceanLightColors?.get("outgoingBubbleBg"))

        composeTestRule.runOnUiThread {
            themeModeState.value = AppThemeMode.DARK
            themePaletteState.value = AppThemePalette.SLATE_GRAPHITE
        }
        composeTestRule.waitForIdle()

        assertTrue(
            slateDarkColors?.get("accent") == AppThemePalette.SLATE_GRAPHITE.darkColorScheme.primary,
        )
        assertTrue(
            slateDarkColors?.get("onAccent") == AppThemePalette.SLATE_GRAPHITE.darkColorScheme.onPrimary,
        )
    }

    @Test
    fun chatsScreen_respectsSelectedAppThemeModeAndPalette() {
        val threads =
            listOf(
                ChatThreadSummary(
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    lastSender = "Pixel 9",
                    lastBody = "Themed unread direct message",
                    lastTopic = "chat",
                    lastSourceType = "P2P",
                    lastWorkflowName = "",
                    lastTimestamp = 2000L,
                    messageCount = 2,
                    unreadCount = 3,
                ),
                ChatThreadSummary(
                    chatId = "alerts",
                    chatTitle = "Server Alerts",
                    lastSender = "Monitor",
                    lastBody = "CPU normal",
                    lastTopic = "ops",
                    lastSourceType = "HTTP",
                    lastWorkflowName = "Health Check",
                    lastTimestamp = 1000L,
                    messageCount = 1,
                    unreadCount = 0,
                ),
            )
        val connectedDevice =
            ConnectedChatDevice(
                peer = P2pPeerConfig(peerId = "peer-list-theme", name = "Pixel 9", deviceName = "Pixel 9"),
                displayName = "Pixel 9",
                chatId = "pixel 9",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "LAN",
                lastSeenAt = 2000L,
            )

        composeTestRule.setContent {
            ZopHopTheme(
                themeMode = AppThemeMode.DARK,
                themePalette = AppThemePalette.OCEAN_CYAN,
            ) {
                ChatsScreen(
                    threads = threads,
                    connectedDevices = listOf(connectedDevice),
                    onOpenChat = {},
                    onDeleteChat = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Pixel 9").assertIsDisplayed()
        composeTestRule.onNodeWithText("3").assertIsDisplayed()
        composeTestRule.onNodeWithText("Server Alerts").assertIsDisplayed()
        composeTestRule.onNodeWithText("#ops").assertIsDisplayed()
    }
}
