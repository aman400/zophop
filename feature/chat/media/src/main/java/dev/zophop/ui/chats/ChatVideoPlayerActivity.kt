package dev.zophop.ui.chats

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRichPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dedicated YouTube-style video player window with native Android Picture-in-Picture (PiP),
 * landscape fullscreen toggle, auto-enter PiP on Home/Recents swipe (API 31+), and
 * Play/Pause + ±10s RemoteActions inside the floating PiP window.
 */
class ChatVideoPlayerActivity : ComponentActivity() {
    private var payloadState by mutableStateOf(ChatRichPayload())
    private var captionState by mutableStateOf("")
    private var isInPipState by mutableStateOf(false)
    private var isLandscapeLockedState by mutableStateOf(false)
    private var isPlayingState by mutableStateOf(true)
    private var currentPosMsState by mutableLongStateOf(0L)
    private var durationMsState by mutableLongStateOf(0L)
    private var playbackSpeedState by mutableFloatStateOf(1f)
    private var videoSizeState by mutableStateOf(Pair(0, 0))
    private var startPositionMsState by mutableLongStateOf(0L)
    private var pendingCommand by mutableStateOf<PlayerCommand?>(null)

    private var pipReceiverRegistered = false

    private enum class PlayerCommand {
        TOGGLE_PLAY,
        REWIND_10,
        FORWARD_10,
    }

    private val pipActionReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                when (intent?.action) {
                    ACTION_PIP_TOGGLE_PLAY -> pendingCommand = PlayerCommand.TOGGLE_PLAY
                    ACTION_PIP_REWIND -> pendingCommand = PlayerCommand.REWIND_10
                    ACTION_PIP_FORWARD -> pendingCommand = PlayerCommand.FORWARD_10
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        applyImmersiveBars(true)
        registerPipReceiver()
        applyIntent(intent)

        setContent {
            val scope = rememberCoroutineScope()
            val payload = payloadState
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black),
            ) {
                ChatYouTubeVideoPlayer(
                    payload = payload,
                    caption = captionState,
                    isCurrentPage = true,
                    isInPipMode = isInPipState,
                    isFullscreenWindow = true,
                    isLandscape = isLandscapeLockedState,
                    initialPositionMs = startPositionMsState,
                    initialSpeed = playbackSpeedState,
                    externalCommand =
                        when (pendingCommand) {
                            PlayerCommand.TOGGLE_PLAY -> "toggle_play"
                            PlayerCommand.REWIND_10 -> "rewind_10"
                            PlayerCommand.FORWARD_10 -> "forward_10"
                            null -> null
                        },
                    onExternalCommandHandled = { pendingCommand = null },
                    onPlaybackStateChanged = { playing, posMs, durMs, speed, size ->
                        val pipChanged =
                            playing != isPlayingState ||
                                (size.first > 0 && size.second > 0 && size != videoSizeState)
                        isPlayingState = playing
                        currentPosMsState = posMs
                        durationMsState = durMs
                        playbackSpeedState = speed
                        if (size.first > 0 && size.second > 0) {
                            videoSizeState = size
                        }
                        if (pipChanged) {
                            updatePipParamsIfSupported()
                        }
                    },
                    onClose = { finish() },
                    onToggleFullscreen = { _, _ ->
                        val nextLandscape = !isLandscapeLockedState
                        isLandscapeLockedState = nextLandscape
                        requestedOrientation =
                            if (nextLandscape) {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            }
                    },
                    onRequestPip = { _, _ -> enterPipIfSupported() },
                    onOpenExternal = {
                        scope.launch {
                            val exported =
                                withContext(Dispatchers.IO) {
                                    ChatMediaStore.exportDecryptedToShareCache(
                                        this@ChatVideoPlayerActivity,
                                        payload.mediaId,
                                        payload.fileName.ifBlank { "video_${System.currentTimeMillis()}.mp4" },
                                    )
                                }
                            if (exported != null) {
                                ChatAttachmentHelper.openExportedFileWithSystemViewer(
                                    context = this@ChatVideoPlayerActivity,
                                    exported = exported,
                                    fileName = payload.fileName,
                                    mimeType = payload.mimeType,
                                )
                            } else {
                                Toast.makeText(
                                    this@ChatVideoPlayerActivity,
                                    "Video unavailable on device",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                )
            }
        }

        if (intent?.getBooleanExtra(EXTRA_AUTO_ENTER_PIP, false) == true) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed && !isInPictureInPictureMode) {
                    enterPipIfSupported()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_ENTER_PIP, false)) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed && !isInPictureInPictureMode) {
                    enterPipIfSupported()
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val isActivityEligibleForPip = !isInMultiWindowMode && !isFinishing && !isChangingConfigurations
        if (isPlayingState && Build.VERSION.SDK_INT < Build.VERSION_CODES.S && isActivityEligibleForPip) {
            enterPipIfSupported()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipState = isInPictureInPictureMode
        applyImmersiveBars(!isInPictureInPictureMode)
    }

    override fun onDestroy() {
        if (pipReceiverRegistered) {
            runCatching { unregisterReceiver(pipActionReceiver) }
            pipReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun applyIntent(source: Intent?) {
        if (source == null) return
        val mediaId = source.getStringExtra(EXTRA_MEDIA_ID).orEmpty()
        val fileName = source.getStringExtra(EXTRA_FILE_NAME).orEmpty()
        val mimeType = source.getStringExtra(EXTRA_MIME_TYPE).orEmpty().ifBlank { "video/mp4" }
        val width = source.getIntExtra(EXTRA_WIDTH, 0)
        val height = source.getIntExtra(EXTRA_HEIGHT, 0)
        val durationMs = source.getLongExtra(EXTRA_DURATION_MS, 0L)
        payloadState =
            ChatRichPayload(
                mediaId = mediaId,
                fileName = fileName,
                mimeType = mimeType,
                width = width,
                height = height,
                durationMs = durationMs,
            )
        captionState = source.getStringExtra(EXTRA_CAPTION).orEmpty()
        startPositionMsState = source.getLongExtra(EXTRA_START_POS_MS, 0L).coerceAtLeast(0L)
        playbackSpeedState = source.getFloatExtra(EXTRA_PLAYBACK_SPEED, 1f).coerceIn(0.5f, 2f)
        videoSizeState = width to height
        durationMsState = durationMs
        updatePipParamsIfSupported()
    }

    private fun registerPipReceiver() {
        if (pipReceiverRegistered) return
        val filter =
            IntentFilter().apply {
                addAction(ACTION_PIP_TOGGLE_PLAY)
                addAction(ACTION_PIP_REWIND)
                addAction(ACTION_PIP_FORWARD)
            }
        ContextCompat.registerReceiver(this, pipActionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        pipReceiverRegistered = true
    }

    private fun canUsePip(): Boolean =
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun buildPipParams(): PictureInPictureParams {
        val (w, h) = videoSizeState
        val ratio =
            if (w > 0 && h > 0) {
                val raw = w.toFloat() / h.toFloat()
                when {
                    raw < 0.42f -> Rational(42, 100)
                    raw > 2.35f -> Rational(235, 100)
                    else -> Rational(w, h)
                }
            } else {
                Rational(16, 9)
            }
        val playPauseAction =
            RemoteAction(
                Icon.createWithResource(
                    this,
                    if (isPlayingState) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                ),
                if (isPlayingState) "Pause" else "Play",
                if (isPlayingState) "Pause video" else "Play video",
                PendingIntent.getBroadcast(
                    this,
                    REQ_TOGGLE_PLAY,
                    Intent(ACTION_PIP_TOGGLE_PLAY).setPackage(packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        val rewindAction =
            RemoteAction(
                Icon.createWithResource(this, android.R.drawable.ic_media_rew),
                "Rewind 10s",
                "Rewind 10 seconds",
                PendingIntent.getBroadcast(
                    this,
                    REQ_REWIND,
                    Intent(ACTION_PIP_REWIND).setPackage(packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        val forwardAction =
            RemoteAction(
                Icon.createWithResource(this, android.R.drawable.ic_media_ff),
                "Forward 10s",
                "Forward 10 seconds",
                PendingIntent.getBroadcast(
                    this,
                    REQ_FORWARD,
                    Intent(ACTION_PIP_FORWARD).setPackage(packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        val builder =
            PictureInPictureParams
                .Builder()
                .setAspectRatio(ratio)
                .setActions(listOf(rewindAction, playPauseAction, forwardAction))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(isPlayingState)
        }
        return builder.build()
    }

    private fun updatePipParamsIfSupported() {
        if (!canUsePip()) return
        runCatching { setPictureInPictureParams(buildPipParams()) }
    }

    private fun enterPipIfSupported() {
        if (!canUsePip()) {
            Toast.makeText(this, "Picture-in-Picture is not supported on this device", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            enterPictureInPictureMode(buildPipParams())
        }.onFailure {
            Toast.makeText(this, "Unable to enter Picture-in-Picture", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyImmersiveBars(hide: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hide) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    companion object {
        private const val EXTRA_MEDIA_ID = "extra_media_id"
        private const val EXTRA_FILE_NAME = "extra_file_name"
        private const val EXTRA_MIME_TYPE = "extra_mime_type"
        private const val EXTRA_CAPTION = "extra_caption"
        private const val EXTRA_WIDTH = "extra_width"
        private const val EXTRA_HEIGHT = "extra_height"
        private const val EXTRA_DURATION_MS = "extra_duration_ms"
        private const val EXTRA_START_POS_MS = "extra_start_pos_ms"
        private const val EXTRA_PLAYBACK_SPEED = "extra_playback_speed"
        private const val EXTRA_AUTO_ENTER_PIP = "extra_auto_enter_pip"

        private const val ACTION_PIP_TOGGLE_PLAY = "dev.zophop.action.PIP_TOGGLE_PLAY"
        private const val ACTION_PIP_REWIND = "dev.zophop.action.PIP_REWIND_10"
        private const val ACTION_PIP_FORWARD = "dev.zophop.action.PIP_FORWARD_10"
        private const val REQ_TOGGLE_PLAY = 101
        private const val REQ_REWIND = 102
        private const val REQ_FORWARD = 103

        fun createIntent(
            context: Context,
            payload: ChatRichPayload,
            caption: String = "",
            startPositionMs: Long = 0L,
            playbackSpeed: Float = 1f,
            autoEnterPip: Boolean = false,
        ): Intent =
            Intent(context, ChatVideoPlayerActivity::class.java).apply {
                putExtra(EXTRA_MEDIA_ID, payload.mediaId)
                putExtra(EXTRA_FILE_NAME, payload.fileName)
                putExtra(EXTRA_MIME_TYPE, payload.mimeType)
                putExtra(EXTRA_CAPTION, caption)
                putExtra(EXTRA_WIDTH, payload.width)
                putExtra(EXTRA_HEIGHT, payload.height)
                putExtra(EXTRA_DURATION_MS, payload.durationMs)
                putExtra(EXTRA_START_POS_MS, startPositionMs)
                putExtra(EXTRA_PLAYBACK_SPEED, playbackSpeed)
                putExtra(EXTRA_AUTO_ENTER_PIP, autoEnterPip)
            }
    }
}
