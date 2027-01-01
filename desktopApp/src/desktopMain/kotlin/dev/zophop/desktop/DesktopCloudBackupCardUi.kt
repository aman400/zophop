package dev.zophop.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import dev.zophop.data.SettingsStorage
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.CredentialType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.awt.Desktop
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale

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
                                val whenText = formatDesktopBackupTimestamp(lastSyncMs)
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
                            "Next automatic backup: ${formatDesktopBackupTimestamp(nextMs)}"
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
                                        val whenText = formatDesktopBackupTimestamp(desktopSnapshotCreatedAtMs(latest.createdAt))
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

    var pendingDesktopRestore by remember { mutableStateOf<Pair<DesktopSnapshotRecord, List<String>>?>(null) }

    if (showHistoryDialog) {
        DesktopSnapshotHistoryDialog(
            loadPage = { page, pageSize ->
                withContext(Dispatchers.IO) { client.listSnapshotsPage(serverUrl, sessionToken, page, pageSize) }
            },
            onRestoreSnapshot = { snap ->
                val brk = Base64.getDecoder().decode(brkB64)
                try {
                    val manifest =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                fetchDesktopCloudSnapshotManifest(client, serverUrl, sessionToken, brk, snap)
                            }.getOrNull()
                        }
                    if (manifest != null && manifest.includesMiniApps && manifest.miniAppIds.isNotEmpty()) {
                        pendingDesktopRestore = snap to manifest.miniAppIds
                        "Choose mini apps to restore"
                    } else {
                        withContext(Dispatchers.IO) {
                            restoreDesktopCloudSnapshot(container, client, serverUrl, sessionToken, brk, snap)
                        }
                    }
                } finally {
                    brk.fill(0)
                }
            },
            onRestoreComplete = { msg ->
                statusMsg = msg
                if (pendingDesktopRestore == null) {
                    showHistoryDialog = false
                }
            },
            onDeleteSnapshot = { snap ->
                withContext(Dispatchers.IO) { client.deleteSnapshot(serverUrl, sessionToken, snap.id) }
                refreshCloudState()
            },
            onDismiss = { showHistoryDialog = false },
        )
    }

    pendingDesktopRestore?.let { (snap, miniAppIds) ->
        var selectedIds by remember(snap.id) { mutableStateOf(miniAppIds.toSet()) }
        var restoring by remember(snap.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!restoring) pendingDesktopRestore = null },
            title = { Text("Select Mini Apps to Restore") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Choose which mini-app data to restore along with chats and automation config:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    miniAppIds.forEach { appId ->
                        val plugin = dev.zophop.plugin.api.miniapp.MiniAppRegistry.getPlugin(appId)
                        val label = plugin?.displayName ?: appId.substringAfterLast('.')
                        val badge =
                            when {
                                plugin == null -> "Not installed"
                                !dev.zophop.plugin.api.miniapp.MiniAppRegistry.isEnabled(appId) -> "Disabled"
                                else -> null
                            }
                        val checked = appId in selectedIds
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                enabled = !restoring,
                                onCheckedChange = {
                                    selectedIds = if (checked) selectedIds - appId else selectedIds + appId
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                if (badge != null) {
                                    Text(badge, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !restoring,
                    onClick = {
                        restoring = true
                        scope.launch {
                            var brk: ByteArray? = null
                            try {
                                brk =
                                    runCatching { Base64.getDecoder().decode(brkB64) }
                                        .getOrElse { throw IllegalStateException("Cached backup key is invalid. Unlock backup again.") }
                                val msg =
                                    withContext(Dispatchers.IO) {
                                        restoreDesktopCloudSnapshot(
                                            container = container,
                                            client = client,
                                            serverUrl = serverUrl,
                                            sessionToken = sessionToken,
                                            brk = brk,
                                            snap = snap,
                                            selectedMiniAppIds = selectedIds,
                                        )
                                    }
                                statusMsg = msg
                            } catch (e: Exception) {
                                statusMsg = "Restore failed: ${e.message}"
                            } finally {
                                brk?.fill(0)
                                restoring = false
                                pendingDesktopRestore = null
                                showHistoryDialog = false
                            }
                        }
                    },
                ) {
                    Text(if (restoring) "Restoring…" else "Restore")
                }
            },
            dismissButton = {
                TextButton(enabled = !restoring, onClick = { pendingDesktopRestore = null }) {
                    Text("Cancel")
                }
            },
        )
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

private val DESKTOP_BACKUP_DATE_FORMAT =
    ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

private fun formatDesktopBackupTimestamp(timestampMs: Long): String =
    DESKTOP_BACKUP_DATE_FORMAT.get().format(Date(timestampMs))
