package dev.zophop.ui.apps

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.miniapp.MiniAppUiRegistry
import dev.zophop.domain.model.Credential
import dev.zophop.plugin.api.miniapp.MiniAppBackupPolicy
import dev.zophop.plugin.api.miniapp.MiniAppPlugin
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin
import dev.zophop.plugin.immich.ImmichMiniAppPlugin

/**
 * Displays all registered mini apps from [MiniAppRegistry], grouped into:
 * - **Apps**: plugins contributing a standalone full-screen route via [MiniAppUiRegistry.standaloneScreenFor]
 * - **Extensions**: chat/workflow/background plugins with inline configuration and preview (e.g., Immich)
 */
@Suppress("LongParameterList")
@Composable
fun AppsScreen(
    searchQuery: String,
    onOpenApp: (appId: String) -> Unit,
    modifier: Modifier = Modifier,
    immichCredentials: List<Credential> = emptyList(),
    selectedImmichCredentialId: String = "",
    immichAutoSaveImages: Boolean = false,
    immichAutoSaveVideos: Boolean = false,
    immichAutoSaveWifiOnly: Boolean = true,
    onSelectImmichCredentialId: (String) -> Unit = {},
    onToggleImmichAutoSaveImages: (Boolean) -> Unit = {},
    onToggleImmichAutoSaveVideos: (Boolean) -> Unit = {},
    onToggleImmichWifiOnly: (Boolean) -> Unit = {},
    onOpenCredentials: () -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var registryVersion by remember { mutableIntStateOf(0) }
    val setPluginEnabled: (String, Boolean) -> Unit = { appId, enabled ->
        MiniAppRegistry.setEnabled(appId, enabled)
        val prefs = context.getSharedPreferences(dev.zophop.ZopHopApplication.MINI_APP_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val updated =
            prefs.getStringSet(dev.zophop.ZopHopApplication.KEY_DISABLED_MINI_APPS, emptySet()).orEmpty().toMutableSet()
        if (enabled) updated.remove(appId) else updated.add(appId)
        prefs.edit().putStringSet(dev.zophop.ZopHopApplication.KEY_DISABLED_MINI_APPS, updated).apply()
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
                }
                .sortedBy { it.displayName.lowercase() }
        }
    val standaloneApps =
        remember(filteredPlugins) {
            filteredPlugins.filter { MiniAppUiRegistry.standaloneScreenFor(it.appId) != null }
        }
    val extensions =
        remember(filteredPlugins) {
            filteredPlugins.filter { MiniAppUiRegistry.standaloneScreenFor(it.appId) == null }
        }

    if (standaloneApps.isEmpty() && extensions.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Apps,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(40.dp),
                )
                Text(
                    text = if (searchQuery.isBlank()) "No mini apps installed" else "No matching apps",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (standaloneApps.isNotEmpty()) {
            item(key = "header_apps") {
                Text(
                    text = "Apps",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(standaloneApps, key = { "app_${it.appId}" }) { plugin ->
                MiniAppCard(
                    plugin = plugin,
                    isStandalone = true,
                    isEnabled = MiniAppRegistry.isEnabled(plugin.appId),
                    onClick = { onOpenApp(plugin.appId) },
                    onToggleEnabled = null,
                )
            }
        }
        if (extensions.isNotEmpty()) {
            item(key = "header_extensions") {
                Text(
                    text = "Extensions",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = if (standaloneApps.isNotEmpty()) 8.dp else 4.dp),
                )
            }
            items(extensions, key = { "ext_${it.appId}" }) { plugin ->
                val enabled = MiniAppRegistry.isEnabled(plugin.appId)
                if (plugin.appId == ImmichMiniAppPlugin.APP_ID) {
                    ImmichAppExtensionCard(
                        plugin = plugin,
                        isEnabled = enabled,
                        onToggleEnabled = { next -> setPluginEnabled(plugin.appId, next) },
                        immichCredentials = immichCredentials,
                        selectedCredentialId = selectedImmichCredentialId,
                        autoSaveImages = immichAutoSaveImages,
                        autoSaveVideos = immichAutoSaveVideos,
                        wifiOnly = immichAutoSaveWifiOnly,
                        onSelectCredentialId = onSelectImmichCredentialId,
                        onToggleAutoSaveImages = onToggleImmichAutoSaveImages,
                        onToggleAutoSaveVideos = onToggleImmichAutoSaveVideos,
                        onToggleWifiOnly = onToggleImmichWifiOnly,
                        onOpenCredentials = onOpenCredentials,
                    )
                } else {
                    MiniAppCard(
                        plugin = plugin,
                        isStandalone = false,
                        isEnabled = enabled,
                        onClick = null,
                        onToggleEnabled = { next -> setPluginEnabled(plugin.appId, next) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MiniAppCard(
    plugin: MiniAppPlugin,
    isStandalone: Boolean,
    isEnabled: Boolean,
    onClick: (() -> Unit)?,
    onToggleEnabled: ((Boolean) -> Unit)?,
) {
    val icon =
        when (plugin.appId) {
            AppointmentsMiniAppPlugin.APP_ID -> Icons.Default.Event
            else -> if (isStandalone) Icons.Default.Apps else Icons.Default.Extension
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
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color =
                    if (isStandalone) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                contentColor =
                    if (isStandalone) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = plugin.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (plugin.description.isNotBlank()) {
                    Text(
                        text = plugin.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (badges.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        badges.forEach { label ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (isStandalone) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Open ${plugin.displayName}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (onToggleEnabled != null) {
                Switch(
                    checked = isEnabled,
                    onCheckedChange = onToggleEnabled,
                )
            }
        }
    }
}
