package dev.zophop.ui.apps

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
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import dev.zophop.plugin.periods.PeriodsMiniAppPlugin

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
    var enabledByAppId by remember {
        mutableStateOf(
            MiniAppRegistry.getAllPlugins().associate { it.appId to MiniAppRegistry.isEnabled(it.appId) },
        )
    }
    val setPluginEnabled: (String, Boolean) -> Unit = { appId, enabled ->
        MiniAppRegistry.setEnabled(appId, enabled)
        enabledByAppId = enabledByAppId + (appId to enabled)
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
            item(key = "header_apps", contentType = "section_header") {
                Text(
                    text = "Apps",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(
                items = standaloneApps,
                key = { "app_${it.appId}" },
                contentType = { "standalone_app" },
            ) { plugin ->
                val enabled = enabledByAppId[plugin.appId] ?: MiniAppRegistry.isEnabled(plugin.appId)
                val supportsToggle = !plugin.defaultEnabled
                MiniAppCard(
                    plugin = plugin,
                    isStandalone = true,
                    isEnabled = enabled,
                    onClick = {
                        if (enabled || !supportsToggle) {
                            onOpenApp(plugin.appId)
                        } else {
                            if (plugin.appId == PeriodsMiniAppPlugin.APP_ID) {
                                dev.zophop.ui.periods.setPeriodsEnabled(context, true)
                                enabledByAppId = enabledByAppId + (plugin.appId to true)
                                registryVersion++
                            } else {
                                setPluginEnabled(plugin.appId, true)
                            }
                            onOpenApp(plugin.appId)
                        }
                    },
                    onToggleEnabled =
                        if (supportsToggle) {
                            { next ->
                                if (plugin.appId == PeriodsMiniAppPlugin.APP_ID) {
                                    dev.zophop.ui.periods.setPeriodsEnabled(context, next)
                                    if (!next) {
                                        dev.zophop.worker.PeriodReminderScheduler.cancelAll(context)
                                    }
                                    enabledByAppId = enabledByAppId + (plugin.appId to next)
                                    registryVersion++
                                } else {
                                    setPluginEnabled(plugin.appId, next)
                                }
                            }
                        } else {
                            null
                        },
                )
            }
        }
        if (extensions.isNotEmpty()) {
            item(key = "header_extensions", contentType = "section_header") {
                Text(
                    text = "Extensions",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = if (standaloneApps.isNotEmpty()) 8.dp else 4.dp),
                )
            }
            items(
                items = extensions,
                key = { "ext_${it.appId}" },
                contentType = { if (it.appId == ImmichMiniAppPlugin.APP_ID) "immich_extension" else "extension" },
            ) { plugin ->
                val enabled = enabledByAppId[plugin.appId] ?: MiniAppRegistry.isEnabled(plugin.appId)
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
    val cardShape = RoundedCornerShape(20.dp)
    val hasFooterToggle = onClick != null && onToggleEnabled != null
    Surface(
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border =
            BorderStroke(
                width = 1.dp,
                color =
                    if (isEnabled && isStandalone) {
                        accent.copy(alpha = 0.22f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    },
            ),
        modifier = Modifier.fillMaxWidth().clip(cardShape),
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
                MiniAppIconBadge(icon = icon, accent = accent, isEnabled = isEnabled)
                Spacer(modifier = Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = plugin.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (onToggleEnabled != null) {
                            MiniAppStatusPill(isEnabled = isEnabled, accent = accent)
                        }
                    }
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
                        MiniAppBadgeRow(badges = badges)
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                if (onClick != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open ${plugin.displayName}",
                        tint = if (isEnabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (onToggleEnabled != null) {
                    Switch(checked = isEnabled, onCheckedChange = onToggleEnabled)
                }
            }
            if (hasFooterToggle) {
                androidx.compose.material3.HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                MiniAppToggleFooter(
                    isEnabled = isEnabled,
                    onToggleEnabled = onToggleEnabled,
                )
            }
        }
    }
}

@Composable
private fun MiniAppToggleFooter(
    isEnabled: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text =
                if (isEnabled) {
                    "Active • Reminders & chat sharing available"
                } else {
                    "Disabled • Turn on to start tracking"
                },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Switch(
            checked = isEnabled,
            onCheckedChange = onToggleEnabled,
        )
    }
}

@Composable
private fun MiniAppIconBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    isEnabled: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isEnabled) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (isEnabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        border =
            BorderStroke(
                0.5.dp,
                if (isEnabled) accent.copy(alpha = 0.25f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            ),
        modifier = Modifier.size(50.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(25.dp))
        }
    }
}

@Composable
private fun MiniAppStatusPill(
    isEnabled: Boolean,
    accent: Color,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (isEnabled) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Text(
            text = if (isEnabled) "Active" else "Off",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = if (isEnabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MiniAppBadgeRow(badges: List<String>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        badges.forEach { label ->
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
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
