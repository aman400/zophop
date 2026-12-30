package dev.zophop.ui.workflows

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow

typealias WorkflowCardHost = dev.zophop.core.ui.workflows.WorkflowCardHost
typealias WorkflowListItemWidget = dev.zophop.core.ui.workflows.WorkflowListItemWidget

@Immutable
data class WorkflowCardWidget(
    val workflow: Workflow,
    val isQueued: Boolean,
    val missingPluginCount: Int,
) : WorkflowListItemWidget {
    override val key: String get() = workflow.id
    override val contentType: Any
        get() =
            if (workflow.nodes.firstOrNull()?.type == NodeType.MANUAL_TRIGGER) {
                "workflow_manual"
            } else {
                "workflow_auto"
            }

    @Composable
    override fun Content(host: WorkflowCardHost) {
        WorkflowCardItem(
            workflow = workflow,
            isQueued = isQueued,
            missingPluginCount = missingPluginCount,
            onToggle = { enabled -> host.onToggle(workflow.id, enabled) },
            onRunManual = { host.onRunManual(workflow) },
            onEdit = { host.onEdit(workflow) },
            onViewLogs = { host.onViewLogs(workflow) },
            onViewQueue = { host.onViewQueue(workflow) },
            onDelete = { host.onDelete(workflow) },
        )
    }
}
