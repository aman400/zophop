package dev.zophop.p2p

import android.content.Context
import androidx.core.content.pm.ShortcutManagerCompat
import dev.zophop.data.ChatRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import java.util.Base64

internal class P2pProfileSyncHelper(
    private val appContext: Context,
    private val credentialRepository: CredentialRepository,
    private val chatRepository: ChatRepository?,
    private val onRemotePeerProfileUpdated: (suspend (peerId: String) -> Unit)? = null,
) {
    fun buildProfileSyncPayload(localIdentity: P2pIdentity): P2pProfileSyncPayload {
        val avatarBytes =
            PeerProfileImageStore.readProfileImageBytes(
                path = localIdentity.avatarUri,
                maxBytes = PeerProfileImageStore.MAX_AVATAR_BYTES,
            )
        val coverBytes =
            PeerProfileImageStore.readProfileImageBytes(
                path = localIdentity.coverUri,
                maxBytes = PeerProfileImageStore.MAX_COVER_BYTES,
            )
        val encoder = Base64.getEncoder()
        return P2pProfileSyncPayload(
            profileUpdatedAt = localIdentity.profileUpdatedAt,
            deviceName = localIdentity.deviceName,
            username = localIdentity.username,
            avatarBase64 = avatarBytes?.let { encoder.encodeToString(it) }.orEmpty(),
            coverBase64 = coverBytes?.let { encoder.encodeToString(it) }.orEmpty(),
        )
    }

    suspend fun handleInboundProfileSync(inbound: P2pInboundMessage) {
        val payload =
            runCatching { AppJson.decodeFromString<P2pProfileSyncPayload>(inbound.body) }.getOrNull()
                ?: return
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, inbound.peerId) ?: return
        val incomingTs = payload.profileUpdatedAt
        if (incomingTs <= 0L || incomingTs < peer.remoteProfileUpdatedAt) return

        val nextAvatarPath =
            resolveInboundProfileImagePath(
                peerId = peer.peerId,
                existingPath = peer.avatarUri,
                encodedBase64 = payload.avatarBase64,
                maxBytes = PeerProfileImageStore.MAX_REMOTE_AVATAR_BYTES,
                isCover = false,
            )
        val nextCoverPath =
            resolveInboundProfileImagePath(
                peerId = peer.peerId,
                existingPath = peer.coverUri,
                encodedBase64 = payload.coverBase64,
                maxBytes = PeerProfileImageStore.MAX_REMOTE_COVER_BYTES,
                isCover = true,
            )

        P2pIdentityStore.updatePeerRemoteProfile(
            credentialRepository = credentialRepository,
            peerId = peer.peerId,
            avatarUri = nextAvatarPath,
            coverUri = nextCoverPath,
            remoteProfileUpdatedAt = incomingTs,
            deviceName = payload.deviceName,
            username = payload.username,
        )
        runCatching { onRemotePeerProfileUpdated?.invoke(peer.peerId) }
        val repo = chatRepository
        val updatedDeviceName = payload.deviceName.trim()
        if (repo != null && updatedDeviceName.isNotBlank()) {
            val canonicalChatId = "p2p:${peer.peerId.trim()}"
            val allPeers = P2pIdentityStore.getAllPeers(credentialRepository)
            val activePeerIds = allPeers.map { it.peerId }
            val staleChatIds =
                repo.getDistinctChatIdsForPeer(peer.peerId)
                    .filter { it.isNotBlank() && it != canonicalChatId }
                    .distinct()
            repo.renamePeerChatThread(
                peerId = peer.peerId,
                oldChatIds = staleChatIds,
                newChatId = canonicalChatId,
                newChatTitle = updatedDeviceName,
                activePeerIds = activePeerIds,
            )
        }
        val canonicalChatId = "p2p:${peer.peerId.trim()}"
        val resolvedTitle = payload.deviceName.trim().ifBlank { peer.deviceName }.ifBlank { canonicalChatId }
        val hasExistingShortcut =
            runCatching { ShortcutManagerCompat.getDynamicShortcuts(appContext) }
                .getOrDefault(emptyList())
                .any { existing ->
                    val existingPeerId = existing.intent.getStringExtra("extra_open_peer_id").orEmpty()
                    val existingChatId = existing.intent.getStringExtra("extra_open_chat_id").orEmpty()
                    existingPeerId.equals(peer.peerId, ignoreCase = true) ||
                        existingChatId.equals(canonicalChatId, ignoreCase = true)
                }
        if (hasExistingShortcut) {
            ChatNotificationHelper.publishConversationShortcut(
                context = appContext,
                chatId = canonicalChatId,
                displayTitle = resolvedTitle,
                peerId = peer.peerId,
            )
        }
    }

    fun resolveInboundProfileImagePath(
        peerId: String,
        existingPath: String,
        encodedBase64: String,
        maxBytes: Int,
        isCover: Boolean,
    ): String {
        val trimmed = encodedBase64.trim()
        return if (trimmed.isEmpty()) {
            PeerProfileImageStore.clearPeerImages(appContext, peerId, isCover = isCover)
            ""
        } else {
            val estimatedBytes = (trimmed.length * 3L) / 4L
            val decoded =
                if (estimatedBytes <= maxBytes) {
                    runCatching { Base64.getDecoder().decode(trimmed) }.getOrNull()
                } else {
                    null
                }
            val savedPath =
                if (decoded != null && decoded.isNotEmpty() && decoded.size <= maxBytes) {
                    PeerProfileImageStore.savePeerImageBytes(
                        context = appContext,
                        peerId = peerId,
                        imageBytes = decoded,
                        isCover = isCover,
                    )
                } else {
                    ""
                }
            savedPath.ifBlank { existingPath }
        }
    }
}
