package dev.zophop.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.awt.Dimension
import java.awt.Frame
import java.awt.desktop.AppReopenedListener
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.awt.Color as AwtColor

private const val DEFAULT_WINDOW_WIDTH_DP = 1280
private const val DEFAULT_WINDOW_HEIGHT_DP = 800
private const val MIN_WINDOW_WIDTH_PX = 920
private const val MIN_WINDOW_HEIGHT_PX = 600
private val MAC_TITLE_BAR_HEIGHT = 32.dp
private val isMacOs = System.getProperty("os.name").lowercase().contains("mac")

fun main() {
    if (isMacOs) {
        System.setProperty("apple.awt.application.name", "ZopHop")
        System.setProperty("apple.awt.application.appearance", "system")
        System.setProperty("apple.awt.enableTemplateImages", "true")
    }
    val appDir = File(System.getProperty("user.home"), ".zophop")
    val reloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val isReloading = AtomicBoolean(false)
    val containerRef = AtomicReference<DesktopAppContainer?>(null)
    val containerSwapper = AtomicReference<(DesktopAppContainer) -> Unit>({})
    val switchingSetter = AtomicReference<(Boolean) -> Unit>({})

    lateinit var buildContainer: () -> DesktopAppContainer
    val reloadStorage: (Boolean, PendingCompanionTransition?) -> Unit = { wipeAllCompanion, pendingCompanion ->
        if (isReloading.compareAndSet(false, true)) {
            reloadScope.launch {
                try {
                    // Detach the Compose tree from the old container BEFORE closing its database,
                    // preventing "Database is closed" errors from active Room Flow collectors or UI actions.
                    if (java.awt.EventQueue.isDispatchThread()) {
                        switchingSetter.get().invoke(true)
                    } else {
                        java.awt.EventQueue.invokeAndWait { switchingSetter.get().invoke(true) }
                    }
                    val old = containerRef.get()
                    old?.shutdownAndAwait()
                    val seedError =
                        if (pendingCompanion != null) {
                            runCatching {
                                DesktopCompanionClient.seedCompanionStorage(
                                    appDirRoot = appDir,
                                    localIdentity = pendingCompanion.localIdentity,
                                    primaryPeer = pendingCompanion.primaryPeer,
                                    avatarBase64 = pendingCompanion.avatarBase64,
                                    coverBase64 = pendingCompanion.coverBase64,
                                )
                            }.exceptionOrNull()
                        } else {
                            if (wipeAllCompanion) {
                                DesktopCompanionClient.wipeAllCompanionData(appDir)
                            }
                            null
                        }
                    val next = buildContainer()
                    if (seedError == null && pendingCompanion != null) {
                        val primaryName =
                            pendingCompanion.primaryPeer.name.ifBlank { pendingCompanion.primaryPeer.deviceName }
                        if (pendingCompanion.approvedEpochId.isNotBlank()) {
                            next.companionClient.restoreApprovedState(
                                primaryPeerId = pendingCompanion.primaryPeer.peerId,
                                primaryDeviceName = primaryName,
                                epochId = pendingCompanion.approvedEpochId,
                                capabilities = pendingCompanion.approvedCapabilities,
                            )
                            next.notificationManager.notifySystem(
                                title = "Companion Linked",
                                body = "Syncing with $primaryName...",
                            )
                        } else {
                            next.companionClient.restorePendingApprovalState(
                                primaryPeerId = pendingCompanion.primaryPeer.peerId,
                                primaryDeviceName = primaryName,
                                sasCode = pendingCompanion.sasCode,
                            )
                        }
                    } else if (seedError != null) {
                        val cur = next.settingsRepository.getSettings()
                        next.settingsRepository.saveSettings(DesktopCompanionClient.clearCompanionSettings(cur))
                        next.companionClient.loadInitialState(next.settingsRepository.getSettings())
                        next.notificationManager.notifySystem(
                            title = "Companion Switch Failed",
                            body = seedError.message ?: "Could not initialize companion storage.",
                        )
                    }
                    next.notificationManager.ensureTrayIcon()
                    next.notificationManager.updateUnreadBadge(0)
                    containerRef.set(next)
                    next.start()
                    java.awt.EventQueue.invokeLater {
                        containerSwapper.get().invoke(next)
                        switchingSetter.get().invoke(false)
                    }
                } catch (_: Throwable) {
                    java.awt.EventQueue.invokeLater {
                        switchingSetter.get().invoke(false)
                    }
                } finally {
                    isReloading.set(false)
                }
            }
        }
    }
    buildContainer = {
        lateinit var created: DesktopAppContainer
        created =
            DesktopAppContainer(
                appDir = appDir,
                onNotify = { title, body -> created.notificationManager.notifySystem(title, body) },
                onRequestStorageReload = reloadStorage,
            )
        created
    }

    val initialContainer = buildContainer()
    containerRef.set(initialContainer)
    initialContainer.notificationManager.ensureTrayIcon()
    initialContainer.start()

    application {
        var container by remember { mutableStateOf(initialContainer) }
        var isSwitchingStorage by remember { mutableStateOf(false) }
        containerSwapper.set { next -> container = next }
        switchingSetter.set { switching -> isSwitchingStorage = switching }
        var isWindowVisible by remember { mutableStateOf(true) }
        val windowState =
            rememberWindowState(
                width = DEFAULT_WINDOW_WIDTH_DP.dp,
                height = DEFAULT_WINDOW_HEIGHT_DP.dp,
                position = WindowPosition.Aligned(Alignment.Center),
            )
        val performQuit: () -> Unit = {
            containerRef.get()?.shutdown()
            exitApplication()
        }
        val showWindow: () -> Unit = {
            isWindowVisible = true
            java.awt.EventQueue.invokeLater {
                windowState.isMinimized = false
            }
        }

        LaunchedEffect(Unit) {
            // Re-open window when clicking the macOS Dock icon while hidden in background
            runCatching {
                if (Desktop.isDesktopSupported()) {
                    val desktop = Desktop.getDesktop()
                    if (desktop.isSupported(Desktop.Action.APP_EVENT_REOPENED)) {
                        desktop.addAppEventListener(AppReopenedListener { showWindow() })
                    }
                    if (desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)) {
                        desktop.setQuitHandler { _, response ->
                            containerRef.get()?.shutdown()
                            response.performQuit()
                        }
                    }
                }
            }
        }

        LaunchedEffect(container) {
            val active = container
            active.notificationManager.updateSoundsEnabled(
                active.settingsRepository.getSettings().enableInChatSounds,
            )
            active.notificationManager.toggleSoundHandler = {
                val cur = active.settingsRepository.getSettings()
                val next = !cur.enableInChatSounds
                active.settingsRepository.saveSettings(cur.copy(enableInChatSounds = next))
                active.notificationManager.updateSoundsEnabled(next, notify = true)
            }
            active.notificationManager.ringPhoneHandler = {
                if (active.companionClient.isCompanionMode()) {
                    active.scope.launch {
                        val res = active.companionClient.ringPrimaryDevice()
                        active.notificationManager.notifySystem(
                            title = "Find My Phone",
                            body =
                                if (res.isSuccess) {
                                    "Ringing your linked Android phone…"
                                } else {
                                    "Could not reach phone: ${res.exceptionOrNull()?.message.orEmpty()}"
                                },
                        )
                    }
                }
            }
            active.notificationManager.quitAppHandler = {
                java.awt.EventQueue.invokeLater { performQuit() }
            }
            active.companionClient.state.collect { companionState ->
                val isLinkedCompanion =
                    companionState.operatingMode == dev.zophop.data.AppSettings.DESKTOP_MODE_COMPANION &&
                        companionState.primaryPeerId.isNotBlank() &&
                        companionState.status != CompanionConnectionStatus.REVOKED
                active.notificationManager.setFindMyPhoneVisible(isLinkedCompanion)
            }
        }

        Window(
            onCloseRequest = {
                // Keep ZopHop running in the background so messages & incoming calls still notify.
                // Users can quit via Tray menu ("Quit ZopHop") or Cmd+Q.
                isWindowVisible = false
            },
            visible = isWindowVisible,
            state = windowState,
            title = "ZopHop",
        ) {
            LaunchedEffect(window, container) {
                val active = container
                window.minimumSize = Dimension(MIN_WINDOW_WIDTH_PX, MIN_WINDOW_HEIGHT_PX)
                active.notificationManager.windowFocusedProvider = { window.isVisible && window.isFocused }
                active.notificationManager.activateWindowHandler = {
                    isWindowVisible = true
                    java.awt.EventQueue.invokeLater {
                        if ((window.extendedState and Frame.ICONIFIED) != 0) {
                            window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
                        }
                        window.isVisible = true
                        window.toFront()
                        window.requestFocus()
                    }
                }
                if (isMacOs) {
                    window.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
                    window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
                    window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
                }
            }
            if (isSwitchingStorage) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                "Setting up companion storage…",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            } else {
                key(container) {
                    DesktopApp(
                        container = container,
                        onActivateWindow = { container.notificationManager.activateWindowHandler() },
                        onApplyWindowTheme = { isDark, bgColor ->
                            val awtColor = AwtColor(bgColor.toArgb(), true)
                            window.background = awtColor
                            window.rootPane.background = awtColor
                            if (isMacOs) {
                                val appearance = if (isDark) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua"
                                System.setProperty("apple.awt.application.appearance", appearance)
                                window.rootPane.putClientProperty("apple.awt.windowAppearance", appearance)
                            }
                        },
                        titleBar =
                            if (isMacOs) {
                                {
                                    WindowDraggableArea(modifier = Modifier.fillMaxWidth()) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            modifier = Modifier.fillMaxWidth().height(MAC_TITLE_BAR_HEIGHT),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "ZopHop",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                {}
                            },
                    )
                }
            }
        }
    }
}
