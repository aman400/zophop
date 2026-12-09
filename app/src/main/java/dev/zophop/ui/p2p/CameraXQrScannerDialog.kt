package dev.zophop.ui.p2p

import android.Manifest
import android.content.Context
import android.util.Size
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

@Composable
fun CameraXQrScannerSection(
    onQrCodeDetected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnDetected by rememberUpdatedState(onQrCodeDetected)
    val uiPrefs = remember(context) { context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE) }

    var hasCameraPermission by remember {
        mutableStateOf(hasCameraPermission(context))
    }
    var cameraError by remember { mutableStateOf<String?>(null) }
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
                Button(
                    onClick = {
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
                ) {
                    Text("Allow Camera")
                }
            }
        }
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

    DisposableEffect(lifecycleOwner, previewView) {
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
                                        if (!detectedFlag.get()) {
                                            val decoded = QrCodeBitmapHelper.decodeImageProxy(imageProxy)
                                            if (!decoded.isNullOrBlank() && P2pPairingPayload.parse(decoded) != null) {
                                                if (detectedFlag.compareAndSet(false, true)) {
                                                    mainExecutor.execute {
                                                        latestOnDetected(decoded)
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
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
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
            runCatching { boundProvider?.unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(230.dp)
                .clip(RoundedCornerShape(14.dp)),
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
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "Camera unavailable: $cameraError",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize(),
            )
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                shape = RoundedCornerShape(999.dp),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(10.dp),
            ) {
                Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Text(
                        text = "Point camera at peer's ZopHop QR",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.QrCodeScanner,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .size(48.dp),
            )
        }
    }
}
