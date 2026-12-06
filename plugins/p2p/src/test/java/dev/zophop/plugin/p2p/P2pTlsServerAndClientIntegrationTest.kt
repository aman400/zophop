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
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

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

    @Test
    fun testReadReceiptDeliveryOverPinnedTlsAndHmac() =
        runBlocking {
            val repoA = InMemoryCredentialRepository()
            val repoB = InMemoryCredentialRepository()
            val idA = P2pIdentityStore.ensureLocalIdentity(repoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            val receivedReceipts = CopyOnWriteArrayList<Triple<String, List<String>, String>>()
            val serverA =
                P2pTlsServer(
                    credentialRepository = repoA,
                    onMessageReceived = { 0 },
                    allowLoopback = true,
                    onReceiptReceived = { senderPeerId, messageIds, status ->
                        receivedReceipts.add(Triple(senderPeerId, messageIds, status))
                        messageIds.size
                    },
                ).also { activeServers.add(it) }

            val portA = serverA.start(idA, requestedPort = 0)
            val endpointA = "https://127.0.0.1:$portA"

            P2pIdentityStore.upsertPeer(
                repoA,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = idB.deviceName,
                    primaryEndpoint = "https://127.0.0.1:1",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                ),
            )
            val aOnB =
                P2pPeerConfig(
                    name = "Phone A",
                    peerId = idA.peerId,
                    deviceName = idA.deviceName,
                    primaryEndpoint = endpointA,
                    pinSha256 = idA.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                )

            val client = P2pClient()
            val receiptRes =
                client.sendReadReceipt(
                    peer = aOnB,
                    localIdentity = idB,
                    messageIds = listOf("msg-1", "msg-2"),
                    status = "READ",
                )

            assertTrue("Receipt delivery must succeed: ${receiptRes.exceptionOrNull()}", receiptRes.isSuccess)
            assertEquals(2, receiptRes.getOrNull()?.updatedCount)
            assertEquals(1, receivedReceipts.size)
            assertEquals(idB.peerId, receivedReceipts.first().first)
            assertEquals(listOf("msg-1", "msg-2"), receivedReceipts.first().second)
            assertEquals("READ", receivedReceipts.first().third)
        }

    @Test
    fun testDuplicateMessageIdFromSamePeerIsDeduplicatedOnServer() =
        runBlocking {
            val repoA = InMemoryCredentialRepository()
            val repoB = InMemoryCredentialRepository()
            val idA = P2pIdentityStore.ensureLocalIdentity(repoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            val receivedOnA = CopyOnWriteArrayList<P2pInboundMessage>()
            val serverA =
                P2pTlsServer(
                    credentialRepository = repoA,
                    onMessageReceived = { msg ->
                        receivedOnA.add(msg)
                        1
                    },
                    allowLoopback = true,
                ).also { activeServers.add(it) }

            val portA = serverA.start(idA, requestedPort = 0)
            val endpointA = "https://127.0.0.1:$portA"

            P2pIdentityStore.upsertPeer(
                repoA,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = idB.deviceName,
                    primaryEndpoint = "https://127.0.0.1:1",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                ),
            )
            val aOnB =
                P2pPeerConfig(
                    name = "Phone A",
                    peerId = idA.peerId,
                    deviceName = idA.deviceName,
                    primaryEndpoint = endpointA,
                    pinSha256 = idA.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                )

            val client = P2pClient()
            val first =
                client.sendMessage(
                    P2pMessageSendRequest(
                        peer = aOnB,
                        localIdentity = idB,
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        body = "Hello without duplicate",
                        messageId = "unique-chat-msg-42",
                        transport = "HTTPS",
                        encryptPayload = true,
                    ),
                )
            val retryDuplicate =
                client.sendMessage(
                    P2pMessageSendRequest(
                        peer = aOnB,
                        localIdentity = idB,
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        body = "Hello without duplicate",
                        messageId = "unique-chat-msg-42",
                        transport = "HTTPS",
                        encryptPayload = true,
                    ),
                )

            assertTrue(first.isSuccess)
            assertEquals(1, first.ack?.triggeredWorkflows)
            assertTrue("Duplicate retry should receive idempotent OK ack", retryDuplicate.isSuccess)
            assertEquals(0, retryDuplicate.ack?.triggeredWorkflows)
            assertEquals("Server must only process unique messageId once", 1, receivedOnA.size)
        }

    @Test
    fun testStalledPrimaryEndpointRacesFallbackRapidlyForMessageAndReceipt() =
        runBlocking {
            val repoA = InMemoryCredentialRepository()
            val repoB = InMemoryCredentialRepository()
            val idA = P2pIdentityStore.ensureLocalIdentity(repoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            val receivedOnA = CopyOnWriteArrayList<P2pInboundMessage>()
            val receivedReceipts = CopyOnWriteArrayList<List<String>>()
            val serverA =
                P2pTlsServer(
                    credentialRepository = repoA,
                    onMessageReceived = { msg ->
                        receivedOnA.add(msg)
                        1
                    },
                    allowLoopback = true,
                    onReceiptReceived = { _, messageIds, _ ->
                        receivedReceipts.add(messageIds)
                        messageIds.size
                    },
                ).also { activeServers.add(it) }

            val portA = serverA.start(idA, requestedPort = 0)
            val liveEndpointA = "https://127.0.0.1:$portA"

            P2pIdentityStore.upsertPeer(
                repoA,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = idB.deviceName,
                    primaryEndpoint = "https://100.64.10.2:8443",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                ),
            )

            // Simulate a blackholed/stalled VPN TCP endpoint that accepts the connection and hangs
            val stalledServer = ServerSocket(0)
            val stalledEndpoint = "https://127.0.0.1:${stalledServer.localPort}"
            val acceptThread =
                thread(isDaemon = true) {
                    runCatching {
                        val sock = stalledServer.accept()
                        Thread.sleep(5_000L)
                        runCatching { sock.close() }
                    }
                }

            try {
                val peerWithStalledPrimary =
                    P2pPeerConfig(
                        name = "Phone A",
                        peerId = idA.peerId,
                        deviceName = idA.deviceName,
                        primaryEndpoint = stalledEndpoint,
                        fallbackEndpoint = liveEndpointA,
                        pinSha256 = idA.pinSha256,
                        sharedSecret = sharedSecret,
                        keyVersion = 1,
                    )

                val client = P2pClient()
                val startMs = System.currentTimeMillis()
                val outcome =
                    client.sendMessage(
                        P2pMessageSendRequest(
                            peer = peerWithStalledPrimary,
                            localIdentity = idB,
                            topic = P2pConstants.DIRECT_CHAT_TOPIC,
                            body = "Fast fallback message",
                            messageId = "stagger-fallback-msg-1",
                            transport = "HTTPS",
                            encryptPayload = true,
                            localVpnEndpoint = "",
                            localLanEndpoint = "https://192.168.1.50:8443",
                            timeoutSeconds = 10L,
                        ),
                    )
                val elapsedMs = System.currentTimeMillis() - startMs

                assertTrue("Staggered fallback must succeed: ${outcome.errorReason}", outcome.isSuccess)
                assertEquals(liveEndpointA, outcome.endpointUsed)
                assertTrue("Fallback must complete quickly (< 4s), took ${elapsedMs}ms", elapsedMs < 4_000L)
                assertEquals(1, receivedOnA.size)

                // Server A should preserve B's prior VPN endpoint in fallback while promoting B's LAN endpoint
                val updatedBOnA = P2pIdentityStore.findPeerByPeerId(repoA, idB.peerId)
                assertEquals("https://192.168.1.50:8443", updatedBOnA?.primaryEndpoint)
                assertEquals("https://100.64.10.2:8443", updatedBOnA?.fallbackEndpoint)

                // Subsequent read receipt uses remembered liveEndpointA immediately
                val receiptStartMs = System.currentTimeMillis()
                val receiptRes =
                    client.sendReadReceipt(
                        peer = peerWithStalledPrimary,
                        localIdentity = idB,
                        messageIds = listOf("stagger-fallback-msg-1"),
                        status = "READ",
                    )
                val receiptElapsedMs = System.currentTimeMillis() - receiptStartMs
                assertTrue("Read receipt must succeed via fallback: ${receiptRes.exceptionOrNull()}", receiptRes.isSuccess)
                assertTrue("Receipt should use remembered working endpoint rapidly (< 2s), took ${receiptElapsedMs}ms", receiptElapsedMs < 2_000L)
                assertEquals(1, receivedReceipts.size)
            } finally {
                runCatching { stalledServer.close() }
                acceptThread.interrupt()
            }
        }

    @Test
    fun testExtraEndpointsFallbackAndRequireVpnFiltering() =
        runBlocking {
            val repoA = InMemoryCredentialRepository()
            val repoB = InMemoryCredentialRepository()
            val idA = P2pIdentityStore.ensureLocalIdentity(repoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            val receivedOnA = CopyOnWriteArrayList<P2pInboundMessage>()
            val serverA =
                P2pTlsServer(
                    credentialRepository = repoA,
                    onMessageReceived = { msg ->
                        receivedOnA.add(msg)
                        1
                    },
                    allowLoopback = true,
                ).also { activeServers.add(it) }

            val portA = serverA.start(idA, requestedPort = 0)
            val endpointA = "https://127.0.0.1:$portA"

            P2pIdentityStore.upsertPeer(
                repoA,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = idB.deviceName,
                    primaryEndpoint = "https://127.0.0.1:1",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                ),
            )
            val aOnB =
                P2pPeerConfig(
                    name = "Phone A",
                    peerId = idA.peerId,
                    deviceName = idA.deviceName,
                    primaryEndpoint = "https://100.64.55.55:8443",
                    fallbackEndpoint = "",
                    pinSha256 = idA.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                )

            val client = P2pClient()
            val vpnOnlyCandidates =
                client.resolveCandidateEndpoints(
                    peer = aOnB,
                    requireVpn = true,
                    extraEndpoints = listOf("https://192.168.1.44:8443", endpointA),
                )
            assertEquals(listOf("https://100.64.55.55:8443"), vpnOnlyCandidates)

            val deadPrimaryPeer = aOnB.copy(primaryEndpoint = "https://127.0.0.1:1", fallbackEndpoint = "")
            val outcome =
                client.sendMessage(
                    P2pMessageSendRequest(
                        peer = deadPrimaryPeer,
                        localIdentity = idB,
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        body = "Delivered via mDNS extraEndpoint",
                        messageId = "extra-endpoint-msg-1",
                        requireVpn = false,
                        extraEndpoints = listOf(endpointA),
                    ),
                )
            assertTrue("Delivery via extraEndpoints must succeed: ${outcome.errorReason}", outcome.isSuccess)
            assertEquals(endpointA, outcome.endpointUsed)
            assertEquals(1, receivedOnA.size)
        }
}
