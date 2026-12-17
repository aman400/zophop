package dev.zophop.feature.chat.domain

import dev.zophop.data.ChatRepository
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.peerChatId

suspend fun reconcilePeerChatThreads(
    chatRepository: ChatRepository,
    peers: List<P2pPeerConfig>,
    context: android.content.Context? = null,
    existingThreadTitles: Map<String, String> = emptyMap(),
) {
    val activePeerIds = peers.map { it.peerId }
    val activePeerSet = activePeerIds.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
    for (peer in peers) {
        reconcileSinglePeerChatThread(
            chatRepository = chatRepository,
            peer = peer,
            activePeerIds = activePeerIds,
            activePeerSet = activePeerSet,
            context = context,
            existingThreadTitles = existingThreadTitles,
        )
    }
}

private suspend fun reconcileSinglePeerChatThread(
    chatRepository: ChatRepository,
    peer: P2pPeerConfig,
    activePeerIds: List<String>,
    activePeerSet: Set<String>,
    context: android.content.Context?,
    existingThreadTitles: Map<String, String>,
) {
    val displayName =
        peer.deviceName
            .ifBlank { peer.name }
            .ifBlank { "Peer ${peer.peerId.take(6)}" }
    val canonicalChatId = peerChatId(peer.peerId)
    val aliasKeys =
        listOf(canonicalChatId, displayName, peer.deviceName, peer.name, peer.peerId)
            .filter { it.isNotBlank() }
            .map(ChatNotificationHelper::normalizeChatKey)
            .distinct()
    val peerChatIds = chatRepository.getDistinctChatIdsForPeer(peer.peerId)
    val matchingAliasIds = chatRepository.findExistingChatIds(aliasKeys)
    val orphanedTitleMatchIds =
        existingThreadTitles
            .filter { (threadChatId, threadTitle) ->
                threadChatId != canonicalChatId &&
                    ChatNotificationHelper.normalizeChatKey(threadTitle) in aliasKeys &&
                    chatRepository.getDistinctPeerIdsInChats(listOf(threadChatId)).all { candidate ->
                        val norm = candidate.trim().lowercase()
                        norm.isBlank() || norm !in activePeerSet
                    }
            }.keys
    val staleChatIds =
        (peerChatIds + matchingAliasIds + orphanedTitleMatchIds)
            .filter { it.isNotBlank() && it != canonicalChatId }
            .distinct()
    val hasOrphanedPeersInCanonical =
        canonicalChatId.isNotBlank() &&
            chatRepository.getDistinctPeerIdsInChats(listOf(canonicalChatId)).any { candidatePeerId ->
                val normalized = candidatePeerId.trim().lowercase()
                normalized.isNotBlank() &&
                    !normalized.equals(peer.peerId.trim(), ignoreCase = true) &&
                    normalized !in activePeerSet
            }
    val existingTitle = existingThreadTitles[canonicalChatId]
    val needsTitleSync = existingTitle != null && existingTitle != displayName
    if (staleChatIds.isEmpty() && !hasOrphanedPeersInCanonical && !needsTitleSync) return

    chatRepository.renamePeerChatThread(
        peerId = peer.peerId,
        oldChatIds = staleChatIds,
        newChatId = canonicalChatId,
        newChatTitle = displayName,
        activePeerIds = activePeerIds,
    )
    val ctx = context ?: return
    staleChatIds.forEach { staleId ->
        ChatNotificationHelper.removeConversationShortcut(ctx, staleId)
    }
    ChatNotificationHelper.publishConversationShortcut(
        ctx,
        canonicalChatId,
        displayName,
        peer.peerId,
    )
}
