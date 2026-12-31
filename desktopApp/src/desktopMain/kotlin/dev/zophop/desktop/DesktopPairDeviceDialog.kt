package dev.zophop.desktop

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.QrCodeCodec
import kotlinx.coroutines.launch
import java.awt.image.BufferedImage

@Composable
internal fun PairDeviceDialog(
    container: DesktopAppContainer,
    initialTab: Int = 0,
    replaceCompanionName: String? = null,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var session by remember { mutableStateOf<DesktopAppContainer.PairingSession?>(null) }
    var sessionError by remember { mutableStateOf<String?>(null) }
    var pasteUri by remember { mutableStateOf("") }
    var pairingInProgress by remember { mutableStateOf(false) }
    var pairStatus by remember { mutableStateOf<String?>(null) }
    var pairIsError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(Unit) {
        runCatching { container.createPairingSession() }
            .onSuccess { session = it }
            .onFailure { sessionError = it.message ?: "Failed to start pairing session" }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (replaceCompanionName != null) "Replace Companion Device" else "Pair P2P Device",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Show QR / URI") })
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text(if (replaceCompanionName != null) "Paste Companion URI" else "Paste Peer URI") },
                    )
                }
                if (replaceCompanionName != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "Pairing a new phone will wipe all local data synced from $replaceCompanionName (chats, media, profiles & synced peers) and switch immediately.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                if (selectedTab == 0) {
                    val activeSession = session
                    if (sessionError != null) {
                        Text(sessionError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    } else if (activeSession == null) {
                        Text("Generating pairing QR & PIN...")
                    } else {
                        val qrBitmap = remember(activeSession.qrUri) { renderQrBitmap(activeSession.qrUri, 260) }
                        if (qrBitmap != null) {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = androidx.compose.ui.graphics.Color.White,
                                    modifier = Modifier.padding(4.dp),
                                ) {
                                    Image(
                                        bitmap = qrBitmap,
                                        contentDescription = "Pairing QR Code",
                                        modifier = Modifier.size(220.dp).padding(10.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            if (replaceCompanionName != null) {
                                "Scan or paste this QR / URI on the new phone (Vault → Linked Desktops → Link Desktop → Scan / Paste):"
                            } else {
                                "Scan or paste this QR / URI in ZopHop on Android/iOS (Vault → Linked Desktops → Link Desktop → Scan / Paste for Companion Mode, or P2P Devices → Pair):"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                activeSession.qrUri,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { clipboard.setText(AnnotatedString(activeSession.qrUri)) },
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy URI")
                            }
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        runCatching { container.createPairingSession() }
                                            .onSuccess { session = it }
                                            .onFailure { sessionError = it.message }
                                    }
                                },
                            ) {
                                Text("Regenerate")
                            }
                        }
                    }
                } else {
                    Text(
                        if (replaceCompanionName != null) {
                            "Paste the Companion pairing URI from the new phone (Vault → Linked Desktops → Link Desktop):"
                        } else {
                            "Paste the `zophop://p2p/pair?...` URI from your Android or iOS device:"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = pasteUri,
                        onValueChange = { pasteUri = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("zophop://p2p/pair?...") },
                        minLines = 3,
                        maxLines = 5,
                    )
                    pairStatus?.let { msg ->
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (pairIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                    Button(
                        enabled = !pairingInProgress && pasteUri.isNotBlank(),
                        colors =
                            if (replaceCompanionName != null) {
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                        onClick = {
                            if (replaceCompanionName != null) {
                                val parsed = P2pPairingPayload.parse(pasteUri.trim())
                                if (parsed == null || !parsed.isCompanionPairing) {
                                    pairIsError = true
                                    pairStatus =
                                        "Please paste a Companion pairing URI from Vault → Linked Desktops → Link Desktop on Android."
                                    return@Button
                                }
                            }
                            pairingInProgress = true
                            pairStatus = null
                            scope.launch {
                                val res = container.pairWithUri(pasteUri)
                                pairingInProgress = false
                                res.onSuccess { peer ->
                                    pairIsError = false
                                    pairStatus = "Paired with ${peer.deviceName.ifBlank { peer.peerId }}!"
                                }.onFailure { err ->
                                    pairIsError = true
                                    pairStatus = err.message ?: "Pairing failed"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            when {
                                pairingInProgress -> "Pairing..."
                                replaceCompanionName != null -> "Wipe & Replace Companion"
                                else -> "Pair Device"
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

private fun renderQrBitmap(
    content: String,
    sizePx: Int,
): ImageBitmap? {
    val matrix = QrCodeCodec.encodeMatrix(content, sizePx) ?: return null
    val image = BufferedImage(matrix.width, matrix.height, BufferedImage.TYPE_INT_ARGB)
    image.setRGB(0, 0, matrix.width, matrix.height, matrix.argbPixels, 0, matrix.width)
    return image.toComposeImageBitmap()
}
