package dev.zophop.p2p.handlers

import android.content.Context
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.CredentialRepository
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.PreconditionRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.data.toDomain
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.PreconditionFailurePolicy
import dev.zophop.domain.model.RetryStrategy
import dev.zophop.domain.model.calculateRetryDelaySeconds
import dev.zophop.p2p.ChatSyncSummary
import dev.zophop.p2p.EffectivePeerDeliveryPolicy
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.p2p.P2pServiceManager.Companion.withNonBlockingQueueProbePolicy
import dev.zophop.p2p.handlers.P2pDirectMessageSender
import dev.zophop.plugin.p2p.LocalNetworkEndpoints
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pDeliveryOutcome
import dev.zophop.plugin.p2p.P2pEnvelope
import dev.zophop.plugin.p2p.P2pHealthResponse
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.worker.ChatSyncWorker
import dev.zophop.worker.blob.BlobUrlSecurity
import dev.zophop.worker.blob.P2pMediaTransferEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

internal interface P2pChatSyncHost {
    fun nowMs(): Long

    fun evaluator(): PreconditionEvaluator

    fun transferEngine(): P2pMediaTransferEngine

    fun fileTransferHandler(): P2pServiceManager.P2pFileTransferHandler?

    fun schedulerHook(): ((Context, Long) -> Unit)?

    fun blobServerCapabilityChecker(): (suspend (String) -> Boolean)?

    fun resolveEffectiveRequireVpn(peer: P2pPeerConfig): Boolean

    fun resolveTrustedMdnsEndpoints(peer: P2pPeerConfig): List<String>

    suspend fun isPeerReachable(peerId: String): Boolean

    fun createQueuedEnvelopes(
        queued: List<ChatMessageEntity>,
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        localEndpoints: LocalNetworkEndpoints,
    ): List<P2pEnvelope>

    fun createProfileEnvelope(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        localEndpoints: LocalNetworkEndpoints,
    ): P2pEnvelope

    suspend fun syncReactions(repo: ChatRepository, targetPeerId: String?, settings: AppSettings)

    suspend fun syncDeletes(repo: ChatRepository, targetPeerId: String?, settings: AppSettings)

    suspend fun syncEdits(repo: ChatRepository, targetPeerId: String?, settings: AppSettings)

    suspend fun syncProfiles(targetPeerId: String?, settings: AppSettings)

    suspend fun pingPeer(peer: P2pPeerConfig, pullPending: Boolean = true): Result<Pair<P2pHealthResponse, Long>>

    fun encodeWirePayloadForMessage(message: ChatMessageEntity): String?

    suspend fun sendDirectMessage(
        peer: P2pPeerConfig,
        body: String,
        topic: String,
        messageId: String = "p2p_${java.util.UUID.randomUUID()}",
        requireVpn: Boolean,
        timeoutSecondsOverride: Long? = null,
        onTransportSent: (() -> Unit)? = null,
    ): Result<P2pDeliveryOutcome>
}

internal class P2pChatSyncCoordinator(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val credentialRepository: CredentialRepository,
    private val chatRepository: ChatRepository?,
    private val preconditionRepository: PreconditionRepository?,
    private val p2pClient: P2pClient,
    private val serviceScope: CoroutineScope,
    private val host: P2pChatSyncHost,
) {
    private val chatSyncMutex = Mutex()
    private val inFlightOutgoingMessageIds = ConcurrentHashMap.newKeySet<String>()

    companion object {
        private const val MAX_RETRY_CAP_SECONDS = 1800
        private const val PEER_WAIT_POLL_DELAY_MS = 60_000L
        private const val BLOB_UPLOAD_POLL_DELAY_MS = 30_000L
        private const val LARGE_PAYLOAD_THRESHOLD_CHARS = 128 * 1024
    }

    suspend fun enqueueAndSyncOutgoingMessage(message: ChatMessageEntity) {
        val repo = chatRepository ?: return
        // Instantly save to Room DB so UI Flow emits in ~1-2ms without waiting for queue/settings I/O
        repo.saveMessageIfAbsent(message)
        serviceScope.launch {
            val prepared = prepareMessageForQueue(message)
            if (prepared.queueDeadlineMs != message.queueDeadlineMs || prepared.preconditionIdsJson != message.preconditionIdsJson) {
                repo.updateMessageQueueMetadata(
                    messageId = prepared.id,
                    queueDeadlineMs = prepared.queueDeadlineMs,
                    preconditionIdsJson = prepared.preconditionIdsJson,
                )
            }
            syncPendingChatMessages(targetPeerId = prepared.targetPeerId, ignoreBackoff = true)
        }
    }

    suspend fun prepareMessageForQueue(message: ChatMessageEntity): ChatMessageEntity {
        val settings = settingsRepository.getSettings()
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, message.targetPeerId)
        val policy = resolveEffectivePolicy(peer, settings, message.preconditionIdsJson)
        val now = host.nowMs()
        val deadline =
            if (message.queueDeadlineMs > 0L) {
                message.queueDeadlineMs
            } else {
                now + policy.queueTimeoutMinutes * 60_000L
            }
        val idsJson =
            message.preconditionIdsJson.ifBlank {
                policy.preconditionIds.joinToString(",")
            }
        return message.copy(
            queueDeadlineMs = deadline,
            preconditionIdsJson = idsJson,
        )
    }

    suspend fun retryChatMessage(messageId: String) {
        val repo = chatRepository ?: return
        if (inFlightOutgoingMessageIds.contains(messageId)) return
        val existing = repo.getMessageById(messageId) ?: return
        val payloadObj = ChatRichContentCodec.parsePayload(existing.payloadJson)
        val isResumableLargeFile =
            payloadObj != null &&
                payloadObj.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES &&
                payloadObj.blobId.isBlank()
        if (existing.direction == ChatDirection.INCOMING) {
            retryIncomingMediaTransfer(repo, existing, payloadObj, isResumableLargeFile)
            return
        }
        if (payloadObj != null &&
            ChatTransferState.normalizeStatus(payloadObj.transferStatus) in ChatTransferState.RESUMABLE_STATUSES
        ) {
            val nextStatus =
                when {
                    isResumableLargeFile -> ChatTransferState.PREPARING
                    payloadObj.transferMode.equals("BLOB_SERVER", ignoreCase = true) -> ChatTransferState.UPLOADING
                    else -> payloadObj.transferStatus
                }
            if (nextStatus != payloadObj.transferStatus) {
                repo.updateMessagePayloadJson(
                    messageId = messageId,
                    payloadJson = ChatRichContentCodec.encodePayload(payloadObj.copy(transferStatus = nextStatus)),
                )
            }
        }
        val settings = settingsRepository.getSettings()
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, existing.targetPeerId)
        val policy = resolveEffectivePolicy(peer, settings, existing.preconditionIdsJson)
        val newDeadline = host.nowMs() + policy.queueTimeoutMinutes * 60_000L
        repo.updateQueueState(
            messageId = messageId,
            status = ChatDeliveryStatus.PENDING,
            errorMessage = "",
            retryAttemptCount = 0,
            nextRetryAtMs = 0L,
            queueDeadlineMs = newDeadline,
        )
        serviceScope.launch {
            syncPendingChatMessages(targetPeerId = existing.targetPeerId, ignoreBackoff = true)
        }
    }

    suspend fun retryIncomingMediaTransfer(
        repo: ChatRepository,
        existing: ChatMessageEntity,
        payloadObj: ChatRichPayload?,
        isResumableLargeFile: Boolean,
    ) {
        val status = payloadObj?.transferStatus?.let(ChatTransferState::normalizeStatus).orEmpty()
        if (payloadObj == null || status !in ChatTransferState.RESUMABLE_STATUSES) return
        if (payloadObj.blobId.isNotBlank() && payloadObj.mediaId.isNotBlank()) {
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, existing.targetPeerId)
            val validBlobUrl = BlobUrlSecurity.normalizeAndValidate(resolveBlobServerUrl(peer))
            if (validBlobUrl != null) {
                repo.updateMessagePayloadJson(
                    messageId = existing.id,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            payloadObj.copy(transferStatus = ChatTransferState.DOWNLOADING),
                        ),
                )
                repo.updateQueueState(
                    messageId = existing.id,
                    status = ChatDeliveryStatus.DELIVERED,
                    errorMessage = "",
                    retryAttemptCount = existing.retryAttemptCount,
                    nextRetryAtMs = 0L,
                    queueDeadlineMs = existing.queueDeadlineMs,
                )
                host.transferEngine().enqueueDownload(
                    mediaId = payloadObj.mediaId,
                    blobId = payloadObj.blobId,
                    blobUrl = validBlobUrl,
                    messageId = existing.id,
                    blobEncryptionKey = payloadObj.blobEncryptionKey,
                    expectedSha256 = payloadObj.sha256,
                    replaceExisting = true,
                )
            }
        } else if (isResumableLargeFile) {
            val handler = host.fileTransferHandler() ?: return
            val tid = payloadObj.transferId.ifBlank { existing.id.ifBlank { payloadObj.mediaId } }
            repo.updateMessagePayloadJson(
                messageId = existing.id,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        payloadObj.copy(transferId = tid, transferStatus = ChatTransferState.NEGOTIATING),
                    ),
            )
            repo.updateQueueState(
                messageId = existing.id,
                status = ChatDeliveryStatus.DELIVERED,
                errorMessage = "",
                retryAttemptCount = existing.retryAttemptCount,
                nextRetryAtMs = 0L,
                queueDeadlineMs = existing.queueDeadlineMs,
            )
            val res =
                handler.requestResumeFromPeer(
                    peerId = existing.targetPeerId,
                    transferId = tid,
                    mediaId = payloadObj.mediaId,
                    messageId = existing.id,
                )
            if (res.isFailure) {
                val errReason = res.exceptionOrNull()?.message.orEmpty().ifBlank { "Peer unreachable • Tap to resume" }
                repo.updateMessagePayloadJson(
                    messageId = existing.id,
                    payloadJson = ChatRichContentCodec.encodePayload(payloadObj),
                )
                repo.updateQueueState(
                    messageId = existing.id,
                    status =
                        if (status == ChatTransferState.PAUSED) {
                            ChatDeliveryStatus.DELIVERED
                        } else {
                            ChatDeliveryStatus.FAILED
                        },
                    errorMessage = errReason,
                    retryAttemptCount = existing.retryAttemptCount,
                    nextRetryAtMs = 0L,
                    queueDeadlineMs = existing.queueDeadlineMs,
                )
            }
        }
    }

    suspend fun retryQueuedChatMessages(chatId: String? = null) {
        val repo = chatRepository ?: return
        val retryable = repo.getRetryableOutgoingMessages()
        val targets =
            retryable.filter { msg ->
                chatId == null || msg.chatId.equals(chatId, ignoreCase = true)
            }
        if (targets.isEmpty()) return
        val settings = settingsRepository.getSettings()
        val now = host.nowMs()
        for (msg in targets) {
            if (inFlightOutgoingMessageIds.contains(msg.id)) continue
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, msg.targetPeerId)
            val policy = resolveEffectivePolicy(peer, settings, msg.preconditionIdsJson)
            repo.updateQueueState(
                messageId = msg.id,
                status = ChatDeliveryStatus.PENDING,
                errorMessage = "",
                retryAttemptCount = 0,
                nextRetryAtMs = 0L,
                queueDeadlineMs = now + policy.queueTimeoutMinutes * 60_000L,
            )
        }
        serviceScope.launch {
            val peerScope = targets.map { it.targetPeerId }.distinct().singleOrNull()
            syncPendingChatMessages(targetPeerId = peerScope, ignoreBackoff = true)
        }
    }

    suspend fun pauseChatTransfer(messageId: String) {
        val repo = chatRepository ?: return
        val msg = repo.getMessageById(messageId) ?: return
        val handledActive = host.fileTransferHandler()?.pauseByMessageId(messageId) == true
        val payloadObj = if (handledActive) null else ChatRichContentCodec.parsePayload(msg.payloadJson)
        if (payloadObj != null &&
            ChatTransferState.isPausableTransfer(payloadObj, msg.direction == ChatDirection.OUTGOING)
        ) {
            if (payloadObj.transferMode.equals("BLOB_SERVER", ignoreCase = true) && payloadObj.mediaId.isNotBlank()) {
                host.transferEngine().cancelTransfer(payloadObj.mediaId)
            }
            val pausedPayload = payloadObj.copy(transferStatus = ChatTransferState.PAUSED)
            repo.updateMessagePayloadJson(messageId, ChatRichContentCodec.encodePayload(pausedPayload))
            val nextStatus =
                if (msg.direction == ChatDirection.OUTGOING) {
                    ChatDeliveryStatus.FAILED
                } else {
                    msg.deliveryStatus
                }
            repo.updateQueueState(
                messageId = messageId,
                status = nextStatus,
                errorMessage = "Paused • Tap to resume",
                retryAttemptCount = msg.retryAttemptCount,
                nextRetryAtMs = 0L,
                queueDeadlineMs = msg.queueDeadlineMs,
            )
        }
    }

    suspend fun cancelQueuedChatMessage(messageId: String) {
        val repo = chatRepository ?: return
        val msg = repo.getMessageById(messageId) ?: return
        val handler = host.fileTransferHandler()
        val wasActiveWebRtc = handler?.isTransferActiveForMessage(messageId) == true
        handler?.cancelByMessageId(messageId)
        val payloadObj = ChatRichContentCodec.parsePayload(msg.payloadJson)
        val hasMediaTransfer =
            payloadObj != null &&
                (
                    ChatTransferState.isActiveTransfer(payloadObj) ||
                        ChatTransferState.isPaused(payloadObj) ||
                        payloadObj.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES ||
                        payloadObj.transferMode.isNotBlank()
                )
        if (payloadObj != null) {
            cancelMediaPayloadTransfer(
                repo = repo,
                msg = msg,
                payloadObj = payloadObj,
                hasMediaTransfer = hasMediaTransfer,
                wasActiveWebRtc = wasActiveWebRtc,
                handler = handler,
            )
        }
        val shouldMarkFailed =
            hasMediaTransfer ||
                msg.deliveryStatus == ChatDeliveryStatus.QUEUED ||
                msg.deliveryStatus == ChatDeliveryStatus.PENDING
        if (shouldMarkFailed) {
            val cancelMsg =
                when {
                    hasMediaTransfer && msg.direction == ChatDirection.OUTGOING -> "Transfer cancelled • Tap to retry"
                    hasMediaTransfer -> "Transfer cancelled"
                    else -> "Auto-retry cancelled • Tap to retry"
                }
            repo.updateQueueState(
                messageId = messageId,
                status = ChatDeliveryStatus.FAILED,
                errorMessage = cancelMsg,
                retryAttemptCount = msg.retryAttemptCount,
                nextRetryAtMs = 0L,
                queueDeadlineMs = msg.queueDeadlineMs,
            )
        }
    }

    suspend fun cancelMediaPayloadTransfer(
        repo: ChatRepository,
        msg: ChatMessageEntity,
        payloadObj: ChatRichPayload,
        hasMediaTransfer: Boolean,
        wasActiveWebRtc: Boolean,
        handler: P2pServiceManager.P2pFileTransferHandler?,
    ) {
        if (payloadObj.mediaId.isNotBlank()) {
            if (payloadObj.transferMode.equals("BLOB_SERVER", ignoreCase = true) || payloadObj.blobId.isNotBlank()) {
                host.transferEngine().cancelTransfer(payloadObj.mediaId)
            }
            val isCompleted =
                ChatTransferState.normalizeStatus(payloadObj.transferStatus) in ChatTransferState.COMPLETED_STATUSES &&
                    ChatMediaStore.hasMedia(appContext, payloadObj.mediaId)
            if (msg.direction == ChatDirection.INCOMING && !isCompleted) {
                ChatMediaStore.deleteMedia(appContext, payloadObj.mediaId)
            } else {
                ChatMediaStore.deletePartFiles(appContext, payloadObj.mediaId)
            }
        }
        if (!wasActiveWebRtc && hasMediaTransfer) {
            val cancelledPayload =
                payloadObj.copy(
                    transferStatus = ChatTransferState.CANCELLED,
                    bytesTransferred = 0L,
                    completedChunks = 0,
                )
            repo.updateMessagePayloadJson(
                messageId = msg.id,
                payloadJson = ChatRichContentCodec.encodePayload(cancelledPayload),
            )
            val tid = payloadObj.transferId.ifBlank { payloadObj.mediaId.ifBlank { msg.id } }
            if (handler != null && msg.targetPeerId.isNotBlank() && payloadObj.blobId.isBlank()) {
                serviceScope.launch {
                    runCatching {
                        handler.sendCancelSignal(
                            peerId = msg.targetPeerId,
                            transferId = tid,
                            mediaId = payloadObj.mediaId,
                            messageId = msg.id,
                            reason = "Cancelled by user",
                        )
                    }
                }
            }
        }
    }

    suspend fun syncPendingChatMessages(
        targetPeerId: String? = null,
        ignoreBackoff: Boolean = false,
    ): ChatSyncSummary =
        withContext(Dispatchers.IO) {
            chatSyncMutex.withLock {
                val repo = chatRepository ?: return@withLock ChatSyncSummary()
                val settings = settingsRepository.getSettings()
                val now = host.nowMs()
                val allRetryable =
                    repo.getRetryableOutgoingMessages().filter { it.id !in inFlightOutgoingMessageIds }
                val groupedByPeer = allRetryable.groupBy { it.targetPeerId }

                for ((peerId, peerMessages) in groupedByPeer) {
                    if (targetPeerId != null && !peerId.equals(targetPeerId, ignoreCase = true)) {
                        continue
                    }
                    syncPeerBatch(
                        repo = repo,
                        peerId = peerId,
                        peerMessages = peerMessages,
                        settings = settings,
                        ignoreBackoff = ignoreBackoff,
                        now = now,
                    )
                }

                host.syncReactions(repo = repo, targetPeerId = targetPeerId, settings = settings)
                host.syncDeletes(repo = repo, targetPeerId = targetPeerId, settings = settings)
                host.syncEdits(repo = repo, targetPeerId = targetPeerId, settings = settings)
                host.syncProfiles(targetPeerId = targetPeerId, settings = settings)

                val remaining =
                    repo.getRetryableOutgoingMessages().filter {
                        it.deliveryStatus == ChatDeliveryStatus.QUEUED ||
                            it.deliveryStatus == ChatDeliveryStatus.PENDING
                    }
                val earliestNext =
                    remaining.mapNotNull { it.nextRetryAtMs.takeIf { ts -> ts > 0L } }.minOrNull() ?: 0L
                if (remaining.isNotEmpty()) {
                    val delayMs = if (earliestNext > now) earliestNext - now else settings.p2pChatRetryIntervalSeconds * 1000L
                    scheduleChatSync(delayMs)
                }
                ChatSyncSummary(
                    remainingQueuedCount = remaining.size,
                    earliestNextRetryAtMs = earliestNext,
                )
            }
        }

    @Suppress("LongParameterList")
    suspend fun syncPeerBatch(
        repo: ChatRepository,
        peerId: String,
        peerMessages: List<ChatMessageEntity>,
        settings: AppSettings,
        ignoreBackoff: Boolean,
        now: Long,
    ) {
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
        val dueMessages =
            peerMessages.filter { msg ->
                ignoreBackoff ||
                    msg.deliveryStatus == ChatDeliveryStatus.PENDING ||
                    msg.nextRetryAtMs <= now
            }
        if (peer == null) {
            markBatchFailed(repo, peerMessages, "Paired peer not found")
        } else if (dueMessages.isNotEmpty()) {
            deliverCheckedPeerBatch(repo, peer, dueMessages, settings, now)
        }
    }

    suspend fun deliverCheckedPeerBatch(
        repo: ChatRepository,
        peer: P2pPeerConfig,
        dueMessages: List<ChatMessageEntity>,
        settings: AppSettings,
        now: Long,
    ) {
        val unionMessagePrecIds =
            dueMessages.flatMap { P2pServiceManager.parsePreconditionIds(it.preconditionIdsJson) }.distinct().joinToString(",")
        val batchPolicy = resolveEffectivePolicy(peer, settings, unionMessagePrecIds)

        val precGate = evaluatePeerPreconditions(batchPolicy)
        if (precGate is PreconditionResult.Failed) {
            applyGateFailure(
                repo = repo,
                peer = peer,
                dueMessages = dueMessages,
                settings = settings,
                reason = precGate.reason,
                isTerminal = !precGate.shouldQueue,
                now = now,
            )
            return
        }

        if (batchPolicy.requireHealthCheck) {
            val pingRes = host.pingPeer(peer, pullPending = true)
            if (pingRes.isFailure) {
                val pingErr = pingRes.exceptionOrNull()?.message ?: "Peer healthcheck unreachable"
                applyGateFailure(
                    repo = repo,
                    peer = peer,
                    dueMessages = dueMessages,
                    settings = settings,
                    reason = if (P2pServiceManager.isTerminalP2pDeliveryError(pingErr)) pingErr else "Peer offline: $pingErr",
                    isTerminal = P2pServiceManager.isTerminalP2pDeliveryError(pingErr),
                    now = now,
                )
                return
            }
        }

        deliverPeerDueMessages(repo, peer, dueMessages, settings, now)
    }

    suspend fun markBatchFailed(
        repo: ChatRepository,
        messages: List<ChatMessageEntity>,
        errorMessage: String,
    ) {
        messages.forEach { msg ->
            repo.updateQueueState(
                messageId = msg.id,
                status = ChatDeliveryStatus.FAILED,
                errorMessage = errorMessage,
                retryAttemptCount = msg.retryAttemptCount,
                nextRetryAtMs = 0L,
                queueDeadlineMs = msg.queueDeadlineMs,
            )
        }
    }

    @Suppress("LongParameterList")
    suspend fun applyGateFailure(
        repo: ChatRepository,
        peer: P2pPeerConfig,
        dueMessages: List<ChatMessageEntity>,
        settings: AppSettings,
        reason: String,
        isTerminal: Boolean,
        now: Long,
    ) {
        if (isTerminal) {
            markBatchFailed(repo, dueMessages, "$reason • Tap to retry")
            return
        }
        dueMessages.forEach { msg ->
            val msgPolicy = resolveEffectivePolicy(peer, settings, msg.preconditionIdsJson)
            applyTransientQueueFailure(repo, msg, msgPolicy, reason, now)
        }
    }

    suspend fun syncBatchOutgoingMessages(
        repo: ChatRepository,
        peer: P2pPeerConfig,
        batchMessages: List<ChatMessageEntity>,
        settings: AppSettings,
    ): Boolean {
        val wireItems = batchMessages.mapNotNull { host.encodeWirePayloadForMessage(it) }
        if (wireItems.size != batchMessages.size) return false

        val batchPayload = dev.zophop.plugin.p2p.P2pBatchWirePayload(items = wireItems)
        val jsonBody = AppJson.encodeToString(batchPayload)
        val policy = resolveEffectivePolicy(peer, settings)

        val outcome =
            host.sendDirectMessage(
                peer = peer,
                body = jsonBody,
                topic = P2pConstants.DIRECT_CHAT_BATCH_TOPIC,
                requireVpn = policy.requireVpn,
            )

        val isSuccess = outcome.isSuccess
        if (isSuccess) {
            val ids = batchMessages.map { it.id }
            repo.updateDeliveryStatusForIds(ids, ChatDeliveryStatus.DELIVERED)
        }
        return isSuccess
    }

    suspend fun deliverPeerDueMessages(
        repo: ChatRepository,
        peer: P2pPeerConfig,
        dueMessages: List<ChatMessageEntity>,
        settings: AppSettings,
        now: Long,
    ) {
        val textOnlyCandidates =
            dueMessages.filter { msg ->
                msg.messageType == ChatMessageType.TEXT &&
                    msg.body.length < LARGE_PAYLOAD_THRESHOLD_CHARS
            }.take(50)

        if (textOnlyCandidates.size >= 2) {
            val batchSuccess = syncBatchOutgoingMessages(repo, peer, textOnlyCandidates, settings)
            if (batchSuccess) {
                val batchIds = textOnlyCandidates.mapTo(HashSet()) { it.id }
                val remainingMessages = dueMessages.filter { it.id !in batchIds }
                if (remainingMessages.isEmpty()) return
                deliverPeerDueMessages(repo, peer, remainingMessages, settings, now)
                return
            }
        }

        for ((idx, msg) in dueMessages.withIndex()) {
            val msgPolicy = resolveEffectivePolicy(peer, settings, msg.preconditionIdsJson)
            val sendOutcome = syncOutgoingMessageInternal(repo, msg, peer, msgPolicy)
            if (sendOutcome.delivered) continue
            val reason = sendOutcome.errorReason
            when {
                sendOutcome.isWaitingForBackgroundUpload -> {
                    val deadline =
                        if (msg.queueDeadlineMs > 0L) {
                            msg.queueDeadlineMs
                        } else {
                            now + msgPolicy.queueTimeoutMinutes * 60_000L
                        }
                    val nextPollAt =
                        if (deadline > now) {
                            minOf(deadline, now + BLOB_UPLOAD_POLL_DELAY_MS)
                        } else {
                            now + PEER_WAIT_POLL_DELAY_MS
                        }
                    repo.updateQueueState(
                        messageId = msg.id,
                        status = ChatDeliveryStatus.QUEUED,
                        errorMessage = reason,
                        retryAttemptCount = msg.retryAttemptCount,
                        nextRetryAtMs = nextPollAt,
                        queueDeadlineMs = deadline,
                    )
                }
                sendOutcome.isTerminal -> markBatchFailed(repo, listOf(msg), reason)
                else -> {
                    dueMessages.drop(idx).forEach { restMsg ->
                        val restPolicy = resolveEffectivePolicy(peer, settings, restMsg.preconditionIdsJson)
                        applyTransientQueueFailure(repo, restMsg, restPolicy, reason, now)
                    }
                    break
                }
            }
        }
    }

    suspend fun evaluatePeerPreconditions(policy: EffectivePeerDeliveryPolicy): PreconditionResult {
        val checks = mutableListOf<Precondition>()
        if (policy.requireVpn) {
            checks +=
                Precondition.VpnCheck(
                    id = "p2p_chat_auto_vpn",
                    isEnabled = true,
                    onFailureAction = PreconditionFailurePolicy.QUEUE,
                    maxRetries = policy.maxAutoRetries,
                    retryIntervalSeconds = policy.baseIntervalSeconds,
                    retryStrategy = RetryStrategy.EXPONENTIAL,
                    queueTimeoutMinutes = policy.queueTimeoutMinutes,
                )
        }
        checks += loadAttachedVaultPreconditions(policy.preconditionIds)
        if (checks.isEmpty()) return PreconditionResult.Passed()
        return host.evaluator().evaluateAllWithDeadline(
            preconditions = checks,
            queueDeadlineMs = null,
            singleAttemptQueueProbe = true,
        )
    }

    suspend fun evaluateAttachedVaultPreconditions(policy: EffectivePeerDeliveryPolicy): PreconditionResult {
        val checks = loadAttachedVaultPreconditions(policy.preconditionIds)
        if (checks.isEmpty()) return PreconditionResult.Passed()
        return host.evaluator().evaluateAllWithDeadline(
            preconditions = checks,
            queueDeadlineMs = null,
            singleAttemptQueueProbe = true,
        )
    }

    suspend fun loadAttachedVaultPreconditions(preconditionIds: List<String>): List<Precondition> {
        val repo = preconditionRepository ?: return emptyList()
        if (preconditionIds.isEmpty()) return emptyList()
        return preconditionIds.mapNotNull { id ->
            val domain = repo.getPreconditionById(id)?.toDomain()
            if (domain != null && domain.isEnabled) domain.withNonBlockingQueueProbePolicy() else null
        }
    }

    suspend fun applyTransientQueueFailure(
        repo: ChatRepository,
        msg: ChatMessageEntity,
        policy: EffectivePeerDeliveryPolicy,
        reason: String,
        now: Long,
    ) {
        val nextAttempt = msg.retryAttemptCount + 1
        val effectiveDeadline =
            if (msg.queueDeadlineMs > 0L) {
                msg.queueDeadlineMs
            } else {
                now + policy.queueTimeoutMinutes * 60_000L
            }
        val isExhausted =
            policy.maxAutoRetries <= 0 ||
                nextAttempt > policy.maxAutoRetries ||
                now >= effectiveDeadline
        if (isExhausted) {
            val failureMessage =
                when {
                    policy.maxAutoRetries <= 0 -> "$reason • Tap to retry"
                    now >= effectiveDeadline -> "Queue timeout (${policy.queueTimeoutMinutes}m): $reason • Tap to retry"
                    else -> "Not delivered after ${policy.maxAutoRetries} auto retries ($reason) • Tap to retry"
                }
            repo.updateQueueState(
                messageId = msg.id,
                status = ChatDeliveryStatus.FAILED,
                errorMessage = failureMessage,
                retryAttemptCount = msg.retryAttemptCount,
                nextRetryAtMs = 0L,
                queueDeadlineMs = effectiveDeadline,
            )
        } else {
            val delaySec =
                calculateRetryDelaySeconds(
                    strategy = RetryStrategy.EXPONENTIAL,
                    baseIntervalSeconds = policy.baseIntervalSeconds,
                    attempt = nextAttempt,
                    maxCapSeconds = MAX_RETRY_CAP_SECONDS,
                )
            val nextRetryAt = minOf(effectiveDeadline, now + delaySec * 1000L)
            val queuedLabel = "Queued (attempt $nextAttempt/${policy.maxAutoRetries}) • $reason"
            repo.updateQueueState(
                messageId = msg.id,
                status = ChatDeliveryStatus.QUEUED,
                errorMessage = queuedLabel,
                retryAttemptCount = nextAttempt,
                nextRetryAtMs = nextRetryAt,
                queueDeadlineMs = effectiveDeadline,
            )
        }
    }

    fun resolveEffectivePolicy(
        peer: P2pPeerConfig?,
        settings: AppSettings,
        messagePreconditionIdsJson: String = "",
    ): EffectivePeerDeliveryPolicy {
        val msgIds = P2pServiceManager.parsePreconditionIds(messagePreconditionIdsJson)
        val effectivePrecIds =
            when {
                peer != null && peer.preconditionIds.isNotEmpty() -> peer.preconditionIds
                settings.p2pChatPreconditionIds.isNotEmpty() -> settings.p2pChatPreconditionIds
                else -> msgIds
            }.distinct()
        return EffectivePeerDeliveryPolicy(
            requireVpn = peer?.requireVpnOverride ?: settings.p2pChatRequireVpn,
            requireHealthCheck = peer?.requireHealthCheckOverride ?: settings.p2pChatRequireHealthCheck,
            preconditionIds = effectivePrecIds,
            maxAutoRetries = (peer?.maxAutoRetriesOverride ?: settings.p2pChatMaxAutoRetries).coerceIn(0, 25),
            baseIntervalSeconds = settings.p2pChatRetryIntervalSeconds.coerceIn(5, 3600),
            queueTimeoutMinutes = settings.p2pChatQueueTimeoutMinutes.coerceIn(1, 10080),
        )
    }

    fun scheduleChatSync(delayMs: Long) {
        val hook = host.schedulerHook()
        if (hook != null) {
            hook(appContext, delayMs)
        } else {
            ChatSyncWorker.schedule(appContext, delayMs = delayMs)
        }
    }

    suspend fun syncOutgoingMessageById(messageId: String): Boolean =
        withContext(Dispatchers.IO) {
            val repo = chatRepository ?: return@withContext false
            val msg = repo.getMessageById(messageId) ?: return@withContext false
            val summary = syncPendingChatMessages(targetPeerId = msg.targetPeerId, ignoreBackoff = true)
            val updated = repo.getMessageById(messageId)
            updated?.deliveryStatus == ChatDeliveryStatus.DELIVERED ||
                updated?.deliveryStatus == ChatDeliveryStatus.READ ||
                summary.remainingQueuedCount == 0
        }

    data class InternalSendResult(
        val delivered: Boolean,
        val isTerminal: Boolean = false,
        val isWaitingForBackgroundUpload: Boolean = false,
        val errorReason: String = "",
    )

    suspend fun isBlobServerSupported(validBlobUrl: String?): Boolean {
        if (validBlobUrl.isNullOrBlank()) return false
        val checker = host.blobServerCapabilityChecker()
        return checker?.invoke(validBlobUrl)
            ?: dev.zophop.worker.blob.BlobServerCapabilities.isBlobSupported(credentialRepository, validBlobUrl)
    }

    suspend fun resolveBlobServerUrl(peer: P2pPeerConfig?): String {
        val peerUrl = peer?.blobServerUrl?.trim().orEmpty()
        if (peerUrl.isNotBlank()) return peerUrl
        val selectedId = settingsRepository.getSettings().p2pBlobCredentialId.trim()
        val selectedCred =
            if (selectedId.isNotBlank()) {
                credentialRepository.getCredentialById(selectedId)?.takeIf {
                    it.type == CredentialType.BLOB_AUTH && !it.dataMap["serverUrl"].isNullOrBlank()
                }
            } else {
                null
            }
        val resolvedCred =
            selectedCred
                ?: credentialRepository.getCredentialsByType(CredentialType.BLOB_AUTH).firstOrNull {
                    !it.dataMap["serverUrl"].isNullOrBlank()
                }
        return resolvedCred?.dataMap?.get("serverUrl")?.trim().orEmpty()
    }

    suspend fun maybeStartLargeTransferNegotiation(
        repo: ChatRepository,
        latestBefore: ChatMessageEntity,
        peer: P2pPeerConfig,
        payloadObj: ChatRichPayload?,
        isMediaInProgress: Boolean,
    ): InternalSendResult? {
        val needsLargeTransfer =
            payloadObj != null &&
                payloadObj.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES &&
                payloadObj.blobId.isBlank()
        if (!needsLargeTransfer) return null

        val handler = host.fileTransferHandler()
        val transferModePref = settingsRepository.getSettings().p2pLargeFileTransferMode
        val resolvedBlobUrl = BlobUrlSecurity.normalizeAndValidate(resolveBlobServerUrl(peer))
        val preferBlobServer =
            transferModePref == AppSettings.FILE_TRANSFER_MODE_SERVER_FIRST &&
                isBlobServerSupported(resolvedBlobUrl)
        return when {
            payloadObj.transferMode == "BLOB_SERVER" && payloadObj.transferStatus == "UPLOADING" -> {
                InternalSendResult(
                    delivered = false,
                    isTerminal = false,
                    isWaitingForBackgroundUpload = true,
                    errorReason = "Uploading attachment to Blob Server...",
                )
            }
            handler != null && handler.isTransferActiveForMessage(latestBefore.id) -> {
                InternalSendResult(
                    delivered = false,
                    isTerminal = false,
                    isWaitingForBackgroundUpload = true,
                    errorReason = "Streaming P2P file transfer in progress...",
                )
            }
            preferBlobServer -> {
                startBlobFallbackOrPause(
                    repo = repo,
                    latestBefore = latestBefore,
                    peer = peer,
                    payloadObj = payloadObj,
                    isMediaInProgress = isMediaInProgress,
                    pauseReason = "Paused • Waiting for peer to come online",
                )
            }
            handler != null && host.isPeerReachable(peer.peerId) -> {
                val transferId = payloadObj.transferId.ifBlank { latestBefore.id.ifBlank { payloadObj.mediaId } }
                val negotiatingPayload =
                    payloadObj.copy(
                        transferId = transferId,
                        transferMode = "P2P_WEBRTC",
                        transferStatus = "NEGOTIATING",
                        chunkSize = ChatRichLimits.WEBRTC_BLOCK_SIZE_BYTES,
                    )
                repo.updateMessagePayloadJson(
                    latestBefore.id,
                    ChatRichContentCodec.encodePayload(negotiatingPayload),
                )
                val started =
                    handler.startOutgoingTransfer(
                        peerId = peer.peerId,
                        messageId = latestBefore.id,
                        mediaId = negotiatingPayload.mediaId,
                        fileName = negotiatingPayload.fileName,
                        mimeType = negotiatingPayload.mimeType,
                        messageType = latestBefore.messageType,
                        caption = latestBefore.body,
                        sizeBytes = negotiatingPayload.sizeBytes,
                        sha256 = negotiatingPayload.sha256,
                        transferId = transferId,
                    )
                if (started) {
                    InternalSendResult(
                        delivered = false,
                        isTerminal = false,
                        isWaitingForBackgroundUpload = true,
                        errorReason = "Connecting P2P DataChannel...",
                    )
                } else {
                    InternalSendResult(
                        delivered = false,
                        isTerminal = false,
                        isWaitingForBackgroundUpload = false,
                        errorReason = "Transfer session already active; retrying shortly",
                    )
                }
            }
            else -> {
                startBlobFallbackOrPause(
                    repo = repo,
                    latestBefore = latestBefore,
                    peer = peer,
                    payloadObj = payloadObj,
                    isMediaInProgress = isMediaInProgress,
                    pauseReason = "Paused • Waiting for peer to come online",
                )
            }
        }
    }

    suspend fun startBlobFallbackOrPause(
        repo: ChatRepository,
        latestBefore: ChatMessageEntity,
        peer: P2pPeerConfig?,
        payloadObj: ChatRichPayload,
        isMediaInProgress: Boolean,
        pauseReason: String,
    ): InternalSendResult {
        val transferModePref = settingsRepository.getSettings().p2pLargeFileTransferMode
        val allowBlobServer = transferModePref != AppSettings.FILE_TRANSFER_MODE_P2P_ONLY
        val rawBlobUrl = if (allowBlobServer) resolveBlobServerUrl(peer) else ""
        val normalizedBlobUrl = BlobUrlSecurity.normalizeAndValidate(rawBlobUrl)
        val validBlobUrl =
            if (normalizedBlobUrl != null && isBlobServerSupported(normalizedBlobUrl)) {
                normalizedBlobUrl
            } else {
                null
            }
        return when {
            validBlobUrl != null && payloadObj.sizeBytes > ChatRichLimits.MAX_ZMEDIA1_BLOB_BYTES -> {
                val failedPayload = payloadObj.copy(transferStatus = "FAILED")
                repo.updateMessagePayloadJson(latestBefore.id, ChatRichContentCodec.encodePayload(failedPayload))
                InternalSendResult(
                    delivered = false,
                    isTerminal = true,
                    errorReason = "File exceeds 60 GiB Blob Server ZMEDIA1 limit; transfer directly over LAN or WebRTC P2P",
                )
            }
            validBlobUrl != null -> {
                if (!isMediaInProgress || payloadObj.transferMode != "BLOB_SERVER") {
                    val transferKeyBase64 =
                        payloadObj.blobEncryptionKey.ifBlank {
                            Base64.getEncoder().encodeToString(DatabaseEncryption.generateTransferKey())
                        }
                    val uploadingPayload =
                        payloadObj.copy(
                            blobEncryptionKey = transferKeyBase64,
                            transferMode = "BLOB_SERVER",
                            transferStatus = "UPLOADING",
                        )
                    repo.updateMessagePayloadJson(latestBefore.id, ChatRichContentCodec.encodePayload(uploadingPayload))
                    host.transferEngine().enqueueUpload(
                        mediaId = uploadingPayload.mediaId,
                        blobUrl = validBlobUrl,
                        messageId = latestBefore.id,
                        targetPeerId = latestBefore.targetPeerId,
                        blobId = P2pMediaTransferEngine.deterministicBlobUuid(uploadingPayload.mediaId),
                        blobEncryptionKey = transferKeyBase64,
                        replaceExisting = payloadObj.transferStatus == "FAILED",
                    )
                }
                InternalSendResult(
                    delivered = false,
                    isTerminal = false,
                    isWaitingForBackgroundUpload = true,
                    errorReason = "Uploading attachment to Blob Server...",
                )
            }
            rawBlobUrl.isNotBlank() && normalizedBlobUrl == null -> {
                val failedPayload = payloadObj.copy(transferStatus = "FAILED")
                repo.updateMessagePayloadJson(latestBefore.id, ChatRichContentCodec.encodePayload(failedPayload))
                InternalSendResult(
                    delivered = false,
                    isTerminal = true,
                    errorReason = "Blob Server URL must use HTTPS (or http://localhost for local testing)",
                )
            }
            else -> {
                val transferId = payloadObj.transferId.ifBlank { payloadObj.mediaId.ifBlank { latestBefore.id } }
                val pausedPayload =
                    payloadObj.copy(
                        transferId = transferId,
                        transferMode = "P2P_WEBRTC",
                        transferStatus = "PAUSED",
                    )
                repo.updateMessagePayloadJson(latestBefore.id, ChatRichContentCodec.encodePayload(pausedPayload))
                InternalSendResult(
                    delivered = false,
                    isTerminal = false,
                    isWaitingForBackgroundUpload = true,
                    errorReason = pauseReason,
                )
            }
        }
    }

    suspend fun handleP2pTransferExhausted(
        messageId: String,
        peerId: String,
        reason: String,
    ) {
        withContext(Dispatchers.IO) {
            val repo = chatRepository ?: return@withContext
            val msg = repo.getMessageById(messageId) ?: return@withContext
            val stillActive =
                msg.deliveryStatus == ChatDeliveryStatus.PENDING ||
                    msg.deliveryStatus == ChatDeliveryStatus.QUEUED
            if (!stillActive) return@withContext
            val payloadObj = ChatRichContentCodec.parsePayload(msg.payloadJson) ?: return@withContext
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
            val outcome =
                startBlobFallbackOrPause(
                    repo = repo,
                    latestBefore = msg,
                    peer = peer,
                    payloadObj = payloadObj,
                    isMediaInProgress = false,
                    pauseReason = "Paused • ${reason.ifBlank { "Waiting for peer to come online" }}",
                )
            val now = host.nowMs()
            if (outcome.isTerminal) {
                repo.updateQueueState(
                    messageId = msg.id,
                    status = ChatDeliveryStatus.FAILED,
                    errorMessage = outcome.errorReason,
                    retryAttemptCount = msg.retryAttemptCount,
                    nextRetryAtMs = 0L,
                    queueDeadlineMs = msg.queueDeadlineMs,
                )
            } else {
                repo.updateQueueState(
                    messageId = msg.id,
                    status = ChatDeliveryStatus.QUEUED,
                    errorMessage = outcome.errorReason,
                    retryAttemptCount = msg.retryAttemptCount,
                    nextRetryAtMs = now + PEER_WAIT_POLL_DELAY_MS,
                    queueDeadlineMs = msg.queueDeadlineMs,
                )
            }
        }
    }

    suspend fun syncOutgoingMessageInternal(
        repo: ChatRepository,
        msg: ChatMessageEntity,
        peer: P2pPeerConfig,
        policy: EffectivePeerDeliveryPolicy,
    ): InternalSendResult {
        if (!inFlightOutgoingMessageIds.add(msg.id)) return InternalSendResult(delivered = true)
        try {
            val latestBefore = repo.getMessageById(msg.id) ?: return InternalSendResult(delivered = true)
            if (latestBefore.deliveryStatus != ChatDeliveryStatus.PENDING &&
                latestBefore.deliveryStatus != ChatDeliveryStatus.QUEUED
            ) {
                return InternalSendResult(delivered = true)
            }

            val payloadObj = ChatRichContentCodec.parsePayload(latestBefore.payloadJson)
            val isMediaInProgress =
                payloadObj?.transferStatus == "IN_PROGRESS" ||
                    payloadObj?.transferStatus == "UPLOADING" ||
                    payloadObj?.transferStatus == "NEGOTIATING" ||
                    payloadObj?.transferStatus == "TRANSFERRING"
            val largeTransferResult =
                maybeStartLargeTransferNegotiation(
                    repo = repo,
                    latestBefore = latestBefore,
                    peer = peer,
                    payloadObj = payloadObj,
                    isMediaInProgress = isMediaInProgress,
                )
            if (largeTransferResult != null) {
                return largeTransferResult
            }

            val wireBody =
                host.encodeWirePayloadForMessage(latestBefore)
                    ?: return InternalSendResult(
                        delivered = false,
                        isTerminal = !isMediaInProgress,
                        errorReason = if (isMediaInProgress) "Media processing in progress" else "Attachment data no longer available on device",
                    )

            var sentJob: kotlinx.coroutines.Job? = null
            val sendResult =
                host.sendDirectMessage(
                    peer = peer,
                    body = wireBody,
                    topic = latestBefore.topic.ifBlank { P2pConstants.DIRECT_CHAT_TOPIC },
                    messageId = latestBefore.id,
                    requireVpn = policy.requireVpn,
                    onTransportSent = {
                        sentJob =
                            serviceScope.launch {
                                val latest = repo.getMessageById(latestBefore.id)
                                if (latest?.deliveryStatus == ChatDeliveryStatus.PENDING ||
                                    latest?.deliveryStatus == ChatDeliveryStatus.QUEUED
                                ) {
                                    repo.updateDeliveryStatus(latestBefore.id, ChatDeliveryStatus.SENT)
                                }
                            }
                    },
                )
            sentJob?.join()
            return if (sendResult.isSuccess) {
                val latest = repo.getMessageById(latestBefore.id)
                if (latest?.deliveryStatus != ChatDeliveryStatus.READ) {
                    repo.updateQueueState(
                        messageId = latestBefore.id,
                        status = ChatDeliveryStatus.DELIVERED,
                        errorMessage = "",
                        retryAttemptCount = latestBefore.retryAttemptCount,
                        nextRetryAtMs = 0L,
                        queueDeadlineMs = latestBefore.queueDeadlineMs,
                    )
                }
                InternalSendResult(delivered = true)
            } else {
                val reason = sendResult.exceptionOrNull()?.message ?: "Delivery failed"
                InternalSendResult(
                    delivered = false,
                    isTerminal = P2pServiceManager.isTerminalP2pDeliveryError(reason),
                    errorReason = reason,
                )
            }
        } finally {
            inFlightOutgoingMessageIds.remove(msg.id)
        }
    }

    suspend fun sendReadReceiptsForChat(chatId: String) {
        withContext(Dispatchers.IO) {
            val repo = chatRepository ?: return@withContext
            val unreadP2p = repo.getUnreadIncomingP2pMessagesForChat(chatId)
            val pendingForChat = repo.getPendingReadReceiptMessages().filter { it.chatId == chatId }
            val unreadIds = unreadP2p.map { it.id }
            if (unreadIds.isNotEmpty()) {
                repo.markReadReceiptPending(unreadIds)
            }
            repo.markChatAsRead(chatId)
            val candidates =
                (unreadP2p + pendingForChat)
                    .distinctBy { it.id }
                    .filter { ChatTransferState.isMediaTransferComplete(it) }
            if (candidates.isEmpty()) return@withContext
            val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            candidates
                .groupBy { it.targetPeerId }
                .forEach { (peerId, messages) ->
                    val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
                    val ids = messages.map { it.id }
                    val res =
                        p2pClient.sendReadReceipt(
                            peer = peer,
                            localIdentity = localIdentity,
                            messageIds = ids,
                            status = "READ",
                            extraEndpoints = host.resolveTrustedMdnsEndpoints(peer),
                            requireVpn = host.resolveEffectiveRequireVpn(peer),
                        )
                    if (res.isSuccess) {
                        repo.markReadReceiptsSynced(ids)
                    }
                }
        }
    }

    suspend fun sendReadReceiptForMessage(
        peerId: String,
        messageId: String,
    ) {
        withContext(Dispatchers.IO) {
            if (peerId.isBlank() || messageId.isBlank()) return@withContext
            val repo = chatRepository
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
            if (peer == null) {
                repo?.markReadReceiptPending(listOf(messageId))
                return@withContext
            }
            val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val res =
                p2pClient.sendReadReceipt(
                    peer = peer,
                    localIdentity = localIdentity,
                    messageIds = listOf(messageId),
                    status = "READ",
                    extraEndpoints = host.resolveTrustedMdnsEndpoints(peer),
                    requireVpn = host.resolveEffectiveRequireVpn(peer),
                )
            if (res.isSuccess) {
                repo?.markReadReceiptsSynced(listOf(messageId))
            } else {
                repo?.markReadReceiptPending(listOf(messageId))
            }
        }
    }

    suspend fun syncPendingReadReceipts(targetPeerId: String? = null) {
        withContext(Dispatchers.IO) {
            val repo = chatRepository ?: return@withContext
            val pending =
                if (targetPeerId.isNullOrBlank()) {
                    repo.getPendingReadReceiptMessages()
                } else {
                    repo.getPendingReadReceiptMessagesForPeer(targetPeerId)
                }.filter { ChatTransferState.isMediaTransferComplete(it) }
            if (pending.isEmpty()) return@withContext
            val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            pending
                .groupBy { it.targetPeerId }
                .forEach { (peerId, messages) ->
                    val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
                    val ids = messages.map { it.id }
                    val res =
                        p2pClient.sendReadReceipt(
                            peer = peer,
                            localIdentity = localIdentity,
                            messageIds = ids,
                            status = "READ",
                            extraEndpoints = host.resolveTrustedMdnsEndpoints(peer),
                            requireVpn = host.resolveEffectiveRequireVpn(peer),
                        )
                    if (res.isSuccess) {
                        repo.markReadReceiptsSynced(ids)
                    }
                }
        }
    }

    suspend fun sendReplyFromNotification(
        chatId: String,
        chatTitle: String,
        peerId: String,
        body: String,
    ): ChatMessageEntity? {
        val trimmed = body.trim()
        if (trimmed.isBlank()) return null
        sendReadReceiptsForChat(chatId)
        val resolvedPeer = resolvePeerForNotificationReply(chatId, chatTitle, peerId)
        val resolvedPeerId = resolvedPeer?.peerId ?: peerId
        val message =
            if (resolvedPeerId.isBlank()) {
                null
            } else {
                val resolvedTitle =
                    chatTitle.ifBlank {
                        resolvedPeer?.name?.ifBlank { resolvedPeer.deviceName } ?: chatId
                    }
                val draft =
                    ChatMessageEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        chatId = chatId,
                        chatTitle = resolvedTitle,
                        sender = "You",
                        body = trimmed,
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        sourceType = "P2P",
                        direction = ChatDirection.OUTGOING,
                        isRead = true,
                        timestamp = host.nowMs(),
                        targetPeerId = resolvedPeerId,
                        deliveryStatus = ChatDeliveryStatus.PENDING,
                    )
                val prepared = prepareMessageForQueue(draft)
                val repo = chatRepository
                if (repo != null && repo.saveMessageIfAbsent(prepared)) {
                    ChatNotificationHelper.publishConversationShortcut(appContext, chatId, resolvedTitle, resolvedPeerId)
                    syncPendingChatMessages(targetPeerId = prepared.targetPeerId, ignoreBackoff = true)
                }
                repo?.getMessageById(prepared.id) ?: prepared
            }
        return message
    }

    suspend fun resolvePeerForNotificationReply(
        chatId: String,
        chatTitle: String,
        peerId: String,
    ): P2pPeerConfig? =
        peerId
            .takeIf { it.isNotBlank() }
            ?.let { P2pIdentityStore.findPeerByPeerId(credentialRepository, it) }
            ?: run {
                val normalizedChat = ChatNotificationHelper.normalizeChatKey(chatId)
                val normalizedTitle = ChatNotificationHelper.normalizeChatKey(chatTitle)
                P2pIdentityStore.getAllPeers(credentialRepository).firstOrNull { peer ->
                    val keys =
                        listOf(peer.name, peer.deviceName, peer.peerId)
                            .filter { it.isNotBlank() }
                            .map(ChatNotificationHelper::normalizeChatKey)
                    normalizedChat in keys || (normalizedTitle.isNotBlank() && normalizedTitle in keys)
                }
            }
}
