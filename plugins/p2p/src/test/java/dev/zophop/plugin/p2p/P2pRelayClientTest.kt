package dev.zophop.plugin.p2p

import dev.zophop.domain.model.AppJson
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class P2pRelayClientTest {
    @Test
    fun testNormalizeAndValidateRelayUrls() {
        assertEquals(
            "wss://turn.example.com/p2p/v1/relay",
            P2pRelayClient.normalizeRelayUrl("wss://turn.example.com"),
        )
        assertEquals(
            "wss://turn.example.com/p2p/v1/relay",
            P2pRelayClient.normalizeRelayUrl("https://turn.example.com/"),
        )
        assertEquals(
            "wss://turn.example.com/custom/relay",
            P2pRelayClient.normalizeRelayUrl("wss://turn.example.com/custom/relay/"),
        )
        assertNull(P2pRelayClient.normalizeRelayUrl("ws://turn.example.com/p2p/v1/relay", allowLoopback = false))
        assertNull(P2pRelayClient.normalizeRelayUrl("http://192.168.1.10/p2p/v1/relay", allowLoopback = false))
        assertNull(P2pRelayClient.normalizeRelayUrl("wss://user:pass@turn.example.com/p2p/v1/relay"))
        assertNull(P2pRelayClient.normalizeRelayUrl("wss://169.254.169.254/latest"))
        assertNull(P2pRelayClient.normalizeRelayUrl("wss://localhost/p2p/v1/relay", allowLoopback = false))
        assertEquals(
            "ws://127.0.0.1:8080/p2p/v1/relay",
            P2pRelayClient.normalizeRelayUrl("http://127.0.0.1:8080", allowLoopback = true),
        )
        assertTrue(P2pRelayClient.isValidRelayUrl("wss://relay.zophop.dev"))
        assertFalse(P2pRelayClient.isValidRelayUrl("ftp://relay.zophop.dev"))
    }

    @Test
    fun testPersistentRelayDeliveryAndE2eeVerification() =
        runBlocking {
            val repoA = InMemoryCredentialRepository()
            val repoB = InMemoryCredentialRepository()
            val idA = P2pIdentityStore.ensureLocalIdentity(repoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            P2pIdentityStore.upsertPeer(
                repoA,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = idB.deviceName,
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                ),
            )
            P2pIdentityStore.upsertPeer(
                repoB,
                P2pPeerConfig(
                    name = "Phone A",
                    peerId = idA.peerId,
                    deviceName = idA.deviceName,
                    pinSha256 = idA.pinSha256,
                    sharedSecret = sharedSecret,
                ),
            )

            val sessions = ConcurrentHashMap<String, DefaultWebSocketServerSession>()
            val requiredToken = "relay-test-secret"
            val relayServer =
                embeddedServer(CIO, port = 0, host = "127.0.0.1") {
                    install(WebSockets)
                    routing {
                        webSocket(P2pConstants.PATH_RELAY_WS) {
                            val auth = call.request.headers["Authorization"].orEmpty()
                            val peerId = call.request.headers[P2pConstants.HEADER_PEER_ID].orEmpty()
                            if (auth != "Bearer $requiredToken" || peerId.isBlank()) {
                                call.respondText("unauthorized", status = HttpStatusCode.Unauthorized)
                                return@webSocket
                            }
                            sessions[peerId] = this
                            try {
                                for (frame in incoming) {
                                    if (frame is Frame.Text) {
                                        val parsed = AppJson.decodeFromString<P2pRelayFrame>(frame.readText())
                                        val env = parsed.envelope
                                        if (parsed.type == "deliver" && env != null) {
                                            val target = sessions[env.targetPeerId]
                                            val status =
                                                if (target != null) {
                                                    val forward =
                                                        AppJson.encodeToString(
                                                            P2pRelayFrame(type = "deliver", envelope = env),
                                                        )
                                                    target.send(forward)
                                                    "delivered_live"
                                                } else {
                                                    "queued"
                                                }
                                            send(
                                                AppJson.encodeToString(
                                                    P2pRelayFrame(
                                                        type = "ack",
                                                        ackMessageId = env.messageId,
                                                        status = status,
                                                    ),
                                                ),
                                            )
                                        }
                                    }
                                }
                            } finally {
                                sessions.remove(peerId, this)
                            }
                        }
                    }
                }
            relayServer.start(wait = false)
            val port = relayServer.engine.resolvedConnectors().first().port
            val relayUrl = "ws://127.0.0.1:$port${P2pConstants.PATH_RELAY_WS}"

            val receivedOnB = CopyOnWriteArrayList<P2pInboundMessage>()
            val deliveredSignal = CompletableDeferred<Unit>()
            val serverB =
                P2pTlsServer(
                    credentialRepository = repoB,
                    allowLoopback = true,
                    onMessageReceived = { inbound ->
                        receivedOnB += inbound
                        deliveredSignal.complete(Unit)
                        0
                    },
                )
            val relayClientB =
                P2pRelayClient(
                    allowLoopbackEndpoints = true,
                    onInboundEnvelope = { env ->
                        serverB.processExternalEnvelope(env).status == "ok"
                    },
                )
            val relayClientA = P2pRelayClient(allowLoopbackEndpoints = true)

            try {
                relayClientB.configure(
                    enabled = true,
                    rawUrl = relayUrl,
                    authToken = requiredToken,
                    localPeerId = idB.peerId,
                )
                withTimeout(5.seconds) {
                    while (!relayClientB.state.value.isConnected || !sessions.containsKey(idB.peerId)) {
                        kotlinx.coroutines.delay(25.milliseconds)
                    }
                }

                val peerBForA = P2pIdentityStore.findPeerByPeerId(repoA, idB.peerId)!!
                val envelope =
                    P2pClient.createSignedEncryptedEnvelope(
                        peer = peerBForA,
                        localIdentity = idA,
                        messageId = "relay-call-msg-1",
                        topic = P2pConstants.CALL_SIGNAL_TOPIC,
                        body = """{"type":"INVITE","callId":"c1"}""",
                        canonicalPath = P2pConstants.PATH_RELAY_WS,
                    )
                val outcome =
                    relayClientA.sendEnvelope(
                        rawUrl = relayUrl,
                        authToken = requiredToken,
                        localPeerId = idA.peerId,
                        envelope = envelope,
                    )
                assertTrue(outcome.errorReason, outcome.isSuccess)
                assertEquals("delivered_live", outcome.deliveryStatus)

                withTimeout(5.seconds) { deliveredSignal.await() }
                assertEquals(1, receivedOnB.size)
                assertEquals("relay-call-msg-1", receivedOnB.first().messageId)
                assertEquals(P2pConstants.CALL_SIGNAL_TOPIC, receivedOnB.first().topic)
                assertEquals("""{"type":"INVITE","callId":"c1"}""", receivedOnB.first().body)
                assertTrue(receivedOnB.first().viaWebSocket)

                // Replay of the exact same nonce/message must be rejected by serverB
                val replayAck = serverB.processExternalEnvelope(envelope)
                assertEquals("unauthorized", replayAck.status)
            } finally {
                relayClientA.disconnect()
                relayClientB.disconnect()
                relayServer.stop(100, 300)
            }
        }
}
