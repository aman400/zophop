package dev.zophop.feature.backup

import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Default implementation of [BackupService] backed by [BackupBridge], [BackupSerializer],
 * and [BackupArchiveCodec].
 */
class DefaultBackupService(
    private val bridge: BackupBridge,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BackupService {
    @Inject
    constructor(bridge: BackupBridge) : this(bridge = bridge, dispatcher = Dispatchers.IO)

    override suspend fun getAvailableCounts(): BackupCounts = withContext(dispatcher) {
        val messagesCount = bridge.getChatMessagesCount()
        val reactionsCount = bridge.getChatReactionsCount()
        var mediaCount = 0
        var estimatedMediaBytes = 0L
        if (messagesCount > 0) {
            val seenMedia = HashSet<String>()
            var afterTs = Long.MIN_VALUE
            var afterId = ""
            while (true) {
                val page = bridge.getChatMessagesPageAfter(afterTs, afterId, 500)
                if (page.isEmpty()) break
                for (msg in page) {
                    if (msg.isDeleted || msg.payloadJson.isBlank()) continue
                    val payload = ChatRichContentCodec.parsePayload(msg.payloadJson) ?: continue
                    val mediaId = payload.mediaId.trim()
                    if (mediaId.isNotBlank() && seenMedia.add(mediaId) && bridge.hasMediaFile(mediaId)) {
                        mediaCount++
                        estimatedMediaBytes += bridge.getMediaFileSizeBytes(mediaId)
                    }
                }
                val last = page.last()
                afterTs = last.timestamp
                afterId = last.id
                if (page.size < 500) break
            }
        }
        val miniApps =
            BackupChain.collectAvailableMiniApps(
                storageProvider = { bridge.getMiniAppStorage(it) },
                isEnabledProvider = { bridge.isMiniAppEnabled(it) },
            )
        BackupCounts(
            workflowsCount = bridge.getWorkflows().size,
            credentialsCount = bridge.getCredentials().size,
            preconditionsCount = bridge.getPreconditions().size,
            messagesCount = messagesCount,
            reactionsCount = reactionsCount,
            mediaCount = mediaCount,
            estimatedMediaBytes = estimatedMediaBytes,
            miniApps = miniApps,
            miniAppItemsCount = miniApps.sumOf { it.itemCount },
        )
    }

    override suspend fun getAvailableMiniApps(): List<MiniAppBackupInfo> = withContext(dispatcher) {
        BackupChain.collectAvailableMiniApps(
            storageProvider = { bridge.getMiniAppStorage(it) },
            isEnabledProvider = { bridge.isMiniAppEnabled(it) },
        )
    }

    override suspend fun getAvailableWorkflows(): List<Workflow> = withContext(dispatcher) {
        bridge.getWorkflows()
    }

    override suspend fun getAvailableCredentials(): List<Credential> = withContext(dispatcher) {
        bridge.getCredentials()
    }

    override suspend fun getAvailablePreconditions(): List<PreconditionEntity> = withContext(dispatcher) {
        bridge.getPreconditions()
    }

    override fun isBiometricLockEnabled(): Boolean = bridge.isBiometricLockEnabled()

    override suspend fun exportBackup(options: ExportOptions): String = withContext(dispatcher) {
        val allWorkflows = bridge.getWorkflows()
        val allCredentials = bridge.getCredentials()
        val allPreconditions = bridge.getPreconditions()

        val workflows = if (!options.includeWorkflows) {
            emptyList()
        } else if (options.selectedWorkflowIds != null) {
            allWorkflows.filter { it.id in options.selectedWorkflowIds }
        } else {
            allWorkflows
        }

        val relatedDeps = if (options.autoIncludeDependencies && workflows.isNotEmpty()) {
            BackupDependencyResolver.resolveWorkflowDependencies(
                selectedWorkflowIds = workflows.map { it.id }.toSet(),
                availableWorkflows = workflows,
                availablePreconditions = allPreconditions,
            )
        } else {
            WorkflowDependencies(preconditionIds = emptySet(), credentialIds = emptySet())
        }

        val preconditions = if (!options.includePreconditions) {
            if (options.autoIncludeDependencies) {
                allPreconditions.filter { it.id in relatedDeps.preconditionIds }
            } else {
                emptyList()
            }
        } else if (options.selectedPreconditionIds != null) {
            allPreconditions.filter {
                it.id in options.selectedPreconditionIds ||
                    (options.autoIncludeDependencies && it.id in relatedDeps.preconditionIds)
            }
        } else {
            allPreconditions
        }

        val preconditionCredIds = if (options.autoIncludeDependencies && preconditions.isNotEmpty()) {
            BackupDependencyResolver.findRelatedCredentialIdsForPreconditions(preconditions)
        } else {
            emptySet()
        }
        val effectiveRelatedCredIds = relatedDeps.credentialIds + preconditionCredIds

        val credentials = if (!options.includeCredentials) {
            if (options.autoIncludeDependencies) {
                allCredentials.filter { it.id in effectiveRelatedCredIds }
            } else {
                emptyList()
            }
        } else if (options.selectedCredentialIds != null) {
            allCredentials.filter {
                it.id in options.selectedCredentialIds ||
                    (options.autoIncludeDependencies && it.id in effectiveRelatedCredIds)
            }
        } else {
            allCredentials
        }

        val password = if (options.encryptSecrets && !options.password.isNullOrBlank()) options.password else null
        val miniAppSections =
            if (options.includeMiniApps) {
                BackupChain.runExport(
                    BackupExportContext(
                        isEncrypted = password != null,
                        includeMiniApps = true,
                        selectedMiniAppIds = options.selectedMiniAppIds,
                        storageProvider = { bridge.getMiniAppStorage(it) },
                        isEnabledProvider = { bridge.isMiniAppEnabled(it) },
                        allowOptInEncryptedUnencrypted = options.allowOptInEncryptedUnencrypted,
                    ),
                ).miniAppSections
            } else {
                emptyMap()
            }

        BackupSerializer.createBackupJson(
            workflows = workflows,
            credentials = credentials,
            preconditions = preconditions,
            miniAppSections = miniAppSections,
            password = password,
            decryptLocalStorageValue = { bridge.decryptLocalStorageValue(it) },
            includePrivateKeys = options.includePrivateKeys,
            appVersion = options.appVersion.ifBlank { bridge.getAppVersion() },
        )
    }

    override suspend fun exportArchive(
        options: ExportOptions,
        outFile: File,
    ): BackupArchiveManifest = withContext(dispatcher) {
        val effectiveOptions =
            if (options.appVersion.isBlank()) {
                options.copy(appVersion = bridge.getAppVersion())
            } else {
                options
            }
        val includesCoreConfig =
            effectiveOptions.includeWorkflows ||
                effectiveOptions.includeCredentials ||
                effectiveOptions.includePreconditions
        val configJson =
            if (includesCoreConfig) {
                // Inside an encrypted .zophopbackup archive, the archive's BRK envelope already encrypts config.json.enc,
                // so P2P identity private keys are preserved while unencrypted exports keep local-only filtering.
                // Mini-app payloads are written as modular per-app entries by BackupArchiveCodec.
                exportBackup(
                    effectiveOptions.copy(
                        includeMiniApps = false,
                        encryptSecrets = false,
                        password = null,
                        includePrivateKeys = true,
                    ),
                )
            } else {
                null
            }
        BackupArchiveCodec.exportArchiveToFile(
            bridge = bridge,
            options = effectiveOptions,
            outFile = outFile,
            configJson = configJson,
        )
    }

    override suspend fun inspectArchive(archiveFile: File): BackupArchiveManifest = withContext(dispatcher) {
        BackupArchiveCodec.readArchiveManifest(archiveFile, bridge.getAppVersion())
    }

    override suspend fun importArchive(
        archiveFile: File,
        passphrase: CharSequence?,
        strategy: ImportConflictStrategy,
        restoreConfig: Boolean,
        restoreChats: Boolean,
        restoreMedia: Boolean,
        restoreWorkflows: Boolean,
        restorePreconditions: Boolean,
        restoreCredentials: Boolean,
        restoreMiniApps: Boolean,
        selectedMiniAppIds: Set<String>?,
    ): ImportResult = withContext(dispatcher) {
        BackupArchiveCodec.importArchiveFromFile(
            bridge = bridge,
            archiveFile = archiveFile,
            passphrase = passphrase,
            strategy = strategy,
            restoreConfig = restoreConfig,
            restoreChats = restoreChats,
            restoreMedia = restoreMedia,
            restoreWorkflows = restoreWorkflows,
            restorePreconditions = restorePreconditions,
            restoreCredentials = restoreCredentials,
            restoreMiniApps = restoreMiniApps,
            selectedMiniAppIds = selectedMiniAppIds,
        )
    }

    override suspend fun parseImport(jsonText: String): ParsedBackupData = withContext(dispatcher) {
        val parsed = BackupSerializer.parseImport(jsonText, bridge.getAppVersion())
        val hasRemoteIdentity =
            parsed.credentials.any { it.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true) }
        val suggestIdentity = hasRemoteIdentity && !bridge.hasLocalP2pIdentity()
        parsed.copy(suggestP2pIdentity = suggestIdentity)
    }

    override suspend fun decryptImport(
        data: ParsedBackupData,
        password: CharSequence,
    ): ParsedBackupData = withContext(dispatcher) {
        BackupSerializer.decryptBackupData(data, password)
    }

    override suspend fun executeImport(
        data: ParsedBackupData,
        strategy: ImportConflictStrategy,
    ): ImportResult = withContext(dispatcher) {
        val existingWorkflows = bridge.getWorkflows()
        val existingCredentials = bridge.getCredentials()
        val existingPreconditions = bridge.getPreconditions()

        val resolved = BackupSerializer.resolveConflicts(
            parsed = data,
            strategy = strategy,
            existingWorkflows = existingWorkflows,
            existingCredentials = existingCredentials,
            existingPreconditions = existingPreconditions,
        )

        bridge.saveCredentials(resolved.credentials)
        bridge.savePreconditions(resolved.preconditions)
        bridge.saveWorkflows(resolved.workflows)
        val combinedWarnings = data.warnings.toMutableList()
        var restoredMiniAppCount = 0
        var restoredMiniAppItems: Map<String, Int> = emptyMap()
        if (data.miniAppSections.isNotEmpty()) {
            val restoreResult =
                BackupChain.runRestore(
                    BackupRestoreContext(
                        strategy = strategy,
                        restoreMiniApps = true,
                        selectedMiniAppIds = null,
                        incomingSections = data.miniAppSections,
                        storageProvider = { bridge.getMiniAppStorage(it) },
                        isEnabledProvider = { bridge.isMiniAppEnabled(it) },
                    ),
                )
            restoredMiniAppCount = restoreResult.restoredAppsCount
            restoredMiniAppItems = restoreResult.restoredCountsByAppId.toMap()
            combinedWarnings.addAll(restoreResult.warnings)
        }

        ImportResult(
            importedWorkflowsCount = resolved.workflows.size,
            importedCredentialsCount = resolved.credentials.size,
            importedPreconditionsCount = resolved.preconditions.size,
            importedMiniAppSectionsCount = restoredMiniAppCount,
            importedMiniAppItemsByAppId = restoredMiniAppItems,
            message = "Import completed successfully",
            warnings = combinedWarnings.distinct(),
            skippedPreconditionsCount = data.skippedPreconditionsCount,
        )
    }

    override suspend fun findMissingNodeTypes(data: ParsedBackupData): Set<String> = withContext(dispatcher) {
        val nodeTypes = BackupDependencyResolver.findAllNodeTypes(data.workflows, data.preconditions)
        if (nodeTypes.isEmpty()) emptySet() else bridge.getMissingNodeTypes(nodeTypes)
    }
}
