package dev.zophop.worker

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.database.SQLException
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.AppDatabase
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.WorkflowRepository
import dev.zophop.domain.engine.ExecutionConcurrencyGate
import dev.zophop.domain.engine.ExecutionJobRegistry
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.NodeStepState
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.WorkflowNotificationFormatter
import dev.zophop.domain.engine.isWaitingInQueue
import dev.zophop.domain.engine.markStepsAsCancelled
import dev.zophop.domain.engine.toJsonString
import dev.zophop.domain.engine.toNodeExecutionSteps
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

private const val TAG = "WorkflowQueueManager"

@Suppress("LongParameterList")
internal class ExecutionStepLogSync(
    private val executionId: String,
    private val workflowId: String,
    private val workflowRepository: WorkflowRepository,
    private val scope: CoroutineScope,
    private val originTimestampMs: Long = System.currentTimeMillis(),
    private val throttleMs: Long = 10_000L,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onQueued: (() -> Unit)? = null,
    private val contextStore: PendingExecutionContextStore? = null,
    private val executionContext: ExecutionContext? = null,
    private val maxQueueSize: Int = Int.MAX_VALUE,
    private val isAlreadyQueued: Boolean = false,
    private val onQueuedWithRetryAt: ((Long?) -> Unit)? = null,
) {
    private val dbMutex = Mutex()

    @Volatile
    private var isCurrentlyQueued = isAlreadyQueued

    @Volatile
    private var lastQueuedPersistAtMs = 0L

    @Volatile
    private var lastDispatchedRetryAtMs = 0L

    @Volatile
    private var isCompleted = false

    fun onStepUpdate(steps: List<NodeExecutionStep>) {
        if (isCompleted) return
        val isWaiting = steps.isWaitingInQueue()
        val hasExecutingStep = steps.any { it.state == NodeStepState.EXECUTING }
        if (isWaiting) {
            val now = System.currentTimeMillis()
            val newlyQueued = !isCurrentlyQueued
            val waitingStep =
                steps.lastOrNull {
                    (it.isQueueWaiting || it.nodeId.startsWith("queue_waiting")) && it.state == NodeStepState.EXECUTING
                }
            val nextRetryAt = waitingStep?.nextRetryAtMs
            val hasNewRetrySchedule =
                nextRetryAt != null && nextRetryAt > now && nextRetryAt != lastDispatchedRetryAtMs
            if (newlyQueued || hasNewRetrySchedule || now - lastQueuedPersistAtMs >= throttleMs) {
                isCurrentlyQueued = true
                lastQueuedPersistAtMs = now
                if (nextRetryAt != null && nextRetryAt > now) {
                    lastDispatchedRetryAtMs = nextRetryAt
                }
                val queuedLog =
                    WorkflowExecutionLogEntity(
                        id = executionId,
                        workflowId = workflowId,
                        status = "QUEUED",
                        timestamp = originTimestampMs,
                        messageId = null,
                        logs = steps.toJsonString(),
                        errorReason = waitingStep?.logMessage ?: "Waiting for preconditions in queue",
                    )
                persistAndDispatchQueuedUpdate(
                    queuedLog = queuedLog,
                    waitingStepDeadlineMs = waitingStep?.queueDeadlineMs,
                    nextRetryAt = nextRetryAt,
                    newlyQueued = newlyQueued,
                    hasNewRetrySchedule = hasNewRetrySchedule,
                )
            }
        } else if (isCurrentlyQueued && hasExecutingStep) {
            isCurrentlyQueued = false
            lastQueuedPersistAtMs = 0L
            val runningLog =
                WorkflowExecutionLogEntity(
                    id = executionId,
                    workflowId = workflowId,
                    status = "RUNNING",
                    timestamp = originTimestampMs,
                    messageId = null,
                    logs = steps.toJsonString(),
                    errorReason = null,
                )
            scope.launch(ioDispatcher) {
                dbMutex.withLock {
                    if (!isCompleted) {
                        workflowRepository.saveExecutionLog(runningLog)
                    }
                }
            }
        }
    }

    private fun persistAndDispatchQueuedUpdate(
        queuedLog: WorkflowExecutionLogEntity,
        waitingStepDeadlineMs: Long?,
        nextRetryAt: Long?,
        newlyQueued: Boolean,
        hasNewRetrySchedule: Boolean,
    ) {
        scope.launch(ioDispatcher) {
            var persisted = false
            dbMutex.withLock {
                if (!isCompleted && canPersistQueuedState()) {
                    workflowRepository.saveExecutionLog(queuedLog)
                    updateContextStoreRetryScheduleIfFuture(waitingStepDeadlineMs, nextRetryAt)
                    persisted = true
                }
            }
            val shouldDispatch = newlyQueued || hasNewRetrySchedule
            if (persisted && !isCompleted && shouldDispatch) {
                if (newlyQueued) {
                    onQueued?.invoke()
                }
                onQueuedWithRetryAt?.invoke(nextRetryAt)
            }
        }
    }

    private fun updateContextStoreRetryScheduleIfFuture(
        waitingStepDeadlineMs: Long?,
        nextRetryAt: Long?,
    ) {
        if (nextRetryAt != null && nextRetryAt > System.currentTimeMillis()) {
            val existingRecord = contextStore?.getRecord(executionId)
            contextStore?.updateRetrySchedule(
                executionId = executionId,
                queueDeadlineMs = waitingStepDeadlineMs ?: existingRecord?.queueDeadlineMs,
                retryAttemptCount = existingRecord?.retryAttemptCount ?: 0,
                nextRetryAtMs = nextRetryAt,
            )
        }
    }

    private suspend fun canPersistQueuedState(): Boolean {
        if (isAlreadyQueued || maxQueueSize == Int.MAX_VALUE) return true
        val currentQueuedCount =
            workflowRepository.getQueuedWorkflowLogs().count { it.id != executionId }
        return currentQueuedCount < maxQueueSize
    }

    suspend fun finalize(
        finalLog: WorkflowExecutionLogEntity?,
        deleteOnIgnored: Boolean = false,
    ) {
        isCompleted = true
        withContext(NonCancellable) {
            dbMutex.withLock {
                persistFinalizedLogLocked(finalLog, deleteOnIgnored)
            }
        }
    }

    private suspend fun persistFinalizedLogLocked(
        finalLog: WorkflowExecutionLogEntity?,
        deleteOnIgnored: Boolean,
    ) {
        if (deleteOnIgnored) {
            workflowRepository.deleteExecutionLogById(executionId)
            contextStore?.remove(executionId)
            return
        }
        if (finalLog == null) return
        workflowRepository.saveExecutionLog(finalLog)
        if (finalLog.status == "SUCCESS") {
            contextStore?.remove(executionId)
        } else if (executionContext != null) {
            contextStore?.saveContextPreservingSchedule(executionId, workflowId, executionContext)
        }
        if (finalLog.status == "QUEUED") {
            onQueued?.invoke()
            val nextRetryAt =
                finalLog.logs
                    .toNodeExecutionSteps()
                    ?.firstOrNull { it.nextRetryAtMs != null }
                    ?.nextRetryAtMs
            onQueuedWithRetryAt?.invoke(nextRetryAt)
        }
    }
}

@Suppress("ktlint:standard:annotation")
@Singleton
class WorkflowQueueManager @Inject constructor(
    @Suppress("unused") private val db: AppDatabase,
    private val workflowRepository: WorkflowRepository,
    private val settingsRepository: SettingsRepository,
    private val workflowEngine: WorkflowEngine,
    @ApplicationContext private val appContext: Context,
) {
    private val resolvedAppContext: Context
        get() = appContext.applicationContext ?: appContext

    private val contextStore: PendingExecutionContextStore by lazy {
        PendingExecutionContextStore(resolvedAppContext)
    }

    suspend fun processQueuedWorkflows(ignoreBackoff: Boolean = false) {
        processQueuedWorkflowsInternal(
            ignoreBackoff = ignoreBackoff,
            awaitCompletion = false,
            fromWorker = false,
            singleAttemptQueueProbe = true,
        )
    }

    suspend fun processQueuedWorkflowsForWorker(): Boolean =
        processQueuedWorkflowsInternal(
            ignoreBackoff = false,
            awaitCompletion = true,
            fromWorker = true,
            singleAttemptQueueProbe = true,
        )

    suspend fun processQueuedWorkflowsForReceiver(): Boolean =
        processQueuedWorkflowsInternal(
            ignoreBackoff = false,
            awaitCompletion = true,
            fromWorker = false,
            singleAttemptQueueProbe = true,
        )

    @Suppress("TooGenericExceptionCaught")
    private suspend fun processQueuedWorkflowsInternal(
        ignoreBackoff: Boolean,
        awaitCompletion: Boolean,
        fromWorker: Boolean,
        singleAttemptQueueProbe: Boolean,
    ): Boolean {
        val jobsToAwait = linkedSetOf<Job>()
        mutex.withLock {
            try {
                reconcileStaleRunningLogs(workflowRepository, contextStore = contextStore)

                val queuedLogs = workflowRepository.getQueuedWorkflowLogs()
                if (queuedLogs.isEmpty()) {
                    cancelAlarmRetry(resolvedAppContext)
                    cleanupRetention(workflowRepository, contextStore)
                    return false
                }

                val settings = runCatching { settingsRepository.getSettings() }.getOrNull()
                val showNotif = settings?.showWorkflowNotifications ?: false
                val maxParallel = (settings?.maxParallelExecutions ?: DEFAULT_MAX_PARALLEL_EXECUTIONS).coerceIn(1, 10)

                val workflowCache = HashMap<String, Workflow?>()
                for (log in queuedLogs) {
                    if (!awaitCompletion && ExecutionJobRegistry.activeExecutionCount() >= maxParallel) {
                        break
                    }
                    val workflow = workflowCache.getOrPut(log.workflowId) { workflowRepository.getWorkflowById(log.workflowId) }
                    if (workflow != null && workflow.isEnabled) {
                        enqueueOrCollectQueuedJob(
                            workflow = workflow,
                            log = log,
                            showNotif = showNotif,
                            ignoreBackoff = ignoreBackoff,
                            fromWorker = fromWorker,
                            singleAttemptQueueProbe = singleAttemptQueueProbe,
                            maxParallel = maxParallel,
                            jobsToAwait = jobsToAwait,
                        )
                    }
                }
            } catch (e: SQLException) {
                Log.e(TAG, "Database error processing queued workflows: ${e.message}", e)
            } catch (e: IOException) {
                Log.e(TAG, "IO error processing queued workflows: ${e.message}", e)
            } catch (e: IllegalStateException) {
                Log.e(TAG, "State error processing queued workflows: ${e.message}", e)
            }
        }

        if (awaitCompletion && jobsToAwait.isNotEmpty()) {
            withTimeoutOrNull(WORKER_AWAIT_TIMEOUT_MS.milliseconds) {
                jobsToAwait.joinAll()
            }
        }

        return reconcileAndScheduleRemainingQueue(jobsToAwait, fromWorker)
    }

    private suspend fun reconcileAndScheduleRemainingQueue(
        jobsToAwait: Set<Job>,
        fromWorker: Boolean,
    ): Boolean {
        var hasPending = false
        try {
            expireTimedOutQueuedLogs(workflowRepository, context = resolvedAppContext, contextStore = contextStore)
            val hasActiveJobs = jobsToAwait.any { it.isActive }
            val remainingQueued = workflowRepository.getQueuedWorkflowLogs()
            if (remainingQueued.isEmpty() && !hasActiveJobs) {
                cancelAlarmRetry(resolvedAppContext)
                cleanupRetention(workflowRepository, contextStore)
            } else if (remainingQueued.isNotEmpty()) {
                scheduleRemainingQueueWakeups(remainingQueued, fromWorker)
            }
            hasPending = remainingQueued.isNotEmpty() || hasActiveJobs
        } catch (e: SQLException) {
            Log.e(TAG, "Database error finalizing queued workflows: ${e.message}", e)
        } catch (e: IOException) {
            Log.e(TAG, "IO error finalizing queued workflows: ${e.message}", e)
        } catch (e: IllegalStateException) {
            Log.e(TAG, "State error finalizing queued workflows: ${e.message}", e)
        }
        return hasPending
    }

    private suspend fun scheduleRemainingQueueWakeups(
        remainingQueued: List<WorkflowExecutionLogEntity>,
        fromWorker: Boolean,
    ) {
        val nowMs = System.currentTimeMillis()
        val stepsByLogId =
            remainingQueued.associate { log ->
                log.id to log.logs.toNodeExecutionSteps()
            }
        val earliestNextRetryAtMs =
            remainingQueued
                .mapNotNull { log ->
                    val savedNext = contextStore.getRecord(log.id)?.nextRetryAtMs?.takeIf { it > nowMs }
                    val stepNext =
                        stepsByLogId[log.id]
                            ?.firstNotNullOfOrNull { it.nextRetryAtMs?.takeIf { t -> t > nowMs } }
                    savedNext ?: stepNext
                }.minOrNull()
                ?: (nowMs + BASE_RETRY_BACKOFF_MS)
        scheduleAlarmRetry(resolvedAppContext, earliestNextRetryAtMs)
        if (!fromWorker) {
            val workflowCache = HashMap<String, Workflow?>()
            val remainingRequiresNetwork =
                remainingQueued.all { log ->
                    val wf = workflowCache.getOrPut(log.workflowId) { workflowRepository.getWorkflowById(log.workflowId) }
                    val steps = stepsByLogId[log.id]
                    val failedNodeId = wf?.let { resolveRetryStartNodeId(it, steps) }
                    wf != null && requiresNetworkConstraint(wf, failedNodeId)
                }
            scheduleWorkManagerRetry(
                context = resolvedAppContext,
                initialDelayMs = (earliestNextRetryAtMs - nowMs).coerceAtLeast(1_000L),
                replaceExisting = false,
                requiresNetwork = remainingRequiresNetwork,
            )
        }
    }

    @Suppress("LongParameterList")
    private fun enqueueOrCollectQueuedJob(
        workflow: Workflow,
        log: WorkflowExecutionLogEntity,
        showNotif: Boolean,
        ignoreBackoff: Boolean,
        fromWorker: Boolean,
        singleAttemptQueueProbe: Boolean,
        maxParallel: Int,
        jobsToAwait: MutableSet<Job>,
    ) {
        val isAlreadyRunning =
            ExecutionJobRegistry.isExecutionOrLegacyWorkflowRunning(log.id, log.workflowId)
        if (isAlreadyRunning) {
            jobsToAwait.addAll(ExecutionJobRegistry.getActiveJobs(log.workflowId, log.id))
            return
        }
        val job =
            retrySingleQueuedWorkflow(
                workflow = workflow,
                log = log,
                engine = workflowEngine,
                workflowRepo = workflowRepository,
                showNotif = showNotif,
                appContext = resolvedAppContext,
                contextStore = contextStore,
                ignoreBackoff = ignoreBackoff,
                fromWorker = fromWorker,
                singleAttemptQueueProbe = singleAttemptQueueProbe,
                maxParallelProvider = {
                    runCatching { settingsRepository.getSettings().maxParallelExecutions }
                        .getOrDefault(maxParallel)
                        .coerceIn(1, 10)
                },
            )
        if (job != null) {
            jobsToAwait.add(job)
        } else if (showNotif) {
            maybePostBackoffCountdownNotification(workflow, log)
        }
    }

    private fun maybePostBackoffCountdownNotification(
        workflow: Workflow,
        log: WorkflowExecutionLogEntity,
    ) {
        val savedRecord = contextStore.getRecord(log.id)
        val nowMs = System.currentTimeMillis()
        val steps = runCatching { log.logs.toNodeExecutionSteps() }.getOrNull()
        val nextRetryAtMs =
            savedRecord?.nextRetryAtMs?.takeIf { it > nowMs }
                ?: steps?.firstNotNullOfOrNull { it.nextRetryAtMs?.takeIf { t -> t > nowMs } }
                ?: 0L
        val timeoutMinutes = resolveEffectiveQueueTimeoutMinutes(workflow, log, steps)
        val deadlineMs = resolveQueueDeadlineMs(log, steps, timeoutMinutes, savedDeadlineMs = savedRecord?.queueDeadlineMs)
        if (nowMs < deadlineMs && nextRetryAtMs > nowMs) {
            postQueuedRetryCountdownNotification(
                context = resolvedAppContext,
                workflowId = workflow.id,
                executionId = log.id,
                workflowName = workflow.name,
                nextRetryAtMs = nextRetryAtMs,
                attemptNumber = savedRecord?.retryAttemptCount ?: 0,
                reason = log.errorReason,
                showNotifications = true,
            )
        }
    }

    companion object {
        const val WORK_NAME = "zophop_workflow_queue_worker"
        private const val DEFAULT_QUEUE_TIMEOUT_MINUTES = 10
        private const val DEFAULT_MAX_PARALLEL_EXECUTIONS = 3
        private const val DEFAULT_TERMINAL_LOG_KEEP_COUNT = 100
        private const val STUCK_JOB_GRACE_MS = 60_000L
        private const val BASE_RETRY_BACKOFF_MS = 10_000L
        private const val MAX_RETRY_BACKOFF_MS = 60_000L
        private const val WORKER_INITIAL_QUEUE_DELAY_MS = 15_000L
        private const val WORKER_AWAIT_TIMEOUT_MS = 45_000L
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
        private val HARDWARE_LOCAL_PRECONDITIONS =
            setOf(
                Precondition.BatteryCheck::class,
                Precondition.GpsCheck::class,
                Precondition.SimCheck::class,
                Precondition.ChainCheck::class,
            )
        private val NETWORK_NODE_TYPES =
            setOf(
                NodeType.HTTP_ACTION,
                NodeType.NTFY_ACTION,
                NodeType.GOTIFY_ACTION,
                NodeType.P2P_MESSAGE_ACTION,
                NodeType.COMPANION_NOTIFICATION_ACTION,
            )
        private val mutex = Mutex()
        private val scopeExceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                if (throwable !is CancellationException) {
                    Log.e(TAG, "Unhandled queue background exception", throwable)
                }
            }
        private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + scopeExceptionHandler)
        private val countdownClearJobs = ConcurrentHashMap<Int, Pair<Any, Job>>()

        private fun cancelCountdownClearJob(notifId: Int) {
            countdownClearJobs.remove(notifId)?.second?.cancel()
        }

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

        internal fun requiresNetworkConstraint(
            workflow: Workflow,
            failedNodeId: String? = null,
        ): Boolean {
            val relevantNodes =
                if (!failedNodeId.isNullOrBlank()) {
                    workflow.nodes.filter { it.id == failedNodeId }.ifEmpty { workflow.nodes }
                } else {
                    workflow.nodes
                }
            val enabledPrecs = relevantNodes.flatMap { it.preconditions }.filter { it.isEnabled }
            if (enabledPrecs.any { it::class in HARDWARE_LOCAL_PRECONDITIONS }) {
                return false
            }
            val hasNetworkPrec =
                enabledPrecs.any {
                    it is Precondition.InternetCheck ||
                        it is Precondition.HealthCheck ||
                        it is Precondition.VpnCheck
                }
            val hasNetworkNode =
                relevantNodes.any { node ->
                    node.type in NETWORK_NODE_TYPES ||
                        node.type.contains("HTTP", ignoreCase = true) ||
                        node.type.contains("WEBHOOK", ignoreCase = true) ||
                        node.type.contains("P2P_MESSAGE_ACTION", ignoreCase = true)
                }
            return hasNetworkPrec || hasNetworkNode
        }

        fun scheduleWorkManagerRetry(
            context: Context,
            initialDelayMs: Long = 0L,
            replaceExisting: Boolean = false,
            requiresNetwork: Boolean = false,
        ) {
            val appCtx = context.applicationContext ?: context
            runCatching {
                val wm = WorkManager.getInstance(appCtx)
                val constraintsBuilder = Constraints.Builder()
                if (requiresNetwork) {
                    constraintsBuilder.setRequiredNetworkType(NetworkType.CONNECTED)
                }
                val builder =
                    OneTimeWorkRequestBuilder<DeliveryWorker>()
                        .setConstraints(constraintsBuilder.build())
                        .setInputData(workDataOf(DeliveryWorker.KEY_QUEUE_MODE to DeliveryWorker.MODE_WORKFLOW_QUEUE))
                        .setBackoffCriteria(
                            BackoffPolicy.EXPONENTIAL,
                            BASE_RETRY_BACKOFF_MS,
                            TimeUnit.MILLISECONDS,
                        )
                if (initialDelayMs > 0L) {
                    builder.setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
                }
                val policy = if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
                wm.enqueueUniqueWork(WORK_NAME, policy, builder.build())
            }
        }

        fun scheduleAlarmRetry(
            context: Context,
            triggerAtMs: Long,
        ) {
            val appCtx = context.applicationContext ?: context
            runCatching {
                val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent =
                    Intent().apply {
                        setClassName(appCtx, "dev.zophop.receiver.QueueRetryReceiver")
                        action = "dev.zophop.ACTION_RETRY_QUEUED_WORKFLOWS"
                    }
                val pi =
                    PendingIntent.getBroadcast(
                        appCtx,
                        ALARM_REQUEST_CODE,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                val safeTriggerAtMs = maxOf(triggerAtMs, System.currentTimeMillis() + 1_000L)
                val canScheduleExact =
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        am.canScheduleExactAlarms()
                if (canScheduleExact) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTriggerAtMs, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTriggerAtMs, pi)
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed to schedule alarm retry: ${e.message}", e)
            }
        }

        fun cancelAlarmRetry(context: Context) {
            val appCtx = context.applicationContext ?: context
            runCatching {
                val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent =
                    Intent().apply {
                        setClassName(appCtx, "dev.zophop.receiver.QueueRetryReceiver")
                        action = "dev.zophop.ACTION_RETRY_QUEUED_WORKFLOWS"
                    }
                val pi =
                    PendingIntent.getBroadcast(
                        appCtx,
                        ALARM_REQUEST_CODE,
                        intent,
                        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                    )
                if (pi != null) {
                    am.cancel(pi)
                    pi.cancel()
                }
            }
        }

        fun scheduleRetryWakeup(
            context: Context,
            delayMs: Long,
            requiresNetwork: Boolean = false,
            replaceExistingWorkManager: Boolean = true,
        ) {
            val safeDelayMs = delayMs.coerceAtLeast(1_000L)
            scheduleAlarmRetry(context, System.currentTimeMillis() + safeDelayMs)
            if (replaceExistingWorkManager) {
                scheduleWorkManagerRetry(
                    context = context,
                    initialDelayMs = safeDelayMs,
                    replaceExisting = true,
                    requiresNetwork = requiresNetwork,
                )
            }
        }

        private const val ALARM_REQUEST_CODE = 48120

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

        internal suspend fun canAdmitToQueue(
            workflowRepository: WorkflowRepository,
            executionId: String,
            maxQueueSize: Int,
        ): Boolean {
            val currentQueuedCount =
                workflowRepository.getQueuedWorkflowLogs().count { it.id != executionId }
            return currentQueuedCount < maxQueueSize.coerceIn(5, 100)
        }

        @Suppress("LongParameterList")
        internal suspend fun resolvePostTriggerExecutionLog(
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
                                    step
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

        private suspend fun cleanupRetention(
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
                    postTerminalFailureNotificationIfNeeded(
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

        private fun notificationIdFor(
            workflowId: String,
            executionId: String,
        ): Int =
            if (executionId.isNotBlank()) {
                "$workflowId:$executionId".hashCode()
            } else {
                workflowId.hashCode()
            }

        private fun ensureExecutionNotificationChannel(nm: NotificationManager): String {
            val channelId = "zophop_execution_channel"
            val channel =
                NotificationChannel(
                    channelId,
                    "Workflow Updates",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Shows live progress, retry timers, and alerts for your workflows"
                    setShowBadge(false)
                }
            nm.createNotificationChannel(channel)
            return channelId
        }

        private fun buildOpenAppPendingIntent(
            context: Context,
            workflowId: String,
            notifId: Int,
        ): PendingIntent {
            val openAppIntent =
                Intent().apply {
                    setClassName(context, "dev.zophop.ui.MainActivity")
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("open_workflow_id", workflowId)
                    putExtra("notification_id", notifId)
                    putExtra("show_active_execution", true)
                }
            return PendingIntent.getActivity(
                context,
                notifId + 1000,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        @Suppress("LongParameterList")
        fun postQueuedRetryCountdownNotification(
            context: Context?,
            workflowId: String,
            executionId: String,
            workflowName: String,
            nextRetryAtMs: Long,
            attemptNumber: Int = 0,
            reason: String? = null,
            showNotifications: Boolean,
        ) {
            val nm = context?.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notifId = notificationIdFor(workflowId, executionId)
            cancelCountdownClearJob(notifId)
            if (!showNotifications) {
                nm.cancel(notifId)
            } else {
                notifyQueuedRetryCountdown(
                    nm = nm,
                    context = context,
                    workflowId = workflowId,
                    executionId = executionId,
                    notifId = notifId,
                    workflowName = workflowName,
                    nextRetryAtMs = nextRetryAtMs,
                    attemptNumber = attemptNumber,
                    reason = reason,
                )
            }
        }

        @Suppress("LongParameterList")
        private fun buildQueuedNotificationBuilder(
            context: Context,
            channelId: String,
            workflowName: String,
            contentText: String,
            pendingOpenIntent: PendingIntent,
            pendingCancelIntent: PendingIntent,
            attemptNumber: Int,
        ): NotificationCompat.Builder {
            val builder =
                NotificationCompat
                    .Builder(context, channelId)
                    .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
                    .setContentTitle(workflowName)
                    .setContentText(contentText)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setContentIntent(pendingOpenIntent)
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", pendingCancelIntent)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(false)
                    .setUsesChronometer(false)
                    .setChronometerCountDown(false)
                    .setShowWhen(false)

            WorkflowNotificationFormatter.formatRetrySubText(attemptNumber)?.let {
                builder.setSubText(it)
            }
            return builder
        }

        @Suppress("LongParameterList")
        private fun notifyQueuedRetryCountdown(
            nm: NotificationManager,
            context: Context,
            workflowId: String,
            executionId: String,
            notifId: Int,
            workflowName: String,
            nextRetryAtMs: Long,
            attemptNumber: Int,
            reason: String?,
        ) {
            cancelCountdownClearJob(notifId)
            val channelId = ensureExecutionNotificationChannel(nm)
            val pendingOpenIntent = buildOpenAppPendingIntent(context, workflowId, notifId)
            val cancelIntent =
                Intent().apply {
                    setClassName(context, "dev.zophop.receiver.WorkflowCancelReceiver")
                    action = "dev.zophop.ACTION_CANCEL_WORKFLOW"
                    putExtra("workflow_id", workflowId)
                    if (executionId.isNotBlank()) {
                        putExtra("execution_id", executionId)
                    }
                    putExtra("notification_id", notifId)
                }
            val pendingCancelIntent =
                PendingIntent.getBroadcast(
                    context,
                    notifId,
                    cancelIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )

            val nowMs = System.currentTimeMillis()
            val remainingMs = nextRetryAtMs - nowMs
            val contentText =
                if (remainingMs > 1_000L) {
                    WorkflowNotificationFormatter.formatQueuedRetryStatus(reason)
                } else {
                    "Trying again soon..."
                }
            val builder =
                buildQueuedNotificationBuilder(
                    context = context,
                    channelId = channelId,
                    workflowName = workflowName,
                    contentText = contentText,
                    pendingOpenIntent = pendingOpenIntent,
                    pendingCancelIntent = pendingCancelIntent,
                    attemptNumber = attemptNumber,
                )

            if (remainingMs > 1_000L) {
                builder
                    .setWhen(nextRetryAtMs)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setTimeoutAfter(remainingMs)
                val clearToken = Any()
                val clearDelayMs = (remainingMs - 400L).coerceAtLeast(0L)
                val clearJob =
                    scope.launch {
                        delay(clearDelayMs.milliseconds)
                        val isStillCurrent = countdownClearJobs[notifId]?.first === clearToken
                        if (isActive && isStillCurrent) {
                            countdownClearJobs.remove(notifId)
                            val settledBuilder =
                                buildQueuedNotificationBuilder(
                                    context = context,
                                    channelId = channelId,
                                    workflowName = workflowName,
                                    contentText = "Trying again soon...",
                                    pendingOpenIntent = pendingOpenIntent,
                                    pendingCancelIntent = pendingCancelIntent,
                                    attemptNumber = attemptNumber,
                                )
                            try {
                                nm.notify(notifId, settledBuilder.build())
                            } catch (_: SecurityException) {
                            }
                        }
                    }
                countdownClearJobs[notifId] = clearToken to clearJob
            }
            try {
                nm.notify(notifId, builder.build())
            } catch (_: SecurityException) {
            }
        }

        private fun postCheckingAgainNotification(
            context: Context?,
            workflowId: String,
            executionId: String,
            workflowName: String,
            attemptNumber: Int = 0,
            showNotifications: Boolean,
        ) {
            if (!showNotifications || context == null) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notifId = notificationIdFor(workflowId, executionId)
            cancelCountdownClearJob(notifId)
            val channelId = ensureExecutionNotificationChannel(nm)
            val pendingOpenIntent = buildOpenAppPendingIntent(context, workflowId, notifId)
            val cancelIntent =
                Intent().apply {
                    setClassName(context, "dev.zophop.receiver.WorkflowCancelReceiver")
                    action = "dev.zophop.ACTION_CANCEL_WORKFLOW"
                    putExtra("workflow_id", workflowId)
                    if (executionId.isNotBlank()) {
                        putExtra("execution_id", executionId)
                    }
                    putExtra("notification_id", notifId)
                }
            val pendingCancelIntent =
                PendingIntent.getBroadcast(
                    context,
                    notifId,
                    cancelIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            val text = WorkflowNotificationFormatter.formatCheckingAgainStatus(workflowName)
            val builder =
                NotificationCompat
                    .Builder(context, channelId)
                    .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
                    .setContentTitle(workflowName)
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setContentIntent(pendingOpenIntent)
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", pendingCancelIntent)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setUsesChronometer(false)
                    .setChronometerCountDown(false)
                    .setShowWhen(false)
            WorkflowNotificationFormatter.formatRetrySubText(attemptNumber)?.let {
                builder.setSubText(it)
            }
            try {
                nm.notify(notifId, builder.build())
            } catch (_: SecurityException) {
            }
        }

        @Suppress("LongParameterList")
        fun postTerminalFailureNotificationIfNeeded(
            context: Context?,
            workflowId: String,
            executionId: String,
            workflowName: String,
            status: String,
            errorReason: String?,
            steps: List<NodeExecutionStep>,
            showNotifications: Boolean,
            reachableNodeIds: Set<String>? = null,
            hasPendingQueue: Boolean = false,
        ) {
            val nm = context?.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notifId = notificationIdFor(workflowId, executionId)
            cancelCountdownClearJob(notifId)

            val isTerminalFailureStatus = status == "FAILED" || status == "PRECONDITION_FAILED"
            val relevantSteps =
                if (reachableNodeIds != null) {
                    steps.filter { it.nodeId in reachableNodeIds }
                } else {
                    steps
                }
            val hasIncompleteOrWaitingSteps =
                relevantSteps.any {
                    it.state == NodeStepState.PENDING ||
                        it.state == NodeStepState.EXECUTING ||
                        it.isQueueWaiting
                }
            val shouldSuppress =
                !showNotifications ||
                    !isTerminalFailureStatus ||
                    hasPendingQueue ||
                    hasIncompleteOrWaitingSteps
            if (shouldSuppress) {
                nm.cancel(notifId)
            } else {
                notifyTerminalFailure(nm, context, workflowId, notifId, workflowName, errorReason)
            }
        }

        private fun notifyTerminalFailure(
            nm: NotificationManager,
            context: Context,
            workflowId: String,
            notifId: Int,
            workflowName: String,
            errorReason: String?,
        ) {
            val channelId = ensureExecutionNotificationChannel(nm)
            val pendingOpenIntent = buildOpenAppPendingIntent(context, workflowId, notifId)
            val content = WorkflowNotificationFormatter.formatTerminalFailureMessage(errorReason)

            try {
                val notification =
                    NotificationCompat
                        .Builder(context, channelId)
                        .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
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
                nm.notify(notifId, notification)
            } catch (_: SecurityException) {
            }
        }

        internal fun resolveQueueOriginTimestampMs(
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

        internal fun resolveEffectiveQueueTimeoutMinutes(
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

        internal fun resolveQueueDeadlineMs(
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
            cancelCountdownClearJob(notificationIdFor(log.workflowId, log.id))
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
                cancelCountdownClearJob(notificationIdFor(log.workflowId, log.id))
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

        internal fun resolveRetryStartNodeId(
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

        internal fun buildQueuedRetryContextMap(
            workflow: Workflow,
            showNotif: Boolean,
        ): Map<String, Any> {
            val triggerNode =
                workflow.nodes.firstOrNull { node ->
                    val manifest =
                        dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
                            .getBuiltInManifestByTypeId(node.type)
                    manifest?.category == dev.zophop.plugin.api.NodeCategory.TRIGGER ||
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

        internal fun mergePriorCompletedSteps(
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

        @Suppress("LongParameterList")
        internal fun retrySingleQueuedWorkflow(
            workflow: Workflow,
            log: WorkflowExecutionLogEntity,
            engine: WorkflowEngine,
            workflowRepo: WorkflowRepository,
            showNotif: Boolean,
            appContext: Context,
            contextStore: PendingExecutionContextStore? = null,
            ignoreBackoff: Boolean = false,
            fromWorker: Boolean = false,
            singleAttemptQueueProbe: Boolean = fromWorker,
            maxParallelProvider: () -> Int = { DEFAULT_MAX_PARALLEL_EXECUTIONS },
        ): Job? {
            val steps = runCatching { log.logs.toNodeExecutionSteps() }.getOrNull()
            val timeoutMinutes = resolveEffectiveQueueTimeoutMinutes(workflow, log, steps)
            val savedRecord = contextStore?.getRecord(log.id)
            val deadlineMs = resolveQueueDeadlineMs(log, steps, timeoutMinutes, savedDeadlineMs = savedRecord?.queueDeadlineMs)
            val now = System.currentTimeMillis()
            val backoffBlocked = !ignoreBackoff && savedRecord != null && now < savedRecord.nextRetryAtMs
            if (now >= deadlineMs || backoffBlocked) return null

            val priorAttempts = savedRecord?.retryAttemptCount ?: 0
            val attemptNumber = priorAttempts + 1
            val failedNodeId = resolveRetryStartNodeId(workflow, steps)
            val fallbackDefaults = buildQueuedRetryContextMap(workflow, showNotif)
            val execContext =
                contextStore?.restoreExecutionContext(log.id, fallbackDefaults)
                    ?: ExecutionContext(fallbackDefaults)
            execContext.set("_queue_deadline_ms", deadlineMs)
            execContext.set("execution_id", log.id)
            execContext.set("_suppress_active_tracker", true)
            execContext.set("_defer_failure_notification", true)
            if (singleAttemptQueueProbe) {
                execContext.set("_single_attempt_queue_probe", true)
            }

            val permit = ExecutionConcurrencyGate.reservePermit(maxParallelProvider())
            val job =
                scope.launch(start = CoroutineStart.LAZY) {
                    ExecutionConcurrencyGate.withReservedPermit(permit, maxParallelProvider) {
                        executeAndHandleQueuedRetry(
                            workflow = workflow,
                            executionId = log.id,
                            originTimestampMs = log.timestamp,
                            failedNodeId = failedNodeId,
                            priorSteps = steps,
                            deadlineMs = deadlineMs,
                            attemptNumber = attemptNumber,
                            execContext = execContext,
                            engine = engine,
                            workflowRepo = workflowRepo,
                            appContext = appContext,
                            contextStore = contextStore,
                            fromWorker = fromWorker,
                        )
                    }
                }
            job.invokeOnCompletion { permit.cancelIfUnused(maxParallelProvider) }
            ExecutionJobRegistry.registerExecutionJob(workflow.id, log.id, job)
            job.start()
            return job
        }

        @Suppress("LongParameterList")
        private suspend fun executeAndHandleQueuedRetry(
            workflow: Workflow,
            executionId: String,
            originTimestampMs: Long,
            failedNodeId: String?,
            priorSteps: List<NodeExecutionStep>?,
            deadlineMs: Long,
            attemptNumber: Int,
            execContext: ExecutionContext,
            engine: WorkflowEngine,
            workflowRepo: WorkflowRepository,
            appContext: Context,
            contextStore: PendingExecutionContextStore?,
            fromWorker: Boolean,
        ) {
            Log.i(TAG, "Retrying queued workflow '${workflow.name}' (${workflow.id}) exec=$executionId, attempt #$attemptNumber")
            val showNotif = execContext.get("show_workflow_notifications") as? Boolean == true
            postCheckingAgainNotification(
                context = appContext,
                workflowId = workflow.id,
                executionId = executionId,
                workflowName = workflow.name,
                attemptNumber = attemptNumber,
                showNotifications = showNotif,
            )
            if (contextStore?.getRecord(executionId) != null) {
                contextStore.updateRetrySchedule(
                    executionId = executionId,
                    queueDeadlineMs = deadlineMs,
                    retryAttemptCount = attemptNumber,
                    nextRetryAtMs = System.currentTimeMillis(),
                )
            } else {
                contextStore?.saveContext(
                    executionId = executionId,
                    workflowId = workflow.id,
                    context = execContext,
                    queueDeadlineMs = deadlineMs,
                    retryAttemptCount = attemptNumber,
                    nextRetryAtMs = System.currentTimeMillis(),
                )
            }
            val seededSteps =
                priorSteps?.map { step ->
                    if (step.nodeId == failedNodeId || step.isQueueWaiting) {
                        step.copy(
                            state = NodeStepState.EXECUTING,
                            isQueueWaiting = true,
                            queueDeadlineMs = step.queueDeadlineMs ?: deadlineMs,
                            nextRetryAtMs = null,
                        )
                    } else {
                        step
                    }
                }.orEmpty()
            val runningLog =
                WorkflowExecutionLogEntity(
                    id = executionId,
                    workflowId = workflow.id,
                    status = "RUNNING",
                    timestamp = originTimestampMs,
                    messageId = null,
                    logs = seededSteps.toJsonString(),
                    errorReason = null,
                )
            workflowRepo.saveExecutionLog(runningLog)

            val stepLogSync =
                ExecutionStepLogSync(
                    executionId = executionId,
                    workflowId = workflow.id,
                    workflowRepository = workflowRepo,
                    scope = scope,
                    originTimestampMs = originTimestampMs,
                    onQueued =
                        if (fromWorker) {
                            null
                        } else {
                            {
                                scheduleWorkManagerRetry(
                                    context = appContext,
                                    initialDelayMs = WORKER_INITIAL_QUEUE_DELAY_MS,
                                    requiresNetwork = requiresNetworkConstraint(workflow, failedNodeId),
                                )
                            }
                        },
                    contextStore = contextStore,
                    executionContext = execContext,
                    isAlreadyQueued = true,
                    onQueuedWithRetryAt = { nextRetryAt ->
                        if (nextRetryAt != null && nextRetryAt > System.currentTimeMillis()) {
                            scheduleRetryWakeup(
                                context = appContext,
                                delayMs = nextRetryAt - System.currentTimeMillis(),
                                requiresNetwork = requiresNetworkConstraint(workflow, failedNodeId),
                                replaceExistingWorkManager = !fromWorker,
                            )
                        }
                    },
                )

            val result =
                engine.executeWorkflowWithProgress(
                    workflow = workflow,
                    context = execContext,
                    appContext = appContext,
                    startNodeId = failedNodeId,
                    onStepUpdate = { updatedSteps ->
                        val mergedLive = mergePriorCompletedSteps(workflow, failedNodeId, priorSteps, updatedSteps)
                        stepLogSync.onStepUpdate(mergedLive)
                    },
                )

            finalizeQueuedRetryResult(
                executionId = executionId,
                originTimestampMs = originTimestampMs,
                workflow = workflow,
                failedNodeId = failedNodeId,
                priorSteps = priorSteps,
                result = result,
                deadlineMs = deadlineMs,
                attemptNumber = attemptNumber,
                execContext = execContext,
                stepLogSync = stepLogSync,
                workflowRepo = workflowRepo,
                appContext = appContext,
                contextStore = contextStore,
                fromWorker = fromWorker,
            )
        }

        @Suppress("LongParameterList")
        private suspend fun finalizeQueuedRetryResult(
            executionId: String,
            originTimestampMs: Long,
            workflow: Workflow,
            failedNodeId: String?,
            priorSteps: List<NodeExecutionStep>?,
            result: WorkflowExecutionResult,
            deadlineMs: Long,
            attemptNumber: Int,
            execContext: ExecutionContext,
            stepLogSync: ExecutionStepLogSync,
            workflowRepo: WorkflowRepository,
            appContext: Context,
            contextStore: PendingExecutionContextStore?,
            fromWorker: Boolean,
        ) {
            if (result is WorkflowExecutionResult.Ignored) {
                stepLogSync.finalize(finalLog = null, deleteOnIgnored = true)
                return
            }

            val mergedSteps = mergePriorCompletedSteps(workflow, failedNodeId, priorSteps, result.steps)
            val postNow = System.currentTimeMillis()
            val latestWorkflow = workflowRepo.getWorkflowById(workflow.id)
            val isStillEnabled = latestWorkflow?.isEnabled != false
            val backoffMs = computeRetryBackoffMs(attemptNumber)
            val boundedNextRetryAtMs = minOf(postNow + backoffMs, deadlineMs)

            val finalLog =
                when (result) {
                    is WorkflowExecutionResult.Success ->
                        WorkflowExecutionLogEntity(
                            id = executionId,
                            workflowId = workflow.id,
                            status = "SUCCESS",
                            timestamp = postNow,
                            messageId = null,
                            logs = mergedSteps.toJsonString(),
                            errorReason = null,
                        )
                    is WorkflowExecutionResult.PreconditionFailed -> {
                        val stayQueued =
                            result.shouldQueue && !result.isQueueTimeout && postNow < deadlineMs && isStillEnabled
                        if (stayQueued) {
                            contextStore?.updateRetrySchedule(executionId, deadlineMs, attemptNumber, boundedNextRetryAtMs)
                        }
                        val stepsForLog =
                            buildPreconditionStepsForFinalLog(
                                stayQueued = stayQueued,
                                mergedSteps = mergedSteps,
                                failedNodeId = failedNodeId,
                                deadlineMs = deadlineMs,
                                boundedNextRetryAtMs = boundedNextRetryAtMs,
                            )
                        WorkflowExecutionLogEntity(
                            id = executionId,
                            workflowId = workflow.id,
                            status = if (stayQueued) "QUEUED" else "PRECONDITION_FAILED",
                            timestamp = if (stayQueued) originTimestampMs else postNow,
                            messageId = null,
                            logs = stepsForLog.toJsonString(),
                            errorReason = result.reason,
                        )
                    }
                    is WorkflowExecutionResult.Failed -> {
                        val isRetryable = isRetryableFailureReason(result.reason)
                        if (isRetryable && postNow < deadlineMs && isStillEnabled) {
                            contextStore?.updateRetrySchedule(executionId, deadlineMs, attemptNumber, boundedNextRetryAtMs)
                            buildRequeuedLogFromFailure(
                                executionId = executionId,
                                workflow = workflow,
                                result = result.copy(steps = mergedSteps),
                                deadlineMs = deadlineMs,
                                attemptNumber = attemptNumber,
                                backoffMs = backoffMs,
                                timestampMs = originTimestampMs,
                                nextRetryAtMs = boundedNextRetryAtMs,
                            )
                        } else {
                            val terminalNote =
                                when {
                                    !isStillEnabled -> "Queued execution stopped: workflow is disabled"
                                    !isRetryable -> "Permanent failure (not retried): ${result.reason}"
                                    else -> "Failed after $attemptNumber retries (queue timeout exceeded): ${result.reason}"
                                }
                            WorkflowExecutionLogEntity(
                                id = executionId,
                                workflowId = workflow.id,
                                status = "FAILED",
                                timestamp = postNow,
                                messageId = null,
                                logs = mergedSteps.toJsonString(),
                                errorReason = terminalNote,
                            )
                        }
                    }
                    is WorkflowExecutionResult.Cancelled ->
                        WorkflowExecutionLogEntity(
                            id = executionId,
                            workflowId = workflow.id,
                            status = "CANCELLED",
                            timestamp = postNow,
                            messageId = null,
                            logs = mergedSteps.toJsonString(),
                            errorReason = "Execution cancelled",
                        )
                }

            stepLogSync.finalize(finalLog = finalLog)
            val showNotif = execContext.get("show_workflow_notifications") as? Boolean == true
            val finalSteps = finalLog.logs.toNodeExecutionSteps() ?: mergedSteps
            if (finalLog.status == "QUEUED") {
                val scheduledDelayMs = (boundedNextRetryAtMs - postNow).coerceAtLeast(1_000L)
                postQueuedRetryCountdownNotification(
                    context = appContext,
                    workflowId = workflow.id,
                    executionId = executionId,
                    workflowName = workflow.name,
                    nextRetryAtMs = boundedNextRetryAtMs,
                    attemptNumber = attemptNumber,
                    reason = finalLog.errorReason,
                    showNotifications = showNotif,
                )
                scheduleRetryWakeup(
                    context = appContext,
                    delayMs = scheduledDelayMs,
                    requiresNetwork = requiresNetworkConstraint(workflow, failedNodeId),
                    replaceExistingWorkManager = !fromWorker,
                )
            } else {
                val allQueued = workflowRepo.getQueuedWorkflowLogs()
                val hasPendingQueue = allQueued.any { it.workflowId == workflow.id }
                if (allQueued.isEmpty() && ExecutionJobRegistry.activeExecutionCount() <= 1) {
                    cancelAlarmRetry(appContext)
                }
                postTerminalFailureNotificationIfNeeded(
                    context = appContext,
                    workflowId = workflow.id,
                    executionId = executionId,
                    workflowName = workflow.name,
                    status = finalLog.status,
                    errorReason = finalLog.errorReason,
                    steps = finalSteps,
                    showNotifications = showNotif,
                    reachableNodeIds = WorkflowEngine.computeReachableNodeIds(workflow),
                    hasPendingQueue = hasPendingQueue,
                )
            }
        }

        private fun buildPreconditionStepsForFinalLog(
            stayQueued: Boolean,
            mergedSteps: List<NodeExecutionStep>,
            failedNodeId: String?,
            deadlineMs: Long,
            boundedNextRetryAtMs: Long,
        ): List<NodeExecutionStep> {
            if (!stayQueued) return mergedSteps
            return mergedSteps.map { step ->
                if (step.isQueueWaiting || step.nodeId == failedNodeId || step.state == NodeStepState.FAILED) {
                    step.copy(
                        isQueueWaiting = true,
                        queueDeadlineMs = step.queueDeadlineMs ?: deadlineMs,
                        nextRetryAtMs = boundedNextRetryAtMs,
                    )
                } else {
                    step.copy(nextRetryAtMs = null)
                }
            }
        }
    }
}
