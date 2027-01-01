package dev.zophop.feature.calls.domain

import dev.zophop.plugin.api.miniapp.InterceptorCircuitBreaker
import dev.zophop.plugin.api.miniapp.PipelineInterceptor
import dev.zophop.plugin.api.miniapp.RealInterceptorChain
import kotlin.concurrent.Volatile

/**
 * Direction tag for call media streams so Call Recorders, Audio Analysers,
 * and Video Filters can distinguish local vs. remote peer tracks.
 */
enum class CallMediaStreamDirection {
    LOCAL,
    REMOTE,
}

/**
 * Non-blocking PCM audio chunk delivered to registered [AudioFrameTap]s.
 * Consumers must copy/enqueue onto a bounded ring buffer and never block the audio thread.
 */
class AudioFrameChunk(
    val callId: String,
    val direction: CallMediaStreamDirection,
    val sampleRateHz: Int,
    val channelCount: Int,
    val pcm16Bytes: ByteArray,
    val timestampMs: Long,
)

/**
 * Observer/processor for WebRTC call audio streams (Audio Call Analysers, Call Recorders).
 * Setting [requiresPeerDisclosure] = true forces the host to broadcast a mandatory
 * "Recording" badge to the remote peer.
 *
 * Scope: ZopHop WebRTC P2P calls only (not carrier/PSTN calls).
 */
interface AudioFrameTap {
    val id: String
    val appId: String
    val requiresPeerDisclosure: Boolean
        get() = false

    fun onAudioFrame(chunk: AudioFrameChunk)
}

/**
 * Hook for direction-tagged video frame processing (Video Call Filters, overlays, future recording).
 * The platform frame handle is passed as `Any` to keep `:feature:calls:domain-kmp` multiplatform.
 */
interface VideoFrameProcessor {
    val id: String
    val appId: String
    val direction: CallMediaStreamDirection
    val requiresPeerDisclosure: Boolean
        get() = false

    fun processFrame(
        callId: String,
        platformFrame: Any,
    ): Any
}

typealias CallSignalInterceptor = PipelineInterceptor<P2pCallSignalPacket, P2pCallSignalPacket?>

/**
 * Idle-guarded registry for call signaling interceptors and real-time media taps/processors.
 * When no tap/processor is registered, `hasActiveAudioTaps` / `hasActiveVideoProcessors` return false
 * so WebRTC incurs zero overhead.
 */
object CallPipelines {
    @Volatile
    private var signalInterceptors: List<CallSignalInterceptor> = emptyList()

    @Volatile
    private var audioTaps: List<AudioFrameTap> = emptyList()

    @Volatile
    private var videoProcessors: List<VideoFrameProcessor> = emptyList()

    val circuitBreaker: InterceptorCircuitBreaker = InterceptorCircuitBreaker()

    val hasActiveAudioTaps: Boolean
        get() = audioTaps.isNotEmpty()

    val hasActiveVideoProcessors: Boolean
        get() = videoProcessors.isNotEmpty()

    val requiresPeerDisclosure: Boolean
        get() = audioTaps.any { it.requiresPeerDisclosure } || videoProcessors.any { it.requiresPeerDisclosure }

    fun registerSignalInterceptor(interceptor: CallSignalInterceptor) {
        signalInterceptors = signalInterceptors.filterNot { it.id == interceptor.id } + interceptor
    }

    fun unregisterSignalInterceptor(id: String) {
        signalInterceptors = signalInterceptors.filterNot { it.id == id }
    }

    fun registerAudioTap(tap: AudioFrameTap) {
        audioTaps = audioTaps.filterNot { it.id == tap.id } + tap
    }

    fun unregisterAudioTap(id: String) {
        audioTaps = audioTaps.filterNot { it.id == id }
    }

    fun dispatchAudioFrame(chunk: AudioFrameChunk) {
        val current = audioTaps
        if (current.isEmpty()) return
        for (tap in current) {
            runCatching { tap.onAudioFrame(chunk) }
        }
    }

    fun registerVideoProcessor(processor: VideoFrameProcessor) {
        videoProcessors = videoProcessors.filterNot { it.id == processor.id } + processor
    }

    fun unregisterVideoProcessor(id: String) {
        videoProcessors = videoProcessors.filterNot { it.id == id }
    }

    fun processVideoFrame(
        callId: String,
        direction: CallMediaStreamDirection,
        platformFrame: Any,
    ): Any {
        val current = videoProcessors
        if (current.isEmpty()) return platformFrame
        var frame = platformFrame
        for (processor in current) {
            if (processor.direction == direction) {
                frame = runCatching { processor.processFrame(callId, frame) }.getOrDefault(frame)
            }
        }
        return frame
    }

    suspend fun interceptSignal(
        packet: P2pCallSignalPacket,
        terminal: suspend (P2pCallSignalPacket) -> P2pCallSignalPacket? = { it },
    ): P2pCallSignalPacket? =
        if (signalInterceptors.isEmpty()) {
            terminal(packet)
        } else {
            RealInterceptorChain.execute(
                interceptors = signalInterceptors,
                request = packet,
                circuitBreaker = circuitBreaker,
                terminalHandler = terminal,
            )
        }

    fun clearAll() {
        signalInterceptors = emptyList()
        audioTaps = emptyList()
        videoProcessors = emptyList()
        circuitBreaker.reset()
    }
}
