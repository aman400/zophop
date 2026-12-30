package dev.zophop.plugin.p2p

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class P2pMdnsDiscoveryState(
    val isDiscovering: Boolean = false,
    val lastErrorCode: Int? = null,
    val lastErrorMessage: String = "",
    val lastScanStartedAtMs: Long = 0L,
)

data class P2pMdnsRegistrationState(
    val isAdvertising: Boolean = false,
    val lastErrorCode: Int? = null,
    val lastErrorMessage: String = "",
)

class P2pMdnsManager(
    context: Context,
) {
    private val appContext = context.applicationContext ?: context
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val callbackExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "zophop-mdns-cb").apply { isDaemon = true }
        }

    private val _discoveredPeers = MutableStateFlow<List<DiscoveredMdnsPeer>>(emptyList())
    val discoveredPeers: StateFlow<List<DiscoveredMdnsPeer>> = _discoveredPeers.asStateFlow()

    private val _discoveryState = MutableStateFlow(P2pMdnsDiscoveryState())
    val discoveryState: StateFlow<P2pMdnsDiscoveryState> = _discoveryState.asStateFlow()

    private val _registrationState = MutableStateFlow(P2pMdnsRegistrationState())
    val registrationState: StateFlow<P2pMdnsRegistrationState> = _registrationState.asStateFlow()

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var lastRegisteredSpec: RegisteredServiceSpec? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val registeredServiceName = MutableStateFlow<String?>(null)
    private val serviceInfoCallbacks = ConcurrentHashMap<String, Any>()
    private val resolveInFlight = AtomicBoolean(false)
    private val discoveryGeneration = AtomicLong(0L)
    private val pendingResolveQueue = ArrayDeque<NsdServiceInfo>()

    @Synchronized
    fun register(
        identity: P2pIdentity,
        vpnEndpoint: String,
        lanEndpoint: String,
    ) {
        val manager = nsdManager ?: return
        val port = identity.listenPort.coerceIn(P2pConstants.MIN_PORT, P2pConstants.MAX_PORT)
        val serviceName = "ZopHop-${identity.peerId.take(8)}"
        val spec =
            RegisteredServiceSpec(
                serviceName = serviceName,
                peerId = identity.peerId,
                deviceName = identity.deviceName.take(36),
                pinSha256 = identity.pinSha256,
                port = port,
                keyVersion = identity.keyVersion,
                vpnEndpoint = vpnEndpoint,
                lanEndpoint = lanEndpoint,
                username = identity.username,
            )
        if (registrationListener != null && lastRegisteredSpec == spec) {
            return
        }
        unregister()

        val info =
            NsdServiceInfo().apply {
                this.serviceName = serviceName
                this.serviceType = P2pConstants.MDNS_SERVICE_TYPE
                this.port = port
                setAttribute("v", P2pConstants.PROTOCOL_VERSION.toString())
                setAttribute("peerId", identity.peerId)
                setAttribute("name", spec.deviceName)
                setAttribute("pin", identity.pinSha256)
                setAttribute("port", port.toString())
                setAttribute("kv", identity.keyVersion.toString())
                if (vpnEndpoint.isNotBlank()) setAttribute("vpn", vpnEndpoint)
                if (lanEndpoint.isNotBlank()) setAttribute("lan", lanEndpoint)
                if (spec.username.isNotBlank()) setAttribute("un", spec.username)
            }

        val listener =
            object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(nsdServiceInfo: NsdServiceInfo) {
                    synchronized(this@P2pMdnsManager) {
                        if (registrationListener === this) {
                            registeredServiceName.value = nsdServiceInfo.serviceName
                            _registrationState.value = P2pMdnsRegistrationState(isAdvertising = true)
                        }
                    }
                }

                override fun onRegistrationFailed(
                    serviceInfo: NsdServiceInfo,
                    errorCode: Int,
                ) {
                    Log.w(TAG, "mDNS registration failed: code=$errorCode")
                    synchronized(this@P2pMdnsManager) {
                        if (registrationListener === this) {
                            registrationListener = null
                            lastRegisteredSpec = null
                            _registrationState.value =
                                P2pMdnsRegistrationState(
                                    isAdvertising = false,
                                    lastErrorCode = errorCode,
                                    lastErrorMessage = "LAN broadcast failed (mDNS error $errorCode)",
                                )
                        }
                    }
                }

                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                    synchronized(this@P2pMdnsManager) {
                        if (registrationListener === this) {
                            registeredServiceName.value = null
                            _registrationState.value = P2pMdnsRegistrationState(isAdvertising = false)
                        }
                    }
                }

                override fun onUnregistrationFailed(
                    serviceInfo: NsdServiceInfo,
                    errorCode: Int,
                ) {
                    Log.w(TAG, "mDNS unregistration failed: code=$errorCode")
                }
            }
        registrationListener = listener
        lastRegisteredSpec = spec
        runCatching {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { e ->
            Log.w(TAG, "Failed to register mDNS service: ${e.message}")
            registrationListener = null
            lastRegisteredSpec = null
            _registrationState.value =
                P2pMdnsRegistrationState(
                    isAdvertising = false,
                    lastErrorMessage = e.message ?: "Failed to advertise on local network",
                )
        }
    }

    @Synchronized
    fun unregister() {
        lastRegisteredSpec = null
        val manager = nsdManager ?: run {
            _registrationState.value = P2pMdnsRegistrationState(isAdvertising = false)
            return
        }
        val listener = registrationListener ?: run {
            _registrationState.value = P2pMdnsRegistrationState(isAdvertising = false)
            return
        }
        registrationListener = null
        runCatching {
            manager.unregisterService(listener)
        }
        registeredServiceName.value = null
        _registrationState.value = P2pMdnsRegistrationState(isAdvertising = false)
    }

    @Synchronized
    fun ensureDiscoveryStarted(localPeerId: String) {
        if (discoveryListener == null) {
            startDiscovery(localPeerId, clearExistingPeers = true)
        }
    }

    @Synchronized
    fun startDiscovery(
        localPeerId: String,
        clearExistingPeers: Boolean = true,
    ) {
        stopDiscovery()
        val manager = nsdManager
        if (manager == null) {
            _discoveryState.value =
                P2pMdnsDiscoveryState(
                    isDiscovering = false,
                    lastErrorMessage = "Network service discovery is unavailable on this device",
                )
            return
        }
        if (clearExistingPeers) {
            _discoveredPeers.value = emptyList()
        }

        val activeGeneration = discoveryGeneration.incrementAndGet()
        val scanStartedAtMs = System.currentTimeMillis()
        _discoveryState.value =
            P2pMdnsDiscoveryState(
                isDiscovering = true,
                lastScanStartedAtMs = scanStartedAtMs,
            )

        val listener =
            object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {
                    if (discoveryGeneration.get() != activeGeneration) return
                    _discoveryState.update {
                        it.copy(
                            isDiscovering = true,
                            lastErrorCode = null,
                            lastErrorMessage = "",
                        )
                    }
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (discoveryGeneration.get() != activeGeneration) return
                    if (!serviceInfo.serviceType.contains("_zophop-p2p")) return
                    if (registeredServiceName.value == serviceInfo.serviceName) return
                    resolveDiscoveredService(manager, serviceInfo, localPeerId, activeGeneration)
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    unregisterServiceInfoCallback(serviceInfo.serviceName)
                    _discoveredPeers.update { current ->
                        current.filterNot { it.serviceName == serviceInfo.serviceName }
                    }
                }

                override fun onDiscoveryStopped(serviceType: String) {
                    synchronized(this@P2pMdnsManager) {
                        if (discoveryListener === this) {
                            discoveryListener = null
                            _discoveryState.update { it.copy(isDiscovering = false) }
                        }
                    }
                }

                override fun onStartDiscoveryFailed(
                    serviceType: String,
                    errorCode: Int,
                ) {
                    Log.w(TAG, "mDNS startDiscovery failed: code=$errorCode")
                    synchronized(this@P2pMdnsManager) {
                        if (discoveryListener === this) {
                            discoveryListener = null
                            _discoveryState.update {
                                it.copy(
                                    isDiscovering = false,
                                    lastErrorCode = errorCode,
                                    lastErrorMessage = "Nearby scan failed (mDNS error $errorCode). Ensure Wi-Fi is connected.",
                                )
                            }
                        }
                    }
                    runCatching { manager.stopServiceDiscovery(this) }
                }

                override fun onStopDiscoveryFailed(
                    serviceType: String,
                    errorCode: Int,
                ) {
                    synchronized(this@P2pMdnsManager) {
                        if (discoveryListener === this) {
                            discoveryListener = null
                            _discoveryState.update { it.copy(isDiscovering = false) }
                        }
                    }
                    runCatching { manager.stopServiceDiscovery(this) }
                }
            }

        discoveryListener = listener
        runCatching {
            manager.discoverServices(P2pConstants.MDNS_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { e ->
            Log.w(TAG, "Failed to start mDNS discovery: ${e.message}")
            discoveryListener = null
            _discoveryState.update {
                it.copy(
                    isDiscovering = false,
                    lastErrorMessage = e.message ?: "Failed to start nearby mDNS discovery",
                )
            }
        }
    }

    @Synchronized
    fun stopDiscovery() {
        discoveryGeneration.incrementAndGet()
        val manager = nsdManager
        val listener = discoveryListener
        discoveryListener = null
        _discoveryState.update { it.copy(isDiscovering = false) }
        if (manager != null && listener != null) {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && manager != null) {
            serviceInfoCallbacks.values.forEach { cb ->
                @Suppress("UNCHECKED_CAST")
                runCatching { manager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback) }
            }
        }
        serviceInfoCallbacks.clear()
        synchronized(pendingResolveQueue) {
            pendingResolveQueue.clear()
        }
        resolveInFlight.set(false)
    }

    private fun resolveDiscoveredService(
        manager: NsdManager,
        serviceInfo: NsdServiceInfo,
        localPeerId: String,
        generation: Long,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val serviceName = serviceInfo.serviceName
            if (serviceInfoCallbacks.containsKey(serviceName)) {
                return
            }
            val callback =
                object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                        serviceInfoCallbacks.remove(serviceName, this)
                    }

                    override fun onServiceUpdated(updatedInfo: NsdServiceInfo) {
                        if (discoveryGeneration.get() != generation) return
                        val addresses = updatedInfo.hostAddresses
                        val preferred =
                            addresses.firstOrNull { !it.isLinkLocalAddress && it is java.net.Inet4Address }
                                ?: addresses.firstOrNull { !it.isLinkLocalAddress }
                                ?: addresses.firstOrNull()
                        val hostAddress = preferred?.let(::extractHostString) ?: ""
                        upsertDiscoveredFromInfo(updatedInfo, hostAddress, localPeerId)
                    }

                    override fun onServiceLost() {
                        _discoveredPeers.update { list ->
                            list.filterNot { it.serviceName == serviceName }
                        }
                    }

                    override fun onServiceInfoCallbackUnregistered() = Unit
                }
            serviceInfoCallbacks[serviceName] = callback
            runCatching {
                manager.registerServiceInfoCallback(serviceInfo, callbackExecutor, callback)
            }.onFailure {
                serviceInfoCallbacks.remove(serviceName, callback)
            }
        } else {
            enqueueLegacyResolve(manager, serviceInfo, localPeerId, generation)
        }
    }

    @Suppress("DEPRECATION")
    private fun enqueueLegacyResolve(
        manager: NsdManager,
        serviceInfo: NsdServiceInfo,
        localPeerId: String,
        generation: Long,
    ) {
        val next =
            synchronized(pendingResolveQueue) {
                if (discoveryGeneration.get() != generation) return
                pendingResolveQueue.addLast(serviceInfo)
                if (resolveInFlight.compareAndSet(false, true)) {
                    pendingResolveQueue.removeFirstOrNull()
                } else {
                    null
                }
            } ?: return

        resolveLegacySingle(manager, next, localPeerId, generation)
    }

    @Suppress("DEPRECATION")
    private fun resolveLegacySingle(
        manager: NsdManager,
        target: NsdServiceInfo,
        localPeerId: String,
        generation: Long,
    ) {
        if (discoveryGeneration.get() != generation) return
        runCatching {
            manager.resolveService(
                target,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(
                        serviceInfo: NsdServiceInfo,
                        errorCode: Int,
                    ) {
                        advanceLegacyResolveQueue(manager, localPeerId, generation)
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        if (discoveryGeneration.get() == generation) {
                            val hostAddress = resolved.host?.let(::extractHostString) ?: ""
                            upsertDiscoveredFromInfo(resolved, hostAddress, localPeerId)
                        }
                        advanceLegacyResolveQueue(manager, localPeerId, generation)
                    }
                },
            )
        }.onFailure {
            advanceLegacyResolveQueue(manager, localPeerId, generation)
        }
    }

    private fun advanceLegacyResolveQueue(
        manager: NsdManager,
        localPeerId: String,
        generation: Long,
    ) {
        if (discoveryGeneration.get() != generation) return
        val next = synchronized(pendingResolveQueue) { pendingResolveQueue.removeFirstOrNull() }
        if (next != null) {
            resolveLegacySingle(manager, next, localPeerId, generation)
        } else {
            resolveInFlight.set(false)
        }
    }

    private fun unregisterServiceInfoCallback(serviceName: String) {
        val manager = nsdManager ?: return
        val existing = serviceInfoCallbacks.remove(serviceName) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("UNCHECKED_CAST")
            runCatching {
                manager.unregisterServiceInfoCallback(existing as NsdManager.ServiceInfoCallback)
            }
        }
    }

    private fun upsertDiscoveredFromInfo(
        info: NsdServiceInfo,
        hostAddress: String,
        localPeerId: String,
    ) {
        val parsed = parseTxtAttributes(info.attributes, info.serviceName.orEmpty(), hostAddress, info.port) ?: return
        if (parsed.peerId.equals(localPeerId, ignoreCase = true)) return
        _discoveredPeers.update { current ->
            current.filterNot { it.peerId.equals(parsed.peerId, ignoreCase = true) } + parsed
        }
    }

    private fun extractHostString(address: InetAddress): String =
        address.hostAddress.orEmpty().substringBefore('%')

    companion object {
        private const val TAG = "P2pMdnsManager"

        fun parseTxtAttributes(
            attributes: Map<String, ByteArray?>,
            serviceName: String,
            host: String,
            port: Int,
        ): DiscoveredMdnsPeer? {
            fun attr(key: String): String =
                attributes[key]?.let { String(it, StandardCharsets.UTF_8).trim() }.orEmpty()

            val peerId = attr("peerId")
            val pin = attr("pin")
            if (peerId.isBlank() || pin.isBlank()) return null

            val resolvedPort =
                attr("port").toIntOrNull()?.takeIf { it in P2pConstants.MIN_PORT..P2pConstants.MAX_PORT }
                    ?: port.takeIf { it in P2pConstants.MIN_PORT..P2pConstants.MAX_PORT }
                    ?: P2pConstants.DEFAULT_PORT
            val fallbackEndpoint =
                if (host.isNotBlank()) P2pNetworkUtils.formatHttpsEndpoint(host, resolvedPort) else ""

            return DiscoveredMdnsPeer(
                serviceName = serviceName,
                peerId = peerId,
                deviceName = attr("name").ifBlank { serviceName.ifBlank { "ZopHop Peer" } },
                host = host,
                port = resolvedPort,
                pinSha256 = P2pCrypto.normalizePin(pin),
                vpnEndpoint = attr("vpn"),
                lanEndpoint = attr("lan").ifBlank { fallbackEndpoint },
                keyVersion = attr("kv").toIntOrNull() ?: 1,
                username = attr("un").let { if (it.isBlank()) "" else P2pIdentityStore.normalizeUsername(it) },
            )
        }
    }
}

private data class RegisteredServiceSpec(
    val serviceName: String,
    val peerId: String,
    val deviceName: String,
    val pinSha256: String,
    val port: Int,
    val keyVersion: Int,
    val vpnEndpoint: String,
    val lanEndpoint: String,
    val username: String,
)
