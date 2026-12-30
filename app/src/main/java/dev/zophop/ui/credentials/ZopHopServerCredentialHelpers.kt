package dev.zophop.ui.credentials

import android.content.SharedPreferences
import android.util.Base64
import dev.zophop.data.DatabaseEncryption
import dev.zophop.domain.model.Credential
import dev.zophop.feature.backup.BackupEnvelopeCrypto
import dev.zophop.feature.backup.BackupKeyEnvelope
import dev.zophop.feature.backup.CloudEnvelopeResponse
import dev.zophop.worker.backup.CloudBackupPrefs
import java.net.URI
import java.util.Locale

internal fun saveCloudCredentials(
    prefs: SharedPreferences,
    serverUrl: String,
    serverToken: String,
    handle: String,
    sessionToken: String,
    brk: ByteArray,
    credentialId: String? = null,
    keyMode: String = CloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
    envelopeVersion: Int = 0,
) {
    val brkB64 = Base64.encodeToString(brk, Base64.NO_WRAP)
    val editor =
        prefs.edit()
            .putString(CloudBackupPrefs.KEY_SERVER_URL, serverUrl.trim())
            .putString(CloudBackupPrefs.KEY_SERVER_TOKEN_ENC, DatabaseEncryption.encrypt(serverToken))
            .putString(CloudBackupPrefs.KEY_HANDLE, handle.trim())
            .putString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, DatabaseEncryption.encrypt(sessionToken))
            .putString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, DatabaseEncryption.encrypt(brkB64))
            .putString(CloudBackupPrefs.KEY_MODE, keyMode)
            .putInt(CloudBackupPrefs.KEY_ENVELOPE_VERSION, envelopeVersion)
    if (!credentialId.isNullOrBlank()) {
        editor.putString(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, credentialId)
    }
    editor.apply()
}

internal fun unwrapBrk(
    envelope: BackupKeyEnvelope,
    recoveryPassphrase: String,
): ByteArray {
    if (recoveryPassphrase.isNotBlank()) {
        val recSlot =
            envelope.slots.firstOrNull { it.slotType == BackupEnvelopeCrypto.SLOT_TYPE_RECOVERY }
                ?: throw SecurityException("No recovery slot found")
        return BackupEnvelopeCrypto.unwrapKeySlotWithPassphrase(recSlot, recoveryPassphrase)
    }
    throw SecurityException("Enter your Backup Passphrase or Recovery Key to unlock your existing backup")
}

internal fun resolveBackupServerUrl(cred: Credential): String {
    val raw =
        listOf("serverUrl", "relayUrl", "url", "baseUrl", "endpoint")
            .firstNotNullOfOrNull { key -> cred.dataMap[key]?.trim()?.takeIf { it.isNotBlank() } }
            .orEmpty()
    if (raw.isBlank()) return ""
    return if (raw.startsWith("ws://", ignoreCase = true) || raw.startsWith("wss://", ignoreCase = true)) {
        deriveHttpsBase(raw)
    } else {
        raw.trimEnd('/')
    }
}

internal fun resolveBackupServerToken(cred: Credential): String {
    val raw =
        listOf("token", "authToken", "bearerToken", "secret", "password", "headerValue")
            .firstNotNullOfOrNull { key -> cred.dataMap[key]?.trim()?.takeIf { it.isNotBlank() } }
            .orEmpty()
    return if (raw.isNotBlank()) DatabaseEncryption.decrypt(raw) else ""
}

private fun deriveHttpsBase(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    return if (trimmed.isBlank()) {
        ""
    } else {
        runCatching {
            val uri = URI.create(trimmed)
            val scheme =
                when (uri.scheme?.lowercase(Locale.ROOT)) {
                    "wss", "https" -> "https"
                    "ws", "http" -> "http"
                    else -> null
                }
            val host = uri.host?.takeIf { it.isNotBlank() }
            if (scheme != null && host != null) {
                val portPart = if (uri.port > 0) ":${uri.port}" else ""
                "$scheme://$host$portPart"
            } else {
                ""
            }
        }.getOrDefault("")
    }
}
