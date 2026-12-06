package dev.zophop.domain.engine

import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatThreadSummary
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.domain.engine.executors.MessageSinkExecutor
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutionResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryChatRepository : ChatRepository {
    val messages = MutableStateFlow<List<ChatMessageEntity>>(emptyList())

    override suspend fun saveMessage(message: ChatMessageEntity) {
        messages.value = messages.value.filterNot { it.id == message.id } + message
    }

    override suspend fun getMessageById(messageId: String): ChatMessageEntity? =
        messages.value.firstOrNull { it.id == messageId }

    override fun getChatThreadsFlow(): Flow<List<ChatThreadSummary>> =
        messages.map { list ->
            list
                .groupBy { it.chatId }
                .map { (chatId, threadMsgs) ->
                    val latest = threadMsgs.maxBy { it.timestamp }
                    ChatThreadSummary(
                        chatId = chatId,
                        chatTitle = latest.chatTitle,
                        lastSender = latest.sender,
                        lastBody = latest.body,
                        lastTopic = latest.topic,
                        lastSourceType = latest.sourceType,
                        lastWorkflowName = latest.workflowName,
                        lastTimestamp = latest.timestamp,
                        messageCount = threadMsgs.size,
                        unreadCount = threadMsgs.count { !it.isRead },
                    )
                }.sortedByDescending { it.lastTimestamp }
        }

    override fun getMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>> =
        messages.map { list -> list.filter { it.chatId == chatId }.sortedBy { it.timestamp } }

    override suspend fun getUnreadMessagesForChat(
        chatId: String,
        limit: Int,
    ): List<ChatMessageEntity> =
        messages.value
            .filter { it.chatId == chatId && !it.isRead }
            .sortedByDescending { it.timestamp }
            .take(limit)
            .sortedBy { it.timestamp }

    override fun getUnreadCountFlow(): Flow<Int> =
        messages.map { list -> list.count { !it.isRead } }

    override suspend fun markChatAsRead(chatId: String) {
        messages.value = messages.value.map { if (it.chatId == chatId) it.copy(isRead = true) else it }
    }

    override suspend fun markAllChatsAsRead() {
        messages.value = messages.value.map { it.copy(isRead = true) }
    }

    override suspend fun getChatIdForPeer(peerId: String): String? =
        messages.value
            .filter { it.targetPeerId == peerId }
            .maxByOrNull { it.timestamp }
            ?.chatId

    override suspend fun getPeerIdForChat(chatId: String): String? =
        messages.value
            .filter { it.chatId == chatId && it.targetPeerId.isNotBlank() }
            .maxByOrNull { it.timestamp }
            ?.targetPeerId

    override suspend fun deleteMessage(messageId: String) {
        messages.value = messages.value.filterNot { it.id == messageId }
    }

    override suspend fun deleteChatThread(chatId: String) {
        messages.value = messages.value.filterNot { it.chatId == chatId }
    }

    override suspend fun clearAllChats() {
        messages.value = emptyList()
    }
}

class MessageSinkExecutorTest {
    @Test
    fun testStoresInterpolatedMessageAndSetsOutputVariables() =
        runTest {
            val chatRepo = InMemoryChatRepository()
            val executor = MessageSinkExecutor(chatRepo)
            val node =
                WorkflowNode(
                    id = "sink1",
                    name = "Save to Chats",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson =
                        """
                        {
                            "chatTitle": "Bank Alerts",
                            "senderName": "${'$'}{sender}",
                            "messageBody": "OTP: ${'$'}{code} (${'$'}{body})",
                            "sourceLabel": "${'$'}{topic}"
                        }
                        """.trimIndent(),
                )
            val context =
                ExecutionContext(
                    mapOf(
                        "sender" to "HDFC Bank",
                        "code" to "482910",
                        "body" to "Your OTP is 482910",
                        "topic" to "otp",
                        "sms_body" to "Your OTP is 482910",
                        "workflow_id" to "WF123",
                        "workflow_name" to "Bank OTP Sink",
                        "execution_id" to "EX123",
                    ),
                )

            val result = executor.execute(node, context, appContext = null)

            assertTrue(result is NodeExecutionResult.Success)
            assertEquals(1, chatRepo.messages.value.size)
            val saved = chatRepo.messages.value.first()
            assertEquals("bank alerts", saved.chatId)
            assertEquals("Bank Alerts", saved.chatTitle)
            assertEquals("HDFC Bank", saved.sender)
            assertEquals("OTP: 482910 (Your OTP is 482910)", saved.body)
            assertEquals("otp", saved.topic)
            assertEquals("SMS", saved.sourceType)
            assertEquals("WF123", saved.workflowId)
            assertEquals("Bank OTP Sink", saved.workflowName)

            assertEquals("bank alerts", context.getString("chat_id"))
            assertEquals("Bank Alerts", context.getString("chat_title"))
            assertEquals(saved.id, context.getString("chat_message_id"))
        }

    @Test
    fun testGroupsMessagesWithNormalizedThreadKeyAndFallsBackForManualTrigger() =
        runTest {
            val chatRepo = InMemoryChatRepository()
            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(context = null),
                    credentialRepository = null,
                    executorFactory = NodeExecutorFactory(chatRepository = chatRepo),
                )
            val manualNode =
                WorkflowNode(
                    id = "m1",
                    name = "Manual Trigger",
                    type = NodeType.MANUAL_TRIGGER,
                    configJson = """{"testBody":"Heartbeat OK"}""",
                )
            val sinkNode =
                WorkflowNode(
                    id = "s1",
                    name = "Message Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson = "{}",
                )
            val workflow =
                Workflow(
                    id = "WF_MANUAL_SINK",
                    name = "Heartbeat Log",
                    isEnabled = true,
                    nodes = listOf(manualNode, sinkNode),
                    connections = listOf(WorkflowConnection("m1", "s1")),
                )

            val res1 = engine.executeWorkflow(workflow, ExecutionContext(), appContext = null)
            assertTrue(res1 is WorkflowExecutionResult.Success)

            val res2 = engine.executeWorkflow(workflow, ExecutionContext(), appContext = null)
            assertTrue(res2 is WorkflowExecutionResult.Success)

            assertEquals(2, chatRepo.messages.value.size)
            val first = chatRepo.messages.value[0]
            val second = chatRepo.messages.value[1]
            // Unresolved ${sender} placeholder falls back cleanly to workflow name / id
            assertEquals("Heartbeat Log", first.chatTitle)
            assertEquals(first.chatId, second.chatId)
            assertEquals("Heartbeat OK", first.body)
        }

    @Test
    fun testFailsWhenResolvedBodyIsEmpty() =
        runTest {
            val chatRepo = InMemoryChatRepository()
            val executor = MessageSinkExecutor(chatRepo)
            val node =
                WorkflowNode(
                    id = "sink_empty",
                    name = "Message Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson = """{"chatTitle":"Alerts","messageBody":"${'$'}{body}"}""",
                )

            val result = executor.execute(node, ExecutionContext(), appContext = null)

            assertTrue(result is NodeExecutionResult.Failed)
            assertTrue(chatRepo.messages.value.isEmpty())
        }

    @Test
    fun testNotifyModeParsingAndHeadlessLogMessages() =
        runTest {
            assertEquals(ChatNotifyMode.NONE, ChatNotifyMode.fromConfig(null))
            assertEquals(ChatNotifyMode.NONE, ChatNotifyMode.fromConfig("NONE"))
            assertEquals(ChatNotifyMode.HIGH, ChatNotifyMode.fromConfig("high"))
            assertEquals(ChatNotifyMode.SILENT, ChatNotifyMode.fromConfig("silent"))

            val chatRepo = InMemoryChatRepository()
            val executor = MessageSinkExecutor(chatRepo)

            val offResult =
                executor.execute(
                    WorkflowNode(
                        id = "s_off",
                        name = "Sink Off",
                        type = NodeType.MESSAGE_SINK_ACTION,
                        configJson = """{"chatTitle":"Alerts","messageBody":"Hello","notifyMode":"NONE"}""",
                    ),
                    ExecutionContext(),
                    appContext = null,
                ) as NodeExecutionResult.Success
            assertTrue(offResult.logMessage.contains("Notification: Off"))

            val highResult =
                executor.execute(
                    WorkflowNode(
                        id = "s_high",
                        name = "Sink High",
                        type = NodeType.MESSAGE_SINK_ACTION,
                        configJson = """{"chatTitle":"Alerts","messageBody":"Hello","notifyMode":"HIGH","notificationTitle":"Custom Alert"}""",
                    ),
                    ExecutionContext(),
                    appContext = null,
                ) as NodeExecutionResult.Success
            assertTrue(highResult.logMessage.contains("Notification: HIGH (headless)"))

            val silentResult =
                executor.execute(
                    WorkflowNode(
                        id = "s_silent",
                        name = "Sink Silent",
                        type = NodeType.MESSAGE_SINK_ACTION,
                        configJson = """{"chatTitle":"Alerts","messageBody":"Hello","notifyMode":"SILENT"}""",
                    ),
                    ExecutionContext(),
                    appContext = null,
                ) as NodeExecutionResult.Success
            assertTrue(silentResult.logMessage.contains("Notification: SILENT (headless)"))
        }

    @Test
    fun testOutgoingDirectionMarksMessageReadAndDefaultsSenderToYou() =
        runTest {
            val chatRepo = InMemoryChatRepository()
            val executor = MessageSinkExecutor(chatRepo)
            val node =
                WorkflowNode(
                    id = "s_out",
                    name = "Outgoing Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson =
                        """
                        {
                            "chatTitle": "Pixel 8",
                            "senderName": "${'$'}{sender}",
                            "messageBody": "Reply sent from workflow",
                            "direction": "OUTGOING"
                        }
                        """.trimIndent(),
                )

            val result =
                executor.execute(
                    node,
                    ExecutionContext(mapOf("peer_id" to "peer-p8")),
                    appContext = null,
                ) as NodeExecutionResult.Success

            assertTrue(result.logMessage.contains("Direction: OUTGOING"))
            val saved = chatRepo.messages.value.single()
            assertEquals(ChatDirection.OUTGOING, saved.direction)
            assertEquals("You", saved.sender)
            assertEquals("peer-p8", saved.targetPeerId)
            assertEquals(ChatDeliveryStatus.SENT, saved.deliveryStatus)
            assertTrue(saved.isRead)
        }

    @Test
    fun testDeduplicatesRepeatedMessageIdAndExecutionId() =
        runTest {
            val chatRepo = InMemoryChatRepository()
            val executor = MessageSinkExecutor(chatRepo)
            val node1 =
                WorkflowNode(
                    id = "s_p2p_1",
                    name = "P2P Chat Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson = """{"chatTitle":"Pixel 8","messageBody":"${'$'}{body}"}""",
                )

            val p2pContext =
                ExecutionContext(
                    mapOf(
                        "peer_id" to "peer-p8",
                        "message_id" to "p2p-msg-unique-1",
                        "body" to "Hello once",
                    ),
                )
            executor.execute(node1, p2pContext, appContext = null)
            val dupResult = executor.execute(node1, p2pContext, appContext = null) as NodeExecutionResult.Success

            assertTrue(dupResult.logMessage.contains("Skipped duplicate message"))
            assertEquals(1, chatRepo.messages.value.size)
            assertEquals("p2p-msg-unique-1", chatRepo.messages.value.single().id)

            // Same inbound message_id targeting a DIFFERENT chat thread gets node-scoped ID
            val otherChatNode =
                WorkflowNode(
                    id = "s_p2p_2",
                    name = "Archive Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson = """{"chatTitle":"Archive","messageBody":"${'$'}{body}"}""",
                )
            executor.execute(otherChatNode, p2pContext, appContext = null)
            assertEquals(2, chatRepo.messages.value.size)
            assertTrue(chatRepo.messages.value.any { it.id == "p2p-msg-unique-1_s_p2p_2" && it.chatId == "archive" })

            // Workflow retry without inbound message_id uses execution_id + node.id
            val smsNode =
                WorkflowNode(
                    id = "s_sms",
                    name = "SMS Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson = """{"chatTitle":"Bank","messageBody":"${'$'}{body}"}""",
                )
            val smsCtx = ExecutionContext(mapOf("execution_id" to "EX_99", "body" to "OTP 123"))
            executor.execute(smsNode, smsCtx, appContext = null)
            val smsDup = executor.execute(smsNode, smsCtx, appContext = null) as NodeExecutionResult.Success
            assertTrue(smsDup.logMessage.contains("Skipped duplicate message"))
            assertEquals(1, chatRepo.messages.value.count { it.chatId == "bank" })
        }

    @Test
    fun testCoalescesWorkflowMessageIntoCanonicalPeerChatInsteadOfCreatingDuplicate() =
        runTest {
            val chatRepo = InMemoryChatRepository()
            // Pre-existing direct chat stored under credential alias "Work Phone"
            chatRepo.saveMessage(
                ChatMessageEntity(
                    id = "direct_peer_msg_1",
                    chatId = "work phone",
                    chatTitle = "Work Phone",
                    sender = "Work Phone",
                    body = "Hey from direct chat",
                    topic = "chat",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    timestamp = 1000L,
                    targetPeerId = "peer-1",
                ),
            )

            val executor = MessageSinkExecutor(chatRepo)
            val defaultTemplateNode =
                WorkflowNode(
                    id = "s_wf_peer",
                    name = "P2P Workflow Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson = """{"chatTitle":"${'$'}{peer_device_name}","messageBody":"${'$'}{body}"}""",
                )
            val wfContext =
                ExecutionContext(
                    mapOf(
                        "peer_id" to "peer-1",
                        "peer_name" to "Work Phone",
                        "peer_device_name" to "Pixel 9 Pro",
                        "peer_chat_id" to "work phone",
                        "sender" to "Work Phone",
                        "body" to "Automated alert payload",
                        "topic" to "alerts",
                        "workflow_id" to "wf_p2p_1",
                        "workflow_name" to "P2P Forwarder",
                        "execution_id" to "exec_p2p_1",
                    ),
                )

            val result = executor.execute(defaultTemplateNode, wfContext, appContext = null)
            assertTrue(result is NodeExecutionResult.Success)

            // Stored into existing "work phone" thread rather than creating duplicate "pixel 9 pro" thread
            val allMessages = chatRepo.messages.value
            assertEquals(2, allMessages.size)
            assertTrue(allMessages.all { it.chatId == "work phone" && it.chatTitle == "Work Phone" })
            val wfSaved = allMessages.first { it.executionId == "exec_p2p_1" }
            assertEquals("Automated alert payload", wfSaved.body)

            // Explicit non-peer custom chatTitle still routes to its dedicated workflow thread
            val customTopicNode =
                WorkflowNode(
                    id = "s_wf_custom",
                    name = "Dedicated Thread Sink",
                    type = NodeType.MESSAGE_SINK_ACTION,
                    configJson = """{"chatTitle":"Server Alerts","messageBody":"${'$'}{body}"}""",
                )
            executor.execute(
                customTopicNode,
                ExecutionContext(
                    mapOf(
                        "peer_id" to "peer-1",
                        "peer_name" to "Work Phone",
                        "peer_device_name" to "Pixel 9 Pro",
                        "peer_chat_id" to "work phone",
                        "body" to "CPU 95%",
                        "execution_id" to "exec_p2p_2",
                    ),
                ),
                appContext = null,
            )
            val customSaved = chatRepo.messages.value.first { it.executionId == "exec_p2p_2" }
            assertEquals("server alerts", customSaved.chatId)
            assertEquals("Server Alerts", customSaved.chatTitle)
        }
}
