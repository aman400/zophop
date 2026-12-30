package dev.zophop.feature.calls.ui

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.AppTimeFormat
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.core.ui.components.UI_PREFS_NAME
import dev.zophop.data.SettingsRepository
import dev.zophop.feature.calls.domain.CallCoordinator
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.feature.calls.engine.CallForegroundService
import dev.zophop.feature.calls.engine.CallNotificationHelper
import dev.zophop.feature.calls.engine.CallVideoSurfaceView
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class CallActivity : ComponentActivity() {
    @Inject
    lateinit var callCoordinator: CallCoordinator

    @Inject
    lateinit var settingsRepository: SettingsRepository

    private var pendingAnswerAction by mutableStateOf(false)
    private var isInPictureInPictureModeState by mutableStateOf(false)
    private var proximityWakeLock: PowerManager.WakeLock? = null
    private var isPipReceiverRegistered = false

    private val pipActionReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                when (intent?.action) {
                    CallPipActions.ACTION_PIP_TOGGLE_MUTE -> callCoordinator.toggleMute()
                    CallPipActions.ACTION_PIP_TOGGLE_VIDEO -> {
                        val current = callCoordinator.sessionState.value
                        val hasCamPermission =
                            ContextCompat.checkSelfPermission(
                                this@CallActivity,
                                Manifest.permission.CAMERA,
                            ) == PackageManager.PERMISSION_GRANTED
                        if (current.isLocalVideoEnabled || hasCamPermission) {
                            callCoordinator.toggleVideo()
                        }
                    }
                    CallPipActions.ACTION_PIP_END_CALL -> callCoordinator.endCall()
                }
            }
        }

    private val screenCaptureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                val current = callCoordinator.sessionState.value
                if (current.isCallInProgress && current.isVideoCall && current.phase == CallPhase.ACTIVE) {
                    lifecycleScope.launch {
                        val promoted =
                            CallForegroundService.promoteForMediaProjection(
                                context = this@CallActivity,
                                peerName = current.peerName,
                                statusText = "Sharing screen • ${CallNotificationHelper.statusLabelForState(current)}",
                                isMuted = current.isMuted,
                                isVideo = current.isVideoCall,
                                peerId = current.peerId,
                                avatarUri = current.avatarUri,
                            )
                        if (promoted) {
                            callCoordinator.startScreenShare(data)
                            if (settingsRepository.getSettings().p2pCallAutoPipOnScreenShare &&
                                !isInPictureInPictureModeState &&
                                canMinimizeToPip(current)
                            ) {
                                tryEnterVideoPip()
                            }
                        }
                    }
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockscreenFlags()
        registerPipActionReceiver()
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
                        acceptIncomingWithPermissions(sessionState, permissionController)
                    } else if (!sessionState.isCallInProgress) {
                        pendingAnswerAction = false
                    }
                }
            }

            var ranInitialPrompts by remember { mutableStateOf(false) }
            LaunchedEffect(sessionState.phase, pendingAnswerAction) {
                val isActiveOrDialing =
                    sessionState.isCallInProgress &&
                        sessionState.phase != CallPhase.INCOMING_RINGING
                if (!ranInitialPrompts && !pendingAnswerAction && isActiveOrDialing) {
                    ranInitialPrompts = true
                    runInitialPermissionPrompts(sessionState, permissionController)
                }
            }

            LaunchedEffect(sessionState.phase, sessionState.isVideoCall, isInPictureInPictureModeState) {
                if (sessionState.phase == CallPhase.IDLE) {
                    releaseProximityLock()
                    finishWithFade()
                } else if (sessionState.isCallInProgress && sessionState.phase != CallPhase.INCOMING_RINGING) {
                    if (sessionState.isVideoCall || isInPictureInPictureModeState) {
                        releaseProximityLock()
                    } else {
                        acquireProximityLock()
                    }
                } else {
                    releaseProximityLock()
                }
            }

            LaunchedEffect(
                sessionState.phase,
                sessionState.isVideoCall,
                sessionState.isMuted,
                sessionState.isLocalVideoEnabled,
                isInPictureInPictureModeState,
            ) {
                updatePictureInPictureParams(sessionState)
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
                        acceptIncomingWithPermissions(sessionState, permissionController)
                    },
                    onDecline = { callCoordinator.rejectIncomingCall() },
                    onEndCall = { callCoordinator.endCall() },
                    onDismissEnded = {
                        callCoordinator.dismissEndedCall()
                        finishWithFade()
                    },
                    onToggleMute = { callCoordinator.toggleMute() },
                    onSelectAudioRoute = { route -> callCoordinator.selectAudioRoute(route) },
                    onMinimize = {
                        val enteredPip = canMinimizeToPip(sessionState) && tryEnterVideoPip()
                        if (!enteredPip) {
                            finish()
                        }
                    },
                    hasBluetoothPermission = permissionController.hasBluetoothPermission,
                    onRequestBluetoothPermission = {
                        permissionController.requestBluetooth {
                            callCoordinator.refreshAudioRoutes()
                        }
                    },
                    onSelectAudioDevice = { device -> callCoordinator.selectAudioDevice(device) },
                    hasCameraPermission = permissionController.hasCameraPermission,
                    onRequestCameraPermission = {
                        permissionController.requestCamera {
                            callCoordinator.setLocalVideoEnabled(true)
                        }
                    },
                    onToggleVideo = { callCoordinator.toggleVideo() },
                    onSwitchCamera = { callCoordinator.switchCamera() },
                    onToggleScreenShare = {
                        if (sessionState.isLocalScreenSharing) {
                            callCoordinator.stopScreenShare()
                        } else if (sessionState.phase == CallPhase.ACTIVE && sessionState.isVideoCall) {
                            val projectionManager = getSystemService(MediaProjectionManager::class.java)
                            if (projectionManager != null) {
                                screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
                            }
                        }
                    },
                    isInPictureInPictureMode = isInPictureInPictureModeState,
                    localVideoContent = { modifier, isOverlay ->
                        key(isOverlay) {
                            val mirrorLocal = sessionState.isFrontCamera && !sessionState.isLocalScreenSharing
                            AndroidView(
                                modifier = modifier,
                                factory = { ctx ->
                                    CallVideoSurfaceView(
                                        context = ctx,
                                        eglBaseContext = callCoordinator.getEglBaseContext(),
                                        isOverlay = isOverlay,
                                        mirror = mirrorLocal,
                                    ).also { view ->
                                        view.setScalingType(fitToScreen = sessionState.isLocalScreenSharing)
                                        callCoordinator.attachLocalVideoSink(view.sink)
                                    }
                                },
                                update = { view ->
                                    view.setMirror(sessionState.isFrontCamera && !sessionState.isLocalScreenSharing)
                                    view.setScalingType(fitToScreen = sessionState.isLocalScreenSharing)
                                },
                                onRelease = { view ->
                                    callCoordinator.detachLocalVideoSink(view.sink)
                                    view.release()
                                },
                            )
                        }
                    },
                    remoteVideoContent = { modifier, isOverlay, onFirstFrame ->
                        key(isOverlay) {
                            AndroidView(
                                modifier = modifier,
                                factory = { ctx ->
                                    CallVideoSurfaceView(
                                        context = ctx,
                                        eglBaseContext = callCoordinator.getEglBaseContext(),
                                        isOverlay = isOverlay,
                                        mirror = false,
                                        onFirstFrameRendered = onFirstFrame,
                                    ).also { view ->
                                        view.setScalingType(fitToScreen = sessionState.isRemoteScreenSharing)
                                        callCoordinator.attachRemoteVideoSink(view.sink)
                                    }
                                },
                                update = { view ->
                                    view.setScalingType(fitToScreen = sessionState.isRemoteScreenSharing)
                                },
                                onRelease = { view ->
                                    callCoordinator.detachRemoteVideoSink(view.sink)
                                    view.release()
                                },
                            )
                        }
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureLockscreenFlags()
        if (intent.action == CallNotificationHelper.ACTION_CALL_ANSWER) {
            pendingAnswerAction = true
        }
    }

    override fun onStart() {
        super.onStart()
        callCoordinator.onCallUiForegrounded()
        callCoordinator.setCameraCaptureSuspended(false)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isInPictureInPictureModeState) {
            callCoordinator.setCameraCaptureSuspended(true)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPictureInPictureModeState = isInPictureInPictureMode
        if (!isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            callCoordinator.setCameraCaptureSuspended(true)
        } else if (isInPictureInPictureMode) {
            callCoordinator.setCameraCaptureSuspended(false)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val current = callCoordinator.sessionState.value
        if (!isInPictureInPictureModeState && canMinimizeToPip(current)) {
            tryEnterVideoPip()
        }
    }

    private fun canMinimizeToPip(state: CallSessionState): Boolean =
        state.isVideoCall &&
            state.isCallInProgress &&
            state.phase != CallPhase.INCOMING_RINGING

    private fun acceptIncomingWithPermissions(
        sessionState: CallSessionState,
        permissionController: CallPermissionController,
    ) {
        when {
            permissionController.hasMicrophonePermission &&
                (!sessionState.isVideoCall || permissionController.hasCameraPermission) -> {
                callCoordinator.acceptIncomingCall()
            }
            !permissionController.hasMicrophonePermission && sessionState.isVideoCall -> {
                dismissKeyguardIfNeededForPermissionPrompt()
                permissionController.requestAudioAndCameraAndOptionalBluetooth {
                    callCoordinator.acceptIncomingCall()
                }
            }
            !permissionController.hasMicrophonePermission -> {
                dismissKeyguardIfNeededForPermissionPrompt()
                permissionController.requestMicrophone {
                    callCoordinator.acceptIncomingCall()
                }
            }
            else -> {
                callCoordinator.acceptIncomingCall()
            }
        }
    }

    private fun runInitialPermissionPrompts(
        sessionState: CallSessionState,
        permissionController: CallPermissionController,
    ) {
        val callPrefs = getSharedPreferences(CALL_PREFS_NAME, MODE_PRIVATE)
        val uiPrefs = getSharedPreferences(UI_PREFS_NAME, MODE_PRIVATE)
        val hasPromptedBluetooth = callPrefs.getBoolean(KEY_PROMPTED_BLUETOOTH, false)

        if (!permissionController.hasMicrophonePermission) {
            promptMissingMicrophoneAtLaunch(
                sessionState = sessionState,
                permissionController = permissionController,
                callPrefs = callPrefs,
                uiPrefs = uiPrefs,
            )
        } else if (sessionState.isVideoCall && !permissionController.hasCameraPermission) {
            val shouldDeferCam =
                shouldShowCallPermissionRationaleBeforeRequest(
                    activity = this,
                    uiPrefs = uiPrefs,
                    kind = CallPermissionKind.CAMERA,
                )
            if (!shouldDeferCam) {
                permissionController.requestCamera {
                    callCoordinator.setLocalVideoEnabled(true)
                }
            }
        } else if (!permissionController.hasBluetoothPermission && !hasPromptedBluetooth) {
            callPrefs.edit { putBoolean(KEY_PROMPTED_BLUETOOTH, true) }
            val shouldDeferBt =
                shouldShowCallPermissionRationaleBeforeRequest(
                    activity = this,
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

    private fun promptMissingMicrophoneAtLaunch(
        sessionState: CallSessionState,
        permissionController: CallPermissionController,
        callPrefs: SharedPreferences,
        uiPrefs: SharedPreferences,
    ) {
        val shouldDeferMic =
            shouldShowCallPermissionRationaleBeforeRequest(
                activity = this,
                uiPrefs = uiPrefs,
                kind = CallPermissionKind.MICROPHONE,
            )
        if (!shouldDeferMic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                callPrefs.edit { putBoolean(KEY_PROMPTED_BLUETOOTH, true) }
            }
            if (sessionState.isVideoCall && !permissionController.hasCameraPermission) {
                permissionController.requestAudioAndCameraAndOptionalBluetooth {
                    callCoordinator.refreshAudioRoutes()
                }
            } else {
                permissionController.requestMicrophoneAndOptionalBluetooth {
                    callCoordinator.refreshAudioRoutes()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun acquireProximityLock() {
        if (proximityWakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        if (pm.isWakeLockLevelSupported(32)) { // PROXIMITY_SCREEN_OFF_WAKE_LOCK = 32
            proximityWakeLock = pm.newWakeLock(32, "ZopHop:CallProximityLock")
            proximityWakeLock?.acquire(3 * 60 * 60 * 1000L) // 3 hours max
        }
    }

    private fun releaseProximityLock() {
        if (proximityWakeLock?.isHeld == true) {
            runCatching { proximityWakeLock?.release() }
        }
        proximityWakeLock = null
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterPipActionReceiver()
        releaseProximityLock()
    }

    private fun registerPipActionReceiver() {
        if (isPipReceiverRegistered) return
        val filter =
            IntentFilter().apply {
                addAction(CallPipActions.ACTION_PIP_TOGGLE_MUTE)
                addAction(CallPipActions.ACTION_PIP_TOGGLE_VIDEO)
                addAction(CallPipActions.ACTION_PIP_END_CALL)
            }
        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        isPipReceiverRegistered = true
    }

    private fun unregisterPipActionReceiver() {
        if (!isPipReceiverRegistered) return
        runCatching { unregisterReceiver(pipActionReceiver) }
        isPipReceiverRegistered = false
    }

    private fun updatePictureInPictureParams(state: CallSessionState) {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            return
        }
        val canPip = canMinimizeToPip(state)
        if (!canPip && !isInPictureInPictureModeState) {
            return
        }
        runCatching {
            val params =
                CallPipActions.buildPictureInPictureParams(
                    context = this,
                    state = state,
                    autoEnterEnabled = canPip,
                )
            setPictureInPictureParams(params)
        }
    }

    private fun tryEnterVideoPip(): Boolean {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            return false
        }
        val current = callCoordinator.sessionState.value
        return runCatching {
            val params =
                CallPipActions.buildPictureInPictureParams(
                    context = this,
                    state = current,
                    autoEnterEnabled = canMinimizeToPip(current),
                )
            enterPictureInPictureMode(params)
        }.getOrDefault(false)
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

    private fun dismissKeyguardIfNeededForPermissionPrompt() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val km = getSystemService(KeyguardManager::class.java)
            if (km != null && km.isKeyguardLocked) {
                km.requestDismissKeyguard(this, null)
            }
        }
    }

    private fun finishWithFade() {
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, android.R.anim.fade_out)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, android.R.anim.fade_out)
        }
    }

    companion object {
        private const val CALL_PREFS_NAME = "zophop_call_prefs"
        private const val KEY_PROMPTED_BLUETOOTH = "prompted_bt_connect"
    }
}
