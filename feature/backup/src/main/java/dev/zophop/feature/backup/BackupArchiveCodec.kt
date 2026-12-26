package dev.zophop.feature.backup

import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.CredentialType
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Streaming `.zophopbackup` ZIP archive codec supporting separate Config, Chats, and Media sections
 * with optional BRK envelope encryption.
 */
object BackupArchiveCodec {
    private const val ENTRY_MANIFEST = "manifest.json"
    private const val ENTRY_CONFIG_PLAIN = "config.json"
    private const val ENTRY_CONFIG_ENC = "config.json.enc"
    private const val ENTRY_MESSAGES_PLAIN = "chats/messages.jsonl.gz"
    private const val ENTRY_MESSAGES_ENC = "chats/messages.jsonl.gz.enc"
    private const val ENTRY_REACTIONS_PLAIN = "chats/reactions.jsonl.gz"
    private const val ENTRY_REACTIONS_ENC = "chats/reactions.jsonl.gz.enc"
    private const val ENTRY_MEDIA_MANIFEST_PLAIN = "media_manifest.json"
    private const val ENTRY_MEDIA_MANIFEST_ENC = "media_manifest.json.enc"
    private const val PAGE_SIZE = 500

    suspend fun exportArchiveToFile(
        bridge: BackupBridge,
        options: ExportOptions,
        outFile: File,
        configJson: String? = null,
    ): BackupArchiveManifest {
        outFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val password = options.password?.takeIf { options.encryptSecrets && it.isNotBlank() }
        val brk = if (password != null) BackupEnvelopeCrypto.generateBackupRootKey() else null
        val keyEnvelope =
            if (brk != null && password != null) {
                BackupKeyEnvelope(
                    slots = listOf(BackupEnvelopeCrypto.wrapKeySlotWithPassphrase(brk, password)),
                )
            } else {
                null
            }

        val configKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_CONFIG) }
        val chatKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_CHAT) }
        val mediaIndexKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_MEDIA_INDEX) }
        val mediaWrapKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_MEDIA_WRAP) }

        val includesConfig = options.includeWorkflows || options.includeCredentials || options.includePreconditions
        val parsedConfigCounts =
            if (includesConfig && !configJson.isNullOrBlank()) {
                runCatching { BackupSerializer.parseImport(configJson) }.getOrNull()
            } else {
                null
            }
        val workflowsCount = parsedConfigCounts?.workflows?.size ?: 0
        val credentialsCount = parsedConfigCounts?.credentials?.size ?: 0
        val preconditionsCount = parsedConfigCounts?.preconditions?.size ?: 0
        var messagesCount = 0
        var reactionsCount = 0
        val mediaItems = mutableListOf<BackupMediaItem>()
        val seenMediaIds = HashSet<String>()
        var totalMediaBytes = 0L

        ZipOutputStream(BufferedOutputStream(outFile.outputStream())).use { zip ->
            if (includesConfig && configJson != null) {
                val entryName = if (configKey != null) ENTRY_CONFIG_ENC else ENTRY_CONFIG_PLAIN
                zip.putNextEntry(ZipEntry(entryName))
                val rawBytes = configJson.toByteArray(Charsets.UTF_8)
                val outBytes =
                    if (configKey != null) {
                        BackupEnvelopeCrypto.encryptBytesWithKey(rawBytes, configKey, entryName.toByteArray())
                    } else {
                        rawBytes
                    }
                zip.write(outBytes)
                zip.closeEntry()
            }

            if (options.includeChats || options.includeMedia) {
                val msgEntryName = if (chatKey != null) ENTRY_MESSAGES_ENC else ENTRY_MESSAGES_PLAIN
                val messagesBuffer = ByteArrayOutputStream()
                GZIPOutputStream(messagesBuffer).bufferedWriter(Charsets.UTF_8).use { writer ->
                    var afterTs = Long.MIN_VALUE
                    var afterId = ""
                    while (true) {
                        val page = bridge.getChatMessagesPageAfter(afterTs, afterId, PAGE_SIZE)
                        if (page.isEmpty()) break
                        for (msg in page) {
                            if (options.includeChats) {
                                writer.appendLine(AppJson.encodeToString(BackupChatMessage.serializer(), msg.toBackupDto()))
                                messagesCount++
                            }
                            if (options.includeMedia && options.mediaFilter.matchesMessageType(msg.messageType)) {
                                collectMediaItem(
                                    bridge = bridge,
                                    msg = msg,
                                    seenMediaIds = seenMediaIds,
                                    mediaIndexKey = mediaIndexKey,
                                    outItems = mediaItems,
                                )
                            }
                        }
                        val last = page.last()
                        afterTs = last.timestamp
                        afterId = last.id
                        if (page.size < PAGE_SIZE) break
                    }
                }
                if (options.includeChats) {
                    zip.putNextEntry(ZipEntry(msgEntryName))
                    val gzBytes = messagesBuffer.toByteArray()
                    val outBytes =
                        if (chatKey != null) {
                            BackupEnvelopeCrypto.encryptBytesWithKey(gzBytes, chatKey, msgEntryName.toByteArray())
                        } else {
                            gzBytes
                        }
                    zip.write(outBytes)
                    zip.closeEntry()

                    val reactEntryName = if (chatKey != null) ENTRY_REACTIONS_ENC else ENTRY_REACTIONS_PLAIN
                    val reactBuffer = ByteArrayOutputStream()
                    GZIPOutputStream(reactBuffer).bufferedWriter(Charsets.UTF_8).use { writer ->
                        var afterMsgId = ""
                        var afterReactorId = ""
                        while (true) {
                            val page = bridge.getChatReactionsPageAfter(afterMsgId, afterReactorId, PAGE_SIZE)
                            if (page.isEmpty()) break
                            for (reaction in page) {
                                writer.appendLine(AppJson.encodeToString(BackupChatReaction.serializer(), reaction.toBackupDto()))
                                reactionsCount++
                            }
                            val last = page.last()
                            afterMsgId = last.messageId
                            afterReactorId = last.reactorPeerId
                            if (page.size < PAGE_SIZE) break
                        }
                    }
                    zip.putNextEntry(ZipEntry(reactEntryName))
                    val reactGz = reactBuffer.toByteArray()
                    val reactOut =
                        if (chatKey != null) {
                            BackupEnvelopeCrypto.encryptBytesWithKey(reactGz, chatKey, reactEntryName.toByteArray())
                        } else {
                            reactGz
                        }
                    zip.write(reactOut)
                    zip.closeEntry()
                }
            }

            if (options.includeMedia && mediaItems.isNotEmpty()) {
                val finalMediaItems = ArrayList<BackupMediaItem>(mediaItems.size)
                for (item in mediaItems) {
                    val entryPath =
                        if (mediaWrapKey != null) {
                            "media/${item.blindKey}.enc"
                        } else {
                            "media/${item.mediaId}.bin"
                        }
                    val fileDek = if (mediaWrapKey != null) BackupEnvelopeCrypto.generateBackupRootKey() else null
                    val tempDecrypted = File.createTempFile("zbackup_media_", ".tmp")
                    try {
                        val exported =
                            tempDecrypted.outputStream().use { tmpOut ->
                                bridge.decryptMediaToStream(item.mediaId, tmpOut)
                            }
                        if (exported && tempDecrypted.length() > 0L) {
                            totalMediaBytes += tempDecrypted.length()
                            zip.putNextEntry(ZipEntry(entryPath))
                            tempDecrypted.inputStream().use { plainIn ->
                                if (fileDek != null) {
                                    BackupEnvelopeCrypto.encryptStreamWithKey(plainIn, zip, fileDek)
                                } else {
                                    plainIn.copyTo(zip)
                                }
                            }
                            zip.closeEntry()
                            val wrappedDek =
                                if (fileDek != null && mediaWrapKey != null) {
                                    Base64.getEncoder().encodeToString(
                                        BackupEnvelopeCrypto.encryptBytesWithKey(fileDek, mediaWrapKey),
                                    )
                                } else {
                                    ""
                                }
                            finalMediaItems.add(item.copy(wrappedDek = wrappedDek))
                        }
                    } finally {
                        fileDek?.fill(0)
                        tempDecrypted.delete()
                    }
                }

                val mediaManifestEntry = if (chatKey != null) ENTRY_MEDIA_MANIFEST_ENC else ENTRY_MEDIA_MANIFEST_PLAIN
                val mediaManifestBytes = AppJson.encodeToString(finalMediaItems).toByteArray(Charsets.UTF_8)
                zip.putNextEntry(ZipEntry(mediaManifestEntry))
                val outManifestBytes =
                    if (chatKey != null) {
                        BackupEnvelopeCrypto.encryptBytesWithKey(mediaManifestBytes, chatKey, mediaManifestEntry.toByteArray())
                    } else {
                        mediaManifestBytes
                    }
                zip.write(outManifestBytes)
                zip.closeEntry()
            }

            val manifest =
                BackupArchiveManifest(
                    exportedAt = System.currentTimeMillis(),
                    includesConfig = includesConfig && !configJson.isNullOrBlank(),
                    includesChats = options.includeChats,
                    includesMedia = options.includeMedia && mediaItems.isNotEmpty(),
                    workflowsCount = workflowsCount,
                    credentialsCount = credentialsCount,
                    preconditionsCount = preconditionsCount,
                    messagesCount = messagesCount,
                    reactionsCount = reactionsCount,
                    mediaCount = mediaItems.size,
                    totalMediaBytes = totalMediaBytes,
                    isEncrypted = brk != null,
                    keyEnvelopeJson = keyEnvelope?.let { AppJson.encodeToString(it) },
                )
            zip.putNextEntry(ZipEntry(ENTRY_MANIFEST))
            zip.write(AppJson.encodeToString(manifest).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            return manifest
        }
    }

    fun readArchiveManifest(archiveFile: File): BackupArchiveManifest {
        ZipFile(archiveFile).use { zip ->
            val entry = zip.getEntry(ENTRY_MANIFEST)
                ?: throw IllegalArgumentException("Invalid archive: missing $ENTRY_MANIFEST")
            val json = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
            val manifest = AppJson.decodeFromString(BackupArchiveManifest.serializer(), json)
            // Backfill counts for older unencrypted archives created before counts were recorded in manifest.json
            if (
                manifest.includesConfig &&
                !manifest.isEncrypted &&
                manifest.workflowsCount == 0 &&
                manifest.credentialsCount == 0 &&
                manifest.preconditionsCount == 0
            ) {
                zip.getEntry(ENTRY_CONFIG_PLAIN)?.let { cfgEntry ->
                    val cfgJson = zip.getInputStream(cfgEntry).bufferedReader(Charsets.UTF_8).readText()
                    val parsed = runCatching { BackupSerializer.parseImport(cfgJson) }.getOrNull()
                    if (parsed != null) {
                        return manifest.copy(
                            workflowsCount = parsed.workflows.size,
                            credentialsCount = parsed.credentials.size,
                            preconditionsCount = parsed.preconditions.size,
                        )
                    }
                }
            }
            return manifest
        }
    }

    suspend fun importArchiveFromFile(
        bridge: BackupBridge,
        archiveFile: File,
        passphrase: CharSequence? = null,
        strategy: ImportConflictStrategy = ImportConflictStrategy.SKIP_EXISTING,
        restoreConfig: Boolean = true,
        restoreChats: Boolean = true,
        restoreMedia: Boolean = true,
        restoreWorkflows: Boolean = true,
        restorePreconditions: Boolean = true,
        restoreCredentials: Boolean = true,
    ): ImportResult {
        val manifest = readArchiveManifest(archiveFile)
        val brk: ByteArray? =
            if (manifest.isEncrypted) {
                val envJson = manifest.keyEnvelopeJson
                    ?: throw IllegalStateException("Encrypted archive missing key envelope")
                val pass = passphrase?.takeIf { it.isNotBlank() }
                    ?: throw SecurityException("Passphrase or recovery key required")
                val envelope = AppJson.decodeFromString(BackupKeyEnvelope.serializer(), envJson)
                val recoverySlot = envelope.slots.firstOrNull { it.slotType == BackupEnvelopeCrypto.SLOT_TYPE_RECOVERY }
                    ?: throw SecurityException("No recovery slot found in archive")
                BackupEnvelopeCrypto.unwrapKeySlotWithPassphrase(recoverySlot, pass)
            } else {
                null
            }

        val configKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_CONFIG) }
        val chatKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_CHAT) }
        val mediaWrapKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_MEDIA_WRAP) }

        var wfCount = 0
        var credCount = 0
        var precCount = 0
        var msgCount = 0
        var reactCount = 0
        var mediaCount = 0

        ZipFile(archiveFile).use { zip ->
            val shouldRestoreAnyConfig = restoreConfig && (restoreWorkflows || restorePreconditions || restoreCredentials)
            if (shouldRestoreAnyConfig && manifest.includesConfig) {
                val entryName = if (configKey != null) ENTRY_CONFIG_ENC else ENTRY_CONFIG_PLAIN
                zip.getEntry(entryName)?.let { entry ->
                    val raw = zip.getInputStream(entry).readBytes()
                    val plainBytes =
                        if (configKey != null) {
                            BackupEnvelopeCrypto.decryptBytesWithKey(raw, configKey, entryName.toByteArray())
                        } else {
                            raw
                        }
                    val parsed = BackupSerializer.parseImport(String(plainBytes, Charsets.UTF_8))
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
                val msgEntryName = if (chatKey != null) ENTRY_MESSAGES_ENC else ENTRY_MESSAGES_PLAIN
                zip.getEntry(msgEntryName)?.let { entry ->
                    val raw = zip.getInputStream(entry).readBytes()
                    val gzBytes =
                        if (chatKey != null) {
                            BackupEnvelopeCrypto.decryptBytesWithKey(raw, chatKey, msgEntryName.toByteArray())
                        } else {
                            raw
                        }
                    val batch = ArrayList<ChatMessageEntity>(PAGE_SIZE)
                    val overwrite = strategy == ImportConflictStrategy.OVERWRITE
                    GZIPInputStream(ByteArrayInputStream(gzBytes)).bufferedReader(Charsets.UTF_8).useLines { lines ->
                        for (line in lines) {
                            if (line.isBlank()) continue
                            val dto = AppJson.decodeFromString(BackupChatMessage.serializer(), line)
                            batch.add(sanitizeRestoredMessage(dto.toEntity()))
                            if (batch.size >= PAGE_SIZE) {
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

                val reactEntryName = if (chatKey != null) ENTRY_REACTIONS_ENC else ENTRY_REACTIONS_PLAIN
                zip.getEntry(reactEntryName)?.let { entry ->
                    val raw = zip.getInputStream(entry).readBytes()
                    val gzBytes =
                        if (chatKey != null) {
                            BackupEnvelopeCrypto.decryptBytesWithKey(raw, chatKey, reactEntryName.toByteArray())
                        } else {
                            raw
                        }
                    val batch = ArrayList<ChatReactionEntity>(PAGE_SIZE)
                    GZIPInputStream(ByteArrayInputStream(gzBytes)).bufferedReader(Charsets.UTF_8).useLines { lines ->
                        for (line in lines) {
                            if (line.isBlank()) continue
                            val dto = AppJson.decodeFromString(BackupChatReaction.serializer(), line)
                            batch.add(dto.toEntity())
                            if (batch.size >= PAGE_SIZE) {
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

            if (restoreMedia && manifest.includesMedia) {
                val mediaManifestEntry = if (chatKey != null) ENTRY_MEDIA_MANIFEST_ENC else ENTRY_MEDIA_MANIFEST_PLAIN
                zip.getEntry(mediaManifestEntry)?.let { entry ->
                    val raw = zip.getInputStream(entry).readBytes()
                    val plainBytes =
                        if (chatKey != null) {
                            BackupEnvelopeCrypto.decryptBytesWithKey(raw, chatKey, mediaManifestEntry.toByteArray())
                        } else {
                            raw
                        }
                    val items = AppJson.decodeFromString<List<BackupMediaItem>>(String(plainBytes, Charsets.UTF_8))
                    for (item in items) {
                        if (bridge.hasMediaFile(item.mediaId)) continue
                        val mediaPath =
                            if (mediaWrapKey != null) {
                                "media/${item.blindKey}.enc"
                            } else {
                                "media/${item.mediaId}.bin"
                            }
                        val mediaEntry = zip.getEntry(mediaPath) ?: continue
                        val fileDek =
                            if (mediaWrapKey != null && item.wrappedDek.isNotBlank()) {
                                BackupEnvelopeCrypto.decryptBytesWithKey(
                                    Base64.getDecoder().decode(item.wrappedDek),
                                    mediaWrapKey,
                                )
                            } else {
                                null
                            }
                        val tempPlain = File.createTempFile("zrestore_media_", ".tmp")
                        try {
                            val decryptedOk =
                                zip.getInputStream(mediaEntry).use { entryIn ->
                                    tempPlain.outputStream().use { plainOut ->
                                        if (fileDek != null) {
                                            BackupEnvelopeCrypto.decryptStreamWithKey(entryIn, plainOut, fileDek)
                                        } else {
                                            entryIn.copyTo(plainOut)
                                            true
                                        }
                                    }
                                }
                            if (decryptedOk && tempPlain.length() > 0L) {
                                val imported =
                                    tempPlain.inputStream().use { plainIn ->
                                        bridge.importMediaFromStream(item.mediaId, plainIn)
                                    }
                                if (imported.success) {
                                    mediaCount++
                                }
                            }
                        } finally {
                            fileDek?.fill(0)
                            tempPlain.delete()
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
            message = "Archive restored successfully",
        )
    }

    /**
     * Checks whether a config JSON contains a P2P_IDENTITY credential when the local device lacks one.
     */
    suspend fun shouldSuggestP2pIdentity(
        bridge: BackupBridge,
        parsed: ParsedBackupData,
    ): Boolean {
        val hasRemoteIdentity =
            parsed.credentials.any { it.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true) }
        return hasRemoteIdentity && !bridge.hasLocalP2pIdentity()
    }

    internal fun sanitizeRestoredMessage(msg: ChatMessageEntity): ChatMessageEntity {
        val payload = ChatRichContentCodec.parsePayload(msg.payloadJson)
        val cleanPayloadJson =
            if (payload != null && payload.transferStatus in setOf("UPLOADING", "DOWNLOADING", "IN_PROGRESS", "PREPARING")) {
                ChatRichContentCodec.encodePayload(payload.copy(transferStatus = "COMPLETED"))
            } else {
                msg.payloadJson
            }
        val cleanStatus =
            if (msg.deliveryStatus == ChatDeliveryStatus.PENDING || msg.deliveryStatus == ChatDeliveryStatus.QUEUED) {
                ChatDeliveryStatus.FAILED
            } else {
                msg.deliveryStatus
            }
        return msg.copy(
            payloadJson = cleanPayloadJson,
            deliveryStatus = cleanStatus,
            pendingDeleteSync = false,
            pendingEditSync = false,
        )
    }

    private fun ChatMessageEntity.toBackupDto(): BackupChatMessage =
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

    private fun ChatReactionEntity.toBackupDto(): BackupChatReaction =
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

    private fun collectMediaItem(
        bridge: BackupBridge,
        msg: ChatMessageEntity,
        seenMediaIds: MutableSet<String>,
        mediaIndexKey: ByteArray?,
        outItems: MutableList<BackupMediaItem>,
    ) {
        if (msg.isDeleted || msg.payloadJson.isBlank()) return
        val payload = ChatRichContentCodec.parsePayload(msg.payloadJson) ?: return
        val mediaId = payload.mediaId.trim()
        if (mediaId.isBlank() || !seenMediaIds.add(mediaId)) return
        if (!bridge.hasMediaFile(mediaId)) return

        val sizeBytes = bridge.getMediaFileSizeBytes(mediaId)
        val blindKey =
            if (mediaIndexKey != null && payload.sha256.isNotBlank()) {
                BackupEnvelopeCrypto.computeBlindMediaKey(mediaIndexKey, payload.sha256)
            } else if (mediaIndexKey != null) {
                BackupEnvelopeCrypto.computeBlindMediaKey(mediaIndexKey, mediaId)
            } else {
                mediaId
            }
        outItems.add(
            BackupMediaItem(
                mediaId = mediaId,
                blindKey = blindKey,
                sha256 = payload.sha256,
                fileName = payload.fileName,
                mimeType = payload.mimeType,
                messageType = msg.messageType,
                sizeBytes = sizeBytes,
            ),
        )
    }
}
