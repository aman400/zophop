package dev.zophop.bridge

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.AppDatabase
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.MiniAppStorageRepository
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.PreconditionRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.data.StreamMediaSaveResult
import dev.zophop.data.WorkflowRepository
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.engine.plugin.ExternalPluginRegistry
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import dev.zophop.feature.backup.BackupBridge
import dev.zophop.plugin.api.miniapp.MiniAppStorage
import dev.zophop.ui.appointments.RoomMiniAppStorageAdapter
import kotlinx.coroutines.flow.firstOrNull
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject

/**
 * Host application implementation of [BackupBridge].
 * Connects the backup & restore module to Room database repositories, chat storage, and media store.
 */
class AppBackupBridge(
    private val workflowRepository: WorkflowRepository,
    private val credentialRepository: CredentialRepository,
    private val preconditionRepository: PreconditionRepository,
    private val currentWorkflows: () -> List<Workflow> = { emptyList() },
    private val currentCredentials: () -> List<Credential> = { emptyList() },
    private val currentPreconditions: () -> List<PreconditionEntity> = { emptyList() },
    private val isBiometricEnabled: () -> Boolean = { false },
    private val externalPluginRegistry: ExternalPluginRegistry? = null,
    private val chatRepository: ChatRepository? = null,
    private val appContext: Context? = null,
    private val appDatabase: AppDatabase? = null,
) : BackupBridge {
    @Inject
    constructor(
        workflowRepository: WorkflowRepository,
        credentialRepository: CredentialRepository,
        preconditionRepository: PreconditionRepository,
        settingsRepository: SettingsRepository,
        externalPluginRegistry: ExternalPluginRegistry,
        chatRepository: ChatRepository,
        appDatabase: AppDatabase,
        @ApplicationContext context: Context,
    ) : this(
        workflowRepository = workflowRepository,
        credentialRepository = credentialRepository,
        preconditionRepository = preconditionRepository,
        currentWorkflows = { emptyList() },
        currentCredentials = { emptyList() },
        currentPreconditions = { emptyList() },
        isBiometricEnabled = { settingsRepository.getSettings().lockCredentialsWithBiometric },
        externalPluginRegistry = externalPluginRegistry,
        chatRepository = chatRepository,
        appContext = context,
        appDatabase = appDatabase,
    )

    override suspend fun getWorkflows(): List<Workflow> {
        val inMemory = currentWorkflows()
        return if (inMemory.isNotEmpty()) {
            inMemory
        } else {
            workflowRepository.getAllWorkflowsFlow().firstOrNull().orEmpty()
        }
    }

    override suspend fun getCredentials(): List<Credential> {
        val inMemory = currentCredentials()
        return if (inMemory.isNotEmpty()) {
            inMemory
        } else {
            credentialRepository.getAllCredentialsFlow().firstOrNull().orEmpty()
        }
    }

    override suspend fun getPreconditions(): List<PreconditionEntity> {
        val inMemory = currentPreconditions()
        return if (inMemory.isNotEmpty()) {
            inMemory
        } else {
            preconditionRepository.getAllPreconditionsFlow().firstOrNull().orEmpty()
        }
    }

    override suspend fun saveWorkflows(workflows: List<Workflow>) {
        for (wf in workflows) {
            workflowRepository.saveWorkflow(wf)
        }
    }

    override suspend fun saveCredentials(credentials: List<Credential>) {
        for (cred in credentials) {
            credentialRepository.saveCredential(cred)
        }
    }

    override suspend fun savePreconditions(preconditions: List<PreconditionEntity>) {
        for (prec in preconditions) {
            preconditionRepository.savePrecondition(prec)
        }
    }

    override suspend fun getChatMessagesCount(): Int =
        chatRepository?.getMessagesCount() ?: 0

    override suspend fun getChatMessagesPageAfter(
        afterTimestamp: Long,
        afterId: String,
        limit: Int,
    ): List<ChatMessageEntity> =
        chatRepository?.getMessagesPageAfter(afterTimestamp, afterId, limit).orEmpty()

    override suspend fun saveChatMessages(
        messages: List<ChatMessageEntity>,
        overwriteExisting: Boolean,
    ) {
        val repo = chatRepository ?: return
        if (messages.isEmpty()) return
        if (overwriteExisting) {
            repo.saveMessages(messages)
        } else {
            repo.saveMessagesIfAbsent(messages)
        }
    }

    override suspend fun getChatReactionsCount(): Int =
        chatRepository?.getReactionsCount() ?: 0

    override suspend fun getChatReactionsPageAfter(
        afterMessageId: String,
        afterReactorPeerId: String,
        limit: Int,
    ): List<ChatReactionEntity> =
        chatRepository?.getReactionsPageAfter(afterMessageId, afterReactorPeerId, limit).orEmpty()

    override suspend fun getModifiedChatMessagesSince(sinceMs: Long): List<ChatMessageEntity> =
        chatRepository?.getModifiedMessagesSince(sinceMs).orEmpty()

    override suspend fun getChatReactionsUpdatedSince(sinceMs: Long): List<ChatReactionEntity> =
        chatRepository?.getReactionsUpdatedSince(sinceMs).orEmpty()

    override suspend fun saveChatReactions(reactions: List<ChatReactionEntity>) {
        val repo = chatRepository ?: return
        if (reactions.isEmpty()) return
        repo.upsertReactionsIfNewer(reactions)
    }

    override fun hasMediaFile(mediaId: String): Boolean {
        val ctx = appContext ?: return false
        return ChatMediaStore.hasMedia(ctx, mediaId)
    }

    override fun getMediaFileSizeBytes(mediaId: String): Long {
        val ctx = appContext ?: return 0L
        return ChatMediaStore.getMediaFile(ctx, mediaId)?.takeIf { it.exists() && it.isFile }?.length() ?: 0L
    }

    override fun decryptMediaToStream(
        mediaId: String,
        outputStream: OutputStream,
    ): Boolean {
        val ctx = appContext ?: return false
        return ChatMediaStore.decryptToStream(ctx, mediaId, outputStream)
    }

    override fun importMediaFromStream(
        mediaId: String,
        inputStream: InputStream,
    ): StreamMediaSaveResult {
        val ctx = appContext ?: return StreamMediaSaveResult(success = false)
        return ChatMediaStore.saveEncryptedMediaFromStream(ctx, mediaId, inputStream)
    }

    override suspend fun hasLocalP2pIdentity(): Boolean =
        getCredentials().any { it.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true) }

    override fun decryptLocalStorageValue(encryptedValue: String): String =
        DatabaseEncryption.decrypt(encryptedValue)

    override fun isBiometricLockEnabled(): Boolean = isBiometricEnabled()

    override suspend fun getMissingNodeTypes(nodeTypes: Collection<String>): Set<String> {
        val nonBuiltIn =
            nodeTypes
                .asSequence()
                .filter { it.isNotBlank() }
                .distinct()
                .filter { BuiltInPluginRegistry.getBuiltInManifestByTypeId(it) == null }
                .toList()
        val registry = externalPluginRegistry
        return when {
            nonBuiltIn.isEmpty() -> emptySet()
            registry == null -> nonBuiltIn.toSet()
            else -> {
                val missingInitially = nonBuiltIn.filter { registry.getPluginByTypeId(it) == null }
                if (missingInitially.isEmpty()) {
                    emptySet()
                } else {
                    registry.discoverPlugins()
                    missingInitially.filter { registry.getPluginByTypeId(it) == null }.toSet()
                }
            }
        }
    }

    override fun getMiniAppStorage(appId: String): MiniAppStorage? {
        val db = appDatabase ?: return null
        return RoomMiniAppStorageAdapter(
            appId = appId,
            repository = MiniAppStorageRepository(db.miniAppStorageDao()),
        )
    }

    override fun getAppVersion(): String {
        val ctx = appContext ?: return ""
        return runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")
    }
}
