package dev.zophop.plugin.p2p

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class P2pHybridPqcTest {
    @Test
    fun hybridSessionEncapsulationAndDecapsulationMatch() {
        val peer = P2pHybridPqc.generateIdentityKeys()
        val encap = P2pHybridPqc.encapsulateSession(peer.x25519Public, peer.mlKem768Public)
        val decap =
            P2pHybridPqc.decapsulateSession(
                myX25519Private = peer.x25519Private,
                myMlKem768Private = peer.mlKem768Private,
                x25519EphemeralPublic = encap.x25519EphemeralPublic,
                mlKemCiphertext = encap.mlKemCiphertext,
            )
        assertArrayEquals(encap.sessionKey, decap)
    }

    @Test
    fun mlDsa65SignAndVerifyRejectsTampering() {
        val id = P2pHybridPqc.generateIdentityKeys()
        val msg = "zophop-peer-handshake".toByteArray()
        val sig = P2pHybridPqc.signMlDsa65(msg, id.mlDsa65Private)
        assertTrue(P2pHybridPqc.verifyMlDsa65(msg, sig, id.mlDsa65Public))
        assertFalse(P2pHybridPqc.verifyMlDsa65("tampered".toByteArray(), sig, id.mlDsa65Public))
    }

    @Test
    fun qrCommitmentIsCompactHex() {
        val id = P2pHybridPqc.generateIdentityKeys()
        val commitment =
            P2pHybridPqc.computeHybridKeyCommitment(
                id.x25519Public,
                id.mlKem768Public,
                id.mlDsa65Public,
            )
        assertEquals(64, commitment.length)
    }

    @Test
    fun ratchetAdvancesKeysAndEnforcesAad() {
        val initialChain = ByteArray(32) { it.toByte() }
        val (chain1, msgKey1) = P2pHybridPqc.ratchetChainKey(initialChain)
        val (chain2, msgKey2) = P2pHybridPqc.ratchetChainKey(chain1)
        assertNotEquals(msgKey1.toList(), msgKey2.toList())
        assertNotEquals(chain1.toList(), chain2.toList())

        val ct = P2pHybridPqc.encryptV2("hello pqc", msgKey1, aad = "peerA->peerB:1")
        assertTrue(ct.startsWith(P2pHybridPqc.E2EE_PREFIX_V2))
        assertEquals("hello pqc", P2pHybridPqc.decryptV2(ct, msgKey1, aad = "peerA->peerB:1"))
        assertNull(P2pHybridPqc.decryptV2(ct, msgKey1, aad = "peerA->peerB:2"))
        assertNull(P2pHybridPqc.decryptV2(ct, msgKey2, aad = "peerA->peerB:1"))
    }

    @Test
    fun pinPairingRateLimiterLocksOutAfterThreshold() {
        var now = 1_000L
        val limiter = PinPairingRateLimiter(maxFreeAttempts = 2, baseLockoutMs = 10_000L, clockMs = { now })
        assertTrue(limiter.isAllowed("peer1"))
        limiter.recordFailure("peer1")
        assertTrue(limiter.isAllowed("peer1"))
        limiter.recordFailure("peer1")
        assertFalse(limiter.isAllowed("peer1"))
        now += 10_000L
        assertTrue(limiter.isAllowed("peer1"))
        limiter.recordSuccess("peer1")
        assertTrue(limiter.isAllowed("peer1"))
    }
}
