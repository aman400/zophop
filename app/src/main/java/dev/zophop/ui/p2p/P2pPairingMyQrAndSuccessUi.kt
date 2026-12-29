package dev.zophop.ui.p2p

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.p2p.ActivePairingSession
import dev.zophop.p2p.P2pServerStatus
import dev.zophop.plugin.p2p.P2pPeerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Composable
internal fun MyQrAndPinContent(
    session: ActivePairingSession?,
    serverStatus: P2pServerStatus,
    customVpnEndpoint: String,
    uriCopied: Boolean,
    isRegenerating: Boolean,
    isRetryingListener: Boolean,
    onCustomVpnEndpointChange: (String) -> Unit,
    onApplyVpnOverride: () -> Unit,
    onCopyUri: () -> Unit,
    onRegenerateQr: () -> Unit,
    onRetryListener: () -> Unit,
) {
    var showExpandedQr by remember { mutableStateOf(false) }

    ListenerStatusCard(
        serverStatus = serverStatus,
        isRetryingListener = isRetryingListener,
        onRetryListener = onRetryListener,
    )

    if (session == null) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    val overrideVpn = customVpnEndpoint.trim().trimEnd('/')
    val effectivePayload =
        remember(session, overrideVpn) {
            if (overrideVpn.isNotBlank()) {
                session.payload.copy(vpnEndpoint = overrideVpn)
            } else {
                session.payload
            }
        }
    val qrUri = remember(effectivePayload) { effectivePayload.toQrUri() }
    val qrBitmap by produceState<ImageBitmap?>(initialValue = null, qrUri) {
        value =
            withContext(Dispatchers.Default) {
                QrCodeBitmapHelper.generateQrBitmap(qrUri, 840)
            }
    }

    if (showExpandedQr && qrBitmap != null) {
        val largeQrBitmap by produceState<ImageBitmap?>(initialValue = qrBitmap, qrUri) {
            value =
                withContext(Dispatchers.Default) {
                    QrCodeBitmapHelper.generateQrBitmap(qrUri, 1024)
                } ?: qrBitmap
        }
        val remainingSec = ((session.expiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
        ExpandedQrCodeDialog(
            qrBitmap = largeQrBitmap ?: qrBitmap!!,
            deviceName = effectivePayload.deviceName,
            remainingSec = remainingSec,
            onDismiss = { showExpandedQr = false },
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val currentQr = qrBitmap
        if (currentQr != null) {
            PairingQrPreviewCard(
                qrBitmap = currentQr,
                deviceName = effectivePayload.deviceName,
                username = effectivePayload.username,
                onExpandClick = { showExpandedQr = true },
            )
        } else {
            Box(
                modifier = Modifier.size(264.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onCopyUri,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (uriCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (uriCopied) "Copied ✓" else "Copy Link")
            }
            Button(
                onClick = onRegenerateQr,
                enabled = !isRegenerating,
                modifier = Modifier.weight(1f),
            ) {
                if (isRegenerating) {
                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isRegenerating) "Generating..." else "New Code")
            }
        }

        PairingPinCountdownCard(
            shortPinCode = session.shortPinCode,
            expiresAtMs = session.expiresAtMs,
            generatedAtMs = session.payload.generatedAtMs,
        )

        OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Peer ID: ${effectivePayload.peerId}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "VPN Endpoint: ${effectivePayload.vpnEndpoint.ifBlank { "Not detected" }}",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "LAN Endpoint: ${effectivePayload.lanEndpoint.ifBlank { "Not detected" }}",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "TLS Pin: ${effectivePayload.pinSha256.take(28)}...",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = customVpnEndpoint,
                onValueChange = onCustomVpnEndpointChange,
                label = { Text("Tailscale / MagicDNS Override") },
                placeholder = { Text("https://phone.tailnet.ts.net:8443") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onApplyVpnOverride,
                enabled = !isRegenerating,
                modifier = Modifier.padding(top = 6.dp),
            ) {
                Text("Apply")
            }
        }
    }
}

@Composable
internal fun ListenerStatusCard(
    serverStatus: P2pServerStatus,
    isRetryingListener: Boolean,
    onRetryListener: () -> Unit,
) {
    if (serverStatus.isRunning) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Listener active on port ${serverStatus.port} • Waiting for peer to connect...",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                LinearProgressIndicator(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(999.dp)),
                )
            }
        }
    } else {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "P2P Listener Inactive",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        text =
                            serverStatus.lastError.ifBlank {
                                "Port ${serverStatus.port} is not listening for incoming pairing requests."
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onRetryListener,
                    enabled = !isRetryingListener,
                ) {
                    if (isRetryingListener) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text("Retry Listener")
                }
            }
        }
    }
}

@Composable
internal fun PairingSuccessContent(
    peer: P2pPeerConfig,
    isRepair: Boolean,
    onDone: () -> Unit,
    onPairAnother: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val displayName = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId }
    val avatarBitmap by produceState<ImageBitmap?>(initialValue = null, peer.avatarUri, peer.peerId, displayName) {
        value =
            withContext(Dispatchers.IO) {
                val path =
                    PeerProfileImageStore.resolvePeerImagePath(
                        context = context,
                        pathOrUri = peer.avatarUri,
                        peerId = peer.peerId,
                        name = displayName,
                    )
                if (path.isNotBlank()) PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 256)?.asImageBitmap() else null
            }
    }
    val coverBitmap by produceState<ImageBitmap?>(initialValue = null, peer.coverUri, peer.peerId, displayName) {
        value =
            withContext(Dispatchers.IO) {
                val path =
                    PeerProfileImageStore.resolvePeerImagePath(
                        context = context,
                        pathOrUri = peer.coverUri,
                        peerId = peer.peerId,
                        name = displayName,
                        isCover = true,
                    )
                if (path.isNotBlank()) PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 720)?.asImageBitmap() else null
            }
    }
    val cs = MaterialTheme.colorScheme

    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val pairedAtLabel =
        remember(peer.lastSeenAt) {
            if (peer.lastSeenAt > 0L) {
                java.text.SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(java.util.Date(peer.lastSeenAt))
            } else {
                "Just now"
            }
        }
    val hasCustomAlias =
        peer.name.isNotBlank() &&
            peer.deviceName.isNotBlank() &&
            !peer.name.equals(peer.deviceName, ignoreCase = true)

    Column(
        modifier = modifier.testTag("pairing_success_view"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        PairingSuccessHeroCard(
            displayName = displayName,
            deviceName = if (hasCustomAlias) peer.deviceName else "",
            username = peer.username,
            isRepair = isRepair,
            keyVersion = peer.keyVersion,
            avatarBitmap = avatarBitmap,
            coverBitmap = coverBitmap,
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (isRepair) "Device Re-paired!" else "Device Paired!",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "$displayName is now verified with SPKI-pinned TLS.",
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }

        OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = cs.surfaceContainerLow),
            border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.7f)),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                PairingDetailRow(
                    label = "Peer ID",
                    value = peer.peerId,
                    monospace = true,
                    onCopy = {
                        clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(peer.peerId))
                        android.widget.Toast.makeText(context, "Peer ID copied", android.widget.Toast.LENGTH_SHORT).show()
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = cs.outlineVariant.copy(alpha = 0.45f),
                )
                PairingDetailRow(
                    label = "Primary Endpoint",
                    value = peer.primaryEndpoint.ifBlank { "Pending discovery" },
                    badgeLabel = classifyPairingEndpoint(peer.primaryEndpoint),
                )
                if (peer.fallbackEndpoint.isNotBlank()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        color = cs.outlineVariant.copy(alpha = 0.45f),
                    )
                    PairingDetailRow(
                        label = "Fallback Endpoint",
                        value = peer.fallbackEndpoint,
                        badgeLabel = classifyPairingEndpoint(peer.fallbackEndpoint),
                    )
                }
                if (peer.blobServerUrl.isNotBlank()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        color = cs.outlineVariant.copy(alpha = 0.45f),
                    )
                    PairingDetailRow(
                        label = "Blob Server",
                        value = peer.blobServerUrl,
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = cs.outlineVariant.copy(alpha = 0.45f),
                )
                PairingDetailRow(
                    label = "TLS Pin (SHA-256)",
                    value = if (peer.pinSha256.length > 28) "${peer.pinSha256.take(28)}…" else peer.pinSha256.ifBlank { "Pending" },
                    monospace = true,
                    onCopy =
                        peer.pinSha256.takeIf { it.isNotBlank() }?.let { fullPin ->
                            {
                                clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(fullPin))
                                android.widget.Toast.makeText(context, "TLS pin copied", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = cs.outlineVariant.copy(alpha = 0.45f),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Security",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        Text(
                            text = "E2EE • SPKI mTLS • Key v${peer.keyVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = cs.onSurface,
                        )
                    }
                    Text(
                        text = pairedAtLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onDone,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Text("Done", fontWeight = FontWeight.SemiBold)
            }
            if (!isRepair) {
                OutlinedButton(
                    onClick = onPairAnother,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                ) {
                    Text("Pair Another Device")
                }
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
internal fun PairingSuccessHeroCard(
    displayName: String,
    deviceName: String,
    username: String,
    isRepair: Boolean,
    keyVersion: Int,
    avatarBitmap: ImageBitmap?,
    coverBitmap: ImageBitmap?,
) {
    val cs = MaterialTheme.colorScheme
    val bannerHeight = if (coverBitmap != null) 112.dp else 72.dp
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.7f)),
        colors = CardDefaults.outlinedCardColors(containerColor = cs.surface),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(bannerHeight),
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors =
                                            listOf(
                                                Color.Black.copy(alpha = 0.18f),
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.35f),
                                            ),
                                    ),
                                ),
                    )
                } else {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        colors =
                                            listOf(
                                                cs.primaryContainer.copy(alpha = 0.85f),
                                                cs.secondaryContainer.copy(alpha = 0.65f),
                                            ),
                                    ),
                                ),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.56f),
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.25f)),
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = Color(0xFF4ADE80),
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (isRepair) "Re-paired • v$keyVersion" else "Verified • v$keyVersion",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Solid surface profile section strictly below the cover image for guaranteed text contrast
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(cs.surface)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = cs.primaryContainer,
                    border = BorderStroke(2.5.dp, cs.surface),
                    shadowElevation = 2.dp,
                    modifier = Modifier.size(62.dp),
                ) {
                    if (avatarBitmap != null) {
                        Image(
                            bitmap = avatarBitmap,
                            contentDescription = displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = displayName.take(2).uppercase(Locale.ROOT).ifBlank { "ZP" },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = cs.onPrimaryContainer,
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (username.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = cs.primaryContainer.copy(alpha = 0.6f),
                        ) {
                            Text(
                                text = "@$username",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (deviceName.isNotBlank()) {
                        Text(
                            text = "Device: $deviceName",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = cs.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PairingDetailRow(
    label: String,
    value: String,
    monospace: Boolean = false,
    badgeLabel: String = "",
    onCopy: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = if (onCopy != null) 4.dp else 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
                if (badgeLabel.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color =
                            if (badgeLabel == "VPN") {
                                cs.primaryContainer.copy(alpha = 0.7f)
                            } else {
                                cs.secondaryContainer.copy(alpha = 0.7f)
                            },
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (badgeLabel == "VPN") cs.primary else cs.secondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onCopy != null) {
            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy $label",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

internal fun classifyPairingEndpoint(endpoint: String): String =
    when {
        endpoint.isBlank() -> ""
        dev.zophop.plugin.p2p.P2pNetworkUtils
            .isVpnEndpointUrl(endpoint) -> "VPN"
        else -> "LAN"
    }

@Composable
internal fun AutoRenewPairingSessionEffect(
    session: ActivePairingSession?,
    isActiveTab: Boolean,
    nowProvider: () -> Long = { System.currentTimeMillis() },
    onRenew: suspend () -> ActivePairingSession,
    onSessionUpdated: (ActivePairingSession) -> Unit,
) {
    LaunchedEffect(session, isActiveTab) {
        val currentSession = session ?: return@LaunchedEffect
        if (!isActiveTab) return@LaunchedEffect
        val waitMs = (currentSession.expiresAtMs - nowProvider()).coerceAtLeast(0L)
        if (waitMs > 0L) {
            delay(waitMs.milliseconds)
        }
        val renewed = onRenew()
        onSessionUpdated(renewed)
    }
}

@Composable
internal fun PairingQrPreviewCard(
    qrBitmap: ImageBitmap,
    deviceName: String = "",
    username: String = "",
    onExpandClick: () -> Unit,
) {
    val context = LocalContext.current
    val selfAvatar by produceState<ImageBitmap?>(initialValue = null, deviceName) {
        value =
            withContext(Dispatchers.IO) {
                val path =
                    PeerProfileImageStore.resolvePeerImagePath(
                        context = context,
                        pathOrUri = "",
                        peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                        name = deviceName,
                    )
                if (path.isNotBlank()) PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 128)?.asImageBitmap() else null
            }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (deviceName.isNotBlank() || username.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(32.dp),
                ) {
                    val currentSelfAvatar = selfAvatar
                    if (currentSelfAvatar != null) {
                        Image(
                            bitmap = currentSelfAvatar,
                            contentDescription = deviceName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = deviceName.take(2).uppercase(Locale.ROOT).ifBlank { "ME" },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                Column {
                    if (deviceName.isNotBlank()) {
                        Text(
                            text = deviceName,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (username.isNotBlank()) {
                        Text(
                            text = "@$username",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier =
                Modifier
                    .padding(4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onExpandClick)
                    .testTag("pairing_qr_card"),
        ) {
            Image(
                bitmap = qrBitmap,
                contentDescription = "ZopHop P2P Pairing QR Code",
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.None,
                modifier =
                    Modifier
                        .size(236.dp)
                        .padding(14.dp),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier =
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onExpandClick)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Icon(
                imageVector = Icons.Default.ZoomOutMap,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "Tap QR to expand & zoom",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
internal fun PairingPinCountdownCard(
    shortPinCode: String,
    expiresAtMs: Long,
    generatedAtMs: Long,
) {
    var nowMs by remember(expiresAtMs) { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(expiresAtMs) {
        while (nowMs < expiresAtMs) {
            delay(1.seconds)
            nowMs = System.currentTimeMillis()
        }
    }

    val remainingSec = ((expiresAtMs - nowMs) / 1000L).coerceAtLeast(0L)
    val totalSec = ((expiresAtMs - generatedAtMs) / 1000L).takeIf { it > 0L }
        ?: (SESSION_TTL_ESTIMATE_MS / 1000L)
    val progress = (remainingSec.toFloat() / totalSec.toFloat()).coerceIn(0f, 1f)

    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Nearby 6-Digit Pairing PIN",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = shortPinCode.chunked(3).joinToString(" "),
                        style = MaterialTheme.typography.headlineSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Text(
                    text = if (remainingSec > 0) "${remainingSec}s left" else "Renewing...",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp)),
            )
        }
    }
}

@Composable
internal fun ExpandedQrCodeDialog(
    qrBitmap: ImageBitmap,
    deviceName: String,
    remainingSec: Long,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = Color.Black.copy(alpha = 0.92f),
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag("expanded_qr_dialog"),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                ExpandedQrHeader(
                    deviceName = deviceName,
                    remainingSec = remainingSec,
                    onDismiss = onDismiss,
                )

                ExpandedQrZoomableSurface(
                    qrBitmap = qrBitmap,
                    scale = scale,
                    offset = offset,
                    onScaleAndOffsetChange = { nextScale, nextOffset ->
                        scale = nextScale
                        offset = nextOffset
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                )

                ExpandedQrZoomControls(
                    scale = scale,
                    onZoomOut = {
                        val next = (scale - 0.5f).coerceIn(1f, 3.5f)
                        scale = next
                        if (next <= 1.01f) offset = Offset.Zero
                    },
                    onReset = {
                        scale = 1f
                        offset = Offset.Zero
                    },
                    onZoomIn = {
                        scale = (scale + 0.5f).coerceIn(1f, 3.5f)
                    },
                )
            }
        }
    }
}

@Composable
internal fun ExpandedQrHeader(
    deviceName: String,
    remainingSec: Long,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(
                text = deviceName.ifBlank { "ZopHop P2P QR" },
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (remainingSec > 0) "Expires in ${remainingSec}s" else "Renewing...",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.75f),
            )
        }
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Close expanded QR",
                tint = Color.White,
            )
        }
    }
}

@Composable
internal fun ExpandedQrZoomableSurface(
    qrBitmap: ImageBitmap,
    scale: Float,
    offset: Offset,
    onScaleAndOffsetChange: (Float, Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val maxPanX = (constraints.maxWidth * (scale - 1f) / 2f).coerceAtLeast(0f)
        val maxPanY = (constraints.maxHeight * (scale - 1f) / 2f).coerceAtLeast(0f)
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(20.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .pointerInput(scale, offset) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 3.5f)
                            val nextMaxX = (size.width * (nextScale - 1f) / 2f).coerceAtLeast(0f)
                            val nextMaxY = (size.height * (nextScale - 1f) / 2f).coerceAtLeast(0f)
                            val nextOffset =
                                if (nextScale <= 1.01f) {
                                    Offset.Zero
                                } else {
                                    Offset(
                                        x = (offset.x + pan.x).coerceIn(-nextMaxX, nextMaxX),
                                        y = (offset.y + pan.y).coerceIn(-nextMaxY, nextMaxY),
                                    )
                                }
                            onScaleAndOffsetChange(nextScale, nextOffset)
                        }
                    }.pointerInput(scale) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.15f) {
                                    onScaleAndOffsetChange(1f, Offset.Zero)
                                } else {
                                    onScaleAndOffsetChange(2f, Offset.Zero)
                                }
                            },
                        )
                    }.clip(RoundedCornerShape(20.dp)),
        ) {
            Image(
                bitmap = qrBitmap,
                contentDescription = "Expanded ZopHop P2P Pairing QR Code",
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.None,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(18.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x.coerceIn(-maxPanX, maxPanX)
                            translationY = offset.y.coerceIn(-maxPanY, maxPanY)
                        },
            )
        }
    }
}

@Composable
internal fun ExpandedQrZoomControls(
    scale: Float,
    onZoomOut: () -> Unit,
    onReset: () -> Unit,
    onZoomIn: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            color = Color.White.copy(alpha = 0.14f),
            shape = RoundedCornerShape(999.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                IconButton(onClick = onZoomOut, enabled = scale > 1.01f) {
                    Icon(
                        imageVector = Icons.Default.ZoomOut,
                        contentDescription = "Zoom out QR",
                        tint = Color.White,
                    )
                }
                TextButton(onClick = onReset) {
                    Text(
                        text = "${(scale * 100).roundToInt()}%",
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onZoomIn, enabled = scale < 3.49f) {
                    Icon(
                        imageVector = Icons.Default.ZoomIn,
                        contentDescription = "Zoom in QR",
                        tint = Color.White,
                    )
                }
            }
        }
        Text(
            text = "Pinch or double-tap to zoom • Drag to pan",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.75f),
        )
    }
}
