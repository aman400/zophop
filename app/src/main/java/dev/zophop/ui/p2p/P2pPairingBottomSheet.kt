package dev.zophop.ui.p2p

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeviceHub
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.core.ui.components.P2pListenerStatusBanner
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.p2p.ActivePairingSession
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

const val PAIRING_MODE_CONNECT = 0
const val PAIRING_MODE_MY_QR = 1

internal const val COPY_FEEDBACK_DURATION_MS = 2500L
internal const val SESSION_TTL_ESTIMATE_MS = 180_000L

internal sealed interface QrUriValidation {
    data object Empty : QrUriValidation

    data object InvalidSyntax : QrUriValidation

    data object SelfDevice : QrUriValidation

    data class DuplicateBlocked(
        val existingName: String,
        val isCrossCredentialRepair: Boolean,
    ) : QrUriValidation

    data class Ready(
        val payload: P2pPairingPayload,
        val isTargetRepair: Boolean,
    ) : QrUriValidation
}

internal fun evaluateQrUriValidation(
    rawUri: String,
    localPeerId: String,
    pairedByPeerId: Map<String, Credential>,
    targetRepairCredentialId: String?,
): QrUriValidation {
    val trimmed = rawUri.trim()
    val payload = if (trimmed.isBlank()) null else P2pPairingPayload.parse(trimmed)
    return when {
        trimmed.isBlank() -> QrUriValidation.Empty
        payload == null -> QrUriValidation.InvalidSyntax
        localPeerId.isNotBlank() && payload.peerId.equals(localPeerId, ignoreCase = true) ->
            QrUriValidation.SelfDevice
        else -> {
            val existing = pairedByPeerId[payload.peerId.lowercase(Locale.ROOT)]
            val targetId = targetRepairCredentialId?.trim().orEmpty()
            val matchesTarget =
                existing != null &&
                    targetId.isNotBlank() &&
                    existing.id.equals(targetId, ignoreCase = true)
            if (existing != null && !matchesTarget) {
                val displayName =
                    existing.name.ifBlank {
                        existing.dataMap["deviceName"].orEmpty().ifBlank { payload.peerId }
                    }
                QrUriValidation.DuplicateBlocked(
                    existingName = displayName,
                    isCrossCredentialRepair = targetId.isNotBlank(),
                )
            } else {
                QrUriValidation.Ready(
                    payload = payload,
                    isTargetRepair = targetId.isNotBlank(),
                )
            }
        }
    }
}

internal fun qrValidationErrorMessage(validation: QrUriValidation): String? =
    when (validation) {
        is QrUriValidation.Empty -> "Scan a QR code or paste a pairing link first"
        is QrUriValidation.InvalidSyntax -> "Not a valid ZopHop pairing link (zophop://p2p/pair?...)"
        is QrUriValidation.SelfDevice -> "Cannot pair this device with itself"
        is QrUriValidation.DuplicateBlocked ->
            if (validation.isCrossCredentialRepair) {
                "'${validation.existingName}' is saved under another credential. Re-pair that credential instead."
            } else {
                "'${validation.existingName}' is already paired. Use 'Re-pair QR' in Vault to update it."
            }
        is QrUriValidation.Ready -> null
    }

private fun buildPairedByPeerIdMap(credentials: List<Credential>): Map<String, Credential> =
    credentials
        .asSequence()
        .filter { it.type.equals(CredentialType.P2P_PEER, ignoreCase = true) }
        .mapNotNull { cred ->
            val peerId = cred.dataMap["peerId"]?.trim()?.lowercase(Locale.ROOT)
            if (peerId.isNullOrBlank()) null else peerId to cred
        }.toMap()

private fun buildEffectivePairingUri(
    session: ActivePairingSession?,
    customVpnEndpoint: String,
): String {
    val overrideVpn = customVpnEndpoint.trim().trimEnd('/')
    val effectivePayload =
        session?.payload?.let { payload ->
            if (overrideVpn.isNotBlank()) payload.copy(vpnEndpoint = overrideVpn) else payload
        }
    return effectivePayload?.toQrUri().orEmpty()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun P2pPairingBottomSheet(
    viewModel: MainViewModel,
    targetRepairCredentialId: String? = null,
    initialTab: Int = PAIRING_MODE_CONNECT,
    initialPairingUri: String? = null,
    onDismiss: () -> Unit,
    onPaired: (P2pPeerConfig) -> Unit = {},
) {
    val credentialsState by viewModel.credentials.collectAsState()
    val serverStatus by viewModel.p2pServerStatus.collectAsState()
    val pairedByPeerId = remember(credentialsState) { buildPairedByPeerIdMap(credentialsState.orEmpty()) }

    var selectedMode by remember {
        mutableIntStateOf(
            if (targetRepairCredentialId != null || !initialPairingUri.isNullOrBlank()) {
                PAIRING_MODE_CONNECT
            } else {
                initialTab.coerceIn(PAIRING_MODE_CONNECT, PAIRING_MODE_MY_QR)
            },
        )
    }
    var pairedSuccessPeer by remember { mutableStateOf<P2pPeerConfig?>(null) }
    var pairingSession by remember { mutableStateOf<ActivePairingSession?>(null) }
    var customVpnEndpoint by remember { mutableStateOf("") }
    var resetCounter by remember { mutableIntStateOf(0) }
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

    LaunchedEffect(selectedMode, pairedSuccessPeer) {
        if (pairedSuccessPeer != null) {
            viewModel.stopP2pMdnsDiscovery()
            return@LaunchedEffect
        }
        val isExpired = pairingSession?.let { System.currentTimeMillis() >= it.expiresAtMs } ?: true
        if (selectedMode == PAIRING_MODE_MY_QR && isExpired) {
            errorMessage = null
            pairingSession = viewModel.createP2pPairingSession(latestCustomVpnEndpoint)
        }
        if (selectedMode == PAIRING_MODE_CONNECT) {
            viewModel.startP2pMdnsDiscovery(forceRestart = false)
        } else {
            viewModel.stopP2pMdnsDiscovery()
        }
    }

    AutoRenewPairingSessionEffect(
        session = pairingSession,
        isActiveTab = selectedMode == PAIRING_MODE_MY_QR && pairedSuccessPeer == null,
        onRenew = {
            errorMessage = null
            viewModel.createP2pPairingSession(latestCustomVpnEndpoint)
        },
        onSessionUpdated = { pairingSession = it },
    )

    LaunchedEffect(Unit) {
        viewModel.p2pPairingEvents.collect { pairedPeer ->
            pairedSuccessPeer = pairedPeer
            onPaired(pairedPeer)
        }
    }

    Dialog(
        onDismissRequest = { if (!isWorking) onDismiss() },
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Scaffold(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .imePadding(),
                topBar = {
                    P2pPairingTopBar(
                        isRepair = targetRepairCredentialId != null,
                        isWorking = isWorking,
                        onDismiss = onDismiss,
                    )
                },
            ) { innerPadding ->
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                ) {
                    val activeSuccess = pairedSuccessPeer
                    if (activeSuccess != null) {
                        PairingSuccessContent(
                            peer = activeSuccess,
                            isRepair = targetRepairCredentialId != null,
                            onDone = onDismiss,
                            onPairAnother = {
                                pairedSuccessPeer = null
                                resetCounter++
                                errorMessage = null
                                statusMessage = null
                            },
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(20.dp),
                        )
                    } else {
                        var isListenerActionBusy by remember { mutableStateOf(false) }
                        val pairingScope = rememberCoroutineScope()
                        P2pListenerStatusBanner(
                            model = serverStatus.toBannerModel(isBusy = isListenerActionBusy),
                            isScanOnlyContext = selectedMode == PAIRING_MODE_CONNECT,
                            onEnable = {
                                viewModel.toggleP2pServerEnabled(true)
                                statusMessage = "Enabling P2P listener..."
                            },
                            onUseFreePort = { freePort ->
                                viewModel.switchToFreeP2pPort(freePort)
                                statusMessage = "Switched P2P listener to port $freePort"
                            },
                            onRetry = {
                                pairingScope.launch {
                                    isListenerActionBusy = true
                                    errorMessage = null
                                    val updated = viewModel.retryP2pListener()
                                    isListenerActionBusy = false
                                    if (updated.isRunning) {
                                        statusMessage = "Listener active on port ${updated.port}"
                                    } else {
                                        errorMessage =
                                            updated.lastError.ifBlank {
                                                "Could not start listener on port ${updated.port}"
                                            }
                                    }
                                }
                            },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )

                        PairingModeToggleBar(
                            selectedMode = selectedMode,
                            onSelectMode = { mode ->
                                selectedMode = mode
                                errorMessage = null
                                statusMessage = null
                            },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )

                        if (targetRepairCredentialId != null) {
                            RepairModeNoticeBanner(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }

                        PairingSheetStatusBanners(
                            errorMessage = errorMessage,
                            statusMessage = statusMessage,
                            onDismissError = { errorMessage = null },
                            onDismissStatus = { statusMessage = null },
                        )

                        Column(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            when (selectedMode) {
                                PAIRING_MODE_CONNECT ->
                                    ConnectModeContentHost(
                                        viewModel = viewModel,
                                        localPeerId = serverStatus.peerId,
                                        pairedByPeerId = pairedByPeerId,
                                        targetRepairCredentialId = targetRepairCredentialId,
                                        initialPairingUri = initialPairingUri,
                                        resetCounter = resetCounter,
                                        isWorking = isWorking,
                                        onWorkingChange = { isWorking = it },
                                        onErrorChange = { errorMessage = it },
                                        onStatusChange = { statusMessage = it },
                                        onPairedSuccess = { pairedPeer ->
                                            pairedSuccessPeer = pairedPeer
                                            onPaired(pairedPeer)
                                        },
                                    )

                                PAIRING_MODE_MY_QR ->
                                    MyQrModeContentHost(
                                        viewModel = viewModel,
                                        session = pairingSession,
                                        customVpnEndpoint = customVpnEndpoint,
                                        onCustomVpnEndpointChange = { customVpnEndpoint = it },
                                        onSessionUpdated = { pairingSession = it },
                                        onErrorChange = { errorMessage = it },
                                        onStatusChange = { statusMessage = it },
                                    )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun P2pPairingTopBar(
    isRepair: Boolean,
    isWorking: Boolean,
    onDismiss: () -> Unit,
) {
    TopAppBar(
        title = {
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
                    text = if (isRepair) "Re-pair Device" else "Pair P2P Device",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        navigationIcon = {
            IconButton(
                onClick = onDismiss,
                enabled = !isWorking,
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close",
                )
            }
        },
    )
}

@Composable
private fun ConnectModeContentHost(
    viewModel: MainViewModel,
    localPeerId: String,
    pairedByPeerId: Map<String, Credential>,
    targetRepairCredentialId: String?,
    initialPairingUri: String?,
    resetCounter: Int,
    isWorking: Boolean,
    onWorkingChange: (Boolean) -> Unit,
    onErrorChange: (String?) -> Unit,
    onStatusChange: (String?) -> Unit,
    onPairedSuccess: (P2pPeerConfig) -> Unit,
) {
    val scope = rememberCoroutineScope()

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val discoveredPeers by viewModel.discoveredMdnsPeers.collectAsState()
    val discoveryState by viewModel.mdnsDiscoveryState.collectAsState()

    var manualUri by remember(initialPairingUri) { mutableStateOf(initialPairingUri.orEmpty()) }
    var customAlias by remember { mutableStateOf("") }
    var allowOfflineSave by remember { mutableStateOf(false) }
    var showCameraScanner by remember { mutableStateOf(false) }
    var scannerResetKey by remember { mutableIntStateOf(0) }
    var scannedUriPending by remember { mutableStateOf(false) }
    var showAlreadyPaired by remember { mutableStateOf(false) }
    var peerSearchQuery by remember { mutableStateOf("") }

    var selectedPeerForPin by remember { mutableStateOf<DiscoveredMdnsPeer?>(null) }
    var pinInput by remember { mutableStateOf("") }
    var aliasInput by remember { mutableStateOf("") }
    var refreshingPeerId by remember { mutableStateOf<String?>(null) }
    var peerRowFeedback by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(resetCounter) {
        if (resetCounter > 0) {
            manualUri = ""
            customAlias = ""
            pinInput = ""
            selectedPeerForPin = null
            scannedUriPending = false
            showCameraScanner = false
            peerSearchQuery = ""
            scannerResetKey++
        }
    }

    val uriValidation =
        remember(manualUri, localPeerId, pairedByPeerId, targetRepairCredentialId) {
            evaluateQrUriValidation(
                rawUri = manualUri,
                localPeerId = localPeerId,
                pairedByPeerId = pairedByPeerId,
                targetRepairCredentialId = targetRepairCredentialId,
            )
        }

    fun submitQrUri(
        rawUri: String,
        alias: String,
        allowOffline: Boolean,
    ) {
        val currentValidation =
            evaluateQrUriValidation(
                rawUri = rawUri,
                localPeerId = localPeerId,
                pairedByPeerId = pairedByPeerId,
                targetRepairCredentialId = targetRepairCredentialId,
            )
        if (currentValidation !is QrUriValidation.Ready) {
            onErrorChange(qrValidationErrorMessage(currentValidation))
        } else {
            scope.launch {
                onWorkingChange(true)
                onErrorChange(null)
                onStatusChange("Connecting to ${currentValidation.payload.deviceName}...")
                val result =
                    viewModel.completeP2pQrScanPairing(
                        rawQrText = rawUri,
                        targetCredentialId = targetRepairCredentialId,
                        customAlias = alias,
                        allowOfflineSave = allowOffline,
                    )
                onWorkingChange(false)
                result
                    .onSuccess { peer ->
                        onStatusChange(null)
                        onPairedSuccess(peer)
                    }.onFailure { err ->
                        onStatusChange(null)
                        onErrorChange(err.message ?: "QR pairing failed")
                    }
            }
        }
    }

    fun submitPinPairing(
        peer: DiscoveredMdnsPeer,
        pin: String,
        alias: String,
    ) {
        scope.launch {
            onWorkingChange(true)
            onErrorChange(null)
            onStatusChange("Verifying PIN & TLS certificate with ${peer.deviceName}...")
            val result =
                viewModel.completeP2pMdnsPinPairing(
                    discoveredPeer = peer,
                    shortPinCode = pin,
                    targetCredentialId = targetRepairCredentialId,
                    customAlias = alias,
                )
            onWorkingChange(false)
            result
                .onSuccess { paired ->
                    onStatusChange(null)
                    selectedPeerForPin = null
                    pinInput = ""
                    onPairedSuccess(paired)
                }.onFailure { err ->
                    onStatusChange(null)
                    onErrorChange(err.message ?: "PIN pairing failed")
                }
        }
    }

    ConnectToDeviceContent(
        discoveredPeers = discoveredPeers,
        discoveryState = discoveryState,
        pairedByPeerId = pairedByPeerId,
        targetRepairCredentialId = targetRepairCredentialId,
        showAlreadyPaired = showAlreadyPaired,
        peerSearchQuery = peerSearchQuery,
        selectedPeerForPin = selectedPeerForPin,
        pinInput = pinInput,
        aliasInput = aliasInput,
        refreshingPeerId = refreshingPeerId,
        peerRowFeedback = peerRowFeedback,
        showCameraScanner = showCameraScanner,
        isCameraPaused = isWorking || scannedUriPending,
        scannerResetKey = scannerResetKey,
        manualUri = manualUri,
        uriValidation = uriValidation,
        customAlias = customAlias,
        allowOfflineSave = allowOfflineSave,
        isWorking = isWorking,
        onRescanMdns = {
            onErrorChange(null)
            onStatusChange("Rescanning local network...")
            viewModel.startP2pMdnsDiscovery(
                forceRestart = true,
                clearExistingPeers = true,
            )
        },
        onToggleShowAlreadyPaired = { showAlreadyPaired = !showAlreadyPaired },
        onPeerSearchQueryChange = { peerSearchQuery = it },
        onSelectPeerForPin = { peer ->
            selectedPeerForPin = peer
            pinInput = ""
            aliasInput = peer.deviceName
            onErrorChange(null)
        },
        onCancelPin = {
            selectedPeerForPin = null
            pinInput = ""
        },
        onPinInputChange = { pinInput = it },
        onAliasInputChange = { aliasInput = it },
        onConfirmPin = { peer -> submitPinPairing(peer, pinInput, aliasInput) },
        onRefreshKnownPeer = { peer ->
            scope.launch {
                refreshingPeerId = peer.peerId
                peerRowFeedback = null
                onErrorChange(null)
                val result = viewModel.refreshP2pPeerFromMdns(peer)
                refreshingPeerId = null
                result
                    .onSuccess { updated ->
                        peerRowFeedback = peer.peerId to "Updated: ${updated.primaryEndpoint}"
                    }.onFailure { err ->
                        peerRowFeedback = peer.peerId to (err.message ?: "Endpoint refresh failed")
                    }
            }
        },
        onToggleCamera = {
            val next = !showCameraScanner
            showCameraScanner = next
            if (next) {
                scannedUriPending = false
                scannerResetKey++
            }
        },
        onQrDetected = { detectedUri ->
            manualUri = detectedUri
            scannedUriPending = true
            showCameraScanner = false
            onErrorChange(null)
            val previewValidation =
                evaluateQrUriValidation(
                    rawUri = detectedUri,
                    localPeerId = localPeerId,
                    pairedByPeerId = pairedByPeerId,
                    targetRepairCredentialId = targetRepairCredentialId,
                )
            if (previewValidation is QrUriValidation.Ready) {
                if (!isWorking) {
                    submitQrUri(detectedUri, customAlias, allowOfflineSave)
                }
            } else {
                onErrorChange(qrValidationErrorMessage(previewValidation))
            }
        },
        onInvalidQrDetected = {
            onErrorChange("Scanned QR is not a valid ZopHop pairing code")
        },
        onScanAgain = {
            manualUri = ""
            scannedUriPending = false
            onErrorChange(null)
            onStatusChange(null)
            scannerResetKey++
        },
        onManualUriChange = {
            manualUri = it
            scannedUriPending = false
            onErrorChange(null)
        },
        onPasteUri = {
            val clipText = clipboard.getText()?.text?.trim().orEmpty()
            if (clipText.isBlank()) {
                onErrorChange("Clipboard is empty")
            } else {
                manualUri = clipText
                scannedUriPending = false
                onErrorChange(null)
                onStatusChange("Pasted link from clipboard")
            }
        },
        onCustomAliasChange = { customAlias = it },
        onAllowOfflineChange = { allowOfflineSave = it },
        onSubmitQr = { submitQrUri(manualUri, customAlias, allowOfflineSave) },
    )
}

@Composable
private fun MyQrModeContentHost(
    viewModel: MainViewModel,
    session: ActivePairingSession?,
    customVpnEndpoint: String,
    onCustomVpnEndpointChange: (String) -> Unit,
    onSessionUpdated: (ActivePairingSession?) -> Unit,
    onErrorChange: (String?) -> Unit,
    onStatusChange: (String?) -> Unit,
) {
    val scope = rememberCoroutineScope()

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var isRegeneratingQr by remember { mutableStateOf(false) }
    var uriCopied by remember { mutableStateOf(false) }

    LaunchedEffect(uriCopied) {
        if (uriCopied) {
            delay(COPY_FEEDBACK_DURATION_MS.milliseconds)
            uriCopied = false
        }
    }

    MyQrAndPinContent(
        session = session,
        customVpnEndpoint = customVpnEndpoint,
        uriCopied = uriCopied,
        isRegenerating = isRegeneratingQr,
        onCustomVpnEndpointChange = onCustomVpnEndpointChange,
        onApplyVpnOverride = {
            scope.launch {
                isRegeneratingQr = true
                onErrorChange(null)
                onSessionUpdated(viewModel.createP2pPairingSession(customVpnEndpoint))
                isRegeneratingQr = false
                onStatusChange(
                    if (customVpnEndpoint.isBlank()) {
                        "Cleared VPN override and refreshed QR"
                    } else {
                        "Applied VPN override to QR & active session"
                    },
                )
            }
        },
        onCopyUri = {
            val uri = buildEffectivePairingUri(session, customVpnEndpoint)
            if (uri.isNotBlank()) {
                clipboard.setText(AnnotatedString(uri))
                uriCopied = true
                onStatusChange("Pairing link copied to clipboard")
            }
        },
        onRegenerateQr = {
            scope.launch {
                isRegeneratingQr = true
                onErrorChange(null)
                onSessionUpdated(viewModel.createP2pPairingSession(customVpnEndpoint))
                isRegeneratingQr = false
                onStatusChange("Generated fresh QR & 6-digit PIN")
            }
        },
    )
}

@Composable
internal fun PairingModeToggleBar(
    selectedMode: Int,
    onSelectMode: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(
        modifier = modifier.fillMaxWidth(),
    ) {
        SegmentedButton(
            selected = selectedMode == PAIRING_MODE_CONNECT,
            onClick = { onSelectMode(PAIRING_MODE_CONNECT) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            icon = {
                SegmentedButtonDefaults.Icon(active = selectedMode == PAIRING_MODE_CONNECT) {
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            },
        ) {
            Text("Connect", maxLines = 1, fontWeight = FontWeight.SemiBold)
        }
        SegmentedButton(
            selected = selectedMode == PAIRING_MODE_MY_QR,
            onClick = { onSelectMode(PAIRING_MODE_MY_QR) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            icon = {
                SegmentedButtonDefaults.Icon(active = selectedMode == PAIRING_MODE_MY_QR) {
                    Icon(
                        imageVector = Icons.Default.QrCode2,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            },
        ) {
            Text("My QR & PIN", maxLines = 1, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun RepairModeNoticeBanner(modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = "Re-pair Mode: Scan or enter PIN for this peer to refresh its TLS pin, secret, and endpoints in place.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun PairingSheetStatusBanners(
    errorMessage: String?,
    statusMessage: String?,
    onDismissError: () -> Unit,
    onDismissStatus: () -> Unit,
) {
    AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
        if (!errorMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismissError, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss error",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }

    AnimatedVisibility(visible = !statusMessage.isNullOrBlank()) {
        if (!statusMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                shape = RoundedCornerShape(12.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismissStatus, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss status",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}
