package dev.zophop.ui.credentials

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.data.DatabaseEncryption
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.feature.backup.BackupEnvelopeCrypto
import dev.zophop.feature.backup.BackupKeyEnvelope
import dev.zophop.feature.backup.CloudBackupClient
import dev.zophop.feature.backup.CloudEnvelopeResponse
import dev.zophop.worker.backup.CloudBackupPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class BackupSetupStep {
    CONNECT,
    SETUP_MODE,
    UNLOCK_EXISTING,
    CONNECTED,
}

/**
 * 2-step User Token & hybrid backup encryption setup rendered inside Vault
 * when creating or editing a `ZopHop Server` (`CredentialType.BLOB_AUTH`) credential.
 */
@Composable
fun ZopHopServerCredentialSection(
    credentialId: String?,
    credentialDataMap: Map<String, String>,
    onDataChanged: (Map<String, String>) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(CloudBackupPrefs.PREFS_NAME, Context.MODE_PRIVATE) }
    val client = remember { CloudBackupClient() }

    val serverUrl = credentialDataMap["serverUrl"].orEmpty().trim()
    val rawToken = credentialDataMap["token"].orEmpty().trim()
    val serverToken = remember(rawToken) { if (rawToken.isNotBlank()) DatabaseEncryption.decrypt(rawToken) else "" }
    var showToken by remember { mutableStateOf(false) }

    var handle by remember { mutableStateOf(prefs.getString(CloudBackupPrefs.KEY_HANDLE, "").orEmpty()) }
    var activeKeyMode by remember {
        mutableStateOf(prefs.getString(CloudBackupPrefs.KEY_MODE, CloudEnvelopeResponse.KEY_MODE_PASSPHRASE).orEmpty())
    }
    var envelopeVersion by remember { mutableIntStateOf(prefs.getInt(CloudBackupPrefs.KEY_ENVELOPE_VERSION, 0)) }
    var serverSupportsServerManaged by remember { mutableStateOf(true) }

    val savedSessionExists =
        remember {
            prefs.getString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, "").orEmpty().isNotBlank() &&
                prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty().isNotBlank()
        }
    val savedMatchesCred =
        remember(credentialId, serverUrl) {
            val savedCredId = prefs.getString(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, "").orEmpty()
            val savedUrl = prefs.getString(CloudBackupPrefs.KEY_SERVER_URL, "").orEmpty().trim().trimEnd('/')
            savedSessionExists &&
                ((!credentialId.isNullOrBlank() && savedCredId == credentialId) ||
                    (credentialId.isNullOrBlank() && serverUrl.isNotBlank() && savedUrl.equals(serverUrl.trimEnd('/'), ignoreCase = true)))
        }

    var step by remember { mutableStateOf(if (savedMatchesCred) BackupSetupStep.CONNECTED else BackupSetupStep.CONNECT) }
    var pendingEnvelope by remember { mutableStateOf<CloudEnvelopeResponse?>(null) }

    // Step 2B / Mode switch state
    var selectedSetupMode by remember { mutableStateOf(CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED) }
    var useRecoveryKeyOption by remember { mutableStateOf(false) }
    var recoveryKeySavedAck by remember { mutableStateOf(false) }
    var passphraseInput by remember { mutableStateOf("") }
    var passphraseConfirm by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var generatedRecoveryKey by remember { mutableStateOf("") }
    var showPassphraseSwitchForm by remember { mutableStateOf(false) }

    var statusMessage by remember { mutableStateOf("") }
    var isErrorStatus by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var showResetKeyConfirm by remember { mutableStateOf(false) }
    var infoDialogContent by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun setStatus(message: String, error: Boolean = false) {
        statusMessage = message
        isErrorStatus = error
    }

    fun clearPassphraseFields() {
        passphraseInput = ""
        passphraseConfirm = ""
        generatedRecoveryKey = ""
        useRecoveryKeyOption = false
        recoveryKeySavedAck = false
        showPassphraseSwitchForm = false
    }

    val effectiveSecretInput = if (useRecoveryKeyOption) generatedRecoveryKey.trim() else passphraseInput.trim()
    val isSecretReady =
        if (useRecoveryKeyOption) {
            generatedRecoveryKey.isNotBlank() && recoveryKeySavedAck
        } else {
            passphraseInput.length >= 6 && passphraseInput == passphraseConfirm
        }

    suspend fun saveAndEnterConnected(
        brk: ByteArray,
        mode: String,
        version: Int,
        message: String,
    ) {
        withContext(Dispatchers.IO) {
            saveCloudCredentials(
                prefs = prefs,
                serverUrl = serverUrl,
                serverToken = serverToken,
                handle = handle,
                sessionToken = serverToken,
                brk = brk,
                credentialId = credentialId,
                keyMode = mode,
                envelopeVersion = version,
            )
        }
        activeKeyMode = mode
        envelopeVersion = version
        clearPassphraseFields()
        pendingEnvelope = null
        step = BackupSetupStep.CONNECTED
        setStatus(message, error = false)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AnimatedVisibility(visible = statusMessage.isNotBlank()) {
            val containerColor =
                if (isErrorStatus) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                }
            val contentColor =
                if (isErrorStatus) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                }
            Surface(
                color = containerColor,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when {
                        isBusy && !isErrorStatus ->
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = contentColor,
                                modifier = Modifier.size(16.dp),
                            )
                        isErrorStatus ->
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(18.dp),
                            )
                        else ->
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(18.dp),
                            )
                    }
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        OutlinedCard(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BackupSetupStepperHeader(currentStep = step)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                AnimatedContent(
                    targetState = step,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "BackupSetupStepTransition",
                ) { currentStep ->
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (currentStep) {
                            BackupSetupStep.CONNECT -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Key,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        "Step 1: Connect with User Token",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    text = "Paste a User Token from your ZopHop Server Dashboard. We'll check your server first before asking for any encryption key.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedTextField(
                                    value = serverToken,
                                    onValueChange = { onDataChanged(credentialDataMap + ("token" to it)) },
                                    enabled = !isBusy,
                                    label = {
                                        Text(
                                            "User Token",
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        )
                                    },
                                    placeholder = {
                                        Text(
                                            "zph_u_...",
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        )
                                    },
                                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        Row {
                                            IconButton(onClick = { showToken = !showToken }) {
                                                Icon(
                                                    imageVector = if (showToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                    contentDescription = if (showToken) "Hide token" else "Show token",
                                                )
                                            }
                                            IconButton(onClick = {
                                                infoDialogContent =
                                                    "User Token" to
                                                    "Generate a user token (zph_u_...) in your ZopHop Server Account or Admin Dashboard."
                                            }) {
                                                Icon(Icons.Outlined.Info, contentDescription = "User Token info")
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    enabled = !isBusy && serverUrl.isNotBlank() && serverToken.isNotBlank(),
                                    onClick = {
                                        scope.launch {
                                            isBusy = true
                                            setStatus("Connecting to server...")
                                            try {
                                                val info = withContext(Dispatchers.IO) { client.verifyServerInfo(serverUrl, serverToken) }
                                                if (info.handle.isNotBlank()) handle = info.handle
                                                serverSupportsServerManaged = info.serverManagedKeysEnabled
                                                val existingEnv =
                                                    withContext(Dispatchers.IO) {
                                                        client.getEnvelopeOrNull(serverUrl, serverToken)
                                                    }
                                                if (existingEnv == null || existingEnv.envelopeJson.isBlank()) {
                                                    selectedSetupMode =
                                                        if (info.serverManagedKeysEnabled) {
                                                            CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED
                                                        } else {
                                                            CloudEnvelopeResponse.KEY_MODE_PASSPHRASE
                                                        }
                                                    clearPassphraseFields()
                                                    step = BackupSetupStep.SETUP_MODE
                                                    setStatus("Connected! Choose how to protect your backups.")
                                                } else if (
                                                    existingEnv.keyMode == CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED &&
                                                    existingEnv.serverBrkBase64.isNotBlank()
                                                ) {
                                                    val brk =
                                                        withContext(Dispatchers.Default) {
                                                            Base64.decode(existingEnv.serverBrkBase64, Base64.DEFAULT)
                                                        }
                                                    saveAndEnterConnected(
                                                        brk = brk,
                                                        mode = CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
                                                        version = existingEnv.version,
                                                        message = "Connected & unlocked automatically (Easy Restore).",
                                                    )
                                                    brk.fill(0)
                                                } else {
                                                    pendingEnvelope = existingEnv
                                                    clearPassphraseFields()
                                                    step = BackupSetupStep.UNLOCK_EXISTING
                                                    setStatus("Existing encrypted backup found. Enter your passphrase to unlock.")
                                                }
                                            } catch (e: Exception) {
                                                setStatus("Connection failed: ${e.message}", error = true)
                                            } finally {
                                                isBusy = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    if (isBusy) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text(if (isBusy) "Connecting..." else "Connect")
                                }
                            }

                            BackupSetupStep.SETUP_MODE -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Shield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        "Step 2: Choose Backup Encryption",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    text = "No backup exists on this server yet. Pick how you want to unlock backups on a new device:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                if (serverSupportsServerManaged) {
                                    KeyModeOptionCard(
                                        selected = selectedSetupMode == CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
                                        icon = Icons.Default.CloudDone,
                                        title = "Easy Restore",
                                        badge = "Recommended",
                                        bullets =
                                            listOf(
                                                "No passphrase or recovery key to remember",
                                                "Your User Token unlocks backups on any device",
                                                "Server stores an encrypted copy of the backup key",
                                            ),
                                        onClick = { selectedSetupMode = CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED },
                                    )
                                }
                                KeyModeOptionCard(
                                    selected = selectedSetupMode == CloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
                                    icon = Icons.Default.Lock,
                                    title = "Zero-Knowledge (E2EE)",
                                    badge = "Strict",
                                    bullets =
                                        listOf(
                                            "Only your key can decrypt backups",
                                            "Server never sees or stores your backup key",
                                            "Losing your passphrase/key locks backups permanently",
                                        ),
                                    onClick = { selectedSetupMode = CloudEnvelopeResponse.KEY_MODE_PASSPHRASE },
                                )

                                AnimatedVisibility(visible = selectedSetupMode == CloudEnvelopeResponse.KEY_MODE_PASSPHRASE) {
                                    PassphraseEditorBlock(
                                        useRecoveryKey = useRecoveryKeyOption,
                                        passphrase = passphraseInput,
                                        confirmPassphrase = passphraseConfirm,
                                        showPassphrase = showPassphrase,
                                        generatedRecoveryKey = generatedRecoveryKey,
                                        recoveryKeySavedAck = recoveryKeySavedAck,
                                        onToggleKeyMethod = { wantRecovery ->
                                            useRecoveryKeyOption = wantRecovery
                                            if (wantRecovery && generatedRecoveryKey.isBlank()) {
                                                generatedRecoveryKey = BackupEnvelopeCrypto.generateRecoveryKeyString()
                                                recoveryKeySavedAck = false
                                            }
                                        },
                                        onPassphraseChange = { passphraseInput = it },
                                        onConfirmChange = { passphraseConfirm = it },
                                        onToggleShow = { showPassphrase = !showPassphrase },
                                        onGenerateKey = {
                                            generatedRecoveryKey = BackupEnvelopeCrypto.generateRecoveryKeyString()
                                            recoveryKeySavedAck = false
                                        },
                                        onAckChange = { recoveryKeySavedAck = it },
                                        onCopyGenerated = {
                                            clipboard.setText(AnnotatedString(generatedRecoveryKey))
                                            setStatus("Recovery key copied to clipboard.")
                                        },
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        enabled = !isBusy,
                                        onClick = {
                                            clearPassphraseFields()
                                            step = BackupSetupStep.CONNECT
                                            setStatus("")
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("Back")
                                    }
                                    Button(
                                        enabled =
                                            !isBusy &&
                                                (
                                                    selectedSetupMode == CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED ||
                                                        isSecretReady
                                                ),
                                        onClick = {
                                            scope.launch {
                                                isBusy = true
                                                try {
                                                    val newBrk =
                                                        withContext(Dispatchers.Default) {
                                                            BackupEnvelopeCrypto.generateBackupRootKey()
                                                        }
                                                    if (selectedSetupMode == CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED) {
                                                        setStatus("Enabling Easy Restore...")
                                                        val saved =
                                                            withContext(Dispatchers.IO) {
                                                                val brkB64 = Base64.encodeToString(newBrk, Base64.NO_WRAP)
                                                                val emptyEnvJson =
                                                                    AppJson.encodeToString(
                                                                        BackupKeyEnvelope.serializer(),
                                                                        BackupKeyEnvelope(version = 1),
                                                                    )
                                                                client.putEnvelope(
                                                                    serverUrl = serverUrl,
                                                                    sessionToken = serverToken,
                                                                    version = 0,
                                                                    envelopeJson = emptyEnvJson,
                                                                    keyMode = CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
                                                                    serverBrkBase64 = brkB64,
                                                                )
                                                            }
                                                        saveAndEnterConnected(
                                                            brk = newBrk,
                                                            mode = CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
                                                            version = saved.version,
                                                            message = "Backup ready! Easy Restore is enabled.",
                                                        )
                                                    } else {
                                                        setStatus("Encrypting backup key...")
                                                        val secret = effectiveSecretInput
                                                        val envJson =
                                                            withContext(Dispatchers.Default) {
                                                                val env =
                                                                    BackupKeyEnvelope(
                                                                        version = 1,
                                                                        slots = listOf(BackupEnvelopeCrypto.wrapKeySlotWithPassphrase(newBrk, secret)),
                                                                    )
                                                                AppJson.encodeToString(BackupKeyEnvelope.serializer(), env)
                                                            }
                                                        val saved =
                                                            withContext(Dispatchers.IO) {
                                                                client.putEnvelope(
                                                                    serverUrl = serverUrl,
                                                                    sessionToken = serverToken,
                                                                    version = 0,
                                                                    envelopeJson = envJson,
                                                                    keyMode = CloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
                                                                )
                                                            }
                                                        saveAndEnterConnected(
                                                            brk = newBrk,
                                                            mode = CloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
                                                            version = saved.version,
                                                            message = "Zero-Knowledge E2EE backup enabled.",
                                                        )
                                                    }
                                                    newBrk.fill(0)
                                                } catch (e: Exception) {
                                                    setStatus("Setup failed: ${e.message}", error = true)
                                                } finally {
                                                    isBusy = false
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1.4f),
                                    ) {
                                        if (isBusy) {
                                            CircularProgressIndicator(
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text(
                                            when {
                                                isBusy && selectedSetupMode == CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED -> "Enabling..."
                                                isBusy -> "Encrypting..."
                                                selectedSetupMode == CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED -> "Enable Easy Restore"
                                                else -> "Encrypt & Connect"
                                            },
                                        )
                                    }
                                }
                            }

                            BackupSetupStep.UNLOCK_EXISTING -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        "Step 2: Unlock Existing Backup",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    text = "This server already has a Zero-Knowledge encrypted backup. Enter your Backup Passphrase or Recovery Key to unlock it on this device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedTextField(
                                    value = passphraseInput,
                                    onValueChange = { passphraseInput = it },
                                    enabled = !isBusy,
                                    label = { Text("Backup Passphrase / Recovery Key") },
                                    visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showPassphrase = !showPassphrase }) {
                                            Icon(
                                                imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = if (showPassphrase) "Hide passphrase" else "Show passphrase",
                                            )
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        enabled = !isBusy,
                                        onClick = {
                                            clearPassphraseFields()
                                            pendingEnvelope = null
                                            step = BackupSetupStep.CONNECT
                                            setStatus("")
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("Back")
                                    }
                                    Button(
                                        enabled = !isBusy && passphraseInput.isNotBlank(),
                                        onClick = {
                                            val envResp = pendingEnvelope ?: return@Button
                                            val secret = passphraseInput.trim()
                                            scope.launch {
                                                isBusy = true
                                                setStatus("Unlocking backup...")
                                                try {
                                                    val brk =
                                                        withContext(Dispatchers.Default) {
                                                            val env =
                                                                AppJson.decodeFromString(
                                                                    BackupKeyEnvelope.serializer(),
                                                                    envResp.envelopeJson,
                                                                )
                                                            unwrapBrk(env, secret)
                                                        }
                                                    saveAndEnterConnected(
                                                        brk = brk,
                                                        mode = CloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
                                                        version = envResp.version,
                                                        message = "Backup unlocked successfully.",
                                                    )
                                                    brk.fill(0)
                                                } catch (e: Exception) {
                                                    setStatus("Unlock failed: ${e.message}", error = true)
                                                } finally {
                                                    isBusy = false
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1.3f),
                                    ) {
                                        if (isBusy) {
                                            CircularProgressIndicator(
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text(if (isBusy) "Unlocking..." else "Unlock Backup")
                                    }
                                }
                                TextButton(
                                    enabled = !isBusy,
                                    onClick = { showResetKeyConfirm = true },
                                ) {
                                    Text("Forgot passphrase? Reset Backup Key")
                                }
                            }

                            BackupSetupStep.CONNECTED -> {
                                val isEasyRestore = activeKeyMode == CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CloudDone,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Column {
                                            Text(
                                                "Backup Connected",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            if (handle.isNotBlank()) {
                                                Text(
                                                    handle,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(999.dp),
                                    ) {
                                        Text(
                                            text = if (isEasyRestore) "Easy Restore" else "Zero-Knowledge",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }

                                Text(
                                    text =
                                        if (isEasyRestore) {
                                            "Your User Token unlocks backups automatically on any device."
                                        } else {
                                            "Only your Backup Passphrase / Recovery Key can decrypt backups on a new device."
                                        },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                if (showPassphraseSwitchForm) {
                                    HorizontalDivider()
                                    Text(
                                        text = if (isEasyRestore) "Switch to Zero-Knowledge Passphrase" else "Change Backup Passphrase",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "Existing backups stay decryptable — your key is re-wrapped safely.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    PassphraseEditorBlock(
                                        useRecoveryKey = useRecoveryKeyOption,
                                        passphrase = passphraseInput,
                                        confirmPassphrase = passphraseConfirm,
                                        showPassphrase = showPassphrase,
                                        generatedRecoveryKey = generatedRecoveryKey,
                                        recoveryKeySavedAck = recoveryKeySavedAck,
                                        onToggleKeyMethod = { wantRecovery ->
                                            useRecoveryKeyOption = wantRecovery
                                            if (wantRecovery && generatedRecoveryKey.isBlank()) {
                                                generatedRecoveryKey = BackupEnvelopeCrypto.generateRecoveryKeyString()
                                                recoveryKeySavedAck = false
                                            }
                                        },
                                        onPassphraseChange = { passphraseInput = it },
                                        onConfirmChange = { passphraseConfirm = it },
                                        onToggleShow = { showPassphrase = !showPassphrase },
                                        onGenerateKey = {
                                            generatedRecoveryKey = BackupEnvelopeCrypto.generateRecoveryKeyString()
                                            recoveryKeySavedAck = false
                                        },
                                        onAckChange = { recoveryKeySavedAck = it },
                                        onCopyGenerated = {
                                            clipboard.setText(AnnotatedString(generatedRecoveryKey))
                                            setStatus("Recovery key copied to clipboard.")
                                        },
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            enabled = !isBusy,
                                            onClick = { clearPassphraseFields() },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("Cancel")
                                        }
                                        Button(
                                            enabled = !isBusy && isSecretReady,
                                            onClick = {
                                                val secret = effectiveSecretInput
                                                scope.launch {
                                                    isBusy = true
                                                    setStatus("Updating backup encryption...")
                                                    try {
                                                        val brk =
                                                            withContext(Dispatchers.Default) {
                                                                val cachedB64 =
                                                                    DatabaseEncryption.decrypt(
                                                                        prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty(),
                                                                    )
                                                                Base64.decode(cachedB64, Base64.NO_WRAP)
                                                            }
                                                        val latest =
                                                            withContext(Dispatchers.IO) {
                                                                client.getEnvelopeOrNull(serverUrl, serverToken)
                                                            }
                                                        val envJson =
                                                            withContext(Dispatchers.Default) {
                                                                val env =
                                                                    BackupKeyEnvelope(
                                                                        version = 1,
                                                                        slots = listOf(BackupEnvelopeCrypto.wrapKeySlotWithPassphrase(brk, secret)),
                                                                    )
                                                                AppJson.encodeToString(BackupKeyEnvelope.serializer(), env)
                                                            }
                                                        val saved =
                                                            withContext(Dispatchers.IO) {
                                                                client.putEnvelope(
                                                                    serverUrl = serverUrl,
                                                                    sessionToken = serverToken,
                                                                    version = latest?.version ?: envelopeVersion,
                                                                    envelopeJson = envJson,
                                                                    keyMode = CloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
                                                                )
                                                            }
                                                        saveAndEnterConnected(
                                                            brk = brk,
                                                            mode = CloudEnvelopeResponse.KEY_MODE_PASSPHRASE,
                                                            version = saved.version,
                                                            message = "Switched to Zero-Knowledge E2EE. Server key copy deleted.",
                                                        )
                                                        brk.fill(0)
                                                    } catch (e: Exception) {
                                                        setStatus("Update failed: ${e.message}", error = true)
                                                    } finally {
                                                        isBusy = false
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1.3f),
                                        ) {
                                            if (isBusy) {
                                                CircularProgressIndicator(
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                            }
                                            Text(if (isBusy) "Saving..." else "Save Passphrase")
                                        }
                                    }
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            enabled = !isBusy,
                                            onClick = { showPassphraseSwitchForm = true },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(if (isEasyRestore) "Use Passphrase" else "Change Passphrase", maxLines = 1)
                                        }
                                        if (!isEasyRestore && serverSupportsServerManaged) {
                                            OutlinedButton(
                                                enabled = !isBusy,
                                                onClick = {
                                                    scope.launch {
                                                        isBusy = true
                                                        setStatus("Switching to Easy Restore...")
                                                        try {
                                                            val brk =
                                                                withContext(Dispatchers.Default) {
                                                                    val cachedB64 =
                                                                        DatabaseEncryption.decrypt(
                                                                            prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty(),
                                                                        )
                                                                    Base64.decode(cachedB64, Base64.NO_WRAP)
                                                                }
                                                            val latest =
                                                                withContext(Dispatchers.IO) {
                                                                    client.getEnvelopeOrNull(serverUrl, serverToken)
                                                                }
                                                            val saved =
                                                                withContext(Dispatchers.IO) {
                                                                    val emptyEnvJson =
                                                                        AppJson.encodeToString(
                                                                            BackupKeyEnvelope.serializer(),
                                                                            BackupKeyEnvelope(version = 1),
                                                                        )
                                                                    client.putEnvelope(
                                                                        serverUrl = serverUrl,
                                                                        sessionToken = serverToken,
                                                                        version = latest?.version ?: envelopeVersion,
                                                                        envelopeJson = emptyEnvJson,
                                                                        keyMode = CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
                                                                        serverBrkBase64 = Base64.encodeToString(brk, Base64.NO_WRAP),
                                                                    )
                                                                }
                                                            saveAndEnterConnected(
                                                                brk = brk,
                                                                mode = CloudEnvelopeResponse.KEY_MODE_SERVER_MANAGED,
                                                                version = saved.version,
                                                                message = "Switched to Easy Restore. Existing backups remain intact.",
                                                            )
                                                            brk.fill(0)
                                                        } catch (e: Exception) {
                                                            setStatus("Switch failed: ${e.message}", error = true)
                                                        } finally {
                                                            isBusy = false
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                if (isBusy) {
                                                    CircularProgressIndicator(
                                                        strokeWidth = 2.dp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                }
                                                Text(if (isBusy) "Switching..." else "Easy Restore", maxLines = 1)
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        TextButton(
                                            enabled = !isBusy,
                                            onClick = {
                                                clearPassphraseFields()
                                                step = BackupSetupStep.CONNECT
                                            },
                                        ) {
                                            Text("Reconnect")
                                        }
                                        TextButton(
                                            enabled = !isBusy,
                                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                            onClick = { showResetKeyConfirm = true },
                                        ) {
                                            Text("Reset Key")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                OutlinedButton(
                    enabled = serverUrl.isNotBlank(),
                    onClick = {
                        val dashUrl = "${serverUrl.trimEnd('/')}/account"
                        runCatching { uriHandler.openUri(dashUrl) }
                            .onFailure { setStatus("Could not open browser: ${it.message}", error = true) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Dashboard", maxLines = 1)
                }
            }
        }
    }

    if (showResetKeyConfirm) {
        AlertDialog(
            onDismissRequest = { showResetKeyConfirm = false },
            title = { Text("Reset Cloud Backup Key?") },
            text = {
                Text(
                    "This replaces your backup encryption key on the server. Previously uploaded cloud snapshots encrypted with your old key will no longer be decryptable.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetKeyConfirm = false
                        clearPassphraseFields()
                        step = BackupSetupStep.SETUP_MODE
                        setStatus("Choose a new encryption mode to replace your backup key.")
                    },
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetKeyConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    infoDialogContent?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { infoDialogContent = null },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(onClick = { infoDialogContent = null }) {
                    Text("OK")
                }
            },
        )
    }
}

@Composable
private fun BackupSetupStepperHeader(currentStep: BackupSetupStep) {
    val activeIdx =
        when (currentStep) {
            BackupSetupStep.CONNECT -> 0
            BackupSetupStep.SETUP_MODE, BackupSetupStep.UNLOCK_EXISTING -> 1
            BackupSetupStep.CONNECTED -> 2
        }
    val labels = listOf("Connect", "Backup Key", "Ready")
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        labels.forEachIndexed { idx, label ->
            val isCompleted = idx < activeIdx || currentStep == BackupSetupStep.CONNECTED
            val isActive = idx == activeIdx && currentStep != BackupSetupStep.CONNECTED
            val circleColor =
                when {
                    isCompleted || isActive -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            val circleContent =
                when {
                    isCompleted || isActive -> MaterialTheme.colorScheme.onPrimary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(circleColor),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = circleContent,
                            modifier = Modifier.size(13.dp),
                        )
                    } else {
                        Text(
                            text = "${idx + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = circleContent,
                        )
                    }
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isActive || isCompleted) FontWeight.SemiBold else FontWeight.Normal,
                    color =
                        if (isActive || isCompleted) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    maxLines = 1,
                )
            }
            if (idx < labels.lastIndex) {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(
                                if (idx < activeIdx) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                            ),
                )
            }
        }
    }
}

@Composable
private fun KeyModeOptionCard(
    selected: Boolean,
    icon: ImageVector,
    title: String,
    badge: String,
    bullets: List<String>,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color =
            if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f)
            },
        border =
            BorderStroke(
                width = if (selected) 1.5.dp else 1.dp,
                color =
                    if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
            ),
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                RadioButton(
                    selected = selected,
                    onClick = onClick,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.padding(start = 40.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                bullets.forEach { bullet ->
                    Text(
                        text = "• $bullet",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun evaluatePassphraseStrength(passphrase: String): Triple<String, Float, Color> {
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

@Composable
private fun PassphraseEditorBlock(
    useRecoveryKey: Boolean,
    passphrase: String,
    confirmPassphrase: String,
    showPassphrase: Boolean,
    generatedRecoveryKey: String,
    recoveryKeySavedAck: Boolean,
    onToggleKeyMethod: (useRecoveryKey: Boolean) -> Unit,
    onPassphraseChange: (String) -> Unit,
    onConfirmChange: (String) -> Unit,
    onToggleShow: () -> Unit,
    onGenerateKey: () -> Unit,
    onAckChange: (Boolean) -> Unit,
    onCopyGenerated: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = !useRecoveryKey,
                onClick = { onToggleKeyMethod(false) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                label = { Text("Passphrase", maxLines = 1) },
            )
            SegmentedButton(
                selected = useRecoveryKey,
                onClick = { onToggleKeyMethod(true) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                label = { Text("Recovery Key", maxLines = 1) },
            )
        }

        if (!useRecoveryKey) {
            OutlinedTextField(
                value = passphrase,
                onValueChange = onPassphraseChange,
                label = { Text("Backup Passphrase") },
                visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = onToggleShow) {
                        Icon(
                            imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showPassphrase) "Hide passphrase" else "Show passphrase",
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (passphrase.isNotEmpty()) {
                val (label, fraction, barColor) = evaluatePassphraseStrength(passphrase)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = barColor,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                    )
                    Text(
                        text = "Strength: $label",
                        style = MaterialTheme.typography.labelSmall,
                        color = barColor,
                    )
                }
            }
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
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Your Recovery Key",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = generatedRecoveryKey.ifBlank { "Tap Regenerate to create a key" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onCopyGenerated,
                            enabled = generatedRecoveryKey.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onGenerateKey,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Regenerate", maxLines = 1)
                        }
                    }
                }
            }
            Surface(
                color = Color(0xFFFEF3C7),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = Color(0xFF92400E),
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Save this key somewhere safe before continuing. It cannot be recovered from the server.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF78350F),
                    )
                }
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onAckChange(!recoveryKeySavedAck) }
                        .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = recoveryKeySavedAck,
                    onCheckedChange = onAckChange,
                )
                Text(
                    text = "I've saved my recovery key safely",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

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
    if (trimmed.isBlank()) return ""
    return runCatching {
        val uri = java.net.URI.create(trimmed)
        val scheme =
            when (uri.scheme?.lowercase(java.util.Locale.ROOT)) {
                "wss", "https" -> "https"
                "ws", "http" -> "http"
                else -> return ""
            }
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return ""
        val portPart = if (uri.port > 0) ":${uri.port}" else ""
        "$scheme://$host$portPart"
    }.getOrDefault("")
}
