package dev.zophop.ui.p2p

import android.widget.Toast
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
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material.icons.filled.ZoomOutMap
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.core.ui.components.NoSwipeBottomSheet
import dev.zophop.p2p.ActivePairingSession
import dev.zophop.p2p.P2pServerStatus
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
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
    val credentialsState by viewModel.credentials.collectAsState()
    val credentials = credentialsState.orEmpty()
    val discoveredPeers by viewModel.discoveredMdnsPeers.collectAsState()
    val serverStatus by viewModel.p2pServerStatus.collectAsState()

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
    val latestPairingToken by rememberUpdatedState(pairingSession?.payload?.pairingToken)

    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopP2pMdnsDiscovery()
            viewModel.closeP2pPairingSession(latestPairingToken)
        }
    }

    LaunchedEffect(selectedTab) {
        val isExpired = pairingSession?.let { System.currentTimeMillis() >= it.expiresAtMs } ?: true
        if (selectedTab == TAB_MY_QR && isExpired) {
            errorMessage = null
            pairingSession = viewModel.createP2pPairingSession(latestCustomVpnEndpoint)
        }
        if (selectedTab == TAB_NEARBY) {
            viewModel.startP2pMdnsDiscovery(forceRestart = true)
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
                            serverStatus = serverStatus,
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
                    val overrideVpn = customVpnEndpoint.trim().trimEnd('/')
                    val effectivePayload =
                        pairingSession?.payload?.let { payload ->
                            if (overrideVpn.isNotBlank()) payload.copy(vpnEndpoint = overrideVpn) else payload
                        }
                    val uri = effectivePayload?.toQrUri().orEmpty()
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
                onRescanMdns = { viewModel.startP2pMdnsDiscovery(forceRestart = true) },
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
    serverStatus: P2pServerStatus,
    customVpnEndpoint: String,
    onCustomVpnEndpointChange: (String) -> Unit,
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showExpandedQr by remember { mutableStateOf(false) }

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
    val qrBitmap = remember(qrUri) { QrCodeBitmapHelper.generateQrBitmap(qrUri, 840) }
    val remainingSec = ((session.expiresAtMs - nowMs) / 1000L).coerceAtLeast(0L)

    if (showExpandedQr && qrBitmap != null) {
        val largeQrBitmap = remember(qrUri) { QrCodeBitmapHelper.generateQrBitmap(qrUri, 1024) } ?: qrBitmap
        ExpandedQrCodeDialog(
            qrBitmap = largeQrBitmap,
            deviceName = effectivePayload.deviceName,
            remainingSec = remainingSec,
            onDismiss = { showExpandedQr = false },
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!serverStatus.isRunning && serverStatus.lastError.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "P2P listener inactive (${serverStatus.lastError}). Another app/build may hold port ${serverStatus.port}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
        if (qrBitmap != null) {
            PairingQrPreviewCard(
                qrBitmap = qrBitmap,
                onExpandClick = { showExpandedQr = true },
            )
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
                Text("Peer ID: ${effectivePayload.peerId}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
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

@Composable
internal fun PairingQrPreviewCard(
    qrBitmap: ImageBitmap,
    onExpandClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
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
                        .size(256.dp)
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
private fun ExpandedQrHeader(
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
private fun ExpandedQrZoomableSurface(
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
private fun ExpandedQrZoomControls(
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
