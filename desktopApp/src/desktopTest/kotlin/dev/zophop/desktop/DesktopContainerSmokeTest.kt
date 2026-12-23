package dev.zophop.desktop

import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.toDomain
import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.plugin.CoreEngineNodesModule
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPairingPayload
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopContainerSmokeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun containerSupportsWorkflowsCredentialsPreconditionsChatAndPairing() =
        runBlocking {
            val container = DesktopAppContainer(appDir = tempFolder.newFolder("zophop-test"))
            try {
                val curSettings = container.settingsRepository.getSettings()
                container.settingsRepository.saveSettings(curSettings.copy(p2pListenPort = 0))
                val identity = P2pIdentityStore.ensureLocalIdentity(container.credentialRepository)
                assertTrue(identity.peerId.isNotBlank())
                assertTrue(identity.pinSha256.isNotBlank())

                // 1. Pairing session URI round-trip
                val session = container.createPairingSession()
                val parsed = P2pPairingPayload.parse(session.qrUri)
                assertNotNull(parsed)
                assertEquals(identity.peerId, parsed!!.peerId)

                // 2. Credential CRUD
                container.credentialRepository.saveCredential(
                    Credential(
                        id = "cred-ntfy",
                        name = "My Ntfy",
                        type = CredentialType.NTFY_AUTH,
                        dataMap = mapOf("serverUrl" to "https://ntfy.sh", "topic" to "test"),
                    ),
                )
                assertNotNull(container.credentialRepository.getCredentialById("cred-ntfy"))

                // 3. Precondition CRUD & evaluation
                val prec = PreconditionEntity(id = "prec-vpn", name = "VPN Check", type = "VPN_CHECK")
                container.preconditionRepository.savePrecondition(prec)
                val evalResult = container.preconditionEvaluator.evaluate(prec.toDomain())
                assertTrue(evalResult is PreconditionResult.Passed || evalResult is PreconditionResult.Failed)

                // 4. Workflow execution + log persistence
                val workflow =
                    Workflow(
                        id = "wf-desktop-smoke",
                        name = "Desktop Smoke",
                        nodes =
                            listOf(
                                WorkflowNode(
                                    id = "n1",
                                    type = CoreEngineNodesModule.MANUAL_TRIGGER,
                                    name = "Trigger",
                                    configJson = """{"testBody":"hello desktop"}""",
                                ),
                                WorkflowNode(
                                    id = "n2",
                                    type = CoreEngineNodesModule.TEMPLATE_FORMATTER,
                                    name = "Format",
                                    configJson = """{"template":"[${'$'}{body}]"}""",
                                ),
                            ),
                        connections =
                            listOf(
                                WorkflowConnection(fromNodeId = "n1", toNodeId = "n2"),
                            ),
                    )
                val result = container.runWorkflowManually(workflow)
                assertTrue("Expected workflow success, got $result", result is WorkflowExecutionResult.Success)
                val logs = container.workflowRepository.getRecentExecutionLogsFlow(10).first()
                assertTrue(logs.any { it.workflowId == "wf-desktop-smoke" && it.status == "SUCCESS" })

                // 5. Chat message + emoji reaction
                val msg =
                    ChatMessageEntity(
                        id = "msg-1",
                        chatId = "p2p:peer-a",
                        chatTitle = "Peer A",
                        sender = "Peer A",
                        body = "Hello!",
                        direction = ChatDirection.INCOMING,
                    )
                container.chatRepository.saveMessage(msg)
                container.toggleReaction(msg, "👍")
                val reactions = container.chatRepository.getReactionsForChatFlow("p2p:peer-a").first()
                assertTrue(reactions.any { it.messageId == "msg-1" && it.emoji == "👍" && !it.isRemoved })
            } finally {
                container.shutdownAndAwait()
            }
        }

    @Test
    fun callMediaEngineCreatesOfferAndAnswer() =
        runBlocking {
            val caller = DesktopCallMediaEngine(useDummyAudio = true, enableLocalVideoCapture = false)
            val callee = DesktopCallMediaEngine(useDummyAudio = true, enableLocalVideoCapture = false)
            try {
                val offerRes =
                    caller.createOffer(
                        callId = "call-test-1",
                        displayName = "Desktop",
                        mediaType = dev.zophop.feature.calls.domain.P2pCallMediaType.VIDEO,
                    )
                assertTrue(
                    "createOffer failed: ${offerRes.exceptionOrNull()?.stackTraceToString()}",
                    offerRes.isSuccess,
                )
                val offerSdp = offerRes.getOrThrow()
                assertTrue("Offer SDP blank", offerSdp.isNotBlank())
                assertTrue("Offer SDP missing audio media section:\n$offerSdp", offerSdp.contains("m=audio"))

                val answerRes =
                    callee.acceptOfferAndCreateAnswer(
                        callId = "call-test-1",
                        displayName = "Desktop",
                        remoteOfferSdp = offerSdp,
                        mediaType = dev.zophop.feature.calls.domain.P2pCallMediaType.VIDEO,
                    )
                assertTrue(
                    "acceptOfferAndCreateAnswer failed: ${answerRes.exceptionOrNull()?.stackTraceToString()}",
                    answerRes.isSuccess,
                )
                val answerSdp = answerRes.getOrThrow()
                assertTrue("Answer SDP missing audio media section:\n$answerSdp", answerSdp.contains("m=audio"))
                val setRes = caller.setRemoteAnswer(answerSdp)
                assertTrue(
                    "setRemoteAnswer failed: ${setRes.exceptionOrNull()?.stackTraceToString()}",
                    setRes.isSuccess,
                )
            } finally {
                caller.release()
                callee.release()
            }
        }
}
