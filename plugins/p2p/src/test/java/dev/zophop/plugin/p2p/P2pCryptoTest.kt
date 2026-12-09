package dev.zophop.plugin.p2p

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.security.cert.CertificateException

class P2pCryptoTest {
    @Test
    fun testSelfSignedIdentityAndSpkiPinValidation() {
        val id1 = P2pCrypto.generateSelfSignedIdentity("peer-a")
        val id2 = P2pCrypto.generateSelfSignedIdentity("peer-b")

        assertTrue(id1.pinSha256.startsWith("sha256/"))
        assertTrue(id1.certPem.contains("BEGIN CERTIFICATE"))
        assertNotEquals(id1.pinSha256, id2.pinSha256)

        val cert1 = P2pCrypto.parseCertificatePem(id1.certPem)
        val cert2 = P2pCrypto.parseCertificatePem(id2.certPem)
        assertEquals(id1.pinSha256, P2pCrypto.computeSpkiPin(cert1))

        val tm = P2pCrypto.createPinnedTrustManager(setOf(id1.pinSha256, id2.pinSha256))
        tm.checkServerTrusted(arrayOf(cert1), "EC")
        tm.checkServerTrusted(arrayOf(cert2), "EC")

        val strictTm = P2pCrypto.createPinnedTrustManager(setOf(id1.pinSha256))
        var rejected = false
        try {
            strictTm.checkServerTrusted(arrayOf(cert2), "EC")
        } catch (_: CertificateException) {
            rejected = true
        }
        assertTrue("TrustManager must reject unpinned certificate", rejected)
    }

    @Test
    fun testHmacSigningAndDualSecretRotation() {
        val oldSecret = P2pCrypto.generateSharedSecret()
        val newSecret = P2pCrypto.generateSharedSecret()
        val payload = P2pCrypto.buildCanonicalSignaturePayload(
            method = "POST",
            path = P2pConstants.PATH_MESSAGE,
            peerId = "peer-1",
            timestamp = 1_700_000_000_000L,
            nonce = "nonce-123",
            keyVersion = 2,
            bodyBytes = """{"body":"hello"}""".toByteArray(),
        )

        val sigOld = P2pCrypto.signHmacSha256(oldSecret, payload)
        val sigNew = P2pCrypto.signHmacSha256(newSecret, payload)

        assertTrue(P2pCrypto.verifyHmacWithRotation(sigNew, payload, newSecret, oldSecret))
        assertTrue(P2pCrypto.verifyHmacWithRotation(sigOld, payload, newSecret, oldSecret))
        assertFalse(P2pCrypto.verifyHmacWithRotation(sigOld, payload, newSecret, ""))
        assertFalse(P2pCrypto.verifyHmacWithRotation("tampered", payload, newSecret, oldSecret))
    }

    @Test
    fun testNonceReplayCacheAndTimestampSkew() {
        val cache = NonceReplayCache(ttlMs = 1_000L, maxEntries = 10)
        val t0 = 10_000L
        assertTrue(cache.recordIfFresh("peer-1", "n1", t0))
        assertFalse(cache.recordIfFresh("peer-1", "n1", t0 + 100L))
        assertTrue(cache.recordIfFresh("peer-2", "n1", t0 + 100L))
        assertTrue(cache.recordIfFresh("peer-1", "n1", t0 + 2_000L))

        val now = 1_700_000_000_000L
        assertTrue(P2pCrypto.isTimestampFresh(now - 250_000L, now))
        assertFalse(P2pCrypto.isTimestampFresh(now - 350_000L, now))
        assertFalse(P2pCrypto.isTimestampFresh(now + 350_000L, now))
    }

    @Test
    fun testE2eeEncryptionAndFallbackDecryption() {
        val oldSecret = P2pCrypto.generateSharedSecret()
        val newSecret = P2pCrypto.generateSharedSecret()
        val plaintext = "Your OTP code is 482910"

        val cipherOld = P2pCrypto.encryptE2eePayload(plaintext, oldSecret)
        val cipherNew = P2pCrypto.encryptE2eePayload(plaintext, newSecret)
        assertFalse(cipherNew.contains("482910"))

        assertEquals(plaintext, P2pCrypto.decryptE2eePayload(cipherNew, newSecret, oldSecret))
        assertEquals(plaintext, P2pCrypto.decryptE2eePayload(cipherOld, newSecret, oldSecret))
        assertNull(P2pCrypto.decryptE2eePayload(cipherOld, newSecret, ""))
        assertNull(P2pCrypto.decryptE2eePayload(cipherNew + "corrupt", newSecret, oldSecret))
    }

    @Test
    fun testNetworkModeAndAddressClassification() {
        val tailscaleIp = InetAddress.getByName("100.101.102.103")
        val lanIp = InetAddress.getByName("192.168.1.44")
        val publicIp = InetAddress.getByName("8.8.8.8")

        assertTrue(P2pNetworkUtils.isVpnAddress(tailscaleIp))
        assertFalse(P2pNetworkUtils.isVpnAddress(lanIp))
        assertTrue(P2pNetworkUtils.isPrivateLanAddress(lanIp))
        assertFalse(P2pNetworkUtils.isPrivateLanAddress(publicIp))

        assertTrue(
            P2pNetworkUtils.isAllowedInboundSocket(null, tailscaleIp, P2pConstants.MODE_VPN_ONLY).first,
        )
        assertFalse(
            P2pNetworkUtils.isAllowedInboundSocket(null, lanIp, P2pConstants.MODE_VPN_ONLY).first,
        )
        assertTrue(
            P2pNetworkUtils.isAllowedInboundSocket(null, lanIp, P2pConstants.MODE_VPN_AND_LAN).first,
        )
        assertFalse(
            P2pNetworkUtils.isAllowedInboundSocket(null, publicIp, P2pConstants.MODE_VPN_AND_LAN).first,
        )
        val secretA = P2pCrypto.derivePinPairingSecret("123456", "peer-a", "sha256/abc")
        val secretB = P2pCrypto.derivePinPairingSecret("123456", "peer-a", "sha256/abc")
        val secretDiffPin = P2pCrypto.derivePinPairingSecret("654321", "peer-a", "sha256/abc")
        assertNotNull(secretA)
        assertEquals(secretA, secretB)
        assertNotEquals(secretA, secretDiffPin)
    }

    @Test
    fun testNonceReplayCacheIsolatesPerPeerFloodEviction() {
        val cache = NonceReplayCache(ttlMs = 60_000L, maxEntries = 10)
        val t0 = 10_000L
        assertTrue(cache.recordIfFresh("peer-honest", "nonce-important", t0))
        // Flood from another peer exceeds per-peer cap (5) without evicting peer-honest
        for (i in 1..15) {
            assertTrue(cache.recordIfFresh("peer-flooder", "flood-$i", t0 + i))
        }
        assertFalse(
            "Honest peer nonce must not be evicted by flooder peer",
            cache.recordIfFresh("peer-honest", "nonce-important", t0 + 100L),
        )
    }
}
