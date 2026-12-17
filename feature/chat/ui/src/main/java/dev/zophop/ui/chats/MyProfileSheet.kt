package dev.zophop.ui.chats

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Panorama
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.feature.chat.domain.ChatsViewModel
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.ui.chats.detail.computeDetailInitials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MyProfileSettingsCard(
    localIdentity: P2pIdentity?,
    isSharingLiveLocation: Boolean = false,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val avatarUri = localIdentity?.avatarUri.orEmpty()
    val displayName = localIdentity?.deviceName?.ifBlank { null } ?: P2pIdentityStore.defaultLocalDeviceName()
    val initialAvatarBitmap =
        remember(avatarUri, displayName) {
            PeerProfileImageStore
                .getCachedBitmapForPeer(
                    pathOrUri = avatarUri,
                    peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                    name = displayName,
                    maxDimPx = 160,
                )?.asImageBitmap()
        }
    val avatarBitmap by produceState<ImageBitmap?>(initialValue = initialAvatarBitmap, avatarUri) {
        value =
            if (avatarUri.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    PeerProfileImageStore.loadBitmap(context, avatarUri, maxDimPx = 160)?.asImageBitmap()
                }
            } else {
                null
            }
    }

    OutlinedCard(
        onClick = onClick,
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("chat_settings_my_profile_card"),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.size(44.dp)) {
                Box(
                    modifier =
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = avatarBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "My Profile Photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = computeDetailInitials(displayName),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                if (isSharingLiveLocation) {
                    Box(
                        modifier =
                            Modifier
                                .size(16.dp)
                                .align(Alignment.TopEnd)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(1.5.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .testTag("my_profile_card_location_badge"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = "Sharing live location",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(10.dp),
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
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
                            val uname = localIdentity?.username.orEmpty()
                            if (uname.isNotBlank()) {
                                append("@$uname • ")
                            }
                            append("Set your profile photo, name & username visible to paired peers")
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun MyProfileSheet(
    chatsViewModel: ChatsViewModel,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) {
        chatsViewModel.ensureLocalIdentity()
    }
    val localIdentity by chatsViewModel.localIdentity.collectAsState()
    val liveLocationSessions by chatsViewModel.liveLocationSessions.collectAsState()
    val peerLocationPolicies by chatsViewModel.peerLocationPolicies.collectAsState()
    val isSharingLiveLocation =
        remember(liveLocationSessions, peerLocationPolicies) {
            liveLocationSessions.values.any { it.isOutgoing && it.isEffectivelyActive() } ||
                peerLocationPolicies.values.any { it.isActiveNow() }
        }
    val context = LocalContext.current
    val sheetScope = rememberCoroutineScope()

    var pendingCropRequest by remember { mutableStateOf<Pair<Uri, Boolean>?>(null) }
    var isSavingCrop by remember { mutableStateOf(false) }

    val avatarPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                pendingCropRequest = uri to false
            }
        }

    val coverPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                pendingCropRequest = uri to true
            }
        }

    val activeCrop = pendingCropRequest
    if (activeCrop != null) {
        val (sourceUri, isCover) = activeCrop
        ProfileImageCropDialog(
            sourceUri = sourceUri,
            isCover = isCover,
            isSaving = isSavingCrop,
            onDismiss = {
                if (!isSavingCrop) {
                    pendingCropRequest = null
                }
            },
            onConfirm = { normalizedCropRect ->
                isSavingCrop = true
                sheetScope.launch {
                    val path =
                        withContext(Dispatchers.IO) {
                            PeerProfileImageStore.saveSelfImage(
                                context = context,
                                sourceUri = sourceUri,
                                isCover = isCover,
                                normalizedCropRect = normalizedCropRect,
                            )
                        }
                    isSavingCrop = false
                    pendingCropRequest = null
                    if (path.isNotBlank()) {
                        if (isCover) {
                            chatsViewModel.updateMyProfile(coverUri = path)
                            Toast.makeText(context, "Cover image updated & syncing to peers", Toast.LENGTH_SHORT).show()
                        } else {
                            chatsViewModel.updateMyProfile(avatarUri = path)
                            Toast.makeText(context, "Profile photo updated & syncing to peers", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Toast.makeText(context, "Could not process selected image", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    MyProfileSheetContent(
        localIdentity = localIdentity,
        isSharingLiveLocation = isSharingLiveLocation,
        onDismiss = onDismiss,
        onPickAvatar = {
            avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        onPickCover = {
            coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        onUpdateProfileInfo = { newName, newUsername ->
            chatsViewModel.updateMyProfile(deviceName = newName, username = newUsername)
            Toast.makeText(context, "Profile updated & syncing to peers", Toast.LENGTH_SHORT).show()
        },
        validateUsername = { raw -> chatsViewModel.validateUsernameAvailable(raw) },
        onRemovePhotos = {
            chatsViewModel.updateMyProfile(avatarUri = "", coverUri = "")
            Toast.makeText(context, "Profile photos removed & syncing to peers", Toast.LENGTH_SHORT).show()
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MyProfileSheetContent(
    localIdentity: P2pIdentity?,
    isSharingLiveLocation: Boolean = false,
    onDismiss: () -> Unit,
    onPickAvatar: () -> Unit,
    onPickCover: () -> Unit,
    onUpdateProfileInfo: (name: String, username: String) -> Unit,
    validateUsername: (String) -> String? = { raw ->
        if (P2pIdentityStore.isValidUsername(raw)) {
            null
        } else {
            "3–24 chars: lowercase letters, digits, underscores; must start with a letter"
        }
    },
    onRemovePhotos: () -> Unit,
) {
    val context = LocalContext.current
    val avatarUri = localIdentity?.avatarUri.orEmpty()
    val coverUri = localIdentity?.coverUri.orEmpty()
    val displayName = localIdentity?.deviceName?.ifBlank { null } ?: P2pIdentityStore.defaultLocalDeviceName()
    val username = localIdentity?.username.orEmpty()
    var showEditNameDialog by remember { mutableStateOf(false) }
    var showEditUsernameDialog by remember { mutableStateOf(false) }

    val initialAvatarBitmap =
        remember(avatarUri, displayName) {
            PeerProfileImageStore
                .getCachedBitmapForPeer(
                    pathOrUri = avatarUri,
                    peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                    name = displayName,
                    maxDimPx = 256,
                )?.asImageBitmap()
        }
    val avatarBitmap by produceState<ImageBitmap?>(initialValue = initialAvatarBitmap, avatarUri) {
        value =
            if (avatarUri.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    PeerProfileImageStore.loadBitmap(context, avatarUri, maxDimPx = 256)?.asImageBitmap()
                }
            } else {
                null
            }
    }
    val initialCoverBitmap =
        remember(coverUri, displayName) {
            PeerProfileImageStore
                .getCachedBitmapForPeer(
                    pathOrUri = coverUri,
                    peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                    name = displayName,
                    isCover = true,
                    maxDimPx = 720,
                )?.asImageBitmap()
        }
    val coverBitmap by produceState<ImageBitmap?>(initialValue = initialCoverBitmap, coverUri) {
        value =
            if (coverUri.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    PeerProfileImageStore.loadBitmap(context, coverUri, maxDimPx = 720)?.asImageBitmap()
                }
            } else {
                null
            }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Scaffold(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag("full_screen_my_profile"),
            topBar = {
                TopAppBar(
                    modifier = Modifier.statusBarsPadding(),
                    title = {
                        Text(
                            text = "My Profile",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    },
                )
            },
        ) { innerPadding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .animateContentSize()
                        .padding(bottom = 32.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(PeerProfileImageStore.COVER_ASPECT_RATIO)
                            .heightIn(max = 220.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                ) {
                    val currentCover = coverBitmap
                    if (currentCover != null) {
                        Image(
                            bitmap = currentCover,
                            contentDescription = "My Cover Image",
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.Center,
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
                        onClick = onPickCover,
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                                .testTag("my_profile_cover_camera_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = "Change Cover",
                            tint = Color.White,
                        )
                    }
                }

                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .offset(y = (-44).dp)
                                .size(96.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(96.dp)
                                    .clip(CircleShape)
                                    .border(3.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .clickable(onClick = onPickAvatar)
                                    .testTag("my_profile_avatar_btn"),
                            contentAlignment = Alignment.Center,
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
                                Text(
                                    text = computeDetailInitials(displayName),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit Profile Picture",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        if (isSharingLiveLocation) {
                            Box(
                                modifier =
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surface)
                                        .padding(2.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .testTag("my_profile_avatar_location_badge"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = "Sharing live location",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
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
                            modifier = Modifier.testTag("my_profile_username_text"),
                        )
                    }

                    if (!localIdentity?.peerId.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Peer ID: ${localIdentity.peerId.take(12)}…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onPickAvatar,
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .testTag("my_profile_photo_btn"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Profile Photo")
                        }

                        OutlinedButton(
                            onClick = onPickCover,
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .testTag("my_profile_cover_btn"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Default.Panorama, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Cover Photo")
                        }
                    }

                    if (avatarUri.isNotBlank() || coverUri.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = onRemovePhotos,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("my_profile_remove_photos_btn"),
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Remove My Photos")
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedCard(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("my_profile_identity_card"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            MyProfileSettingRow(
                                icon = Icons.Default.Person,
                                title = "Display Name",
                                subtitle = displayName,
                                onClick = { showEditNameDialog = true },
                                modifier = Modifier.testTag("my_profile_edit_name_row"),
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                            MyProfileSettingRow(
                                icon = Icons.Default.AlternateEmail,
                                title = "Username",
                                subtitle = if (username.isNotBlank()) "@$username" else "Set a unique @username for mentions",
                                onClick = { showEditUsernameDialog = true },
                                modifier = Modifier.testTag("my_profile_edit_username_row"),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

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
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Your profile photo, cover image, display name, and @username are automatically shared with your paired peers over encrypted P2P.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditNameDialog) {
        var nameInput by remember(displayName) { mutableStateOf(displayName) }
        val trimmedName = nameInput.trim()
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            title = { Text("Display Name") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(40) },
                    label = { Text("Visible to paired peers") },
                    singleLine = true,
                    supportingText = { Text("${nameInput.length}/40") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (trimmedName.isNotBlank()) {
                            onUpdateProfileInfo(trimmedName, username)
                            showEditNameDialog = false
                        }
                    },
                    enabled = trimmedName.isNotBlank(),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditNameDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showEditUsernameDialog) {
        var usernameInput by remember(username) { mutableStateOf(username) }
        val normalizedUsername = P2pIdentityStore.normalizeUsername(usernameInput)
        val usernameError = validateUsername(normalizedUsername)
        AlertDialog(
            onDismissRequest = { showEditUsernameDialog = false },
            title = { Text("Username") },
            text = {
                OutlinedTextField(
                    value = usernameInput,
                    onValueChange = { raw ->
                        usernameInput = P2pIdentityStore.normalizeUsername(raw).take(24)
                    },
                    label = { Text("Unique handle") },
                    prefix = { Text("@") },
                    singleLine = true,
                    isError = usernameError != null,
                    supportingText = {
                        Text(
                            text = usernameError ?: "Used for @mentions (3–24 chars: a-z, 0-9, _)",
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (usernameError == null) {
                            onUpdateProfileInfo(displayName, normalizedUsername)
                            showEditUsernameDialog = false
                        }
                    },
                    enabled = usernameError == null,
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditUsernameDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun MyProfileSettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Edit $title",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
