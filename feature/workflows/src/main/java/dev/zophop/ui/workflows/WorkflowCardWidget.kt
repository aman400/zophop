package dev.zophop.ui.workflows

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.zophop.domain.model.Workflow

@Stable
interface WorkflowCardHost {
    fun onToggle(workflowId: String, enabled: Boolean)

    fun onRunManual(workflow: Workflow)

    fun onEdit(workflow: Workflow)

    fun onViewLogs(workflow: Workflow)

    fun onViewQueue(workflow: Workflow)

    fun onDelete(workflow: Workflow)
}

@Stable
interface WorkflowListItemWidget {
    val key: String
    val contentType: Any get() = this::class

    @Composable
    fun Content(host: WorkflowCardHost)
}

@Immutable
data class WorkflowCardWidget(
    val workflow: Workflow,
    val isQueued: Boolean,
    val missingPluginCount: Int,
) : WorkflowListItemWidget {
    override val key: String get() = workflow.id
    override val contentType: Any
        get() = if (workflow.nodes.firstOrNull()?.type == dev.zophop.domain.model.NodeType.MANUAL_TRIGGER) {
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
