package dev.zophop.core.ui.preconditions

import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.PreconditionType
import dev.zophop.domain.model.WorkflowNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PreconditionEditorStateTest {
    private fun node(id: String) = WorkflowNode(id = id, name = id, type = NodeType.INTERNET_CHECK)

    @Test
    fun `chain move reorder and delete rebuild sequential connections`() {
        val state = PreconditionEditorState(original = null, initialNodes = listOf(node("a"), node("b"), node("c")))
        assertTrue(state.moveNode(0, 1))
        assertEquals(listOf("b", "a", "c"), state.chainNodes.map { it.id })
        assertEquals(listOf("b" to "a", "a" to "c"), state.chainConnections.map { it.fromNodeId to it.toNodeId })

        assertFalse(state.moveNode(0, -1))

        state.deleteNode("a")
        assertEquals(listOf("b", "c"), state.chainNodes.map { it.id })
        assertEquals(listOf("b" to "c"), state.chainConnections.map { it.fromNodeId to it.toNodeId })
    }

    @Test
    fun `editor state detects dirty changes accurately`() {
        val state = PreconditionEditorState(original = null)
        assertFalse(state.hasChanges())
        state.name = "VPN Guard"
        assertTrue(state.hasChanges())
    }

    @Test
    fun `legacy converter expands health check into http plus condition chain`() {
        val entity =
            PreconditionEntity(
                id = "p1",
                name = "API Health",
                type = PreconditionType.HEALTH_CHECK.name,
                targetUrl = "https://api.example.com/health",
                expectedStatus = 204,
            )
        val (nodes, conns) = convertLegacyPreconditionToChain(entity)
        assertEquals(listOf(NodeType.HTTP_ACTION, NodeType.CONDITION), nodes.map { it.type })
        assertEquals(1, conns.size)
        assertEquals(nodes[0].id, conns[0].fromNodeId)
        assertEquals(nodes[1].id, conns[0].toNodeId)
    }

    @Test
    fun `filter category matches expected precondition types`() {
        val vpn = PreconditionEntity(id = "1", name = "VPN", type = PreconditionType.VPN_CHECK.name, isEnabled = true)
        val paused = PreconditionEntity(id = "2", name = "Battery", type = PreconditionType.BATTERY_CHECK.name, isEnabled = false)
        assertTrue(matchesPreconditionFilter(vpn, PreconditionFilterCategory.NETWORK_VPN))
        assertTrue(matchesPreconditionFilter(paused, PreconditionFilterCategory.PAUSED))
        assertTrue(matchesPreconditionFilter(paused, PreconditionFilterCategory.HARDWARE))
        assertFalse(matchesPreconditionFilter(vpn, PreconditionFilterCategory.PAUSED))
    }
}
