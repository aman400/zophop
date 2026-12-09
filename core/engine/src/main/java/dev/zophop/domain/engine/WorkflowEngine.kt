package dev.zophop.domain.engine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.ExecutionLogFormatter
import dev.zophop.plugin.api.NodeExecutionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

private const val TAG = "WorkflowEngine"

sealed class WorkflowExecutionResult {
    abstract val steps: List<NodeExecutionStep>

    data class Success(
        val workflowId: String,
        val logs: List<String>,
        override val steps: List<NodeExecutionStep> = emptyList(),
    ) : WorkflowExecutionResult()

    data class PreconditionFailed(
        val workflowId: String,
        val nodeId: String,
        val nodeName: String,
        val reason: String,
        val logs: List<String>,
        override val steps: List<NodeExecutionStep> = emptyList(),
        val shouldQueue: Boolean = false,
        val isQueueTimeout: Boolean = false,
    ) : WorkflowExecutionResult()

    data class Failed(
        val workflowId: String,
        val nodeId: String?,
        val reason: String,
        val logs: List<String>,
        override val steps: List<NodeExecutionStep> = emptyList(),
    ) : WorkflowExecutionResult()

    data class Cancelled(
        val workflowId: String,
        val logs: List<String>,
        override val steps: List<NodeExecutionStep> = emptyList(),
    ) : WorkflowExecutionResult()

    /**
     * The trigger node filtered out this event (e.g. sender/body regex did not match).
     * No history should be stored and no persistent notification should be shown.
     */
    data class Ignored(
        val workflowId: String,
        val reason: String,
        override val steps: List<NodeExecutionStep> = emptyList(),
    ) : WorkflowExecutionResult()
}

@Serializable
enum class NodeStepState {
    PENDING,
    EXECUTING,
    SUCCESS,
    FAILED,
    SKIPPED,
}

@Serializable
data class NodeExecutionStep(
    val nodeId: String,
    val nodeName: String,
    val nodeType: String,
    val state: NodeStepState = NodeStepState.PENDING,
    val logMessage: String = "",
    val errorReason: String? = null,
    val executedAt: Long? = null,
    val durationMs: Long? = null,
    val retriedInExecutionId: String? = null,
    val isQueueWaiting: Boolean = false,
    val queueDeadlineMs: Long? = null,
    val outputPort: String = "main",
    val nextRetryAtMs: Long? = null,
)

fun List<NodeExecutionStep>.isWaitingInQueue(): Boolean =
    any { (it.isQueueWaiting || it.nodeId.startsWith("queue_waiting")) && it.state == NodeStepState.EXECUTING }

fun List<NodeExecutionStep>.markStepsAsCancelled(
    reason: String = "Execution manually cancelled by user",
): List<NodeExecutionStep> =
    map { step ->
        when (step.state) {
            NodeStepState.EXECUTING -> {
                val duration = step.executedAt?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) }
                step.copy(
                    state = NodeStepState.FAILED,
                    logMessage = reason,
                    errorReason = "Cancelled",
                    durationMs = step.durationMs ?: duration,
                    isQueueWaiting = false,
                )
            }
            NodeStepState.PENDING ->
                step.copy(
                    state = NodeStepState.SKIPPED,
                    logMessage = "Skipped due to cancellation",
                    isQueueWaiting = false,
                )
            else -> step.copy(isQueueWaiting = false)
        }
    }

fun List<NodeExecutionStep>.toJsonString(): String = AppJson.encodeToString(this)

fun String.toNodeExecutionSteps(): List<NodeExecutionStep>? {
    val trimmed = this.trim()
    if (!trimmed.startsWith("[")) return null
    return try {
        AppJson.decodeFromString<List<NodeExecutionStep>>(trimmed)
    } catch (_: Exception) {
        null
    }
}

open class WorkflowEngine(
    private val preconditionEvaluator: PreconditionEvaluator,
    private val credentialRepository: CredentialRepository? = null,
    private val executorFactory: NodeExecutorFactory = NodeExecutorFactory(credentialRepository = credentialRepository),
) {
    private val countdownExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.w("WorkflowEngine", "Unhandled error in countdown scope: ${throwable.message}", throwable)
        }
    private val countdownScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + countdownExceptionHandler)
    private val countdownClearJobs = ConcurrentHashMap<Int, Pair<Any, Job>>()

    private fun cancelCountdownClearJob(notificationId: Int) {
        countdownClearJobs.remove(notificationId)?.second?.cancel()
    }

    private fun getNotificationIcon(): Int =
        dev.zophop.core.engine.R.drawable.ic_notification

    private fun postProgressNotification(
        context: Context?,
        execContext: ExecutionContext?,
        notificationId: Int,
        workflowName: String,
        statusText: String,
        isFinished: Boolean = false,
        isSuccess: Boolean = true,
        isQueued: Boolean = false,
        isWorkflowComplete: Boolean = true,
        nextRetryAtMs: Long? = null,
        subText: String? = null,
    ) {
        if (execContext?.get("_suppress_notifications") as? Boolean == true) return
        val showNotif = execContext?.get("show_workflow_notifications") as? Boolean
            ?: run {
                try {
                    context?.let { dev.zophop.data.EncryptedSettingsRepository(it).getSettings().showWorkflowNotifications }
                } catch (_: Exception) {
                    null
                }
            }
            ?: false
        if (!showNotif || context == null) return

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = "zophop_execution_channel"
        ensureNotificationChannel(nm, channelId)

        val workflowId = execContext?.getString("workflow_id", "") ?: ""
        val executionId = execContext?.getString("execution_id", "") ?: ""
        val openAppIntent = Intent().apply {
            setClassName(context, "dev.zophop.ui.MainActivity")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_workflow_id", workflowId)
            putExtra("notification_id", notificationId)
            putExtra("show_active_execution", true)
        }
        val pendingOpenIntent = PendingIntent.getActivity(
            context,
            notificationId + 1000,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val deferFailureNotif = execContext?.get("_defer_failure_notification") as? Boolean == true

        try {
            if (isFinished) {
                showFinishedNotification(
                    ctx = context,
                    nm = nm,
                    channelId = channelId,
                    notificationId = notificationId,
                    workflowName = workflowName,
                    statusText = statusText,
                    isSuccess = isSuccess,
                    isQueued = isQueued,
                    isWorkflowComplete = isWorkflowComplete,
                    deferFailureNotification = deferFailureNotif,
                    pendingOpenIntent = pendingOpenIntent,
                )
            } else {
                showOngoingNotification(
                    context,
                    nm,
                    channelId,
                    notificationId,
                    workflowName,
                    statusText,
                    workflowId,
                    executionId,
                    pendingOpenIntent,
                    nextRetryAtMs,
                    subText,
                )
            }
        } catch (_: SecurityException) {
        }
    }

    private fun ensureNotificationChannel(nm: NotificationManager, channelId: String) {
        val channel = NotificationChannel(
            channelId,
            "Workflow Updates",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows live progress, retry timers, and alerts for your workflows"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    @Suppress("LongParameterList")
    private fun showFinishedNotification(
        ctx: Context,
        nm: NotificationManager,
        channelId: String,
        notificationId: Int,
        workflowName: String,
        statusText: String,
        isSuccess: Boolean,
        isQueued: Boolean,
        isWorkflowComplete: Boolean,
        deferFailureNotification: Boolean,
        pendingOpenIntent: PendingIntent,
    ) {
        cancelCountdownClearJob(notificationId)
        val isCancelled = statusText.contains("Cancelled", ignoreCase = true)
        val isFailureOutcome = !isSuccess && !isCancelled && !isQueued
        if (!isFailureOutcome || deferFailureNotification || !isWorkflowComplete) {
            nm.cancel(notificationId)
            return
        }

        val content = WorkflowNotificationFormatter.formatTerminalFailureMessage(statusText)

        val notification = NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(getNotificationIcon())
            .setContentTitle(workflowName)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingOpenIntent)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, false)
            .clearActions()
            .setTimeoutAfter(5_000L)
            .build()

        nm.notify(notificationId, notification)
    }

    @Suppress("LongParameterList")
    private fun showOngoingNotification(
        ctx: Context,
        nm: NotificationManager,
        channelId: String,
        notificationId: Int,
        workflowName: String,
        statusText: String,
        workflowId: String,
        executionId: String,
        pendingOpenIntent: PendingIntent,
        nextRetryAtMs: Long? = null,
        subText: String? = null,
    ) {
        cancelCountdownClearJob(notificationId)
        val cancelIntent = Intent().apply {
            setClassName(ctx, "dev.zophop.receiver.WorkflowCancelReceiver")
            action = "dev.zophop.ACTION_CANCEL_WORKFLOW"
            putExtra("workflow_id", workflowId)
            if (executionId.isNotBlank()) {
                putExtra("execution_id", executionId)
            }
            putExtra("notification_id", notificationId)
        }
        val pendingCancelIntent = PendingIntent.getBroadcast(
            ctx,
            notificationId,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val rawCleanContent =
            ExecutionLogFormatter.redactSecrets(statusText).lineSequence().firstOrNull()?.trim() ?: "Running..."
        val nowMs = System.currentTimeMillis()
        val remainingMs = if (nextRetryAtMs != null) nextRetryAtMs - nowMs else 0L
        val cleanContent =
            if (nextRetryAtMs != null && remainingMs <= 1_000L) {
                "Checking conditions soon..."
            } else {
                rawCleanContent
            }
        val builder =
            buildOngoingNotificationBuilder(
                ctx = ctx,
                channelId = channelId,
                workflowName = workflowName,
                cleanContent = cleanContent,
                pendingOpenIntent = pendingOpenIntent,
                pendingCancelIntent = pendingCancelIntent,
                subText = subText,
            )

        if (nextRetryAtMs != null && remainingMs > 1_000L) {
            builder
                .setWhen(nextRetryAtMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setTimeoutAfter(remainingMs)
            val clearToken = Any()
            val clearDelayMs = (remainingMs - 400L).coerceAtLeast(0L)
            val clearJob =
                countdownScope.launch {
                    delay(clearDelayMs.milliseconds)
                    val isStillCurrent = countdownClearJobs[notificationId]?.first === clearToken
                    if (isActive && isStillCurrent) {
                        countdownClearJobs.remove(notificationId)
                        val settledBuilder =
                            buildOngoingNotificationBuilder(
                                ctx = ctx,
                                channelId = channelId,
                                workflowName = workflowName,
                                cleanContent = "Checking conditions soon...",
                                pendingOpenIntent = pendingOpenIntent,
                                pendingCancelIntent = pendingCancelIntent,
                                subText = subText,
                            )
                        try {
                            nm.notify(notificationId, settledBuilder.build())
                        } catch (_: SecurityException) {
                        }
                    }
                }
            countdownClearJobs[notificationId] = clearToken to clearJob
        }

        nm.notify(notificationId, builder.build())
    }

    @Suppress("LongParameterList")
    private fun buildOngoingNotificationBuilder(
        ctx: Context,
        channelId: String,
        workflowName: String,
        cleanContent: String,
        pendingOpenIntent: PendingIntent,
        pendingCancelIntent: PendingIntent,
        subText: String? = null,
    ): NotificationCompat.Builder {
        val builder = NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(getNotificationIcon())
            .setContentTitle(workflowName)
            .setContentText(cleanContent)
            .setStyle(NotificationCompat.BigTextStyle().bigText(cleanContent))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingOpenIntent)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", pendingCancelIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(false)
            .setChronometerCountDown(false)
            .setShowWhen(false)

        if (!subText.isNullOrBlank()) {
            builder.setSubText(subText)
        }
        return builder
    }

    open suspend fun executeWorkflow(
        workflow: Workflow,
        context: ExecutionContext,
        appContext: Context?,
        startNodeId: String? = null,
    ): WorkflowExecutionResult =
        executeWorkflowWithProgress(workflow, context, appContext, startNodeId, onStepUpdate = {})

    open suspend fun executeWorkflowWithProgress(
        workflow: Workflow,
        context: ExecutionContext,
        appContext: Context?,
        startNodeId: String? = null,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
    ): WorkflowExecutionResult = withContext(Dispatchers.IO) {
        val executionId = context.getString("execution_id", "")
        val suppressActiveTracker = context.get("_suppress_active_tracker") as? Boolean == true
        val notifId =
            if (executionId.isNotBlank()) {
                "${workflow.id}:$executionId".hashCode()
            } else {
                workflow.id.hashCode()
            }
        val steps = workflow.nodes.map {
            NodeExecutionStep(nodeId = it.id, nodeName = it.name, nodeType = it.type, state = NodeStepState.PENDING)
        }.toMutableList()

        notifyStepUpdate(workflow, steps.toList(), onStepUpdate, isExecuting = true, suppressTracker = suppressActiveTracker)

        if (!workflow.isEnabled) {
            steps.indices.forEach { steps[it] = steps[it].copy(state = NodeStepState.SKIPPED) }
            val failResult = WorkflowExecutionResult.Failed(
                workflowId = workflow.id,
                nodeId = null,
                reason = "Workflow '${workflow.name}' is disabled",
                logs = listOf("Workflow is disabled"),
                steps = steps.toList(),
            )
            notifyStepUpdate(workflow, steps.toList(), onStepUpdate, isExecuting = false, result = failResult, suppressTracker = suppressActiveTracker)
            return@withContext failResult
        }

        val logs = mutableListOf<String>()
        try {
            val startLogPrefix = if (!startNodeId.isNullOrBlank()) "Resuming from node '$startNodeId' in " else "Started executing "
            logs.add("${startLogPrefix}workflow '${workflow.name}' (${workflow.id})")
            context.set("workflow_id", workflow.id)
            context.set("workflow_name", workflow.name)
            if (context.get("timestamp") == null) {
                context.set("timestamp", System.currentTimeMillis().toString())
            }
            postProgressNotification(
                appContext,
                context,
                notifId,
                workflow.name,
                WorkflowNotificationFormatter.STARTING_STATUS,
                isFinished = false,
            )

            val triggerNodes = resolveTriggerNodes(workflow, startNodeId)
            if (triggerNodes.isEmpty()) {
                steps.indices.forEach { steps[it] = steps[it].copy(state = NodeStepState.SKIPPED) }
                val failReason = "No trigger or entry nodes found in workflow"
                postProgressNotification(appContext, context, notifId, workflow.name, failReason, isFinished = true, isSuccess = false)
                val failResult = WorkflowExecutionResult.Failed(
                    workflowId = workflow.id,
                    nodeId = null,
                    reason = failReason,
                    logs = logs,
                    steps = steps.toList(),
                )
                notifyStepUpdate(workflow, steps.toList(), onStepUpdate, isExecuting = false, result = failResult, suppressTracker = suppressActiveTracker)
                return@withContext failResult
            }

            val graphState = executeDagBfs(workflow, triggerNodes, context, appContext, notifId, logs, steps, onStepUpdate)
            finalizeWorkflowExecution(workflow, graphState, logs, steps, notifId, appContext, context, onStepUpdate)
        } catch (e: CancellationException) {
            Log.i(TAG, "Workflow execution manually cancelled by user: ${e.message}", e)
            handleCancellation(workflow, logs, steps, notifId, appContext, context, onStepUpdate)
        }
    }

    private data class GraphExecutionState(
        val reachableNodeIds: Set<String> = emptySet(),
        val failureOutcomes: MutableList<WorkflowExecutionResult> = mutableListOf(),
        var ignoredResult: WorkflowExecutionResult.Ignored? = null,
        var executedNonIgnoredBranches: Int = 0,
    )

    private suspend fun executeDagBfs(
        workflow: Workflow,
        triggerNodes: List<WorkflowNode>,
        context: ExecutionContext,
        appContext: Context?,
        notifId: Int,
        logs: MutableList<String>,
        steps: MutableList<NodeExecutionStep>,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
    ): GraphExecutionState {
        val reachableNodeIds = computeReachableNodeIds(workflow, triggerNodes)
        val incomingByTarget =
            workflow.connections
                .filter { it.fromNodeId in reachableNodeIds && it.fromNodeId != it.toNodeId }
                .groupBy { it.toNodeId }

        val visitedNodeIds = mutableSetOf<String>()
        val firedTargetIds = triggerNodes.map { it.id }.toMutableSet()
        val queue = ArrayDeque<WorkflowNode>()
        triggerNodes.filter { it.isEnabled }.forEach { queue.addLast(it) }
        val deferredNodes = linkedMapOf<String, WorkflowNode>()
        val state = GraphExecutionState(reachableNodeIds = reachableNodeIds)

        while (queue.isNotEmpty() || deferredNodes.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            if (queue.isEmpty()) {
                val nextReady = selectNextDeferredJoinNode(deferredNodes, incomingByTarget, steps)
                deferredNodes.remove(nextReady.id)
                if (nextReady.id in firedTargetIds) {
                    queue.addLast(nextReady)
                } else {
                    visitedNodeIds.add(nextReady.id)
                }
            } else {
                val currentNode = queue.removeFirst()
                val canExecuteNow = currentNode.id !in visitedNodeIds
                val activePredecessors = incomingByTarget[currentNode.id].orEmpty().map { it.fromNodeId }.distinct()
                val hasPendingPredecessor =
                    canExecuteNow &&
                        activePredecessors.size > 1 &&
                        activePredecessors.any { predId ->
                            val stepState = steps.firstOrNull { it.nodeId == predId }?.state
                            predId !in visitedNodeIds && (stepState == NodeStepState.PENDING || stepState == NodeStepState.EXECUTING)
                        }
                if (hasPendingPredecessor && queue.isNotEmpty()) {
                    deferredNodes[currentNode.id] = currentNode
                } else if (canExecuteNow) {
                    visitedNodeIds.add(currentNode.id)
                    val nodeOutcome =
                        processNode(
                            currentNode = currentNode,
                            workflow = workflow,
                            context = context,
                            appContext = appContext,
                            notifId = notifId,
                            logs = logs,
                            steps = steps,
                            onStepUpdate = onStepUpdate,
                            queue = queue,
                            firedTargetIds = firedTargetIds,
                        )
                    recordNodeOutcome(nodeOutcome, state)
                }
            }
        }
        return state
    }

    private fun selectNextDeferredJoinNode(
        deferredNodes: LinkedHashMap<String, WorkflowNode>,
        incomingByTarget: Map<String, List<dev.zophop.domain.model.WorkflowConnection>>,
        steps: List<NodeExecutionStep>,
    ): WorkflowNode {
        val settledNode =
            deferredNodes.values.firstOrNull { candidate ->
                val preds = incomingByTarget[candidate.id].orEmpty().map { it.fromNodeId }.distinct()
                preds.all { predId ->
                    val s = steps.firstOrNull { it.nodeId == predId }?.state
                    s != NodeStepState.PENDING && s != NodeStepState.EXECUTING
                }
            }
        return settledNode ?: deferredNodes.values.first()
    }

    private fun recordNodeOutcome(
        nodeOutcome: WorkflowExecutionResult?,
        state: GraphExecutionState,
    ) {
        when (nodeOutcome) {
            null -> state.executedNonIgnoredBranches++
            is WorkflowExecutionResult.Ignored -> {
                if (state.ignoredResult == null) {
                    state.ignoredResult = nodeOutcome
                }
            }
            is WorkflowExecutionResult.PreconditionFailed,
            is WorkflowExecutionResult.Failed -> {
                state.failureOutcomes.add(nodeOutcome)
            }
            else -> {}
        }
    }

    private fun computeReachableNodeIds(
        workflow: Workflow,
        triggerNodes: List<WorkflowNode>,
    ): Set<String> {
        val visited = mutableSetOf<String>()
        val bfs = ArrayDeque<String>()
        triggerNodes.forEach {
            if (visited.add(it.id)) bfs.addLast(it.id)
        }
        while (bfs.isNotEmpty()) {
            val id = bfs.removeFirst()
            for (conn in workflow.connections) {
                if (conn.fromNodeId == id && visited.add(conn.toNodeId)) {
                    bfs.addLast(conn.toNodeId)
                }
            }
        }
        return visited
    }

    private fun finalizeWorkflowExecution(
        workflow: Workflow,
        state: GraphExecutionState,
        logs: MutableList<String>,
        steps: MutableList<NodeExecutionStep>,
        notifId: Int,
        appContext: Context?,
        context: ExecutionContext,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
    ): WorkflowExecutionResult {
        val suppressTracker = context.get("_suppress_active_tracker") as? Boolean == true
        val precFailures = state.failureOutcomes.filterIsInstance<WorkflowExecutionResult.PreconditionFailed>()
        val nodeFailures = state.failureOutcomes.filterIsInstance<WorkflowExecutionResult.Failed>()

        val result: WorkflowExecutionResult =
            when {
                precFailures.isNotEmpty() -> {
                    val primary = precFailures.firstOrNull { it.shouldQueue && !it.isQueueTimeout } ?: precFailures.first()
                    markPendingStepsSkipped(steps, "Skipped due to upstream failure", state.reachableNodeIds)
                    val isActiveQueue = primary.shouldQueue && !primary.isQueueTimeout
                    val isComplete = isReachableWorkflowComplete(steps, state.reachableNodeIds)
                    postProgressNotification(
                        context = appContext,
                        execContext = context,
                        notificationId = notifId,
                        workflowName = workflow.name,
                        statusText = primary.reason,
                        isFinished = true,
                        isSuccess = false,
                        isQueued = isActiveQueue,
                        isWorkflowComplete = isComplete,
                    )
                    primary.copy(logs = logs, steps = steps.toList())
                }
                nodeFailures.isNotEmpty() -> {
                    val primary = nodeFailures.first()
                    markPendingStepsSkipped(steps, "Skipped due to upstream failure", state.reachableNodeIds)
                    val isComplete = isReachableWorkflowComplete(steps, state.reachableNodeIds)
                    postProgressNotification(
                        context = appContext,
                        execContext = context,
                        notificationId = notifId,
                        workflowName = workflow.name,
                        statusText = primary.reason,
                        isFinished = true,
                        isSuccess = false,
                        isWorkflowComplete = isComplete,
                    )
                    primary.copy(logs = logs, steps = steps.toList())
                }
                state.executedNonIgnoredBranches == 0 && state.ignoredResult != null -> {
                    markPendingStepsSkipped(steps, "Skipped due to filtered-out trigger", state.reachableNodeIds)
                    cancelCountdownClearJob(notifId)
                    appContext?.let { ctx ->
                        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        nm?.cancel(notifId)
                    }
                    state.ignoredResult!!.copy(steps = steps.toList())
                }
                else -> {
                    markPendingStepsSkipped(steps, "Skipped (branch not taken)", state.reachableNodeIds)
                    logs.add("Completed workflow '${workflow.name}' successfully.")
                    postProgressNotification(
                        appContext,
                        context,
                        notifId,
                        workflow.name,
                        "Workflow completed successfully",
                        isFinished = true,
                        isSuccess = true,
                    )
                    WorkflowExecutionResult.Success(workflowId = workflow.id, logs = logs, steps = steps.toList())
                }
            }
        notifyStepUpdate(workflow, steps.toList(), onStepUpdate, isExecuting = false, result = result, suppressTracker = suppressTracker)
        return result
    }

    private fun resolveTriggerNodes(workflow: Workflow, startNodeId: String?): List<WorkflowNode> {
        val startNodes = if (!startNodeId.isNullOrBlank()) workflow.nodes.filter { it.id == startNodeId } else emptyList()
        val triggerNodes = workflow.nodes.filter { it.type.contains("TRIGGER", ignoreCase = true) }
        return when {
            startNodes.isNotEmpty() -> startNodes
            triggerNodes.isNotEmpty() -> triggerNodes
            else -> workflow.nodes.filter { node ->
                workflow.connections.none { conn -> conn.toNodeId == node.id }
            }.ifEmpty { workflow.nodes.take(1) }
        }
    }

    private suspend fun processNode(
        currentNode: WorkflowNode,
        workflow: Workflow,
        context: ExecutionContext,
        appContext: Context?,
        notifId: Int,
        logs: MutableList<String>,
        steps: MutableList<NodeExecutionStep>,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
        queue: ArrayDeque<WorkflowNode>,
        firedTargetIds: MutableSet<String>,
    ): WorkflowExecutionResult? {
        val suppressTracker = context.get("_suppress_active_tracker") as? Boolean == true
        val nodeStartTime = System.currentTimeMillis()
        updateStep(
            workflow = workflow,
            steps = steps,
            nodeId = currentNode.id,
            newState = NodeStepState.EXECUTING,
            message = "Executing node...",
            executedAt = nodeStartTime,
            onStepUpdate = onStepUpdate,
            suppressTracker = suppressTracker,
        )
        postProgressNotification(
            appContext,
            context,
            notifId,
            workflow.name,
            WorkflowNotificationFormatter.formatStepExecutingStatus(currentNode.name),
            isFinished = false,
        )

        if (!currentNode.isEnabled) {
            val duration = (System.currentTimeMillis() - nodeStartTime).coerceAtLeast(0L)
            logs.add("Node '${currentNode.name}' is disabled, skipping.")
            updateStep(
                workflow = workflow,
                steps = steps,
                nodeId = currentNode.id,
                newState = NodeStepState.SKIPPED,
                message = "Node disabled",
                durationMs = duration,
                onStepUpdate = onStepUpdate,
                suppressTracker = suppressTracker,
            )
            if (!currentNode.type.contains("CONDITION", ignoreCase = true)) {
                enqueueOutgoingNodes(workflow, currentNode.id, "main", queue, firedTargetIds)
            }
            return null
        }

        val precOutcome = evaluateNodePreconditions(
            currentNode = currentNode,
            workflow = workflow,
            context = context,
            appContext = appContext,
            notifId = notifId,
            logs = logs,
            steps = steps,
            nodeStartTime = nodeStartTime,
            onStepUpdate = onStepUpdate,
        )
        return when (precOutcome) {
            is PreconditionEvalOutcome.Halted -> precOutcome.result
            is PreconditionEvalOutcome.Passed -> {
                currentCoroutineContext().ensureActive()
                executeNodeLogic(
                    currentNode = currentNode,
                    workflow = workflow,
                    context = context,
                    appContext = appContext,
                    logs = logs,
                    steps = steps,
                    nodeStartTime = nodeStartTime,
                    preconditionNote = precOutcome.summarySection,
                    onStepUpdate = onStepUpdate,
                    queue = queue,
                    firedTargetIds = firedTargetIds,
                )
            }
        }
    }

    private sealed interface PreconditionEvalOutcome {
        data class Passed(
            val summarySection: String? = null,
        ) : PreconditionEvalOutcome

        data class Halted(
            val result: WorkflowExecutionResult,
        ) : PreconditionEvalOutcome
    }

    private suspend fun evaluateNodePreconditions(
        currentNode: WorkflowNode,
        workflow: Workflow,
        context: ExecutionContext,
        appContext: Context?,
        notifId: Int,
        logs: MutableList<String>,
        steps: MutableList<NodeExecutionStep>,
        nodeStartTime: Long,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
    ): PreconditionEvalOutcome {
        val suppressTracker = context.get("_suppress_active_tracker") as? Boolean == true
        var inQueueWait = false
        val passedDeadlineMs = context.get("_queue_deadline_ms") as? Long
        val inferredDeadlineMs =
            passedDeadlineMs
                ?: currentNode.preconditions
                    .filter { it.isEnabled && it.onFailureAction.contains("QUEUE", ignoreCase = true) }
                    .maxOfOrNull { it.queueTimeoutMinutes.coerceAtLeast(1) }
                    ?.let { nodeStartTime + it * 60_000L }
        var lastNotifiedTimerKey: Pair<String, Long?>? = null
        var lastNextRetryAtMs: Long? = null
        val stepUpdateCallback: (List<NodeExecutionStep>) -> Unit = { chainSteps ->
            val activeStep = chainSteps.lastOrNull()
            when {
                activeStep?.nodeId?.startsWith("queue_waiting") == true || activeStep?.isQueueWaiting == true -> {
                    inQueueWait = true
                }
                activeStep?.nodeId?.startsWith("queue_resolved") == true ||
                    activeStep?.nodeId?.startsWith("queue_timeout_") == true -> {
                    inQueueWait = false
                }
            }
            val isWaitingInQueue = inQueueWait
            lastNextRetryAtMs = activeStep?.nextRetryAtMs ?: lastNextRetryAtMs?.takeIf { isWaitingInQueue && it > System.currentTimeMillis() }
            val stepDesc = activeStep?.let { " [${it.nodeName}: ${it.logMessage}]" } ?: ""
            updateStep(
                workflow = workflow,
                steps = steps,
                nodeId = currentNode.id,
                newState = NodeStepState.EXECUTING,
                message = "Evaluating preconditions$stepDesc",
                isQueueWaiting = isWaitingInQueue,
                queueDeadlineMs = if (isWaitingInQueue) inferredDeadlineMs else null,
                nextRetryAtMs = activeStep?.nextRetryAtMs,
                onStepUpdate = onStepUpdate,
                suppressTracker = suppressTracker,
            )

            if (activeStep != null) {
                val retrySubText = WorkflowNotificationFormatter.extractRetrySubText(activeStep.nodeId, activeStep.nodeName)
                val timerKey = activeStep.nodeId to activeStep.nextRetryAtMs
                val shouldSkipDuplicateTimerTick =
                    activeStep.nextRetryAtMs != null && timerKey == lastNotifiedTimerKey
                if (!shouldSkipDuplicateTimerTick) {
                    lastNotifiedTimerKey = timerKey
                    postProgressNotification(
                        appContext,
                        context,
                        notifId,
                        workflow.name,
                        formatPreconditionNotificationStatus(activeStep, currentNode.name),
                        isFinished = false,
                        nextRetryAtMs = activeStep.nextRetryAtMs,
                        subText = retrySubText,
                    )
                }
            }
        }
        val singleAttemptQueueProbe = context.get("_single_attempt_queue_probe") as? Boolean == true
        val precResult =
            if (passedDeadlineMs != null || singleAttemptQueueProbe) {
                preconditionEvaluator.evaluateAllWithDeadline(
                    preconditions = currentNode.preconditions,
                    queueDeadlineMs = passedDeadlineMs,
                    onStepUpdate = stepUpdateCallback,
                    singleAttemptQueueProbe = singleAttemptQueueProbe,
                )
            } else {
                preconditionEvaluator.evaluateAll(currentNode.preconditions, stepUpdateCallback)
            }

        if (precResult is PreconditionResult.Failed) {
            return handlePreconditionFailure(
                currentNode = currentNode,
                workflow = workflow,
                logs = logs,
                steps = steps,
                nodeStartTime = nodeStartTime,
                precResult = precResult,
                inferredDeadlineMs = inferredDeadlineMs,
                lastNextRetryAtMs = lastNextRetryAtMs,
                onStepUpdate = onStepUpdate,
                suppressTracker = suppressTracker,
            )
        }
        val passedSteps = (precResult as? PreconditionResult.Passed)?.steps.orEmpty()
        val passedSummary =
            formatPreconditionTrace(passedSteps)?.let { trace ->
                "--- Preconditions Passed (${passedSteps.size}) ---\n$trace"
            }
        return PreconditionEvalOutcome.Passed(passedSummary)
    }

    @Suppress("LongParameterList")
    private fun handlePreconditionFailure(
        currentNode: WorkflowNode,
        workflow: Workflow,
        logs: MutableList<String>,
        steps: MutableList<NodeExecutionStep>,
        nodeStartTime: Long,
        precResult: PreconditionResult.Failed,
        inferredDeadlineMs: Long?,
        lastNextRetryAtMs: Long?,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
        suppressTracker: Boolean,
    ): PreconditionEvalOutcome.Halted {
        val duration = (System.currentTimeMillis() - nodeStartTime).coerceAtLeast(0L)
        val failReason = ExecutionLogFormatter.redactSecrets(precResult.reason)
        val isActiveQueue = precResult.shouldQueue && !precResult.isQueueTimeout
        val logPrefix = if (isActiveQueue) "⏸️ Precondition Queued" else "⏳ Precondition Failed"
        logs.add("$logPrefix for node '${currentNode.name}': $failReason")
        val summaryLine = if (isActiveQueue) "Precondition queued: $failReason" else "Precondition failed: $failReason"
        val traceBlock = formatPreconditionTrace(precResult.steps)
        val stepMessage =
            if (traceBlock != null) {
                "$summaryLine\n--- Precondition Checks (${precResult.steps.size}) ---\n$traceBlock"
            } else {
                summaryLine
            }
        updateStep(
            workflow = workflow,
            steps = steps,
            nodeId = currentNode.id,
            newState = NodeStepState.FAILED,
            error = failReason,
            message = stepMessage,
            durationMs = duration,
            isQueueWaiting = isActiveQueue,
            queueDeadlineMs = if (isActiveQueue) inferredDeadlineMs else null,
            nextRetryAtMs = if (isActiveQueue) lastNextRetryAtMs else null,
            onStepUpdate = onStepUpdate,
            suppressTracker = suppressTracker,
        )

        val precFailResult = WorkflowExecutionResult.PreconditionFailed(
            workflowId = workflow.id,
            nodeId = currentNode.id,
            nodeName = currentNode.name,
            reason = failReason,
            logs = logs,
            steps = steps.toList(),
            shouldQueue = precResult.shouldQueue,
            isQueueTimeout = precResult.isQueueTimeout,
        )
        return PreconditionEvalOutcome.Halted(precFailResult)
    }

    private fun formatPreconditionTrace(precSteps: List<NodeExecutionStep>): String? {
        if (precSteps.isEmpty()) return null
        return precSteps.joinToString("\n") { s ->
            val firstLine = s.logMessage.lineSequence().firstOrNull()?.trim().orEmpty()
            "• ${s.nodeName} [${s.state}]: ${firstLine.ifBlank { s.errorReason ?: "Checked" }}"
        }
    }

    private fun formatPreconditionNotificationStatus(
        activeStep: NodeExecutionStep,
        nodeName: String,
    ): String =
        WorkflowNotificationFormatter.formatPreconditionStatus(
            stepNodeId = activeStep.nodeId,
            nodeName = nodeName,
            logMessage = activeStep.logMessage,
        )

    private suspend fun executeNodeLogic(
        currentNode: WorkflowNode,
        workflow: Workflow,
        context: ExecutionContext,
        appContext: Context?,
        logs: MutableList<String>,
        steps: MutableList<NodeExecutionStep>,
        nodeStartTime: Long,
        preconditionNote: String?,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
        queue: ArrayDeque<WorkflowNode>,
        firedTargetIds: MutableSet<String>,
    ): WorkflowExecutionResult? {
        val suppressTracker = context.get("_suppress_active_tracker") as? Boolean == true
        val executor = try {
            executorFactory.getExecutor(currentNode.type)
        } catch (e: IllegalArgumentException) {
            val duration = (System.currentTimeMillis() - nodeStartTime).coerceAtLeast(0L)
            logs.add("❌ Node '${currentNode.name}' failed: ${e.message}")
            updateStep(
                workflow = workflow,
                steps = steps,
                nodeId = currentNode.id,
                newState = NodeStepState.FAILED,
                error = e.message,
                message = e.message.orEmpty(),
                durationMs = duration,
                onStepUpdate = onStepUpdate,
                suppressTracker = suppressTracker,
            )
            return WorkflowExecutionResult.Failed(
                workflowId = workflow.id,
                nodeId = currentNode.id,
                reason = e.message ?: "Unknown node type",
                logs = logs,
                steps = steps.toList(),
            )
        }

        val result = executor.execute(currentNode, context, appContext)
        val duration = (System.currentTimeMillis() - nodeStartTime).coerceAtLeast(0L)
        return when (result) {
            is NodeExecutionResult.Ignored -> {
                logs.add("ℹ️ Node '${currentNode.name}' ignored: ${result.reason}")
                updateStep(
                    workflow = workflow,
                    steps = steps,
                    nodeId = currentNode.id,
                    newState = NodeStepState.SKIPPED,
                    message = result.reason,
                    durationMs = duration,
                    outputPort = "ignored",
                    onStepUpdate = onStepUpdate,
                    suppressTracker = suppressTracker,
                )
                WorkflowExecutionResult.Ignored(
                    workflowId = workflow.id,
                    reason = result.reason,
                    steps = steps.toList(),
                )
            }
            is NodeExecutionResult.Failed -> {
                val safeReason = ExecutionLogFormatter.redactSecrets(result.reason)
                logs.add("❌ Node '${currentNode.name}' failed: $safeReason")
                val fullFailLog =
                    if (!preconditionNote.isNullOrBlank()) {
                        "$safeReason\n$preconditionNote"
                    } else {
                        safeReason
                    }
                updateStep(
                    workflow = workflow,
                    steps = steps,
                    nodeId = currentNode.id,
                    newState = NodeStepState.FAILED,
                    error = safeReason,
                    message = fullFailLog,
                    durationMs = duration,
                    outputPort = "failed",
                    onStepUpdate = onStepUpdate,
                    suppressTracker = suppressTracker,
                )
                WorkflowExecutionResult.Failed(
                    workflowId = workflow.id,
                    nodeId = currentNode.id,
                    reason = safeReason,
                    logs = logs,
                    steps = steps.toList(),
                )
            }
            is NodeExecutionResult.Success -> {
                val safeLogMsg = ExecutionLogFormatter.redactSecrets(result.logMessage)
                logs.add("✅ Node '${currentNode.name}': $safeLogMsg")
                val fullSuccessLog =
                    if (!preconditionNote.isNullOrBlank()) {
                        "$safeLogMsg\n$preconditionNote"
                    } else {
                        safeLogMsg
                    }
                updateStep(
                    workflow = workflow,
                    steps = steps,
                    nodeId = currentNode.id,
                    newState = NodeStepState.SUCCESS,
                    message = fullSuccessLog,
                    durationMs = duration,
                    outputPort = result.outputPort,
                    onStepUpdate = onStepUpdate,
                    suppressTracker = suppressTracker,
                )
                enqueueOutgoingNodes(workflow, currentNode.id, result.outputPort, queue, firedTargetIds)
                null
            }
        }
    }

    private fun enqueueOutgoingNodes(
        workflow: Workflow,
        fromNodeId: String,
        outputPort: String,
        queue: ArrayDeque<WorkflowNode>,
        firedTargetIds: MutableSet<String>,
    ) {
        val outgoing = workflow.connections.filter {
            it.fromNodeId == fromNodeId &&
                (it.outputPort == outputPort || (outputPort == "main" && it.outputPort.isBlank()))
        }
        for (conn in outgoing) {
            val nextNode = workflow.nodes.find { it.id == conn.toNodeId }
            if (nextNode != null) {
                firedTargetIds.add(nextNode.id)
                queue.addLast(nextNode)
            }
        }
    }

    private fun isReachableWorkflowComplete(
        steps: List<NodeExecutionStep>,
        reachableNodeIds: Set<String>,
    ): Boolean {
        val relevant =
            if (reachableNodeIds.isNotEmpty()) {
                steps.filter { it.nodeId in reachableNodeIds }
            } else {
                steps
            }
        return relevant.isNotEmpty() &&
            relevant.none {
                it.state == NodeStepState.PENDING ||
                    it.state == NodeStepState.EXECUTING ||
                    it.isQueueWaiting
            }
    }

    private fun markPendingStepsSkipped(
        steps: MutableList<NodeExecutionStep>,
        reason: String,
        reachableNodeIds: Set<String>? = null,
    ) {
        steps.forEachIndexed { i, s ->
            if (s.state == NodeStepState.PENDING && (reachableNodeIds == null || s.nodeId in reachableNodeIds)) {
                steps[i] = steps[i].copy(state = NodeStepState.SKIPPED, logMessage = reason)
            }
        }
    }

    private fun notifyStepUpdate(
        workflow: Workflow,
        steps: List<NodeExecutionStep>,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
        isExecuting: Boolean = true,
        result: WorkflowExecutionResult? = null,
        suppressTracker: Boolean = false,
    ) {
        if (!suppressTracker) {
            ActiveExecutionTracker.updateExecution(
                workflowId = workflow.id,
                workflowName = workflow.name,
                steps = steps,
                isExecuting = isExecuting,
                result = result,
            )
        }
        onStepUpdate(steps)
    }

    @Suppress("LongParameterList")
    private fun updateStep(
        workflow: Workflow,
        steps: MutableList<NodeExecutionStep>,
        nodeId: String,
        newState: NodeStepState,
        message: String = "",
        error: String? = null,
        executedAt: Long? = null,
        durationMs: Long? = null,
        retriedInExecutionId: String? = null,
        isQueueWaiting: Boolean = false,
        queueDeadlineMs: Long? = null,
        outputPort: String? = null,
        nextRetryAtMs: Long? = null,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
        suppressTracker: Boolean = false,
    ) {
        val idx = steps.indexOfFirst { it.nodeId == nodeId }
        if (idx != -1) {
            val existing = steps[idx]
            steps[idx] = existing.copy(
                state = newState,
                logMessage = message,
                errorReason = error ?: existing.errorReason,
                executedAt = executedAt ?: existing.executedAt,
                durationMs = durationMs ?: existing.durationMs,
                retriedInExecutionId = retriedInExecutionId ?: existing.retriedInExecutionId,
                isQueueWaiting = isQueueWaiting,
                queueDeadlineMs = queueDeadlineMs ?: existing.queueDeadlineMs,
                outputPort = outputPort ?: existing.outputPort,
                nextRetryAtMs = if (isQueueWaiting || newState == NodeStepState.EXECUTING) nextRetryAtMs else null,
            )
            notifyStepUpdate(workflow, steps.toList(), onStepUpdate, isExecuting = true, suppressTracker = suppressTracker)
        }
    }

    private fun handleCancellation(
        workflow: Workflow,
        logs: MutableList<String>,
        steps: MutableList<NodeExecutionStep>,
        notifId: Int,
        appContext: Context?,
        context: ExecutionContext,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
    ): WorkflowExecutionResult {
        val suppressTracker = context.get("_suppress_active_tracker") as? Boolean == true
        logs.add("🛑 Workflow execution manually cancelled by user.")
        steps.forEachIndexed { i, s ->
            when (s.state) {
                NodeStepState.EXECUTING -> {
                    val duration = s.executedAt?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) }
                    steps[i] = s.copy(
                        state = NodeStepState.FAILED,
                        logMessage = "Execution manually cancelled by user",
                        errorReason = "Cancelled",
                        durationMs = duration,
                        isQueueWaiting = false,
                    )
                }
                NodeStepState.PENDING -> steps[i] = s.copy(
                    state = NodeStepState.SKIPPED,
                    logMessage = "Skipped due to cancellation",
                )
                else -> {}
            }
        }
        postProgressNotification(
            appContext,
            context,
            notifId,
            workflow.name,
            "Workflow execution manually cancelled",
            isFinished = true,
            isSuccess = false,
        )
        val cancelResult = WorkflowExecutionResult.Cancelled(workflowId = workflow.id, logs = logs, steps = steps.toList())
        notifyStepUpdate(workflow, steps.toList(), onStepUpdate, isExecuting = false, result = cancelResult, suppressTracker = suppressTracker)
        return cancelResult
    }

    companion object {
        fun computeReachableNodeIds(workflow: Workflow, startNodeId: String? = null): Set<String> {
            val startNodes = if (!startNodeId.isNullOrBlank()) workflow.nodes.filter { it.id == startNodeId } else emptyList()
            val triggerNodes = workflow.nodes.filter { it.type.contains("TRIGGER", ignoreCase = true) }
            val entryNodes =
                when {
                    startNodes.isNotEmpty() -> startNodes
                    triggerNodes.isNotEmpty() -> triggerNodes
                    else ->
                        workflow.nodes.filter { node ->
                            workflow.connections.none { conn -> conn.toNodeId == node.id }
                        }.ifEmpty { workflow.nodes.take(1) }
                }
            val visited = mutableSetOf<String>()
            val bfs = ArrayDeque<String>()
            entryNodes.forEach {
                if (visited.add(it.id)) bfs.addLast(it.id)
            }
            while (bfs.isNotEmpty()) {
                val id = bfs.removeFirst()
                for (conn in workflow.connections) {
                    if (conn.fromNodeId == id && visited.add(conn.toNodeId)) {
                        bfs.addLast(conn.toNodeId)
                    }
                }
            }
            return visited
        }
    }
}
