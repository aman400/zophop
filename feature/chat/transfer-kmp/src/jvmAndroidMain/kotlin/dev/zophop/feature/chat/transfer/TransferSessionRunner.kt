package dev.zophop.feature.chat.transfer

import dev.zophop.data.ChatRichLimits
import dev.zophop.data.DatabaseEncryption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import java.util.BitSet
import java.util.concurrent.ConcurrentHashMap

interface TransferChannelTransport {
    val isOpen: Boolean

    suspend fun sendBinary(frame: ByteArray): Boolean

    suspend fun awaitDrain(
        highWaterBytes: Long,
        lowWaterBytes: Long,
        timeoutMs: Long,
    ): Boolean

    fun incomingFrames(): ReceiveChannel<ByteArray>
}

data class TransferSessionProgress(
    val bytesTransferred: Long,
    val totalBytes: Long,
    val completedBlocks: Int,
    val totalBlocks: Int,
    val bytesPerSecond: Long,
)

sealed interface TransferSessionOutcome {
    data object Completed : TransferSessionOutcome

    data class ReconnectNeeded(
        val reason: String,
    ) : TransferSessionOutcome

    data class Failed(
        val reason: String,
        val isFatal: Boolean = false,
    ) : TransferSessionOutcome

    data class Cancelled(
        val reason: String,
    ) : TransferSessionOutcome
}

object TransferSessionRunner {
    const val DEFAULT_MAX_IN_FLIGHT_BLOCKS = 16
    const val DEFAULT_HIGH_WATER_BYTES = 512L * 1024L
    const val DEFAULT_LOW_WATER_BYTES = 128L * 1024L
    const val DEFAULT_STALL_TIMEOUT_MS = 15_000L
    private const val MAX_CONCURRENT_ASSEMBLING_BLOCKS = 32
    private const val PROGRESS_THROTTLE_MS = 250L

    private class BlockAccumulator(
        val expectedPlainLen: Int,
        val frameSize: Int,
    ) {
        val expectedFrameCount: Int = ((expectedPlainLen + frameSize - 1) / frameSize).coerceAtLeast(1)
        val buffer = ByteArray(expectedPlainLen)
        private val receivedFrames = BooleanArray(expectedFrameCount)
        private var receivedCount = 0

        fun acceptFrame(
            frameInBlock: Int,
            payload: ByteArray,
        ): FrameAcceptResult {
            val offset = frameInBlock * frameSize
            val expectedLen =
                if (frameInBlock in 0 until expectedFrameCount) {
                    minOf(frameSize, expectedPlainLen - offset)
                } else {
                    -1
                }
            return if (expectedLen <= 0 || payload.size != expectedLen) {
                FrameAcceptResult.INVALID
            } else {
                System.arraycopy(payload, 0, buffer, offset, expectedLen)
                if (!receivedFrames[frameInBlock]) {
                    receivedFrames[frameInBlock] = true
                    receivedCount++
                }
                if (receivedCount == expectedFrameCount) {
                    FrameAcceptResult.BLOCK_COMPLETE
                } else {
                    FrameAcceptResult.NEED_MORE
                }
            }
        }
    }

    private enum class FrameAcceptResult {
        NEED_MORE,
        BLOCK_COMPLETE,
        INVALID,
    }

    @Suppress("LongParameterList", "CyclomaticComplexMethod")
    suspend fun runSender(
        transferId: String,
        mediaId: String,
        expectedSha256: String,
        blockReader: ChunkedFileIOManager.BlockReader,
        transport: TransferChannelTransport,
        frameSize: Int = ChatRichLimits.WEBRTC_FRAME_SIZE_BYTES,
        maxInFlightBlocks: Int = DEFAULT_MAX_IN_FLIGHT_BLOCKS,
        highWaterBytes: Long = DEFAULT_HIGH_WATER_BYTES,
        lowWaterBytes: Long = DEFAULT_LOW_WATER_BYTES,
        stallTimeoutMs: Long = DEFAULT_STALL_TIMEOUT_MS,
        onProgress: suspend (TransferSessionProgress) -> Unit = {},
    ): TransferSessionOutcome =
        coroutineScope {
            val blockSize = blockReader.blockPlainSize
            val totalBytes = blockReader.totalPlainBytes
            val totalBlocks = blockReader.totalBlocks
            val helloBytes =
                TransferWireCodec.encodeHelloFrame(
                    HelloWirePayload(
                        transferId = transferId,
                        mediaId = mediaId,
                        totalBytes = totalBytes,
                        blockSize = blockSize,
                        frameSize = frameSize,
                        expectedSha256 = expectedSha256,
                    ),
                )
            if (!transport.sendBinary(helloBytes)) {
                return@coroutineScope TransferSessionOutcome.ReconnectNeeded("Failed to send HELLO frame")
            }

            val resumeOutcome = awaitResumeOrEarlyTermination(transport, stallTimeoutMs)
            if (resumeOutcome.earlyOutcome != null) {
                return@coroutineScope resumeOutcome.earlyOutcome
            }
            val resume = resumeOutcome.resumePayload
                ?: return@coroutineScope TransferSessionOutcome.ReconnectNeeded("Missing RESUME payload")

            val alreadyAcked = buildInitialAckedBitSet(totalBlocks, resume)
            val pendingBlocks = ArrayDeque<Int>()
            var completedBytes = 0L
            for (idx in 0 until totalBlocks) {
                if (alreadyAcked.get(idx)) {
                    completedBytes += DatabaseEncryption.zmedia2BlockPlainLen(idx, totalBytes, blockSize)
                } else {
                    pendingBlocks.addLast(idx)
                }
            }

            val startMs = System.currentTimeMillis()
            val startBytes = completedBytes
            onProgress(
                TransferSessionProgress(
                    bytesTransferred = completedBytes,
                    totalBytes = totalBytes,
                    completedBlocks = alreadyAcked.cardinality(),
                    totalBlocks = totalBlocks,
                    bytesPerSecond = 0L,
                ),
            )

            val inFlightHashes = ConcurrentHashMap<Int, ByteArray>()
            val retryQueue = Channel<Int>(Channel.UNLIMITED)
            val retryPendingCount = java.util.concurrent.atomic.AtomicInteger(0)
            val ackNotify = Channel<Unit>(Channel.CONFLATED)
            val terminalOutcome = CompletableDeferred<TransferSessionOutcome>()

            val ackCollectorJob =
                launch {
                    collectSenderAcks(
                        transport = transport,
                        totalBytes = totalBytes,
                        blockSize = blockSize,
                        totalBlocks = totalBlocks,
                        alreadyAcked = alreadyAcked,
                        inFlightHashes = inFlightHashes,
                        retryQueue = retryQueue,
                        retryPendingCount = retryPendingCount,
                        ackNotify = ackNotify,
                        terminalOutcome = terminalOutcome,
                        initialBytes = completedBytes,
                        startBytes = startBytes,
                        startMs = startMs,
                        onProgress = onProgress,
                    )
                }

            var finalResult: TransferSessionOutcome? = null
            try {
                val blockBuf = ByteArray(blockSize)
                while (finalResult == null && !terminalOutcome.isCompleted) {
                    val retryIdx =
                        retryQueue.tryReceive().getOrNull()?.also {
                            retryPendingCount.decrementAndGet()
                        }
                    val canEnqueue = inFlightHashes.size < maxInFlightBlocks
                    val nextBlock =
                        when {
                            retryIdx != null && canEnqueue -> retryIdx
                            retryIdx != null -> {
                                if (retryQueue.trySend(retryIdx).isSuccess) {
                                    retryPendingCount.incrementAndGet()
                                }
                                null
                            }
                            canEnqueue -> pendingBlocks.removeFirstOrNull()
                            else -> null
                        }

                    when {
                        nextBlock != null -> {
                            finalResult =
                                sendSingleBlock(
                                    blockIndex = nextBlock,
                                    blockReader = blockReader,
                                    blockBuf = blockBuf,
                                    frameSize = frameSize,
                                    transport = transport,
                                    inFlightHashes = inFlightHashes,
                                    highWaterBytes = highWaterBytes,
                                    lowWaterBytes = lowWaterBytes,
                                    stallTimeoutMs = stallTimeoutMs,
                                )
                        }
                        pendingBlocks.isEmpty() && inFlightHashes.isEmpty() && retryPendingCount.get() <= 0 -> {
                            val doneBytes =
                                TransferWireCodec.encodeDoneFrame(TransferWireCodec.hexToBytes32(expectedSha256))
                            if (!transport.sendBinary(doneBytes)) {
                                finalResult = TransferSessionOutcome.ReconnectNeeded("Failed to send DONE frame")
                            } else {
                                finalResult =
                                    withTimeoutOrNull(stallTimeoutMs) { terminalOutcome.await() }
                                        ?: TransferSessionOutcome.ReconnectNeeded("Timed out awaiting final verification ACK")
                            }
                        }
                        else -> {
                            val wokeUp = awaitAckOrTermination(ackNotify, terminalOutcome, stallTimeoutMs)
                            if (!wokeUp && !terminalOutcome.isCompleted) {
                                finalResult = TransferSessionOutcome.ReconnectNeeded("Transfer stalled awaiting block ACK")
                            }
                        }
                    }
                }
                if (finalResult == null && terminalOutcome.isCompleted) {
                    finalResult = terminalOutcome.await()
                }
            } finally {
                ackCollectorJob.cancel()
                retryQueue.close()
                ackNotify.close()
            }
            finalResult ?: TransferSessionOutcome.ReconnectNeeded("Transfer interrupted")
        }

    private data class ResumeAwaitResult(
        val resumePayload: ResumeWirePayload? = null,
        val earlyOutcome: TransferSessionOutcome? = null,
    )

    private suspend fun awaitResumeOrEarlyTermination(
        transport: TransferChannelTransport,
        stallTimeoutMs: Long,
    ): ResumeAwaitResult {
        val incoming = transport.incomingFrames()
        var result: ResumeAwaitResult? = null
        while (result == null) {
            val raw = withTimeoutOrNull(stallTimeoutMs) { incoming.receiveCatching().getOrNull() }
            result =
                if (raw == null) {
                    ResumeAwaitResult(earlyOutcome = TransferSessionOutcome.ReconnectNeeded("Timed out waiting for RESUME"))
                } else {
                    decodeResumeFrameResult(raw)
                }
        }
        return result
    }

    private fun decodeResumeFrameResult(raw: ByteArray): ResumeAwaitResult? =
        when (val frame = TransferWireCodec.decodeFrame(raw)) {
            is DecodedTransferFrame.Resume ->
                if (frame.payload.alreadyComplete) {
                    ResumeAwaitResult(earlyOutcome = TransferSessionOutcome.Completed)
                } else {
                    ResumeAwaitResult(resumePayload = frame.payload)
                }
            is DecodedTransferFrame.BlockAck ->
                if (frame.status == TransferWireCodec.ACK_FINAL_OK) {
                    ResumeAwaitResult(earlyOutcome = TransferSessionOutcome.Completed)
                } else {
                    null
                }
            is DecodedTransferFrame.Abort -> ResumeAwaitResult(earlyOutcome = TransferSessionOutcome.Cancelled(frame.reason))
            else -> null
        }

    private fun buildInitialAckedBitSet(
        totalBlocks: Int,
        resume: ResumeWirePayload,
    ): BitSet {
        val bitSet = BitSet(totalBlocks)
        val contiguous = resume.contiguousBlockIdx.coerceIn(0, totalBlocks)
        if (contiguous > 0) {
            bitSet.set(0, contiguous)
        }
        resume.receivedAboveContiguous.forEach { idx ->
            if (idx in 0 until totalBlocks) bitSet.set(idx)
        }
        resume.missingBlocks.forEach { idx ->
            if (idx in 0 until totalBlocks) bitSet.clear(idx)
        }
        return bitSet
    }

    private class SenderAckTracker(
        val totalBytes: Long,
        val blockSize: Int,
        val totalBlocks: Int,
        val alreadyAcked: BitSet,
        val inFlightHashes: ConcurrentHashMap<Int, ByteArray>,
        val retryQueue: Channel<Int>,
        val retryPendingCount: java.util.concurrent.atomic.AtomicInteger,
        val ackNotify: Channel<Unit>,
        val terminalOutcome: CompletableDeferred<TransferSessionOutcome>,
        var bytesAcked: Long,
        val startBytes: Long,
        val startMs: Long,
        var lastProgressEmitMs: Long = 0L,
    )

    @Suppress("LongParameterList")
    private suspend fun collectSenderAcks(
        transport: TransferChannelTransport,
        totalBytes: Long,
        blockSize: Int,
        totalBlocks: Int,
        alreadyAcked: BitSet,
        inFlightHashes: ConcurrentHashMap<Int, ByteArray>,
        retryQueue: Channel<Int>,
        retryPendingCount: java.util.concurrent.atomic.AtomicInteger,
        ackNotify: Channel<Unit>,
        terminalOutcome: CompletableDeferred<TransferSessionOutcome>,
        initialBytes: Long,
        startBytes: Long,
        startMs: Long,
        onProgress: suspend (TransferSessionProgress) -> Unit,
    ) {
        val tracker =
            SenderAckTracker(
                totalBytes = totalBytes,
                blockSize = blockSize,
                totalBlocks = totalBlocks,
                alreadyAcked = alreadyAcked,
                inFlightHashes = inFlightHashes,
                retryQueue = retryQueue,
                retryPendingCount = retryPendingCount,
                ackNotify = ackNotify,
                terminalOutcome = terminalOutcome,
                bytesAcked = initialBytes,
                startBytes = startBytes,
                startMs = startMs,
            )
        try {
            for (raw in transport.incomingFrames()) {
                handleSenderIncomingFrame(raw, tracker, onProgress)
            }
            if (!terminalOutcome.isCompleted) {
                terminalOutcome.complete(TransferSessionOutcome.ReconnectNeeded("DataChannel closed by receiver"))
                ackNotify.trySend(Unit)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: IllegalStateException) {
            completeAckCollectorReconnect(terminalOutcome, ackNotify, err.message)
        } catch (err: IllegalArgumentException) {
            completeAckCollectorReconnect(terminalOutcome, ackNotify, err.message)
        } catch (err: java.io.IOException) {
            completeAckCollectorReconnect(terminalOutcome, ackNotify, err.message)
        } catch (err: kotlinx.coroutines.channels.ClosedReceiveChannelException) {
            completeAckCollectorReconnect(terminalOutcome, ackNotify, err.message)
        }
    }

    private fun completeAckCollectorReconnect(
        terminalOutcome: CompletableDeferred<TransferSessionOutcome>,
        ackNotify: Channel<Unit>,
        reason: String?,
    ) {
        if (!terminalOutcome.isCompleted) {
            terminalOutcome.complete(TransferSessionOutcome.ReconnectNeeded(reason ?: "ACK collector failed"))
            ackNotify.trySend(Unit)
        }
    }

    private suspend fun handleSenderIncomingFrame(
        raw: ByteArray,
        tracker: SenderAckTracker,
        onProgress: suspend (TransferSessionProgress) -> Unit,
    ) {
        when (val frame = TransferWireCodec.decodeFrame(raw)) {
            is DecodedTransferFrame.BlockAck -> handleSenderBlockAck(frame, tracker, onProgress)
            is DecodedTransferFrame.Abort -> {
                tracker.terminalOutcome.complete(TransferSessionOutcome.Cancelled(frame.reason))
                tracker.ackNotify.trySend(Unit)
            }
            else -> Unit
        }
    }

    private suspend fun handleSenderBlockAck(
        frame: DecodedTransferFrame.BlockAck,
        tracker: SenderAckTracker,
        onProgress: suspend (TransferSessionProgress) -> Unit,
    ) {
        when (frame.status) {
            TransferWireCodec.ACK_FINAL_OK -> {
                tracker.terminalOutcome.complete(TransferSessionOutcome.Completed)
                tracker.ackNotify.trySend(Unit)
            }
            TransferWireCodec.ACK_RETRY -> {
                tracker.inFlightHashes.remove(frame.blockIndex)
                if (frame.blockIndex in 0 until tracker.totalBlocks && !tracker.alreadyAcked.get(frame.blockIndex)) {
                    if (tracker.retryQueue.trySend(frame.blockIndex).isSuccess) {
                        tracker.retryPendingCount.incrementAndGet()
                    }
                }
                tracker.ackNotify.trySend(Unit)
            }
            TransferWireCodec.ACK_OK -> {
                handleSenderAckOk(frame, tracker, onProgress)
                tracker.ackNotify.trySend(Unit)
            }
        }
    }

    private suspend fun handleSenderAckOk(
        frame: DecodedTransferFrame.BlockAck,
        tracker: SenderAckTracker,
        onProgress: suspend (TransferSessionProgress) -> Unit,
    ) {
        val expectedHash = tracker.inFlightHashes.remove(frame.blockIndex)
        val hashMatches = expectedHash == null || expectedHash.contentEquals(frame.blockSha256)
        if (!hashMatches) {
            if (tracker.retryQueue.trySend(frame.blockIndex).isSuccess) {
                tracker.retryPendingCount.incrementAndGet()
            }
            return
        }
        if (frame.blockIndex !in 0 until tracker.totalBlocks || tracker.alreadyAcked.get(frame.blockIndex)) {
            return
        }
        tracker.alreadyAcked.set(frame.blockIndex)
        tracker.bytesAcked += DatabaseEncryption.zmedia2BlockPlainLen(frame.blockIndex, tracker.totalBytes, tracker.blockSize)
        val nowMs = System.currentTimeMillis()
        val completedCount = tracker.alreadyAcked.cardinality()
        if (nowMs - tracker.lastProgressEmitMs >= PROGRESS_THROTTLE_MS || completedCount == tracker.totalBlocks) {
            tracker.lastProgressEmitMs = nowMs
            val elapsedMs = (nowMs - tracker.startMs).coerceAtLeast(1L)
            val speed = ((tracker.bytesAcked - tracker.startBytes).coerceAtLeast(0L) * 1000L) / elapsedMs
            onProgress(
                TransferSessionProgress(
                    bytesTransferred = tracker.bytesAcked,
                    totalBytes = tracker.totalBytes,
                    completedBlocks = completedCount,
                    totalBlocks = tracker.totalBlocks,
                    bytesPerSecond = speed,
                ),
            )
        }
    }

    @Suppress("LongParameterList")
    private suspend fun sendSingleBlock(
        blockIndex: Int,
        blockReader: ChunkedFileIOManager.BlockReader,
        blockBuf: ByteArray,
        frameSize: Int,
        transport: TransferChannelTransport,
        inFlightHashes: ConcurrentHashMap<Int, ByteArray>,
        highWaterBytes: Long,
        lowWaterBytes: Long,
        stallTimeoutMs: Long,
    ): TransferSessionOutcome? {
        val plainLen = blockReader.readBlock(blockIndex, blockBuf)
        if (plainLen <= 0) {
            return TransferSessionOutcome.Failed("Failed reading local media block $blockIndex", isFatal = true)
        }
        val blockHash = sha256(blockBuf, plainLen)
        inFlightHashes[blockIndex] = blockHash
        var failure = checkReadyAndSendHash(blockIndex, blockHash, transport, highWaterBytes, lowWaterBytes, stallTimeoutMs)
        if (failure == null) {
            failure =
                sendBlockFrames(
                    blockIndex = blockIndex,
                    blockBuf = blockBuf,
                    plainLen = plainLen,
                    frameSize = frameSize,
                    transport = transport,
                    highWaterBytes = highWaterBytes,
                    lowWaterBytes = lowWaterBytes,
                    stallTimeoutMs = stallTimeoutMs,
                )
        }
        if (failure != null) {
            inFlightHashes.remove(blockIndex)
        }
        return failure
    }

    @Suppress("LongParameterList")
    private suspend fun sendBlockFrames(
        blockIndex: Int,
        blockBuf: ByteArray,
        plainLen: Int,
        frameSize: Int,
        transport: TransferChannelTransport,
        highWaterBytes: Long,
        lowWaterBytes: Long,
        stallTimeoutMs: Long,
    ): TransferSessionOutcome? {
        var offset = 0
        var frameInBlock = 0
        var failure: TransferSessionOutcome? = null
        while (offset < plainLen && failure == null) {
            val readyFailure = checkTransportReady(transport, highWaterBytes, lowWaterBytes, stallTimeoutMs)
            if (readyFailure != null) {
                failure = readyFailure
            } else {
                val sliceLen = minOf(frameSize, plainLen - offset)
                val frame = TransferWireCodec.encodeDataFrame(blockIndex, frameInBlock, blockBuf, offset, sliceLen)
                if (!transport.sendBinary(frame)) {
                    failure = TransferSessionOutcome.ReconnectNeeded("DataChannel send returned false")
                } else {
                    offset += sliceLen
                    frameInBlock++
                }
            }
        }
        return failure
    }

    private suspend fun checkReadyAndSendHash(
        blockIndex: Int,
        blockHash: ByteArray,
        transport: TransferChannelTransport,
        highWaterBytes: Long,
        lowWaterBytes: Long,
        stallTimeoutMs: Long,
    ): TransferSessionOutcome? {
        val readyError = checkTransportReady(transport, highWaterBytes, lowWaterBytes, stallTimeoutMs)
        return when {
            readyError != null -> readyError
            !transport.sendBinary(TransferWireCodec.encodeBlockHashFrame(blockIndex, blockHash)) ->
                TransferSessionOutcome.ReconnectNeeded("DataChannel send returned false")
            else -> null
        }
    }

    private suspend fun checkTransportReady(
        transport: TransferChannelTransport,
        highWaterBytes: Long,
        lowWaterBytes: Long,
        stallTimeoutMs: Long,
    ): TransferSessionOutcome? =
        when {
            !transport.isOpen -> TransferSessionOutcome.ReconnectNeeded("DataChannel no longer open")
            !transport.awaitDrain(highWaterBytes, lowWaterBytes, stallTimeoutMs) ->
                TransferSessionOutcome.ReconnectNeeded("SCTP backpressure drain timed out")
            else -> null
        }

    private suspend fun awaitAckOrTermination(
        ackNotify: Channel<Unit>,
        terminalOutcome: CompletableDeferred<TransferSessionOutcome>,
        stallTimeoutMs: Long,
    ): Boolean =
        withTimeoutOrNull(stallTimeoutMs) {
            select {
                ackNotify.onReceive { true }
                terminalOutcome.onAwait { true }
            }
        } ?: false

    private class ReceiverSessionState(
        val hello: HelloWirePayload,
        val writer: ChunkedFileIOManager.ResumableBlockWriter,
        val targetFile: File,
        val startMs: Long,
        val startBytes: Long,
        var receivedBytes: Long,
        var lastProgressEmitMs: Long = 0L,
        val assembling: LinkedHashMap<Int, BlockAccumulator> = LinkedHashMap(),
        val expectedBlockHashes: HashMap<Int, ByteArray> = HashMap(),
    )

    @Suppress("LongParameterList")
    suspend fun runReceiver(
        expectedTransferId: String,
        alreadyCompleteCheck: suspend (HelloWirePayload) -> Boolean,
        writerProvider: suspend (HelloWirePayload) -> ChunkedFileIOManager.ResumableBlockWriter?,
        targetEncryptedFileProvider: (mediaId: String) -> File?,
        transport: TransferChannelTransport,
        stallTimeoutMs: Long = DEFAULT_STALL_TIMEOUT_MS,
        onProgress: suspend (TransferSessionProgress) -> Unit = {},
    ): TransferSessionOutcome {
        val incoming = transport.incomingFrames()
        val helloOutcome = awaitHelloFrame(incoming, expectedTransferId, stallTimeoutMs)
        val hello = helloOutcome.hello
        var outcome: TransferSessionOutcome? = helloOutcome.earlyOutcome

        if (outcome is TransferSessionOutcome.Failed) {
            transport.sendBinary(TransferWireCodec.encodeAbortFrame(outcome.reason))
        } else if (outcome == null && hello == null) {
            outcome = TransferSessionOutcome.ReconnectNeeded("Missing HELLO frame")
        }

        if (outcome == null && hello != null && alreadyCompleteCheck(hello)) {
            sendAlreadyCompleteResponse(transport, hello.transferId, hello.expectedSha256)
            outcome = TransferSessionOutcome.Completed
        }

        val state =
            if (outcome == null && hello != null) {
                prepareReceiverState(hello, writerProvider, targetEncryptedFileProvider, transport)
                    .let { prep ->
                        outcome = prep.earlyOutcome
                        prep.state
                    }
            } else {
                null
            }

        if (outcome == null && state != null) {
            onProgress(
                TransferSessionProgress(
                    bytesTransferred = state.receivedBytes,
                    totalBytes = state.writer.totalPlainBytes,
                    completedBlocks = state.writer.getReceivedCount(),
                    totalBlocks = state.writer.totalBlocks,
                    bytesPerSecond = 0L,
                ),
            )
            outcome = runReceiverFrameLoop(incoming, state, transport, stallTimeoutMs, onProgress)
        }

        return outcome ?: TransferSessionOutcome.ReconnectNeeded("Receiver loop ended unexpectedly")
    }

    private data class ReceiverPrepResult(
        val state: ReceiverSessionState? = null,
        val earlyOutcome: TransferSessionOutcome? = null,
    )

    private suspend fun prepareReceiverState(
        hello: HelloWirePayload,
        writerProvider: suspend (HelloWirePayload) -> ChunkedFileIOManager.ResumableBlockWriter?,
        targetEncryptedFileProvider: (mediaId: String) -> File?,
        transport: TransferChannelTransport,
    ): ReceiverPrepResult {
        val writer = writerProvider(hello)
        val targetFile = targetEncryptedFileProvider(hello.mediaId)
        return when {
            writer == null -> {
                val reason = "Could not initialize resumable media writer"
                transport.sendBinary(TransferWireCodec.encodeAbortFrame(reason))
                ReceiverPrepResult(
                    earlyOutcome = TransferSessionOutcome.Failed(reason, isFatal = true),
                )
            }
            targetFile == null -> {
                val reason = "Invalid target mediaId ${hello.mediaId}"
                transport.sendBinary(TransferWireCodec.encodeAbortFrame(reason))
                ReceiverPrepResult(
                    earlyOutcome = TransferSessionOutcome.Failed(reason, isFatal = true),
                )
            }
            writer.getReceivedCount() == writer.totalBlocks && writer.commitIfComplete(targetFile) -> {
                sendAlreadyCompleteResponse(transport, hello.transferId, hello.expectedSha256)
                ReceiverPrepResult(earlyOutcome = TransferSessionOutcome.Completed)
            }
            !sendResumeFrame(transport, hello.transferId, writer) -> {
                writer.flushState()
                ReceiverPrepResult(earlyOutcome = TransferSessionOutcome.ReconnectNeeded("Failed to send RESUME frame"))
            }
            else -> {
                val initialBytes = computeReceivedBytes(writer)
                ReceiverPrepResult(
                    state =
                        ReceiverSessionState(
                            hello = hello,
                            writer = writer,
                            targetFile = targetFile,
                            startMs = System.currentTimeMillis(),
                            startBytes = initialBytes,
                            receivedBytes = initialBytes,
                        ),
                )
            }
        }
    }

    private suspend fun sendResumeFrame(
        transport: TransferChannelTransport,
        transferId: String,
        writer: ChunkedFileIOManager.ResumableBlockWriter,
    ): Boolean =
        transport.sendBinary(
            TransferWireCodec.encodeResumeFrame(
                ResumeWirePayload(
                    transferId = transferId,
                    contiguousBlockIdx = writer.getContiguousCompletedBlocks(),
                    receivedAboveContiguous = writer.getReceivedAboveContiguous(limit = 512),
                    alreadyComplete = false,
                ),
            ),
        )

    private suspend fun runReceiverFrameLoop(
        incoming: ReceiveChannel<ByteArray>,
        state: ReceiverSessionState,
        transport: TransferChannelTransport,
        stallTimeoutMs: Long,
        onProgress: suspend (TransferSessionProgress) -> Unit,
    ): TransferSessionOutcome {
        var outcome: TransferSessionOutcome? = null
        while (outcome == null) {
            val raw = withTimeoutOrNull(stallTimeoutMs) { incoming.receiveCatching().getOrNull() }
            if (raw == null) {
                state.writer.flushState()
                outcome = TransferSessionOutcome.ReconnectNeeded("Receiver timed out awaiting next frame")
            } else {
                outcome = handleReceiverFrame(raw, state, transport, onProgress)
            }
        }
        return outcome
    }

    private suspend fun handleReceiverFrame(
        raw: ByteArray,
        state: ReceiverSessionState,
        transport: TransferChannelTransport,
        onProgress: suspend (TransferSessionProgress) -> Unit,
    ): TransferSessionOutcome? =
        when (val frame = TransferWireCodec.decodeFrame(raw)) {
            is DecodedTransferFrame.BlockHash -> {
                if (frame.blockIndex in 0 until state.writer.totalBlocks && !state.writer.isBlockReceived(frame.blockIndex)) {
                    state.expectedBlockHashes[frame.blockIndex] = frame.blockSha256
                }
                null
            }
            is DecodedTransferFrame.Data -> {
                handleReceiverDataFrame(frame, state, transport, onProgress)
                null
            }
            is DecodedTransferFrame.Done -> handleReceiverDoneFrame(frame, state, transport)
            is DecodedTransferFrame.Abort -> {
                state.writer.flushState()
                TransferSessionOutcome.Cancelled(frame.reason)
            }
            else -> null
        }

    private suspend fun handleReceiverDataFrame(
        frame: DecodedTransferFrame.Data,
        state: ReceiverSessionState,
        transport: TransferChannelTransport,
        onProgress: suspend (TransferSessionProgress) -> Unit,
    ) {
        val blockIdx = frame.blockIndex
        if (blockIdx !in 0 until state.writer.totalBlocks) return
        if (state.writer.isBlockReceived(blockIdx)) {
            transport.sendBinary(TransferWireCodec.encodeBlockAckFrame(blockIdx, TransferWireCodec.ACK_OK))
            return
        }
        val acc = getOrCreateAccumulator(blockIdx, state)
        when (acc.acceptFrame(frame.frameInBlock, frame.payload)) {
            FrameAcceptResult.INVALID -> {
                state.assembling.remove(blockIdx)
                state.expectedBlockHashes.remove(blockIdx)
                transport.sendBinary(TransferWireCodec.encodeBlockAckFrame(blockIdx, TransferWireCodec.ACK_RETRY))
            }
            FrameAcceptResult.NEED_MORE -> Unit
            FrameAcceptResult.BLOCK_COMPLETE -> completeReceiverBlock(blockIdx, acc, state, transport, onProgress)
        }
    }

    private fun getOrCreateAccumulator(
        blockIdx: Int,
        state: ReceiverSessionState,
    ): BlockAccumulator {
        val existing = state.assembling[blockIdx]
        if (existing != null) return existing
        if (state.assembling.size >= MAX_CONCURRENT_ASSEMBLING_BLOCKS) {
            val oldestKey = state.assembling.keys.firstOrNull()
            if (oldestKey != null) {
                state.assembling.remove(oldestKey)
                state.expectedBlockHashes.remove(oldestKey)
            }
        }
        val expectedPlain =
            DatabaseEncryption.zmedia2BlockPlainLen(
                blockIdx,
                state.writer.totalPlainBytes,
                state.writer.blockPlainSize,
            )
        return BlockAccumulator(expectedPlain, state.hello.frameSize).also {
            state.assembling[blockIdx] = it
        }
    }

    private suspend fun completeReceiverBlock(
        blockIdx: Int,
        acc: BlockAccumulator,
        state: ReceiverSessionState,
        transport: TransferChannelTransport,
        onProgress: suspend (TransferSessionProgress) -> Unit,
    ) {
        state.assembling.remove(blockIdx)
        val expectedHash = state.expectedBlockHashes.remove(blockIdx)
        val blockHash = sha256(acc.buffer, acc.expectedPlainLen)
        val hashMatches = expectedHash != null && blockHash.contentEquals(expectedHash)
        if (!hashMatches) {
            transport.sendBinary(TransferWireCodec.encodeBlockAckFrame(blockIdx, TransferWireCodec.ACK_RETRY))
            return
        }
        val written = state.writer.writeBlock(blockIdx, acc.buffer, acc.expectedPlainLen)
        if (!written) {
            transport.sendBinary(TransferWireCodec.encodeBlockAckFrame(blockIdx, TransferWireCodec.ACK_RETRY))
            return
        }
        state.receivedBytes += acc.expectedPlainLen
        transport.sendBinary(TransferWireCodec.encodeBlockAckFrame(blockIdx, TransferWireCodec.ACK_OK, blockHash))
        emitReceiverProgress(state, onProgress)
    }

    private suspend fun emitReceiverProgress(
        state: ReceiverSessionState,
        onProgress: suspend (TransferSessionProgress) -> Unit,
    ) {
        val nowMs = System.currentTimeMillis()
        val completedCount = state.writer.getReceivedCount()
        if (nowMs - state.lastProgressEmitMs >= PROGRESS_THROTTLE_MS || completedCount == state.writer.totalBlocks) {
            state.lastProgressEmitMs = nowMs
            val elapsedMs = (nowMs - state.startMs).coerceAtLeast(1L)
            val speed = ((state.receivedBytes - state.startBytes).coerceAtLeast(0L) * 1000L) / elapsedMs
            onProgress(
                TransferSessionProgress(
                    bytesTransferred = state.receivedBytes,
                    totalBytes = state.writer.totalPlainBytes,
                    completedBlocks = completedCount,
                    totalBlocks = state.writer.totalBlocks,
                    bytesPerSecond = speed,
                ),
            )
        }
    }

    private suspend fun handleReceiverDoneFrame(
        frame: DecodedTransferFrame.Done,
        state: ReceiverSessionState,
        transport: TransferChannelTransport,
    ): TransferSessionOutcome? =
        when {
            state.writer.getReceivedCount() < state.writer.totalBlocks -> {
                sendMissingBlockRetries(transport, state.writer)
                null
            }
            state.writer.commitIfComplete(state.targetFile) -> {
                transport.sendBinary(
                    TransferWireCodec.encodeBlockAckFrame(
                        0,
                        TransferWireCodec.ACK_FINAL_OK,
                        frame.fileSha256,
                    ),
                )
                TransferSessionOutcome.Completed
            }
            else -> {
                val reason = "Final SHA-256 verification failed"
                transport.sendBinary(TransferWireCodec.encodeAbortFrame(reason))
                TransferSessionOutcome.Failed(reason, isFatal = true)
            }
        }

    private data class HelloAwaitResult(
        val hello: HelloWirePayload? = null,
        val earlyOutcome: TransferSessionOutcome? = null,
    )

    private suspend fun awaitHelloFrame(
        incoming: ReceiveChannel<ByteArray>,
        expectedTransferId: String,
        stallTimeoutMs: Long,
    ): HelloAwaitResult {
        var result: HelloAwaitResult? = null
        while (result == null) {
            val raw = withTimeoutOrNull(stallTimeoutMs) { incoming.receiveCatching().getOrNull() }
            result =
                if (raw == null) {
                    HelloAwaitResult(earlyOutcome = TransferSessionOutcome.ReconnectNeeded("Timed out waiting for HELLO"))
                } else {
                    decodeHelloFrameResult(raw, expectedTransferId)
                }
        }
        return result
    }

    private fun decodeHelloFrameResult(
        raw: ByteArray,
        expectedTransferId: String,
    ): HelloAwaitResult? =
        when (val frame = TransferWireCodec.decodeFrame(raw)) {
            is DecodedTransferFrame.Hello -> {
                val mismatch = expectedTransferId.isNotBlank() && frame.payload.transferId != expectedTransferId
                if (mismatch) {
                    HelloAwaitResult(earlyOutcome = TransferSessionOutcome.Failed("Transfer ID mismatch", isFatal = true))
                } else {
                    HelloAwaitResult(hello = frame.payload)
                }
            }
            is DecodedTransferFrame.Abort -> HelloAwaitResult(earlyOutcome = TransferSessionOutcome.Cancelled(frame.reason))
            else -> null
        }

    private suspend fun sendAlreadyCompleteResponse(
        transport: TransferChannelTransport,
        transferId: String,
        expectedSha256: String,
    ) {
        transport.sendBinary(
            TransferWireCodec.encodeResumeFrame(
                ResumeWirePayload(
                    transferId = transferId,
                    contiguousBlockIdx = 0,
                    alreadyComplete = true,
                ),
            ),
        )
        transport.sendBinary(
            TransferWireCodec.encodeBlockAckFrame(
                0,
                TransferWireCodec.ACK_FINAL_OK,
                TransferWireCodec.hexToBytes32(expectedSha256),
            ),
        )
    }

    private suspend fun sendMissingBlockRetries(
        transport: TransferChannelTransport,
        writer: ChunkedFileIOManager.ResumableBlockWriter,
    ) {
        var searchFrom = 0
        var sent = 0
        while (sent < 16) {
            val missing = writer.getNextMissingBlockIndex(searchFrom)
            if (missing < 0) break
            transport.sendBinary(TransferWireCodec.encodeBlockAckFrame(missing, TransferWireCodec.ACK_RETRY))
            searchFrom = missing + 1
            sent++
        }
    }

    private fun computeReceivedBytes(writer: ChunkedFileIOManager.ResumableBlockWriter): Long {
        val bitmap = writer.getReceivedBitmap()
        var total = 0L
        var idx = bitmap.nextSetBit(0)
        while (idx >= 0) {
            total += DatabaseEncryption.zmedia2BlockPlainLen(idx, writer.totalPlainBytes, writer.blockPlainSize)
            idx = bitmap.nextSetBit(idx + 1)
        }
        return total
    }

    private fun sha256(
        bytes: ByteArray,
        len: Int,
    ): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(bytes, 0, len)
        return digest.digest()
    }
}
