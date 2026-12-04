package dev.zophop.integration

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.AppSettings
import dev.zophop.data.DeliveryNode
import dev.zophop.data.MessageDao
import dev.zophop.data.MessageEntity
import dev.zophop.data.MessageStatus
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.NodeStepState
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.WorkflowNotificationFormatter
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.PreconditionFailurePolicy
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.network.NtfyClient
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.ui.workflows.AppListHelper
import dev.zophop.worker.ForwardingManager
import dev.zophop.worker.WorkflowQueueManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class TerminalFailureNotificationAndQueueTest {
    private lateinit var context: Context
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(context as Application).grantPermissions(
            android.Manifest.permission.POST_NOTIFICATIONS,
        )
        notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancelAll()
    }

    @After
    fun tearDown() {
        notificationManager.cancelAll()
    }

    @Test
    fun postTerminalFailureNotification_suppressesWhenPartialStepsArePendingOrWaiting() {
        val shadowNm = Shadows.shadowOf(notificationManager)

        // 1. Partial workflow: one FAILED step + one PENDING step -> MUST NOT notify
        WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
            context = context,
            workflowId = "wf_partial",
            executionId = "exec_1",
            workflowName = "Partial Flow",
            status = "FAILED",
            errorReason = "Node 1 failed",
            steps =
                listOf(
                    NodeExecutionStep("n1", "N1", NodeType.HTTP_ACTION, NodeStepState.FAILED, errorReason = "HTTP 500"),
                    NodeExecutionStep("n2", "N2", NodeType.NTFY_ACTION, NodeStepState.PENDING),
                ),
            showNotifications = true,
        )
        assertEquals(0, shadowNm.allNotifications.size)

        // 2. Active queue waiting -> MUST NOT notify failure
        WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
            context = context,
            workflowId = "wf_waiting",
            executionId = "exec_2",
            workflowName = "Waiting Flow",
            status = "FAILED",
            errorReason = "Waiting",
            steps =
                listOf(
                    NodeExecutionStep(
                        "n1",
                        "N1",
                        NodeType.HTTP_ACTION,
                        NodeStepState.FAILED,
                        isQueueWaiting = true,
                    ),
                ),
            showNotifications = true,
        )
        assertEquals(0, shadowNm.allNotifications.size)

        // 3. EXECUTING step present -> MUST NOT notify
        WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
            context = context,
            workflowId = "wf_running",
            executionId = "exec_3",
            workflowName = "Running Flow",
            status = "FAILED",
            errorReason = "Running",
            steps =
                listOf(
                    NodeExecutionStep("n1", "N1", NodeType.HTTP_ACTION, NodeStepState.FAILED),
                    NodeExecutionStep("n2", "N2", NodeType.NTFY_ACTION, NodeStepState.EXECUTING),
                ),
            showNotifications = true,
        )
        assertEquals(0, shadowNm.allNotifications.size)

        // 4. Non-terminal QUEUED status -> MUST NOT notify failure
        WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
            context = context,
            workflowId = "wf_queued",
            executionId = "exec_4",
            workflowName = "Queued Flow",
            status = "QUEUED",
            errorReason = "Retry scheduled",
            steps =
                listOf(
                    NodeExecutionStep("n1", "N1", NodeType.HTTP_ACTION, NodeStepState.FAILED),
                ),
            showNotifications = true,
        )
        assertEquals(0, shadowNm.allNotifications.size)

        // 5. Partial completion while queue still pending for same workflow -> MUST NOT notify failure
        WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
            context = context,
            workflowId = "wf_queue_pending",
            executionId = "exec_5",
            workflowName = "Queued Brother Flow",
            status = "FAILED",
            errorReason = "HTTP 503 Service Unavailable",
            steps =
                listOf(
                    NodeExecutionStep("n1", "N1", NodeType.HTTP_ACTION, NodeStepState.FAILED),
                ),
            showNotifications = true,
            hasPendingQueue = true,
        )
        assertEquals(0, shadowNm.allNotifications.size)
    }

    @Test
    fun postTerminalFailureNotification_postsHumanizedTextOnlyWhenAllReachableStepsAreTerminal() {
        val shadowNm = Shadows.shadowOf(notificationManager)

        val reachableIds = setOf("t1", "n1", "n2")
        WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
            context = context,
            workflowId = "wf_complete_fail",
            executionId = "exec_done",
            workflowName = "Alert Flow",
            status = "FAILED",
            errorReason = "HTTP 502 Bad Gateway",
            steps =
                listOf(
                    NodeExecutionStep("t1", "Trigger", NodeType.MANUAL_TRIGGER, NodeStepState.SUCCESS),
                    NodeExecutionStep("n1", "Branch 1", NodeType.HTTP_ACTION, NodeStepState.FAILED, errorReason = "HTTP 502"),
                    NodeExecutionStep("n2", "Branch 2", NodeType.NTFY_ACTION, NodeStepState.SUCCESS),
                    NodeExecutionStep("orphan", "Orphan", NodeType.HTTP_ACTION, NodeStepState.PENDING),
                ),
            showNotifications = true,
            reachableNodeIds = reachableIds,
        )

        assertEquals(1, shadowNm.allNotifications.size)
        val notif = shadowNm.allNotifications.single()
        val text = notif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertFalse("Should use natural human text instead of raw failure prefix", text.contains("❌ Failed:"))
        assertTrue(text.contains("HTTP 502 Bad Gateway"))
        assertTrue(text.contains("server returned an error", ignoreCase = true))
    }

    @Test
    fun postQueuedRetryCountdownNotification_setsCountdownChronometerAndCancelAction() {
        val shadowNm = Shadows.shadowOf(notificationManager)
        val now = System.currentTimeMillis()
        val nextRetryAt = now + 25_000L

        WorkflowQueueManager.postQueuedRetryCountdownNotification(
            context = context,
            workflowId = "wf_countdown",
            executionId = "exec_cd_1",
            workflowName = "OTP Forwarder",
            nextRetryAtMs = nextRetryAt,
            attemptNumber = 2,
            reason = "Retry #2 failed: HTTP 503 Service Unavailable (retrying in 25s)",
            showNotifications = true,
        )

        assertEquals(1, shadowNm.allNotifications.size)
        val notif = shadowNm.allNotifications.single()
        assertEquals("OTP Forwarder", notif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("Retry 2", notif.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())
        assertTrue((notif.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue(notif.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
        assertTrue(notif.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notif.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertTrue(notif.`when` >= nextRetryAt)
        assertTrue(notif.actions.any { it.title == "Cancel" })

        val text = notif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue(text.contains("trying again", ignoreCase = true))
        assertFalse(text.contains("Precondition", ignoreCase = true))
    }

    @Test
    fun postQueuedRetryCountdownNotification_withPastTimestampDisablesChronometerSoItNeverGoesNegative() {
        val shadowNm = Shadows.shadowOf(notificationManager)
        val pastRetryAt = System.currentTimeMillis() - 5_000L

        WorkflowQueueManager.postQueuedRetryCountdownNotification(
            context = context,
            workflowId = "wf_countdown_past",
            executionId = "exec_cd_past",
            workflowName = "OTP Forwarder",
            nextRetryAtMs = pastRetryAt,
            attemptNumber = 1,
            reason = "Retry #1 failed: HTTP 503",
            showNotifications = true,
        )

        assertEquals(1, shadowNm.allNotifications.size)
        val notif = shadowNm.allNotifications.single()
        assertFalse(
            "Chronometer must be disabled when nextRetryAtMs is already in the past",
            notif.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER),
        )
        assertFalse(
            "Countdown flag must be disabled when nextRetryAtMs is already in the past",
            notif.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN),
        )
        assertFalse(notif.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
    }

    @Test
    fun postQueuedRetryCountdownNotification_withSubSecondRemaining_disablesChronometerAndSettlesBeforeZero() {
        val shadowNm = Shadows.shadowOf(notificationManager)
        val now = System.currentTimeMillis()

        // <= 1_000ms remaining: immediately disables chronometer and shows static text
        WorkflowQueueManager.postQueuedRetryCountdownNotification(
            context = context,
            workflowId = "wf_countdown_soon",
            executionId = "exec_cd_soon",
            workflowName = "OTP Forwarder",
            nextRetryAtMs = now + 500L,
            attemptNumber = 2,
            reason = "Retry #2 failed: HTTP 503",
            showNotifications = true,
        )
        assertEquals(1, shadowNm.allNotifications.size)
        val soonNotif = shadowNm.allNotifications.single()
        assertFalse(soonNotif.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertFalse(soonNotif.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(
            "Trying again soon...",
            soonNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )

        notificationManager.cancelAll()

        // > 1_000ms remaining: sets timeoutAfter and auto-clears chronometer before reaching 00:00
        WorkflowQueueManager.postQueuedRetryCountdownNotification(
            context = context,
            workflowId = "wf_countdown_autoclear",
            executionId = "exec_cd_autoclear",
            workflowName = "OTP Forwarder",
            nextRetryAtMs = System.currentTimeMillis() + 1_250L,
            attemptNumber = 3,
            reason = "Retry #3 failed: HTTP 503",
            showNotifications = true,
        )
        val initialNotif = shadowNm.allNotifications.single()
        assertTrue(initialNotif.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue("Expected timeoutAfter fallback to be set", initialNotif.timeoutAfter > 0L)

        // Wait past (1250 - 400 = 850ms) pre-zero clear job delay
        Thread.sleep(1_100L)
        val settledNotif = shadowNm.allNotifications.single()
        assertFalse(
            "Pre-zero clear job must disable chronometer before reaching zero",
            settledNotif.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER),
        )
        assertFalse(settledNotif.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(
            "Trying again soon...",
            settledNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
    }

    @Test
    fun workflowEngine_preconditionQueue_autoClearsChronometerBeforeZeroWhenWaitStalls() =
        runBlocking {
            val shadowNm = Shadows.shadowOf(notificationManager)
            var callCount = 0
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        callCount++
                        val code = if (callCount == 1) 503 else 200
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(code)
                            .message(if (code == 200) "OK" else "Service Unavailable")
                            .body("ok".toResponseBody())
                            .build()
                    }.build()

            var sawTimeoutAfter = false
            var settledBeforeWaitEnded = false
            val engine =
                WorkflowEngine(
                    preconditionEvaluator =
                        PreconditionEvaluator(
                            context = context,
                            okHttpClient = client,
                            delayDuration = {
                                val activeNotif = shadowNm.allNotifications.firstOrNull()
                                if (activeNotif != null && activeNotif.timeoutAfter > 0L) {
                                    sawTimeoutAfter = true
                                }
                                Thread.sleep(1_700L)
                                val settledNotif = shadowNm.allNotifications.firstOrNull()
                                if (settledNotif != null &&
                                    !settledNotif.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) &&
                                    settledNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() == "Checking conditions soon..."
                                ) {
                                    settledBeforeWaitEnded = true
                                }
                            },
                        ),
                    executorFactory = dev.zophop.domain.engine.NodeExecutorFactory(client),
                )

            val wf =
                Workflow(
                    id = "wf_engine_autoclear",
                    name = "Engine AutoClear Flow",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode("t1", "Trigger", NodeType.MANUAL_TRIGGER),
                            WorkflowNode(
                                id = "a1",
                                name = "Deliver",
                                type = NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://example.com/hook","method":"POST"}""",
                                preconditions =
                                    listOf(
                                        Precondition.HealthCheck(
                                            isEnabled = true,
                                            targetUrl = "https://example.com/health",
                                            expectedStatus = 200,
                                            onFailureAction = PreconditionFailurePolicy.QUEUE,
                                            retryIntervalSeconds = 2,
                                            queueTimeoutMinutes = 5,
                                        ),
                                    ),
                            ),
                        ),
                    connections = listOf(WorkflowConnection("t1", "a1")),
                )

            val execCtx =
                ExecutionContext(
                    mapOf(
                        "execution_id" to "exec_engine_autoclear_1",
                        "show_workflow_notifications" to true,
                        "_defer_failure_notification" to true,
                    ),
                )

            val result = engine.executeWorkflow(wf, execCtx, context)
            assertTrue(result is WorkflowExecutionResult.Success)
            assertTrue("Expected timeoutAfter fallback on engine countdown notification", sawTimeoutAfter)
            assertTrue(
                "Expected pre-zero clear job to settle notification before reaching 00:00",
                settledBeforeWaitEnded,
            )
            assertEquals(0, shadowNm.allNotifications.size)
        }

    @Test
    fun workflowEngine_singleAttemptQueueProbe_clearsCountdownChronometerAndReturnsQueuedWithoutSleeping() =
        runBlocking {
            val shadowNm = Shadows.shadowOf(notificationManager)
            val delayCalls = AtomicInteger(0)
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(503)
                            .message("Service Unavailable")
                            .body("err".toResponseBody())
                            .build()
                    }.build()

            val engine =
                WorkflowEngine(
                    preconditionEvaluator =
                        PreconditionEvaluator(
                            context = context,
                            okHttpClient = client,
                            delayDuration = { delayCalls.incrementAndGet() },
                        ),
                    executorFactory = dev.zophop.domain.engine.NodeExecutorFactory(client),
                )

            val wf =
                Workflow(
                    id = "wf_probe_single",
                    name = "Single Probe Flow",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode("t1", "Trigger", NodeType.MANUAL_TRIGGER),
                            WorkflowNode(
                                id = "a1",
                                name = "Deliver",
                                type = NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://example.com/hook","method":"POST"}""",
                                preconditions =
                                    listOf(
                                        Precondition.HealthCheck(
                                            isEnabled = true,
                                            targetUrl = "https://example.com/health",
                                            expectedStatus = 200,
                                            onFailureAction = PreconditionFailurePolicy.QUEUE,
                                            retryIntervalSeconds = 15,
                                            queueTimeoutMinutes = 5,
                                        ),
                                    ),
                            ),
                        ),
                    connections = listOf(WorkflowConnection("t1", "a1")),
                )

            val execCtx =
                ExecutionContext(
                    mapOf(
                        "execution_id" to "exec_probe_1",
                        "show_workflow_notifications" to true,
                        "_defer_failure_notification" to true,
                        "_single_attempt_queue_probe" to true,
                    ),
                )

            val result = engine.executeWorkflow(wf, execCtx, context)
            assertTrue(result is WorkflowExecutionResult.PreconditionFailed)
            val precFail = result as WorkflowExecutionResult.PreconditionFailed
            assertTrue(precFail.shouldQueue)
            assertFalse(precFail.isQueueTimeout)
            assertEquals("Single-attempt probe must not sleep in background worker", 0, delayCalls.get())
            assertEquals("Ongoing notification must not linger after queued probe returns", 0, shadowNm.allNotifications.size)
        }

    @Test
    fun workflowEngine_preconditionQueue_showsCountdownAndNeverPostsPrematureFailure() =
        runBlocking {
            val shadowNm = Shadows.shadowOf(notificationManager)
            var callCount = 0
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        callCount++
                        val code = if (callCount == 1) 503 else 200
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(code)
                            .message(if (code == 200) "OK" else "Service Unavailable")
                            .body("ok".toResponseBody())
                            .build()
                    }.build()

            var sawCountdownDuringWait = false
            var sawSubtleRetryCount = false
            val engine =
                WorkflowEngine(
                    preconditionEvaluator =
                        PreconditionEvaluator(
                            context = context,
                            okHttpClient = client,
                            delayDuration = {
                                val activeNotif = shadowNm.allNotifications.firstOrNull()
                                if (activeNotif != null &&
                                    activeNotif.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) &&
                                    activeNotif.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
                                ) {
                                    sawCountdownDuringWait = true
                                    if (activeNotif.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString() == "Retry 1") {
                                        sawSubtleRetryCount = true
                                    }
                                }
                            },
                        ),
                    executorFactory = dev.zophop.domain.engine.NodeExecutorFactory(client),
                )

            val wf =
                Workflow(
                    id = "wf_engine_cd",
                    name = "Health Queue Flow",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode("t1", "Trigger", NodeType.MANUAL_TRIGGER),
                            WorkflowNode(
                                id = "a1",
                                name = "Deliver",
                                type = NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://example.com/hook","method":"POST"}""",
                                preconditions =
                                    listOf(
                                        Precondition.HealthCheck(
                                            isEnabled = true,
                                            targetUrl = "https://example.com/health",
                                            expectedStatus = 200,
                                            onFailureAction = PreconditionFailurePolicy.QUEUE,
                                            retryIntervalSeconds = 5,
                                            queueTimeoutMinutes = 5,
                                        ),
                                    ),
                            ),
                        ),
                    connections = listOf(WorkflowConnection("t1", "a1")),
                )

            val execCtx =
                ExecutionContext(
                    mapOf(
                        "execution_id" to "exec_engine_cd_1",
                        "show_workflow_notifications" to true,
                        "_defer_failure_notification" to true,
                    ),
                )

            val result = engine.executeWorkflow(wf, execCtx, context)
            assertTrue(result is WorkflowExecutionResult.Success)
            assertTrue("Expected ongoing countdown chronometer during queue wait", sawCountdownDuringWait)
            assertTrue("Expected subtle retry count in notification subText", sawSubtleRetryCount)
            assertEquals("Ongoing notification must be dismissed once complete", 0, shadowNm.allNotifications.size)
        }

    @Test
    fun mergePriorCompletedSteps_preservesUpstreamCompletedStepsWhenRetryingFromFailedNode() {
        val wf =
            Workflow(
                id = "wf_merge",
                name = "Merge Flow",
                nodes =
                    listOf(
                        WorkflowNode("t1", "Trigger", NodeType.MANUAL_TRIGGER),
                        WorkflowNode("n1", "Action 1", NodeType.HTTP_ACTION),
                        WorkflowNode("n2", "Action 2", NodeType.NTFY_ACTION),
                    ),
                connections =
                    listOf(
                        WorkflowConnection("t1", "n1"),
                        WorkflowConnection("n1", "n2"),
                    ),
            )
        val prior =
            listOf(
                NodeExecutionStep("t1", "Trigger", NodeType.MANUAL_TRIGGER, NodeStepState.SUCCESS, logMessage = "Triggered"),
                NodeExecutionStep("n1", "Action 1", NodeType.HTTP_ACTION, NodeStepState.FAILED, isQueueWaiting = true),
                NodeExecutionStep("n2", "Action 2", NodeType.NTFY_ACTION, NodeStepState.PENDING),
            )
        val retry =
            listOf(
                NodeExecutionStep("t1", "Trigger", NodeType.MANUAL_TRIGGER, NodeStepState.PENDING),
                NodeExecutionStep("n1", "Action 1", NodeType.HTTP_ACTION, NodeStepState.FAILED, errorReason = "HTTP 404"),
                NodeExecutionStep("n2", "Action 2", NodeType.NTFY_ACTION, NodeStepState.SKIPPED),
            )

        val merged = WorkflowQueueManager.mergePriorCompletedSteps(wf, "n1", prior, retry)
        assertEquals(NodeStepState.SUCCESS, merged.first { it.nodeId == "t1" }.state)
        assertEquals(NodeStepState.FAILED, merged.first { it.nodeId == "n1" }.state)
        assertEquals(NodeStepState.SKIPPED, merged.first { it.nodeId == "n2" }.state)
    }

    @Test
    fun workflowNotificationFormatter_humanizesTechnicalErrorsAndRedactsSecrets() {
        val timeoutText =
            WorkflowNotificationFormatter.formatTerminalFailureMessage(
                "Precondition unsatisfied after 10m queue timeout (expired)",
            )
        assertTrue(timeoutText.contains("10m"))
        assertFalse(timeoutText.contains("unsatisfied", ignoreCase = true))

        val disabledText =
            WorkflowNotificationFormatter.formatTerminalFailureMessage(
                "Queued execution stopped: workflow is disabled",
            )
        assertTrue(disabledText.contains("turned off", ignoreCase = true))

        val permWithSecret =
            WorkflowNotificationFormatter.formatTerminalFailureMessage(
                "Permanent failure (not retried): HTTP 401 Unauthorized Authorization: Bearer topsecret999",
            )
        assertFalse(permWithSecret.contains("topsecret999"))
        assertFalse(permWithSecret.contains("Permanent failure (not retried):"))

        assertEquals(null, WorkflowNotificationFormatter.formatRetrySubText(0))
        assertEquals("Retry 2", WorkflowNotificationFormatter.formatRetrySubText(2))
        assertEquals("Retry 2 of 3", WorkflowNotificationFormatter.formatRetrySubText(2, 3))
        assertEquals(
            "Retry 2 of 3",
            WorkflowNotificationFormatter.extractRetrySubText("retry_delay_2", "⏳ Retrying (2/3)"),
        )
        assertEquals(
            "Retry 3",
            WorkflowNotificationFormatter.extractRetrySubText("queue_waiting_3", "⏳ Queued (Attempt #3)"),
        )
    }

    @Test
    fun workflowEngine_withDeferredFailureNotification_doesNotPostFailureNotificationPrematurely() =
        runBlocking {
            val shadowNm = Shadows.shadowOf(notificationManager)
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(500)
                            .message("Internal Server Error")
                            .body("err".toResponseBody())
                            .build()
                    }.build()
            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(context, client),
                    executorFactory = dev.zophop.domain.engine.NodeExecutorFactory(client),
                )
            val wf =
                Workflow(
                    id = "wf_defer_notif",
                    name = "Deferred Fail",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode("t1", "Trigger", NodeType.MANUAL_TRIGGER),
                            WorkflowNode(
                                "a1",
                                "HTTP",
                                NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://example.com/fail","method":"POST"}""",
                            ),
                        ),
                    connections = listOf(WorkflowConnection("t1", "a1")),
                )
            val execCtx =
                ExecutionContext(
                    mapOf(
                        "execution_id" to "exec_defer_1",
                        "show_workflow_notifications" to true,
                        "_defer_failure_notification" to true,
                    ),
                )

            val result = engine.executeWorkflow(wf, execCtx, context)
            assertTrue(result is WorkflowExecutionResult.Failed)
            assertEquals(
                "Engine must not post failure notification when _defer_failure_notification=true",
                0,
                shadowNm.allNotifications.size,
            )
        }

    @Test
    fun forwardingManager_persistsDeliveredNodeIdsAndSkipsAlreadyDeliveredOnRetry() =
        runBlocking {
            val dao = InMemoryMessageDao()
            val node1 = DeliveryNode(id = "n1", name = "Node 1", serverUrl = "https://one.example.com", topic = "t1", isEnabled = true)
            val node2 = DeliveryNode(id = "n2", name = "Node 2", serverUrl = "https://two.example.com", topic = "t2", isEnabled = true)
            val settingsRepo =
                StaticSettingsRepository(
                    AppSettings(
                        nodes = listOf(node1, node2),
                        isEnabled = true,
                        maxRetries = 5,
                    ),
                )

            var failNode2 = true
            val deliveries = mutableListOf<String>()
            val ntfyClient =
                object : NtfyClient {
                    override suspend fun postMessage(
                        serverUrl: String,
                        topic: String,
                        token: String,
                        sender: String,
                        body: String,
                        allowInsecurePrivateHttp: Boolean,
                        serverType: String,
                    ): Result<Unit> {
                        deliveries.add(serverUrl)
                        return if (failNode2 && serverUrl.contains("two.example.com")) {
                            Result.failure(IOException("Temporary 503"))
                        } else {
                            Result.success(Unit)
                        }
                    }
                }

            val manager =
                ForwardingManager(
                    messageDao = dao,
                    settingsRepository = settingsRepo,
                    ntfyClient = ntfyClient,
                    delayProvider = {},
                    context = context,
                )

            val inserted =
                MessageEntity(
                    id = "msg_partial_1",
                    sender = "BANK",
                    body = "OTP 9999",
                    receivedAt = System.currentTimeMillis(),
                    status = MessageStatus.QUEUED,
                )
            dao.insertMessage(inserted)

            // First pass: node 1 succeeds, node 2 fails
            manager.processPendingQueue(fromWorker = true)
            val afterFirst = dao.getMessageById("msg_partial_1")!!
            assertEquals(MessageStatus.QUEUED, afterFirst.status)
            assertEquals("n1", afterFirst.deliveredNodeIds)

            // Simulate process restart by instantiating a new ForwardingManager reading from DAO
            deliveries.clear()
            failNode2 = false
            val restartedManager =
                ForwardingManager(
                    messageDao = dao,
                    settingsRepository = settingsRepo,
                    ntfyClient = ntfyClient,
                    delayProvider = {},
                    context = context,
                )
            restartedManager.processPendingQueue(fromWorker = true)

            assertEquals(listOf("https://two.example.com"), deliveries)
            val afterSecond = dao.getMessageById("msg_partial_1")!!
            assertEquals(MessageStatus.DELIVERED, afterSecond.status)
            assertEquals("", afterSecond.deliveredNodeIds)
        }

    @Test
    fun forwardingManager_concurrentQueueRunsDoNotDoubleDeliverInFlightMessage() =
        runBlocking {
            val dao = InMemoryMessageDao()
            val node1 = DeliveryNode(id = "n1", name = "Node 1", serverUrl = "https://one.example.com", topic = "t1", isEnabled = true)
            val settingsRepo =
                StaticSettingsRepository(
                    AppSettings(nodes = listOf(node1), isEnabled = true, maxRetries = 3),
                )

            val deliveryCount = AtomicInteger(0)
            val gate = CompletableDeferred<Unit>()
            val started = CompletableDeferred<Unit>()
            val ntfyClient =
                object : NtfyClient {
                    override suspend fun postMessage(
                        serverUrl: String,
                        topic: String,
                        token: String,
                        sender: String,
                        body: String,
                        allowInsecurePrivateHttp: Boolean,
                        serverType: String,
                    ): Result<Unit> {
                        deliveryCount.incrementAndGet()
                        started.complete(Unit)
                        gate.await()
                        return Result.success(Unit)
                    }
                }

            val manager =
                ForwardingManager(
                    messageDao = dao,
                    settingsRepository = settingsRepo,
                    ntfyClient = ntfyClient,
                    delayProvider = {},
                    context = context,
                )

            dao.insertMessage(
                MessageEntity(
                    id = "msg_concurrent",
                    sender = "BANK",
                    body = "Hello",
                    receivedAt = System.currentTimeMillis(),
                    status = MessageStatus.QUEUED,
                ),
            )

            val job1 = async { manager.processPendingQueue(fromWorker = true) }
            started.await()
            val job2 = async { manager.processPendingQueue(fromWorker = true) }
            job2.await()
            gate.complete(Unit)
            job1.await()

            assertEquals(1, deliveryCount.get())
            assertEquals(MessageStatus.DELIVERED, dao.getMessageById("msg_concurrent")?.status)
        }

    @Test
    fun preconditionEvaluator_failsClosedWhenPermissionsMissingOnAndroidContext() =
        runBlocking {
            val evaluator = PreconditionEvaluator(context = context)
            val gpsRes = evaluator.evaluate(Precondition.GpsCheck(requireGpsEnabled = true))
            val simRes = evaluator.evaluate(Precondition.SimCheck(requiredCarrier = "Any"))
            assertTrue("GpsCheck without location permission must fail closed", gpsRes is PreconditionResult.Failed)
            assertTrue("SimCheck without phone state permission must fail closed", simRes is PreconditionResult.Failed)
        }

    @Test
    fun appListHelper_isAppInstalledHandlesMultiPackageFilters() {
        val selfPkg = context.packageName
        assertTrue(AppListHelper.isAppInstalled(context, "com.missing.app, $selfPkg"))
        assertTrue(AppListHelper.isAppInstalled(context, "com.missing.one\n$selfPkg"))
        assertTrue(AppListHelper.isAppInstalled(context, ".*"))
        assertFalse(AppListHelper.isAppInstalled(context, "com.nonexistent.one, com.nonexistent.two"))
    }

    private class StaticSettingsRepository(
        private var settings: AppSettings,
    ) : SettingsRepository {
        override fun getSettings(): AppSettings = settings

        override fun saveSettings(settings: AppSettings) {
            this.settings = settings
        }

        override fun setEnabled(enabled: Boolean) {
            this.settings = settings.copy(isEnabled = enabled)
        }
    }

    private class InMemoryMessageDao : MessageDao {
        private val items = linkedMapOf<String, MessageEntity>()

        override suspend fun insertMessage(message: MessageEntity) {
            items[message.id] = message
        }

        override suspend fun updateMessage(message: MessageEntity) {
            items[message.id] = message
        }

        override suspend fun getMessageById(id: String): MessageEntity? = items[id]

        override suspend fun getPendingMessages(): List<MessageEntity> =
            items.values.filter { it.status == MessageStatus.QUEUED || it.status == MessageStatus.FAILED }

        override fun getQueuedMessagesFlow(): Flow<List<MessageEntity>> = flowOf(emptyList())

        override fun getRecentEventsFlow(limit: Int): Flow<List<MessageEntity>> = flowOf(emptyList())

        override fun getAllEventsFlow(): Flow<List<MessageEntity>> = flowOf(emptyList())

        override suspend fun deleteMessage(id: String) {
            items.remove(id)
        }

        override suspend fun purgeOldEvents(keepCount: Int) {}

        override suspend fun deleteMessagesOlderThan(cutoffTimestamp: Long): Int = 0

        override suspend fun clearAllEvents() {
            items.clear()
        }
    }
}
