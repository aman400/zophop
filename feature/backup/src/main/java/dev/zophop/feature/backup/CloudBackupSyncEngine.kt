package dev.zophop.feature.backup

import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.domain.model.AppJson
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@Serializable
data class CloudSnapshotManifest(
    val snapshotId: String,
    val createdAt: Long,
    val includesConfig: Boolean,
    val includesChats: Boolean,
    val includesMedia: Boolean,
    val configObjectKey: String = "",
    val messagesObjectKey: String = "",
    val reactionsObjectKey: String = "",
    val chatMessageChunkKeys: List<String> = emptyList(),
    val chatReactionChunkKeys: List<String> = emptyList(),
    val lastMessageTimestamp: Long = Long.MIN_VALUE,
    val lastMessageId: String = "",
    val lastModifiedAtMs: Long = 0L,
    val lastReactionUpdatedAtMs: Long = 0L,
    val mediaManifestObjectKey: String = "",
    val workflowsCount: Int = 0,
    val credentialsCount: Int = 0,
    val preconditionsCount: Int = 0,
    val messagesCount: Int = 0,
    val reactionsCount: Int = 0,
    val mediaCount: Int = 0,
    val aadVersion: Int = 0,
    val schemaVersion: Int = 1,
    val appVersion: String = "",
    val minAppVersion: String = "",
    val includesMiniApps: Boolean = false,
    val miniAppCount: Int = 0,
    val miniAppIds: List<String> = emptyList(),
    val miniAppObjectKeys: Map<String, String> = emptyMap(),
)

/**
 * Orchestrates zero-knowledge **incremental** cloud backups and restores against [CloudBackupClient].
 *
 * - **Config**: content-addressed by blind HMAC; skipped if unchanged.
 * - **Chats**: delta-chunked using `(lastMessageTimestamp, lastMessageId)` + `editedAt/deletedAt` +
 *   reaction `updatedAt` watermarks; previous chunk keys are carried forward via server ref-counting.
 * - **Media**: content-addressed by `HMAC-SHA256(mediaIndexKey, sha256)`; only missing files upload.
 */
class CloudBackupSyncEngine(
    private val client: CloudBackupClient = CloudBackupClient(),
) {
    private class SnapshotSession(
        val serverUrl: String,
        val sessionToken: String,
        val snapshotId: String,
        val scratchDir: File,
        val configKey: ByteArray,
        val chatKey: ByteArray,
        val mediaIndexKey: ByteArray,
        val mediaWrapKey: ByteArray,
    ) {
        fun zeroKeys() {
            configKey.fill(0)
            chatKey.fill(0)
            mediaIndexKey.fill(0)
            mediaWrapKey.fill(0)
        }
    }

    private data class StagedConfigResult(
        val configObjectKey: String,
        val workflowsCount: Int,
        val credentialsCount: Int,
        val preconditionsCount: Int,
    )

    private data class ChatMessagesDeltaResult(
        val messagesCount: Int,
        val lastMessageTimestamp: Long,
        val lastMessageId: String,
        val lastModifiedAtMs: Long,
        val chunkBytes: Long,
    )

    private data class ChatReactionsDeltaResult(
        val reactionsCount: Int,
        val lastReactionUpdatedAtMs: Long,
        val chunkBytes: Long,
    )

    private data class MediaUploadResult(
        val finalMediaItems: List<BackupMediaItem>,
        val mediaManifestObjectKey: String,
        val mediaBytes: Long,
        val uploadedBytes: Long,
    )

    private data class ConfigRestoreCounts(
        val workflows: Int = 0,
        val credentials: Int = 0,
        val preconditions: Int = 0,
        val warnings: List<String> = emptyList(),
        val skippedPreconditionsCount: Int = 0,
        val legacyMiniAppSections: Map<String, MiniAppBackupPayload> = emptyMap(),
    )

    suspend fun uploadSnapshot(
        bridge: BackupBridge,
        backupService: BackupService,
        serverUrl: String,
        sessionToken: String,
        brk: ByteArray,
        options: ExportOptions,
        scratchDir: File,
        onProgress: suspend (uploadedBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> },
    ): CloudSnapshotRecord =
        uploadSnapshotIfChanged(
            bridge = bridge,
            backupService = backupService,
            serverUrl = serverUrl,
            sessionToken = sessionToken,
            brk = brk,
            options = options,
            scratchDir = scratchDir,
            onProgress = onProgress,
        ) ?: error("No changes since last backup")

    @Suppress("CyclomaticComplexMethod")
    suspend fun uploadSnapshotIfChanged(
        bridge: BackupBridge,
        backupService: BackupService,
        serverUrl: String,
        sessionToken: String,
        brk: ByteArray,
        options: ExportOptions,
        scratchDir: File,
        onProgress: suspend (uploadedBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> },
    ): CloudSnapshotRecord? {
        scratchDir.mkdirs()
        onProgress(0L, 0L, "Preparing backup...")
        val session = createSession(serverUrl, sessionToken, brk, scratchDir)
        val stagedFiles = mutableMapOf<String, File>()
        val commitObjects = mutableListOf<CloudCommitObjectInput>()

        try {
            val previousManifest = fetchLatestManifest(serverUrl, sessionToken, session.chatKey, scratchDir)
            val includesConfig =
                options.includeWorkflows ||
                    options.includeCredentials ||
                    options.includePreconditions
            val configResult =
                if (includesConfig) {
                    // Mini apps are staged as separate content-addressed objects under miniapps/<blindKey>.enc
                    stageConfigObject(
                        session,
                        backupService,
                        options.copy(includeMiniApps = false),
                        stagedFiles,
                        commitObjects,
                    )
                } else {
                    StagedConfigResult("", 0, 0, 0)
                }
            val miniAppObjectKeys =
                if (options.includeMiniApps) {
                    stageMiniAppObjects(session, bridge, options, stagedFiles, commitObjects)
                } else {
                    emptyMap()
                }

            val chatMessageChunkKeys = previousManifest?.chatMessageChunkKeys?.toMutableList() ?: mutableListOf()
            val chatReactionChunkKeys = previousManifest?.chatReactionChunkKeys?.toMutableList() ?: mutableListOf()
            val msgDelta =
                if (options.includeChats) {
                    stageChatMessagesDelta(session, bridge, previousManifest, chatMessageChunkKeys, stagedFiles, commitObjects)
                } else {
                    ChatMessagesDeltaResult(
                        messagesCount = 0,
                        lastMessageTimestamp = previousManifest?.lastMessageTimestamp ?: Long.MIN_VALUE,
                        lastMessageId = previousManifest?.lastMessageId ?: "",
                        lastModifiedAtMs = previousManifest?.lastModifiedAtMs ?: 0L,
                        chunkBytes = 0L,
                    )
                }
            val reactDelta =
                if (options.includeChats) {
                    stageChatReactionsDelta(session, bridge, previousManifest, chatReactionChunkKeys, stagedFiles, commitObjects)
                } else {
                    ChatReactionsDeltaResult(
                        reactionsCount = 0,
                        lastReactionUpdatedAtMs = previousManifest?.lastReactionUpdatedAtMs ?: 0L,
                        chunkBytes = 0L,
                    )
                }

            val mediaResult =
                if (options.includeMedia) {
                    val candidates = collectMediaCandidates(bridge, options, session.mediaIndexKey)
                    uploadMediaItems(session, bridge, candidates, stagedFiles, commitObjects, onProgress)
                } else {
                    MediaUploadResult(emptyList(), "", 0L, 0L)
                }

            val configUnchanged =
                !includesConfig ||
                    (previousManifest != null && configResult.configObjectKey == previousManifest.configObjectKey)
            val miniAppsUnchanged =
                !options.includeMiniApps ||
                    (previousManifest != null && miniAppObjectKeys == previousManifest.miniAppObjectKeys)
            val chatsUnchanged = msgDelta.chunkBytes == 0L && reactDelta.chunkBytes == 0L
            val mediaUnchanged =
                !options.includeMedia ||
                    (mediaResult.mediaBytes == 0L &&
                        previousManifest != null &&
                        previousManifest.includesMedia &&
                        mediaResult.finalMediaItems.size == previousManifest.mediaCount)
            val isEmptyFirstBackup =
                previousManifest == null &&
                    msgDelta.chunkBytes == 0L &&
                    reactDelta.chunkBytes == 0L &&
                    mediaResult.mediaBytes == 0L &&
                    configResult.workflowsCount == 0 &&
                    configResult.credentialsCount == 0 &&
                    configResult.preconditionsCount == 0 &&
                    miniAppObjectKeys.isEmpty()

            // Never commit a 0-byte diff snapshot when nothing changed since the previous snapshot (or on an empty install).
            val hasNoPreviousChanges =
                previousManifest != null &&
                    configUnchanged &&
                    miniAppsUnchanged &&
                    chatsUnchanged &&
                    mediaUnchanged
            if (hasNoPreviousChanges || isEmptyFirstBackup) {
                onProgress(0L, 0L, "No changes since last backup")
                return null
            }

            val manifestObjKey =
                stageManifestObject(
                    session = session,
                    options = options,
                    includesConfig = includesConfig,
                    configResult = configResult,
                    miniAppObjectKeys = miniAppObjectKeys,
                    chatMessageChunkKeys = chatMessageChunkKeys,
                    chatReactionChunkKeys = chatReactionChunkKeys,
                    msgDelta = msgDelta,
                    reactDelta = reactDelta,
                    mediaResult = mediaResult,
                    stagedFiles = stagedFiles,
                    commitObjects = commitObjects,
                )

            uploadStagedObjects(session, stagedFiles, mediaResult.uploadedBytes, onProgress)

            val kind =
                when {
                    options.includeChats && options.includeMedia -> "full"
                    options.includeChats -> "chats"
                    else -> "config"
                }
            return client.commitSnapshot(
                serverUrl = serverUrl,
                sessionToken = sessionToken,
                kind = kind,
                manifestObjectKey = manifestObjKey,
                objects = commitObjects,
                chatBytes = msgDelta.chunkBytes + reactDelta.chunkBytes,
                mediaBytes = mediaResult.mediaBytes,
                messageCount = msgDelta.messagesCount,
                mediaCount = mediaResult.finalMediaItems.size,
                workflowsCount = configResult.workflowsCount,
                credentialsCount = configResult.credentialsCount,
                preconditionsCount = configResult.preconditionsCount,
            )
        } finally {
            session.zeroKeys()
            stagedFiles.values.forEach { it.delete() }
        }
    }

    private fun createSession(
        serverUrl: String,
        sessionToken: String,
        brk: ByteArray,
        scratchDir: File,
    ): SnapshotSession =
        SnapshotSession(
            serverUrl = serverUrl,
            sessionToken = sessionToken,
            snapshotId = UUID.randomUUID().toString().replace("-", "").take(16),
            scratchDir = scratchDir,
            configKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_CONFIG),
            chatKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_CHAT),
            mediaIndexKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_MEDIA_INDEX),
            mediaWrapKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_MEDIA_WRAP),
        )

    private suspend fun stageConfigObject(
        session: SnapshotSession,
        backupService: BackupService,
        options: ExportOptions,
        stagedFiles: MutableMap<String, File>,
        commitObjects: MutableList<CloudCommitObjectInput>,
    ): StagedConfigResult {
        val cfgJson =
            backupService.exportBackup(
                options.copy(encryptSecrets = false, password = null, includePrivateKeys = true),
            )
        val parsed = runCatching { BackupSerializer.parseImport(cfgJson) }.getOrNull()
        val cfgPlainBytes = cfgJson.toByteArray(Charsets.UTF_8)
        val cfgCanonicalBytes =
            cfgJson.replace(Regex("\"exportedAt\"\\s*:\\s*\\d+"), "\"exportedAt\":0").toByteArray(Charsets.UTF_8)
        val cfgBlind = BackupEnvelopeCrypto.computeBlindMediaKey(session.mediaIndexKey, sha256Hex(cfgCanonicalBytes))
        val configObjKey = "config/$cfgBlind.enc"
        val encBytes = BackupEnvelopeCrypto.encryptBytesWithKey(cfgPlainBytes, session.configKey)
        val f = File(session.scratchDir, "${session.snapshotId}-config.enc").apply { writeBytes(encBytes) }
        stagedFiles[configObjKey] = f
        commitObjects.add(CloudCommitObjectInput(configObjKey, "config", f.length()))
        return StagedConfigResult(
            configObjectKey = configObjKey,
            workflowsCount = parsed?.workflows?.size ?: 0,
            credentialsCount = parsed?.credentials?.size ?: 0,
            preconditionsCount = parsed?.preconditions?.size ?: 0,
        )
    }

    private suspend fun stageChatMessagesDelta(
        session: SnapshotSession,
        bridge: BackupBridge,
        previousManifest: CloudSnapshotManifest?,
        chatMessageChunkKeys: MutableList<String>,
        stagedFiles: MutableMap<String, File>,
        commitObjects: MutableList<CloudCommitObjectInput>,
    ): ChatMessagesDeltaResult {
        val msgOut = ByteArrayOutputStream()
        val stats = writeChatMessageDeltaStream(bridge, previousManifest, msgOut)

        // Keep existing chunk references alive in MetaStore
        for (existingChunk in chatMessageChunkKeys) {
            commitObjects.add(CloudCommitObjectInput(existingChunk, "chats", 0L))
        }
        var chunkBytes = 0L
        if (stats.deltaCount > 0) {
            val encMsgs = BackupEnvelopeCrypto.encryptBytesWithKey(msgOut.toByteArray(), session.chatKey)
            val deltaKey = "chats/delta-${session.snapshotId}.jsonl.gz.enc"
            val mf = File(session.scratchDir, "${session.snapshotId}-msgs.enc").apply { writeBytes(encMsgs) }
            stagedFiles[deltaKey] = mf
            chatMessageChunkKeys.add(deltaKey)
            chunkBytes = mf.length()
            commitObjects.add(CloudCommitObjectInput(deltaKey, "chats", mf.length()))
        }

        return ChatMessagesDeltaResult(
            messagesCount = (previousManifest?.messagesCount ?: 0) + stats.deltaCount,
            lastMessageTimestamp = stats.lastTimestamp,
            lastMessageId = stats.lastId,
            lastModifiedAtMs = stats.lastModifiedMs,
            chunkBytes = chunkBytes,
        )
    }

    private data class MessageDeltaWriteStats(
        val deltaCount: Int,
        val lastTimestamp: Long,
        val lastId: String,
        val lastModifiedMs: Long,
    )

    private suspend fun writeChatMessageDeltaStream(
        bridge: BackupBridge,
        previousManifest: CloudSnapshotManifest?,
        msgOut: ByteArrayOutputStream,
    ): MessageDeltaWriteStats {
        var newLastMsgTs = previousManifest?.lastMessageTimestamp ?: Long.MIN_VALUE
        var newLastMsgId = previousManifest?.lastMessageId ?: ""
        var newLastModifiedMs = previousManifest?.lastModifiedAtMs ?: 0L
        val deltaMsgIds = HashSet<String>()
        var deltaMessagesCount = 0

        GZIPOutputStream(msgOut).bufferedWriter(Charsets.UTF_8).use { writer ->
            var afterTs = newLastMsgTs
            var afterId = newLastMsgId
            var hasMore = true
            while (hasMore) {
                val page = bridge.getChatMessagesPageAfter(afterTs, afterId, 500)
                if (page.isEmpty()) {
                    hasMore = false
                } else {
                    deltaMessagesCount +=
                        writeUniqueMessages(writer, page, deltaMsgIds) { msg ->
                            newLastModifiedMs = maxOf(newLastModifiedMs, msg.editedAt, msg.deletedAt)
                        }
                    val last = page.last()
                    afterTs = last.timestamp
                    afterId = last.id
                    newLastMsgTs = last.timestamp
                    newLastMsgId = last.id
                    hasMore = page.size >= 500
                }
            }

            if (previousManifest != null) {
                val prevModMs = previousManifest.lastModifiedAtMs
                val sinceMs = prevModMs.coerceAtLeast(0L)
                val modified =
                    bridge.getModifiedChatMessagesSince(sinceMs).filter { msg ->
                        maxOf(msg.editedAt, msg.deletedAt) > prevModMs
                    }
                deltaMessagesCount +=
                    writeUniqueMessages(writer, modified, deltaMsgIds) { msg ->
                        newLastModifiedMs = maxOf(newLastModifiedMs, msg.editedAt, msg.deletedAt)
                    }
            }
        }
        return MessageDeltaWriteStats(deltaMessagesCount, newLastMsgTs, newLastMsgId, newLastModifiedMs)
    }

    private inline fun writeUniqueMessages(
        writer: java.io.BufferedWriter,
        messages: List<ChatMessageEntity>,
        seenIds: MutableSet<String>,
        onEach: (ChatMessageEntity) -> Unit,
    ): Int {
        var written = 0
        for (msg in messages) {
            if (seenIds.add(msg.id)) {
                writer.appendLine(AppJson.encodeToString(BackupChatMessage.serializer(), msg.toCloudDto()))
                written++
            }
            onEach(msg)
        }
        return written
    }

    private suspend fun stageChatReactionsDelta(
        session: SnapshotSession,
        bridge: BackupBridge,
        previousManifest: CloudSnapshotManifest?,
        chatReactionChunkKeys: MutableList<String>,
        stagedFiles: MutableMap<String, File>,
        commitObjects: MutableList<CloudCommitObjectInput>,
    ): ChatReactionsDeltaResult {
        val reactOut = ByteArrayOutputStream()
        val (deltaReactionsCount, newLastReactMs) = writeChatReactionDeltaStream(bridge, previousManifest, reactOut)

        for (existingRChunk in chatReactionChunkKeys) {
            commitObjects.add(CloudCommitObjectInput(existingRChunk, "chats", 0L))
        }
        var chunkBytes = 0L
        if (deltaReactionsCount > 0) {
            val encReacts = BackupEnvelopeCrypto.encryptBytesWithKey(reactOut.toByteArray(), session.chatKey)
            val rDeltaKey = "chats/rdelta-${session.snapshotId}.jsonl.gz.enc"
            val rf = File(session.scratchDir, "${session.snapshotId}-reacts.enc").apply { writeBytes(encReacts) }
            stagedFiles[rDeltaKey] = rf
            chatReactionChunkKeys.add(rDeltaKey)
            chunkBytes = rf.length()
            commitObjects.add(CloudCommitObjectInput(rDeltaKey, "chats", rf.length()))
        }

        return ChatReactionsDeltaResult(
            reactionsCount = (previousManifest?.reactionsCount ?: 0) + deltaReactionsCount,
            lastReactionUpdatedAtMs = newLastReactMs,
            chunkBytes = chunkBytes,
        )
    }

    private suspend fun writeChatReactionDeltaStream(
        bridge: BackupBridge,
        previousManifest: CloudSnapshotManifest?,
        reactOut: ByteArrayOutputStream,
    ): Pair<Int, Long> {
        var newLastReactMs = previousManifest?.lastReactionUpdatedAtMs ?: 0L
        var deltaReactionsCount = 0

        GZIPOutputStream(reactOut).bufferedWriter(Charsets.UTF_8).use { writer ->
            if (previousManifest == null) {
                val (count, maxTs) = writeAllReactionsPaged(bridge, writer, newLastReactMs)
                deltaReactionsCount = count
                newLastReactMs = maxTs
            } else {
                val prevReactMs = previousManifest.lastReactionUpdatedAtMs
                val updatedReacts =
                    bridge.getChatReactionsUpdatedSince(prevReactMs).filter { reaction ->
                        reaction.updatedAt > prevReactMs
                    }
                deltaReactionsCount = writeReactionList(writer, updatedReacts, newLastReactMs).also { newLastReactMs = it.second }.first
            }
        }
        return deltaReactionsCount to newLastReactMs
    }

    private suspend fun writeAllReactionsPaged(
        bridge: BackupBridge,
        writer: java.io.BufferedWriter,
        initialMaxTs: Long,
    ): Pair<Int, Long> {
        var afterMsgId = ""
        var afterReactor = ""
        var totalCount = 0
        var maxTs = initialMaxTs
        var hasMore = true
        while (hasMore) {
            val page = bridge.getChatReactionsPageAfter(afterMsgId, afterReactor, 500)
            if (page.isEmpty()) {
                hasMore = false
            } else {
                val (written, pageMaxTs) = writeReactionList(writer, page, maxTs)
                totalCount += written
                maxTs = pageMaxTs
                val last = page.last()
                afterMsgId = last.messageId
                afterReactor = last.reactorPeerId
                hasMore = page.size >= 500
            }
        }
        return totalCount to maxTs
    }

    private fun writeReactionList(
        writer: java.io.BufferedWriter,
        reactions: List<ChatReactionEntity>,
        initialMaxTs: Long,
    ): Pair<Int, Long> {
        var count = 0
        var maxTs = initialMaxTs
        for (r in reactions) {
            writer.appendLine(AppJson.encodeToString(BackupChatReaction.serializer(), r.toCloudDto()))
            count++
            maxTs = maxOf(maxTs, r.updatedAt)
        }
        return count to maxTs
    }

    private suspend fun collectMediaCandidates(
        bridge: BackupBridge,
        options: ExportOptions,
        mediaIndexKey: ByteArray,
    ): List<BackupMediaItem> {
        val mediaCandidates = mutableListOf<BackupMediaItem>()
        val seenMediaIds = HashSet<String>()
        var afterTs = Long.MIN_VALUE
        var afterId = ""
        var hasMore = true
        while (hasMore) {
            val page = bridge.getChatMessagesPageAfter(afterTs, afterId, 500)
            if (page.isEmpty()) {
                hasMore = false
            } else {
                for (msg in page) {
                    buildMediaCandidate(bridge, options, mediaIndexKey, seenMediaIds, msg)
                        ?.let(mediaCandidates::add)
                }
                val last = page.last()
                afterTs = last.timestamp
                afterId = last.id
                hasMore = page.size >= 500
            }
        }
        return mediaCandidates
    }

    private fun buildMediaCandidate(
        bridge: BackupBridge,
        options: ExportOptions,
        mediaIndexKey: ByteArray,
        seenMediaIds: MutableSet<String>,
        msg: ChatMessageEntity,
    ): BackupMediaItem? {
        if (msg.isDeleted || !options.mediaFilter.matchesMessageType(msg.messageType)) return null
        val payload = ChatRichContentCodec.parsePayload(msg.payloadJson) ?: return null
        val mediaId = payload.mediaId.trim()
        if (mediaId.isBlank() || !seenMediaIds.add(mediaId) || !bridge.hasMediaFile(mediaId)) return null
        val size = bridge.getMediaFileSizeBytes(mediaId)
        val keySeed = payload.sha256.ifBlank { mediaId }
        val blindKey = BackupEnvelopeCrypto.computeBlindMediaKey(mediaIndexKey, keySeed)
        return BackupMediaItem(
            mediaId = mediaId,
            blindKey = blindKey,
            sha256 = payload.sha256,
            fileName = payload.fileName,
            mimeType = payload.mimeType,
            messageType = msg.messageType,
            sizeBytes = size,
        )
    }

    private suspend fun uploadMediaItems(
        session: SnapshotSession,
        bridge: BackupBridge,
        mediaCandidates: List<BackupMediaItem>,
        stagedFiles: MutableMap<String, File>,
        commitObjects: MutableList<CloudCommitObjectInput>,
        onProgress: suspend (uploadedBytes: Long, totalBytes: Long, stage: String) -> Unit,
    ): MediaUploadResult {
        if (mediaCandidates.isEmpty()) return MediaUploadResult(emptyList(), "", 0L, 0L)

        var uploadedBytes = 0L
        var mediaBytes = 0L
        var totalBytes = stagedFiles.values.sumOf { it.length() }
        val existingSet = HashSet<String>()
        val targetByKey = HashMap<String, CloudPresignedTarget>()
        // Chunk presign requests well under the server's 500-object limit.
        for (chunk in mediaCandidates.chunked(250)) {
            currentCoroutineContext().ensureActive()
            val checkItems =
                chunk.map { item ->
                    CloudPresignPutItem("media/${item.blindKey}", item.sizeBytes + 64L)
                }
            val presign = client.presignPut(session.serverUrl, session.sessionToken, checkItems)
            existingSet.addAll(presign.existingKeys)
            presign.uploadUrls.forEach { targetByKey[it.key] = it }
        }
        totalBytes += mediaCandidates.filter { "media/${it.blindKey}" !in existingSet }.sumOf { it.sizeBytes }
        onProgress(uploadedBytes, totalBytes, "Uploading media...")

        val progressChannel =
            kotlinx.coroutines.channels.Channel<Triple<Long, Long, String>>(
                kotlinx.coroutines.channels.Channel.CONFLATED,
            )
        val finalMediaItems = mutableListOf<BackupMediaItem>()
        kotlinx.coroutines.coroutineScope {
            val collector =
                launch {
                    for ((done, total, stage) in progressChannel) {
                        onProgress(done, total, stage)
                    }
                }
            try {
                for (item in mediaCandidates) {
                    val itemBase = uploadedBytes
                    val label = item.fileName.ifBlank { "media" }
                    val bytesUploaded =
                        uploadSingleMediaItem(
                            session = session,
                            bridge = bridge,
                            item = item,
                            existingSet = existingSet,
                            targetByKey = targetByKey,
                            finalMediaItems = finalMediaItems,
                            commitObjects = commitObjects,
                            onStage = { stageText ->
                                progressChannel.trySend(
                                    Triple(itemBase, totalBytes.coerceAtLeast(itemBase), stageText),
                                )
                            },
                            onFileProgress = { written, _ ->
                                val current = itemBase + written
                                progressChannel.trySend(
                                    Triple(current, totalBytes.coerceAtLeast(current), "Uploading $label..."),
                                )
                            },
                        )
                    if (bytesUploaded > 0L) {
                        mediaBytes += bytesUploaded
                        uploadedBytes += bytesUploaded
                        progressChannel.trySend(
                            Triple(uploadedBytes, totalBytes.coerceAtLeast(uploadedBytes), "Uploading media..."),
                        )
                    }
                }
            } finally {
                progressChannel.close()
                collector.join()
            }
        }

        val mmJson =
            AppJson.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(BackupMediaItem.serializer()),
                finalMediaItems,
            )
        val mmPlainBytes = mmJson.toByteArray(Charsets.UTF_8)
        val mmBlind = BackupEnvelopeCrypto.computeBlindMediaKey(session.mediaIndexKey, sha256Hex(mmPlainBytes))
        val mediaManifestObjKey = "manifests/media-$mmBlind.enc"
        val mmEnc = BackupEnvelopeCrypto.encryptBytesWithKey(mmPlainBytes, session.chatKey)
        val mmFile = File(session.scratchDir, "${session.snapshotId}-mediamanifest.enc").apply { writeBytes(mmEnc) }
        stagedFiles[mediaManifestObjKey] = mmFile
        commitObjects.add(CloudCommitObjectInput(mediaManifestObjKey, "manifest", mmFile.length()))
        return MediaUploadResult(finalMediaItems, mediaManifestObjKey, mediaBytes, uploadedBytes)
    }

    private fun uploadSingleMediaItem(
        session: SnapshotSession,
        bridge: BackupBridge,
        item: BackupMediaItem,
        existingSet: Set<String>,
        targetByKey: Map<String, CloudPresignedTarget>,
        finalMediaItems: MutableList<BackupMediaItem>,
        commitObjects: MutableList<CloudCommitObjectInput>,
        onStage: (String) -> Unit = {},
        onFileProgress: ((writtenBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): Long {
        val objKey = "media/${item.blindKey}"
        var uploadedBytes = 0L
        if (objKey in existingSet) {
            val deterministicDek = BackupEnvelopeCrypto.deriveSubkey(session.mediaWrapKey, item.blindKey)
            val wrappedDek =
                Base64.getEncoder().encodeToString(
                    BackupEnvelopeCrypto.encryptBytesWithKey(
                        deterministicDek,
                        session.mediaWrapKey,
                        mediaDekAad(item.blindKey),
                    ),
                )
            deterministicDek.fill(0)
            finalMediaItems.add(item.copy(wrappedDek = wrappedDek))
            commitObjects.add(CloudCommitObjectInput(objKey, "media", item.sizeBytes))
        } else {
            val target = targetByKey[objKey]
            if (target != null) {
                uploadedBytes =
                    uploadNewMediaItem(
                        session = session,
                        bridge = bridge,
                        item = item,
                        objKey = objKey,
                        target = target,
                        finalMediaItems = finalMediaItems,
                        commitObjects = commitObjects,
                        onStage = onStage,
                        onFileProgress = onFileProgress,
                    )
            }
        }
        return uploadedBytes
    }

    private fun requireSafeMediaId(mediaId: String): String {
        val clean = mediaId.trim()
        require(SAFE_MEDIA_ID_REGEX.matches(clean)) { "Unsafe mediaId rejected" }
        return clean
    }

    private fun mediaDekAad(blindKey: String): ByteArray = "media-dek:$blindKey".toByteArray(Charsets.UTF_8)

    private fun uploadNewMediaItem(
        session: SnapshotSession,
        bridge: BackupBridge,
        item: BackupMediaItem,
        objKey: String,
        target: CloudPresignedTarget,
        finalMediaItems: MutableList<BackupMediaItem>,
        commitObjects: MutableList<CloudCommitObjectInput>,
        onStage: (String) -> Unit = {},
        onFileProgress: ((writtenBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): Long {
        val safeMediaId = requireSafeMediaId(item.mediaId)
        val fileDek = BackupEnvelopeCrypto.deriveSubkey(session.mediaWrapKey, item.blindKey)
        val tmpPlain = File(session.scratchDir, "${session.snapshotId}-$safeMediaId.plain")
        val tmpEnc = File(session.scratchDir, "${session.snapshotId}-$safeMediaId.enc")
        val label = item.fileName.ifBlank { "media" }
        return try {
            onStage("Encrypting $label...")
            val exported = tmpPlain.outputStream().buffered().use { bridge.decryptMediaToStream(safeMediaId, it) }
            if (exported && tmpPlain.length() > 0L) {
                val plainSize = tmpPlain.length()
                val usable = session.scratchDir.usableSpace
                if (usable in 1L until (plainSize + SCRATCH_DISK_MARGIN_BYTES)) {
                    throw IOException("Not enough free storage to encrypt $label")
                }
                var lastPct = -1
                var lastReportNs = 0L
                val encrypted =
                    encryptFileWithKey(tmpPlain, tmpEnc, fileDek) { done, total ->
                        if (total > 0L) {
                            val pct = ((done * 100L) / total).toInt().coerceIn(0, 100)
                            val nowNs = System.nanoTime()
                            val dueByPercent = pct == 100 || pct - lastPct >= 5
                            val dueByTime = nowNs - lastReportNs >= 250_000_000L
                            if (pct != lastPct && (dueByPercent || dueByTime)) {
                                lastPct = pct
                                lastReportNs = nowNs
                                onStage("Encrypting $pct% • $label")
                            }
                        }
                    }
                if (!encrypted || tmpEnc.length() <= 0L) {
                    tmpEnc.delete()
                    throw IOException("Failed to encrypt $label ($plainSize bytes)")
                }
                client.uploadObjectToTarget(
                    serverUrl = session.serverUrl,
                    sessionToken = session.sessionToken,
                    target = target,
                    file = tmpEnc,
                    onBytesWritten = onFileProgress,
                )
                val wrappedDek =
                    Base64.getEncoder().encodeToString(
                        BackupEnvelopeCrypto.encryptBytesWithKey(
                            fileDek,
                            session.mediaWrapKey,
                            mediaDekAad(item.blindKey),
                        ),
                    )
                finalMediaItems.add(item.copy(wrappedDek = wrappedDek, sizeBytes = tmpEnc.length()))
                commitObjects.add(CloudCommitObjectInput(objKey, "media", tmpEnc.length()))
                tmpEnc.length()
            } else {
                0L
            }
        } finally {
            fileDek.fill(0)
            tmpPlain.delete()
            tmpEnc.delete()
        }
    }

    private fun encryptFileWithKey(
        plainFile: File,
        encFile: File,
        fileDek: ByteArray,
        onProgress: ((processedPlainBytes: Long, totalPlainBytes: Long) -> Unit)? = null,
    ): Boolean =
        plainFile.inputStream().buffered().use { pIn ->
            encFile.outputStream().buffered().use { eOut ->
                BackupEnvelopeCrypto.encryptZMedia2StreamWithKey(
                    input = pIn,
                    output = eOut,
                    key = fileDek,
                    totalPlainBytes = plainFile.length(),
                    onProgress = onProgress,
                )
            }
        }

    private fun requireSafeMiniAppObjectKey(objKey: String): Boolean {
        val clean = objKey.trim()
        return clean.startsWith("miniapps/") &&
            clean.endsWith(".enc") &&
            !clean.contains("..") &&
            !clean.contains('\u0000') &&
            clean.removePrefix("miniapps/").indexOf('/') < 0
    }

    private fun requireSafeMiniAppFileId(appId: String): String {
        val sanitized = appId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        require(
            sanitized.isNotBlank() &&
                sanitized != "." &&
                sanitized != ".." &&
                !sanitized.contains(".."),
        ) { "Unsafe mini-app id rejected" }
        return sanitized
    }

    private suspend fun stageMiniAppObjects(
        session: SnapshotSession,
        bridge: BackupBridge,
        options: ExportOptions,
        stagedFiles: MutableMap<String, File>,
        commitObjects: MutableList<CloudCommitObjectInput>,
    ): Map<String, String> {
        val sections =
            BackupChain.runExport(
                BackupExportContext(
                    isEncrypted = true,
                    includeMiniApps = true,
                    selectedMiniAppIds = options.selectedMiniAppIds,
                    storageProvider = { bridge.getMiniAppStorage(it) },
                    isEnabledProvider = { bridge.isMiniAppEnabled(it) },
                ),
            ).miniAppSections
        if (sections.isEmpty()) return emptyMap()
        val objectKeys = linkedMapOf<String, String>()
        for ((appId, payload) in sections) {
            val encoded = AppJson.encodeToString(MiniAppBackupPayload.serializer(), payload)
            val plainBytes = encoded.toByteArray(Charsets.UTF_8)
            val blindKey = BackupEnvelopeCrypto.computeBlindMediaKey(session.mediaIndexKey, sha256Hex(plainBytes))
            val objKey = "miniapps/$blindKey.enc"
            val encBytes = BackupEnvelopeCrypto.encryptBytesWithKey(plainBytes, session.configKey)
            val safeId = requireSafeMiniAppFileId(appId)
            val f = File(session.scratchDir, "${session.snapshotId}-miniapp-$safeId.enc").apply { writeBytes(encBytes) }
            stagedFiles[objKey] = f
            commitObjects.add(CloudCommitObjectInput(objKey, "miniapp", f.length()))
            objectKeys[appId] = objKey
        }
        return objectKeys
    }

    private fun stageManifestObject(
        session: SnapshotSession,
        options: ExportOptions,
        includesConfig: Boolean,
        configResult: StagedConfigResult,
        miniAppObjectKeys: Map<String, String>,
        chatMessageChunkKeys: List<String>,
        chatReactionChunkKeys: List<String>,
        msgDelta: ChatMessagesDeltaResult,
        reactDelta: ChatReactionsDeltaResult,
        mediaResult: MediaUploadResult,
        stagedFiles: MutableMap<String, File>,
        commitObjects: MutableList<CloudCommitObjectInput>,
    ): String {
        val manifestObjKey = "snapshots/${session.snapshotId}/manifest.json.enc"
        val manifest =
            CloudSnapshotManifest(
                snapshotId = session.snapshotId,
                createdAt = System.currentTimeMillis(),
                includesConfig = includesConfig,
                includesChats = options.includeChats,
                includesMedia = options.includeMedia && mediaResult.finalMediaItems.isNotEmpty(),
                configObjectKey = configResult.configObjectKey,
                chatMessageChunkKeys = chatMessageChunkKeys,
                chatReactionChunkKeys = chatReactionChunkKeys,
                lastMessageTimestamp = msgDelta.lastMessageTimestamp,
                lastMessageId = msgDelta.lastMessageId,
                lastModifiedAtMs = msgDelta.lastModifiedAtMs,
                lastReactionUpdatedAtMs = reactDelta.lastReactionUpdatedAtMs,
                mediaManifestObjectKey = mediaResult.mediaManifestObjectKey,
                workflowsCount = configResult.workflowsCount,
                credentialsCount = configResult.credentialsCount,
                preconditionsCount = configResult.preconditionsCount,
                messagesCount = msgDelta.messagesCount,
                reactionsCount = reactDelta.reactionsCount,
                mediaCount = mediaResult.finalMediaItems.size,
                aadVersion = BackupCompatibility.CURRENT_CLOUD_AAD_VERSION,
                schemaVersion = BackupCompatibility.CURRENT_CLOUD_MANIFEST_SCHEMA_VERSION,
                appVersion = options.appVersion,
                includesMiniApps = miniAppObjectKeys.isNotEmpty(),
                miniAppCount = miniAppObjectKeys.size,
                miniAppIds = miniAppObjectKeys.keys.toList(),
                miniAppObjectKeys = miniAppObjectKeys,
            )
        val manEnc =
            BackupEnvelopeCrypto.encryptBytesWithKey(
                AppJson.encodeToString(CloudSnapshotManifest.serializer(), manifest).toByteArray(Charsets.UTF_8),
                session.chatKey,
            )
        val manFile = File(session.scratchDir, "${session.snapshotId}-manifest.enc").apply { writeBytes(manEnc) }
        stagedFiles[manifestObjKey] = manFile
        commitObjects.add(CloudCommitObjectInput(manifestObjKey, "manifest", manFile.length()))
        return manifestObjKey
    }

    private suspend fun uploadStagedObjects(
        session: SnapshotSession,
        stagedFiles: Map<String, File>,
        initialUploadedBytes: Long,
        onProgress: suspend (uploadedBytes: Long, totalBytes: Long, stage: String) -> Unit,
    ) {
        var uploadedBytes = initialUploadedBytes
        // Content-addressed config/media_manifest also skip re-upload if server already has them!
        val stagedPresign =
            client.presignPut(
                session.serverUrl,
                session.sessionToken,
                stagedFiles.map { (k, f) -> CloudPresignPutItem(k, f.length()) },
            )
        val pendingStagedBytes = stagedPresign.uploadUrls.sumOf { stagedFiles[it.key]?.length() ?: 0L }
        val finalTotalBytes = (uploadedBytes + pendingStagedBytes).coerceAtLeast(1L)
        onProgress(uploadedBytes, finalTotalBytes, "Uploading backup data...")
        val progressChannel =
            kotlinx.coroutines.channels.Channel<Pair<Long, Long>>(
                kotlinx.coroutines.channels.Channel.CONFLATED,
            )
        kotlinx.coroutines.coroutineScope {
            val collector =
                launch {
                    for ((done, total) in progressChannel) {
                        onProgress(done, total, "Uploading backup data...")
                    }
                }
            try {
                for (target in stagedPresign.uploadUrls) {
                    val f = stagedFiles[target.key] ?: continue
                    val itemBase = uploadedBytes
                    client.uploadObjectToTarget(
                        serverUrl = session.serverUrl,
                        sessionToken = session.sessionToken,
                        target = target,
                        file = f,
                        onBytesWritten = { written, _ ->
                            val current = itemBase + written
                            progressChannel.trySend(current to finalTotalBytes.coerceAtLeast(current))
                        },
                    )
                    uploadedBytes += f.length()
                    progressChannel.trySend(uploadedBytes to finalTotalBytes.coerceAtLeast(uploadedBytes))
                }
            } finally {
                progressChannel.close()
                collector.join()
            }
        }
        onProgress(finalTotalBytes, finalTotalBytes, "Finalizing snapshot...")
    }

    fun fetchSnapshotManifest(
        serverUrl: String,
        sessionToken: String,
        brk: ByteArray,
        snapshot: CloudSnapshotRecord,
        scratchDir: File,
    ): CloudSnapshotManifest {
        scratchDir.mkdirs()
        val chatKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_CHAT)
        val tmp = File(scratchDir, "inspect-manifest.enc")
        return try {
            val relManifestKey = toRelativeKey(snapshot.manifestObjectKey)
            val manUrl = client.presignGet(serverUrl, sessionToken, listOf(relManifestKey)).downloadUrls.firstOrNull()
                ?: error("Missing manifest download URL")
            client.downloadObjectFromTarget(serverUrl, sessionToken, manUrl, tmp)
            val manPlain = BackupEnvelopeCrypto.decryptBytesWithKey(tmp.readBytes(), chatKey)
            val manJson = String(manPlain, Charsets.UTF_8)
            val manifest = AppJson.decodeFromString(CloudSnapshotManifest.serializer(), manJson)
            BackupCompatibility.validateCloudSnapshotManifest(manifest, manJson)
            // Backfill config counts for older cloud snapshots created before counts were stored in the manifest
            if (needsConfigCountBackfill(manifest)) {
                backfillConfigCounts(serverUrl, sessionToken, brk, manifest, scratchDir)
            } else {
                manifest
            }
        } finally {
            chatKey.fill(0)
            tmp.delete()
        }
    }

    private fun needsConfigCountBackfill(manifest: CloudSnapshotManifest): Boolean {
        val hasZeroCounts =
            manifest.workflowsCount == 0 && manifest.credentialsCount == 0 && manifest.preconditionsCount == 0
        return manifest.includesConfig && manifest.configObjectKey.isNotBlank() && hasZeroCounts
    }

    private fun backfillConfigCounts(
        serverUrl: String,
        sessionToken: String,
        brk: ByteArray,
        manifest: CloudSnapshotManifest,
        scratchDir: File,
    ): CloudSnapshotManifest {
        val configKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_CONFIG)
        val cfgTmp = File(scratchDir, "inspect-config.enc")
        return try {
            val cfgUrl =
                client.presignGet(serverUrl, sessionToken, listOf(manifest.configObjectKey))
                    .downloadUrls
                    .firstOrNull()
                    ?: return manifest
            client.downloadObjectFromTarget(serverUrl, sessionToken, cfgUrl, cfgTmp)
            val cfgPlain = BackupEnvelopeCrypto.decryptBytesWithKey(cfgTmp.readBytes(), configKey)
            val parsed = runCatching { BackupSerializer.parseImport(String(cfgPlain, Charsets.UTF_8)) }.getOrNull()
            if (parsed != null) {
                manifest.copy(
                    workflowsCount = parsed.workflows.size,
                    credentialsCount = parsed.credentials.size,
                    preconditionsCount = parsed.preconditions.size,
                )
            } else {
                manifest
            }
        } finally {
            configKey.fill(0)
            cfgTmp.delete()
        }
    }

    private fun fetchLatestManifest(
        serverUrl: String,
        sessionToken: String,
        chatKey: ByteArray,
        scratchDir: File,
    ): CloudSnapshotManifest? {
        val latest = client.listSnapshots(serverUrl, sessionToken).maxByOrNull { it.createdAt } ?: return null
        val relManifestKey = toRelativeKey(latest.manifestObjectKey)
        val manUrl = client.presignGet(serverUrl, sessionToken, listOf(relManifestKey)).downloadUrls.firstOrNull()
            ?: return null
        val tmp = File(scratchDir, "prev-manifest.enc")
        return try {
            client.downloadObjectFromTarget(serverUrl, sessionToken, manUrl, tmp)
            val plain = BackupEnvelopeCrypto.decryptBytesWithKey(tmp.readBytes(), chatKey)
            val manJson = String(plain, Charsets.UTF_8)
            val manifest = AppJson.decodeFromString(CloudSnapshotManifest.serializer(), manJson)
            BackupCompatibility.validateCloudSnapshotManifest(manifest, manJson)
            manifest
        } finally {
            tmp.delete()
        }
    }

    private fun toRelativeKey(objectKey: String): String =
        if (objectKey.startsWith("backups/")) {
            objectKey.substringAfter("backups/").substringAfter("/")
        } else {
            objectKey
        }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(Locale.ROOT, it) }

    suspend fun restoreSnapshot(
        bridge: BackupBridge,
        serverUrl: String,
        sessionToken: String,
        brk: ByteArray,
        snapshot: CloudSnapshotRecord,
        scratchDir: File,
        restoreConfig: Boolean = true,
        restoreChats: Boolean = true,
        restoreMedia: Boolean = true,
        strategy: ImportConflictStrategy = ImportConflictStrategy.SKIP_EXISTING,
        restoreWorkflows: Boolean = true,
        restorePreconditions: Boolean = true,
        restoreCredentials: Boolean = true,
        restoreMiniApps: Boolean = true,
        selectedMiniAppIds: Set<String>? = null,
    ): ImportResult {
        scratchDir.mkdirs()
        val session = createSession(serverUrl, sessionToken, brk, scratchDir)

        try {
            val currentAppVersion = bridge.getAppVersion()
            val (manifest, manifestCompat) = downloadRestoreManifest(session, snapshot, currentAppVersion)
            val warnings = manifestCompat.warnings.toMutableList()
            val msgChunkKeys =
                manifest.chatMessageChunkKeys.ifEmpty {
                    listOfNotNull(manifest.messagesObjectKey.takeIf { it.isNotBlank() })
                }
            val reactChunkKeys =
                manifest.chatReactionChunkKeys.ifEmpty {
                    listOfNotNull(manifest.reactionsObjectKey.takeIf { it.isNotBlank() })
                }
            val targetMiniAppKeys =
                resolveMiniAppKeysToRestore(restoreMiniApps, manifest, selectedMiniAppIds)

            val shouldRestoreAnyConfig =
                restoreConfig && (restoreWorkflows || restorePreconditions || restoreCredentials)
            val urlMap =
                presignRestoreUrls(
                    session = session,
                    manifest = manifest,
                    shouldRestoreConfig = shouldRestoreAnyConfig,
                    restoreChats = restoreChats,
                    restoreMedia = restoreMedia,
                    msgChunkKeys = msgChunkKeys,
                    reactChunkKeys = reactChunkKeys,
                    miniAppObjectKeys = targetMiniAppKeys.values.toList(),
                )

            val configCounts =
                urlMap[manifest.configObjectKey]
                    ?.takeIf { shouldRestoreAnyConfig && manifest.includesConfig && manifest.configObjectKey.isNotBlank() }
                    ?.let { target ->
                        restoreConfigSection(
                            session = session,
                            bridge = bridge,
                            target = target,
                            strategy = strategy,
                            restoreWorkflows = restoreWorkflows,
                            restorePreconditions = restorePreconditions,
                            restoreCredentials = restoreCredentials,
                            currentAppVersion = currentAppVersion,
                        )
                    } ?: ConfigRestoreCounts()
            warnings.addAll(configCounts.warnings)

            val miniOutcome =
                if (restoreMiniApps) {
                    restoreMiniAppsSection(
                        session = session,
                        bridge = bridge,
                        targetMiniAppKeys = targetMiniAppKeys,
                        urlMap = urlMap,
                        legacySections = configCounts.legacyMiniAppSections,
                        strategy = strategy,
                        selectedMiniAppIds = selectedMiniAppIds,
                    )
                } else {
                    BackupRestoreResult()
                }
            warnings.addAll(miniOutcome.warnings)

            val msgCount =
                if (restoreChats && manifest.includesChats) {
                    restoreChatMessages(session, bridge, msgChunkKeys, urlMap, strategy)
                } else {
                    0
                }
            val reactCount =
                if (restoreChats && manifest.includesChats) {
                    restoreChatReactions(session, bridge, reactChunkKeys, urlMap)
                } else {
                    0
                }
            val mediaCount =
                urlMap[manifest.mediaManifestObjectKey]
                    ?.takeIf { restoreMedia && manifest.includesMedia && manifest.mediaManifestObjectKey.isNotBlank() }
                    ?.let { mmTarget -> restoreMediaSection(session, bridge, mmTarget) }
                    ?: 0

            return ImportResult(
                importedWorkflowsCount = configCounts.workflows,
                importedCredentialsCount = configCounts.credentials,
                importedPreconditionsCount = configCounts.preconditions,
                importedMessagesCount = msgCount,
                importedReactionsCount = reactCount,
                importedMediaCount = mediaCount,
                importedMiniAppSectionsCount = miniOutcome.restoredAppsCount,
                importedMiniAppItemsByAppId = miniOutcome.restoredCountsByAppId.toMap(),
                message = "Cloud backup restored",
                warnings = warnings.distinct(),
                skippedPreconditionsCount = configCounts.skippedPreconditionsCount,
            )
        } finally {
            session.zeroKeys()
        }
    }

    private fun resolveMiniAppKeysToRestore(
        restoreMiniApps: Boolean,
        manifest: CloudSnapshotManifest,
        selectedMiniAppIds: Set<String>?,
    ): Map<String, String> =
        when {
            !restoreMiniApps || manifest.miniAppObjectKeys.isEmpty() -> emptyMap()
            selectedMiniAppIds != null -> manifest.miniAppObjectKeys.filterKeys { it in selectedMiniAppIds }
            else -> manifest.miniAppObjectKeys
        }

    private suspend fun restoreMiniAppsSection(
        session: SnapshotSession,
        bridge: BackupBridge,
        targetMiniAppKeys: Map<String, String>,
        urlMap: Map<String, CloudPresignedTarget>,
        legacySections: Map<String, MiniAppBackupPayload>,
        strategy: ImportConflictStrategy,
        selectedMiniAppIds: Set<String>?,
    ): BackupRestoreResult {
        val incomingMiniApps = linkedMapOf<String, MiniAppBackupPayload>()
        val localWarnings = mutableListOf<String>()
        incomingMiniApps.putAll(legacySections)
        targetMiniAppKeys.forEach { (appId, objKey) ->
            if (!requireSafeMiniAppObjectKey(objKey)) {
                localWarnings.add("Skipped $appId: invalid mini-app object key in snapshot manifest.")
            } else {
                val target = urlMap[objKey]
                val payload = target?.let { decodeCloudMiniAppPayload(session, appId, it) }
                if (payload != null) {
                    incomingMiniApps[appId] = payload
                }
            }
        }
        val filteredIncoming =
            if (selectedMiniAppIds != null) {
                incomingMiniApps.filterKeys { it in selectedMiniAppIds }
            } else {
                incomingMiniApps
            }
        val chainResult =
            if (filteredIncoming.isNotEmpty()) {
                BackupChain.runRestore(
                    BackupRestoreContext(
                        strategy = strategy,
                        restoreMiniApps = true,
                        selectedMiniAppIds = selectedMiniAppIds,
                        incomingSections = filteredIncoming,
                        storageProvider = { bridge.getMiniAppStorage(it) },
                        isEnabledProvider = { bridge.isMiniAppEnabled(it) },
                    ),
                )
            } else {
                BackupRestoreResult()
            }
        chainResult.warnings.addAll(0, localWarnings)
        return chainResult
    }

    private fun decodeCloudMiniAppPayload(
        session: SnapshotSession,
        appId: String,
        target: CloudPresignedTarget,
    ): MiniAppBackupPayload? {
        val safeId = runCatching { requireSafeMiniAppFileId(appId) }.getOrNull() ?: return null
        val tmp = File(session.scratchDir, "restore-miniapp-$safeId.enc")
        val plainBytes =
            try {
                client.downloadObjectFromTarget(session.serverUrl, session.sessionToken, target, tmp)
                BackupEnvelopeCrypto.decryptBytesWithKey(tmp.readBytes(), session.configKey)
            } finally {
                tmp.delete()
            }
        return runCatching {
            AppJson.decodeFromString(MiniAppBackupPayload.serializer(), String(plainBytes, Charsets.UTF_8))
        }.getOrNull()
    }

    private fun downloadRestoreManifest(
        session: SnapshotSession,
        snapshot: CloudSnapshotRecord,
        currentAppVersion: String = "",
    ): Pair<CloudSnapshotManifest, CompatibilityCheckResult> {
        val relManifestKey = toRelativeKey(snapshot.manifestObjectKey)
        val manUrl =
            client.presignGet(session.serverUrl, session.sessionToken, listOf(relManifestKey))
                .downloadUrls
                .firstOrNull()
                ?: error("Missing manifest download URL")
        val manFile = File(session.scratchDir, "restore-manifest.enc")
        return try {
            client.downloadObjectFromTarget(session.serverUrl, session.sessionToken, manUrl, manFile)
            val manPlain = BackupEnvelopeCrypto.decryptBytesWithKey(manFile.readBytes(), session.chatKey)
            val manJson = String(manPlain, Charsets.UTF_8)
            val manifest = AppJson.decodeFromString(CloudSnapshotManifest.serializer(), manJson)
            val compat = BackupCompatibility.validateCloudSnapshotManifest(manifest, manJson, currentAppVersion)
            manifest to compat
        } finally {
            manFile.delete()
        }
    }

    private fun presignRestoreUrls(
        session: SnapshotSession,
        manifest: CloudSnapshotManifest,
        shouldRestoreConfig: Boolean,
        restoreChats: Boolean,
        restoreMedia: Boolean,
        msgChunkKeys: List<String>,
        reactChunkKeys: List<String>,
        miniAppObjectKeys: List<String> = emptyList(),
    ): Map<String, CloudPresignedTarget> {
        val keysToFetch = mutableListOf<String>()
        if (shouldRestoreConfig && manifest.includesConfig && manifest.configObjectKey.isNotBlank()) {
            keysToFetch.add(manifest.configObjectKey)
        }
        if (miniAppObjectKeys.isNotEmpty()) {
            keysToFetch.addAll(miniAppObjectKeys)
        }
        if (restoreChats && manifest.includesChats) {
            keysToFetch.addAll(msgChunkKeys)
            keysToFetch.addAll(reactChunkKeys)
        }
        if (restoreMedia && manifest.includesMedia && manifest.mediaManifestObjectKey.isNotBlank()) {
            keysToFetch.add(manifest.mediaManifestObjectKey)
        }
        return if (keysToFetch.isNotEmpty()) {
            client.presignGet(session.serverUrl, session.sessionToken, keysToFetch)
                .downloadUrls
                .associateBy { it.key }
        } else {
            emptyMap()
        }
    }

    private suspend fun restoreConfigSection(
        session: SnapshotSession,
        bridge: BackupBridge,
        target: CloudPresignedTarget,
        strategy: ImportConflictStrategy,
        restoreWorkflows: Boolean,
        restorePreconditions: Boolean,
        restoreCredentials: Boolean,
        currentAppVersion: String = "",
    ): ConfigRestoreCounts {
        val tmp = File(session.scratchDir, "restore-config.enc")
        val plain =
            try {
                client.downloadObjectFromTarget(session.serverUrl, session.sessionToken, target, tmp)
                BackupEnvelopeCrypto.decryptBytesWithKey(tmp.readBytes(), session.configKey)
            } finally {
                tmp.delete()
            }
        val parsed = BackupSerializer.parseImport(String(plain, Charsets.UTF_8), currentAppVersion)
        val filteredParsed =
            parsed.copy(
                workflows = if (restoreWorkflows) parsed.workflows else emptyList(),
                credentials = if (restoreCredentials) parsed.credentials else emptyList(),
                preconditions = if (restorePreconditions) parsed.preconditions else emptyList(),
            )
        val resolved =
            BackupSerializer.resolveConflicts(
                parsed = filteredParsed,
                strategy = strategy,
                existingWorkflows = bridge.getWorkflows(),
                existingCredentials = bridge.getCredentials(),
                existingPreconditions = bridge.getPreconditions(),
            )
        if (resolved.credentials.isNotEmpty()) bridge.saveCredentials(resolved.credentials)
        if (resolved.preconditions.isNotEmpty()) bridge.savePreconditions(resolved.preconditions)
        if (resolved.workflows.isNotEmpty()) bridge.saveWorkflows(resolved.workflows)
        return ConfigRestoreCounts(
            workflows = resolved.workflows.size,
            credentials = resolved.credentials.size,
            preconditions = resolved.preconditions.size,
            warnings = parsed.warnings,
            skippedPreconditionsCount = parsed.skippedPreconditionsCount,
            legacyMiniAppSections = parsed.miniAppSections,
        )
    }

    private suspend fun restoreChatMessages(
        session: SnapshotSession,
        bridge: BackupBridge,
        msgChunkKeys: List<String>,
        urlMap: Map<String, CloudPresignedTarget>,
        strategy: ImportConflictStrategy,
    ): Int {
        val overwrite = strategy == ImportConflictStrategy.OVERWRITE
        if (overwrite || msgChunkKeys.size <= 1) {
            var msgCount = 0
            for ((idx, chunkKey) in msgChunkKeys.withIndex()) {
                val target = urlMap[chunkKey] ?: continue
                val gzBytes = downloadAndDecryptChunk(session, target, "restore-msgs-$idx.enc")
                val batch = ArrayList<ChatMessageEntity>(500)
                GZIPInputStream(ByteArrayInputStream(gzBytes)).bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines.filter { it.isNotBlank() }) {
                        val dto = AppJson.decodeFromString(BackupChatMessage.serializer(), line)
                        batch.add(BackupArchiveCodec.sanitizeRestoredMessage(dto.toEntity()))
                        if (batch.size >= 500) {
                            bridge.saveChatMessages(batch.toList(), overwriteExisting = overwrite)
                            msgCount += batch.size
                            batch.clear()
                        }
                    }
                }
                if (batch.isNotEmpty()) {
                    bridge.saveChatMessages(batch.toList(), overwriteExisting = overwrite)
                    msgCount += batch.size
                }
            }
            return msgCount
        }
        // For SKIP_EXISTING across multiple delta chunks: fold later snapshot chunks over earlier
        // snapshot chunks in memory first, then insert with overwriteExisting=false so newer
        // local messages are never clobbered while intra-snapshot edits/deletes are preserved.
        val mergedById = LinkedHashMap<String, ChatMessageEntity>()
        for ((idx, chunkKey) in msgChunkKeys.withIndex()) {
            val target = urlMap[chunkKey] ?: continue
            val gzBytes = downloadAndDecryptChunk(session, target, "restore-msgs-$idx.enc")
            GZIPInputStream(ByteArrayInputStream(gzBytes)).bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines.filter { it.isNotBlank() }) {
                    val dto = AppJson.decodeFromString(BackupChatMessage.serializer(), line)
                    val entity = BackupArchiveCodec.sanitizeRestoredMessage(dto.toEntity())
                    mergedById[entity.id] = entity
                }
            }
        }
        var msgCount = 0
        mergedById.values.chunked(500).forEach { batch ->
            bridge.saveChatMessages(batch, overwriteExisting = false)
            msgCount += batch.size
        }
        return msgCount
    }

    private suspend fun restoreChatReactions(
        session: SnapshotSession,
        bridge: BackupBridge,
        reactChunkKeys: List<String>,
        urlMap: Map<String, CloudPresignedTarget>,
    ): Int {
        var reactCount = 0
        for ((idx, rChunkKey) in reactChunkKeys.withIndex()) {
            val target = urlMap[rChunkKey] ?: continue
            val gzBytes = downloadAndDecryptChunk(session, target, "restore-reacts-$idx.enc")
            val batch = ArrayList<ChatReactionEntity>(500)
            GZIPInputStream(ByteArrayInputStream(gzBytes)).bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines.filter { it.isNotBlank() }) {
                    val dto = AppJson.decodeFromString(BackupChatReaction.serializer(), line)
                    batch.add(dto.toEntity())
                    if (batch.size >= 500) {
                        bridge.saveChatReactions(batch.toList())
                        reactCount += batch.size
                        batch.clear()
                    }
                }
            }
            if (batch.isNotEmpty()) {
                bridge.saveChatReactions(batch.toList())
                reactCount += batch.size
            }
        }
        return reactCount
    }

    private fun downloadAndDecryptChunk(
        session: SnapshotSession,
        target: CloudPresignedTarget,
        fileName: String,
    ): ByteArray {
        val tmp = File(session.scratchDir, fileName)
        return try {
            client.downloadObjectFromTarget(session.serverUrl, session.sessionToken, target, tmp)
            BackupEnvelopeCrypto.decryptBytesWithKey(tmp.readBytes(), session.chatKey)
        } finally {
            tmp.delete()
        }
    }

    private suspend fun restoreMediaSection(
        session: SnapshotSession,
        bridge: BackupBridge,
        mmTarget: CloudPresignedTarget,
    ): Int {
        val mmPlain = downloadAndDecryptChunk(session, mmTarget, "restore-mm.enc")
        val items = AppJson.decodeFromString<List<BackupMediaItem>>(String(mmPlain, Charsets.UTF_8))
        val missing = items.filter { !bridge.hasMediaFile(it.mediaId) }
        if (missing.isEmpty()) return 0

        val mediaUrls =
            client.presignGet(session.serverUrl, session.sessionToken, missing.map { "media/${it.blindKey}" })
                .downloadUrls
                .associateBy { it.key }
        var mediaCount = 0
        for (item in missing) {
            val target = mediaUrls["media/${item.blindKey}"] ?: continue
            if (restoreSingleMediaItem(session, bridge, item, target)) {
                mediaCount++
            }
        }
        return mediaCount
    }

    private fun restoreSingleMediaItem(
        session: SnapshotSession,
        bridge: BackupBridge,
        item: BackupMediaItem,
        target: CloudPresignedTarget,
    ): Boolean {
        val safeMediaId = requireSafeMediaId(item.mediaId)
        val fileDek =
            if (item.wrappedDek.isNotBlank()) {
                val rawWrapped = Base64.getDecoder().decode(item.wrappedDek)
                try {
                    BackupEnvelopeCrypto.decryptBytesWithKey(
                        rawWrapped,
                        session.mediaWrapKey,
                        mediaDekAad(item.blindKey),
                    )
                } catch (_: SecurityException) {
                    // Backward compatibility with pre-AAD v1 snapshots
                    BackupEnvelopeCrypto.decryptBytesWithKey(rawWrapped, session.mediaWrapKey)
                }
            } else {
                BackupEnvelopeCrypto.deriveSubkey(session.mediaWrapKey, item.blindKey)
            }
        val encTmp = File(session.scratchDir, "restore-$safeMediaId.enc")
        val plainTmp = File(session.scratchDir, "restore-$safeMediaId.plain")
        return try {
            client.downloadObjectFromTarget(session.serverUrl, session.sessionToken, target, encTmp)
            val ok =
                encTmp.inputStream().use { eIn ->
                    plainTmp.outputStream().use { pOut ->
                        BackupEnvelopeCrypto.decryptStreamWithKey(eIn, pOut, fileDek)
                    }
                }
            if (ok && plainTmp.length() > 0L) {
                plainTmp.inputStream().use { bridge.importMediaFromStream(safeMediaId, it) }.success
            } else {
                false
            }
        } finally {
            fileDek.fill(0)
            encTmp.delete()
            plainTmp.delete()
        }
    }

    private fun ChatMessageEntity.toCloudDto(): BackupChatMessage =
        BackupChatMessage(
            id = id,
            chatId = chatId,
            chatTitle = chatTitle,
            sender = sender,
            body = body,
            topic = topic,
            workflowId = workflowId,
            workflowName = workflowName,
            executionId = executionId,
            nodeId = nodeId,
            sourceType = sourceType,
            direction = direction,
            isRead = isRead,
            timestamp = timestamp,
            targetPeerId = targetPeerId,
            deliveryStatus = deliveryStatus,
            errorMessage = errorMessage,
            preconditionIdsJson = preconditionIdsJson,
            messageType = messageType,
            payloadJson = payloadJson,
            replyToMessageId = replyToMessageId,
            replyToSender = replyToSender,
            replyToPreview = replyToPreview,
            replyToType = replyToType,
            isDeleted = isDeleted,
            deletedAt = deletedAt,
            deletedBy = deletedBy,
            isPinned = isPinned,
            pinnedAt = pinnedAt,
            isStarred = isStarred,
            isEdited = isEdited,
            editedAt = editedAt,
        )

    private fun BackupChatMessage.toEntity(): ChatMessageEntity =
        ChatMessageEntity(
            id = id,
            chatId = chatId,
            chatTitle = chatTitle,
            sender = sender,
            body = body,
            topic = topic,
            workflowId = workflowId,
            workflowName = workflowName,
            executionId = executionId,
            nodeId = nodeId,
            sourceType = sourceType,
            direction = direction,
            isRead = isRead,
            timestamp = timestamp,
            targetPeerId = targetPeerId,
            deliveryStatus = deliveryStatus,
            errorMessage = errorMessage,
            preconditionIdsJson = preconditionIdsJson,
            messageType = messageType,
            payloadJson = payloadJson,
            replyToMessageId = replyToMessageId,
            replyToSender = replyToSender,
            replyToPreview = replyToPreview,
            replyToType = replyToType,
            isDeleted = isDeleted,
            deletedAt = deletedAt,
            deletedBy = deletedBy,
            isPinned = isPinned,
            pinnedAt = pinnedAt,
            isStarred = isStarred,
            isEdited = isEdited,
            editedAt = editedAt,
        )

    private fun ChatReactionEntity.toCloudDto(): BackupChatReaction =
        BackupChatReaction(
            messageId = messageId,
            chatId = chatId,
            reactorPeerId = reactorPeerId,
            reactorName = reactorName,
            emoji = emoji,
            isRemoved = isRemoved,
            updatedAt = updatedAt,
            lastEventId = lastEventId,
            targetPeerId = targetPeerId,
        )

    private fun BackupChatReaction.toEntity(): ChatReactionEntity =
        ChatReactionEntity(
            messageId = messageId,
            chatId = chatId,
            reactorPeerId = reactorPeerId,
            reactorName = reactorName,
            emoji = emoji,
            isRemoved = isRemoved,
            updatedAt = updatedAt,
            pendingSync = false,
            lastEventId = lastEventId,
            targetPeerId = targetPeerId,
        )

    companion object {
        private const val SCRATCH_DISK_MARGIN_BYTES = 16L * 1024L * 1024L
        private val SAFE_MEDIA_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
    }
}
