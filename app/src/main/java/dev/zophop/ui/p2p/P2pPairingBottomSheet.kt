package dev.zophop.ui.p2p

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeviceHub
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.p2p.ActivePairingSession
import dev.zophop.p2p.P2pServerStatus
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pMdnsDiscoveryState
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

const val PAIRING_MODE_CONNECT = 0
const val PAIRING_MODE_MY_QR = 1

private const val COPY_FEEDBACK_DURATION_MS = 2500L
private const val SESSION_TTL_ESTIMATE_MS = 180_000L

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
                                        serverStatus = serverStatus,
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
    serverStatus: P2pServerStatus,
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
    var isRetryingListener by remember { mutableStateOf(false) }
    var uriCopied by remember { mutableStateOf(false) }

    LaunchedEffect(uriCopied) {
        if (uriCopied) {
            delay(COPY_FEEDBACK_DURATION_MS.milliseconds)
            uriCopied = false
        }
    }

    MyQrAndPinContent(
        session = session,
        serverStatus = serverStatus,
        customVpnEndpoint = customVpnEndpoint,
        uriCopied = uriCopied,
        isRegenerating = isRegeneratingQr,
        isRetryingListener = isRetryingListener,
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
        onRetryListener = {
            scope.launch {
                isRetryingListener = true
                onErrorChange(null)
                val updatedStatus = viewModel.retryP2pListener()
                isRetryingListener = false
                if (updatedStatus.isRunning) {
                    onStatusChange("Listener active on port ${updatedStatus.port}")
                } else {
                    onErrorChange(
                        updatedStatus.lastError.ifBlank {
                            "Could not start listener on port ${updatedStatus.port}"
                        },
                    )
                }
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

internal data class NearbyPeerEntry(
    val peer: DiscoveredMdnsPeer,
    val existingCredentialName: String?,
    val isDuplicateBlocked: Boolean,
    val isRepairTarget: Boolean,
)

internal data class PartitionedNearbyPeers(
    val availablePeers: List<NearbyPeerEntry>,
    val alreadyPairedPeers: List<NearbyPeerEntry>,
)

internal fun partitionNearbyPeers(
    discoveredPeers: List<DiscoveredMdnsPeer>,
    pairedByPeerId: Map<String, Credential>,
    targetRepairCredentialId: String?,
): PartitionedNearbyPeers {
    val targetId = targetRepairCredentialId?.trim().orEmpty()
    val available = mutableListOf<NearbyPeerEntry>()
    val alreadyPaired = mutableListOf<NearbyPeerEntry>()
    val seenPeerIds = HashSet<String>()

    for (peer in discoveredPeers) {
        val normalizedId = peer.peerId.trim().lowercase(Locale.ROOT)
        if (normalizedId.isBlank() || !seenPeerIds.add(normalizedId)) continue
        val existingCred = pairedByPeerId[normalizedId]
        val isRepairTarget =
            existingCred != null &&
                targetId.isNotBlank() &&
                existingCred.id.equals(targetId, ignoreCase = true)
        val isDuplicateBlocked = existingCred != null && !isRepairTarget
        val entry =
            NearbyPeerEntry(
                peer = peer,
                existingCredentialName =
                    existingCred?.name?.ifBlank { existingCred.dataMap["deviceName"].orEmpty() },
                isDuplicateBlocked = isDuplicateBlocked,
                isRepairTarget = isRepairTarget,
            )
        if (isDuplicateBlocked) {
            alreadyPaired += entry
        } else {
            available += entry
        }
    }

    val comparator =
        compareByDescending<NearbyPeerEntry> { it.isRepairTarget }
            .thenBy { it.peer.deviceName.lowercase(Locale.ROOT) }
            .thenBy { it.peer.peerId.lowercase(Locale.ROOT) }

    return PartitionedNearbyPeers(
        availablePeers = available.sortedWith(comparator),
        alreadyPairedPeers = alreadyPaired.sortedWith(comparator),
    )
}

internal fun filterNearbyPeers(
    entries: List<NearbyPeerEntry>,
    query: String,
): List<NearbyPeerEntry> {
    val trimmed = query.trim().lowercase(Locale.ROOT)
    if (trimmed.isBlank()) return entries
    return entries.filter { entry ->
        val peer = entry.peer
        peer.deviceName.lowercase(Locale.ROOT).contains(trimmed) ||
            peer.peerId.lowercase(Locale.ROOT).contains(trimmed) ||
            peer.vpnEndpoint.lowercase(Locale.ROOT).contains(trimmed) ||
            peer.lanEndpoint.lowercase(Locale.ROOT).contains(trimmed) ||
            peer.host.lowercase(Locale.ROOT).contains(trimmed) ||
            entry.existingCredentialName.orEmpty().lowercase(Locale.ROOT).contains(trimmed)
    }
}

@Suppress("LongParameterList")
@Composable
private fun ConnectToDeviceContent(
    discoveredPeers: List<DiscoveredMdnsPeer>,
    discoveryState: P2pMdnsDiscoveryState,
    pairedByPeerId: Map<String, Credential>,
    targetRepairCredentialId: String?,
    showAlreadyPaired: Boolean,
    peerSearchQuery: String,
    selectedPeerForPin: DiscoveredMdnsPeer?,
    pinInput: String,
    aliasInput: String,
    refreshingPeerId: String?,
    peerRowFeedback: Pair<String, String>?,
    showCameraScanner: Boolean,
    isCameraPaused: Boolean,
    scannerResetKey: Int,
    manualUri: String,
    uriValidation: QrUriValidation,
    customAlias: String,
    allowOfflineSave: Boolean,
    isWorking: Boolean,
    onRescanMdns: () -> Unit,
    onToggleShowAlreadyPaired: () -> Unit,
    onPeerSearchQueryChange: (String) -> Unit,
    onSelectPeerForPin: (DiscoveredMdnsPeer) -> Unit,
    onCancelPin: () -> Unit,
    onPinInputChange: (String) -> Unit,
    onAliasInputChange: (String) -> Unit,
    onConfirmPin: (DiscoveredMdnsPeer) -> Unit,
    onRefreshKnownPeer: (DiscoveredMdnsPeer) -> Unit,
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
    NearbyDiscoverySection(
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
        isWorking = isWorking,
        onRescanMdns = onRescanMdns,
        onToggleShowAlreadyPaired = onToggleShowAlreadyPaired,
        onPeerSearchQueryChange = onPeerSearchQueryChange,
        onSelectPeerForPin = onSelectPeerForPin,
        onCancelPin = onCancelPin,
        onPinInputChange = onPinInputChange,
        onAliasInputChange = onAliasInputChange,
        onConfirmPin = onConfirmPin,
        onRefreshKnownPeer = onRefreshKnownPeer,
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f))
        Text(
            text = "OR",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
        )
        HorizontalDivider(modifier = Modifier.weight(1f))
    }

    QrAndLinkSection(
        showCameraScanner = showCameraScanner,
        isCameraPaused = isCameraPaused,
        scannerResetKey = scannerResetKey,
        manualUri = manualUri,
        uriValidation = uriValidation,
        customAlias = customAlias,
        allowOfflineSave = allowOfflineSave,
        isWorking = isWorking,
        onToggleCamera = onToggleCamera,
        onQrDetected = onQrDetected,
        onInvalidQrDetected = onInvalidQrDetected,
        onScanAgain = onScanAgain,
        onManualUriChange = onManualUriChange,
        onPasteUri = onPasteUri,
        onCustomAliasChange = onCustomAliasChange,
        onAllowOfflineChange = onAllowOfflineChange,
        onSubmitQr = onSubmitQr,
    )
}

@Suppress("LongParameterList")
@Composable
internal fun NearbyDiscoverySection(
    discoveredPeers: List<DiscoveredMdnsPeer>,
    discoveryState: P2pMdnsDiscoveryState,
    pairedByPeerId: Map<String, Credential>,
    targetRepairCredentialId: String?,
    showAlreadyPaired: Boolean,
    peerSearchQuery: String,
    selectedPeerForPin: DiscoveredMdnsPeer?,
    pinInput: String,
    aliasInput: String,
    refreshingPeerId: String?,
    peerRowFeedback: Pair<String, String>?,
    isWorking: Boolean,
    onRescanMdns: () -> Unit,
    onToggleShowAlreadyPaired: () -> Unit,
    onPeerSearchQueryChange: (String) -> Unit,
    onSelectPeerForPin: (DiscoveredMdnsPeer) -> Unit,
    onCancelPin: () -> Unit,
    onPinInputChange: (String) -> Unit,
    onAliasInputChange: (String) -> Unit,
    onConfirmPin: (DiscoveredMdnsPeer) -> Unit,
    onRefreshKnownPeer: (DiscoveredMdnsPeer) -> Unit,
) {
    val partitioned =
        remember(discoveredPeers, pairedByPeerId, targetRepairCredentialId) {
            partitionNearbyPeers(
                discoveredPeers = discoveredPeers,
                pairedByPeerId = pairedByPeerId,
                targetRepairCredentialId = targetRepairCredentialId,
            )
        }
    val basePeers =
        remember(partitioned, showAlreadyPaired) {
            if (showAlreadyPaired) {
                partitioned.availablePeers + partitioned.alreadyPairedPeers
            } else {
                partitioned.availablePeers
            }
        }
    val filteredPeers =
        remember(basePeers, peerSearchQuery) {
            filterNearbyPeers(basePeers, peerSearchQuery)
        }
    val showSearchBar = basePeers.size > 4 || peerSearchQuery.isNotBlank()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    imageVector = Icons.Default.WifiFind,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    val countLabel =
                        if (partitioned.alreadyPairedPeers.isNotEmpty() && !showAlreadyPaired) {
                            "${partitioned.availablePeers.size} new"
                        } else {
                            "${basePeers.size}"
                        }
                    Text(
                        text = "Nearby Devices ($countLabel)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text =
                            when {
                                discoveryState.lastErrorMessage.isNotBlank() -> discoveryState.lastErrorMessage
                                discoveryState.isDiscovering -> "Scanning local Wi-Fi via mDNS..."
                                else -> "Same-network devices appear automatically"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            if (discoveryState.lastErrorMessage.isNotBlank()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onRescanMdns,
                enabled = !isWorking,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (discoveryState.isDiscovering) {
                    CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text("Rescan", fontSize = 12.sp)
            }
        }

        if (showSearchBar) {
            OutlinedTextField(
                value = peerSearchQuery,
                onValueChange = onPeerSearchQueryChange,
                enabled = !isWorking,
                placeholder = { Text("Filter nearby devices by name, ID, or IP...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    if (peerSearchQuery.isNotBlank()) {
                        IconButton(onClick = { onPeerSearchQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear filter",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                singleLine = true,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("nearby_peers_search_field"),
            )
        }

        when {
            basePeers.isEmpty() -> {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val hiddenCount = partitioned.alreadyPairedPeers.size
                        Text(
                            text =
                                when {
                                    hiddenCount > 0 -> "No new nearby devices found"
                                    discoveryState.isDiscovering -> "Listening for nearby ZopHop devices..."
                                    else -> "No nearby devices found yet"
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text =
                                if (hiddenCount > 0) {
                                    "$hiddenCount already paired ${if (hiddenCount == 1) "device is" else "devices are"} hidden. Show them to refresh IPs, or scan a QR code below."
                                } else {
                                    "Open 'My QR & PIN' on the other device on the same Wi-Fi network, or scan a QR code below."
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            filteredPeers.isEmpty() -> {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Text(
                        text = "No nearby devices match \"$peerSearchQuery\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            filteredPeers.size > 3 -> {
                LazyColumn(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .testTag("nearby_peers_lazy_list"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = filteredPeers,
                        key = { it.peer.peerId },
                    ) { entry ->
                        val peer = entry.peer
                        NearbyPeerCard(
                            peer = peer,
                            existingCredentialName = entry.existingCredentialName,
                            isDuplicateBlocked = entry.isDuplicateBlocked,
                            isRepairTarget = entry.isRepairTarget,
                            isPinExpanded = selectedPeerForPin?.peerId.equals(peer.peerId, ignoreCase = true),
                            pinInput = pinInput,
                            aliasInput = aliasInput,
                            isRefreshing = refreshingPeerId == peer.peerId,
                            rowFeedback = peerRowFeedback?.takeIf { it.first == peer.peerId }?.second,
                            isWorking = isWorking,
                            onSelectForPin = { onSelectPeerForPin(peer) },
                            onCancelPin = onCancelPin,
                            onPinInputChange = onPinInputChange,
                            onAliasInputChange = onAliasInputChange,
                            onConfirmPin = { onConfirmPin(peer) },
                            onRefreshKnownPeer = { onRefreshKnownPeer(peer) },
                        )
                    }
                }
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filteredPeers.forEach { entry ->
                        val peer = entry.peer
                        NearbyPeerCard(
                            peer = peer,
                            existingCredentialName = entry.existingCredentialName,
                            isDuplicateBlocked = entry.isDuplicateBlocked,
                            isRepairTarget = entry.isRepairTarget,
                            isPinExpanded = selectedPeerForPin?.peerId.equals(peer.peerId, ignoreCase = true),
                            pinInput = pinInput,
                            aliasInput = aliasInput,
                            isRefreshing = refreshingPeerId == peer.peerId,
                            rowFeedback = peerRowFeedback?.takeIf { it.first == peer.peerId }?.second,
                            isWorking = isWorking,
                            onSelectForPin = { onSelectPeerForPin(peer) },
                            onCancelPin = onCancelPin,
                            onPinInputChange = onPinInputChange,
                            onAliasInputChange = onAliasInputChange,
                            onConfirmPin = { onConfirmPin(peer) },
                            onRefreshKnownPeer = { onRefreshKnownPeer(peer) },
                        )
                    }
                }
            }
        }

        if (partitioned.alreadyPairedPeers.isNotEmpty()) {
            val pairedCount = partitioned.alreadyPairedPeers.size
            FilterChip(
                selected = showAlreadyPaired,
                onClick = onToggleShowAlreadyPaired,
                enabled = !isWorking,
                leadingIcon = {
                    Icon(
                        imageVector = if (showAlreadyPaired) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        text =
                            if (showAlreadyPaired) {
                                "Hide $pairedCount already paired"
                            } else {
                                "Show $pairedCount already paired"
                            },
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
internal fun NearbyPeerCard(
    peer: DiscoveredMdnsPeer,
    existingCredentialName: String?,
    isDuplicateBlocked: Boolean,
    isRepairTarget: Boolean,
    isPinExpanded: Boolean,
    pinInput: String,
    aliasInput: String,
    isRefreshing: Boolean,
    rowFeedback: String?,
    isWorking: Boolean,
    onSelectForPin: () -> Unit,
    onCancelPin: () -> Unit,
    onPinInputChange: (String) -> Unit,
    onAliasInputChange: (String) -> Unit,
    onConfirmPin: () -> Unit,
    onRefreshKnownPeer: () -> Unit,
) {
    val canPairViaPin = !isDuplicateBlocked
    val isCrossCredentialDuplicate = isDuplicateBlocked && isRepairTarget.not() && existingCredentialName != null

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PairingPeerAvatarBadge(
                    peerId = peer.peerId,
                    displayName = peer.deviceName,
                    size = 40.dp,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = peer.deviceName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isDuplicateBlocked) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = "Already Paired",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        } else if (isRepairTarget) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = "Repair Target",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (peer.username.isNotBlank()) {
                        Text(
                            text = "@${peer.username}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${peer.peerId.take(12)} • ${peer.vpnEndpoint.ifBlank { peer.lanEndpoint }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isCrossCredentialDuplicate && existingCredentialName.isNotBlank()) {
                        Text(
                            text = "Saved as '$existingCredentialName'",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                if (isDuplicateBlocked) {
                    OutlinedButton(
                        onClick = onRefreshKnownPeer,
                        enabled = !isWorking && !isRefreshing,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp)
                            Spacer(modifier = Modifier.width(5.dp))
                        }
                        Text("Refresh IP", fontSize = 12.sp)
                    }
                } else if (canPairViaPin && !isPinExpanded) {
                    Button(
                        onClick = onSelectForPin,
                        enabled = !isWorking,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(if (isRepairTarget) "Re-pair PIN" else "Pair PIN", fontSize = 12.sp)
                    }
                }
            }

            if (!rowFeedback.isNullOrBlank()) {
                Text(
                    text = rowFeedback,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            AnimatedVisibility(visible = isPinExpanded && canPairViaPin) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceContainerLow,
                                RoundedCornerShape(10.dp),
                            ).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { onPinInputChange(it.filter(Char::isDigit).take(6)) },
                        enabled = !isWorking,
                        label = { Text("6-Digit PIN shown on ${peer.deviceName}") },
                        keyboardOptions =
                            KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done,
                            ),
                        keyboardActions =
                            KeyboardActions(
                                onDone = {
                                    if (pinInput.length == 6 && !isWorking) {
                                        onConfirmPin()
                                    }
                                },
                            ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = aliasInput,
                        onValueChange = onAliasInputChange,
                        enabled = !isWorking,
                        label = { Text("Peer Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onCancelPin,
                            enabled = !isWorking,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = onConfirmPin,
                            enabled = pinInput.length == 6 && !isWorking,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (isWorking) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pairing...")
                            } else {
                                Text("Connect & Pair")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Suppress("LongParameterList")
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
private fun PairingPeerAvatarBadge(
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

@Suppress("LongParameterList")
@Composable
private fun MyQrAndPinContent(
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
private fun PairingSuccessHeroCard(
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
private fun PairingDetailRow(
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

private fun classifyPairingEndpoint(endpoint: String): String =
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
private fun PairingPinCountdownCard(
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
