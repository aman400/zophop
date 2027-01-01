package dev.zophop.p2p.handlers

import android.content.Context
import android.os.PowerManager
import android.util.Log
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.DecodedChatWire
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.p2p.CompanionTopicHelper
import dev.zophop.plugin.p2p.P2pChunkPayload
import dev.zophop.plugin.p2p.P2pChunkResumeRequest
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pTypingSignalPayload

/**
 * Narrow capability host exposed to [P2pInboundHandler] implementations.
 */
interface P2pInboundHost {
    val context: Context

    suspend fun onCompanionInbound(inbound: P2pInboundMessage)

    suspend fun onChunk(inbound: P2pInboundMessage, payload: P2pChunkPayload)

    suspend fun onChunkResume(inbound: P2pInboundMessage, request: P2pChunkResumeRequest)

    fun onTyping(peerId: String, isTyping: Boolean)

    suspend fun onProfileSync(inbound: P2pInboundMessage)

    suspend fun onBatchChat(inbound: P2pInboundMessage): Int

    suspend fun onCallSignal(inbound: P2pInboundMessage)

    fun onLiveLocation(peerId: String, topic: String, body: String)

    suspend fun onFileTransferSignal(inbound: P2pInboundMessage)

    suspend fun onReaction(inbound: P2pInboundMessage, reaction: DecodedChatWire.Reaction)

    suspend fun onDelete(inbound: P2pInboundMessage, delete: DecodedChatWire.Delete)

    suspend fun onEdit(inbound: P2pInboundMessage, edit: DecodedChatWire.Edit)

    suspend fun onMiniAppEnvelope(
        inbound: P2pInboundMessage,
        envelope: DecodedChatWire.MiniAppEnvelope,
    ) {}

    suspend fun onChatMessage(inbound: P2pInboundMessage, message: DecodedChatWire.Message): Int
}

/**
 * Self-contained handler for a single inbound P2P topic or wire packet category.
 */
interface P2pInboundHandler {
    fun canHandle(inbound: P2pInboundMessage): Boolean

    suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int
}

/**
 * Priority-ordered router that dispatches inbound P2P messages to the first matching [P2pInboundHandler].
 */
class P2pInboundRouter(
    private val handlers: List<P2pInboundHandler>,
    private val fallbackHandler: P2pInboundHandler,
) {
    suspend fun dispatch(inbound: P2pInboundMessage, host: P2pInboundHost): Int {
        val handler = handlers.firstOrNull { it.canHandle(inbound) } ?: fallbackHandler
        return handler.handle(inbound, host)
    }

    companion object {
        val default: P2pInboundRouter by lazy {
            P2pInboundRouter(
                handlers =
                    listOf(
                        CompanionTopicInboundHandler,
                        ChunkSignalInboundHandler,
                        ChunkResumeInboundHandler,
                        TypingSignalInboundHandler,
                        ProfileSyncInboundHandler,
                        BatchChatInboundHandler,
                        CallSignalInboundHandler,
                        LiveLocationInboundHandler,
                        FileTransferSignalInboundHandler,
                    ),
                fallbackHandler = ChatWireInboundHandler,
            )
        }
    }
}

private inline fun <T> withPartialWakeLock(
    context: Context,
    tag: String,
    timeoutMs: Long = 30_000L,
    block: () -> T,
): T {
    val powerManager = context.getSystemService(PowerManager::class.java)
    val wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag)
    wakeLock?.acquire(timeoutMs)
    return try {
        block()
    } finally {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock.release()
            }
        }
    }
}

internal object CompanionTopicInboundHandler : P2pInboundHandler {
    override fun canHandle(inbound: P2pInboundMessage): Boolean =
        CompanionTopicHelper.isCompanionTopic(inbound.topic)

    override suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int {
        host.onCompanionInbound(inbound)
        return 0
    }
}

internal object ChunkSignalInboundHandler : P2pInboundHandler {
    override fun canHandle(inbound: P2pInboundMessage): Boolean =
        inbound.topic.equals(P2pConstants.CHUNK_SIGNAL_TOPIC, ignoreCase = true)

    override suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int {
        val chunkPayload =
            runCatching { AppJson.decodeFromString<P2pChunkPayload>(inbound.body) }.getOrNull()
        if (chunkPayload != null) {
            host.onChunk(inbound, chunkPayload)
        }
        return 0
    }
}

internal object ChunkResumeInboundHandler : P2pInboundHandler {
    override fun canHandle(inbound: P2pInboundMessage): Boolean =
        inbound.topic.equals(P2pConstants.CHUNK_RESUME_TOPIC, ignoreCase = true)

    override suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int {
        val resumeReq =
            runCatching { AppJson.decodeFromString<P2pChunkResumeRequest>(inbound.body) }.getOrNull()
        if (resumeReq != null) {
            host.onChunkResume(inbound, resumeReq)
        }
        return 0
    }
}

internal object TypingSignalInboundHandler : P2pInboundHandler {
    override fun canHandle(inbound: P2pInboundMessage): Boolean =
        inbound.topic.equals(P2pConstants.TYPING_SIGNAL_TOPIC, ignoreCase = true)

    override suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int {
        val typingPayload =
            runCatching { AppJson.decodeFromString<P2pTypingSignalPayload>(inbound.body) }.getOrNull()
        host.onTyping(inbound.peerId, typingPayload?.isTyping ?: true)
        return 0
    }
}

internal object ProfileSyncInboundHandler : P2pInboundHandler {
    override fun canHandle(inbound: P2pInboundMessage): Boolean =
        inbound.topic.equals(P2pConstants.PROFILE_SYNC_TOPIC, ignoreCase = true)

    override suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int {
        host.onProfileSync(inbound)
        return 0
    }
}

internal object BatchChatInboundHandler : P2pInboundHandler {
    override fun canHandle(inbound: P2pInboundMessage): Boolean =
        inbound.topic.equals(P2pConstants.DIRECT_CHAT_BATCH_TOPIC, ignoreCase = true)

    override suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int =
        host.onBatchChat(inbound)
}

internal object CallSignalInboundHandler : P2pInboundHandler {
    override fun canHandle(inbound: P2pInboundMessage): Boolean =
        inbound.topic.equals(P2pConstants.CALL_SIGNAL_TOPIC, ignoreCase = true)

    override suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int {
        withPartialWakeLock(host.context, "ZopHop:P2pCallWakeLock") {
            host.onCallSignal(inbound)
        }
        return 0
    }
}

internal object LiveLocationInboundHandler : P2pInboundHandler {
    private val topics =
        setOf(
            P2pConstants.LIVE_LOCATION_UPDATE_TOPIC,
            P2pConstants.LIVE_LOCATION_REQUEST_TOPIC,
            P2pConstants.LIVE_LOCATION_WATCH_TOPIC,
            P2pConstants.LIVE_LOCATION_STOP_TOPIC,
        )

    override fun canHandle(inbound: P2pInboundMessage): Boolean =
        topics.any { inbound.topic.equals(it, ignoreCase = true) }

    override suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int {
        host.onLiveLocation(inbound.peerId, inbound.topic, inbound.body)
        return 0
    }
}

internal object FileTransferSignalInboundHandler : P2pInboundHandler {
    override fun canHandle(inbound: P2pInboundMessage): Boolean =
        inbound.topic.equals(P2pConstants.FILE_TRANSFER_SIGNAL_TOPIC, ignoreCase = true)

    override suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int {
        withPartialWakeLock(host.context, "ZopHop:P2pFileTransferWakeLock") {
            host.onFileTransferSignal(inbound)
        }
        return 0
    }
}

internal object ChatWireInboundHandler : P2pInboundHandler {
    private const val TAG = "P2pInboundRouter"

    override fun canHandle(inbound: P2pInboundMessage): Boolean = true

    override suspend fun handle(inbound: P2pInboundMessage, host: P2pInboundHost): Int {
        val decoded = ChatRichContentCodec.decodeWireBody(inbound.body)
        val messageDecoded =
            when {
                decoded is DecodedChatWire.Invalid -> {
                    Log.w(TAG, "Dropped invalid rich P2P payload from ${inbound.peerId}: ${decoded.reason}")
                    null
                }
                decoded is DecodedChatWire.Reaction -> {
                    host.onReaction(inbound, decoded)
                    null
                }
                decoded is DecodedChatWire.Delete -> {
                    host.onDelete(inbound, decoded)
                    null
                }
                decoded is DecodedChatWire.Edit -> {
                    host.onEdit(inbound, decoded)
                    null
                }
                decoded is DecodedChatWire.MiniAppEnvelope -> {
                    host.onMiniAppEnvelope(inbound, decoded)
                    null
                }
                isControlTopic(inbound.topic) -> null
                else -> decoded as? DecodedChatWire.Message
            } ?: return 0
        return host.onChatMessage(inbound, messageDecoded)
    }

    private fun isControlTopic(topic: String): Boolean =
        topic.equals(ChatRichLimits.REACTION_TOPIC, ignoreCase = true) ||
            topic.equals(ChatRichLimits.DELETE_TOPIC, ignoreCase = true) ||
            topic.equals(ChatRichLimits.EDIT_TOPIC, ignoreCase = true) ||
            topic.equals(ChatRichLimits.MINI_APP_ENVELOPE_TOPIC, ignoreCase = true)
}
