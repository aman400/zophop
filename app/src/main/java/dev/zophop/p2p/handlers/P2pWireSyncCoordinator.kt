package dev.zophop.p2p.handlers

import android.content.Context
import androidx.core.content.edit
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.CredentialRepository
import dev.zophop.data.DecodedChatWire
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.model.AppJson
import dev.zophop.p2p.EffectivePeerDeliveryPolicy
import dev.zophop.p2p.P2pProfileSyncHelper
import dev.zophop.p2p.handlers.P2pEnvelopeFactory
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pDeliveryOutcome
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal interface P2pDirectMessageSender {
    suspend fun send(
        peer: P2pPeerConfig,
        body: String,
        topic: String,
        messageId: String,
        requireVpn: Boolean,
        timeoutSecondsOverride: Long? = null,
    ): Result<P2pDeliveryOutcome>
}

internal class P2pWireSyncCoordinator(
    private val appContext: Context,
    private val credentialRepository: CredentialRepository,
    private val chatRepository: ChatRepository?,
    private val settingsRepository: SettingsRepository,
    private val profileSyncHelper: P2pProfileSyncHelper,
    private val serviceScope: CoroutineScope,
    private val nowMs: () -> Long,
    private val sanitizeInboundTimestamp: (Long) -> Long,
    private val resolveEffectivePolicy: (P2pPeerConfig?, AppSettings) -> EffectivePeerDeliveryPolicy,
    private val evaluatePeerPreconditions: suspend (EffectivePeerDeliveryPolicy) -> PreconditionResult,
    private val sendDirectChatMessage: P2pDirectMessageSender,
    private val onSyncPendingChatMessages: suspend (String?) -> Unit,
    private val onCompanionLocalProfileUpdated: suspend () -> Unit,
    private val buildProfileSyncPayload: (P2pIdentity) -> P2pProfileSyncPayload,
) {

    suspend fun handleInboundReaction(
        inbound: P2pInboundMessage,
        reaction: DecodedChatWire.Reaction,
    ) {
        val repo = chatRepository ?: return
        val targetMessage = repo.getMessageById(reaction.targetMessageId) ?: return
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, inbound.peerId)
        val reactorName =
            peer?.name?.ifBlank { peer.deviceName }
                ?: inbound.peerName.ifBlank { "Peer ${inbound.peerId.take(6)}" }
        val updatedAt = sanitizeInboundTimestamp(reaction.updatedAt.takeIf { it > 0L } ?: inbound.timestamp)
        repo.upsertReactionIfNewer(
            ChatReactionEntity(
                messageId = targetMessage.id,
                chatId = targetMessage.chatId,
                reactorPeerId = inbound.peerId,
                reactorName = reactorName,
                emoji = if (reaction.removed) "" else reaction.emoji,
                isRemoved = reaction.removed,
                updatedAt = updatedAt,
                pendingSync = false,
                lastEventId = inbound.messageId,
                targetPeerId = inbound.peerId,
            ),
        )
    }

    suspend fun toggleMessageReaction(
        message: ChatMessageEntity,
        emoji: String,
        targetPeerId: String,
    ) {
        val repo = chatRepository ?: return
        val cleanEmoji = emoji.trim().take(32)
        if (cleanEmoji.isBlank()) return
        val existing = repo.getReaction(message.id, ChatRichLimits.LOCAL_SELF_REACTOR_ID)
        val isRemoving = existing != null && !existing.isRemoved && existing.emoji == cleanEmoji
        val now = nowMs()
        val eventId = "react_${java.util.UUID.randomUUID()}"
        val effectivePeerId = targetPeerId.ifBlank { message.targetPeerId }
        repo.upsertReactionIfNewer(
            ChatReactionEntity(
                messageId = message.id,
                chatId = message.chatId,
                reactorPeerId = ChatRichLimits.LOCAL_SELF_REACTOR_ID,
                reactorName = "You",
                emoji = if (isRemoving) "" else cleanEmoji,
                isRemoved = isRemoving,
                updatedAt = now,
                pendingSync = effectivePeerId.isNotBlank(),
                lastEventId = eventId,
                targetPeerId = effectivePeerId,
            ),
        )
        if (effectivePeerId.isNotBlank()) {
            serviceScope.launch {
                onSyncPendingChatMessages(effectivePeerId)
            }
        }
    }

    suspend fun syncPendingReactions(
        repo: ChatRepository,
        targetPeerId: String?,
        settings: AppSettings,
    ) {
        val pending =
            if (targetPeerId.isNullOrBlank()) {
                repo.getAllPendingOutgoingReactions()
            } else {
                repo.getPendingOutgoingReactionsForPeer(targetPeerId)
            }
        if (pending.isEmpty()) return
        pending
            .groupBy { it.targetPeerId }
            .forEach { (peerId, reactions) ->
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
                val policy = resolveEffectivePolicy(peer, settings)
                val precGate = evaluatePeerPreconditions(policy)
                if (precGate is PreconditionResult.Failed) return@forEach
                val syncedIds = mutableListOf<String>()
                for (reaction in reactions) {
                    val eventId = reaction.lastEventId.trim()
                    if (eventId.isBlank()) continue
                    val wireBody =
                        ChatRichContentCodec.encodeReactionWireBody(
                            targetMessageId = reaction.messageId,
                            emoji = reaction.emoji,
                            removed = reaction.isRemoved,
                            updatedAt = reaction.updatedAt,
                        )
                    val res =
                        sendDirectChatMessage.send(
                            peer = peer,
                            body = wireBody,
                            topic = ChatRichLimits.REACTION_TOPIC,
                            messageId = eventId,
                            requireVpn = policy.requireVpn,
                        )
                    if (res.isSuccess) {
                        syncedIds += eventId
                    } else {
                        break
                    }
                }
                if (syncedIds.isNotEmpty()) {
                    repo.markReactionsSyncedByEventIds(peerId, syncedIds)
                }
            }
    }

    suspend fun handleInboundDelete(
        inbound: P2pInboundMessage,
        delete: DecodedChatWire.Delete,
    ) {
        val repo = chatRepository ?: return
        val targetMessage = repo.getMessageById(delete.targetMessageId) ?: return
        if (targetMessage.direction != ChatDirection.INCOMING) return
        if (targetMessage.targetPeerId.isNotBlank() &&
            !targetMessage.targetPeerId.equals(inbound.peerId, ignoreCase = true)
        ) {
            return
        }
        if (targetMessage.isDeleted) return
        val mediaId = ChatRichContentCodec.parsePayload(targetMessage.payloadJson)?.mediaId.orEmpty()
        if (mediaId.isNotBlank()) {
            ChatMediaStore.deleteMedia(appContext, mediaId)
        }
        val deletedAt = sanitizeInboundTimestamp(delete.deletedAt.takeIf { it > 0L } ?: inbound.timestamp)
        repo.markMessageDeleted(
            messageId = targetMessage.id,
            deletedAt = deletedAt,
            deletedBy = inbound.peerId,
            pendingDeleteSync = false,
        )
        val remainingUnread = runCatching { repo.getUnreadMessagesForChat(targetMessage.chatId, limit = 1) }.getOrNull().orEmpty()
        if (remainingUnread.isEmpty()) {
            ChatNotificationHelper.cancelChatNotifications(
                context = appContext,
                identifiers =
                    setOfNotNull(
                        targetMessage.chatId,
                        targetMessage.chatTitle.takeIf { it.isNotBlank() },
                        targetMessage.targetPeerId.takeIf { it.isNotBlank() },
                    ),
                preserveActiveBubbles = true,
            )
        }
    }

    suspend fun deleteMessageForEveryone(
        messageId: String,
        deleteMedia: Boolean = true,
    ): Boolean {
        val repo = chatRepository ?: return false
        val msg = repo.getMessageById(messageId) ?: return false
        if (msg.direction != ChatDirection.OUTGOING) return false
        if (deleteMedia) {
            val mediaId = ChatRichContentCodec.parsePayload(msg.payloadJson)?.mediaId.orEmpty()
            if (mediaId.isNotBlank()) {
                ChatMediaStore.deleteMedia(appContext, mediaId)
            }
        }
        if (msg.isDeleted) return true
        val wasUnsentLocally =
            msg.deliveryStatus == ChatDeliveryStatus.PENDING ||
                msg.deliveryStatus == ChatDeliveryStatus.QUEUED
        val shouldSyncToPeer = !wasUnsentLocally && msg.targetPeerId.isNotBlank()
        val now = nowMs()
        repo.markMessageDeleted(
            messageId = msg.id,
            deletedAt = now,
            deletedBy = ChatRichLimits.LOCAL_SELF_REACTOR_ID,
            pendingDeleteSync = shouldSyncToPeer,
        )
        if (shouldSyncToPeer) {
            serviceScope.launch {
                onSyncPendingChatMessages(msg.targetPeerId)
            }
        }
        return true
    }

    suspend fun syncPendingDeletes(
        repo: ChatRepository,
        targetPeerId: String?,
        settings: AppSettings,
    ) {
        val pending =
            if (targetPeerId.isNullOrBlank()) {
                repo.getAllPendingDeleteMessages()
            } else {
                repo.getPendingDeleteMessagesForPeer(targetPeerId)
            }
        if (pending.isEmpty()) return
        pending
            .groupBy { it.targetPeerId }
            .forEach { (peerId, deletedMsgs) ->
                if (peerId.isBlank()) return@forEach
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
                val policy = resolveEffectivePolicy(peer, settings)
                val precGate = evaluatePeerPreconditions(policy)
                if (precGate is PreconditionResult.Failed) return@forEach
                val syncedMessageIds = mutableListOf<String>()
                for (deletedMsg in deletedMsgs) {
                    val wireBody =
                        ChatRichContentCodec.encodeDeleteWireBody(
                            targetMessageId = deletedMsg.id,
                            deletedAt = deletedMsg.deletedAt,
                        )
                    val res =
                        sendDirectChatMessage.send(
                            peer = peer,
                            body = wireBody,
                            topic = ChatRichLimits.DELETE_TOPIC,
                            messageId = "${ChatRichLimits.DELETE_EVENT_ID_PREFIX}${deletedMsg.id}",
                            requireVpn = policy.requireVpn,
                        )
                    if (res.isSuccess) {
                        syncedMessageIds += deletedMsg.id
                    } else {
                        break
                    }
                }
                if (syncedMessageIds.isNotEmpty()) {
                    repo.markDeletesSynced(syncedMessageIds)
                }
            }
    }

    suspend fun handleInboundEdit(
        inbound: P2pInboundMessage,
        edit: DecodedChatWire.Edit,
    ) {
        val repo = chatRepository
        val targetMessage = repo?.getMessageById(edit.targetMessageId)
        val peerMatches =
            targetMessage != null &&
                (
                    targetMessage.targetPeerId.isBlank() ||
                        targetMessage.targetPeerId.equals(inbound.peerId, ignoreCase = true)
                )
        val allowByDirection =
            targetMessage != null &&
                (
                    targetMessage.direction == ChatDirection.INCOMING ||
                        ChatMarkdownParser.isChecklistOnlyToggle(targetMessage.body, edit.newBody)
                )
        val editedAt = sanitizeInboundTimestamp(edit.editedAt.takeIf { it > 0L } ?: inbound.timestamp)
        val canApply =
            repo != null &&
                targetMessage != null &&
                peerMatches &&
                allowByDirection &&
                !targetMessage.isDeleted &&
                targetMessage.messageType.equals(ChatMessageType.TEXT, ignoreCase = true) &&
                (!targetMessage.isEdited || editedAt >= targetMessage.editedAt)
        if (canApply) {
            repo.markMessageEdited(
                messageId = targetMessage.id,
                newBody = edit.newBody,
                editedAt = editedAt,
                pendingEditSync = false,
            )
        }
    }

    suspend fun editMessage(
        messageId: String,
        newBody: String,
    ): Boolean {
        val repo = chatRepository
        val trimmed = newBody.trim().take(ChatRichLimits.MAX_CAPTION_LENGTH)
        val msg = if (repo != null && trimmed.isNotBlank()) repo.getMessageById(messageId) else null
        val isEditable =
            msg != null &&
                (
                    msg.direction == ChatDirection.OUTGOING ||
                        ChatMarkdownParser.isChecklistOnlyToggle(msg.body, trimmed)
                ) &&
                !msg.isDeleted &&
                msg.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)
        return when {
            repo == null || msg == null || !isEditable -> false
            msg.body == trimmed -> true
            else -> {
                val wasUnsentLocally =
                    msg.deliveryStatus == ChatDeliveryStatus.PENDING ||
                        msg.deliveryStatus == ChatDeliveryStatus.QUEUED ||
                        msg.deliveryStatus == ChatDeliveryStatus.FAILED
                val shouldSyncToPeer = !wasUnsentLocally && msg.targetPeerId.isNotBlank()
                val now = nowMs()
                repo.markMessageEdited(
                    messageId = msg.id,
                    newBody = trimmed,
                    editedAt = now,
                    pendingEditSync = shouldSyncToPeer,
                )
                if (shouldSyncToPeer) {
                    serviceScope.launch {
                        onSyncPendingChatMessages(msg.targetPeerId)
                    }
                }
                true
            }
        }
    }

    suspend fun syncPendingEdits(
        repo: ChatRepository,
        targetPeerId: String?,
        settings: AppSettings,
    ) {
        val pending =
            if (targetPeerId.isNullOrBlank()) {
                repo.getAllPendingEditMessages()
            } else {
                repo.getPendingEditMessagesForPeer(targetPeerId)
            }
        if (pending.isEmpty()) return
        pending
            .groupBy { it.targetPeerId }
            .forEach { (peerId, editedMsgs) ->
                if (peerId.isBlank()) return@forEach
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
                val policy = resolveEffectivePolicy(peer, settings)
                val precGate = evaluatePeerPreconditions(policy)
                if (precGate is PreconditionResult.Failed) return@forEach
                val syncedMessageIds = mutableListOf<String>()
                for (editedMsg in editedMsgs) {
                    val wireBody =
                        ChatRichContentCodec.encodeEditWireBody(
                            targetMessageId = editedMsg.id,
                            newBody = editedMsg.body,
                            editedAt = editedMsg.editedAt,
                        )
                    val res =
                        sendDirectChatMessage.send(
                            peer = peer,
                            body = wireBody,
                            topic = ChatRichLimits.EDIT_TOPIC,
                            messageId = "${ChatRichLimits.EDIT_EVENT_ID_PREFIX}${editedMsg.id}_${editedMsg.editedAt}",
                            requireVpn = policy.requireVpn,
                        )
                    if (res.isSuccess) {
                        syncedMessageIds += editedMsg.id
                    } else {
                        break
                    }
                }
                if (syncedMessageIds.isNotEmpty()) {
                    repo.markEditsSynced(syncedMessageIds)
                }
            }
    }

    fun buildProfileSyncPayload(localIdentity: P2pIdentity): P2pProfileSyncPayload =
        profileSyncHelper.buildProfileSyncPayload(localIdentity)

    suspend fun syncLocalProfileToAllPeers() {
        withContext(Dispatchers.IO) {
            runCatching { onCompanionLocalProfileUpdated() }
            syncPendingProfiles()
        }
    }

    suspend fun syncLocalProfileToPeer(peer: P2pPeerConfig) {
        withContext(Dispatchers.IO) {
            syncPendingProfiles(targetPeerId = peer.peerId)
        }
    }

    suspend fun syncPendingProfiles(
        targetPeerId: String? = null,
        settings: AppSettings = settingsRepository.getSettings(),
    ) {
        val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        if (localIdentity.profileUpdatedAt <= 0L) return
        val peers =
            if (targetPeerId.isNullOrBlank()) {
                P2pIdentityStore.getAllPeers(credentialRepository)
            } else {
                listOfNotNull(P2pIdentityStore.findPeerByPeerId(credentialRepository, targetPeerId))
            }
        val unsynced = peers.filter { localIdentity.profileUpdatedAt > it.syncedLocalProfileUpdatedAt }
        if (unsynced.isEmpty()) return
        val payloadJson = AppJson.encodeToString(buildProfileSyncPayload(localIdentity))
        val messageId = "${P2pConstants.PROFILE_EVENT_ID_PREFIX}${localIdentity.profileUpdatedAt}"
        for (peer in unsynced) {
            val policy = resolveEffectivePolicy(peer, settings)
            val precGate = evaluatePeerPreconditions(policy)
            if (precGate is PreconditionResult.Failed) continue
            val res =
                sendDirectChatMessage.send(
                    peer,
                    payloadJson,
                    P2pConstants.PROFILE_SYNC_TOPIC,
                    messageId,
                    policy.requireVpn,
                    12L,
                )
            if (res.isSuccess) {
                P2pIdentityStore.markPeerLocalProfileSynced(
                    credentialRepository = credentialRepository,
                    peerId = peer.peerId,
                    profileUpdatedAt = localIdentity.profileUpdatedAt,
                )
            }
        }
    }

    suspend fun handleInboundProfileSync(inbound: P2pInboundMessage) {
        profileSyncHelper.handleInboundProfileSync(inbound)
    }

    fun encodeWirePayloadForMessage(message: ChatMessageEntity): String? =
        P2pEnvelopeFactory.encodeWirePayloadForMessage(appContext, message)
}
