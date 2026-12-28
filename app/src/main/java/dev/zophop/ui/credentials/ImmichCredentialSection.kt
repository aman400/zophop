package dev.zophop.ui.credentials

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
import dev.zophop.BuildConfig
import dev.zophop.ui.chats.ImmichApiClient
import dev.zophop.ui.chats.ImmichUrlSecurity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ImmichCredentialSection(credentialDataMap: Map<String, String>) {
    val scope = rememberCoroutineScope()
    var isTesting by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val rawUrl = credentialDataMap["serverUrl"].orEmpty().trim()
    val apiKey =
        credentialDataMap["apiKey"]?.trim()?.takeIf { it.isNotBlank() }
            ?: credentialDataMap["token"]?.trim().orEmpty()
    val validUrl = ImmichUrlSecurity.normalizeAndValidate(rawUrl, allowDebugHttp = BuildConfig.DEBUG)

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
                    isTesting = true
                    testStatus = null
                    scope.launch {
                        val res =
                            withContext(Dispatchers.IO) {
                                ImmichApiClient.verifyConnection(url, apiKey)
                            }
                        isTesting = false
                        testStatus =
                            res.fold(
                                onSuccess = { user ->
                                    val who = user.name.ifBlank { user.email }.ifBlank { "Connected" }
                                    true to "Connected as $who"
                                },
                                onFailure = { err ->
                                    false to (err.message ?: "Connection failed")
                                },
                            )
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
        }
    }
}
