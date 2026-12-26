package dev.zophop.ui.chats

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.os.Build
import android.os.SystemClock
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

data class AudioRecordingSnapshot(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val elapsedMs: Long = 0L,
    val liveAmplitudes: List<Int> = emptyList(),
    val reachedLimit: Boolean = false,
)

data class AudioPlaybackState(
    val activeMediaId: String? = null,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val errorMessage: String? = null,
)

enum class VoiceRecordUiMode {
    IDLE,
    HOLD_RECORDING,
    LOCKED,
}

class ChatAudioRecorder(
    context: Context,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext ?: context
    private val audioManager by lazy {
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    private val stateLock = Any()

    @Volatile
    private var activeSessionToken: Long = 0L

    private val _snapshot = MutableStateFlow(AudioRecordingSnapshot())
    val snapshot: StateFlow<AudioRecordingSnapshot> = _snapshot.asStateFlow()

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var meterJob: Job? = null
    private var activeSegmentStartElapsedMs: Long = 0L
    private var accumulatedDurationMs: Long = 0L
    private val collectedAmplitudes = mutableListOf<Int>()
    private var audioFocusRequest: AudioFocusRequest? = null
    private var onLimitReachedCallback: ((AttachmentPrepResult<PreparedMediaAttachment>) -> Unit)? = null
    private val cleanupScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    fun prepareStartToken(): Long =
        synchronized(stateLock) {
            activeSessionToken += 1L
            activeSessionToken
        }

    suspend fun startAsync(
        sessionToken: Long = prepareStartToken(),
        onAutoLimitReached: ((AttachmentPrepResult<PreparedMediaAttachment>) -> Unit)? = null,
    ): Result<Unit> =
        withContext(ioDispatcher) {
            startInternal(sessionToken, onAutoLimitReached)
        }

    fun start(
        onAutoLimitReached: ((AttachmentPrepResult<PreparedMediaAttachment>) -> Unit)? = null,
    ): Result<Unit> = startInternal(prepareStartToken(), onAutoLimitReached)

    private fun startInternal(
        sessionToken: Long,
        onAutoLimitReached: ((AttachmentPrepResult<PreparedMediaAttachment>) -> Unit)? = null,
    ): Result<Unit> =
        synchronized(stateLock) {
            if (sessionToken != activeSessionToken) {
                return@synchronized Result.success(Unit)
            }
            val staleCleanup = cancelLocked(invalidateToken = false)
            disposeRecorderResources(staleCleanup.rec, staleCleanup.file, staleCleanup.focusRequest)
            val tmpDir = File(appContext.cacheDir, TMP_VOICE_DIR).apply { if (!exists()) mkdirs() }
            val file = File(tmpDir, "voice_${UUID.randomUUID()}.m4a")
            val mediaRecorder = createMediaRecorder(appContext)
            runCatching {
                mediaRecorder.apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioChannels(1)
                    setAudioSamplingRate(AUDIO_SAMPLE_RATE_HZ)
                    setAudioEncodingBitRate(AUDIO_BITRATE_BPS)
                    setMaxFileSize(ChatRichLimits.MAX_AUDIO_ATTACHMENT_BYTES.toLong())
                    setMaxDuration(MAX_RECORDING_DURATION_MS.toInt())
                    setOutputFile(file.absolutePath)
                    setOnInfoListener { _, what, _ ->
                        if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED ||
                            what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED
                        ) {
                            handleLimitReached()
                        }
                    }
                    prepare()
                    start()
                }
                requestTransientAudioFocus()
                recorder = mediaRecorder
                outputFile = file
                onLimitReachedCallback = onAutoLimitReached
                accumulatedDurationMs = 0L
                activeSegmentStartElapsedMs = SystemClock.elapsedRealtime()
                collectedAmplitudes.clear()
                _snapshot.value = AudioRecordingSnapshot(isRecording = true, isPaused = false, elapsedMs = 0L)
                startMeterLoop()
            }.onFailure {
                runCatching { mediaRecorder.reset() }
                runCatching { mediaRecorder.release() }
                file.delete()
                val req = audioFocusRequest
                audioFocusRequest = null
                abandonAudioFocusRequest(req)
                recorder = null
                outputFile = null
                _snapshot.value = AudioRecordingSnapshot()
            }
        }

    suspend fun pauseAndReadPreviewAsync(): Pair<ByteArray, Long>? =
        withContext(ioDispatcher) {
            if (pause()) readPausedPreviewBytes() else null
        }

    fun pause(): Boolean =
        synchronized(stateLock) {
            val rec = recorder ?: return false
            if (!_snapshot.value.isRecording || _snapshot.value.isPaused) return false
            runCatching {
                rec.pause()
                accumulatedDurationMs = currentElapsedMs()
                meterJob?.cancel()
                meterJob = null
                val req = audioFocusRequest
                audioFocusRequest = null
                abandonAudioFocusRequest(req)
                _snapshot.value =
                    _snapshot.value.copy(
                        isPaused = true,
                        elapsedMs = accumulatedDurationMs,
                    )
                true
            }.getOrDefault(false)
        }

    suspend fun resumeAsync(): Boolean =
        withContext(ioDispatcher) {
            resume()
        }

    fun resume(): Boolean =
        synchronized(stateLock) {
            val rec = recorder ?: return false
            if (!_snapshot.value.isRecording || !_snapshot.value.isPaused) return false
            runCatching {
                requestTransientAudioFocus()
                rec.resume()
                activeSegmentStartElapsedMs = SystemClock.elapsedRealtime()
                _snapshot.value = _snapshot.value.copy(isPaused = false)
                startMeterLoop()
                true
            }.getOrDefault(false)
        }

    fun readPausedPreviewBytes(): Pair<ByteArray, Long>? =
        synchronized(stateLock) {
            val file = outputFile ?: return null
            if (!file.exists()) return null
            val bytes = runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
            bytes to _snapshot.value.elapsedMs
        }

    suspend fun finishAndPrepareAsync(): AttachmentPrepResult<PreparedMediaAttachment> =
        withContext(ioDispatcher) {
            finishAndPrepare()
        }

    fun finishAndPrepare(): AttachmentPrepResult<PreparedMediaAttachment> {
        val totalElapsed: Long
        val rec: MediaRecorder?
        val file: File?
        val focusReq: AudioFocusRequest?
        val amplitudesSnapshot: List<Int>
        synchronized(stateLock) {
            activeSessionToken += 1L
            meterJob?.cancel()
            meterJob = null
            totalElapsed = currentElapsedMs()
            rec = recorder
            file = outputFile
            focusReq = audioFocusRequest
            amplitudesSnapshot = collectedAmplitudes.toList()
            recorder = null
            outputFile = null
            audioFocusRequest = null
            onLimitReachedCallback = null
            _snapshot.value = AudioRecordingSnapshot()
        }
        abandonAudioFocusRequest(focusReq)

        if (rec == null || file == null) {
            return AttachmentPrepResult.Failure("No active voice recording")
        }

        val stopResult =
            runCatching {
                rec.stop()
            }
        runCatching { rec.reset() }
        runCatching { rec.release() }

        val result =
            if (stopResult.isFailure || !file.exists()) {
                AttachmentPrepResult.Failure("Voice recording could not be saved")
            } else {
                buildPreparedAttachment(file, totalElapsed, amplitudesSnapshot)
            }
        file.delete()
        return result
    }

    suspend fun cancelAsync() {
        withContext(ioDispatcher) {
            cancel()
        }
    }

    fun cancel() {
        val cleanup =
            synchronized(stateLock) {
                cancelLocked(invalidateToken = true)
            }
        disposeRecorderResources(cleanup.rec, cleanup.file, cleanup.focusRequest)
    }

    private data class RecorderCleanup(
        val rec: MediaRecorder?,
        val file: File?,
        val focusRequest: AudioFocusRequest?,
    )

    private fun cancelLocked(invalidateToken: Boolean): RecorderCleanup {
        if (invalidateToken) {
            activeSessionToken += 1L
        }
        meterJob?.cancel()
        meterJob = null
        onLimitReachedCallback = null
        val rec = recorder
        val file = outputFile
        val focusReq = audioFocusRequest
        recorder = null
        outputFile = null
        audioFocusRequest = null
        accumulatedDurationMs = 0L
        collectedAmplitudes.clear()
        _snapshot.value = AudioRecordingSnapshot()
        return RecorderCleanup(rec, file, focusReq)
    }

    private fun disposeRecorderResources(
        rec: MediaRecorder?,
        file: File?,
        focusRequest: AudioFocusRequest?,
    ) {
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.reset() }
            runCatching { rec.release() }
        }
        file?.delete()
        abandonAudioFocusRequest(focusRequest)
    }

    fun release() {
        val cleanup =
            synchronized(stateLock) {
                cancelLocked(invalidateToken = true)
            }
        if (cleanup.rec != null || cleanup.file != null || cleanup.focusRequest != null) {
            cleanupScope.launch {
                disposeRecorderResources(cleanup.rec, cleanup.file, cleanup.focusRequest)
            }
        }
    }

    private fun handleLimitReached() {
        val callback = synchronized(stateLock) { onLimitReachedCallback }
        _snapshot.value = _snapshot.value.copy(reachedLimit = true)
        if (callback != null) {
            scope.launch(ioDispatcher) {
                val prepared = finishAndPrepare()
                callback(prepared)
            }
        } else {
            scope.launch(ioDispatcher) {
                pause()
            }
        }
    }

    private fun buildPreparedAttachment(
        file: File,
        fallbackElapsedMs: Long,
        amplitudesSnapshot: List<Int>,
    ): AttachmentPrepResult<PreparedMediaAttachment> {
        val bytes = runCatching { file.readBytes() }.getOrNull()
        return when {
            bytes == null || bytes.isEmpty() ->
                AttachmentPrepResult.Failure("Recorded audio was empty")
            bytes.size > ChatRichLimits.MAX_IN_MEMORY_ATTACHMENT_BYTES ->
                AttachmentPrepResult.Failure("Voice message exceeds maximum transfer limit")
            else -> {
                val measuredDuration = probeAudioDurationMs(file)
                val finalDuration =
                    if (measuredDuration > 0L) measuredDuration else fallbackElapsedMs.coerceAtLeast(0L)
                val waveform = downsampleWaveform(amplitudesSnapshot, TARGET_WAVEFORM_BARS)
                val payload =
                    ChatRichPayload(
                        mediaId = UUID.randomUUID().toString(),
                        fileName = "voice_${System.currentTimeMillis()}.m4a",
                        mimeType = AUDIO_MIME_TYPE,
                        sizeBytes = bytes.size.toLong(),
                        sha256 = ChatRichContentCodec.sha256Hex(bytes),
                        durationMs = finalDuration,
                        waveformSamples = waveform,
                    )
                AttachmentPrepResult.Success(
                    PreparedMediaAttachment(
                        payload = payload,
                        mediaBytes = bytes,
                    ),
                )
            }
        }
    }

    private fun probeAudioDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            runCatching {
                retriever.setDataSource(file.absolutePath)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            }.getOrDefault(0L)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun currentElapsedMs(): Long =
        if (_snapshot.value.isRecording && !_snapshot.value.isPaused) {
            accumulatedDurationMs + (SystemClock.elapsedRealtime() - activeSegmentStartElapsedMs).coerceAtLeast(0L)
        } else {
            accumulatedDurationMs
        }

    private fun startMeterLoop() {
        meterJob?.cancel()
        meterJob =
            scope.launch(ioDispatcher) {
                while (isActive && _snapshot.value.isRecording && !_snapshot.value.isPaused) {
                    val rawAmp = synchronized(stateLock) { runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0) }
                    val normalized = normalizeAmplitude(rawAmp)
                    val elapsed: Long
                    val recent: List<Int>
                    synchronized(stateLock) {
                        collectedAmplitudes.add(normalized)
                        elapsed = currentElapsedMs()
                        recent = collectedAmplitudes.takeLast(LIVE_BAR_COUNT)
                    }
                    _snapshot.value =
                        _snapshot.value.copy(
                            elapsedMs = elapsed,
                            liveAmplitudes = recent,
                        )
                    if (elapsed >= MAX_RECORDING_DURATION_MS) {
                        handleLimitReached()
                        break
                    }
                    delay(METER_POLL_INTERVAL_MS.milliseconds)
                }
            }
    }

    private fun requestTransientAudioFocus() {
        val manager = audioManager ?: return
        val attrs =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        val request =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .build()
        audioFocusRequest = request
        runCatching { manager.requestAudioFocus(request) }
    }

    private fun abandonAudioFocusRequest(request: AudioFocusRequest?) {
        val manager = audioManager ?: return
        if (request != null) {
            runCatching { manager.abandonAudioFocusRequest(request) }
        }
    }

    companion object {
        const val MIN_VALID_RECORDING_MS = 600L
        const val MAX_RECORDING_DURATION_MS = 3L * 60L * 1000L
        const val AUDIO_MIME_TYPE = "audio/mp4"
        private const val AUDIO_SAMPLE_RATE_HZ = 22_050
        private const val AUDIO_BITRATE_BPS = 24_000
        private const val METER_POLL_INTERVAL_MS = 60L
        private const val TARGET_WAVEFORM_BARS = 40
        private const val LIVE_BAR_COUNT = 28
        private const val MAX_RECORDER_AMPLITUDE = 32_767f
        private const val TMP_VOICE_DIR = "chat_voice_tmp"

        @Suppress("DEPRECATION")
        private fun createMediaRecorder(context: Context): MediaRecorder =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                MediaRecorder()
            }

        internal fun normalizeAmplitude(rawAmplitude: Int): Int {
            if (rawAmplitude <= 0) return 8
            val linear = (rawAmplitude.toFloat() / MAX_RECORDER_AMPLITUDE).coerceIn(0f, 1f)
            val curved = kotlin.math.sqrt(linear.toDouble()).toFloat()
            return (10f + curved * 90f).roundToInt().coerceIn(8, 100)
        }

        internal fun downsampleWaveform(
            samples: List<Int>,
            targetCount: Int = TARGET_WAVEFORM_BARS,
        ): List<Int> {
            val safeTarget = targetCount.coerceIn(8, ChatRichLimits.MAX_AUDIO_WAVEFORM_SAMPLES)
            return when {
                samples.isEmpty() -> List(safeTarget) { 18 }
                samples.size == safeTarget -> samples.map { it.coerceIn(8, 100) }
                samples.size < safeTarget ->
                    List(safeTarget) { idx ->
                        val srcIdx = ((idx.toFloat() / safeTarget) * samples.size).toInt().coerceIn(0, samples.lastIndex)
                        samples[srcIdx].coerceIn(8, 100)
                    }
                else -> {
                    val bucketSize = samples.size.toFloat() / safeTarget.toFloat()
                    List(safeTarget) { bucket ->
                        val start = (bucket * bucketSize).toInt().coerceIn(0, samples.lastIndex)
                        val end = (((bucket + 1) * bucketSize).toInt()).coerceIn(start + 1, samples.size)
                        var peak = 0
                        for (i in start until end) {
                            if (samples[i] > peak) peak = samples[i]
                        }
                        peak.coerceIn(8, 100)
                    }
                }
            }
        }
    }
}

class ChatAudioPlayerController(
    context: Context,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext ?: context
    private val audioManager by lazy {
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    private val controllerScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val cleanupScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val playerMutex = Mutex()

    private val _playbackState = MutableStateFlow(AudioPlaybackState())
    val playbackState: StateFlow<AudioPlaybackState> = _playbackState.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null
    private var loadJob: Job? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var playbackToken: Long = 0L

    fun togglePlayPause(
        mediaId: String,
        knownDurationMs: Long = 0L,
    ) {
        if (mediaId.isBlank()) return
        controllerScope.launch {
            playerMutex.withLock {
                val current = _playbackState.value
                if (current.activeMediaId == mediaId && mediaPlayer != null) {
                    if (current.isPlaying) {
                        pauseCurrentLocked()
                    } else {
                        resumeCurrentLocked()
                    }
                } else {
                    startFromEncryptedStoreLocked(mediaId, knownDurationMs)
                }
            }
        }
    }

    fun togglePlayPausePreview(
        bytes: ByteArray,
        knownDurationMs: Long = 0L,
    ) {
        controllerScope.launch {
            playerMutex.withLock {
                val current = _playbackState.value
                if (current.activeMediaId == DRAFT_PREVIEW_MEDIA_ID && mediaPlayer != null) {
                    if (current.isPlaying) {
                        pauseCurrentLocked()
                    } else {
                        resumeCurrentLocked()
                    }
                } else {
                    stopInternalLocked(resetSpeed = false)
                    val token = ++playbackToken
                    _playbackState.value =
                        AudioPlaybackState(
                            activeMediaId = DRAFT_PREVIEW_MEDIA_ID,
                            isLoading = true,
                            durationMs = knownDurationMs,
                            speed = current.speed,
                        )
                    prepareAndStartPlayerLocked(
                        mediaId = DRAFT_PREVIEW_MEDIA_ID,
                        expectedToken = token,
                        bytes = bytes,
                        fallbackDurationMs = knownDurationMs,
                        speed = current.speed,
                    )
                }
            }
        }
    }

    fun seekToFraction(
        mediaId: String,
        fraction: Float,
    ) {
        controllerScope.launch {
            playerMutex.withLock {
                val player = mediaPlayer
                if (player != null && _playbackState.value.activeMediaId == mediaId) {
                    val total =
                        _playbackState.value.durationMs.takeIf { it > 0L }
                            ?: runCatching { player.duration.toLong() }.getOrDefault(0L)
                    if (total > 0L) {
                        val targetMs = (total * fraction.coerceIn(0f, 1f)).toLong().coerceIn(0L, total)
                        runCatching {
                            player.seekTo(targetMs.toInt())
                            _playbackState.value = _playbackState.value.copy(positionMs = targetMs)
                        }
                    }
                }
            }
        }
    }

    fun cycleSpeed() {
        controllerScope.launch {
            playerMutex.withLock {
                val currentSpeed = _playbackState.value.speed
                val nextSpeed =
                    when {
                        currentSpeed < 1.25f -> 1.5f
                        currentSpeed < 1.75f -> 2.0f
                        else -> 1.0f
                    }
                _playbackState.value = _playbackState.value.copy(speed = nextSpeed)
                val player = mediaPlayer
                if (player != null && _playbackState.value.isPlaying) {
                    applySpeed(player, nextSpeed)
                }
            }
        }
    }

    fun pauseIfPlaying() {
        controllerScope.launch {
            playerMutex.withLock {
                if (_playbackState.value.isPlaying) {
                    pauseCurrentLocked()
                }
            }
        }
    }

    fun stop() {
        controllerScope.launch {
            playerMutex.withLock {
                stopInternalLocked(resetSpeed = true)
            }
        }
    }

    fun release() {
        controllerScope.cancel()
        cleanupScope.launch {
            playerMutex.withLock {
                stopInternalLocked(resetSpeed = true)
            }
        }
    }

    private fun startFromEncryptedStoreLocked(
        mediaId: String,
        knownDurationMs: Long,
    ) {
        val preservedSpeed = _playbackState.value.speed
        stopInternalLocked(resetSpeed = false)
        val token = ++playbackToken
        _playbackState.value =
            AudioPlaybackState(
                activeMediaId = mediaId,
                isLoading = true,
                durationMs = knownDurationMs,
                speed = preservedSpeed,
            )
        loadJob =
            controllerScope.launch {
                val bytes = ChatMediaStore.readDecryptedMedia(appContext, mediaId)
                playerMutex.withLock {
                    if (playbackToken == token && isActive) {
                        if (bytes == null || bytes.isEmpty()) {
                            _playbackState.value =
                                AudioPlaybackState(
                                    activeMediaId = null,
                                    speed = preservedSpeed,
                                    errorMessage = "Voice message unavailable on device",
                                )
                        } else {
                            prepareAndStartPlayerLocked(
                                mediaId = mediaId,
                                expectedToken = token,
                                bytes = bytes,
                                fallbackDurationMs = knownDurationMs,
                                speed = preservedSpeed,
                            )
                        }
                    }
                }
            }
    }

    private fun prepareAndStartPlayerLocked(
        mediaId: String,
        expectedToken: Long,
        bytes: ByteArray,
        fallbackDurationMs: Long,
        speed: Float,
    ) {
        val player = MediaPlayer()
        val attrs =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        runCatching {
            player.setAudioAttributes(attrs)
            player.setDataSource(ByteArrayMediaDataSource(bytes))
            player.setOnPreparedListener { prepared ->
                val scheduled =
                    controllerScope.launch {
                        playerMutex.withLock {
                            handlePreparedLocked(
                                mediaId = mediaId,
                                expectedToken = expectedToken,
                                prepared = prepared,
                                fallbackDurationMs = fallbackDurationMs,
                                speed = speed,
                            )
                        }
                    }
                if (scheduled.isCancelled) {
                    cleanupScope.launch { runCatching { prepared.release() } }
                }
            }
            player.setOnCompletionListener { completed ->
                controllerScope.launch {
                    playerMutex.withLock {
                        handleCompletedLocked(expectedToken = expectedToken, completed = completed)
                    }
                }
            }
            player.setOnErrorListener { errored, _, _ ->
                controllerScope.launch {
                    playerMutex.withLock {
                        if (playbackToken == expectedToken && mediaPlayer === errored) {
                            stopInternalLocked(resetSpeed = false)
                            _playbackState.value =
                                _playbackState.value.copy(
                                    errorMessage = "Unable to play voice message",
                                )
                        }
                    }
                }
                true
            }
            mediaPlayer = player
            player.prepareAsync()
        }.onFailure {
            runCatching { player.release() }
            mediaPlayer = null
            _playbackState.value =
                AudioPlaybackState(
                    speed = speed,
                    errorMessage = "Unable to play voice message",
                )
        }
    }

    private fun handlePreparedLocked(
        mediaId: String,
        expectedToken: Long,
        prepared: MediaPlayer,
        fallbackDurationMs: Long,
        speed: Float,
    ) {
        if (playbackToken != expectedToken || mediaPlayer !== prepared) {
            runCatching { prepared.release() }
            return
        }
        val duration = prepared.duration.takeIf { it > 0 }?.toLong() ?: fallbackDurationMs
        requestTransientAudioFocusLocked()
        applySpeed(prepared, speed)
        prepared.start()
        _playbackState.value =
            AudioPlaybackState(
                activeMediaId = mediaId,
                isPlaying = true,
                isLoading = false,
                positionMs = 0L,
                durationMs = duration,
                speed = speed,
            )
        startProgressLoopLocked(mediaId = mediaId, expectedToken = expectedToken, initialDurationMs = duration)
    }

    private fun handleCompletedLocked(
        expectedToken: Long,
        completed: MediaPlayer,
    ) {
        if (playbackToken != expectedToken || mediaPlayer !== completed) {
            return
        }
        progressJob?.cancel()
        progressJob = null
        abandonAudioFocusLocked()
        runCatching { completed.seekTo(0) }
        _playbackState.value =
            _playbackState.value.copy(
                isPlaying = false,
                positionMs = 0L,
            )
    }

    private fun pauseCurrentLocked() {
        val player = mediaPlayer ?: return
        runCatching {
            if (player.isPlaying) {
                player.pause()
            }
        }
        progressJob?.cancel()
        progressJob = null
        abandonAudioFocusLocked()
        _playbackState.value =
            _playbackState.value.copy(
                isPlaying = false,
                positionMs = runCatching { player.currentPosition.toLong() }.getOrDefault(_playbackState.value.positionMs),
            )
    }

    private fun resumeCurrentLocked() {
        val player = mediaPlayer ?: return
        val mediaId = _playbackState.value.activeMediaId ?: return
        val token = playbackToken
        requestTransientAudioFocusLocked()
        runCatching {
            applySpeed(player, _playbackState.value.speed)
            player.start()
            _playbackState.value = _playbackState.value.copy(isPlaying = true, errorMessage = null)
            startProgressLoopLocked(
                mediaId = mediaId,
                expectedToken = token,
                initialDurationMs = _playbackState.value.durationMs,
            )
        }
    }

    private fun applySpeed(
        player: MediaPlayer,
        speed: Float,
    ) {
        runCatching {
            val params: PlaybackParams = player.playbackParams
            params.speed = speed
            player.playbackParams = params
        }
    }

    private fun startProgressLoopLocked(
        mediaId: String,
        expectedToken: Long,
        initialDurationMs: Long,
    ) {
        progressJob?.cancel()
        progressJob =
            controllerScope.launch {
                var cachedDurationMs = initialDurationMs
                while (isActive) {
                    val shouldContinue =
                        playerMutex.withLock {
                            val current = _playbackState.value
                            val player = mediaPlayer
                            val sameSession = playbackToken == expectedToken && current.activeMediaId == mediaId
                            val isActivePlayer = player != null && current.isPlaying
                            if (!sameSession || !isActivePlayer) {
                                false
                            } else {
                                val pos = runCatching { player.currentPosition.toLong() }.getOrDefault(current.positionMs)
                                if (cachedDurationMs <= 0L) {
                                    cachedDurationMs =
                                        runCatching { player.duration.takeIf { it > 0 }?.toLong() }
                                            .getOrNull() ?: current.durationMs
                                }
                                if (current.positionMs != pos || current.durationMs != cachedDurationMs) {
                                    _playbackState.value =
                                        current.copy(positionMs = pos, durationMs = cachedDurationMs)
                                }
                                true
                            }
                        }
                    if (!shouldContinue) break
                    delay(PROGRESS_POLL_INTERVAL_MS.milliseconds)
                }
            }
    }

    private fun stopInternalLocked(resetSpeed: Boolean) {
        playbackToken++
        loadJob?.cancel()
        loadJob = null
        progressJob?.cancel()
        progressJob = null
        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        abandonAudioFocusLocked()
        val preservedSpeed = if (resetSpeed) 1.0f else _playbackState.value.speed
        _playbackState.value = AudioPlaybackState(speed = preservedSpeed)
    }

    private fun requestTransientAudioFocusLocked() {
        val manager = audioManager ?: return
        val attrs =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        val request =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { change ->
                    if (change == AudioManager.AUDIOFOCUS_LOSS ||
                        change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                    ) {
                        pauseIfPlaying()
                    }
                }.build()
        audioFocusRequest = request
        runCatching { manager.requestAudioFocus(request) }
    }

    private fun abandonAudioFocusLocked() {
        val manager = audioManager ?: return
        audioFocusRequest?.let { req ->
            runCatching { manager.abandonAudioFocusRequest(req) }
        }
        audioFocusRequest = null
    }

    private class ByteArrayMediaDataSource(
        private val data: ByteArray,
    ) : MediaDataSource() {
        override fun readAt(
            position: Long,
            buffer: ByteArray,
            offset: Int,
            size: Int,
        ): Int {
            if (position < 0 || position >= data.size) return -1
            if (size <= 0) return 0
            val start = position.toInt()
            val available = data.size - start
            val toRead = minOf(size, available, buffer.size - offset)
            if (toRead <= 0) return 0
            System.arraycopy(data, start, buffer, offset, toRead)
            return toRead
        }

        override fun getSize(): Long = data.size.toLong()

        @Throws(IOException::class)
        override fun close() = Unit
    }

    companion object {
        const val DRAFT_PREVIEW_MEDIA_ID = "__voice_draft_preview__"
        private const val PROGRESS_POLL_INTERVAL_MS = 60L

        fun formatSpeedLabel(speed: Float): String =
            when {
                speed >= 1.9f -> "2x"
                speed >= 1.4f -> "1.5x"
                else -> "1x"
            }

        fun formatPlaybackClock(ms: Long): String {
            val totalSec = (ms.coerceAtLeast(0L) / 1000L)
            val minutes = totalSec / 60L
            val seconds = totalSec % 60L
            return String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }
}
