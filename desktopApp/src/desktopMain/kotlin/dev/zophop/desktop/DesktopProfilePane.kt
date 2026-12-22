package dev.zophop.desktop

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Panorama
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

private const val ADAPTIVE_ICON_SAFE_ZONE_RATIO = 72f / 108f
private const val STATUS_DISMISS_MS = 2500L
private const val MAX_DISPLAY_NAME_LENGTH = 40
private const val MAX_USERNAME_LENGTH = 24
private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")

@Composable
fun DesktopMyProfileSettingsCard(
    localIdentity: P2pIdentity?,
    onClick: () -> Unit,
) {
    val avatarUri = localIdentity?.avatarUri.orEmpty()
    val displayName = localIdentity?.deviceName?.ifBlank { null } ?: P2pIdentityStore.defaultLocalDeviceName()
    val username = localIdentity?.username.orEmpty()

    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PeerAvatar(name = displayName, sizeDp = 46, avatarUri = avatarUri)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "My Profile ($displayName)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text =
                        buildString {
                            if (username.isNotBlank()) append("@$username • ")
                            append("Set your profile photo, cover image, name & username visible to paired peers")
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Open Profile",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun DesktopProfileDialog(
    container: DesktopAppContainer,
    onDismiss: () -> Unit,
) {
    val localIdentity by container.localIdentity.collectAsState()
    val credentials by container.credentialRepository.getAllCredentialsFlow().collectAsState(emptyList())
    val syncedCompanionPeers by container.companionClient.syncedPeers.collectAsState()
    val companionState by container.companionClient.state.collectAsState()
    val peers =
        remember(credentials, syncedCompanionPeers, companionState.operatingMode, companionState.primaryPeerId) {
            val localPeers = parsePeers(credentials)
            if (companionState.operatingMode == dev.zophop.data.AppSettings.DESKTOP_MODE_COMPANION) {
                val combined = LinkedHashMap<String, dev.zophop.plugin.p2p.P2pPeerConfig>()
                syncedCompanionPeers.forEach { sp ->
                    combined[sp.peerId] =
                        dev.zophop.plugin.p2p.P2pPeerConfig(
                            peerId = sp.peerId,
                            name = sp.name.ifBlank { sp.deviceName },
                            deviceName = sp.deviceName,
                            username = sp.username,
                            primaryEndpoint = sp.primaryEndpoint,
                            fallbackEndpoint = sp.fallbackEndpoint,
                            lastSeenAt = sp.lastSeenAt,
                        )
                }
                localPeers
                    .filter { !it.peerId.equals(companionState.primaryPeerId, ignoreCase = true) }
                    .forEach { combined.putIfAbsent(it.peerId, it) }
                combined.values.toList()
            } else {
                localPeers
            }
        }
    val scope = rememberCoroutineScope()

    val avatarUri = localIdentity?.avatarUri.orEmpty()
    val coverUri = localIdentity?.coverUri.orEmpty()
    val displayName = localIdentity?.deviceName?.ifBlank { null } ?: P2pIdentityStore.defaultLocalDeviceName()
    val username = localIdentity?.username.orEmpty()

    var pendingCrop by remember { mutableStateOf<Pair<File, Boolean>?>(null) }
    var isSavingCrop by remember { mutableStateOf(false) }
    var showEditNameDialog by remember { mutableStateOf(false) }
    var showEditUsernameDialog by remember { mutableStateOf(false) }
    var showRemovePhotosConfirm by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(statusNotice) {
        if (statusNotice != null) {
            delay(STATUS_DISMISS_MS.milliseconds)
            statusNotice = null
        }
    }

    val imageVersion by DesktopProfileImageStore.imageVersion.collectAsState()
    val coverBitmap by
        produceState<ImageBitmap?>(initialValue = null, key1 = coverUri, key2 = imageVersion) {
            value =
                if (coverUri.isNotBlank()) {
                    withContext(Dispatchers.IO) { DesktopProfileImageStore.loadBitmap(coverUri) }
                } else {
                    null
                }
        }

    val activeCrop = pendingCrop
    if (activeCrop != null) {
        val (sourceFile, isCover) = activeCrop
        DesktopProfileImageCropDialog(
            sourceFile = sourceFile,
            isCover = isCover,
            isSaving = isSavingCrop,
            onDismiss = { if (!isSavingCrop) pendingCrop = null },
            onConfirm = { cropRect ->
                isSavingCrop = true
                scope.launch {
                    val savedPath =
                        withContext(Dispatchers.IO) {
                            DesktopProfileImageStore.saveSelfImage(
                                profileDir = container.profileDir,
                                sourceFile = sourceFile,
                                isCover = isCover,
                                cropRect = cropRect,
                            )
                        }
                    isSavingCrop = false
                    pendingCrop = null
                    if (savedPath.isNotBlank()) {
                        if (isCover) {
                            container.updateLocalProfile(coverUri = savedPath)
                            statusNotice = "Cover image updated & syncing to peers"
                        } else {
                            container.updateLocalProfile(avatarUri = savedPath)
                            statusNotice = "Profile photo updated & syncing to peers"
                        }
                    } else {
                        statusNotice = "Could not process selected image"
                    }
                }
            },
        )
        return
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            shadowElevation = 12.dp,
            modifier = Modifier.widthIn(min = 520.dp, max = 640.dp).heightIn(max = 740.dp).padding(24.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("My Profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .animateContentSize()
                            .padding(bottom = 24.dp),
                ) {
                    // 16:9 Cover Image Banner
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(DesktopProfileImageStore.COVER_ASPECT_RATIO)
                                .heightIn(max = 210.dp)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        if (coverBitmap != null) {
                            Image(
                                bitmap = coverBitmap!!,
                                contentDescription = "Cover Image",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)),
                                        ),
                                    ),
                        )
                        IconButton(
                            onClick = { pickProfileImageFile("Choose Cover Photo")?.let { pendingCrop = it to true } },
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = "Change Cover", tint = Color.White)
                        }
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Overlapping 96.dp Avatar with Edit badge
                        Box(modifier = Modifier.offset(y = (-44).dp).size(96.dp)) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(96.dp)
                                        .clip(CircleShape)
                                        .border(3.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                        .clickable {
                                            pickProfileImageFile("Choose Profile Photo")?.let { pendingCrop = it to false }
                                        },
                            ) {
                                PeerAvatar(name = displayName, sizeDp = 96, avatarUri = avatarUri)
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .clickable {
                                            pickProfileImageFile("Choose Profile Photo")?.let { pendingCrop = it to false }
                                        },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = "Edit Profile Picture",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (username.isNotBlank()) {
                            Text(
                                text = "@$username",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (!localIdentity?.peerId.isNullOrBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Peer ID: ${localIdentity?.peerId?.take(12)}…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        statusNotice?.let { notice ->
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    notice,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { pickProfileImageFile("Choose Profile Photo")?.let { pendingCrop = it to false } },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Profile Photo")
                            }
                            OutlinedButton(
                                onClick = { pickProfileImageFile("Choose Cover Photo")?.let { pendingCrop = it to true } },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Default.Panorama, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Cover Photo")
                            }
                        }

                        if (avatarUri.isNotBlank() || coverUri.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            TextButton(
                                onClick = { showRemovePhotosConfirm = true },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Remove My Photos")
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        OutlinedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                ProfileSettingRow(
                                    icon = Icons.Default.Person,
                                    title = "Display Name",
                                    subtitle = displayName,
                                    onClick = { showEditNameDialog = true },
                                )
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                )
                                ProfileSettingRow(
                                    icon = Icons.Default.AlternateEmail,
                                    title = "Username",
                                    subtitle = if (username.isNotBlank()) "@$username" else "Set a unique @username for mentions",
                                    onClick = { showEditUsernameDialog = true },
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Text(
                                    "Your profile photo, cover image, display name, and @username are automatically shared with your ${peers.size} paired peer(s) over encrypted P2P.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditNameDialog) {
        var nameInput by remember(displayName) { mutableStateOf(displayName) }
        val trimmed = nameInput.trim()
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            title = { Text("Display Name") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(MAX_DISPLAY_NAME_LENGTH) },
                    label = { Text("Visible to paired peers") },
                    singleLine = true,
                    supportingText = { Text("${nameInput.length}/$MAX_DISPLAY_NAME_LENGTH") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            container.updateLocalProfile(deviceName = trimmed)
                            statusNotice = "Display name updated & syncing to peers"
                        }
                        showEditNameDialog = false
                    },
                    enabled = trimmed.isNotBlank(),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditNameDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showRemovePhotosConfirm) {
        AutomationDeleteConfirmDialog(
            title = "Remove Profile Photos?",
            message = "Are you sure you want to remove both your profile photo and cover photo? This will sync to your paired peers.",
            onConfirm = {
                showRemovePhotosConfirm = false
                scope.launch {
                    container.updateLocalProfile(avatarUri = "", coverUri = "")
                    statusNotice = "Profile photos removed & syncing to peers"
                }
            },
            onDismiss = { showRemovePhotosConfirm = false },
        )
    }

    if (showEditUsernameDialog) {
        var usernameInput by remember(username) { mutableStateOf(username) }
        val normalized = P2pIdentityStore.normalizeUsername(usernameInput)
        val validationError by
            produceState<String?>(initialValue = null, key1 = normalized, key2 = peers) {
                value =
                    if (!P2pIdentityStore.isValidUsername(normalized)) {
                        "3–24 chars: lowercase letters, digits, underscores; must start with a letter"
                    } else {
                        val conflict = peers.firstOrNull { it.username.equals(normalized, ignoreCase = true) }
                        conflict?.let { "Already used by ${it.deviceName.ifBlank { it.name }}" }
                    }
            }
        AlertDialog(
            onDismissRequest = { showEditUsernameDialog = false },
            title = { Text("Username") },
            text = {
                OutlinedTextField(
                    value = usernameInput,
                    onValueChange = { raw ->
                        usernameInput = P2pIdentityStore.normalizeUsername(raw).take(MAX_USERNAME_LENGTH)
                    },
                    label = { Text("Unique handle") },
                    prefix = { Text("@") },
                    singleLine = true,
                    isError = validationError != null,
                    supportingText = {
                        Text(validationError ?: "Used for @mentions (3–24 chars: a-z, 0-9, _)")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            container.updateLocalProfile(username = normalized)
                            statusNotice = "Username updated & syncing to peers"
                        }
                        showEditUsernameDialog = false
                    },
                    enabled = validationError == null && normalized.isNotBlank(),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditUsernameDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ProfileSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Edit $title", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun computeDesktopCropFrameSizePx(
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    isCover: Boolean,
): Pair<Float, Float> {
    if (viewportWidthPx <= 0f || viewportHeightPx <= 0f) return 1f to 1f
    return if (isCover) {
        val targetAspect = DesktopProfileImageStore.COVER_ASPECT_RATIO
        var w = viewportWidthPx * 0.86f
        var h = w / targetAspect
        val maxH = viewportHeightPx * 0.78f
        if (h > maxH) {
            h = maxH
            w = h * targetAspect
        }
        w.coerceAtLeast(1f) to h.coerceAtLeast(1f)
    } else {
        val side = (minOf(viewportWidthPx, viewportHeightPx) * 0.78f).coerceAtLeast(1f)
        side to side
    }
}

private fun computeDesktopNormalizedCropRect(
    imageWidthPx: Float,
    imageHeightPx: Float,
    cropWidthPx: Float,
    cropHeightPx: Float,
    zoom: Float,
    offsetX: Float,
    offsetY: Float,
): NormalizedCropRect {
    val safeImgW = imageWidthPx.coerceAtLeast(1f)
    val safeImgH = imageHeightPx.coerceAtLeast(1f)
    val safeCropW = cropWidthPx.coerceAtLeast(1f)
    val safeCropH = cropHeightPx.coerceAtLeast(1f)
    val baseScale = maxOf(safeCropW / safeImgW, safeCropH / safeImgH)
    val dispW = safeImgW * baseScale * zoom.coerceAtLeast(1f)
    val dispH = safeImgH * baseScale * zoom.coerceAtLeast(1f)

    val maxOffX = ((dispW - safeCropW) / 2f).coerceAtLeast(0f)
    val maxOffY = ((dispH - safeCropH) / 2f).coerceAtLeast(0f)
    val clampedX = offsetX.coerceIn(-maxOffX, maxOffX)
    val clampedY = offsetY.coerceIn(-maxOffY, maxOffY)

    val cropLeftPx = (dispW - safeCropW) / 2f - clampedX
    val cropTopPx = (dispH - safeCropH) / 2f - clampedY
    val left = (cropLeftPx / dispW).coerceIn(0f, 1f)
    val top = (cropTopPx / dispH).coerceIn(0f, 1f)
    val right = ((cropLeftPx + safeCropW) / dispW).coerceIn(left, 1f)
    val bottom = ((cropTopPx + safeCropH) / dispH).coerceIn(top, 1f)
    return NormalizedCropRect(left, top, right, bottom)
}

private sealed interface CropImageLoadState {
    data object Loading : CropImageLoadState

    data class Ready(
        val bitmap: ImageBitmap,
        val width: Int,
        val height: Int,
    ) : CropImageLoadState

    data class Failed(
        val message: String,
    ) : CropImageLoadState
}

@Composable
private fun DesktopProfileImageCropDialog(
    sourceFile: File,
    isCover: Boolean,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (NormalizedCropRect) -> Unit,
) {
    val loadState by
        produceState<CropImageLoadState>(initialValue = CropImageLoadState.Loading, key1 = sourceFile) {
            value =
                withContext(Dispatchers.IO) {
                    val buf = DesktopProfileImageStore.loadBufferedImage(sourceFile)
                    if (buf == null) {
                        val ext = sourceFile.extension.uppercase(Locale.ROOT).ifBlank { "unknown" }
                        CropImageLoadState.Failed("Unsupported or unreadable image format ($ext). Please choose a JPG, PNG, or BMP file.")
                    } else {
                        CropImageLoadState.Ready(
                            bitmap = buf.toComposeImageBitmap(),
                            width = buf.width,
                            height = buf.height,
                        )
                    }
                }
        }
    var zoom by remember(sourceFile, isCover) { mutableFloatStateOf(1f) }
    var offsetX by remember(sourceFile, isCover) { mutableFloatStateOf(0f) }
    var offsetY by remember(sourceFile, isCover) { mutableFloatStateOf(0f) }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = Color.Black,
            modifier =
                Modifier
                    .fillMaxSize()
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.Escape && event.type == KeyEventType.KeyDown && !isSaving) {
                            onDismiss()
                            true
                        } else {
                            false
                        }
                    },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss, enabled = !isSaving) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Color.White)
                    }
                    Text(
                        text = if (isCover) "Adjust Cover Photo" else "Adjust Profile Photo",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            zoom = 1f
                            offsetX = 0f
                            offsetY = 0f
                        },
                        enabled = !isSaving && (zoom != 1f || offsetX != 0f || offsetY != 0f),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset", color = Color.White)
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    val density = LocalDensity.current
                    val viewportW = with(density) { maxWidth.toPx() }
                    val viewportH = with(density) { maxHeight.toPx() }
                    val (cropW, cropH) = remember(viewportW, viewportH, isCover) { computeDesktopCropFrameSizePx(viewportW, viewportH, isCover) }

                    when (val state = loadState) {
                        CropImageLoadState.Loading ->
                            CircularProgressIndicator(color = Color.White)
                        is CropImageLoadState.Failed ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(32.dp),
                            ) {
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White,
                                )
                                Button(onClick = onDismiss) {
                                    Text("Close")
                                }
                            }
                        is CropImageLoadState.Ready -> {
                            val imageBitmap = state.bitmap
                            val imgW = state.width.toFloat().coerceAtLeast(1f)
                            val imgH = state.height.toFloat().coerceAtLeast(1f)
                            val baseScale = maxOf(cropW / imgW, cropH / imgH)
                            val baseWidthDp = with(density) { (imgW * baseScale).toDp() }
                            val baseHeightDp = with(density) { (imgH * baseScale).toDp() }

                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .pointerInput(sourceFile, cropW, cropH, zoom) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                val dispW = imgW * baseScale * zoom
                                                val dispH = imgH * baseScale * zoom
                                                val maxOffX = ((dispW - cropW) / 2f).coerceAtLeast(0f)
                                                val maxOffY = ((dispH - cropH) / 2f).coerceAtLeast(0f)
                                                offsetX = (offsetX + dragAmount.x).coerceIn(-maxOffX, maxOffX)
                                                offsetY = (offsetY + dragAmount.y).coerceIn(-maxOffY, maxOffY)
                                            }
                                        },
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    bitmap = imageBitmap,
                                    contentDescription = null,
                                    contentScale = ContentScale.FillBounds,
                                    modifier =
                                        Modifier
                                            .size(baseWidthDp, baseHeightDp)
                                            .graphicsLayer {
                                                scaleX = zoom
                                                scaleY = zoom
                                                translationX = offsetX
                                                translationY = offsetY
                                            },
                                )
                                Canvas(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
                                ) {
                                    drawRect(color = Color.Black.copy(alpha = 0.65f))
                                    val left = (size.width - cropW) / 2f
                                    val top = (size.height - cropH) / 2f
                                    if (isCover) {
                                        val cornerPx = 12.dp.toPx()
                                        drawRoundRect(
                                            color = Color.Transparent,
                                            topLeft = Offset(left, top),
                                            size = Size(cropW, cropH),
                                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                                            blendMode = BlendMode.Clear,
                                        )
                                        drawRoundRect(
                                            color = Color.White.copy(alpha = 0.9f),
                                            topLeft = Offset(left, top),
                                            size = Size(cropW, cropH),
                                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                                            style = Stroke(width = 2.dp.toPx()),
                                        )
                                    } else {
                                        val center = Offset(size.width / 2f, size.height / 2f)
                                        val radius = cropW / 2f
                                        drawCircle(color = Color.Transparent, radius = radius, center = center, blendMode = BlendMode.Clear)
                                        drawCircle(color = Color.White.copy(alpha = 0.9f), radius = radius, center = center, style = Stroke(width = 2.dp.toPx()))
                                        drawCircle(
                                            color = Color.White.copy(alpha = 0.35f),
                                            radius = radius * ADAPTIVE_ICON_SAFE_ZONE_RATIO,
                                            center = center,
                                            style = Stroke(width = 1.dp.toPx()),
                                        )
                                    }
                                }
                            }

                            // Bottom Desktop Zoom & Confirm Controls
                            Row(
                                modifier =
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .background(Color.Black.copy(alpha = 0.62f))
                                        .padding(horizontal = 24.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (isCover) "Drag to align 16:9 cover" else "Drag to center photo",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.8f),
                                )
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    IconButton(
                                        onClick = { zoom = (zoom - 0.25f).coerceIn(1f, 4f) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out", tint = Color.White)
                                    }
                                    Slider(
                                        value = zoom,
                                        onValueChange = { nextZoom ->
                                            zoom = nextZoom
                                            val dispW = imgW * baseScale * nextZoom
                                            val dispH = imgH * baseScale * nextZoom
                                            val maxOffX = ((dispW - cropW) / 2f).coerceAtLeast(0f)
                                            val maxOffY = ((dispH - cropH) / 2f).coerceAtLeast(0f)
                                            offsetX = offsetX.coerceIn(-maxOffX, maxOffX)
                                            offsetY = offsetY.coerceIn(-maxOffY, maxOffY)
                                        },
                                        valueRange = 1f..4f,
                                        modifier = Modifier.widthIn(max = 260.dp),
                                    )
                                    IconButton(
                                        onClick = { zoom = (zoom + 0.25f).coerceIn(1f, 4f) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in", tint = Color.White)
                                    }
                                }
                                Button(
                                    onClick = {
                                        val rect =
                                            computeDesktopNormalizedCropRect(
                                                imageWidthPx = imgW,
                                                imageHeightPx = imgH,
                                                cropWidthPx = cropW,
                                                cropHeightPx = cropH,
                                                zoom = zoom,
                                                offsetX = offsetX,
                                                offsetY = offsetY,
                                            )
                                        onConfirm(rect)
                                    },
                                    enabled = !isSaving,
                                ) {
                                    if (isSaving) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                    } else {
                                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("Save")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun pickProfileImageFile(title: String): File? {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.setFilenameFilter { _, name ->
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        ext in IMAGE_EXTENSIONS
    }
    dialog.isVisible = true
    val file = dialog.file ?: return null
    val dir = dialog.directory ?: return null
    return File(dir, file).takeIf { it.exists() && it.isFile }
}
