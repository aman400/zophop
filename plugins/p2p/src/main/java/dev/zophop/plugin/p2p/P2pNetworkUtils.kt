package dev.zophop.plugin.p2p

import dev.zophop.plugin.api.UrlSecurityValidator
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException
import java.net.URI

data class InboundSocketClassification(
    val allowed: Boolean,
    val isVpn: Boolean,
    val interfaceName: String,
)

data class LocalNetworkEndpoints(
    val vpnIp: String = "",
    val lanIp: String = "",
    val vpnInterfaceName: String = "",
    val lanInterfaceName: String = "",
    val vpnEndpoint: String = "",
    val lanEndpoint: String = "",
)

object P2pNetworkUtils {
    private val VPN_IFACE_PREFIXES = listOf("tun", "tap", "wg", "tailscale", "ppp", "ipsec", "utun", "zt")

    fun detectLocalEndpoints(port: Int): LocalNetworkEndpoints {
        val validPort = port.coerceIn(P2pConstants.MIN_PORT, P2pConstants.MAX_PORT)
        val accumulator = EndpointAccumulator()

        val interfaces =
            try {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            } catch (_: SocketException) {
                emptyList()
            }

        for (iface in interfaces) {
            classifyInterfaceAddresses(iface, accumulator)
        }

        return LocalNetworkEndpoints(
            vpnIp = accumulator.vpnIp,
            lanIp = accumulator.lanIp,
            vpnInterfaceName = accumulator.vpnIface,
            lanInterfaceName = accumulator.lanIface,
            vpnEndpoint = if (accumulator.vpnIp.isNotBlank()) formatHttpsEndpoint(accumulator.vpnIp, validPort) else "",
            lanEndpoint = if (accumulator.lanIp.isNotBlank()) formatHttpsEndpoint(accumulator.lanIp, validPort) else "",
        )
    }

    private fun classifyInterfaceAddresses(
        iface: NetworkInterface,
        accumulator: EndpointAccumulator,
    ) {
        val isUp = runCatching { iface.isUp && !iface.isLoopback }.getOrDefault(false)
        if (!isUp) return
        val ifaceName = iface.name.orEmpty().lowercase()
        val isVpnIface = isVpnInterfaceName(ifaceName)

        for (addr in iface.inetAddresses.toList()) {
            val unwrapped = unwrapIpv4Mapped(addr)
            val hostAddr = cleanHostAddress(unwrapped)
            val eligible =
                hostAddr != null &&
                    !unwrapped.isLoopbackAddress &&
                    !unwrapped.isLinkLocalAddress &&
                    !unwrapped.isMulticastAddress
            if (!eligible) continue

            val isMeshVpnAddr = isVpnAddress(unwrapped)
            if (isMeshVpnAddr || (isVpnIface && unwrapped is Inet4Address)) {
                val shouldPrefer =
                    accumulator.vpnIp.isBlank() ||
                        (isMeshVpnAddr && !accumulator.vpnIsMeshIp) ||
                        (isMeshVpnAddr == accumulator.vpnIsMeshIp && unwrapped is Inet4Address && !accumulator.vpnIp.contains('.'))
                if (shouldPrefer) {
                    accumulator.vpnIp = hostAddr
                    accumulator.vpnIface = iface.name.orEmpty()
                    accumulator.vpnIsMeshIp = isMeshVpnAddr
                }
            } else if (isPrivateLanAddress(unwrapped)) {
                val currentIsIpv4 = accumulator.lanIp.contains('.')
                val candidateIsIpv4 = unwrapped is Inet4Address
                val currentPriority = lanInterfacePriority(accumulator.lanIface)
                val candidatePriority = lanInterfacePriority(ifaceName)
                val shouldPreferLan =
                    accumulator.lanIp.isBlank() ||
                        (candidateIsIpv4 && !currentIsIpv4) ||
                        (candidateIsIpv4 == currentIsIpv4 && candidatePriority > currentPriority)
                if (shouldPreferLan) {
                    accumulator.lanIp = hostAddr
                    accumulator.lanIface = iface.name.orEmpty()
                }
            }
        }
    }

    private fun lanInterfacePriority(ifaceName: String): Int {
        val lower = ifaceName.lowercase()
        return when {
            lower.startsWith("wlan") -> 3
            lower.startsWith("eth") || lower.startsWith("en") -> 2
            else -> 1
        }
    }

    private data class EndpointAccumulator(
        var vpnIp: String = "",
        var vpnIface: String = "",
        var vpnIsMeshIp: Boolean = false,
        var lanIp: String = "",
        var lanIface: String = "",
    )

    fun formatHttpsEndpoint(
        host: String,
        port: Int,
    ): String {
        val cleanHost = host.trim().removePrefix("[").removeSuffix("]").substringBefore('%')
        val formattedHost = if (cleanHost.contains(':') && !cleanHost.startsWith("http")) "[$cleanHost]" else cleanHost
        return "https://$formattedHost:$port"
    }

    fun isVpnInterfaceName(name: String): Boolean {
        val lower = name.trim().lowercase()
        return VPN_IFACE_PREFIXES.any { lower.startsWith(it) }
    }

    fun isVpnAddress(address: InetAddress): Boolean {
        val bytes = unwrapIpv4Mapped(address).address
        return when (bytes.size) {
            4 -> {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                // Tailscale / CGNAT 100.64.0.0/10
                b0 == 100 && b1 in 64..127
            }
            16 -> {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                val b2 = bytes[2].toInt() and 0xFF
                val b3 = bytes[3].toInt() and 0xFF
                // Tailscale IPv6 ULA fd7a:115c:a1e0::/48
                b0 == 0xFD && b1 == 0x7A && b2 == 0x11 && b3 == 0x5C
            }
            else -> false
        }
    }

    fun isPrivateLanAddress(address: InetAddress): Boolean {
        val bytes = unwrapIpv4Mapped(address).address
        return when (bytes.size) {
            4 -> {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                b0 == 10 || (b0 == 172 && b1 in 16..31) || (b0 == 192 && b1 == 168)
            }
            16 -> {
                val b0 = bytes[0].toInt() and 0xFF
                (b0 and 0xFE) == 0xFC
            }
            else -> false
        }
    }

    fun classifyInboundSocket(
        localAddress: InetAddress?,
        remoteAddress: InetAddress?,
        networkMode: String,
        allowLoopback: Boolean = false,
    ): InboundSocketClassification {
        if (remoteAddress == null) return InboundSocketClassification(allowed = false, isVpn = false, interfaceName = "")
        val unwrappedRemote = unwrapIpv4Mapped(remoteAddress)
        val unwrappedLocal = localAddress?.let(::unwrapIpv4Mapped)
        if (unwrappedRemote.isLoopbackAddress) {
            return InboundSocketClassification(
                allowed = allowLoopback,
                isVpn = false,
                interfaceName = "loopback",
            )
        }

        val localInterfaceName = resolveInterfaceName(unwrappedLocal)
        val isVpn =
            isVpnAddress(unwrappedRemote) ||
                (unwrappedLocal != null && isVpnAddress(unwrappedLocal)) ||
                isVpnInterfaceName(localInterfaceName)
        val vpnOnly = networkMode.equals(P2pConstants.MODE_VPN_ONLY, ignoreCase = true)
        val allowed = if (vpnOnly) isVpn else (isVpn || isPrivateLanAddress(unwrappedRemote))
        val fallbackLabel =
            when {
                isVpn -> "vpn"
                vpnOnly -> "non-vpn"
                else -> "lan"
            }
        return InboundSocketClassification(
            allowed = allowed,
            isVpn = isVpn,
            interfaceName = localInterfaceName.ifBlank { fallbackLabel },
        )
    }

    fun isAllowedInboundSocket(
        localAddress: InetAddress?,
        remoteAddress: InetAddress?,
        networkMode: String,
        allowLoopback: Boolean = false,
    ): Pair<Boolean, String> {
        val classification = classifyInboundSocket(localAddress, remoteAddress, networkMode, allowLoopback)
        return classification.allowed to classification.interfaceName
    }

    fun isLoopbackUrl(endpoint: String): Boolean {
        val trimmed = endpoint.trim()
        val uri = if (trimmed.isNotBlank()) runCatching { URI.create(trimmed) }.getOrNull() else null
        val rawHost = uri?.host?.lowercase()?.removePrefix("[")?.removeSuffix("]")?.trimEnd('.') ?: ""
        val normalized = unwrapMappedIpv4Text(rawHost) ?: rawHost
        return normalized == "localhost" ||
            normalized == "::1" ||
            normalized == "0:0:0:0:0:0:0:1" ||
            isLoopbackIpv4Literal(normalized)
    }

    fun isValidPeerEndpointUrl(
        endpoint: String,
        allowLoopback: Boolean = false,
    ): Boolean {
        val trimmed = endpoint.trim().trimEnd('/')
        val uri =
            if (trimmed.isNotBlank() && UrlSecurityValidator.isValidUrl(trimmed, allowInsecurePrivateHttp = false)) {
                runCatching { URI.create(trimmed) }.getOrNull()
            } else {
                null
            } ?: return false

        val hasCleanStructure =
            uri.scheme.equals("https", ignoreCase = true) &&
                (uri.port == -1 || uri.port in 1..P2pConstants.MAX_PORT) &&
                (uri.rawPath.isNullOrEmpty() || uri.rawPath == "/") &&
                uri.rawQuery == null &&
                uri.rawFragment == null
        val host = uri.host?.lowercase()?.removePrefix("[")?.removeSuffix("]")?.trimEnd('.') ?: ""
        return if (!hasCleanStructure || host.isBlank()) {
            false
        } else if (isLoopbackUrl(trimmed)) {
            allowLoopback
        } else if (isLocalOrMeshDomain(host)) {
            true
        } else {
            isAllowedPrivateOrVpnIpLiteral(host)
        }
    }

    private fun isLocalOrMeshDomain(host: String): Boolean =
        host.endsWith(".ts.net") ||
            host.endsWith(".tailscale.net") ||
            host.endsWith(".local") ||
            host.endsWith(".lan")

    private fun isAllowedPrivateOrVpnIpLiteral(host: String): Boolean {
        val looksLikeIpLiteral =
            host.all { it in '0'..'9' || it == '.' } ||
                (host.contains(':') && host.all { it in '0'..'9' || it in 'a'..'f' || it == ':' || it == '.' })
        val parsed = if (looksLikeIpLiteral) runCatching { InetAddress.getByName(host) }.getOrNull() else null
        val unwrapped = parsed?.let(::unwrapIpv4Mapped)
        return unwrapped != null &&
            !unwrapped.isLoopbackAddress &&
            !unwrapped.isLinkLocalAddress &&
            !unwrapped.isAnyLocalAddress &&
            !unwrapped.isMulticastAddress &&
            (isVpnAddress(unwrapped) || isPrivateLanAddress(unwrapped))
    }

    private fun isLoopbackIpv4Literal(host: String): Boolean {
        val parts = host.split(".")
        val octets = if (parts.size == 4) parts.mapNotNull { it.toIntOrNull() } else emptyList()
        return octets.size == 4 && octets.all { it in 0..255 } && octets[0] == 127
    }

    private fun unwrapMappedIpv4Text(host: String): String? {
        if (!host.startsWith("::ffff:")) return null
        val suffix = host.removePrefix("::ffff:")
        val hexParts = suffix.split(":")
        val high = hexParts.getOrNull(0)?.toIntOrNull(16)
        val low = hexParts.getOrNull(1)?.toIntOrNull(16)
        return when {
            suffix.contains('.') -> suffix
            hexParts.size == 2 && high != null && low != null && high in 0..0xFFFF && low in 0..0xFFFF ->
                "${(high ushr 8) and 0xFF}.${high and 0xFF}.${(low ushr 8) and 0xFF}.${low and 0xFF}"
            else -> null
        }
    }

    fun resolveInterfaceName(address: InetAddress?): String {
        if (address == null) return ""
        val unwrapped = unwrapIpv4Mapped(address)
        return runCatching {
            NetworkInterface.getByInetAddress(unwrapped)?.name.orEmpty()
        }.getOrDefault("")
    }

    fun unwrapIpv4Mapped(address: InetAddress): InetAddress {
        if (address is Inet6Address) {
            val bytes = address.address
            val isMapped =
                bytes.size == 16 &&
                    (0..9).all { bytes[it] == 0.toByte() } &&
                    bytes[10] == 0xFF.toByte() &&
                    bytes[11] == 0xFF.toByte()
            if (isMapped) {
                return Inet4Address.getByAddress(bytes.copyOfRange(12, 16))
            }
        }
        return address
    }

    private fun cleanHostAddress(address: InetAddress): String? {
        val raw = address.hostAddress ?: return null
        val cleaned = raw.substringBefore('%')
        return if (address is Inet6Address && cleaned.startsWith("::ffff:")) {
            cleaned.removePrefix("::ffff:")
        } else {
            cleaned
        }
    }
}
