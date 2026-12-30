@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.credentials

import android.content.SharedPreferences
import android.util.Base64
import androidx.compose.ui.graphics.Color
import dev.zophop.data.DatabaseEncryption
import dev.zophop.domain.model.AppJson
import dev.zophop.feature.backup.BackupEnvelopeCrypto
import dev.zophop.feature.backup.BackupKeyEnvelope
import dev.zophop.feature.backup.CloudBackupClient
import dev.zophop.feature.backup.CloudEnvelopeResponse
import dev.zophop.worker.backup.CloudBackupPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class BackupSetupStep {
    CONNECT,
    SETUP_MODE,
    UNLOCK_EXISTING,
    CONNECTED,
}

internal fun isServerManagedEnvelope(env: CloudEnvelopeResponse?): Boolean =
    env != null &&
        env.keyMode == CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED &&
        env.serverBrkBase64.isNotBlank()

internal fun defaultSetupModeForServer(serverManagedKeysEnabled: Boolean): String =
    if (serverManagedKeysEnabled) {
        CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED
    } else {
        CloudEnvelopeResponse.KEY_MODE_PASSPHRASE
    }

internal fun decryptRawToken(rawToken: String): String =
    if (rawToken.isNotBlank()) DatabaseEncryption.decrypt(rawToken) else ""

internal fun doesSavedSessionMatchCredential(
    prefs: SharedPreferences,
    credentialId: String?,
    serverUrl: String,
): Boolean {
    val savedSessionExists =
        prefs.getString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, "").orEmpty().isNotBlank() &&
            prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty().isNotBlank()
    if (!savedSessionExists) return false
    val savedCredId = prefs.getString(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, "").orEmpty()
    val savedUrl = prefs.getString(CloudBackupPrefs.KEY_SERVER_URL, "").orEmpty().trim().trimEnd('/')
    return (!credentialId.isNullOrBlank() && savedCredId == credentialId) ||
        (credentialId.isNullOrBlank() && serverUrl.isNotBlank() && savedUrl.equals(serverUrl.trimEnd('/'), ignoreCase = true))
}

internal fun isBackupSecretReady(
    useRecoveryKey: Boolean,
    generatedRecoveryKey: String,
    recoveryKeySavedAck: Boolean,
    passphraseInput: String,
    passphraseConfirm: String,
): Boolean =
    if (useRecoveryKey) {
        generatedRecoveryKey.isNotBlank() && recoveryKeySavedAck
    } else {
        passphraseInput.length >= 6 && passphraseInput == passphraseConfirm
    }

internal suspend fun decodeCachedBrk(prefs: SharedPreferences): ByteArray =
    withContext(Dispatchers.Default) {
        val cachedB64 = DatabaseEncryption.decrypt(prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty())
        Base64.decode(cachedB64, Base64.NO_WRAP)
    }

internal suspend fun putServerManagedEnvelope(
    client: CloudBackupClient,
    serverUrl: String,
    serverToken: String,
    version: Int,
    brk: ByteArray,
): CloudEnvelopeResponse =
    withContext(Dispatchers.IO) {
        val emptyEnvJson = AppJson.encodeToString(BackupKeyEnvelope.serializer(), BackupKeyEnvelope(version = 1))
        client.putEnvelope(
            serverUrl = serverUrl,
            sessionToken = serverToken,
            version = version,
            envelopeJson = emptyEnvJson,
            keyMode = CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
            serverBrkBase64 = Base64.encodeToString(brk, Base64.NO_WRAP),
        )
    }

internal suspend fun putPassphraseEnvelope(
    client: CloudBackupClient,
    serverUrl: String,
    serverToken: String,
    version: Int,
    brk: ByteArray,
    secret: String,
): CloudEnvelopeResponse {
    val envJson =
        withContext(Dispatchers.Default) {
            val env =
                BackupKeyEnvelope(
                    version = 1,
                    slots = listOf(BackupEnvelopeCrypto.wrapKeySlotWithPassphrase(brk, secret)),
                )
            AppJson.encodeToString(BackupKeyEnvelope.serializer(), env)
        }
    return withContext(Dispatchers.IO) {
        client.putEnvelope(
            serverUrl = serverUrl,
            sessionToken = serverToken,
            version = version,
            envelopeJson = envJson,
            keyMode = CloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
        )
    }
}

internal fun evaluatePassphraseStrength(passphrase: String): Triple<String, Float, Color> {
    val len = passphrase.length
    var score = 0
    if (len >= 6) score++
    if (len >= 10) score++
    if (passphrase.any { it.isUpperCase() } && passphrase.any { it.isLowerCase() }) score++
    if (passphrase.any { it.isDigit() }) score++
    if (passphrase.any { !it.isLetterOrDigit() }) score++
    return when {
        len < 6 -> Triple("Too short (min 6 characters)", 0.2f, Color(0xFFDC2626))
        score <= 2 -> Triple("Weak", 0.4f, Color(0xFFF59E0B))
        score <= 3 -> Triple("Good", 0.72f, Color(0xFF0284C7))
        else -> Triple("Strong", 1f, Color(0xFF16A34A))
    }
}
