package dev.zophop.plugin.p2p

import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.Credential
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

internal class InMemoryCredentialRepository : CredentialRepository {
    private val map = LinkedHashMap<String, Credential>()
    private val flow = MutableStateFlow<List<Credential>>(emptyList())

    override fun getAllCredentialsFlow(): Flow<List<Credential>> = flow

    override suspend fun getCredentialById(id: String): Credential? = synchronized(map) { map[id] }

    override suspend fun saveCredential(credential: Credential) {
        synchronized(map) {
            map[credential.id] = credential
            flow.value = map.values.toList()
        }
    }

    override suspend fun deleteCredential(id: String) {
        synchronized(map) {
            map.remove(id)
            flow.value = map.values.toList()
        }
    }
}

class P2pTlsServerAndClientIntegrationTest {
    private val activeServers = mutableListOf<P2pTlsServer>()

    @After
    fun tearDown() {
        activeServers.forEach { it.stop() }
        activeServers.clear()
    }

    @Test
    fun testMutualPairHttpsWebSocketFailoverHelloAndKeyRotation() =
        runBlocking {
            val repoA = InMemoryCredentialRepository()
            val repoB = InMemoryCredentialRepository()

            val idA = P2pIdentityStore.ensureLocalIdentity(repoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")

            val pairingSecret = P2pCrypto.generateSharedSecret()
            val pairingToken = P2pCrypto.generateNonce()

            val receivedOnA = CopyOnWriteArrayList<P2pInboundMessage>()
            val receivedOnB = CopyOnWriteArrayList<P2pInboundMessage>()

            val serverA =
                P2pTlsServer(
                    credentialRepository = repoA,
                    onMessageReceived = { msg ->
                        receivedOnA.add(msg)
                        1
                    },
                    pairingValidator = { token ->
                        if (token == pairingToken) {
                            ActivePairingValidationResult(true, sharedSecret = pairingSecret)
                        } else {
                            ActivePairingValidationResult(false, errorReason = "Bad token")
                        }
                    },
                    allowLoopback = true,
                ).also { activeServers.add(it) }

            val serverB =
                P2pTlsServer(
                    credentialRepository = repoB,
                    onMessageReceived = { msg ->
                        receivedOnB.add(msg)
                        2
                    },
                    allowLoopback = true,
                ).also { activeServers.add(it) }

            val portA = serverA.start(idA, requestedPort = 0)
            val portB = serverB.start(idB, requestedPort = 0)
            val endpointA = "https://127.0.0.1:$portA"
            val endpointB = "https://127.0.0.1:$portB"

            val client = P2pClient()

            // 1. Mutual Pair Handshake: B pairs with A over pinned TLS + HMAC
            val pairResult =
                client.sendPairHandshake(
                    targetEndpoint = endpointA,
                    targetPinSha256 = idA.pinSha256,
                    hmacSecret = pairingSecret,
                    pairingToken = pairingToken,
                    localIdentity = idB,
                    localVpnEndpoint = endpointB,
                    localLanEndpoint = "",
                )
            assertTrue("Pairing must succeed: ${pairResult.exceptionOrNull()}", pairResult.isSuccess)
            val pairResp = pairResult.getOrNull()!!
            assertEquals(idA.peerId, pairResp.peerId)
            assertEquals(idA.pinSha256, pairResp.pinSha256)

            // Persist A in B's vault
            P2pIdentityStore.upsertPeer(
                repoB,
                P2pPeerConfig(
                    name = "Phone A",
                    peerId = idA.peerId,
                    deviceName = idA.deviceName,
                    primaryEndpoint = endpointA,
                    pinSha256 = idA.pinSha256,
                    sharedSecret = pairingSecret,
                    keyVersion = 1,
                ),
            )
            // Confirm A also saved B automatically during /p2p/v1/pair
            val bOnA = P2pIdentityStore.findPeerByPeerId(repoA, idB.peerId)
            assertNotNull("Server A must persist paired Peer B", bOnA)

            // 2. Authenticated Health Ping B -> A
            val aOnB = P2pIdentityStore.findPeerByPeerId(repoB, idA.peerId)!!
            val pingResult = client.pingPeer(aOnB, idB)
            assertTrue("Health ping must succeed", pingResult.isSuccess)
            assertEquals(idA.peerId, pingResult.getOrNull()?.first?.peerId)

            // 3. HTTPS POST encrypted message B -> A
            val httpsOutcome =
                client.sendMessage(
                    P2pMessageSendRequest(
                        peer = aOnB,
                        localIdentity = idB,
                        topic = "otp",
                        body = "OTP 918273",
                        transport = "HTTPS",
                        encryptPayload = true,
                        localVpnEndpoint = endpointB,
                    ),
                )
            assertTrue("HTTPS P2P delivery failed: ${httpsOutcome.errorReason}", httpsOutcome.isSuccess)
            assertEquals(1, receivedOnA.size)
            assertEquals("OTP 918273", receivedOnA.first().body)
            assertEquals("otp", receivedOnA.first().topic)

            // 4. WebSocket (WSS) delivery A -> B with primary->fallback failover
            val bPeerWithFailover =
                bOnA!!.copy(
                    primaryEndpoint = "https://127.0.0.1:1",
                    fallbackEndpoint = endpointB,
                )
            val wsOutcome =
                client.sendMessage(
                    P2pMessageSendRequest(
                        peer = bPeerWithFailover,
                        localIdentity = idA,
                        topic = "alert",
                        body = "Failover WS Payload",
                        transport = "WSS",
                        encryptPayload = true,
                    ),
                )
            assertTrue("WebSocket failover failed: ${wsOutcome.errorReason}", wsOutcome.isSuccess)
            assertEquals(endpointB, wsOutcome.endpointUsed)
            assertEquals(2, wsOutcome.ack?.triggeredWorkflows)
            assertEquals(1, receivedOnB.size)
            assertEquals("Failover WS Payload", receivedOnB.first().body)
            assertTrue(receivedOnB.first().viaWebSocket)

            // 5. Hello endpoint refresh B -> A
            val helloRes =
                client.sendHello(
                    peer = aOnB,
                    localIdentity = idB,
                    localVpnEndpoint = "https://100.64.9.9:$portB",
                    localLanEndpoint = endpointB,
                )
            assertTrue("Hello failed: ${helloRes.exceptionOrNull()}", helloRes.isSuccess)
            assertEquals("https://100.64.9.9:$portB", P2pIdentityStore.findPeerByPeerId(repoA, idB.peerId)?.primaryEndpoint)

            // 6. Key rotation B -> A: new secret works while old secret still works during window
            val newSecret = P2pCrypto.generateSharedSecret()
            val rotRes =
                client.sendRotateKey(
                    peer = aOnB,
                    localIdentity = idB,
                    newSharedSecret = newSecret,
                    newKeyVersion = 2,
                )
            assertTrue("Rotate key failed: ${rotRes.exceptionOrNull()}", rotRes.isSuccess)
            assertEquals(2, rotRes.getOrNull()?.activeKeyVersion)

            val rotatedOutcome =
                client.sendMessage(
                    P2pMessageSendRequest(
                        peer = aOnB.copy(sharedSecret = newSecret, keyVersion = 2),
                        localIdentity = idB,
                        topic = "rotated",
                        body = "After Rotation",
                        transport = "HTTPS",
                        encryptPayload = true,
                    ),
                )
            assertTrue("Message with rotated secret failed: ${rotatedOutcome.errorReason}", rotatedOutcome.isSuccess)
            assertEquals("After Rotation", receivedOnA.last().body)

            // 7. Wrong SPKI pin & wrong HMAC secret must be rejected
            val wrongPinOutcome =
                client.sendMessage(
                    P2pMessageSendRequest(
                        peer = aOnB.copy(pinSha256 = "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="),
                        localIdentity = idB,
                        topic = "bad",
                        body = "Must fail TLS pin",
                    ),
                )
            assertFalse(wrongPinOutcome.isSuccess)

            val wrongSecretOutcome =
                client.sendMessage(
                    P2pMessageSendRequest(
                        peer = aOnB.copy(sharedSecret = "completely-wrong-secret"),
                        localIdentity = idB,
                        topic = "bad",
                        body = "Must fail HMAC",
                    ),
                )
            assertFalse(wrongSecretOutcome.isSuccess)
            assertTrue(wrongSecretOutcome.errorReason.contains("401"))

            // 8. Multi-packet terminal ping burst (reusing pinned client + single-packet loss diagnostics)
            val pingClient = client.createPingClient(aOnB)
            try {
                for (seq in 1..3) {
                    val sample =
                        client.pingSinglePacket(
                            peer = aOnB,
                            localIdentity = idB,
                            sequence = seq,
                            existingClient = pingClient,
                        )
                    assertTrue("Packet $seq should succeed: ${sample.errorReason}", sample.isSuccess)
                    assertEquals(seq, sample.sequence)
                    assertEquals(endpointA, sample.endpointUsed)
                    assertTrue(sample.payloadBytes > 0)
                }
            } finally {
                pingClient.connectionPool.evictAll()
            }

            val deadPeerSample =
                client.pingSinglePacket(
                    peer = aOnB.copy(primaryEndpoint = "https://127.0.0.1:1", fallbackEndpoint = ""),
                    localIdentity = idB,
                    sequence = 1,
                )
            assertFalse(deadPeerSample.isSuccess)
            assertTrue(deadPeerSample.errorReason.contains("https://127.0.0.1:1"))
        }
}
