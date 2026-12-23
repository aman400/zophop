package dev.zophop.desktop

import dev.zophop.data.ChatRichLimits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine
import kotlin.math.sqrt

data class DesktopVoiceRecordingState(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val elapsedMs: Long = 0L,
    val waveformSamples: List<Int> = emptyList(),
    val errorMessage: String? = null,
)

data class RecordedVoiceNote(
    val wavBytes: ByteArray,
    val durationMs: Long,
    val waveformSamples: List<Int>,
)

/**
 * JVM microphone voice note recorder using 16 kHz / 16-bit mono PCM wrapped in a standard WAV header.
 */
class DesktopVoiceNoteRecorder(
    private val scope: CoroutineScope,
) {
    private val sampleRate = 16_000f
    private val format = AudioFormat(sampleRate, 16, 1, true, false)
    private val bytesPerSecond = (sampleRate * 2).toInt()
    private val maxPcmBytes = (ChatRichLimits.MAX_AUDIO_ATTACHMENT_BYTES - WAV_HEADER_BYTES).coerceAtLeast(bytesPerSecond)

    private var line: TargetDataLine? = null
    private var captureJob: Job? = null
    private val pcmBuffer = ByteArrayOutputStream()
    private val samples = mutableListOf<Int>()

    @Volatile
    private var paused = false

    @Volatile
    private var stopped = true

    private val _state = MutableStateFlow(DesktopVoiceRecordingState())
    val state: StateFlow<DesktopVoiceRecordingState> = _state.asStateFlow()

    fun start(): Boolean {
        cancel()
        val info = DataLine.Info(TargetDataLine::class.java, format)
        val opened =
            runCatching {
                val targetLine = AudioSystem.getLine(info) as TargetDataLine
                targetLine.open(format)
                targetLine.start()
                targetLine
            }.getOrElse { err ->
                _state.value = DesktopVoiceRecordingState(errorMessage = err.message ?: "Microphone unavailable")
                return false
            }
        line = opened
        synchronized(pcmBuffer) { pcmBuffer.reset() }
        synchronized(samples) { samples.clear() }
        paused = false
        stopped = false
        _state.value = DesktopVoiceRecordingState(isRecording = true)

        captureJob =
            scope.launch(Dispatchers.IO) {
                val chunk = ByteArray(CAPTURE_CHUNK_BYTES)
                var chunkCount = 0
                while (isActive && !stopped) {
                    if (paused) {
                        Thread.sleep(PAUSED_POLL_MS)
                        continue
                    }
                    val read = runCatching { opened.read(chunk, 0, chunk.size) }.getOrDefault(-1)
                    if (read <= 0) continue
                    val totalBytes =
                        synchronized(pcmBuffer) {
                            val room = maxPcmBytes - pcmBuffer.size()
                            if (room > 0) {
                                val toWrite = minOf(read, room)
                                pcmBuffer.write(chunk, 0, toWrite)
                            }
                            pcmBuffer.size()
                        }
                    chunkCount++
                    if (chunkCount % WAVEFORM_SAMPLE_STRIDE == 0) {
                        val amp = computeNormalizedRms(chunk, read)
                        synchronized(samples) {
                            samples.add(amp)
                            if (samples.size > ChatRichLimits.MAX_AUDIO_WAVEFORM_SAMPLES) {
                                samples.removeAt(0)
                            }
                        }
                    }
                    val elapsedMs = (totalBytes.toLong() * 1000L) / bytesPerSecond
                    _state.value =
                        DesktopVoiceRecordingState(
                            isRecording = true,
                            isPaused = paused,
                            elapsedMs = elapsedMs,
                            waveformSamples = synchronized(samples) { samples.toList() },
                        )
                    if (totalBytes >= maxPcmBytes) {
                        paused = true
                        _state.value = _state.value.copy(isPaused = true, errorMessage = "Max inline voice note length reached")
                    }
                }
            }
        return true
    }

    fun togglePause() {
        if (stopped) return
        paused = !paused
        _state.value = _state.value.copy(isPaused = paused)
    }

    fun stopAndBuildWav(): RecordedVoiceNote? {
        if (stopped) return null
        stopped = true
        runCatching {
            line?.stop()
            line?.close()
        }
        line = null
        captureJob?.cancel()
        captureJob = null

        val pcm = synchronized(pcmBuffer) { pcmBuffer.toByteArray() }
        val finalSamples = synchronized(samples) { samples.toList() }
        synchronized(pcmBuffer) { pcmBuffer.reset() }
        synchronized(samples) { samples.clear() }
        _state.value = DesktopVoiceRecordingState()

        if (pcm.isEmpty()) return null
        val durationMs = ((pcm.size.toLong() * 1000L) / bytesPerSecond).coerceAtLeast(100L)
        return RecordedVoiceNote(
            wavBytes = buildWavBytes(pcm, sampleRate.toInt()),
            durationMs = durationMs,
            waveformSamples = if (finalSamples.isNotEmpty()) finalSamples else listOf(30, 55, 45, 70, 35, 50, 40, 25),
        )
    }

    fun peekCurrentWavBytes(): ByteArray? {
        val pcm = synchronized(pcmBuffer) { pcmBuffer.toByteArray() }
        if (pcm.isEmpty()) return null
        return buildWavBytes(pcm, sampleRate.toInt())
    }

    fun cancel() {
        stopped = true
        paused = false
        captureJob?.cancel()
        captureJob = null
        runCatching {
            line?.stop()
            line?.close()
        }
        line = null
        synchronized(pcmBuffer) { pcmBuffer.reset() }
        synchronized(samples) { samples.clear() }
        _state.value = DesktopVoiceRecordingState()
    }

    private fun computeNormalizedRms(
        bytes: ByteArray,
        length: Int,
    ): Int {
        var sumSq = 0.0
        val count = length / 2
        if (count == 0) return 10
        var i = 0
        while (i + 1 < length) {
            val lo = bytes[i].toInt() and 0xFF
            val hi = bytes[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32_768.0
            sumSq += norm * norm
            i += 2
        }
        val rms = sqrt(sumSq / count)
        return (rms * 340.0).toInt().coerceIn(8, 100)
    }

    private fun buildWavBytes(
        pcmData: ByteArray,
        sampleRateHz: Int,
    ): ByteArray {
        val totalDataLen = pcmData.size + 36
        val byteRate = sampleRateHz * 2
        val header =
            ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(totalDataLen)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16) // PCM chunk size
                putShort(1) // PCM format
                putShort(1) // Mono
                putInt(sampleRateHz)
                putInt(byteRate)
                putShort(2) // Block align
                putShort(16) // Bits per sample
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(pcmData.size)
            }.array()
        return header + pcmData
    }

    private companion object {
        const val WAV_HEADER_BYTES = 44
        const val CAPTURE_CHUNK_BYTES = 2048
        const val PAUSED_POLL_MS = 40L
        const val WAVEFORM_SAMPLE_STRIDE = 2
    }
}
