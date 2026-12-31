package dev.zophop.desktop

import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.DecodedChatWire
import dev.zophop.domain.model.AppJson
import dev.zophop.feature.calls.domain.CallSignalCodec
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionCommandPacket
import dev.zophop.plugin.p2p.CompanionCommandType
import dev.zophop.plugin.p2p.CompanionPairConfirmPacket
import dev.zophop.plugin.p2p.CompanionTopicHelper
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pMessageSendRequest
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pTypingSignalPayload
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds

internal fun DesktopAppContainer.updateTypingState(
    peerId: String,
    isTyping: Boolean,
) {
    val now = System.currentTimeMillis()
    typingExpiryJobs.remove(peerId)?.cancel()
    if (isTyping) {
        remoteTypingMap[peerId] = now + TYPING_STATE_TTL_MS
        typingExpiryJobs[peerId] =
            scope.launch {
                delay(TYPING_STATE_TTL_MS.milliseconds)
                val expireAt = remoteTypingMap[peerId]
                if (expireAt != null && System.currentTimeMillis() >= expireAt) {
                    remoteTypingMap.remove(peerId)
                    publishActiveTypingMap(System.currentTimeMillis())
                }
                typingExpiryJobs.remove(peerId)
            }
    } else {
        remoteTypingMap.remove(peerId)
    }
    publishActiveTypingMap(now)
}

internal fun DesktopAppContainer.publishActiveTypingMap(now: Long) {
    mutableRemoteTypingState.value =
        remoteTypingMap.entries
            .filter { it.value > now }
            .associate { it.key to true }
}

suspend fun DesktopAppContainer.sendTypingSignal(
    peer: P2pPeerConfig,
    chatId: String,
    isTyping: Boolean,
): Result<Unit> =
    withContext(Dispatchers.IO) {
        if (companionClient.isCompanionMode()) {
            return@withContext companionClient.sendCommand(
                CompanionCommandPacket(
                    commandType = CompanionCommandType.SET_TYPING,
                    chatId = chatId,
                    targetPeerId = peer.peerId,
                    isTyping = isTyping,
                ),
            )
        }
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val json = TypingJson.encodeToString(P2pTypingSignalPayload(chatId = chatId, isTyping = isTyping))
        val outcome =
            p2pClient.sendMessage(
                P2pMessageSendRequest(
                    peer = peer,
                    localIdentity = identity,
                    topic = P2pConstants.TYPING_SIGNAL_TOPIC,
                    body = json,
                    messageId = UUID.randomUUID().toString(),
                    requireVpn = false,
                    timeoutSeconds = TYPING_SIGNAL_TIMEOUT_SECONDS,
                ),
            )
        if (outcome.isSuccess) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Failed to send typing signal" }))
        }
    }

fun DesktopAppContainer.mediaTargetFile(
    mediaId: String,
    preferredFileName: String = "",
): File = resolveDesktopMediaTargetFile(mediaDir, mediaId, preferredFileName)

fun DesktopAppContainer.resolveMediaFile(
    mediaId: String,
    preferredFileName: String = "",
): File? {
    if (mediaId.isBlank()) return null
    val safeId = mediaId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    val candidates =
        buildList {
            if (preferredFileName.isNotBlank()) {
                add(mediaTargetFile(mediaId, preferredFileName))
            }
            add(File(mediaDir, safeId))
        }
    candidates.firstOrNull { it.exists() && it.isFile }?.let { return it }
    return mediaDir.listFiles()?.firstOrNull { it.isFile && (it.name == safeId || it.name.startsWith("$safeId.")) }
}

fun DesktopAppContainer.saveMediaBytes(
    mediaId: String,
    fileName: String,
    bytes: ByteArray,
): File {
    mediaDir.mkdirs()
    val outFile = mediaTargetFile(mediaId, fileName)
    outFile.writeBytes(bytes)
    return outFile
}

internal suspend fun DesktopAppContainer.handleInboundP2pMessage(msg: P2pInboundMessage): Int {
    if (msg.topic.equals(P2pConstants.COMPANION_PAIR_CONFIRM_TOPIC, ignoreCase = true)) {
        val staged = pendingInboundCompanionTransition
        if (staged != null && staged.primaryPeer.peerId.equals(msg.peerId, ignoreCase = true)) {
            pendingInboundCompanionTransition = null
            val confirm = runCatching { AppJson.decodeFromString<CompanionPairConfirmPacket>(msg.body) }.getOrNull()
            if (confirm != null && confirm.status.equals("APPROVED", ignoreCase = true)) {
                val approvedTransition =
                    staged.copy(
                        approvedEpochId = confirm.epochId,
                        approvedCapabilities = confirm.capabilities.toSet().ifEmpty { CompanionCapability.DEFAULT_CAPABILITIES },
                    )
                companionClient.sendUnlinkBestEffort(excludingPeerId = approvedTransition.primaryPeer.peerId)
                val reloadCallback = onRequestStorageReload
                if (reloadCallback != null) {
                    val currentSettings = settingsRepository.getSettings()
                    settingsRepository.saveSettings(
                        DesktopCompanionClient.companionPendingSettings(
                            settings = currentSettings,
                            primaryPeerId = approvedTransition.primaryPeer.peerId,
                            primaryDeviceName =
                                approvedTransition.primaryPeer.name.ifBlank { approvedTransition.primaryPeer.deviceName },
                        ),
                    )
                    reloadCallback(true, approvedTransition)
                    return 1
                } else {
                    runCatching {
                        DesktopCompanionClient.seedCompanionStorage(
                            appDirRoot = appDirRoot,
                            localIdentity = approvedTransition.localIdentity,
                            primaryPeer = approvedTransition.primaryPeer,
                            avatarBase64 = approvedTransition.avatarBase64,
                            coverBase64 = approvedTransition.coverBase64,
                        )
                    }
                    companionClient.restoreApprovedState(
                        primaryPeerId = approvedTransition.primaryPeer.peerId,
                        primaryDeviceName =
                            approvedTransition.primaryPeer.name.ifBlank { approvedTransition.primaryPeer.deviceName },
                        epochId = approvedTransition.approvedEpochId,
                        capabilities = approvedTransition.approvedCapabilities,
                    )
                    onNotify(
                        "Companion Linked",
                        "Syncing with ${approvedTransition.primaryPeer.name.ifBlank { approvedTransition.primaryPeer.deviceName }}...",
                    )
                    companionClient.startAutoSyncMonitor()
                    scope.launch { companionClient.requestInitialOrCatchUpSync(force = true) }
                    return 1
                }
            }
        }
    }
    if (CompanionTopicHelper.isCompanionTopic(msg.topic)) {
        return companionClient.handleInboundCompanionMessage(msg)
    }
    if (msg.topic == P2pConstants.CALL_SIGNAL_TOPIC) {
        val packet = CallSignalCodec.decode(msg.body)
        if (packet != null) {
            callCoordinator.onInboundSignal(
                senderPeerId = msg.peerId,
                senderName = msg.peerName.ifBlank { msg.peerId.take(8) },
                envelopeTimestamp = msg.timestamp,
                packet = packet,
            )
        }
        return 1
    }
    if (msg.topic.equals(P2pConstants.TYPING_SIGNAL_TOPIC, ignoreCase = true)) {
        val typingPayload = runCatching { TypingJson.decodeFromString<P2pTypingSignalPayload>(msg.body) }.getOrNull()
        val isTyping = typingPayload?.isTyping ?: true
        updateTypingState(msg.peerId, isTyping)
        return 0
    }
    if (msg.topic.equals(P2pConstants.PROFILE_SYNC_TOPIC, ignoreCase = true)) {
        handleInboundProfileSync(msg)
        return 0
    }
    if (locationManager.isLiveLocationTopic(msg.topic)) {
        locationManager.handleInboundLocationSignal(msg.peerId, msg.topic, msg.body)
        return 0
    }

    val decoded = ChatRichContentCodec.decodeWireBody(msg.body)
    return when (decoded) {
        is DecodedChatWire.Invalid -> 0
        is DecodedChatWire.Reaction -> {
            val target = chatRepository.getMessageById(decoded.targetMessageId)
            if (target != null) {
                chatRepository.upsertReactionIfNewer(
                    ChatReactionEntity(
                        messageId = decoded.targetMessageId,
                        chatId = target.chatId,
                        reactorPeerId = msg.peerId,
                        reactorName = msg.peerName.ifBlank { msg.peerId.take(8) },
                        emoji = decoded.emoji,
                        isRemoved = decoded.removed,
                        updatedAt = decoded.updatedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        lastEventId = msg.messageId.ifBlank { UUID.randomUUID().toString() },
                        targetPeerId = msg.peerId,
                    ),
                )
            }
            0
        }
        is DecodedChatWire.Delete -> {
            val target = chatRepository.getMessageById(decoded.targetMessageId)
            if (target != null && target.direction == ChatDirection.INCOMING) {
                chatRepository.markMessageDeleted(
                    messageId = decoded.targetMessageId,
                    deletedAt = decoded.deletedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    deletedBy = msg.peerId,
                    pendingDeleteSync = false,
                )
            }
            0
        }
        is DecodedChatWire.Edit -> {
            val target = chatRepository.getMessageById(decoded.targetMessageId)
            val peerMatches =
                target != null &&
                    (target.targetPeerId.isBlank() || target.targetPeerId.equals(msg.peerId, ignoreCase = true))
            val allowByDirection =
                target != null &&
                    (
                        target.direction == ChatDirection.INCOMING ||
                            ChatMarkdownParser.isChecklistOnlyToggle(target.body, decoded.newBody)
                    )
            if (target != null &&
                peerMatches &&
                allowByDirection &&
                !target.isDeleted &&
                target.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)
            ) {
                val editedAt = decoded.editedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
                if (!target.isEdited || editedAt >= target.editedAt) {
                    chatRepository.markMessageEdited(
                        messageId = decoded.targetMessageId,
                        newBody = decoded.newBody,
                        editedAt = editedAt,
                        pendingEditSync = false,
                    )
                }
            }
            0
        }
        is DecodedChatWire.MiniAppEnvelope -> {
            val interceptors =
                dev.zophop.plugin.api.miniapp.MiniAppRegistry
                    .getP2pEnvelopeInterceptors()
                    .filter { it.appId == decoded.appId }
            if (interceptors.isNotEmpty()) {
                val request =
                    dev.zophop.plugin.api.miniapp.P2pMiniAppEnvelope(
                        appId = decoded.appId,
                        peerId = msg.peerId,
                        payloadJson = decoded.payloadJson,
                        direction = "INBOUND",
                    )
                runCatching {
                    dev.zophop.plugin.api.miniapp.RealInterceptorChain.execute(
                        interceptors = interceptors,
                        request = request,
                        circuitBreaker = dev.zophop.plugin.api.miniapp.MiniAppRegistry.circuitBreaker,
                        terminalHandler = { false },
                    )
                }
            }
            0
        }
        is DecodedChatWire.Message -> {
            if (msg.topic.equals(ChatRichLimits.REACTION_TOPIC, ignoreCase = true) ||
                msg.topic.equals(ChatRichLimits.DELETE_TOPIC, ignoreCase = true) ||
                msg.topic.equals(ChatRichLimits.EDIT_TOPIC, ignoreCase = true) ||
                msg.topic.equals(ChatRichLimits.MINI_APP_ENVELOPE_TOPIC, ignoreCase = true)
            ) {
                return 0
            }
            updateTypingState(msg.peerId, false)
            val payload = decoded.payload
            if (payload != null && decoded.mediaBytes != null && decoded.mediaBytes!!.isNotEmpty() && payload.mediaId.isNotBlank()) {
                runCatching { saveMediaBytes(payload.mediaId, payload.fileName, decoded.mediaBytes!!) }
            }
            val chatId = peerChatId(msg.peerId)
            val senderName = msg.peerName.ifBlank { msg.peerId.take(8) }
            val payloadJson = ChatRichContentCodec.encodePayload(payload)
            val msgId = msg.messageId.ifBlank { UUID.randomUUID().toString() }
            chatRepository.saveMessage(
                ChatMessageEntity(
                    id = msgId,
                    chatId = chatId,
                    chatTitle = senderName,
                    sender = senderName,
                    body = decoded.body,
                    topic = msg.topic.ifBlank { P2pConstants.DIRECT_CHAT_TOPIC },
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    targetPeerId = msg.peerId,
                    messageType = decoded.messageType,
                    payloadJson = payloadJson,
                    replyToMessageId = decoded.replyTo?.messageId.orEmpty(),
                    replyToSender = decoded.replyTo?.sender.orEmpty(),
                    replyToPreview = decoded.replyTo?.preview.orEmpty(),
                    replyToType = decoded.replyTo?.messageType.orEmpty(),
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                    timestamp = System.currentTimeMillis(),
                ),
            )
            val preview = ChatRichContentFormatter.formatPreview(decoded.messageType, decoded.body, payloadJson)
            notificationManager.notifyMessage(
                messageId = msgId,
                chatId = chatId,
                senderName = senderName,
                preview = preview.ifBlank { decoded.body },
            )
            onNotify(senderName, preview.ifBlank { decoded.body })
            1
        }
    }
}

suspend fun DesktopAppContainer.sendChatMessage(
    peer: P2pPeerConfig,
    body: String,
    replyTo: ChatMessageEntity? = null,
    messageType: String = ChatMessageType.TEXT,
    payloadJson: String = "",
    mediaBytes: ByteArray? = null,
): Result<Unit> =
    withContext(Dispatchers.IO) {
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val messageId = UUID.randomUUID().toString()
        val chatId = peerChatId(peer.peerId)
        val peerTitle = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId.take(8) }
        val parsedPayload = ChatRichContentCodec.parsePayload(payloadJson)
        if (parsedPayload != null && mediaBytes != null && mediaBytes.isNotEmpty() && parsedPayload.mediaId.isNotBlank()) {
            runCatching { saveMediaBytes(parsedPayload.mediaId, parsedPayload.fileName, mediaBytes) }
        }
        val entity =
            ChatMessageEntity(
                id = messageId,
                chatId = chatId,
                chatTitle = peerTitle,
                sender = identity.deviceName,
                body = body,
                topic = P2pConstants.DIRECT_CHAT_TOPIC,
                sourceType = "P2P",
                direction = ChatDirection.OUTGOING,
                targetPeerId = peer.peerId,
                messageType = messageType,
                payloadJson = payloadJson,
                replyToMessageId = replyTo?.id.orEmpty(),
                replyToSender = replyTo?.sender.orEmpty(),
                replyToPreview = replyTo?.let { ChatRichContentFormatter.formatReplyPreview(it) }.orEmpty(),
                replyToType = replyTo?.messageType.orEmpty(),
                deliveryStatus = ChatDeliveryStatus.PENDING,
                timestamp = System.currentTimeMillis(),
            )
        chatRepository.saveMessage(entity)
        if (companionClient.isCompanionMode()) {
            return@withContext sendCompanionChatMessageHybrid(
                entity = entity,
                peer = peer,
                mediaBytes = mediaBytes,
            )
        }
        val wireBytes =
            mediaBytes?.takeIf { it.isNotEmpty() && it.size <= ChatRichLimits.MAX_INLINE_TRANSFER_BYTES }
        val wireBody =
            runCatching { ChatRichContentCodec.encodeOutgoingMessageWireBody(entity, wireBytes) }
                .getOrElse { body }
        val outcome =
            p2pClient.sendMessage(
                P2pMessageSendRequest(
                    peer = peer,
                    localIdentity = identity,
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    body = wireBody,
                    messageId = messageId,
                ),
            )
        if (outcome.isSuccess) {
            chatRepository.updateDeliveryStatus(messageId, ChatDeliveryStatus.DELIVERED)
            Result.success(Unit)
        } else {
            chatRepository.updateDeliveryStatus(messageId, ChatDeliveryStatus.FAILED, outcome.errorReason)
            Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Failed to send P2P message" }))
        }
    }

/**
 * Stages all selected media messages immediately into the local DB (so albums render in the
 * timeline right away with circular upload indicators) and then compresses/uploads them
 * concurrently with bounded parallelism.
 */
suspend fun DesktopAppContainer.sendMediaBatch(
    peer: P2pPeerConfig,
    files: List<File>,
    caption: String,
    preserveOriginal: Boolean,
    replyTo: ChatMessageEntity? = null,
): Result<Unit> =
    withContext(Dispatchers.IO) {
        if (files.isEmpty()) return@withContext Result.success(Unit)
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val chatId = peerChatId(peer.peerId)
        val peerTitle = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId.take(8) }
        val cleanCaption = caption.trim()
        val photoCount = files.count { DesktopMediaHelper.isImageFile(it) }
        val sharedAlbumId = if (photoCount >= 2) UUID.randomUUID().toString() else ""
        val baseTimestamp = System.currentTimeMillis()
        var nextPhotoIdx = 0

        data class StagedMediaEntry(
            val sourceFile: File,
            val mediaId: String,
            val msgType: String,
            val entity: ChatMessageEntity,
            val albumIndex: Int,
            val albumTotal: Int,
            val albumId: String,
        )

        val stagedEntries =
            files.mapIndexed { idx, file ->
                val mediaId = UUID.randomUUID().toString()
                val isImage = DesktopMediaHelper.isImageFile(file)
                val msgType = if (isImage) ChatMessageType.PHOTO else ChatMessageType.VIDEO
                val aIdx = if (isImage && sharedAlbumId.isNotBlank()) nextPhotoIdx++ else 0
                val aTotal = if (isImage && sharedAlbumId.isNotBlank()) photoCount else 0
                val aId = if (isImage) sharedAlbumId else ""
                val initialPayload =
                    ChatRichPayload(
                        mediaId = mediaId,
                        fileName = file.name,
                        mimeType = DesktopMediaHelper.guessMimeType(file.name),
                        sizeBytes = file.length(),
                        albumId = aId,
                        albumIndex = aIdx,
                        albumTotal = aTotal,
                        transferStatus = dev.zophop.data.ChatTransferState.UPLOADING,
                    )
                val activeReply = if (idx == 0) replyTo else null
                val body =
                    when {
                        idx == 0 && cleanCaption.isNotEmpty() -> cleanCaption
                        isImage -> ""
                        else -> file.name
                    }
                val entity =
                    ChatMessageEntity(
                        id = UUID.randomUUID().toString(),
                        chatId = chatId,
                        chatTitle = peerTitle,
                        sender = identity.deviceName,
                        body = body,
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        sourceType = "P2P",
                        direction = ChatDirection.OUTGOING,
                        targetPeerId = peer.peerId,
                        messageType = msgType,
                        payloadJson = ChatRichContentCodec.encodePayload(initialPayload),
                        replyToMessageId = activeReply?.id.orEmpty(),
                        replyToSender = activeReply?.sender.orEmpty(),
                        replyToPreview = activeReply?.let { ChatRichContentFormatter.formatReplyPreview(it) }.orEmpty(),
                        replyToType = activeReply?.messageType.orEmpty(),
                        deliveryStatus = ChatDeliveryStatus.PENDING,
                        timestamp = baseTimestamp + idx,
                    )
                chatRepository.saveMessage(entity)
                StagedMediaEntry(file, mediaId, msgType, entity, aIdx, aTotal, aId)
            }

        val semaphore = Semaphore(permits = 3)
        val firstError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        kotlinx.coroutines.coroutineScope {
            stagedEntries.forEach { entry ->
                launch {
                    semaphore.withPermit {
                        val cachedTarget = mediaTargetFile(entry.mediaId, entry.sourceFile.name)
                        var activeTarget = cachedTarget
                        val stageRes =
                            runCatching {
                                mediaDir.mkdirs()
                                val usable = mediaDir.usableSpace
                                val needed = entry.sourceFile.length() + ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES
                                if (usable in 1L until needed) {
                                    throw java.io.IOException("Not enough free disk space to stage attachment")
                                }
                                if (entry.msgType == ChatMessageType.PHOTO) {
                                    val finalTarget =
                                        if (!preserveOriginal &&
                                            entry.sourceFile.extension.lowercase(java.util.Locale.ROOT) !in setOf("gif", "webp")
                                        ) {
                                            mediaTargetFile(
                                                entry.mediaId,
                                                entry.sourceFile.name.substringBeforeLast('.') + ".jpg",
                                            )
                                        } else {
                                            cachedTarget
                                        }
                                    activeTarget = finalTarget
                                    val built =
                                        DesktopMediaHelper.stageAndBuildPhotoPayload(
                                            sourceFile = entry.sourceFile,
                                            targetFile = finalTarget,
                                            mediaId = entry.mediaId,
                                            preserveOriginal = preserveOriginal,
                                        )
                                    built.copy(
                                        albumId = entry.albumId,
                                        albumIndex = entry.albumIndex,
                                        albumTotal = entry.albumTotal,
                                        transferStatus = dev.zophop.data.ChatTransferState.COMPLETED,
                                    ) to finalTarget
                                } else {
                                    entry.sourceFile.copyTo(cachedTarget, overwrite = true)
                                    ChatRichPayload(
                                        mediaId = entry.mediaId,
                                        fileName = entry.sourceFile.name,
                                        mimeType = DesktopMediaHelper.guessMimeType(entry.sourceFile.name),
                                        sizeBytes = cachedTarget.length(),
                                        transferStatus = dev.zophop.data.ChatTransferState.COMPLETED,
                                    ) to cachedTarget
                                }
                            }
                        if (stageRes.isFailure) {
                            activeTarget.delete()
                            if (activeTarget != cachedTarget) cachedTarget.delete()
                            val errMsg = stageRes.exceptionOrNull()?.message ?: "Failed to stage attachment"
                            chatRepository.updateDeliveryStatus(entry.entity.id, ChatDeliveryStatus.FAILED, errMsg)
                            firstError.compareAndSet(null, stageRes.exceptionOrNull())
                            return@withPermit
                        }
                        val (finalPayload, targetFile) = stageRes.getOrThrow()
                        val completedPayloadJson = ChatRichContentCodec.encodePayload(finalPayload)
                        val uploadingPayloadJson =
                            ChatRichContentCodec.encodePayload(
                                finalPayload.copy(transferStatus = dev.zophop.data.ChatTransferState.UPLOADING),
                            )
                        chatRepository.updateMessagePayloadJson(entry.entity.id, uploadingPayloadJson)
                        val wireEntity = entry.entity.copy(payloadJson = completedPayloadJson)
                        val rawBytes =
                            targetFile.takeIf { it.length() <= ChatRichLimits.MAX_INLINE_TRANSFER_BYTES }
                                ?.let { runCatching { it.readBytes() }.getOrNull() }
                        val sendRes =
                            if (companionClient.isCompanionMode()) {
                                sendCompanionChatMessageHybrid(
                                    entity = wireEntity,
                                    peer = peer,
                                    mediaBytes = rawBytes,
                                )
                            } else {
                                val wireBytes =
                                    rawBytes?.takeIf { it.isNotEmpty() && it.size <= ChatRichLimits.MAX_INLINE_TRANSFER_BYTES }
                                val wireBody =
                                    runCatching {
                                        ChatRichContentCodec.encodeOutgoingMessageWireBody(wireEntity, wireBytes)
                                    }.getOrElse { wireEntity.body }
                                val outcome =
                                    p2pClient.sendMessage(
                                        P2pMessageSendRequest(
                                            peer = peer,
                                            localIdentity = identity,
                                            topic = P2pConstants.DIRECT_CHAT_TOPIC,
                                            body = wireBody,
                                            messageId = wireEntity.id,
                                        ),
                                    )
                                if (outcome.isSuccess) {
                                    chatRepository.updateDeliveryStatus(wireEntity.id, ChatDeliveryStatus.DELIVERED)
                                    Result.success(Unit)
                                } else {
                                    chatRepository.updateDeliveryStatus(
                                        wireEntity.id,
                                        ChatDeliveryStatus.FAILED,
                                        outcome.errorReason,
                                    )
                                    Result.failure(
                                        IllegalStateException(outcome.errorReason.ifBlank { "Failed to send media" }),
                                    )
                                }
                            }
                        if (sendRes.isSuccess) {
                            chatRepository.updateMessagePayloadJson(entry.entity.id, completedPayloadJson)
                        } else {
                            val failedPayloadJson =
                                ChatRichContentCodec.encodePayload(
                                    finalPayload.copy(transferStatus = dev.zophop.data.ChatTransferState.FAILED),
                                )
                            chatRepository.updateMessagePayloadJson(entry.entity.id, failedPayloadJson)
                            firstError.compareAndSet(null, sendRes.exceptionOrNull())
                        }
                    }
                }
            }
        }
        firstError.get()?.let { Result.failure(it) } ?: Result.success(Unit)
    }

suspend fun DesktopAppContainer.retryChatMessage(
    peer: P2pPeerConfig,
    message: ChatMessageEntity,
): Result<Unit> {
    val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
    val payload = ChatRichContentCodec.parsePayload(message.payloadJson)
    val mediaBytes =
        payload?.mediaId?.let { resolveMediaFile(it, payload.fileName) }
            ?.takeIf { it.length() <= ChatRichLimits.MAX_INLINE_TRANSFER_BYTES }
            ?.let { runCatching { it.readBytes() }.getOrNull() }
    val wireBody =
        runCatching { ChatRichContentCodec.encodeOutgoingMessageWireBody(message, mediaBytes) }
            .getOrElse { message.body }
    chatRepository.updateDeliveryStatus(message.id, ChatDeliveryStatus.PENDING)
    if (companionClient.isCompanionMode()) {
        return sendCompanionChatMessageHybrid(
            entity = message,
            peer = peer,
            mediaBytes = mediaBytes,
        )
    }
    val outcome =
        p2pClient.sendMessage(
            P2pMessageSendRequest(
                peer = peer,
                localIdentity = identity,
                topic = P2pConstants.DIRECT_CHAT_TOPIC,
                body = wireBody,
                messageId = message.id,
            ),
        )
    return if (outcome.isSuccess) {
        chatRepository.updateDeliveryStatus(message.id, ChatDeliveryStatus.DELIVERED)
        Result.success(Unit)
    } else {
        chatRepository.updateDeliveryStatus(message.id, ChatDeliveryStatus.FAILED, outcome.errorReason)
        Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Failed to resend P2P message" }))
    }
}

/**
 * 3-tier hybrid Companion send:
 * - Tier 1 (<= 700 KB): inline Base64 inside CompanionCommandPacket.
 * - Tier 2 (> 700 KB, disk-bounded): direct pinned-TLS LAN/VPN binary stream to Android.
 * - Tier 3a (> 700 KB off-LAN, up to 60 GiB ZMEDIA1 cap): encrypted self-hosted Blob Server upload.
 * - Tier 3b (> 700 KB off-LAN, no Blob Server, <= 16 MB): chunked Base64 relay fallback.
 */
internal suspend fun DesktopAppContainer.sendCompanionChatMessageHybrid(
    entity: ChatMessageEntity,
    peer: P2pPeerConfig,
    mediaBytes: ByteArray?,
): Result<Unit> {
    val baseCmd =
        CompanionCommandPacket(
            commandType = CompanionCommandType.SEND_MESSAGE,
            chatId = entity.chatId,
            targetPeerId = peer.peerId,
            messageId = entity.id,
            body = entity.body,
            messageType = entity.messageType,
            payloadJson = entity.payloadJson,
            replyToMessageId = entity.replyToMessageId,
            replyToSender = entity.replyToSender,
            replyToPreview = entity.replyToPreview,
            replyToType = entity.replyToType,
            timestampMs = entity.timestamp,
        )
    val parsedPayload = ChatRichContentCodec.parsePayload(entity.payloadJson)
    val localFile = parsedPayload?.mediaId?.takeIf { it.isNotBlank() }?.let { resolveMediaFile(it, parsedPayload.fileName) }
    val fileSize = localFile?.length() ?: mediaBytes?.size?.toLong() ?: 0L

    val sendRes =
        when {
            fileSize <= 0L -> companionClient.sendCommand(baseCmd)
            fileSize <= ChatRichLimits.MAX_AUDIO_ATTACHMENT_BYTES -> {
                val bytes = mediaBytes ?: localFile?.let { runCatching { it.readBytes() }.getOrNull() }
                val b64 = bytes?.takeIf { it.isNotEmpty() }?.let { Base64.getEncoder().encodeToString(it) }.orEmpty()
                companionClient.sendCommand(baseCmd.copy(mediaBase64 = b64))
            }
            else ->
                sendLargeCompanionMedia(
                    entity = entity,
                    peer = peer,
                    baseCmd = baseCmd,
                    parsedPayload = parsedPayload,
                    mediaBytes = mediaBytes,
                )
        }
    val status =
        when {
            sendRes.isSuccess -> ChatDeliveryStatus.SENT
            fileSize > MAX_RELAY_CHUNKED_COMPANION_BYTES -> ChatDeliveryStatus.FAILED
            else -> ChatDeliveryStatus.QUEUED
        }
    chatRepository.updateDeliveryStatus(entity.id, status, sendRes.exceptionOrNull()?.message.orEmpty())
    return sendRes
}

internal suspend fun DesktopAppContainer.sendLargeCompanionMedia(
    entity: ChatMessageEntity,
    peer: P2pPeerConfig,
    baseCmd: CompanionCommandPacket,
    parsedPayload: ChatRichPayload?,
    mediaBytes: ByteArray?,
): Result<Unit> {
    val localFile = parsedPayload?.mediaId?.takeIf { it.isNotBlank() }?.let { resolveMediaFile(it, parsedPayload.fileName) }
    val fileSize = localFile?.length() ?: mediaBytes?.size?.toLong() ?: 0L
    val mediaId = parsedPayload?.mediaId.orEmpty()
    val fileName = parsedPayload?.fileName.orEmpty().ifBlank { localFile?.name.orEmpty() }
    val uploadedDirect =
        localFile != null &&
            localFile.exists() &&
            mediaId.isNotBlank() &&
            companionClient.uploadMediaDirectToPrimary(mediaId, fileName, localFile).isSuccess
    val blobConfig =
        if (!uploadedDirect && localFile != null && localFile.exists() && mediaId.isNotBlank()) {
            val peerBlobUrl =
                peer.blobServerUrl.ifBlank {
                    companionClient.syncedPeers.value
                        .firstOrNull { it.peerId.equals(peer.peerId, ignoreCase = true) }
                        ?.blobServerUrl
                        .orEmpty()
                }
            DesktopBlobTransferClient.resolveBlobConfig(credentialRepository, peerBlobUrl)
        } else {
            null
        }
    return when {
        uploadedDirect -> companionClient.sendCommand(baseCmd)
        blobConfig != null && localFile != null && parsedPayload != null && fileSize <= ChatRichLimits.MAX_ZMEDIA1_BLOB_BYTES ->
            uploadViaBlobAndSendCommand(entity, baseCmd, parsedPayload, localFile, blobConfig)
        fileSize <= MAX_RELAY_CHUNKED_COMPANION_BYTES -> {
            val bytes = mediaBytes ?: localFile?.let { runCatching { it.readBytes() }.getOrNull() }
            if (bytes != null && bytes.isNotEmpty()) {
                companionClient.sendChunkedMediaCommand(baseCmd, bytes)
            } else {
                Result.failure(IllegalStateException("Could not read attachment for relay upload."))
            }
        }
        else ->
            Result.failure(
                IllegalStateException(
                    "File exceeds 16 MB relay limit. Connect on the same LAN/VPN or configure a Blob Server (BLOB_AUTH).",
                ),
            )
    }
}

internal suspend fun DesktopAppContainer.uploadViaBlobAndSendCommand(
    entity: ChatMessageEntity,
    baseCmd: CompanionCommandPacket,
    parsedPayload: ChatRichPayload,
    localFile: File,
    blobConfig: DesktopBlobServerConfig,
): Result<Unit> {
    val uploadRes =
        DesktopBlobTransferClient.uploadEncryptedFile(
            sourceFile = localFile,
            mediaId = parsedPayload.mediaId,
            config = blobConfig,
            stagingDir = File(appDirRoot, "blob_tmp"),
            existingTransferKeyBase64 = parsedPayload.blobEncryptionKey,
        )
    return uploadRes.fold(
        onSuccess = { uploaded ->
            val updatedPayloadJson =
                ChatRichContentCodec.encodePayload(
                    parsedPayload.copy(
                        blobId = uploaded.blobId,
                        blobEncryptionKey = uploaded.encryptionKeyBase64,
                        transferMode = "BLOB_SERVER",
                        transferStatus = "COMPLETED",
                    ),
                )
            chatRepository.updateMessagePayloadJson(entity.id, updatedPayloadJson)
            companionClient.sendCommand(baseCmd.copy(payloadJson = updatedPayloadJson))
        },
        onFailure = { err -> Result.failure(err) },
    )
}

fun DesktopAppContainer.startBlobDownload(
    message: ChatMessageEntity,
    peer: P2pPeerConfig? = null,
) {
    val parsedPayload = ChatRichContentCodec.parsePayload(message.payloadJson) ?: return
    if (parsedPayload.blobId.isBlank() ||
        parsedPayload.blobEncryptionKey.isBlank() ||
        parsedPayload.mediaId.isBlank()
    ) {
        return
    }
    if (resolveMediaFile(parsedPayload.mediaId, parsedPayload.fileName)?.exists() == true) {
        return
    }
    val handle = DesktopAppContainer.ActiveBlobDownload()
    if (activeBlobDownloads.putIfAbsent(message.id, handle) != null) {
        return
    }
    handle.job =
        scope.launch(Dispatchers.IO) {
            try {
                val resolvedPeer =
                    peer ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, message.targetPeerId)
                val peerBlobUrl = resolvedPeer?.blobServerUrl.orEmpty()
                val blobConfig = DesktopBlobTransferClient.resolveBlobConfig(credentialRepository, peerBlobUrl)
                if (blobConfig == null) {
                    val failedJson =
                        ChatRichContentCodec.encodePayload(
                            parsedPayload.copy(
                                transferMode = "BLOB_SERVER",
                                transferStatus = ChatTransferState.FAILED,
                            ),
                        )
                    chatRepository.updateMessagePayloadJson(message.id, failedJson)
                    return@launch
                }
                val targetFile = mediaTargetFile(parsedPayload.mediaId, parsedPayload.fileName)
                val stagingDir = File(appDirRoot, "blob_tmp")
                var latestPayload =
                    parsedPayload.copy(
                        transferMode = "BLOB_SERVER",
                        transferStatus = ChatTransferState.DOWNLOADING,
                        completedChunks = 0,
                        totalChunks = 100,
                    )
                chatRepository.updateMessagePayloadJson(
                    message.id,
                    ChatRichContentCodec.encodePayload(latestPayload),
                )
                var lastProgressUpdateMs = 0L
                var lastPct = 0
                val payloadWriteMutex = Mutex()
                val downloadFinished = AtomicBoolean(false)
                val result =
                    DesktopBlobTransferClient.downloadAndDecryptFile(
                        blobId = parsedPayload.blobId,
                        config = blobConfig,
                        transferKeyBase64 = parsedPayload.blobEncryptionKey,
                        expectedSha256 = parsedPayload.sha256,
                        targetFile = targetFile,
                        stagingDir = stagingDir,
                        onProgress = { downloaded, total ->
                            val denom = if (total > 0L) total else parsedPayload.sizeBytes
                            val pct =
                                if (denom > 0L) {
                                    ((downloaded * 100L) / denom).toInt().coerceIn(0, 99)
                                } else {
                                    0
                                }
                            val now = System.currentTimeMillis()
                            if ((pct >= lastPct + 2 || now - lastProgressUpdateMs >= 250L) &&
                                !downloadFinished.get() &&
                                !handle.pauseRequested &&
                                !handle.cancelRequested
                            ) {
                                lastPct = pct
                                lastProgressUpdateMs = now
                                val snapshot =
                                    latestPayload.copy(
                                        completedChunks = pct,
                                        totalChunks = 100,
                                        transferStatus = ChatTransferState.DOWNLOADING,
                                    )
                                latestPayload = snapshot
                                scope.launch(Dispatchers.IO) {
                                    payloadWriteMutex.withLock {
                                        if (!downloadFinished.get() && !handle.pauseRequested && !handle.cancelRequested) {
                                            chatRepository.updateMessagePayloadJson(
                                                message.id,
                                                ChatRichContentCodec.encodePayload(snapshot),
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        activeCallRef = handle.callRef,
                        preservePartialOnCancel = { handle.pauseRequested },
                    )
                downloadFinished.set(true)
                val finalPayload =
                    when {
                        result.isSuccess ->
                            latestPayload.copy(
                                transferStatus = ChatTransferState.COMPLETED,
                                completedChunks = 0,
                                totalChunks = 0,
                            )
                        handle.pauseRequested ->
                            latestPayload.copy(
                                transferStatus = ChatTransferState.PAUSED,
                            )
                        handle.cancelRequested ->
                            latestPayload.copy(
                                transferStatus = ChatTransferState.CANCELLED,
                                completedChunks = 0,
                                totalChunks = 0,
                            )
                        else ->
                            latestPayload.copy(
                                transferStatus = ChatTransferState.FAILED,
                            )
                    }
                payloadWriteMutex.withLock {
                    chatRepository.updateMessagePayloadJson(
                        message.id,
                        ChatRichContentCodec.encodePayload(finalPayload),
                    )
                }
            } finally {
                activeBlobDownloads.remove(message.id)
            }
        }
}

fun DesktopAppContainer.pauseBlobDownload(message: ChatMessageEntity) {
    val handle = activeBlobDownloads[message.id]
    if (handle != null) {
        handle.pauseRequested = true
        handle.cancelRequested = false
        handle.callRef.get()?.cancel()
        handle.job?.cancel()
    }
    val parsedPayload = ChatRichContentCodec.parsePayload(message.payloadJson) ?: return
    scope.launch(Dispatchers.IO) {
        chatRepository.updateMessagePayloadJson(
            message.id,
            ChatRichContentCodec.encodePayload(
                parsedPayload.copy(
                    transferMode = "BLOB_SERVER",
                    transferStatus = ChatTransferState.PAUSED,
                ),
            ),
        )
    }
}

fun DesktopAppContainer.cancelBlobDownload(message: ChatMessageEntity) {
    val handle = activeBlobDownloads[message.id]
    if (handle != null) {
        handle.cancelRequested = true
        handle.pauseRequested = false
        handle.callRef.get()?.cancel()
        handle.job?.cancel()
    }
    val parsedPayload = ChatRichContentCodec.parsePayload(message.payloadJson) ?: return
    scope.launch(Dispatchers.IO) {
        if (parsedPayload.blobId.isNotBlank()) {
            runCatching { File(File(appDirRoot, "blob_tmp"), "${parsedPayload.blobId}.dl").delete() }
        }
        chatRepository.updateMessagePayloadJson(
            message.id,
            ChatRichContentCodec.encodePayload(
                parsedPayload.copy(
                    transferMode = "BLOB_SERVER",
                    transferStatus = ChatTransferState.CANCELLED,
                    completedChunks = 0,
                    totalChunks = 0,
                ),
            ),
        )
    }
}

suspend fun DesktopAppContainer.toggleReaction(
    message: ChatMessageEntity,
    emoji: String,
    peer: P2pPeerConfig? = null,
) = withContext(Dispatchers.IO) {
    if (companionClient.isCompanionMode()) {
        companionClient.sendCommand(
            CompanionCommandPacket(
                commandType = CompanionCommandType.TOGGLE_REACTION,
                chatId = message.chatId,
                targetPeerId = message.targetPeerId,
                messageId = message.id,
                emoji = emoji,
            ),
        )
        return@withContext
    }
    val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
    val existing = chatRepository.getReaction(message.id, identity.peerId)
    val remove = existing != null && !existing.isRemoved && existing.emoji == emoji
    val now = System.currentTimeMillis()
    chatRepository.upsertReactionIfNewer(
        ChatReactionEntity(
            messageId = message.id,
            chatId = message.chatId,
            reactorPeerId = identity.peerId,
            reactorName = identity.deviceName,
            emoji = emoji,
            isRemoved = remove,
            updatedAt = now,
            lastEventId = UUID.randomUUID().toString(),
            targetPeerId = message.targetPeerId,
        ),
    )
    val targetPeer = peer ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, message.targetPeerId)
    if (targetPeer != null) {
        val wire =
            ChatRichContentCodec.encodeReactionWireBody(
                targetMessageId = message.id,
                emoji = emoji,
                removed = remove,
                updatedAt = now,
            )
        p2pClient.sendMessage(
            P2pMessageSendRequest(
                peer = targetPeer,
                localIdentity = identity,
                topic = ChatRichLimits.REACTION_TOPIC,
                body = wire,
                messageId = UUID.randomUUID().toString(),
                timeoutSeconds = 6L,
            ),
        )
    }
}

suspend fun DesktopAppContainer.togglePinWithSync(message: ChatMessageEntity) =
    withContext(Dispatchers.IO) {
        chatRepository.togglePinnedStatus(message.id)
        if (companionClient.isCompanionMode()) {
            scope.launch {
                companionClient.sendCommand(
                    CompanionCommandPacket(
                        commandType = CompanionCommandType.TOGGLE_PIN,
                        chatId = message.chatId,
                        targetPeerId = message.targetPeerId,
                        messageId = message.id,
                    ),
                )
            }
        }
    }

suspend fun DesktopAppContainer.toggleStarWithSync(message: ChatMessageEntity) =
    withContext(Dispatchers.IO) {
        chatRepository.toggleStarredStatus(message.id)
        if (companionClient.isCompanionMode()) {
            scope.launch {
                companionClient.sendCommand(
                    CompanionCommandPacket(
                        commandType = CompanionCommandType.TOGGLE_STAR,
                        chatId = message.chatId,
                        targetPeerId = message.targetPeerId,
                        messageId = message.id,
                    ),
                )
            }
        }
    }

suspend fun DesktopAppContainer.markChatAsReadWithSync(chatId: String) =
    withContext(Dispatchers.IO) {
        if (chatId.isBlank()) return@withContext
        val unreadP2p = chatRepository.getUnreadIncomingP2pMessagesForChat(chatId)
        val pendingForChat = chatRepository.getPendingReadReceiptMessages().filter { it.chatId == chatId }
        val unreadIds = unreadP2p.map { it.id }
        if (unreadIds.isNotEmpty()) {
            chatRepository.markReadReceiptPending(unreadIds)
        }
        chatRepository.markChatAsRead(chatId)
        if (companionClient.isCompanionMode()) {
            scope.launch {
                companionClient.sendCommand(
                    CompanionCommandPacket(
                        commandType = CompanionCommandType.MARK_CHAT_READ,
                        chatId = chatId,
                    ),
                )
            }
            return@withContext
        }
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
                    )
                if (res.isSuccess) {
                    chatRepository.markReadReceiptsSynced(ids)
                }
            }
    }

suspend fun DesktopAppContainer.deleteMessageWithSync(
    message: ChatMessageEntity,
    peer: P2pPeerConfig? = null,
    deleteLocalMedia: Boolean = false,
): Result<Unit> {
    val now = System.currentTimeMillis()
    val payload = ChatRichContentCodec.parsePayload(message.payloadJson)
    val mediaId = payload?.mediaId.orEmpty()
    if (mediaId.isNotBlank()) {
        if (deleteLocalMedia) {
            if (!isDesktopMediaReferencedElsewhere(this, mediaId, excludingMessageId = message.id)) {
                unmarkDesktopMediaKept(this, mediaId)
                runCatching { resolveMediaFile(mediaId, payload?.fileName.orEmpty())?.delete() }
            }
        } else {
            markDesktopMediaKept(this, mediaId)
        }
    }
    chatRepository.markMessageDeleted(
        messageId = message.id,
        deletedAt = now,
        deletedBy = ChatRichLimits.LOCAL_SELF_REACTOR_ID,
        pendingDeleteSync = false,
    )
    if (companionClient.isCompanionMode()) {
        return companionClient.sendCommand(
            CompanionCommandPacket(
                commandType = CompanionCommandType.DELETE_MESSAGE,
                chatId = message.chatId,
                targetPeerId = message.targetPeerId,
                messageId = message.id,
            ),
        )
    }
    if (message.direction == ChatDirection.OUTGOING) {
        val targetPeer = peer ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, message.targetPeerId)
        if (targetPeer != null) {
            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val wire =
                ChatRichContentCodec.encodeDeleteWireBody(
                    targetMessageId = message.id,
                    deletedAt = now,
                )
            val outcome =
                p2pClient.sendMessage(
                    P2pMessageSendRequest(
                        peer = targetPeer,
                        localIdentity = identity,
                        topic = ChatRichLimits.DELETE_TOPIC,
                        body = wire,
                        messageId = "${ChatRichLimits.DELETE_EVENT_ID_PREFIX}${UUID.randomUUID()}",
                        timeoutSeconds = 6L,
                    ),
                )
            if (!outcome.isSuccess) {
                return Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Delete sync failed" }))
            }
        }
    }
    return Result.success(Unit)
}

suspend fun DesktopAppContainer.editMessageWithSync(
    message: ChatMessageEntity,
    newBody: String,
    peer: P2pPeerConfig? = null,
): Result<Unit> =
    withContext(Dispatchers.IO) {
        val trimmed = newBody.trim().take(ChatRichLimits.MAX_CAPTION_LENGTH)
        if (trimmed.isBlank()) return@withContext Result.failure(IllegalArgumentException("Message cannot be empty"))
        val allowByDirection =
            message.direction == ChatDirection.OUTGOING ||
                ChatMarkdownParser.isChecklistOnlyToggle(message.body, trimmed)
        if (!allowByDirection ||
            message.isDeleted ||
            !message.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)
        ) {
            return@withContext Result.failure(IllegalStateException("Message cannot be edited"))
        }
        if (trimmed == message.body) return@withContext Result.success(Unit)
        val wasUnsentLocally =
            message.deliveryStatus == ChatDeliveryStatus.PENDING ||
                message.deliveryStatus == ChatDeliveryStatus.QUEUED ||
                message.deliveryStatus == ChatDeliveryStatus.FAILED
        val shouldSyncToPeer =
            !companionClient.isCompanionMode() && !wasUnsentLocally && message.targetPeerId.isNotBlank()
        val now = System.currentTimeMillis()
        chatRepository.markMessageEdited(
            messageId = message.id,
            newBody = trimmed,
            editedAt = now,
            pendingEditSync = shouldSyncToPeer,
        )
        if (companionClient.isCompanionMode()) {
            return@withContext companionClient.sendCommand(
                CompanionCommandPacket(
                    commandType = CompanionCommandType.EDIT_MESSAGE,
                    chatId = message.chatId,
                    targetPeerId = message.targetPeerId,
                    messageId = message.id,
                    body = trimmed,
                ),
            )
        }
        if (!shouldSyncToPeer) {
            return@withContext Result.success(Unit)
        }
        val targetPeer = peer ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, message.targetPeerId)
        if (targetPeer != null) {
            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val wire =
                ChatRichContentCodec.encodeEditWireBody(
                    targetMessageId = message.id,
                    newBody = trimmed,
                    editedAt = now,
                )
            val outcome =
                p2pClient.sendMessage(
                    P2pMessageSendRequest(
                        peer = targetPeer,
                        localIdentity = identity,
                        topic = ChatRichLimits.EDIT_TOPIC,
                        body = wire,
                        messageId = "${ChatRichLimits.EDIT_EVENT_ID_PREFIX}${message.id}_$now",
                        timeoutSeconds = 6L,
                    ),
                )
            if (outcome.isSuccess) {
                chatRepository.markEditsSynced(listOf(message.id))
            } else {
                return@withContext Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Edit sync failed" }))
            }
        }
        Result.success(Unit)
    }

suspend fun DesktopAppContainer.syncPendingEdits(targetPeerId: String? = null) {
    if (companionClient.isCompanionMode()) return
    val pending =
        if (targetPeerId.isNullOrBlank()) {
            chatRepository.getAllPendingEditMessages()
        } else {
            chatRepository.getPendingEditMessagesForPeer(targetPeerId)
        }
    if (pending.isEmpty()) return
    val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
    pending.groupBy { it.targetPeerId }.forEach { (peerId, editedMsgs) ->
        if (peerId.isBlank()) return@forEach
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
        val syncedIds = mutableListOf<String>()
        for (msg in editedMsgs) {
            val wire =
                ChatRichContentCodec.encodeEditWireBody(
                    targetMessageId = msg.id,
                    newBody = msg.body,
                    editedAt = msg.editedAt,
                )
            val outcome =
                p2pClient.sendMessage(
                    P2pMessageSendRequest(
                        peer = peer,
                        localIdentity = identity,
                        topic = ChatRichLimits.EDIT_TOPIC,
                        body = wire,
                        messageId = "${ChatRichLimits.EDIT_EVENT_ID_PREFIX}${msg.id}_${msg.editedAt}",
                        timeoutSeconds = 6L,
                    ),
                )
            if (outcome.isSuccess) {
                syncedIds += msg.id
            } else {
                break
            }
        }
        if (syncedIds.isNotEmpty()) {
            chatRepository.markEditsSynced(syncedIds)
        }
    }
}
