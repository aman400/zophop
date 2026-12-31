package dev.zophop.worker

import android.content.Context
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.WorkflowRepository
import dev.zophop.domain.engine.ExecutionJobRegistry
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.NodeStepState
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.isWaitingInQueue
import dev.zophop.domain.engine.markStepsAsCancelled
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.engine.toJsonString
import dev.zophop.domain.engine.toNodeExecutionSteps
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.NodeCategory

@Suppress("TooManyFunctions")
internal object WorkflowQueuePolicy {
    const val DEFAULT_QUEUE_TIMEOUT_MINUTES = 10
    const val DEFAULT_MAX_PARALLEL_EXECUTIONS = 3
    const val DEFAULT_TERMINAL_LOG_KEEP_COUNT = 100
    const val STUCK_JOB_GRACE_MS = 60_000L
    const val BASE_RETRY_BACKOFF_MS = 10_000L
    const val MAX_RETRY_BACKOFF_MS = 60_000L

    private val HTTP_4XX_REGEX =
        Regex("""\b(?:http\s*|status(?:\s+code)?\s*:?\s*|code\s*:?\s*)?(4\d{2})\b""", RegexOption.IGNORE_CASE)
    private val RETRYABLE_4XX_CODES = setOf(408, 429)
    private val PERMANENT_FAILURE_SUBSTRINGS =
        listOf(
            "is disabled",
            "unknown node type",
            "missing plugin",
            "plugin not installed",
            "no trigger or entry nodes",
            "invalid url",
            "url is empty",
            "url cannot be empty",
            "missing url",
            "not configured",
            "invalid regex",
            "unauthorized",
            "forbidden",
        )

    fun computeRetryBackoffMs(attemptNumber: Int): Long {
        val shift = (attemptNumber - 1).coerceIn(0, 3)
        return (BASE_RETRY_BACKOFF_MS * (1L shl shift)).coerceAtMost(MAX_RETRY_BACKOFF_MS)
    }

    fun isRetryableFailureReason(reason: String): Boolean {
        val normalized = reason.lowercase()
        val hasPermanentSubstring = PERMANENT_FAILURE_SUBSTRINGS.any { normalized.contains(it) }
        val code = HTTP_4XX_REGEX.find(reason)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val isPermanent4xx = code != null && code in 400..499 && code !in RETRYABLE_4XX_CODES
        return !hasPermanentSubstring && !isPermanent4xx
    }

    fun hasQueuePolicyForWorkflow(
        workflow: Workflow,
        failedNodeId: String? = null,
    ): Boolean {
        if (failedNodeId != null) {
            val targetNode = workflow.nodes.find { it.id == failedNodeId }
            if (targetNode != null) {
                return targetNode.preconditions.any {
                    it.isEnabled && it.onFailureAction.contains("QUEUE", ignoreCase = true)
                }
            }
        }
        return workflow.nodes.any { node ->
            node.preconditions.any { it.isEnabled && it.onFailureAction.contains("QUEUE", ignoreCase = true) }
        }
    }

    fun resolveInitialQueueDeadlineMs(
        workflow: Workflow,
        failedNodeId: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Long? {
        if (!hasQueuePolicyForWorkflow(workflow, failedNodeId)) return null
        val timeoutMinutes =
            resolveEffectiveQueueTimeoutMinutes(
                workflow = workflow,
                log =
                    WorkflowExecutionLogEntity(
                        id = "",
                        workflowId = workflow.id,
                        status = "RUNNING",
                        timestamp = nowMs,
                        logs = "[]",
                    ),
                steps = null,
            )
        return nowMs + timeoutMinutes.coerceAtLeast(1) * 60_000L
    }

    @Suppress("LongParameterList")
    fun buildRequeuedLogFromFailure(
        executionId: String,
        workflow: Workflow,
        result: WorkflowExecutionResult.Failed,
        deadlineMs: Long,
        attemptNumber: Int,
        backoffMs: Long,
        timestampMs: Long = System.currentTimeMillis(),
        nextRetryAtMs: Long? = System.currentTimeMillis() + backoffMs,
    ): WorkflowExecutionLogEntity {
        val updatedSteps =
            result.steps.map { step ->
                val isFailedTarget = step.nodeId == result.nodeId || step.state == NodeStepState.FAILED
                if (isFailedTarget) {
                    step.copy(
                        isQueueWaiting = true,
                        queueDeadlineMs = deadlineMs,
                        nextRetryAtMs = nextRetryAtMs,
                    )
                } else {
                    step.copy(nextRetryAtMs = null)
                }
            }
        val backoffSec = (backoffMs / 1000L).coerceAtLeast(1L)
        return WorkflowExecutionLogEntity(
            id = executionId,
            workflowId = workflow.id,
            status = "QUEUED",
            timestamp = timestampMs,
            messageId = null,
            logs = updatedSteps.toJsonString(),
            errorReason = "Retry #$attemptNumber failed: ${result.reason} (retrying in ${backoffSec}s)",
        )
    }

    suspend fun canAdmitToQueue(
        workflowRepository: WorkflowRepository,
        executionId: String,
        maxQueueSize: Int,
    ): Boolean {
        val currentQueuedCount =
            workflowRepository.getQueuedWorkflowLogs().count { it.id != executionId }
        return currentQueuedCount < maxQueueSize.coerceIn(5, 100)
    }

    @Suppress("LongParameterList")
    suspend fun resolvePostTriggerExecutionLog(
        workflow: Workflow,
        executionId: String,
        originTimestampMs: Long,
        initialLog: WorkflowExecutionLogEntity,
        result: WorkflowExecutionResult,
        workflowRepository: WorkflowRepository,
        contextStore: PendingExecutionContextStore,
        maxQueueSize: Int,
    ): WorkflowExecutionLogEntity {
        val isFailedWithQueue =
            result is WorkflowExecutionResult.Failed &&
                hasQueuePolicyForWorkflow(workflow, result.nodeId) &&
                isRetryableFailureReason(result.reason)
        val isQueueCandidate =
            isFailedWithQueue ||
                (result is WorkflowExecutionResult.PreconditionFailed &&
                    result.shouldQueue &&
                    !result.isQueueTimeout)

        return when {
            isQueueCandidate && !canAdmitToQueue(workflowRepository, executionId, maxQueueSize) ->
                WorkflowExecutionLogEntity(
                    id = executionId,
                    workflowId = workflow.id,
                    status = "FAILED",
                    timestamp = System.currentTimeMillis(),
                    messageId = null,
                    logs = result.steps.toJsonString(),
                    errorReason = "Execution queue full (max $maxQueueSize queued); dropped execution",
                )
            result is WorkflowExecutionResult.Failed && isFailedWithQueue -> {
                val timeoutMinutes =
                    resolveEffectiveQueueTimeoutMinutes(
                        workflow = workflow,
                        log = initialLog,
                        steps = result.steps,
                    )
                val now = System.currentTimeMillis()
                val deadlineMs = now + timeoutMinutes * 60_000L
                val backoffMs = computeRetryBackoffMs(1)
                val nextRetryAtMs = minOf(now + backoffMs, deadlineMs)
                contextStore.updateRetrySchedule(executionId, deadlineMs, 1, nextRetryAtMs)
                buildRequeuedLogFromFailure(
                    executionId = executionId,
                    workflow = workflow,
                    result = result,
                    deadlineMs = deadlineMs,
                    attemptNumber = 1,
                    backoffMs = backoffMs,
                    timestampMs = originTimestampMs,
                    nextRetryAtMs = nextRetryAtMs,
                )
            }
            else -> {
                val created = createTriggerLogEntity(executionId, workflow.id, result, originTimestampMs)
                if (created.status == "QUEUED") {
                    val timeoutMinutes =
                        resolveEffectiveQueueTimeoutMinutes(
                            workflow = workflow,
                            log = created,
                            steps = result.steps,
                        )
                    val deadlineMs = resolveQueueDeadlineMs(created, result.steps, timeoutMinutes)
                    val now = System.currentTimeMillis()
                    val nextRetryAtMs = minOf(now + BASE_RETRY_BACKOFF_MS, deadlineMs)
                    contextStore.updateRetrySchedule(executionId, deadlineMs, 0, nextRetryAtMs)
                    val updatedSteps =
                        result.steps.map { step ->
                            if (step.isQueueWaiting || step.state == NodeStepState.FAILED) {
                                step.copy(
                                    isQueueWaiting = true,
                                    queueDeadlineMs = step.queueDeadlineMs ?: deadlineMs,
                                    nextRetryAtMs = nextRetryAtMs,
                                )
                            } else {
                                step.copy(nextRetryAtMs = null)
                            }
                        }
                    created.copy(logs = updatedSteps.toJsonString())
                } else {
                    created
                }
            }
        }
    }

    private fun createTriggerLogEntity(
        executionId: String,
        workflowId: String,
        result: WorkflowExecutionResult,
        originTimestampMs: Long,
    ): WorkflowExecutionLogEntity {
        val isQueued = result is WorkflowExecutionResult.PreconditionFailed && result.shouldQueue && !result.isQueueTimeout
        return WorkflowExecutionLogEntity(
            id = executionId,
            workflowId = workflowId,
            status =
                when (result) {
                    is WorkflowExecutionResult.Success -> "SUCCESS"
                    is WorkflowExecutionResult.PreconditionFailed ->
                        if (isQueued) "QUEUED" else "PRECONDITION_FAILED"
                    is WorkflowExecutionResult.Failed -> "FAILED"
                    is WorkflowExecutionResult.Cancelled -> "CANCELLED"
                    is WorkflowExecutionResult.Ignored -> "IGNORED"
                },
            timestamp = if (isQueued) originTimestampMs else System.currentTimeMillis(),
            messageId = null,
            logs = result.steps.toJsonString(),
            errorReason =
                when (result) {
                    is WorkflowExecutionResult.Success -> null
                    is WorkflowExecutionResult.PreconditionFailed -> result.reason
                    is WorkflowExecutionResult.Failed -> result.reason
                    is WorkflowExecutionResult.Cancelled -> "Execution cancelled by user"
                    is WorkflowExecutionResult.Ignored -> result.reason
                },
        )
    }

    suspend fun cleanupRetention(
        workflowRepository: WorkflowRepository,
        contextStore: PendingExecutionContextStore,
    ) {
        runCatching {
            workflowRepository.purgeOldTerminalExecutionLogs(DEFAULT_TERMINAL_LOG_KEEP_COUNT)
            contextStore.pruneMissingLogs { execId ->
                workflowRepository.getExecutionLogById(execId) != null
            }
        }
    }

    suspend fun reconcileStaleRunningLogs(
        workflowRepository: WorkflowRepository,
        nowMs: Long = System.currentTimeMillis(),
        staleThresholdMs: Long = 2_000L,
        contextStore: PendingExecutionContextStore? = null,
    ) {
        val runningLogs = workflowRepository.getRunningWorkflowLogs()
        for (log in runningLogs) {
            val isRunning =
                ExecutionJobRegistry.isExecutionOrLegacyWorkflowRunning(log.id, log.workflowId)
            if (!isRunning && nowMs - log.timestamp >= staleThresholdMs) {
                val steps = log.logs.toNodeExecutionSteps()
                val savedContextRecord = contextStore?.getRecord(log.id)
                val hasTimeoutStep = steps?.any { it.nodeId.startsWith("queue_timeout_") } == true
                val wasQueued =
                    !hasTimeoutStep &&
                        (
                            steps?.isWaitingInQueue() == true ||
                                steps?.any {
                                    it.isQueueWaiting ||
                                        it.logMessage.contains("[⏳ Queued") ||
                                        it.queueDeadlineMs != null
                                } == true ||
                                savedContextRecord?.queueDeadlineMs != null
                        )
                if (wasQueued) {
                    workflowRepository.saveExecutionLog(
                        log.copy(
                            status = "QUEUED",
                            errorReason = log.errorReason ?: "Waiting for preconditions in queue",
                        ),
                    )
                } else {
                    workflowRepository.saveExecutionLog(
                        log.copy(
                            status = "FAILED",
                            errorReason = log.errorReason ?: "Execution interrupted before completion",
                        ),
                    )
                }
            }
        }
        expireTimedOutQueuedLogs(workflowRepository, nowMs, context = null, contextStore = contextStore)
        contextStore?.pruneMissingLogs { execId ->
            workflowRepository.getExecutionLogById(execId) != null
        }
    }

    suspend fun expireTimedOutQueuedLogs(
        workflowRepository: WorkflowRepository,
        nowMs: Long = System.currentTimeMillis(),
        context: Context? = null,
        contextStore: PendingExecutionContextStore? = null,
    ) {
        val queuedLogs = workflowRepository.getQueuedWorkflowLogs()
        val workflowCache = HashMap<String, Workflow?>()
        for (log in queuedLogs) {
            val workflow = workflowCache.getOrPut(log.workflowId) { workflowRepository.getWorkflowById(log.workflowId) }
            val steps = log.logs.toNodeExecutionSteps()
            val timeoutMinutes = resolveEffectiveQueueTimeoutMinutes(workflow, log, steps)
            val savedDeadlineMs = contextStore?.getRecord(log.id)?.queueDeadlineMs
            val deadlineMs = resolveQueueDeadlineMs(log, steps, timeoutMinutes, savedDeadlineMs = savedDeadlineMs)
            val hasTimedOutStep =
                steps?.any {
                    it.nodeId.startsWith("queue_timeout_") ||
                        it.nodeName.contains("Queue Timeout Exceeded", ignoreCase = true)
                } == true
            val isJobActive =
                ExecutionJobRegistry.isExecutionOrLegacyWorkflowRunning(log.id, log.workflowId)
            val isDisabledWorkflow = workflow != null && !workflow.isEnabled
            val isExpired =
                hasTimedOutStep ||
                    isDisabledWorkflow ||
                    (!isJobActive && nowMs >= deadlineMs) ||
                    (isJobActive && nowMs >= deadlineMs + STUCK_JOB_GRACE_MS)

            if (isExpired) {
                if (isJobActive) {
                    ExecutionJobRegistry.cancelExecutionJob(log.id, fallbackWorkflowId = log.workflowId)
                }
                val reason =
                    when {
                        isDisabledWorkflow -> "Queued execution stopped: workflow is disabled"
                        hasTimedOutStep && !log.errorReason.isNullOrBlank() -> log.errorReason.orEmpty()
                        else -> "Precondition unsatisfied after ${timeoutMinutes}m queue timeout (expired)"
                    }
                val finalSteps = steps?.let { markStepsAsQueueExpired(it, reason, nowMs) }
                val updatedLogsJson = finalSteps?.toJsonString() ?: log.logs
                workflowRepository.saveExecutionLog(
                    log.copy(
                        status = "PRECONDITION_FAILED",
                        logs = updatedLogsJson,
                        errorReason = reason,
                    ),
                )
                val showNotif =
                    context?.let {
                        runCatching {
                            EncryptedSettingsRepository(it).getSettings().showWorkflowNotifications
                        }.getOrDefault(false)
                    } ?: false
                val hasPendingQueue =
                    workflowRepository.getQueuedWorkflowLogs().any { it.workflowId == log.workflowId }
                WorkflowQueueNotifications.postTerminalFailureNotificationIfNeeded(
                    context = context,
                    workflowId = log.workflowId,
                    executionId = log.id,
                    workflowName = workflow?.name ?: "Workflow",
                    status = "PRECONDITION_FAILED",
                    errorReason = reason,
                    steps = finalSteps.orEmpty(),
                    showNotifications = showNotif,
                    reachableNodeIds = workflow?.let { WorkflowEngine.computeReachableNodeIds(it) },
                    hasPendingQueue = hasPendingQueue,
                )
            }
        }
    }

    fun resolveQueueOriginTimestampMs(
        log: WorkflowExecutionLogEntity,
        steps: List<NodeExecutionStep>? = log.logs.toNodeExecutionSteps(),
    ): Long {
        val waitingStepTime =
            steps
                ?.filter {
                    it.isQueueWaiting ||
                        it.state == NodeStepState.EXECUTING ||
                        it.nodeId.startsWith("queue_waiting")
                }?.mapNotNull { it.executedAt }
                ?.minOrNull()
        return waitingStepTime ?: log.timestamp
    }

    fun resolveEffectiveQueueTimeoutMinutes(
        workflow: Workflow?,
        log: WorkflowExecutionLogEntity,
        steps: List<NodeExecutionStep>? = log.logs.toNodeExecutionSteps(),
    ): Int {
        if (workflow == null) return DEFAULT_QUEUE_TIMEOUT_MINUTES
        val targetNodeId = resolveRetryStartNodeId(workflow, steps)
        val targetNode = workflow.nodes.find { it.id == targetNodeId }
        val nodeQueueTimeout =
            targetNode
                ?.preconditions
                ?.filter { it.isEnabled && it.onFailureAction.contains("QUEUE", ignoreCase = true) }
                ?.maxOfOrNull { it.queueTimeoutMinutes.coerceAtLeast(1) }
        if (nodeQueueTimeout != null) return nodeQueueTimeout

        return workflow.nodes
            .flatMap { it.preconditions }
            .filter { it.isEnabled && it.onFailureAction.contains("QUEUE", ignoreCase = true) }
            .maxOfOrNull { it.queueTimeoutMinutes.coerceAtLeast(1) }
            ?: DEFAULT_QUEUE_TIMEOUT_MINUTES
    }

    fun resolveQueueDeadlineMs(
        log: WorkflowExecutionLogEntity,
        steps: List<NodeExecutionStep>?,
        timeoutMinutes: Int,
        savedDeadlineMs: Long? = null,
    ): Long =
        steps?.mapNotNull { it.queueDeadlineMs }?.minOrNull()
            ?: savedDeadlineMs
            ?: (resolveQueueOriginTimestampMs(log, steps) + timeoutMinutes.coerceAtLeast(1) * 60_000L)

    private fun markStepsAsQueueExpired(
        steps: List<NodeExecutionStep>,
        reason: String,
        nowMs: Long,
    ): List<NodeExecutionStep> =
        steps.map { step ->
            when {
                step.state == NodeStepState.EXECUTING || step.isQueueWaiting -> {
                    val duration = step.executedAt?.let { (nowMs - it).coerceAtLeast(0L) }
                    step.copy(
                        state = NodeStepState.FAILED,
                        logMessage = reason,
                        errorReason = reason,
                        durationMs = step.durationMs ?: duration,
                        isQueueWaiting = false,
                    )
                }
                step.state == NodeStepState.PENDING ->
                    step.copy(
                        state = NodeStepState.SKIPPED,
                        logMessage = "Skipped due to queue timeout",
                        isQueueWaiting = false,
                    )
                else -> step.copy(isQueueWaiting = false)
            }
        }

    suspend fun cancelPendingLogById(
        workflowRepository: WorkflowRepository,
        executionId: String,
        reason: String = "Execution cancelled by user",
    ) {
        val log = workflowRepository.getExecutionLogById(executionId) ?: return
        WorkflowQueueNotifications.cancelCountdownClearJob(
            WorkflowQueueNotifications.notificationIdFor(log.workflowId, log.id),
        )
        if (log.status != "QUEUED" && log.status != "RUNNING") return
        val updatedLogsJson =
            log.logs
                .toNodeExecutionSteps()
                ?.markStepsAsCancelled(reason)
                ?.toJsonString()
                ?: log.logs
        workflowRepository.saveExecutionLog(
            log.copy(
                status = "CANCELLED",
                logs = updatedLogsJson,
                errorReason = reason,
            ),
        )
    }

    suspend fun cancelPendingLogsForWorkflow(
        workflowRepository: WorkflowRepository,
        workflowId: String?,
        reason: String = "Execution cancelled by user",
    ) {
        val queuedLogs = workflowRepository.getQueuedWorkflowLogs()
        val runningLogs = workflowRepository.getRunningWorkflowLogs()
        val matchingLogs =
            (queuedLogs + runningLogs).filter { log ->
                workflowId.isNullOrBlank() || log.workflowId == workflowId
            }
        for (log in matchingLogs) {
            WorkflowQueueNotifications.cancelCountdownClearJob(
                WorkflowQueueNotifications.notificationIdFor(log.workflowId, log.id),
            )
            val updatedLogsJson =
                log.logs
                    .toNodeExecutionSteps()
                    ?.markStepsAsCancelled(reason)
                    ?.toJsonString()
                    ?: log.logs
            workflowRepository.saveExecutionLog(
                log.copy(
                    status = "CANCELLED",
                    logs = updatedLogsJson,
                    errorReason = reason,
                ),
            )
        }
    }

    fun resolveRetryStartNodeId(
        workflow: Workflow,
        steps: List<NodeExecutionStep>?,
    ): String? {
        val workflowNodeIds = workflow.nodes.map { it.id }.toSet()
        return steps
            ?.lastOrNull { step ->
                step.nodeId in workflowNodeIds &&
                    (step.state == NodeStepState.FAILED || step.isQueueWaiting || step.logMessage.contains("Queued"))
            }?.nodeId
    }

    fun buildQueuedRetryContextMap(
        workflow: Workflow,
        showNotif: Boolean,
    ): Map<String, Any> {
        val triggerNode =
            workflow.nodes.firstOrNull { node ->
                val manifest = BuiltInPluginRegistry.getBuiltInManifestByTypeId(node.type)
                manifest?.category == NodeCategory.TRIGGER ||
                    node.type.contains("TRIGGER", ignoreCase = true) ||
                    workflow.connections.none { it.toNodeId == node.id }
            }
        val triggerConfig = parseJsonObjectSafe(triggerNode?.configJson ?: "{}")
        val baseContextMap = mutableMapOf<String, Any>()
        for ((k, v) in triggerConfig) {
            if (k.startsWith("test", ignoreCase = true) && k.length > 4) {
                val contextKey = k.substring(4).replaceFirstChar { it.lowercase() }
                val valStr = v.optString()
                if (valStr.isNotBlank()) {
                    populateTriggerTestContext(baseContextMap, contextKey, valStr)
                }
            }
        }
        baseContextMap["show_workflow_notifications"] = showNotif
        return baseContextMap
    }

    private fun populateTriggerTestContext(
        baseContextMap: MutableMap<String, Any>,
        contextKey: String,
        valStr: String,
    ) {
        baseContextMap[contextKey] = valStr
        when (contextKey) {
            "body", "text" -> {
                baseContextMap["body"] = valStr
                baseContextMap["text"] = valStr
                baseContextMap["message"] = valStr
                baseContextMap["http_response"] = valStr
            }
            "sender" -> {
                baseContextMap["sender"] = valStr
                baseContextMap["header"] = valStr
                baseContextMap["address"] = valStr
            }
            "packageName" -> {
                baseContextMap["package_name"] = valStr
                baseContextMap["package"] = valStr
            }
        }
    }

    fun mergePriorCompletedSteps(
        workflow: Workflow,
        startNodeId: String?,
        priorSteps: List<NodeExecutionStep>?,
        retrySteps: List<NodeExecutionStep>,
    ): List<NodeExecutionStep> {
        if (startNodeId.isNullOrBlank() || priorSteps.isNullOrEmpty()) return retrySteps
        val retryReachableIds = WorkflowEngine.computeReachableNodeIds(workflow, startNodeId)
        val priorByNodeId = priorSteps.associateBy { it.nodeId }
        return retrySteps.map { step ->
            if (step.nodeId !in retryReachableIds && step.state == NodeStepState.PENDING) {
                val prev = priorByNodeId[step.nodeId]
                if (prev != null && (prev.state == NodeStepState.SUCCESS || prev.state == NodeStepState.SKIPPED)) {
                    prev.copy(isQueueWaiting = false, nextRetryAtMs = null)
                } else {
                    step
                }
            } else {
                step
            }
        }
    }
}
