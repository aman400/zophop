package dev.zophop.plugin.p2p

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.nio.charset.StandardCharsets

class P2pPairingAndMdnsTest {
    @Test
    fun testPairingPayloadQrUriAndQrBitmapRoundTrip() {
        val payload =
            P2pPairingPayload(
                version = 1,
                peerId = "abcdef0123456789",
                deviceName = "Pixel 9 Pro",
                pinSha256 = "sha256/47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=",
                vpnEndpoint = "https://100.64.0.10:8443",
                lanEndpoint = "https://192.168.1.25:8443",
                port = 8443,
                sharedSecret = "secret_url_safe_token_12345",
                pairingToken = "nonce_abc_123",
                keyVersion = 2,
                generatedAtMs = 1_700_000_000_000L,
            )

        val uri = payload.toQrUri()
        assertTrue(uri.startsWith("zophop://p2p/pair?"))

        val parsed = P2pPairingPayload.parse(uri)
        assertNotNull(parsed)
        assertEquals(payload.peerId, parsed?.peerId)
        assertEquals(payload.deviceName, parsed?.deviceName)
        assertEquals(payload.pinSha256, parsed?.pinSha256)
        assertEquals(payload.vpnEndpoint, parsed?.vpnEndpoint)
        assertEquals(payload.lanEndpoint, parsed?.lanEndpoint)
        assertEquals(payload.sharedSecret, parsed?.sharedSecret)
        assertEquals(payload.pairingToken, parsed?.pairingToken)
        assertEquals(payload.keyVersion, parsed?.keyVersion)

        val matrix = QrCodeCodec.encodeMatrix(uri, sizePx = 320)
        assertNotNull(matrix)
        val luminance =
            ByteArray(matrix!!.width * matrix.height) { idx ->
                val pixel = matrix.argbPixels[idx]
                if ((pixel and 0xFF) == 0) 0.toByte() else 0xFF.toByte()
            }
        val decoded = QrCodeCodec.decodeLuminance(luminance, matrix.width, matrix.height)
        assertEquals(uri, decoded)
    }

    @Test
    fun testInvalidPairingUriReturnsNull() {
        assertNull(P2pPairingPayload.parse(""))
        assertNull(P2pPairingPayload.parse("https://example.com/pair?peerId=1"))
        assertNull(P2pPairingPayload.parse("zophop://p2p/pair?name=MissingPeerAndPin"))
    }

    @Test
    fun testMdnsTxtAttributeParsing() {
        val attrs =
            mapOf(
                "peerId" to "peer1234".toByteArray(StandardCharsets.UTF_8),
                "name" to "Work Tablet".toByteArray(StandardCharsets.UTF_8),
                "pin" to "abcPinHash==".toByteArray(StandardCharsets.UTF_8),
                "vpn" to "https://100.88.1.2:8443".toByteArray(StandardCharsets.UTF_8),
                "port" to "8443".toByteArray(StandardCharsets.UTF_8),
                "kv" to "3".toByteArray(StandardCharsets.UTF_8),
            )
        val peer = P2pMdnsManager.parseTxtAttributes(attrs, "ZopHop-peer1234", "192.168.1.77", 8443)
        assertNotNull(peer)
        assertEquals("peer1234", peer?.peerId)
        assertEquals("Work Tablet", peer?.deviceName)
        assertEquals("sha256/abcPinHash==", peer?.pinSha256)
        assertEquals("https://100.88.1.2:8443", peer?.vpnEndpoint)
        assertEquals("https://192.168.1.77:8443", peer?.lanEndpoint)
        assertEquals(3, peer?.keyVersion)

        assertNull(P2pMdnsManager.parseTxtAttributes(emptyMap(), "BadService", "192.168.1.77", 8443))
    }

    @Test
    fun testIpv4MappedIpv6AddressesAllowedOnDualStackSocket() {
        val mappedLanBytes =
            byteArrayOf(
                0, 0, 0, 0, 0, 0, 0, 0,
                0, 0, 0xFF.toByte(), 0xFF.toByte(),
                192.toByte(), 168.toByte(), 1, 25,
            )
        val mappedLan = InetAddress.getByAddress(mappedLanBytes)
        val (lanAllowed, _) =
            P2pNetworkUtils.isAllowedInboundSocket(
                localAddress = null,
                remoteAddress = mappedLan,
                networkMode = P2pConstants.MODE_VPN_AND_LAN,
                allowLoopback = false,
            )
        assertTrue("Dual-stack ::ffff:192.168.1.25 must be allowed in VPN_AND_LAN", lanAllowed)

        val (lanRejectedInVpnOnly, _) =
            P2pNetworkUtils.isAllowedInboundSocket(
                localAddress = null,
                remoteAddress = mappedLan,
                networkMode = P2pConstants.MODE_VPN_ONLY,
                allowLoopback = false,
            )
        assertFalse("Dual-stack ::ffff:192.168.1.25 must be rejected in VPN_ONLY", lanRejectedInVpnOnly)

        val mappedVpnBytes =
            byteArrayOf(
                0, 0, 0, 0, 0, 0, 0, 0,
                0, 0, 0xFF.toByte(), 0xFF.toByte(),
                100, 64, 10, 2,
            )
        val mappedVpn = InetAddress.getByAddress(mappedVpnBytes)
        val (vpnAllowed, _) =
            P2pNetworkUtils.isAllowedInboundSocket(
                localAddress = null,
                remoteAddress = mappedVpn,
                networkMode = P2pConstants.MODE_VPN_ONLY,
                allowLoopback = false,
            )
        assertTrue("Dual-stack ::ffff:100.64.10.2 must be allowed in VPN_ONLY", vpnAllowed)
    }

    @Test
    fun testRecordSuccessfulEndpointPromotesWorkingLanWithoutLosingVpn() =
        runBlocking {
            val repo = InMemoryCredentialRepository()
            val initialPeer =
                P2pPeerConfig(
                    name = "Work Phone",
                    peerId = "peer-abc-123",
                    deviceName = "Pixel",
                    primaryEndpoint = "https://100.64.1.10:8443",
                    fallbackEndpoint = "",
                    pinSha256 = "sha256/testpin=",
                    sharedSecret = "secret",
                    keyVersion = 1,
                )
            P2pIdentityStore.upsertPeer(repo, initialPeer)

            val promoted =
                P2pIdentityStore.recordSuccessfulEndpoint(
                    credentialRepository = repo,
                    peerId = "peer-abc-123",
                    endpointUsed = "https://192.168.1.40:8443",
                )
            assertNotNull(promoted)
            assertEquals("https://192.168.1.40:8443", promoted?.primaryEndpoint)
            assertEquals("https://100.64.1.10:8443", promoted?.fallbackEndpoint)

            val samePrimary =
                P2pIdentityStore.recordSuccessfulEndpoint(
                    credentialRepository = repo,
                    peerId = "peer-abc-123",
                    endpointUsed = "https://192.168.1.40:8443",
                )
            assertEquals("https://192.168.1.40:8443", samePrimary?.primaryEndpoint)
            assertEquals("https://100.64.1.10:8443", samePrimary?.fallbackEndpoint)
        }

    @Test
    fun testMergeEndpointsPreservesVpnAcrossLanUpdatesAndAvoidsDuplicates() {
        val (p1, f1) =
            P2pIdentityStore.mergeEndpoints(
                existingPrimary = "https://100.64.1.10:8443",
                existingFallback = "https://192.168.1.40:8443",
                incomingVpn = "",
                incomingLan = "https://192.168.1.99:8443",
            )
        assertEquals("https://192.168.1.99:8443", p1)
        assertEquals("https://100.64.1.10:8443", f1)

        val (p2, f2) =
            P2pIdentityStore.mergeEndpoints(
                existingPrimary = "https://100.64.1.10:8443",
                existingFallback = "https://192.168.1.99:8443",
                incomingVpn = "https://100.64.2.20:8443",
                incomingLan = "",
            )
        assertEquals("https://100.64.2.20:8443", p2)
        assertEquals("https://192.168.1.99:8443", f2)

        val (p3, f3) =
            P2pIdentityStore.mergeEndpoints(
                existingPrimary = "https://100.64.2.20:8443",
                existingFallback = "https://100.64.2.20:8443",
                incomingVpn = "https://100.64.2.20:8443",
                incomingLan = "https://100.64.2.20:8443",
            )
        assertEquals("https://100.64.2.20:8443", p3)
        assertEquals("", f3)
    }

    @Test
    fun testCellularInterfaceDetectionAndCidrSubnetMatching() {
        assertTrue(P2pNetworkUtils.isCellularInterfaceName("rmnet_data0"))
        assertTrue(P2pNetworkUtils.isCellularInterfaceName("ccmni1"))
        assertFalse(P2pNetworkUtils.isCellularInterfaceName("tun0"))
        assertFalse(P2pNetworkUtils.isCellularInterfaceName("wlan0"))

        val wgNetwork = InetAddress.getByName("10.66.66.1").address
        assertTrue(P2pNetworkUtils.isAddressInCidr(InetAddress.getByName("10.66.66.42"), wgNetwork, 24))
        assertFalse(P2pNetworkUtils.isAddressInCidr(InetAddress.getByName("10.66.67.42"), wgNetwork, 24))
        assertFalse(P2pNetworkUtils.isAddressInCidr(InetAddress.getByName("192.168.1.10"), wgNetwork, 24))
    }

    @Test
    fun testFindDuplicatePeerDetectsExistingAndCrossCredentialConflicts() =
        runBlocking {
            val repo = InMemoryCredentialRepository()
            val savedA =
                P2pIdentityStore.upsertPeer(
                    repo,
                    P2pPeerConfig(
                        name = "Phone A",
                        peerId = "peer-dup-a",
                        deviceName = "Pixel A",
                        primaryEndpoint = "https://100.64.1.1:8443",
                        pinSha256 = "sha256/pinA=",
                        sharedSecret = "secA",
                    ),
                )
            val savedB =
                P2pIdentityStore.upsertPeer(
                    repo,
                    P2pPeerConfig(
                        name = "Phone B",
                        peerId = "peer-dup-b",
                        deviceName = "Pixel B",
                        primaryEndpoint = "https://100.64.1.2:8443",
                        pinSha256 = "sha256/pinB=",
                        sharedSecret = "secB",
                    ),
                )

            // Normal add mode detects case-insensitive duplicate peerId
            val dup = P2pIdentityStore.findDuplicatePeer(repo, "PEER-DUP-A", targetCredentialId = null)
            assertNotNull(dup)
            assertEquals(savedA.id, dup?.credentialId)

            // Same-credential repair is allowed
            assertNull(P2pIdentityStore.findDuplicatePeer(repo, "peer-dup-a", targetCredentialId = savedA.id))

            // Cross-credential repair conflict is blocked
            val cross = P2pIdentityStore.findDuplicatePeer(repo, "peer-dup-a", targetCredentialId = savedB.id)
            assertNotNull(cross)
            assertEquals(savedA.id, cross?.credentialId)

            // Unknown peerId is allowed
            assertNull(P2pIdentityStore.findDuplicatePeer(repo, "peer-brand-new", targetCredentialId = null))
        }
}
