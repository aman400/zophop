package dev.zophop.desktop

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.SettingsStorage
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Workflow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object DesktopCloudBackupPrefs {
    const val KEY_CREDENTIAL_ID = "cloud_backup_credential_id"
    const val KEY_SERVER_URL = "cloud_backup_server_url"
    const val KEY_USER_TOKEN = "cloud_backup_user_token"
    const val KEY_HANDLE = "cloud_backup_handle"
    const val KEY_SESSION_TOKEN = "cloud_backup_session_token"
    const val KEY_BRK_B64 = "cloud_backup_brk_b64"
    const val KEY_MODE = "cloud_backup_key_mode"
    const val KEY_ENVELOPE_VERSION = "cloud_backup_envelope_version"
    const val KEY_SCHEDULE = "cloud_backup_schedule"
    const val KEY_LAST_SYNC_MS = "cloud_backup_last_sync_ms"
    const val KEY_LAST_SYNC_MESSAGES = "cloud_backup_last_sync_messages"
    const val KEY_LAST_SYNC_WORKFLOWS = "cloud_backup_last_sync_workflows"
    const val KEY_LAST_SYNC_BYTES = "cloud_backup_last_sync_bytes"
    const val KEY_DEVICE_ID = "cloud_backup_device_id"

    fun putSecret(prefs: SettingsStorage, key: String, value: String) {
        if (value.isBlank()) {
            prefs.putString(key, "")
        } else {
            prefs.putString(key, DatabaseEncryption.encrypt(value))
        }
    }

    fun getSecret(prefs: SettingsStorage, key: String): String {
        val raw = prefs.getString(key)
        if (raw.isBlank()) return ""
        val decrypted = DatabaseEncryption.decrypt(raw)
        if (!raw.startsWith("enc:v1:") && decrypted.isNotBlank()) {
            // Transparently migrate legacy plaintext values to encrypted-at-rest format.
            putSecret(prefs, key, decrypted)
        }
        return decrypted
    }
}

@Serializable
data class DesktopCloudServerInfo(
    @SerialName("storage_backend") val storageBackend: String = "",
    @SerialName("rp_id") val rpId: String = "",
    @SerialName("default_user_quota_bytes") val defaultUserQuotaBytes: Long = 0L,
    @SerialName("smtp_recovery_enabled") val smtpRecoveryEnabled: Boolean = false,
    @SerialName("server_managed_keys_enabled") val serverManagedKeysEnabled: Boolean = false,
    @SerialName("user_id") val userId: String = "",
    @SerialName("handle") val handle: String = "",
    @SerialName("email") val email: String = "",
    @SerialName("quota_bytes") val quotaBytes: Long = 0L,
    @SerialName("used_bytes") val usedBytes: Long = 0L,
)

@Serializable
data class DesktopCloudAuthResponse(
    @SerialName("user_id") val userId: String = "",
    @SerialName("handle") val handle: String = "",
    @SerialName("session_token") val sessionToken: String = "",
    @SerialName("quota_bytes") val quotaBytes: Long = 0L,
)

@Serializable
data class DesktopCloudEnvelopeResponse(
    @SerialName("user_id") val userId: String = "",
    @SerialName("version") val version: Int = 0,
    @SerialName("key_mode") val keyMode: String = KEY_MODE_PASSPHRASE,
    @SerialName("envelope_json") val envelopeJson: String = "",
    @SerialName("server_brk_base64") val serverBrkBase64: String = "",
) {
    companion object {
        const val KEY_MODE_PASSPHRASE = "passphrase"
        const val KEY_MODE_SERVER_MANAGED = "server_managed"
    }
}

@Serializable
data class DesktopKeySlot(
    val slotId: String = "",
    val slotType: String = "",
    val saltBase64: String = "",
    val ivBase64: String = "",
    val wrappedBrkBase64: String = "",
    val iterations: Int = 0,
    // Legacy Desktop envelope fields for backward compatibility
    val type: String = "",
    val saltB64: String = "",
    val ivB64: String = "",
    val wrappedBrkB64: String = "",
)

@Serializable
data class DesktopKeyEnvelope(
    val version: Int = 1,
    val slots: List<DesktopKeySlot> = emptyList(),
)

@Serializable
data class DesktopPresignPutItem(
    @SerialName("key") val key: String,
    @SerialName("size_bytes") val sizeBytes: Long,
)

@Serializable
data class DesktopPresignedTarget(
    @SerialName("key") val key: String,
    @SerialName("url") val url: String,
    @SerialName("use_raw_path") val useRawPath: Boolean = false,
)

@Serializable
data class DesktopPresignPutResponse(
    @SerialName("existing_keys") val existingKeys: List<String> = emptyList(),
    @SerialName("upload_urls") val uploadUrls: List<DesktopPresignedTarget> = emptyList(),
)

@Serializable
data class DesktopPresignGetResponse(
    @SerialName("download_urls") val downloadUrls: List<DesktopPresignedTarget> = emptyList(),
)

@Serializable
data class DesktopSnapshotRecord(
    @SerialName("id") val id: String = "",
    @SerialName("kind") val kind: String = "full",
    @SerialName("manifest_object_key") val manifestObjectKey: String = "",
    @SerialName("object_keys") val objectKeys: List<String> = emptyList(),
    @SerialName("chat_bytes") val chatBytes: Long = 0L,
    @SerialName("media_bytes") val mediaBytes: Long = 0L,
    @SerialName("message_count") val messageCount: Int = 0,
    @SerialName("media_count") val mediaCount: Int = 0,
    @SerialName("workflows_count") val workflowsCount: Int = 0,
    @SerialName("credentials_count") val credentialsCount: Int = 0,
    @SerialName("preconditions_count") val preconditionsCount: Int = 0,
    @SerialName("created_at") val createdAt: Long = 0L,
)

@Serializable
data class DesktopSnapshotPage(
    @SerialName("snapshots") val snapshots: List<DesktopSnapshotRecord> = emptyList(),
    @SerialName("total") val total: Int = 0,
    @SerialName("page") val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 10,
    @SerialName("total_pages") val totalPages: Int = 1,
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
data class DesktopUsageResponse(
    @SerialName("user_id") val userId: String = "",
    @SerialName("handle") val handle: String = "",
    @SerialName("quota_bytes") val quotaBytes: Long = 0L,
    @SerialName("used_bytes") val usedBytes: Long = 0L,
)

@Serializable
internal data class DesktopChatMessageDto(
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
internal data class DesktopChatReactionDto(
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

internal fun ChatMessageEntity.toDto() =
    DesktopChatMessageDto(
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

internal fun DesktopChatMessageDto.toEntity() =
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

internal fun ChatReactionEntity.toDto() =
    DesktopChatReactionDto(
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

internal fun DesktopChatReactionDto.toEntity() =
    ChatReactionEntity(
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

@Serializable
internal data class DesktopBackupPayload(
    val exportedAtMs: Long = System.currentTimeMillis(),
    val messages: List<DesktopChatMessageDto> = emptyList(),
    val reactions: List<DesktopChatReactionDto> = emptyList(),
    val workflows: List<Workflow> = emptyList(),
    val preconditions: List<PreconditionEntity> = emptyList(),
)

@Serializable
internal data class DesktopMiniAppBackupPayload(
    val schemaVersion: Int = 1,
    val payloadJson: String = "",
    val itemCount: Int = 0,
    val displayName: String = "",
)

@Serializable
internal data class DesktopCloudSnapshotManifest(
    val snapshotId: String,
    val createdAt: Long,
    val includesConfig: Boolean,
    val includesChats: Boolean,
    val includesMedia: Boolean = false,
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
    val aadVersion: Int = 0,
    val schemaVersion: Int = 1,
    val appVersion: String = "",
    val minAppVersion: String = "",
    val includesMiniApps: Boolean = false,
    val miniAppCount: Int = 0,
    val miniAppIds: List<String> = emptyList(),
    val miniAppObjectKeys: Map<String, String> = emptyMap(),
)

@Serializable
internal data class DesktopBackupConfigBundle(
    val version: Int = 1,
    val type: String = "ZOPHOP_BACKUP",
    val exportedAt: Long = 0L,
    val isEncrypted: Boolean = false,
    val verificationToken: String? = null,
    val workflows: List<Workflow> = emptyList(),
    val credentials: List<Credential> = emptyList(),
    val preconditions: List<PreconditionEntity> = emptyList(),
    val appVersion: String = "",
    val minAppVersion: String = "",
    val miniAppSections: Map<String, DesktopMiniAppBackupPayload> = emptyMap(),
)

internal const val DESKTOP_MAX_SUPPORTED_CLOUD_SCHEMA_VERSION = 1
internal const val DESKTOP_MAX_SUPPORTED_CLOUD_AAD_VERSION = 1
internal const val DESKTOP_MAX_SUPPORTED_BUNDLE_VERSION = 1
internal val DESKTOP_APP_VERSION: String =
    System.getProperty("jpackage.app-version")?.trim()?.takeIf { it.isNotEmpty() } ?: "4.5.0"

internal fun parseDesktopVersionParts(version: String): List<Int>? {
    val clean = version.trim().removePrefix("v").substringBefore('-').substringBefore('+')
    if (clean.isEmpty()) return null
    val parts = clean.split('.')
    val parsed = parts.mapNotNull { it.toIntOrNull() }
    return parsed.takeIf { it.size == parts.size && it.isNotEmpty() }
}

internal fun isDesktopVersionNewer(
    requiredVersion: String,
    currentVersion: String,
): Boolean {
    val reqParts = parseDesktopVersionParts(requiredVersion) ?: return false
    val curParts = parseDesktopVersionParts(currentVersion) ?: return false
    val maxLen = maxOf(reqParts.size, curParts.size)
    for (i in 0 until maxLen) {
        val r = reqParts.getOrElse(i) { 0 }
        val c = curParts.getOrElse(i) { 0 }
        if (r != c) return r > c
    }
    return false
}

internal fun validateDesktopMinAppVersion(
    minAppVersion: String,
    contextLabel: String,
    currentAppVersion: String = DESKTOP_APP_VERSION,
) {
    val cleanMin = minAppVersion.trim()
    if (cleanMin.isNotEmpty() && isDesktopVersionNewer(cleanMin, currentAppVersion)) {
        throw IllegalArgumentException(
            "$contextLabel requires ZopHop Desktop v$cleanMin or newer (current: v$currentAppVersion).",
        )
    }
}

internal fun validateDesktopCloudVersions(
    schemaVersion: Int,
    aadVersion: Int,
    minAppVersion: String = "",
    currentAppVersion: String = DESKTOP_APP_VERSION,
) {
    if (schemaVersion < 1 || schemaVersion > DESKTOP_MAX_SUPPORTED_CLOUD_SCHEMA_VERSION) {
        throw IllegalArgumentException(
            "Cloud backup manifest v$schemaVersion requires a newer version of ZopHop Desktop " +
                "(max supported: v$DESKTOP_MAX_SUPPORTED_CLOUD_SCHEMA_VERSION).",
        )
    }
    if (aadVersion < 0 || aadVersion > DESKTOP_MAX_SUPPORTED_CLOUD_AAD_VERSION) {
        throw IllegalArgumentException(
            "Cloud backup encryption format (AAD v$aadVersion) requires a newer version of ZopHop Desktop " +
                "(max supported: AAD v$DESKTOP_MAX_SUPPORTED_CLOUD_AAD_VERSION).",
        )
    }
    validateDesktopMinAppVersion(minAppVersion, "Cloud backup", currentAppVersion)
}

internal fun validateDesktopBundleVersion(
    version: Int,
    minAppVersion: String = "",
    currentAppVersion: String = DESKTOP_APP_VERSION,
) {
    if (version < 1 || version > DESKTOP_MAX_SUPPORTED_BUNDLE_VERSION) {
        throw IllegalArgumentException(
            "Backup bundle format v$version requires a newer version of ZopHop Desktop " +
                "(max supported: v$DESKTOP_MAX_SUPPORTED_BUNDLE_VERSION).",
        )
    }
    validateDesktopMinAppVersion(minAppVersion, "Backup bundle", currentAppVersion)
}

@Serializable
internal data class DesktopCommitObjectInput(
    @SerialName("object_key") val objectKey: String,
    @SerialName("kind") val kind: String,
    @SerialName("size_bytes") val sizeBytes: Long,
)

object DesktopCloudBackupCrypto {
    const val INFO_CONFIG = "zophop-backup-config-v1"
    const val INFO_CHAT = "zophop-backup-chat-v1"
    const val INFO_MEDIA_INDEX = "zophop-backup-media-index-v1"
    const val INFO_MEDIA_WRAP = "zophop-backup-media-wrap-v1"

    private val rng = SecureRandom()
    private val b64Enc = Base64.getEncoder()
    private val b64Dec = Base64.getDecoder()

    fun generateRecoveryKey(): String {
        val raw = ByteArray(24)
        rng.nextBytes(raw)
        return raw.joinToString("") { "%02x".format(it) }.chunked(6).joinToString("-")
    }

    fun randomBrk(): ByteArray = ByteArray(32).also(rng::nextBytes)

    fun deriveSubkey(ikm: ByteArray, info: String, salt: ByteArray = ByteArray(32)): ByteArray {
        val prk = hmacSha256(salt, ikm)
        return try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(info.toByteArray(Charsets.UTF_8))
            mac.update(0x01.toByte())
            mac.doFinal().copyOf(32)
        } finally {
            prk.fill(0)
        }
    }

    fun computeBlindMediaKey(mediaIndexKey: ByteArray, plaintextSha256Hex: String): String {
        val normalized = plaintextSha256Hex.trim().lowercase(Locale.ROOT)
        require(normalized.isNotBlank()) { "plaintextSha256Hex must not be blank" }
        val digest = hmacSha256(mediaIndexKey, normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(Locale.ROOT, it) }

    fun gzipBytes(plain: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(plain) }
        return out.toByteArray()
    }

    fun gunzipBytes(compressed: ByteArray): ByteArray =
        GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun createEnvelope(brk: ByteArray, recoveryKey: String): DesktopKeyEnvelope {
        val salt = ByteArray(16).also(rng::nextBytes)
        val iterations = 600_000
        val kek = deriveKek(recoveryKey.trim(), salt, iterations)
        val iv = ByteArray(12).also(rng::nextBytes)
        val slotId = "recovery"
        val slotType = "recovery"
        val aad = "$slotId:$slotType".toByteArray(Charsets.UTF_8)
        val wrapped = aesGcmEncrypt(kek, iv, brk, aad)
        return DesktopKeyEnvelope(
            version = 1,
            slots =
                listOf(
                    DesktopKeySlot(
                        slotId = slotId,
                        slotType = slotType,
                        saltBase64 = b64Enc.encodeToString(salt),
                        ivBase64 = b64Enc.encodeToString(iv),
                        wrappedBrkBase64 = b64Enc.encodeToString(wrapped),
                        iterations = iterations,
                    ),
                ),
        )
    }

    fun unwrapBrk(envelope: DesktopKeyEnvelope, recoveryKey: String): ByteArray {
        val slot =
            envelope.slots.firstOrNull {
                val t = it.slotType.ifBlank { it.type }
                t == "recovery" || t == "passphrase"
            } ?: throw IllegalStateException("No recovery key slot in backup envelope")
        val isStandard = slot.saltBase64.isNotBlank() && slot.wrappedBrkBase64.isNotBlank()
        val salt = b64Dec.decode(if (isStandard) slot.saltBase64 else slot.saltB64)
        val iv = b64Dec.decode(if (isStandard) slot.ivBase64 else slot.ivB64)
        val wrapped = b64Dec.decode(if (isStandard) slot.wrappedBrkBase64 else slot.wrappedBrkB64)
        val iterations = if (isStandard) (if (slot.iterations > 0) slot.iterations else 600_000) else 210_000
        require(iterations in 100_000..5_000_000) { "Invalid PBKDF2 iteration count: $iterations" }
        val kek = deriveKek(recoveryKey.trim(), salt, iterations)
        val aad =
            if (isStandard) {
                "${slot.slotId}:${slot.slotType}".toByteArray(Charsets.UTF_8)
            } else {
                ByteArray(0)
            }
        return try {
            aesGcmDecrypt(kek, iv, wrapped, aad)
        } finally {
            kek.fill(0)
        }
    }

    fun encryptBytes(brk: ByteArray, plaintext: ByteArray): ByteArray {
        val iv = ByteArray(12).also(rng::nextBytes)
        val ct = aesGcmEncrypt(brk, iv, plaintext)
        return iv + ct
    }

    fun decryptBytes(brk: ByteArray, packed: ByteArray): ByteArray {
        require(packed.size > 12) { "Corrupt encrypted backup payload" }
        val iv = packed.copyOfRange(0, 12)
        val ct = packed.copyOfRange(12, packed.size)
        return aesGcmDecrypt(brk, iv, ct)
    }

    private fun deriveKek(passphrase: String, salt: ByteArray, iterations: Int): ByteArray {
        val chars = passphrase.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    private fun aesGcmEncrypt(key: ByteArray, iv: ByteArray, plaintext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    private fun aesGcmDecrypt(key: ByteArray, iv: ByteArray, ciphertext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }
}
