package dev.zophop.domain.engine

import dev.zophop.domain.engine.executors.CompanionNotificationDispatchRequest
import dev.zophop.domain.engine.executors.CompanionNotificationDispatchResult
import dev.zophop.domain.engine.executors.CompanionNotificationDispatcher
import dev.zophop.domain.engine.executors.CompanionNotificationExecutor
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutionResult
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionNotificationExecutorTest {
    @After
    fun tearDown() {
        CompanionNotificationDispatcher.handler = null
    }

    @Test
    fun `execute headless returns success when dispatcher is unset and appContext is null`() =
        runTest {
            CompanionNotificationDispatcher.handler = null
            val executor = CompanionNotificationExecutor()
            val node =
                WorkflowNode(
                    id = "c1",
                    name = "Notify Laptop",
                    type = NodeType.COMPANION_NOTIFICATION_ACTION,
                    configJson = """{"targetPeerId":"ALL","title":"OTP from ${'$'}{sender}","body":"Your code is ${'$'}{code}"}""",
                )
            val ctx = ExecutionContext(mapOf("sender" to "Bank", "code" to "482910"))

            val result = executor.execute(node, ctx, null)

            assertTrue(result is NodeExecutionResult.Success)
            val success = result as NodeExecutionResult.Success
            assertEquals("HEADLESS", ctx.getString("companion_status", ""))
            assertTrue(success.logMessage.contains("OTP from Bank"))
        }

    @Test
    fun `execute interpolates fields and dispatches to selected companion peer`() =
        runTest {
            var captured: CompanionNotificationDispatchRequest? = null
            CompanionNotificationDispatcher.handler = { req ->
                captured = req
                CompanionNotificationDispatchResult(
                    ok = true,
                    deliveredTargets = listOf("MacBook Pro"),
                )
            }

            val executor = CompanionNotificationExecutor()
            val node =
                WorkflowNode(
                    id = "c2",
                    name = "Notify MacBook",
                    type = NodeType.COMPANION_NOTIFICATION_ACTION,
                    configJson = """{"targetPeerId":"peer-mac-1","title":"New OTP","body":"Code ${'$'}{code} from ${'$'}{sender}","otpCode":"${'$'}{code}","playSound":"false"}""",
                )
            val ctx =
                ExecutionContext(
                    mapOf(
                        "sender" to "Acme",
                        "code" to "918273",
                        "workflowId" to "wf-otp",
                        "workflowName" to "OTP Forwarder",
                    ),
                )

            val result = executor.execute(node, ctx, null)

            assertTrue(result is NodeExecutionResult.Success)
            assertEquals("SENT", ctx.getString("companion_status", ""))
            assertEquals("1", ctx.getString("companion_target_count", ""))
            assertEquals("MacBook Pro", ctx.getString("companion_targets", ""))

            assertEquals("peer-mac-1", captured?.targetPeerId)
            assertEquals("New OTP", captured?.title)
            assertEquals("Code 918273 from Acme", captured?.body)
            assertEquals("918273", captured?.otpCode)
            assertFalse(captured?.playSound ?: true)
            assertEquals("wf-otp", captured?.workflowId)
            assertEquals("OTP Forwarder", captured?.workflowName)
        }

    @Test
    fun `execute returns failure when dispatcher reports delivery error`() =
        runTest {
            CompanionNotificationDispatcher.handler = {
                CompanionNotificationDispatchResult(
                    ok = false,
                    error = "No active linked companion devices",
                )
            }

            val executor = CompanionNotificationExecutor()
            val node =
                WorkflowNode(
                    id = "c3",
                    name = "Notify",
                    type = NodeType.COMPANION_NOTIFICATION_ACTION,
                    configJson = """{"targetPeerId":"ALL","title":"Alert","body":"Test"}""",
                )

            val result = executor.execute(node, ExecutionContext(), null)

            assertTrue(result is NodeExecutionResult.Failed)
            assertEquals("No active linked companion devices", (result as NodeExecutionResult.Failed).reason)
        }
}
