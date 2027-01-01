package dev.zophop.feature.backup

import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Workflow
import dev.zophop.plugin.api.miniapp.MiniAppBackupPolicy
import kotlinx.serialization.Serializable

enum class ImportConflictStrategy {
    OVERWRITE,
    KEEP_BOTH,
    SKIP_EXISTING,
}

@Serializable
data class MediaBackupFilter(
    val includePhotos: Boolean = true,
    val includeVideos: Boolean = true,
    val includeAudio: Boolean = true,
    val includeDocuments: Boolean = true,
) {
    fun matchesMessageType(messageType: String): Boolean =
        when (messageType.uppercase()) {
            "PHOTO" -> includePhotos
            "VIDEO" -> includeVideos
            "AUDIO" -> includeAudio
            "FILE" -> includeDocuments
            else -> false
        }
}

@Serializable
data class BackupMediaItem(
    val mediaId: String,
    val blindKey: String,
    val sha256: String = "",
    val fileName: String = "",
    val mimeType: String = "",
    val messageType: String = "",
    val sizeBytes: Long = 0L,
    val wrappedDek: String = "",
)

@Serializable
data class BackupChatMessage(
    val id: String,
    val chatId: String,
    val chatTitle: String,
    val sender: String,
    val body: String,
    val topic: String = "",
    val workflowId: String = "",
    val workflowName: String = "",
    val executionId: String = "",
    val nodeId: String = "",
    val sourceType: String = "WORKFLOW",
    val direction: String = "INCOMING",
    val isRead: Boolean = false,
    val timestamp: Long = 0L,
    val targetPeerId: String = "",
    val deliveryStatus: String = "DELIVERED",
    val errorMessage: String = "",
    val preconditionIdsJson: String = "",
    val messageType: String = "TEXT",
    val payloadJson: String = "",
    val replyToMessageId: String = "",
    val replyToSender: String = "",
    val replyToPreview: String = "",
    val replyToType: String = "",
    val isDeleted: Boolean = false,
    val deletedAt: Long = 0L,
    val deletedBy: String = "",
    val isPinned: Boolean = false,
    val pinnedAt: Long = 0L,
    val isStarred: Boolean = false,
    val isEdited: Boolean = false,
    val editedAt: Long = 0L,
)

@Serializable
data class BackupChatReaction(
    val messageId: String,
    val chatId: String,
    val reactorPeerId: String,
    val reactorName: String,
    val emoji: String,
    val isRemoved: Boolean = false,
    val updatedAt: Long = 0L,
    val lastEventId: String = "",
    val targetPeerId: String = "",
)

@Serializable
data class BackupArchiveManifest(
    val version: Int = 2,
    val type: String = "ZOPHOP_BACKUP_ARCHIVE",
    val exportedAt: Long = 0L,
    val includesConfig: Boolean = true,
    val includesChats: Boolean = false,
    val includesMedia: Boolean = false,
    val workflowsCount: Int = 0,
    val credentialsCount: Int = 0,
    val preconditionsCount: Int = 0,
    val messagesCount: Int = 0,
    val reactionsCount: Int = 0,
    val mediaCount: Int = 0,
    val totalMediaBytes: Long = 0L,
    val isEncrypted: Boolean = false,
    val keyEnvelopeJson: String? = null,
    val verificationToken: String? = null,
    val appVersion: String = "",
    val minAppVersion: String = "",
    val includesMiniApps: Boolean = false,
    val miniAppCount: Int = 0,
    val miniAppIds: List<String> = emptyList(),
)

data class MiniAppBackupInfo(
    val appId: String,
    val displayName: String,
    val policy: MiniAppBackupPolicy,
    val itemCount: Int = 0,
    val isEnabled: Boolean = true,
)

@Serializable
data class MiniAppBackupPayload(
    val schemaVersion: Int = 1,
    val payloadJson: String = "",
    val itemCount: Int = 0,
    val displayName: String = "",
)

@Serializable
data class BackupBundle(
    val version: Int = BackupCompatibility.CURRENT_BUNDLE_VERSION,
    val type: String = "ZOPHOP_BACKUP",
    val exportedAt: Long = 0L,
    val isEncrypted: Boolean = false,
    val verificationToken: String? = null,
    val workflows: List<Workflow> = emptyList(),
    val credentials: List<Credential> = emptyList(),
    val preconditions: List<PreconditionEntity> = emptyList(),
    val appVersion: String = "",
    val minAppVersion: String = "",
    val miniAppSections: Map<String, MiniAppBackupPayload> = emptyMap(),
)

data class ParsedBackupData(
    val workflows: List<Workflow> = emptyList(),
    val credentials: List<Credential> = emptyList(),
    val preconditions: List<PreconditionEntity> = emptyList(),
    val isEncrypted: Boolean = false,
    val verificationToken: String? = null,
    val suggestP2pIdentity: Boolean = false,
    val schemaVersion: Int = BackupCompatibility.CURRENT_BUNDLE_VERSION,
    val warnings: List<String> = emptyList(),
    val unknownPreconditionTypes: Set<String> = emptySet(),
    val skippedPreconditionsCount: Int = 0,
    val miniAppSections: Map<String, MiniAppBackupPayload> = emptyMap(),
) {
    val totalCount: Int get() = workflows.size + credentials.size + preconditions.size + miniAppSections.size
    val isEmpty: Boolean get() = totalCount == 0
}

data class ExportOptions(
    val includeWorkflows: Boolean = true,
    val includeCredentials: Boolean = true,
    val includePreconditions: Boolean = true,
    val includeMiniApps: Boolean = true,
    val includeChats: Boolean = false,
    val includeMedia: Boolean = false,
    val mediaFilter: MediaBackupFilter = MediaBackupFilter(),
    val selectedWorkflowIds: Set<String>? = null,
    val selectedCredentialIds: Set<String>? = null,
    val selectedPreconditionIds: Set<String>? = null,
    val selectedMiniAppIds: Set<String>? = null,
    val autoIncludeDependencies: Boolean = true,
    val encryptSecrets: Boolean = false,
    val password: String? = null,
    val includePrivateKeys: Boolean = false,
    val allowOptInEncryptedUnencrypted: Boolean = false,
    val appVersion: String = "",
)

data class ImportResult(
    val importedWorkflowsCount: Int,
    val importedCredentialsCount: Int,
    val importedPreconditionsCount: Int,
    val importedMessagesCount: Int = 0,
    val importedReactionsCount: Int = 0,
    val importedMediaCount: Int = 0,
    val importedMiniAppSectionsCount: Int = 0,
    val importedMiniAppItemsByAppId: Map<String, Int> = emptyMap(),
    val message: String = "",
    val warnings: List<String> = emptyList(),
    val skippedPreconditionsCount: Int = 0,
)

data class BackupCounts(
    val workflowsCount: Int = 0,
    val credentialsCount: Int = 0,
    val preconditionsCount: Int = 0,
    val messagesCount: Int = 0,
    val reactionsCount: Int = 0,
    val mediaCount: Int = 0,
    val estimatedMediaBytes: Long = 0L,
    val miniApps: List<MiniAppBackupInfo> = emptyList(),
    val miniAppItemsCount: Int = 0,
) {
    val totalCount: Int get() = workflowsCount + credentialsCount + preconditionsCount + messagesCount + miniAppItemsCount
}
