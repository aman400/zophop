package dev.zophop.feature.chat.domain

import dev.zophop.data.ChatRepository
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.plugin.p2p.P2pPeerConfig

suspend fun reconcilePeerChatThreads(
    chatRepository: ChatRepository,
    peers: List<P2pPeerConfig>,
    context: android.content.Context? = null,
) {
    val activePeerIds = peers.map { it.peerId }
    val activePeerSet = activePeerIds.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
    for (peer in peers) {
        val displayName =
            peer.name
                .ifBlank { peer.deviceName }
                .ifBlank { "Peer ${peer.peerId.take(6)}" }
        val canonicalChatId = ChatNotificationHelper.normalizeChatKey(displayName)
        val aliasKeys =
            listOf(displayName, peer.name, peer.deviceName, peer.peerId)
                .filter { it.isNotBlank() }
                .map(ChatNotificationHelper::normalizeChatKey)
                .distinct()
        val peerChatIds = chatRepository.getDistinctChatIdsForPeer(peer.peerId)
        val matchingAliasIds = chatRepository.findExistingChatIds(aliasKeys)
        val staleChatIds =
            (peerChatIds + matchingAliasIds)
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
        if (staleChatIds.isNotEmpty() || hasOrphanedPeersInCanonical) {
            chatRepository.renamePeerChatThread(
                peerId = peer.peerId,
                oldChatIds = staleChatIds,
                newChatId = canonicalChatId,
                newChatTitle = displayName,
                activePeerIds = activePeerIds,
            )
            context?.let { ctx ->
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
        }
    }
}
