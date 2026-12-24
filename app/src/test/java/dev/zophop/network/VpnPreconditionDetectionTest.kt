package dev.zophop.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.executors.AndroidCoreExecutorFactory
import dev.zophop.domain.engine.executors.VpnCheckExecutor
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.ui.TestApp
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo
import java.net.NetworkInterface

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
@Suppress("DEPRECATION")
class VpnPreconditionDetectionTest {
    private lateinit var context: Context
    private lateinit var cm: ConnectivityManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        shadowOf(cm).clearAllNetworks()
    }

    private fun hasHostVpnInterface(): Boolean =
        runCatching {
            NetworkInterface
                .getNetworkInterfaces()
                ?.toList()
                .orEmpty()
                .any { iface -> iface.isUp && !iface.isLoopback && PreconditionEvaluator.isVpnInterfaceName(iface.name) }
        }.getOrDefault(false)

    private fun setupWifiActiveWithOptionalSplitTunnelVpn(
        includeVpn: Boolean,
        vpnInterfaceName: String? = null,
    ) {
        val wifiNetwork: Network = ShadowNetwork.newInstance(100)
        val wifiInfo =
            ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_WIFI,
                0,
                true,
                NetworkInfo.State.CONNECTED,
            )
        val wifiCaps = ShadowNetworkCapabilities.newInstance()
        shadowOf(wifiCaps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        shadowOf(wifiCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).addNetwork(wifiNetwork, wifiInfo)
        shadowOf(cm).setNetworkCapabilities(wifiNetwork, wifiCaps)
        shadowOf(cm).setActiveNetworkInfo(wifiInfo)

        if (includeVpn) {
            val vpnNetwork: Network = ShadowNetwork.newInstance(200)
            val vpnInfo =
                ShadowNetworkInfo.newInstance(
                    NetworkInfo.DetailedState.CONNECTED,
                    ConnectivityManager.TYPE_VPN,
                    0,
                    true,
                    NetworkInfo.State.CONNECTED,
                )
            val vpnCaps = ShadowNetworkCapabilities.newInstance()
            shadowOf(vpnCaps).addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            val linkProps =
                LinkProperties().apply {
                    if (vpnInterfaceName != null) {
                        interfaceName = vpnInterfaceName
                    }
                }
            shadowOf(cm).addNetwork(vpnNetwork, vpnInfo)
            shadowOf(cm).setNetworkCapabilities(vpnNetwork, vpnCaps)
            shadowOf(cm).setLinkProperties(vpnNetwork, linkProps)
        }
    }

    @Test
    fun isVpnConnected_detectsSplitTunnelVpnWhenWifiIsActiveNetwork() {
        setupWifiActiveWithOptionalSplitTunnelVpn(includeVpn = true, vpnInterfaceName = "wg0")

        val evaluator = PreconditionEvaluator(context = context)
        assertTrue(
            "PreconditionEvaluator must detect TRANSPORT_VPN in allNetworks even when activeNetwork is Wi-Fi",
            evaluator.isVpnConnected(),
        )

        val preCheck = PreCheckManager(context = context)
        assertTrue(
            "PreCheckManager must detect TRANSPORT_VPN in allNetworks even when activeNetwork is Wi-Fi",
            preCheck.isVpnConnected(),
        )
    }

    @Test
    fun isVpnConnected_returnsFalseWhenOnlyWifiActiveAndNoVpnInterface() {
        assumeFalse("Host OS already has an active VPN-like interface (e.g. macOS utun)", hasHostVpnInterface())
        setupWifiActiveWithOptionalSplitTunnelVpn(includeVpn = false)

        val evaluator = PreconditionEvaluator(context = context)
        assertFalse(evaluator.isVpnConnected())

        val preCheck = PreCheckManager(context = context)
        assertFalse(preCheck.isVpnConnected())
    }

    @Test
    fun vpnCheckExecutor_detectsSplitTunnelVpnAndReadsLinkPropertiesInterface() =
        runTest {
            setupWifiActiveWithOptionalSplitTunnelVpn(includeVpn = true, vpnInterfaceName = "wg0")

            val executor = VpnCheckExecutor()
            val execContext = ExecutionContext()
            val node =
                WorkflowNode(
                    id = "vpn_wg",
                    name = "WireGuard VPN",
                    type = NodeType.VPN_CHECK,
                    configJson = """{"requireConnected":"true","requiredInterface":"wg"}""",
                )

            val result = executor.execute(node, execContext, context)
            assertTrue("Expected success for split-tunnel wg0 VPN, got: $result", result is NodeExecutionResult.Success)
            assertEquals("true", execContext.get("vpn_connected"))
            assertEquals("wg0", execContext.get("vpn_interface"))
            assertEquals("WIREGUARD", execContext.get("vpn_type"))
        }

    @Test
    fun vpnCheckExecutor_failsWhenRequiredInterfaceDoesNotMatchLinkProperties() =
        runTest {
            setupWifiActiveWithOptionalSplitTunnelVpn(includeVpn = true, vpnInterfaceName = "wg0")

            val executor = VpnCheckExecutor()
            val execContext = ExecutionContext()
            val node =
                WorkflowNode(
                    id = "vpn_ts",
                    name = "Tailscale VPN",
                    type = NodeType.VPN_CHECK,
                    configJson = """{"requireConnected":"true","requiredInterface":"tailscale"}""",
                )

            val result = executor.execute(node, execContext, context)
            assertTrue(result is NodeExecutionResult.Failed)
            assertTrue((result as NodeExecutionResult.Failed).reason.contains("wg0"))
        }

    @Test
    fun isVpnInterfaceName_matchesExpectedVpnInterfacesAndRejectsNonVpn() {
        val vpnNames =
            listOf(
                "tun0",
                "utun3",
                "wg0",
                "wg-mullvad",
                "tailscale0",
                "com.tailscale.ipn",
                "wireguard0",
                "ppp0",
                "ipsec0",
                "tap0",
                "zt0",
                "nebula1",
                "pflow0",
            )
        vpnNames.forEach { name ->
            assertTrue("Expected VPN interface match for '$name'", PreconditionEvaluator.isVpnInterfaceName(name))
        }

        val nonVpnNames = listOf("lo", "wlan0", "eth0", "rmnet0", "ccmni0", "en0", "bridge0", "awdl0", "p2p0")
        nonVpnNames.forEach { name ->
            assertFalse("Did not expect VPN interface match for '$name'", PreconditionEvaluator.isVpnInterfaceName(name))
        }
    }

    @Test
    fun androidCoreExecutorFactory_resolvesVpnCheckExecutor() {
        val executor = AndroidCoreExecutorFactory.createExecutor(NodeType.VPN_CHECK)
        assertTrue(executor is VpnCheckExecutor)
    }
}
