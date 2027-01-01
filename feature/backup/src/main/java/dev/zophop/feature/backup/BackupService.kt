package dev.zophop.feature.backup

import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Workflow
import java.io.File

/**
 * Service interface for orchestrating backup export, parsing, decryption,
 * and importing with conflict resolution.
 *
 * This decouples the UI from the underlying backup serialization engine and storage bridge.
 */
interface BackupService {
    suspend fun getAvailableCounts(): BackupCounts

    suspend fun getAvailableWorkflows(): List<Workflow> = emptyList()

    suspend fun getAvailableCredentials(): List<Credential> = emptyList()

    suspend fun getAvailablePreconditions(): List<PreconditionEntity> = emptyList()

    suspend fun getAvailableMiniApps(): List<MiniAppBackupInfo> = emptyList()

    fun isBiometricLockEnabled(): Boolean = false

    suspend fun exportBackup(options: ExportOptions): String

    suspend fun exportArchive(
        options: ExportOptions,
        outFile: File,
    ): BackupArchiveManifest = throw UnsupportedOperationException("Archive export not supported")

    suspend fun inspectArchive(archiveFile: File): BackupArchiveManifest =
        throw UnsupportedOperationException("Archive inspection not supported")

    suspend fun importArchive(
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
    ): ImportResult = throw UnsupportedOperationException("Archive import not supported")

    suspend fun parseImport(jsonText: String): ParsedBackupData

    suspend fun decryptImport(data: ParsedBackupData, password: CharSequence): ParsedBackupData

    suspend fun executeImport(data: ParsedBackupData, strategy: ImportConflictStrategy): ImportResult

    suspend fun findMissingNodeTypes(data: ParsedBackupData): Set<String> = emptySet()
}
