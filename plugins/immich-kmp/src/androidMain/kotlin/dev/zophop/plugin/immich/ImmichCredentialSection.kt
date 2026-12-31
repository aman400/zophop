package dev.zophop.plugin.immich

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ImmichCredentialSection(
    credentialDataMap: Map<String, String>,
    allowDebugHttp: Boolean = false,
    onTestWithTerminal: ((serverUrl: String, apiKey: String) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var isTesting by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var healthLogs by remember(credentialDataMap) { mutableStateOf<List<String>>(emptyList()) }

    val rawUrl = credentialDataMap["serverUrl"].orEmpty().trim()
    val apiKey =
        credentialDataMap["apiKey"]?.trim()?.takeIf { it.isNotBlank() }
            ?: credentialDataMap["token"]?.trim().orEmpty()
    val validUrl = ImmichUrlSecurity.normalizeAndValidate(rawUrl, allowDebugHttp = allowDebugHttp)

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                    fontWeight = FontWeight.SemiBold,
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
                    text = "Server URL must use HTTPS (or http://localhost / private LAN in debug builds).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = {
                    val url = validUrl ?: return@Button
                    if (onTestWithTerminal != null) {
                        onTestWithTerminal(url, apiKey)
                        return@Button
                    }
                    isTesting = true
                    testStatus = null
                    scope.launch {
                        val startMs = System.currentTimeMillis()
                        val runLogs = mutableListOf("[+0ms] Starting healthcheck for IMMICH_AUTH", "[+1ms] GET $url/api/users/me (x-api-key: ***)")
                        val res =
                            withContext(Dispatchers.IO) {
                                ImmichClient.verifyConnection(url, apiKey)
                            }
                        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                        isTesting = false
                        testStatus =
                            res.fold(
                                onSuccess = { user ->
                                    val who = user.name.ifBlank { user.email }.ifBlank { "Connected" }
                                    runLogs += "[+${elapsed}ms] PASS: Connected as $who (${elapsed}ms)"
                                    true to "Connected as $who"
                                },
                                onFailure = { err ->
                                    val msg = err.message ?: "Connection failed"
                                    runLogs += "[+${elapsed}ms] FAIL: $msg (${elapsed}ms)"
                                    false to msg
                                },
                            )
                        healthLogs = healthLogs + runLogs
                    }
                },
                enabled = !isTesting && validUrl != null && apiKey.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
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
                androidx.compose.material3.Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                    color = androidx.compose.ui.graphics.Color(0xFF0E141B),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = healthLogs.joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp),
                        ),
                        color = androidx.compose.ui.graphics.Color(0xFFD5E1EC),
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                    )
                }
            }
        }
    }
}
