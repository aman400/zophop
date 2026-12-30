package dev.zophop.ui.preconditions

import dev.zophop.data.PreconditionEntity
import dev.zophop.data.toDomain
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.PreconditionType
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.ui.workflows.WorkflowUiHelper
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

internal fun convertLegacyToNodesAndConns(
    precondition: PreconditionEntity?,
): Pair<List<WorkflowNode>, List<WorkflowConnection>> {
    if (precondition == null) return emptyList<WorkflowNode>() to emptyList<WorkflowConnection>()
    val domain = precondition.toDomain()
    if (domain is Precondition.ChainCheck && domain.nodes.isNotEmpty()) {
        return domain.nodes to domain.connections
    }
    return when (precondition.type) {
        PreconditionType.VPN_CHECK.name -> {
            val id = UUID.randomUUID().toString()
            listOf(
                WorkflowNode(
                    id = id,
                    name = "VPN Check",
                    type = NodeType.VPN_CHECK,
                    isEnabled = true,
                    configJson = WorkflowUiHelper.getDefaultConfigForType(NodeType.VPN_CHECK),
                ),
            ) to emptyList()
        }
        PreconditionType.GPS_CHECK.name -> {
            val id = UUID.randomUUID().toString()
            listOf(
                WorkflowNode(
                    id = id,
                    name = "GPS Location Check",
                    type = NodeType.GPS_CHECK,
                    isEnabled = true,
                    configJson = WorkflowUiHelper.getDefaultConfigForType(NodeType.GPS_CHECK),
                ),
            ) to emptyList()
        }
        PreconditionType.BATTERY_CHECK.name -> {
            val id = UUID.randomUUID().toString()
            listOf(
                WorkflowNode(
                    id = id,
                    name = "Battery Level Check",
                    type = NodeType.BATTERY_CHECK,
                    isEnabled = true,
                    configJson =
                        buildJsonObject {
                            val defaults = parseJsonObjectSafe(WorkflowUiHelper.getDefaultConfigForType(NodeType.BATTERY_CHECK))
                            for ((k, v) in defaults) put(k, v)
                            if (precondition.minBatteryPercent > 0) {
                                put("minBatteryPercent", precondition.minBatteryPercent.toString())
                            }
                            put("requireCharging", precondition.requireCharging.toString())
                        }.toString(),
                ),
            ) to emptyList()
        }
        PreconditionType.SIM_CHECK.name -> {
            val id = UUID.randomUUID().toString()
            listOf(
                WorkflowNode(
                    id = id,
                    name = "SIM Card Check",
                    type = NodeType.SIM_CHECK,
                    isEnabled = true,
                    configJson =
                        buildJsonObject {
                            val defaults = parseJsonObjectSafe(WorkflowUiHelper.getDefaultConfigForType(NodeType.SIM_CHECK))
                            for ((k, v) in defaults) put(k, v)
                            if (precondition.requiredCarrier.isNotBlank()) {
                                put("requiredCarrier", precondition.requiredCarrier)
                            }
                        }.toString(),
                ),
            ) to emptyList()
        }
        PreconditionType.HEALTH_CHECK.name -> {
            val httpId = UUID.randomUUID().toString()
            val condId = UUID.randomUUID().toString()
            val httpNode =
                WorkflowNode(
                    id = httpId,
                    name = "HTTP Health Probe",
                    type = NodeType.HTTP_ACTION,
                    isEnabled = true,
                    configJson =
                        buildJsonObject {
                            put("url", precondition.targetUrl.ifBlank { "https://example.com/health" })
                            put("method", precondition.method.ifBlank { "GET" })
                            put("headers", precondition.headers)
                            if (precondition.credentialId.isNotBlank()) put("credentialId", precondition.credentialId)
                        }.toString(),
                )
            val condNode =
                WorkflowNode(
                    id = condId,
                    name = "Expected Status Check",
                    type = NodeType.CONDITION,
                    isEnabled = true,
                    configJson =
                        buildJsonObject {
                            put("variable", "http_status")
                            put("operator", "EQUALS")
                            put("value", precondition.expectedStatus.toString())
                        }.toString(),
                )
            listOf(httpNode, condNode) to listOf(WorkflowConnection(fromNodeId = httpId, toNodeId = condId))
        }
        else -> {
            val id = UUID.randomUUID().toString()
            listOf(
                WorkflowNode(
                    id = id,
                    name = "Internet & Network Check",
                    type = NodeType.INTERNET_CHECK,
                    isEnabled = true,
                    configJson = WorkflowUiHelper.getDefaultConfigForType(NodeType.INTERNET_CHECK),
                ),
            ) to emptyList()
        }
    }
}
