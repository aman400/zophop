package dev.zophop.core.ui.workflows

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowNode

@Stable
interface WorkflowCardHost {
    fun onToggle(
        workflowId: String,
        enabled: Boolean,
    )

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

/**
 * Recursively collects all distinct non-blank node type IDs in a workflow (including nested chain preconditions).
 */
fun collectWorkflowNodeTypes(nodes: List<WorkflowNode>): Set<String> =
    buildSet {
        nodes.forEach { node ->
            if (node.type.isNotBlank()) add(node.type)
            node.preconditions.forEach { prec ->
                if (prec is Precondition.ChainCheck) {
                    addAll(collectWorkflowNodeTypes(prec.nodes))
                }
            }
        }
    }

/**
 * Counts how many distinct node types in [workflow] are reported missing by [isMissingPlugin].
 */
fun countMissingWorkflowPlugins(
    workflow: Workflow,
    isMissingPlugin: (String) -> Boolean,
): Int = collectWorkflowNodeTypes(workflow.nodes).count(isMissingPlugin)
