package dev.zophop.core.ui.preconditions

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.getStepCount
import dev.zophop.data.hasNodeType
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.PreconditionType
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowGraph
import dev.zophop.domain.model.WorkflowNode

enum class PreconditionFilterCategory(
    val label: String,
) {
    ALL("All"),
    ACTIVE("Active"),
    PAUSED("Paused"),
    NETWORK_VPN("Network & VPN"),
    HEALTHCHECK("Healthcheck"),
    HARDWARE("Hardware"),
    CHAINED("Chained"),
}

fun matchesPreconditionFilter(
    prec: PreconditionEntity,
    category: PreconditionFilterCategory,
): Boolean =
    when (category) {
        PreconditionFilterCategory.ALL -> true
        PreconditionFilterCategory.ACTIVE -> prec.isEnabled
        PreconditionFilterCategory.PAUSED -> !prec.isEnabled
        PreconditionFilterCategory.NETWORK_VPN -> prec.hasNodeType("INTERNET_CHECK", "VPN_CHECK")
        PreconditionFilterCategory.HEALTHCHECK -> prec.hasNodeType("HTTP_ACTION", "HEALTH_CHECK")
        PreconditionFilterCategory.HARDWARE -> prec.hasNodeType("SIM_CHECK", "GPS_CHECK", "BATTERY_CHECK", "BLUETOOTH_CHECK")
        PreconditionFilterCategory.CHAINED -> prec.getStepCount() > 1 || prec.type == PreconditionType.CHAINED_CHECK.name
    }

@Stable
interface PreconditionCardHost {
    fun onToggle(
        preconditionId: String,
        enabled: Boolean,
    )

    fun onTest(precondition: PreconditionEntity)

    fun onCancelTest(preconditionId: String)

    fun onEdit(precondition: PreconditionEntity)

    fun onDelete(precondition: PreconditionEntity)

    fun onViewSteps(precondition: PreconditionEntity)
}

fun reorderChainNodesList(
    chainNodes: List<WorkflowNode>,
    fromIndex: Int,
    toIndex: Int,
): Pair<List<WorkflowNode>, List<WorkflowConnection>> {
    if (fromIndex !in chainNodes.indices || toIndex !in chainNodes.indices) {
        return chainNodes to emptyList()
    }
    val list = chainNodes.toMutableList()
    val item = list.removeAt(fromIndex)
    list.add(toIndex, item)
    val newConns =
        (0 until list.size - 1).map { i ->
            WorkflowConnection(fromNodeId = list[i].id, toNodeId = list[i + 1].id)
        }
    return list to newConns
}

fun computeMovedChainNodes(
    chainNodes: List<WorkflowNode>,
    index: Int,
    delta: Int,
): Pair<List<WorkflowNode>, List<WorkflowConnection>>? {
    val target = index + delta
    if (target < 0 || target >= chainNodes.size) return null
    return reorderChainNodesList(chainNodes, index, target)
}

fun computeChainNodesAfterDeletion(
    chainNodes: List<WorkflowNode>,
    nodeToDeleteId: String,
): Pair<List<WorkflowNode>, List<WorkflowConnection>> {
    val newNodes = chainNodes.filterNot { it.id == nodeToDeleteId }
    val newConns =
        (0 until newNodes.size - 1).map { i ->
            WorkflowConnection(fromNodeId = newNodes[i].id, toNodeId = newNodes[i + 1].id)
        }
    return newNodes to newConns
}

fun buildPreconditionPipelineJson(
    chainNodes: List<WorkflowNode>,
    chainConnections: List<WorkflowConnection>,
): String = AppJson.encodeToString(WorkflowGraph(nodes = chainNodes, connections = chainConnections))

@Suppress("LongParameterList")
fun hasPreconditionChanges(
    precondition: PreconditionEntity?,
    name: String,
    icon: String,
    isEnabled: Boolean,
    pipelineJson: String,
    onFailureAction: String,
    maxRetries: String,
    retryIntervalSeconds: String,
    retryStrategy: String,
    queueTimeoutMinutes: String,
    chainNodesCount: Int,
): Boolean {
    if (precondition == null) {
        return name.isNotBlank() ||
            icon.isNotBlank() ||
            !isEnabled ||
            onFailureAction != "FAIL_IMMEDIATELY" ||
            maxRetries != "3" ||
            retryIntervalSeconds != "30" ||
            retryStrategy != "FIXED" ||
            queueTimeoutMinutes != "10" ||
            chainNodesCount > 0
    }
    return name != precondition.name ||
        icon != precondition.icon ||
        isEnabled != precondition.isEnabled ||
        onFailureAction != precondition.onFailureAction ||
        maxRetries != precondition.maxRetries.toString() ||
        retryIntervalSeconds != precondition.retryIntervalSeconds.toString() ||
        retryStrategy != precondition.retryStrategy ||
        queueTimeoutMinutes != precondition.queueTimeoutMinutes.toString() ||
        pipelineJson != precondition.pipelineJson
}

/**
 * Shared state holder for editing precondition metadata and sequential chain steps.
 */
@Stable
class PreconditionEditorState(
    val original: PreconditionEntity?,
    initialNodes: List<WorkflowNode> = emptyList(),
    initialConnections: List<WorkflowConnection> = emptyList(),
) {
    var name: String by mutableStateOf(original?.name.orEmpty())
    var icon: String by mutableStateOf(original?.icon.orEmpty())
    var isEnabled: Boolean by mutableStateOf(original?.isEnabled ?: true)
    var onFailureAction: String by mutableStateOf(original?.onFailureAction ?: "FAIL_IMMEDIATELY")
    var maxRetries: String by mutableStateOf(original?.maxRetries?.toString() ?: "3")
    var retryIntervalSeconds: String by mutableStateOf(original?.retryIntervalSeconds?.toString() ?: "30")
    var retryStrategy: String by mutableStateOf(original?.retryStrategy ?: "FIXED")
    var queueTimeoutMinutes: String by mutableStateOf(original?.queueTimeoutMinutes?.toString() ?: "10")
    var chainNodes: List<WorkflowNode> by mutableStateOf(initialNodes)
        private set
    var chainConnections: List<WorkflowConnection> by mutableStateOf(initialConnections)
        private set

    fun replaceChain(
        nodes: List<WorkflowNode>,
        connections: List<WorkflowConnection>,
    ) {
        chainNodes = nodes
        chainConnections = connections
    }

    fun moveNode(
        index: Int,
        delta: Int,
    ): Boolean {
        val moved = computeMovedChainNodes(chainNodes, index, delta) ?: return false
        chainNodes = moved.first
        chainConnections = moved.second
        return true
    }

    fun reorder(
        fromIndex: Int,
        toIndex: Int,
    ) {
        val updated = reorderChainNodesList(chainNodes, fromIndex, toIndex)
        chainNodes = updated.first
        chainConnections = updated.second
    }

    fun deleteNode(nodeId: String) {
        val updated = computeChainNodesAfterDeletion(chainNodes, nodeId)
        chainNodes = updated.first
        chainConnections = updated.second
    }

    fun buildPipelineJson(): String = buildPreconditionPipelineJson(chainNodes, chainConnections)

    fun hasChanges(): Boolean =
        hasPreconditionChanges(
            precondition = original,
            name = name,
            icon = icon,
            isEnabled = isEnabled,
            pipelineJson = buildPipelineJson(),
            onFailureAction = onFailureAction,
            maxRetries = maxRetries,
            retryIntervalSeconds = retryIntervalSeconds,
            retryStrategy = retryStrategy,
            queueTimeoutMinutes = queueTimeoutMinutes,
            chainNodesCount = chainNodes.size,
        )
}
