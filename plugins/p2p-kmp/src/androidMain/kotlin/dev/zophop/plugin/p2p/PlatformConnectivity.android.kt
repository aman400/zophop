package dev.zophop.plugin.p2p

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import dev.zophop.plugin.api.PlatformContext
import java.net.Inet4Address
import java.net.InetAddress

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
internal actual fun inspectPlatformConnectivity(context: PlatformContext): P2pConnectivitySnapshot? {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
    return runCatching {
        val networks = (listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()).distinct()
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
        P2pConnectivitySnapshot(
            vpnIfaceNames = vpnIfaceNames,
            vpnEntries = vpnEntries,
            lanEntries = lanEntries,
            vpnSnapshot = P2pActiveVpnSnapshot(vpnIpStrings = vpnIps, vpnSubnets = filteredVpnSubnets),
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
        val unwrapped = P2pNetworkUtils.unwrapIpv4Mapped(la.address)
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
                    P2pNetworkUtils.isAddressInCidr(vpnAddr, lanSub.networkBytes, lanSub.prefixLength)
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
        val unwrapped = P2pNetworkUtils.unwrapIpv4Mapped(la.address)
        vpnEntries += ifaceName to unwrapped
        P2pNetworkUtils.cleanHostAddressPublic(unwrapped)?.let { vpnIps += it }
        val maxPrefix = if (unwrapped is Inet4Address) 32 else 128
        val minPrefix = if (unwrapped is Inet4Address) 8 else 32
        if (la.prefixLength in minPrefix..maxPrefix) {
            vpnSubnets += CidrSubnet(unwrapped.address, la.prefixLength)
        }
    }
    for (route in linkProps.routes) {
        val dest = route.destination
        val destAddr = P2pNetworkUtils.unwrapIpv4Mapped(dest.address)
        if (destAddr.isAnyLocalAddress || destAddr.isLoopbackAddress || destAddr.isLinkLocalAddress) continue
        val maxPrefix = if (destAddr is Inet4Address) 32 else 128
        val minPrefix = if (destAddr is Inet4Address) 8 else 32
        if (dest.prefixLength in minPrefix..maxPrefix) {
            vpnSubnets += CidrSubnet(destAddr.address, dest.prefixLength)
        }
    }
}
