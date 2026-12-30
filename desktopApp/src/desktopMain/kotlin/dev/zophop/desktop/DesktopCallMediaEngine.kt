package dev.zophop.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import dev.onvoid.webrtc.CreateSessionDescriptionObserver
import dev.onvoid.webrtc.PeerConnectionFactory
import dev.onvoid.webrtc.PeerConnectionObserver
import dev.onvoid.webrtc.RTCAnswerOptions
import dev.onvoid.webrtc.RTCConfiguration
import dev.onvoid.webrtc.RTCIceCandidate
import dev.onvoid.webrtc.RTCIceConnectionState
import dev.onvoid.webrtc.RTCIceServer
import dev.onvoid.webrtc.RTCOfferOptions
import dev.onvoid.webrtc.RTCPeerConnection
import dev.onvoid.webrtc.RTCRtpSender
import dev.onvoid.webrtc.RTCRtpTransceiver
import dev.onvoid.webrtc.RTCSdpType
import dev.onvoid.webrtc.RTCSessionDescription
import dev.onvoid.webrtc.SetSessionDescriptionObserver
import dev.onvoid.webrtc.media.MediaDevices
import dev.onvoid.webrtc.media.MediaStreamTrackEndedListener
import dev.onvoid.webrtc.media.audio.AudioDeviceModule
import dev.onvoid.webrtc.media.audio.AudioLayer
import dev.onvoid.webrtc.media.audio.AudioOptions
import dev.onvoid.webrtc.media.audio.AudioTrackSource
import dev.onvoid.webrtc.media.video.VideoCaptureCapability
import dev.onvoid.webrtc.media.video.VideoDesktopSource
import dev.onvoid.webrtc.media.video.VideoDeviceSource
import dev.onvoid.webrtc.media.video.VideoFrame
import dev.onvoid.webrtc.media.video.VideoTrack
import dev.onvoid.webrtc.media.video.VideoTrackSink
import dev.onvoid.webrtc.media.video.desktop.ScreenCapturer
import dev.zophop.feature.calls.domain.CallAudioDevice
import dev.zophop.feature.calls.domain.CallAudioQualityPreset
import dev.zophop.feature.calls.domain.CallAudioRoute
import dev.zophop.feature.calls.domain.CallIceConfig
import dev.zophop.feature.calls.domain.CallMediaEngine
import dev.zophop.feature.calls.domain.CallTransportMode
import dev.zophop.feature.calls.domain.CallVideoQualityPreset
import dev.zophop.feature.calls.domain.P2pCallMediaType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Desktop [CallMediaEngine] backed by `webrtc-java` ([PeerConnectionFactory] + [RTCPeerConnection]).
 */
class DesktopCallMediaEngine(
    private val useDummyAudio: Boolean = false,
    private val enableLocalVideoCapture: Boolean = true,
) : CallMediaEngine {
    private var listener: CallMediaEngine.Listener? = null
    private var audioDeviceModule: AudioDeviceModule? = null
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: RTCPeerConnection? = null
    private var audioSource: AudioTrackSource? = null
    private var audioTrack: dev.onvoid.webrtc.media.audio.AudioTrack? = null
    private var videoSource: VideoDeviceSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var localVideoSender: RTCRtpSender? = null
    private var screenSource: VideoDesktopSource? = null
    private var screenVideoTrack: VideoTrack? = null
    private var isScreenSharing = false
    private var remoteVideoTrack: VideoTrack? = null
    private var muted = false
    private var activeRoute = CallAudioRoute.SPEAKER
    private var localVideoEnabled = false

    private val _remoteVideoFrame = MutableStateFlow<ImageBitmap?>(null)
    val remoteVideoFrame: StateFlow<ImageBitmap?> = _remoteVideoFrame.asStateFlow()

    private val _localVideoFrame = MutableStateFlow<ImageBitmap?>(null)
    val localVideoFrame: StateFlow<ImageBitmap?> = _localVideoFrame.asStateFlow()

    private val remoteConverterExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "DesktopRemoteVideoConvert").apply { isDaemon = true }
        }
    private val localConverterExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "DesktopLocalVideoConvert").apply { isDaemon = true }
        }
    private val remoteConverting = AtomicBoolean(false)
    private val localConverting = AtomicBoolean(false)

    @Volatile
    private var lastRemoteFrameNs = 0L

    @Volatile
    private var lastLocalFrameNs = 0L

    @Volatile
    private var activeVideoQuality = CallVideoQualityPreset.HD

    @Volatile
    private var activeAudioQuality = CallAudioQualityPreset.STANDARD

    private val remoteSink =
        VideoTrackSink { frame ->
            scheduleFrameConversion(
                frame = frame,
                maxDimPx = activeVideoQuality.maxWidth.coerceAtLeast(640),
                minIntervalNs = REMOTE_MIN_FRAME_INTERVAL_NS,
                inFlight = remoteConverting,
                executor = remoteConverterExecutor,
                isRemote = true,
                onFrameReady = { _remoteVideoFrame.value = it },
            )
        }
    internal val localSink =
        VideoTrackSink { frame ->
            scheduleFrameConversion(
                frame = frame,
                maxDimPx = LOCAL_MAX_FRAME_DIM_PX,
                minIntervalNs = LOCAL_MIN_FRAME_INTERVAL_NS,
                inFlight = localConverting,
                executor = localConverterExecutor,
                isRemote = false,
                onFrameReady = { _localVideoFrame.value = it },
            )
        }

    private fun scheduleFrameConversion(
        frame: VideoFrame,
        maxDimPx: Int,
        minIntervalNs: Long,
        inFlight: AtomicBoolean,
        executor: java.util.concurrent.ExecutorService,
        isRemote: Boolean,
        onFrameReady: (ImageBitmap) -> Unit,
    ) {
        try {
            if (!inFlight.compareAndSet(false, true)) return
            val nowNs = System.nanoTime()
            val lastNs = if (isRemote) lastRemoteFrameNs else lastLocalFrameNs
            if (nowNs - lastNs < minIntervalNs) {
                inFlight.set(false)
                return
            }
            if (isRemote) lastRemoteFrameNs = nowNs else lastLocalFrameNs = nowNs

            // Copy I420 frame data immediately so WebRTC's native buffer can be released without blocking.
            val copied = copyI420Frame(frame, maxDimPx)
            if (copied == null) {
                inFlight.set(false)
                return
            }
            runCatching {
                executor.execute {
                    try {
                        copied.toImageBitmap()?.let(onFrameReady)
                    } finally {
                        inFlight.set(false)
                    }
                }
            }.onFailure {
                inFlight.set(false)
            }
        } finally {
            // VideoTrack$Delivery transfers ownership of the VideoFrame reference to the sink;
            // every exit path (including skipped/rate-limited frames) must release it.
            runCatching { frame.release() }
        }
    }

    override fun setListener(listener: CallMediaEngine.Listener?) {
        this.listener = listener
    }

    private fun ensureFactory(): PeerConnectionFactory =
        factory ?: run {
            val created =
                if (useDummyAudio) {
                    val adm = AudioDeviceModule(AudioLayer.kDummyAudio)
                    try {
                        PeerConnectionFactory(adm).also { audioDeviceModule = adm }
                    } catch (t: Throwable) {
                        runCatching { adm.dispose() }
                        throw t
                    }
                } else {
                    try {
                        PeerConnectionFactory()
                    } catch (_: Throwable) {
                        val adm = AudioDeviceModule(AudioLayer.kDummyAudio)
                        try {
                            PeerConnectionFactory(adm).also { audioDeviceModule = adm }
                        } catch (t: Throwable) {
                            runCatching { adm.dispose() }
                            throw t
                        }
                    }
                }
            factory = created
            created
        }

    private fun createPeerConnection(iceConfig: CallIceConfig): RTCPeerConnection {
        close()
        val pcf = ensureFactory()
        val config = RTCConfiguration()
        iceConfig.iceServers.forEach { srv ->
            val rtcServer = RTCIceServer()
            rtcServer.urls = srv.urls
            if (srv.username.isNotBlank()) rtcServer.username = srv.username
            if (srv.credential.isNotBlank()) rtcServer.password = srv.credential
            config.iceServers.add(rtcServer)
        }
        val observer =
            object : PeerConnectionObserver {
                override fun onIceCandidate(candidate: RTCIceCandidate) {
                    listener?.onLocalIceCandidate(
                        candidateSdp = candidate.sdp,
                        sdpMid = candidate.sdpMid.orEmpty(),
                        sdpMLineIndex = candidate.sdpMLineIndex,
                    )
                }

                override fun onIceConnectionChange(state: RTCIceConnectionState) {
                    when (state) {
                        RTCIceConnectionState.CONNECTED, RTCIceConnectionState.COMPLETED ->
                            listener?.onConnected(CallTransportMode.DIRECT_P2P)
                        RTCIceConnectionState.DISCONNECTED ->
                            listener?.onReconnecting()
                        RTCIceConnectionState.FAILED ->
                            listener?.onFailed("WebRTC ICE connection failed")
                        else -> Unit
                    }
                }

                override fun onTrack(transceiver: RTCRtpTransceiver) {
                    val track = transceiver.receiver.track as? VideoTrack ?: return
                    remoteVideoTrack?.removeSink(remoteSink)
                    remoteVideoTrack = track
                    track.addSink(remoteSink)
                    listener?.onRemoteVideoStateChanged(true)
                }
            }
        val pc = pcf.createPeerConnection(config, observer)
        runCatching {
            val src = pcf.createAudioSource(AudioOptions())
            try {
                val track = pcf.createAudioTrack("zophop_audio", src)
                track.setEnabled(!muted)
                val audioSender = pc.addTrack(track, listOf("zophop_stream"))
                runCatching {
                    val params = audioSender.parameters
                    params?.encodings?.forEach { enc ->
                        enc.maxBitrate = activeAudioQuality.maxBitrateBps
                    }
                    if (params != null) {
                        audioSender.parameters = params
                    }
                }
                audioSource = src
                audioTrack = track
            } catch (t: Throwable) {
                runCatching { src.dispose() }
                throw t
            }
        }
        peerConnection = pc
        return pc
    }

    @Volatile
    private var preferredVideoDeviceName: String? = null

    fun listVideoCaptureDevices(): List<String> =
        runCatching {
            MediaDevices.getVideoCaptureDevices().map { it.name }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())

    fun listAudioCaptureDevices(): List<String> =
        runCatching {
            MediaDevices.getAudioCaptureDevices().map { it.name }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())

    fun listAudioRenderDevices(): List<String> =
        runCatching {
            MediaDevices.getAudioRenderDevices().map { it.name }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())

    fun getPreferredVideoDeviceName(): String? = preferredVideoDeviceName

    fun setPreferredVideoDeviceName(deviceName: String?) {
        preferredVideoDeviceName = deviceName?.takeIf { it.isNotBlank() }
    }

    private fun attachLocalVideoIfSupported(
        pc: RTCPeerConnection,
        mediaType: P2pCallMediaType,
    ) {
        if (!enableLocalVideoCapture || mediaType != P2pCallMediaType.VIDEO) return
        val pcf = ensureFactory()
        runCatching {
            val captureDevices = MediaDevices.getVideoCaptureDevices()
            val cam =
                preferredVideoDeviceName?.let { wanted ->
                    captureDevices.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
                } ?: captureDevices.firstOrNull() ?: return
            val src = VideoDeviceSource()
            var track: VideoTrack? = null
            try {
                src.setVideoCaptureDevice(cam)
                chooseBestVideoCapability(cam, activeVideoQuality)?.let { cap ->
                    runCatching { src.setVideoCaptureCapability(cap) }
                }
                src.start()
                track = pcf.createVideoTrack("zophop_video", src)
                track.setEnabled(localVideoEnabled)
                track.addSink(localSink)
                val sender = pc.addTrack(track, listOf("zophop_stream"))
                localVideoSender = sender
                val vq = activeVideoQuality
                runCatching {
                    val params = sender.parameters
                    params?.encodings?.forEach { enc ->
                        enc.maxBitrate = vq.maxBitrateBps
                        enc.minBitrate = vq.minBitrateBps
                        enc.maxFramerate = vq.maxFps.toDouble()
                    }
                    if (params != null) {
                        sender.parameters = params
                    }
                }
                videoSource = src
                localVideoTrack = track
            } catch (t: Throwable) {
                runCatching { track?.removeSink(localSink) }
                runCatching { track?.dispose() }
                runCatching { src.stop() }
                runCatching { src.dispose() }
                throw t
            }
        }
    }

    override suspend fun createOffer(
        callId: String,
        displayName: String,
        endpointHint: String,
        iceConfig: CallIceConfig,
        mediaType: P2pCallMediaType,
    ): Result<String> =
        runCatching {
            activeVideoQuality = iceConfig.videoQuality
            activeAudioQuality = iceConfig.audioQuality
            val pc = createPeerConnection(iceConfig)
            localVideoEnabled = mediaType == P2pCallMediaType.VIDEO
            attachLocalVideoIfSupported(pc, mediaType)
            listener?.onAudioRouteChanged(
                activeRoute = CallAudioRoute.SPEAKER,
                availableRoutes = listOf(CallAudioRoute.SPEAKER, CallAudioRoute.EARPIECE),
                activeDevice = CallAudioDevice(CallAudioDevice.ID_SPEAKER, CallAudioRoute.SPEAKER, "Desktop Speakers"),
                availableDevices =
                    listOf(
                        CallAudioDevice(CallAudioDevice.ID_SPEAKER, CallAudioRoute.SPEAKER, "Desktop Speakers"),
                    ),
            )
            val sdp = awaitCreateOffer(pc)
            awaitSetLocalDescription(pc, sdp)
            sdp.sdp
        }

    override suspend fun acceptOfferAndCreateAnswer(
        callId: String,
        displayName: String,
        remoteOfferSdp: String,
        endpointHint: String,
        iceConfig: CallIceConfig,
        mediaType: P2pCallMediaType,
    ): Result<String> =
        runCatching {
            activeVideoQuality = iceConfig.videoQuality
            activeAudioQuality = iceConfig.audioQuality
            val pc = createPeerConnection(iceConfig)
            localVideoEnabled = mediaType == P2pCallMediaType.VIDEO
            attachLocalVideoIfSupported(pc, mediaType)
            awaitSetRemoteDescription(pc, RTCSessionDescription(RTCSdpType.OFFER, remoteOfferSdp))
            val answer = awaitCreateAnswer(pc)
            awaitSetLocalDescription(pc, answer)
            answer.sdp
        }

    override suspend fun setRemoteAnswer(remoteAnswerSdp: String): Result<Unit> =
        runCatching {
            val pc = peerConnection ?: throw IllegalStateException("PeerConnection not initialized")
            awaitSetRemoteDescription(pc, RTCSessionDescription(RTCSdpType.ANSWER, remoteAnswerSdp))
        }

    override fun addRemoteIceCandidate(
        candidateSdp: String,
        sdpMid: String,
        sdpMLineIndex: Int,
    ) {
        runCatching {
            peerConnection?.addIceCandidate(RTCIceCandidate(sdpMid, sdpMLineIndex, candidateSdp))
        }
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        runCatching { audioTrack?.setEnabled(!muted) }
    }

    override fun setLocalVideoEnabled(enabled: Boolean) {
        localVideoEnabled = enabled
        if (!isScreenSharing) {
            runCatching { localVideoTrack?.setEnabled(enabled) }
        }
    }

    override suspend fun startScreenShare(permissionResultData: Any?): Result<Unit> =
        runCatching {
            val pcf = ensureFactory()
            val sender = localVideoSender ?: error("No active video sender")
            if (isScreenSharing) return@runCatching

            val src = VideoDesktopSource()
            src.setFrameRate(activeVideoQuality.maxFps.coerceIn(15, 30))
            src.setMaxFrameSize(
                activeVideoQuality.maxWidth.coerceAtLeast(1280),
                activeVideoQuality.maxHeight.coerceAtLeast(720),
            )
            if (VideoDesktopSource.isSystemPickerAvailable()) {
                src.setUseSystemPicker(true)
            } else {
                val capturer = ScreenCapturer()
                try {
                    val firstScreen = capturer.desktopSources.firstOrNull() ?: error("No screen available to capture")
                    src.setSourceId(firstScreen.id, false)
                } finally {
                    runCatching { capturer.dispose() }
                }
            }

            val sTrack = pcf.createVideoTrack("zophop_screen", src)
            sTrack.setEnabled(true)
            sTrack.addTrackEndedListener(
                MediaStreamTrackEndedListener {
                    if (isScreenSharing) {
                        stopScreenShareInternal(notifyListener = true)
                    }
                },
            )
            runCatching { localVideoTrack?.removeSink(localSink) }
            _localVideoFrame.value = null
            src.start()
            sender.replaceTrack(sTrack)

            screenSource = src
            screenVideoTrack = sTrack
            isScreenSharing = true
        }.onFailure {
            stopScreenShareInternal(notifyListener = false)
        }

    override fun stopScreenShare() {
        if (!isScreenSharing) return
        stopScreenShareInternal(notifyListener = true)
    }

    private fun stopScreenShareInternal(notifyListener: Boolean) {
        val wasSharing = isScreenSharing
        isScreenSharing = false
        runCatching { screenVideoTrack?.removeSink(localSink) }
        runCatching {
            val camTrack = localVideoTrack
            localVideoSender?.replaceTrack(camTrack)
            if (camTrack != null) {
                camTrack.setEnabled(localVideoEnabled)
                camTrack.addSink(localSink)
            }
        }
        runCatching { screenVideoTrack?.dispose() }
        screenVideoTrack = null
        runCatching { screenSource?.stop() }
        runCatching { screenSource?.dispose() }
        screenSource = null
        if (wasSharing && notifyListener) {
            listener?.onLocalScreenShareStateChanged(false)
        }
    }

    override fun selectAudioRoute(route: CallAudioRoute) {
        activeRoute = route
    }

    override fun close() {
        stopScreenShareInternal(notifyListener = false)
        localVideoSender = null
        runCatching { remoteVideoTrack?.removeSink(remoteSink) }
        remoteVideoTrack = null
        runCatching { localVideoTrack?.removeSink(localSink) }
        runCatching { peerConnection?.close() }
        peerConnection = null
        runCatching { localVideoTrack?.dispose() }
        localVideoTrack = null
        runCatching { videoSource?.stop() }
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { audioTrack?.dispose() }
        audioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        remoteConverting.set(false)
        localConverting.set(false)
        lastRemoteFrameNs = 0L
        lastLocalFrameNs = 0L
        _remoteVideoFrame.value = null
        _localVideoFrame.value = null
    }

    fun release() {
        close()
        remoteConverterExecutor.shutdownNow()
        localConverterExecutor.shutdownNow()
        runCatching { factory?.dispose() }
        factory = null
        runCatching { audioDeviceModule?.dispose() }
        audioDeviceModule = null
    }

    private fun chooseBestVideoCapability(
        cam: dev.onvoid.webrtc.media.video.VideoDevice,
        quality: CallVideoQualityPreset,
    ): VideoCaptureCapability? =
        runCatching {
            val caps = MediaDevices.getVideoCaptureCapabilities(cam).orEmpty()
            if (caps.isEmpty()) return null
            val boundedRes =
                caps.filter {
                    it.width in 320..quality.maxWidth && it.height in 240..quality.maxHeight
                }
            val resPool = boundedRes.ifEmpty { caps }
            val boundedFps = resPool.filter { it.frameRate in 1..quality.maxFps }
            val pool = boundedFps.ifEmpty { resPool }
            pool.maxByOrNull { cap ->
                val area = cap.width.toLong() * cap.height.toLong()
                val fpsScore = cap.frameRate.coerceIn(1, quality.maxFps).toLong() * 100_000L
                fpsScore + area
            }
        }.getOrNull()

    private suspend fun awaitCreateOffer(pc: RTCPeerConnection): RTCSessionDescription {
        val deferred = CompletableDeferred<RTCSessionDescription>()
        pc.createOffer(
            RTCOfferOptions(),
            object : CreateSessionDescriptionObserver {
                override fun onSuccess(description: RTCSessionDescription) {
                    deferred.complete(description)
                }

                override fun onFailure(error: String) {
                    deferred.completeExceptionally(IllegalStateException(error))
                }
            },
        )
        return deferred.await()
    }

    private suspend fun awaitCreateAnswer(pc: RTCPeerConnection): RTCSessionDescription {
        val deferred = CompletableDeferred<RTCSessionDescription>()
        pc.createAnswer(
            RTCAnswerOptions(),
            object : CreateSessionDescriptionObserver {
                override fun onSuccess(description: RTCSessionDescription) {
                    deferred.complete(description)
                }

                override fun onFailure(error: String) {
                    deferred.completeExceptionally(IllegalStateException(error))
                }
            },
        )
        return deferred.await()
    }

    private suspend fun awaitSetLocalDescription(
        pc: RTCPeerConnection,
        sdp: RTCSessionDescription,
    ) {
        val deferred = CompletableDeferred<Unit>()
        pc.setLocalDescription(
            sdp,
            object : SetSessionDescriptionObserver {
                override fun onSuccess() {
                    deferred.complete(Unit)
                }

                override fun onFailure(error: String) {
                    deferred.completeExceptionally(IllegalStateException(error))
                }
            },
        )
        deferred.await()
    }

    private suspend fun awaitSetRemoteDescription(
        pc: RTCPeerConnection,
        sdp: RTCSessionDescription,
    ) {
        val deferred = CompletableDeferred<Unit>()
        pc.setRemoteDescription(
            sdp,
            object : SetSessionDescriptionObserver {
                override fun onSuccess() {
                    deferred.complete(Unit)
                }

                override fun onFailure(error: String) {
                    deferred.completeExceptionally(IllegalStateException(error))
                }
            },
        )
        deferred.await()
    }
}

private const val REMOTE_MAX_FRAME_DIM_PX = 1280
private const val LOCAL_MAX_FRAME_DIM_PX = 640
private const val REMOTE_MIN_FRAME_INTERVAL_NS = 30_000_000L // ~33 fps max
private const val LOCAL_MIN_FRAME_INTERVAL_NS = 40_000_000L // ~25 fps max
private const val VIDEO_MAX_BITRATE_BPS = 2_500_000
private const val VIDEO_MIN_BITRATE_BPS = 300_000
private const val VIDEO_MAX_FPS = 30.0

private class CopiedI420Frame(
    val width: Int,
    val height: Int,
    val rotation: Int,
    val step: Int,
    val yData: ByteArray,
    val uData: ByteArray,
    val vData: ByteArray,
    val yStride: Int,
    val uStride: Int,
    val vStride: Int,
) {
    fun toImageBitmap(): ImageBitmap? =
        runCatching {
            val sw = (width + step - 1) / step
            val sh = (height + step - 1) / step
            val rot = ((rotation % 360) + 360) % 360
            val outW = if (rot == 90 || rot == 270) sh else sw
            val outH = if (rot == 90 || rot == 270) sw else sh
            val bgraBytes = ByteArray(outW * outH * 4)
            val argb = ByteBuffer.wrap(bgraBytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
            val pixels = IntArray(outW * outH)
            var dstRow = 0
            var srcRow = 0
            while (srcRow < height && dstRow < sh) {
                val yRowOffset = srcRow * yStride
                val uvRow = srcRow ushr 1
                val uRowOffset = uvRow * uStride
                val vRowOffset = uvRow * vStride
                var dstCol = 0
                var srcCol = 0
                while (srcCol < width && dstCol < sw) {
                    val y = (yData[yRowOffset + srcCol].toInt() and 0xFF) - 16
                    val uvCol = srcCol ushr 1
                    val u = (uData[uRowOffset + uvCol].toInt() and 0xFF) - 128
                    val v = (vData[vRowOffset + uvCol].toInt() and 0xFF) - 128
                    val r = ((298 * y + 409 * v + 128) shr 8).coerceIn(0, 255)
                    val g = ((298 * y - 100 * u - 208 * v + 128) shr 8).coerceIn(0, 255)
                    val b = ((298 * y + 516 * u + 128) shr 8).coerceIn(0, 255)
                    val pixel = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    val dstIndex =
                        when (rot) {
                            90 -> dstCol * sh + (sh - 1 - dstRow)
                            180 -> (sh - 1 - dstRow) * sw + (sw - 1 - dstCol)
                            270 -> (sw - 1 - dstCol) * sh + dstRow
                            else -> dstRow * sw + dstCol
                        }
                    pixels[dstIndex] = pixel
                    srcCol += step
                    dstCol++
                }
                srcRow += step
                dstRow++
            }
            argb.put(pixels)
            val skiaBitmap = Bitmap()
            val info = ImageInfo(outW, outH, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
            skiaBitmap.allocPixels(info)
            skiaBitmap.installPixels(info, bgraBytes, outW * 4)
            skiaBitmap.asComposeImageBitmap()
        }.getOrNull()
}

private fun copyI420Frame(
    frame: VideoFrame,
    maxDimPx: Int,
): CopiedI420Frame? =
    runCatching {
        val srcBuffer = frame.buffer
        val i420 = srcBuffer.toI420()
        try {
            val w = i420.width
            val h = i420.height
            if (w <= 0 || h <= 0) return null
            val maxSide = maxOf(w, h)
            val step = if (maxSide > maxDimPx) (maxSide + maxDimPx - 1) / maxDimPx else 1
            val yBuf = i420.dataY
            val uBuf = i420.dataU
            val vBuf = i420.dataV
            val yData = ByteArray(yBuf.remaining())
            val uData = ByteArray(uBuf.remaining())
            val vData = ByteArray(vBuf.remaining())
            yBuf.duplicate().get(yData)
            uBuf.duplicate().get(uData)
            vBuf.duplicate().get(vData)
            CopiedI420Frame(
                width = w,
                height = h,
                rotation = frame.rotation,
                step = step,
                yData = yData,
                uData = uData,
                vData = vData,
                yStride = i420.strideY,
                uStride = i420.strideU,
                vStride = i420.strideV,
            )
        } finally {
            // NativeI420Buffer.toI420() returns `this` without retaining; only release if a new buffer was allocated.
            if (i420 !== srcBuffer) {
                i420.release()
            }
        }
    }.getOrNull()
