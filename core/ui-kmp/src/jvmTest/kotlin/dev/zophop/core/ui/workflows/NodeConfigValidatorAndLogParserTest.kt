package dev.zophop.core.ui.workflows

import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NodeConfigValidatorAndLogParserTest {
    @Test
    fun `validator checks HTTP URL status regex and P2P fields`() {
        assertNotNull(NodeConfigValidatorCommon.validateNodeConfig(NodeType.HTTP_ACTION, mapOf("url" to "ftp://bad")))
        assertNotNull(NodeConfigValidatorCommon.validateNodeConfig(NodeType.HTTP_ACTION, mapOf("url" to "https://ok", "expectedStatus" to "999")))
        assertNull(NodeConfigValidatorCommon.validateNodeConfig(NodeType.HTTP_ACTION, mapOf("url" to "https://ok", "expectedStatus" to "200")))
        assertNotNull(NodeConfigValidatorCommon.validateNodeConfig(NodeType.REGEX_PARSER, mapOf("regex" to "[unclosed")))
        assertNotNull(NodeConfigValidatorCommon.validateNodeConfig(NodeType.P2P_MESSAGE_ACTION, mapOf("body" to "hi")))
        assertNull(
            NodeConfigValidatorCommon.validateNodeConfig(
                NodeType.P2P_MESSAGE_ACTION,
                mapOf("credentialId" to "peer1", "body" to "hi"),
            ),
        )
    }

    @Test
    fun `filterCredentialsForNode excludes P2P_IDENTITY`() {
        val idCred = Credential(id = "id", name = "Identity", type = CredentialType.P2P_IDENTITY, dataMap = emptyMap())
        val peerCred = Credential(id = "p1", name = "Peer", type = CredentialType.P2P_PEER, dataMap = emptyMap())
        val filtered = NodeConfigValidatorCommon.filterCredentialsForNode(listOf(idCred, peerCred), CredentialType.P2P_PEER)
        assertEquals(listOf("p1"), filtered.map { it.id })
    }

    @Test
    fun `collectWorkflowNodeTypes walks nested chain preconditions`() {
        val wf =
            Workflow(
                id = "w1",
                name = "Wf",
                isEnabled = true,
                nodes =
                    listOf(
                        WorkflowNode(
                            id = "n1",
                            name = "Action",
                            type = NodeType.HTTP_ACTION,
                            preconditions =
                                listOf(
                                    Precondition.ChainCheck(
                                        id = "c1",
                                        nodes = listOf(WorkflowNode(id = "cn1", name = "VPN", type = NodeType.VPN_CHECK)),
                                    ),
                                ),
                        ),
                    ),
            )
        assertEquals(setOf(NodeType.HTTP_ACTION, NodeType.VPN_CHECK), collectWorkflowNodeTypes(wf.nodes))
        assertEquals(1, countMissingWorkflowPlugins(wf) { it == NodeType.VPN_CHECK })
    }

    @Test
    fun `log parser computes stats parses sections and pretty prints JSON`() {
        val stats =
            computeStepSummaryStats(
                listOf(
                    LogStepSummaryItem(LogStepOutcome.SUCCESS, 120L),
                    LogStepSummaryItem(LogStepOutcome.FAILED, 80L),
                    LogStepSummaryItem(LogStepOutcome.SKIPPED, null),
                ),
            )
        assertEquals("1/3 passed • 1 failed • 1 skipped", stats.formatCompactSummary())
        assertEquals(200L, stats.totalDurationMs)

        val sections = parseStructuredLogSections("Header line\n--- Response ---\n{\"ok\":true}")
        assertEquals(2, sections.size)
        assertTrue(sections[0].isSummary)
        assertEquals("Response", sections[1].title)

        val (pretty, isJson) = prettyPrintIfJson("{\"a\":1}")
        assertTrue(isJson)
        assertTrue(pretty.contains("\n"))
    }
}
