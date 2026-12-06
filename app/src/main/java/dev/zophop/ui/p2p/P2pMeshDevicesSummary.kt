package dev.zophop.ui.p2p

import dev.zophop.plugin.p2p.P2pConstants

data class P2pMeshDevicesSummary(
    val peerId: String = "",
    val keyVersion: Int = 1,
    val isListenerRunning: Boolean = false,
    val listenPort: Int = P2pConstants.DEFAULT_PORT,
    val vpnEndpoint: String = "",
    val lanEndpoint: String = "",
    val pairedPeerCount: Int = 0,
    val isRotatingCert: Boolean = false,
)
