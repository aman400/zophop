package dev.zophop.service

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.data.DefaultWorkflowInitializer
import dev.zophop.data.SettingsRepository
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.WorkflowRepository
import dev.zophop.domain.engine.ExecutionConcurrencyGate
import dev.zophop.domain.engine.ExecutionJobRegistry
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.toJsonString
import dev.zophop.domain.engine.toNodeExecutionSteps
import dev.zophop.domain.model.generateShortWorkflowId
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.worker.ExecutionStepLogSync
import dev.zophop.worker.PendingExecutionContextStore
import dev.zophop.worker.WorkflowQueueManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class ZopHopNotificationListenerService : NotificationListenerService() {
    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var workflowRepository: WorkflowRepository

    @Inject
    lateinit var workflowInitializer: DefaultWorkflowInitializer

    @Inject
    lateinit var workflowEngine: WorkflowEngine

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private data class NotificationData(
        val packageName: String,
        val title: String,
        val text: String,
        val sender: String,
    )

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val data = extractNotificationData(sbn) ?: return
        serviceScope.launch {
            val enabled = settingsRepository.getSettings().globalWorkflowsEnabled
            if (enabled) {
                processNotificationWorkflows(data)
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun extractNotificationData(sbn: StatusBarNotification?): NotificationData? {
        if (sbn == null || (sbn.packageName == packageName)) return null
        val extras = sbn.notification?.extras ?: return null
        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
        val text =
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                ?: extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")

        return if (text.isNullOrBlank()) {
            null
        } else {
            val sender = if (!rawTitle.isNullOrBlank()) rawTitle else sbn.packageName
            NotificationData(sbn.packageName, rawTitle ?: sbn.packageName, text, sender)
        }
    }

    private suspend fun processNotificationWorkflows(data: NotificationData) {
        workflowInitializer.checkAndInitialize()
        dev.zophop.domain.engine.plugin.BuiltInPluginRegistry.discoverBundledModules()

        val activeWorkflows = workflowRepository.getActiveWorkflows()
        val notifWorkflows = activeWorkflows.filter { workflow ->
            workflow.nodes.any { it.type.contains("NOTIFICATION_TRIGGER", ignoreCase = true) }
        }
        if (notifWorkflows.isEmpty()) return

        val appCtx = applicationContext ?: this
        val contextStore = PendingExecutionContextStore(appCtx)

        val settings = settingsRepository.getSettings()
        val showWorkflowNotifications = settings.showWorkflowNotifications
        val maxParallel = settings.maxParallelExecutions.coerceIn(1, 10)
        val maxQueueSize = settings.maxExecutionQueueSize.coerceIn(5, 100)
        val baseContextMap = mapOf(
            "package_name" to data.packageName,
            "title" to data.title,
            "text" to data.text,
            "sender" to data.sender,
            "body" to data.text,
            "received_at" to System.currentTimeMillis(),
            "show_workflow_notifications" to showWorkflowNotifications,
            "_defer_failure_notification" to true,
        )

        val jobs = mutableListOf<Job>()
        for (workflow in notifWorkflows) {
            if (ExecutionJobRegistry.activeExecutionCount() >= maxParallel + maxQueueSize) {
                continue
            }
            val executionId = generateShortWorkflowId()
            val originTimestampMs = System.currentTimeMillis()
            val workflowContext =
                ExecutionContext(baseContextMap).apply {
                    set("execution_id", executionId)
                }
            val stepLogSync =
                ExecutionStepLogSync(
                    executionId = executionId,
                    workflowId = workflow.id,
                    workflowRepository = workflowRepository,
                    scope = serviceScope,
                    originTimestampMs = originTimestampMs,
                    onQueuedWithRetryAt = { nextRetryAtMs ->
                        val nowMs = System.currentTimeMillis()
                        val delayMs =
                            if (nextRetryAtMs != null && nextRetryAtMs > nowMs) {
                                nextRetryAtMs - nowMs
                            } else {
                                10_000L
                            }
                        WorkflowQueueManager.scheduleRetryWakeup(
                            context = appCtx,
                            delayMs = delayMs,
                            requiresNetwork = WorkflowQueueManager.requiresNetworkConstraint(workflow),
                            replaceExistingWorkManager = true,
                        )
                    },
                    contextStore = contextStore,
                    executionContext = workflowContext,
                    maxQueueSize = maxQueueSize,
                )
            val job =
                serviceScope.launch(start = CoroutineStart.LAZY) {
                    ExecutionConcurrencyGate.withPermit(
                        maxParallel = { settingsRepository.getSettings().maxParallelExecutions.coerceIn(1, 10) },
                    ) {
                        val initialQueueDeadlineMs = WorkflowQueueManager.resolveInitialQueueDeadlineMs(workflow)
                        if (initialQueueDeadlineMs != null) {
                            workflowContext.set("_queue_deadline_ms", initialQueueDeadlineMs)
                        }
                        contextStore.saveContext(
                            executionId = executionId,
                            workflowId = workflow.id,
                            context = workflowContext,
                            queueDeadlineMs = initialQueueDeadlineMs,
                        )
                        val initialLog = WorkflowExecutionLogEntity(
                            id = executionId,
                            workflowId = workflow.id,
                            status = "RUNNING",
                            timestamp = originTimestampMs,
                            messageId = null,
                            logs = emptyList<NodeExecutionStep>().toJsonString(),
                            errorReason = null,
                        )
                        workflowRepository.saveExecutionLog(initialLog)

                        val result = workflowEngine.executeWorkflowWithProgress(
                            workflow = workflow,
                            context = workflowContext,
                            appContext = applicationContext,
                            startNodeId = null,
                            onStepUpdate = { steps ->
                                stepLogSync.onStepUpdate(steps)
                            },
                        )

                        if (result is WorkflowExecutionResult.Ignored) {
                            stepLogSync.finalize(finalLog = null, deleteOnIgnored = true)
                            return@withPermit
                        }

                        val logEntity =
                            WorkflowQueueManager.resolvePostTriggerExecutionLog(
                                workflow = workflow,
                                executionId = executionId,
                                originTimestampMs = originTimestampMs,
                                initialLog = initialLog,
                                result = result,
                                workflowRepository = workflowRepository,
                                contextStore = contextStore,
                                maxQueueSize = maxQueueSize,
                            )

                        stepLogSync.finalize(finalLog = logEntity)
                        val savedSteps = logEntity.logs.toNodeExecutionSteps() ?: result.steps
                        handleNotificationWorkflowPostExecution(
                            appCtx = appCtx,
                            workflow = workflow,
                            executionId = executionId,
                            logEntity = logEntity,
                            savedSteps = savedSteps,
                            showWorkflowNotifications = showWorkflowNotifications,
                            contextStore = contextStore,
                        )
                    }
                }
            ExecutionJobRegistry.registerExecutionJob(workflow.id, executionId, job)
            job.start()
            jobs.add(job)
        }
        jobs.joinAll()
    }

    @Suppress("LongParameterList")
    private suspend fun handleNotificationWorkflowPostExecution(
        appCtx: Context,
        workflow: dev.zophop.domain.model.Workflow,
        executionId: String,
        logEntity: WorkflowExecutionLogEntity,
        savedSteps: List<NodeExecutionStep>,
        showWorkflowNotifications: Boolean,
        contextStore: PendingExecutionContextStore,
    ) {
        if (logEntity.status == "QUEUED") {
            val nowMs = System.currentTimeMillis()
            val savedRecord = contextStore.getRecord(executionId)
            val stepNext =
                savedSteps.mapNotNull { it.nextRetryAtMs?.takeIf { t -> t > nowMs } }.firstOrNull()
            val nextRetryAtMs =
                savedRecord?.nextRetryAtMs?.takeIf { it > nowMs }
                    ?: stepNext
                    ?: (nowMs + 10_000L)
            WorkflowQueueManager.postQueuedRetryCountdownNotification(
                context = appCtx,
                workflowId = workflow.id,
                executionId = executionId,
                workflowName = workflow.name,
                nextRetryAtMs = nextRetryAtMs,
                attemptNumber = savedRecord?.retryAttemptCount ?: 0,
                reason = logEntity.errorReason,
                showNotifications = showWorkflowNotifications,
            )
            WorkflowQueueManager.scheduleRetryWakeup(
                context = appCtx,
                delayMs = nextRetryAtMs - nowMs,
                requiresNetwork = WorkflowQueueManager.requiresNetworkConstraint(workflow),
                replaceExistingWorkManager = true,
            )
        } else {
            val hasPendingQueue =
                workflowRepository.getQueuedWorkflowLogs().any { it.workflowId == workflow.id }
            WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
                context = appCtx,
                workflowId = workflow.id,
                executionId = executionId,
                workflowName = workflow.name,
                status = logEntity.status,
                errorReason = logEntity.errorReason,
                steps = savedSteps,
                showNotifications = showWorkflowNotifications,
                reachableNodeIds = WorkflowEngine.computeReachableNodeIds(workflow),
                hasPendingQueue = hasPendingQueue,
            )
        }
    }
}
