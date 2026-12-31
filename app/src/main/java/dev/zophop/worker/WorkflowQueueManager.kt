package dev.zophop.worker

import android.content.Context
import android.database.SQLException
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.AppDatabase
import dev.zophop.data.SettingsRepository
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.WorkflowRepository
import dev.zophop.domain.engine.ExecutionConcurrencyGate
import dev.zophop.domain.engine.ExecutionJobRegistry
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.NodeStepState
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.toJsonString
import dev.zophop.domain.engine.toNodeExecutionSteps
import dev.zophop.domain.model.Workflow
import dev.zophop.plugin.api.ExecutionContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

private const val TAG = "WorkflowQueueManager"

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
                    WorkflowQueuePolicy.cleanupRetention(workflowRepository, contextStore)
                    return false
                }

                val settings = runCatching { settingsRepository.getSettings() }.getOrNull()
                val showNotif = settings?.showWorkflowNotifications ?: false
                val maxParallel =
                    (settings?.maxParallelExecutions ?: WorkflowQueuePolicy.DEFAULT_MAX_PARALLEL_EXECUTIONS)
                        .coerceIn(1, 10)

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
                WorkflowQueuePolicy.cleanupRetention(workflowRepository, contextStore)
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
        val stepsByLogId = remainingQueued.associate { log -> log.id to log.logs.toNodeExecutionSteps() }
        val earliestNextRetryAtMs =
            remainingQueued
                .mapNotNull { log ->
                    val savedNext = contextStore.getRecord(log.id)?.nextRetryAtMs?.takeIf { it > nowMs }
                    val stepNext =
                        stepsByLogId[log.id]
                            ?.firstNotNullOfOrNull { it.nextRetryAtMs?.takeIf { t -> t > nowMs } }
                    savedNext ?: stepNext
                }.minOrNull()
                ?: (nowMs + WorkflowQueuePolicy.BASE_RETRY_BACKOFF_MS)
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
        private const val WORKER_AWAIT_TIMEOUT_MS = 45_000L

        private val mutex = Mutex()
        private val scopeExceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                if (throwable !is CancellationException) {
                    Log.e(TAG, "Unhandled queue background exception", throwable)
                }
            }
        private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + scopeExceptionHandler)

        fun computeRetryBackoffMs(attemptNumber: Int): Long =
            WorkflowQueuePolicy.computeRetryBackoffMs(attemptNumber)

        fun isRetryableFailureReason(reason: String): Boolean =
            WorkflowQueuePolicy.isRetryableFailureReason(reason)

        internal fun requiresNetworkConstraint(
            workflow: Workflow,
            failedNodeId: String? = null,
        ): Boolean = WorkflowQueueScheduler.requiresNetworkConstraint(workflow, failedNodeId)

        fun scheduleWorkManagerRetry(
            context: Context,
            initialDelayMs: Long = 0L,
            replaceExisting: Boolean = false,
            requiresNetwork: Boolean = false,
        ) = WorkflowQueueScheduler.scheduleWorkManagerRetry(context, initialDelayMs, replaceExisting, requiresNetwork)

        fun scheduleAlarmRetry(
            context: Context,
            triggerAtMs: Long,
        ) = WorkflowQueueScheduler.scheduleAlarmRetry(context, triggerAtMs)

        fun cancelAlarmRetry(context: Context) = WorkflowQueueScheduler.cancelAlarmRetry(context)

        fun scheduleRetryWakeup(
            context: Context,
            delayMs: Long,
            requiresNetwork: Boolean = false,
            replaceExistingWorkManager: Boolean = true,
        ) = WorkflowQueueScheduler.scheduleRetryWakeup(context, delayMs, requiresNetwork, replaceExistingWorkManager)

        fun hasQueuePolicyForWorkflow(
            workflow: Workflow,
            failedNodeId: String? = null,
        ): Boolean = WorkflowQueuePolicy.hasQueuePolicyForWorkflow(workflow, failedNodeId)

        fun resolveInitialQueueDeadlineMs(
            workflow: Workflow,
            failedNodeId: String? = null,
            nowMs: Long = System.currentTimeMillis(),
        ): Long? = WorkflowQueuePolicy.resolveInitialQueueDeadlineMs(workflow, failedNodeId, nowMs)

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
        ): WorkflowExecutionLogEntity =
            WorkflowQueuePolicy.buildRequeuedLogFromFailure(
                executionId,
                workflow,
                result,
                deadlineMs,
                attemptNumber,
                backoffMs,
                timestampMs,
                nextRetryAtMs,
            )

        internal suspend fun canAdmitToQueue(
            workflowRepository: WorkflowRepository,
            executionId: String,
            maxQueueSize: Int,
        ): Boolean = WorkflowQueuePolicy.canAdmitToQueue(workflowRepository, executionId, maxQueueSize)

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
        ): WorkflowExecutionLogEntity =
            WorkflowQueuePolicy.resolvePostTriggerExecutionLog(
                workflow,
                executionId,
                originTimestampMs,
                initialLog,
                result,
                workflowRepository,
                contextStore,
                maxQueueSize,
            )

        suspend fun reconcileStaleRunningLogs(
            workflowRepository: WorkflowRepository,
            nowMs: Long = System.currentTimeMillis(),
            staleThresholdMs: Long = 2_000L,
            contextStore: PendingExecutionContextStore? = null,
        ) = WorkflowQueuePolicy.reconcileStaleRunningLogs(workflowRepository, nowMs, staleThresholdMs, contextStore)

        suspend fun expireTimedOutQueuedLogs(
            workflowRepository: WorkflowRepository,
            nowMs: Long = System.currentTimeMillis(),
            context: Context? = null,
            contextStore: PendingExecutionContextStore? = null,
        ) = WorkflowQueuePolicy.expireTimedOutQueuedLogs(workflowRepository, nowMs, context, contextStore)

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
        ) = WorkflowQueueNotifications.postQueuedRetryCountdownNotification(
            context = context,
            workflowId = workflowId,
            executionId = executionId,
            workflowName = workflowName,
            nextRetryAtMs = nextRetryAtMs,
            attemptNumber = attemptNumber,
            reason = reason,
            showNotifications = showNotifications,
            scope = scope,
        )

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
        ) = WorkflowQueueNotifications.postTerminalFailureNotificationIfNeeded(
            context = context,
            workflowId = workflowId,
            executionId = executionId,
            workflowName = workflowName,
            status = status,
            errorReason = errorReason,
            steps = steps,
            showNotifications = showNotifications,
            reachableNodeIds = reachableNodeIds,
            hasPendingQueue = hasPendingQueue,
        )

        internal fun resolveQueueOriginTimestampMs(
            log: WorkflowExecutionLogEntity,
            steps: List<NodeExecutionStep>? = log.logs.toNodeExecutionSteps(),
        ): Long = WorkflowQueuePolicy.resolveQueueOriginTimestampMs(log, steps)

        internal fun resolveEffectiveQueueTimeoutMinutes(
            workflow: Workflow?,
            log: WorkflowExecutionLogEntity,
            steps: List<NodeExecutionStep>? = log.logs.toNodeExecutionSteps(),
        ): Int = WorkflowQueuePolicy.resolveEffectiveQueueTimeoutMinutes(workflow, log, steps)

        internal fun resolveQueueDeadlineMs(
            log: WorkflowExecutionLogEntity,
            steps: List<NodeExecutionStep>?,
            timeoutMinutes: Int,
            savedDeadlineMs: Long? = null,
        ): Long = WorkflowQueuePolicy.resolveQueueDeadlineMs(log, steps, timeoutMinutes, savedDeadlineMs)

        suspend fun cancelPendingLogById(
            workflowRepository: WorkflowRepository,
            executionId: String,
            reason: String = "Execution cancelled by user",
        ) = WorkflowQueuePolicy.cancelPendingLogById(workflowRepository, executionId, reason)

        suspend fun cancelPendingLogsForWorkflow(
            workflowRepository: WorkflowRepository,
            workflowId: String?,
            reason: String = "Execution cancelled by user",
        ) = WorkflowQueuePolicy.cancelPendingLogsForWorkflow(workflowRepository, workflowId, reason)

        internal fun resolveRetryStartNodeId(
            workflow: Workflow,
            steps: List<NodeExecutionStep>?,
        ): String? = WorkflowQueuePolicy.resolveRetryStartNodeId(workflow, steps)

        internal fun buildQueuedRetryContextMap(
            workflow: Workflow,
            showNotif: Boolean,
        ): Map<String, Any> = WorkflowQueuePolicy.buildQueuedRetryContextMap(workflow, showNotif)

        internal fun mergePriorCompletedSteps(
            workflow: Workflow,
            startNodeId: String?,
            priorSteps: List<NodeExecutionStep>?,
            retrySteps: List<NodeExecutionStep>,
        ): List<NodeExecutionStep> = WorkflowQueuePolicy.mergePriorCompletedSteps(workflow, startNodeId, priorSteps, retrySteps)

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
            maxParallelProvider: () -> Int = { WorkflowQueuePolicy.DEFAULT_MAX_PARALLEL_EXECUTIONS },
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
            WorkflowQueueNotifications.postCheckingAgainNotification(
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

            val stepLogSync =
                ExecutionStepLogSync(
                    executionId = executionId,
                    workflowId = workflow.id,
                    workflowRepository = workflowRepo,
                    scope = scope,
                    originTimestampMs = originTimestampMs,
                    contextStore = contextStore,
                    executionContext = execContext,
                    isAlreadyQueued = true,
                    onQueuedWithRetryAt = { nextRetryAt ->
                        if (nextRetryAt != null && nextRetryAt > System.currentTimeMillis()) {
                            postQueuedRetryCountdownNotification(
                                context = appContext,
                                workflowId = workflow.id,
                                executionId = executionId,
                                workflowName = workflow.name,
                                nextRetryAtMs = nextRetryAt,
                                attemptNumber = attemptNumber,
                                reason = "Waiting for preconditions in queue",
                                showNotifications = showNotif,
                            )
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
