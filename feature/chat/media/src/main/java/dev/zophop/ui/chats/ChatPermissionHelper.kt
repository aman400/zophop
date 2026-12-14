package dev.zophop.ui.chats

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
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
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

enum class ChatPermissionKind {
    CAMERA,
    MICROPHONE,
    FILES_AND_MEDIA,
    PHOTOS,
    LOCATION,
    CONTACTS,
}

data class ChatPermissionRationaleState(
    val kind: ChatPermissionKind,
    val isPermanentlyDenied: Boolean,
    val customReason: String? = null,
)

class ChatAttachmentPermissionController(
    val requestCamera: () -> Unit,
    val requestCameraForVideo: () -> Unit = {},
    val requestMicrophone: () -> Unit = {},
    val requestLocation: () -> Unit,
    val requestContacts: () -> Unit,
    val onCameraPermissionDenied: (String?) -> Unit,
    val onMicrophoneAccessDenied: (String?) -> Unit = {},
    val onPhotoAccessDenied: (String?) -> Unit,
    val onFileAccessDenied: (String?) -> Unit,
    val onContactAccessDenied: (String?) -> Unit,
    val onLocationAccessDenied: (String?) -> Unit,
)

@Suppress("LongParameterList")
@Composable
fun rememberChatAttachmentPermissionController(
    onLaunchCamera: () -> Unit,
    onLaunchCameraVideo: () -> Unit = {},
    onMicrophoneGranted: () -> Unit = {},
    onFetchCurrentLocation: () -> Unit,
    onLaunchContactPicker: () -> Unit,
    onRetryPhotoPick: () -> Unit,
    onRetryFilePick: () -> Unit,
    onOpenManualContact: () -> Unit,
    onOpenManualLocation: () -> Unit,
): ChatAttachmentPermissionController {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val uiPrefs = remember(context) { context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE) }
    var rationaleState by remember { mutableStateOf<ChatPermissionRationaleState?>(null) }
    var pendingLegacyStorageRetryKind by remember { mutableStateOf<ChatPermissionKind?>(null) }

    val latestLaunchCamera by rememberUpdatedState(onLaunchCamera)
    val latestLaunchCameraVideo by rememberUpdatedState(onLaunchCameraVideo)
    val latestMicrophoneGranted by rememberUpdatedState(onMicrophoneGranted)
    val latestFetchLocation by rememberUpdatedState(onFetchCurrentLocation)
    val latestLaunchContactPicker by rememberUpdatedState(onLaunchContactPicker)
    val latestRetryPhotoPick by rememberUpdatedState(onRetryPhotoPick)
    val latestRetryFilePick by rememberUpdatedState(onRetryFilePick)
    val latestOpenManualContact by rememberUpdatedState(onOpenManualContact)
    val latestOpenManualLocation by rememberUpdatedState(onOpenManualLocation)

    val locationPermissions =
        remember {
            listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )
        }

    val cameraPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            rationaleState =
                resolvePostPermissionResult(
                    granted = granted,
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = ChatPermissionKind.CAMERA,
                    permissions = listOf(Manifest.permission.CAMERA),
                    onGranted = latestLaunchCamera,
                )
        }

    val microphonePermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            rationaleState =
                resolvePostPermissionResult(
                    granted = granted,
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = ChatPermissionKind.MICROPHONE,
                    permissions = listOf(Manifest.permission.RECORD_AUDIO),
                    onGranted = latestMicrophoneGranted,
                )
        }

    val locationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val granted =
                grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                    grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
                    ChatAttachmentHelper.hasLocationPermission(context)
            rationaleState =
                resolvePostPermissionResult(
                    granted = granted,
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = ChatPermissionKind.LOCATION,
                    permissions = locationPermissions,
                    onGranted = latestFetchLocation,
                )
        }

    val contactPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            rationaleState =
                resolvePostPermissionResult(
                    granted = granted,
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = ChatPermissionKind.CONTACTS,
                    permissions = listOf(Manifest.permission.READ_CONTACTS),
                    onGranted = latestLaunchContactPicker,
                )
        }

    val legacyStoragePermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val targetKind = pendingLegacyStorageRetryKind ?: ChatPermissionKind.FILES_AND_MEDIA
            pendingLegacyStorageRetryKind = null
            rationaleState =
                resolvePostPermissionResult(
                    granted = granted,
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = targetKind,
                    permissions = listOf(Manifest.permission.READ_EXTERNAL_STORAGE),
                    onGranted = {
                        if (targetKind == ChatPermissionKind.PHOTOS) latestRetryPhotoPick() else latestRetryFilePick()
                    },
                )
        }

    ChatPermissionResumeObserver(
        context = context,
        uiPrefs = uiPrefs,
        activeKind = rationaleState?.kind,
        onClearRationale = { rationaleState = null },
    )

    val launchCameraPrompt = {
        markChatPermissionRequested(uiPrefs, ChatPermissionKind.CAMERA)
        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }
    val launchMicrophonePrompt = {
        markChatPermissionRequested(uiPrefs, ChatPermissionKind.MICROPHONE)
        microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    val launchLocationPrompt = {
        markChatPermissionRequested(uiPrefs, ChatPermissionKind.LOCATION)
        locationPermissionLauncher.launch(locationPermissions.toTypedArray())
    }
    val launchContactsPrompt = {
        markChatPermissionRequested(uiPrefs, ChatPermissionKind.CONTACTS)
        contactPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
    }
    val launchLegacyStoragePrompt: (ChatPermissionKind) -> Unit = { kind ->
        pendingLegacyStorageRetryKind = kind
        markChatPermissionRequested(uiPrefs, kind)
        legacyStoragePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    rationaleState?.let { activeRationale ->
        val manualFallback: (() -> Unit)? =
            when (activeRationale.kind) {
                ChatPermissionKind.LOCATION -> {
                    {
                        rationaleState = null
                        latestOpenManualLocation()
                    }
                }
                ChatPermissionKind.CONTACTS -> {
                    {
                        rationaleState = null
                        latestOpenManualContact()
                    }
                }
                else -> null
            }

        ChatPermissionRationaleDialog(
            state = activeRationale,
            onDismiss = { rationaleState = null },
            onOpenSettings = {
                rationaleState = null
                openChatAppSettings(context)
            },
            onRetryPermission = {
                rationaleState = null
                retryChatAttachmentPermission(
                    context = context,
                    kind = activeRationale.kind,
                    onLaunchCamera = launchCameraPrompt,
                    onLaunchMicrophone = launchMicrophonePrompt,
                    onLaunchLocation = launchLocationPrompt,
                    onLaunchContacts = launchContactsPrompt,
                    onLaunchLegacyStorage = launchLegacyStoragePrompt,
                    onRetryPhotoPick = latestRetryPhotoPick,
                    onRetryFilePick = latestRetryFilePick,
                )
            },
            onManualFallback = manualFallback,
        )
    }

    return remember(uiPrefs, activity) {
        ChatAttachmentPermissionController(
            requestCamera = {
                requestOrRationaleForKind(
                    isGranted = hasCameraPermission(context),
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = ChatPermissionKind.CAMERA,
                    permissions = listOf(Manifest.permission.CAMERA),
                    onGranted = latestLaunchCamera,
                    onShowRationale = { rationaleState = it },
                    onLaunchPrompt = launchCameraPrompt,
                )
            },
            requestCameraForVideo = {
                requestOrRationaleForKind(
                    isGranted = hasCameraPermission(context),
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = ChatPermissionKind.CAMERA,
                    permissions = listOf(Manifest.permission.CAMERA),
                    onGranted = latestLaunchCameraVideo,
                    onShowRationale = { rationaleState = it },
                    onLaunchPrompt = launchCameraPrompt,
                )
            },
            requestMicrophone = {
                requestOrRationaleForKind(
                    isGranted = hasMicrophonePermission(context),
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = ChatPermissionKind.MICROPHONE,
                    permissions = listOf(Manifest.permission.RECORD_AUDIO),
                    onGranted = latestMicrophoneGranted,
                    onShowRationale = { rationaleState = it },
                    onLaunchPrompt = launchMicrophonePrompt,
                )
            },
            requestLocation = {
                requestOrRationaleForKind(
                    isGranted = ChatAttachmentHelper.hasLocationPermission(context),
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = ChatPermissionKind.LOCATION,
                    permissions = locationPermissions,
                    onGranted = latestFetchLocation,
                    onShowRationale = { rationaleState = it },
                    onLaunchPrompt = launchLocationPrompt,
                )
            },
            requestContacts = {
                requestOrRationaleForKind(
                    isGranted = hasContactsPermission(context),
                    activity = activity,
                    uiPrefs = uiPrefs,
                    kind = ChatPermissionKind.CONTACTS,
                    permissions = listOf(Manifest.permission.READ_CONTACTS),
                    onGranted = latestLaunchContactPicker,
                    onShowRationale = { rationaleState = it },
                    onLaunchPrompt = launchContactsPrompt,
                )
            },
            onCameraPermissionDenied = { reason ->
                rationaleState =
                    resolveChatPermissionRejectionState(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = ChatPermissionKind.CAMERA,
                        permissions = listOf(Manifest.permission.CAMERA),
                        customReason = reason,
                    )
            },
            onMicrophoneAccessDenied = { reason ->
                rationaleState =
                    resolveChatPermissionRejectionState(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = ChatPermissionKind.MICROPHONE,
                        permissions = listOf(Manifest.permission.RECORD_AUDIO),
                        customReason = reason,
                    )
            },
            onPhotoAccessDenied = { reason ->
                rationaleState =
                    ChatPermissionRationaleState(
                        kind = ChatPermissionKind.PHOTOS,
                        isPermanentlyDenied = false,
                        customReason = reason,
                    )
            },
            onFileAccessDenied = { reason ->
                rationaleState =
                    ChatPermissionRationaleState(
                        kind = ChatPermissionKind.FILES_AND_MEDIA,
                        isPermanentlyDenied = false,
                        customReason = reason,
                    )
            },
            onContactAccessDenied = { reason ->
                rationaleState =
                    resolveChatPermissionRejectionState(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = ChatPermissionKind.CONTACTS,
                        permissions = listOf(Manifest.permission.READ_CONTACTS),
                        customReason = reason,
                    )
            },
            onLocationAccessDenied = { reason ->
                rationaleState =
                    resolveChatPermissionRejectionState(
                        activity = activity,
                        uiPrefs = uiPrefs,
                        kind = ChatPermissionKind.LOCATION,
                        permissions = locationPermissions,
                        customReason = reason,
                    )
            },
        )
    }
}

@Composable
private fun ChatPermissionResumeObserver(
    context: Context,
    uiPrefs: SharedPreferences,
    activeKind: ChatPermissionKind?,
    onClearRationale: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestActiveKind by rememberUpdatedState(activeKind)
    val latestClear by rememberUpdatedState(onClearRationale)

    DisposableEffect(lifecycleOwner, context) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val checks =
                        listOf(
                            ChatPermissionKind.CAMERA to hasCameraPermission(context),
                            ChatPermissionKind.MICROPHONE to hasMicrophonePermission(context),
                            ChatPermissionKind.LOCATION to ChatAttachmentHelper.hasLocationPermission(context),
                            ChatPermissionKind.CONTACTS to hasContactsPermission(context),
                        )
                    checks.forEach { (kind, granted) ->
                        if (granted) {
                            clearChatPermissionRequested(uiPrefs, kind)
                            if (latestActiveKind == kind) {
                                latestClear()
                            }
                        }
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

private fun resolvePostPermissionResult(
    granted: Boolean,
    activity: Activity?,
    uiPrefs: SharedPreferences,
    kind: ChatPermissionKind,
    permissions: List<String>,
    onGranted: () -> Unit,
): ChatPermissionRationaleState? =
    if (granted) {
        clearChatPermissionRequested(uiPrefs, kind)
        onGranted()
        null
    } else {
        resolveChatPermissionRejectionState(
            activity = activity,
            uiPrefs = uiPrefs,
            kind = kind,
            permissions = permissions,
        )
    }

@Suppress("LongParameterList")
private fun requestOrRationaleForKind(
    isGranted: Boolean,
    activity: Activity?,
    uiPrefs: SharedPreferences,
    kind: ChatPermissionKind,
    permissions: List<String>,
    onGranted: () -> Unit,
    onShowRationale: (ChatPermissionRationaleState) -> Unit,
    onLaunchPrompt: () -> Unit,
) {
    when {
        isGranted -> {
            clearChatPermissionRequested(uiPrefs, kind)
            onGranted()
        }
        shouldShowChatPermissionRationaleBeforeRequest(activity, uiPrefs, kind, permissions) ->
            onShowRationale(resolveChatPermissionRejectionState(activity, uiPrefs, kind, permissions))
        else -> onLaunchPrompt()
    }
}

@Suppress("LongParameterList")
private fun retryChatAttachmentPermission(
    context: Context,
    kind: ChatPermissionKind,
    onLaunchCamera: () -> Unit,
    onLaunchMicrophone: () -> Unit,
    onLaunchLocation: () -> Unit,
    onLaunchContacts: () -> Unit,
    onLaunchLegacyStorage: (ChatPermissionKind) -> Unit,
    onRetryPhotoPick: () -> Unit,
    onRetryFilePick: () -> Unit,
) {
    when (kind) {
        ChatPermissionKind.CAMERA -> onLaunchCamera()
        ChatPermissionKind.MICROPHONE -> onLaunchMicrophone()
        ChatPermissionKind.LOCATION -> onLaunchLocation()
        ChatPermissionKind.CONTACTS -> onLaunchContacts()
        ChatPermissionKind.PHOTOS ->
            if (needsLegacyReadStoragePermission(context)) {
                onLaunchLegacyStorage(ChatPermissionKind.PHOTOS)
            } else {
                onRetryPhotoPick()
            }
        ChatPermissionKind.FILES_AND_MEDIA ->
            if (needsLegacyReadStoragePermission(context)) {
                onLaunchLegacyStorage(ChatPermissionKind.FILES_AND_MEDIA)
            } else {
                onRetryFilePick()
            }
    }
}

private fun needsLegacyReadStoragePermission(context: Context): Boolean =
    Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) !=
        PackageManager.PERMISSION_GRANTED

fun hasCameraPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

fun hasMicrophonePermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

fun hasContactsPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
        PackageManager.PERMISSION_GRANTED

fun chatPermissionRequestedPrefKey(kind: ChatPermissionKind): String =
    "chat_perm_requested_${kind.name}"

fun markChatPermissionRequested(
    uiPrefs: SharedPreferences,
    kind: ChatPermissionKind,
) {
    uiPrefs.edit { putBoolean(chatPermissionRequestedPrefKey(kind), true) }
}

fun clearChatPermissionRequested(
    uiPrefs: SharedPreferences,
    kind: ChatPermissionKind,
) {
    if (uiPrefs.getBoolean(chatPermissionRequestedPrefKey(kind), false)) {
        uiPrefs.edit { putBoolean(chatPermissionRequestedPrefKey(kind), false) }
    }
}

fun hasAnySystemRationale(
    activity: Activity?,
    permissions: List<String>,
): Boolean =
    activity != null &&
        permissions.any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }

fun shouldShowChatPermissionRationaleBeforeRequest(
    activity: Activity?,
    uiPrefs: SharedPreferences,
    kind: ChatPermissionKind,
    permissions: List<String>,
): Boolean {
    val systemRationale = hasAnySystemRationale(activity, permissions)
    val hasRequestedBefore = uiPrefs.getBoolean(chatPermissionRequestedPrefKey(kind), false)
    return systemRationale || hasRequestedBefore
}

fun resolveChatPermissionRejectionState(
    activity: Activity?,
    uiPrefs: SharedPreferences,
    kind: ChatPermissionKind,
    permissions: List<String>,
    customReason: String? = null,
): ChatPermissionRationaleState {
    val systemRationale = hasAnySystemRationale(activity, permissions)
    val hasRequestedBefore = uiPrefs.getBoolean(chatPermissionRequestedPrefKey(kind), false)
    val isPermanentlyDenied = !systemRationale && hasRequestedBefore
    return ChatPermissionRationaleState(
        kind = kind,
        isPermanentlyDenied = isPermanentlyDenied,
        customReason = customReason,
    )
}

fun openChatAppSettings(context: Context) {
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
fun ChatPermissionRationaleDialog(
    state: ChatPermissionRationaleState,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetryPermission: (() -> Unit)? = null,
    onManualFallback: (() -> Unit)? = null,
) {
    val copy = resolvePermissionRationaleCopy(state)
    val showRetryPrimary = !state.isPermanentlyDenied && onRetryPermission != null

    AlertDialog(
        modifier = Modifier.testTag("chat_permission_rationale_dialog"),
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
                if (showRetryPrimary || (onManualFallback != null && copy.manualActionLabel != null)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onManualFallback != null && copy.manualActionLabel != null) {
                            TextButton(onClick = onManualFallback) {
                                Text(copy.manualActionLabel)
                            }
                        }
                        if (showRetryPrimary) {
                            TextButton(onClick = onOpenSettings) {
                                Text("Open Settings")
                            }
                        }
                    }
                }
            }
        },
    )
}

private data class ChatPermissionRationaleCopy(
    val icon: ImageVector,
    val title: String,
    val message: String,
    val manualActionLabel: String? = null,
)

private fun resolvePermissionRationaleCopy(state: ChatPermissionRationaleState): ChatPermissionRationaleCopy =
    when (state.kind) {
        ChatPermissionKind.CAMERA ->
            ChatPermissionRationaleCopy(
                icon = Icons.Default.CameraAlt,
                title = "Camera Permission Required",
                message =
                    if (state.isPermanentlyDenied) {
                        "Camera access was denied. Enable Camera permission for ZopHop in App Settings to capture photos directly in chat."
                    } else {
                        "ZopHop needs camera access to take photos and send them end-to-end encrypted in this chat."
                    },
            )
        ChatPermissionKind.MICROPHONE ->
            ChatPermissionRationaleCopy(
                icon = Icons.Default.Mic,
                title = "Microphone Permission Required",
                message =
                    if (state.isPermanentlyDenied) {
                        "Microphone access was denied. Enable Microphone permission for ZopHop in App Settings to record voice messages."
                    } else {
                        "ZopHop needs microphone access to record voice messages and send them end-to-end encrypted in this chat."
                    },
            )
        ChatPermissionKind.FILES_AND_MEDIA ->
            ChatPermissionRationaleCopy(
                icon = Icons.AutoMirrored.Filled.InsertDriveFile,
                title = "Files & Storage Access Required",
                message =
                    if (state.isPermanentlyDenied) {
                        "Storage or file access was denied. Allow Files and media access for ZopHop in App Settings to attach or save files."
                    } else {
                        "ZopHop needs permission to read or save the selected file on this device so it can be shared or downloaded."
                    },
            )
        ChatPermissionKind.PHOTOS ->
            ChatPermissionRationaleCopy(
                icon = Icons.Default.PhotoLibrary,
                title = "Photos Access Required",
                message =
                    if (state.isPermanentlyDenied) {
                        "Photos access was denied. Allow Photos and media access for ZopHop in App Settings to attach or save images."
                    } else {
                        "ZopHop needs access to read or save the selected photo so it can be encrypted and shared in chat."
                    },
            )
        ChatPermissionKind.LOCATION ->
            ChatPermissionRationaleCopy(
                icon = Icons.Default.LocationOn,
                title = "Location Permission Required",
                message =
                    if (state.isPermanentlyDenied) {
                        "Location access was denied. Allow Location permission in App Settings to fetch your current GPS coordinates, or enter coordinates manually."
                    } else {
                        "ZopHop needs location access to attach your current GPS coordinates and address in this chat. You can also enter coordinates manually."
                    },
                manualActionLabel = "Enter Manually",
            )
        ChatPermissionKind.CONTACTS ->
            ChatPermissionRationaleCopy(
                icon = Icons.Default.Contacts,
                title = "Contacts Permission Required",
                message =
                    if (state.isPermanentlyDenied) {
                        "Contacts access was denied. Allow Contacts permission in App Settings to pick a saved contact, or enter details manually."
                    } else {
                        "ZopHop needs contacts access to read a saved contact's name, phone numbers, email, and organization. You can also enter details manually."
                    },
                manualActionLabel = "Enter Manually",
            )
    }
