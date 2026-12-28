package dev.zophop.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.zophop.data.ChatRichContentFormatter
import javafx.application.Platform
import javafx.embed.swing.JFXPanel
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.media.Media
import javafx.scene.media.MediaPlayer
import javafx.scene.media.MediaView
import javafx.util.Duration
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

internal object DesktopJavaFxSupport {
    private val initialized = AtomicBoolean(false)
    @Volatile
    private var available = false

    fun isAvailable(): Boolean {
        if (initialized.compareAndSet(false, true)) {
            available =
                runCatching {
                    val latch = CountDownLatch(1)
                    if (SwingUtilities.isEventDispatchThread()) {
                        JFXPanel()
                        Platform.setImplicitExit(false)
                        latch.countDown()
                    } else {
                        SwingUtilities.invokeLater {
                            runCatching {
                                JFXPanel()
                                Platform.setImplicitExit(false)
                            }
                            latch.countDown()
                        }
                        latch.await(5, TimeUnit.SECONDS)
                    }
                    true
                }.getOrDefault(false)
        }
        return available
    }
}

@Composable
internal fun DesktopEmbeddedVideoPlayer(
    file: File,
    fallbackThumbnail: ImageBitmap? = null,
    compactMode: Boolean = false,
    onOpenExternal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val jfxReady = remember { DesktopJavaFxSupport.isAvailable() }
    if (!jfxReady || !file.exists()) {
        DesktopVideoUnavailableFallback(
            file = file,
            fallbackThumbnail = fallbackThumbnail,
            compactMode = compactMode,
            onOpenExternal = onOpenExternal,
            modifier = modifier,
        )
        return
    }

    var isPlaying by remember(file.absolutePath) { mutableStateOf(false) }
    var isMuted by remember(file.absolutePath) { mutableStateOf(false) }
    var playbackRate by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var currentTimeMs by remember(file.absolutePath) { mutableLongStateOf(0L) }
    var totalTimeMs by remember(file.absolutePath) { mutableLongStateOf(0L) }
    var isPreparing by remember(file.absolutePath) { mutableStateOf(true) }
    var hasError by remember(file.absolutePath) { mutableStateOf(false) }
    var mediaPlayerRef by remember(file.absolutePath) { mutableStateOf<MediaPlayer?>(null) }

    val jfxPanel =
        remember(file.absolutePath) {
            JFXPanel()
        }

    LaunchedEffect(file.absolutePath) {
        isPreparing = true
        hasError = false
        Platform.runLater {
            runCatching {
                val media = Media(file.toURI().toString())
                val player = MediaPlayer(media)
                val mediaView = MediaView(player).apply { isPreserveRatio = true }
                val root =
                    StackPane(mediaView).apply {
                        style = "-fx-background-color: #0F0F0F;"
                    }
                val scene = Scene(root, javafx.scene.paint.Color.rgb(15, 15, 15))
                mediaView.fitWidthProperty().bind(scene.widthProperty())
                mediaView.fitHeightProperty().bind(scene.heightProperty())
                jfxPanel.scene = scene

                player.setOnReady {
                    totalTimeMs = player.totalDuration.toMillis().toLong().coerceAtLeast(0L)
                    isPreparing = false
                    player.play()
                    isPlaying = true
                }
                player.setOnPlaying { isPlaying = true }
                player.setOnPaused { isPlaying = false }
                player.setOnEndOfMedia {
                    player.seek(Duration.ZERO)
                    player.pause()
                    isPlaying = false
                    currentTimeMs = 0L
                }
                player.setOnError {
                    hasError = true
                    isPreparing = false
                }
                mediaPlayerRef = player
            }.onFailure {
                hasError = true
                isPreparing = false
            }
        }

        while (true) {
            val mp = mediaPlayerRef
            if (mp != null && !hasError) {
                Platform.runLater {
                    runCatching {
                        val t = mp.currentTime.toMillis().toLong()
                        if (t >= 0L) currentTimeMs = t
                        val len = mp.totalDuration.toMillis().toLong()
                        if (len > 0L) totalTimeMs = len
                    }
                }
            }
            delay(200)
        }
    }

    DisposableEffect(file.absolutePath) {
        onDispose {
            val mp = mediaPlayerRef
            if (mp != null) {
                Platform.runLater {
                    runCatching {
                        mp.stop()
                        mp.dispose()
                    }
                }
            }
        }
    }

    if (hasError) {
        DesktopVideoUnavailableFallback(
            file = file,
            fallbackThumbnail = fallbackThumbnail,
            compactMode = compactMode,
            onOpenExternal = onOpenExternal,
            modifier = modifier,
        )
        return
    }

    val ytRed = Color(0xFFFF0033)

    Column(modifier = modifier.background(Color(0xFF0F0F0F))) {
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            SwingPanel(
                background = Color(0xFF0F0F0F),
                factory = { jfxPanel },
                modifier = Modifier.fillMaxSize(),
            )
            if (isPreparing) {
                if (fallbackThumbnail != null) {
                    Image(
                        bitmap = fallbackThumbnail,
                        contentDescription = file.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                CircularProgressIndicator(color = Color.White)
            }
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .padding(horizontal = if (compactMode) 8.dp else 16.dp, vertical = if (compactMode) 4.dp else 8.dp),
        ) {
            val maxDur = totalTimeMs.coerceAtLeast(1L).toFloat()
            Slider(
                value = currentTimeMs.toFloat().coerceIn(0f, maxDur),
                onValueChange = { next ->
                    currentTimeMs = next.toLong()
                    mediaPlayerRef?.let { mp ->
                        Platform.runLater { runCatching { mp.seek(Duration.millis(next.toDouble())) } }
                    }
                },
                valueRange = 0f..maxDur,
                colors =
                    SliderDefaults.colors(
                        thumbColor = ytRed,
                        activeTrackColor = ytRed,
                        inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                    ),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = {
                        mediaPlayerRef?.let { mp ->
                            Platform.runLater {
                                if (isPlaying) mp.pause() else mp.play()
                            }
                        }
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                    )
                }
                if (!compactMode) {
                    IconButton(
                        onClick = {
                            val next = (currentTimeMs - 10_000L).coerceAtLeast(0L)
                            currentTimeMs = next
                            mediaPlayerRef?.let { mp ->
                                Platform.runLater { runCatching { mp.seek(Duration.millis(next.toDouble())) } }
                            }
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "Back 10s", tint = Color.White)
                    }
                    IconButton(
                        onClick = {
                            val next = (currentTimeMs + 10_000L).coerceAtMost(totalTimeMs.coerceAtLeast(0L))
                            currentTimeMs = next
                            mediaPlayerRef?.let { mp ->
                                Platform.runLater { runCatching { mp.seek(Duration.millis(next.toDouble())) } }
                            }
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "Forward 10s", tint = Color.White)
                    }
                }
                IconButton(
                    onClick = {
                        val nextMute = !isMuted
                        isMuted = nextMute
                        mediaPlayerRef?.let { mp -> Platform.runLater { mp.isMute = nextMute } }
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (isMuted) "Unmute" else "Mute",
                        tint = Color.White,
                    )
                }
                Text(
                    "${ChatRichContentFormatter.formatAudioDuration(currentTimeMs)} / " +
                        ChatRichContentFormatter.formatAudioDuration(totalTimeMs),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(Modifier.weight(1f))
                if (!compactMode) {
                    val speeds = listOf(0.5f, 1f, 1.25f, 1.5f, 2f)
                    TextButton(
                        onClick = {
                            val idx = speeds.indexOf(playbackRate)
                            val next = speeds[(idx + 1) % speeds.size]
                            playbackRate = next
                            mediaPlayerRef?.let { mp -> Platform.runLater { mp.rate = next.toDouble() } }
                        },
                    ) {
                        Text(
                            if (playbackRate == 1f) "1×" else "${playbackRate}×",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                IconButton(onClick = onOpenExternal, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open external", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun DesktopVideoUnavailableFallback(
    file: File,
    fallbackThumbnail: ImageBitmap?,
    compactMode: Boolean,
    onOpenExternal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ytRed = Color(0xFFFF0033)
    Box(
        modifier = modifier.background(Color(0xFF0F0F0F)),
        contentAlignment = Alignment.Center,
    ) {
        if (fallbackThumbnail != null) {
            Image(
                bitmap = fallbackThumbnail,
                contentDescription = file.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Default.Videocam,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.35f),
                modifier = Modifier.size(if (compactMode) 48.dp else 72.dp),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier =
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Button(
                onClick = onOpenExternal,
                colors = ButtonDefaults.buttonColors(containerColor = ytRed, contentColor = Color.White),
                shape = CircleShape,
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open in System Player", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

internal class DesktopJfxAudioPlayer(
    private val onFinished: () -> Unit = {},
    private val onError: () -> Unit = {},
) {
    @Volatile
    private var mediaPlayer: MediaPlayer? = null
    @Volatile
    private var playing = false
    @Volatile
    private var positionMs = 0L
    @Volatile
    private var durationMs = 0L

    val isReady: Boolean get() = DesktopJavaFxSupport.isAvailable()

    fun play(file: File): Boolean {
        if (!isReady || !file.exists()) return false
        release()
        Platform.runLater {
            runCatching {
                val mp = MediaPlayer(Media(file.toURI().toString()))
                mp.setOnReady {
                    durationMs = mp.totalDuration.toMillis().toLong().coerceAtLeast(0L)
                    mp.play()
                    playing = true
                }
                mp.setOnPlaying { playing = true }
                mp.setOnPaused { playing = false }
                mp.setOnEndOfMedia {
                    mp.seek(Duration.ZERO)
                    mp.pause()
                    playing = false
                    positionMs = 0L
                    onFinished()
                }
                mp.setOnError {
                    playing = false
                    onError()
                }
                mediaPlayer = mp
            }.onFailure {
                playing = false
                onError()
            }
        }
        return true
    }

    fun pause() {
        val mp = mediaPlayer ?: return
        Platform.runLater { runCatching { mp.pause() } }
        playing = false
    }

    fun resume() {
        val mp = mediaPlayer ?: return
        Platform.runLater { runCatching { mp.play() } }
        playing = true
    }

    fun seekToMs(timeMs: Long) {
        val mp = mediaPlayer ?: return
        positionMs = timeMs
        Platform.runLater { runCatching { mp.seek(Duration.millis(timeMs.toDouble())) } }
    }

    fun refreshStats(): Pair<Long, Long> {
        val mp = mediaPlayer
        if (mp != null) {
            Platform.runLater {
                runCatching {
                    val t = mp.currentTime.toMillis().toLong()
                    if (t >= 0L) positionMs = t
                    val len = mp.totalDuration.toMillis().toLong()
                    if (len > 0L) durationMs = len
                }
            }
        }
        return positionMs to durationMs
    }

    fun isPlaying(): Boolean = playing

    fun release() {
        val mp = mediaPlayer
        mediaPlayer = null
        playing = false
        if (mp != null) {
            Platform.runLater {
                runCatching {
                    mp.stop()
                    mp.dispose()
                }
            }
        }
    }
}

@Composable
internal fun DesktopEmbeddedAudioPlayer(
    file: File,
    onOpenExternal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isPlaying by remember(file.absolutePath) { mutableStateOf(false) }
    var hasError by remember(file.absolutePath) { mutableStateOf(false) }
    var currentTimeMs by remember(file.absolutePath) { mutableLongStateOf(0L) }
    var totalTimeMs by remember(file.absolutePath) { mutableLongStateOf(0L) }
    var started by remember(file.absolutePath) { mutableStateOf(false) }

    val jfxPlayer =
        remember(file.absolutePath) {
            DesktopJfxAudioPlayer(
                onFinished = {
                    isPlaying = false
                    currentTimeMs = 0L
                },
                onError = {
                    hasError = true
                    isPlaying = false
                },
            )
        }

    LaunchedEffect(file.absolutePath, isPlaying) {
        while (jfxPlayer.isReady && isPlaying && !hasError) {
            val (pos, dur) = jfxPlayer.refreshStats()
            currentTimeMs = pos
            if (dur > 0L) totalTimeMs = dur
            isPlaying = jfxPlayer.isPlaying()
            delay(200)
        }
    }

    DisposableEffect(file.absolutePath) {
        onDispose { jfxPlayer.release() }
    }

    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier =
                Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.AudioFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(44.dp),
            )
        }
        if (!jfxPlayer.isReady || !file.exists() || hasError) {
            Button(onClick = onOpenExternal) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open in System Player")
            }
        } else {
            Button(
                onClick = {
                    if (!started) {
                        started = jfxPlayer.play(file)
                        isPlaying = started
                    } else if (isPlaying) {
                        jfxPlayer.pause()
                        isPlaying = false
                    } else {
                        jfxPlayer.resume()
                        isPlaying = true
                    }
                },
            ) {
                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (isPlaying) "Pause" else "Play")
            }
            val maxDur = totalTimeMs.coerceAtLeast(1L).toFloat()
            Column(modifier = Modifier.fillMaxWidth(0.7f)) {
                Slider(
                    value = currentTimeMs.toFloat().coerceIn(0f, maxDur),
                    onValueChange = { next ->
                        currentTimeMs = next.toLong()
                        jfxPlayer.seekToMs(next.toLong())
                    },
                    valueRange = 0f..maxDur,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(ChatRichContentFormatter.formatAudioDuration(currentTimeMs), style = MaterialTheme.typography.labelSmall)
                    Text(ChatRichContentFormatter.formatAudioDuration(totalTimeMs), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
