package dev.zophop.desktop.apps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.desktop.DesktopAppContainer
import dev.zophop.desktop.DesktopCompanionState
import dev.zophop.desktop.appointments.DesktopAppointmentsPane
import dev.zophop.desktop.periods.DesktopCycleTrackerPane
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.api.miniapp.MiniAppBackupPolicy
import dev.zophop.plugin.api.miniapp.MiniAppPlugin
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin
import dev.zophop.plugin.immich.DesktopImmichAssetPickerDialog
import dev.zophop.plugin.immich.ImmichClient
import dev.zophop.plugin.immich.ImmichMiniAppPlugin
import dev.zophop.plugin.periods.PeriodsMiniAppPlugin

private val STANDALONE_DESKTOP_APP_IDS =
    setOf(
        AppointmentsMiniAppPlugin.APP_ID,
        PeriodsMiniAppPlugin.APP_ID,
    )

@Composable
fun DesktopAppsPane(
    container: DesktopAppContainer,
    onOpenCredentials: (() -> Unit)? = null,
) {
    var activeMiniAppId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var registryVersion by remember { mutableIntStateOf(0) }
    var enabledByAppId by remember {
        mutableStateOf(
            MiniAppRegistry.getAllPlugins().associate { it.appId to MiniAppRegistry.isEnabled(it.appId) },
        )
    }

    val companionState by container.companionClient.state.collectAsState()
    val credentials by container.credentialRepository.getAllCredentialsFlow().collectAsState(initial = emptyList())
    val immichCredentials =
        remember(credentials) {
            credentials.filter {
                it.type.equals(CredentialType.IMMICH_AUTH, ignoreCase = true) &&
                    !it.dataMap["serverUrl"].isNullOrBlank()
            }
        }
    var selectedImmichCredId by remember(immichCredentials) {
        mutableStateOf(
            container.settingsRepository.getSettings().immichCredentialId
                .takeIf { id -> immichCredentials.any { it.id == id } }
                ?: immichCredentials.firstOrNull()?.id.orEmpty(),
        )
    }

    when (activeMiniAppId) {
        PeriodsMiniAppPlugin.APP_ID -> {
            DesktopCycleTrackerPane(
                container = container,
                onBack = { activeMiniAppId = null },
            )
            return
        }
        AppointmentsMiniAppPlugin.APP_ID -> {
            DesktopAppointmentsPane(
                container = container,
                onBack = { activeMiniAppId = null },
            )
            return
        }
    }

    val setPluginEnabled: (String, Boolean) -> Unit = { appId, enabled ->
        container.setDesktopMiniAppEnabled(appId, enabled)
        enabledByAppId = enabledByAppId + (appId to enabled)
        registryVersion++
    }

    val filteredPlugins =
        remember(searchQuery, registryVersion) {
            val query = searchQuery.trim()
            MiniAppRegistry
                .getAllPlugins()
                .filter { plugin ->
                    query.isBlank() ||
                        plugin.displayName.contains(query, ignoreCase = true) ||
                        plugin.description.contains(query, ignoreCase = true)
                }.sortedBy { it.displayName.lowercase() }
        }
    val standaloneApps =
        remember(filteredPlugins) {
            filteredPlugins.filter { it.appId in STANDALONE_DESKTOP_APP_IDS }
        }
    val extensions =
        remember(filteredPlugins) {
            filteredPlugins.filter { it.appId !in STANDALONE_DESKTOP_APP_IDS }
        }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Apps,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Apps & Extensions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Manage mini apps and extensions synced with your ZopHop workspace",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search apps...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.width(260.dp),
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (standaloneApps.isNotEmpty()) {
                item(key = "header_apps") {
                    Text(
                        text = "Apps",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(items = standaloneApps, key = { "app_${it.appId}" }) { plugin ->
                    val enabled = enabledByAppId[plugin.appId] ?: MiniAppRegistry.isEnabled(plugin.appId)
                    val hasAccess = isAppPermitted(plugin.appId, companionState)
                    val supportsToggle = !plugin.defaultEnabled
                    DesktopMiniAppCard(
                        plugin = plugin,
                        isStandalone = true,
                        isEnabled = enabled,
                        hasAccess = hasAccess,
                        onClick =
                            if (hasAccess) {
                                {
                                    if (!enabled && supportsToggle) {
                                        setPluginEnabled(plugin.appId, true)
                                    }
                                    activeMiniAppId = plugin.appId
                                }
                            } else {
                                null
                            },
                        onToggleEnabled =
                            if (supportsToggle && hasAccess) {
                                { next -> setPluginEnabled(plugin.appId, next) }
                            } else {
                                null
                            },
                    )
                }
            }

            if (extensions.isNotEmpty()) {
                item(key = "header_extensions") {
                    Text(
                        text = "Extensions",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = if (standaloneApps.isNotEmpty()) 8.dp else 0.dp),
                    )
                }
                items(items = extensions, key = { "ext_${it.appId}" }) { plugin ->
                    val enabled = enabledByAppId[plugin.appId] ?: MiniAppRegistry.isEnabled(plugin.appId)
                    val hasAccess = isAppPermitted(plugin.appId, companionState)
                    if (plugin.appId == ImmichMiniAppPlugin.APP_ID) {
                        DesktopImmichExtensionCard(
                            plugin = plugin,
                            isEnabled = enabled,
                            hasBrowsePermission = companionState.hasCapability(ImmichMiniAppPlugin.CAP_IMMICH_BROWSE),
                            hasPushPermission = companionState.hasCapability(ImmichMiniAppPlugin.CAP_IMMICH_PUSH),
                            immichCredentials = immichCredentials,
                            selectedCredentialId = selectedImmichCredId,
                            onSelectCredentialId = { id ->
                                selectedImmichCredId = id
                                val cur = container.settingsRepository.getSettings()
                                container.settingsRepository.saveSettings(cur.copy(immichCredentialId = id))
                            },
                            onToggleEnabled = { next -> setPluginEnabled(plugin.appId, next) },
                            onOpenCredentials = onOpenCredentials,
                        )
                    } else {
                        DesktopMiniAppCard(
                            plugin = plugin,
                            isStandalone = false,
                            isEnabled = enabled,
                            hasAccess = hasAccess,
                            onClick = null,
                            onToggleEnabled =
                                if (hasAccess) {
                                    { next -> setPluginEnabled(plugin.appId, next) }
                                } else {
                                    null
                                },
                        )
                    }
                }
            }
        }
    }
}

private fun isAppPermitted(
    appId: String,
    companionState: DesktopCompanionState,
): Boolean =
    when (appId) {
        PeriodsMiniAppPlugin.APP_ID -> companionState.hasCapability(PeriodsMiniAppPlugin.CAP_PERIODS_VIEW)
        AppointmentsMiniAppPlugin.APP_ID -> companionState.hasCapability(AppointmentsMiniAppPlugin.CAP_EVENTS_VIEW)
        ImmichMiniAppPlugin.APP_ID ->
            companionState.hasCapability(ImmichMiniAppPlugin.CAP_IMMICH_BROWSE) ||
                companionState.hasCapability(ImmichMiniAppPlugin.CAP_IMMICH_PUSH)
        else -> true
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopMiniAppCard(
    plugin: MiniAppPlugin,
    isStandalone: Boolean,
    isEnabled: Boolean,
    hasAccess: Boolean,
    onClick: (() -> Unit)?,
    onToggleEnabled: ((Boolean) -> Unit)?,
) {
    val icon: ImageVector =
        when (plugin.appId) {
            AppointmentsMiniAppPlugin.APP_ID -> Icons.Default.Event
            PeriodsMiniAppPlugin.APP_ID -> Icons.Default.Spa
            else -> if (isStandalone) Icons.Default.Apps else Icons.Default.Extension
        }
    val accent =
        when (plugin.appId) {
            AppointmentsMiniAppPlugin.APP_ID -> Color(0xFF4F46E5)
            PeriodsMiniAppPlugin.APP_ID -> Color(0xFFE11D48)
            else -> if (isStandalone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
        }
    val badges =
        remember(plugin) {
            buildList {
                add("v${plugin.version}")
                if (plugin.isLocalOnly) add("Local only")
                if (plugin.resourceHints.usesNetwork) add("Network")
                if (plugin.resourceHints.runsInBackground) add("Background")
                if (plugin.backupPolicy != MiniAppBackupPolicy.EXCLUDED) add("Backup")
            }
        }
    val shape = RoundedCornerShape(18.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border =
            BorderStroke(
                width = 1.dp,
                color =
                    if (isEnabled && hasAccess && isStandalone) {
                        accent.copy(alpha = 0.25f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    },
            ),
        modifier = Modifier.fillMaxWidth().clip(shape),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isEnabled && hasAccess) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = if (isEnabled && hasAccess) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = plugin.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color =
                                when {
                                    !hasAccess -> MaterialTheme.colorScheme.errorContainer
                                    isEnabled -> accent.copy(alpha = 0.14f)
                                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                        ) {
                            Text(
                                text =
                                    when {
                                        !hasAccess -> "Restricted"
                                        isEnabled -> "Active"
                                        else -> "Off"
                                    },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color =
                                    when {
                                        !hasAccess -> MaterialTheme.colorScheme.onErrorContainer
                                        isEnabled -> accent
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text =
                            if (!hasAccess) {
                                "Permission disabled on your phone. Grant access in Linked Companions or the mobile app."
                            } else {
                                plugin.description
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (badges.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            badges.forEach { label ->
                                Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (!hasAccess) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Restricted",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (onClick != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open ${plugin.displayName}",
                        tint = if (isEnabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (onToggleEnabled != null) {
                    Switch(checked = isEnabled, onCheckedChange = onToggleEnabled)
                }
            }
            if (onClick != null && onToggleEnabled != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (isEnabled) "Active • Reminders & chat sharing available" else "Disabled • Turn on to start tracking",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Switch(checked = isEnabled, onCheckedChange = onToggleEnabled)
                }
            }
        }
    }
}

@Composable
private fun DesktopImmichExtensionCard(
    plugin: MiniAppPlugin,
    isEnabled: Boolean,
    hasBrowsePermission: Boolean,
    hasPushPermission: Boolean,
    immichCredentials: List<Credential>,
    selectedCredentialId: String,
    onSelectCredentialId: (String) -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenCredentials: (() -> Unit)?,
) {
    var showCredMenu by remember { mutableStateOf(false) }
    var showGallery by remember { mutableStateOf(false) }
    val selectedCred =
        remember(immichCredentials, selectedCredentialId) {
            immichCredentials.firstOrNull { it.id == selectedCredentialId } ?: immichCredentials.firstOrNull()
        }
    val activeConfig =
        remember(immichCredentials, selectedCredentialId) {
            ImmichClient.resolveConfig(
                credentials = immichCredentials,
                preferredCredentialId = selectedCredentialId,
            )
        }
    val hasImmich = selectedCred != null
    val hasAnyPermission = hasBrowsePermission || hasPushPermission
    val effectiveEnabled = isEnabled && hasImmich && hasAnyPermission
    val serverUrl = selectedCred?.dataMap?.get("serverUrl")?.trim().orEmpty()

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(plugin.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text =
                            when {
                                !hasAnyPermission -> "Restricted • Grant Immich permission on your phone"
                                hasImmich -> "Connected • $serverUrl"
                                else -> "Add an Immich server in Vault (or sync from phone) to connect"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = effectiveEnabled,
                    onCheckedChange = onToggleEnabled,
                    enabled = hasImmich && hasAnyPermission,
                )
            }

            if (hasAnyPermission) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (immichCredentials.isNotEmpty()) {
                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedButton(onClick = { showCredMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(
                                    text = selectedCred?.name ?: "Select Immich Server",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(expanded = showCredMenu, onDismissRequest = { showCredMenu = false }) {
                                immichCredentials.forEach { cred ->
                                    DropdownMenuItem(
                                        text = { Text(cred.name) },
                                        onClick = {
                                            showCredMenu = false
                                            onSelectCredentialId(cred.id)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (effectiveEnabled && hasBrowsePermission && activeConfig != null) {
                        OutlinedButton(onClick = { showGallery = true }) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Browse Gallery")
                        }
                    }
                    if (onOpenCredentials != null) {
                        TextButton(onClick = onOpenCredentials) {
                            Text(if (immichCredentials.isEmpty()) "Configure" else "Vault")
                        }
                    }
                }
            }
        }
    }

    if (showGallery && activeConfig != null) {
        DesktopImmichAssetPickerDialog(
            configs = listOf(activeConfig),
            maxSelection = 1,
            onAssetsSelected = { _, _ -> showGallery = false },
            onError = { showGallery = false },
            onDismiss = { showGallery = false },
        )
    }
}
