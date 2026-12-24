package dev.zophop.feature.chat.transfer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

private class InMemoryChannelTransport(
    private val outgoing: Channel<ByteArray>,
    private val incoming: Channel<ByteArray>,
    private val onOutgoingFrame: ((ByteArray) -> ByteArray)? = null,
    private val maxFramesBeforeDrop: Int = Int.MAX_VALUE,
) : TransferChannelTransport {
    private val sentCount = AtomicInteger(0)

    @Volatile
    private var open = true

    override val isOpen: Boolean
        get() = open

    override suspend fun sendBinary(frame: ByteArray): Boolean {
        if (!open) return false
        val count = sentCount.incrementAndGet()
        if (count > maxFramesBeforeDrop) {
            open = false
            outgoing.close()
            return false
        }
        val effective = onOutgoingFrame?.invoke(frame) ?: frame
        return outgoing.trySend(effective).isSuccess
    }

    override suspend fun awaitDrain(
        highWaterBytes: Long,
        lowWaterBytes: Long,
        timeoutMs: Long,
    ): Boolean = open

    override fun incomingFrames(): ReceiveChannel<ByteArray> = incoming

    fun close() {
        open = false
        outgoing.close()
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TransferProtocolAndSessionTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        ChatMediaStore.clearAllMedia(context)
    }

    @Test
    fun signalAndWireCodecs_roundTripAllFrameTypes() {
        val signal =
            TransferSignalPacket(
                transferId = "tx_1",
                mediaId = "media_1",
                messageId = "msg_1",
                kind = TransferSignalKind.OFFER_INIT,
                fileName = "movie.mp4",
                mimeType = "video/mp4",
                messageType = "VIDEO",
                sizeBytes = 500_000_000L,
                sha256 = "ab".repeat(32),
            )
        val encodedSignal = TransferSignalCodec.encode(signal)
        assertEquals(signal, TransferSignalCodec.decode(encodedSignal))

        val hello =
            HelloWirePayload(
                transferId = "tx_1",
                mediaId = "media_1",
                totalBytes = 1024L,
                blockSize = ChatRichLimits.WEBRTC_BLOCK_SIZE_BYTES,
                frameSize = ChatRichLimits.WEBRTC_FRAME_SIZE_BYTES,
                expectedSha256 = "cd".repeat(32),
            )
        assertEquals(
            DecodedTransferFrame.Hello(hello),
            TransferWireCodec.decodeFrame(TransferWireCodec.encodeHelloFrame(hello)),
        )

        val resume =
            ResumeWirePayload(
                transferId = "tx_1",
                contiguousBlockIdx = 10,
                receivedAboveContiguous = listOf(12, 14),
                alreadyComplete = false,
            )
        assertEquals(
            DecodedTransferFrame.Resume(resume),
            TransferWireCodec.decodeFrame(TransferWireCodec.encodeResumeFrame(resume)),
        )

        val payload = ByteArray(1024) { (it and 0xFF).toByte() }
        val dataFrame = TransferWireCodec.encodeDataFrame(blockIndex = 7, frameInBlock = 3, data = payload, offset = 10, length = 200)
        val decodedData = TransferWireCodec.decodeFrame(dataFrame) as? DecodedTransferFrame.Data
        assertNotNull(decodedData)
        assertEquals(7, decodedData?.blockIndex)
        assertEquals(3, decodedData?.frameInBlock)
        assertArrayEquals(payload.copyOfRange(10, 210), decodedData?.payload)

        val hash = TransferWireCodec.hexToBytes32("ef".repeat(32))
        val blockHashFrame = TransferWireCodec.encodeBlockHashFrame(7, hash)
        val decodedBlockHash = TransferWireCodec.decodeFrame(blockHashFrame) as? DecodedTransferFrame.BlockHash
        assertEquals(7, decodedBlockHash?.blockIndex)
        assertArrayEquals(hash, decodedBlockHash?.blockSha256)

        val ackFrame = TransferWireCodec.encodeBlockAckFrame(7, TransferWireCodec.ACK_OK, hash)
        val decodedAck = TransferWireCodec.decodeFrame(ackFrame) as? DecodedTransferFrame.BlockAck
        assertEquals(7, decodedAck?.blockIndex)
        assertEquals(TransferWireCodec.ACK_OK, decodedAck?.status)
        assertArrayEquals(hash, decodedAck?.blockSha256)

        val doneFrame = TransferWireCodec.encodeDoneFrame(hash)
        val decodedDone = TransferWireCodec.decodeFrame(doneFrame) as? DecodedTransferFrame.Done
        assertArrayEquals(hash, decodedDone?.fileSha256)

        val abortFrame = TransferWireCodec.encodeAbortFrame("user cancelled")
        assertEquals(DecodedTransferFrame.Abort("user cancelled"), TransferWireCodec.decodeFrame(abortFrame))
    }

    @Test
    fun sessionRunner_streamsMultiBlockFileAndRetriesCorruptedBlockAndResumes() =
        runBlocking {
            val blockSize = ChatRichLimits.WEBRTC_BLOCK_SIZE_BYTES
            val raw = ByteArray(blockSize * 4 + 35_000) { ((it * 37 + 9) and 0xFF).toByte() }
            val expectedSha = ChatRichContentCodec.sha256Hex(raw)
            val srcMediaId = "src_large_media"
            val dstMediaId = "dst_large_media"
            val transferId = "tx_stream_resume"

            assertTrue(ChatMediaStore.saveEncryptedMediaFromStream(context, srcMediaId, raw.inputStream()).success)

            // Phase 1: Drop connection mid-transfer after 20 frames (only part of the file received),
            // AND corrupt the first DATA frame of block 1 so sender exercises ACK_RETRY retransmission.
            val s2r1 = Channel<ByteArray>(Channel.UNLIMITED)
            val r2s1 = Channel<ByteArray>(Channel.UNLIMITED)
            val corruptedOnce = AtomicInteger(0)
            val senderTransport1 =
                InMemoryChannelTransport(
                    outgoing = s2r1,
                    incoming = r2s1,
                    maxFramesBeforeDrop = 20,
                    onOutgoingFrame = { frame ->
                        if (frame.isNotEmpty() && frame[0] == TransferWireCodec.FRAME_DATA) {
                            val decoded = TransferWireCodec.decodeFrame(frame) as? DecodedTransferFrame.Data
                            val isTargetBlockStart = decoded != null && decoded.blockIndex == 1 && decoded.frameInBlock == 0
                            if (isTargetBlockStart && corruptedOnce.compareAndSet(0, 1)) {
                                frame.copyOf().also { copy ->
                                    copy[copy.lastIndex] = (copy.last().toInt() xor 0xFF).toByte()
                                }
                            } else {
                                frame
                            }
                        } else {
                            frame
                        }
                    },
                )
            val receiverTransport1 = InMemoryChannelTransport(outgoing = r2s1, incoming = s2r1)

            val reader1 = ChunkedFileIOManager.openBlockReader(context, srcMediaId, raw.size.toLong())!!
            val writer1 =
                ChunkedFileIOManager.openResumableWriter(
                    context = context,
                    transferId = transferId,
                    mediaId = dstMediaId,
                    totalPlainBytes = raw.size.toLong(),
                    expectedFileSha256 = expectedSha,
                    blockPlainSize = blockSize,
                )!!

            val recvJob1 =
                async {
                    writer1.use { w ->
                        TransferSessionRunner.runReceiver(
                            expectedTransferId = transferId,
                            alreadyCompleteCheck = { false },
                            writerProvider = { w },
                            targetEncryptedFileProvider = { ChatMediaStore.getMediaFile(context, it) },
                            transport = receiverTransport1,
                            stallTimeoutMs = 3_000L,
                        )
                    }
                }
            val sendJob1 =
                async {
                    reader1.use { r ->
                        TransferSessionRunner.runSender(
                            transferId = transferId,
                            mediaId = dstMediaId,
                            expectedSha256 = expectedSha,
                            blockReader = r,
                            transport = senderTransport1,
                            stallTimeoutMs = 3_000L,
                        )
                    }
                }

            val sendOut1 = sendJob1.await()
            val recvOut1 = recvJob1.await()
            assertTrue("Expected ReconnectNeeded on drop, got $sendOut1", sendOut1 is TransferSessionOutcome.ReconnectNeeded)
            assertTrue("Expected ReconnectNeeded on drop, got $recvOut1", recvOut1 is TransferSessionOutcome.ReconnectNeeded)
            assertFalse(ChatMediaStore.hasMedia(context, dstMediaId))

            // Phase 2: Reconnect with fresh channels and resume from persisted .part.state bitmap
            val s2r2 = Channel<ByteArray>(Channel.UNLIMITED)
            val r2s2 = Channel<ByteArray>(Channel.UNLIMITED)
            val senderTransport2 = InMemoryChannelTransport(outgoing = s2r2, incoming = r2s2)
            val receiverTransport2 = InMemoryChannelTransport(outgoing = r2s2, incoming = s2r2)

            val reader2 = ChunkedFileIOManager.openBlockReader(context, srcMediaId, raw.size.toLong())!!
            val writer2 =
                ChunkedFileIOManager.openResumableWriter(
                    context = context,
                    transferId = transferId,
                    mediaId = dstMediaId,
                    totalPlainBytes = raw.size.toLong(),
                    expectedFileSha256 = expectedSha,
                    blockPlainSize = blockSize,
                )!!
            assertTrue("Should have persisted at least 1 block from Phase 1", writer2.getReceivedCount() >= 1)

            var observedResumeSkippedBlocks = false
            val recvJob2 =
                async {
                    writer2.use { w ->
                        TransferSessionRunner.runReceiver(
                            expectedTransferId = transferId,
                            alreadyCompleteCheck = { false },
                            writerProvider = { w },
                            targetEncryptedFileProvider = { ChatMediaStore.getMediaFile(context, it) },
                            transport = receiverTransport2,
                            stallTimeoutMs = 5_000L,
                        )
                    }
                }
            val sendJob2 =
                async {
                    reader2.use { r ->
                        TransferSessionRunner.runSender(
                            transferId = transferId,
                            mediaId = dstMediaId,
                            expectedSha256 = expectedSha,
                            blockReader = r,
                            transport = senderTransport2,
                            stallTimeoutMs = 5_000L,
                        ) { progress ->
                            if (progress.completedBlocks >= 1) observedResumeSkippedBlocks = true
                        }
                    }
                }

            assertEquals(TransferSessionOutcome.Completed, sendJob2.await())
            assertEquals(TransferSessionOutcome.Completed, recvJob2.await())
            assertTrue(observedResumeSkippedBlocks)
            assertTrue(ChatMediaStore.hasMedia(context, dstMediaId))
            assertArrayEquals(raw, ChatMediaStore.readDecryptedMedia(context, dstMediaId))

            senderTransport2.close()
            receiverTransport2.close()
        }

    @Test
    fun sessionRunner_alreadyCompleteFastPath_completesImmediately() =
        runBlocking {
            val raw = ByteArray(40_000) { 0x2A }
            val expectedSha = ChatRichContentCodec.sha256Hex(raw)
            val mediaId = "already_complete_src"
            assertTrue(ChatMediaStore.saveEncryptedMediaFromStream(context, mediaId, raw.inputStream()).success)

            val s2r = Channel<ByteArray>(Channel.UNLIMITED)
            val r2s = Channel<ByteArray>(Channel.UNLIMITED)
            val senderTransport = InMemoryChannelTransport(outgoing = s2r, incoming = r2s)
            val receiverTransport = InMemoryChannelTransport(outgoing = r2s, incoming = s2r)

            val reader = ChunkedFileIOManager.openBlockReader(context, mediaId, raw.size.toLong())!!
            val recvJob =
                async {
                    TransferSessionRunner.runReceiver(
                        expectedTransferId = "tx_done",
                        alreadyCompleteCheck = { true },
                        writerProvider = { null },
                        targetEncryptedFileProvider = { null },
                        transport = receiverTransport,
                        stallTimeoutMs = 3_000L,
                    )
                }
            val sendJob =
                async {
                    reader.use { r ->
                        TransferSessionRunner.runSender(
                            transferId = "tx_done",
                            mediaId = mediaId,
                            expectedSha256 = expectedSha,
                            blockReader = r,
                            transport = senderTransport,
                            stallTimeoutMs = 3_000L,
                        )
                    }
                }
            assertEquals(TransferSessionOutcome.Completed, sendJob.await())
            assertEquals(TransferSessionOutcome.Completed, recvJob.await())
            senderTransport.close()
            receiverTransport.close()
        }

    @Test
    fun sessionRunner_rejectsBlockWithoutBlockHashAndRecoversOnRetry() =
        runBlocking {
            val raw = ByteArray(24_000) { ((it * 17 + 3) and 0xFF).toByte() }
            val expectedSha = ChatRichContentCodec.sha256Hex(raw)
            val srcMediaId = "no_hash_src"
            val dstMediaId = "no_hash_dst"
            val transferId = "tx_missing_hash"
            assertTrue(ChatMediaStore.saveEncryptedMediaFromStream(context, srcMediaId, raw.inputStream()).success)

            val s2r = Channel<ByteArray>(Channel.UNLIMITED)
            val r2s = Channel<ByteArray>(Channel.UNLIMITED)
            val droppedHashOnce = AtomicInteger(0)
            val observedRetryAck = AtomicInteger(0)

            val senderTransport =
                InMemoryChannelTransport(
                    outgoing = s2r,
                    incoming = r2s,
                    onOutgoingFrame = { frame ->
                        val decoded = TransferWireCodec.decodeFrame(frame)
                        if (decoded is DecodedTransferFrame.BlockHash && droppedHashOnce.compareAndSet(0, 1)) {
                            // Replace first B_HASH with an invalid/ignored frame so receiver sees no expectedHash for the block
                            byteArrayOf(0x7F)
                        } else {
                            frame
                        }
                    },
                )
            val receiverTransport =
                InMemoryChannelTransport(
                    outgoing = r2s,
                    incoming = s2r,
                    onOutgoingFrame = { frame ->
                        val decoded = TransferWireCodec.decodeFrame(frame)
                        if (decoded is DecodedTransferFrame.BlockAck && decoded.status == TransferWireCodec.ACK_RETRY) {
                            observedRetryAck.incrementAndGet()
                        }
                        frame
                    },
                )

            val reader = ChunkedFileIOManager.openBlockReader(context, srcMediaId, raw.size.toLong())!!
            val writer =
                ChunkedFileIOManager.openResumableWriter(
                    context = context,
                    transferId = transferId,
                    mediaId = dstMediaId,
                    totalPlainBytes = raw.size.toLong(),
                    expectedFileSha256 = expectedSha,
                )!!

            val recvJob =
                async {
                    writer.use { w ->
                        TransferSessionRunner.runReceiver(
                            expectedTransferId = transferId,
                            alreadyCompleteCheck = { false },
                            writerProvider = { w },
                            targetEncryptedFileProvider = { ChatMediaStore.getMediaFile(context, it) },
                            transport = receiverTransport,
                            stallTimeoutMs = 5_000L,
                        )
                    }
                }
            val sendJob =
                async {
                    reader.use { r ->
                        TransferSessionRunner.runSender(
                            transferId = transferId,
                            mediaId = dstMediaId,
                            expectedSha256 = expectedSha,
                            blockReader = r,
                            transport = senderTransport,
                            stallTimeoutMs = 5_000L,
                        )
                    }
                }

            assertEquals(TransferSessionOutcome.Completed, sendJob.await())
            assertEquals(TransferSessionOutcome.Completed, recvJob.await())
            assertTrue("Receiver must emit ACK_RETRY when B_HASH is missing", observedRetryAck.get() >= 1)
            assertArrayEquals(raw, ChatMediaStore.readDecryptedMedia(context, dstMediaId))
            senderTransport.close()
            receiverTransport.close()
        }

    @Test
    fun coordinator_peerCancelWhileSessionInactive_notifiesInactiveCancelCallbackAndIgnoresUnknownPause() =
        runBlocking {
            val inactiveCancelPackets = mutableListOf<Pair<String, TransferSignalPacket>>()
            val bridge =
                object : FileTransferBridge {
                    override suspend fun sendTransferSignal(
                        peerId: String,
                        packet: TransferSignalPacket,
                    ): Result<String> = Result.success("ok")

                    override fun getIceConfig(): TransferIceConfig = TransferIceConfig()

                    override suspend fun isPeerReachableForP2p(peerId: String): Boolean = true

                    override suspend fun ensureInboundMessageRecord(
                        senderPeerId: String,
                        senderName: String,
                        packet: TransferSignalPacket,
                    ): String = packet.messageId

                    override suspend fun hasCompletedMedia(
                        mediaId: String,
                        expectedSha256: String,
                    ): Boolean = false

                    override suspend fun updateTransferState(update: TransferUiStateUpdate) = Unit

                    override suspend fun onP2pTransferExhausted(
                        messageId: String,
                        peerId: String,
                        reason: String,
                    ) = Unit

                    override suspend fun onPeerCancelledInactiveTransfer(
                        peerId: String,
                        packet: TransferSignalPacket,
                    ) {
                        inactiveCancelPackets += peerId to packet
                    }
                }
            val coordinator = FileTransferCoordinator(context, bridge)
            assertFalse(coordinator.pauseByMessageId("missing_msg"))
            assertFalse(coordinator.cancelByMessageId("missing_msg"))

            val cancelSignal =
                TransferSignalPacket(
                    transferId = "tx_paused_1",
                    mediaId = "media_paused_1",
                    messageId = "msg_paused_1",
                    kind = TransferSignalKind.CANCEL,
                    reason = "Cancelled by peer",
                )
            coordinator.onInboundSignal(
                senderPeerId = "peer_x",
                senderName = "Peer X",
                packet = cancelSignal,
            )
            assertEquals(1, inactiveCancelPackets.size)
            assertEquals("peer_x", inactiveCancelPackets.single().first)
            assertEquals(cancelSignal, inactiveCancelPackets.single().second)
        }

    @Test
    fun runReceiver_nullWriter_sendsAbortFrameAndReturnsFatalFailure() =
        runBlocking {
            val raw = ByteArray(4_096) { 0x3C }
            val expectedSha = ChatRichContentCodec.sha256Hex(raw)
            val srcMediaId = "null_writer_src"
            assertTrue(ChatMediaStore.saveEncryptedMediaFromStream(context, srcMediaId, raw.inputStream()).success)

            val s2r = Channel<ByteArray>(Channel.UNLIMITED)
            val r2s = Channel<ByteArray>(Channel.UNLIMITED)
            val observedAbort = AtomicInteger(0)
            val senderTransport = InMemoryChannelTransport(outgoing = s2r, incoming = r2s)
            val receiverTransport =
                InMemoryChannelTransport(
                    outgoing = r2s,
                    incoming = s2r,
                    onOutgoingFrame = { frame ->
                        if (TransferWireCodec.decodeFrame(frame) is DecodedTransferFrame.Abort) {
                            observedAbort.incrementAndGet()
                        }
                        frame
                    },
                )

            val reader = ChunkedFileIOManager.openBlockReader(context, srcMediaId, raw.size.toLong())!!
            val recvJob =
                async {
                    TransferSessionRunner.runReceiver(
                        expectedTransferId = "tx_null_writer",
                        alreadyCompleteCheck = { false },
                        writerProvider = { null },
                        targetEncryptedFileProvider = { null },
                        transport = receiverTransport,
                        stallTimeoutMs = 3_000L,
                    )
                }
            val sendJob =
                async {
                    reader.use { r ->
                        TransferSessionRunner.runSender(
                            transferId = "tx_null_writer",
                            mediaId = srcMediaId,
                            expectedSha256 = expectedSha,
                            blockReader = r,
                            transport = senderTransport,
                            stallTimeoutMs = 3_000L,
                        )
                    }
                }

            val recvOutcome = recvJob.await()
            val sendOutcome = sendJob.await()
            assertTrue(recvOutcome is TransferSessionOutcome.Failed && recvOutcome.isFatal)
            assertTrue(sendOutcome is TransferSessionOutcome.Cancelled)
            assertTrue("Receiver must send an abort frame when writer is null", observedAbort.get() >= 1)
            senderTransport.close()
            receiverTransport.close()
        }
}
