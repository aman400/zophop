package dev.zophop.ui.p2p

import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.p2p.ActivePairingSession
import dev.zophop.p2p.CompanionHubManager
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.QrCodeCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val COMPANION_MODE_CONNECT = 0
const val COMPANION_MODE_MY_QR = 1

internal sealed interface CompanionUriValidation {
    data object Empty : CompanionUriValidation

    data object InvalidSyntax : CompanionUriValidation

    data object SelfDevice : CompanionUriValidation

    data class Ready(
        val payload: P2pPairingPayload,
    ) : CompanionUriValidation
}

internal fun evaluateCompanionUriValidation(
    rawUri: String,
    localPeerId: String,
): CompanionUriValidation {
    val trimmed = rawUri.trim()
    val payload = if (trimmed.isBlank()) null else P2pPairingPayload.parse(trimmed)
    return when {
        trimmed.isBlank() -> CompanionUriValidation.Empty
        payload == null -> CompanionUriValidation.InvalidSyntax
        localPeerId.isNotBlank() && payload.peerId.equals(localPeerId, ignoreCase = true) ->
            CompanionUriValidation.SelfDevice
        else -> CompanionUriValidation.Ready(payload)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompanionPairingDialog(
    hub: CompanionHubManager,
    p2pService: P2pServiceManager,
    activeCompanionCount: Int,
    onDismiss: () -> Unit,
    initialTab: Int = COMPANION_MODE_CONNECT,
    initialPairingUri: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val serverStatus by p2pService.serverStatus.collectAsState()

    var selectedTab by remember { mutableIntStateOf(initialTab) }
    var isWorking by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var linkedDeviceName by remember { mutableStateOf<String?>(null) }
    var session by remember { mutableStateOf<ActivePairingSession?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var resetCounter by remember { mutableIntStateOf(0) }

    val loadSession: () -> Unit = {
        scope.launch {
            val nextSession = p2pService.createPairingSession(role = P2pConstants.PAIRING_ROLE_COMPANION)
            session = nextSession
            qrBitmap = generateCompanionQrBitmap(nextSession.payload.toQrUri())
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == COMPANION_MODE_MY_QR && session == null) {
            loadSession()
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
                modifier = Modifier.fillMaxSize().imePadding(),
                topBar = {
                    CompanionPairingTopBar(isWorking = isWorking, onDismiss = onDismiss)
                },
            ) { innerPadding ->
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                ) {
                    val linkedName = linkedDeviceName
                    if (linkedName != null) {
                        CompanionLinkSuccessView(
                            deviceName = linkedName,
                            canLinkAnother = activeCompanionCount + 1 < P2pConstants.MAX_ACTIVE_COMPANION_DEVICES,
                            onDone = onDismiss,
                            onLinkAnother = {
                                linkedDeviceName = null
                                errorMessage = null
                                resetCounter++
                            },
                        )
                    } else {
                        CompanionModeToggleBar(
                            selectedMode = selectedTab,
                            onSelectMode = { mode ->
                                selectedTab = mode
                                errorMessage = null
                            },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )

                        errorMessage?.let { msg ->
                            CompanionErrorBanner(
                                message = msg,
                                onDismiss = { errorMessage = null },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }

                        Column(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            when (selectedTab) {
                                COMPANION_MODE_CONNECT ->
                                    CompanionConnectTabContent(
                                        localPeerId = serverStatus.peerId,
                                        initialPairingUri = initialPairingUri,
                                        resetCounter = resetCounter,
                                        isWorking = isWorking,
                                        onError = { errorMessage = it },
                                        onSubmit = { rawUri, alias ->
                                            isWorking = true
                                            errorMessage = null
                                            scope.launch {
                                                val result =
                                                    p2pService
                                                        .completeCompanionQrScanPairing(
                                                            rawQrText = rawUri.trim(),
                                                            customAlias = alias.trim(),
                                                        ).fold(
                                                            onSuccess = { linkResult ->
                                                                hub
                                                                    .linkScannedCompanion(
                                                                        peer = linkResult.peer,
                                                                        platform = linkResult.platform,
                                                                    ).map {
                                                                        linkResult.peer.name.ifBlank {
                                                                            linkResult.peer.deviceName.ifBlank {
                                                                                linkResult.peer.peerId
                                                                            }
                                                                        }
                                                                    }
                                                            },
                                                            onFailure = { Result.failure(it) },
                                                        )
                                                isWorking = false
                                                result
                                                    .onSuccess { name ->
                                                        linkedDeviceName = name
                                                        Toast.makeText(context, "Linked $name", Toast.LENGTH_SHORT).show()
                                                    }.onFailure { err ->
                                                        errorMessage = err.message ?: "Failed to link desktop companion"
                                                    }
                                            }
                                        },
                                    )

                                COMPANION_MODE_MY_QR ->
                                    CompanionMyQrTabContent(
                                        session = session,
                                        qrBitmap = qrBitmap,
                                        onRegenerate = loadSession,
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
private fun CompanionPairingTopBar(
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
                    imageVector = Icons.Default.Computer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Link Desktop Companion",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onDismiss, enabled = !isWorking) {
                Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
            }
        },
    )
}

@Composable
private fun CompanionModeToggleBar(
    selectedMode: Int,
    onSelectMode: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = selectedMode == COMPANION_MODE_CONNECT,
            onClick = { onSelectMode(COMPANION_MODE_CONNECT) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            icon = {
                SegmentedButtonDefaults.Icon(active = selectedMode == COMPANION_MODE_CONNECT) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            },
        ) {
            Text("Scan / Paste", maxLines = 1, fontWeight = FontWeight.SemiBold)
        }
        SegmentedButton(
            selected = selectedMode == COMPANION_MODE_MY_QR,
            onClick = { onSelectMode(COMPANION_MODE_MY_QR) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            icon = {
                SegmentedButtonDefaults.Icon(active = selectedMode == COMPANION_MODE_MY_QR) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            },
        ) {
            Text("My QR & URI", maxLines = 1, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun CompanionConnectTabContent(
    localPeerId: String,
    initialPairingUri: String?,
    resetCounter: Int,
    isWorking: Boolean,
    onError: (String?) -> Unit,
    onSubmit: (rawUri: String, alias: String) -> Unit,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var manualUri by remember(resetCounter) { mutableStateOf(initialPairingUri.orEmpty()) }
    var desktopAlias by remember(resetCounter) { mutableStateOf("") }
    var showScanner by remember(resetCounter) { mutableStateOf(false) }
    var isCameraPaused by remember(resetCounter) { mutableStateOf(false) }
    var scannerResetKey by remember(resetCounter) { mutableIntStateOf(0) }

    val validation =
        remember(manualUri, localPeerId) {
            evaluateCompanionUriValidation(manualUri, localPeerId)
        }

    val pasteFromClipboard: () -> Unit = {
        val clipText = clipboard.getText()?.text?.trim().orEmpty()
        if (clipText.isBlank()) {
            onError("Clipboard is empty")
        } else {
            manualUri = clipText
            onError(null)
            isCameraPaused = true
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    showScanner = !showScanner
                    if (showScanner) {
                        isCameraPaused = false
                        scannerResetKey++
                    }
                    onError(null)
                },
                enabled = !isWorking,
                shape = RoundedCornerShape(12.dp),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 1.dp, pressedElevation = 0.dp),
                modifier = Modifier.weight(1f).height(48.dp),
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (showScanner) "Hide Scanner" else "Scan QR Code",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalButton(
                onClick = pasteFromClipboard,
                enabled = !isWorking,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
                modifier = Modifier.weight(1f).height(48.dp),
            ) {
                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Paste Link",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        AnimatedVisibility(visible = showScanner) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CameraXQrScannerSection(
                    onQrCodeDetected = { scanned ->
                        manualUri = scanned
                        isCameraPaused = true
                        onError(null)
                    },
                    isPaused = isCameraPaused,
                    resetKey = scannerResetKey,
                    onInvalidQrDetected = { onError("Scanned QR code is not a valid ZopHop pairing URI") },
                )
                if (isCameraPaused && !isWorking) {
                    OutlinedButton(
                        onClick = {
                            manualUri = ""
                            isCameraPaused = false
                            scannerResetKey++
                            onError(null)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan Another QR")
                    }
                }
            }
        }

        OutlinedTextField(
            value = manualUri,
            onValueChange = {
                manualUri = it
                onError(null)
            },
            enabled = !isWorking,
            label = { Text("Desktop Pairing URI") },
            placeholder = { Text("zophop://p2p/pair?...") },
            singleLine = true,
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (manualUri.isNotBlank()) {
                        IconButton(
                            onClick = {
                                manualUri = ""
                                isCameraPaused = false
                                scannerResetKey++
                                onError(null)
                            },
                            enabled = !isWorking,
                        ) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear URI", modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(onClick = pasteFromClipboard, enabled = !isWorking) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "Paste Pairing URI", modifier = Modifier.size(18.dp))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        CompanionValidationBanner(validation = validation)

        OutlinedTextField(
            value = desktopAlias,
            onValueChange = { desktopAlias = it },
            enabled = !isWorking,
            label = { Text("Desktop Label (Optional)") },
            placeholder = { Text("Work MacBook / Home PC") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = { onSubmit(manualUri, desktopAlias) },
            enabled = validation is CompanionUriValidation.Ready && !isWorking,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            if (isWorking) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Linking Companion...")
            } else {
                Text("Link Desktop Companion", fontWeight = FontWeight.SemiBold)
            }
        }

        CompanionStepsCard(
            title = "How to get Desktop QR / URI",
            steps =
                listOf(
                    "Open ZopHop Desktop → Settings → Pair Device",
                    "Keep the Show QR / URI tab open on your computer",
                    "Scan the QR code above or paste its zophop://p2p/pair?... URI",
                ),
        )
    }
}

@Composable
private fun CompanionValidationBanner(validation: CompanionUriValidation) {
    val cs = MaterialTheme.colorScheme
    when (validation) {
        CompanionUriValidation.Empty -> Unit
        CompanionUriValidation.InvalidSyntax ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cs.errorContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = cs.error, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Not a valid ZopHop pairing link (zophop://p2p/pair?...)",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                    )
                }
            }
        CompanionUriValidation.SelfDevice ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cs.errorContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = cs.error, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Cannot link this device to itself",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                    )
                }
            }
        is CompanionUriValidation.Ready -> {
            val payload = validation.payload
            val endpoint = payload.vpnEndpoint.ifBlank { payload.lanEndpoint }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cs.primaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = payload.deviceName.ifBlank { payload.peerId.take(12) },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onPrimaryContainer,
                        )
                        if (endpoint.isNotBlank()) {
                            Text(
                                text = endpoint,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = cs.onPrimaryContainer.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompanionMyQrTabContent(
    session: ActivePairingSession?,
    qrBitmap: Bitmap?,
    onRegenerate: () -> Unit,
) {
    val context = LocalContext.current

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val cs = MaterialTheme.colorScheme
    var showExpandedQr by remember { mutableStateOf(false) }

    if (session == null) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    val uri = session.payload.toQrUri()
    val imageBitmap = remember(qrBitmap) { qrBitmap?.asImageBitmap() }

    if (showExpandedQr && imageBitmap != null) {
        val remainingSec = ((session.expiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
        ExpandedQrCodeDialog(
            qrBitmap = imageBitmap,
            deviceName = session.payload.deviceName,
            remainingSec = remainingSec,
            onDismiss = { showExpandedQr = false },
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (imageBitmap != null) {
            OutlinedCard(
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.clickable { showExpandedQr = true },
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White,
                        shadowElevation = 2.dp,
                    ) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = "Companion Pairing QR Code",
                            modifier = Modifier.size(232.dp).padding(12.dp),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Default.ZoomOutMap, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Tap QR code to enlarge",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = cs.surfaceContainerLow,
            border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = uri,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilledTonalButton(
                onClick = {
                    clipboard.setText(AnnotatedString(uri))
                    Toast.makeText(context, "Companion pairing URI copied", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(46.dp),
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy URI", fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = {
                    val shareIntent =
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, uri)
                        }
                    context.startActivity(Intent.createChooser(shareIntent, "Share Companion Pairing URI"))
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(46.dp),
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Share", fontWeight = FontWeight.SemiBold)
            }
        }

        TextButton(onClick = onRegenerate) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Regenerate QR & URI")
        }

        CompanionStepsCard(
            title = "How to pair from Desktop",
            steps =
                listOf(
                    "Open ZopHop Desktop → Settings → Companion Mode",
                    "Paste the pairing URI or scan this QR code",
                    "Verify the 6-digit code shown on both devices",
                ),
        )
    }
}

@Composable
private fun CompanionStepsCard(
    title: String,
    steps: List<String>,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
            )
            steps.forEachIndexed { idx, stepText ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = cs.primaryContainer,
                        modifier = Modifier.size(20.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = (idx + 1).toString(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = cs.primary,
                                fontSize = 10.sp,
                            )
                        }
                    }
                    Text(
                        text = stepText,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompanionErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cs.errorContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = cs.error, modifier = Modifier.size(18.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Dismiss error", tint = cs.onErrorContainer, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun CompanionLinkSuccessView(
    deviceName: String,
    canLinkAnother: Boolean,
    onDone: () -> Unit,
    onLinkAnother: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = CircleShape,
            color = cs.primaryContainer,
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = cs.primary, modifier = Modifier.size(40.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Companion Linked",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "$deviceName is now linked and will begin syncing chats, calls, and location.",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onDone,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text("Done", fontWeight = FontWeight.SemiBold)
        }
        if (canLinkAnother) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onLinkAnother,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Text("Link Another Desktop")
            }
        }
    }
}

private suspend fun generateCompanionQrBitmap(uri: String): Bitmap? =
    withContext(Dispatchers.Default) {
        QrCodeCodec.encodeMatrix(uri, sizePx = 512)?.let { matrix ->
            Bitmap.createBitmap(
                matrix.argbPixels,
                matrix.width,
                matrix.height,
                Bitmap.Config.ARGB_8888,
            )
        }
    }
