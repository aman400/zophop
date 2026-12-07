package dev.zophop.ui.workflows

import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowNode
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkflowListControlsTest {
    private val smsActive =
        Workflow(
            id = "WF000001",
            name = "Bank OTP Alert",
            description = "Forwards bank SMS via ntfy",
            isEnabled = true,
            nodes =
                listOf(
                    WorkflowNode("n1", "Incoming SMS", NodeType.SMS_TRIGGER),
                    WorkflowNode("n2", "Ntfy Push", NodeType.NTFY_ACTION),
                ),
            createdAt = 1_000L,
            updatedAt = 5_000L,
        )

    private val notifDisabled =
        Workflow(
            id = "WF000002",
            name = "Alpha Digest",
            description = "Captures chat notifications",
            isEnabled = false,
            nodes = listOf(WorkflowNode("n3", "App Notification", NodeType.NOTIFICATION_TRIGGER)),
            createdAt = 2_000L,
            updatedAt = 2_000L,
        )

    private val manualActive =
        Workflow(
            id = "WF000003",
            name = "Zeta Backup",
            description = "Manual trigger test",
            isEnabled = true,
            nodes = listOf(WorkflowNode("n4", "Manual Trigger", NodeType.MANUAL_TRIGGER)),
            createdAt = 3_000L,
            updatedAt = 3_000L,
        )

    private val allWorkflows = listOf(smsActive, notifDisabled, manualActive)

    @Test
    fun filterAndSortWorkflows_supportsAllSortModes() {
        assertEquals(
            listOf("WF000003", "WF000002", "WF000001"),
            filterAndSortWorkflows(allWorkflows, sortOption = WorkflowSortOption.CREATED_DESC).map { it.id },
        )
        assertEquals(
            listOf("WF000001", "WF000002", "WF000003"),
            filterAndSortWorkflows(allWorkflows, sortOption = WorkflowSortOption.CREATED_ASC).map { it.id },
        )
        assertEquals(
            listOf("WF000001", "WF000003", "WF000002"),
            filterAndSortWorkflows(allWorkflows, sortOption = WorkflowSortOption.UPDATED_DESC).map { it.id },
        )
        assertEquals(
            listOf("WF000002", "WF000001", "WF000003"),
            filterAndSortWorkflows(allWorkflows, sortOption = WorkflowSortOption.NAME_ASC).map { it.id },
        )
        assertEquals(
            listOf("WF000003", "WF000001", "WF000002"),
            filterAndSortWorkflows(allWorkflows, sortOption = WorkflowSortOption.NAME_DESC).map { it.id },
        )
    }

    @Test
    fun filterAndSortWorkflows_filtersByStatusTriggerAndSearchQuery() {
        assertEquals(
            listOf("WF000003", "WF000001"),
            filterAndSortWorkflows(allWorkflows, statusFilter = WorkflowStatusFilter.ACTIVE).map { it.id },
        )
        assertEquals(
            listOf("WF000002"),
            filterAndSortWorkflows(allWorkflows, statusFilter = WorkflowStatusFilter.DISABLED).map { it.id },
        )
        assertEquals(
            listOf("WF000002"),
            filterAndSortWorkflows(
                allWorkflows,
                statusFilter = WorkflowStatusFilter.QUEUED,
                queuedWorkflowIds = setOf("WF000002"),
            ).map { it.id },
        )
        assertEquals(
            listOf("WF000001"),
            filterAndSortWorkflows(allWorkflows, triggerFilter = NodeType.SMS_TRIGGER).map { it.id },
        )
        assertEquals(
            listOf("WF000001"),
            filterAndSortWorkflows(allWorkflows, searchQuery = "ntfy push").map { it.id },
        )
        assertEquals(
            listOf("WF000002"),
            filterAndSortWorkflows(allWorkflows, searchQuery = "WF000002").map { it.id },
        )
    }

    @Test
    fun extractAvailableTriggerTypes_preservesCanonicalOrder() {
        assertEquals(
            listOf(NodeType.SMS_TRIGGER, NodeType.NOTIFICATION_TRIGGER, NodeType.MANUAL_TRIGGER),
            extractAvailableTriggerTypes(allWorkflows),
        )
        assertEquals("SMS", formatCompactTriggerLabel(NodeType.SMS_TRIGGER))
        assertEquals("Notif", formatCompactTriggerLabel(NodeType.NOTIFICATION_TRIGGER))
        assertEquals("Manual", formatCompactTriggerLabel(NodeType.MANUAL_TRIGGER))
    }
}
