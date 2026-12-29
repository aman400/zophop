package dev.zophop.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.domain.engine.CredentialHealthChecker
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.immich.ImmichClient
import kotlinx.coroutines.launch

@Composable
internal fun DesktopCredentialHealthcheckSection(
    credentialType: String,
    credentialDataMap: Map<String, String>,
) {
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var isTesting by remember(credentialType, credentialDataMap) { mutableStateOf(false) }
    var testStatus by remember(credentialType, credentialDataMap) { mutableStateOf<Pair<Boolean, String>?>(null) }
    var healthLogs by remember(credentialType, credentialDataMap) { mutableStateOf<List<String>>(emptyList()) }

    OutlinedCard(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Service Healthcheck",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Button(
                onClick = {
                    isTesting = true
                    testStatus = null
                    scope.launch {
                        val report = CredentialHealthChecker.checkHealthWithLogs(credentialType, credentialDataMap)
                        isTesting = false
                        testStatus = report.ok to report.summary
                        healthLogs = healthLogs + report.logs
                    }
                },
                enabled = !isTesting,
                shape = RoundedCornerShape(10.dp),
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Checking…")
                } else {
                    Text("Check Health")
                }
            }
            testStatus?.let { (ok, msg) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (healthLogs.isNotEmpty()) {
                DesktopHealthcheckTerminalLogBox(
                    logs = healthLogs,
                    onCopy = { clipboard.setText(AnnotatedString(healthLogs.joinToString("\n"))) },
                    onClear = { healthLogs = emptyList() },
                )
            }
        }
    }
}

@Composable
internal fun DesktopHealthcheckTerminalLogBox(
    logs: List<String>,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = androidx.compose.ui.graphics.Color(0xFF0E141B),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Healthcheck Logs",
                    style = MaterialTheme.typography.labelSmall,
                    color = androidx.compose.ui.graphics.Color(0xFF8FA4B8),
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onCopy, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("Copy", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFF9EC5FE))
                    }
                    TextButton(onClick = onClear, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("Clear", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFF8FA4B8))
                    }
                }
            }
            Text(
                text = logs.joinToString("\n"),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                ),
                color = androidx.compose.ui.graphics.Color(0xFFD5E1EC),
                modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
            )
        }
    }
}

@Composable
internal fun DesktopImmichCredentialSection(credentialDataMap: Map<String, String>) {
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var isTesting by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var healthLogs by remember(credentialDataMap) { mutableStateOf<List<String>>(emptyList()) }

    val rawUrl = credentialDataMap["serverUrl"].orEmpty().trim()
    val apiKey =
        credentialDataMap["apiKey"]?.trim()?.takeIf { it.isNotBlank() }
            ?: credentialDataMap["token"]?.trim().orEmpty()
    val validUrl = ImmichClient.normalizeServerUrl(rawUrl)

    OutlinedCard(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Immich API Key Setup",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = "In your Immich web dashboard, open Account Settings → API Keys → New API Key, then paste the key above.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Required API Key Permissions:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val permissions =
                    listOf(
                        "user.read" to "Verify connection & account info",
                        "asset.read" to "Browse/search library & duplicate check",
                        "asset.view" to "Load photo & video thumbnails",
                        "asset.download" to "Download originals to share in chat",
                        "asset.upload" to "Save chat photos & auto-save incoming media",
                    )
                permissions.forEach { (perm, desc) ->
                    Text(
                        text = "• $perm — $desc",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (rawUrl.isNotBlank() && validUrl == null) {
                Text(
                    text = "Server URL must be a valid http(s) URL (e.g. https://photos.example.com).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = {
                    val url = validUrl ?: return@Button
                    isTesting = true
                    testStatus = null
                    scope.launch {
                        val report =
                            CredentialHealthChecker.checkHealthWithLogs(
                                CredentialType.IMMICH_AUTH,
                                credentialDataMap + ("serverUrl" to url),
                            )
                        isTesting = false
                        testStatus = report.ok to report.summary
                        healthLogs = healthLogs + report.logs
                    }
                },
                enabled = !isTesting && validUrl != null && apiKey.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Testing…")
                } else {
                    Text("Test Immich Connection")
                }
            }
            testStatus?.let { (ok, msg) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (healthLogs.isNotEmpty()) {
                DesktopHealthcheckTerminalLogBox(
                    logs = healthLogs,
                    onCopy = { clipboard.setText(AnnotatedString(healthLogs.joinToString("\n"))) },
                    onClear = { healthLogs = emptyList() },
                )
            }
        }
    }
}

@Composable
internal fun CredentialFieldReadOnlyRow(
    label: String,
    value: String,
    isSecret: Boolean,
    isRevealed: Boolean,
    onToggleReveal: () -> Unit,
    onCopy: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val displayText =
                    when {
                        value.isBlank() -> "Not set"
                        isSecret && !isRevealed -> "•".repeat(value.length.coerceIn(8, 24))
                        else -> value
                    }
                SelectionContainer {
                    Text(
                        text = displayText,
                        style =
                            if (isSecret && value.isNotBlank()) {
                                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                            } else {
                                MaterialTheme.typography.bodyMedium
                            },
                        color =
                            if (value.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                    )
                }
            }
            if (isSecret && value.isNotBlank()) {
                IconButton(onClick = onToggleReveal, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = if (isRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (isRevealed) "Hide value" else "Show value",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (value.isNotBlank()) {
                IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy value",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun CredentialFieldEditorRow(
    label: String,
    value: String,
    placeholder: String?,
    tooltip: String?,
    singleLine: Boolean,
    minLines: Int,
    isSecret: Boolean,
    isRevealed: Boolean,
    onValueChange: (String) -> Unit,
    onToggleReveal: () -> Unit,
    onCopy: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholder?.takeIf { it.isNotBlank() }?.let { ph -> { Text(ph) } },
        supportingText = tooltip?.takeIf { it.isNotBlank() }?.let { tip -> { Text(tip) } },
        modifier = Modifier.fillMaxWidth(),
        singleLine = singleLine,
        minLines = if (singleLine) 1 else minLines.coerceAtLeast(2),
        maxLines = if (singleLine) 1 else 6,
        shape = RoundedCornerShape(10.dp),
        textStyle =
            if (isSecret) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodyMedium
            },
        visualTransformation =
            if (isSecret && !isRevealed) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isSecret) {
                    IconButton(onClick = onToggleReveal, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (isRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (isRevealed) "Hide value" else "Show value",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (value.isNotBlank()) {
                    IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy value",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        },
    )
}
