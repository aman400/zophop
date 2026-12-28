package dev.zophop.ui.chats

import dev.zophop.data.ChatThreadSummary
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig

private const val RECENT_ONLINE_WINDOW_MS = 300_000L
private val CHAT_WHITESPACE_REGEX = Regex("\\s+")
private val sharedP2pClient = P2pClient()

data class ConnectedChatDevice(
    val peer: P2pPeerConfig,
    val displayName: String,
    val chatId: String,
    val isMdnsNearby: Boolean,
    val isOnline: Boolean,
    val endpointLabel: String,
    val lastSeenAt: Long,
    val unreadCount: Int = 0,
)

fun normalizeChatThreadKey(raw: String): String =
    raw.trim().lowercase().replace(CHAT_WHITESPACE_REGEX, " ")

fun peerChatId(peerId: String): String = "p2p:${peerId.trim()}"

fun buildConnectedChatDevices(
    credentials: List<Credential>,
    discoveredMdnsPeers: List<DiscoveredMdnsPeer>,
    peerReachability: Map<String, Boolean>,
    chatThreads: List<ChatThreadSummary>,
    nowMs: Long = System.currentTimeMillis(),
): List<ConnectedChatDevice> {
    val threadByLowerId = HashMap<String, ChatThreadSummary>(chatThreads.size * 2)
    val threadByNormalizedId = HashMap<String, ChatThreadSummary>(chatThreads.size * 2)
    for (thread in chatThreads) {
        threadByLowerId.putIfAbsent(thread.chatId.lowercase(), thread)
        threadByNormalizedId.putIfAbsent(normalizeChatThreadKey(thread.chatId), thread)
    }
    val mdnsPeerIds = discoveredMdnsPeers.mapTo(HashSet(discoveredMdnsPeers.size * 2)) { it.peerId.lowercase() }
    return credentials
        .asSequence()
        .filter { it.type.equals(CredentialType.P2P_PEER, ignoreCase = true) }
        .map(P2pIdentityStore::credentialToPeer)
        .filter { it.peerId.isNotBlank() }
        .map { peer ->
            val displayName =
                peer.deviceName
                    .ifBlank { peer.name }
                    .ifBlank { "Peer ${peer.peerId.take(6)}" }
            val canonicalChatId = peerChatId(peer.peerId)
            val matchingThread =
                threadByLowerId[canonicalChatId.lowercase()]
                    ?: listOf(canonicalChatId, peer.peerId, displayName, peer.deviceName, peer.name)
                        .asSequence()
                        .filter { it.isNotBlank() }
                        .mapNotNull { threadByNormalizedId[normalizeChatThreadKey(it)] }
                        .firstOrNull()
            val isMdnsNearby = peer.peerId.lowercase() in mdnsPeerIds
            val explicitStatus = peerReachability[peer.peerId]
            val recentlySeen =
                peer.lastSeenAt > 0L && (nowMs - peer.lastSeenAt) in 0L..RECENT_ONLINE_WINDOW_MS
            val isOnline = isMdnsNearby || explicitStatus == true || (explicitStatus == null && recentlySeen)
            val p2pClient = sharedP2pClient
            val endpointLabel =
                when {
                    isMdnsNearby -> "Nearby"
                    peer.primaryEndpoint.isNotBlank() && p2pClient.isVpnEndpointUrl(peer.primaryEndpoint) -> "VPN"
                    peer.primaryEndpoint.isNotBlank() || peer.fallbackEndpoint.isNotBlank() -> "LAN"
                    else -> ""
                }
            ConnectedChatDevice(
                peer = peer,
                displayName = displayName,
                chatId = canonicalChatId,
                isMdnsNearby = isMdnsNearby,
                isOnline = isOnline,
                endpointLabel = endpointLabel,
                lastSeenAt = peer.lastSeenAt,
                unreadCount = matchingThread?.unreadCount ?: 0,
            )
        }.sortedWith(
            compareByDescending<ConnectedChatDevice> { it.isOnline }
                .thenByDescending { it.isMdnsNearby }
                .thenByDescending { it.lastSeenAt }
                .thenBy { it.displayName.lowercase() },
        ).toList()
}

fun findConnectedDeviceForChat(
    chatId: String,
    chatTitle: String,
    devices: List<ConnectedChatDevice>,
    claimedChatIds: Set<String> = emptySet(),
): ConnectedChatDevice? {
    val normalizedId = normalizeChatThreadKey(chatId)
    val normalizedTitle = normalizeChatThreadKey(chatTitle)
    return devices.firstOrNull { device ->
        device.chatId.equals(chatId.trim(), ignoreCase = true) ||
            normalizeChatThreadKey(device.chatId) == normalizedId ||
            normalizeChatThreadKey(device.peer.peerId) == normalizedId
    } ?: devices.firstOrNull { device ->
        (claimedChatIds.isEmpty() || device.chatId !in claimedChatIds) &&
            (
                normalizeChatThreadKey(device.displayName) == normalizedId ||
                    normalizeChatThreadKey(device.peer.deviceName) == normalizedId ||
                    normalizeChatThreadKey(device.peer.name) == normalizedId ||
                    (normalizedTitle.isNotBlank() && normalizeChatThreadKey(device.displayName) == normalizedTitle)
            )
    }
}
