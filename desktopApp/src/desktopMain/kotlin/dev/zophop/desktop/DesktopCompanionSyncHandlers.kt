package dev.zophop.desktop

import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.desktop.DesktopCompanionClient.Companion.CHUNK_ASSEMBLY_TTL_MS
import dev.zophop.desktop.DesktopCompanionClient.Companion.COMPANION_SYNCED_IMMICH_CRED_ID
import dev.zophop.desktop.DesktopCompanionClient.Companion.COMPANION_SYNCED_IMMICH_CRED_NAME
import dev.zophop.desktop.DesktopCompanionClient.Companion.MAX_CONSECUTIVE_AUTH_REJECTIONS
import dev.zophop.desktop.DesktopCompanionClient.Companion.MAX_INBOUND_MEDIA_CHUNKS
import dev.zophop.desktop.DesktopCompanionClient.Companion.RECENT_NOTIFY_WINDOW_MS
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.immich.ImmichClient
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionConfigSyncPayload
import dev.zophop.plugin.p2p.CompanionEventPacket
import dev.zophop.plugin.p2p.CompanionEventType
import dev.zophop.plugin.p2p.CompanionMediaResponse
import dev.zophop.plugin.p2p.CompanionMessageSnapshot
import dev.zophop.plugin.p2p.CompanionNotificationPayload
import dev.zophop.plugin.p2p.CompanionPeerSummary
import dev.zophop.plugin.p2p.CompanionReactionSnapshot
import dev.zophop.plugin.p2p.CompanionSyncBatch
import dev.zophop.plugin.p2p.CompanionSyncScope
import dev.zophop.plugin.p2p.FindMyDeviceStatePayload
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pMessageSendRequest
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Base64
import java.util.UUID

internal suspend fun DesktopCompanionClient.applySyncBatch(
    batch: CompanionSyncBatch,
    viaRelay: Boolean,
) {
    when (batch.status) {
        "RESYNC_REQUIRED" -> {
            persistSyncCursor(batch.epochId, 0L, snapshotDone = false)
            mutableState.value = mutableState.value.copy(epochId = batch.epochId, lastSyncedSeq = 0L, snapshotDone = false)
            scope.launch { requestInitialOrCatchUpSync() }
            return
        }
        "FORBIDDEN" -> {
            mutableState.value = mutableState.value.copy(status = CompanionConnectionStatus.REVOKED, lastError = "Access revoked by phone")
            return
        }
    }
    val isFullSnapshot = batch.scope == CompanionSyncScope.FULL_SNAPSHOT
    val isChunkedSnapshot = isFullSnapshot && batch.nextPageToken.startsWith("chunk:")
    val isContinuationChunk = isChunkedSnapshot && !batch.nextPageToken.startsWith("chunk:1/")
    val isFinalSnapshotChunk = !isFullSnapshot || !batch.hasMore

    batch.config?.let { applyConfigSync(it) }
    batch.localProfile?.let { lp ->
        if (lp.avatarBase64.isNotBlank() || lp.coverBase64.isNotBlank()) {
            container.applyCompanionLocalProfile(lp)
        }
    }
    val shouldReplacePeers = (isFullSnapshot && !isContinuationChunk) || batch.peers.isNotEmpty()
    if (shouldReplacePeers) {
        val previousPeerIds = mutableSyncedPeers.value.map { it.peerId }
        val existingById = mutableSyncedPeers.value.associateBy { it.peerId.lowercase() }
        val merged =
            batch.peers.map { incoming ->
                val saved = savePeerProfileImages(incoming, clearWhenEmpty = false)
                val prev = existingById[incoming.peerId.lowercase()]
                saved.copy(
                    hasAvatar = incoming.hasAvatar || prev?.hasAvatar == true || hasCachedPeerImage(incoming.peerId, false),
                    hasCover = incoming.hasCover || prev?.hasCover == true || hasCachedPeerImage(incoming.peerId, true),
                )
            }
        mutableSyncedPeers.value = merged
        persistSyncedPeers(merged)
        if (isFullSnapshot && !isContinuationChunk) {
            val incomingIdsLower = batch.peers.map { it.peerId.lowercase() }.toSet()
            val removedIds =
                previousPeerIds.filter { it.lowercase() !in incomingIdsLower }
            removedIds.forEach { removedId ->
                removeSyncedPeerAndChats(removedId)
            }
        }
    }
    if (batch.messages.isNotEmpty()) {
        batch.messages.forEach(::ensurePeerFromMessage)
        val entities = batch.messages.map(::fromMessageSnapshot)
        container.chatRepository.saveMessagesIfAbsent(entities)
        entities.forEach { entity ->
            val payload = ChatRichContentCodec.parsePayload(entity.payloadJson)
            if (payload != null && payload.mediaId.isNotBlank()) {
                val existing = container.resolveMediaFile(payload.mediaId, payload.fileName)
                if (existing == null || !existing.exists()) {
                    scope.launch {
                        requestMedia(
                            mediaId = payload.mediaId,
                            chatId = entity.chatId,
                            fileName = payload.fileName,
                            blobId = payload.blobId,
                            blobEncryptionKey = payload.blobEncryptionKey,
                            expectedSha256 = payload.sha256,
                            targetPeerId = entity.targetPeerId,
                        )
                    }
                }
            }
        }
    }
    batch.reactions.forEach { r ->
        container.chatRepository.upsertReactionIfNewer(fromReactionSnapshot(r))
    }
    batch.events.forEach { ev ->
        applyEvent(ev, viaRelay)
    }
    when (batch.scope) {
        CompanionSyncScope.FULL_SNAPSHOT -> {
            val chunkCounts = batch.messages.groupingBy { it.chatId }.eachCount()
            if (isChunkedSnapshot) {
                val reqKey = batch.requestId.ifBlank { batch.epochId }
                if (!isContinuationChunk || pendingSnapshotRequestId != reqKey) {
                    pendingSnapshotCountsByChat.clear()
                    pendingSnapshotRequestId = reqKey
                }
                chunkCounts.forEach { (cid, count) ->
                    pendingSnapshotCountsByChat.merge(cid, count, Int::plus)
                }
                if (isFinalSnapshotChunk) {
                    val nextMap = mutableHasMoreOlderByChat.value.toMutableMap()
                    pendingSnapshotCountsByChat.forEach { (cid, count) ->
                        if (count >= P2pConstants.COMPANION_INITIAL_MESSAGES_PER_CHAT) {
                            nextMap[cid] = true
                        }
                    }
                    mutableHasMoreOlderByChat.value = nextMap
                    pendingSnapshotCountsByChat.clear()
                    pendingSnapshotRequestId = ""
                }
            } else {
                val nextMap = mutableHasMoreOlderByChat.value.toMutableMap()
                chunkCounts.forEach { (cid, count) ->
                    if (count >= P2pConstants.COMPANION_INITIAL_MESSAGES_PER_CHAT) {
                        nextMap[cid] = true
                    }
                }
                mutableHasMoreOlderByChat.value = nextMap
            }
        }
        CompanionSyncScope.OLDER_MESSAGES -> {
            val targetChatId =
                pendingOlderRequestChatIds.remove(batch.requestId)
                    ?: batch.messages.firstOrNull()?.chatId.orEmpty()
            if (targetChatId.isNotBlank()) {
                mutableLoadingOlderChatIds.value = mutableLoadingOlderChatIds.value - targetChatId
                mutableHasMoreOlderByChat.value = mutableHasMoreOlderByChat.value + (targetChatId to batch.hasMore)
            }
        }
    }
    val nextEpoch = batch.epochId.ifBlank { mutableState.value.epochId }
    if (isFullSnapshot && !isFinalSnapshotChunk) {
        mutableState.value =
            mutableState.value.copy(
                status = CompanionConnectionStatus.SYNCING,
                epochId = nextEpoch,
                lastSyncAtMs = System.currentTimeMillis(),
                lastError = "",
            )
    } else {
        val nextSeq = maxOf(mutableState.value.lastSyncedSeq, batch.latestSeq)
        val snapshotDone = mutableState.value.snapshotDone || isFullSnapshot
        persistSyncCursor(nextEpoch, nextSeq, snapshotDone)
        mutableState.value =
            mutableState.value.copy(
                status = if (viaRelay) CompanionConnectionStatus.CONNECTED_RELAY else CompanionConnectionStatus.CONNECTED_LAN,
                epochId = nextEpoch,
                lastSyncedSeq = nextSeq,
                snapshotDone = snapshotDone,
                lastSyncAtMs = System.currentTimeMillis(),
                lastError = "",
            )
    }
}

internal suspend fun DesktopCompanionClient.applyEvent(
    ev: CompanionEventPacket,
    viaRelay: Boolean,
) {
    when (ev.eventType) {
        CompanionEventType.COMPANION_REVOKED -> {
            mutableState.value = mutableState.value.copy(status = CompanionConnectionStatus.REVOKED, lastError = "Unlinked from Android phone")
            onNotify("Companion Unlinked", "This computer was removed from your Android phone.")
            return
        }
        CompanionEventType.CONFIG_SYNC -> {
            runCatching { AppJson.decodeFromString<CompanionConfigSyncPayload>(ev.payloadJson) }
                .getOrNull()?.let { applyConfigSync(it) }
        }
        CompanionEventType.PEER_UPSERT -> {
            val peer = runCatching { AppJson.decodeFromString<CompanionPeerSummary>(ev.payloadJson) }.getOrNull()
            if (peer != null) {
                val saved = savePeerProfileImages(peer, clearWhenEmpty = true)
                val updated =
                    mutableSyncedPeers.value
                        .filterNot { it.peerId.equals(saved.peerId, ignoreCase = true) } + saved
                mutableSyncedPeers.value = updated
                persistSyncedPeers(updated)
            }
        }
        CompanionEventType.LOCAL_PROFILE_UPDATED -> {
            val payload = runCatching { AppJson.decodeFromString<P2pProfileSyncPayload>(ev.payloadJson) }.getOrNull()
            if (payload != null) {
                container.applyCompanionLocalProfile(payload)
            }
        }
        CompanionEventType.FIND_MY_DEVICE_STATE -> {
            val payload = runCatching { AppJson.decodeFromString<FindMyDeviceStatePayload>(ev.payloadJson) }.getOrNull()
            if (payload != null) {
                mutableState.value = mutableState.value.copy(findMyDeviceRinging = payload.isRinging)
            }
        }
        CompanionEventType.COMPANION_NOTIFICATION -> {
            val payload = runCatching { AppJson.decodeFromString<CompanionNotificationPayload>(ev.payloadJson) }.getOrNull()
            if (payload != null) {
                container.notificationHistoryStore.record(payload)
                container.notificationManager.notifyCompanionAlert(
                    title = payload.title.ifBlank { "ZopHop Alert" },
                    body = payload.body,
                    playSound = payload.playSound,
                )
            }
        }
        CompanionEventType.LIVE_LOCATION_UPDATE -> {
            if (hasCapability(CompanionCapability.LOCATION_VIEW) &&
                ev.targetPeerId.isNotBlank() &&
                ev.payloadJson.isNotBlank()
            ) {
                container.locationManager.handleInboundLocationSignal(
                    peerId = ev.targetPeerId,
                    topic = P2pConstants.LIVE_LOCATION_UPDATE_TOPIC,
                    body = ev.payloadJson,
                )
            }
        }
        CompanionEventType.LIVE_LOCATION_STOP -> {
            if (hasCapability(CompanionCapability.LOCATION_VIEW) &&
                ev.targetPeerId.isNotBlank() &&
                ev.payloadJson.isNotBlank()
            ) {
                container.locationManager.handleInboundLocationSignal(
                    peerId = ev.targetPeerId,
                    topic = P2pConstants.LIVE_LOCATION_STOP_TOPIC,
                    body = ev.payloadJson,
                )
            }
        }
        CompanionEventType.PEER_REMOVED -> {
            val removedId = ev.entityId.ifBlank { ev.targetPeerId }
            if (removedId.isNotBlank()) {
                removeSyncedPeerAndChats(removedId)
                val updated = mutableSyncedPeers.value.filterNot { it.peerId.equals(removedId, ignoreCase = true) }
                mutableSyncedPeers.value = updated
                persistSyncedPeers(updated)
            }
        }
        CompanionEventType.MESSAGE_UPSERT,
        CompanionEventType.MESSAGE_STATUS_UPDATED,
        CompanionEventType.MESSAGE_DELETED,
        CompanionEventType.MESSAGE_PIN_CHANGED,
        CompanionEventType.MESSAGE_STAR_CHANGED,
        -> {
            val snap = runCatching { AppJson.decodeFromString<CompanionMessageSnapshot>(ev.payloadJson) }.getOrNull()
            if (snap != null) {
                ensurePeerFromMessage(snap)
                val entity = fromMessageSnapshot(snap)
                container.chatRepository.saveMessage(entity)
                if (ev.eventType == CompanionEventType.MESSAGE_UPSERT) {
                    val payload = ChatRichContentCodec.parsePayload(entity.payloadJson)
                    if (payload != null && payload.mediaId.isNotBlank()) {
                        val existing = container.resolveMediaFile(payload.mediaId, payload.fileName)
                        if (existing == null || !existing.exists()) {
                            scope.launch {
                                requestMedia(
                                    mediaId = payload.mediaId,
                                    chatId = entity.chatId,
                                    fileName = payload.fileName,
                                    blobId = payload.blobId,
                                    blobEncryptionKey = payload.blobEncryptionKey,
                                    expectedSha256 = payload.sha256,
                                    targetPeerId = entity.targetPeerId,
                                )
                            }
                        }
                    }
                }
                if (ev.eventType == CompanionEventType.MESSAGE_UPSERT &&
                    entity.direction == ChatDirection.INCOMING &&
                    !entity.isRead &&
                    !entity.isDeleted &&
                    (System.currentTimeMillis() - entity.timestamp) < RECENT_NOTIFY_WINDOW_MS
                ) {
                    val preview =
                        ChatRichContentFormatter.formatPreview(
                            messageType = entity.messageType,
                            body = entity.body,
                            payloadJson = entity.payloadJson,
                        )
                    val title = entity.chatTitle.ifBlank { entity.sender }.ifBlank { "New Message" }
                    container.notificationManager.notifyMessage(
                        messageId = entity.id,
                        chatId = entity.chatId,
                        senderName = title,
                        preview = preview.ifBlank { entity.body },
                    )
                }
            }
        }
        CompanionEventType.CHAT_MARKED_READ -> {
            if (ev.chatId.isNotBlank()) container.chatRepository.markChatAsRead(ev.chatId)
        }
        CompanionEventType.REACTION_UPSERT -> {
            val snap = runCatching { AppJson.decodeFromString<CompanionReactionSnapshot>(ev.payloadJson) }.getOrNull()
            if (snap != null) container.chatRepository.upsertReactionIfNewer(fromReactionSnapshot(snap))
        }
    }
    if (ev.seq > mutableState.value.lastSyncedSeq) {
        persistSyncCursor(ev.epochId.ifBlank { mutableState.value.epochId }, ev.seq, mutableState.value.snapshotDone)
    }
    mutableState.value =
        mutableState.value.copy(
            status = if (viaRelay) CompanionConnectionStatus.CONNECTED_RELAY else CompanionConnectionStatus.CONNECTED_LAN,
            lastSyncedSeq = maxOf(mutableState.value.lastSyncedSeq, ev.seq),
            lastSyncAtMs = System.currentTimeMillis(),
        )
}

internal suspend fun DesktopCompanionClient.applyConfigSync(config: CompanionConfigSyncPayload) {
    configSyncMutex.withLock {
        val current = container.settingsRepository.getSettings()
        val syncedCaps = config.capabilities.toSet()
        val allowCreds = CompanionCapability.CREDENTIALS_VIEW in syncedCaps
        val allowSettings = CompanionCapability.SETTINGS_VIEW in syncedCaps
        val allowImmich =
            allowCreds ||
                dev.zophop.plugin.immich.ImmichMiniAppPlugin.CAP_IMMICH_BROWSE in syncedCaps ||
                dev.zophop.plugin.immich.ImmichMiniAppPlugin.CAP_IMMICH_PUSH in syncedCaps
        val syncedRelayUrl = if (allowCreds) config.relayUrl.trim() else ""
        val syncedRelayToken = if (allowCreds) config.relayToken.trim() else ""
        val syncedStunUrls = if (allowCreds || allowSettings) config.callStunUrls.trim() else ""
        val syncedTurnUrl = if (allowCreds) config.callTurnUrl.trim() else ""
        val syncedTurnUser = if (allowCreds) config.callTurnUsername.trim() else ""
        val syncedTurnPass = if (allowCreds) config.callTurnPassword else ""
        val nextRelayCredId =
            if (syncedRelayUrl.isNotBlank()) {
                COMPANION_SYNCED_RELAY_CRED_ID
            } else {
                current.p2pRelayCredentialId.takeUnless { it == COMPANION_SYNCED_RELAY_CRED_ID }.orEmpty()
            }
        val nextTurnCredId =
            if (syncedTurnUrl.isNotBlank() || syncedStunUrls.isNotBlank()) {
                COMPANION_SYNCED_TURN_CRED_ID
            } else {
                current.p2pCallTurnCredentialId.takeUnless { it == COMPANION_SYNCED_TURN_CRED_ID }.orEmpty()
            }
        // Do not persist synced secrets or revoked settings into plaintext settings.properties.
        container.settingsRepository.saveSettings(
            current.copy(
                p2pRelayEnabled = allowSettings && config.relayEnabled,
                p2pRelayUrl = "",
                p2pRelayToken = "",
                p2pRelayCredentialId = if (allowCreds) nextRelayCredId else "",
                p2pCallIceEnabled = allowSettings && config.callIceEnabled,
                p2pCallStunUrls = syncedStunUrls,
                p2pCallTurnUrl = "",
                p2pCallTurnUsername = "",
                p2pCallTurnPassword = "",
                p2pCallTurnCredentialId = if (allowCreds) nextTurnCredId else "",
                p2pCallForceRelay = allowSettings && config.callForceRelay,
                mapLibreStyleUrl = if (allowSettings) config.mapLibreStyleUrl else "",
            ),
        )
        persistCapabilities(syncedCaps)
        mutableState.value =
            mutableState.value.copy(
                primaryDeviceName = config.primaryDeviceName.ifBlank { mutableState.value.primaryDeviceName },
                capabilities = syncedCaps,
            )
        val safeBlobUrl =
            if (allowCreds) {
                DesktopBlobTransferClient.normalizeAndValidateBlobUrl(config.blobServerUrl)
            } else {
                null
            }
        val blobToken = if (allowCreds) config.blobServerToken.trim() else ""
        val safeImmichUrl =
            if (allowImmich) {
                ImmichClient.normalizeServerUrl(config.immichServerUrl)
            } else {
                null
            }
        val immichApiKey = if (allowImmich) config.immichApiKey.trim() else ""
        val immichName =
            config.immichName.trim().ifBlank { COMPANION_SYNCED_IMMICH_CRED_NAME }
        if (syncedRelayUrl.isNotBlank()) {
            container.credentialRepository.saveCredential(
                Credential(
                    id = COMPANION_SYNCED_RELAY_CRED_ID,
                    name = COMPANION_SYNCED_RELAY_CRED_NAME,
                    type = CredentialType.RELAY_AUTH,
                    dataMap =
                        buildMap {
                            put("relayUrl", syncedRelayUrl)
                            if (syncedRelayToken.isNotBlank()) put("token", syncedRelayToken)
                        },
                ),
            )
        } else {
            container.credentialRepository.deleteCredential(COMPANION_SYNCED_RELAY_CRED_ID)
        }
        if (syncedTurnUrl.isNotBlank() || syncedStunUrls.isNotBlank()) {
            container.credentialRepository.saveCredential(
                Credential(
                    id = COMPANION_SYNCED_TURN_CRED_ID,
                    name = COMPANION_SYNCED_TURN_CRED_NAME,
                    type = CredentialType.RELAY_AUTH,
                    dataMap =
                        buildMap {
                            if (syncedTurnUrl.isNotBlank()) put("relayUrl", syncedTurnUrl)
                            if (syncedStunUrls.isNotBlank()) put("stunUrls", syncedStunUrls)
                            if (syncedTurnUser.isNotBlank()) put("username", syncedTurnUser)
                            if (syncedTurnPass.isNotBlank()) put("token", syncedTurnPass)
                        },
                ),
            )
        } else {
            container.credentialRepository.deleteCredential(COMPANION_SYNCED_TURN_CRED_ID)
        }
        if (safeBlobUrl != null) {
            container.credentialRepository.saveCredential(
                Credential(
                    id = DesktopBlobTransferClient.COMPANION_SYNCED_BLOB_CRED_ID,
                    name = DesktopBlobTransferClient.COMPANION_SYNCED_BLOB_CRED_NAME,
                    type = CredentialType.BLOB_AUTH,
                    dataMap =
                        mapOf(
                            "serverUrl" to safeBlobUrl,
                            "token" to blobToken,
                        ),
                ),
            )
        } else {
            // Always purge synced blob credential when blank, revoked, or rejected as non-HTTPS.
            container.credentialRepository.deleteCredential(DesktopBlobTransferClient.COMPANION_SYNCED_BLOB_CRED_ID)
        }
        if (safeImmichUrl != null && immichApiKey.isNotBlank()) {
            container.credentialRepository.saveCredential(
                Credential(
                    id = COMPANION_SYNCED_IMMICH_CRED_ID,
                    name = immichName,
                    type = CredentialType.IMMICH_AUTH,
                    dataMap =
                        mapOf(
                            "serverUrl" to safeImmichUrl,
                            "apiKey" to immichApiKey,
                        ),
                ),
            )
        } else {
            container.credentialRepository.deleteCredential(COMPANION_SYNCED_IMMICH_CRED_ID)
        }
        container.configureRelayFromSettings()
    }
}

internal fun DesktopCompanionClient.handleDecodedMediaChunk(
    key: String,
    resp: CompanionMediaResponse,
    bytes: ByteArray,
) {
    val now = System.currentTimeMillis()
    pendingMediaChunks.entries.removeIf { (_, buf) -> now - buf.createdAtMs > CHUNK_ASSEMBLY_TTL_MS }
    if (resp.totalChunks <= 1) {
        pendingMediaChunks.remove(key)
        runCatching { container.saveMediaBytes(resp.mediaId, resp.fileName, bytes) }
    } else if (resp.totalChunks <= MAX_INBOUND_MEDIA_CHUNKS && resp.chunkIndex in 0 until resp.totalChunks) {
        val buffer =
            pendingMediaChunks.computeIfAbsent(key) {
                DesktopCompanionClient.PendingChunkBuffer(slots = arrayOfNulls(resp.totalChunks), createdAtMs = now)
            }
        val assembled: ByteArray? =
            synchronized(buffer) {
                if (buffer.slots.size != resp.totalChunks) {
                    null
                } else {
                    buffer.slots[resp.chunkIndex] = bytes
                    if (buffer.slots.all { it != null }) {
                        val out = java.io.ByteArrayOutputStream()
                        buffer.slots.forEach { chunk -> if (chunk != null) out.write(chunk) }
                        out.toByteArray()
                    } else {
                        null
                    }
                }
            }
        if (assembled != null) {
            pendingMediaChunks.remove(key)
            runCatching { container.saveMediaBytes(resp.mediaId, resp.fileName, assembled) }
        }
    }
}

internal suspend fun DesktopCompanionClient.removeSyncedPeerAndChats(peerId: String) {
    if (peerId.isBlank()) return
    DesktopProfileImageStore.clearPeerImages(container.profileDir, peerId, isCover = false)
    DesktopProfileImageStore.clearPeerImages(container.profileDir, peerId, isCover = true)
    container.chatRepository.deleteMessagesForPeer(peerId)
    container.chatRepository.deleteChatThread(peerChatId(peerId))
}

internal fun DesktopCompanionClient.savePeerProfileImages(
    peer: CompanionPeerSummary,
    clearWhenEmpty: Boolean,
): CompanionPeerSummary {
    saveOrClearSingleImage(
        peerId = peer.peerId,
        encodedBase64 = peer.avatarBase64,
        maxBytes = DesktopProfileImageStore.MAX_REMOTE_AVATAR_BYTES,
        isCover = false,
        clearWhenEmpty = clearWhenEmpty,
    )
    saveOrClearSingleImage(
        peerId = peer.peerId,
        encodedBase64 = peer.coverBase64,
        maxBytes = DesktopProfileImageStore.MAX_REMOTE_COVER_BYTES,
        isCover = true,
        clearWhenEmpty = clearWhenEmpty,
    )
    return peer.copy(
        avatarBase64 = "",
        coverBase64 = "",
        hasAvatar = hasCachedPeerImage(peer.peerId, isCover = false),
        hasCover = hasCachedPeerImage(peer.peerId, isCover = true),
    )
}

internal fun DesktopCompanionClient.saveOrClearSingleImage(
    peerId: String,
    encodedBase64: String,
    maxBytes: Int,
    isCover: Boolean,
    clearWhenEmpty: Boolean,
) {
    val trimmed = encodedBase64.trim()
    if (trimmed.isEmpty()) {
        if (clearWhenEmpty) {
            DesktopProfileImageStore.clearPeerImages(container.profileDir, peerId, isCover = isCover)
        }
        return
    }
    val estimatedBytes = (trimmed.length * 3L) / 4L
    if (estimatedBytes > maxBytes) return
    val decoded = runCatching { Base64.getDecoder().decode(trimmed) }.getOrNull() ?: return
    if (decoded.isEmpty() || decoded.size > maxBytes) return
    DesktopProfileImageStore.savePeerImageBytes(container.profileDir, peerId, decoded, isCover = isCover)
}

internal fun DesktopCompanionClient.hasCachedPeerImage(
    peerId: String,
    isCover: Boolean,
): Boolean = DesktopProfileImageStore.resolvePeerImagePath(container.profileDir, peerId, isCover = isCover).isNotBlank()

internal suspend fun DesktopCompanionClient.sendToPrimary(
    topic: String,
    body: String,
): Result<Unit> =
    withContext(Dispatchers.IO) {
        val primaryId = mutableState.value.primaryPeerId
        if (primaryId.isBlank()) return@withContext Result.failure(IllegalStateException("No primary Android phone linked"))
        val primaryPeer =
            P2pIdentityStore.findPeerByPeerId(container.credentialRepository, primaryId)
                ?: return@withContext Result.failure(IllegalStateException("Primary phone peer config missing"))
        val identity = P2pIdentityStore.ensureLocalIdentity(container.credentialRepository)
        val outcome =
            container.p2pClient.sendMessage(
                P2pMessageSendRequest(
                    peer = primaryPeer,
                    localIdentity = identity,
                    topic = topic,
                    body = body,
                    messageId = UUID.randomUUID().toString(),
                    timeoutSeconds = 12L,
                ),
            )
        if (outcome.isSuccess) {
            consecutiveAuthRejections = 0
            Result.success(Unit)
        } else {
            val isAuthRejection = isCompanionAuthRejectionError(outcome.errorReason)
            if (isAuthRejection) {
                consecutiveAuthRejections++
                if (consecutiveAuthRejections >= MAX_CONSECUTIVE_AUTH_REJECTIONS) {
                    val wasRevoked = mutableState.value.status == CompanionConnectionStatus.REVOKED
                    mutableState.value =
                        mutableState.value.copy(
                            status = CompanionConnectionStatus.REVOKED,
                            lastError = "This computer appears to be unlinked or rejected by your phone.",
                        )
                    if (!wasRevoked) {
                        onNotify("Companion Unlinked", "Your phone rejected this computer. Re-pair or unlink to continue.")
                    }
                    return@withContext Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Companion rejected by phone" }))
                }
            }
            mutableState.value = mutableState.value.copy(status = CompanionConnectionStatus.OFFLINE, lastError = outcome.errorReason)
            Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Phone unreachable" }))
        }
    }

internal fun DesktopCompanionClient.isCompanionAuthRejectionError(reason: String): Boolean {
    val lower = reason.lowercase()
    return lower.contains("401") ||
        lower.contains("403") ||
        lower.contains("unauthor") ||
        lower.contains("forbidden") ||
        lower.contains("untrusted") ||
        lower.contains("not trusted") ||
        lower.contains("unknown peer") ||
        lower.contains("revoked") ||
        lower.contains("pin mismatch") ||
        lower.contains("invalid pin") ||
        lower.contains("hmac") ||
        lower.contains("signature")
}

internal fun DesktopCompanionClient.persistSyncCursor(
    epochId: String,
    lastSeq: Long,
    snapshotDone: Boolean,
) {
    val current = container.settingsRepository.getSettings()
    container.settingsRepository.saveSettings(
        current.copy(
            companionEpochId = epochId,
            companionLastSyncedSeq = lastSeq,
            companionSnapshotDone = snapshotDone,
        ),
    )
}

internal fun DesktopCompanionClient.fromMessageSnapshot(s: CompanionMessageSnapshot): ChatMessageEntity =
    ChatMessageEntity(
        id = s.id,
        chatId = s.chatId,
        chatTitle = s.chatTitle,
        sender = s.sender,
        body = s.body,
        topic = s.topic,
        workflowId = s.workflowId,
        workflowName = s.workflowName,
        executionId = s.executionId,
        nodeId = s.nodeId,
        sourceType = s.sourceType,
        direction = s.direction,
        isRead = s.isRead,
        timestamp = s.timestamp,
        targetPeerId = s.targetPeerId,
        deliveryStatus = s.deliveryStatus.ifBlank { ChatDeliveryStatus.DELIVERED },
        errorMessage = s.errorMessage,
        messageType = s.messageType,
        payloadJson = s.payloadJson,
        replyToMessageId = s.replyToMessageId,
        replyToSender = s.replyToSender,
        replyToPreview = s.replyToPreview,
        replyToType = s.replyToType,
        isDeleted = s.isDeleted,
        deletedAt = s.deletedAt,
        deletedBy = s.deletedBy,
        isPinned = s.isPinned,
        pinnedAt = s.pinnedAt,
        isStarred = s.isStarred,
        isEdited = s.isEdited,
        editedAt = s.editedAt,
    )

internal fun DesktopCompanionClient.fromReactionSnapshot(r: CompanionReactionSnapshot): ChatReactionEntity =
    ChatReactionEntity(
        messageId = r.messageId,
        chatId = r.chatId,
        reactorPeerId = r.reactorPeerId,
        reactorName = r.reactorName,
        emoji = r.emoji,
        isRemoved = r.isRemoved,
        updatedAt = r.updatedAt,
        lastEventId = r.lastEventId,
        targetPeerId = r.targetPeerId,
    )
