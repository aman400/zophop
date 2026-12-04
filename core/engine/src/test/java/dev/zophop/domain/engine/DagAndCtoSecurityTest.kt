package dev.zophop.domain.engine

import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutionResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DagAndCtoSecurityTest {
    @Before
    @After
    fun clearTracker() {
        ActiveExecutionTracker.clearAll()
    }

    @Test
    fun workflowEngine_multiBranchDagExecutesAllBranchesEvenWhenOneBranchFails() =
        runTest {
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val url = chain.request().url.toString()
                        if (url.contains("fail")) {
                            Response
                                .Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(500)
                                .message("Server Error")
                                .body("err".toResponseBody())
                                .build()
                        } else {
                            Response
                                .Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body("ok".toResponseBody())
                                .build()
                        }
                    }.build()

            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(context = null, okHttpClient = client),
                    executorFactory = NodeExecutorFactory(client),
                )

            val workflow =
                Workflow(
                    id = "wf_multi_branch",
                    name = "Multi Branch Failure",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode("t1", "Trigger", NodeType.MANUAL_TRIGGER),
                            WorkflowNode(
                                "a_fail",
                                "Branch A Fail",
                                NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://fail.example.com/hook","method":"POST"}""",
                            ),
                            WorkflowNode(
                                "b_ok",
                                "Branch B Success",
                                NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://ok.example.com/hook","method":"POST"}""",
                            ),
                        ),
                    connections =
                        listOf(
                            WorkflowConnection("t1", "a_fail"),
                            WorkflowConnection("t1", "b_ok"),
                        ),
                )

            val result = engine.executeWorkflow(workflow, ExecutionContext(), null)
            assertTrue(result is WorkflowExecutionResult.Failed)

            val stepA = result.steps.first { it.nodeId == "a_fail" }
            val stepB = result.steps.first { it.nodeId == "b_ok" }
            assertEquals(NodeStepState.FAILED, stepA.state)
            assertEquals("Branch B must still complete even though Branch A failed", NodeStepState.SUCCESS, stepB.state)
        }

    @Test
    fun workflowEngine_diamondJoinWaitsForAllPredecessorBranches() =
        runTest {
            val executedOrder = mutableListOf<String>()
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        executedOrder.add(chain.request().url.host)
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("ok".toResponseBody())
                            .build()
                    }.build()

            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(context = null, okHttpClient = client),
                    executorFactory = NodeExecutorFactory(client),
                )

            val workflow =
                Workflow(
                    id = "wf_diamond",
                    name = "Diamond Join",
                    isEnabled = true,
                    nodes =
                        listOf(
                            WorkflowNode("t1", "Trigger", NodeType.MANUAL_TRIGGER),
                            WorkflowNode(
                                "left",
                                "Left",
                                NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://left.example.com/a","method":"GET"}""",
                            ),
                            WorkflowNode(
                                "right",
                                "Right",
                                NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://right.example.com/b","method":"GET"}""",
                            ),
                            WorkflowNode(
                                "join",
                                "Join",
                                NodeType.HTTP_ACTION,
                                configJson = """{"url":"https://join.example.com/c","method":"GET"}""",
                            ),
                        ),
                    connections =
                        listOf(
                            WorkflowConnection("t1", "left"),
                            WorkflowConnection("t1", "right"),
                            WorkflowConnection("left", "join"),
                            WorkflowConnection("right", "join"),
                        ),
                )

            val result = engine.executeWorkflow(workflow, ExecutionContext(), null)
            assertTrue(result is WorkflowExecutionResult.Success)
            assertEquals(listOf("left.example.com", "right.example.com", "join.example.com"), executedOrder)
        }

    @Test
    fun workflowEngine_suppressActiveTrackerPreventsTrackerUpdates() =
        runTest {
            val client = OkHttpClient.Builder().build()
            val engine =
                WorkflowEngine(
                    preconditionEvaluator = PreconditionEvaluator(context = null, okHttpClient = client),
                    executorFactory = NodeExecutorFactory(client),
                )

            val workflow =
                Workflow(
                    id = "wf_chained_suppressed",
                    name = "Chained Subworkflow",
                    isEnabled = true,
                    nodes = listOf(WorkflowNode("t1", "Trigger", NodeType.MANUAL_TRIGGER)),
                )

            val ctx =
                ExecutionContext(
                    mapOf(
                        "_suppress_notifications" to true,
                        "_suppress_active_tracker" to true,
                    ),
                )
            val result = engine.executeWorkflow(workflow, ctx, null)
            assertTrue(result is WorkflowExecutionResult.Success)
            assertNull(ActiveExecutionTracker.getExecution("wf_chained_suppressed"))
        }

    @Test
    fun httpActionExecutor_escapesInterpolatedVariablesInsideJsonBodyStrings() =
        runTest {
            var capturedBody = ""
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val buffer = Buffer()
                        chain.request().body?.writeTo(buffer)
                        capturedBody = buffer.readUtf8()
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("ok".toResponseBody())
                            .build()
                    }.build()

            val executor = dev.zophop.domain.engine.executors.HttpActionExecutor(client)
            val node =
                WorkflowNode(
                    id = "http_json",
                    name = "Webhook",
                    type = NodeType.HTTP_ACTION,
                    configJson =
                        """
                        {
                          "url": "https://example.com/webhook",
                          "method": "POST",
                          "headers": "Content-Type: application/json",
                          "bodyTemplate": "{\"sender\":\"${'$'}{sender}\",\"body\":\"${'$'}{body}\"}"
                        }
                        """.trimIndent(),
                )

            val ctx =
                ExecutionContext(
                    mapOf(
                        "sender" to "Bank\"Alert",
                        "body" to "Line1\nLine2\\{\"injected\":true}",
                    ),
                )

            val res = executor.execute(node, ctx, null)
            assertTrue(res is NodeExecutionResult.Success)
            val parsed = dev.zophop.domain.model.AppJson.parseToJsonElement(capturedBody) as kotlinx.serialization.json.JsonObject
            assertEquals("Bank\"Alert", (parsed["sender"] as kotlinx.serialization.json.JsonPrimitive).content)
            assertEquals("Line1\nLine2\\{\"injected\":true}", (parsed["body"] as kotlinx.serialization.json.JsonPrimitive).content)
            assertFalse(parsed.containsKey("injected"))
        }
}
