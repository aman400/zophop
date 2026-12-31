package dev.zophop.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.core.app.NotificationCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.AppDatabase
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.getInstance
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.domain.engine.executors.MessageSinkExecutor
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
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
class ChatsNotificationAndSearchTest : BaseChatsUiIntegrationTest() {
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
                        list.any { it.chatId == "p2p:peer-rename-1" }
                    }
                }
            assertEquals("Pixel 9 Pro", threads.first { it.chatId == "p2p:peer-rename-1" }.chatTitle)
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

        composeTestRule
            .onNode(hasScrollAction())
            .performScrollToNode(hasText("Target canary alert #4"))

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
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithText("Alerts")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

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
            composeTestRule.waitForIdle()
            composeTestRule.onNode(hasSetTextAction()).performTextInput("canary")
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithText("DeployBot: Alpha canary rollout ready")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }

            composeTestRule.onNodeWithText("Messages").assertIsDisplayed()
            composeTestRule.onNodeWithText("DeployBot: Alpha canary rollout ready").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodes(hasScrollAction())
                    .fetchSemanticsNodes()
                    .size == 1
            }

            composeTestRule
                .onNode(hasScrollAction())
                .performScrollToNode(hasText("Alpha canary rollout ready"))
            composeTestRule.onNodeWithText("Alpha canary rollout ready").assertIsDisplayed()
            viewModel.cancelViewModelScopeForTest()
            db.chatDao().clearAllChats()
        }

    @Test
    fun mainAppScreen_chatsTab_fabOpensNewChatConnectedDevicesAndStartsChat(): Unit =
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

            try {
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
                        .onAllNodesWithContentDescription("New chat")
                        .fetchSemanticsNodes()
                        .isNotEmpty()
                }

                composeTestRule.onNodeWithContentDescription("New chat").performClick()
                composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                    composeTestRule
                        .onAllNodesWithText("Connected devices")
                        .fetchSemanticsNodes()
                        .isNotEmpty() &&
                        composeTestRule
                            .onAllNodesWithText("Pixel 9")
                            .fetchSemanticsNodes()
                            .isNotEmpty()
                }

                composeTestRule.onNodeWithText("New chat").assertIsDisplayed()
                composeTestRule.onNodeWithText("Connected devices").assertIsDisplayed()
                composeTestRule.onNodeWithText("Pixel 9").performClick()
                composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                    composeTestRule
                        .onAllNodesWithText("Message")
                        .fetchSemanticsNodes()
                        .isNotEmpty()
                }

                composeTestRule.onNodeWithText("Pixel 9").assertIsDisplayed()
                composeTestRule.onNodeWithText("Message").assertIsDisplayed()
            } finally {
                viewModel.cancelViewModelScopeForTest()
                db.chatDao().clearAllChats()
                db.credentialDao().deleteCredentialById(credId)
            }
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
}
