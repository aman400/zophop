package dev.zophop.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Router
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.AppTimeFormat
import dev.zophop.data.AppSettings
import kotlinx.coroutines.launch

private enum class DesktopSettingsGroup(
    val title: String,
    val subtitle: String,
    val requiresSharedSettings: Boolean = false,
) {
    DEVICE_COMPANION(
        title = "Device & Companion",
        subtitle = "Operating mode, linked phone, pairing & P2P identity",
    ),
    APPEARANCE_DISPLAY(
        title = "Appearance & Display",
        subtitle = "Theme mode, color palette & 12h/24h time format",
    ),
    CHATS_NOTIFICATIONS(
        title = "Chats & Notifications",
        subtitle = "Smart actions, Enter key, alerts & audio/video devices",
    ),
    NETWORK_RELAY(
        title = "Network & Relay",
        subtitle = "WSS relay fallback, mDNS & STUN/TURN call traversal",
        requiresSharedSettings = true,
    ),
    BACKUP_DATA(
        title = "Backup & Data",
        subtitle = "Cloud & Chat Backup (ZopHop Server + S3)",
        requiresSharedSettings = true,
    ),
    STORAGE_ABOUT(
        title = "Storage & About",
        subtitle = "Media cache, app version & updates",
    ),
}

@Composable
private fun DesktopSettingsNavigationCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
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
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopSettingsPane(
    container: DesktopAppContainer,
    themeMode: AppThemeMode,
    themePalette: AppThemePalette,
    timeFormat: AppTimeFormat,
    canViewSharedSettings: Boolean = true,
    onOpenCredentials: (() -> Unit)? = null,
    onOpenPairDialog: () -> Unit,
    onReplaceCompanion: (String) -> Unit,
    onOpenProfileDialog: () -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onThemePaletteChange: (AppThemePalette) -> Unit,
    onTimeFormatChange: (AppTimeFormat) -> Unit,
) {
    val identity by container.localIdentity.collectAsState()
    var activeGroup by remember { mutableStateOf<DesktopSettingsGroup?>(null) }

    LaunchedEffect(canViewSharedSettings, activeGroup) {
        if (!canViewSharedSettings && activeGroup?.requiresSharedSettings == true) {
            activeGroup = null
        }
    }

    AnimatedContent(
        targetState = activeGroup,
        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(110)) },
        modifier = Modifier.fillMaxSize(),
    ) { group ->
        if (group == null) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 780.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "Settings",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(2.dp))

                    DesktopMyProfileSettingsCard(
                        localIdentity = identity,
                        onClick = onOpenProfileDialog,
                    )

                    DesktopSettingsNavigationCard(
                        icon = Icons.Default.Devices,
                        title = DesktopSettingsGroup.DEVICE_COMPANION.title,
                        subtitle = DesktopSettingsGroup.DEVICE_COMPANION.subtitle,
                        onClick = { activeGroup = DesktopSettingsGroup.DEVICE_COMPANION },
                    )
                    DesktopSettingsNavigationCard(
                        icon = Icons.Default.Palette,
                        title = DesktopSettingsGroup.APPEARANCE_DISPLAY.title,
                        subtitle = DesktopSettingsGroup.APPEARANCE_DISPLAY.subtitle,
                        onClick = { activeGroup = DesktopSettingsGroup.APPEARANCE_DISPLAY },
                    )
                    DesktopSettingsNavigationCard(
                        icon = Icons.AutoMirrored.Filled.Chat,
                        title = DesktopSettingsGroup.CHATS_NOTIFICATIONS.title,
                        subtitle = DesktopSettingsGroup.CHATS_NOTIFICATIONS.subtitle,
                        onClick = { activeGroup = DesktopSettingsGroup.CHATS_NOTIFICATIONS },
                    )

                    if (canViewSharedSettings) {
                        DesktopSettingsNavigationCard(
                            icon = Icons.Default.Router,
                            title = DesktopSettingsGroup.NETWORK_RELAY.title,
                            subtitle = DesktopSettingsGroup.NETWORK_RELAY.subtitle,
                            onClick = { activeGroup = DesktopSettingsGroup.NETWORK_RELAY },
                        )
                        DesktopSettingsNavigationCard(
                            icon = Icons.Default.CloudUpload,
                            title = DesktopSettingsGroup.BACKUP_DATA.title,
                            subtitle = DesktopSettingsGroup.BACKUP_DATA.subtitle,
                            onClick = { activeGroup = DesktopSettingsGroup.BACKUP_DATA },
                        )
                    }

                    DesktopSettingsNavigationCard(
                        icon = Icons.Default.Info,
                        title = DesktopSettingsGroup.STORAGE_ABOUT.title,
                        subtitle = DesktopSettingsGroup.STORAGE_ABOUT.subtitle,
                        onClick = { activeGroup = DesktopSettingsGroup.STORAGE_ABOUT },
                    )

                    if (!canViewSharedSettings) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "Shared phone settings hidden",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        "Network & Relay and Backup & Data are hidden by your linked phone's permissions. Local desktop settings, pairing, switching to Independent mode, and app updates remain available.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(onClick = { activeGroup = null }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Settings",
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = group.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = group.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().widthIn(max = 780.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        when (group) {
                            DesktopSettingsGroup.DEVICE_COMPANION -> {
                                DesktopCompanionModeCard(
                                    container = container,
                                    onOpenPairDialog = onOpenPairDialog,
                                    onReplaceCompanion = onReplaceCompanion,
                                )
                                DesktopP2pIdentityCard(
                                    container = container,
                                    onOpenPairDialog = onOpenPairDialog,
                                )
                            }
                            DesktopSettingsGroup.APPEARANCE_DISPLAY -> {
                                DesktopAppearanceSettingsCard(
                                    themeMode = themeMode,
                                    themePalette = themePalette,
                                    timeFormat = timeFormat,
                                    onThemeModeChange = onThemeModeChange,
                                    onThemePaletteChange = onThemePaletteChange,
                                    onTimeFormatChange = onTimeFormatChange,
                                )
                            }
                            DesktopSettingsGroup.CHATS_NOTIFICATIONS -> {
                                DesktopNotificationsSettingsCard(container = container)
                                DesktopChatPreferencesCard(container)
                                DesktopAudioVideoDevicesCard(container)
                            }
                            DesktopSettingsGroup.NETWORK_RELAY -> {
                                if (canViewSharedSettings) {
                                    DesktopNetworkAndRelaySettingsCard(
                                        container = container,
                                        onOpenCredentials = onOpenCredentials,
                                    )
                                }
                            }
                            DesktopSettingsGroup.BACKUP_DATA -> {
                                if (canViewSharedSettings) {
                                    DesktopCloudBackupCard(
                                        container = container,
                                        onOpenCredentials = onOpenCredentials,
                                    )
                                }
                            }
                            DesktopSettingsGroup.STORAGE_ABOUT -> {
                                DesktopStorageAndCacheCard(container)
                                DesktopAboutCard(container)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopAppearanceSettingsCard(
    themeMode: AppThemeMode,
    themePalette: AppThemePalette,
    timeFormat: AppTimeFormat,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onThemePaletteChange: (AppThemePalette) -> Unit,
    onTimeFormatChange: (AppTimeFormat) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }
            Text("Color Palette", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppThemePalette.availablePalettes().forEach { palette ->
                    val selected = themePalette == palette
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color =
                            if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        modifier =
                            Modifier
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color =
                                        if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                    shape = RoundedCornerShape(12.dp),
                                ).clickable { onThemePaletteChange(palette) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(palette.previewPrimary),
                            )
                            Box(
                                modifier =
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(palette.previewSecondary),
                            )
                            Text(palette.displayName, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Text("Time Format", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTimeFormat.entries.forEach { fmt ->
                    FilterChip(
                        selected = timeFormat == fmt,
                        onClick = { onTimeFormatChange(fmt) },
                        label = { Text(fmt.label) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopP2pIdentityCard(
    container: DesktopAppContainer,
    onOpenPairDialog: () -> Unit,
) {
    val identity by container.localIdentity.collectAsState()
    val port by container.serverPort.collectAsState()
    var serverEnabled by remember { mutableStateOf(container.settingsRepository.getSettings().p2pServerEnabled) }
    val scope = rememberCoroutineScope()

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("P2P Identity & Security", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Device Name: ${identity?.deviceName ?: "Loading..."}")
            Text("Peer ID: ${identity?.peerId ?: "Loading..."}", fontFamily = FontFamily.Monospace)
            Text(
                "Cert PIN (SHA-256): ${identity?.pinSha256 ?: "Loading..."}",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Listening Port: ${if (port > 0) port else "Stopped"}")
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Enable Inbound P2P mTLS Server")
                Switch(
                    checked = serverEnabled,
                    onCheckedChange = { enabled ->
                        serverEnabled = enabled
                        val current = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(current.copy(p2pServerEnabled = enabled))
                        scope.launch {
                            if (enabled) {
                                container.start()
                            } else {
                                container.p2pServer.stop()
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            var showRotateConfirm by remember { mutableStateOf(false) }
            var rotateStatus by remember { mutableStateOf<String?>(null) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenPairDialog) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Pair New Device (QR / URI)")
                }
                OutlinedButton(onClick = { showRotateConfirm = true }) {
                    Text("Rotate TLS Certificate")
                }
            }
            rotateStatus?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (showRotateConfirm) {
                AlertDialog(
                    onDismissRequest = { showRotateConfirm = false },
                    title = { Text("Rotate Device TLS Certificate?") },
                    text = {
                        Text("Generates a new TLS certificate and increments key version. Already-paired devices will need to trust the rotated certificate.")
                    },
                    confirmButton = {
                        Button(onClick = {
                            showRotateConfirm = false
                            scope.launch {
                                val rotated =
                                    dev.zophop.plugin.p2p.P2pIdentityStore
                                        .rotateLocalIdentityCert(container.credentialRepository)
                                container.p2pServer.stop()
                                if (serverEnabled) container.start()
                                rotateStatus = "Rotated TLS cert to v${rotated.keyVersion}."
                            }
                        }) {
                            Text("Rotate")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showRotateConfirm = false }) { Text("Cancel") }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopAudioVideoDevicesCard(container: DesktopAppContainer) {
    var cameras by remember { mutableStateOf(emptyList<String>()) }
    var mics by remember { mutableStateOf(emptyList<String>()) }
    var speakers by remember { mutableStateOf(emptyList<String>()) }
    var selectedCamera by remember { mutableStateOf(container.callMediaEngine.getPreferredVideoDeviceName()) }
    val initialSettings = remember { container.settingsRepository.getSettings() }
    var selectedVideoQuality by remember {
        mutableStateOf(
            dev.zophop.feature.calls.domain.CallVideoQualityPreset
                .fromKey(initialSettings.p2pCallVideoQuality),
        )
    }
    var selectedAudioQuality by remember {
        mutableStateOf(
            dev.zophop.feature.calls.domain.CallAudioQualityPreset
                .fromKey(initialSettings.p2pCallAudioQuality),
        )
    }

    fun refreshDevices() {
        cameras = container.callMediaEngine.listVideoCaptureDevices()
        mics = container.callMediaEngine.listAudioCaptureDevices()
        speakers = container.callMediaEngine.listAudioRenderDevices()
    }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { refreshDevices() }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Call Audio & Video Devices", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { refreshDevices() }) {
                    Text("Refresh")
                }
            }
            Text(
                "Camera (${cameras.size})",
                style = MaterialTheme.typography.labelLarge,
            )
            if (cameras.isEmpty()) {
                Text(
                    "No cameras detected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = selectedCamera == null,
                        onClick = {
                            selectedCamera = null
                            container.callMediaEngine.setPreferredVideoDeviceName(null)
                        },
                        label = { Text("System Default") },
                    )
                    cameras.forEach { cam ->
                        FilterChip(
                            selected = selectedCamera.equals(cam, ignoreCase = true),
                            onClick = {
                                selectedCamera = cam
                                container.callMediaEngine.setPreferredVideoDeviceName(cam)
                            },
                            label = { Text(cam) },
                        )
                    }
                }
            }
            Text(
                "Microphones: ${mics.joinToString().ifBlank { "System Default" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Speakers: ${speakers.joinToString().ifBlank { "System Default" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            Text("Call Quality & Data Usage", style = MaterialTheme.typography.labelLarge)
            Text(
                "Video: ${selectedVideoQuality.dataUsageSummary} • Audio: ${selectedAudioQuality.dataUsageSummary} (per direction)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                dev.zophop.feature.calls.domain.CallVideoQualityPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedVideoQuality == preset,
                        onClick = {
                            selectedVideoQuality = preset
                            val cur = container.settingsRepository.getSettings()
                            container.settingsRepository.saveSettings(cur.copy(p2pCallVideoQuality = preset.key))
                        },
                        label = { Text(preset.label) },
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                dev.zophop.feature.calls.domain.CallAudioQualityPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedAudioQuality == preset,
                        onClick = {
                            selectedAudioQuality = preset
                            val cur = container.settingsRepository.getSettings()
                            container.settingsRepository.saveSettings(cur.copy(p2pCallAudioQuality = preset.key))
                        },
                        label = { Text(preset.label) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopStorageAndCacheCard(container: DesktopAppContainer) {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<DesktopStorageSnapshot?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showFileManager by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    fun recomputeSizes() {
        scope.launch {
            snapshot = loadDesktopStorageSnapshot(container)
        }
    }

    LaunchedEffect(container.activeStorageDir) {
        snapshot = loadDesktopStorageSnapshot(container)
    }

    val cur = snapshot
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Storage & Files", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (cur == null) {
                Text(
                    "Calculating storage usage…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "${formatDesktopByteSize(cur.totalUsedBytes)} total • ${cur.mediaCount} file(s)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "Sent: ${cur.sentCount} (${formatDesktopByteSize(cur.sentBytes)}) • " +
                        "Received: ${cur.receivedCount} (${formatDesktopByteSize(cur.receivedBytes)}) • " +
                        "Profile photos: ${formatDesktopByteSize(cur.profileBytes)} • " +
                        "Temp cache: ${formatDesktopByteSize(cur.tempCacheBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (cur.orphanCount > 0) {
                    Text(
                        "${cur.orphanCount} orphaned file(s) (${formatDesktopByteSize(cur.orphanBytes)}) ready to clean up",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            statusNotice?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { showFileManager = true },
                    enabled = cur != null,
                ) {
                    Text("Manage Files")
                }
                OutlinedButton(
                    enabled = cur != null && cur.tempCacheBytes > 0L,
                    onClick = {
                        scope.launch {
                            val freed =
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    cleanupDesktopTempCache(container)
                                }
                            recomputeSizes()
                            statusNotice = "Temp cache cleared (${formatDesktopByteSize(freed)})."
                        }
                    },
                ) {
                    Text("Clean Cache")
                }
                OutlinedButton(
                    onClick = { showClearConfirm = true },
                    enabled = (cur?.mediaBytes ?: 0L) > 0L,
                ) {
                    Text("Clear All Media")
                }
            }
        }
    }

    if (showFileManager) {
        DesktopStorageManagerDialog(
            container = container,
            onDismiss = { showFileManager = false },
            onChanged = ::recomputeSizes,
        )
    }

    if (showClearConfirm) {
        AutomationDeleteConfirmDialog(
            title = "Clear Media Cache?",
            message = "Delete all locally cached photos, videos, audio notes, and files? Messages will remain intact.",
            onConfirm = {
                showClearConfirm = false
                scope.launch {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        container.mediaDir.listFiles()?.forEach { it.deleteRecursively() }
                    }
                    recomputeSizes()
                    statusNotice = "Media cache cleared."
                }
            },
            onDismiss = { showClearConfirm = false },
        )
    }
}

@Composable
private fun DesktopAboutCard(container: DesktopAppContainer) {
    val companionState by container.companionClient.state.collectAsState()
    val scope = rememberCoroutineScope()
    val osInfo = "${System.getProperty("os.name").orEmpty()} (${System.getProperty("os.arch").orEmpty()})"
    val currentVersion = remember { DesktopAppUpdater.currentVersion() }

    var checking by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var availableRelease by remember { mutableStateOf<DesktopReleaseInfo?>(null) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("About ZopHop Desktop", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Version v$currentVersion • $osInfo",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Open-source P2P messaging, calling & companion app",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Mode: ${if (companionState.operatingMode == AppSettings.DESKTOP_MODE_COMPANION) "Companion" else "Independent"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            statusText?.let { msg ->
                Text(
                    msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !checking,
                    onClick = {
                        checking = true
                        statusText = null
                        statusIsError = false
                        scope.launch {
                            val res = DesktopAppUpdater.checkForUpdate(currentVersion = currentVersion)
                            checking = false
                            res
                                .onSuccess { result ->
                                    when (result) {
                                        is DesktopUpdateCheckResult.UpToDate -> {
                                            statusIsError = false
                                            statusText = "You're up to date (v${result.currentVersion})."
                                        }
                                        is DesktopUpdateCheckResult.UpdateAvailable -> {
                                            statusIsError = false
                                            statusText = "Update available: v${result.latestRelease.versionName}"
                                            availableRelease = result.latestRelease
                                        }
                                    }
                                }.onFailure { err ->
                                    statusIsError = true
                                    statusText = err.message ?: "Failed to check for updates"
                                }
                        }
                    },
                ) {
                    Text(if (checking) "Checking..." else "Check for Updates")
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            java.awt.Desktop.getDesktop().browse(java.net.URI(DesktopAppUpdater.RELEASES_PAGE_URL))
                        }
                    },
                ) {
                    Text("Releases Page")
                }
            }
        }
    }

    availableRelease?.let { release ->
        val sizeSuffix =
            if (release.installerSizeBytes > 0L) {
                " (${formatDesktopByteSize(release.installerSizeBytes)})"
            } else {
                ""
            }
        AlertDialog(
            onDismissRequest = { availableRelease = null },
            title = { Text("Update Available: v${release.versionName}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "You are currently running v$currentVersion.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (release.installerFileName != null) {
                        Text(
                            "Installer: ${release.installerFileName}$sizeSuffix",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (release.releaseNotes.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                        ) {
                            Text(
                                release.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.verticalScroll(rememberScrollState()).padding(10.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetUrl = release.installerDownloadUrl ?: release.htmlUrl
                        runCatching {
                            java.awt.Desktop.getDesktop().browse(java.net.URI(targetUrl))
                        }
                        availableRelease = null
                    },
                ) {
                    Text(if (release.installerDownloadUrl != null) "Download Installer" else "Open Release")
                }
            },
            dismissButton = {
                TextButton(onClick = { availableRelease = null }) {
                    Text("Later")
                }
            },
        )
    }
}

internal fun directorySizeBytes(dir: java.io.File): Long {
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

internal fun formatDesktopByteSize(bytes: Long): String =
    when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
        bytes < 1024L * 1024L * 1024L -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
        else -> "${"%.2f".format(bytes / (1024.0 * 1024.0 * 1024.0))} GB"
    }
