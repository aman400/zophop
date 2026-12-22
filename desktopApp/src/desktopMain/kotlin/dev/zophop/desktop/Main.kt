package dev.zophop.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.awt.Dimension
import java.awt.Frame
import java.awt.desktop.AppReopenedListener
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
    }
    lateinit var container: DesktopAppContainer
    container =
        DesktopAppContainer(
            onNotify = { title, body -> container.notificationManager.notifySystem(title, body) },
        )
    container.notificationManager.ensureTrayIcon()
    container.start()

    application {
        var isWindowVisible by remember { mutableStateOf(true) }
        val windowState =
            rememberWindowState(
                width = DEFAULT_WINDOW_WIDTH_DP.dp,
                height = DEFAULT_WINDOW_HEIGHT_DP.dp,
                position = WindowPosition.Aligned(Alignment.Center),
            )
        val performQuit: () -> Unit = {
            container.shutdown()
            exitApplication()
        }
        val showWindow: () -> Unit = {
            isWindowVisible = true
            java.awt.EventQueue.invokeLater {
                windowState.isMinimized = false
            }
        }

        LaunchedEffect(Unit) {
            container.notificationManager.toggleSoundHandler = {
                val cur = container.settingsRepository.getSettings()
                container.settingsRepository.saveSettings(cur.copy(enableInChatSounds = !cur.enableInChatSounds))
            }
            container.notificationManager.ringPhoneHandler = {
                if (container.companionClient.isCompanionMode()) {
                    container.scope.launch {
                        val res = container.companionClient.ringPrimaryDevice()
                        container.notificationManager.notifySystem(
                            title = "Find My Phone",
                            body =
                                if (res.isSuccess) {
                                    "Ringing your linked Android phone…"
                                } else {
                                    "Could not reach phone: ${res.exceptionOrNull()?.message.orEmpty()}"
                                },
                        )
                    }
                } else {
                    container.notificationManager.notifySystem(
                        title = "Find My Phone",
                        body = "Link this computer in Companion Mode to ring your phone.",
                    )
                }
            }
            container.notificationManager.quitAppHandler = {
                java.awt.EventQueue.invokeLater { performQuit() }
            }
            // Re-open window when clicking the macOS Dock icon while hidden in background
            runCatching {
                if (Desktop.isDesktopSupported()) {
                    val desktop = Desktop.getDesktop()
                    if (desktop.isSupported(Desktop.Action.APP_EVENT_REOPENED)) {
                        desktop.addAppEventListener(AppReopenedListener { showWindow() })
                    }
                    if (desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)) {
                        desktop.setQuitHandler { _, response ->
                            container.shutdown()
                            response.performQuit()
                        }
                    }
                }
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
            LaunchedEffect(window) {
                window.minimumSize = Dimension(MIN_WINDOW_WIDTH_PX, MIN_WINDOW_HEIGHT_PX)
                container.notificationManager.windowFocusedProvider = { window.isVisible && window.isFocused }
                container.notificationManager.activateWindowHandler = {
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
