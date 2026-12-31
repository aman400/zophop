package dev.zophop.p2p.handlers

import android.content.Context
import android.util.Base64
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.CompanionDeviceEntity
import dev.zophop.data.CredentialRepository
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.domain.model.AppJson
import dev.zophop.p2p.FindMyDeviceAlarmHelper
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionCommandAck
import dev.zophop.plugin.p2p.CompanionCommandPacket
import dev.zophop.plugin.p2p.CompanionCommandType
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.util.UUID

@Suppress("LongParameterList", "TooManyFunctions")
internal class CompanionCommandHandler(
    private val appContext: Context,
    private val credentialRepository: CredentialRepository,
    private val chatRepository: ChatRepository,
    private val p2pServiceManager: P2pServiceManager,
    private val scope: CoroutineScope,
    private val mediaHandler: CompanionMediaHandler,
    private val removeCompanionDevice: suspend (desktopPeerId: String, notifyDesktop: Boolean) -> Unit,
    private val onLiveLocationRequestFromCompanion: (suspend (peerId: String, sessionId: String, leaseMs: Long, action: String) -> Unit)?,
    private val ensureFindMyDeviceListener: () -> Unit,
    private val sendToCompanion: suspend (desktopPeerId: String, topic: String, body: String) -> Unit,
) {
    var liveLocationHook: (suspend (peerId: String, sessionId: String, leaseMs: Long, action: String) -> Unit)? =
        onLiveLocationRequestFromCompanion

    suspend fun handleCommand(
        device: CompanionDeviceEntity,
        caps: Set<String>,
        cmd: CompanionCommandPacket,
    ) {
        if (cmd.commandType == CompanionCommandType.UNLINK_COMPANION) {
            removeCompanionDevice(device.desktopPeerId, false)
            return
        }
        val ack =
            try {
                dispatchCommand(device, caps, cmd)
            } catch (e: SecurityException) {
                CompanionCommandAck(cmd.commandId, ok = false, error = e.message ?: "Forbidden")
            } catch (e: IllegalArgumentException) {
                CompanionCommandAck(cmd.commandId, ok = false, error = e.message ?: "Invalid command")
            } catch (e: IllegalStateException) {
                CompanionCommandAck(cmd.commandId, ok = false, error = e.message ?: "Command failed")
            } catch (e: SerializationException) {
                CompanionCommandAck(cmd.commandId, ok = false, error = e.message ?: "Invalid payload")
            } catch (e: IOException) {
                CompanionCommandAck(cmd.commandId, ok = false, error = e.message ?: "I/O error")
            }
        sendToCompanion(device.desktopPeerId, P2pConstants.COMPANION_CMD_ACK_TOPIC, AppJson.encodeToString(ack))
    }

    private suspend fun dispatchCommand(
        device: CompanionDeviceEntity,
        caps: Set<String>,
        cmd: CompanionCommandPacket,
    ): CompanionCommandAck =
        when (cmd.commandType) {
            CompanionCommandType.SEND_MESSAGE -> executeSendMessageCommand(caps, cmd)
            CompanionCommandType.MARK_CHAT_READ -> {
                CompanionSyncHandler.requireCap(caps, CompanionCapability.CHAT_READ)
                if (cmd.chatId.isNotBlank()) chatRepository.markChatAsRead(cmd.chatId)
                CompanionCommandAck(cmd.commandId, ok = true)
            }
            CompanionCommandType.TOGGLE_REACTION -> executeToggleReactionCommand(caps, cmd)
            CompanionCommandType.DELETE_MESSAGE -> executeDeleteCommand(caps, cmd)
            CompanionCommandType.EDIT_MESSAGE -> executeEditCommand(caps, cmd)
            CompanionCommandType.TOGGLE_PIN -> {
                CompanionSyncHandler.requireCap(caps, CompanionCapability.CHAT_SEND)
                if (cmd.messageId.isNotBlank()) chatRepository.togglePinnedStatus(cmd.messageId)
                CompanionCommandAck(cmd.commandId, ok = true, canonicalMessageId = cmd.messageId)
            }
            CompanionCommandType.TOGGLE_STAR -> {
                CompanionSyncHandler.requireCap(caps, CompanionCapability.CHAT_READ)
                if (cmd.messageId.isNotBlank()) chatRepository.toggleStarredStatus(cmd.messageId)
                CompanionCommandAck(cmd.commandId, ok = true, canonicalMessageId = cmd.messageId)
            }
            CompanionCommandType.SET_TYPING -> executeSetTypingCommand(caps, cmd)
            CompanionCommandType.REQUEST_LIVE_LOCATION,
            CompanionCommandType.WATCH_LIVE_LOCATION,
            CompanionCommandType.STOP_WATCH_LIVE_LOCATION,
            -> {
                CompanionSyncHandler.requireCap(caps, CompanionCapability.LOCATION_VIEW)
                liveLocationHook?.invoke(
                    cmd.targetPeerId,
                    cmd.liveSessionId,
                    cmd.leaseDurationMs,
                    cmd.commandType,
                )
                CompanionCommandAck(cmd.commandId, ok = true)
            }
            CompanionCommandType.FIND_MY_DEVICE_RING -> {
                CompanionSyncHandler.requireCap(caps, CompanionCapability.LOCATION_VIEW)
                ensureFindMyDeviceListener()
                FindMyDeviceAlarmHelper.startRinging(
                    context = appContext,
                    sourceDeviceName = device.deviceName.ifBlank { "Companion Desktop" },
                )
                CompanionCommandAck(cmd.commandId, ok = true)
            }
            CompanionCommandType.FIND_MY_DEVICE_STOP -> {
                CompanionSyncHandler.requireCap(caps, CompanionCapability.LOCATION_VIEW)
                ensureFindMyDeviceListener()
                FindMyDeviceAlarmHelper.stopRinging(appContext)
                CompanionCommandAck(cmd.commandId, ok = true)
            }
            CompanionCommandType.UPDATE_LOCAL_PROFILE -> executeUpdateLocalProfileCommand(caps, cmd)
            else -> CompanionCommandAck(cmd.commandId, ok = false, error = "Unsupported command: ${cmd.commandType}")
        }

    private suspend fun executeSetTypingCommand(
        caps: Set<String>,
        cmd: CompanionCommandPacket,
    ): CompanionCommandAck {
        CompanionSyncHandler.requireCap(caps, CompanionCapability.CHAT_SEND)
        if (cmd.targetPeerId.isNotBlank()) {
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, cmd.targetPeerId)
            if (peer != null) {
                p2pServiceManager.sendTypingSignal(peer, cmd.chatId.ifBlank { peerChatId(peer.peerId) }, cmd.isTyping)
            }
        }
        return CompanionCommandAck(cmd.commandId, ok = true)
    }

    private suspend fun executeSendMessageCommand(
        caps: Set<String>,
        cmd: CompanionCommandPacket,
    ): CompanionCommandAck {
        CompanionSyncHandler.requireCap(caps, CompanionCapability.CHAT_SEND)
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, cmd.targetPeerId)
        val parsedPayload = ChatRichContentCodec.parsePayload(cmd.payloadJson)
        val mediaId = parsedPayload?.mediaId.orEmpty()
        val messageId = cmd.messageId.ifBlank { UUID.randomUUID().toString() }
        return when {
            peer == null ->
                CompanionCommandAck(cmd.commandId, ok = false, error = "Unknown peer: ${cmd.targetPeerId}")
            !mediaHandler.persistIncomingCommandMedia(cmd, mediaId) ->
                CompanionCommandAck(
                    commandId = cmd.commandId,
                    ok = true,
                    canonicalMessageId = messageId,
                    deliveryStatus = ChatDeliveryStatus.PENDING,
                )
            else -> {
                val peerName = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId.take(8) }
                val savedMsg =
                    ChatMessageEntity(
                        id = messageId,
                        chatId = cmd.chatId.ifBlank { peerChatId(peer.peerId) },
                        chatTitle = peerName,
                        sender = "You",
                        body = cmd.body,
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        sourceType = "P2P",
                        direction = ChatDirection.OUTGOING,
                        isRead = true,
                        timestamp = cmd.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        targetPeerId = peer.peerId,
                        deliveryStatus = ChatDeliveryStatus.PENDING,
                        messageType = cmd.messageType.ifBlank { ChatMessageType.TEXT },
                        payloadJson = cmd.payloadJson,
                        replyToMessageId = cmd.replyToMessageId,
                        replyToSender = cmd.replyToSender,
                        replyToPreview = cmd.replyToPreview,
                        replyToType = cmd.replyToType,
                    )
                chatRepository.saveMessage(savedMsg)
                dispatchSavedCompanionMessage(peer, savedMsg, cmd, parsedPayload)
            }
        }
    }

    private suspend fun dispatchSavedCompanionMessage(
        peer: P2pPeerConfig,
        savedMsg: ChatMessageEntity,
        cmd: CompanionCommandPacket,
        parsedPayload: ChatRichPayload?,
    ): CompanionCommandAck {
        val mediaId = parsedPayload?.mediaId.orEmpty()
        val hasStoredMedia = mediaId.isNotBlank() && ChatMediaStore.hasMedia(appContext, mediaId)
        val storedFileSize =
            if (hasStoredMedia) {
                ChatMediaStore.getMediaFile(appContext, mediaId)?.length() ?: 0L
            } else {
                parsedPayload?.sizeBytes ?: 0L
            }
        val needsLargeTransfer = hasStoredMedia && storedFileSize > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES
        val fileTransferHandler = p2pServiceManager.p2pFileTransferHandler
        return if (needsLargeTransfer && fileTransferHandler != null) {
            fileTransferHandler.startOutgoingTransfer(
                peerId = peer.peerId,
                messageId = savedMsg.id,
                mediaId = mediaId,
                fileName = parsedPayload?.fileName.orEmpty().ifBlank { "attachment" },
                mimeType = parsedPayload?.mimeType.orEmpty().ifBlank { "application/octet-stream" },
                messageType = savedMsg.messageType,
                caption = cmd.body,
                sizeBytes = parsedPayload?.sizeBytes ?: storedFileSize,
                sha256 = parsedPayload?.sha256.orEmpty(),
                transferId = UUID.randomUUID().toString(),
            )
            CompanionCommandAck(
                commandId = cmd.commandId,
                ok = true,
                canonicalMessageId = savedMsg.id,
                deliveryStatus = ChatDeliveryStatus.PENDING,
            )
        } else {
            val wireBody =
                ChatRichContentCodec.encodeOutgoingMessageWireBody(
                    message = savedMsg,
                    mediaBytes = mediaHandler.resolveOutgoingMediaBytes(cmd, mediaId),
                )
            val sendResult =
                p2pServiceManager.sendDirectChatMessage(
                    peer = peer,
                    body = wireBody,
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    messageId = savedMsg.id,
                )
            val finalStatus = if (sendResult.isSuccess) ChatDeliveryStatus.SENT else ChatDeliveryStatus.QUEUED
            chatRepository.saveMessage(savedMsg.copy(deliveryStatus = finalStatus))
            CompanionCommandAck(
                commandId = cmd.commandId,
                ok = sendResult.isSuccess,
                canonicalMessageId = savedMsg.id,
                deliveryStatus = finalStatus,
                error = sendResult.exceptionOrNull()?.message.orEmpty(),
            )
        }
    }

    private suspend fun executeToggleReactionCommand(
        caps: Set<String>,
        cmd: CompanionCommandPacket,
    ): CompanionCommandAck {
        CompanionSyncHandler.requireCap(caps, CompanionCapability.CHAT_SEND)
        val targetMsg =
            if (cmd.emoji.trim().isBlank()) null else chatRepository.getMessageById(cmd.messageId)
        return when {
            cmd.emoji.trim().isBlank() ->
                CompanionCommandAck(cmd.commandId, ok = false, error = "Emoji is required")
            targetMsg == null ->
                CompanionCommandAck(cmd.commandId, ok = false, error = "Message not found")
            else -> {
                p2pServiceManager.toggleMessageReaction(
                    message = targetMsg,
                    emoji = cmd.emoji,
                    targetPeerId = targetMsg.targetPeerId,
                )
                CompanionCommandAck(cmd.commandId, ok = true, canonicalMessageId = cmd.messageId)
            }
        }
    }

    private suspend fun executeDeleteCommand(
        caps: Set<String>,
        cmd: CompanionCommandPacket,
    ): CompanionCommandAck {
        CompanionSyncHandler.requireCap(caps, CompanionCapability.CHAT_SEND)
        val targetMsg =
            chatRepository.getMessageById(cmd.messageId)
                ?: return CompanionCommandAck(cmd.commandId, ok = false, error = "Message not found")
        val now = System.currentTimeMillis()
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        chatRepository.markMessageDeleted(cmd.messageId, now, identity.peerId, pendingDeleteSync = true)
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, targetMsg.targetPeerId)
        if (peer != null) {
            val wire = ChatRichContentCodec.encodeDeleteWireBody(cmd.messageId, now)
            p2pServiceManager.sendDirectChatMessage(
                peer = peer,
                body = wire,
                topic = ChatRichLimits.DELETE_TOPIC,
                messageId = "${ChatRichLimits.DELETE_EVENT_ID_PREFIX}${cmd.messageId}",
            )
        }
        return CompanionCommandAck(cmd.commandId, ok = true, canonicalMessageId = cmd.messageId)
    }

    private suspend fun executeEditCommand(
        caps: Set<String>,
        cmd: CompanionCommandPacket,
    ): CompanionCommandAck {
        CompanionSyncHandler.requireCap(caps, CompanionCapability.CHAT_SEND)
        val newBody = cmd.body.trim()
        if (cmd.messageId.isBlank() || newBody.isBlank()) {
            return CompanionCommandAck(cmd.commandId, ok = false, error = "Invalid edit payload")
        }
        val ok = p2pServiceManager.editMessage(cmd.messageId, newBody)
        return if (ok) {
            CompanionCommandAck(cmd.commandId, ok = true, canonicalMessageId = cmd.messageId)
        } else {
            CompanionCommandAck(cmd.commandId, ok = false, error = "Message cannot be edited")
        }
    }

    private suspend fun executeUpdateLocalProfileCommand(
        caps: Set<String>,
        cmd: CompanionCommandPacket,
    ): CompanionCommandAck {
        CompanionSyncHandler.requireCap(caps, CompanionCapability.SETTINGS_VIEW)
        val payload =
            runCatching { AppJson.decodeFromString<P2pProfileSyncPayload>(cmd.payloadJson) }.getOrNull()
                ?: return CompanionCommandAck(cmd.commandId, ok = false, error = "Invalid profile payload")
        val flags = cmd.body.split(",").map { it.trim() }.toSet()
        val current = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val nextAvatarPath =
            resolveLocalProfileImageFromBase64(
                existingPath = current.avatarUri,
                encodedBase64 = payload.avatarBase64,
                isCover = false,
                allowClear = "clear_avatar" in flags,
            )
        val nextCoverPath =
            resolveLocalProfileImageFromBase64(
                existingPath = current.coverUri,
                encodedBase64 = payload.coverBase64,
                isCover = true,
                allowClear = "clear_cover" in flags,
            )
        P2pIdentityStore.updateLocalProfile(
            credentialRepository = credentialRepository,
            deviceName = payload.deviceName.takeIf { it.isNotBlank() },
            username = payload.username.takeIf { it.isNotBlank() },
            avatarUri = nextAvatarPath,
            coverUri = nextCoverPath,
        )
        scope.launch {
            p2pServiceManager.refreshLocalEndpoints()
            p2pServiceManager.syncLocalProfileToAllPeers()
        }
        return CompanionCommandAck(cmd.commandId, ok = true)
    }

    private fun resolveLocalProfileImageFromBase64(
        existingPath: String,
        encodedBase64: String,
        isCover: Boolean,
        allowClear: Boolean,
    ): String {
        val trimmed = encodedBase64.trim()
        val maxBytes =
            if (isCover) PeerProfileImageStore.MAX_REMOTE_COVER_BYTES else PeerProfileImageStore.MAX_REMOTE_AVATAR_BYTES
        return when {
            trimmed.isEmpty() && allowClear -> {
                PeerProfileImageStore.clearPeerImages(
                    appContext,
                    PeerProfileImageStore.SELF_PROFILE_ID,
                    isCover = isCover,
                )
                ""
            }
            trimmed.isEmpty() || (trimmed.length * 3L) / 4L > maxBytes -> existingPath
            else -> {
                val decoded = runCatching { Base64.decode(trimmed, Base64.DEFAULT) }.getOrNull()
                if (decoded == null || decoded.isEmpty() || decoded.size > maxBytes) {
                    existingPath
                } else {
                    PeerProfileImageStore
                        .savePeerImageBytes(
                            context = appContext,
                            peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                            imageBytes = decoded,
                            isCover = isCover,
                        ).ifBlank { existingPath }
                }
            }
        }
    }
}
