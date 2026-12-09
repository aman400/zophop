package dev.zophop.feature.calls.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.AppTimeFormat
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.core.ui.components.UI_PREFS_NAME
import dev.zophop.data.SettingsRepository
import dev.zophop.feature.calls.domain.CallCoordinator
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.engine.CallNotificationHelper
import javax.inject.Inject

@AndroidEntryPoint
class CallActivity : ComponentActivity() {
    @Inject
    lateinit var callCoordinator: CallCoordinator

    @Inject
    lateinit var settingsRepository: SettingsRepository

    private var pendingAnswerAction by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockscreenFlags()
        if (intent?.action == CallNotificationHelper.ACTION_CALL_ANSWER) {
            pendingAnswerAction = true
        }

        val settings = settingsRepository.getSettings()
        val themeMode = AppThemeMode.fromId(settings.themeMode)
        val themePalette = AppThemePalette.fromId(settings.themePalette)
        val timeFormat = AppTimeFormat.fromId(settings.timeFormat)

        setContent {
            val sessionState by callCoordinator.sessionState.collectAsState()
            val permissionController =
                rememberCallPermissionController { _, _ ->
                    callCoordinator.refreshAudioRoutes()
                }

            LaunchedEffect(pendingAnswerAction, sessionState.phase, permissionController.hasMicrophonePermission) {
                if (pendingAnswerAction) {
                    if (sessionState.phase == CallPhase.INCOMING_RINGING) {
                        pendingAnswerAction = false
                        if (permissionController.hasMicrophonePermission) {
                            callCoordinator.acceptIncomingCall()
                        } else {
                            permissionController.requestMicrophone {
                                callCoordinator.acceptIncomingCall()
                            }
                        }
                    } else if (!sessionState.isCallInProgress) {
                        pendingAnswerAction = false
                    }
                }
            }

            LaunchedEffect(Unit) {
                if (pendingAnswerAction) return@LaunchedEffect
                val callPrefs = getSharedPreferences(CALL_PREFS_NAME, MODE_PRIVATE)
                val uiPrefs = getSharedPreferences(UI_PREFS_NAME, MODE_PRIVATE)
                val hasPromptedBluetooth = callPrefs.getBoolean(KEY_PROMPTED_BLUETOOTH, false)

                if (!permissionController.hasMicrophonePermission) {
                    val shouldDeferAutoPrompt =
                        shouldShowCallPermissionRationaleBeforeRequest(
                            activity = this@CallActivity,
                            uiPrefs = uiPrefs,
                            kind = CallPermissionKind.MICROPHONE,
                        )
                    if (!shouldDeferAutoPrompt) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            callPrefs.edit { putBoolean(KEY_PROMPTED_BLUETOOTH, true) }
                        }
                        permissionController.requestMicrophoneAndOptionalBluetooth {
                            callCoordinator.refreshAudioRoutes()
                        }
                    }
                } else if (!permissionController.hasBluetoothPermission && !hasPromptedBluetooth) {
                    callPrefs.edit { putBoolean(KEY_PROMPTED_BLUETOOTH, true) }
                    val shouldDeferBt =
                        shouldShowCallPermissionRationaleBeforeRequest(
                            activity = this@CallActivity,
                            uiPrefs = uiPrefs,
                            kind = CallPermissionKind.BLUETOOTH,
                        )
                    if (!shouldDeferBt) {
                        permissionController.requestBluetooth {
                            callCoordinator.refreshAudioRoutes()
                        }
                    }
                }
            }

            LaunchedEffect(sessionState.phase) {
                if (sessionState.phase == CallPhase.IDLE) {
                    finish()
                }
            }

            ZopHopTheme(
                themeMode = themeMode,
                themePalette = themePalette,
                timeFormat = timeFormat,
            ) {
                CallScreen(
                    state = sessionState,
                    hasMicPermission = permissionController.hasMicrophonePermission,
                    onRequestMicPermission = {
                        permissionController.requestMicrophone {
                            callCoordinator.refreshAudioRoutes()
                        }
                    },
                    onAccept = {
                        permissionController.requestMicrophone {
                            callCoordinator.acceptIncomingCall()
                        }
                    },
                    onDecline = { callCoordinator.rejectIncomingCall() },
                    onEndCall = { callCoordinator.endCall() },
                    onToggleMute = { callCoordinator.toggleMute() },
                    onSelectAudioRoute = { route -> callCoordinator.selectAudioRoute(route) },
                    onMinimize = { finish() },
                    hasBluetoothPermission = permissionController.hasBluetoothPermission,
                    onRequestBluetoothPermission = {
                        permissionController.requestBluetooth {
                            callCoordinator.refreshAudioRoutes()
                        }
                    },
                    onSelectAudioDevice = { device -> callCoordinator.selectAudioDevice(device) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == CallNotificationHelper.ACTION_CALL_ANSWER) {
            pendingAnswerAction = true
        }
    }

    private fun configureLockscreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        private const val CALL_PREFS_NAME = "zophop_call_prefs"
        private const val KEY_PROMPTED_BLUETOOTH = "prompted_bt_connect"
    }
}
