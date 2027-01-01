package dev.zophop.feature.backup

import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.StreamMediaSaveResult
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Workflow
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.api.miniapp.MiniAppStorage
import java.io.InputStream
import java.io.OutputStream

/**
 * Bridge interface allowing the host application to provide workflows, credentials,
 * preconditions, chat history, and media to the backup feature, and to persist restored
 * entities back to storage.
 *
 * This decouples the backup module from specific Room repositories or local database layers.
 */
interface BackupBridge {
    suspend fun getWorkflows(): List<Workflow>

    suspend fun getCredentials(): List<Credential>

    suspend fun getPreconditions(): List<PreconditionEntity>

    suspend fun saveWorkflows(workflows: List<Workflow>)

    suspend fun saveCredentials(credentials: List<Credential>)

    suspend fun savePreconditions(preconditions: List<PreconditionEntity>)

    suspend fun getChatMessagesCount(): Int = 0

    suspend fun getChatMessagesPageAfter(
        afterTimestamp: Long = Long.MIN_VALUE,
        afterId: String = "",
        limit: Int = 500,
    ): List<ChatMessageEntity> = emptyList()

    suspend fun saveChatMessages(
        messages: List<ChatMessageEntity>,
        overwriteExisting: Boolean = false,
    ) {}

    suspend fun getChatReactionsCount(): Int = 0

    suspend fun getChatReactionsPageAfter(
        afterMessageId: String = "",
        afterReactorPeerId: String = "",
        limit: Int = 500,
    ): List<ChatReactionEntity> = emptyList()

    suspend fun getModifiedChatMessagesSince(sinceMs: Long): List<ChatMessageEntity> = emptyList()

    suspend fun getChatReactionsUpdatedSince(sinceMs: Long): List<ChatReactionEntity> = emptyList()

    suspend fun saveChatReactions(reactions: List<ChatReactionEntity>) {}

    fun hasMediaFile(mediaId: String): Boolean = false

    fun getMediaFileSizeBytes(mediaId: String): Long = 0L

    fun decryptMediaToStream(
        mediaId: String,
        outputStream: OutputStream,
    ): Boolean = false

    fun importMediaFromStream(
        mediaId: String,
        inputStream: InputStream,
    ): StreamMediaSaveResult = StreamMediaSaveResult(success = false)

    suspend fun hasLocalP2pIdentity(): Boolean = false

    /**
     * Decrypts values that were encrypted by local database storage (e.g. AndroidKeyStore)
     * so that the exported backup can be used on other devices.
     */
    fun decryptLocalStorageValue(encryptedValue: String): String = encryptedValue

    /**
     * Returns true if biometric lock is enabled in app security settings.
     */
    fun isBiometricLockEnabled(): Boolean = false

    /**
     * Returns the subset of [nodeTypes] that are not currently available on this device
     * (neither built-in nor provided by an enabled external plugin).
     */
    suspend fun getMissingNodeTypes(nodeTypes: Collection<String>): Set<String> = emptySet()

    /**
     * Returns the host application version name (e.g., "4.4.0") for embedding in backup
     * manifests and enforcing `minAppVersion` checks. Empty string disables app-version checks.
     */
    fun getAppVersion(): String = ""

    /**
     * Returns isolated [MiniAppStorage] scoped to [appId] so [BackupChain] can run
     * mini-app export/restore interceptors with conflict resolution and error isolation.
     */
    fun getMiniAppStorage(appId: String): MiniAppStorage? = null

    /**
     * Returns whether the mini app identified by [appId] is currently enabled on this device.
     */
    fun isMiniAppEnabled(appId: String): Boolean = MiniAppRegistry.isEnabled(appId)
}
