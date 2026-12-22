package dev.zophop.feature.chat.transfer

import dev.zophop.domain.model.AppJson
import kotlinx.serialization.Serializable
import java.nio.ByteBuffer

@Serializable
enum class TransferSignalKind {
    OFFER_INIT,
    OFFER_SDP,
    ANSWER_SDP,
    ICE_CANDIDATE,
    ICE_RESTART,
    PAUSE,
    CANCEL,
    ALREADY_COMPLETE,
    RESUME_REQUEST,
}

@Serializable
data class TransferSignalPacket(
    val version: Int = 1,
    val transferId: String,
    val mediaId: String,
    val messageId: String,
    val kind: TransferSignalKind,
    val sdp: String = "",
    val iceMid: String = "",
    val iceMLineIndex: Int = 0,
    val iceCandidate: String = "",
    val fileName: String = "",
    val mimeType: String = "",
    val messageType: String = "",
    val caption: String = "",
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val reason: String = "",
)

object TransferSignalCodec {
    fun encode(packet: TransferSignalPacket): String = AppJson.encodeToString(packet)

    fun decode(raw: String): TransferSignalPacket? =
        runCatching { AppJson.decodeFromString<TransferSignalPacket>(raw) }.getOrNull()
}

data class TransferIceServer(
    val urls: List<String>,
    val username: String = "",
    val credential: String = "",
)

data class TransferIceConfig(
    val iceServers: List<TransferIceServer> = emptyList(),
    val forceRelay: Boolean = false,
)

data class TransferUiStateUpdate(
    val messageId: String,
    val mediaId: String,
    val transferId: String,
    val status: String,
    val isSender: Boolean,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L,
    val completedBlocks: Int = 0,
    val totalBlocks: Int = 0,
    val reason: String = "",
    val userPaused: Boolean = false,
)

interface FileTransferBridge {
    suspend fun sendTransferSignal(
        peerId: String,
        packet: TransferSignalPacket,
    ): Result<String>

    fun getIceConfig(): TransferIceConfig

    suspend fun isPeerReachableForP2p(peerId: String): Boolean

    suspend fun ensureInboundMessageRecord(
        senderPeerId: String,
        senderName: String,
        packet: TransferSignalPacket,
    ): String

    suspend fun hasCompletedMedia(
        mediaId: String,
        expectedSha256: String,
    ): Boolean

    suspend fun updateTransferState(update: TransferUiStateUpdate)

    suspend fun onP2pTransferExhausted(
        messageId: String,
        peerId: String,
        reason: String,
    )

    suspend fun onResumeRequestedByPeer(
        peerId: String,
        packet: TransferSignalPacket,
    ) = Unit

    suspend fun onPeerCancelledInactiveTransfer(
        peerId: String,
        packet: TransferSignalPacket,
    ) = Unit
}

@Serializable
data class HelloWirePayload(
    val transferId: String,
    val mediaId: String,
    val totalBytes: Long,
    val blockSize: Int,
    val frameSize: Int,
    val expectedSha256: String,
)

@Serializable
data class ResumeWirePayload(
    val transferId: String,
    val contiguousBlockIdx: Int,
    val receivedAboveContiguous: List<Int> = emptyList(),
    val missingBlocks: List<Int> = emptyList(),
    val alreadyComplete: Boolean = false,
)

sealed interface DecodedTransferFrame {
    data class Hello(
        val payload: HelloWirePayload,
    ) : DecodedTransferFrame

    data class Resume(
        val payload: ResumeWirePayload,
    ) : DecodedTransferFrame

    data class Data(
        val blockIndex: Int,
        val frameInBlock: Int,
        val payload: ByteArray,
    ) : DecodedTransferFrame {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Data) return false
            return blockIndex == other.blockIndex &&
                frameInBlock == other.frameInBlock &&
                payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int {
            var result = blockIndex
            result = 31 * result + frameInBlock
            result = 31 * result + payload.contentHashCode()
            return result
        }
    }

    data class BlockAck(
        val blockIndex: Int,
        val status: Byte,
        val blockSha256: ByteArray,
    ) : DecodedTransferFrame {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is BlockAck) return false
            return blockIndex == other.blockIndex &&
                status == other.status &&
                blockSha256.contentEquals(other.blockSha256)
        }

        override fun hashCode(): Int {
            var result = blockIndex
            result = 31 * result + status.toInt()
            result = 31 * result + blockSha256.contentHashCode()
            return result
        }
    }

    data class BlockHash(
        val blockIndex: Int,
        val blockSha256: ByteArray,
    ) : DecodedTransferFrame {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is BlockHash) return false
            return blockIndex == other.blockIndex &&
                blockSha256.contentEquals(other.blockSha256)
        }

        override fun hashCode(): Int = 31 * blockIndex + blockSha256.contentHashCode()
    }

    data class Done(
        val fileSha256: ByteArray,
    ) : DecodedTransferFrame {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Done) return false
            return fileSha256.contentEquals(other.fileSha256)
        }

        override fun hashCode(): Int = fileSha256.contentHashCode()
    }

    data class Abort(
        val reason: String,
    ) : DecodedTransferFrame
}

object TransferWireCodec {
    const val FRAME_HELLO: Byte = 0x01
    const val FRAME_RESUME: Byte = 0x02
    const val FRAME_DATA: Byte = 0x03
    const val FRAME_B_ACK: Byte = 0x04
    const val FRAME_DONE: Byte = 0x05
    const val FRAME_ABORT: Byte = 0x06
    const val FRAME_B_HASH: Byte = 0x07

    const val ACK_OK: Byte = 0x01
    const val ACK_RETRY: Byte = 0x02
    const val ACK_FINAL_OK: Byte = 0x03

    private const val SHA256_BYTES = 32
    private const val DATA_HEADER_BYTES = 8 // type(1) + blockIdx(4) + frameInBlock(1) + dataLen(2)
    private const val B_ACK_FRAME_BYTES = 1 + 4 + 1 + SHA256_BYTES
    private const val B_HASH_FRAME_BYTES = 1 + 4 + SHA256_BYTES

    fun encodeHelloFrame(payload: HelloWirePayload): ByteArray =
        encodeJsonFrame(FRAME_HELLO, AppJson.encodeToString(payload))

    fun encodeResumeFrame(payload: ResumeWirePayload): ByteArray =
        encodeJsonFrame(FRAME_RESUME, AppJson.encodeToString(payload))

    fun encodeDataFrame(
        blockIndex: Int,
        frameInBlock: Int,
        data: ByteArray,
        offset: Int = 0,
        length: Int = data.size,
    ): ByteArray {
        require(length in 0..65_535) { "Frame payload out of range: $length" }
        require(frameInBlock in 0..255) { "frameInBlock out of range: $frameInBlock" }
        return ByteBuffer.allocate(DATA_HEADER_BYTES + length)
            .put(FRAME_DATA)
            .putInt(blockIndex)
            .put(frameInBlock.toByte())
            .putShort(length.toShort())
            .put(data, offset, length)
            .array()
    }

    fun encodeBlockHashFrame(
        blockIndex: Int,
        blockSha256: ByteArray,
    ): ByteArray {
        val hash32 =
            if (blockSha256.size == SHA256_BYTES) {
                blockSha256
            } else {
                ByteArray(SHA256_BYTES).also { dest ->
                    System.arraycopy(blockSha256, 0, dest, 0, minOf(blockSha256.size, SHA256_BYTES))
                }
            }
        return ByteBuffer.allocate(B_HASH_FRAME_BYTES)
            .put(FRAME_B_HASH)
            .putInt(blockIndex)
            .put(hash32)
            .array()
    }

    fun encodeBlockAckFrame(
        blockIndex: Int,
        status: Byte,
        blockSha256: ByteArray = ByteArray(SHA256_BYTES),
    ): ByteArray {
        val hash32 =
            if (blockSha256.size == SHA256_BYTES) {
                blockSha256
            } else {
                ByteArray(SHA256_BYTES).also { dest ->
                    System.arraycopy(blockSha256, 0, dest, 0, minOf(blockSha256.size, SHA256_BYTES))
                }
            }
        return ByteBuffer.allocate(B_ACK_FRAME_BYTES)
            .put(FRAME_B_ACK)
            .putInt(blockIndex)
            .put(status)
            .put(hash32)
            .array()
    }

    fun encodeDoneFrame(fileSha256: ByteArray = ByteArray(SHA256_BYTES)): ByteArray {
        val hash32 =
            if (fileSha256.size == SHA256_BYTES) {
                fileSha256
            } else {
                ByteArray(SHA256_BYTES).also { dest ->
                    System.arraycopy(fileSha256, 0, dest, 0, minOf(fileSha256.size, SHA256_BYTES))
                }
            }
        return ByteBuffer.allocate(1 + SHA256_BYTES)
            .put(FRAME_DONE)
            .put(hash32)
            .array()
    }

    fun encodeAbortFrame(reason: String): ByteArray = encodeJsonFrame(FRAME_ABORT, reason)

    fun decodeFrame(bytes: ByteArray): DecodedTransferFrame? {
        if (bytes.isEmpty()) return null
        return when (bytes[0]) {
            FRAME_HELLO -> {
                val json = bytes.decodeToString(startIndex = 1)
                runCatching { AppJson.decodeFromString<HelloWirePayload>(json) }
                    .getOrNull()
                    ?.let { DecodedTransferFrame.Hello(it) }
            }
            FRAME_RESUME -> {
                val json = bytes.decodeToString(startIndex = 1)
                runCatching { AppJson.decodeFromString<ResumeWirePayload>(json) }
                    .getOrNull()
                    ?.let { DecodedTransferFrame.Resume(it) }
            }
            FRAME_DATA -> decodeDataFrame(bytes)
            FRAME_B_ACK -> decodeBlockAckFrame(bytes)
            FRAME_B_HASH -> decodeBlockHashFrame(bytes)
            FRAME_DONE -> {
                if (bytes.size < 1 + SHA256_BYTES) {
                    null
                } else {
                    DecodedTransferFrame.Done(bytes.copyOfRange(1, 1 + SHA256_BYTES))
                }
            }
            FRAME_ABORT -> DecodedTransferFrame.Abort(bytes.decodeToString(startIndex = 1))
            else -> null
        }
    }

    private fun decodeDataFrame(bytes: ByteArray): DecodedTransferFrame.Data? {
        if (bytes.size < DATA_HEADER_BYTES) return null
        val buf = ByteBuffer.wrap(bytes, 1, bytes.size - 1)
        val blockIdx = buf.getInt()
        val frameInBlock = buf.get().toInt() and 0xFF
        val dataLen = buf.getShort().toInt() and 0xFFFF
        val remaining = buf.remaining()
        return if (dataLen > remaining) {
            null
        } else {
            val payload = ByteArray(dataLen)
            buf.get(payload)
            DecodedTransferFrame.Data(blockIdx, frameInBlock, payload)
        }
    }

    private fun decodeBlockHashFrame(bytes: ByteArray): DecodedTransferFrame.BlockHash? {
        if (bytes.size < B_HASH_FRAME_BYTES) return null
        val buf = ByteBuffer.wrap(bytes, 1, bytes.size - 1)
        val blockIdx = buf.getInt()
        val hash = ByteArray(SHA256_BYTES).also { buf.get(it) }
        return DecodedTransferFrame.BlockHash(blockIdx, hash)
    }

    private fun decodeBlockAckFrame(bytes: ByteArray): DecodedTransferFrame.BlockAck? {
        if (bytes.size < B_ACK_FRAME_BYTES) return null
        val buf = ByteBuffer.wrap(bytes, 1, bytes.size - 1)
        val blockIdx = buf.getInt()
        val status = buf.get()
        val hash = ByteArray(SHA256_BYTES).also { buf.get(it) }
        return DecodedTransferFrame.BlockAck(blockIdx, status, hash)
    }

    private fun encodeJsonFrame(
        type: Byte,
        text: String,
    ): ByteArray {
        val body = text.toByteArray(Charsets.UTF_8)
        return ByteArray(1 + body.size).apply {
            this[0] = type
            System.arraycopy(body, 0, this, 1, body.size)
        }
    }

    fun hexToBytes32(hex: String): ByteArray {
        val clean = hex.trim()
        if (clean.length != 64) return ByteArray(SHA256_BYTES)
        val out = ByteArray(SHA256_BYTES)
        val parsed =
            runCatching {
                for (i in 0 until SHA256_BYTES) {
                    out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
                true
            }.getOrDefault(false)
        return if (parsed) out else ByteArray(SHA256_BYTES)
    }
}
