package dev.zophop.feature.chat.transfer

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRichLimits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveTransferSummary(
    val transferId: String,
    val messageId: String,
    val peerId: String,
    val fileName: String,
    val isSender: Boolean,
    val status: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
)

@Singleton
@Suppress("TooManyFunctions")
class FileTransferCoordinator
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val bridge: FileTransferBridge,
    ) {
        private val appContext = context.applicationContext ?: context
        private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

        private val sessions = ConcurrentHashMap<String, SessionHolder>()
        private val messageIdToTransferId = ConcurrentHashMap<String, String>()
        private val pendingInboundOffers = ConcurrentHashMap<String, TransferSignalPacket>()
        private val pendingEarlyCandidates = ConcurrentHashMap<String, CopyOnWriteArrayList<BufferedIceCandidate>>()

        private val _activeTransfers = MutableStateFlow<Map<String, ActiveTransferSummary>>(emptyMap())
        val activeTransfers: StateFlow<Map<String, ActiveTransferSummary>> = _activeTransfers.asStateFlow()

        private data class BufferedIceCandidate(
            val sdpMid: String,
            val sdpMLineIndex: Int,
            val candidate: String,
        )

        private sealed interface EngineEvent {
            val generation: Long

            data class ChannelOpen(
                override val generation: Long,
                val transport: TransferChannelTransport,
            ) : EngineEvent

            data class ConnectionLost(
                override val generation: Long,
                val reason: String,
            ) : EngineEvent
        }

        private class SessionHolder(
            val transferId: String,
            @Volatile var messageId: String,
            val mediaId: String,
            val peerId: String,
            val fileName: String,
            val mimeType: String,
            val messageType: String,
            val caption: String,
            val sizeBytes: Long,
            val sha256: String,
            val isSender: Boolean,
        ) {
            @Volatile
            var job: Job? = null

            @Volatile
            var currentEngine: WebRtcFileTransferEngine? = null

            @Volatile
            var blockReader: ChunkedFileIOManager.BlockReader? = null

            @Volatile
            var blockWriter: ChunkedFileIOManager.ResumableBlockWriter? = null

            val engineLock = Any()

            @Volatile
            var engineGeneration: Long = 0L

            val engineEvents = Channel<EngineEvent>(capacity = Channel.UNLIMITED)

            @Volatile
            var remoteAlreadyComplete = CompletableDeferred<Boolean>()

            @Volatile
            var pausedOrCancelledByUser = false

            @Volatile
            var completed = false

            @Volatile
            var totalBlocks: Int = 0

            val pendingCandidates = CopyOnWriteArrayList<BufferedIceCandidate>()
        }

        fun isTransferActiveForMessage(messageId: String): Boolean {
            val tid = messageIdToTransferId[messageId] ?: return false
            val session = sessions[tid] ?: return false
            return session.job?.isActive == true
        }

        @Suppress("LongParameterList")
        fun startOutgoingTransfer(
            peerId: String,
            messageId: String,
            mediaId: String,
            fileName: String,
            mimeType: String,
            messageType: String,
            caption: String,
            sizeBytes: Long,
            sha256: String,
            transferId: String = mediaId,
        ): Boolean {
            val resolvedTransferId = transferId.ifBlank { mediaId.ifBlank { messageId } }
            val existing = sessions[resolvedTransferId]
            if (existing != null && existing.job?.isActive == true) {
                return false
            }

            val holder =
                SessionHolder(
                    transferId = resolvedTransferId,
                    messageId = messageId,
                    mediaId = mediaId,
                    peerId = peerId,
                    fileName = fileName,
                    mimeType = mimeType,
                    messageType = messageType,
                    caption = caption,
                    sizeBytes = sizeBytes,
                    sha256 = sha256,
                    isSender = true,
                )
            sessions[resolvedTransferId] = holder
            messageIdToTransferId[messageId] = resolvedTransferId

            publishSummary(
                holder = holder,
                status = "NEGOTIATING",
                bytesTransferred = 0L,
                bytesPerSecond = 0L,
            )
            WebRtcFileTransferService.startForTransfers(appContext)

            holder.job =
                scope.launch {
                    runOutgoingLoop(holder)
                }
            return true
        }

        private data class AttemptStepResult(
            val finished: Boolean = false,
            val exhausted: Boolean = false,
            val resetAttempt: Boolean = false,
            val reason: String = "",
        )

        private fun shouldContinueTransfer(
            holder: SessionHolder,
            finished: Boolean,
            exhausted: Boolean,
        ): Boolean {
            val stopped = finished || exhausted || holder.pausedOrCancelledByUser
            return !stopped && scope.isActive
        }

        private suspend fun runOutgoingLoop(holder: SessionHolder) {
            val reader = ChunkedFileIOManager.openBlockReader(appContext, holder.mediaId, holder.sizeBytes)
            if (reader == null) {
                bridge.updateTransferState(
                    TransferUiStateUpdate(
                        messageId = holder.messageId,
                        mediaId = holder.mediaId,
                        transferId = holder.transferId,
                        status = "FAILED",
                        isSender = true,
                        totalBytes = holder.sizeBytes,
                        reason = "Local attachment no longer available",
                    ),
                )
                cleanupSession(holder, removeMessageMapping = true)
                return
            }
            holder.blockReader = reader

            try {
                executeOutgoingRetries(holder, reader)
            } catch (_: CancellationException) {
                // Handled by pause/cancel
            } finally {
                releaseCurrentEngine(holder)
                runCatching { reader.close() }
                holder.blockReader = null
                cleanupSession(holder, removeMessageMapping = holder.completed)
            }
        }

        private suspend fun executeOutgoingRetries(
            holder: SessionHolder,
            reader: ChunkedFileIOManager.BlockReader,
        ) {
            var attempt = 0
            var lastHealthyMs = System.currentTimeMillis()
            var finished = false
            var exhausted = false
            var exhaustionReason = "Peer connection lost"

            bridge.updateTransferState(
                TransferUiStateUpdate(
                    messageId = holder.messageId,
                    mediaId = holder.mediaId,
                    transferId = holder.transferId,
                    status = "NEGOTIATING",
                    isSender = true,
                    totalBytes = reader.totalPlainBytes,
                    totalBlocks = reader.totalBlocks,
                ),
            )

            while (shouldContinueTransfer(holder, finished, exhausted)) {
                val step =
                    executeOutgoingAttempt(
                        holder = holder,
                        reader = reader,
                        attempt = attempt,
                        lastHealthyMs = lastHealthyMs,
                        onHealthy = { lastHealthyMs = System.currentTimeMillis() },
                    )
                finished = step.finished
                exhausted = step.exhausted
                if (step.reason.isNotBlank()) exhaustionReason = step.reason
                if (shouldContinueTransfer(holder, finished, exhausted)) {
                    publishSummary(holder, "RECONNECTING", 0L, 0L)
                    delay(BACKOFF_DELAYS_MS[minOf(attempt, BACKOFF_DELAYS_MS.lastIndex)])
                    attempt = if (step.resetAttempt) 0 else attempt + 1
                }
            }

            if (!finished && !holder.pausedOrCancelledByUser) {
                bridge.onP2pTransferExhausted(holder.messageId, holder.peerId, exhaustionReason)
            }
        }

        private suspend fun executeOutgoingAttempt(
            holder: SessionHolder,
            reader: ChunkedFileIOManager.BlockReader,
            attempt: Int,
            lastHealthyMs: Long,
            onHealthy: () -> Unit,
        ): AttemptStepResult {
            val offerInit =
                TransferSignalPacket(
                    transferId = holder.transferId,
                    mediaId = holder.mediaId,
                    messageId = holder.messageId,
                    kind = TransferSignalKind.OFFER_INIT,
                    fileName = holder.fileName,
                    mimeType = holder.mimeType,
                    messageType = holder.messageType,
                    caption = holder.caption,
                    sizeBytes = reader.totalPlainBytes,
                    sha256 = holder.sha256,
                )
            val signalRes = bridge.sendTransferSignal(holder.peerId, offerInit)
            if (signalRes.isFailure) {
                val err = signalRes.exceptionOrNull()?.message ?: "Peer unreachable"
                val elapsed = System.currentTimeMillis() - lastHealthyMs
                val immediateFail = elapsed >= MAX_RETRY_BUDGET_MS || (attempt == 0 && !bridge.isPeerReachableForP2p(holder.peerId))
                return AttemptStepResult(exhausted = immediateFail, reason = err)
            }

            val setup =
                synchronized(holder.engineLock) {
                    val liveEngine = holder.currentEngine
                    val canRestart = attempt > 0 && liveEngine != null && liveEngine.canRestartIce()
                    if (canRestart) {
                        SenderEngineSetup(liveEngine, holder.engineGeneration, true)
                    } else {
                        liveEngine?.release()
                        val gen = ++holder.engineGeneration
                        val created = createSenderEngine(holder, gen)
                        holder.currentEngine = created
                        SenderEngineSetup(created, gen, false)
                    }
                }
            setup.engine.startOffer(isIceRestart = setup.isIceRestart)

            val connectResult = awaitSenderConnect(holder, setup.generation)
            return when {
                connectResult.alreadyComplete -> {
                    markOutgoingCompleted(holder, reader)
                    AttemptStepResult(finished = true)
                }
                connectResult.transport != null ->
                    streamOutgoingOnTransport(
                        holder = holder,
                        reader = reader,
                        transport = connectResult.transport,
                        lastHealthyMs = lastHealthyMs,
                        onHealthy = onHealthy,
                    )
                else -> {
                    if (attempt >= 1 || !(holder.currentEngine?.canRestartIce() == true)) {
                        releaseCurrentEngine(holder)
                    }
                    val elapsed = System.currentTimeMillis() - lastHealthyMs
                    AttemptStepResult(
                        exhausted = elapsed >= MAX_RETRY_BUDGET_MS,
                        reason = connectResult.failureReason,
                    )
                }
            }
        }

        private suspend fun markOutgoingCompleted(
            holder: SessionHolder,
            reader: ChunkedFileIOManager.BlockReader,
        ) {
            holder.completed = true
            bridge.updateTransferState(
                TransferUiStateUpdate(
                    messageId = holder.messageId,
                    mediaId = holder.mediaId,
                    transferId = holder.transferId,
                    status = "COMPLETED",
                    isSender = true,
                    bytesTransferred = reader.totalPlainBytes,
                    totalBytes = reader.totalPlainBytes,
                    completedBlocks = reader.totalBlocks,
                    totalBlocks = reader.totalBlocks,
                ),
            )
        }

        private suspend fun streamOutgoingOnTransport(
            holder: SessionHolder,
            reader: ChunkedFileIOManager.BlockReader,
            transport: TransferChannelTransport,
            lastHealthyMs: Long,
            onHealthy: () -> Unit,
        ): AttemptStepResult {
            onHealthy()
            var sawProgress = false
            var currentHealthyMs = lastHealthyMs
            bridge.updateTransferState(
                TransferUiStateUpdate(
                    messageId = holder.messageId,
                    mediaId = holder.mediaId,
                    transferId = holder.transferId,
                    status = "TRANSFERRING",
                    isSender = true,
                    totalBytes = reader.totalPlainBytes,
                    totalBlocks = reader.totalBlocks,
                ),
            )
            val sessionOutcome =
                TransferSessionRunner.runSender(
                    transferId = holder.transferId,
                    mediaId = holder.mediaId,
                    expectedSha256 = holder.sha256,
                    blockReader = reader,
                    transport = transport,
                ) { progress ->
                    if (holder.completed || holder.pausedOrCancelledByUser) return@runSender
                    sawProgress = true
                    currentHealthyMs = System.currentTimeMillis()
                    onHealthy()
                    publishSummary(
                        holder = holder,
                        status = "TRANSFERRING",
                        bytesTransferred = progress.bytesTransferred,
                        bytesPerSecond = progress.bytesPerSecond,
                    )
                    bridge.updateTransferState(
                        TransferUiStateUpdate(
                            messageId = holder.messageId,
                            mediaId = holder.mediaId,
                            transferId = holder.transferId,
                            status = "TRANSFERRING",
                            isSender = true,
                            bytesTransferred = progress.bytesTransferred,
                            totalBytes = progress.totalBytes,
                            completedBlocks = progress.completedBlocks,
                            totalBlocks = progress.totalBlocks,
                        ),
                    )
                }
            return handleOutgoingSessionOutcome(holder, reader, sessionOutcome, currentHealthyMs, sawProgress)
        }

        private suspend fun handleOutgoingSessionOutcome(
            holder: SessionHolder,
            reader: ChunkedFileIOManager.BlockReader,
            sessionOutcome: TransferSessionOutcome,
            currentHealthyMs: Long,
            sawProgress: Boolean,
        ): AttemptStepResult =
            when (sessionOutcome) {
                TransferSessionOutcome.Completed -> {
                    markOutgoingCompleted(holder, reader)
                    AttemptStepResult(finished = true)
                }
                is TransferSessionOutcome.Cancelled -> {
                    if (!holder.pausedOrCancelledByUser) {
                        bridge.updateTransferState(
                            TransferUiStateUpdate(
                                messageId = holder.messageId,
                                mediaId = holder.mediaId,
                                transferId = holder.transferId,
                                status = "CANCELLED",
                                isSender = true,
                                totalBytes = reader.totalPlainBytes,
                                reason = sessionOutcome.reason,
                            ),
                        )
                    }
                    AttemptStepResult(finished = true)
                }
                is TransferSessionOutcome.Failed -> {
                    bridge.updateTransferState(
                        TransferUiStateUpdate(
                            messageId = holder.messageId,
                            mediaId = holder.mediaId,
                            transferId = holder.transferId,
                            status = "FAILED",
                            isSender = true,
                            totalBytes = reader.totalPlainBytes,
                            reason = sessionOutcome.reason,
                        ),
                    )
                    AttemptStepResult(finished = true)
                }
                is TransferSessionOutcome.ReconnectNeeded -> {
                    releaseCurrentEngine(holder)
                    val elapsed = System.currentTimeMillis() - currentHealthyMs
                    AttemptStepResult(
                        exhausted = elapsed >= MAX_RETRY_BUDGET_MS,
                        resetAttempt = sawProgress,
                        reason = sessionOutcome.reason,
                    )
                }
            }

        private data class SenderEngineSetup(
            val engine: WebRtcFileTransferEngine,
            val generation: Long,
            val isIceRestart: Boolean,
        )

        private data class PollOutcome(
            val outcome: ConnectAwaitOutcome?,
        )

        private data class ConnectAwaitOutcome(
            val transport: TransferChannelTransport? = null,
            val alreadyComplete: Boolean = false,
            val failureReason: String = "",
        )

        private suspend fun awaitSenderConnect(
            holder: SessionHolder,
            targetGen: Long,
        ): ConnectAwaitOutcome {
            val deadlineMs = System.currentTimeMillis() + CONNECT_TIMEOUT_MS
            var outcome: ConnectAwaitOutcome? = null
            while (outcome == null) {
                val remainingMs = deadlineMs - System.currentTimeMillis()
                if (remainingMs <= 0L) {
                    outcome = ConnectAwaitOutcome(failureReason = "Timed out establishing DataChannel")
                } else {
                    val polled =
                        withTimeoutOrNull(remainingMs) {
                            select<PollOutcome> {
                                holder.remoteAlreadyComplete.onAwait {
                                    PollOutcome(ConnectAwaitOutcome(alreadyComplete = true))
                                }
                                holder.engineEvents.onReceiveCatching { result ->
                                    val ev = result.getOrNull()
                                    val next =
                                        when {
                                            ev == null -> ConnectAwaitOutcome(failureReason = "Transfer session closed")
                                            ev.generation < targetGen -> null
                                            ev is EngineEvent.ChannelOpen -> ConnectAwaitOutcome(transport = ev.transport)
                                            ev is EngineEvent.ConnectionLost -> ConnectAwaitOutcome(failureReason = ev.reason)
                                            else -> null
                                        }
                                    PollOutcome(next)
                                }
                            }
                        }
                    outcome = polled?.outcome
                        ?: if (polled == null) {
                            ConnectAwaitOutcome(failureReason = "Timed out establishing DataChannel")
                        } else {
                            null
                        }
                }
            }
            return outcome
        }

        private fun createSenderEngine(
            holder: SessionHolder,
            generation: Long,
        ): WebRtcFileTransferEngine =
            WebRtcFileTransferEngine(
                context = appContext,
                isSender = true,
                iceConfig = bridge.getIceConfig(),
                listener =
                    object : WebRtcEngineListener {
                        override fun onOfferCreated(
                            sdp: String,
                            isIceRestart: Boolean,
                        ) {
                            scope.launch {
                                bridge.sendTransferSignal(
                                    holder.peerId,
                                    TransferSignalPacket(
                                        transferId = holder.transferId,
                                        mediaId = holder.mediaId,
                                        messageId = holder.messageId,
                                        kind = if (isIceRestart) TransferSignalKind.ICE_RESTART else TransferSignalKind.OFFER_SDP,
                                        sdp = sdp,
                                    ),
                                )
                            }
                        }

                        override fun onAnswerCreated(sdp: String) = Unit

                        override fun onIceCandidate(
                            sdpMid: String,
                            sdpMLineIndex: Int,
                            candidate: String,
                        ) {
                            scope.launch {
                                bridge.sendTransferSignal(
                                    holder.peerId,
                                    TransferSignalPacket(
                                        transferId = holder.transferId,
                                        mediaId = holder.mediaId,
                                        messageId = holder.messageId,
                                        kind = TransferSignalKind.ICE_CANDIDATE,
                                        iceMid = sdpMid,
                                        iceMLineIndex = sdpMLineIndex,
                                        iceCandidate = candidate,
                                    ),
                                )
                            }
                        }

                        override fun onDataChannelOpen(transport: TransferChannelTransport) {
                            holder.engineEvents.trySend(EngineEvent.ChannelOpen(generation, transport))
                        }

                        override fun onConnectionLost(reason: String) {
                            holder.engineEvents.trySend(EngineEvent.ConnectionLost(generation, reason))
                        }
                    },
            )

        @Suppress("CyclomaticComplexMethod")
        suspend fun onInboundSignal(
            senderPeerId: String,
            senderName: String,
            packet: TransferSignalPacket,
        ) {
            when (packet.kind) {
                TransferSignalKind.OFFER_INIT -> handleInboundOfferInit(senderPeerId, senderName, packet)
                TransferSignalKind.OFFER_SDP,
                TransferSignalKind.ICE_RESTART,
                -> handleInboundOfferSdp(senderPeerId, packet)
                TransferSignalKind.ANSWER_SDP -> {
                    val holder = sessions[packet.transferId] ?: return
                    if (holder.isSender) {
                        holder.currentEngine?.receiveAnswer(packet.sdp)
                    }
                }
                TransferSignalKind.ICE_CANDIDATE -> handleInboundIceCandidate(packet)
                TransferSignalKind.ALREADY_COMPLETE -> {
                    sessions[packet.transferId]?.remoteAlreadyComplete?.complete(true)
                }
                TransferSignalKind.RESUME_REQUEST -> {
                    bridge.onResumeRequestedByPeer(senderPeerId, packet)
                }
                TransferSignalKind.PAUSE -> {
                    val holder = sessions[packet.transferId] ?: return
                    if (holder.completed) return
                    holder.pausedOrCancelledByUser = true
                    holder.blockWriter?.flushState()
                    releaseCurrentEngine(holder)
                    holder.job?.cancel()
                    bridge.updateTransferState(
                        TransferUiStateUpdate(
                            messageId = holder.messageId,
                            mediaId = holder.mediaId,
                            transferId = holder.transferId,
                            status = "PAUSED",
                            isSender = holder.isSender,
                            totalBytes = holder.sizeBytes,
                            reason = packet.reason.ifBlank { "Paused by peer" },
                            userPaused = true,
                        ),
                    )
                    cleanupSession(holder, removeMessageMapping = false)
                }
                TransferSignalKind.CANCEL -> {
                    pendingInboundOffers.remove(packet.transferId)
                    pendingEarlyCandidates.remove(packet.transferId)
                    val holder = sessions[packet.transferId]
                    if (holder == null) {
                        bridge.onPeerCancelledInactiveTransfer(senderPeerId, packet)
                        return
                    }
                    if (holder.completed) return
                    holder.pausedOrCancelledByUser = true
                    releaseCurrentEngine(holder)
                    runCatching { holder.blockWriter?.close() }
                    holder.blockWriter = null
                    if (!holder.isSender && !holder.completed) {
                        ChatMediaStore.deleteMedia(appContext, holder.mediaId)
                    }
                    holder.job?.cancel()
                    bridge.updateTransferState(
                        TransferUiStateUpdate(
                            messageId = holder.messageId,
                            mediaId = holder.mediaId,
                            transferId = holder.transferId,
                            status = "CANCELLED",
                            isSender = holder.isSender,
                            totalBytes = holder.sizeBytes,
                            reason = packet.reason.ifBlank { "Cancelled by peer" },
                        ),
                    )
                    cleanupSession(holder, removeMessageMapping = true)
                }
            }
        }

        private fun handleInboundIceCandidate(packet: TransferSignalPacket) {
            val holder = sessions[packet.transferId]
            if (holder == null) {
                pendingEarlyCandidates
                    .computeIfAbsent(packet.transferId) { CopyOnWriteArrayList() }
                    .add(BufferedIceCandidate(packet.iceMid, packet.iceMLineIndex, packet.iceCandidate))
                return
            }
            synchronized(holder.engineLock) {
                val engine = holder.currentEngine
                if (engine != null) {
                    engine.addRemoteIceCandidate(packet.iceMid, packet.iceMLineIndex, packet.iceCandidate)
                } else {
                    holder.pendingCandidates.add(
                        BufferedIceCandidate(packet.iceMid, packet.iceMLineIndex, packet.iceCandidate),
                    )
                }
            }
        }

        private suspend fun handleInboundOfferInit(
            senderPeerId: String,
            senderName: String,
            packet: TransferSignalPacket,
        ) {
            if (bridge.hasCompletedMedia(packet.mediaId, packet.sha256)) {
                pendingInboundOffers.remove(packet.transferId)
                pendingEarlyCandidates.remove(packet.transferId)
                val msgId = bridge.ensureInboundMessageRecord(senderPeerId, senderName, packet)
                bridge.updateTransferState(
                    TransferUiStateUpdate(
                        messageId = msgId,
                        mediaId = packet.mediaId,
                        transferId = packet.transferId,
                        status = "COMPLETED",
                        isSender = false,
                        bytesTransferred = packet.sizeBytes,
                        totalBytes = packet.sizeBytes,
                    ),
                )
                bridge.sendTransferSignal(
                    senderPeerId,
                    TransferSignalPacket(
                        transferId = packet.transferId,
                        mediaId = packet.mediaId,
                        messageId = packet.messageId,
                        kind = TransferSignalKind.ALREADY_COMPLETE,
                    ),
                )
                return
            }

            val msgId = bridge.ensureInboundMessageRecord(senderPeerId, senderName, packet)
            val existing = sessions[packet.transferId]
            if (existing != null && existing.job?.isActive == true && !existing.isSender) {
                existing.messageId = msgId
                existing.pausedOrCancelledByUser = false
                bridge.updateTransferState(
                    TransferUiStateUpdate(
                        messageId = msgId,
                        mediaId = existing.mediaId,
                        transferId = existing.transferId,
                        status = "NEGOTIATING",
                        isSender = false,
                        totalBytes = existing.sizeBytes,
                    ),
                )
                return
            }

            val holder =
                SessionHolder(
                    transferId = packet.transferId,
                    messageId = msgId,
                    mediaId = packet.mediaId,
                    peerId = senderPeerId,
                    fileName = packet.fileName,
                    mimeType = packet.mimeType,
                    messageType = packet.messageType,
                    caption = packet.caption,
                    sizeBytes = packet.sizeBytes,
                    sha256 = packet.sha256,
                    isSender = false,
                )
            pendingEarlyCandidates.remove(packet.transferId)?.let { holder.pendingCandidates.addAll(it) }
            sessions[packet.transferId] = holder
            messageIdToTransferId[msgId] = packet.transferId

            publishSummary(holder, "NEGOTIATING", 0L, 0L)
            WebRtcFileTransferService.startForTransfers(appContext)
            bridge.updateTransferState(
                TransferUiStateUpdate(
                    messageId = msgId,
                    mediaId = packet.mediaId,
                    transferId = packet.transferId,
                    status = "NEGOTIATING",
                    isSender = false,
                    totalBytes = packet.sizeBytes,
                ),
            )

            pendingInboundOffers.remove(packet.transferId)?.let { bufferedOffer ->
                handleInboundOfferSdp(senderPeerId, bufferedOffer)
            }

            holder.job =
                scope.launch {
                    runIncomingLoop(holder)
                }
        }

        private fun handleInboundOfferSdp(
            senderPeerId: String,
            packet: TransferSignalPacket,
        ) {
            val holder = sessions[packet.transferId]
            if (holder == null) {
                pendingInboundOffers[packet.transferId] = packet
                return
            }
            if (holder.isSender || holder.pausedOrCancelledByUser) return

            synchronized(holder.engineLock) {
                val liveEngine = holder.currentEngine
                val isRestartOnLiveEngine =
                    packet.kind == TransferSignalKind.ICE_RESTART &&
                        liveEngine != null &&
                        liveEngine.canRestartIce()
                val engine =
                    if (isRestartOnLiveEngine) {
                        liveEngine
                    } else {
                        liveEngine?.release()
                        val gen = ++holder.engineGeneration
                        createReceiverEngine(holder, senderPeerId, gen).also { created ->
                            holder.currentEngine = created
                            val buffered = holder.pendingCandidates.toList()
                            holder.pendingCandidates.clear()
                            buffered.forEach { cand ->
                                created.addRemoteIceCandidate(cand.sdpMid, cand.sdpMLineIndex, cand.candidate)
                            }
                        }
                    }
                engine.receiveOfferAndCreateAnswer(packet.sdp)
            }
        }

        private fun createReceiverEngine(
            holder: SessionHolder,
            senderPeerId: String,
            generation: Long,
        ): WebRtcFileTransferEngine =
            WebRtcFileTransferEngine(
                context = appContext,
                isSender = false,
                iceConfig = bridge.getIceConfig(),
                listener =
                    object : WebRtcEngineListener {
                        override fun onOfferCreated(
                            sdp: String,
                            isIceRestart: Boolean,
                        ) = Unit

                        override fun onAnswerCreated(sdp: String) {
                            scope.launch {
                                bridge.sendTransferSignal(
                                    senderPeerId,
                                    TransferSignalPacket(
                                        transferId = holder.transferId,
                                        mediaId = holder.mediaId,
                                        messageId = holder.messageId,
                                        kind = TransferSignalKind.ANSWER_SDP,
                                        sdp = sdp,
                                    ),
                                )
                            }
                        }

                        override fun onIceCandidate(
                            sdpMid: String,
                            sdpMLineIndex: Int,
                            candidate: String,
                        ) {
                            scope.launch {
                                bridge.sendTransferSignal(
                                    senderPeerId,
                                    TransferSignalPacket(
                                        transferId = holder.transferId,
                                        mediaId = holder.mediaId,
                                        messageId = holder.messageId,
                                        kind = TransferSignalKind.ICE_CANDIDATE,
                                        iceMid = sdpMid,
                                        iceMLineIndex = sdpMLineIndex,
                                        iceCandidate = candidate,
                                    ),
                                )
                            }
                        }

                        override fun onDataChannelOpen(transport: TransferChannelTransport) {
                            holder.engineEvents.trySend(EngineEvent.ChannelOpen(generation, transport))
                        }

                        override fun onConnectionLost(reason: String) {
                            holder.engineEvents.trySend(EngineEvent.ConnectionLost(generation, reason))
                        }
                    },
            )

        private suspend fun runIncomingLoop(holder: SessionHolder) {
            var finished = false
            var exhausted = false
            var lastHealthyMs = System.currentTimeMillis()
            var lastFailureReason = "Connection lost"

            try {
                while (shouldContinueTransfer(holder, finished, exhausted)) {
                    val step =
                        executeIncomingAttempt(
                            holder = holder,
                            lastHealthyMs = lastHealthyMs,
                            onHealthy = { lastHealthyMs = System.currentTimeMillis() },
                        )
                    finished = step.finished
                    exhausted = step.exhausted
                    if (step.reason.isNotBlank()) lastFailureReason = step.reason
                    if (shouldContinueTransfer(holder, finished, exhausted)) {
                        publishSummary(holder, "RECONNECTING", 0L, 0L)
                    }
                }

                if (!finished && !holder.pausedOrCancelledByUser) {
                    holder.blockWriter?.flushState()
                    bridge.updateTransferState(
                        TransferUiStateUpdate(
                            messageId = holder.messageId,
                            mediaId = holder.mediaId,
                            transferId = holder.transferId,
                            status = "PAUSED",
                            isSender = false,
                            totalBytes = holder.sizeBytes,
                            reason = lastFailureReason,
                        ),
                    )
                }
            } catch (_: CancellationException) {
                // Handled by pause/cancel
            } finally {
                releaseCurrentEngine(holder)
                runCatching { holder.blockWriter?.close() }
                holder.blockWriter = null
                cleanupSession(holder, removeMessageMapping = holder.completed)
            }
        }

        private suspend fun awaitReceiverTransport(holder: SessionHolder): Pair<TransferChannelTransport?, String> {
            val deadlineMs = System.currentTimeMillis() + RECEIVER_IDLE_TIMEOUT_MS
            var resolved: Pair<TransferChannelTransport?, String>? = null
            while (resolved == null) {
                val remainingMs = deadlineMs - System.currentTimeMillis()
                if (remainingMs <= 0L) {
                    resolved = null to "Timed out waiting for peer"
                } else {
                    val result = withTimeoutOrNull(remainingMs) { holder.engineEvents.receiveCatching() }
                    val ev = result?.getOrNull()
                    resolved =
                        when {
                            result == null -> null to "Timed out waiting for peer"
                            ev == null -> null to "Transfer session closed"
                            ev.generation < holder.engineGeneration -> null
                            ev is EngineEvent.ChannelOpen -> ev.transport to ""
                            ev is EngineEvent.ConnectionLost -> null to ev.reason
                            else -> null
                        }
                }
            }
            return resolved
        }

        private suspend fun executeIncomingAttempt(
            holder: SessionHolder,
            lastHealthyMs: Long,
            onHealthy: () -> Unit,
        ): AttemptStepResult {
            val connectOutcome = awaitReceiverTransport(holder)
            val transport = connectOutcome.first
            if (transport == null) {
                val reason = connectOutcome.second.ifBlank { "Timed out waiting for peer" }
                releaseCurrentEngine(holder)
                val elapsed = System.currentTimeMillis() - lastHealthyMs
                return AttemptStepResult(exhausted = elapsed >= MAX_RETRY_BUDGET_MS, reason = reason)
            }

            onHealthy()
            var currentHealthyMs = lastHealthyMs
            bridge.updateTransferState(
                TransferUiStateUpdate(
                    messageId = holder.messageId,
                    mediaId = holder.mediaId,
                    transferId = holder.transferId,
                    status = "DOWNLOADING",
                    isSender = false,
                    totalBytes = holder.sizeBytes,
                ),
            )

            val outcome =
                TransferSessionRunner.runReceiver(
                    expectedTransferId = holder.transferId,
                    alreadyCompleteCheck = { hello ->
                        bridge.hasCompletedMedia(hello.mediaId, hello.expectedSha256)
                    },
                    writerProvider = { hello ->
                        holder.blockWriter ?: ChunkedFileIOManager.openResumableWriter(
                            context = appContext,
                            transferId = hello.transferId,
                            mediaId = hello.mediaId,
                            totalPlainBytes = hello.totalBytes,
                            expectedFileSha256 = hello.expectedSha256,
                            blockPlainSize = hello.blockSize.takeIf { it > 0 } ?: ChatRichLimits.WEBRTC_BLOCK_SIZE_BYTES,
                        )?.also { holder.blockWriter = it }
                    },
                    targetEncryptedFileProvider = { mediaId ->
                        ChatMediaStore.getMediaFile(appContext, mediaId)
                    },
                    transport = transport,
                ) { progress ->
                    if (holder.completed || holder.pausedOrCancelledByUser) return@runReceiver
                    currentHealthyMs = System.currentTimeMillis()
                    onHealthy()
                    if (progress.totalBlocks > 0) {
                        holder.totalBlocks = progress.totalBlocks
                    }
                    publishSummary(
                        holder = holder,
                        status = "DOWNLOADING",
                        bytesTransferred = progress.bytesTransferred,
                        bytesPerSecond = progress.bytesPerSecond,
                    )
                    bridge.updateTransferState(
                        TransferUiStateUpdate(
                            messageId = holder.messageId,
                            mediaId = holder.mediaId,
                            transferId = holder.transferId,
                            status = "DOWNLOADING",
                            isSender = false,
                            bytesTransferred = progress.bytesTransferred,
                            totalBytes = progress.totalBytes,
                            completedBlocks = progress.completedBlocks,
                            totalBlocks = progress.totalBlocks,
                        ),
                    )
                }

            return handleIncomingSessionOutcome(holder, outcome, currentHealthyMs)
        }

        private suspend fun handleIncomingSessionOutcome(
            holder: SessionHolder,
            outcome: TransferSessionOutcome,
            currentHealthyMs: Long,
        ): AttemptStepResult =
            when (outcome) {
                TransferSessionOutcome.Completed -> {
                    holder.completed = true
                    val blocks = holder.totalBlocks
                    bridge.updateTransferState(
                        TransferUiStateUpdate(
                            messageId = holder.messageId,
                            mediaId = holder.mediaId,
                            transferId = holder.transferId,
                            status = "COMPLETED",
                            isSender = false,
                            bytesTransferred = holder.sizeBytes,
                            totalBytes = holder.sizeBytes,
                            completedBlocks = blocks,
                            totalBlocks = blocks,
                        ),
                    )
                    AttemptStepResult(finished = true)
                }
                is TransferSessionOutcome.Cancelled -> {
                    if (!holder.pausedOrCancelledByUser) {
                        ChatMediaStore.deleteMedia(appContext, holder.mediaId)
                        bridge.updateTransferState(
                            TransferUiStateUpdate(
                                messageId = holder.messageId,
                                mediaId = holder.mediaId,
                                transferId = holder.transferId,
                                status = "CANCELLED",
                                isSender = false,
                                totalBytes = holder.sizeBytes,
                                reason = outcome.reason,
                            ),
                        )
                    }
                    AttemptStepResult(finished = true)
                }
                is TransferSessionOutcome.Failed -> {
                    ChatMediaStore.deleteMedia(appContext, holder.mediaId)
                    runCatching {
                        bridge.sendTransferSignal(
                            holder.peerId,
                            TransferSignalPacket(
                                transferId = holder.transferId,
                                mediaId = holder.mediaId,
                                messageId = holder.messageId,
                                kind = TransferSignalKind.CANCEL,
                                reason = outcome.reason,
                            ),
                        )
                    }
                    bridge.updateTransferState(
                        TransferUiStateUpdate(
                            messageId = holder.messageId,
                            mediaId = holder.mediaId,
                            transferId = holder.transferId,
                            status = "FAILED",
                            isSender = false,
                            totalBytes = holder.sizeBytes,
                            reason = outcome.reason,
                        ),
                    )
                    AttemptStepResult(finished = true)
                }
                is TransferSessionOutcome.ReconnectNeeded -> {
                    releaseCurrentEngine(holder)
                    holder.blockWriter?.flushState()
                    val elapsed = System.currentTimeMillis() - currentHealthyMs
                    AttemptStepResult(
                        exhausted = elapsed >= MAX_RETRY_BUDGET_MS,
                        reason = outcome.reason,
                    )
                }
            }

        fun pauseTransfer(transferId: String) {
            val holder = sessions[transferId] ?: return
            holder.pausedOrCancelledByUser = true
            holder.blockWriter?.flushState()
            releaseCurrentEngine(holder)
            holder.job?.cancel()
            scope.launch {
                runCatching {
                    bridge.sendTransferSignal(
                        holder.peerId,
                        TransferSignalPacket(
                            transferId = holder.transferId,
                            mediaId = holder.mediaId,
                            messageId = holder.messageId,
                            kind = TransferSignalKind.PAUSE,
                            reason = "Paused by user",
                        ),
                    )
                }
                bridge.updateTransferState(
                    TransferUiStateUpdate(
                        messageId = holder.messageId,
                        mediaId = holder.mediaId,
                        transferId = holder.transferId,
                        status = "PAUSED",
                        isSender = holder.isSender,
                        totalBytes = holder.sizeBytes,
                        reason = "Paused • Tap to resume",
                        userPaused = true,
                    ),
                )
            }
            cleanupSession(holder, removeMessageMapping = false)
        }

        suspend fun requestResumeFromPeer(
            peerId: String,
            transferId: String,
            mediaId: String,
            messageId: String,
        ): Result<String> =
            bridge.sendTransferSignal(
                peerId,
                TransferSignalPacket(
                    transferId = transferId.ifBlank { mediaId.ifBlank { messageId } },
                    mediaId = mediaId,
                    messageId = messageId,
                    kind = TransferSignalKind.RESUME_REQUEST,
                    reason = "Resume requested by receiver",
                ),
            )

        fun cancelTransfer(transferId: String) {
            val holder = sessions[transferId] ?: return
            if (holder.completed) return
            holder.pausedOrCancelledByUser = true
            releaseCurrentEngine(holder)
            runCatching { holder.blockWriter?.close() }
            holder.blockWriter = null
            if (!holder.isSender && !holder.completed) {
                ChatMediaStore.deleteMedia(appContext, holder.mediaId)
            }
            holder.job?.cancel()
            scope.launch {
                runCatching {
                    bridge.sendTransferSignal(
                        holder.peerId,
                        TransferSignalPacket(
                            transferId = holder.transferId,
                            mediaId = holder.mediaId,
                            messageId = holder.messageId,
                            kind = TransferSignalKind.CANCEL,
                            reason = "Cancelled by user",
                        ),
                    )
                }
                bridge.updateTransferState(
                    TransferUiStateUpdate(
                        messageId = holder.messageId,
                        mediaId = holder.mediaId,
                        transferId = holder.transferId,
                        status = "CANCELLED",
                        isSender = holder.isSender,
                        totalBytes = holder.sizeBytes,
                        reason = if (holder.isSender) "Transfer cancelled • Tap to retry" else "Transfer cancelled",
                    ),
                )
            }
            cleanupSession(holder, removeMessageMapping = true)
        }

        fun pauseByMessageId(messageId: String): Boolean {
            val tid = messageIdToTransferId[messageId] ?: return false
            if (!sessions.containsKey(tid)) return false
            pauseTransfer(tid)
            return true
        }

        fun cancelByMessageId(messageId: String): Boolean {
            val tid = messageIdToTransferId[messageId] ?: return false
            if (!sessions.containsKey(tid)) return false
            cancelTransfer(tid)
            return true
        }

        suspend fun sendCancelSignal(
            peerId: String,
            transferId: String,
            mediaId: String,
            messageId: String,
            reason: String = "Cancelled by user",
        ): Result<String> =
            bridge.sendTransferSignal(
                peerId,
                TransferSignalPacket(
                    transferId = transferId.ifBlank { mediaId.ifBlank { messageId } },
                    mediaId = mediaId,
                    messageId = messageId,
                    kind = TransferSignalKind.CANCEL,
                    reason = reason,
                ),
            )

        fun pauseAllActive(reason: String = "Background time limit reached") {
            val ids = sessions.keys.toList()
            ids.forEach { tid ->
                val holder = sessions[tid] ?: return@forEach
                holder.pausedOrCancelledByUser = true
                holder.blockWriter?.flushState()
                releaseCurrentEngine(holder)
                holder.job?.cancel()
                scope.launch {
                    bridge.updateTransferState(
                        TransferUiStateUpdate(
                            messageId = holder.messageId,
                            mediaId = holder.mediaId,
                            transferId = holder.transferId,
                            status = "PAUSED",
                            isSender = holder.isSender,
                            totalBytes = holder.sizeBytes,
                            reason = reason,
                        ),
                    )
                }
                cleanupSession(holder, removeMessageMapping = false)
            }
        }

        private fun releaseCurrentEngine(holder: SessionHolder) {
            synchronized(holder.engineLock) {
                holder.currentEngine?.release()
                holder.currentEngine = null
            }
        }

        private fun publishSummary(
            holder: SessionHolder,
            status: String,
            bytesTransferred: Long,
            bytesPerSecond: Long,
        ) {
            _activeTransfers.update { current ->
                current + (
                    holder.transferId to
                        ActiveTransferSummary(
                            transferId = holder.transferId,
                            messageId = holder.messageId,
                            peerId = holder.peerId,
                            fileName = holder.fileName,
                            isSender = holder.isSender,
                            status = status,
                            bytesTransferred = bytesTransferred,
                            totalBytes = holder.sizeBytes,
                            bytesPerSecond = bytesPerSecond,
                        )
                )
            }
        }

        private fun cleanupSession(
            holder: SessionHolder,
            removeMessageMapping: Boolean,
        ) {
            pendingInboundOffers.remove(holder.transferId)
            pendingEarlyCandidates.remove(holder.transferId)
            holder.engineEvents.close()
            sessions.remove(holder.transferId, holder)
            if (removeMessageMapping) {
                messageIdToTransferId.remove(holder.messageId, holder.transferId)
            }
            _activeTransfers.update { current -> current - holder.transferId }
        }

        companion object {
            private val BACKOFF_DELAYS_MS = longArrayOf(2_000L, 4_000L, 8_000L, 16_000L)
            private const val CONNECT_TIMEOUT_MS = 20_000L
            private const val RECEIVER_IDLE_TIMEOUT_MS = 25_000L
            private const val MAX_RETRY_BUDGET_MS = 60_000L
        }
    }
