package dev.zophop.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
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
import dev.onvoid.webrtc.RTCRtpTransceiver
import dev.onvoid.webrtc.RTCSdpType
import dev.onvoid.webrtc.RTCSessionDescription
import dev.onvoid.webrtc.SetSessionDescriptionObserver
import dev.onvoid.webrtc.media.MediaDevices
import dev.onvoid.webrtc.media.audio.AudioDeviceModule
import dev.onvoid.webrtc.media.audio.AudioLayer
import dev.onvoid.webrtc.media.audio.AudioOptions
import dev.onvoid.webrtc.media.audio.AudioTrackSource
import dev.onvoid.webrtc.media.video.VideoDeviceSource
import dev.onvoid.webrtc.media.video.VideoFrame
import dev.onvoid.webrtc.media.video.VideoTrack
import dev.onvoid.webrtc.media.video.VideoTrackSink
import dev.zophop.feature.calls.domain.CallAudioDevice
import dev.zophop.feature.calls.domain.CallAudioRoute
import dev.zophop.feature.calls.domain.CallIceConfig
import dev.zophop.feature.calls.domain.CallMediaEngine
import dev.zophop.feature.calls.domain.CallTransportMode
import dev.zophop.feature.calls.domain.P2pCallMediaType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.awt.image.BufferedImage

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
    private var remoteVideoTrack: VideoTrack? = null
    private var muted = false
    private var activeRoute = CallAudioRoute.SPEAKER
    private var localVideoEnabled = false

    private val _remoteVideoFrame = MutableStateFlow<ImageBitmap?>(null)
    val remoteVideoFrame: StateFlow<ImageBitmap?> = _remoteVideoFrame.asStateFlow()

    private val _localVideoFrame = MutableStateFlow<ImageBitmap?>(null)
    val localVideoFrame: StateFlow<ImageBitmap?> = _localVideoFrame.asStateFlow()

    private val remoteSink = VideoTrackSink { frame -> _remoteVideoFrame.value = frame.toImageBitmap() }
    private val localSink = VideoTrackSink { frame -> _localVideoFrame.value = frame.toImageBitmap() }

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
                pc.addTrack(track, listOf("zophop_stream"))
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
                src.start()
                track = pcf.createVideoTrack("zophop_video", src)
                track.setEnabled(localVideoEnabled)
                track.addSink(localSink)
                pc.addTrack(track, listOf("zophop_stream"))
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
        runCatching { localVideoTrack?.setEnabled(enabled) }
    }

    override fun selectAudioRoute(route: CallAudioRoute) {
        activeRoute = route
    }

    override fun close() {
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
        _remoteVideoFrame.value = null
        _localVideoFrame.value = null
    }

    fun release() {
        close()
        runCatching { factory?.dispose() }
        factory = null
        runCatching { audioDeviceModule?.dispose() }
        audioDeviceModule = null
    }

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

private fun VideoFrame.toImageBitmap(): ImageBitmap? =
    runCatching {
        val i420 = buffer.toI420()
        try {
            val w = i420.width
            val h = i420.height
            val rot = ((rotation % 360) + 360) % 360
            val outW = if (rot == 90 || rot == 270) h else w
            val outH = if (rot == 90 || rot == 270) w else h
            val yBuf = i420.dataY
            val uBuf = i420.dataU
            val vBuf = i420.dataV
            val yStride = i420.strideY
            val uStride = i420.strideU
            val vStride = i420.strideV
            val argb = IntArray(outW * outH)
            for (row in 0 until h) {
                val yRowOffset = row * yStride
                val uvRowOffset = (row / 2)
                val uRowOffset = uvRowOffset * uStride
                val vRowOffset = uvRowOffset * vStride
                for (col in 0 until w) {
                    val y = (yBuf.get(yRowOffset + col).toInt() and 0xFF) - 16
                    val uvCol = col / 2
                    val u = (uBuf.get(uRowOffset + uvCol).toInt() and 0xFF) - 128
                    val v = (vBuf.get(vRowOffset + uvCol).toInt() and 0xFF) - 128
                    val r = ((298 * y + 409 * v + 128) shr 8).coerceIn(0, 255)
                    val g = ((298 * y - 100 * u - 208 * v + 128) shr 8).coerceIn(0, 255)
                    val b = ((298 * y + 516 * u + 128) shr 8).coerceIn(0, 255)
                    val pixel = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    val dstIndex =
                        when (rot) {
                            90 -> col * h + (h - 1 - row)
                            180 -> (h - 1 - row) * w + (w - 1 - col)
                            270 -> (w - 1 - col) * h + row
                            else -> row * w + col
                        }
                    argb[dstIndex] = pixel
                }
            }
            BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB).apply {
                setRGB(0, 0, outW, outH, argb, 0, outW)
            }.toComposeImageBitmap()
        } finally {
            i420.release()
        }
    }.getOrNull()
