package dev.zophop.feature.calls.engine

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.telecom.CallsManager
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.feature.calls.domain.CallAudioDevice
import dev.zophop.feature.calls.domain.CallAudioRoute
import dev.zophop.feature.calls.domain.CallIceConfig
import dev.zophop.feature.calls.domain.CallMediaEngine
import dev.zophop.feature.calls.domain.CallTransportMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WebRtcCallMediaEngine
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : CallMediaEngine {
        private val appContext = context.applicationContext ?: context
        private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        private val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        private val connectivityManager =
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        private val mainHandler = Handler(Looper.getMainLooper())
        private val webrtcExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "zophop-webrtc").apply { isDaemon = true }
            }
        private val webrtcDispatcher = webrtcExecutor.asCoroutineDispatcher()
        private val scopeExceptionHandler =
            CoroutineExceptionHandler { _, _ -> }
        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + scopeExceptionHandler)

        @Volatile
        private var listener: CallMediaEngine.Listener? = null

        @Volatile
        private var peerConnectionFactory: PeerConnectionFactory? = null

        @Volatile
        private var peerConnection: PeerConnection? = null

        @Volatile
        private var audioSource: AudioSource? = null

        @Volatile
        private var localAudioTrack: AudioTrack? = null

        @Volatile
        private var isFactoryInitialized = false

        @Volatile
        private var telecomRegistered = false

        @Volatile
        private var isDisposingOrClosed = false

        @Volatile
        private var desiredMuted = false

        @Volatile
        private var activeNetworkHandle: Long? = null

        private val audioSessionGeneration = AtomicLong(0L)
        private val pendingSdpDeferreds = CopyOnWriteArrayList<CompletableDeferred<*>>()

        private var audioFocusRequest: AudioFocusRequest? = null
        private var isAudioSessionActive = false
        private var currentRoute: CallAudioRoute = CallAudioRoute.EARPIECE
        private var currentDeviceId: String = CallAudioDevice.ID_EARPIECE
        private var availableDevices: List<CallAudioDevice> = CallAudioDevice.defaultDevices()
        private var knownDeviceIds: Set<String> = emptySet()
        private val audioDeviceInfoIdMap = mutableMapOf<String, Int>()
        private var audioDeviceCallback: AudioDeviceCallback? = null
        private var commDeviceChangedListener: Any? = null
        private var networkCallback: ConnectivityManager.NetworkCallback? = null
        private var lastEndpointHint: String = ""

        override fun setListener(listener: CallMediaEngine.Listener?) {
            this.listener = listener
        }

        override suspend fun createOffer(
            callId: String,
            displayName: String,
            endpointHint: String,
            iceConfig: CallIceConfig,
        ): Result<String> =
            runCatching {
                prepareAudioSession()
                withContext(webrtcDispatcher) {
                    lastEndpointHint = endpointHint
                    val pc = createPeerConnectionLocked(iceConfig)
                    val offer = awaitCreateOffer(pc)
                    awaitSetLocalDescription(pc, offer)
                    offer.description
                }
            }

        override suspend fun acceptOfferAndCreateAnswer(
            callId: String,
            displayName: String,
            remoteOfferSdp: String,
            endpointHint: String,
            iceConfig: CallIceConfig,
        ): Result<String> =
            runCatching {
                prepareAudioSession()
                withContext(webrtcDispatcher) {
                    lastEndpointHint = endpointHint
                    val pc = createPeerConnectionLocked(iceConfig)
                    val remoteSdp = SessionDescription(SessionDescription.Type.OFFER, remoteOfferSdp)
                    awaitSetRemoteDescription(pc, remoteSdp)
                    val answer = awaitCreateAnswer(pc)
                    awaitSetLocalDescription(pc, answer)
                    answer.description
                }
            }

        override suspend fun setRemoteAnswer(remoteAnswerSdp: String): Result<Unit> =
            withContext(webrtcDispatcher) {
                runCatching {
                    val pc = peerConnection ?: error("No active PeerConnection")
                    val remoteSdp = SessionDescription(SessionDescription.Type.ANSWER, remoteAnswerSdp)
                    awaitSetRemoteDescription(pc, remoteSdp)
                }
            }

        override suspend fun createIceRestartOffer(): Result<String> =
            withContext(webrtcDispatcher) {
                runCatching {
                    val pc = peerConnection ?: error("No active PeerConnection")
                    pc.restartIce()
                    val offer = awaitCreateOffer(pc, iceRestart = true)
                    awaitSetLocalDescription(pc, offer)
                    offer.description
                }
            }

        override suspend fun acceptIceRestartOfferAndCreateAnswer(remoteOfferSdp: String): Result<String> =
            withContext(webrtcDispatcher) {
                runCatching {
                    val pc = peerConnection ?: error("No active PeerConnection")
                    if (pc.signalingState() == PeerConnection.SignalingState.HAVE_LOCAL_OFFER) {
                        awaitSetLocalDescription(pc, SessionDescription(SessionDescription.Type.ROLLBACK, ""))
                    }
                    val remoteSdp = SessionDescription(SessionDescription.Type.OFFER, remoteOfferSdp)
                    awaitSetRemoteDescription(pc, remoteSdp)
                    val answer = awaitCreateAnswer(pc)
                    awaitSetLocalDescription(pc, answer)
                    answer.description
                }
            }

        override suspend fun applyIceRestartAnswer(remoteAnswerSdp: String): Result<Unit> =
            withContext(webrtcDispatcher) {
                runCatching {
                    val pc = peerConnection ?: error("No active PeerConnection")
                    val remoteSdp = SessionDescription(SessionDescription.Type.ANSWER, remoteAnswerSdp)
                    awaitSetRemoteDescription(pc, remoteSdp)
                }
            }

        override fun addRemoteIceCandidate(
            candidateSdp: String,
            sdpMid: String,
            sdpMLineIndex: Int,
        ) {
            if (candidateSdp.isBlank()) return
            engineScope.launch(webrtcDispatcher) {
                val pc = peerConnection ?: return@launch
                val candidate = IceCandidate(sdpMid, sdpMLineIndex, candidateSdp)
                runCatching {
                    pc.addIceCandidate(candidate)
                }
            }
        }

        override fun setMuted(muted: Boolean) {
            desiredMuted = muted
            engineScope.launch(webrtcDispatcher) {
                localAudioTrack?.setEnabled(!muted)
            }
        }

        override fun selectAudioRoute(route: CallAudioRoute) {
            engineScope.launch(Dispatchers.Main.immediate) {
                val devices = enumerateAvailableDevices()
                val target =
                    devices.firstOrNull { it.route == route }
                        ?: CallAudioDevice(id = route.name, route = route, name = route.label)
                applyAndNotifyDevice(target, devices)
            }
        }

        override fun selectAudioDevice(device: CallAudioDevice) {
            engineScope.launch(Dispatchers.Main.immediate) {
                val devices = enumerateAvailableDevices()
                val target =
                    devices.firstOrNull { it.id == device.id }
                        ?: devices.firstOrNull { it.route == device.route }
                        ?: device
                applyAndNotifyDevice(target, devices)
            }
        }

        override fun refreshAudioRoutes() {
            engineScope.launch(Dispatchers.Main.immediate) {
                if (!isAudioSessionActive) return@launch
                val devices = enumerateAvailableDevices()
                knownDeviceIds = devices.map { it.id }.toSet()
                val active =
                    devices.firstOrNull { it.id == currentDeviceId }
                        ?: pickDefaultDevice(devices)
                applyAndNotifyDevice(active, devices)
            }
        }

        override fun close() {
            isDisposingOrClosed = true
            desiredMuted = false
            val expectedGeneration = audioSessionGeneration.get()
            cancelPendingSdpOperations("Call closed")
            engineScope.launch(webrtcDispatcher) {
                runCatching { peerConnection?.close() }
                runCatching { peerConnection?.dispose() }
                peerConnection = null
                runCatching { localAudioTrack?.dispose() }
                localAudioTrack = null
                runCatching { audioSource?.dispose() }
                audioSource = null
            }
            engineScope.launch(Dispatchers.Main.immediate) {
                restoreAudioSession(expectedGeneration)
            }
        }

        private fun ensureFactory(): PeerConnectionFactory {
            peerConnectionFactory?.let { return it }
            if (!isFactoryInitialized) {
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions
                        .builder(appContext)
                        .setEnableInternalTracer(false)
                        .createInitializationOptions(),
                )
                isFactoryInitialized = true
            }
            val adm =
                JavaAudioDeviceModule
                    .builder(appContext)
                    .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
                    .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
                    .createAudioDeviceModule()
            val factory =
                PeerConnectionFactory
                    .builder()
                    .setAudioDeviceModule(adm)
                    .createPeerConnectionFactory()
            adm.release()
            peerConnectionFactory = factory
            return factory
        }

        private fun createPeerConnectionLocked(iceConfig: CallIceConfig): PeerConnection {
            runCatching { peerConnection?.close() }
            runCatching { peerConnection?.dispose() }
            runCatching { localAudioTrack?.dispose() }
            runCatching { audioSource?.dispose() }

            val factory = ensureFactory()
            val rtcIceServers = buildRtcIceServers(iceConfig)
            val rtcConfig =
                PeerConnection.RTCConfiguration(rtcIceServers).apply {
                    sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                    continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                    iceCandidatePoolSize = if (rtcIceServers.isNotEmpty()) 2 else 1
                    iceTransportsType =
                        if (iceConfig.forceRelay && rtcIceServers.isNotEmpty()) {
                            PeerConnection.IceTransportsType.RELAY
                        } else {
                            PeerConnection.IceTransportsType.ALL
                        }
                }
            val observer =
                object : PeerConnection.Observer {
                    override fun onIceCandidate(candidate: IceCandidate?) {
                        if (candidate == null || isDisposingOrClosed) return
                        listener?.onLocalIceCandidate(
                            candidateSdp = candidate.sdp,
                            sdpMid = candidate.sdpMid.orEmpty(),
                            sdpMLineIndex = candidate.sdpMLineIndex,
                        )
                    }

                    override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                        if (isDisposingOrClosed) return
                        when (newState) {
                            PeerConnection.PeerConnectionState.CONNECTED -> notifyConnectedWithDetectedTransport()
                            PeerConnection.PeerConnectionState.DISCONNECTED -> listener?.onReconnecting()
                            PeerConnection.PeerConnectionState.FAILED ->
                                listener?.onIceRestartRequested("Peer connection interrupted")
                            else -> Unit
                        }
                    }

                    override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                        if (isDisposingOrClosed) return
                        when (newState) {
                            PeerConnection.IceConnectionState.CONNECTED,
                            PeerConnection.IceConnectionState.COMPLETED,
                            -> notifyConnectedWithDetectedTransport()
                            PeerConnection.IceConnectionState.DISCONNECTED -> listener?.onReconnecting()
                            PeerConnection.IceConnectionState.FAILED ->
                                listener?.onIceRestartRequested("Audio ICE connection interrupted")
                            else -> Unit
                        }
                    }

                    override fun onSignalingChange(newState: PeerConnection.SignalingState?) = Unit

                    override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

                    override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) = Unit

                    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit

                    override fun onAddStream(stream: MediaStream?) = Unit

                    override fun onRemoveStream(stream: MediaStream?) = Unit

                    override fun onDataChannel(dataChannel: DataChannel?) = Unit

                    override fun onRenegotiationNeeded() = Unit

                    override fun onAddTrack(
                        receiver: RtpReceiver?,
                        mediaStreams: Array<out MediaStream>?,
                    ) = Unit
                }

            val pc = factory.createPeerConnection(rtcConfig, observer) ?: error("Unable to create PeerConnection")
            val audioConstraints =
                MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                }
            val source = factory.createAudioSource(audioConstraints)
            val track = factory.createAudioTrack(LOCAL_AUDIO_TRACK_ID, source)
            track.setEnabled(!desiredMuted)
            pc.addTrack(track, listOf(LOCAL_MEDIA_STREAM_ID))
            peerConnection = pc
            audioSource = source
            localAudioTrack = track
            return pc
        }

        private suspend fun prepareAudioSession() {
            val sessionGen = audioSessionGeneration.incrementAndGet()
            withContext(Dispatchers.Main.immediate) {
                if (audioSessionGeneration.get() != sessionGen) return@withContext
                isDisposingOrClosed = false
                registerNetworkCallback()
                ensureTelecomRegisteredBestEffort()
                val manager = audioManager ?: return@withContext
                runCatching {
                    val attrs =
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    val focusRequest =
                        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                            .setAudioAttributes(attrs)
                            .build()
                    audioFocusRequest = focusRequest
                    manager.requestAudioFocus(focusRequest)
                    manager.mode = AudioManager.MODE_IN_COMMUNICATION
                }
                isAudioSessionActive = true
                registerAudioCallbacks(manager)
                val devices = enumerateAvailableDevices()
                knownDeviceIds = devices.map { it.id }.toSet()
                val preferred = pickDefaultDevice(devices)
                applyAndNotifyDevice(preferred, devices)
            }
        }

        private fun restoreAudioSession(expectedGeneration: Long) {
            if (audioSessionGeneration.get() != expectedGeneration) return
            isAudioSessionActive = false
            unregisterNetworkCallback()
            val manager = audioManager ?: return
            unregisterAudioCallbacks(manager)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    manager.clearCommunicationDevice()
                } else {
                    @Suppress("DEPRECATION")
                    manager.isSpeakerphoneOn = false
                    @Suppress("DEPRECATION")
                    manager.stopBluetoothSco()
                    @Suppress("DEPRECATION")
                    manager.isBluetoothScoOn = false
                }
                manager.mode = AudioManager.MODE_NORMAL
                audioFocusRequest?.let { manager.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            }
            availableDevices = CallAudioDevice.defaultDevices()
            knownDeviceIds = emptySet()
            audioDeviceInfoIdMap.clear()
            currentRoute = CallAudioRoute.EARPIECE
            currentDeviceId = CallAudioDevice.ID_EARPIECE
        }

        private fun registerAudioCallbacks(manager: AudioManager) {
            if (audioDeviceCallback == null) {
                val callback =
                    object : AudioDeviceCallback() {
                        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                            if (!isAudioSessionActive) return
                            val devices = enumerateAvailableDevices()
                            val newlyPluggedHeadset =
                                devices.firstOrNull { dev ->
                                    (dev.route == CallAudioRoute.BLUETOOTH || dev.route == CallAudioRoute.WIRED_HEADSET) &&
                                        dev.id !in knownDeviceIds
                                }
                            knownDeviceIds = devices.map { it.id }.toSet()
                            if (newlyPluggedHeadset != null) {
                                applyAndNotifyDevice(newlyPluggedHeadset, devices)
                            } else {
                                notifyRouteState(devices)
                            }
                        }

                        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                            if (!isAudioSessionActive) return
                            val devices = enumerateAvailableDevices()
                            knownDeviceIds = devices.map { it.id }.toSet()
                            val activeStillPresent = devices.any { it.id == currentDeviceId }
                            if (!activeStillPresent) {
                                val fallback = pickDefaultDevice(devices)
                                applyAndNotifyDevice(fallback, devices)
                            } else {
                                notifyRouteState(devices)
                            }
                        }
                    }
                audioDeviceCallback = callback
                manager.registerAudioDeviceCallback(callback, mainHandler)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && commDeviceChangedListener == null) {
                registerCommDeviceChangedListenerApi31(manager)
            }
        }

        @RequiresApi(Build.VERSION_CODES.S)
        private fun registerCommDeviceChangedListenerApi31(manager: AudioManager) {
            val changeListener =
                AudioManager.OnCommunicationDeviceChangedListener { activeInfo ->
                    if (!isAudioSessionActive || activeInfo == null) return@OnCommunicationDeviceChangedListener
                    val devices = enumerateAvailableDevices()
                    val matched =
                        devices.firstOrNull { audioDeviceInfoIdMap[it.id] == activeInfo.id }
                            ?: routeForAudioDeviceType(activeInfo.type)?.let { r ->
                                devices.firstOrNull { it.route == r }
                            }
                    if (matched != null && matched.id != currentDeviceId) {
                        currentDeviceId = matched.id
                        currentRoute = matched.route
                        notifyRouteState(devices)
                    }
                }
            commDeviceChangedListener = changeListener
            runCatching {
                manager.addOnCommunicationDeviceChangedListener(appContext.mainExecutor, changeListener)
            }.onFailure {
                commDeviceChangedListener = null
            }
        }

        private fun unregisterAudioCallbacks(manager: AudioManager) {
            audioDeviceCallback?.let { callback ->
                runCatching { manager.unregisterAudioDeviceCallback(callback) }
            }
            audioDeviceCallback = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (commDeviceChangedListener as? AudioManager.OnCommunicationDeviceChangedListener)?.let { l ->
                    runCatching { manager.removeOnCommunicationDeviceChangedListener(l) }
                }
            }
            commDeviceChangedListener = null
        }

        private fun registerNetworkCallback() {
            val cm = connectivityManager ?: return
            if (networkCallback != null) return
            activeNetworkHandle = runCatching { cm.activeNetwork?.networkHandle }.getOrNull()
            val callback =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val handle = network.networkHandle
                        val previous = activeNetworkHandle
                        activeNetworkHandle = handle
                        val switchedNetwork = previous != null && previous != handle
                        if (switchedNetwork && isAudioSessionActive && !isDisposingOrClosed) {
                            listener?.onNetworkChanged()
                        }
                    }

                    override fun onLost(network: Network) {
                        val lostActiveNetwork = activeNetworkHandle == network.networkHandle
                        if (lostActiveNetwork && isAudioSessionActive && !isDisposingOrClosed) {
                            listener?.onReconnecting()
                        }
                    }
                }
            networkCallback = callback
            runCatching {
                cm.registerDefaultNetworkCallback(callback)
            }.onFailure {
                networkCallback = null
            }
        }

        private fun unregisterNetworkCallback() {
            val cm = connectivityManager ?: return
            networkCallback?.let { callback ->
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
            networkCallback = null
            activeNetworkHandle = null
        }

        private fun pickDefaultDevice(devices: List<CallAudioDevice>): CallAudioDevice =
            devices.firstOrNull { it.route == CallAudioRoute.BLUETOOTH }
                ?: devices.firstOrNull { it.route == CallAudioRoute.WIRED_HEADSET }
                ?: devices.firstOrNull { it.route == CallAudioRoute.EARPIECE }
                ?: devices.firstOrNull { it.route == CallAudioRoute.SPEAKER }
                ?: CallAudioDevice(
                    id = CallAudioDevice.ID_EARPIECE,
                    route = CallAudioRoute.EARPIECE,
                    name = CallAudioRoute.EARPIECE.label,
                )

        private fun applyAndNotifyDevice(
            device: CallAudioDevice,
            devices: List<CallAudioDevice>,
        ) {
            val applied = applyAudioDevice(device)
            val resolvedDevice =
                if (applied) {
                    device
                } else {
                    devices.firstOrNull { it.route == CallAudioRoute.EARPIECE }
                        ?: devices.firstOrNull { it.route == CallAudioRoute.SPEAKER }
                        ?: device
                }
            currentDeviceId = resolvedDevice.id
            currentRoute = resolvedDevice.route
            notifyRouteState(devices, resolvedDevice)
        }

        private fun notifyRouteState(
            devices: List<CallAudioDevice>,
            activeDevice: CallAudioDevice? = devices.firstOrNull { it.id == currentDeviceId },
        ) {
            availableDevices = devices
            val routes = devices.map { it.route }.distinct()
            listener?.onAudioRouteChanged(
                activeRoute = currentRoute,
                availableRoutes = routes,
                activeDevice = activeDevice,
                availableDevices = devices,
            )
        }

        private fun enumerateAvailableDevices(): List<CallAudioDevice> {
            val manager = audioManager ?: return CallAudioDevice.defaultDevices()
            val candidateInfos =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    manager.availableCommunicationDevices
                } else {
                    manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
                }
            return buildDeviceListFromInfos(candidateInfos)
        }

        private fun buildDeviceListFromInfos(infos: List<AudioDeviceInfo>): List<CallAudioDevice> {
            val bondedNamesByAddress = loadBondedBluetoothDeviceNames()
            audioDeviceInfoIdMap.clear()

            val bluetoothByKey = linkedMapOf<String, RankedAudioDevice>()
            val wiredDevices = mutableListOf<CallAudioDevice>()
            var earpieceDevice: CallAudioDevice? = null
            var speakerDevice: CallAudioDevice? = null

            infos.forEach { info ->
                when (info.type) {
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_HEARING_AID,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    -> {
                        val priority = bluetoothPriority(info.type)
                        val name = resolveBluetoothName(info, bondedNamesByAddress)
                        val addr = extractDeviceAddress(info).lowercase()
                        val dedupeKey = addr.ifBlank { name.lowercase() }
                        val existing = bluetoothByKey[dedupeKey]
                        if (existing == null || priority > existing.priority) {
                            val devId = "bt_${info.id}"
                            audioDeviceInfoIdMap[devId] = info.id
                            bluetoothByKey[dedupeKey] =
                                RankedAudioDevice(
                                    priority = priority,
                                    device = CallAudioDevice(id = devId, route = CallAudioRoute.BLUETOOTH, name = name),
                                )
                        }
                    }
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    -> {
                        if (wiredDevices.isEmpty()) {
                            val devId = "wired_${info.id}"
                            val label =
                                info.productName?.toString()?.trim()?.takeIf { it.isNotBlank() && it != Build.MODEL }
                                    ?: CallAudioRoute.WIRED_HEADSET.label
                            audioDeviceInfoIdMap[devId] = info.id
                            wiredDevices.add(
                                CallAudioDevice(id = devId, route = CallAudioRoute.WIRED_HEADSET, name = label),
                            )
                        }
                    }
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> {
                        if (earpieceDevice == null) {
                            audioDeviceInfoIdMap[CallAudioDevice.ID_EARPIECE] = info.id
                            earpieceDevice =
                                CallAudioDevice(
                                    id = CallAudioDevice.ID_EARPIECE,
                                    route = CallAudioRoute.EARPIECE,
                                    name = CallAudioRoute.EARPIECE.label,
                                )
                        }
                    }
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> {
                        if (speakerDevice == null) {
                            audioDeviceInfoIdMap[CallAudioDevice.ID_SPEAKER] = info.id
                            speakerDevice =
                                CallAudioDevice(
                                    id = CallAudioDevice.ID_SPEAKER,
                                    route = CallAudioRoute.SPEAKER,
                                    name = CallAudioRoute.SPEAKER.label,
                                )
                        }
                    }
                    else -> Unit
                }
            }

            val result = mutableListOf<CallAudioDevice>()
            bluetoothByKey.values.forEach { result.add(it.device) }
            result.addAll(wiredDevices)
            result.add(
                earpieceDevice
                    ?: CallAudioDevice(
                        id = CallAudioDevice.ID_EARPIECE,
                        route = CallAudioRoute.EARPIECE,
                        name = CallAudioRoute.EARPIECE.label,
                    ),
            )
            result.add(
                speakerDevice
                    ?: CallAudioDevice(
                        id = CallAudioDevice.ID_SPEAKER,
                        route = CallAudioRoute.SPEAKER,
                        name = CallAudioRoute.SPEAKER.label,
                    ),
            )
            return result
        }

        private fun bluetoothPriority(type: Int): Int =
            when (type) {
                AudioDeviceInfo.TYPE_BLE_HEADSET -> 4
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> 3
                AudioDeviceInfo.TYPE_HEARING_AID -> 2
                else -> 1
            }

        private fun routeForAudioDeviceType(type: Int): CallAudioRoute? =
            when (type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> CallAudioRoute.SPEAKER
                AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> CallAudioRoute.EARPIECE
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_HEARING_AID,
                -> CallAudioRoute.BLUETOOTH
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                -> CallAudioRoute.WIRED_HEADSET
                else -> null
            }

        private fun extractDeviceAddress(info: AudioDeviceInfo): String =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { info.address }.getOrDefault("").trim()
            } else {
                ""
            }

        private fun resolveBluetoothName(
            info: AudioDeviceInfo,
            bondedNamesByAddress: Map<String, String>,
        ): String {
            val address = extractDeviceAddress(info)
            val bondedName = if (address.isNotBlank()) bondedNamesByAddress[address.uppercase()] else null
            val productName =
                info.productName?.toString()?.trim()?.takeIf { candidate ->
                    candidate.isNotBlank() &&
                        !candidate.equals(Build.MODEL, ignoreCase = true) &&
                        !candidate.equals("Android", ignoreCase = true)
                }
            return bondedName?.takeIf { it.isNotBlank() }
                ?: productName
                ?: CallAudioRoute.BLUETOOTH.label
        }

        @SuppressLint("MissingPermission")
        private fun loadBondedBluetoothDeviceNames(): Map<String, String> {
            val hasBtPermission =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
                        PackageManager.PERMISSION_GRANTED
                } else {
                    ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH) ==
                        PackageManager.PERMISSION_GRANTED
                }
            if (!hasBtPermission) return emptyMap()
            return runCatching {
                bluetoothManager?.adapter?.bondedDevices
                    ?.associate { device ->
                        val label = device.name?.trim().orEmpty()
                        device.address.uppercase() to label
                    }.orEmpty()
            }.getOrDefault(emptyMap())
        }

        private fun applyAudioDevice(device: CallAudioDevice): Boolean {
            val manager = audioManager ?: return false
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    applyAudioDeviceApi31(manager, device)
                } else {
                    applyAudioRouteLegacy(manager, device.route)
                    true
                }
            }.getOrDefault(false)
        }

        @RequiresApi(Build.VERSION_CODES.S)
        private fun applyAudioDeviceApi31(
            manager: AudioManager,
            device: CallAudioDevice,
        ): Boolean {
            val available = manager.availableCommunicationDevices
            val mappedAndroidId = audioDeviceInfoIdMap[device.id]
            val targetById = mappedAndroidId?.let { id -> available.firstOrNull { it.id == id } }
            val targetTypes =
                when (device.route) {
                    CallAudioRoute.SPEAKER -> listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                    CallAudioRoute.BLUETOOTH ->
                        listOf(
                            AudioDeviceInfo.TYPE_BLE_HEADSET,
                            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                            AudioDeviceInfo.TYPE_HEARING_AID,
                        )
                    CallAudioRoute.WIRED_HEADSET ->
                        listOf(
                            AudioDeviceInfo.TYPE_WIRED_HEADSET,
                            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                            AudioDeviceInfo.TYPE_USB_HEADSET,
                        )
                    CallAudioRoute.EARPIECE -> listOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
                }
            val resolvedDevice = targetById ?: available.firstOrNull { it.type in targetTypes }
            return when {
                resolvedDevice != null -> manager.setCommunicationDevice(resolvedDevice)
                device.route == CallAudioRoute.EARPIECE -> {
                    manager.clearCommunicationDevice()
                    true
                }
                else -> false
            }
        }

        @Suppress("DEPRECATION")
        private fun applyAudioRouteLegacy(
            manager: AudioManager,
            route: CallAudioRoute,
        ) {
            when (route) {
                CallAudioRoute.SPEAKER -> {
                    manager.isBluetoothScoOn = false
                    manager.stopBluetoothSco()
                    manager.isSpeakerphoneOn = true
                }
                CallAudioRoute.BLUETOOTH -> {
                    manager.isSpeakerphoneOn = false
                    manager.startBluetoothSco()
                    manager.isBluetoothScoOn = true
                }
                CallAudioRoute.WIRED_HEADSET, CallAudioRoute.EARPIECE -> {
                    manager.isBluetoothScoOn = false
                    manager.stopBluetoothSco()
                    manager.isSpeakerphoneOn = false
                }
            }
        }

        private fun ensureTelecomRegisteredBestEffort() {
            if (telecomRegistered) return
            if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.MANAGE_OWN_CALLS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            runCatching {
                val callsManager = CallsManager(appContext)
                callsManager.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE)
                telecomRegistered = true
            }
        }

        private suspend fun awaitCreateOffer(
            pc: PeerConnection,
            iceRestart: Boolean = false,
        ): SessionDescription {
            val deferred = CompletableDeferred<SessionDescription>()
            val constraints =
                MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
                    if (iceRestart) {
                        mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
                    }
                }
            pc.createOffer(
                object : SdpObserver {
                    override fun onCreateSuccess(sdp: SessionDescription?) {
                        if (sdp != null) {
                            deferred.complete(sdp)
                        } else {
                            deferred.completeExceptionally(IllegalStateException("Null offer SDP"))
                        }
                    }

                    override fun onCreateFailure(error: String?) {
                        deferred.completeExceptionally(IllegalStateException(error ?: "Create offer failed"))
                    }

                    override fun onSetSuccess() = Unit

                    override fun onSetFailure(error: String?) = Unit
                },
                constraints,
            )
            return awaitTrackedSdpOperation(deferred)
        }

        private suspend fun awaitCreateAnswer(pc: PeerConnection): SessionDescription {
            val deferred = CompletableDeferred<SessionDescription>()
            val constraints =
                MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
                }
            pc.createAnswer(
                object : SdpObserver {
                    override fun onCreateSuccess(sdp: SessionDescription?) {
                        if (sdp != null) {
                            deferred.complete(sdp)
                        } else {
                            deferred.completeExceptionally(IllegalStateException("Null answer SDP"))
                        }
                    }

                    override fun onCreateFailure(error: String?) {
                        deferred.completeExceptionally(IllegalStateException(error ?: "Create answer failed"))
                    }

                    override fun onSetSuccess() = Unit

                    override fun onSetFailure(error: String?) = Unit
                },
                constraints,
            )
            return awaitTrackedSdpOperation(deferred)
        }

        private suspend fun awaitSetLocalDescription(
            pc: PeerConnection,
            sdp: SessionDescription,
        ) {
            val deferred = CompletableDeferred<Unit>()
            pc.setLocalDescription(
                object : SdpObserver {
                    override fun onSetSuccess() {
                        deferred.complete(Unit)
                    }

                    override fun onSetFailure(error: String?) {
                        deferred.completeExceptionally(IllegalStateException(error ?: "Set local SDP failed"))
                    }

                    override fun onCreateSuccess(p0: SessionDescription?) = Unit

                    override fun onCreateFailure(p0: String?) = Unit
                },
                sdp,
            )
            awaitTrackedSdpOperation(deferred)
        }

        private suspend fun awaitSetRemoteDescription(
            pc: PeerConnection,
            sdp: SessionDescription,
        ) {
            val deferred = CompletableDeferred<Unit>()
            pc.setRemoteDescription(
                object : SdpObserver {
                    override fun onSetSuccess() {
                        deferred.complete(Unit)
                    }

                    override fun onSetFailure(error: String?) {
                        deferred.completeExceptionally(IllegalStateException(error ?: "Set remote SDP failed"))
                    }

                    override fun onCreateSuccess(p0: SessionDescription?) = Unit

                    override fun onCreateFailure(p0: String?) = Unit
                },
                sdp,
            )
            awaitTrackedSdpOperation(deferred)
        }

        private suspend fun <T> awaitTrackedSdpOperation(deferred: CompletableDeferred<T>): T {
            pendingSdpDeferreds.add(deferred)
            return try {
                withTimeout(SDP_OPERATION_TIMEOUT_MS) {
                    deferred.await()
                }
            } finally {
                pendingSdpDeferreds.remove(deferred)
            }
        }

        private fun cancelPendingSdpOperations(reason: String) {
            val snapshot = pendingSdpDeferreds.toList()
            pendingSdpDeferreds.clear()
            snapshot.forEach { deferred ->
                deferred.completeExceptionally(IllegalStateException(reason))
            }
        }

        private fun buildRtcIceServers(iceConfig: CallIceConfig): List<PeerConnection.IceServer> =
            iceConfig.iceServers
                .filter { it.urls.isNotEmpty() }
                .mapNotNull { server ->
                    runCatching {
                        val builder = PeerConnection.IceServer.builder(server.urls)
                        if (server.username.isNotBlank()) {
                            builder.setUsername(server.username)
                        }
                        if (server.credential.isNotBlank()) {
                            builder.setPassword(server.credential)
                        }
                        builder.createIceServer()
                    }.getOrNull()
                }

        private fun notifyConnectedWithDetectedTransport() {
            if (isDisposingOrClosed) return
            val fallback =
                if (lastEndpointHint.contains("100.")) {
                    CallTransportMode.VPN
                } else {
                    CallTransportMode.DIRECT_P2P
                }
            listener?.onConnected(fallback)
            val pc = peerConnection ?: return
            runCatching {
                pc.getStats { report ->
                    if (isDisposingOrClosed) return@getStats
                    val statsMap = report?.statsMap ?: return@getStats
                    val selectedPair =
                        statsMap.values.firstOrNull { stat ->
                            stat.type == "candidate-pair" &&
                                stat.members["state"] == "succeeded" &&
                                stat.members["nominated"] == true
                        } ?: statsMap.values.firstOrNull { stat ->
                            stat.type == "candidate-pair" && stat.members["state"] == "succeeded"
                        }
                    val localType =
                        (selectedPair?.members?.get("localCandidateId") as? String)
                            ?.let { statsMap[it]?.members?.get("candidateType") as? String }
                            .orEmpty()
                    val remoteType =
                        (selectedPair?.members?.get("remoteCandidateId") as? String)
                            ?.let { statsMap[it]?.members?.get("candidateType") as? String }
                            .orEmpty()
                    val detected = resolveTransportModeFromCandidates(localType, remoteType, lastEndpointHint)
                    if (detected != null && !isDisposingOrClosed) {
                        listener?.onConnected(detected)
                    }
                }
            }
        }

        private data class RankedAudioDevice(
            val priority: Int,
            val device: CallAudioDevice,
        )

        companion object {
            private const val LOCAL_AUDIO_TRACK_ID = "zophop-audio-0"
            private const val LOCAL_MEDIA_STREAM_ID = "zophop-stream-0"
            private const val SDP_OPERATION_TIMEOUT_MS = 10_000L

            internal fun resolveTransportModeFromCandidates(
                localCandidateType: String,
                remoteCandidateType: String,
                endpointHint: String,
            ): CallTransportMode? {
                val local = localCandidateType.lowercase()
                val remote = remoteCandidateType.lowercase()
                return when {
                    local == "relay" || remote == "relay" -> CallTransportMode.RELAY
                    local == "srflx" || remote == "srflx" || local == "prflx" || remote == "prflx" ->
                        CallTransportMode.STUN
                    local == "host" || remote == "host" ->
                        if (endpointHint.contains("100.")) CallTransportMode.VPN else CallTransportMode.DIRECT_LAN
                    else -> null
                }
            }
        }
    }
