package dev.zophop.feature.chat.transfer

import android.content.Context
import dev.zophop.core.webrtc.WebRtcEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

interface WebRtcEngineListener {
    fun onOfferCreated(
        sdp: String,
        isIceRestart: Boolean,
    )

    fun onAnswerCreated(sdp: String)

    fun onIceCandidate(
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String,
    )

    fun onDataChannelOpen(transport: TransferChannelTransport)

    fun onConnectionLost(reason: String)
}

class WebRtcFileTransferEngine(
    context: Context,
    private val isSender: Boolean,
    private val iceConfig: TransferIceConfig,
    private val listener: WebRtcEngineListener,
) : PeerConnection.Observer {
    private val appContext = context.applicationContext ?: context
    private val rtcExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "zophop-transfer-webrtc").apply { isDaemon = true }
        }
    private val rtcDispatcher = rtcExecutor.asCoroutineDispatcher()
    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val scopeJob = SupervisorJob()
    private val engineScope = CoroutineScope(scopeJob + Dispatchers.IO + exceptionHandler)

    @Volatile
    private var peerConnection: PeerConnection? = null

    @Volatile
    private var dataChannel: DataChannel? = null

    @Volatile
    private var remoteDescriptionSet = false

    @Volatile
    private var disposed = false

    @Volatile
    private var drainSignal: CompletableDeferred<Unit>? = null

    @Volatile
    private var lastLowWaterTarget = TransferSessionRunner.DEFAULT_LOW_WATER_BYTES

    private val dataChannelOpenedNotified = AtomicBoolean(false)
    private val connectionLostNotified = AtomicBoolean(false)
    private val pendingRemoteCandidates = mutableListOf<IceCandidate>()
    private val incomingFramesChannel = Channel<ByteArray>(capacity = Channel.UNLIMITED)
    private var disconnectedGraceJob: Job? = null

    private val transport =
        object : TransferChannelTransport {
            override val isOpen: Boolean
                get() = !disposed && dataChannel?.state() == DataChannel.State.OPEN

            override suspend fun sendBinary(frame: ByteArray): Boolean =
                if (disposed) {
                    false
                } else {
                    try {
                        withContext(rtcDispatcher) {
                            val dc = dataChannel
                            if (!disposed && dc != null && dc.state() == DataChannel.State.OPEN) {
                                dc.send(DataChannel.Buffer(ByteBuffer.wrap(frame), true))
                            } else {
                                false
                            }
                        }
                    } catch (_: RejectedExecutionException) {
                        false
                    }
                }

            override suspend fun awaitDrain(
                highWaterBytes: Long,
                lowWaterBytes: Long,
                timeoutMs: Long,
            ): Boolean {
                lastLowWaterTarget = lowWaterBytes
                var canSend = true
                while (canSend && !disposed) {
                    val buffered = readBufferedAmount()
                    if (buffered < 0L) {
                        canSend = false
                    } else if (buffered < highWaterBytes) {
                        break
                    } else {
                        val deferred = CompletableDeferred<Unit>()
                        drainSignal = deferred
                        val recheck = readBufferedAmount()
                        if (recheck in 0L..lowWaterBytes) {
                            drainSignal = null
                            break
                        }
                        val drained = withTimeoutOrNull(timeoutMs) { deferred.await(); true } ?: false
                        drainSignal = null
                        if (!drained) canSend = false
                    }
                }
                return canSend && !disposed
            }

            override fun incomingFrames(): ReceiveChannel<ByteArray> = incomingFramesChannel
        }

    init {
        engineScope.launch(rtcDispatcher) {
            if (!disposed) {
                initPeerConnection()
            }
        }
    }

    private fun initPeerConnection() {
        val factory = WebRtcEngine.getOrCreateDataOnlyFactory(appContext)
        val iceServers =
            iceConfig.iceServers
                .filter { it.urls.isNotEmpty() }
                .map { server ->
                    PeerConnection.IceServer.builder(server.urls).apply {
                        if (server.username.isNotBlank()) setUsername(server.username)
                        if (server.credential.isNotBlank()) setPassword(server.credential)
                    }.createIceServer()
                }
        val effectiveServers =
            iceServers.ifEmpty {
                listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
            }
        val config =
            WebRtcEngine.buildRtcConfig(effectiveServers).apply {
                iceTransportsType =
                    if (iceConfig.forceRelay && iceConfig.iceServers.any { it.urls.any { u -> u.startsWith("turn", ignoreCase = true) } }) {
                        PeerConnection.IceTransportsType.RELAY
                    } else {
                        PeerConnection.IceTransportsType.ALL
                    }
            }
        val pc = factory.createPeerConnection(config, this)
        peerConnection = pc
        if (isSender && pc != null) {
            val dcInit =
                DataChannel.Init().apply {
                    ordered = true
                    maxRetransmits = -1
                }
            val dc = pc.createDataChannel(DATA_CHANNEL_LABEL, dcInit)
            dataChannel = dc
            dc?.registerObserver(DataChannelObserverImpl())
        }
    }

    private suspend fun readBufferedAmount(): Long =
        if (disposed) {
            -1L
        } else {
            try {
                withContext(rtcDispatcher) {
                    val dc = dataChannel
                    if (!disposed && dc != null && dc.state() == DataChannel.State.OPEN) {
                        dc.bufferedAmount()
                    } else {
                        -1L
                    }
                }
            } catch (_: RejectedExecutionException) {
                -1L
            }
        }

    fun canRestartIce(): Boolean {
        val dcState = dataChannel?.state()
        return !disposed &&
            peerConnection != null &&
            !connectionLostNotified.get() &&
            dcState != DataChannel.State.CLOSED &&
            dcState != DataChannel.State.CLOSING
    }

    fun startOffer(isIceRestart: Boolean = false) {
        engineScope.launch(rtcDispatcher) {
            val pc = peerConnection ?: return@launch
            if (disposed) return@launch
            if (isIceRestart) {
                pc.restartIce()
            }
            pc.createOffer(
                object : SimpleSdpObserver() {
                    override fun onCreateSuccess(sdp: SessionDescription?) {
                        if (sdp == null || disposed) return
                        engineScope.launch(rtcDispatcher) {
                            val currentPc = peerConnection ?: return@launch
                            currentPc.setLocalDescription(SimpleSdpObserver(), sdp)
                            listener.onOfferCreated(sdp.description, isIceRestart)
                        }
                    }

                    override fun onCreateFailure(error: String?) {
                        notifyConnectionLost(error ?: "Failed to create offer")
                    }
                },
                MediaConstraints(),
            )
        }
    }

    fun receiveOfferAndCreateAnswer(offerSdp: String) {
        engineScope.launch(rtcDispatcher) {
            val pc = peerConnection ?: return@launch
            if (disposed) return@launch
            val remote = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
            pc.setRemoteDescription(
                object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        engineScope.launch(rtcDispatcher) {
                            remoteDescriptionSet = true
                            drainPendingCandidates()
                            val currentPc = peerConnection ?: return@launch
                            currentPc.createAnswer(
                                object : SimpleSdpObserver() {
                                    override fun onCreateSuccess(sdp: SessionDescription?) {
                                        if (sdp == null || disposed) return
                                        engineScope.launch(rtcDispatcher) {
                                            val activePc = peerConnection ?: return@launch
                                            activePc.setLocalDescription(SimpleSdpObserver(), sdp)
                                            listener.onAnswerCreated(sdp.description)
                                        }
                                    }

                                    override fun onCreateFailure(error: String?) {
                                        notifyConnectionLost(error ?: "Failed to create answer")
                                    }
                                },
                                MediaConstraints(),
                            )
                        }
                    }

                    override fun onSetFailure(error: String?) {
                        notifyConnectionLost(error ?: "Failed to set remote offer")
                    }
                },
                remote,
            )
        }
    }

    fun receiveAnswer(answerSdp: String) {
        engineScope.launch(rtcDispatcher) {
            val pc = peerConnection ?: return@launch
            if (disposed) return@launch
            val remote = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
            pc.setRemoteDescription(
                object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        engineScope.launch(rtcDispatcher) {
                            remoteDescriptionSet = true
                            drainPendingCandidates()
                        }
                    }

                    override fun onSetFailure(error: String?) {
                        notifyConnectionLost(error ?: "Failed to set remote answer")
                    }
                },
                remote,
            )
        }
    }

    fun addRemoteIceCandidate(
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String,
    ) {
        if (candidate.isBlank()) return
        val ice = IceCandidate(sdpMid, sdpMLineIndex, candidate)
        engineScope.launch(rtcDispatcher) {
            if (disposed) return@launch
            if (!remoteDescriptionSet || peerConnection == null) {
                pendingRemoteCandidates.add(ice)
            } else {
                peerConnection?.addIceCandidate(ice)
            }
        }
    }

    private fun drainPendingCandidates() {
        val pc = peerConnection ?: return
        val iterator = pendingRemoteCandidates.iterator()
        while (iterator.hasNext()) {
            pc.addIceCandidate(iterator.next())
            iterator.remove()
        }
    }

    override fun onIceCandidate(candidate: IceCandidate?) {
        if (candidate != null && !disposed) {
            listener.onIceCandidate(candidate.sdpMid.orEmpty(), candidate.sdpMLineIndex, candidate.sdp)
        }
    }

    override fun onDataChannel(dc: DataChannel?) {
        if (isSender || disposed || dc == null) return
        if (dc.label() != DATA_CHANNEL_LABEL) return
        dataChannel = dc
        dc.registerObserver(DataChannelObserverImpl())
        if (dc.state() == DataChannel.State.OPEN && dataChannelOpenedNotified.compareAndSet(false, true)) {
            listener.onDataChannelOpen(transport)
        }
    }

    private inner class DataChannelObserverImpl : DataChannel.Observer {
        override fun onStateChange() {
            val state = dataChannel?.state() ?: return
            when (state) {
                DataChannel.State.OPEN -> {
                    if (!disposed && dataChannelOpenedNotified.compareAndSet(false, true)) {
                        listener.onDataChannelOpen(transport)
                    }
                }
                DataChannel.State.CLOSING, DataChannel.State.CLOSED -> {
                    drainSignal?.cancel(CancellationException("DataChannel $state"))
                    incomingFramesChannel.close()
                    notifyConnectionLost("DataChannel $state")
                }
                else -> Unit
            }
        }

        override fun onMessage(buffer: DataChannel.Buffer?) {
            if (buffer == null || disposed) return
            val bytes = ByteArray(buffer.data.remaining())
            buffer.data.get(bytes)
            val result = incomingFramesChannel.trySend(bytes)
            if (result.isFailure && !disposed) {
                notifyConnectionLost("Incoming frame buffer closed or failed")
            }
        }

        override fun onBufferedAmountChange(previousAmount: Long) {
            val dc = dataChannel ?: return
            if (dc.bufferedAmount() <= lastLowWaterTarget) {
                drainSignal?.complete(Unit)
            }
        }
    }

    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
        when (state) {
            PeerConnection.IceConnectionState.CONNECTED,
            PeerConnection.IceConnectionState.COMPLETED,
            -> {
                disconnectedGraceJob?.cancel()
                disconnectedGraceJob = null
            }
            PeerConnection.IceConnectionState.DISCONNECTED -> {
                disconnectedGraceJob?.cancel()
                disconnectedGraceJob =
                    engineScope.launch {
                        delay(DISCONNECTED_GRACE_MS)
                        if (!disposed) {
                            notifyConnectionLost("ICE disconnected > ${DISCONNECTED_GRACE_MS / 1000}s")
                        }
                    }
            }
            PeerConnection.IceConnectionState.FAILED,
            PeerConnection.IceConnectionState.CLOSED,
            -> {
                disconnectedGraceJob?.cancel()
                disconnectedGraceJob = null
                notifyConnectionLost("ICE $state")
            }
            else -> Unit
        }
    }

    private fun notifyConnectionLost(reason: String) {
        if (!disposed && connectionLostNotified.compareAndSet(false, true)) {
            listener.onConnectionLost(reason)
        }
    }

    override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit

    override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit

    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit

    override fun onAddStream(stream: MediaStream?) = Unit

    override fun onRemoveStream(stream: MediaStream?) = Unit

    override fun onRenegotiationNeeded() = Unit

    override fun onAddTrack(
        receiver: RtpReceiver?,
        mediaStreams: Array<out MediaStream>?,
    ) = Unit

    fun release() {
        if (disposed) return
        disposed = true
        scopeJob.cancel()
        disconnectedGraceJob?.cancel()
        drainSignal?.cancel(CancellationException("Engine released"))
        incomingFramesChannel.close()
        runCatching {
            rtcExecutor.execute {
                runCatching { dataChannel?.unregisterObserver() }
                runCatching { dataChannel?.close() }
                runCatching { dataChannel?.dispose() }
                runCatching { peerConnection?.close() }
                runCatching { peerConnection?.dispose() }
                dataChannel = null
                peerConnection = null
                rtcExecutor.shutdown()
            }
        }
    }

    companion object {
        private const val DATA_CHANNEL_LABEL = "fileTransfer"
        private const val DISCONNECTED_GRACE_MS = 5_000L
    }
}

open class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(sdp: SessionDescription?) = Unit

    override fun onSetSuccess() = Unit

    override fun onCreateFailure(error: String?) = Unit

    override fun onSetFailure(error: String?) = Unit
}
