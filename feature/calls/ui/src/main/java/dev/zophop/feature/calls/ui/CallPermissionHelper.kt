package dev.zophop.feature.calls.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.zophop.core.ui.components.UI_PREFS_NAME

enum class CallPermissionKind {
    MICROPHONE,
    BLUETOOTH,
}

data class CallPermissionRationaleState(
    val kind: CallPermissionKind,
    val isPermanentlyDenied: Boolean,
    val customReason: String? = null,
)

class CallPermissionController(
    val hasMicrophonePermission: Boolean,
    val hasBluetoothPermission: Boolean,
    val requestMicrophone: (onGranted: () -> Unit) -> Unit,
    val requestMicrophoneAndOptionalBluetooth: (onMicGranted: () -> Unit) -> Unit,
    val requestBluetooth: (onGranted: () -> Unit) -> Unit,
)

@Composable
fun rememberCallPermissionController(
    onPermissionsChanged: (micGranted: Boolean, bluetoothGranted: Boolean) -> Unit = { _, _ -> },
): CallPermissionController {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val uiPrefs = remember(context) { context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE) }

    var hasMic by remember { mutableStateOf(hasCallMicrophonePermission(context)) }
    var hasBt by remember { mutableStateOf(hasCallBluetoothPermission(context)) }
    var rationaleState by remember { mutableStateOf<CallPermissionRationaleState?>(null) }
    var pendingMicGrantedAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingBtGrantedAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val latestOnPermissionsChanged by rememberUpdatedState(onPermissionsChanged)

    val syncPermissions: () -> Pair<Boolean, Boolean> = {
        val mic = hasCallMicrophonePermission(context)
        val bt = hasCallBluetoothPermission(context)
        hasMic = mic
        hasBt = bt
        latestOnPermissionsChanged(mic, bt)
        mic to bt
    }

    val micAndOptionalBtLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val (micGranted, btGranted) = syncPermissions()
            if (btGranted) {
                clearCallPermissionRequested(uiPrefs, CallPermissionKind.BLUETOOTH)
            }
            if (micGranted) {
                clearCallPermissionRequested(uiPrefs, CallPermissionKind.MICROPHONE)
                rationaleState = null
                val action = pendingMicGrantedAction
                pendingMicGrantedAction = null
                action?.invoke()
            } else {
                pendingMicGrantedAction = null
                rationaleState =
                    resolveCallPermissionRejectionState(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = CallPermissionKind.MICROPHONE,
                    )
            }
        }

    val micOnlyLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val (micGranted, _) = syncPermissions()
            if (granted || micGranted) {
                clearCallPermissionRequested(uiPrefs, CallPermissionKind.MICROPHONE)
                rationaleState = null
                val action = pendingMicGrantedAction
                pendingMicGrantedAction = null
                action?.invoke()
            } else {
                pendingMicGrantedAction = null
                rationaleState =
                    resolveCallPermissionRejectionState(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = CallPermissionKind.MICROPHONE,
                    )
            }
        }

    val btLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val (_, btGranted) = syncPermissions()
            if (granted || btGranted) {
                clearCallPermissionRequested(uiPrefs, CallPermissionKind.BLUETOOTH)
                rationaleState = null
                val action = pendingBtGrantedAction
                pendingBtGrantedAction = null
                action?.invoke()
            } else {
                pendingBtGrantedAction = null
                rationaleState =
                    resolveCallPermissionRejectionState(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = CallPermissionKind.BLUETOOTH,
                    )
            }
        }

    CallPermissionResumeObserver(
        context = context,
        uiPrefs = uiPrefs,
        activeKind = rationaleState?.kind,
        onResumeSync = { mic, bt ->
            hasMic = mic
            hasBt = bt
            latestOnPermissionsChanged(mic, bt)
            if (mic && rationaleState?.kind == CallPermissionKind.MICROPHONE) {
                rationaleState = null
                val action = pendingMicGrantedAction
                pendingMicGrantedAction = null
                action?.invoke()
            }
            if (bt && rationaleState?.kind == CallPermissionKind.BLUETOOTH) {
                rationaleState = null
                val action = pendingBtGrantedAction
                pendingBtGrantedAction = null
                action?.invoke()
            }
        },
    )

    val launchMicOnlyPrompt = {
        markCallPermissionRequested(uiPrefs, CallPermissionKind.MICROPHONE)
        micOnlyLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val launchMicAndBtPrompt = {
        markCallPermissionRequested(uiPrefs, CallPermissionKind.MICROPHONE)
        val perms =
            buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasCallBluetoothPermission(context)) {
                    markCallPermissionRequested(uiPrefs, CallPermissionKind.BLUETOOTH)
                    add(Manifest.permission.BLUETOOTH_CONNECT)
                }
            }.toTypedArray()
        micAndOptionalBtLauncher.launch(perms)
    }

    val launchBtPrompt = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            markCallPermissionRequested(uiPrefs, CallPermissionKind.BLUETOOTH)
            btLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            val action = pendingBtGrantedAction
            pendingBtGrantedAction = null
            action?.invoke()
        }
    }

    rationaleState?.let { activeRationale ->
        CallPermissionRationaleDialog(
            state = activeRationale,
            onDismiss = {
                rationaleState = null
                pendingMicGrantedAction = null
                pendingBtGrantedAction = null
            },
            onOpenSettings = {
                rationaleState = null
                openCallAppSettings(context)
            },
            onRetryPermission = {
                rationaleState = null
                when (activeRationale.kind) {
                    CallPermissionKind.MICROPHONE -> launchMicOnlyPrompt()
                    CallPermissionKind.BLUETOOTH -> launchBtPrompt()
                }
            },
        )
    }

    return remember(hasMic, hasBt, activity, uiPrefs) {
        CallPermissionController(
            hasMicrophonePermission = hasMic,
            hasBluetoothPermission = hasBt,
            requestMicrophone = { onGranted ->
                if (hasCallMicrophonePermission(context)) {
                    clearCallPermissionRequested(uiPrefs, CallPermissionKind.MICROPHONE)
                    syncPermissions()
                    onGranted()
                } else if (shouldShowCallPermissionRationaleBeforeRequest(activity, uiPrefs, CallPermissionKind.MICROPHONE)) {
                    pendingMicGrantedAction = onGranted
                    rationaleState =
                        resolveCallPermissionRejectionState(
                            activity = activity,
                            uiPrefs = uiPrefs,
                            kind = CallPermissionKind.MICROPHONE,
                        )
                } else {
                    pendingMicGrantedAction = onGranted
                    launchMicOnlyPrompt()
                }
            },
            requestMicrophoneAndOptionalBluetooth = { onMicGranted ->
                if (hasCallMicrophonePermission(context)) {
                    clearCallPermissionRequested(uiPrefs, CallPermissionKind.MICROPHONE)
                    syncPermissions()
                    onMicGranted()
                } else if (shouldShowCallPermissionRationaleBeforeRequest(activity, uiPrefs, CallPermissionKind.MICROPHONE)) {
                    pendingMicGrantedAction = onMicGranted
                    rationaleState =
                        resolveCallPermissionRejectionState(
                            activity = activity,
                            uiPrefs = uiPrefs,
                            kind = CallPermissionKind.MICROPHONE,
                        )
                } else {
                    pendingMicGrantedAction = onMicGranted
                    launchMicAndBtPrompt()
                }
            },
            requestBluetooth = { onGranted ->
                if (hasCallBluetoothPermission(context)) {
                    clearCallPermissionRequested(uiPrefs, CallPermissionKind.BLUETOOTH)
                    syncPermissions()
                    onGranted()
                } else if (shouldShowCallPermissionRationaleBeforeRequest(activity, uiPrefs, CallPermissionKind.BLUETOOTH)) {
                    pendingBtGrantedAction = onGranted
                    rationaleState =
                        resolveCallPermissionRejectionState(
                            activity = activity,
                            uiPrefs = uiPrefs,
                            kind = CallPermissionKind.BLUETOOTH,
                        )
                } else {
                    pendingBtGrantedAction = onGranted
                    launchBtPrompt()
                }
            },
        )
    }
}

@Composable
private fun CallPermissionResumeObserver(
    context: Context,
    uiPrefs: SharedPreferences,
    activeKind: CallPermissionKind?,
    onResumeSync: (micGranted: Boolean, bluetoothGranted: Boolean) -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnResumeSync by rememberUpdatedState(onResumeSync)
    val latestActiveKind by rememberUpdatedState(activeKind)

    DisposableEffect(lifecycleOwner, context) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val mic = hasCallMicrophonePermission(context)
                    val bt = hasCallBluetoothPermission(context)
                    if (mic) {
                        clearCallPermissionRequested(uiPrefs, CallPermissionKind.MICROPHONE)
                    }
                    if (bt) {
                        clearCallPermissionRequested(uiPrefs, CallPermissionKind.BLUETOOTH)
                    }
                    if (latestActiveKind != null || mic || bt) {
                        latestOnResumeSync(mic, bt)
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

fun hasCallMicrophonePermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

fun hasCallBluetoothPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

fun callPermissionRequestedPrefKey(kind: CallPermissionKind): String =
    "call_perm_requested_${kind.name}"

fun markCallPermissionRequested(
    uiPrefs: SharedPreferences,
    kind: CallPermissionKind,
) {
    uiPrefs.edit { putBoolean(callPermissionRequestedPrefKey(kind), true) }
}

fun clearCallPermissionRequested(
    uiPrefs: SharedPreferences,
    kind: CallPermissionKind,
) {
    if (uiPrefs.getBoolean(callPermissionRequestedPrefKey(kind), false)) {
        uiPrefs.edit { putBoolean(callPermissionRequestedPrefKey(kind), false) }
    }
}

fun permissionsForCallKind(kind: CallPermissionKind): List<String> =
    when (kind) {
        CallPermissionKind.MICROPHONE -> listOf(Manifest.permission.RECORD_AUDIO)
        CallPermissionKind.BLUETOOTH ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                emptyList()
            }
    }

fun hasCallSystemRationale(
    activity: Activity?,
    permissions: List<String>,
): Boolean =
    activity != null &&
        permissions.any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }

fun shouldShowCallPermissionRationaleBeforeRequest(
    activity: Activity?,
    uiPrefs: SharedPreferences,
    kind: CallPermissionKind,
): Boolean {
    val permissions = permissionsForCallKind(kind)
    val systemRationale = hasCallSystemRationale(activity, permissions)
    val hasRequestedBefore = uiPrefs.getBoolean(callPermissionRequestedPrefKey(kind), false)
    return systemRationale || hasRequestedBefore
}

fun resolveCallPermissionRejectionState(
    activity: Activity?,
    uiPrefs: SharedPreferences,
    kind: CallPermissionKind,
    customReason: String? = null,
): CallPermissionRationaleState {
    val permissions = permissionsForCallKind(kind)
    val systemRationale = hasCallSystemRationale(activity, permissions)
    val hasRequestedBefore = uiPrefs.getBoolean(callPermissionRequestedPrefKey(kind), false)
    val isPermanentlyDenied = !systemRationale && hasRequestedBefore
    return CallPermissionRationaleState(
        kind = kind,
        isPermanentlyDenied = isPermanentlyDenied,
        customReason = customReason,
    )
}

fun openCallAppSettings(context: Context) {
    val detailsIntent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    runCatching { context.startActivity(detailsIntent) }.onFailure {
        val fallbackIntent =
            Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        runCatching { context.startActivity(fallbackIntent) }.onFailure {
            Toast.makeText(context, "Unable to open App Settings", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun CallPermissionRationaleDialog(
    state: CallPermissionRationaleState,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetryPermission: (() -> Unit)? = null,
) {
    val copy = resolveCallPermissionRationaleCopy(state)
    val showRetryPrimary = !state.isPermanentlyDenied && onRetryPermission != null

    AlertDialog(
        modifier = Modifier.testTag("call_permission_rationale_dialog"),
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = copy.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
        },
        title = {
            Text(
                text = copy.title,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = copy.message,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!state.customReason.isNullOrBlank()) {
                    Text(
                        text = state.customReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    if (showRetryPrimary) {
                        Button(onClick = onRetryPermission) {
                            Text("Try Again")
                        }
                    } else {
                        Button(onClick = onOpenSettings) {
                            Text("Open Settings")
                        }
                    }
                }
                if (showRetryPrimary) {
                    TextButton(onClick = onOpenSettings) {
                        Text("Open Settings")
                    }
                }
            }
        },
    )
}

private data class CallPermissionRationaleCopy(
    val icon: ImageVector,
    val title: String,
    val message: String,
)

private fun resolveCallPermissionRationaleCopy(state: CallPermissionKind, isPermanentlyDenied: Boolean): CallPermissionRationaleCopy =
    when (state) {
        CallPermissionKind.MICROPHONE ->
            CallPermissionRationaleCopy(
                icon = Icons.Default.Mic,
                title = "Microphone Permission Required",
                message =
                    if (isPermanentlyDenied) {
                        "Microphone access was denied. Enable Microphone permission for ZopHop in App Settings to place or answer encrypted voice calls."
                    } else {
                        "ZopHop needs microphone access to capture your voice during end-to-end encrypted P2P calls."
                    },
            )
        CallPermissionKind.BLUETOOTH ->
            CallPermissionRationaleCopy(
                icon = Icons.Default.BluetoothAudio,
                title = "Nearby Devices Permission Required",
                message =
                    if (isPermanentlyDenied) {
                        "Nearby devices permission was denied. Enable Nearby devices in App Settings to route call audio to your Bluetooth headset."
                    } else {
                        "ZopHop needs Nearby devices permission to detect connected Bluetooth headsets and switch call audio to them."
                    },
            )
    }

private fun resolveCallPermissionRationaleCopy(state: CallPermissionRationaleState): CallPermissionRationaleCopy =
    resolveCallPermissionRationaleCopy(state.kind, state.isPermanentlyDenied)
