package dev.zophop.worker

import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.WorkflowRepository
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.NodeStepState
import dev.zophop.domain.engine.isWaitingInQueue
import dev.zophop.domain.engine.toJsonString
import dev.zophop.domain.engine.toNodeExecutionSteps
import dev.zophop.plugin.api.ExecutionContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
