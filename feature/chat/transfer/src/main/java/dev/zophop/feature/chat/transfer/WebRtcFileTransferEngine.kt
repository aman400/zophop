package dev.zophop.feature.chat.transfer

import android.content.Context
import dev.zophop.core.webrtc.WebRtcEngine
import dev.zophop.data.ChatRichPayload
import dev.zophop.plugin.p2p.P2pFileTransferSignalPacket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer

interface WebRtcTransferCallback {
    fun onIceCandidate(candidate: IceCandidate)
    fun onTransferProgress(completedChunks: Int, totalChunks: Int)
    fun onTransferComplete()
    fun onTransferFailed(reason: String)
    fun onOfferCreated(sdp: SessionDescription)
    fun onAnswerCreated(sdp: SessionDescription)
}

class WebRtcFileTransferEngine(
    private val context: Context,
    private val isSender: Boolean,
    private val payload: ChatRichPayload,
    private val callback: WebRtcTransferCallback,
) : PeerConnection.Observer {

    private val rtcEngine = WebRtcEngine.getOrCreateFactory(context)
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null

    private val engineScope = CoroutineScope(Dispatchers.IO + Job())
    private var isTransferring = false

    private val receivedChunks = mutableListOf<ByteArray>()
    private var totalExpectedChunks = 0

    init {
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
        val config = WebRtcEngine.buildRtcConfig(iceServers)
        peerConnection = rtcEngine.createPeerConnection(config, this)

        if (isSender) {
            val init = DataChannel.Init().apply {
                ordered = true
                maxRetransmits = -1
            }
            dataChannel = peerConnection?.createDataChannel("fileTransfer", init)
            dataChannel?.registerObserver(DataChannelObserverImpl())
        }
    }

    fun startTransferAsSender() {
        peerConnection?.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp != null) {
                    peerConnection?.setLocalDescription(this, sdp)
                    callback.onOfferCreated(sdp)
                }
            }
        }, MediaConstraints())
    }

    fun receiveOfferAndCreateAnswer(offerSdp: String) {
        val sdp = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        peerConnection?.setRemoteDescription(SimpleSdpObserver(), sdp)

        peerConnection?.createAnswer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp != null) {
                    peerConnection?.setLocalDescription(this, sdp)
                    callback.onAnswerCreated(sdp)
                }
            }
        }, MediaConstraints())
    }

    fun receiveAnswer(answerSdp: String) {
        val sdp = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        peerConnection?.setRemoteDescription(SimpleSdpObserver(), sdp)
    }

    fun addRemoteIceCandidate(candidate: IceCandidate) {
        peerConnection?.addIceCandidate(candidate)
    }

    override fun onIceCandidate(candidate: IceCandidate?) {
        candidate?.let { callback.onIceCandidate(it) }
    }

    override fun onDataChannel(dc: DataChannel?) {
        if (!isSender && dc != null && dc.label() == "fileTransfer") {
            dataChannel = dc
            dataChannel?.registerObserver(DataChannelObserverImpl())
            totalExpectedChunks = (payload.sizeBytes.toFloat() / payload.chunkSize).toInt() +
                                  (if (payload.sizeBytes % payload.chunkSize > 0) 1 else 0)
        }
    }

    private fun startSendingFile() {
        if (isTransferring) return
        isTransferring = true
        engineScope.launch {
            val totalBytes = payload.sizeBytes
            val chunkSize = payload.chunkSize
            val totalChunks = (totalBytes.toFloat() / chunkSize).toInt() + (if (totalBytes % chunkSize > 0) 1 else 0)

            for (i in 0 until totalChunks) {
                if (dataChannel?.state() != DataChannel.State.OPEN) {
                    callback.onTransferFailed("DataChannel closed prematurely")
                    return@launch
                }

                // Throttle sending if buffered amount > 256KB to avoid native memory crashes
                while ((dataChannel?.bufferedAmount() ?: 0L) > 256_000L) {
                    delay(10)
                }

                val offset = i.toLong() * chunkSize
                val chunk = ChunkedFileIOManager.readDecryptedChunk(context, payload.mediaId, offset, chunkSize)
                if (chunk == null) {
                    callback.onTransferFailed("Failed to read file chunk")
                    return@launch
                }

                val buffer = DataChannel.Buffer(ByteBuffer.wrap(chunk), true)
                dataChannel?.send(buffer)
                callback.onTransferProgress(i + 1, totalChunks)
            }
            callback.onTransferComplete()
        }
    }

    private inner class DataChannelObserverImpl : DataChannel.Observer {
        override fun onStateChange() {
            if (isSender && dataChannel?.state() == DataChannel.State.OPEN) {
                startSendingFile()
            }
        }
        override fun onMessage(buffer: DataChannel.Buffer?) {
            if (isSender || buffer == null) return

            val data = ByteArray(buffer.data.remaining())
            buffer.data.get(data)
            receivedChunks.add(data)

            callback.onTransferProgress(receivedChunks.size, totalExpectedChunks)

            if (receivedChunks.size >= totalExpectedChunks) {
                engineScope.launch {
                    val success = ChunkedFileIOManager.assembleEncryptedMedia(context, payload.mediaId, receivedChunks)
                    if (success) {
                        callback.onTransferComplete()
                    } else {
                        callback.onTransferFailed("Failed to write received file to disk")
                    }
                }
            }
        }
        override fun onBufferedAmountChange(previousAmount: Long) {}
    }

    override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
        if (state == PeerConnection.IceConnectionState.FAILED || state == PeerConnection.IceConnectionState.DISCONNECTED) {
            callback.onTransferFailed("ICE Connection Failed/Disconnected")
        }
    }
    override fun onIceConnectionReceivingChange(receiving: Boolean) {}
    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
    override fun onAddStream(stream: MediaStream?) {}
    override fun onRemoveStream(stream: MediaStream?) {}
    override fun onRenegotiationNeeded() {}
    override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {}

    fun release() {
        isTransferring = false
        dataChannel?.dispose()
        peerConnection?.dispose()
    }
}

open class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(sdp: SessionDescription?) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String?) {}
    override fun onSetFailure(error: String?) {}
}
