package dev.zophop.plugin.p2p

import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutionResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class P2pExecutorsTest {
    private val servers = mutableListOf<P2pTlsServer>()

    @After
    fun tearDown() {
        servers.forEach { it.stop() }
        servers.clear()
    }

    @Test
    fun testPluginModuleManifestsAndConfigValidation() {
        val manifests = P2pPluginModule.getManifests()
        assertEquals(2, manifests.size)
        assertTrue(manifests.any { it.typeId == "dev.zophop.plugin.p2p.P2P_MESSAGE_TRIGGER" })
        assertTrue(manifests.any { it.typeId == "dev.zophop.plugin.p2p.P2P_MESSAGE_ACTION" })

        val specs = P2pPluginModule.getCredentialSpecs()
        assertTrue(specs.any { it.typeId == CredentialType.P2P_PEER })
        assertTrue(specs.any { it.typeId == CredentialType.P2P_IDENTITY })

        assertNull(
            P2pPluginModule.validateConfig(
                "dev.zophop.plugin.p2p.P2P_MESSAGE_ACTION",
                """{"credentialId":"peer-cred-1","body":"hello"}""",
            ),
        )
        assertNotNull(
            P2pPluginModule.validateConfig(
                "dev.zophop.plugin.p2p.P2P_MESSAGE_ACTION",
                """{"body":""}""",
            ),
        )
        assertNotNull(
            P2pPluginModule.validateConfig(
                "dev.zophop.plugin.p2p.P2P_MESSAGE_TRIGGER",
                """{"bodyRegex":"[unclosed"}""",
            ),
        )
    }

    @Test
    fun testP2pTriggerExecutorFiltersAndOutputs() =
        runBlocking {
            val repo = InMemoryCredentialRepository()
            P2pIdentityStore.upsertPeer(
                repo,
                P2pPeerConfig(
                    credentialId = "cred-peer-1",
                    name = "Home Tablet",
                    peerId = "peer-abc",
                    deviceName = "Pixel Tablet",
                    primaryEndpoint = "https://100.64.0.5:8443",
                    pinSha256 = "sha256/abc",
                    sharedSecret = "sec",
                ),
            )

            val executor = P2pTriggerExecutor(repo)
            val node =
                WorkflowNode(
                    id = "trig-1",
                    name = "P2P Trigger",
                    type = "P2P_MESSAGE_TRIGGER",
                    configJson = """{"credentialId":"cred-peer-1","topicFilter":"otp|alert","bodyRegex":".*\\d{6}.*"}""",
                )

            val matchingCtx =
                ExecutionContext(
                    mapOf(
                        "peer_id" to "peer-abc",
                        "peer_name" to "Pixel Tablet",
                        "topic" to "otp",
                        "body" to "Code is 123456",
                        "peer_ip" to "100.64.0.5",
                        "vpn_interface" to "vpn",
                    ),
                )
            val res = executor.execute(node, matchingCtx, null)
            assertTrue(res is NodeExecutionResult.Success)
            assertEquals("Code is 123456", matchingCtx.getString("body"))
            assertEquals("Pixel Tablet", matchingCtx.getString("sender"))

            val wrongPeerCtx =
                ExecutionContext(
                    mapOf(
                        "peer_id" to "peer-other",
                        "topic" to "otp",
                        "body" to "Code is 123456",
                    ),
                )
            assertTrue(executor.execute(node, wrongPeerCtx, null) is NodeExecutionResult.Ignored)

            val wrongTopicCtx =
                ExecutionContext(
                    mapOf(
                        "peer_id" to "peer-abc",
                        "topic" to "logs",
                        "body" to "Code is 123456",
                    ),
                )
            assertTrue(executor.execute(node, wrongTopicCtx, null) is NodeExecutionResult.Ignored)
        }

    @Test
    fun testP2pActionExecutorDeliversToPinnedServer() =
        runBlocking {
            val senderRepo = InMemoryCredentialRepository()
            val receiverRepo = InMemoryCredentialRepository()
            val senderId = P2pIdentityStore.ensureLocalIdentity(senderRepo, defaultDeviceName = "Sender")
            val receiverId = P2pIdentityStore.ensureLocalIdentity(receiverRepo, defaultDeviceName = "Receiver")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            val received = CopyOnWriteArrayList<P2pInboundMessage>()
            val server =
                P2pTlsServer(
                    credentialRepository = receiverRepo,
                    onMessageReceived = { msg ->
                        received.add(msg)
                        1
                    },
                    allowLoopback = true,
                ).also { servers.add(it) }
            val port = server.start(receiverId, requestedPort = 0)

            P2pIdentityStore.upsertPeer(
                receiverRepo,
                P2pPeerConfig(
                    name = "Sender",
                    peerId = senderId.peerId,
                    deviceName = senderId.deviceName,
                    pinSha256 = senderId.pinSha256,
                    sharedSecret = sharedSecret,
                ),
            )
            P2pIdentityStore.upsertPeer(
                senderRepo,
                P2pPeerConfig(
                    credentialId = "target-peer-cred",
                    name = "Receiver",
                    peerId = receiverId.peerId,
                    deviceName = receiverId.deviceName,
                    primaryEndpoint = "https://127.0.0.1:$port",
                    pinSha256 = receiverId.pinSha256,
                    sharedSecret = sharedSecret,
                ),
            )

            val executor = P2pActionExecutor(senderRepo, p2pClient = P2pClient(allowLoopbackEndpoints = true))
            val node =
                WorkflowNode(
                    id = "act-1",
                    name = "Send P2P",
                    type = "P2P_MESSAGE_ACTION",
                    configJson =
                        """{"credentialId":"target-peer-cred","topic":"otp","body":"OTP for ${'$'}{sender}: ${'$'}{code}","transport":"HTTPS","encryptPayload":"true"}""",
                )
            val ctx = ExecutionContext(mapOf("sender" to "HDFC", "code" to "774411"))
            val result = executor.execute(node, ctx, null)
            assertTrue("Expected Success, got $result", result is NodeExecutionResult.Success)
            assertEquals("ok", ctx.getString("p2p_status"))
            assertEquals("https://127.0.0.1:$port", ctx.getString("p2p_endpoint_used"))
            assertEquals(1, received.size)
            assertEquals("OTP for HDFC: 774411", received.first().body)
        }
}
