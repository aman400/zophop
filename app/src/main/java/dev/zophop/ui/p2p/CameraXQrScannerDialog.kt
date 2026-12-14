package dev.zophop.ui.p2p

import android.Manifest
import android.content.Context
import android.util.Size
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.zophop.core.ui.components.UI_PREFS_NAME
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.ui.chats.ChatPermissionKind
import dev.zophop.ui.chats.ChatPermissionRationaleDialog
import dev.zophop.ui.chats.ChatPermissionRationaleState
import dev.zophop.ui.chats.clearChatPermissionRequested
import dev.zophop.ui.chats.hasCameraPermission
import dev.zophop.ui.chats.markChatPermissionRequested
import dev.zophop.ui.chats.openChatAppSettings
import dev.zophop.ui.chats.resolveChatPermissionRejectionState
import dev.zophop.ui.chats.shouldShowChatPermissionRationaleBeforeRequest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private const val INVALID_QR_DEBOUNCE_MS = 2500L

@Composable
fun CameraXQrScannerSection(
    onQrCodeDetected: (String) -> Unit,
    modifier: Modifier = Modifier,
    isPaused: Boolean = false,
    resetKey: Int = 0,
    onInvalidQrDetected: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnDetected by rememberUpdatedState(onQrCodeDetected)
    val latestOnInvalidQr by rememberUpdatedState(onInvalidQrDetected)
    val latestIsPaused by rememberUpdatedState(isPaused)
    val uiPrefs = remember(context) { context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE) }

    var hasCameraPermission by remember { mutableStateOf(hasCameraPermission(context)) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var cameraRebindKey by remember { mutableIntStateOf(0) }
    var rationaleState by remember { mutableStateOf<ChatPermissionRationaleState?>(null) }

    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            hasCameraPermission = granted
            if (granted) {
                clearChatPermissionRequested(uiPrefs, ChatPermissionKind.CAMERA)
                rationaleState = null
            } else {
                rationaleState =
                    resolveChatPermissionRejectionState(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = ChatPermissionKind.CAMERA,
                        permissions = listOf(Manifest.permission.CAMERA),
                        customReason = "Camera access is needed to scan a peer's QR pairing code.",
                    )
            }
        }

    DisposableEffect(lifecycleOwner, context) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val granted = hasCameraPermission(context)
                    hasCameraPermission = granted
                    if (granted) {
                        clearChatPermissionRequested(uiPrefs, ChatPermissionKind.CAMERA)
                        rationaleState = null
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    rationaleState?.let { activeRationale ->
        ChatPermissionRationaleDialog(
            state = activeRationale,
            onDismiss = { rationaleState = null },
            onOpenSettings = {
                rationaleState = null
                openChatAppSettings(context)
            },
            onRetryPermission = {
                rationaleState = null
                markChatPermissionRequested(uiPrefs, ChatPermissionKind.CAMERA)
                permissionLauncher.launch(Manifest.permission.CAMERA)
            },
        )
    }

    if (!hasCameraPermission) {
        QrCameraPermissionCard(
            modifier = modifier,
            onRequestPermission = {
                if (shouldShowChatPermissionRationaleBeforeRequest(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = ChatPermissionKind.CAMERA,
                        permissions = listOf(Manifest.permission.CAMERA),
                    )
                ) {
                    rationaleState =
                        resolveChatPermissionRejectionState(
                            activity = activity,
                            uiPrefs = uiPrefs,
                            kind = ChatPermissionKind.CAMERA,
                            permissions = listOf(Manifest.permission.CAMERA),
                            customReason = "Camera access is needed to scan a peer's QR pairing code.",
                        )
                } else {
                    markChatPermissionRequested(uiPrefs, ChatPermissionKind.CAMERA)
                    permissionLauncher.launch(Manifest.permission.CAMERA)
                }
            },
        )
        return
    }

    val previewView =
        remember(context) {
            PreviewView(context).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            }
        }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val detectedFlag = remember { AtomicBoolean(false) }
    val lastInvalidCallbackMs = remember { AtomicLong(0L) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }

    LaunchedEffect(isPaused, resetKey) {
        if (!isPaused) {
            detectedFlag.set(false)
        }
    }

    DisposableEffect(lifecycleOwner, previewView, cameraRebindKey) {
        var isDisposed = false
        var boundProvider: ProcessCameraProvider? = null
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener(
            {
                if (isDisposed) return@addListener
                runCatching {
                    val provider = cameraProviderFuture.get()
                    if (isDisposed || analysisExecutor.isShutdown) return@addListener
                    boundProvider = provider
                    val preview =
                        Preview.Builder().build().apply {
                            surfaceProvider = previewView.surfaceProvider
                        }
                    val resolutionSelector =
                        ResolutionSelector
                            .Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1280, 720),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                ),
                            ).build()
                    val analysis =
                        ImageAnalysis
                            .Builder()
                            .setResolutionSelector(resolutionSelector)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .apply {
                                setAnalyzer(analysisExecutor) { imageProxy ->
                                    try {
                                        if (!latestIsPaused && !detectedFlag.get()) {
                                            val decoded = QrCodeBitmapHelper.decodeImageProxy(imageProxy)
                                            if (!decoded.isNullOrBlank()) {
                                                if (P2pPairingPayload.parse(decoded) != null) {
                                                    if (detectedFlag.compareAndSet(false, true)) {
                                                        mainExecutor.execute {
                                                            latestOnDetected(decoded)
                                                        }
                                                    }
                                                } else {
                                                    val now = System.currentTimeMillis()
                                                    val prev = lastInvalidCallbackMs.get()
                                                    if (now - prev >= INVALID_QR_DEBOUNCE_MS &&
                                                        lastInvalidCallbackMs.compareAndSet(prev, now)
                                                    ) {
                                                        mainExecutor.execute {
                                                            latestOnInvalidQr?.invoke(decoded)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } finally {
                                        imageProxy.close()
                                    }
                                }
                            }
                    provider.unbindAll()
                    val camera =
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis,
                        )
                    boundCamera = camera
                    hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                    torchEnabled = false
                    cameraError = null
                }.onFailure { err ->
                    if (!isDisposed) {
                        cameraError = err.message ?: "Unable to initialize camera preview"
                    }
                }
            },
            mainExecutor,
        )

        onDispose {
            isDisposed = true
            boundCamera = null
            torchEnabled = false
            runCatching { boundProvider?.unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    QrCameraViewport(
        modifier = modifier,
        previewView = previewView,
        cameraError = cameraError,
        isPaused = isPaused,
        hasFlashUnit = hasFlashUnit,
        torchEnabled = torchEnabled,
        onToggleTorch = {
            val next = !torchEnabled
            runCatching { boundCamera?.cameraControl?.enableTorch(next) }
            torchEnabled = next
        },
        onRetryCamera = {
            cameraError = null
            cameraRebindKey++
        },
    )
}

@Composable
private fun QrCameraPermissionCard(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("camera_permission_card"),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.CameraAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = "Camera Permission Required for QR Scanning",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Grant camera access to scan a peer's QR code with FOSS CameraX + ZXing, or paste the pairing URI below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onRequestPermission) {
                Text("Allow Camera")
            }
        }
    }
}

@Composable
private fun QrCameraViewport(
    previewView: PreviewView,
    cameraError: String?,
    isPaused: Boolean,
    hasFlashUnit: Boolean,
    torchEnabled: Boolean,
    onToggleTorch: () -> Unit,
    onRetryCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(16.dp)),
    ) {
        if (cameraError != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                ) {
                    Text(
                        text = "Camera unavailable: $cameraError",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        textAlign = TextAlign.Center,
                    )
                    OutlinedButton(onClick = onRetryCamera) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Retry Camera", modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        } else {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .size(144.dp)
                        .border(
                            width = 2.dp,
                            color =
                                if (isPaused) {
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f)
                                } else {
                                    Color.White.copy(alpha = 0.85f)
                                },
                            shape = RoundedCornerShape(18.dp),
                        ),
            )
            if (hasFlashUnit) {
                Surface(
                    color = Color.Black.copy(alpha = 0.52f),
                    shape = CircleShape,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp),
                ) {
                    IconButton(
                        onClick = onToggleTorch,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = if (torchEnabled) "Turn off flash" else "Turn on flash",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
                shape = RoundedCornerShape(999.dp),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(10.dp),
            ) {
                Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Text(
                        text = if (isPaused) "QR captured — review below" else "Align ZopHop QR inside frame",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}
