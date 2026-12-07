package dev.zophop.worker

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import dev.zophop.data.AppDatabase
import dev.zophop.data.AppSettings
import dev.zophop.data.RoomWorkflowRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.domain.engine.ActiveExecutionTracker
import dev.zophop.domain.engine.ExecutionJobRegistry
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.NodeExecutorFactory
import dev.zophop.domain.engine.NodeStepState
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.toJsonString
import dev.zophop.domain.engine.toNodeExecutionSteps
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.receiver.QueueRetryReceiver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE)
class WorkflowQueueRetryIntegrationTest {
    private lateinit var application: Application
    private lateinit var db: AppDatabase
    private lateinit var workflowRepo: RoomWorkflowRepository
    private lateinit var contextStore: PendingExecutionContextStore

    @Before
    fun setUp() {
        ActiveExecutionTracker.clearAll()
        ExecutionJobRegistry.cancelAllJobs()
        application = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(application)
        WorkflowQueueManager.cancelAlarmRetry(application)
        db =
            Room
                .inMemoryDatabaseBuilder(application, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        workflowRepo = RoomWorkflowRepository(db.workflowDao(), db.preconditionDao())
        contextStore = PendingExecutionContextStore(application)
        application
            .getSharedPreferences("zophop_pending_execution_contexts", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @After
    fun tearDown() {
        ActiveExecutionTracker.clearAll()
        ExecutionJobRegistry.cancelAllJobs()
        WorkflowQueueManager.cancelAlarmRetry(application)
        runCatching { WorkManager.getInstance(application).cancelAllWork() }
        application
            .getSharedPreferences("zophop_pending_execution_contexts", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        db.close()
    }

    @Test
    fun pendingExecutionContextStore_encryptsAtRest_restoresMigratesAndPrunes() {
        val execCtx =
            ExecutionContext(
                mapOf(
                    "sender" to "HDFCBK",
                    "body" to "Secret OTP 994411",
                    "show_workflow_notifications" to true,
                    "_queue_deadline_ms" to 1_900_000_000_000L,
                ),
            )

        contextStore.saveContext(
            executionId = "EXEC1111",
            workflowId = "WF1",
            context = execCtx,
            retryAttemptCount = 1,
            nextRetryAtMs = 1_800_000_010_000L,
        )

        val prefs = application.getSharedPreferences("zophop_pending_execution_contexts", Context.MODE_PRIVATE)
        val rawStored = prefs.getString("exec_ctx_EXEC1111", null)
        assertNotNull(rawStored)
        assertFalse("Plaintext OTP must not be stored in SharedPreferences", rawStored!!.contains("994411"))
        assertFalse("Plaintext sender must not be stored in SharedPreferences", rawStored.contains("HDFCBK"))

        val restored = contextStore.restoreExecutionContext("EXEC1111")
        assertEquals("HDFCBK", restored.getString("sender"))
        assertEquals("Secret OTP 994411", restored.getString("body"))
        assertEquals(true, restored.get("show_workflow_notifications"))
        assertEquals(1_900_000_000_000L, restored.get("_queue_deadline_ms"))

        contextStore.copyContext(
            sourceExecutionId = "EXEC1111",
            targetExecutionId = "EXEC2222",
            workflowId = "WF1",
            fallbackContext = restored,
            queueDeadlineMs = 1_900_000_000_000L,
            retryAttemptCount = 2,
            nextRetryAtMs = 1_800_000_020_000L,
        )
        contextStore.remove("EXEC1111")
        assertNull(contextStore.getRecord("EXEC1111"))
        val migrated = contextStore.getRecord("EXEC2222")
        assertNotNull(migrated)
        assertEquals(2, migrated?.retryAttemptCount)
        assertEquals("Secret OTP 994411", migrated?.variables?.get("body"))

        contextStore.remove("EXEC2222")
        assertNull(contextStore.getRecord("EXEC2222"))
    }

    @Test
    fun deliveryWorker_retriesFailedQueuedWorkflowPreservingContextAndCompletesOnNextSuccess() =
        runBlocking {
            val httpCalls = AtomicInteger(0)
            val deliveredBodies = mutableListOf<String>()

            val mockHttpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val request = chain.request()
                        val bodyBuffer = Buffer()
                        request.body?.writeTo(bodyBuffer)
                        val bodyText = bodyBuffer.readUtf8()
                        val callNum = httpCalls.incrementAndGet()
                        val code = if (callNum == 1) 503 else 200
                        if (code == 200) {
                            deliveredBodies.add(bodyText)
                        }
                        Response
                            .Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(code)
                            .message(if (code == 200) "OK" else "Service Unavailable")
                            .body("{}".toResponseBody())
                            .build()
                    }.build()

            val workflow =
                Workflow(
                    id = "WFINT001",
                    name = "SMS Queued Retry Flow",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode(id = "trig_1", name = "SMS Trigger", type = NodeType.SMS_TRIGGER),
                            WorkflowNode(
                                id = "act_1",
                                name = "Webhook Action",
                                type = NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://api.example.com/sms","method":"POST","bodyTemplate":"{sender}:{body}"}""",
                            ),
                        ),
                    connections = listOf(WorkflowConnection("trig_1", "act_1")),
                )
            workflowRepo.saveWorkflow(workflow)

            val deadlineMs = System.currentTimeMillis() + 5 * 60_000L
            val initialExecId = "QUEUE001"
            contextStore.saveContext(
                executionId = initialExecId,
                workflowId = workflow.id,
                context =
                    ExecutionContext(
                        mapOf(
                            "sender" to "ICICIB",
                            "body" to "Real SMS OTP 654321",
                            "_queue_deadline_ms" to deadlineMs,
                        ),
                    ),
                queueDeadlineMs = deadlineMs,
            )
            workflowRepo.saveExecutionLog(
                WorkflowExecutionLogEntity(
                    id = initialExecId,
                    workflowId = workflow.id,
                    status = "QUEUED",
                    timestamp = System.currentTimeMillis() - 10_000L,
                    logs =
                        listOf(
                            NodeExecutionStep("trig_1", "SMS Trigger", NodeType.SMS_TRIGGER, NodeStepState.SUCCESS),
                            NodeExecutionStep(
                                "act_1",
                                "Webhook Action",
                                NodeType.HTTP_ACTION,
                                NodeStepState.FAILED,
                                errorReason = "Initial failure",
                                isQueueWaiting = true,
                                queueDeadlineMs = deadlineMs,
                            ),
                        ).toJsonString(),
                    errorReason = "Initial failure",
                ),
            )

            val settingsRepo =
                object : SettingsRepository {
                    override fun getSettings(): AppSettings = AppSettings(isEnabled = false, showWorkflowNotifications = false)

                    override fun saveSettings(settings: AppSettings) {}

                    override fun setEnabled(enabled: Boolean) {}
                }
            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(application, okHttpClient = mockHttpClient),
                    executorFactory = NodeExecutorFactory(okHttpClient = mockHttpClient),
                )
            val queueManager =
                WorkflowQueueManager(
                    db = db,
                    workflowRepository = workflowRepo,
                    settingsRepository = settingsRepo,
                    workflowEngine = engine,
                    appContext = application,
                )
            val forwardingManager =
                ForwardingManager(
                    messageDao = db.messageDao(),
                    settingsRepository = settingsRepo,
                    delayProvider = {},
                )

            val workerFactory =
                object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters,
                    ): ListenableWorker =
                        DeliveryWorker(
                            appContext = appContext,
                            params = workerParameters,
                            forwardingManager = forwardingManager,
                            workflowQueueManager = queueManager,
                            database = db,
                        )
                }

            val worker1 =
                TestListenableWorkerBuilder<DeliveryWorker>(application)
                    .setWorkerFactory(workerFactory)
                    .build()
            val workerResult1 = worker1.doWork()

            // First retry gets HTTP 503 -> must stay QUEUED in-place (preserving execution ID & original timestamp) and worker must return Result.retry()
            assertEquals(ListenableWorker.Result.retry(), workerResult1)
            assertEquals(1, httpCalls.get())
            val queuedAfterFirstRetry = workflowRepo.getQueuedWorkflowLogs().filter { it.workflowId == workflow.id }
            assertEquals(1, queuedAfterFirstRetry.size)
            val firstRetryLog = queuedAfterFirstRetry.first()
            assertEquals(initialExecId, firstRetryLog.id)
            val firstRetrySteps = firstRetryLog.logs.toNodeExecutionSteps().orEmpty()
            val actionStepAfterFail = firstRetrySteps.first { it.nodeId == "act_1" }
            assertTrue(actionStepAfterFail.isQueueWaiting)
            assertEquals(deadlineMs, actionStepAfterFail.queueDeadlineMs)

            // Context must still be preserved under the same execution ID
            val savedAfterFirstFail = contextStore.getRecord(firstRetryLog.id)
            assertNotNull(savedAfterFirstFail)
            assertEquals("Real SMS OTP 654321", savedAfterFirstFail?.variables?.get("body"))

            // Immediate poll without ignoreBackoff respects backoff window and does not hammer server
            val workerStillWaiting = queueManager.processQueuedWorkflowsForWorker()
            assertTrue(workerStillWaiting)
            assertEquals(1, httpCalls.get())

            // Simulate backoff elapsed -> next flush (or connectivity recovery with ignoreBackoff=true) succeeds!
            contextStore.updateRetrySchedule(
                executionId = firstRetryLog.id,
                queueDeadlineMs = deadlineMs,
                retryAttemptCount = savedAfterFirstFail!!.retryAttemptCount,
                nextRetryAtMs = System.currentTimeMillis() - 1L,
            )
            val worker2 =
                TestListenableWorkerBuilder<DeliveryWorker>(application)
                    .setWorkerFactory(workerFactory)
                    .build()
            val workerResult2 = worker2.doWork()

            assertEquals(ListenableWorker.Result.success(), workerResult2)
            assertEquals(2, httpCalls.get())
            assertEquals(listOf("ICICIB:Real SMS OTP 654321"), deliveredBodies)
            assertTrue(workflowRepo.getQueuedWorkflowLogs().none { it.workflowId == workflow.id })

            // Saved context must be cleaned up after completion!
            assertNull(contextStore.getRecord(firstRetryLog.id))
        }

    @Test
    fun workflowQueueManager_marksFailedAndWipesContextWhenRetryFailsAfterDeadline() =
        runBlocking {
            val mockHttpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        Thread.sleep(1_400L)
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(500)
                            .message("Internal Server Error")
                            .body("{}".toResponseBody())
                            .build()
                    }.build()

            val workflow =
                Workflow(
                    id = "WFEXP001",
                    name = "Expired Retry Flow",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode(id = "trig_1", name = "SMS Trigger", type = NodeType.SMS_TRIGGER),
                            WorkflowNode(
                                id = "act_1",
                                name = "Webhook Action",
                                type = NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://api.example.com/fail","method":"POST"}""",
                            ),
                        ),
                    connections = listOf(WorkflowConnection("trig_1", "act_1")),
                )
            workflowRepo.saveWorkflow(workflow)
            val settingsRepo =
                object : SettingsRepository {
                    override fun getSettings(): AppSettings = AppSettings(isEnabled = false, showWorkflowNotifications = false)

                    override fun saveSettings(settings: AppSettings) {}

                    override fun setEnabled(enabled: Boolean) {}
                }

            // Deadline 1200ms in the future when retry starts; HTTP takes 1400ms (+200ms engine delay) and fails after deadline
            val tightDeadlineMs = System.currentTimeMillis() + 1_200L
            val execId = "EXPQ0001"
            contextStore.saveContext(
                executionId = execId,
                workflowId = workflow.id,
                context = ExecutionContext(mapOf("body" to "Secret OTP 000999")),
                queueDeadlineMs = tightDeadlineMs,
            )
            workflowRepo.saveExecutionLog(
                WorkflowExecutionLogEntity(
                    id = execId,
                    workflowId = workflow.id,
                    status = "QUEUED",
                    timestamp = System.currentTimeMillis() - 600_000L,
                    logs =
                        listOf(
                            NodeExecutionStep("trig_1", "SMS Trigger", NodeType.SMS_TRIGGER, NodeStepState.SUCCESS),
                            NodeExecutionStep(
                                "act_1",
                                "Webhook Action",
                                NodeType.HTTP_ACTION,
                                NodeStepState.FAILED,
                                isQueueWaiting = true,
                                queueDeadlineMs = tightDeadlineMs,
                            ),
                        ).toJsonString(),
                    errorReason = "Old error",
                ),
            )

            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(application, okHttpClient = mockHttpClient),
                    executorFactory = NodeExecutorFactory(okHttpClient = mockHttpClient),
                )
            val queueManager =
                WorkflowQueueManager(
                    db = db,
                    workflowRepository = workflowRepo,
                    settingsRepository = settingsRepo,
                    workflowEngine = engine,
                    appContext = application,
                )

            val hasRemaining = queueManager.processQueuedWorkflowsForWorker()
            assertFalse(hasRemaining)

            val logs = db.workflowDao().getQueuedWorkflowLogs()
            assertTrue(logs.none { it.workflowId == workflow.id })
            val rawLogs = db.workflowDao().getLogsForWorkflowFlow(workflow.id, 10).first()
            val rawFinalLog = rawLogs.firstOrNull()
            assertTrue(dev.zophop.data.DatabaseEncryption.isEncrypted(rawFinalLog?.errorReason.orEmpty()))
            val recentLogs = workflowRepo.getLogsForWorkflowFlow(workflow.id, 10).first()
            val finalLog = recentLogs.firstOrNull()
            assertEquals(execId, finalLog?.id)
            assertEquals("FAILED", finalLog?.status)
            assertTrue(finalLog?.errorReason?.contains("queue timeout exceeded") == true)
            // Failed execution retains encrypted context for manual retry from History until deleted
            val retainedForManualRetry = contextStore.getRecord(execId)
            assertNotNull(retainedForManualRetry)
            assertEquals("Secret OTP 000999", retainedForManualRetry?.variables?.get("body"))
        }

    @Test
    fun workflowQueueManager_drainsMultipleQueuedExecutionsForSameWorkflowFifo_andFailsFastOnPermanent404() =
        runBlocking {
            val deliveredBodies = mutableListOf<String>()
            val mockHttpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val request = chain.request()
                        val bodyBuffer = Buffer()
                        request.body?.writeTo(bodyBuffer)
                        val bodyText = bodyBuffer.readUtf8()
                        val code = if (bodyText.contains("PERMANENT_404")) 404 else 200
                        if (code == 200) {
                            deliveredBodies.add(bodyText)
                        }
                        Response
                            .Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(code)
                            .message(if (code == 200) "OK" else "Not Found")
                            .body("{}".toResponseBody())
                            .build()
                    }.build()

            val workflow =
                Workflow(
                    id = "WFSAME1",
                    name = "Shared Workflow Queue",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode(id = "trig_1", name = "SMS Trigger", type = NodeType.SMS_TRIGGER),
                            WorkflowNode(
                                id = "act_1",
                                name = "Webhook Action",
                                type = NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://api.example.com/sms","method":"POST","bodyTemplate":"{sender}:{body}"}""",
                            ),
                        ),
                    connections = listOf(WorkflowConnection("trig_1", "act_1")),
                )
            workflowRepo.saveWorkflow(workflow)

            val deadlineMs = System.currentTimeMillis() + 5 * 60_000L
            val now = System.currentTimeMillis()
            val exec1 = "SAMEQ001"
            val exec2 = "SAMEQ002"
            val exec3 = "SAMEQ404"

            contextStore.saveContext(exec1, workflow.id, ExecutionContext(mapOf("sender" to "BANK", "body" to "FIRST")), deadlineMs)
            contextStore.saveContext(exec2, workflow.id, ExecutionContext(mapOf("sender" to "BANK", "body" to "SECOND")), deadlineMs)
            contextStore.saveContext(exec3, workflow.id, ExecutionContext(mapOf("sender" to "BANK", "body" to "PERMANENT_404")), deadlineMs)

            val queuedSteps =
                listOf(
                    NodeExecutionStep("trig_1", "SMS Trigger", NodeType.SMS_TRIGGER, NodeStepState.SUCCESS),
                    NodeExecutionStep("act_1", "Webhook Action", NodeType.HTTP_ACTION, NodeStepState.FAILED, isQueueWaiting = true, queueDeadlineMs = deadlineMs),
                ).toJsonString()
            workflowRepo.saveExecutionLog(WorkflowExecutionLogEntity(exec2, workflow.id, "QUEUED", now - 5_000L, logs = queuedSteps))
            workflowRepo.saveExecutionLog(WorkflowExecutionLogEntity(exec1, workflow.id, "QUEUED", now - 10_000L, logs = queuedSteps))
            workflowRepo.saveExecutionLog(WorkflowExecutionLogEntity(exec3, workflow.id, "QUEUED", now - 2_000L, logs = queuedSteps))

            val settingsRepo =
                object : SettingsRepository {
                    override fun getSettings(): AppSettings =
                        AppSettings(isEnabled = false, showWorkflowNotifications = false, maxParallelExecutions = 1)

                    override fun saveSettings(settings: AppSettings) {}

                    override fun setEnabled(enabled: Boolean) {}
                }
            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(application, okHttpClient = mockHttpClient),
                    executorFactory = NodeExecutorFactory(okHttpClient = mockHttpClient),
                )
            val queueManager =
                WorkflowQueueManager(
                    db = db,
                    workflowRepository = workflowRepo,
                    settingsRepository = settingsRepo,
                    workflowEngine = engine,
                    appContext = application,
                )

            val hasRemaining = queueManager.processQueuedWorkflowsForWorker()
            assertFalse("Permanent 404 and succeeded executions must drain queue completely", hasRemaining)
            assertEquals(listOf("BANK:FIRST", "BANK:SECOND"), deliveredBodies)
            assertEquals("SUCCESS", workflowRepo.getExecutionLogById(exec1)?.status)
            assertEquals("SUCCESS", workflowRepo.getExecutionLogById(exec2)?.status)
            val failed404Log = workflowRepo.getExecutionLogById(exec3)
            assertEquals("FAILED", failed404Log?.status)
            assertTrue(failed404Log?.errorReason?.contains("Permanent failure") == true)
        }

    @Test
    fun workflowQueueManager_schedulesAlarmWakeup_andRecoversInterruptedRetryAfterProcessKill() =
        runBlocking {
            val httpCalls = AtomicInteger(0)
            val mockHttpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val callNum = httpCalls.incrementAndGet()
                        val code = if (callNum == 1) 503 else 200
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(code)
                            .message(if (code == 200) "OK" else "Service Unavailable")
                            .body("{}".toResponseBody())
                            .build()
                    }.build()

            val workflow =
                Workflow(
                    id = "WFALARM1",
                    name = "Background Alarm Retry Flow",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode(id = "trig_1", name = "SMS Trigger", type = NodeType.SMS_TRIGGER),
                            WorkflowNode(
                                id = "act_1",
                                name = "Webhook Action",
                                type = NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://api.example.com/sms","method":"POST"}""",
                            ),
                        ),
                    connections = listOf(WorkflowConnection("trig_1", "act_1")),
                )
            workflowRepo.saveWorkflow(workflow)

            val deadlineMs = System.currentTimeMillis() + 5 * 60_000L
            val execId = "ALARMQ01"
            contextStore.saveContext(
                executionId = execId,
                workflowId = workflow.id,
                context = ExecutionContext(mapOf("sender" to "BANK", "body" to "OTP 777888")),
                queueDeadlineMs = deadlineMs,
                retryAttemptCount = 0,
                nextRetryAtMs = System.currentTimeMillis() - 1_000L,
            )
            workflowRepo.saveExecutionLog(
                WorkflowExecutionLogEntity(
                    id = execId,
                    workflowId = workflow.id,
                    status = "QUEUED",
                    timestamp = System.currentTimeMillis() - 15_000L,
                    logs =
                        listOf(
                            NodeExecutionStep("trig_1", "SMS Trigger", NodeType.SMS_TRIGGER, NodeStepState.SUCCESS),
                            NodeExecutionStep(
                                "act_1",
                                "Webhook Action",
                                NodeType.HTTP_ACTION,
                                NodeStepState.FAILED,
                                isQueueWaiting = true,
                                queueDeadlineMs = deadlineMs,
                            ),
                        ).toJsonString(),
                ),
            )

            val settingsRepo =
                object : SettingsRepository {
                    override fun getSettings(): AppSettings = AppSettings(isEnabled = false, showWorkflowNotifications = false)

                    override fun saveSettings(settings: AppSettings) {}

                    override fun setEnabled(enabled: Boolean) {}
                }
            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(application, okHttpClient = mockHttpClient),
                    executorFactory = NodeExecutorFactory(okHttpClient = mockHttpClient),
                )
            val queueManager =
                WorkflowQueueManager(
                    db = db,
                    workflowRepository = workflowRepo,
                    settingsRepository = settingsRepo,
                    workflowEngine = engine,
                    appContext = application,
                )

            // First receiver pass sees 503 -> stays QUEUED and schedules AlarmManager for QueueRetryReceiver
            val stillPending = queueManager.processQueuedWorkflowsForReceiver()
            assertTrue(stillPending)

            val alarmManager = application.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAlarm = Shadows.shadowOf(alarmManager)
            val scheduledAlarm = shadowAlarm.nextScheduledAlarm
            assertNotNull("Expected AlarmManager wakeup for QueueRetryReceiver", scheduledAlarm)
            val firedIntent = Shadows.shadowOf(scheduledAlarm!!.operation).savedIntent
            assertEquals(QueueRetryReceiver.ACTION_RETRY_QUEUED_WORKFLOWS, firedIntent.action)

            // Simulate process kill mid-retry while status is RUNNING with seeded isQueueWaiting step
            val runningInterrupted =
                workflowRepo.getExecutionLogById(execId)!!.copy(
                    status = "RUNNING",
                    timestamp = System.currentTimeMillis() - 65_000L,
                    logs =
                        listOf(
                            NodeExecutionStep("trig_1", "SMS Trigger", NodeType.SMS_TRIGGER, NodeStepState.SUCCESS),
                            NodeExecutionStep(
                                "act_1",
                                "Webhook Action",
                                NodeType.HTTP_ACTION,
                                NodeStepState.EXECUTING,
                                isQueueWaiting = true,
                                queueDeadlineMs = deadlineMs,
                            ),
                        ).toJsonString(),
                )
            workflowRepo.saveExecutionLog(runningInterrupted)
            contextStore.updateRetrySchedule(execId, deadlineMs, 1, System.currentTimeMillis() - 1_000L)

            // Receiver wakes up after process restart: must reconcile back to QUEUED, retry, succeed, and cancel alarm
            val remainingAfterWake = queueManager.processQueuedWorkflowsForReceiver()
            val afterWakeLog = workflowRepo.getExecutionLogById(execId)
            assertEquals(
                "Expected 2 HTTP calls and SUCCESS status, got calls=${httpCalls.get()}, status=${afterWakeLog?.status}, error=${afterWakeLog?.errorReason}, remaining=$remainingAfterWake",
                "SUCCESS",
                afterWakeLog?.status,
            )
            assertEquals(2, httpCalls.get())
            assertFalse("Succeeded retry must drain queue", remainingAfterWake)
            assertNull("Alarm must be cancelled when queue drains", shadowAlarm.nextScheduledAlarm)
        }

    @Test
    fun workflowQueueManager_forWorkerAwaitsActiveExecutionJobBeforeReturning() =
        runBlocking {
            val workflow =
                Workflow(
                    id = "WFAWAIT1",
                    name = "Active Job Await Flow",
                    isEnabled = true,
                    nodes = listOf(WorkflowNode(id = "trig_1", name = "SMS Trigger", type = NodeType.SMS_TRIGGER)),
                    connections = emptyList(),
                )
            workflowRepo.saveWorkflow(workflow)

            val execId = "AWAITQ01"
            val deadlineMs = System.currentTimeMillis() + 60_000L
            workflowRepo.saveExecutionLog(
                WorkflowExecutionLogEntity(
                    id = execId,
                    workflowId = workflow.id,
                    status = "QUEUED",
                    timestamp = System.currentTimeMillis(),
                    logs =
                        listOf(
                            NodeExecutionStep(
                                "trig_1",
                                "SMS Trigger",
                                NodeType.SMS_TRIGGER,
                                NodeStepState.EXECUTING,
                                isQueueWaiting = true,
                                queueDeadlineMs = deadlineMs,
                            ),
                        ).toJsonString(),
                ),
            )

            val jobGate = CompletableDeferred<Unit>()
            val activeJob =
                launch(Dispatchers.IO) {
                    jobGate.await()
                    workflowRepo.saveExecutionLog(
                        WorkflowExecutionLogEntity(
                            id = execId,
                            workflowId = workflow.id,
                            status = "SUCCESS",
                            timestamp = System.currentTimeMillis(),
                            logs = "[]",
                        ),
                    )
                }
            ExecutionJobRegistry.registerExecutionJob(workflow.id, execId, activeJob)

            val settingsRepo =
                object : SettingsRepository {
                    override fun getSettings(): AppSettings = AppSettings(isEnabled = false, showWorkflowNotifications = false)

                    override fun saveSettings(settings: AppSettings) {}

                    override fun setEnabled(enabled: Boolean) {}
                }
            val queueManager =
                WorkflowQueueManager(
                    db = db,
                    workflowRepository = workflowRepo,
                    settingsRepository = settingsRepo,
                    workflowEngine =
                        WorkflowEngine(
                            preconditionEvaluator = PreconditionEvaluator(application),
                            executorFactory = NodeExecutorFactory(),
                        ),
                    appContext = application,
                )

            val completedInTime = CompletableDeferred<Boolean>()
            val workerWaiter =
                launch(Dispatchers.IO) {
                    val remaining = queueManager.processQueuedWorkflowsForWorker()
                    completedInTime.complete(remaining)
                }

            kotlinx.coroutines.delay(150.milliseconds)
            assertFalse("Worker must wait for active job instead of returning immediately", completedInTime.isCompleted)

            jobGate.complete(Unit)
            workerWaiter.join()
            assertFalse("Once active job marks log SUCCESS, queue should be empty", completedInTime.await())
        }

    @Test
    fun workflowQueueManager_recoversEmptyStepRunningLogAcrossInstancesAndReschedulesWakeups() =
        runBlocking {
            val httpCalls = AtomicInteger(0)
            val mockHttpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val callNum = httpCalls.incrementAndGet()
                        val code = if (callNum == 1) 503 else 200
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(code)
                            .message(if (code == 200) "OK" else "Service Unavailable")
                            .body("{}".toResponseBody())
                            .build()
                    }.build()

            val workflow =
                Workflow(
                    id = "WFRECOV1",
                    name = "Process Kill Recovery Flow",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode(id = "trig_1", name = "SMS Trigger", type = NodeType.SMS_TRIGGER),
                            WorkflowNode(
                                id = "act_1",
                                name = "Webhook Action",
                                type = NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://api.example.com/sms","method":"POST"}""",
                            ),
                        ),
                    connections = listOf(WorkflowConnection("trig_1", "act_1")),
                )
            workflowRepo.saveWorkflow(workflow)

            // Simulate process death right after RUNNING log with empty steps ("[]") was written
            // before ExecutionStepLogSync persisted isQueueWaiting, while PendingExecutionContextStore
            // already saved queueDeadlineMs.
            val execId = "KILLREC1"
            val futureDeadlineMs = System.currentTimeMillis() + 5 * 60_000L
            contextStore.saveContext(
                executionId = execId,
                workflowId = workflow.id,
                context = ExecutionContext(mapOf("sender" to "BANK", "body" to "OTP 1234")),
                queueDeadlineMs = futureDeadlineMs,
            )
            workflowRepo.saveExecutionLog(
                WorkflowExecutionLogEntity(
                    id = execId,
                    workflowId = workflow.id,
                    status = "RUNNING",
                    timestamp = System.currentTimeMillis() - 90_000L,
                    logs = "[]",
                ),
            )

            val settingsRepo =
                object : SettingsRepository {
                    override fun getSettings(): AppSettings = AppSettings(isEnabled = false, showWorkflowNotifications = false)

                    override fun saveSettings(settings: AppSettings) {}

                    override fun setEnabled(enabled: Boolean) {}
                }
            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(application, okHttpClient = mockHttpClient),
                    executorFactory = NodeExecutorFactory(okHttpClient = mockHttpClient),
                )

            // First fresh app/queue manager instance after reopen: reconciles empty-step RUNNING -> QUEUED,
            // hits 503 on first retry, keeps status QUEUED, and arms both AlarmManager and WorkManager.
            Shadows.shadowOf(application).grantPermissions(android.Manifest.permission.RECEIVE_SMS)
            val reopenedManager1 =
                WorkflowQueueManager(
                    db = db,
                    workflowRepository = workflowRepo,
                    settingsRepository = settingsRepo,
                    workflowEngine = engine,
                    appContext = application,
                )
            reopenedManager1.processQueuedWorkflows()

            val alarmManager = application.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAlarm = Shadows.shadowOf(alarmManager)
            var alarmAttempts = 0
            while (alarmAttempts < 80 && (ExecutionJobRegistry.activeExecutionCount() > 0 || shadowAlarm.peekNextScheduledAlarm() == null)) {
                Thread.sleep(25)
                alarmAttempts++
            }
            val afterReopen1 = workflowRepo.getExecutionLogById(execId)
            assertEquals("QUEUED", afterReopen1?.status)
            assertNotNull("Expected AlarmManager wakeup to be scheduled", shadowAlarm.peekNextScheduledAlarm())

            val workInfos =
                WorkManager
                    .getInstance(application)
                    .getWorkInfosForUniqueWork(WorkflowQueueManager.WORK_NAME)
                    .get()
            assertTrue("Expected WorkManager queue retry job to be armed", workInfos.isNotEmpty())

            // Second fresh instance (app reopened again after backoff window): succeeds on 200
            contextStore.updateRetrySchedule(execId, futureDeadlineMs, 1, System.currentTimeMillis() - 1_000L)
            val reopenedManager2 =
                WorkflowQueueManager(
                    db = db,
                    workflowRepository = workflowRepo,
                    settingsRepository = settingsRepo,
                    workflowEngine = engine,
                    appContext = application,
                )
            val remaining = reopenedManager2.processQueuedWorkflowsForReceiver()
            assertFalse(remaining)
            assertEquals("SUCCESS", workflowRepo.getExecutionLogById(execId)?.status)
            assertEquals(2, httpCalls.get())
        }
}
