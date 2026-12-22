package dev.zophop.desktop

import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener

class DesktopMdnsManager {
    private val _discoveredPeers = MutableStateFlow<List<DiscoveredMdnsPeer>>(emptyList())
    val discoveredPeers: StateFlow<List<DiscoveredMdnsPeer>> = _discoveredPeers.asStateFlow()

    private var jmdns: JmDNS? = null
    private var registeredService: ServiceInfo? = null
    private var localPeerId: String = ""

    private val listener =
        object : ServiceListener {
            override fun serviceAdded(event: ServiceEvent) {
                jmdns?.requestServiceInfo(event.type, event.name, true)
            }

            override fun serviceRemoved(event: ServiceEvent) {
                val peerId = event.info?.getPropertyString("peerId").orEmpty()
                if (peerId.isNotBlank()) {
                    _discoveredPeers.value = _discoveredPeers.value.filterNot { it.peerId == peerId }
                }
            }

            override fun serviceResolved(event: ServiceEvent) {
                val info = event.info ?: return
                val peerId = info.getPropertyString("peerId")?.trim().orEmpty()
                if (peerId.isBlank() || peerId == localPeerId) return
                val host = info.inetAddresses.firstOrNull()?.hostAddress ?: return
                val port = info.port
                val deviceName = info.getPropertyString("name")?.trim().orEmpty().ifBlank { event.name }
                val pinSha256 = info.getPropertyString("pin")?.trim().orEmpty()
                val entry =
                    DiscoveredMdnsPeer(
                        serviceName = event.name,
                        peerId = peerId,
                        deviceName = deviceName,
                        host = host,
                        port = port,
                        pinSha256 = pinSha256,
                        vpnEndpoint = "",
                        lanEndpoint = "https://$host:$port",
                    )
                _discoveredPeers.value =
                    (_discoveredPeers.value.filterNot { it.peerId == peerId } + entry)
            }
        }

    fun start(
        peerId: String,
        deviceName: String,
        port: Int,
    ) {
        stop()
        localPeerId = peerId
        runCatching {
            val instance = JmDNS.create(InetAddress.getLocalHost())
            jmdns = instance
            val serviceType = "${P2pConstants.MDNS_SERVICE_TYPE}local."
            instance.addServiceListener(serviceType, listener)
            if (port > 0) {
                val props = mapOf("peerId" to peerId, "name" to deviceName)
                val info = ServiceInfo.create(serviceType, "zophop-${peerId.take(8)}", port, 0, 0, props)
                instance.registerService(info)
                registeredService = info
            }
        }
    }

    fun stop() {
        runCatching {
            registeredService?.let { jmdns?.unregisterService(it) }
            jmdns?.close()
        }
        registeredService = null
        jmdns = null
        _discoveredPeers.value = emptyList()
    }
}
