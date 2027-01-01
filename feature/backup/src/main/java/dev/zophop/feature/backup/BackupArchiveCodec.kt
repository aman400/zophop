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
    private const val MAX_ARCHIVE_ENTRY_BYTES = 64L * 1024 * 1024 // 64 MiB safety cap against zip bombs
    private val SAFE_ENTRY_SEGMENT_REGEX = Regex("^[A-Za-z0-9._-]+$")
    private val SAFE_MEDIA_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")
    private val SAFE_BLIND_KEY_REGEX = Regex("^[0-9a-fA-F]{32,128}$")

    private fun requireSafeMiniAppEntryId(appId: String): String {
        val sanitized = appId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        require(
            sanitized.isNotBlank() &&
                sanitized != "." &&
                sanitized != ".." &&
                !sanitized.contains("..") &&
                SAFE_ENTRY_SEGMENT_REGEX.matches(sanitized),
        ) { "Unsafe mini-app id rejected: $appId" }
        return sanitized
    }

    private class ArchiveKeys(
        val brk: ByteArray?,
        val keyEnvelope: BackupKeyEnvelope?,
        val configKey: ByteArray?,
        val chatKey: ByteArray?,
        val mediaIndexKey: ByteArray?,
        val mediaWrapKey: ByteArray?,
        val warnings: List<String> = emptyList(),
    ) {
        fun clear() {
            brk?.fill(0)
            configKey?.fill(0)
            chatKey?.fill(0)
            mediaIndexKey?.fill(0)
            mediaWrapKey?.fill(0)
        }
    }

    private data class ArchiveConfigCounts(
        val workflows: Int = 0,
        val credentials: Int = 0,
        val preconditions: Int = 0,
        val warnings: List<String> = emptyList(),
        val skippedPreconditionsCount: Int = 0,
    )

    private data class ArchiveChatExportStats(
        val messagesCount: Int = 0,
        val reactionsCount: Int = 0,
        val mediaItems: List<BackupMediaItem> = emptyList(),
    )

    suspend fun exportArchiveToFile(
        bridge: BackupBridge,
        options: ExportOptions,
        outFile: File,
        configJson: String? = null,
    ): BackupArchiveManifest {
        outFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val keys = createExportKeys(options)
        val includesCoreConfig =
            options.includeWorkflows ||
                options.includeCredentials ||
                options.includePreconditions
        val configCounts = countConfigItems(includesCoreConfig, configJson)
        val miniAppExport =
            if (options.includeMiniApps) {
                exportMiniAppSections(bridge, options, isEncrypted = keys.configKey != null)
            } else {
                BackupExportResult()
            }
        val exportedMiniAppIds = miniAppExport.miniAppSections.keys.toList()

        return try {
            ZipOutputStream(BufferedOutputStream(outFile.outputStream())).use { zip ->
                if (includesCoreConfig && configJson != null) {
                    writeConfigEntry(zip, configJson, keys.configKey)
                }

                if (miniAppExport.miniAppSections.isNotEmpty()) {
                    writeMiniAppEntries(zip, miniAppExport.miniAppSections, keys.configKey)
                }

                val chatStats =
                    if (options.includeChats || options.includeMedia) {
                        exportChatsAndCollectMedia(zip, bridge, options, keys)
                    } else {
                        ArchiveChatExportStats()
                    }

                val totalMediaBytes =
                    if (options.includeMedia && chatStats.mediaItems.isNotEmpty()) {
                        writeMediaEntriesAndManifest(zip, bridge, chatStats.mediaItems, keys)
                    } else {
                        0L
                    }

                val manifest =
                    BackupArchiveManifest(
                        exportedAt = System.currentTimeMillis(),
                        includesConfig = includesCoreConfig && !configJson.isNullOrBlank(),
                        includesChats = options.includeChats,
                        includesMedia = options.includeMedia && chatStats.mediaItems.isNotEmpty(),
                        workflowsCount = configCounts.workflows,
                        credentialsCount = configCounts.credentials,
                        preconditionsCount = configCounts.preconditions,
                        messagesCount = chatStats.messagesCount,
                        reactionsCount = chatStats.reactionsCount,
                        mediaCount = chatStats.mediaItems.size,
                        totalMediaBytes = totalMediaBytes,
                        isEncrypted = keys.brk != null,
                        keyEnvelopeJson = keys.keyEnvelope?.let { AppJson.encodeToString(it) },
                        appVersion = options.appVersion,
                        includesMiniApps = exportedMiniAppIds.isNotEmpty(),
                        miniAppCount = exportedMiniAppIds.size,
                        miniAppIds = exportedMiniAppIds,
                    )
                zip.putNextEntry(ZipEntry(ENTRY_MANIFEST))
                zip.write(AppJson.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                manifest
            }
        } finally {
            keys.clear()
        }
    }

    private suspend fun exportMiniAppSections(
        bridge: BackupBridge,
        options: ExportOptions,
        isEncrypted: Boolean,
    ): BackupExportResult =
        BackupChain.runExport(
            BackupExportContext(
                isEncrypted = isEncrypted,
                includeMiniApps = true,
                selectedMiniAppIds = options.selectedMiniAppIds,
                storageProvider = { bridge.getMiniAppStorage(it) },
                isEnabledProvider = { bridge.isMiniAppEnabled(it) },
                allowOptInEncryptedUnencrypted = options.allowOptInEncryptedUnencrypted,
            ),
        )

    private fun writeMiniAppEntries(
        zip: ZipOutputStream,
        sections: Map<String, MiniAppBackupPayload>,
        configKey: ByteArray?,
    ) {
        val ext = if (configKey != null) ".json.enc" else ".json"
        for ((appId, payload) in sections) {
            val safeId = requireSafeMiniAppEntryId(appId)
            val entryName = "miniapps/$safeId$ext"
            val plainBytes = AppJson.encodeToString(MiniAppBackupPayload.serializer(), payload).toByteArray(Charsets.UTF_8)
            writeOptionallyEncryptedEntry(zip, entryName, plainBytes, configKey)
        }
    }

    private fun createExportKeys(options: ExportOptions): ArchiveKeys {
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
        return ArchiveKeys(
            brk = brk,
            keyEnvelope = keyEnvelope,
            configKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_CONFIG) },
            chatKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_CHAT) },
            mediaIndexKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_MEDIA_INDEX) },
            mediaWrapKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_MEDIA_WRAP) },
        )
    }

    private fun countConfigItems(
        includesConfig: Boolean,
        configJson: String?,
    ): ArchiveConfigCounts {
        if (!includesConfig || configJson.isNullOrBlank()) return ArchiveConfigCounts()
        val parsed = runCatching { BackupSerializer.parseImport(configJson) }.getOrNull() ?: return ArchiveConfigCounts()
        return ArchiveConfigCounts(
            workflows = parsed.workflows.size,
            credentials = parsed.credentials.size,
            preconditions = parsed.preconditions.size,
        )
    }

    private fun writeConfigEntry(
        zip: ZipOutputStream,
        configJson: String,
        configKey: ByteArray?,
    ) {
        val entryName = if (configKey != null) ENTRY_CONFIG_ENC else ENTRY_CONFIG_PLAIN
        writeOptionallyEncryptedEntry(zip, entryName, configJson.toByteArray(Charsets.UTF_8), configKey)
    }

    private fun writeOptionallyEncryptedEntry(
        zip: ZipOutputStream,
        entryName: String,
        plainBytes: ByteArray,
        key: ByteArray?,
    ) {
        zip.putNextEntry(ZipEntry(entryName))
        val outBytes =
            if (key != null) {
                BackupEnvelopeCrypto.encryptBytesWithKey(plainBytes, key, entryName.toByteArray())
            } else {
                plainBytes
            }
        zip.write(outBytes)
        zip.closeEntry()
    }

    private suspend fun exportChatsAndCollectMedia(
        zip: ZipOutputStream,
        bridge: BackupBridge,
        options: ExportOptions,
        keys: ArchiveKeys,
    ): ArchiveChatExportStats {
        val mediaItems = mutableListOf<BackupMediaItem>()
        val messagesBuffer = ByteArrayOutputStream()
        val messagesCount = writeChatMessagesAndCollectMedia(bridge, options, keys.mediaIndexKey, messagesBuffer, mediaItems)

        val reactionsCount =
            if (options.includeChats) {
                val msgEntryName = if (keys.chatKey != null) ENTRY_MESSAGES_ENC else ENTRY_MESSAGES_PLAIN
                writeOptionallyEncryptedEntry(zip, msgEntryName, messagesBuffer.toByteArray(), keys.chatKey)
                exportReactionsEntry(zip, bridge, keys.chatKey)
            } else {
                0
            }
        return ArchiveChatExportStats(messagesCount, reactionsCount, mediaItems)
    }

    private suspend fun writeChatMessagesAndCollectMedia(
        bridge: BackupBridge,
        options: ExportOptions,
        mediaIndexKey: ByteArray?,
        messagesBuffer: ByteArrayOutputStream,
        mediaItems: MutableList<BackupMediaItem>,
    ): Int {
        var messagesCount = 0
        val seenMediaIds = HashSet<String>()
        GZIPOutputStream(messagesBuffer).bufferedWriter(Charsets.UTF_8).use { writer ->
            var afterTs = Long.MIN_VALUE
            var afterId = ""
            var hasMore = true
            while (hasMore) {
                val page = bridge.getChatMessagesPageAfter(afterTs, afterId, PAGE_SIZE)
                if (page.isEmpty()) {
                    hasMore = false
                } else {
                    messagesCount +=
                        processMessagePage(bridge, options, mediaIndexKey, writer, page, seenMediaIds, mediaItems)
                    val last = page.last()
                    afterTs = last.timestamp
                    afterId = last.id
                    hasMore = page.size >= PAGE_SIZE
                }
            }
        }
        return messagesCount
    }

    private suspend fun processMessagePage(
        bridge: BackupBridge,
        options: ExportOptions,
        mediaIndexKey: ByteArray?,
        writer: java.io.BufferedWriter,
        page: List<ChatMessageEntity>,
        seenMediaIds: MutableSet<String>,
        mediaItems: MutableList<BackupMediaItem>,
    ): Int {
        var written = 0
        for (msg in page) {
            if (options.includeChats) {
                writer.appendLine(AppJson.encodeToString(BackupChatMessage.serializer(), msg.toBackupDto()))
                written++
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
        return written
    }

    private suspend fun exportReactionsEntry(
        zip: ZipOutputStream,
        bridge: BackupBridge,
        chatKey: ByteArray?,
    ): Int {
        val reactBuffer = ByteArrayOutputStream()
        val reactionsCount = writeReactionsStream(bridge, reactBuffer)
        val reactEntryName = if (chatKey != null) ENTRY_REACTIONS_ENC else ENTRY_REACTIONS_PLAIN
        writeOptionallyEncryptedEntry(zip, reactEntryName, reactBuffer.toByteArray(), chatKey)
        return reactionsCount
    }

    private suspend fun writeReactionsStream(
        bridge: BackupBridge,
        reactBuffer: ByteArrayOutputStream,
    ): Int {
        var reactionsCount = 0
        GZIPOutputStream(reactBuffer).bufferedWriter(Charsets.UTF_8).use { writer ->
            var afterMsgId = ""
            var afterReactorId = ""
            var hasMore = true
            while (hasMore) {
                val page = bridge.getChatReactionsPageAfter(afterMsgId, afterReactorId, PAGE_SIZE)
                if (page.isEmpty()) {
                    hasMore = false
                } else {
                    reactionsCount += appendReactionsPage(writer, page)
                    val last = page.last()
                    afterMsgId = last.messageId
                    afterReactorId = last.reactorPeerId
                    hasMore = page.size >= PAGE_SIZE
                }
            }
        }
        return reactionsCount
    }

    private fun appendReactionsPage(
        writer: java.io.BufferedWriter,
        page: List<ChatReactionEntity>,
    ): Int {
        for (reaction in page) {
            writer.appendLine(AppJson.encodeToString(BackupChatReaction.serializer(), reaction.toBackupDto()))
        }
        return page.size
    }

    private data class MediaEntryWriteResult(
        val writtenBytes: Long,
        val wrappedItem: BackupMediaItem?,
    )

    private suspend fun writeMediaEntriesAndManifest(
        zip: ZipOutputStream,
        bridge: BackupBridge,
        mediaItems: List<BackupMediaItem>,
        keys: ArchiveKeys,
    ): Long {
        val finalMediaItems = ArrayList<BackupMediaItem>(mediaItems.size)
        var totalMediaBytes = 0L
        for (item in mediaItems) {
            val result = writeSingleMediaEntry(zip, bridge, item, keys.mediaWrapKey)
            totalMediaBytes += result.writtenBytes
            if (result.wrappedItem != null) {
                finalMediaItems.add(result.wrappedItem)
            }
        }
        val mediaManifestEntry = if (keys.chatKey != null) ENTRY_MEDIA_MANIFEST_ENC else ENTRY_MEDIA_MANIFEST_PLAIN
        val mediaManifestBytes = AppJson.encodeToString(finalMediaItems).toByteArray(Charsets.UTF_8)
        writeOptionallyEncryptedEntry(zip, mediaManifestEntry, mediaManifestBytes, keys.chatKey)
        return totalMediaBytes
    }

    private fun writeSingleMediaEntry(
        zip: ZipOutputStream,
        bridge: BackupBridge,
        item: BackupMediaItem,
        mediaWrapKey: ByteArray?,
    ): MediaEntryWriteResult {
        val entryPath =
            if (mediaWrapKey != null) {
                "media/${item.blindKey}.enc"
            } else {
                "media/${item.mediaId}.bin"
            }
        val fileDek = if (mediaWrapKey != null) BackupEnvelopeCrypto.generateBackupRootKey() else null
        val tempDecrypted = File.createTempFile("zbackup_media_", ".tmp")
        return try {
            val exported = tempDecrypted.outputStream().use { tmpOut -> bridge.decryptMediaToStream(item.mediaId, tmpOut) }
            if (exported && tempDecrypted.length() > 0L) {
                val len = tempDecrypted.length()
                val ok = writeTempFileToZip(zip, entryPath, tempDecrypted, fileDek)
                if (!ok) {
                    return MediaEntryWriteResult(0L, null)
                }
                val wrappedDek =
                    if (fileDek != null && mediaWrapKey != null) {
                        Base64.getEncoder().encodeToString(
                            BackupEnvelopeCrypto.encryptBytesWithKey(fileDek, mediaWrapKey),
                        )
                    } else {
                        ""
                    }
                MediaEntryWriteResult(len, item.copy(wrappedDek = wrappedDek))
            } else {
                MediaEntryWriteResult(0L, null)
            }
        } finally {
            fileDek?.fill(0)
            tempDecrypted.delete()
        }
    }

    private fun writeTempFileToZip(
        zip: ZipOutputStream,
        entryPath: String,
        tempDecrypted: File,
        fileDek: ByteArray?,
    ): Boolean {
        zip.putNextEntry(ZipEntry(entryPath))
        val ok =
            tempDecrypted.inputStream().use { plainIn ->
                if (fileDek != null) {
                    BackupEnvelopeCrypto.encryptZMedia2StreamWithKey(
                        input = plainIn,
                        output = zip,
                        key = fileDek,
                        totalPlainBytes = tempDecrypted.length(),
                    )
                } else {
                    plainIn.copyTo(zip)
                    true
                }
            }
        zip.closeEntry()
        return ok
    }

    fun readArchiveManifest(
        archiveFile: File,
        currentAppVersion: String = "",
    ): BackupArchiveManifest = readArchiveManifestWithCompatibility(archiveFile, currentAppVersion).first

    internal fun readArchiveManifestWithCompatibility(
        archiveFile: File,
        currentAppVersion: String = "",
    ): Pair<BackupArchiveManifest, CompatibilityCheckResult> {
        ZipFile(archiveFile).use { zip ->
            val entry = zip.getEntry(ENTRY_MANIFEST)
                ?: throw IllegalArgumentException("Invalid archive: missing $ENTRY_MANIFEST")
            val json = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
            val decoded = AppJson.decodeFromString(BackupArchiveManifest.serializer(), json)
            val manifest = BackupCompatibility.migrateArchiveManifest(decoded)
            val compatCheck = BackupCompatibility.validateArchiveManifest(manifest, json, currentAppVersion)
            // Backfill counts for older unencrypted archives created before counts were recorded in manifest.json
            val resolved =
                if (needsUnencryptedCountBackfill(manifest)) {
                    backfillUnencryptedConfigCounts(zip, manifest)
                } else {
                    manifest
                }
            return resolved to compatCheck
        }
    }

    private fun needsUnencryptedCountBackfill(manifest: BackupArchiveManifest): Boolean {
        val hasZeroCounts =
            manifest.workflowsCount == 0 && manifest.credentialsCount == 0 && manifest.preconditionsCount == 0
        return manifest.includesConfig && !manifest.isEncrypted && hasZeroCounts
    }

    private fun backfillUnencryptedConfigCounts(
        zip: ZipFile,
        manifest: BackupArchiveManifest,
    ): BackupArchiveManifest {
        val cfgEntry = zip.getEntry(ENTRY_CONFIG_PLAIN) ?: return manifest
        val cfgJson = zip.getInputStream(cfgEntry).bufferedReader(Charsets.UTF_8).readText()
        val parsed = runCatching { BackupSerializer.parseImport(cfgJson) }.getOrNull() ?: return manifest
        return manifest.copy(
            workflowsCount = parsed.workflows.size,
            credentialsCount = parsed.credentials.size,
            preconditionsCount = parsed.preconditions.size,
        )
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
        restoreMiniApps: Boolean = true,
        selectedMiniAppIds: Set<String>? = null,
    ): ImportResult {
        val currentAppVersion = bridge.getAppVersion()
        val (manifest, manifestCompat) = readArchiveManifestWithCompatibility(archiveFile, currentAppVersion)
        val keys = deriveImportKeys(manifest, passphrase)
        var configCounts = ArchiveConfigCounts()
        var msgCount = 0
        var reactCount = 0
        var mediaCount = 0
        var restoredMiniAppCount = 0
        var restoredMiniAppItems: Map<String, Int> = emptyMap()
        val warnings = manifestCompat.warnings.toMutableList()
        warnings.addAll(keys.warnings)
        val collectedMiniAppSections = linkedMapOf<String, MiniAppBackupPayload>()

        try {
            ZipFile(archiveFile).use { zip ->
                val shouldRestoreAnyConfig =
                    (restoreConfig && (restoreWorkflows || restorePreconditions || restoreCredentials)) ||
                        (restoreMiniApps && manifest.includesConfig && manifest.miniAppIds.isEmpty())
                if (shouldRestoreAnyConfig && manifest.includesConfig) {
                    val effectiveRestoreCore = restoreConfig && (restoreWorkflows || restorePreconditions || restoreCredentials)
                    configCounts =
                        importConfigEntry(
                            zip = zip,
                            bridge = bridge,
                            configKey = keys.configKey,
                            strategy = strategy,
                            restoreWorkflows = effectiveRestoreCore && restoreWorkflows,
                            restorePreconditions = effectiveRestoreCore && restorePreconditions,
                            restoreCredentials = effectiveRestoreCore && restoreCredentials,
                            currentAppVersion = currentAppVersion,
                            outLegacyMiniAppSections = collectedMiniAppSections,
                        )
                    warnings.addAll(configCounts.warnings)
                }

                if (restoreMiniApps) {
                    val miniOutcome =
                        restoreMiniAppsFromArchive(
                            zip = zip,
                            bridge = bridge,
                            manifest = manifest,
                            configKey = keys.configKey,
                            strategy = strategy,
                            selectedMiniAppIds = selectedMiniAppIds,
                            legacySections = collectedMiniAppSections,
                        )
                    restoredMiniAppCount = miniOutcome.restoredAppsCount
                    restoredMiniAppItems = miniOutcome.restoredCountsByAppId.toMap()
                    warnings.addAll(miniOutcome.warnings)
                }

                if (restoreChats && manifest.includesChats) {
                    msgCount = importChatMessagesEntry(zip, bridge, keys.chatKey, strategy)
                    reactCount = importChatReactionsEntry(zip, bridge, keys.chatKey)
                }

                if (restoreMedia && manifest.includesMedia) {
                    mediaCount = importMediaEntries(zip, bridge, keys.chatKey, keys.mediaWrapKey)
                }
            }
        } finally {
            keys.clear()
        }

        return ImportResult(
            importedWorkflowsCount = configCounts.workflows,
            importedCredentialsCount = configCounts.credentials,
            importedPreconditionsCount = configCounts.preconditions,
            importedMessagesCount = msgCount,
            importedReactionsCount = reactCount,
            importedMediaCount = mediaCount,
            importedMiniAppSectionsCount = restoredMiniAppCount,
            importedMiniAppItemsByAppId = restoredMiniAppItems,
            message = "Archive restored successfully",
            warnings = warnings.distinct(),
            skippedPreconditionsCount = configCounts.skippedPreconditionsCount,
        )
    }

    private suspend fun restoreMiniAppsFromArchive(
        zip: ZipFile,
        bridge: BackupBridge,
        manifest: BackupArchiveManifest,
        configKey: ByteArray?,
        strategy: ImportConflictStrategy,
        selectedMiniAppIds: Set<String>?,
        legacySections: MutableMap<String, MiniAppBackupPayload>,
    ): BackupRestoreResult {
        // Modular per-app entries take precedence over any legacy embedded config.json sections.
        legacySections.putAll(readMiniAppEntries(zip, manifest, configKey, selectedMiniAppIds))
        val targetSections =
            if (selectedMiniAppIds != null) {
                legacySections.filterKeys { it in selectedMiniAppIds }
            } else {
                legacySections
            }
        return if (targetSections.isEmpty()) {
            BackupRestoreResult()
        } else {
            BackupChain.runRestore(
                BackupRestoreContext(
                    strategy = strategy,
                    restoreMiniApps = true,
                    selectedMiniAppIds = selectedMiniAppIds,
                    incomingSections = targetSections,
                    storageProvider = { bridge.getMiniAppStorage(it) },
                    isEnabledProvider = { bridge.isMiniAppEnabled(it) },
                ),
            )
        }
    }

    private fun readMiniAppEntries(
        zip: ZipFile,
        manifest: BackupArchiveManifest,
        configKey: ByteArray?,
        selectedMiniAppIds: Set<String>?,
    ): Map<String, MiniAppBackupPayload> {
        val ext = if (configKey != null) ".json.enc" else ".json"
        val candidateIds = manifest.miniAppIds
        return if (candidateIds.isNotEmpty()) {
            readIndexedMiniAppEntries(zip, candidateIds, ext, configKey, selectedMiniAppIds)
        } else {
            scanMiniAppEntries(zip, ext, configKey, selectedMiniAppIds)
        }
    }

    private fun readIndexedMiniAppEntries(
        zip: ZipFile,
        candidateIds: List<String>,
        ext: String,
        configKey: ByteArray?,
        selectedMiniAppIds: Set<String>?,
    ): Map<String, MiniAppBackupPayload> {
        val result = linkedMapOf<String, MiniAppBackupPayload>()
        candidateIds
            .filter { selectedMiniAppIds == null || it in selectedMiniAppIds }
            .forEach { appId ->
                val safeId = runCatching { requireSafeMiniAppEntryId(appId) }.getOrNull()
                val payload = safeId?.let { decodeMiniAppEntry(zip, "miniapps/$it$ext", configKey) }
                if (payload != null) {
                    result[appId] = payload
                }
            }
        return result
    }

    private fun scanMiniAppEntries(
        zip: ZipFile,
        ext: String,
        configKey: ByteArray?,
        selectedMiniAppIds: Set<String>?,
    ): Map<String, MiniAppBackupPayload> {
        val result = linkedMapOf<String, MiniAppBackupPayload>()
        zip.entries().asSequence()
            .map { it.name }
            .filter { isScannableMiniAppEntry(it, ext, selectedMiniAppIds) }
            .forEach { name ->
                val appId = name.removePrefix("miniapps/").removeSuffix(ext)
                decodeMiniAppEntry(zip, name, configKey)?.let { payload ->
                    result[appId] = payload
                }
            }
        return result
    }

    private fun isScannableMiniAppEntry(
        name: String,
        ext: String,
        selectedMiniAppIds: Set<String>?,
    ): Boolean {
        val matchesEnvelope = name.startsWith("miniapps/") && name.endsWith(ext) && !name.contains("..")
        val appId = name.removePrefix("miniapps/").removeSuffix(ext)
        val isSingleSegment = !appId.contains('/') && !appId.contains('\\')
        val isSafe = matchesEnvelope && isSingleSegment && runCatching { requireSafeMiniAppEntryId(appId) }.isSuccess
        return isSafe && (selectedMiniAppIds == null || appId in selectedMiniAppIds)
    }

    private fun decodeMiniAppEntry(
        zip: ZipFile,
        entryName: String,
        configKey: ByteArray?,
    ): MiniAppBackupPayload? {
        val plainBytes = readOptionallyDecryptedEntry(zip, entryName, configKey) ?: return null
        return runCatching {
            AppJson.decodeFromString(MiniAppBackupPayload.serializer(), String(plainBytes, Charsets.UTF_8))
        }.getOrNull()
    }

    private fun deriveImportKeys(
        manifest: BackupArchiveManifest,
        passphrase: CharSequence?,
    ): ArchiveKeys {
        val warnings = mutableListOf<String>()
        val brk: ByteArray? =
            if (manifest.isEncrypted) {
                val envJson = manifest.keyEnvelopeJson ?: error("Encrypted archive missing key envelope")
                val pass = passphrase?.takeIf { it.isNotBlank() }
                    ?: throw SecurityException("Passphrase or recovery key required")
                val envelope = AppJson.decodeFromString(BackupKeyEnvelope.serializer(), envJson)
                warnings.addAll(BackupCompatibility.validateKeyEnvelope(envelope, envJson).warnings)
                val recoverySlot = envelope.slots.firstOrNull { it.slotType == BackupEnvelopeCrypto.SLOT_TYPE_RECOVERY }
                    ?: throw SecurityException("No recovery slot found in archive")
                BackupEnvelopeCrypto.unwrapKeySlotWithPassphrase(recoverySlot, pass)
            } else {
                null
            }
        return ArchiveKeys(
            brk = brk,
            keyEnvelope = null,
            configKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_CONFIG) },
            chatKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_CHAT) },
            mediaIndexKey = null,
            mediaWrapKey = brk?.let { BackupEnvelopeCrypto.deriveSubkey(it, BackupEnvelopeCrypto.INFO_MEDIA_WRAP) },
            warnings = warnings,
        )
    }

    private fun readOptionallyDecryptedEntry(
        zip: ZipFile,
        entryName: String,
        key: ByteArray?,
    ): ByteArray? {
        val entry = zip.getEntry(entryName) ?: return null
        val raw =
            zip.getInputStream(entry).use { input ->
                val buffer = ByteArray(8192)
                val out = ByteArrayOutputStream()
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= MAX_ARCHIVE_ENTRY_BYTES) {
                        "Backup entry exceeds maximum allowed size: $entryName"
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        return if (key != null) {
            BackupEnvelopeCrypto.decryptBytesWithKey(raw, key, entryName.toByteArray())
        } else {
            raw
        }
    }

    private suspend fun importConfigEntry(
        zip: ZipFile,
        bridge: BackupBridge,
        configKey: ByteArray?,
        strategy: ImportConflictStrategy,
        restoreWorkflows: Boolean,
        restorePreconditions: Boolean,
        restoreCredentials: Boolean,
        currentAppVersion: String = "",
        outLegacyMiniAppSections: MutableMap<String, MiniAppBackupPayload> = linkedMapOf(),
    ): ArchiveConfigCounts {
        val entryName = if (configKey != null) ENTRY_CONFIG_ENC else ENTRY_CONFIG_PLAIN
        val plainBytes = readOptionallyDecryptedEntry(zip, entryName, configKey) ?: return ArchiveConfigCounts()
        val parsed = BackupSerializer.parseImport(String(plainBytes, Charsets.UTF_8), currentAppVersion)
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
        if (parsed.miniAppSections.isNotEmpty()) {
            outLegacyMiniAppSections.putAll(parsed.miniAppSections)
        }
        return ArchiveConfigCounts(
            workflows = resolved.workflows.size,
            credentials = resolved.credentials.size,
            preconditions = resolved.preconditions.size,
            warnings = parsed.warnings,
            skippedPreconditionsCount = parsed.skippedPreconditionsCount,
        )
    }

    private suspend fun importChatMessagesEntry(
        zip: ZipFile,
        bridge: BackupBridge,
        chatKey: ByteArray?,
        strategy: ImportConflictStrategy,
    ): Int {
        val msgEntryName = if (chatKey != null) ENTRY_MESSAGES_ENC else ENTRY_MESSAGES_PLAIN
        val gzBytes = readOptionallyDecryptedEntry(zip, msgEntryName, chatKey) ?: return 0
        val batch = ArrayList<ChatMessageEntity>(PAGE_SIZE)
        val overwrite = strategy == ImportConflictStrategy.OVERWRITE
        var msgCount = 0
        GZIPInputStream(ByteArrayInputStream(gzBytes)).bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines.filter { it.isNotBlank() }) {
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
        return msgCount
    }

    private suspend fun importChatReactionsEntry(
        zip: ZipFile,
        bridge: BackupBridge,
        chatKey: ByteArray?,
    ): Int {
        val reactEntryName = if (chatKey != null) ENTRY_REACTIONS_ENC else ENTRY_REACTIONS_PLAIN
        val gzBytes = readOptionallyDecryptedEntry(zip, reactEntryName, chatKey) ?: return 0
        val batch = ArrayList<ChatReactionEntity>(PAGE_SIZE)
        var reactCount = 0
        GZIPInputStream(ByteArrayInputStream(gzBytes)).bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines.filter { it.isNotBlank() }) {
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
        return reactCount
    }

    private suspend fun importMediaEntries(
        zip: ZipFile,
        bridge: BackupBridge,
        chatKey: ByteArray?,
        mediaWrapKey: ByteArray?,
    ): Int {
        val mediaManifestEntry = if (chatKey != null) ENTRY_MEDIA_MANIFEST_ENC else ENTRY_MEDIA_MANIFEST_PLAIN
        val plainBytes = readOptionallyDecryptedEntry(zip, mediaManifestEntry, chatKey) ?: return 0
        val items = AppJson.decodeFromString<List<BackupMediaItem>>(String(plainBytes, Charsets.UTF_8))
        var mediaCount = 0
        for (item in items) {
            if (!bridge.hasMediaFile(item.mediaId) && importSingleMediaEntry(zip, bridge, item, mediaWrapKey)) {
                mediaCount++
            }
        }
        return mediaCount
    }

    private suspend fun importSingleMediaEntry(
        zip: ZipFile,
        bridge: BackupBridge,
        item: BackupMediaItem,
        mediaWrapKey: ByteArray?,
    ): Boolean {
        val safeMediaId = item.mediaId.trim()
        val mediaEntry = resolveSafeMediaPath(safeMediaId, item.blindKey, mediaWrapKey)?.let { zip.getEntry(it) }
        if (mediaEntry == null) return false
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
        return try {
            val decryptedOk = decryptEntryToTempFile(zip, mediaEntry, tempPlain, fileDek)
            decryptedOk &&
                tempPlain.length() > 0L &&
                tempPlain.inputStream().use { plainIn -> bridge.importMediaFromStream(safeMediaId, plainIn) }.success
        } finally {
            fileDek?.fill(0)
            tempPlain.delete()
        }
    }

    private fun resolveSafeMediaPath(
        safeMediaId: String,
        blindKey: String,
        mediaWrapKey: ByteArray?,
    ): String? {
        if (!SAFE_MEDIA_ID_REGEX.matches(safeMediaId)) return null
        return if (mediaWrapKey != null) {
            val safeBlind = blindKey.trim()
            if (SAFE_BLIND_KEY_REGEX.matches(safeBlind)) "media/$safeBlind.enc" else null
        } else {
            "media/$safeMediaId.bin"
        }
    }

    private fun decryptEntryToTempFile(
        zip: ZipFile,
        mediaEntry: ZipEntry,
        tempPlain: File,
        fileDek: ByteArray?,
    ): Boolean =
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
