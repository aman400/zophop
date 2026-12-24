package dev.zophop.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Full-pane lock screen shown in the Credentials vault when locked.
 */
@Composable
fun DesktopVaultLockCard(
    authManager: DesktopVaultAuthManager,
    reason: String = "Authenticate to view or edit stored credentials in ZopHop.",
    onUnlocked: () -> Unit = {},
) {
    val isOsAuthEnabled by authManager.isOsAuthEnabled.collectAsState()
    val hasPasscode by authManager.hasPasscode.collectAsState()
    val isAuthenticating by authManager.isAuthenticating.collectAsState()
    var unlockInput by remember { mutableStateOf("") }
    var showPasscode by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        OutlinedCard(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.width(400.dp),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AutomationIconTile(icon = Icons.Default.Lock, enabled = true, sizeDp = 44)
                Text("Vault Locked", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text =
                        when {
                            isOsAuthEnabled && hasPasscode ->
                                "Verify with ${authManager.osAuthMethodLabel} or enter your vault passcode."
                            isOsAuthEnabled ->
                                "Verify with ${authManager.osAuthMethodLabel} to view or edit stored credentials."
                            else ->
                                "Enter your vault passcode to view or edit stored credentials."
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                if (isOsAuthEnabled && authManager.isOsAuthAvailable) {
                    Button(
                        enabled = !isAuthenticating,
                        onClick = {
                            errorMsg = null
                            scope.launch {
                                when (val result = authManager.authenticateWithOs(reason)) {
                                    is DesktopAuthResult.Success -> onUnlocked()
                                    is DesktopAuthResult.Cancelled -> errorMsg = "Authentication cancelled."
                                    is DesktopAuthResult.Unavailable ->
                                        errorMsg = "${authManager.osAuthMethodLabel} is unavailable. Use a passcode instead."
                                    is DesktopAuthResult.Failed -> errorMsg = result.message
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isAuthenticating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Waiting for authentication…")
                        } else {
                            Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Unlock with ${authManager.osAuthMethodLabel}")
                        }
                    }
                }

                if (isOsAuthEnabled && hasPasscode) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                if (hasPasscode) {
                    OutlinedTextField(
                        value = unlockInput,
                        onValueChange = {
                            unlockInput = it
                            errorMsg = null
                        },
                        label = { Text("Vault Passcode") },
                        singleLine = true,
                        visualTransformation = if (showPasscode) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPasscode = !showPasscode }) {
                                Icon(
                                    imageVector = if (showPasscode) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showPasscode) "Hide passcode" else "Show passcode",
                                )
                            }
                        },
                        isError = errorMsg != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val passcodeButtonAction = {
                        if (authManager.unlockWithPasscode(unlockInput)) {
                            unlockInput = ""
                            errorMsg = null
                            onUnlocked()
                        } else {
                            errorMsg = "Incorrect passcode."
                        }
                    }
                    if (isOsAuthEnabled) {
                        OutlinedButton(onClick = passcodeButtonAction, modifier = Modifier.fillMaxWidth()) {
                            Text("Unlock with Passcode")
                        }
                    } else {
                        Button(onClick = passcodeButtonAction, modifier = Modifier.fillMaxWidth()) {
                            Text("Unlock Vault")
                        }
                    }
                }

                errorMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/**
 * Modal prompt used when revealing a protected secret (relay token, TURN password, or vault field)
 * while the vault is locked.
 */
@Composable
fun DesktopVaultAuthPromptDialog(
    authManager: DesktopVaultAuthManager,
    title: String = "Authentication Required",
    reason: String,
    onAuthenticated: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isOsAuthEnabled by authManager.isOsAuthEnabled.collectAsState()
    val hasPasscode by authManager.hasPasscode.collectAsState()
    val isAuthenticating by authManager.isAuthenticating.collectAsState()
    var passcodeInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Lock, contentDescription = null) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (isOsAuthEnabled && authManager.isOsAuthAvailable) {
                    Button(
                        enabled = !isAuthenticating,
                        onClick = {
                            errorMsg = null
                            scope.launch {
                                when (val result = authManager.authenticateWithOs(reason)) {
                                    is DesktopAuthResult.Success -> onAuthenticated()
                                    is DesktopAuthResult.Cancelled -> errorMsg = "Authentication cancelled."
                                    is DesktopAuthResult.Unavailable ->
                                        errorMsg = "${authManager.osAuthMethodLabel} is unavailable."
                                    is DesktopAuthResult.Failed -> errorMsg = result.message
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isAuthenticating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Waiting for authentication…")
                        } else {
                            Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Use ${authManager.osAuthMethodLabel}")
                        }
                    }
                }
                if (hasPasscode) {
                    OutlinedTextField(
                        value = passcodeInput,
                        onValueChange = {
                            passcodeInput = it
                            errorMsg = null
                        },
                        label = { Text("Vault Passcode") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = errorMsg != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                errorMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (hasPasscode) {
                Button(
                    onClick = {
                        if (authManager.unlockWithPasscode(passcodeInput)) {
                            onAuthenticated()
                        } else {
                            errorMsg = "Incorrect passcode."
                        }
                    },
                ) {
                    Text("Unlock")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/**
 * Dialog for configuring OS authentication and/or a custom PBKDF2-hashed fallback passcode.
 */
@Composable
fun DesktopVaultSecurityDialog(
    authManager: DesktopVaultAuthManager,
    onDismiss: () -> Unit,
) {
    val isOsAuthEnabled by authManager.isOsAuthEnabled.collectAsState()
    val hasPasscode by authManager.hasPasscode.collectAsState()
    var newPasscode by remember { mutableStateOf("") }
    var confirmPasscode by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Lock, contentDescription = null) },
        title = { Text("Vault Security") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (authManager.isOsAuthAvailable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                "Use ${authManager.osAuthMethodLabel}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "Prompt before viewing or copying secrets.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = isOsAuthEnabled,
                            onCheckedChange = { authManager.setOsAuthEnabled(it) },
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                } else {
                    Text(
                        "System biometric authentication is unavailable on this device. Set a custom passcode to protect your credentials.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    if (hasPasscode) "Change Vault Passcode" else "Set Vault Passcode (Fallback)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Stored as a salted PBKDF2-HMAC-SHA256 hash. Minimum ${DesktopVaultAuthManager.MIN_PASSCODE_LENGTH} characters.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = newPasscode,
                    onValueChange = {
                        newPasscode = it
                        errorMsg = null
                    },
                    label = { Text(if (hasPasscode) "New Passcode" else "Passcode") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = confirmPasscode,
                    onValueChange = {
                        confirmPasscode = it
                        errorMsg = null
                    },
                    label = { Text("Confirm Passcode") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (hasPasscode) {
                    TextButton(
                        onClick = {
                            authManager.clearPasscode()
                            errorMsg = null
                        },
                    ) {
                        Text("Remove Custom Passcode", color = MaterialTheme.colorScheme.error)
                    }
                }
                errorMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (newPasscode.isBlank() && confirmPasscode.isBlank()) {
                        onDismiss()
                        return@Button
                    }
                    when {
                        newPasscode.length < DesktopVaultAuthManager.MIN_PASSCODE_LENGTH ->
                            errorMsg = "Use at least ${DesktopVaultAuthManager.MIN_PASSCODE_LENGTH} characters."
                        newPasscode != confirmPasscode ->
                            errorMsg = "Passcodes do not match."
                        else -> {
                            authManager.setPasscode(newPasscode)
                            onDismiss()
                        }
                    }
                },
            ) {
                Text(if (newPasscode.isBlank() && confirmPasscode.isBlank()) "Done" else "Save Passcode")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
