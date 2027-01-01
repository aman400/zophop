package dev.zophop.desktop

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.MiniAppStorageRepository
import dev.zophop.desktop.appointments.DesktopMiniAppStorageAdapter
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.miniapp.MiniAppBackupPolicy
import dev.zophop.plugin.api.miniapp.MiniAppConflictStrategy
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.util.Base64
import java.util.Locale
import java.util.UUID

internal suspend fun fetchDesktopCloudSnapshotManifest(
    client: DesktopCloudBackupClient,
    serverUrl: String,
    sessionToken: String,
    brk: ByteArray,
    snap: DesktopSnapshotRecord,
): DesktopCloudSnapshotManifest? {
    val chatKey = DesktopCloudBackupCrypto.deriveSubkey(brk, DesktopCloudBackupCrypto.INFO_CHAT)
    return try {
        val target =
            if (snap.manifestObjectKey.isNotBlank()) {
                client.presignGet(serverUrl, sessionToken, listOf(snap.manifestObjectKey)).downloadUrls.firstOrNull()
            } else {
                null
            } ?: return null
        val raw = client.downloadBytes(serverUrl, sessionToken, target)
        val plain = DesktopCloudBackupCrypto.decryptBytes(chatKey, raw).toString(Charsets.UTF_8)
        AppJson.decodeFromString(DesktopCloudSnapshotManifest.serializer(), plain)
    } finally {
        chatKey.fill(0)
    }
}

internal fun isSafeDesktopMiniAppObjectKey(objKey: String): Boolean {
    val clean = objKey.trim()
    return clean.startsWith("miniapps/") &&
        clean.endsWith(".enc") &&
        !clean.contains("..") &&
        !clean.contains('\u0000') &&
        clean.removePrefix("miniapps/").indexOf('/') < 0
}

internal suspend fun restoreDesktopCloudSnapshot(
    container: DesktopAppContainer,
    client: DesktopCloudBackupClient,
    serverUrl: String,
    sessionToken: String,
    brk: ByteArray,
    snap: DesktopSnapshotRecord,
    selectedMiniAppIds: Set<String>? = null,
): String {
    val configKey = DesktopCloudBackupCrypto.deriveSubkey(brk, DesktopCloudBackupCrypto.INFO_CONFIG)
    val chatKey = DesktopCloudBackupCrypto.deriveSubkey(brk, DesktopCloudBackupCrypto.INFO_CHAT)
    try {
        val manifestTargets =
            if (snap.manifestObjectKey.isNotBlank()) {
                client.presignGet(serverUrl, sessionToken, listOf(snap.manifestObjectKey)).downloadUrls
            } else {
                emptyList()
            }
        val manifestV2 =
            manifestTargets.firstOrNull()?.let { target ->
                val raw = client.downloadBytes(serverUrl, sessionToken, target)
                val plain = DesktopCloudBackupCrypto.decryptBytes(chatKey, raw).toString(Charsets.UTF_8)
                AppJson.decodeFromString(DesktopCloudSnapshotManifest.serializer(), plain)
            }
        if (manifestV2 != null) {
            validateDesktopCloudVersions(
                schemaVersion = manifestV2.schemaVersion,
                aadVersion = manifestV2.aadVersion,
                minAppVersion = manifestV2.minAppVersion,
            )
            var restoredMsgs = 0
            var restoredWfs = 0
            var restoredCreds = 0
            var restoredMiniApps = 0
            val miniAppWarnings = mutableListOf<String>()
            val incomingMiniApps = linkedMapOf<String, DesktopMiniAppBackupPayload>()
            if (manifestV2.configObjectKey.isNotBlank()) {
                val cfgTarget = client.presignGet(serverUrl, sessionToken, listOf(manifestV2.configObjectKey)).downloadUrls.firstOrNull()
                if (cfgTarget != null) {
                    val cfgPlain = DesktopCloudBackupCrypto.decryptBytes(configKey, client.downloadBytes(serverUrl, sessionToken, cfgTarget)).toString(Charsets.UTF_8)
                    val bundle = AppJson.decodeFromString(DesktopBackupConfigBundle.serializer(), cfgPlain)
                    validateDesktopBundleVersion(bundle.version, minAppVersion = bundle.minAppVersion)
                    bundle.workflows.forEach { container.workflowRepository.saveWorkflow(it) }
                    bundle.credentials.forEach { container.credentialRepository.saveCredential(it) }
                    bundle.preconditions.forEach { container.preconditionRepository.savePrecondition(it) }
                    incomingMiniApps.putAll(bundle.miniAppSections)
                    restoredWfs = bundle.workflows.size
                    restoredCreds = bundle.credentials.size
                }
            }
            if (manifestV2.miniAppObjectKeys.isNotEmpty()) {
                val targetEntries =
                    (if (selectedMiniAppIds != null) {
                        manifestV2.miniAppObjectKeys.filterKeys { it in selectedMiniAppIds }
                    } else {
                        manifestV2.miniAppObjectKeys
                    }).filterValues { objKey ->
                        val ok = isSafeDesktopMiniAppObjectKey(objKey)
                        if (!ok) {
                            miniAppWarnings += "Skipped invalid mini-app object key in snapshot manifest"
                        }
                        ok
                    }
                val targets =
                    if (targetEntries.isNotEmpty()) {
                        client.presignGet(serverUrl, sessionToken, targetEntries.values.toList())
                            .downloadUrls
                            .associateBy { it.key }
                    } else {
                        emptyMap()
                    }
                targetEntries.forEach { (appId, objKey) ->
                    val target = targets[objKey] ?: return@forEach
                    val raw = client.downloadBytes(serverUrl, sessionToken, target)
                    val plain = DesktopCloudBackupCrypto.decryptBytes(configKey, raw).toString(Charsets.UTF_8)
                    val payload =
                        runCatching { AppJson.decodeFromString(DesktopMiniAppBackupPayload.serializer(), plain) }.getOrNull()
                            ?: return@forEach
                    incomingMiniApps[appId] = payload
                }
            }
            val filteredIncomingMiniApps =
                if (selectedMiniAppIds != null) {
                    incomingMiniApps.filterKeys { it in selectedMiniAppIds }
                } else {
                    incomingMiniApps
                }
            if (filteredIncomingMiniApps.isNotEmpty()) {
                val storageRepo = MiniAppStorageRepository(container.database.miniAppStorageDao())
                filteredIncomingMiniApps.forEach { (appId, payload) ->
                    val interceptor = MiniAppRegistry.getBackupInterceptor(appId)
                    if (interceptor == null) {
                        miniAppWarnings += "Skipped ${payload.displayName.ifBlank { appId }} (app not installed)"
                        return@forEach
                    }
                    runCatching {
                        val storage = DesktopMiniAppStorageAdapter(appId = appId, repository = storageRepo)
                        val res =
                            interceptor.importSection(
                                storage = storage,
                                payloadJson = payload.payloadJson,
                                schemaVersion = payload.schemaVersion,
                                strategy = MiniAppConflictStrategy.SKIP_EXISTING,
                            )
                        interceptor.onAfterRestore()
                        miniAppWarnings += res.warnings
                        restoredMiniApps++
                        if (!MiniAppRegistry.isEnabled(appId)) {
                            miniAppWarnings += "Restored ${interceptor.displayName} (currently disabled)"
                        }
                    }.onFailure { err ->
                        miniAppWarnings += "Failed to restore ${interceptor.displayName}: ${err.message}"
                    }
                }
            }
            val msgKeys =
                manifestV2.chatMessageChunkKeys.ifEmpty {
                    listOfNotNull(manifestV2.messagesObjectKey.takeIf { it.isNotBlank() })
                }
            if (msgKeys.isNotEmpty()) {
                val msgTargets = client.presignGet(serverUrl, sessionToken, msgKeys).downloadUrls
                val entities = mutableListOf<ChatMessageEntity>()
                msgTargets.forEach { t ->
                    val gz = DesktopCloudBackupCrypto.decryptBytes(chatKey, client.downloadBytes(serverUrl, sessionToken, t))
                    val text = DesktopCloudBackupCrypto.gunzipBytes(gz).toString(Charsets.UTF_8)
                    text.lineSequence().filter { it.isNotBlank() }.forEach { line ->
                        entities += AppJson.decodeFromString(DesktopChatMessageDto.serializer(), line).toEntity()
                    }
                }
                if (entities.isNotEmpty()) {
                    container.chatRepository.saveMessagesIfAbsent(entities)
                    restoredMsgs = entities.size
                }
            }
            val reactKeys =
                manifestV2.chatReactionChunkKeys.ifEmpty {
                    listOfNotNull(manifestV2.reactionsObjectKey.takeIf { it.isNotBlank() })
                }
            if (reactKeys.isNotEmpty()) {
                val reactTargets = client.presignGet(serverUrl, sessionToken, reactKeys).downloadUrls
                val reacts = mutableListOf<ChatReactionEntity>()
                reactTargets.forEach { t ->
                    val gz = DesktopCloudBackupCrypto.decryptBytes(chatKey, client.downloadBytes(serverUrl, sessionToken, t))
                    val text = DesktopCloudBackupCrypto.gunzipBytes(gz).toString(Charsets.UTF_8)
                    text.lineSequence().filter { it.isNotBlank() }.forEach { line ->
                        reacts += AppJson.decodeFromString(DesktopChatReactionDto.serializer(), line).toEntity()
                    }
                }
                if (reacts.isNotEmpty()) {
                    container.chatRepository.upsertReactionsIfNewer(reacts)
                }
            }
            val baseMsg =
                buildString {
                    append("Restored $restoredMsgs messages, $restoredWfs workflows & $restoredCreds credentials")
                    if (restoredMiniApps > 0) append(", $restoredMiniApps mini app(s)")
                    if (miniAppWarnings.isNotEmpty()) append(" (${miniAppWarnings.joinToString("; ")})")
                }
            return baseMsg
        }

        // Legacy Desktop v1 fallback
        val targetKey = snap.objectKeys.firstOrNull { it.startsWith("chats/") } ?: snap.manifestObjectKey
        val dl = client.presignGet(serverUrl, sessionToken, listOf(targetKey)).downloadUrls.first()
        val rawEnc = client.downloadBytes(serverUrl, sessionToken, dl)
        val plain = DesktopCloudBackupCrypto.decryptBytes(brk, rawEnc).toString(Charsets.UTF_8)
        val payload = AppJson.decodeFromString(DesktopBackupPayload.serializer(), plain)
        container.chatRepository.saveMessagesIfAbsent(payload.messages.map { it.toEntity() })
        container.chatRepository.upsertReactionsIfNewer(payload.reactions.map { it.toEntity() })
        payload.workflows.forEach { container.workflowRepository.saveWorkflow(it) }
        payload.preconditions.forEach { container.preconditionRepository.savePrecondition(it) }
        return "Restored ${payload.messages.size} messages & ${payload.workflows.size} workflows"
    } finally {
        configKey.fill(0)
        chatKey.fill(0)
    }
}

internal suspend fun performDesktopCloudBackup(
    container: DesktopAppContainer,
    client: DesktopCloudBackupClient =
        DesktopCloudBackupClient(
            allowInsecurePrivateHttp = { container.settingsRepository.getSettings().allowInsecureHttp },
        ),
): String {
    val prefs = container.settingsStorage
    val serverUrl = prefs.getString(DesktopCloudBackupPrefs.KEY_SERVER_URL).trim()
    val sessionToken = DesktopCloudBackupPrefs.getSecret(prefs, DesktopCloudBackupPrefs.KEY_SESSION_TOKEN).trim()
    val brkB64 = DesktopCloudBackupPrefs.getSecret(prefs, DesktopCloudBackupPrefs.KEY_BRK_B64).trim()
    require(serverUrl.isNotBlank() && sessionToken.isNotBlank() && brkB64.isNotBlank()) {
        "Desktop cloud backup is not configured or unlocked"
    }
    val brk = Base64.getDecoder().decode(brkB64)
    val configKey = DesktopCloudBackupCrypto.deriveSubkey(brk, DesktopCloudBackupCrypto.INFO_CONFIG)
    val chatKey = DesktopCloudBackupCrypto.deriveSubkey(brk, DesktopCloudBackupCrypto.INFO_CHAT)
    val mediaIndexKey = DesktopCloudBackupCrypto.deriveSubkey(brk, DesktopCloudBackupCrypto.INFO_MEDIA_INDEX)
    try {
        val msgs = mutableListOf<ChatMessageEntity>()
        var afterTs = Long.MIN_VALUE
        var afterId = ""
        while (true) {
            val page = container.chatRepository.getMessagesPageAfter(afterTs, afterId, 500)
            if (page.isEmpty()) break
            msgs += page
            val last = page.last()
            afterTs = last.timestamp
            afterId = last.id
            if (page.size < 500) break
        }
        val reacts = container.chatRepository.getReactionsUpdatedSince(0L)
        val wfs = container.workflowRepository.getAllWorkflowsFlow().first()
        val creds = container.credentialRepository.getAllCredentials()
        val pcs = container.preconditionRepository.getAllPreconditionsFlow().first()

        val snapshotId = UUID.randomUUID().toString().replace("-", "").take(16)
        val stagedBlobs = linkedMapOf<String, ByteArray>()
        val commitObjects = mutableListOf<DesktopCommitObjectInput>()

        // 1. Config bundle (Android-compatible BackupBundle JSON, encrypted with configKey)
        val cfgJson =
            AppJson.encodeToString(
                DesktopBackupConfigBundle(
                    exportedAt = System.currentTimeMillis(),
                    workflows = wfs,
                    credentials = creds,
                    preconditions = pcs,
                    appVersion = DESKTOP_APP_VERSION,
                ),
            )
        val cfgCanonical = cfgJson.replace(Regex("\"exportedAt\"\\s*:\\s*\\d+"), "\"exportedAt\":0").toByteArray(Charsets.UTF_8)
        val cfgBlind = DesktopCloudBackupCrypto.computeBlindMediaKey(mediaIndexKey, DesktopCloudBackupCrypto.sha256Hex(cfgCanonical))
        val configObjKey = "config/$cfgBlind.enc"

        var lastModifiedMs = 0L
        msgs.forEach { m ->
            if (m.editedAt > lastModifiedMs) lastModifiedMs = m.editedAt
            if (m.deletedAt > lastModifiedMs) lastModifiedMs = m.deletedAt
        }
        var lastReactMs = 0L
        reacts.forEach { r ->
            if (r.updatedAt > lastReactMs) lastReactMs = r.updatedAt
        }
        val latestMsgTs = msgs.lastOrNull()?.timestamp ?: Long.MIN_VALUE
        val latestMsgId = msgs.lastOrNull()?.id.orEmpty()

        // Never commit a 0-byte diff snapshot when nothing changed since the latest backup (or on an empty install).
        val previousManifest =
            withContext(Dispatchers.IO) {
                runCatching {
                    val latestSnap =
                        client.listSnapshotsPage(serverUrl, sessionToken, page = 1, pageSize = 1).snapshots.firstOrNull()
                    if (latestSnap != null && latestSnap.manifestObjectKey.isNotBlank()) {
                        val target =
                            client.presignGet(serverUrl, sessionToken, listOf(latestSnap.manifestObjectKey)).downloadUrls.firstOrNull()
                        target?.let {
                            val raw = client.downloadBytes(serverUrl, sessionToken, it)
                            val plain = DesktopCloudBackupCrypto.decryptBytes(chatKey, raw).toString(Charsets.UTF_8)
                            AppJson.decodeFromString(DesktopCloudSnapshotManifest.serializer(), plain)
                        }
                    } else {
                        null
                    }
                }.getOrNull()
            }
        // 1b. Modular per-app mini-app backup objects (encrypted with configKey, content-addressed)
        val storageRepo = MiniAppStorageRepository(container.database.miniAppStorageDao())
        val miniAppPayloads = linkedMapOf<String, ByteArray>()
        val miniAppObjectKeys = linkedMapOf<String, String>()
        MiniAppRegistry.getAllBackupInterceptors().forEach { interceptor ->
            if (interceptor.policy != MiniAppBackupPolicy.INCLUDED_BY_DEFAULT) return@forEach
            if (!MiniAppRegistry.isEnabled(interceptor.appId)) return@forEach
            runCatching {
                val storage = DesktopMiniAppStorageAdapter(appId = interceptor.appId, repository = storageRepo)
                val exported = interceptor.exportSection(storage) ?: return@forEach
                if (exported.payloadJson.isBlank()) return@forEach
                val payload =
                    DesktopMiniAppBackupPayload(
                        schemaVersion = exported.schemaVersion,
                        payloadJson = exported.payloadJson,
                        itemCount = exported.itemCount.coerceAtLeast(0),
                        displayName = interceptor.displayName,
                    )
                val plainBytes = AppJson.encodeToString(DesktopMiniAppBackupPayload.serializer(), payload).toByteArray(Charsets.UTF_8)
                val blind = DesktopCloudBackupCrypto.computeBlindMediaKey(mediaIndexKey, DesktopCloudBackupCrypto.sha256Hex(plainBytes))
                val objKey = "miniapps/$blind.enc"
                miniAppObjectKeys[interceptor.appId] = objKey
                miniAppPayloads[objKey] = plainBytes
            }
        }

        val isEmptyFirstBackup =
            previousManifest == null &&
                msgs.isEmpty() &&
                reacts.isEmpty() &&
                wfs.isEmpty() &&
                creds.isEmpty() &&
                pcs.isEmpty() &&
                miniAppObjectKeys.isEmpty()
        val isUnchanged =
            previousManifest != null &&
                previousManifest.configObjectKey == configObjKey &&
                previousManifest.miniAppObjectKeys == miniAppObjectKeys &&
                previousManifest.lastMessageTimestamp == latestMsgTs &&
                previousManifest.lastMessageId == latestMsgId &&
                previousManifest.lastModifiedAtMs == lastModifiedMs &&
                previousManifest.messagesCount == msgs.size &&
                previousManifest.lastReactionUpdatedAtMs == lastReactMs &&
                previousManifest.reactionsCount == reacts.size
        if (isUnchanged || isEmptyFirstBackup) {
            return "No changes since last backup"
        }

        val encConfig = DesktopCloudBackupCrypto.encryptBytes(configKey, cfgJson.toByteArray(Charsets.UTF_8))
        stagedBlobs[configObjKey] = encConfig
        commitObjects += DesktopCommitObjectInput(configObjKey, "config", encConfig.size.toLong())

        miniAppPayloads.forEach { (objKey, plainBytes) ->
            val encMini = DesktopCloudBackupCrypto.encryptBytes(configKey, plainBytes)
            stagedBlobs[objKey] = encMini
            commitObjects += DesktopCommitObjectInput(objKey, "miniapp", encMini.size.toLong())
        }

        // 2. Chat messages JSONL.gz (Android-compatible v2 chunk, encrypted with chatKey)
        val msgChunkKeys = mutableListOf<String>()
        var chatBytes = 0L
        if (msgs.isNotEmpty()) {
            val sb = StringBuilder()
            msgs.forEach { m ->
                sb.append(AppJson.encodeToString(DesktopChatMessageDto.serializer(), m.toDto())).append('\n')
            }
            val gzMsgs = DesktopCloudBackupCrypto.gzipBytes(sb.toString().toByteArray(Charsets.UTF_8))
            val encMsgs = DesktopCloudBackupCrypto.encryptBytes(chatKey, gzMsgs)
            val deltaKey = "chats/delta-$snapshotId.jsonl.gz.enc"
            stagedBlobs[deltaKey] = encMsgs
            msgChunkKeys += deltaKey
            chatBytes += encMsgs.size.toLong()
            commitObjects += DesktopCommitObjectInput(deltaKey, "chats", encMsgs.size.toLong())
        }

        // 3. Chat reactions JSONL.gz (Android-compatible v2 chunk, encrypted with chatKey)
        val reactChunkKeys = mutableListOf<String>()
        if (reacts.isNotEmpty()) {
            val sb = StringBuilder()
            reacts.forEach { r ->
                sb.append(AppJson.encodeToString(DesktopChatReactionDto.serializer(), r.toDto())).append('\n')
            }
            val gzReacts = DesktopCloudBackupCrypto.gzipBytes(sb.toString().toByteArray(Charsets.UTF_8))
            val encReacts = DesktopCloudBackupCrypto.encryptBytes(chatKey, gzReacts)
            val rDeltaKey = "chats/rdelta-$snapshotId.jsonl.gz.enc"
            stagedBlobs[rDeltaKey] = encReacts
            reactChunkKeys += rDeltaKey
            chatBytes += encReacts.size.toLong()
            commitObjects += DesktopCommitObjectInput(rDeltaKey, "chats", encReacts.size.toLong())
        }

        // 4. Snapshot manifest (Android-compatible CloudSnapshotManifest, encrypted with chatKey)
        val manifestKey = "snapshots/$snapshotId/manifest.json.enc"
        val manifest =
            DesktopCloudSnapshotManifest(
                snapshotId = snapshotId,
                createdAt = System.currentTimeMillis(),
                includesConfig = true,
                includesChats = true,
                includesMedia = false,
                configObjectKey = configObjKey,
                chatMessageChunkKeys = msgChunkKeys,
                chatReactionChunkKeys = reactChunkKeys,
                lastMessageTimestamp = latestMsgTs,
                lastMessageId = latestMsgId,
                lastModifiedAtMs = lastModifiedMs,
                lastReactionUpdatedAtMs = lastReactMs,
                workflowsCount = wfs.size,
                credentialsCount = creds.size,
                preconditionsCount = pcs.size,
                messagesCount = msgs.size,
                reactionsCount = reacts.size,
                mediaCount = 0,
                aadVersion = DESKTOP_MAX_SUPPORTED_CLOUD_AAD_VERSION,
                schemaVersion = DESKTOP_MAX_SUPPORTED_CLOUD_SCHEMA_VERSION,
                appVersion = DESKTOP_APP_VERSION,
                includesMiniApps = miniAppObjectKeys.isNotEmpty(),
                miniAppCount = miniAppObjectKeys.size,
                miniAppIds = miniAppObjectKeys.keys.toList(),
                miniAppObjectKeys = miniAppObjectKeys,
            )
        val encManifest =
            DesktopCloudBackupCrypto.encryptBytes(
                chatKey,
                AppJson.encodeToString(DesktopCloudSnapshotManifest.serializer(), manifest).toByteArray(Charsets.UTF_8),
            )
        stagedBlobs[manifestKey] = encManifest
        commitObjects += DesktopCommitObjectInput(manifestKey, "manifest", encManifest.size.toLong())

        val totalUploadedBytes = stagedBlobs.values.sumOf { it.size.toLong() }
        withContext(Dispatchers.IO) {
            val presign =
                client.presignPut(
                    serverUrl,
                    sessionToken,
                    stagedBlobs.map { (k, v) -> DesktopPresignPutItem(k, v.size.toLong()) },
                )
            val existing = presign.existingKeys.toSet()
            presign.uploadUrls.forEach { t ->
                if (t.key !in existing) {
                    val data = stagedBlobs[t.key] ?: return@forEach
                    client.uploadBytes(serverUrl, sessionToken, t, data)
                }
            }
            client.commitSnapshotObjects(
                serverUrl = serverUrl,
                sessionToken = sessionToken,
                kind = "full",
                manifestKey = manifestKey,
                objects = commitObjects,
                chatBytes = chatBytes,
                mediaBytes = 0L,
                messageCount = msgs.size,
                mediaCount = 0,
                workflowsCount = wfs.size,
                credentialsCount = creds.size,
                preconditionsCount = pcs.size,
            )
        }
        prefs.putString(DesktopCloudBackupPrefs.KEY_LAST_SYNC_MS, System.currentTimeMillis().toString())
        prefs.putString(DesktopCloudBackupPrefs.KEY_LAST_SYNC_BYTES, totalUploadedBytes.toString())
        prefs.putString(DesktopCloudBackupPrefs.KEY_LAST_SYNC_MESSAGES, msgs.size.toString())
        prefs.putString(DesktopCloudBackupPrefs.KEY_LAST_SYNC_WORKFLOWS, wfs.size.toString())
        return "Backed up ${msgs.size} messages, ${wfs.size} workflows & ${creds.size} credentials"
    } finally {
        brk.fill(0)
        configKey.fill(0)
        chatKey.fill(0)
        mediaIndexKey.fill(0)
    }
}

object DesktopCloudBackupScheduler {
    private const val CHECK_INTERVAL_MS = 15L * 60_000L
    private const val DAY_MS = 86_400_000L
    private const val WEEK_MS = 7L * DAY_MS

    @Volatile
    private var runningJob: kotlinx.coroutines.Job? = null

    @Synchronized
    fun start(container: DesktopAppContainer) {
        if (runningJob?.isActive == true) return
        runningJob =
            container.scope.launch(Dispatchers.IO) {
                val client =
                    DesktopCloudBackupClient(
                        allowInsecurePrivateHttp = { container.settingsRepository.getSettings().allowInsecureHttp },
                    )
                while (true) {
                    try {
                        val prefs = container.settingsStorage
                        val schedule = prefs.getString(DesktopCloudBackupPrefs.KEY_SCHEDULE, "off").lowercase(Locale.ROOT)
                        val intervalMs =
                            when (schedule) {
                                "daily" -> DAY_MS
                                "weekly" -> WEEK_MS
                                else -> 0L
                            }
                        val hasCreds =
                            prefs.getString(DesktopCloudBackupPrefs.KEY_SERVER_URL).isNotBlank() &&
                                DesktopCloudBackupPrefs.getSecret(prefs, DesktopCloudBackupPrefs.KEY_SESSION_TOKEN).isNotBlank() &&
                                DesktopCloudBackupPrefs.getSecret(prefs, DesktopCloudBackupPrefs.KEY_BRK_B64).isNotBlank()
                        if (intervalMs > 0L && hasCreds) {
                            val lastSyncMs = prefs.getString(DesktopCloudBackupPrefs.KEY_LAST_SYNC_MS).toLongOrNull() ?: 0L
                            if (System.currentTimeMillis() - lastSyncMs >= intervalMs) {
                                val msg = performDesktopCloudBackup(container, client)
                                println("[DesktopCloudBackupScheduler] $msg")
                            }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (err: Throwable) {
                        println("[DesktopCloudBackupScheduler] Automated backup failed: ${err.message}")
                    }
                    kotlinx.coroutines.delay(CHECK_INTERVAL_MS)
                }
            }
    }
}
