package dev.zophop.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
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
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

@AndroidEntryPoint
class SmsReceiver : BroadcastReceiver() {
    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var workflowRepository: WorkflowRepository

    @Inject
    lateinit var workflowEngine: WorkflowEngine

    @Suppress("TooGenericExceptionCaught")
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        Log.i("SmsReceiver", "SMS_RECEIVED broadcast received by SmsReceiver")
        val (sender, fullBody) = extractSmsData(intent) ?: run {
            Log.w("SmsReceiver", "extractSmsData returned null (empty sender or body)")
            return
        }
        Log.i("SmsReceiver", "Processing incoming SMS, body length: ${fullBody.length}")
        val pendingResult = goAsync()
        val exceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                Log.e("SmsReceiver", "Unhandled error in SmsReceiver: ${throwable.message}", throwable)
            }
        CoroutineScope(Dispatchers.IO + SupervisorJob() + exceptionHandler).launch {
            try {
                val settings = settingsRepository.getSettings()
                if (!settings.globalWorkflowsEnabled) {
                    Log.i("SmsReceiver", "Global workflows disabled; ignoring incoming SMS")
                } else {
                    processSmsWorkflows(context, sender, fullBody, settings)
                }
            } catch (e: Exception) {
                Log.e("SmsReceiver", "Error processing SMS workflows: ${e.message}", e)
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private fun extractSmsData(intent: Intent): Pair<String, String>? =
        parseSmsMessages(intent) ?: parseFallbackSmsExtras(intent)

    private fun parseSmsMessages(intent: Intent): Pair<String, String>? {
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return null
        val sender = messages.firstOrNull()?.originatingAddress ?: "Unknown"
        val fullBody = messages.joinToString("") {
            it.displayMessageBody?.ifBlank { it.messageBody } ?: it.messageBody ?: ""
        }
        return if (sender.isNotBlank() && fullBody.isNotBlank()) sender to fullBody else null
    }

    private fun parseFallbackSmsExtras(intent: Intent): Pair<String, String>? {
        val sender = intent.getStringExtra("sender") ?: intent.getStringExtra("address")
        val body = intent.getStringExtra("body") ?: intent.getStringExtra("sms_body") ?: intent.getStringExtra("message")
        return if (!sender.isNullOrBlank() && !body.isNullOrBlank()) sender to body else null
    }

    private suspend fun processSmsWorkflows(
        context: Context,
        sender: String,
        fullBody: String,
        settings: dev.zophop.data.AppSettings,
    ) {
        dev.zophop.domain.engine.plugin.BuiltInPluginRegistry.discoverBundledModules()

        val activeWorkflows = workflowRepository.getActiveWorkflows()
        val smsWorkflows = activeWorkflows.filter { workflow ->
            workflow.nodes.any { it.type.contains("SMS_TRIGGER", ignoreCase = true) }
        }
        Log.i("SmsReceiver", "Found ${smsWorkflows.size} active SMS workflows (out of ${activeWorkflows.size} active workflows)")
        if (smsWorkflows.isEmpty()) return

        val appContext = context.applicationContext ?: context
        val contextStore = PendingExecutionContextStore(appContext)
        val executionHandler =
            CoroutineExceptionHandler { _, throwable ->
                Log.e("SmsReceiver", "Unhandled error executing SMS workflow: ${throwable.message}", throwable)
            }
        val executionScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + executionHandler)

        val showWorkflowNotifications = settings.showWorkflowNotifications
        val maxParallel = settings.maxParallelExecutions.coerceIn(1, 10)
        val maxQueueSize = settings.maxExecutionQueueSize.coerceIn(5, 100)
        val baseContextMap = mapOf(
            "sender" to sender,
            "header" to sender,
            "sms_header" to sender,
            "address" to sender,
            "body" to fullBody,
            "sms_body" to fullBody,
            "message" to fullBody,
            "text" to fullBody,
            "received_at" to System.currentTimeMillis(),
            "show_workflow_notifications" to showWorkflowNotifications,
            "_defer_failure_notification" to true,
        )

        val jobs = mutableListOf<Job>()
        for (workflow in smsWorkflows) {
            if (ExecutionJobRegistry.activeExecutionCount() >= maxParallel + maxQueueSize) {
                Log.w("SmsReceiver", "Dropping SMS trigger for '${workflow.name}': active+queued burst capacity reached")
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
                    scope = executionScope,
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
                            context = appContext,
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
                executionScope.launch(start = CoroutineStart.LAZY) {
                    ExecutionConcurrencyGate.withPermit(
                        maxParallel = { settingsRepository.getSettings().maxParallelExecutions.coerceIn(1, 10) },
                    ) {
                        Log.i("SmsReceiver", "Executing workflow '${workflow.name}' (${workflow.id}) exec=$executionId")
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
                            appContext = appContext,
                            startNodeId = null,
                            onStepUpdate = { steps ->
                                stepLogSync.onStepUpdate(steps)
                            },
                        )

                        if (result is WorkflowExecutionResult.Ignored) {
                            Log.i("SmsReceiver", "Workflow '${workflow.name}' ignored (trigger filter)")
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

                        Log.i("SmsReceiver", "Workflow '${workflow.name}' completed with status: ${logEntity.status}")
                        stepLogSync.finalize(finalLog = logEntity)
                        val savedSteps = logEntity.logs.toNodeExecutionSteps() ?: result.steps
                        handleSmsWorkflowPostExecution(
                            appContext = appContext,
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
        // Release goAsync() well before Android's ~10s BroadcastReceiver ANR window while long QUEUE/RETRY jobs continue running.
        val finishedWithinReceiverWindow =
            withTimeoutOrNull(8_000.milliseconds) {
                jobs.joinAll()
            } != null
        if (!finishedWithinReceiverWindow) {
            WorkflowQueueManager.scheduleWorkManagerRetry(
                context = appContext,
                initialDelayMs = 15_000L,
                replaceExisting = false,
            )
        }
    }

    @Suppress("LongParameterList")
    private suspend fun handleSmsWorkflowPostExecution(
        appContext: Context,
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
                savedSteps.firstNotNullOfOrNull { it.nextRetryAtMs?.takeIf { t -> t > nowMs } }
            val nextRetryAtMs =
                savedRecord?.nextRetryAtMs?.takeIf { it > nowMs }
                    ?: stepNext
                    ?: (nowMs + 10_000L)
            WorkflowQueueManager.postQueuedRetryCountdownNotification(
                context = appContext,
                workflowId = workflow.id,
                executionId = executionId,
                workflowName = workflow.name,
                nextRetryAtMs = nextRetryAtMs,
                attemptNumber = savedRecord?.retryAttemptCount ?: 0,
                reason = logEntity.errorReason,
                showNotifications = showWorkflowNotifications,
            )
            WorkflowQueueManager.scheduleRetryWakeup(
                context = appContext,
                delayMs = nextRetryAtMs - nowMs,
                requiresNetwork = WorkflowQueueManager.requiresNetworkConstraint(workflow),
                replaceExistingWorkManager = true,
            )
        } else {
            val hasPendingQueue =
                workflowRepository.getQueuedWorkflowLogs().any { it.workflowId == workflow.id }
            WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
                context = appContext,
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
