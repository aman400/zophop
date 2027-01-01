package dev.zophop.bridge

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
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
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.feature.calls.domain.IceServerConfigParser
import dev.zophop.feature.chat.transfer.FileTransferBridge
import dev.zophop.feature.chat.transfer.FileTransferCoordinator
import dev.zophop.feature.chat.transfer.TransferIceConfig
import dev.zophop.feature.chat.transfer.TransferIceServer
import dev.zophop.feature.chat.transfer.TransferSignalCodec
import dev.zophop.feature.chat.transfer.TransferSignalPacket
import dev.zophop.feature.chat.transfer.TransferUiStateUpdate
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.P2pConstants
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
@Suppress("LongParameterList")
class AppFileTransferBridge
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val p2pServiceManager: P2pServiceManager,
        private val chatRepository: ChatRepository,
        private val settingsRepository: SettingsRepository,
        private val coordinatorProvider: Provider<FileTransferCoordinator>,
    ) : FileTransferBridge {
        private val appContext = context.applicationContext ?: context
        private val stateUpdateMutex = Mutex()
        private val lastProgressDbWriteMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

        init {
            p2pServiceManager.setInboundFileTransferSignalListener { inbound ->
                val packet = TransferSignalCodec.decode(inbound.body) ?: return@setInboundFileTransferSignalListener
                coordinatorProvider.get().onInboundSignal(
                    senderPeerId = inbound.peerId,
                    senderName = inbound.peerName,
                    packet = packet,
                )
            }
            p2pServiceManager.p2pFileTransferHandler =
                object : P2pServiceManager.P2pFileTransferHandler {
                    override fun isTransferActiveForMessage(messageId: String): Boolean =
                        coordinatorProvider.get().isTransferActiveForMessage(messageId)

                    override fun startOutgoingTransfer(
                        peerId: String,
                        messageId: String,
                        mediaId: String,
                        fileName: String,
                        mimeType: String,
                        messageType: String,
                        caption: String,
                        sizeBytes: Long,
                        sha256: String,
                        transferId: String,
                    ): Boolean =
                        coordinatorProvider.get().startOutgoingTransfer(
                            peerId = peerId,
                            messageId = messageId,
                            mediaId = mediaId,
                            fileName = fileName,
                            mimeType = mimeType,
                            messageType = messageType,
                            caption = caption,
                            sizeBytes = sizeBytes,
                            sha256 = sha256,
                            transferId = transferId,
                        )

                    override fun pauseByMessageId(messageId: String): Boolean =
                        coordinatorProvider.get().pauseByMessageId(messageId)

                    override fun cancelByMessageId(messageId: String) {
                        coordinatorProvider.get().cancelByMessageId(messageId)
                    }

                    override suspend fun sendCancelSignal(
                        peerId: String,
                        transferId: String,
                        mediaId: String,
                        messageId: String,
                        reason: String,
                    ): Result<String> =
                        coordinatorProvider.get().sendCancelSignal(
                            peerId = peerId,
                            transferId = transferId,
                            mediaId = mediaId,
                            messageId = messageId,
                            reason = reason,
                        )

                    override suspend fun requestResumeFromPeer(
                        peerId: String,
                        transferId: String,
                        mediaId: String,
                        messageId: String,
                    ): Result<String> =
                        coordinatorProvider.get().requestResumeFromPeer(
                            peerId = peerId,
                            transferId = transferId,
                            mediaId = mediaId,
                            messageId = messageId,
                        )
                }
        }

        override suspend fun sendTransferSignal(
            peerId: String,
            packet: TransferSignalPacket,
        ): Result<String> =
            p2pServiceManager.sendFileTransferSignalToPeer(
                peerId = peerId,
                body = TransferSignalCodec.encode(packet),
            )

        override fun getIceConfig(): TransferIceConfig {
            val settings = settingsRepository.getSettings()
            val callConfig =
                IceServerConfigParser.buildIceConfig(
                    enabled = settings.p2pCallIceEnabled,
                    stunUrlsRaw = settings.p2pCallStunUrls,
                    turnUrlRaw = settings.p2pCallTurnUrl,
                    turnUsername = settings.p2pCallTurnUsername,
                    turnPassword = settings.p2pCallTurnPassword,
                    forceRelay = settings.p2pCallForceRelay,
                )
            return TransferIceConfig(
                iceServers =
                    callConfig.iceServers.map { server ->
                        TransferIceServer(
                            urls = server.urls,
                            username = server.username,
                            credential = server.credential,
                        )
                    },
                forceRelay = callConfig.forceRelay,
            )
        }

        override suspend fun isPeerReachableForP2p(peerId: String): Boolean =
            p2pServiceManager.isPeerReachableForDirectP2p(peerId)

        override suspend fun hasCompletedMedia(
            mediaId: String,
            expectedSha256: String,
        ): Boolean {
            val normalizedExpected = expectedSha256.trim()
            return when {
                mediaId.isBlank() || !ChatMediaStore.hasMedia(appContext, mediaId) -> false
                normalizedExpected.isBlank() -> true
                else -> {
                    val digest = MessageDigest.getInstance("SHA-256")
                    val digestOut =
                        object : OutputStream() {
                            override fun write(b: Int) {
                                digest.update(b.toByte())
                            }

                            override fun write(b: ByteArray, off: Int, len: Int) {
                                digest.update(b, off, len)
                            }
                        }
                    if (!ChatMediaStore.decryptToStream(appContext, mediaId, digestOut)) {
                        false
                    } else {
                        val actualSha = digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
                        actualSha.equals(normalizedExpected, ignoreCase = true)
                    }
                }
            }
        }

        override suspend fun ensureInboundMessageRecord(
            senderPeerId: String,
            senderName: String,
            packet: TransferSignalPacket,
        ): String {
            val existing = chatRepository.getMessageById(packet.messageId)
            if (existing != null) return existing.id

            val displayName = p2pServiceManager.resolvePeerDisplayName(senderPeerId, senderName)
            val resolvedChatId =
                chatRepository.getChatIdForPeer(senderPeerId)?.takeIf { it.isNotBlank() }
                    ?: "p2p:${senderPeerId.trim()}"
            val msgType = packet.messageType.ifBlank { inferMessageType(packet.mimeType) }
            val payload =
                ChatRichPayload(
                    mediaId = packet.mediaId,
                    fileName = packet.fileName.ifBlank { "attachment" },
                    mimeType = packet.mimeType.ifBlank { "application/octet-stream" },
                    sizeBytes = packet.sizeBytes,
                    sha256 = packet.sha256,
                    transferStatus = "NEGOTIATING",
                    transferId = packet.transferId,
                    transferMode = "P2P_WEBRTC",
                    chunkSize = ChatRichLimits.WEBRTC_BLOCK_SIZE_BYTES,
                )
            val entity =
                ChatMessageEntity(
                    id = packet.messageId,
                    chatId = resolvedChatId,
                    chatTitle = displayName,
                    sender = displayName,
                    body = packet.caption,
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = senderPeerId,
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                    messageType = msgType,
                    payloadJson = ChatRichContentCodec.encodePayload(payload),
                )
            if (chatRepository.saveMessageIfAbsent(entity)) {
                val unread = runCatching { chatRepository.getUnreadMessagesForChat(resolvedChatId, limit = 10) }.getOrNull().orEmpty()
                ChatNotificationHelper.dispatchChatNotification(
                    context = appContext,
                    mode = ChatNotifyMode.HIGH,
                    chatId = resolvedChatId,
                    displayTitle = displayName,
                    latestMessage = entity,
                    unreadMessages = unread,
                )
            }
            return entity.id
        }

        override suspend fun updateTransferState(update: TransferUiStateUpdate) {
            stateUpdateMutex.withLock {
                val existingMsg = chatRepository.getMessageById(update.messageId) ?: return
                val existingPayload =
                    ChatRichContentCodec.parsePayload(existingMsg.payloadJson)
                        ?: ChatRichPayload(mediaId = update.mediaId)
                val existingStatus = ChatTransferState.normalizeStatus(existingPayload.transferStatus)
                val incomingStatus = ChatTransferState.normalizeStatus(update.status)
                val isAlreadyCompleted = existingStatus in ChatTransferState.COMPLETED_STATUSES
                val incomingIsCompleted = incomingStatus in ChatTransferState.COMPLETED_STATUSES
                if (isAlreadyCompleted && !incomingIsCompleted) {
                    return
                }
                // Throttle steady-state TRANSFERRING DB writes to avoid SQLite/Room invalidation storms
                // that cause the chat list to hang during active file/video uploads.
                val nowMs = System.currentTimeMillis()
                val isSteadyTransferTick =
                    existingStatus == "TRANSFERRING" &&
                        incomingStatus == "TRANSFERRING" &&
                        (update.totalBlocks <= 0 || update.completedBlocks < update.totalBlocks)
                if (isSteadyTransferTick) {
                    val lastWrite = lastProgressDbWriteMs[update.messageId] ?: 0L
                    if (nowMs - lastWrite < PROGRESS_DB_WRITE_THROTTLE_MS) {
                        return
                    }
                }
                if (incomingStatus == "TRANSFERRING") {
                    lastProgressDbWriteMs[update.messageId] = nowMs
                } else {
                    lastProgressDbWriteMs.remove(update.messageId)
                }
                val resolvedTotalBlocks =
                    if (update.totalBlocks > 0) update.totalBlocks else existingPayload.totalChunks
                val resolvedCompletedBlocks =
                    when {
                        update.status == "CANCELLED" -> 0
                        update.status == "COMPLETED" ->
                            if (update.completedBlocks > 0) {
                                update.completedBlocks
                            } else {
                                maxOf(resolvedTotalBlocks, existingPayload.completedChunks)
                            }
                        update.completedBlocks > 0 -> update.completedBlocks
                        else -> existingPayload.completedChunks
                    }
                val resolvedBytesTransferred =
                    when {
                        update.status == "CANCELLED" -> 0L
                        update.status == "COMPLETED" && update.totalBytes > 0L -> update.totalBytes
                        update.bytesTransferred > 0L -> update.bytesTransferred
                        else -> existingPayload.bytesTransferred
                    }
                val updatedPayload =
                    existingPayload.copy(
                        transferStatus = update.status,
                        transferId = update.transferId.ifBlank { existingPayload.transferId },
                        transferMode = "P2P_WEBRTC",
                        bytesTransferred = resolvedBytesTransferred,
                        completedChunks = resolvedCompletedBlocks,
                        totalChunks = resolvedTotalBlocks,
                    )
                chatRepository.updateMessagePayloadJson(
                    messageId = existingMsg.id,
                    payloadJson = ChatRichContentCodec.encodePayload(updatedPayload),
                )
                applyQueueUpdateForTransferState(existingMsg, updatedPayload, update)
            }
        }

        private suspend fun applyQueueUpdateForTransferState(
            existingMsg: ChatMessageEntity,
            updatedPayload: ChatRichPayload,
            update: TransferUiStateUpdate,
        ) {
            when (update.status) {
                "COMPLETED" -> {
                    val shouldUpdateStatus =
                        existingMsg.deliveryStatus != ChatDeliveryStatus.READ &&
                            (existingMsg.deliveryStatus != ChatDeliveryStatus.DELIVERED || existingMsg.errorMessage.isNotBlank())
                    if (shouldUpdateStatus) {
                        chatRepository.updateQueueState(
                            messageId = existingMsg.id,
                            status = ChatDeliveryStatus.DELIVERED,
                            errorMessage = "",
                            retryAttemptCount = existingMsg.retryAttemptCount,
                            nextRetryAtMs = 0L,
                            queueDeadlineMs = existingMsg.queueDeadlineMs,
                        )
                    }
                    if (!update.isSender) {
                        if (existingMsg.isRead && existingMsg.targetPeerId.isNotBlank()) {
                            runCatching {
                                p2pServiceManager.sendReadReceiptForMessage(
                                    peerId = existingMsg.targetPeerId,
                                    messageId = existingMsg.id,
                                )
                            }
                        }
                        runCatching {
                            dev.zophop.worker.immich.ImmichUploadScheduler.enqueueAutoSaveIfEnabled(
                                context = appContext,
                                settingsRepository = settingsRepository,
                                mediaId = updatedPayload.mediaId,
                                fileName = updatedPayload.fileName,
                                mimeType = updatedPayload.mimeType,
                                messageType = existingMsg.messageType,
                                createdAtMillis = existingMsg.timestamp,
                            )
                        }
                    }
                }
                "FAILED", "CANCELLED" -> {
                    val defaultReason =
                        if (update.isSender) {
                            "Transfer ${update.status.lowercase()} • Tap to retry"
                        } else {
                            "Transfer ${update.status.lowercase()}"
                        }
                    chatRepository.updateQueueState(
                        messageId = existingMsg.id,
                        status = ChatDeliveryStatus.FAILED,
                        errorMessage = update.reason.ifBlank { defaultReason },
                        retryAttemptCount = existingMsg.retryAttemptCount,
                        nextRetryAtMs = 0L,
                        queueDeadlineMs = existingMsg.queueDeadlineMs,
                    )
                }
                "PAUSED" -> {
                    if (update.isSender) {
                        if (update.userPaused) {
                            chatRepository.updateQueueState(
                                messageId = existingMsg.id,
                                status = ChatDeliveryStatus.FAILED,
                                errorMessage = update.reason.ifBlank { "Paused • Tap to resume" },
                                retryAttemptCount = existingMsg.retryAttemptCount,
                                nextRetryAtMs = 0L,
                                queueDeadlineMs = existingMsg.queueDeadlineMs,
                            )
                        } else {
                            chatRepository.updateQueueState(
                                messageId = existingMsg.id,
                                status = ChatDeliveryStatus.QUEUED,
                                errorMessage = update.reason.ifBlank { "Paused • Waiting for peer" },
                                retryAttemptCount = existingMsg.retryAttemptCount,
                                nextRetryAtMs = System.currentTimeMillis() + PAUSED_RETRY_INTERVAL_MS,
                                queueDeadlineMs = existingMsg.queueDeadlineMs,
                            )
                        }
                    } else {
                        chatRepository.updateQueueState(
                            messageId = existingMsg.id,
                            status = ChatDeliveryStatus.DELIVERED,
                            errorMessage = update.reason.ifBlank { "Paused • Tap to resume" },
                            retryAttemptCount = existingMsg.retryAttemptCount,
                            nextRetryAtMs = 0L,
                            queueDeadlineMs = existingMsg.queueDeadlineMs,
                        )
                    }
                }
                "NEGOTIATING", "CONNECTING", "PREPARING", "DOWNLOADING", "UPLOADING", "TRANSFERRING" -> {
                    if (!update.isSender &&
                        (existingMsg.deliveryStatus == ChatDeliveryStatus.FAILED || existingMsg.errorMessage.isNotBlank())
                    ) {
                        chatRepository.updateQueueState(
                            messageId = existingMsg.id,
                            status = ChatDeliveryStatus.DELIVERED,
                            errorMessage = "",
                            retryAttemptCount = existingMsg.retryAttemptCount,
                            nextRetryAtMs = 0L,
                            queueDeadlineMs = existingMsg.queueDeadlineMs,
                        )
                    }
                    if (!update.isSender) {
                        runCatching {
                            dev.zophop.worker.immich.ImmichUploadScheduler.enqueueAutoSaveIfEnabled(
                                context = appContext,
                                settingsRepository = settingsRepository,
                                mediaId = updatedPayload.mediaId,
                                fileName = updatedPayload.fileName,
                                mimeType = updatedPayload.mimeType,
                                messageType = existingMsg.messageType,
                                createdAtMillis = existingMsg.timestamp,
                            )
                        }
                    }
                }
            }
        }

        override suspend fun onResumeRequestedByPeer(
            peerId: String,
            packet: TransferSignalPacket,
        ) {
            val msg = chatRepository.getMessageById(packet.messageId) ?: return
            if (msg.direction != ChatDirection.OUTGOING) return
            p2pServiceManager.retryChatMessage(msg.id)
        }

        override suspend fun onPeerCancelledInactiveTransfer(
            peerId: String,
            packet: TransferSignalPacket,
        ) {
            val msg = chatRepository.getMessageById(packet.messageId) ?: return
            val isIncoming = msg.direction == ChatDirection.INCOMING
            val existingPayload = ChatRichContentCodec.parsePayload(msg.payloadJson)
            val alreadyDone =
                existingPayload != null &&
                    ChatTransferState.normalizeStatus(existingPayload.transferStatus) in
                    ChatTransferState.COMPLETED_STATUSES &&
                    ChatMediaStore.hasMedia(appContext, existingPayload.mediaId)
            if (isIncoming && !alreadyDone && packet.mediaId.isNotBlank()) {
                ChatMediaStore.deleteMedia(appContext, packet.mediaId)
            }
            updateTransferState(
                TransferUiStateUpdate(
                    messageId = msg.id,
                    mediaId = packet.mediaId.ifBlank { existingPayload?.mediaId.orEmpty() },
                    transferId = packet.transferId,
                    status = "CANCELLED",
                    isSender = !isIncoming,
                    totalBytes = existingPayload?.sizeBytes ?: packet.sizeBytes,
                    reason = packet.reason.ifBlank { "Cancelled by peer" },
                ),
            )
        }

        override suspend fun onP2pTransferExhausted(
            messageId: String,
            peerId: String,
            reason: String,
        ) {
            p2pServiceManager.handleP2pTransferExhausted(messageId, peerId, reason)
        }

        private fun inferMessageType(mimeType: String): String {
            val lower = mimeType.trim().lowercase()
            return when {
                lower.startsWith("image/") -> ChatMessageType.PHOTO
                lower.startsWith("video/") -> ChatMessageType.VIDEO
                lower.startsWith("audio/") -> ChatMessageType.AUDIO
                else -> ChatMessageType.FILE
            }
        }

        private companion object {
            private const val PAUSED_RETRY_INTERVAL_MS = 60_000L
            private const val PROGRESS_DB_WRITE_THROTTLE_MS = 1_000L
        }
    }
