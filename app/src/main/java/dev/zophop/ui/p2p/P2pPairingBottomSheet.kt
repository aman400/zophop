package dev.zophop.ui.p2p

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeviceHub
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.components.NoSwipeBottomSheet
import dev.zophop.p2p.ActivePairingSession
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val TAB_MY_QR = 0
private const val TAB_SCAN_QR = 1
private const val TAB_NEARBY = 2

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun P2pPairingBottomSheet(
    viewModel: MainViewModel,
    targetRepairCredentialId: String? = null,
    initialTab: Int = 0,
    onDismiss: () -> Unit,
    onPaired: (P2pPeerConfig) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val credentials by viewModel.credentials.collectAsState()
    val discoveredPeers by viewModel.discoveredMdnsPeers.collectAsState()

    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(TAB_MY_QR, TAB_NEARBY)) }
    var pairingSession by remember { mutableStateOf<ActivePairingSession?>(null) }
    var customVpnEndpoint by remember { mutableStateOf("") }
    var manualUri by remember { mutableStateOf("") }
    var customAlias by remember { mutableStateOf("") }
    var allowOfflineSave by remember { mutableStateOf(false) }
    var selectedPeerForPin by remember { mutableStateOf<DiscoveredMdnsPeer?>(null) }
    var pinInput by remember { mutableStateOf("") }
    var aliasInput by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    val latestCustomVpnEndpoint by rememberUpdatedState(customVpnEndpoint)

    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopP2pMdnsDiscovery()
            viewModel.closeP2pPairingSession()
        }
    }

    LaunchedEffect(selectedTab) {
        val isExpired = pairingSession?.let { System.currentTimeMillis() >= it.expiresAtMs } ?: true
        if (selectedTab == TAB_MY_QR && isExpired) {
            errorMessage = null
            pairingSession = viewModel.createP2pPairingSession(latestCustomVpnEndpoint)
        }
        if (selectedTab == TAB_NEARBY) {
            viewModel.startP2pMdnsDiscovery()
        } else {
            viewModel.stopP2pMdnsDiscovery()
        }
    }

    AutoRenewPairingSessionEffect(
        session = pairingSession,
        isActiveTab = selectedTab == TAB_MY_QR,
        onRenew = {
            errorMessage = null
            viewModel.createP2pPairingSession(latestCustomVpnEndpoint)
        },
        onSessionUpdated = { pairingSession = it },
    )

    LaunchedEffect(Unit) {
        viewModel.p2pPairingEvents.collect { pairedPeer ->
            Toast.makeText(
                context,
                "Paired with ${pairedPeer.name.ifBlank { pairedPeer.peerId }}",
                Toast.LENGTH_SHORT,
            ).show()
            onPaired(pairedPeer)
            onDismiss()
        }
    }

    fun submitQrUri(
        rawUri: String,
        alias: String,
        allowOffline: Boolean,
    ) {
        scope.launch {
            isWorking = true
            errorMessage = null
            statusMessage = null
            val result =
                viewModel.completeP2pQrScanPairing(
                    rawQrText = rawUri,
                    targetCredentialId = targetRepairCredentialId,
                    customAlias = alias,
                    allowOfflineSave = allowOffline,
                )
            isWorking = false
            result
                .onSuccess { peer ->
                    Toast.makeText(context, "Paired with ${peer.name}", Toast.LENGTH_SHORT).show()
                    onPaired(peer)
                    onDismiss()
                }.onFailure { err ->
                    errorMessage = err.message ?: "QR pairing failed"
                }
        }
    }

    fun submitPinPairing(
        peer: DiscoveredMdnsPeer,
        pin: String,
        alias: String,
    ) {
        scope.launch {
            isWorking = true
            errorMessage = null
            statusMessage = null
            val result =
                viewModel.completeP2pMdnsPinPairing(
                    discoveredPeer = peer,
                    shortPinCode = pin,
                    targetCredentialId = targetRepairCredentialId,
                    customAlias = alias,
                )
            isWorking = false
            result
                .onSuccess { paired ->
                    Toast.makeText(context, "Paired with ${paired.name}", Toast.LENGTH_SHORT).show()
                    onPaired(paired)
                    onDismiss()
                }.onFailure { err ->
                    errorMessage = err.message ?: "PIN pairing failed"
                }
        }
    }

    NoSwipeBottomSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PairingSheetHeader(
                isRepair = targetRepairCredentialId != null,
                onDismiss = onDismiss,
            )

            PairingSheetTabs(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it },
            )

            PairingSheetStatusBanners(
                errorMessage = errorMessage,
                statusMessage = statusMessage,
            )

            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (selectedTab) {
                    TAB_MY_QR ->
                        MyQrPairingTab(
                            session = pairingSession,
                            customVpnEndpoint = customVpnEndpoint,
                            onCustomVpnEndpointChange = { customVpnEndpoint = it },
                        )
                    TAB_SCAN_QR ->
                        ScanQrPairingTab(
                            manualUri = manualUri,
                            customAlias = customAlias,
                            allowOfflineSave = allowOfflineSave,
                            isWorking = isWorking,
                            onManualUriChange = { manualUri = it },
                            onCustomAliasChange = { customAlias = it },
                            onAllowOfflineChange = { allowOfflineSave = it },
                            onQrDetected = { detectedUri ->
                                manualUri = detectedUri
                                if (!isWorking) {
                                    submitQrUri(detectedUri, customAlias, allowOfflineSave)
                                }
                            },
                        )
                    TAB_NEARBY ->
                        NearbyMdnsPairingTab(
                            discoveredPeers = discoveredPeers,
                            existingPeerIds = credentials.mapNotNull { it.dataMap["peerId"]?.takeIf(String::isNotBlank) }.toSet(),
                            selectedPeerForPin = selectedPeerForPin,
                            pinInput = pinInput,
                            aliasInput = aliasInput,
                            isWorking = isWorking,
                            onPinInputChange = { pinInput = it },
                            onAliasInputChange = { aliasInput = it },
                            onSelectPeerForPin = { peer ->
                                selectedPeerForPin = peer
                                pinInput = ""
                                aliasInput = peer.deviceName
                            },
                            onRefreshKnownPeer = { peer ->
                                scope.launch {
                                    isWorking = true
                                    errorMessage = null
                                    statusMessage = null
                                    val result = viewModel.refreshP2pPeerFromMdns(peer)
                                    isWorking = false
                                    result
                                        .onSuccess { updated ->
                                            statusMessage = "Updated endpoint for ${updated.name}: ${updated.primaryEndpoint}"
                                        }.onFailure { err ->
                                            errorMessage = err.message ?: "Endpoint refresh failed"
                                        }
                                }
                            },
                        )
                }
            }

            PairingSheetBottomBar(
                state =
                    PairingBottomBarState(
                        selectedTab = selectedTab,
                        hasSession = pairingSession != null,
                        canSubmitQr = manualUri.isNotBlank(),
                        hasSelectedPinPeer = selectedPeerForPin != null,
                        canConfirmPin = pinInput.length == 6,
                        isWorking = isWorking,
                    ),
                onCopyUri = {
                    val uri = pairingSession?.payload?.toQrUri().orEmpty()
                    if (uri.isNotBlank()) {
                        clipboard.setText(AnnotatedString(uri))
                        Toast.makeText(context, "Pairing URI copied", Toast.LENGTH_SHORT).show()
                    }
                },
                onRegenerateQr = {
                    scope.launch {
                        errorMessage = null
                        pairingSession = viewModel.createP2pPairingSession(customVpnEndpoint)
                    }
                },
                onSubmitQr = { submitQrUri(manualUri, customAlias, allowOfflineSave) },
                onRescanMdns = { viewModel.startP2pMdnsDiscovery() },
                onCancelPin = { selectedPeerForPin = null },
                onConfirmPin = {
                    selectedPeerForPin?.let { peer ->
                        submitPinPairing(peer, pinInput, aliasInput)
                    }
                },
            )
        }
    }
}

internal data class PairingBottomBarState(
    val selectedTab: Int,
    val hasSession: Boolean,
    val canSubmitQr: Boolean,
    val hasSelectedPinPeer: Boolean,
    val canConfirmPin: Boolean,
    val isWorking: Boolean,
)

@Composable
private fun PairingSheetHeader(
    isRepair: Boolean,
    onDismiss: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.DeviceHub,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = if (isRepair) "Re-pair P2P Peer" else "Pair P2P Device",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Close",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PairingSheetTabs(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
) {
    PrimaryTabRow(selectedTabIndex = selectedTab) {
        Tab(
            selected = selectedTab == TAB_MY_QR,
            onClick = { onSelectTab(TAB_MY_QR) },
            text = { Text("My QR", maxLines = 1) },
            icon = { Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
        Tab(
            selected = selectedTab == TAB_SCAN_QR,
            onClick = { onSelectTab(TAB_SCAN_QR) },
            text = { Text("Scan QR", maxLines = 1) },
            icon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
        Tab(
            selected = selectedTab == TAB_NEARBY,
            onClick = { onSelectTab(TAB_NEARBY) },
            text = { Text("Nearby", maxLines = 1) },
            icon = { Icon(Icons.Default.WifiFind, contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
    }
}

@Composable
private fun PairingSheetStatusBanners(
    errorMessage: String?,
    statusMessage: String?,
) {
    if (!errorMessage.isNullOrBlank()) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(10.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    if (!statusMessage.isNullOrBlank()) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
            shape = RoundedCornerShape(10.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(10.dp),
            )
        }
    }
}

@Composable
internal fun PairingSheetBottomBar(
    state: PairingBottomBarState,
    onCopyUri: () -> Unit,
    onRegenerateQr: () -> Unit,
    onSubmitQr: () -> Unit,
    onRescanMdns: () -> Unit,
    onCancelPin: () -> Unit,
    onConfirmPin: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 6.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (state.selectedTab) {
                    TAB_MY_QR -> {
                        OutlinedButton(
                            onClick = onCopyUri,
                            enabled = state.hasSession,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy URI")
                        }
                        Button(
                            onClick = onRegenerateQr,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Regenerate")
                        }
                    }
                    TAB_SCAN_QR -> {
                        Button(
                            onClick = onSubmitQr,
                            enabled = state.canSubmitQr && !state.isWorking,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.isWorking) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Pairing...")
                            } else {
                                Text("Pair via Scanned / Pasted QR")
                            }
                        }
                    }
                    TAB_NEARBY -> {
                        if (state.hasSelectedPinPeer) {
                            OutlinedButton(
                                onClick = onCancelPin,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Cancel")
                            }
                            Button(
                                onClick = onConfirmPin,
                                enabled = state.canConfirmPin && !state.isWorking,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (state.isWorking) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Pairing...")
                                } else {
                                    Text("Confirm Pair")
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = onRescanMdns,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Rescan Nearby Peers")
                            }
                        }
                    }
                }
            }
        }
    }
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
private fun MyQrPairingTab(
    session: ActivePairingSession?,
    customVpnEndpoint: String,
    onCustomVpnEndpointChange: (String) -> Unit,
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(session) {
        while (session != null) {
            nowMs = System.currentTimeMillis()
            delay(1.seconds)
        }
    }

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

    val qrUri = remember(session) { session.payload.toQrUri() }
    val qrBitmap = remember(qrUri) { QrCodeBitmapHelper.generateQrBitmap(qrUri, 560) }
    val remainingSec = ((session.expiresAtMs - nowMs) / 1000L).coerceAtLeast(0L)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (qrBitmap != null) {
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.padding(4.dp),
            ) {
                Image(
                    bitmap = qrBitmap,
                    contentDescription = "ZopHop P2P Pairing QR Code",
                    modifier =
                        Modifier
                            .size(210.dp)
                            .padding(12.dp),
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "mDNS 6-Digit Pairing PIN",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = session.shortPinCode.chunked(3).joinToString(" "),
                        style = MaterialTheme.typography.headlineSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Text(
                    text = if (remainingSec > 0) "Expires in ${remainingSec}s" else "Renewing...",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Peer ID: ${session.payload.peerId}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                Text(
                    text = "VPN Endpoint: ${session.payload.vpnEndpoint.ifBlank { "Not detected" }}",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "LAN Endpoint: ${session.payload.lanEndpoint.ifBlank { "Not detected" }}",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "TLS Pin: ${session.payload.pinSha256.take(28)}...",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        OutlinedTextField(
            value = customVpnEndpoint,
            onValueChange = onCustomVpnEndpointChange,
            label = { Text("Tailscale / MagicDNS Override (Optional)") },
            placeholder = { Text("https://phone.tailnet.ts.net:8443") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ScanQrPairingTab(
    manualUri: String,
    customAlias: String,
    allowOfflineSave: Boolean,
    isWorking: Boolean,
    onManualUriChange: (String) -> Unit,
    onCustomAliasChange: (String) -> Unit,
    onAllowOfflineChange: (Boolean) -> Unit,
    onQrDetected: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CameraXQrScannerSection(
            onQrCodeDetected = onQrDetected,
        )

        OutlinedTextField(
            value = manualUri,
            onValueChange = onManualUriChange,
            enabled = !isWorking,
            label = { Text("Scanned / Pasted Pairing URI") },
            placeholder = { Text("zophop://p2p/pair?...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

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
            modifier = Modifier.fillMaxWidth(),
        ) {
            Checkbox(
                checked = allowOfflineSave,
                enabled = !isWorking,
                onCheckedChange = onAllowOfflineChange,
            )
            Text(
                text = "Save peer locally even if offline right now (manual two-way QR scan)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NearbyMdnsPairingTab(
    discoveredPeers: List<DiscoveredMdnsPeer>,
    existingPeerIds: Set<String>,
    selectedPeerForPin: DiscoveredMdnsPeer?,
    pinInput: String,
    aliasInput: String,
    isWorking: Boolean,
    onPinInputChange: (String) -> Unit,
    onAliasInputChange: (String) -> Unit,
    onSelectPeerForPin: (DiscoveredMdnsPeer) -> Unit,
    onRefreshKnownPeer: (DiscoveredMdnsPeer) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Discovered _zophop-p2p._tcp peers (${discoveredPeers.size})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )

        if (discoveredPeers.isEmpty()) {
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Text(
                    text = "Scanning local network via mDNS... Open 'My QR' or enable the P2P Listener on the target device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            discoveredPeers.forEach { peer ->
                val isKnown = peer.peerId in existingPeerIds
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = peer.deviceName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${peer.peerId} • ${peer.vpnEndpoint.ifBlank { peer.lanEndpoint }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isKnown) {
                                OutlinedButton(
                                    onClick = { onRefreshKnownPeer(peer) },
                                    enabled = !isWorking,
                                ) {
                                    Text("Refresh IP", fontSize = 12.sp)
                                }
                            } else {
                                Button(
                                    onClick = { onSelectPeerForPin(peer) },
                                    enabled = !isWorking,
                                ) {
                                    Text("Pair", fontSize = 12.sp)
                                }
                            }
                        }

                        if (selectedPeerForPin?.peerId == peer.peerId) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .background(
                                            MaterialTheme.colorScheme.surfaceContainerLow,
                                            RoundedCornerShape(10.dp),
                                        ).padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = pinInput,
                                    onValueChange = { onPinInputChange(it.filter(Char::isDigit).take(6)) },
                                    label = { Text("6-Digit PIN shown on ${peer.deviceName}") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = aliasInput,
                                    onValueChange = onAliasInputChange,
                                    label = { Text("Peer Name") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
