package dev.zophop.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.SettingsStorage
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import dev.zophop.plugin.api.UrlSecurityValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.awt.Desktop
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private object DesktopCloudBackupPrefs {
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
private data class DesktopChatMessageDto(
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
private data class DesktopChatReactionDto(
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

private fun ChatMessageEntity.toDto() =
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

private fun DesktopChatMessageDto.toEntity() =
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

private fun ChatReactionEntity.toDto() =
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

private fun DesktopChatReactionDto.toEntity() =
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
private data class DesktopBackupPayload(
    val exportedAtMs: Long = System.currentTimeMillis(),
    val messages: List<DesktopChatMessageDto> = emptyList(),
    val reactions: List<DesktopChatReactionDto> = emptyList(),
    val workflows: List<Workflow> = emptyList(),
    val preconditions: List<PreconditionEntity> = emptyList(),
)

@Serializable
private data class DesktopBackupManifest(
    val version: Int = 1,
    val payloadObjectKey: String,
    val createdAtMs: Long,
    val messageCount: Int,
)

@Serializable
private data class DesktopCloudSnapshotManifest(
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
)

@Serializable
private data class DesktopBackupConfigBundle(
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
)

internal const val DESKTOP_MAX_SUPPORTED_CLOUD_SCHEMA_VERSION = 1
internal const val DESKTOP_MAX_SUPPORTED_CLOUD_AAD_VERSION = 1
internal const val DESKTOP_MAX_SUPPORTED_BUNDLE_VERSION = 1
internal val DESKTOP_APP_VERSION: String =
    System.getProperty("jpackage.app-version")?.trim()?.takeIf { it.isNotEmpty() } ?: "4.5.0"

private fun parseDesktopVersionParts(version: String): List<Int>? {
    val clean = version.trim().removePrefix("v").substringBefore('-').substringBefore('+')
    if (clean.isEmpty()) return null
    val parts = clean.split('.')
    val parsed = parts.mapNotNull { it.toIntOrNull() }
    return parsed.takeIf { it.size == parts.size && it.isNotEmpty() }
}

private fun isDesktopVersionNewer(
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

class DesktopCloudBackupClient(
    private val http: OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .writeTimeout(5, TimeUnit.MINUTES)
            .build(),
    private val allowInsecurePrivateHttp: () -> Boolean = { false },
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val octetType = "application/octet-stream".toMediaType()

    fun normalizeServerUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        val allowPrivate = allowInsecurePrivateHttp()
        require(UrlSecurityValidator.isValidUrl(trimmed, allowPrivate)) {
            if (allowPrivate) {
                "Server URL must use https:// (http:// is only allowed for localhost/loopback or private/Tailscale hosts)"
            } else {
                "Server URL must use https:// (http:// is only allowed for localhost/loopback; enable \"Allow Private/Local HTTP (Self-Hosted)\" in Settings for private/Tailscale hosts)"
            }
        }
        return trimmed
    }

    fun verifyServerInfo(serverUrl: String, userToken: String): DesktopCloudServerInfo {
        val base = normalizeServerUrl(serverUrl)
        val req = Request.Builder().url("$base/backup/v1/server-info").header("X-Server-Token", userToken).get().build()
        return execJson(req, DesktopCloudServerInfo.serializer())
    }

    fun passwordLogin(serverUrl: String, userToken: String, password: String): DesktopCloudAuthResponse {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"password":${json.encodeToString(password)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/auth/password").header("X-Server-Token", userToken).post(body).build()
        return execJson(req, DesktopCloudAuthResponse.serializer())
    }

    fun recoverEmailBegin(serverUrl: String, userToken: String, handle: String) {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"handle":${json.encodeToString(handle)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/auth/recover/email/begin").header("X-Server-Token", userToken).post(body).build()
        execEmpty(req)
    }

    fun recoverEmailFinish(serverUrl: String, userToken: String, handle: String, code: String): DesktopCloudAuthResponse {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"handle":${json.encodeToString(handle)},"code":${json.encodeToString(code)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/auth/recover/email/finish").header("X-Server-Token", userToken).post(body).build()
        return execJson(req, DesktopCloudAuthResponse.serializer())
    }

    fun sendDeviceHeartbeat(serverUrl: String, userToken: String, deviceId: String, deviceName: String, platform: String) {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"device_id":${json.encodeToString(deviceId)},"device_name":${json.encodeToString(deviceName)},"platform":${json.encodeToString(platform)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/devices/heartbeat").header("X-Server-Token", userToken).put(body).build()
        execEmpty(req)
    }

    fun getEnvelope(serverUrl: String, sessionToken: String): DesktopCloudEnvelopeResponse? {
        val base = normalizeServerUrl(serverUrl)
        val req = Request.Builder().url("$base/backup/v1/envelope").header("Authorization", "Bearer $sessionToken").get().build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 404) return null
            val raw = resp.body.string()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: $raw")
            return json.decodeFromString(DesktopCloudEnvelopeResponse.serializer(), raw)
        }
    }

    fun putEnvelope(
        serverUrl: String,
        sessionToken: String,
        version: Int,
        envelopeJson: String,
        keyMode: String = DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
        serverBrkBase64: String? = null,
    ): DesktopCloudEnvelopeResponse {
        val base = normalizeServerUrl(serverUrl)
        val brkPart =
            if (!serverBrkBase64.isNullOrBlank()) {
                ""","server_brk_base64":${json.encodeToString(serverBrkBase64)}"""
            } else {
                ""
            }
        val body =
            """{"version":$version,"key_mode":${json.encodeToString(keyMode)},"envelope_json":${json.encodeToString(envelopeJson)}$brkPart}"""
                .toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/envelope").header("Authorization", "Bearer $sessionToken").put(body).build()
        return execJson(req, DesktopCloudEnvelopeResponse.serializer())
    }

    fun presignPut(serverUrl: String, sessionToken: String, items: List<DesktopPresignPutItem>): DesktopPresignPutResponse {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"objects":${json.encodeToString(items)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/objects/presign-put").header("Authorization", "Bearer $sessionToken").post(body).build()
        return execJson(req, DesktopPresignPutResponse.serializer())
    }

    fun presignGet(serverUrl: String, sessionToken: String, keys: List<String>): DesktopPresignGetResponse {
        val base = normalizeServerUrl(serverUrl)
        val body = """{"keys":${json.encodeToString(keys)}}""".toRequestBody(jsonType)
        val req = Request.Builder().url("$base/backup/v1/objects/presign-get").header("Authorization", "Bearer $sessionToken").post(body).build()
        return execJson(req, DesktopPresignGetResponse.serializer())
    }

    internal fun resolveTargetUrl(serverUrl: String, target: DesktopPresignedTarget): String {
        val base = normalizeServerUrl(serverUrl)
        return if (target.useRawPath) {
            val rel = target.url
            require(rel.startsWith("/") && !rel.startsWith("//") && !rel.contains("@") && !rel.contains("://")) {
                "Invalid raw upload/download path"
            }
            "$base$rel"
        } else {
            val allowPrivate = allowInsecurePrivateHttp()
            require(UrlSecurityValidator.isValidUrl(target.url, allowPrivate)) {
                if (allowPrivate) {
                    "Presigned target URL must use https:// (http:// only for localhost/loopback or private/Tailscale hosts)"
                } else {
                    "Presigned target URL must use https:// (http:// only for localhost/loopback; enable \"Allow Private/Local HTTP (Self-Hosted)\" in Settings for private/Tailscale hosts)"
                }
            }
            target.url
        }
    }

    fun uploadBytes(serverUrl: String, sessionToken: String, target: DesktopPresignedTarget, bytes: ByteArray) {
        val url = resolveTargetUrl(serverUrl, target)
        val builder = Request.Builder().url(url).put(bytes.toRequestBody(octetType))
        if (target.useRawPath) builder.header("Authorization", "Bearer $sessionToken")
        execEmpty(builder.build())
    }

    fun downloadBytes(serverUrl: String, sessionToken: String, target: DesktopPresignedTarget): ByteArray {
        val url = resolveTargetUrl(serverUrl, target)
        val builder = Request.Builder().url(url).get()
        if (target.useRawPath) builder.header("Authorization", "Bearer $sessionToken")
        http.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: ${resp.message}")
            return resp.body.bytes()
        }
    }

    fun commitSnapshot(
        serverUrl: String,
        sessionToken: String,
        manifestKey: String,
        payloadKey: String,
        chatBytes: Long,
        messageCount: Int,
    ): DesktopSnapshotRecord =
        commitSnapshotObjects(
            serverUrl = serverUrl,
            sessionToken = sessionToken,
            kind = "chats",
            manifestKey = manifestKey,
            objects =
                listOf(
                    DesktopCommitObjectInput(manifestKey, "manifest", 0L),
                    DesktopCommitObjectInput(payloadKey, "chats", chatBytes),
                ),
            chatBytes = chatBytes,
            mediaBytes = 0L,
            messageCount = messageCount,
            mediaCount = 0,
        )

    internal fun commitSnapshotObjects(
        serverUrl: String,
        sessionToken: String,
        kind: String,
        manifestKey: String,
        objects: List<DesktopCommitObjectInput>,
        chatBytes: Long,
        mediaBytes: Long,
        messageCount: Int,
        mediaCount: Int,
        workflowsCount: Int = 0,
        credentialsCount: Int = 0,
        preconditionsCount: Int = 0,
    ): DesktopSnapshotRecord {
        val base = normalizeServerUrl(serverUrl)
        val objsJson = json.encodeToString(objects)
        val body =
            """{"kind":${json.encodeToString(kind)},"manifest_object_key":${json.encodeToString(manifestKey)},"objects":$objsJson,"chat_bytes":$chatBytes,"media_bytes":$mediaBytes,"message_count":$messageCount,"media_count":$mediaCount,"workflows_count":$workflowsCount,"credentials_count":$credentialsCount,"preconditions_count":$preconditionsCount}"""
        val req = Request.Builder().url("$base/backup/v1/snapshots/commit").header("Authorization", "Bearer $sessionToken").post(body.toRequestBody(jsonType)).build()
        return execJson(req, DesktopSnapshotRecord.serializer())
    }

    fun listSnapshots(serverUrl: String, sessionToken: String): List<DesktopSnapshotRecord> {
        val base = normalizeServerUrl(serverUrl)
        val req = Request.Builder().url("$base/backup/v1/snapshots").header("Authorization", "Bearer $sessionToken").get().build()
        return execJson(req, SnapshotsWrapper.serializer()).snapshots.orEmpty()
    }

    fun listSnapshotsPage(
        serverUrl: String,
        sessionToken: String,
        page: Int = 1,
        pageSize: Int = 8,
    ): DesktopSnapshotPage {
        val safePage = page.coerceAtLeast(1)
        val safePageSize = pageSize.coerceIn(1, 100)
        val base = normalizeServerUrl(serverUrl)
        val req =
            Request.Builder()
                .url("$base/backup/v1/snapshots?page=$safePage&page_size=$safePageSize")
                .header("Authorization", "Bearer $sessionToken")
                .get()
                .build()
        val resp = execJson(req, SnapshotsWrapper.serializer())
        val items = resp.snapshots.orEmpty()
        return if (resp.total != null && resp.totalPages != null) {
            DesktopSnapshotPage(
                snapshots = items,
                total = resp.total,
                page = (resp.page ?: safePage).coerceAtLeast(1),
                pageSize = (resp.pageSize ?: safePageSize).coerceAtLeast(1),
                totalPages = resp.totalPages.coerceAtLeast(1),
                hasMore = resp.hasMore ?: ((resp.page ?: safePage) < resp.totalPages),
            )
        } else {
            val sorted = items.sortedWith(compareByDescending<DesktopSnapshotRecord> { it.createdAt }.thenByDescending { it.id })
            val total = sorted.size
            val totalPages = ((total + safePageSize - 1) / safePageSize).coerceAtLeast(1)
            val clampedPage = safePage.coerceAtMost(totalPages)
            val start = (clampedPage - 1) * safePageSize
            val end = (start + safePageSize).coerceAtMost(total)
            DesktopSnapshotPage(
                snapshots = if (start < end) sorted.subList(start, end) else emptyList(),
                total = total,
                page = clampedPage,
                pageSize = safePageSize,
                totalPages = totalPages,
                hasMore = end < total,
            )
        }
    }

    fun deleteSnapshot(serverUrl: String, sessionToken: String, snapshotId: String) {
        val base = normalizeServerUrl(serverUrl)
        val encodedId = java.net.URLEncoder.encode(snapshotId, "UTF-8").replace("+", "%20")
        val req = Request.Builder().url("$base/backup/v1/snapshots/$encodedId").header("Authorization", "Bearer $sessionToken").delete().build()
        execEmpty(req)
    }

    fun getUsage(serverUrl: String, sessionToken: String): DesktopUsageResponse {
        val base = normalizeServerUrl(serverUrl)
        val req = Request.Builder().url("$base/backup/v1/usage").header("Authorization", "Bearer $sessionToken").get().build()
        return execJson(req, DesktopUsageResponse.serializer())
    }

    @Serializable
    private data class SnapshotsWrapper(
        @SerialName("snapshots") val snapshots: List<DesktopSnapshotRecord>? = emptyList(),
        @SerialName("total") val total: Int? = null,
        @SerialName("page") val page: Int? = null,
        @SerialName("page_size") val pageSize: Int? = null,
        @SerialName("total_pages") val totalPages: Int? = null,
        @SerialName("has_more") val hasMore: Boolean? = null,
    )

    private fun <T> execJson(req: Request, serializer: kotlinx.serialization.KSerializer<T>): T {
        http.newCall(req).execute().use { resp ->
            val raw = resp.body.string()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: ${raw.ifBlank { resp.message }}")
            return json.decodeFromString(serializer, raw)
        }
    }

    private fun execEmpty(req: Request) {
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: ${resp.body.string().ifBlank { resp.message }}")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private enum class DesktopBackupSetupStep {
    CONNECT,
    SETUP_MODE,
    UNLOCK_EXISTING,
    CONNECTED,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopCloudBackupCard(
    container: DesktopAppContainer,
    onOpenCredentials: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val prefs: SettingsStorage = container.settingsStorage
    val client =
        remember(container) {
            DesktopCloudBackupClient(
                allowInsecurePrivateHttp = { container.settingsRepository.getSettings().allowInsecureHttp },
            )
        }
    val allCredentials by container.credentialRepository.getAllCredentialsFlow().collectAsState(emptyList())
    val serverCreds =
        remember(allCredentials) {
            allCredentials.filter {
                it.type == CredentialType.BLOB_AUTH &&
                    !it.dataMap["serverUrl"].isNullOrBlank()
            }
        }

    var selectedCredentialId by remember { mutableStateOf(prefs.getString(DesktopCloudBackupPrefs.KEY_CREDENTIAL_ID)) }
    var showCredMenu by remember { mutableStateOf(false) }
    var serverUrl by remember { mutableStateOf(prefs.getString(DesktopCloudBackupPrefs.KEY_SERVER_URL)) }
    var userToken by remember { mutableStateOf(DesktopCloudBackupPrefs.getSecret(prefs, DesktopCloudBackupPrefs.KEY_USER_TOKEN)) }
    var handle by remember { mutableStateOf(prefs.getString(DesktopCloudBackupPrefs.KEY_HANDLE)) }
    var sessionToken by remember { mutableStateOf(DesktopCloudBackupPrefs.getSecret(prefs, DesktopCloudBackupPrefs.KEY_SESSION_TOKEN)) }
    var brkB64 by remember { mutableStateOf(DesktopCloudBackupPrefs.getSecret(prefs, DesktopCloudBackupPrefs.KEY_BRK_B64)) }
    var activeKeyMode by remember {
        mutableStateOf(prefs.getString(DesktopCloudBackupPrefs.KEY_MODE, DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE))
    }
    var envelopeVersion by remember {
        mutableIntStateOf(prefs.getString(DesktopCloudBackupPrefs.KEY_ENVELOPE_VERSION).toIntOrNull() ?: 0)
    }
    var serverSupportsServerManaged by remember { mutableStateOf(true) }
    var schedule by remember { mutableStateOf(prefs.getString(DesktopCloudBackupPrefs.KEY_SCHEDULE, "off")) }

    val selectedCredential =
        remember(serverCreds, selectedCredentialId, serverUrl, userToken) {
            serverCreds.firstOrNull { it.id == selectedCredentialId }
                ?: serverCreds.firstOrNull {
                    it.dataMap["serverUrl"]?.trim()?.trimEnd('/') == serverUrl.trim().trimEnd('/') &&
                        it.dataMap["token"]?.trim() == userToken.trim()
                }
                ?: serverCreds.firstOrNull()
        }

    var step by remember {
        mutableStateOf(
            if (sessionToken.isNotBlank() && brkB64.isNotBlank()) {
                DesktopBackupSetupStep.CONNECTED
            } else {
                DesktopBackupSetupStep.CONNECT
            },
        )
    }
    var pendingEnvelope by remember { mutableStateOf<DesktopCloudEnvelopeResponse?>(null) }
    var selectedSetupMode by remember { mutableStateOf(DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED) }
    var passphraseInput by remember { mutableStateOf("") }
    var passphraseConfirm by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var generatedRecoveryKey by remember { mutableStateOf("") }
    var showPassphraseSwitchForm by remember { mutableStateOf(false) }
    var showResetKeyConfirm by remember { mutableStateOf(false) }

    var serverInfo by remember { mutableStateOf<DesktopCloudServerInfo?>(null) }
    var usage by remember { mutableStateOf<DesktopUsageResponse?>(null) }
    var totalSnapshots by remember { mutableIntStateOf(0) }
    var latestSnapshot by remember { mutableStateOf<DesktopSnapshotRecord?>(null) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    fun clearPassphraseFields() {
        passphraseInput = ""
        passphraseConfirm = ""
        generatedRecoveryKey = ""
        showPassphraseSwitchForm = false
    }

    fun persistConnectedState(
        tok: String,
        brk: ByteArray,
        mode: String,
        version: Int,
    ) {
        val normUrl = serverUrl.trim().trimEnd('/')
        val normTok = userToken.trim()
        val encodedBrk = Base64.getEncoder().encodeToString(brk)
        sessionToken = tok
        brkB64 = encodedBrk
        activeKeyMode = mode
        envelopeVersion = version
        prefs.putString(DesktopCloudBackupPrefs.KEY_SERVER_URL, normUrl)
        DesktopCloudBackupPrefs.putSecret(prefs, DesktopCloudBackupPrefs.KEY_USER_TOKEN, normTok)
        prefs.putString(DesktopCloudBackupPrefs.KEY_HANDLE, handle)
        DesktopCloudBackupPrefs.putSecret(prefs, DesktopCloudBackupPrefs.KEY_SESSION_TOKEN, tok)
        DesktopCloudBackupPrefs.putSecret(prefs, DesktopCloudBackupPrefs.KEY_BRK_B64, encodedBrk)
        prefs.putString(DesktopCloudBackupPrefs.KEY_MODE, mode)
        prefs.putString(DesktopCloudBackupPrefs.KEY_ENVELOPE_VERSION, version.toString())
        clearPassphraseFields()
        pendingEnvelope = null
        step = DesktopBackupSetupStep.CONNECTED
    }

    LaunchedEffect(selectedCredential) {
        val cred = selectedCredential
        if (cred != null) {
            val cUrl = cred.dataMap["serverUrl"].orEmpty().trim().trimEnd('/')
            val cTok = cred.dataMap["token"].orEmpty().trim()
            val serverChanged = serverUrl.isNotBlank() && serverUrl.trim().trimEnd('/') != cUrl
            val credChanged = selectedCredentialId.isNotBlank() && selectedCredentialId != cred.id
            if (serverChanged || credChanged) {
                sessionToken = ""
                brkB64 = ""
                DesktopCloudBackupPrefs.putSecret(prefs, DesktopCloudBackupPrefs.KEY_SESSION_TOKEN, "")
                DesktopCloudBackupPrefs.putSecret(prefs, DesktopCloudBackupPrefs.KEY_BRK_B64, "")
                step = DesktopBackupSetupStep.CONNECT
                statusMsg = "Credential changed — connect and unlock backup key for $cUrl"
            }
            selectedCredentialId = cred.id
            serverUrl = cUrl
            userToken = cTok
            prefs.putString(DesktopCloudBackupPrefs.KEY_CREDENTIAL_ID, cred.id)
            prefs.putString(DesktopCloudBackupPrefs.KEY_SERVER_URL, cUrl)
            DesktopCloudBackupPrefs.putSecret(prefs, DesktopCloudBackupPrefs.KEY_USER_TOKEN, cTok)
        } else {
            serverUrl = ""
            userToken = ""
        }
    }

    suspend fun refreshCloudState() {
        if (serverUrl.isBlank() || sessionToken.isBlank()) return
        runCatching {
            val u = withContext(Dispatchers.IO) { client.getUsage(serverUrl, sessionToken) }
            val page = withContext(Dispatchers.IO) { client.listSnapshotsPage(serverUrl, sessionToken, page = 1, pageSize = 1) }
            usage = u
            totalSnapshots = page.total
            latestSnapshot = page.snapshots.firstOrNull()
        }.onFailure { err ->
            statusMsg = "Could not refresh cloud backup state: ${err.message}"
        }
    }

    LaunchedEffect(sessionToken) {
        if (sessionToken.isNotBlank()) refreshCloudState()
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Cloud & Chat Backup (ZopHop Server + S3)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                if (step == DesktopBackupSetupStep.CONNECTED && sessionToken.isNotBlank() && brkB64.isNotBlank()) {
                    val isEasy = activeKeyMode == DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            if (isEasy) "Connected • Easy Restore" else "Connected • Zero-Knowledge",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            Text(
                "Select a ZopHop Server credential from Vault to back up Desktop chats, workflows, and preconditions using Easy Restore (token-only) or Zero-Knowledge Passphrase (E2EE).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (serverCreds.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "No ZopHop Server credential found in Vault yet. Add one in Credentials to configure backups (no manual override).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                if (onOpenCredentials != null) {
                    Button(
                        onClick = onOpenCredentials,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Set Up Credential in Vault")
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { showCredMenu = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text =
                                selectedCredential?.let { cred ->
                                    val cUrl = cred.dataMap["serverUrl"].orEmpty().trim().trimEnd('/')
                                    if (cUrl.isNotBlank()) "${cred.name} ($cUrl)" else cred.name
                                } ?: "Select ZopHop Server Credential",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                    DropdownMenu(
                        expanded = showCredMenu,
                        onDismissRequest = { showCredMenu = false },
                    ) {
                        serverCreds.forEach { cred ->
                            val cUrl = cred.dataMap["serverUrl"].orEmpty().trim().trimEnd('/')
                            DropdownMenuItem(
                                text = { Text(if (cUrl.isNotBlank()) "${cred.name} — $cUrl" else cred.name) },
                                onClick = {
                                    showCredMenu = false
                                    selectedCredentialId = cred.id
                                    serverUrl = cUrl
                                    userToken = cred.dataMap["token"].orEmpty().trim()
                                    prefs.putString(DesktopCloudBackupPrefs.KEY_CREDENTIAL_ID, cred.id)
                                    prefs.putString(DesktopCloudBackupPrefs.KEY_SERVER_URL, serverUrl)
                                    DesktopCloudBackupPrefs.putSecret(prefs, DesktopCloudBackupPrefs.KEY_USER_TOKEN, userToken)
                                    statusMsg = "Selected Vault credential: ${cred.name}"
                                },
                            )
                        }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !isBusy && serverUrl.isNotBlank() && userToken.isNotBlank(),
                        onClick = {
                            scope.launch {
                                isBusy = true
                                statusMsg = "Testing server connection..."
                                try {
                                    val info = withContext(Dispatchers.IO) { client.verifyServerInfo(serverUrl, userToken) }
                                    serverInfo = info
                                    if (info.handle.isNotBlank()) handle = info.handle
                                    prefs.putString(DesktopCloudBackupPrefs.KEY_SERVER_URL, serverUrl.trim().trimEnd('/'))
                                    DesktopCloudBackupPrefs.putSecret(prefs, DesktopCloudBackupPrefs.KEY_USER_TOKEN, userToken.trim())
                                    prefs.putString(DesktopCloudBackupPrefs.KEY_HANDLE, handle)
                                    val devId = prefs.getString(DesktopCloudBackupPrefs.KEY_DEVICE_ID).ifBlank {
                                        UUID.randomUUID().toString().also { prefs.putString(DesktopCloudBackupPrefs.KEY_DEVICE_ID, it) }
                                    }
                                    val hostName = runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("ZopHop Desktop")
                                    val osName = System.getProperty("os.name").lowercase(Locale.ROOT)
                                    val platform = when {
                                        osName.contains("mac") -> "macos"
                                        osName.contains("win") -> "windows"
                                        else -> "linux"
                                    }
                                    runCatching { withContext(Dispatchers.IO) { client.sendDeviceHeartbeat(serverUrl, userToken, devId, hostName, platform) } }
                                    statusMsg = "Connected (${info.handle}) • Backend: ${info.storageBackend.uppercase()} • Quota: ${formatBytesDesktop(info.quotaBytes)}"
                                } catch (e: Exception) {
                                    statusMsg = "Connection failed: ${e.message}"
                                } finally {
                                    isBusy = false
                                }
                            }
                        },
                    ) {
                        Text("Test Connection")
                    }

                    OutlinedButton(
                        enabled = serverUrl.isNotBlank(),
                        onClick = {
                            val dashUrl = "${serverUrl.trimEnd('/')}/account"
                            runCatching {
                                java.awt.Desktop.getDesktop().browse(URI(dashUrl))
                            }.onFailure {
                                statusMsg = "Could not open browser: ${it.message}"
                            }
                        },
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Dashboard")
                    }
                }
            }

            HorizontalDivider()

            // 2-Step Hybrid Backup Setup / Status
            when (step) {
                DesktopBackupSetupStep.CONNECT -> {
                    Text(
                        "Step 1: Connect with your Server URL & User Token. We'll check your server before asking for any encryption key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        enabled = !isBusy && serverUrl.isNotBlank() && userToken.isNotBlank(),
                        onClick = {
                            scope.launch {
                                isBusy = true
                                statusMsg = "Connecting to server..."
                                try {
                                    val info = withContext(Dispatchers.IO) { client.verifyServerInfo(serverUrl, userToken) }
                                    serverInfo = info
                                    serverSupportsServerManaged = info.serverManagedKeysEnabled
                                    if (info.handle.isNotBlank()) handle = info.handle
                                    val tok = userToken.trim()
                                    val existingEnv = withContext(Dispatchers.IO) { client.getEnvelope(serverUrl, tok) }
                                    if (existingEnv == null || existingEnv.envelopeJson.isBlank()) {
                                        selectedSetupMode =
                                            if (info.serverManagedKeysEnabled) {
                                                DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED
                                            } else {
                                                DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE
                                            }
                                        clearPassphraseFields()
                                        step = DesktopBackupSetupStep.SETUP_MODE
                                        statusMsg = "Connected! Choose how to protect your backups."
                                    } else if (
                                        existingEnv.keyMode == DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED &&
                                        existingEnv.serverBrkBase64.isNotBlank()
                                    ) {
                                        val brk = Base64.getDecoder().decode(existingEnv.serverBrkBase64)
                                        persistConnectedState(
                                            tok = tok,
                                            brk = brk,
                                            mode = DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
                                            version = existingEnv.version,
                                        )
                                        brk.fill(0)
                                        refreshCloudState()
                                        statusMsg = "Connected & unlocked automatically (Easy Restore)."
                                    } else {
                                        pendingEnvelope = existingEnv
                                        clearPassphraseFields()
                                        step = DesktopBackupSetupStep.UNLOCK_EXISTING
                                        statusMsg = "Existing encrypted backup found. Enter your passphrase or recovery key."
                                    }
                                } catch (e: Exception) {
                                    statusMsg = "Connect failed: ${e.message}"
                                } finally {
                                    isBusy = false
                                }
                            }
                        },
                    ) {
                        Text(if (isBusy) "Connecting..." else "Connect")
                    }
                }

                DesktopBackupSetupStep.SETUP_MODE -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Step 2: Choose Backup Encryption", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    if (serverSupportsServerManaged) {
                        DesktopKeyModeOptionCard(
                            selected = selectedSetupMode == DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
                            title = "Easy Restore (Server-Managed)",
                            badge = "Recommended",
                            description = "No passphrase or recovery key to save. Your User Token unlocks backups on any device. Server stores an encrypted copy of the key.",
                            onClick = { selectedSetupMode = DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED },
                        )
                    }
                    DesktopKeyModeOptionCard(
                        selected = selectedSetupMode == DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
                        title = "Zero-Knowledge Passphrase (E2EE)",
                        badge = "Strict",
                        description = "Only you can decrypt backups. The server never sees your key. Losing your passphrase permanently locks backups.",
                        onClick = { selectedSetupMode = DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE },
                    )
                    if (selectedSetupMode == DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE) {
                        DesktopPassphraseEditorBlock(
                            passphrase = passphraseInput,
                            confirmPassphrase = passphraseConfirm,
                            showPassphrase = showPassphrase,
                            generatedRecoveryKey = generatedRecoveryKey,
                            onPassphraseChange = { passphraseInput = it },
                            onConfirmChange = { passphraseConfirm = it },
                            onToggleShow = { showPassphrase = !showPassphrase },
                            onGenerateKey = {
                                val rec = DesktopCloudBackupCrypto.generateRecoveryKey()
                                generatedRecoveryKey = rec
                                passphraseInput = rec
                                passphraseConfirm = rec
                            },
                            onCopyGenerated = {
                                clipboard.setText(AnnotatedString(generatedRecoveryKey))
                                statusMsg = "Recovery key copied to clipboard."
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = {
                                clearPassphraseFields()
                                step = DesktopBackupSetupStep.CONNECT
                            },
                        ) { Text("Back") }
                        Button(
                            enabled =
                                !isBusy &&
                                    (
                                        selectedSetupMode == DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED ||
                                            (passphraseInput.isNotBlank() && passphraseInput == passphraseConfirm)
                                    ),
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    try {
                                        val tok = userToken.trim()
                                        val newBrk = DesktopCloudBackupCrypto.randomBrk()
                                        if (selectedSetupMode == DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED) {
                                            val brkStr = Base64.getEncoder().encodeToString(newBrk)
                                            val emptyEnvJson = AppJson.encodeToString(DesktopKeyEnvelope(version = 1))
                                            val saved =
                                                withContext(Dispatchers.IO) {
                                                    client.putEnvelope(
                                                        serverUrl = serverUrl,
                                                        sessionToken = tok,
                                                        version = 0,
                                                        envelopeJson = emptyEnvJson,
                                                        keyMode = DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
                                                        serverBrkBase64 = brkStr,
                                                    )
                                                }
                                            persistConnectedState(tok, newBrk, DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED, saved.version)
                                            statusMsg = "Backup ready! Easy Restore is enabled."
                                        } else {
                                            val secret = passphraseInput.trim()
                                            val envJson =
                                                withContext(Dispatchers.Default) {
                                                    val env = DesktopCloudBackupCrypto.createEnvelope(newBrk, secret)
                                                    AppJson.encodeToString(env)
                                                }
                                            val saved =
                                                withContext(Dispatchers.IO) {
                                                    client.putEnvelope(
                                                        serverUrl = serverUrl,
                                                        sessionToken = tok,
                                                        version = 0,
                                                        envelopeJson = envJson,
                                                        keyMode = DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
                                                    )
                                                }
                                            persistConnectedState(tok, newBrk, DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE, saved.version)
                                            statusMsg = "Zero-Knowledge E2EE backup enabled."
                                        }
                                        newBrk.fill(0)
                                        refreshCloudState()
                                    } catch (e: Exception) {
                                        statusMsg = "Setup failed: ${e.message}"
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            },
                        ) {
                            Text(
                                if (selectedSetupMode == DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED) {
                                    "Enable Easy Restore"
                                } else {
                                    "Encrypt & Connect"
                                },
                            )
                        }
                    }
                }

                DesktopBackupSetupStep.UNLOCK_EXISTING -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Step 2: Unlock Existing Backup", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "An encrypted backup already exists on this server. Enter your Backup Passphrase or Recovery Key to unlock it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = passphraseInput,
                        onValueChange = { passphraseInput = it },
                        label = { Text("Backup Passphrase / Recovery Key") },
                        visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassphrase = !showPassphrase }) {
                                Icon(if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = "Toggle passphrase")
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = {
                                clearPassphraseFields()
                                pendingEnvelope = null
                                step = DesktopBackupSetupStep.CONNECT
                            },
                        ) { Text("Back") }
                        Button(
                            enabled = !isBusy && passphraseInput.isNotBlank(),
                            onClick = {
                                val existingEnv = pendingEnvelope ?: return@Button
                                val secret = passphraseInput.trim()
                                scope.launch {
                                    isBusy = true
                                    try {
                                        val brk =
                                            withContext(Dispatchers.Default) {
                                                val env =
                                                    AppJson.decodeFromString(
                                                        DesktopKeyEnvelope.serializer(),
                                                        existingEnv.envelopeJson,
                                                    )
                                                DesktopCloudBackupCrypto.unwrapBrk(env, secret)
                                            }
                                        persistConnectedState(
                                            tok = userToken.trim(),
                                            brk = brk,
                                            mode = DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
                                            version = existingEnv.version,
                                        )
                                        brk.fill(0)
                                        refreshCloudState()
                                        statusMsg = "Backup encryption unlocked."
                                    } catch (e: Exception) {
                                        statusMsg = "Unlock failed: ${e.message}"
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            },
                        ) { Text(if (isBusy) "Unlocking..." else "Unlock Backup") }
                        TextButton(enabled = !isBusy, onClick = { showResetKeyConfirm = true }) {
                            Text("Forgot passphrase? Reset Key")
                        }
                    }
                }

                DesktopBackupSetupStep.CONNECTED -> {
                    val isEasy = activeKeyMode == DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = { showPassphraseSwitchForm = !showPassphraseSwitchForm },
                        ) {
                            Text(if (isEasy) "Switch to Passphrase E2EE" else "Change Passphrase")
                        }
                        if (!isEasy && serverSupportsServerManaged) {
                            OutlinedButton(
                                enabled = !isBusy,
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        try {
                                            val brk = Base64.getDecoder().decode(brkB64)
                                            val latest = withContext(Dispatchers.IO) { client.getEnvelope(serverUrl, sessionToken) }
                                            val emptyEnvJson = AppJson.encodeToString(DesktopKeyEnvelope(version = 1))
                                            val saved =
                                                withContext(Dispatchers.IO) {
                                                    client.putEnvelope(
                                                        serverUrl = serverUrl,
                                                        sessionToken = sessionToken,
                                                        version = latest?.version ?: envelopeVersion,
                                                        envelopeJson = emptyEnvJson,
                                                        keyMode = DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
                                                        serverBrkBase64 = Base64.getEncoder().encodeToString(brk),
                                                    )
                                                }
                                            persistConnectedState(sessionToken, brk, DesktopCloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED, saved.version)
                                            brk.fill(0)
                                            statusMsg = "Switched to Easy Restore. Existing backups remain intact."
                                        } catch (e: Exception) {
                                            statusMsg = "Switch failed: ${e.message}"
                                        } finally {
                                            isBusy = false
                                        }
                                    }
                                },
                            ) { Text("Switch to Easy Restore") }
                        }
                        TextButton(
                            enabled = !isBusy,
                            onClick = {
                                clearPassphraseFields()
                                step = DesktopBackupSetupStep.CONNECT
                            },
                        ) { Text("Reconnect") }
                        TextButton(enabled = !isBusy, onClick = { showResetKeyConfirm = true }) {
                            Text("Reset Key")
                        }
                    }

                    if (showPassphraseSwitchForm) {
                        DesktopPassphraseEditorBlock(
                            passphrase = passphraseInput,
                            confirmPassphrase = passphraseConfirm,
                            showPassphrase = showPassphrase,
                            generatedRecoveryKey = generatedRecoveryKey,
                            onPassphraseChange = { passphraseInput = it },
                            onConfirmChange = { passphraseConfirm = it },
                            onToggleShow = { showPassphrase = !showPassphrase },
                            onGenerateKey = {
                                val rec = DesktopCloudBackupCrypto.generateRecoveryKey()
                                generatedRecoveryKey = rec
                                passphraseInput = rec
                                passphraseConfirm = rec
                            },
                            onCopyGenerated = {
                                clipboard.setText(AnnotatedString(generatedRecoveryKey))
                                statusMsg = "Recovery key copied to clipboard."
                            },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { clearPassphraseFields() }) { Text("Cancel") }
                            Button(
                                enabled = !isBusy && passphraseInput.isNotBlank() && passphraseInput == passphraseConfirm,
                                onClick = {
                                    val secret = passphraseInput.trim()
                                    scope.launch {
                                        isBusy = true
                                        try {
                                            val brk = Base64.getDecoder().decode(brkB64)
                                            val latest = withContext(Dispatchers.IO) { client.getEnvelope(serverUrl, sessionToken) }
                                            val envJson =
                                                withContext(Dispatchers.Default) {
                                                    val env = DesktopCloudBackupCrypto.createEnvelope(brk, secret)
                                                    AppJson.encodeToString(env)
                                                }
                                            val saved =
                                                withContext(Dispatchers.IO) {
                                                    client.putEnvelope(
                                                        serverUrl = serverUrl,
                                                        sessionToken = sessionToken,
                                                        version = latest?.version ?: envelopeVersion,
                                                        envelopeJson = envJson,
                                                        keyMode = DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
                                                    )
                                                }
                                            persistConnectedState(sessionToken, brk, DesktopCloudEnvelopeResponse.KEY_MODE_PASSPHRASE, saved.version)
                                            brk.fill(0)
                                            statusMsg = "Switched to Zero-Knowledge E2EE. Server key copy deleted."
                                        } catch (e: Exception) {
                                            statusMsg = "Update failed: ${e.message}"
                                        } finally {
                                            isBusy = false
                                        }
                                    }
                                },
                            ) { Text("Save Passphrase") }
                        }
                    }
                }
            }

            if (showResetKeyConfirm) {
                AlertDialog(
                    onDismissRequest = { showResetKeyConfirm = false },
                    title = { Text("Reset Cloud Backup Key?") },
                    text = {
                        Text("This replaces your backup encryption key on the server. Previously uploaded snapshots encrypted with your old key will no longer be decryptable.")
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                showResetKeyConfirm = false
                                clearPassphraseFields()
                                step = DesktopBackupSetupStep.SETUP_MODE
                                statusMsg = "Choose a new encryption mode to replace your backup key."
                            },
                        ) { Text("Continue") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showResetKeyConfirm = false }) { Text("Cancel") }
                    },
                )
            }

            if (step == DesktopBackupSetupStep.CONNECTED && sessionToken.isNotBlank() && brkB64.isNotBlank()) {
                HorizontalDivider()

                usage?.let { u ->
                    val frac = if (u.quotaBytes > 0L) (u.usedBytes.toFloat() / u.quotaBytes.toFloat()).coerceIn(0f, 1f) else 0f
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Cloud Storage: ${formatBytesDesktop(u.usedBytes)} / ${if (u.quotaBytes > 0L) formatBytesDesktop(u.quotaBytes) else "Unlimited"}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        if (u.quotaBytes > 0L) {
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }

                val lastSyncMs = prefs.getString(DesktopCloudBackupPrefs.KEY_LAST_SYNC_MS).toLongOrNull() ?: 0L
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text =
                            if (lastSyncMs > 0L) {
                                val whenText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(lastSyncMs))
                                val lastBytes = prefs.getString(DesktopCloudBackupPrefs.KEY_LAST_SYNC_BYTES).toLongOrNull() ?: 0L
                                val lastMsgs = prefs.getString(DesktopCloudBackupPrefs.KEY_LAST_SYNC_MESSAGES).toIntOrNull() ?: 0
                                val lastWfs = prefs.getString(DesktopCloudBackupPrefs.KEY_LAST_SYNC_WORKFLOWS).toIntOrNull() ?: 0
                                val details =
                                    if (lastBytes > 0L) {
                                        " • ${formatBytesDesktop(lastBytes)} ($lastMsgs messages, $lastWfs workflows)"
                                    } else {
                                        ""
                                    }
                                "Last backup: $whenText$details"
                            } else {
                                "Last backup: No backup completed yet"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Schedule:", style = MaterialTheme.typography.labelMedium)
                    listOf("off" to "Off", "daily" to "Daily", "weekly" to "Weekly").forEach { (id, label) ->
                        FilterChip(
                            selected = schedule == id,
                            onClick = {
                                schedule = id
                                prefs.putString(DesktopCloudBackupPrefs.KEY_SCHEDULE, id)
                                if (id != "off") {
                                    DesktopCloudBackupScheduler.start(container)
                                }
                            },
                            label = { Text(label) },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        enabled = !isBusy,
                        onClick = {
                            scope.launch {
                                isBusy = true
                                statusMsg = "Encrypting & uploading backup..."
                                try {
                                    val summary = performDesktopCloudBackup(container, client)
                                    refreshCloudState()
                                    statusMsg = summary
                                } catch (e: Exception) {
                                    statusMsg = "Backup failed: ${e.message}"
                                } finally {
                                    isBusy = false
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Back Up Now")
                    }
                }
                if (schedule != "off") {
                    val lastMs = prefs.getString(DesktopCloudBackupPrefs.KEY_LAST_SYNC_MS).toLongOrNull() ?: 0L
                    val intervalMs = if (schedule == "daily") 86_400_000L else 7L * 86_400_000L
                    val nextMs = if (lastMs > 0L) lastMs + intervalMs else 0L
                    val schedText =
                        if (nextMs > System.currentTimeMillis()) {
                            "Next automatic backup: ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(nextMs))}"
                        } else {
                            "Automatic backup due soon (checks every 15 min)"
                        }
                    Text(
                        text = schedText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text =
                                    if (totalSnapshots > 0) {
                                        "Available Backups ($totalSnapshots)"
                                    } else {
                                        "Available Backups"
                                    },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val latest = latestSnapshot
                            Text(
                                text =
                                    if (latest != null) {
                                        val whenText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(desktopSnapshotCreatedAtMs(latest.createdAt)))
                                        "Latest: ${latest.kind.uppercase()} • $whenText • ${latest.messageCount} msgs • ${formatBytesDesktop(latest.chatBytes + latest.mediaBytes)}"
                                    } else {
                                        "Browse backup history on server to restore"
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        OutlinedButton(
                            enabled = !isBusy && serverUrl.isNotBlank() && sessionToken.isNotBlank(),
                            onClick = { showHistoryDialog = true },
                        ) {
                            Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restore Backup")
                        }
                    }
                }
            }

            statusMsg?.let { msg ->
                Spacer(Modifier.height(2.dp))
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }

    if (showHistoryDialog) {
        DesktopSnapshotHistoryDialog(
            loadPage = { page, pageSize ->
                withContext(Dispatchers.IO) { client.listSnapshotsPage(serverUrl, sessionToken, page, pageSize) }
            },
            onRestoreSnapshot = { snap ->
                val brk = Base64.getDecoder().decode(brkB64)
                try {
                    withContext(Dispatchers.IO) {
                        restoreDesktopCloudSnapshot(container, client, serverUrl, sessionToken, brk, snap)
                    }
                } finally {
                    brk.fill(0)
                }
            },
            onRestoreComplete = { msg ->
                statusMsg = msg
                showHistoryDialog = false
            },
            onDeleteSnapshot = { snap ->
                withContext(Dispatchers.IO) { client.deleteSnapshot(serverUrl, sessionToken, snap.id) }
                refreshCloudState()
            },
            onDismiss = { showHistoryDialog = false },
        )
    }
}

private fun formatBytesDesktop(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KiB", "MiB", "GiB", "TiB")
    var v = bytes.toDouble() / 1024.0
    var idx = 0
    while (v >= 1024.0 && idx < units.lastIndex) {
        v /= 1024.0
        idx++
    }
    return String.format(Locale.US, "%.1f %s", v, units[idx])
}

private fun desktopSnapshotCreatedAtMs(createdAt: Long): Long =
    if (createdAt in 1L until 10_000_000_000L) createdAt * 1000L else createdAt

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopSnapshotHistoryDialog(
    loadPage: suspend (page: Int, pageSize: Int) -> DesktopSnapshotPage,
    onRestoreSnapshot: suspend (DesktopSnapshotRecord) -> String,
    onRestoreComplete: (String) -> Unit,
    onDeleteSnapshot: suspend (DesktopSnapshotRecord) -> Unit,
    onDismiss: () -> Unit,
) {
    val pageSize = 8
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    var currentPage by remember { mutableIntStateOf(1) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var pageData by remember { mutableStateOf<DesktopSnapshotPage?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var actionSnapshotId by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<DesktopSnapshotRecord?>(null) }

    LaunchedEffect(currentPage, reloadKey) {
        isLoading = true
        errorMsg = null
        runCatching { loadPage(currentPage, pageSize) }
            .onSuccess { resp ->
                pageData = resp
                if (resp.page != currentPage) currentPage = resp.page
            }.onFailure { err ->
                errorMsg = err.message ?: "Failed to load snapshots"
            }
        isLoading = false
    }

    val total = pageData?.total ?: 0
    val totalPages = (pageData?.totalPages ?: 1).coerceAtLeast(1)
    val itemsList = pageData?.snapshots.orEmpty()
    val isActionBusy = actionSnapshotId != null

    Dialog(onDismissRequest = { if (!isActionBusy) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = cs.surface,
            tonalElevation = 6.dp,
            modifier =
                Modifier
                    .widthIn(min = 480.dp, max = 680.dp)
                    .heightIn(min = 280.dp, max = 560.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Default.History, contentDescription = null, tint = cs.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Restore Cloud Backup",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text =
                                if (pageData != null) {
                                    "$total backup${if (total == 1) "" else "s"} available • newest first"
                                } else {
                                    "Choose a snapshot to restore"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(enabled = !isLoading && !isActionBusy, onClick = { reloadKey++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh history")
                    }
                    IconButton(enabled = !isActionBusy, onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                HorizontalDivider()

                actionError?.let { err ->
                    Surface(
                        color = cs.errorContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 180.dp),
                ) {
                    when {
                        isLoading -> {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                Text("Loading backup history…", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                        }
                        errorMsg != null -> {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(errorMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = cs.error)
                                OutlinedButton(onClick = { reloadKey++ }) {
                                    Text("Retry")
                                }
                            }
                        }
                        itemsList.isEmpty() -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("No cloud snapshots available yet.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                itemsIndexed(itemsList, key = { _, s -> s.id.ifBlank { "${s.createdAt}-${s.manifestObjectKey}" } }) { idx, snap ->
                                    val isLatest = currentPage == 1 && idx == 0
                                    val isRowBusy = actionSnapshotId == snap.id
                                    val totalBytes = (snap.chatBytes + snap.mediaBytes).coerceAtLeast(0L)
                                    val createdMs = desktopSnapshotCreatedAtMs(snap.createdAt)
                                    val dateText = if (createdMs > 0L) dateFmt.format(Date(createdMs)) else snap.id.take(12)
                                    val stats =
                                        buildList {
                                            add("${snap.messageCount} msgs")
                                            if (snap.mediaCount > 0) add("${snap.mediaCount} media")
                                            if (snap.workflowsCount > 0) add("${snap.workflowsCount} workflows")
                                            if (snap.credentialsCount > 0) add("${snap.credentialsCount} creds")
                                            if (snap.preconditionsCount > 0) add("${snap.preconditionsCount} preconds")
                                            if (totalBytes > 0L) add(formatBytesDesktop(totalBytes))
                                        }

                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = cs.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Surface(shape = RoundedCornerShape(6.dp), color = cs.secondaryContainer) {
                                                        Text(
                                                            snap.kind.uppercase(Locale.US),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = cs.onSecondaryContainer,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        )
                                                    }
                                                    if (isLatest) {
                                                        Surface(shape = RoundedCornerShape(6.dp), color = cs.primaryContainer) {
                                                            Text(
                                                                "Latest",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = cs.onPrimaryContainer,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        dateText,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                                Text(
                                                    text = stats.joinToString(" • "),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = cs.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            OutlinedButton(
                                                enabled = !isActionBusy,
                                                onClick = {
                                                    actionError = null
                                                    actionSnapshotId = snap.id
                                                    scope.launch {
                                                        runCatching { onRestoreSnapshot(snap) }
                                                            .onSuccess { msg -> onRestoreComplete(msg) }
                                                            .onFailure { err -> actionError = "Restore failed: ${err.message}" }
                                                        actionSnapshotId = null
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            ) {
                                                if (isRowBusy) {
                                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                                } else {
                                                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Restore")
                                                }
                                            }
                                            IconButton(
                                                enabled = !isActionBusy,
                                                onClick = { pendingDelete = snap },
                                            ) {
                                                Icon(Icons.Default.Delete, contentDescription = "Delete snapshot")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (totalPages > 1 || currentPage > 1) {
                        TextButton(
                            enabled = !isLoading && !isActionBusy && currentPage > 1,
                            onClick = { currentPage = (currentPage - 1).coerceAtLeast(1) },
                        ) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("Prev")
                        }
                        Text(
                            text = "Page $currentPage of $totalPages ($total total)",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                        TextButton(
                            enabled = !isLoading && !isActionBusy && currentPage < totalPages,
                            onClick = { currentPage = (currentPage + 1).coerceAtMost(totalPages) },
                        ) {
                            Text("Next")
                            Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                        TextButton(enabled = !isActionBusy, onClick = onDismiss) {
                            Text("Close")
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { delSnap ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete Backup Snapshot?") },
            text = {
                Text("This permanently deletes snapshot ${delSnap.id.take(12)} and any unreferenced encrypted chunks from the server.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error),
                    onClick = {
                        pendingDelete = null
                        actionError = null
                        actionSnapshotId = delSnap.id
                        scope.launch {
                            runCatching { onDeleteSnapshot(delSnap) }
                                .onSuccess { reloadKey++ }
                                .onFailure { err -> actionError = "Failed to delete snapshot: ${err.message}" }
                            actionSnapshotId = null
                        }
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

internal suspend fun restoreDesktopCloudSnapshot(
    container: DesktopAppContainer,
    client: DesktopCloudBackupClient,
    serverUrl: String,
    sessionToken: String,
    brk: ByteArray,
    snap: DesktopSnapshotRecord,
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
            if (manifestV2.configObjectKey.isNotBlank()) {
                val cfgTarget = client.presignGet(serverUrl, sessionToken, listOf(manifestV2.configObjectKey)).downloadUrls.firstOrNull()
                if (cfgTarget != null) {
                    val cfgPlain = DesktopCloudBackupCrypto.decryptBytes(configKey, client.downloadBytes(serverUrl, sessionToken, cfgTarget)).toString(Charsets.UTF_8)
                    val bundle = AppJson.decodeFromString(DesktopBackupConfigBundle.serializer(), cfgPlain)
                    validateDesktopBundleVersion(bundle.version, minAppVersion = bundle.minAppVersion)
                    bundle.workflows.forEach { container.workflowRepository.saveWorkflow(it) }
                    bundle.credentials.forEach { container.credentialRepository.saveCredential(it) }
                    bundle.preconditions.forEach { container.preconditionRepository.savePrecondition(it) }
                    restoredWfs = bundle.workflows.size
                    restoredCreds = bundle.credentials.size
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
            return "Restored $restoredMsgs messages, $restoredWfs workflows & $restoredCreds credentials"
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
        val isEmptyFirstBackup =
            previousManifest == null &&
                msgs.isEmpty() &&
                reacts.isEmpty() &&
                wfs.isEmpty() &&
                creds.isEmpty() &&
                pcs.isEmpty()
        val isUnchanged =
            previousManifest != null &&
                previousManifest.configObjectKey == configObjKey &&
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

@Composable
private fun DesktopKeyModeOptionCard(
    selected: Boolean,
    title: String,
    badge: String,
    description: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color =
            if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DesktopPassphraseEditorBlock(
    passphrase: String,
    confirmPassphrase: String,
    showPassphrase: Boolean,
    generatedRecoveryKey: String,
    onPassphraseChange: (String) -> Unit,
    onConfirmChange: (String) -> Unit,
    onToggleShow: () -> Unit,
    onGenerateKey: () -> Unit,
    onCopyGenerated: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = passphrase,
                onValueChange = onPassphraseChange,
                label = { Text("Backup Passphrase") },
                visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = onToggleShow) {
                        Icon(
                            imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Toggle passphrase",
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = confirmPassphrase,
                onValueChange = onConfirmChange,
                label = { Text("Confirm Passphrase") },
                isError = confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase,
                supportingText =
                    if (confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase) {
                        { Text("Passphrases do not match") }
                    } else {
                        null
                    },
                visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        TextButton(onClick = onGenerateKey) {
            Text("Generate random Recovery Key instead")
        }
        if (generatedRecoveryKey.isNotBlank()) {
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Save this Recovery Key:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(generatedRecoveryKey, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                    IconButton(onClick = onCopyGenerated) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy recovery key")
                    }
                }
            }
        }
    }
}
