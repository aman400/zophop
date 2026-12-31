@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package dev.zophop.core.ui.preconditions

import dev.zophop.data.PreconditionEntity
import dev.zophop.data.toDomain
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.PreconditionType
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.parseJsonObjectSafe
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.uuid.Uuid

/**
 * Pure KMP converter transforming legacy single-check [PreconditionEntity] rows
 * into sequential [WorkflowNode]/[WorkflowConnection] chain graphs.
 */
fun convertLegacyPreconditionToChain(
    precondition: PreconditionEntity?,
    defaultConfigProvider: (nodeType: String) -> String = { "{}" },
    idGenerator: () -> String = { Uuid.random().toString() },
): Pair<List<WorkflowNode>, List<WorkflowConnection>> {
    if (precondition == null) return emptyList<WorkflowNode>() to emptyList()
    val domain = precondition.toDomain()
    if (domain is Precondition.ChainCheck && domain.nodes.isNotEmpty()) {
        return domain.nodes to domain.connections
    }
    return when (precondition.type) {
        PreconditionType.VPN_CHECK.name ->
            singleNodeChain("VPN Check", NodeType.VPN_CHECK, defaultConfigProvider(NodeType.VPN_CHECK), idGenerator)
        PreconditionType.GPS_CHECK.name ->
            singleNodeChain("GPS Location Check", NodeType.GPS_CHECK, defaultConfigProvider(NodeType.GPS_CHECK), idGenerator)
        PreconditionType.BATTERY_CHECK.name ->
            singleNodeChain(
                "Battery Level Check",
                NodeType.BATTERY_CHECK,
                buildJsonObject {
                    val defaults = parseJsonObjectSafe(defaultConfigProvider(NodeType.BATTERY_CHECK))
                    for ((k, v) in defaults) put(k, v)
                    if (precondition.minBatteryPercent > 0) {
                        put("minBatteryPercent", precondition.minBatteryPercent.toString())
                    }
                    put("requireCharging", precondition.requireCharging.toString())
                }.toString(),
                idGenerator,
            )
        PreconditionType.SIM_CHECK.name ->
            singleNodeChain(
                "SIM Card Check",
                NodeType.SIM_CHECK,
                buildJsonObject {
                    val defaults = parseJsonObjectSafe(defaultConfigProvider(NodeType.SIM_CHECK))
                    for ((k, v) in defaults) put(k, v)
                    if (precondition.requiredCarrier.isNotBlank()) {
                        put("requiredCarrier", precondition.requiredCarrier)
                    }
                }.toString(),
                idGenerator,
            )
        PreconditionType.HEALTH_CHECK.name -> {
            val httpId = idGenerator()
            val condId = idGenerator()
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
        else ->
            singleNodeChain(
                "Internet & Network Check",
                NodeType.INTERNET_CHECK,
                defaultConfigProvider(NodeType.INTERNET_CHECK),
                idGenerator,
            )
    }
}

private fun singleNodeChain(
    name: String,
    nodeType: String,
    configJson: String,
    idGenerator: () -> String,
): Pair<List<WorkflowNode>, List<WorkflowConnection>> =
    listOf(
        WorkflowNode(
            id = idGenerator(),
            name = name,
            type = nodeType,
            isEnabled = true,
            configJson = configJson,
        ),
    ) to emptyList()
