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

            val client = P2pClient(allowLoopbackEndpoints = true)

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

            val client = P2pClient(allowLoopbackEndpoints = true)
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

            val client = P2pClient(allowLoopbackEndpoints = true)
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

                val client = P2pClient(allowLoopbackEndpoints = true)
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

            val client = P2pClient(allowLoopbackEndpoints = true)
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

    @Test
    fun testPullOnPingReturnsPeerScopedEnvelopesAndAcksDelivered() =
        runBlocking {
            val repoA = InMemoryCredentialRepository()
            val repoB = InMemoryCredentialRepository()
            val repoC = InMemoryCredentialRepository()
            val idA = P2pIdentityStore.ensureLocalIdentity(repoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")
            val idC = P2pIdentityStore.ensureLocalIdentity(repoC, defaultDeviceName = "Phone C")
            val secretB = P2pCrypto.generateSharedSecret()
            val secretC = P2pCrypto.generateSharedSecret()

            P2pIdentityStore.upsertPeer(
                repoA,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = idB.deviceName,
                    primaryEndpoint = "https://127.0.0.1:1",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = secretB,
                    keyVersion = 1,
                ),
            )
            P2pIdentityStore.upsertPeer(
                repoA,
                P2pPeerConfig(
                    name = "Phone C",
                    peerId = idC.peerId,
                    deviceName = idC.deviceName,
                    primaryEndpoint = "https://127.0.0.1:2",
                    pinSha256 = idC.pinSha256,
                    sharedSecret = secretC,
                    keyVersion = 1,
                ),
            )

            data class QueuedItem(
                val targetPeerId: String,
                val messageId: String,
                val body: String,
                val timestamp: Long,
            )

            val queue =
                mutableListOf(
                    QueuedItem(idB.peerId, "q-b-1", "First queued for B", 1_000_000L),
                    QueuedItem(idB.peerId, "q-b-2", "Second queued for B", 1_000_500L),
                    QueuedItem(idC.peerId, "q-c-1", "Secret queued for C", 1_000_900L),
                )

            val ackedByPeer = CopyOnWriteArrayList<Pair<String, List<String>>>()

            val serverA =
                P2pTlsServer(
                    credentialRepository = repoA,
                    onMessageReceived = { 0 },
                    allowLoopback = true,
                    onCountPendingForPeer = { peerId, _ ->
                        synchronized(queue) { queue.count { it.targetPeerId == peerId } }
                    },
                    onPullPendingForPeer = { peerId, limit, _ ->
                        val peer = P2pIdentityStore.findPeerByPeerId(repoA, peerId)!!
                        synchronized(queue) {
                            queue
                                .filter { it.targetPeerId == peerId }
                                .take(limit)
                                .map { item ->
                                    P2pClient.createSignedEncryptedEnvelope(
                                        peer = peer,
                                        localIdentity = idA,
                                        messageId = item.messageId,
                                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                                        body = item.body,
                                        messageTimestampMs = item.timestamp,
                                    )
                                }
                        }
                    },
                    onPullAckFromPeer = { peerId, messageIds ->
                        ackedByPeer.add(peerId to messageIds)
                        synchronized(queue) {
                            val before = queue.size
                            queue.removeAll { it.targetPeerId == peerId && it.messageId in messageIds }
                            before - queue.size
                        }
                    },
                ).also { activeServers.add(it) }

            val portA = serverA.start(idA, requestedPort = 0)
            val endpointA = "https://127.0.0.1:$portA"
            val aOnB =
                P2pPeerConfig(
                    name = "Phone A",
                    peerId = idA.peerId,
                    deviceName = idA.deviceName,
                    primaryEndpoint = endpointA,
                    pinSha256 = idA.pinSha256,
                    sharedSecret = secretB,
                    keyVersion = 1,
                )

            val client = P2pClient(allowLoopbackEndpoints = true)

            // 1. Ping sees only B's pending count (2), not C's message
            val ping1 = client.pingPeer(aOnB, idB)
            assertTrue(ping1.isSuccess)
            assertEquals(2, ping1.getOrNull()?.first?.pendingMessageCount)

            // 2. Pull page 1 (limit = 1) -> returns 1 envelope with hasMore = true
            val pullPage1 = client.pullPendingMessages(aOnB, idB, limit = 1)
            assertTrue("Pull page 1 failed: ${pullPage1.exceptionOrNull()}", pullPage1.isSuccess)
            val resp1 = pullPage1.getOrNull()!!
            assertTrue(resp1.hasMore)
            assertEquals(1, resp1.envelopes.size)
            val env1 = resp1.envelopes.single()
            assertEquals("q-b-1", env1.messageId)
            assertEquals(idB.peerId, env1.targetPeerId)
            assertTrue(env1.isEncrypted)
            assertEquals("First queued for B", P2pCrypto.decryptE2eePayload(env1.encryptedBody, secretB))

            // 3. Peer B trying to ACK Peer C's message ID must NOT affect C's queue; ACK of q-b-1 succeeds
            val ack1 = client.ackPulledMessages(aOnB, idB, listOf("q-b-1", "q-c-1"))
            assertTrue(ack1.isSuccess)
            assertEquals(1, ack1.getOrNull()?.updatedCount)
            assertEquals(1, synchronized(queue) { queue.count { it.targetPeerId == idB.peerId } })
            assertEquals(1, synchronized(queue) { queue.count { it.targetPeerId == idC.peerId } })

            // 4. Ping now shows pendingMessageCount == 1 for B
            val ping2 = client.pingPeer(aOnB, idB)
            assertEquals(1, ping2.getOrNull()?.first?.pendingMessageCount)

            // 5. Pull page 2 returns remaining message for B, ACK leaves 0 for B and 1 untouched for C
            val pullPage2 = client.pullPendingMessages(aOnB, idB, limit = 10)
            val resp2 = pullPage2.getOrNull()!!
            assertFalse(resp2.hasMore)
            assertEquals("Second queued for B", P2pCrypto.decryptE2eePayload(resp2.envelopes.single().encryptedBody, secretB))
            client.ackPulledMessages(aOnB, idB, listOf("q-b-2"))

            val ping3 = client.pingPeer(aOnB, idB)
            assertEquals(0, ping3.getOrNull()?.first?.pendingMessageCount)
            assertEquals(listOf("q-c-1"), synchronized(queue) { queue.map { it.messageId } })
        }

    @Test
    fun testProductionClientRejectsLoopbackAndUrlValidatorRejectsUntrustedPeerEndpoints() {
        val prodClient = P2pClient()
        val peer =
            P2pPeerConfig(
                name = "Mixed",
                peerId = "peer-1",
                primaryEndpoint = "https://127.0.0.1:8443",
                fallbackEndpoint = "https://100.64.2.5:8443",
                pinSha256 = "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                sharedSecret = "secret-123",
            )
        val candidates =
            prodClient.resolveCandidateEndpoints(
                peer = peer,
                extraEndpoints = listOf("https://localhost:8443", "https://[::1]:8443", "https://192.168.1.25:8443"),
            )
        assertEquals(listOf("https://100.64.2.5:8443", "https://192.168.1.25:8443"), candidates)
        assertTrue(prodClient.sendPairHandshake("https://127.0.0.1:8443", peer.pinSha256, "sec", "tok", localIdentity = P2pIdentity(peerId = "p", deviceName = "d", listenPort = 8443, networkMode = P2pConstants.MODE_VPN_AND_LAN, certPem = "", privateKey = "", pinSha256 = ""), localVpnEndpoint = "", localLanEndpoint = "").isFailure)

        assertFalse(P2pNetworkUtils.isValidPeerEndpointUrl("https://127.0.0.1:8443", allowLoopback = false))
        assertFalse(P2pNetworkUtils.isValidPeerEndpointUrl("https://localhost:8443", allowLoopback = false))
        assertFalse(P2pNetworkUtils.isValidPeerEndpointUrl("https://[::ffff:127.0.0.1]:8443", allowLoopback = false))
        assertFalse(P2pNetworkUtils.isValidPeerEndpointUrl("https://8.8.8.8:8443", allowLoopback = false))
        assertFalse(P2pNetworkUtils.isValidPeerEndpointUrl("https://evil.example.com:8443", allowLoopback = false))
        assertFalse(P2pNetworkUtils.isValidPeerEndpointUrl("http://192.168.1.10:8443", allowLoopback = false))
        assertFalse(P2pNetworkUtils.isValidPeerEndpointUrl("https://100.64.2.5:8443/steal?x=1", allowLoopback = false))

        assertTrue(P2pNetworkUtils.isValidPeerEndpointUrl("https://100.64.2.5:8443", allowLoopback = false))
        assertTrue(P2pNetworkUtils.isValidPeerEndpointUrl("https://[fd7a:115c:a1e0::1]:8443", allowLoopback = false))
        assertTrue(P2pNetworkUtils.isValidPeerEndpointUrl("https://192.168.1.10:8443", allowLoopback = false))
        assertTrue(P2pNetworkUtils.isValidPeerEndpointUrl("https://phone.tailnet.ts.net:8443", allowLoopback = false))
        assertTrue(P2pNetworkUtils.isValidPeerEndpointUrl("https://127.0.0.1:8443", allowLoopback = true))
    }

    @Test
    fun testServerRejectsOversizedControlPayloadWith413AndCapsBulkMessageIds() =
        runBlocking {
            val repoA = InMemoryCredentialRepository()
            val repoB = InMemoryCredentialRepository()
            val idA = P2pIdentityStore.ensureLocalIdentity(repoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            val receivedAckSizes = CopyOnWriteArrayList<Int>()
            val receivedReceiptSizes = CopyOnWriteArrayList<Int>()
            val serverA =
                P2pTlsServer(
                    credentialRepository = repoA,
                    onMessageReceived = { 0 },
                    allowLoopback = true,
                    onReceiptReceived = { _, ids, _ ->
                        receivedReceiptSizes.add(ids.size)
                        ids.size
                    },
                    onPullAckFromPeer = { _, ids ->
                        receivedAckSizes.add(ids.size)
                        ids.size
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
                    primaryEndpoint = "https://100.64.0.9:8443",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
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
                )

            val client = P2pClient(allowLoopbackEndpoints = true)

            // 1. >100 messageIds on pull-ack and receipt are capped to 100
            val bulkIds = (1..250).map { "msg-$it" }
            val ackRes = client.ackPulledMessages(aOnB, idB, bulkIds)
            assertTrue(ackRes.isSuccess)
            assertEquals(100, ackRes.getOrNull()?.updatedCount)
            assertEquals(listOf(100), receivedAckSizes)

            val receiptRes = client.sendReadReceipt(aOnB, idB, bulkIds, status = "READ")
            assertTrue(receiptRes.isSuccess)
            assertEquals(100, receiptRes.getOrNull()?.updatedCount)
            assertEquals(listOf(100), receivedReceiptSizes)

            // 2. >256 KB control payload on /pull-ack is rejected with HTTP 413 Payload Too Large
            val oversizedIds = (1..9_000).map { "oversized-id-$it-${"x".repeat(24)}" }
            val tooLargeRes = client.ackPulledMessages(aOnB, idB, oversizedIds)
            assertTrue(tooLargeRes.isFailure)
            assertTrue(tooLargeRes.exceptionOrNull()?.message?.contains("413") == true)
        }

    @Test
    fun testHelloPreservesExistingVpnWhenPeerReportsOnlyLanEndpoint() =
        runBlocking {
            val repoA = InMemoryCredentialRepository()
            val repoB = InMemoryCredentialRepository()
            val idA = P2pIdentityStore.ensureLocalIdentity(repoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            val serverA =
                P2pTlsServer(
                    credentialRepository = repoA,
                    onMessageReceived = { 0 },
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
                    primaryEndpoint = "https://100.64.55.2:8443",
                    fallbackEndpoint = "https://192.168.1.20:8443",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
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
                )

            val client = P2pClient(allowLoopbackEndpoints = true)
            val helloRes =
                client.sendHello(
                    peer = aOnB,
                    localIdentity = idB,
                    localVpnEndpoint = "",
                    localLanEndpoint = "https://192.168.1.77:8443",
                )
            assertTrue("Hello failed: ${helloRes.exceptionOrNull()}", helloRes.isSuccess)

            val storedBOnA = P2pIdentityStore.findPeerByPeerId(repoA, idB.peerId)!!
            assertEquals("https://192.168.1.77:8443", storedBOnA.primaryEndpoint)
            assertEquals("https://100.64.55.2:8443", storedBOnA.fallbackEndpoint)
        }

    @Test
    fun testQrPairHandshakeRotatesSharedSecretAndPreservesLegacyFallback() =
        runBlocking {
            val repoA = InMemoryCredentialRepository()
            val repoB = InMemoryCredentialRepository()
            val idA = P2pIdentityStore.ensureLocalIdentity(repoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")
            val qrSecret = P2pCrypto.generateSharedSecret()
            val pairingToken = "pair-tok-rotate-1"

            val serverA =
                P2pTlsServer(
                    credentialRepository = repoA,
                    onMessageReceived = { 0 },
                    allowLoopback = true,
                    pairingValidator = { tok ->
                        if (tok == pairingToken) {
                            ActivePairingValidationResult(isValid = true, sharedSecret = qrSecret)
                        } else {
                            ActivePairingValidationResult(isValid = false, errorReason = "Invalid")
                        }
                    },
                ).also { activeServers.add(it) }
            val portA = serverA.start(idA, requestedPort = 0)
            val endpointA = "https://127.0.0.1:$portA"

            val client = P2pClient(allowLoopbackEndpoints = true)
            val rotatedSecret = P2pCrypto.generateSharedSecret()
            val pairRes =
                client.sendPairHandshake(
                    targetEndpoint = endpointA,
                    targetPinSha256 = idA.pinSha256,
                    hmacSecret = qrSecret,
                    pairingToken = pairingToken,
                    proposedSharedSecret = rotatedSecret,
                    localIdentity = idB,
                    localVpnEndpoint = "",
                    localLanEndpoint = "https://127.0.0.1:8444",
                )
            assertTrue("Pair handshake failed: ${pairRes.exceptionOrNull()}", pairRes.isSuccess)
            assertTrue(pairRes.getOrNull()?.sharedSecretRotated == true)
            assertEquals(rotatedSecret, P2pIdentityStore.findPeerByPeerId(repoA, idB.peerId)?.sharedSecret)

            // Legacy scanner (empty proposedSharedSecret) still works with sharedSecretRotated = false
            val repoC = InMemoryCredentialRepository()
            val idC = P2pIdentityStore.ensureLocalIdentity(repoC, defaultDeviceName = "Legacy Peer")
            val legacyRes =
                client.sendPairHandshake(
                    targetEndpoint = endpointA,
                    targetPinSha256 = idA.pinSha256,
                    hmacSecret = qrSecret,
                    pairingToken = pairingToken,
                    proposedSharedSecret = "",
                    localIdentity = idC,
                    localVpnEndpoint = "",
                    localLanEndpoint = "https://127.0.0.1:8445",
                )
            assertTrue(legacyRes.isSuccess)
            assertFalse(legacyRes.getOrNull()?.sharedSecretRotated == true)
            assertEquals(qrSecret, P2pIdentityStore.findPeerByPeerId(repoA, idC.peerId)?.sharedSecret)
        }

    @Test
    fun testServerStartFailureOnBusyPortCleansUpAndAllowsSubsequentStart() =
        runBlocking {
            val repo = InMemoryCredentialRepository()
            val identity = P2pIdentityStore.ensureLocalIdentity(repo, defaultDeviceName = "Phone Busy")
            val server =
                P2pTlsServer(
                    credentialRepository = repo,
                    onMessageReceived = { 0 },
                    allowLoopback = true,
                ).also { activeServers.add(it) }

            val occupied = ServerSocket(0)
            val busyPort = occupied.localPort
            try {
                var threw = false
                try {
                    server.start(identity, requestedPort = busyPort)
                } catch (_: java.io.IOException) {
                    threw = true
                }
                assertTrue("Expected bind failure on busy port $busyPort", threw)
                assertFalse("Server should not remain marked running after failed start", server.isServerRunning())
                assertEquals(0, server.boundPort())
            } finally {
                occupied.close()
            }

            val boundPort = server.start(identity, requestedPort = 0)
            assertTrue("Expected server to recover and bind ephemeral port", boundPort > 0)
            assertTrue(server.isServerRunning())
        }

    @Test
    fun testServerStopClosesActiveTlsSocketPromptlyWithoutSoTimeoutStall() =
        runBlocking {
            val repo = InMemoryCredentialRepository()
            val identity = P2pIdentityStore.ensureLocalIdentity(repo, defaultDeviceName = "Phone Socket")
            val server =
                P2pTlsServer(
                    credentialRepository = repo,
                    onMessageReceived = { 0 },
                    allowLoopback = true,
                ).also { activeServers.add(it) }
            val port = server.start(identity, requestedPort = 0)

            val (sslContext, _) =
                P2pCrypto.createPinnedSslContext(setOf(P2pCrypto.normalizePin(identity.pinSha256)))
            val socket = sslContext.socketFactory.createSocket("127.0.0.1", port) as javax.net.ssl.SSLSocket
            socket.soTimeout = 3_000
            try {
                socket.startHandshake()
                server.stop()
                val nextByte = runCatching { socket.inputStream.read() }.getOrDefault(-1)
                assertEquals(-1, nextByte)
                assertFalse(server.isServerRunning())
            } finally {
                runCatching { socket.close() }
            }
        }
}
