package dev.zophop.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.AppTimeFormat
import dev.zophop.data.ChatRepository
import dev.zophop.domain.engine.plugin.ExternalPluginServiceInfo

@Stable
internal interface SettingsSectionHost {
    val chatRepository: ChatRepository?
    val renderPermissionsSection: @Composable () -> Unit

    fun onToggleWorkflowNotifications(enabled: Boolean)

    fun onRequestWorkflowAlertsWithoutPermission()

    fun onDisablePendingAlerts()

    fun onUpdateMaxParallelExecutions(value: Int)

    fun onUpdateMaxExecutionQueueSize(value: Int)

    fun onUpdateExpiryMinutes(value: String)

    fun onUpdateThemeMode(modeId: String)

    fun onUpdateThemePalette(paletteId: String)

    fun onUpdateTimeFormat(formatId: String)

    fun onToggleVaultLock(enabled: Boolean)

    fun onOpenChatSettings()

    fun onOpenCallSettings()

    fun onOpenBackup()

    fun onOpenStorage()

    fun onVisitWebsite()
}

@Stable
internal interface SettingsSectionWidget {
    val key: String
    val contentType: Any get() = this::class

    @Composable
    fun Content(host: SettingsSectionHost)
}

@Immutable
internal data class ExecutionAlertsSectionWidget(
    override val key: String,
    val checked: Boolean,
    val hasNotificationPermission: Boolean,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        WorkflowExecutionAlertsCard(
            checked = checked,
            hasNotificationPermission = hasNotificationPermission,
            onCheckedChange = { enable ->
                host.onDisablePendingAlerts()
                host.onToggleWorkflowNotifications(enable)
            },
            onRequestEnableWithoutPermission = host::onRequestWorkflowAlertsWithoutPermission,
        )
    }
}

@Immutable
internal data class ConcurrencySectionWidget(
    override val key: String,
    val maxParallel: Int,
    val maxQueue: Int,
    val queueTimeoutMinutes: Int,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        ConcurrencyAndQueueCard(
            maxParallel = maxParallel,
            onMaxParallelChange = host::onUpdateMaxParallelExecutions,
            maxQueue = maxQueue,
            onMaxQueueChange = host::onUpdateMaxExecutionQueueSize,
            queueTimeoutMinutes = queueTimeoutMinutes,
            onQueueTimeoutMinutesChange = { host.onUpdateExpiryMinutes(it.toString()) },
        )
    }
}

@Immutable
internal data class ThemeSectionWidget(
    override val key: String,
    val selectedMode: AppThemeMode,
    val selectedPalette: AppThemePalette,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        SettingsThemeSection(
            selectedMode = selectedMode,
            onSelectMode = { mode -> host.onUpdateThemeMode(mode.id) },
            selectedPalette = selectedPalette,
            onSelectPalette = { palette -> host.onUpdateThemePalette(palette.id) },
        )
    }
}

@Immutable
internal data class TimeFormatSectionWidget(
    override val key: String,
    val selectedFormat: AppTimeFormat,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        TimeFormatSettingsCard(
            selectedFormat = selectedFormat,
            onSelectFormat = { format -> host.onUpdateTimeFormat(format.id) },
        )
    }
}

@Immutable
internal data class ChatSettingsNavSectionWidget(
    override val key: String,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        SettingsNavigationCard(
            icon = Icons.AutoMirrored.Filled.Chat,
            title = "Chat & P2P Settings",
            subtitle = "Smart actions, sounds, P2P listener & WSS signaling",
            onClick = host::onOpenChatSettings,
            testTag = "settings_chat_p2p_card",
        )
    }
}

@Immutable
internal data class CallSettingsNavSectionWidget(
    override val key: String,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        SettingsNavigationCard(
            icon = Icons.Default.Call,
            title = "Call Settings",
            subtitle = "Voice & video quality, auto-PiP on screen share, STUN/TURN & wake",
            onClick = host::onOpenCallSettings,
            testTag = "settings_call_card",
        )
    }
}

@Immutable
internal data class VaultLockSectionWidget(
    override val key: String,
    val checked: Boolean,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        VaultSecurityLockCard(
            checked = checked,
            onCheckedChange = host::onToggleVaultLock,
        )
    }
}

@Immutable
internal data class PermissionsSectionWidget(
    override val key: String,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        host.renderPermissionsSection()
    }
}

@Immutable
internal data class BackupNavSectionWidget(
    override val key: String,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        SettingsNavigationCard(
            icon = Icons.Default.CloudUpload,
            title = "Backup & Data",
            subtitle = "Cloud & Chat Backup (ZopHop Server + S3), local .zophopbackup export & import",
            onClick = host::onOpenBackup,
            testTag = "settings_group_backup",
        )
    }
}

@Immutable
internal data class StorageSectionWidget(
    override val key: String,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        StorageSettingsCard(
            chatRepository = host.chatRepository,
            onOpenFileManager = host::onOpenStorage,
        )
    }
}

@Immutable
internal data class PluginsSectionWidget(
    override val key: String,
    val discoveredPlugins: List<ExternalPluginServiceInfo>,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        InstalledNodePluginsCard(discoveredPlugins = discoveredPlugins)
    }
}

@Immutable
internal data class AboutSectionWidget(
    override val key: String,
) : SettingsSectionWidget {
    @Composable
    override fun Content(host: SettingsSectionHost) {
        AboutAppCard(onVisitWebsite = host::onVisitWebsite)
    }
}

internal object SettingsSectionRegistry {
    fun widgetsForGroup(
        group: SettingsGroup,
        uiState: SettingsUiState,
        discoveredPlugins: List<ExternalPluginServiceInfo>,
        hasNotificationPermission: Boolean,
    ): List<SettingsSectionWidget> =
        when (group) {
            SettingsGroup.AUTOMATION_ENGINE ->
                listOf(
                    ExecutionAlertsSectionWidget(
                        key = "group_execution_alerts",
                        checked = uiState.showWorkflowNotifications,
                        hasNotificationPermission = hasNotificationPermission,
                    ),
                    ConcurrencySectionWidget(
                        key = "group_concurrency",
                        maxParallel = uiState.maxParallelExecutions,
                        maxQueue = uiState.maxExecutionQueueSize,
                        queueTimeoutMinutes = uiState.expiryMinutes.toIntOrNull() ?: 10,
                    ),
                )
            SettingsGroup.APPEARANCE_DISPLAY ->
                listOf(
                    ThemeSectionWidget(
                        key = "group_theme",
                        selectedMode = AppThemeMode.fromId(uiState.themeMode),
                        selectedPalette = AppThemePalette.fromId(uiState.themePalette),
                    ),
                    TimeFormatSectionWidget(
                        key = "group_time_format",
                        selectedFormat = AppTimeFormat.fromId(uiState.timeFormat),
                    ),
                )
            SettingsGroup.PERMISSIONS_SYSTEM ->
                listOf(
                    VaultLockSectionWidget(
                        key = "group_vault_lock",
                        checked = uiState.lockCredentialsWithBiometric,
                    ),
                    PermissionsSectionWidget(key = "group_permissions"),
                )
            SettingsGroup.PLUGINS_ABOUT ->
                listOf(
                    PluginsSectionWidget(
                        key = "group_plugins",
                        discoveredPlugins = discoveredPlugins,
                    ),
                    AboutSectionWidget(key = "group_about"),
                )
        }

    fun widgetsForSearch(
        matches: SettingsSearchMatches,
        uiState: SettingsUiState,
        discoveredPlugins: List<ExternalPluginServiceInfo>,
        hasNotificationPermission: Boolean,
    ): List<SettingsSectionWidget> =
        buildList {
            if (matches.showExecutionAlerts) {
                add(
                    ExecutionAlertsSectionWidget(
                        key = "settings_execution_alerts",
                        checked = uiState.showWorkflowNotifications,
                        hasNotificationPermission = hasNotificationPermission,
                    ),
                )
            }
            if (matches.showTheme) {
                add(
                    ThemeSectionWidget(
                        key = "settings_theme",
                        selectedMode = AppThemeMode.fromId(uiState.themeMode),
                        selectedPalette = AppThemePalette.fromId(uiState.themePalette),
                    ),
                )
            }
            if (matches.showTimeFormat) {
                add(
                    TimeFormatSectionWidget(
                        key = "settings_time_format",
                        selectedFormat = AppTimeFormat.fromId(uiState.timeFormat),
                    ),
                )
            }
            if (matches.showChatSettings) {
                add(ChatSettingsNavSectionWidget(key = "settings_chat_p2p_nav"))
            }
            if (matches.showCallSettings) {
                add(CallSettingsNavSectionWidget(key = "settings_call_nav"))
            }
            if (matches.showVaultLock) {
                add(
                    VaultLockSectionWidget(
                        key = "settings_vault_lock",
                        checked = uiState.lockCredentialsWithBiometric,
                    ),
                )
            }
            if (matches.showConcurrency) {
                add(
                    ConcurrencySectionWidget(
                        key = "settings_concurrency",
                        maxParallel = uiState.maxParallelExecutions,
                        maxQueue = uiState.maxExecutionQueueSize,
                        queueTimeoutMinutes = uiState.expiryMinutes.toIntOrNull() ?: 10,
                    ),
                )
            }
            if (matches.showPermissions) {
                add(PermissionsSectionWidget(key = "settings_permissions"))
            }
            if (matches.showBackup) {
                add(BackupNavSectionWidget(key = "settings_backup"))
            }
            if (matches.showStorage) {
                add(StorageSectionWidget(key = "settings_storage"))
            }
            if (matches.showInstalledPlugins) {
                add(
                    PluginsSectionWidget(
                        key = "settings_plugins",
                        discoveredPlugins = discoveredPlugins,
                    ),
                )
            }
            if (matches.showAbout) {
                add(AboutSectionWidget(key = "settings_about"))
            }
        }
}
