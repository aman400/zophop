package dev.zophop.feature.backup

import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.domain.model.AppJson
import kotlinx.serialization.Serializable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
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
    suspend fun uploadSnapshot(
        bridge: BackupBridge,
        backupService: BackupService,
        serverUrl: String,
        sessionToken: String,
        brk: ByteArray,
        options: ExportOptions,
        scratchDir: File,
        onProgress: suspend (uploadedBytes: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _ -> },
    ): CloudSnapshotRecord {
        scratchDir.mkdirs()
        onProgress(0L, 0L, "Preparing backup...")
        val snapshotId = UUID.randomUUID().toString().replace("-", "").take(16)
        val configKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_CONFIG)
        val chatKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_CHAT)
        val mediaIndexKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_MEDIA_INDEX)
        val mediaWrapKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_MEDIA_WRAP)

        val stagedFiles = mutableMapOf<String, File>()
        val commitObjects = mutableListOf<CloudCommitObjectInput>()

        var messagesCount = 0
        var reactionsCount = 0
        var chatBytes = 0L
        var mediaBytes = 0L

        try {
            val previousManifest = fetchLatestManifest(serverUrl, sessionToken, chatKey, scratchDir)

            val includesConfig = options.includeWorkflows || options.includeCredentials || options.includePreconditions
            var configObjKey = ""
            var workflowsCount = 0
            var credentialsCount = 0
            var preconditionsCount = 0
            if (includesConfig) {
                val cfgJson = backupService.exportBackup(options.copy(encryptSecrets = false, password = null))
                runCatching { BackupSerializer.parseImport(cfgJson) }.getOrNull()?.let { parsed ->
                    workflowsCount = parsed.workflows.size
                    credentialsCount = parsed.credentials.size
                    preconditionsCount = parsed.preconditions.size
                }
                val cfgPlainBytes = cfgJson.toByteArray(Charsets.UTF_8)
                val cfgCanonicalBytes =
                    cfgJson.replace(Regex("\"exportedAt\"\\s*:\\s*\\d+"), "\"exportedAt\":0").toByteArray(Charsets.UTF_8)
                val cfgBlind = BackupEnvelopeCrypto.computeBlindMediaKey(mediaIndexKey, sha256Hex(cfgCanonicalBytes))
                configObjKey = "config/$cfgBlind.enc"
                val encBytes = BackupEnvelopeCrypto.encryptBytesWithKey(cfgPlainBytes, configKey)
                val f = File(scratchDir, "$snapshotId-config.enc").apply { writeBytes(encBytes) }
                stagedFiles[configObjKey] = f
                commitObjects.add(CloudCommitObjectInput(configObjKey, "config", f.length()))
            }

            // Incremental chat delta export
            val chatMessageChunkKeys = previousManifest?.chatMessageChunkKeys?.toMutableList() ?: mutableListOf()
            val chatReactionChunkKeys = previousManifest?.chatReactionChunkKeys?.toMutableList() ?: mutableListOf()
            var newLastMsgTs = previousManifest?.lastMessageTimestamp ?: Long.MIN_VALUE
            var newLastMsgId = previousManifest?.lastMessageId ?: ""
            var newLastModifiedMs = previousManifest?.lastModifiedAtMs ?: 0L
            var newLastReactMs = previousManifest?.lastReactionUpdatedAtMs ?: 0L

            if (options.includeChats) {
                val deltaMsgIds = HashSet<String>()
                val msgOut = ByteArrayOutputStream()
                var deltaMessagesCount = 0
                GZIPOutputStream(msgOut).bufferedWriter(Charsets.UTF_8).use { writer ->
                    var afterTs = newLastMsgTs
                    var afterId = newLastMsgId
                    while (true) {
                        val page = bridge.getChatMessagesPageAfter(afterTs, afterId, 500)
                        if (page.isEmpty()) break
                        for (msg in page) {
                            if (deltaMsgIds.add(msg.id)) {
                                writer.appendLine(AppJson.encodeToString(BackupChatMessage.serializer(), msg.toCloudDto()))
                                deltaMessagesCount++
                            }
                            if (msg.editedAt > newLastModifiedMs) newLastModifiedMs = msg.editedAt
                            if (msg.deletedAt > newLastModifiedMs) newLastModifiedMs = msg.deletedAt
                        }
                        val last = page.last()
                        afterTs = last.timestamp
                        afterId = last.id
                        newLastMsgTs = last.timestamp
                        newLastMsgId = last.id
                        if (page.size < 500) break
                    }

                    if (previousManifest != null) {
                        val modified = bridge.getModifiedChatMessagesSince(previousManifest.lastModifiedAtMs)
                        for (msg in modified) {
                            if (deltaMsgIds.add(msg.id)) {
                                writer.appendLine(AppJson.encodeToString(BackupChatMessage.serializer(), msg.toCloudDto()))
                                deltaMessagesCount++
                            }
                            if (msg.editedAt > newLastModifiedMs) newLastModifiedMs = msg.editedAt
                            if (msg.deletedAt > newLastModifiedMs) newLastModifiedMs = msg.deletedAt
                        }
                    }
                }
                messagesCount = (previousManifest?.messagesCount ?: 0) + deltaMessagesCount

                // Keep existing chunk references alive in MetaStore
                for (existingChunk in chatMessageChunkKeys) {
                    commitObjects.add(CloudCommitObjectInput(existingChunk, "chats", 0L))
                }
                if (deltaMessagesCount > 0) {
                    val encMsgs = BackupEnvelopeCrypto.encryptBytesWithKey(msgOut.toByteArray(), chatKey)
                    val deltaKey = "chats/delta-$snapshotId.jsonl.gz.enc"
                    val mf = File(scratchDir, "$snapshotId-msgs.enc").apply { writeBytes(encMsgs) }
                    stagedFiles[deltaKey] = mf
                    chatMessageChunkKeys.add(deltaKey)
                    chatBytes += mf.length()
                    commitObjects.add(CloudCommitObjectInput(deltaKey, "chats", mf.length()))
                }

                val reactOut = ByteArrayOutputStream()
                var deltaReactionsCount = 0
                GZIPOutputStream(reactOut).bufferedWriter(Charsets.UTF_8).use { writer ->
                    if (previousManifest == null) {
                        var afterMsgId = ""
                        var afterReactor = ""
                        while (true) {
                            val page = bridge.getChatReactionsPageAfter(afterMsgId, afterReactor, 500)
                            if (page.isEmpty()) break
                            for (r in page) {
                                writer.appendLine(AppJson.encodeToString(BackupChatReaction.serializer(), r.toCloudDto()))
                                deltaReactionsCount++
                                if (r.updatedAt > newLastReactMs) newLastReactMs = r.updatedAt
                            }
                            val last = page.last()
                            afterMsgId = last.messageId
                            afterReactor = last.reactorPeerId
                            if (page.size < 500) break
                        }
                    } else {
                        val updatedReacts = bridge.getChatReactionsUpdatedSince(previousManifest.lastReactionUpdatedAtMs)
                        for (r in updatedReacts) {
                            writer.appendLine(AppJson.encodeToString(BackupChatReaction.serializer(), r.toCloudDto()))
                            deltaReactionsCount++
                            if (r.updatedAt > newLastReactMs) newLastReactMs = r.updatedAt
                        }
                    }
                }
                reactionsCount = (previousManifest?.reactionsCount ?: 0) + deltaReactionsCount

                for (existingRChunk in chatReactionChunkKeys) {
                    commitObjects.add(CloudCommitObjectInput(existingRChunk, "chats", 0L))
                }
                if (deltaReactionsCount > 0) {
                    val encReacts = BackupEnvelopeCrypto.encryptBytesWithKey(reactOut.toByteArray(), chatKey)
                    val rDeltaKey = "chats/rdelta-$snapshotId.jsonl.gz.enc"
                    val rf = File(scratchDir, "$snapshotId-reacts.enc").apply { writeBytes(encReacts) }
                    stagedFiles[rDeltaKey] = rf
                    chatReactionChunkKeys.add(rDeltaKey)
                    chatBytes += rf.length()
                    commitObjects.add(CloudCommitObjectInput(rDeltaKey, "chats", rf.length()))
                }
            }

            // Incremental media scan & dedup
            val mediaCandidates = mutableListOf<BackupMediaItem>()
            val seenMediaIds = HashSet<String>()
            if (options.includeMedia) {
                var afterTs = Long.MIN_VALUE
                var afterId = ""
                while (true) {
                    val page = bridge.getChatMessagesPageAfter(afterTs, afterId, 500)
                    if (page.isEmpty()) break
                    for (msg in page) {
                        if (!msg.isDeleted && options.mediaFilter.matchesMessageType(msg.messageType)) {
                            val payload = ChatRichContentCodec.parsePayload(msg.payloadJson)
                            val mediaId = payload?.mediaId?.trim().orEmpty()
                            if (mediaId.isNotBlank() && seenMediaIds.add(mediaId) && bridge.hasMediaFile(mediaId)) {
                                val size = bridge.getMediaFileSizeBytes(mediaId)
                                val blindKey =
                                    if (payload != null && payload.sha256.isNotBlank()) {
                                        BackupEnvelopeCrypto.computeBlindMediaKey(mediaIndexKey, payload.sha256)
                                    } else {
                                        BackupEnvelopeCrypto.computeBlindMediaKey(mediaIndexKey, mediaId)
                                    }
                                mediaCandidates.add(
                                    BackupMediaItem(
                                        mediaId = mediaId,
                                        blindKey = blindKey,
                                        sha256 = payload?.sha256.orEmpty(),
                                        fileName = payload?.fileName.orEmpty(),
                                        mimeType = payload?.mimeType.orEmpty(),
                                        messageType = msg.messageType,
                                        sizeBytes = size,
                                    ),
                                )
                            }
                        }
                    }
                    val last = page.last()
                    afterTs = last.timestamp
                    afterId = last.id
                    if (page.size < 500) break
                }
            }

            var uploadedBytes = 0L
            var totalBytes = stagedFiles.values.sumOf { it.length() }

            val finalMediaItems = mutableListOf<BackupMediaItem>()
            var mediaManifestObjKey = ""
            if (options.includeMedia && mediaCandidates.isNotEmpty()) {
                val mediaCheckItems =
                    mediaCandidates.map { item ->
                        CloudPresignPutItem("media/${item.blindKey}", item.sizeBytes + 64L)
                    }
                val mediaPresign = client.presignPut(serverUrl, sessionToken, mediaCheckItems)
                val existingSet = mediaPresign.existingKeys.toHashSet()
                val targetByKey = mediaPresign.uploadUrls.associateBy { it.key }
                totalBytes += mediaCandidates.filter { "media/${it.blindKey}" !in existingSet }.sumOf { it.sizeBytes }
                onProgress(uploadedBytes, totalBytes, "Uploading media...")

                for (item in mediaCandidates) {
                    val objKey = "media/${item.blindKey}"
                    if (objKey in existingSet) {
                        val deterministicDek = BackupEnvelopeCrypto.deriveSubkey(mediaWrapKey, item.blindKey)
                        val wrappedDek =
                            Base64.getEncoder().encodeToString(
                                BackupEnvelopeCrypto.encryptBytesWithKey(deterministicDek, mediaWrapKey),
                            )
                        deterministicDek.fill(0)
                        finalMediaItems.add(item.copy(wrappedDek = wrappedDek))
                        commitObjects.add(CloudCommitObjectInput(objKey, "media", item.sizeBytes))
                        continue
                    }
                    val target = targetByKey[objKey] ?: continue
                    val fileDek = BackupEnvelopeCrypto.deriveSubkey(mediaWrapKey, item.blindKey)
                    val tmpPlain = File(scratchDir, "$snapshotId-${item.mediaId}.plain")
                    val tmpEnc = File(scratchDir, "$snapshotId-${item.mediaId}.enc")
                    try {
                        val exported = tmpPlain.outputStream().use { bridge.decryptMediaToStream(item.mediaId, it) }
                        if (!exported || tmpPlain.length() <= 0L) continue
                        tmpPlain.inputStream().use { pIn ->
                            tmpEnc.outputStream().use { eOut ->
                                BackupEnvelopeCrypto.encryptStreamWithKey(pIn, eOut, fileDek)
                            }
                        }
                        client.uploadObjectToTarget(serverUrl, sessionToken, target, tmpEnc)
                        mediaBytes += tmpEnc.length()
                        uploadedBytes += tmpEnc.length()
                        onProgress(uploadedBytes, totalBytes.coerceAtLeast(uploadedBytes), "Uploading media...")
                        val wrappedDek =
                            Base64.getEncoder().encodeToString(
                                BackupEnvelopeCrypto.encryptBytesWithKey(fileDek, mediaWrapKey),
                            )
                        finalMediaItems.add(item.copy(wrappedDek = wrappedDek, sizeBytes = tmpEnc.length()))
                        commitObjects.add(CloudCommitObjectInput(objKey, "media", tmpEnc.length()))
                    } finally {
                        fileDek.fill(0)
                        tmpPlain.delete()
                        tmpEnc.delete()
                    }
                }

                val mmJson = AppJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(BackupMediaItem.serializer()), finalMediaItems)
                val mmPlainBytes = mmJson.toByteArray(Charsets.UTF_8)
                val mmBlind = BackupEnvelopeCrypto.computeBlindMediaKey(mediaIndexKey, sha256Hex(mmPlainBytes))
                mediaManifestObjKey = "manifests/media-$mmBlind.enc"
                val mmEnc = BackupEnvelopeCrypto.encryptBytesWithKey(mmPlainBytes, chatKey)
                val mmFile = File(scratchDir, "$snapshotId-mediamanifest.enc").apply { writeBytes(mmEnc) }
                stagedFiles[mediaManifestObjKey] = mmFile
                commitObjects.add(CloudCommitObjectInput(mediaManifestObjKey, "manifest", mmFile.length()))
            }

            val manifestObjKey = "snapshots/$snapshotId/manifest.json.enc"
            val manifest =
                CloudSnapshotManifest(
                    snapshotId = snapshotId,
                    createdAt = System.currentTimeMillis(),
                    includesConfig = includesConfig,
                    includesChats = options.includeChats,
                    includesMedia = options.includeMedia && finalMediaItems.isNotEmpty(),
                    configObjectKey = configObjKey,
                    chatMessageChunkKeys = chatMessageChunkKeys,
                    chatReactionChunkKeys = chatReactionChunkKeys,
                    lastMessageTimestamp = newLastMsgTs,
                    lastMessageId = newLastMsgId,
                    lastModifiedAtMs = newLastModifiedMs,
                    lastReactionUpdatedAtMs = newLastReactMs,
                    mediaManifestObjectKey = mediaManifestObjKey,
                    workflowsCount = workflowsCount,
                    credentialsCount = credentialsCount,
                    preconditionsCount = preconditionsCount,
                    messagesCount = messagesCount,
                    reactionsCount = reactionsCount,
                    mediaCount = finalMediaItems.size,
                )
            val manEnc =
                BackupEnvelopeCrypto.encryptBytesWithKey(
                    AppJson.encodeToString(CloudSnapshotManifest.serializer(), manifest).toByteArray(Charsets.UTF_8),
                    chatKey,
                )
            val manFile = File(scratchDir, "$snapshotId-manifest.enc").apply { writeBytes(manEnc) }
            stagedFiles[manifestObjKey] = manFile
            commitObjects.add(CloudCommitObjectInput(manifestObjKey, "manifest", manFile.length()))

            // Content-addressed config/media_manifest also skip re-upload if server already has them!
            val stagedPresign =
                client.presignPut(
                    serverUrl,
                    sessionToken,
                    stagedFiles.map { (k, f) -> CloudPresignPutItem(k, f.length()) },
                )
            val pendingStagedBytes = stagedPresign.uploadUrls.sumOf { stagedFiles[it.key]?.length() ?: 0L }
            val finalTotalBytes = (uploadedBytes + pendingStagedBytes).coerceAtLeast(1L)
            onProgress(uploadedBytes, finalTotalBytes, "Uploading backup data...")
            for (target in stagedPresign.uploadUrls) {
                val f = stagedFiles[target.key] ?: continue
                client.uploadObjectToTarget(serverUrl, sessionToken, target, f)
                uploadedBytes += f.length()
                onProgress(uploadedBytes, finalTotalBytes, "Uploading backup data...")
            }
            onProgress(finalTotalBytes, finalTotalBytes, "Finalizing snapshot...")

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
                chatBytes = chatBytes,
                mediaBytes = mediaBytes,
                messageCount = messagesCount,
                mediaCount = finalMediaItems.size,
            )
        } finally {
            configKey.fill(0)
            chatKey.fill(0)
            mediaIndexKey.fill(0)
            mediaWrapKey.fill(0)
            stagedFiles.values.forEach { it.delete() }
        }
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
                ?: throw IllegalStateException("Missing manifest download URL")
            client.downloadObjectFromTarget(serverUrl, sessionToken, manUrl, tmp)
            val manPlain = BackupEnvelopeCrypto.decryptBytesWithKey(tmp.readBytes(), chatKey)
            val manifest = AppJson.decodeFromString(CloudSnapshotManifest.serializer(), String(manPlain, Charsets.UTF_8))
            // Backfill config counts for older cloud snapshots created before counts were stored in the manifest
            if (
                manifest.includesConfig &&
                manifest.configObjectKey.isNotBlank() &&
                manifest.workflowsCount == 0 &&
                manifest.credentialsCount == 0 &&
                manifest.preconditionsCount == 0
            ) {
                val configKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_CONFIG)
                val cfgTmp = File(scratchDir, "inspect-config.enc")
                try {
                    val cfgUrl = client.presignGet(serverUrl, sessionToken, listOf(manifest.configObjectKey)).downloadUrls.firstOrNull()
                    if (cfgUrl != null) {
                        client.downloadObjectFromTarget(serverUrl, sessionToken, cfgUrl, cfgTmp)
                        val cfgPlain = BackupEnvelopeCrypto.decryptBytesWithKey(cfgTmp.readBytes(), configKey)
                        val parsed = runCatching { BackupSerializer.parseImport(String(cfgPlain, Charsets.UTF_8)) }.getOrNull()
                        if (parsed != null) {
                            return manifest.copy(
                                workflowsCount = parsed.workflows.size,
                                credentialsCount = parsed.credentials.size,
                                preconditionsCount = parsed.preconditions.size,
                            )
                        }
                    }
                } finally {
                    configKey.fill(0)
                    cfgTmp.delete()
                }
            }
            manifest
        } finally {
            chatKey.fill(0)
            tmp.delete()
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
            AppJson.decodeFromString(CloudSnapshotManifest.serializer(), String(plain, Charsets.UTF_8))
        } catch (_: Exception) {
            null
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
    ): ImportResult {
        scratchDir.mkdirs()
        val configKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_CONFIG)
        val chatKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_CHAT)
        val mediaWrapKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_MEDIA_WRAP)

        var wfCount = 0
        var credCount = 0
        var precCount = 0
        var msgCount = 0
        var reactCount = 0
        var mediaCount = 0

        try {
            val relManifestKey = toRelativeKey(snapshot.manifestObjectKey)
            val manUrl = client.presignGet(serverUrl, sessionToken, listOf(relManifestKey)).downloadUrls.firstOrNull()
                ?: throw IllegalStateException("Missing manifest download URL")
            val manFile = File(scratchDir, "restore-manifest.enc")
            client.downloadObjectFromTarget(serverUrl, sessionToken, manUrl, manFile)
            val manPlain = BackupEnvelopeCrypto.decryptBytesWithKey(manFile.readBytes(), chatKey)
            manFile.delete()
            val manifest = AppJson.decodeFromString(CloudSnapshotManifest.serializer(), String(manPlain, Charsets.UTF_8))

            val msgChunkKeys =
                manifest.chatMessageChunkKeys.ifEmpty {
                    listOfNotNull(manifest.messagesObjectKey.takeIf { it.isNotBlank() })
                }
            val reactChunkKeys =
                manifest.chatReactionChunkKeys.ifEmpty {
                    listOfNotNull(manifest.reactionsObjectKey.takeIf { it.isNotBlank() })
                }

            val shouldRestoreAnyConfig = restoreConfig && (restoreWorkflows || restorePreconditions || restoreCredentials)
            val keysToFetch = mutableListOf<String>()
            if (shouldRestoreAnyConfig && manifest.includesConfig && manifest.configObjectKey.isNotBlank()) {
                keysToFetch.add(manifest.configObjectKey)
            }
            if (restoreChats && manifest.includesChats) {
                keysToFetch.addAll(msgChunkKeys)
                keysToFetch.addAll(reactChunkKeys)
            }
            if (restoreMedia && manifest.includesMedia && manifest.mediaManifestObjectKey.isNotBlank()) {
                keysToFetch.add(manifest.mediaManifestObjectKey)
            }
            val urlMap =
                if (keysToFetch.isNotEmpty()) {
                    client.presignGet(serverUrl, sessionToken, keysToFetch).downloadUrls.associateBy { it.key }
                } else {
                    emptyMap()
                }

            if (shouldRestoreAnyConfig && manifest.includesConfig && manifest.configObjectKey.isNotBlank()) {
                urlMap[manifest.configObjectKey]?.let { target ->
                    val tmp = File(scratchDir, "restore-config.enc")
                    client.downloadObjectFromTarget(serverUrl, sessionToken, target, tmp)
                    val plain = BackupEnvelopeCrypto.decryptBytesWithKey(tmp.readBytes(), configKey)
                    tmp.delete()
                    val parsed = BackupSerializer.parseImport(String(plain, Charsets.UTF_8))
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
                    wfCount = resolved.workflows.size
                    credCount = resolved.credentials.size
                    precCount = resolved.preconditions.size
                }
            }

            if (restoreChats && manifest.includesChats) {
                for ((idx, chunkKey) in msgChunkKeys.withIndex()) {
                    val target = urlMap[chunkKey] ?: continue
                    val tmp = File(scratchDir, "restore-msgs-$idx.enc")
                    client.downloadObjectFromTarget(serverUrl, sessionToken, target, tmp)
                    val gzBytes = BackupEnvelopeCrypto.decryptBytesWithKey(tmp.readBytes(), chatKey)
                    tmp.delete()
                    val batch = ArrayList<ChatMessageEntity>(500)
                    // Delta chunks after chunk 0 may contain edits/deletes, so apply with overwriteExisting=true
                    val overwrite = strategy == ImportConflictStrategy.OVERWRITE || idx > 0
                    GZIPInputStream(ByteArrayInputStream(gzBytes)).bufferedReader(Charsets.UTF_8).useLines { lines ->
                        for (line in lines) {
                            if (line.isBlank()) continue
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

                for ((idx, rChunkKey) in reactChunkKeys.withIndex()) {
                    val target = urlMap[rChunkKey] ?: continue
                    val tmp = File(scratchDir, "restore-reacts-$idx.enc")
                    client.downloadObjectFromTarget(serverUrl, sessionToken, target, tmp)
                    val gzBytes = BackupEnvelopeCrypto.decryptBytesWithKey(tmp.readBytes(), chatKey)
                    tmp.delete()
                    val batch = ArrayList<ChatReactionEntity>(500)
                    GZIPInputStream(ByteArrayInputStream(gzBytes)).bufferedReader(Charsets.UTF_8).useLines { lines ->
                        for (line in lines) {
                            if (line.isBlank()) continue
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
            }

            if (restoreMedia && manifest.includesMedia && manifest.mediaManifestObjectKey.isNotBlank()) {
                urlMap[manifest.mediaManifestObjectKey]?.let { mmTarget ->
                    val mmTmp = File(scratchDir, "restore-mm.enc")
                    client.downloadObjectFromTarget(serverUrl, sessionToken, mmTarget, mmTmp)
                    val mmPlain = BackupEnvelopeCrypto.decryptBytesWithKey(mmTmp.readBytes(), chatKey)
                    mmTmp.delete()
                    val items = AppJson.decodeFromString<List<BackupMediaItem>>(String(mmPlain, Charsets.UTF_8))
                    val missing = items.filter { !bridge.hasMediaFile(it.mediaId) }
                    if (missing.isNotEmpty()) {
                        val mediaUrls =
                            client.presignGet(serverUrl, sessionToken, missing.map { "media/${it.blindKey}" })
                                .downloadUrls
                                .associateBy { it.key }
                        for (item in missing) {
                            val target = mediaUrls["media/${item.blindKey}"] ?: continue
                            val fileDek =
                                if (item.wrappedDek.isNotBlank()) {
                                    BackupEnvelopeCrypto.decryptBytesWithKey(
                                        Base64.getDecoder().decode(item.wrappedDek),
                                        mediaWrapKey,
                                    )
                                } else {
                                    BackupEnvelopeCrypto.deriveSubkey(mediaWrapKey, item.blindKey)
                                }
                            val encTmp = File(scratchDir, "restore-${item.mediaId}.enc")
                            val plainTmp = File(scratchDir, "restore-${item.mediaId}.plain")
                            try {
                                client.downloadObjectFromTarget(serverUrl, sessionToken, target, encTmp)
                                val ok =
                                    encTmp.inputStream().use { eIn ->
                                        plainTmp.outputStream().use { pOut ->
                                            BackupEnvelopeCrypto.decryptStreamWithKey(eIn, pOut, fileDek)
                                        }
                                    }
                                if (ok && plainTmp.length() > 0L) {
                                    val saved = plainTmp.inputStream().use { bridge.importMediaFromStream(item.mediaId, it) }
                                    if (saved.success) mediaCount++
                                }
                            } finally {
                                fileDek.fill(0)
                                encTmp.delete()
                                plainTmp.delete()
                            }
                        }
                    }
                }
            }

            return ImportResult(
                importedWorkflowsCount = wfCount,
                importedCredentialsCount = credCount,
                importedPreconditionsCount = precCount,
                importedMessagesCount = msgCount,
                importedReactionsCount = reactCount,
                importedMediaCount = mediaCount,
                message = "Cloud backup restored",
            )
        } finally {
            configKey.fill(0)
            chatKey.fill(0)
            mediaWrapKey.fill(0)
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
}
