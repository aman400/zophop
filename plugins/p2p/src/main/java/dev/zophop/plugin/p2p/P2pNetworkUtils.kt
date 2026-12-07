package dev.zophop.plugin.p2p

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import dev.zophop.plugin.api.UrlSecurityValidator
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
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

data class CidrSubnet(
    val networkBytes: ByteArray,
    val prefixLength: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CidrSubnet) return false
        return prefixLength == other.prefixLength && networkBytes.contentEquals(other.networkBytes)
    }

    override fun hashCode(): Int = 31 * networkBytes.contentHashCode() + prefixLength
}

object P2pNetworkUtils {
    private val VPN_IFACE_PREFIXES = listOf("tun", "tap", "wg", "tailscale", "ppp", "ipsec", "utun", "zt", "nebula")
    private val CELLULAR_IFACE_PREFIXES = listOf("rmnet", "ccmni", "pdp", "wwan", "v4-rmnet", "clat", "seth_lte")

    @Volatile
    private var registeredContextRef: WeakReference<Context>? = null

    private val registeredContext: Context?
        get() = registeredContextRef?.get()

    @Volatile
    private var cachedVpnSnapshot: ActiveVpnSnapshot = ActiveVpnSnapshot()

    fun registerContext(context: Context) {
        registeredContextRef = WeakReference(context.applicationContext ?: context)
    }

    fun detectLocalEndpoints(
        port: Int,
        context: Context? = registeredContext,
    ): LocalNetworkEndpoints {
        val validPort = port.coerceIn(P2pConstants.MIN_PORT, P2pConstants.MAX_PORT)
        val accumulator = EndpointAccumulator()

        val cmSnapshot = context?.let(::inspectConnectivityManager)
        if (cmSnapshot != null) {
            cachedVpnSnapshot = cmSnapshot.vpnSnapshot
            cmSnapshot.vpnEntries.forEach { (ifaceName, addr) ->
                classifyCandidateAddress(
                    ifaceName = ifaceName,
                    addr = addr,
                    isTransportVpn = true,
                    isTransportLan = false,
                    accumulator = accumulator,
                )
            }
            cmSnapshot.lanEntries.forEach { (ifaceName, addr) ->
                classifyCandidateAddress(
                    ifaceName = ifaceName,
                    addr = addr,
                    isTransportVpn = false,
                    isTransportLan = true,
                    accumulator = accumulator,
                )
            }
        }

        val interfaces =
            runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            }.getOrDefault(emptyList())

        val vpnIfaceNames = cmSnapshot?.vpnIfaceNames.orEmpty()
        for (iface in interfaces) {
            classifyInterfaceAddresses(iface, vpnIfaceNames, accumulator)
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
        knownVpnIfaceNames: Set<String>,
        accumulator: EndpointAccumulator,
    ) {
        val isUp = runCatching { iface.isUp && !iface.isLoopback }.getOrDefault(false)
        if (!isUp) return
        val rawName = iface.name.orEmpty()
        val lowerName = rawName.lowercase()
        if (isCellularInterfaceName(lowerName)) return

        val isTransportVpn = lowerName in knownVpnIfaceNames
        val addresses = runCatching { iface.inetAddresses.toList() }.getOrDefault(emptyList())
        for (addr in addresses) {
            classifyCandidateAddress(
                ifaceName = rawName,
                addr = addr,
                isTransportVpn = isTransportVpn,
                isTransportLan = false,
                accumulator = accumulator,
            )
        }
    }

    private fun classifyCandidateAddress(
        ifaceName: String,
        addr: InetAddress,
        isTransportVpn: Boolean,
        isTransportLan: Boolean,
        accumulator: EndpointAccumulator,
    ) {
        val lowerName = ifaceName.trim().lowercase()
        val unwrapped = unwrapIpv4Mapped(addr)
        val hostAddr = cleanHostAddress(unwrapped)
        if (hostAddr == null || isCellularInterfaceName(lowerName) || !isEligibleUnicastAddress(unwrapped)) return

        val isVpnIface = isTransportVpn || isVpnInterfaceName(lowerName)
        val isMeshVpnAddr = isVpnAddress(unwrapped)
        val isVpnCandidate =
            if (isVpnIface) {
                unwrapped is Inet4Address || isMeshVpnAddr || isUlaAddress(unwrapped)
            } else {
                !isTransportLan && !isLanInterfaceName(lowerName) && isMeshVpnAddr
            }

        if (isVpnCandidate) {
            val candidateIsIpv4 = unwrapped is Inet4Address
            if (shouldPreferVpnCandidate(accumulator, isVpnIface, isMeshVpnAddr, candidateIsIpv4)) {
                accumulator.vpnIp = hostAddr
                accumulator.vpnIface = ifaceName
                accumulator.vpnIsMeshIp = isMeshVpnAddr
                accumulator.vpnFromVpnIface = isVpnIface
            }
        } else if (!isVpnIface && isPrivateLanAddress(unwrapped)) {
            val currentIsIpv4 = accumulator.lanIp.contains('.')
            val candidateIsIpv4 = unwrapped is Inet4Address
            val currentPriority = lanInterfacePriority(accumulator.lanIface, accumulator.lanFromTransport)
            val candidatePriority = lanInterfacePriority(lowerName, isTransportLan)
            val shouldPreferLan =
                accumulator.lanIp.isBlank() ||
                    (candidateIsIpv4 && !currentIsIpv4) ||
                    (candidateIsIpv4 == currentIsIpv4 && candidatePriority > currentPriority)
            if (shouldPreferLan) {
                accumulator.lanIp = hostAddr
                accumulator.lanIface = ifaceName
                accumulator.lanFromTransport = isTransportLan
            }
        }
    }

    private fun isEligibleUnicastAddress(unwrapped: InetAddress): Boolean =
        !unwrapped.isLoopbackAddress &&
            !unwrapped.isLinkLocalAddress &&
            !unwrapped.isAnyLocalAddress &&
            !unwrapped.isMulticastAddress

    private fun shouldPreferVpnCandidate(
        accumulator: EndpointAccumulator,
        isVpnIface: Boolean,
        isMeshVpnAddr: Boolean,
        candidateIsIpv4: Boolean,
    ): Boolean {
        val currentIsIpv4 = accumulator.vpnIp.contains('.')
        return when {
            accumulator.vpnIp.isBlank() -> true
            isVpnIface != accumulator.vpnFromVpnIface -> isVpnIface
            isMeshVpnAddr != accumulator.vpnIsMeshIp -> isMeshVpnAddr
            candidateIsIpv4 != currentIsIpv4 -> candidateIsIpv4
            else -> false
        }
    }

    private fun lanInterfacePriority(
        ifaceName: String,
        fromTransport: Boolean,
    ): Int {
        val lower = ifaceName.lowercase()
        val transportBoost = if (fromTransport) 10 else 0
        val ifaceScore =
            when {
                lower.startsWith("wlan") -> 3
                lower.startsWith("eth") || lower.startsWith("en") -> 2
                else -> 1
            }
        return transportBoost + ifaceScore
    }

    private fun isLanInterfaceName(lowerName: String): Boolean =
        lowerName.startsWith("wlan") || lowerName.startsWith("eth") || lowerName.startsWith("en")

    private fun isUlaAddress(address: InetAddress): Boolean {
        val bytes = address.address
        return bytes.size == 16 && ((bytes[0].toInt() and 0xFE) == 0xFC)
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun inspectConnectivityManager(context: Context): ConnectivitySnapshot? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        return runCatching {
            val networks =
                (listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList())
                    .distinct()
            val vpnEntries = mutableListOf<Pair<String, InetAddress>>()
            val lanEntries = mutableListOf<Pair<String, InetAddress>>()
            val vpnIfaceNames = mutableSetOf<String>()
            val vpnIps = mutableSetOf<String>()
            val vpnSubnets = mutableListOf<CidrSubnet>()
            val lanSubnets = mutableListOf<CidrSubnet>()

            for (network in networks) {
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull() ?: continue
                val linkProps = runCatching { cm.getLinkProperties(network) }.getOrNull() ?: continue
                val ifaceName = linkProps.interfaceName.orEmpty().ifBlank { "vpn" }
                val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                val isLan =
                    !isVpn &&
                        (
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                        )
                if (isVpn) {
                    vpnIfaceNames += ifaceName.lowercase()
                    collectVpnLinkMetadata(linkProps, ifaceName, vpnEntries, vpnIps, vpnSubnets)
                } else if (isLan) {
                    collectLanLinkMetadata(linkProps, ifaceName, lanEntries, lanSubnets)
                }
            }

            val filteredVpnSubnets = filterOutLanSubnets(vpnSubnets, lanSubnets)
            ConnectivitySnapshot(
                vpnIfaceNames = vpnIfaceNames,
                vpnEntries = vpnEntries,
                lanEntries = lanEntries,
                vpnSnapshot = ActiveVpnSnapshot(vpnIpStrings = vpnIps, vpnSubnets = filteredVpnSubnets),
            )
        }.getOrNull()
    }

    private fun collectLanLinkMetadata(
        linkProps: LinkProperties,
        ifaceName: String,
        lanEntries: MutableList<Pair<String, InetAddress>>,
        lanSubnets: MutableList<CidrSubnet>,
    ) {
        for (la in linkProps.linkAddresses) {
            val unwrapped = unwrapIpv4Mapped(la.address)
            lanEntries += ifaceName to unwrapped
            val minPrefix = if (unwrapped is Inet4Address) 8 else 32
            val maxPrefix = if (unwrapped is Inet4Address) 32 else 128
            if (la.prefixLength in minPrefix..maxPrefix) {
                lanSubnets += CidrSubnet(unwrapped.address, la.prefixLength)
            }
        }
    }

    private fun filterOutLanSubnets(
        vpnSubnets: List<CidrSubnet>,
        lanSubnets: List<CidrSubnet>,
    ): List<CidrSubnet> =
        vpnSubnets.filterNot { vpnSub ->
            val vpnAddr = runCatching { InetAddress.getByAddress(vpnSub.networkBytes) }.getOrNull()
            vpnAddr != null &&
                lanSubnets.any { lanSub ->
                    lanSub.networkBytes.size == vpnSub.networkBytes.size &&
                        lanSub.prefixLength == vpnSub.prefixLength &&
                        isAddressInCidr(vpnAddr, lanSub.networkBytes, lanSub.prefixLength)
                }
        }

    private fun collectVpnLinkMetadata(
        linkProps: LinkProperties,
        ifaceName: String,
        vpnEntries: MutableList<Pair<String, InetAddress>>,
        vpnIps: MutableSet<String>,
        vpnSubnets: MutableList<CidrSubnet>,
    ) {
        for (la in linkProps.linkAddresses) {
            val unwrapped = unwrapIpv4Mapped(la.address)
            vpnEntries += ifaceName to unwrapped
            cleanHostAddress(unwrapped)?.let { vpnIps += it }
            val maxPrefix = if (unwrapped is Inet4Address) 32 else 128
            val minPrefix = if (unwrapped is Inet4Address) 8 else 32
            if (la.prefixLength in minPrefix..maxPrefix) {
                vpnSubnets += CidrSubnet(unwrapped.address, la.prefixLength)
            }
        }
        for (route in linkProps.routes) {
            val dest = route.destination
            val destAddr = unwrapIpv4Mapped(dest.address)
            if (destAddr.isAnyLocalAddress || destAddr.isLoopbackAddress || destAddr.isLinkLocalAddress) continue
            val maxPrefix = if (destAddr is Inet4Address) 32 else 128
            val minPrefix = if (destAddr is Inet4Address) 8 else 32
            if (dest.prefixLength in minPrefix..maxPrefix) {
                vpnSubnets += CidrSubnet(destAddr.address, dest.prefixLength)
            }
        }
    }

    private data class EndpointAccumulator(
        var vpnIp: String = "",
        var vpnIface: String = "",
        var vpnIsMeshIp: Boolean = false,
        var vpnFromVpnIface: Boolean = false,
        var lanIp: String = "",
        var lanIface: String = "",
        var lanFromTransport: Boolean = false,
    )

    private data class ActiveVpnSnapshot(
        val vpnIpStrings: Set<String> = emptySet(),
        val vpnSubnets: List<CidrSubnet> = emptyList(),
    )

    private data class ConnectivitySnapshot(
        val vpnIfaceNames: Set<String>,
        val vpnEntries: List<Pair<String, InetAddress>>,
        val lanEntries: List<Pair<String, InetAddress>>,
        val vpnSnapshot: ActiveVpnSnapshot,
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

    fun isCellularInterfaceName(name: String): Boolean {
        val lower = name.trim().lowercase()
        return CELLULAR_IFACE_PREFIXES.any { lower.startsWith(it) }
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

    fun isLocalVpnAddress(
        address: InetAddress,
        context: Context? = registeredContext,
    ): Boolean {
        val unwrapped = unwrapIpv4Mapped(address)
        val host = cleanHostAddress(unwrapped) ?: return false
        val snapshot = currentVpnSnapshot(context)
        return host in snapshot.vpnIpStrings
    }

    fun isAddressOnActiveVpnSubnet(
        address: InetAddress,
        context: Context? = registeredContext,
    ): Boolean {
        val unwrapped = unwrapIpv4Mapped(address)
        if (unwrapped.isLoopbackAddress || unwrapped.isLinkLocalAddress || unwrapped.isAnyLocalAddress) {
            return false
        }
        val snapshot = currentVpnSnapshot(context)
        return snapshot.vpnSubnets.any { subnet ->
            isAddressInCidr(unwrapped, subnet.networkBytes, subnet.prefixLength)
        }
    }

    fun isVpnEndpointUrl(
        endpoint: String,
        context: Context? = registeredContext,
    ): Boolean {
        val uri = runCatching { URI.create(endpoint.trim()) }.getOrNull()
        val host = uri?.host?.lowercase()?.removePrefix("[")?.removeSuffix("]")
        val parsed = if (host != null && !host.endsWith(".ts.net") && !host.endsWith(".tailscale.net")) {
            runCatching { InetAddress.getByName(host) }.getOrNull()
        } else {
            null
        }
        return when {
            host.isNullOrBlank() -> false
            host.endsWith(".ts.net") || host.endsWith(".tailscale.net") -> true
            parsed == null -> false
            else -> isVpnAddress(parsed) || isAddressOnActiveVpnSubnet(parsed, context)
        }
    }

    private fun currentVpnSnapshot(context: Context?): ActiveVpnSnapshot {
        val existing = cachedVpnSnapshot
        val live = context?.let(::inspectConnectivityManager)?.vpnSnapshot
        if (live != null) {
            cachedVpnSnapshot = live
        }
        return live ?: existing
    }

    fun isAddressInCidr(
        address: InetAddress,
        networkBytes: ByteArray,
        prefixLength: Int,
    ): Boolean {
        val addrBytes = unwrapIpv4Mapped(address).address
        val maxBits = addrBytes.size * 8
        val validShape = addrBytes.size == networkBytes.size && prefixLength in 1..maxBits
        if (!validShape) return false
        val fullBytes = prefixLength / 8
        val remainingBits = prefixLength % 8
        val fullBytesMatch = (0 until fullBytes).all { idx -> addrBytes[idx] == networkBytes[idx] }
        val partialMatches =
            if (remainingBits == 0) {
                true
            } else {
                val mask = (0xFF shl (8 - remainingBits)) and 0xFF
                (addrBytes[fullBytes].toInt() and mask) == (networkBytes[fullBytes].toInt() and mask)
            }
        return fullBytesMatch && partialMatches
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
                (unwrappedLocal != null && (isVpnAddress(unwrappedLocal) || isLocalVpnAddress(unwrappedLocal))) ||
                isVpnInterfaceName(localInterfaceName) ||
                isAddressOnActiveVpnSubnet(unwrappedRemote)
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
        return when {
            !hasCleanStructure || host.isBlank() -> false
            isLoopbackUrl(trimmed) -> allowLoopback
            isLocalOrMeshDomain(host) -> true
            else -> isAllowedPrivateOrVpnIpLiteral(host)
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
            (isVpnAddress(unwrapped) || isPrivateLanAddress(unwrapped) || isAddressOnActiveVpnSubnet(unwrapped))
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

    fun cleanHostAddressPublic(address: InetAddress): String? = cleanHostAddress(unwrapIpv4Mapped(address))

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
