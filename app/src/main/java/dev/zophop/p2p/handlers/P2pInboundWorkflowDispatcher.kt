package dev.zophop.p2p.handlers

import android.content.Context
import android.util.Log
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.CredentialRepository
import dev.zophop.data.DecodedChatWire
import dev.zophop.data.SettingsRepository
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.WorkflowRepository
import dev.zophop.domain.engine.ExecutionConcurrencyGate
import dev.zophop.domain.engine.ExecutionJobRegistry
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.domain.engine.toJsonString
import dev.zophop.domain.engine.toNodeExecutionSteps
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.generateShortWorkflowId
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pTriggerExecutor
import dev.zophop.worker.ExecutionStepLogSync
import dev.zophop.worker.PendingExecutionContextStore
import dev.zophop.worker.WorkflowQueueManager
import dev.zophop.worker.blob.P2pMediaTransferEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

internal class P2pInboundWorkflowDispatcher(
    private val appContext: Context,
    private val credentialRepository: CredentialRepository,
    private val workflowRepository: WorkflowRepository,
    private val workflowEngine: WorkflowEngine,
    private val chatRepository: ChatRepository?,
    private val settingsRepository: SettingsRepository,
    private val serviceScope: CoroutineScope,
    private val transferEngine: () -> P2pMediaTransferEngine,
    private val sanitizeInboundTimestamp: (Long) -> Long,
    private val onUpdateTypingState: (String, Boolean) -> Unit,
    private val onCompanionMessagesStored: suspend (List<ChatMessageEntity>) -> Unit,
    private val resolveBlobServerUrl: suspend (P2pPeerConfig?) -> String,
) {
    companion object {
        private const val TAG = "P2pInboundWfDispatcher"
    }

    suspend fun hasMatchingP2pTriggerWithReachableSink(
        workflow: Workflow,
        inbound: P2pInboundMessage,
        resolvedPeerName: String,
    ): Boolean {
        val triggerExecutor = P2pTriggerExecutor(credentialRepository)
        val enabledTriggers =
            workflow.nodes.filter { node ->
                node.isEnabled && node.type.contains("P2P_MESSAGE_TRIGGER", ignoreCase = true)
            }
        return enabledTriggers.any { triggerNode ->
            val matches =
                triggerExecutor.matchesInbound(
                    node = triggerNode,
                    peerId = inbound.peerId,
                    peerName = resolvedPeerName,
                    topic = inbound.topic,
                    body = inbound.body,
                )
            matches &&
                WorkflowEngine.computeReachableNodeIds(workflow, triggerNode.id).let { reachableIds ->
                    workflow.nodes.any { candidate ->
                        candidate.id in reachableIds &&
                            candidate.isEnabled &&
                            candidate.type.contains("MESSAGE_SINK_ACTION", ignoreCase = true)
                    }
                }
        }
    }

    fun hasExplicitChatTopicFilter(configJson: String): Boolean {
        val topicFilter =
            parseJsonObjectSafe(configJson)
                .optString("topicFilter", ".*")
                .trim()
        if (topicFilter.isBlank() || topicFilter == ".*" || topicFilter == ".+") {
            return false
        }
        return topicFilter.contains(P2pConstants.DIRECT_CHAT_TOPIC, ignoreCase = true)
    }

    suspend fun storeDirectInboundChatMessage(
        inbound: P2pInboundMessage,
        decoded: DecodedChatWire.Message,
    ) {
        storeDirectInboundChatMessages(inbound, listOf(decoded))
    }

    suspend fun storeDirectInboundChatMessages(
        inbound: P2pInboundMessage,
        decodedMessages: List<DecodedChatWire.Message>,
    ) {
        if (decodedMessages.isEmpty()) return
        onUpdateTypingState(inbound.peerId, false)
        val repo = chatRepository ?: return
        val allPeers = P2pIdentityStore.getAllPeers(credentialRepository)
        val peer = allPeers.firstOrNull { it.peerId.equals(inbound.peerId, ignoreCase = true) }
        val activePeerIds = allPeers.map { it.peerId }
        val activePeerSet = activePeerIds.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        val displayName =
            peer?.deviceName?.ifBlank { peer.name }
                ?: inbound.peerName.ifBlank { "Peer ${inbound.peerId.take(6)}" }
        val chatId = "p2p:${inbound.peerId.trim()}"
        val candidateAliasKeys =
            listOfNotNull(
                peer?.name,
                peer?.deviceName,
                peer?.peerId,
                inbound.peerName,
                inbound.peerId,
            ).filter { it.isNotBlank() }
                .map(ChatNotificationHelper::normalizeChatKey)
                .distinct()
        val staleChatIds =
            (repo.getDistinctChatIdsForPeer(inbound.peerId) + repo.findExistingChatIds(candidateAliasKeys))
                .filter { it.isNotBlank() && it != chatId }
                .distinct()
        val hasOrphanedPeersInCanonical =
            chatId.isNotBlank() &&
                repo.getDistinctPeerIdsInChats(listOf(chatId)).any { candidatePeerId ->
                    val normalized = candidatePeerId.trim().lowercase()
                    normalized.isNotBlank() &&
                        !normalized.equals(inbound.peerId.trim(), ignoreCase = true) &&
                        normalized !in activePeerSet
                }
        if (staleChatIds.isNotEmpty() || hasOrphanedPeersInCanonical) {
            repo.renamePeerChatThread(
                peerId = inbound.peerId,
                oldChatIds = staleChatIds,
                newChatId = chatId,
                newChatTitle = displayName,
                activePeerIds = activePeerIds,
            )
            staleChatIds.forEach { staleId ->
                ChatNotificationHelper.removeConversationShortcut(appContext, staleId)
            }
            ChatNotificationHelper.publishConversationShortcut(
                appContext,
                chatId,
                displayName,
                inbound.peerId,
            )
        }

        val prepared = buildInboundEntitiesAndDownloads(inbound, decodedMessages, chatId, displayName)
        val insertedEntities =
            if (prepared.entities.isEmpty()) {
                emptyList()
            } else {
                repo.saveMessagesIfAbsent(prepared.entities)
            }
        val lastInsertedEntity = insertedEntities.lastOrNull() ?: return
        runCatching { onCompanionMessagesStored(insertedEntities) }

        enqueueInboundBlobDownloads(insertedEntities, prepared.pendingDownloads, peer)
        val unread = runCatching { repo.getUnreadMessagesForChat(chatId, limit = 10) }.getOrNull().orEmpty()
        ChatNotificationHelper.dispatchChatNotification(
            context = appContext,
            mode = ChatNotifyMode.HIGH,
            chatId = chatId,
            displayTitle = displayName,
            latestMessage = lastInsertedEntity,
            unreadMessages = unread,
        )
    }

    data class PreparedInboundBatch(
        val entities: List<ChatMessageEntity>,
        val pendingDownloads: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    )

    fun buildInboundEntitiesAndDownloads(
        inbound: P2pInboundMessage,
        decodedMessages: List<DecodedChatWire.Message>,
        chatId: String,
        displayName: String,
    ): PreparedInboundBatch {
        val entitiesToSave = mutableListOf<ChatMessageEntity>()
        val pendingBlobDownloads = mutableListOf<Pair<ChatMessageEntity, ChatRichPayload>>()

        for ((idx, decoded) in decodedMessages.withIndex()) {
            val payload = decoded.payload
            val mediaBytes = decoded.mediaBytes
            if (mediaBytes != null && payload != null && payload.mediaId.isNotBlank()) {
                val saved = ChatMediaStore.saveEncryptedMedia(appContext, payload.mediaId, mediaBytes)
                if (saved) {
                    runCatching {
                        dev.zophop.worker.immich.ImmichUploadScheduler.enqueueAutoSaveIfEnabled(
                            context = appContext,
                            settingsRepository = settingsRepository,
                            mediaId = payload.mediaId,
                            fileName = payload.fileName,
                            mimeType = payload.mimeType,
                            messageType = decoded.messageType,
                            createdAtMillis = inbound.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        )
                    }
                } else {
                    Log.w(TAG, "Failed saving inbound encrypted media ${payload.mediaId}")
                }
            }
            val msgId =
                if (inbound.messageId.isNotBlank()) {
                    if (decodedMessages.size > 1) "${inbound.messageId}_$idx" else inbound.messageId
                } else {
                    generateShortWorkflowId(12)
                }
            val hasPendingBlob = payload != null && payload.blobId.isNotBlank() && payload.mediaId.isNotBlank()
            val effectivePayload =
                if (hasPendingBlob && mediaBytes == null) {
                    payload.copy(transferStatus = "DOWNLOADING")
                } else {
                    payload
                }
            val entity =
                ChatMessageEntity(
                    id = msgId,
                    chatId = chatId,
                    chatTitle = displayName,
                    sender = displayName,
                    body = decoded.body,
                    topic = inbound.topic,
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = sanitizeInboundTimestamp(inbound.timestamp + idx),
                    targetPeerId = inbound.peerId,
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                    messageType = decoded.messageType,
                    payloadJson = ChatRichContentCodec.encodePayload(effectivePayload),
                    replyToMessageId = decoded.replyTo?.messageId.orEmpty(),
                    replyToSender = decoded.replyTo?.sender.orEmpty(),
                    replyToPreview = decoded.replyTo?.preview.orEmpty(),
                    replyToType = decoded.replyTo?.messageType.orEmpty(),
                )
            entitiesToSave.add(entity)
            if (effectivePayload != null && hasPendingBlob && mediaBytes == null) {
                pendingBlobDownloads.add(entity to effectivePayload)
            }
        }
        return PreparedInboundBatch(entitiesToSave, pendingBlobDownloads)
    }

    suspend fun enqueueInboundBlobDownloads(
        insertedEntities: List<ChatMessageEntity>,
        pendingBlobDownloads: List<Pair<ChatMessageEntity, ChatRichPayload>>,
        peer: P2pPeerConfig?,
    ) {
        if (pendingBlobDownloads.isEmpty()) return
        val insertedIds = insertedEntities.mapTo(HashSet()) { it.id }
        val resolvedBlobUrl = resolveBlobServerUrl(peer)
        for ((entity, payload) in pendingBlobDownloads) {
            if (entity.id in insertedIds) {
                transferEngine().enqueueDownload(
                    mediaId = payload.mediaId,
                    blobId = payload.blobId,
                    blobUrl = resolvedBlobUrl,
                    messageId = entity.id,
                    blobEncryptionKey = payload.blobEncryptionKey,
                    expectedSha256 = payload.sha256,
                )
            }
        }
    }

    fun dispatchInboundWorkflows(
        p2pWorkflows: List<Workflow>,
        inbound: P2pInboundMessage,
        settings: dev.zophop.data.AppSettings,
        resolvedPeerName: String,
    ): List<Workflow> {
        val contextStore = PendingExecutionContextStore(appContext)
        val showNotif = settings.showWorkflowNotifications
        val maxParallel = settings.maxParallelExecutions.coerceIn(1, 10)
        val maxQueueSize = settings.maxExecutionQueueSize.coerceIn(5, 100)
        val resolvedPeerChatId = "p2p:${inbound.peerId.trim()}"
        val baseContext =
            buildInboundBaseContext(
                inbound = inbound,
                resolvedPeerName = resolvedPeerName,
                resolvedPeerChatId = resolvedPeerChatId,
                showNotif = showNotif,
            )

        val launchedWorkflows = mutableListOf<Workflow>()
        for (workflow in p2pWorkflows) {
            if (ExecutionJobRegistry.activeExecutionCount() >= maxParallel + maxQueueSize) {
                continue
            }
            launchInboundWorkflow(workflow, baseContext, contextStore, showNotif, maxQueueSize)
            launchedWorkflows += workflow
        }
        return launchedWorkflows
    }

    fun buildInboundBaseContext(
        inbound: P2pInboundMessage,
        resolvedPeerName: String,
        resolvedPeerChatId: String,
        showNotif: Boolean,
    ): Map<String, Any> =
        mapOf(
            "body" to inbound.body,
            "text" to inbound.body,
            "sender" to resolvedPeerName,
            "topic" to inbound.topic,
            "peer_id" to inbound.peerId,
            "peer_name" to resolvedPeerName,
            "peer_device_name" to inbound.peerName,
            "peer_chat_id" to resolvedPeerChatId,
            "peer_ip" to inbound.peerIp,
            "vpn_interface" to inbound.vpnInterface,
            "timestamp" to inbound.timestamp.toString(),
            "key_version" to inbound.keyVersion.toString(),
            "message_id" to inbound.messageId,
            "received_at" to System.currentTimeMillis(),
            "show_workflow_notifications" to showNotif,
            "_defer_failure_notification" to true,
        )

    fun launchInboundWorkflow(
        workflow: Workflow,
        baseContext: Map<String, Any>,
        contextStore: PendingExecutionContextStore,
        showWorkflowNotifications: Boolean,
        maxQueueSize: Int,
    ) {
        val executionId = generateShortWorkflowId()
        val originTimestampMs = System.currentTimeMillis()
        val workflowContext =
            ExecutionContext(baseContext).apply {
                set("execution_id", executionId)
            }
        val stepLogSync =
            ExecutionStepLogSync(
                executionId = executionId,
                workflowId = workflow.id,
                workflowRepository = workflowRepository,
                scope = serviceScope,
                originTimestampMs = originTimestampMs,
                onQueuedWithRetryAt = { nextRetryAtMs ->
                    val nowMs = System.currentTimeMillis()
                    val delayMs =
                        if (nextRetryAtMs != null && nextRetryAtMs > nowMs) {
                            nextRetryAtMs - nowMs
                        } else {
                            10_000L
                        }
                    WorkflowQueueManager.scheduleRetryWakeup(
                        context = appContext,
                        delayMs = delayMs,
                        requiresNetwork = WorkflowQueueManager.requiresNetworkConstraint(workflow),
                        replaceExistingWorkManager = true,
                    )
                },
                contextStore = contextStore,
                executionContext = workflowContext,
                maxQueueSize = maxQueueSize,
            )

        val job =
            serviceScope.launch(start = CoroutineStart.LAZY) {
                ExecutionConcurrencyGate.withPermit(
                    maxParallel = { settingsRepository.getSettings().maxParallelExecutions.coerceIn(1, 10) },
                ) {
                    val initialQueueDeadlineMs = WorkflowQueueManager.resolveInitialQueueDeadlineMs(workflow)
                    if (initialQueueDeadlineMs != null) {
                        workflowContext.set("_queue_deadline_ms", initialQueueDeadlineMs)
                    }
                    contextStore.saveContext(
                        executionId = executionId,
                        workflowId = workflow.id,
                        context = workflowContext,
                        queueDeadlineMs = initialQueueDeadlineMs,
                    )
                    val initialLog =
                        WorkflowExecutionLogEntity(
                            id = executionId,
                            workflowId = workflow.id,
                            status = "RUNNING",
                            timestamp = originTimestampMs,
                            messageId = null,
                            logs = emptyList<NodeExecutionStep>().toJsonString(),
                            errorReason = null,
                        )
                    workflowRepository.saveExecutionLog(initialLog)

                    val result =
                        workflowEngine.executeWorkflowWithProgress(
                            workflow = workflow,
                            context = workflowContext,
                            appContext = appContext,
                            startNodeId = null,
                            onStepUpdate = { steps -> stepLogSync.onStepUpdate(steps) },
                        )

                    if (result is WorkflowExecutionResult.Ignored) {
                        stepLogSync.finalize(finalLog = null, deleteOnIgnored = true)
                        return@withPermit
                    }

                    val logEntity =
                        WorkflowQueueManager.resolvePostTriggerExecutionLog(
                            workflow = workflow,
                            executionId = executionId,
                            originTimestampMs = originTimestampMs,
                            initialLog = initialLog,
                            result = result,
                            workflowRepository = workflowRepository,
                            contextStore = contextStore,
                            maxQueueSize = maxQueueSize,
                        )

                    stepLogSync.finalize(finalLog = logEntity)
                    val savedSteps = logEntity.logs.toNodeExecutionSteps() ?: result.steps
                    postWorkflowResultNotification(
                        workflow = workflow,
                        executionId = executionId,
                        logEntity = logEntity,
                        savedSteps = savedSteps,
                        showWorkflowNotifications = showWorkflowNotifications,
                        contextStore = contextStore,
                    )
                }
            }
        ExecutionJobRegistry.registerExecutionJob(workflow.id, executionId, job)
        job.start()
    }

    @Suppress("LongParameterList")
    suspend fun postWorkflowResultNotification(
        workflow: Workflow,
        executionId: String,
        logEntity: WorkflowExecutionLogEntity,
        savedSteps: List<NodeExecutionStep>,
        showWorkflowNotifications: Boolean,
        contextStore: PendingExecutionContextStore,
    ) {
        if (logEntity.status == "QUEUED") {
            val nowMs = System.currentTimeMillis()
            val savedRecord = contextStore.getRecord(executionId)
            val stepNext = savedSteps.mapNotNull { it.nextRetryAtMs?.takeIf { t -> t > nowMs } }.firstOrNull()
            val nextRetryAtMs = savedRecord?.nextRetryAtMs?.takeIf { it > nowMs } ?: stepNext ?: (nowMs + 10_000L)
            WorkflowQueueManager.postQueuedRetryCountdownNotification(
                context = appContext,
                workflowId = workflow.id,
                executionId = executionId,
                workflowName = workflow.name,
                nextRetryAtMs = nextRetryAtMs,
                attemptNumber = savedRecord?.retryAttemptCount ?: 0,
                reason = logEntity.errorReason,
                showNotifications = showWorkflowNotifications,
            )
            WorkflowQueueManager.scheduleRetryWakeup(
                context = appContext,
                delayMs = nextRetryAtMs - nowMs,
                requiresNetwork = WorkflowQueueManager.requiresNetworkConstraint(workflow),
                replaceExistingWorkManager = true,
            )
        } else {
            val hasPendingQueue = workflowRepository.getQueuedWorkflowLogs().any { it.workflowId == workflow.id }
            WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
                context = appContext,
                workflowId = workflow.id,
                executionId = executionId,
                workflowName = workflow.name,
                status = logEntity.status,
                errorReason = logEntity.errorReason,
                steps = savedSteps,
                showNotifications = showWorkflowNotifications,
                reachableNodeIds = WorkflowEngine.computeReachableNodeIds(workflow),
                hasPendingQueue = hasPendingQueue,
            )
        }
    }
}
