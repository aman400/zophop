package dev.zophop.domain.engine.executors

import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRepository
import dev.zophop.domain.engine.createChatRepositoryFromContext
import dev.zophop.domain.engine.dispatchPlatformChatNotification
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.generateShortWorkflowId
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.ExecutionLogFormatter
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.PlatformContext

class MessageSinkExecutor(
    private val chatRepository: ChatRepository? = null,
) : NodeExecutor {
    override suspend fun execute(
        node: WorkflowNode,
        context: ExecutionContext,
        appContext: PlatformContext?,
    ): NodeExecutionResult {
        val config = parseJsonObjectSafe(node.configJson)
        val bodyTemplate =
            config.optString("messageBody", "").ifBlank {
                config.optString("body", "").ifBlank { "\${body}" }
            }
        val body =
            resolveTemplateOrBlank(bodyTemplate, context)
                .ifBlank { firstNonBlank(context, BODY_FALLBACK_KEYS) }
        if (body.isBlank()) {
            return NodeExecutionResult.Failed("Message body cannot be blank; nothing to store in chat.")
        }

        val chatTitleTemplate = config.optString("chatTitle", "\${sender}")
        val chatThreadTemplate = config.optString("chatThread", "")
        val senderTemplate = config.optString("senderName", "\${sender}")
        val sourceLabelTemplate = config.optString("sourceLabel", "\${topic}")
        val rawDirection =
            config.optString("direction", "").trim().ifBlank {
                context.getString("chat_direction", ChatDirection.INCOMING).trim()
            }
        val direction =
            if (rawDirection.equals(ChatDirection.OUTGOING, ignoreCase = true)) {
                ChatDirection.OUTGOING
            } else {
                ChatDirection.INCOMING
            }
        val isOutgoing = direction == ChatDirection.OUTGOING
        val notifyMode = ChatNotifyMode.fromConfig(config.optString("notifyMode", "NONE"))
        val notifTitleTemplate = config.optString("notificationTitle", "")

        val resolvedTitleConfig = resolveTemplateOrBlank(chatTitleTemplate, context)
        val resolvedThreadConfig = resolveTemplateOrBlank(chatThreadTemplate, context)
        val resolvedSenderConfig = resolveTemplateOrBlank(senderTemplate, context)
        val resolvedTopicConfig = resolveTemplateOrBlank(sourceLabelTemplate, context)
        val resolvedNotifTitle = resolveTemplateOrBlank(notifTitleTemplate, context)

        val sender =
            if (isOutgoing) {
                resolvedSenderConfig.ifBlank { "You" }
            } else {
                resolvedSenderConfig
                    .ifBlank { firstNonBlank(context, SENDER_FALLBACK_KEYS) }
                    .ifBlank { "System" }
            }

        val repository =
            chatRepository
                ?: createChatRepositoryFromContext(appContext)

        val initialChatTitle =
            resolvedTitleConfig
                .ifBlank { firstNonBlank(context, TITLE_FALLBACK_KEYS) }
                .ifBlank { "Workflow Messages" }

        val rawThreadKey =
            resolvedThreadConfig
                .ifBlank { resolvedTitleConfig }
                .ifBlank { firstNonBlank(context, THREAD_FALLBACK_KEYS) }
                .ifBlank { "default" }

        val initialChatId = normalizeThreadKey(rawThreadKey)
        val resolvedPeerId =
            context
                .getString("peer_id", "")
                .trim()
                .ifBlank { repository?.getPeerIdForChat(initialChatId).orEmpty() }

        val canonicalPeerChatId =
            if (resolvedPeerId.isNotBlank() && resolvedThreadConfig.isBlank()) {
                context
                    .getString("peer_chat_id", "")
                    .trim()
                    .ifBlank { repository?.getChatIdForPeer(resolvedPeerId).orEmpty() }
            } else {
                ""
            }
        val peerDisplayName = context.getString("peer_name", "").trim()
        val peerDeviceName = context.getString("peer_device_name", "").trim()
        val usesPeerChatRouting =
            canonicalPeerChatId.isNotBlank() &&
                shouldCoalesceToPeerThread(
                    chatTitleTemplate = chatTitleTemplate,
                    resolvedTitleConfig = resolvedTitleConfig,
                    initialChatId = initialChatId,
                    resolvedPeerId = resolvedPeerId,
                    peerDisplayName = peerDisplayName,
                    peerDeviceName = peerDeviceName,
                )
        val chatId = if (usesPeerChatRouting) canonicalPeerChatId else initialChatId
        val chatTitle =
            if (usesPeerChatRouting && peerDisplayName.isNotBlank()) {
                peerDisplayName
            } else {
                initialChatTitle
            }

        val topic =
            resolvedTopicConfig
                .ifBlank { firstNonBlank(context, TOPIC_FALLBACK_KEYS) }
        val sourceType = detectSourceType(context)
        val timestamp = System.currentTimeMillis()
        val inboundMessageId = context.getString("message_id", "").trim()
        val executionId = context.getString("execution_id", "").trim()
        val baseMessageId =
            when {
                inboundMessageId.isNotBlank() -> inboundMessageId
                executionId.isNotBlank() -> "wf_${executionId}_${node.id}"
                else -> generateShortWorkflowId(12)
            }

        val existingForBase = repository?.getMessageById(baseMessageId)
        val messageId =
            if (existingForBase != null && existingForBase.chatId != chatId) {
                "${baseMessageId}_${node.id}"
            } else {
                baseMessageId
            }

        val entity =
            ChatMessageEntity(
                id = messageId,
                chatId = chatId,
                chatTitle = chatTitle,
                sender = sender,
                body = body,
                topic = topic,
                workflowId = context.getString("workflow_id", ""),
                workflowName = context.getString("workflow_name", ""),
                executionId = executionId,
                nodeId = node.id,
                sourceType = sourceType,
                direction = direction,
                isRead = isOutgoing,
                timestamp = timestamp,
                targetPeerId = resolvedPeerId,
                deliveryStatus =
                    if (isOutgoing) ChatDeliveryStatus.SENT else ChatDeliveryStatus.DELIVERED,
            )

        val wasInserted =
            if (repository != null) {
                repository.saveMessageIfAbsent(entity)
            } else {
                true
            }

        context.set("chat_id", chatId)
        context.set("chat_title", chatTitle)
        context.set("chat_message_id", messageId)
        context.set("chat_saved_at", timestamp.toString())

        return if (!wasInserted) {
            NodeExecutionResult.Success(
                logMessage =
                    ExecutionLogFormatter.buildStructuredLog(
                        summary = "Skipped duplicate message in chat '$chatTitle' (id=$messageId)",
                        sections =
                            listOf(
                                "Chat Thread Details" to
                                    "Chat Title: $chatTitle\nThread Key: $chatId\nMessage ID: $messageId\nStatus: Duplicate ignored",
                            ),
                    ),
            )
        } else {
            val displayNotifTitle = resolvedNotifTitle.ifBlank { chatTitle }
            val externalReplyKey = context.getString("reply_target_key", "").trim()
            val notifOutcome =
                dispatchChatNotificationIfEnabled(
                    notifyMode = notifyMode,
                    appContext = appContext,
                    repository = repository,
                    chatId = chatId,
                    displayTitle = displayNotifTitle,
                    latestMessage = entity,
                    externalReplyKey = externalReplyKey,
                )

            val modeSuffix = if (repository == null) " (headless)" else ""
            val notifLogLine = formatNotificationStatusLine(notifyMode, notifOutcome)
            val sections =
                listOf(
                    "Chat Thread Details" to
                        "Chat Title: $chatTitle\nThread Key: $chatId\nDirection: $direction\nSender: $sender\nSource: $sourceType" +
                        (if (topic.isNotBlank()) "\nTopic: $topic" else "") +
                        "\nMessage ID: $messageId\n$notifLogLine",
                    "Stored Message" to ExecutionLogFormatter.previewText(body, 600),
                )
            NodeExecutionResult.Success(
                logMessage =
                    ExecutionLogFormatter.buildStructuredLog(
                        summary = "Stored message in chat '$chatTitle'$modeSuffix",
                        sections = sections,
                    ),
            )
        }
    }

    @Suppress("LongParameterList")
    private suspend fun dispatchChatNotificationIfEnabled(
        notifyMode: ChatNotifyMode,
        appContext: PlatformContext?,
        repository: ChatRepository?,
        chatId: String,
        displayTitle: String,
        latestMessage: ChatMessageEntity,
        externalReplyKey: String = "",
    ): ChatNotificationDispatchOutcome {
        if (notifyMode == ChatNotifyMode.NONE) return ChatNotificationDispatchOutcome.Disabled
        if (appContext == null) return ChatNotificationDispatchOutcome.Headless
        val unread =
            runCatching { repository?.getUnreadMessagesForChat(chatId, limit = 10) }.getOrNull().orEmpty()
        return dispatchPlatformChatNotification(
            context = appContext,
            mode = notifyMode,
            chatId = chatId,
            displayTitle = displayTitle,
            latestMessage = latestMessage,
            unreadMessages = unread,
            externalReplyKey = externalReplyKey,
        )
    }

    private fun formatNotificationStatusLine(
        mode: ChatNotifyMode,
        outcome: ChatNotificationDispatchOutcome,
    ): String =
        when (outcome) {
            is ChatNotificationDispatchOutcome.Disabled -> "Notification: Off"
            is ChatNotificationDispatchOutcome.Headless -> "Notification: ${mode.configValue} (headless)"
            is ChatNotificationDispatchOutcome.MissingPermission ->
                "Notification: Skipped (missing POST_NOTIFICATIONS permission)"
            is ChatNotificationDispatchOutcome.Posted ->
                "Notification: Posted (${mode.configValue}, id=${outcome.notificationId})"
            is ChatNotificationDispatchOutcome.Failed ->
                "Notification: Skipped (${outcome.reason})"
        }

    private fun resolveTemplateOrBlank(
        template: String,
        context: ExecutionContext,
    ): String {
        if (template.isBlank()) return ""
        val interpolated = context.interpolate(template).trim()
        return if (UNRESOLVED_PLACEHOLDER_REGEX.matches(interpolated)) "" else interpolated
    }

    private fun firstNonBlank(
        context: ExecutionContext,
        keys: List<String>,
    ): String {
        for (key in keys) {
            val value = context.getString(key, "").trim()
            if (value.isNotBlank()) return value
        }
        return ""
    }

    private fun normalizeThreadKey(raw: String): String =
        raw.trim().lowercase().replace(WHITESPACE_REGEX, " ")

    @Suppress("LongParameterList")
    private fun shouldCoalesceToPeerThread(
        chatTitleTemplate: String,
        resolvedTitleConfig: String,
        initialChatId: String,
        resolvedPeerId: String,
        peerDisplayName: String,
        peerDeviceName: String,
    ): Boolean {
        val trimmedTemplate = chatTitleTemplate.trim()
        if (resolvedTitleConfig.isBlank() || trimmedTemplate in DEFAULT_PEER_TITLE_TEMPLATES) {
            return true
        }
        val peerAliases =
            listOf(peerDisplayName, peerDeviceName, resolvedPeerId)
                .filter { it.isNotBlank() }
                .map(::normalizeThreadKey)
        return initialChatId in peerAliases
    }

    private fun detectSourceType(context: ExecutionContext): String =
        when {
            context.get("peer_id") != null -> "P2P"
            context.get("package_name") != null -> "NOTIFICATION"
            context.get("sms_body") != null || context.get("sms_header") != null -> "SMS"
            context.get("caller_number") != null -> "CALL"
            context.get("http_response") != null || context.get("http_status") != null -> "HTTP"
            else -> "WORKFLOW"
        }

    private companion object {
        val UNRESOLVED_PLACEHOLDER_REGEX = Regex("^\\s*(?:\\$\\{[^{}]+\\}|\\{[^{}]+\\})\\s*$")
        val WHITESPACE_REGEX = Regex("\\s+")
        val DEFAULT_PEER_TITLE_TEMPLATES =
            setOf("\${sender}", "\${peer_name}", "{sender}", "{peer_name}")
        val BODY_FALLBACK_KEYS = listOf("formatted_payload", "body", "text", "http_response", "message")
        val SENDER_FALLBACK_KEYS = listOf("sender", "peer_name", "title", "package_name", "workflow_name")
        val TITLE_FALLBACK_KEYS = listOf("peer_name", "sender", "title", "topic", "workflow_name")
        val THREAD_FALLBACK_KEYS = listOf("peer_id", "sender", "package_name", "workflow_id")
        val TOPIC_FALLBACK_KEYS = listOf("topic", "package_name")
    }
}
