package dev.zophop.feature.backup

import dev.zophop.domain.model.parseJsonObjectSafe
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * Thrown when a backup bundle, archive manifest, key envelope, or cloud snapshot manifest
 * declares a schema/format version or minimum app version not supported by this build.
 */
class UnsupportedBackupVersionException(
    message: String,
    val foundVersion: Int = -1,
    val minSupportedVersion: Int = -1,
    val maxSupportedVersion: Int = -1,
) : IllegalArgumentException(message)

/**
 * Non-fatal compatibility findings produced while inspecting or parsing a backup payload.
 */
data class CompatibilityCheckResult(
    val warnings: List<String> = emptyList(),
    val unknownKeys: Set<String> = emptySet(),
)

/**
 * Centralized schema versioning, compatibility validation, unknown-field detection,
 * and future migration hooks for local bundles, `.zophopbackup` archives, key envelopes,
 * and cloud snapshots.
 */
object BackupCompatibility {
    const val BACKUP_BUNDLE_TYPE = "ZOPHOP_BACKUP"
    const val BACKUP_ARCHIVE_TYPE = "ZOPHOP_BACKUP_ARCHIVE"

    const val MIN_SUPPORTED_BUNDLE_VERSION = 1
    const val CURRENT_BUNDLE_VERSION = 1

    const val MIN_SUPPORTED_ARCHIVE_VERSION = 1
    const val CURRENT_ARCHIVE_VERSION = 2

    const val MIN_SUPPORTED_ENVELOPE_VERSION = 1
    const val CURRENT_ENVELOPE_VERSION = 1

    const val MIN_SUPPORTED_CLOUD_MANIFEST_SCHEMA_VERSION = 1
    const val CURRENT_CLOUD_MANIFEST_SCHEMA_VERSION = 1

    const val MIN_SUPPORTED_CLOUD_AAD_VERSION = 0
    const val CURRENT_CLOUD_AAD_VERSION = 1

    private val KNOWN_BUNDLE_KEYS =
        setOf(
            "version",
            "type",
            "exportedAt",
            "isEncrypted",
            "verificationToken",
            "appVersion",
            "minAppVersion",
            "workflows",
            "credentials",
            "preconditions",
            "miniAppSections",
        )

    private val KNOWN_ARCHIVE_MANIFEST_KEYS =
        setOf(
            "version",
            "type",
            "exportedAt",
            "includesConfig",
            "includesChats",
            "includesMedia",
            "workflowsCount",
            "credentialsCount",
            "preconditionsCount",
            "messagesCount",
            "reactionsCount",
            "mediaCount",
            "totalMediaBytes",
            "isEncrypted",
            "keyEnvelopeJson",
            "verificationToken",
            "appVersion",
            "minAppVersion",
            "includesMiniApps",
            "miniAppCount",
            "miniAppIds",
        )

    private val KNOWN_CLOUD_MANIFEST_KEYS =
        setOf(
            "snapshotId",
            "createdAt",
            "includesConfig",
            "includesChats",
            "includesMedia",
            "configObjectKey",
            "messagesObjectKey",
            "reactionsObjectKey",
            "chatMessageChunkKeys",
            "chatReactionChunkKeys",
            "lastMessageTimestamp",
            "lastMessageId",
            "lastModifiedAtMs",
            "lastReactionUpdatedAtMs",
            "mediaManifestObjectKey",
            "workflowsCount",
            "credentialsCount",
            "preconditionsCount",
            "messagesCount",
            "reactionsCount",
            "mediaCount",
            "aadVersion",
            "schemaVersion",
            "appVersion",
            "minAppVersion",
            "includesMiniApps",
            "miniAppCount",
            "miniAppIds",
            "miniAppObjectKeys",
        )

    private val KNOWN_ENVELOPE_KEYS =
        setOf(
            "version",
            "slots",
        )

    fun validateBundleVersion(version: Int) {
        if (version < MIN_SUPPORTED_BUNDLE_VERSION || version > CURRENT_BUNDLE_VERSION) {
            throw UnsupportedBackupVersionException(
                message =
                    if (version > CURRENT_BUNDLE_VERSION) {
                        "Backup bundle format v$version requires a newer version of ZopHop " +
                            "(max supported: v$CURRENT_BUNDLE_VERSION)."
                    } else {
                        "Unsupported backup bundle format version: v$version."
                    },
                foundVersion = version,
                minSupportedVersion = MIN_SUPPORTED_BUNDLE_VERSION,
                maxSupportedVersion = CURRENT_BUNDLE_VERSION,
            )
        }
    }

    fun validateBundleObject(
        obj: JsonObject,
        currentAppVersion: String = "",
    ): CompatibilityCheckResult {
        val rawVersion = obj["version"]
        val version =
            if (rawVersion != null && rawVersion !is JsonNull) {
                rawVersion.toString().trim().removeSurrounding("\"").toIntOrNull()
                    ?: throw UnsupportedBackupVersionException(
                        message = "Invalid backup bundle version: $rawVersion",
                        foundVersion = -1,
                        minSupportedVersion = MIN_SUPPORTED_BUNDLE_VERSION,
                        maxSupportedVersion = CURRENT_BUNDLE_VERSION,
                    )
            } else {
                // Legacy bundles created before an explicit version field default to v1.
                1
            }
        validateBundleVersion(version)

        val warnings = mutableListOf<String>()
        val backupAppVersion = readStringField(obj, "appVersion")
        val minAppVersion = readStringField(obj, "minAppVersion")
        checkAppVersionCompatibility(
            label = "backup bundle",
            backupAppVersion = backupAppVersion,
            minAppVersion = minAppVersion,
            currentAppVersion = currentAppVersion,
            warnings = warnings,
        )

        val unknownKeys = detectUnknownKeys(obj, KNOWN_BUNDLE_KEYS)
        if (unknownKeys.isNotEmpty()) {
            warnings.add(
                "Backup bundle contains newer unrecognized fields (${unknownKeys.sorted().joinToString(", ")}) " +
                    "that will be ignored by this app version.",
            )
        }
        return CompatibilityCheckResult(warnings = warnings, unknownKeys = unknownKeys)
    }

    fun validateArchiveManifest(
        manifest: BackupArchiveManifest,
        rawJson: String? = null,
        currentAppVersion: String = "",
    ): CompatibilityCheckResult {
        require(manifest.type.isBlank() || manifest.type == BACKUP_ARCHIVE_TYPE) {
            "Unrecognized archive type '${manifest.type}' (expected '$BACKUP_ARCHIVE_TYPE')."
        }
        if (manifest.version < MIN_SUPPORTED_ARCHIVE_VERSION || manifest.version > CURRENT_ARCHIVE_VERSION) {
            throw UnsupportedBackupVersionException(
                message =
                    if (manifest.version > CURRENT_ARCHIVE_VERSION) {
                        "Backup archive format v${manifest.version} requires a newer version of ZopHop " +
                            "(max supported: v$CURRENT_ARCHIVE_VERSION)."
                    } else {
                        "Unsupported backup archive format version: v${manifest.version}."
                    },
                foundVersion = manifest.version,
                minSupportedVersion = MIN_SUPPORTED_ARCHIVE_VERSION,
                maxSupportedVersion = CURRENT_ARCHIVE_VERSION,
            )
        }

        val warnings = mutableListOf<String>()
        checkAppVersionCompatibility(
            label = "backup archive",
            backupAppVersion = manifest.appVersion,
            minAppVersion = manifest.minAppVersion,
            currentAppVersion = currentAppVersion,
            warnings = warnings,
        )

        val unknownKeys = detectUnknownKeys(rawJson, KNOWN_ARCHIVE_MANIFEST_KEYS)
        if (unknownKeys.isNotEmpty()) {
            warnings.add(
                "Backup archive manifest contains newer unrecognized fields " +
                    "(${unknownKeys.sorted().joinToString(", ")}) that will be ignored by this app version.",
            )
        }
        return CompatibilityCheckResult(warnings = warnings, unknownKeys = unknownKeys)
    }

    fun validateKeyEnvelope(
        envelope: BackupKeyEnvelope,
        rawJson: String? = null,
    ): CompatibilityCheckResult {
        if (envelope.version < MIN_SUPPORTED_ENVELOPE_VERSION || envelope.version > CURRENT_ENVELOPE_VERSION) {
            throw UnsupportedBackupVersionException(
                message =
                    if (envelope.version > CURRENT_ENVELOPE_VERSION) {
                        "Backup key envelope v${envelope.version} requires a newer version of ZopHop " +
                            "(max supported: v$CURRENT_ENVELOPE_VERSION)."
                    } else {
                        "Unsupported backup key envelope version: v${envelope.version}."
                    },
                foundVersion = envelope.version,
                minSupportedVersion = MIN_SUPPORTED_ENVELOPE_VERSION,
                maxSupportedVersion = CURRENT_ENVELOPE_VERSION,
            )
        }
        val warnings = mutableListOf<String>()
        val unknownKeys = detectUnknownKeys(rawJson, KNOWN_ENVELOPE_KEYS)
        if (unknownKeys.isNotEmpty()) {
            warnings.add(
                "Key envelope contains unrecognized fields (${unknownKeys.sorted().joinToString(", ")}) " +
                    "that will be ignored by this app version.",
            )
        }
        val unknownSlotTypes =
            envelope.slots
                .map { it.slotType }
                .filter { it.isNotBlank() && it != BackupEnvelopeCrypto.SLOT_TYPE_RECOVERY }
                .toSet()
        if (unknownSlotTypes.isNotEmpty()) {
            warnings.add(
                "Key envelope contains unsupported key slot types (${unknownSlotTypes.sorted().joinToString(", ")}).",
            )
        }
        return CompatibilityCheckResult(warnings = warnings, unknownKeys = unknownKeys)
    }

    fun validateCloudSnapshotManifest(
        manifest: CloudSnapshotManifest,
        rawJson: String? = null,
        currentAppVersion: String = "",
    ): CompatibilityCheckResult {
        if (manifest.schemaVersion < MIN_SUPPORTED_CLOUD_MANIFEST_SCHEMA_VERSION ||
            manifest.schemaVersion > CURRENT_CLOUD_MANIFEST_SCHEMA_VERSION
        ) {
            throw UnsupportedBackupVersionException(
                message =
                    if (manifest.schemaVersion > CURRENT_CLOUD_MANIFEST_SCHEMA_VERSION) {
                        "Cloud backup manifest v${manifest.schemaVersion} requires a newer version of ZopHop " +
                            "(max supported: v$CURRENT_CLOUD_MANIFEST_SCHEMA_VERSION)."
                    } else {
                        "Unsupported cloud backup manifest version: v${manifest.schemaVersion}."
                    },
                foundVersion = manifest.schemaVersion,
                minSupportedVersion = MIN_SUPPORTED_CLOUD_MANIFEST_SCHEMA_VERSION,
                maxSupportedVersion = CURRENT_CLOUD_MANIFEST_SCHEMA_VERSION,
            )
        }
        if (manifest.aadVersion < MIN_SUPPORTED_CLOUD_AAD_VERSION ||
            manifest.aadVersion > CURRENT_CLOUD_AAD_VERSION
        ) {
            throw UnsupportedBackupVersionException(
                message =
                    if (manifest.aadVersion > CURRENT_CLOUD_AAD_VERSION) {
                        "Cloud backup encryption format (AAD v${manifest.aadVersion}) requires a newer version " +
                            "of ZopHop (max supported: AAD v$CURRENT_CLOUD_AAD_VERSION)."
                    } else {
                        "Unsupported cloud backup encryption format (AAD v${manifest.aadVersion})."
                    },
                foundVersion = manifest.aadVersion,
                minSupportedVersion = MIN_SUPPORTED_CLOUD_AAD_VERSION,
                maxSupportedVersion = CURRENT_CLOUD_AAD_VERSION,
            )
        }

        val warnings = mutableListOf<String>()
        checkAppVersionCompatibility(
            label = "cloud snapshot",
            backupAppVersion = manifest.appVersion,
            minAppVersion = manifest.minAppVersion,
            currentAppVersion = currentAppVersion,
            warnings = warnings,
        )

        val unknownKeys = detectUnknownKeys(rawJson, KNOWN_CLOUD_MANIFEST_KEYS)
        if (unknownKeys.isNotEmpty()) {
            warnings.add(
                "Cloud snapshot manifest contains newer unrecognized fields " +
                    "(${unknownKeys.sorted().joinToString(", ")}) that will be ignored by this app version.",
            )
        }
        return CompatibilityCheckResult(warnings = warnings, unknownKeys = unknownKeys)
    }

    /**
     * Hook for upgrading older [BackupBundle] JSON payloads before decoding.
     * Add sequential `when (v)` transforms here when incrementing [CURRENT_BUNDLE_VERSION].
     */
    fun migrateBundleJson(
        obj: JsonObject,
        @Suppress("UNUSED_PARAMETER") fromVersion: Int,
    ): JsonObject = obj

    /**
     * Hook for normalizing older [BackupArchiveManifest] payloads before validation/import.
     */
    fun migrateArchiveManifest(manifest: BackupArchiveManifest): BackupArchiveManifest =
        if (manifest.type.isBlank()) manifest.copy(type = BACKUP_ARCHIVE_TYPE) else manifest

    fun detectUnknownKeys(
        rawJson: String?,
        knownKeys: Set<String>,
    ): Set<String> {
        if (rawJson.isNullOrBlank()) return emptySet()
        return detectUnknownKeys(parseJsonObjectSafe(rawJson), knownKeys)
    }

    fun detectUnknownKeys(
        obj: JsonObject,
        knownKeys: Set<String>,
    ): Set<String> {
        if (obj.isEmpty()) return emptySet()
        return obj.keys.filterNot { it in knownKeys }.toSet()
    }

    /**
     * Returns true if [current] is strictly older than [required] using numeric dot-separated
     * version comparison (ignoring pre-release/build suffixes like `-beta.1` or `+123`).
     * Returns false if either string is blank or cannot be parsed numerically.
     */
    fun isAppVersionOlderThan(
        current: String,
        required: String,
    ): Boolean {
        val currentParts = parseNumericVersionParts(current) ?: return false
        val requiredParts = parseNumericVersionParts(required) ?: return false
        val maxLen = maxOf(currentParts.size, requiredParts.size)
        for (i in 0 until maxLen) {
            val c = currentParts.getOrElse(i) { 0 }
            val r = requiredParts.getOrElse(i) { 0 }
            if (c != r) return c < r
        }
        return false
    }

    private fun checkAppVersionCompatibility(
        label: String,
        backupAppVersion: String,
        minAppVersion: String,
        currentAppVersion: String,
        warnings: MutableList<String>,
    ) {
        if (currentAppVersion.isBlank()) return
        if (minAppVersion.isNotBlank() && isAppVersionOlderThan(currentAppVersion, minAppVersion)) {
            throw UnsupportedBackupVersionException(
                message =
                    "This $label requires ZopHop v$minAppVersion or newer " +
                        "(installed: v$currentAppVersion).",
            )
        }
        if (backupAppVersion.isNotBlank() && isAppVersionOlderThan(currentAppVersion, backupAppVersion)) {
            warnings.add(
                "This $label was created with a newer version of ZopHop (v$backupAppVersion; " +
                    "installed: v$currentAppVersion). Some newer features may be skipped.",
            )
        }
    }

    private fun parseNumericVersionParts(raw: String): List<Int>? {
        val core =
            raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
        val parts = core.takeIf { it.isNotBlank() }?.split('.') ?: return null
        val parsed = parts.map { it.toIntOrNull() }
        return if (parsed.isNotEmpty() && parsed.all { it != null }) parsed.filterNotNull() else null
    }

    private fun readStringField(
        obj: JsonObject,
        key: String,
    ): String {
        val elem = obj[key] ?: return ""
        return elem.toString().trim().removeSurrounding("\"")
            .takeUnless { it == "null" }
            .orEmpty()
    }
}
