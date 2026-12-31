package dev.zophop.domain.engine.executors

import android.content.Context
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.ExecutionLogFormatter
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.api.NodeExecutor

data class CompanionNotificationDispatchRequest(
    val targetPeerId: String,
    val title: String,
    val body: String,
    val otpCode: String,
    val playSound: Boolean,
    val workflowId: String,
    val workflowName: String,
)

data class CompanionNotificationDispatchResult(
    val ok: Boolean,
    val deliveredTargets: List<String> = emptyList(),
    val error: String = "",
)

/**
 * Bridge registered by [dev.zophop.ZopHopApplication] so the `:core:engine` workflow executor
 * can dispatch companion notifications through [dev.zophop.p2p.CompanionHubManager] without
 * creating a circular Gradle dependency on `:app`.
 */
object CompanionNotificationDispatcher {
    @Volatile
    var handler: (suspend (CompanionNotificationDispatchRequest) -> CompanionNotificationDispatchResult)? = null
}

/**
 * Strategy executor for [NodeType.COMPANION_NOTIFICATION_ACTION].
 */
class CompanionNotificationExecutor : NodeExecutor {
    override suspend fun execute(
        node: WorkflowNode,
        context: ExecutionContext,
        appContext: Context?,
    ): NodeExecutionResult {
        val config = parseJsonObjectSafe(node.configJson)
        val targetPeerId = config.optString("targetPeerId", "ALL").trim().ifBlank { "ALL" }
        val titleTemplate = config.optString("title", "ZopHop Alert")
        val bodyTemplate =
            config.optString("body", "").ifEmpty {
                config.optString("message", "").ifEmpty {
                    config.optString("template", "\${body}")
                }
            }
        val otpTemplate = config.optString("otpCode", "")
        val playSound = !config.optString("playSound", "true").equals("false", ignoreCase = true)

        val title = context.interpolate(titleTemplate).ifBlank { "ZopHop Alert" }
        val body = context.interpolate(bodyTemplate).ifBlank { context.getString("body", "Notification alert") }
        val otpCode =
            if (otpTemplate.isNotBlank()) {
                context.interpolate(otpTemplate).trim()
            } else {
                ""
            }
        val workflowId = context.getString("workflowId", "").ifBlank { context.getString("workflow_id", "") }
        val workflowName = context.getString("workflowName", "").ifBlank { context.getString("workflow_name", "") }

        val sections =
            listOf(
                "Companion Notification" to
                    "Target: $targetPeerId\nTitle: $title\nSound: ${if (playSound) "Enabled" else "Silent"}" +
                    if (otpCode.isNotBlank()) "\nOTP: $otpCode" else "",
                "Body" to ExecutionLogFormatter.previewText(body, 600),
            )

        val dispatchHandler = CompanionNotificationDispatcher.handler
        if (dispatchHandler == null) {
            return if (appContext == null) {
                context.set("companion_status", "HEADLESS")
                context.set("companion_target_count", "0")
                context.set("companion_targets", "")
                NodeExecutionResult.Success(
                    logMessage =
                        ExecutionLogFormatter.buildStructuredLog(
                            summary = "Simulated companion notification: '$title' (headless)",
                            sections = sections,
                        ),
                )
            } else {
                NodeExecutionResult.Failed("Companion hub is not initialized")
            }
        }

        val result =
            dispatchHandler(
                CompanionNotificationDispatchRequest(
                    targetPeerId = targetPeerId,
                    title = title,
                    body = body,
                    otpCode = otpCode,
                    playSound = playSound,
                    workflowId = workflowId,
                    workflowName = workflowName,
                ),
            )

        return if (result.ok) {
            val targetsJoined = result.deliveredTargets.joinToString(",")
            context.set("companion_status", "SENT")
            context.set("companion_target_count", result.deliveredTargets.size.toString())
            context.set("companion_targets", targetsJoined)
            NodeExecutionResult.Success(
                logMessage =
                    ExecutionLogFormatter.buildStructuredLog(
                        summary = "Sent companion notification '$title' to ${result.deliveredTargets.size} device(s)",
                        sections = sections + ("Delivered To" to result.deliveredTargets.joinToString("\n").ifBlank { targetPeerId }),
                    ),
            )
        } else {
            NodeExecutionResult.Failed(result.error.ifBlank { "Failed to send companion notification" })
        }
    }
}
