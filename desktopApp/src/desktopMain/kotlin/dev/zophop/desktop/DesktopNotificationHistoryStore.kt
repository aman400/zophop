package dev.zophop.desktop

import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.p2p.CompanionNotificationPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

@Serializable
data class CompanionNotificationRecord(
    val id: String,
    val title: String,
    val body: String,
    val otpCode: String = "",
    val workflowId: String = "",
    val workflowName: String = "",
    val sourceDeviceName: String = "",
    val timestampMs: Long,
    val isRead: Boolean = false,
)

/**
 * Persists companion workflow notifications on Desktop and auto-extracts OTP codes
 * so users can review history and copy OTPs with one click.
 */
class DesktopNotificationHistoryStore(
    initialStorageDir: File,
) {
    private val lock = Any()

    @Volatile
    private var historyFile: File = File(initialStorageDir, FILE_NAME)

    private val _notifications = MutableStateFlow<List<CompanionNotificationRecord>>(emptyList())
    val notifications: StateFlow<List<CompanionNotificationRecord>> = _notifications.asStateFlow()

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    init {
        loadFromDisk()
    }

    fun reload(storageDir: File) {
        synchronized(lock) {
            historyFile = File(storageDir, FILE_NAME)
            loadFromDiskLocked()
        }
    }

    fun record(payload: CompanionNotificationPayload): CompanionNotificationRecord {
        val resolvedOtp = extractOtpCode(title = payload.title, body = payload.body, explicitOtp = payload.otpCode)
        val entry =
            CompanionNotificationRecord(
                id = payload.notificationId,
                title = payload.title.ifBlank { "ZopHop Alert" },
                body = payload.body,
                otpCode = resolvedOtp,
                workflowId = payload.workflowId,
                workflowName = payload.workflowName,
                sourceDeviceName = payload.sourceDeviceName,
                timestampMs = payload.timestampMs,
                isRead = false,
            )
        synchronized(lock) {
            val current = _notifications.value
            if (current.any { it.id == entry.id }) {
                return current.first { it.id == entry.id }
            }
            val updated = (listOf(entry) + current).take(MAX_RECORDS)
            updateAndPersistLocked(updated)
        }
        return entry
    }

    fun markRead(id: String) {
        synchronized(lock) {
            val updated =
                _notifications.value.map { item ->
                    if (item.id == id && !item.isRead) item.copy(isRead = true) else item
                }
            updateAndPersistLocked(updated)
        }
    }

    fun markAllRead() {
        synchronized(lock) {
            val updated = _notifications.value.map { if (it.isRead) it else it.copy(isRead = true) }
            updateAndPersistLocked(updated)
        }
    }

    fun delete(id: String) {
        synchronized(lock) {
            val updated = _notifications.value.filterNot { it.id == id }
            updateAndPersistLocked(updated)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            updateAndPersistLocked(emptyList())
        }
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            loadFromDiskLocked()
        }
    }

    private fun loadFromDiskLocked() {
        val file = historyFile
        if (!file.exists()) {
            _notifications.value = emptyList()
            _unreadCount.value = 0
            return
        }
        val parsed =
            runCatching {
                AppJson.decodeFromString<List<CompanionNotificationRecord>>(file.readText())
            }.getOrDefault(emptyList())
        _notifications.value = parsed.sortedByDescending { it.timestampMs }.take(MAX_RECORDS)
        _unreadCount.value = _notifications.value.count { !it.isRead }
    }

    private fun updateAndPersistLocked(updated: List<CompanionNotificationRecord>) {
        _notifications.value = updated
        _unreadCount.value = updated.count { !it.isRead }
        runCatching {
            historyFile.parentFile?.mkdirs()
            historyFile.writeText(AppJson.encodeToString(updated))
        }
    }

    companion object {
        private const val FILE_NAME = "companion_notifications.json"
        private const val MAX_RECORDS = 500

        private val KEYWORD_OTP_REGEX =
            Regex(
                """(?i)(?:otp|one[- ]?time\s*(?:password|passcode|code)|verification\s*code|security\s*code|passcode|pin|code)\s*(?:is|:|-)?\s*([A-Za-z0-9]{4,8}|[0-9]{3}-[0-9]{3})\b""",
            )
        private val STANDALONE_DIGIT_OTP_REGEX = Regex("""\b(\d{4,8})\b""")

        fun extractOtpCode(
            title: String,
            body: String,
            explicitOtp: String = "",
        ): String {
            val trimmedExplicit = explicitOtp.trim()
            if (trimmedExplicit.isNotEmpty()) return trimmedExplicit

            val combined = "$title\n$body"
            val keywordMatch = KEYWORD_OTP_REGEX.find(combined)?.groupValues?.getOrNull(1)?.trim()
            if (!keywordMatch.isNullOrBlank() && keywordMatch.any { it.isDigit() }) {
                return keywordMatch
            }
            return STANDALONE_DIGIT_OTP_REGEX.find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }
    }
}
