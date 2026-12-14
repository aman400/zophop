package dev.zophop.core.webrtc

import android.content.Context
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.audio.JavaAudioDeviceModule

object WebRtcEngine {
    private var factory: PeerConnectionFactory? = null
    private var dataOnlyFactory: PeerConnectionFactory? = null
    var eglBase: EglBase? = null
        private set

    @Synchronized
    fun getOrCreateDataOnlyFactory(context: Context): PeerConnectionFactory {
        dataOnlyFactory?.let { return it }
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions(),
        )
        return PeerConnectionFactory.builder()
            .createPeerConnectionFactory()
            .also { dataOnlyFactory = it }
    }

    @Synchronized
    fun getOrCreateFactory(context: Context): PeerConnectionFactory {
        if (factory != null) return factory!!

        val egl = EglBase.create()
        eglBase = egl

        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )

        val audioDeviceModule = JavaAudioDeviceModule.builder(context.applicationContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()

        val encoderFactory = DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(egl.eglBaseContext)

        val newFactory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDeviceModule)
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()

        audioDeviceModule.release()
        factory = newFactory
        return newFactory
    }

    fun buildRtcConfig(iceServers: List<PeerConnection.IceServer>): PeerConnection.RTCConfiguration {
        val config = PeerConnection.RTCConfiguration(iceServers)
        config.tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
        config.bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        config.rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        config.continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        config.keyType = PeerConnection.KeyType.ECDSA
        config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        return config
    }
}
