package dev.zophop.ui.p2p

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.data.PeerProfileImageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun QrAndLinkSection(
    showCameraScanner: Boolean,
    isCameraPaused: Boolean,
    scannerResetKey: Int,
    manualUri: String,
    uriValidation: QrUriValidation,
    customAlias: String,
    allowOfflineSave: Boolean,
    isWorking: Boolean,
    onToggleCamera: () -> Unit,
    onQrDetected: (String) -> Unit,
    onInvalidQrDetected: () -> Unit,
    onScanAgain: () -> Unit,
    onManualUriChange: (String) -> Unit,
    onPasteUri: () -> Unit,
    onCustomAliasChange: (String) -> Unit,
    onAllowOfflineChange: (Boolean) -> Unit,
    onSubmitQr: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.QrCodeScanner,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pair via QR Code or Link",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Open camera on demand or paste a pairing URI",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (showCameraScanner) {
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(
                    onClick = onToggleCamera,
                    enabled = !isWorking,
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Close Camera", fontSize = 12.sp)
                }
            }
        }

        if (!showCameraScanner) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onToggleCamera,
                    enabled = !isWorking,
                    shape = RoundedCornerShape(12.dp),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 1.dp, pressedElevation = 0.dp),
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Scan QR Code",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalButton(
                    onClick = onPasteUri,
                    enabled = !isWorking,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Paste Link",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        AnimatedVisibility(visible = showCameraScanner) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CameraXQrScannerSection(
                    onQrCodeDetected = onQrDetected,
                    isPaused = isCameraPaused,
                    resetKey = scannerResetKey,
                    onInvalidQrDetected = { onInvalidQrDetected() },
                )
                if (isCameraPaused && !isWorking) {
                    OutlinedButton(
                        onClick = onScanAgain,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan Another QR")
                    }
                }
            }
        }

        OutlinedTextField(
            value = manualUri,
            onValueChange = onManualUriChange,
            enabled = !isWorking,
            label = { Text("Pairing URI") },
            placeholder = { Text("zophop://p2p/pair?...") },
            singleLine = true,
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (manualUri.isNotBlank()) {
                        IconButton(onClick = onScanAgain, enabled = !isWorking) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear URI", modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(onClick = onPasteUri, enabled = !isWorking) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "Paste Pairing URI", modifier = Modifier.size(18.dp))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        ParsedQrValidationBanner(validation = uriValidation)

        OutlinedTextField(
            value = customAlias,
            onValueChange = onCustomAliasChange,
            enabled = !isWorking,
            label = { Text("Peer Label (Optional)") },
            placeholder = { Text("Home Tablet / Work Phone") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !isWorking) { onAllowOfflineChange(!allowOfflineSave) }
                    .padding(vertical = 6.dp, horizontal = 2.dp),
        ) {
            Checkbox(
                checked = allowOfflineSave,
                enabled = !isWorking,
                onCheckedChange = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "Save peer locally even if offline right now",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val canSubmit = uriValidation is QrUriValidation.Ready && !isWorking
        Button(
            onClick = onSubmitQr,
            enabled = canSubmit,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (isWorking) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Pairing...")
            } else {
                Text(
                    when (uriValidation) {
                        is QrUriValidation.Ready ->
                            if (uriValidation.isTargetRepair) {
                                "Re-pair ${uriValidation.payload.deviceName}"
                            } else {
                                "Pair ${uriValidation.payload.deviceName}"
                            }
                        else -> "Pair Device"
                    },
                )
            }
        }
    }
}

@Composable
internal fun ParsedQrValidationBanner(validation: QrUriValidation) {
    when (validation) {
        is QrUriValidation.Empty -> Unit
        is QrUriValidation.InvalidSyntax -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Invalid ZopHop pairing link (must start with zophop://p2p/pair?...)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
        is QrUriValidation.SelfDevice -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "This is your own device's pairing code. Scan the other device instead.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
        is QrUriValidation.DuplicateBlocked -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text =
                        if (validation.isCrossCredentialRepair) {
                            "'${validation.existingName}' is saved under another credential. Select that credential to re-pair it."
                        } else {
                            "'${validation.existingName}' is already paired. Duplicate pairing is disabled — use Re-pair QR in Vault if needed."
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
        is QrUriValidation.Ready -> {
            val endpoint = validation.payload.vpnEndpoint.ifBlank { validation.payload.lanEndpoint }
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PairingPeerAvatarBadge(
                        peerId = validation.payload.peerId,
                        displayName = validation.payload.deviceName,
                        size = 38.dp,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text =
                                if (validation.isTargetRepair) {
                                    "Ready to re-pair: ${validation.payload.deviceName}"
                                } else {
                                    "Ready to pair: ${validation.payload.deviceName}"
                                },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (validation.payload.username.isNotBlank()) {
                            Text(
                                text = "@${validation.payload.username}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = "Peer ID: ${validation.payload.peerId.take(16)} • ${endpoint.ifBlank { "No endpoint" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PairingPeerAvatarBadge(
    peerId: String,
    displayName: String,
    size: androidx.compose.ui.unit.Dp,
) {
    val context = LocalContext.current
    val avatarBitmap by produceState<ImageBitmap?>(initialValue = null, peerId, displayName) {
        value =
            withContext(Dispatchers.IO) {
                val path =
                    PeerProfileImageStore.resolvePeerImagePath(
                        context = context,
                        pathOrUri = "",
                        peerId = peerId,
                        name = displayName,
                    )
                if (path.isNotBlank()) {
                    PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 128)?.asImageBitmap()
                } else {
                    null
                }
            }
    }
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.size(size),
    ) {
        val currentAvatar = avatarBitmap
        if (currentAvatar != null) {
            Image(
                bitmap = currentAvatar,
                contentDescription = displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = displayName.take(2).uppercase(Locale.ROOT).ifBlank { "ZP" },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}
