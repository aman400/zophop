package dev.zophop.data

import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowNode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowRepositoryTest {
    private class FakeWorkflowDao : WorkflowDao {
        val workflows = mutableMapOf<String, WorkflowEntity>()
        val logs = mutableListOf<WorkflowExecutionLogEntity>()

        override fun getAllWorkflowsFlow() = flowOf(workflows.values.toList())

        override suspend fun getActiveWorkflows(): List<WorkflowEntity> = workflows.values.filter { it.isEnabled }

        override suspend fun getWorkflowById(id: String): WorkflowEntity? = workflows[id]

        override suspend fun insertOrUpdateWorkflow(workflow: WorkflowEntity) {
            workflows[workflow.id] = workflow
        }

        override suspend fun deleteWorkflowById(id: String) {
            workflows.remove(id)
        }

        override suspend fun getWorkflowCount(): Int = workflows.size

        override suspend fun insertExecutionLog(log: WorkflowExecutionLogEntity) {
            logs.add(log)
        }

        override suspend fun getExecutionLogById(id: String): WorkflowExecutionLogEntity? = logs.find { it.id == id }

        override fun getRecentExecutionLogsFlow(limit: Int) = flowOf(logs.takeLast(limit))

        override fun getLogsForWorkflowFlow(
            workflowId: String,
            limit: Int,
        ) = flowOf(logs.filter { it.workflowId == workflowId }.takeLast(limit))

        override fun getQueuedWorkflowLogsFlow() =
            flowOf(logs.filter { it.status == "QUEUED" }.sortedBy { it.timestamp })

        override suspend fun getQueuedWorkflowLogs() =
            logs.filter { it.status == "QUEUED" }.sortedBy { it.timestamp }

        override suspend fun getRunningWorkflowLogs() =
            logs.filter { it.status == "RUNNING" }.sortedBy { it.timestamp }

        override suspend fun deleteExecutionLogById(id: String) {
            logs.removeAll { it.id == id }
        }

        override suspend fun clearLogsForWorkflow(workflowId: String) {
            logs.removeAll { it.workflowId == workflowId && it.status != "QUEUED" }
        }

        override suspend fun purgeOldTerminalExecutionLogs(keepCount: Int) {
            val keepIds =
                logs
                    .filter { it.status != "QUEUED" && it.status != "RUNNING" }
                    .sortedByDescending { it.timestamp }
                    .take(keepCount)
                    .map { it.id }
                    .toSet()
            logs.removeAll { it.status != "QUEUED" && it.status != "RUNNING" && it.id !in keepIds }
        }

        override suspend fun clearAllExecutionLogs() {
            logs.clear()
        }
    }

    @Test
    fun testWorkflowCrudOperations() =
        runTest {
            val fakeDao = FakeWorkflowDao()
            val repo = RoomWorkflowRepository(fakeDao)

            val workflow =
                Workflow(
                    id = "wf_1",
                    name = "SMS Forwarder Workflow",
                    description = "Forwards OTP SMS",
                    isEnabled = true,
                    nodes = listOf(WorkflowNode("n1", "SMS", NodeType.SMS_TRIGGER)),
                )

            repo.saveWorkflow(workflow)

            val saved = repo.getWorkflowById("wf_1")
            assertNotNull(saved)
            assertEquals("SMS Forwarder Workflow", saved?.name)
            assertTrue(saved?.isEnabled == true)

            val allWorkflows = repo.getAllWorkflowsFlow().first()
            assertEquals(1, allWorkflows.size)

            val active = repo.getActiveWorkflows()
            assertEquals(1, active.size)

            // Disable workflow
            repo.setWorkflowEnabled("wf_1", false)
            val disabled = repo.getWorkflowById("wf_1")
            assertEquals(false, disabled?.isEnabled)
            assertTrue(repo.getActiveWorkflows().isEmpty())

            // Delete workflow
            repo.deleteWorkflow("wf_1")
            assertNull(repo.getWorkflowById("wf_1"))
            assertEquals(0, repo.getWorkflowCount())
        }

    @Test
    fun testExecutionLogOperations() =
        runTest {
            val fakeDao = FakeWorkflowDao()
            val repo = RoomWorkflowRepository(fakeDao)

            val log1 =
                WorkflowExecutionLogEntity(
                    id = "log_1",
                    workflowId = "wf_1",
                    status = "SUCCESS",
                    logs = "Node 1 executed successfully",
                    timestamp = System.currentTimeMillis(),
                )
            val log2 =
                WorkflowExecutionLogEntity(
                    id = "log_2",
                    workflowId = "wf_2",
                    status = "FAILED",
                    logs = "Precondition failed",
                    errorReason = "Network offline",
                    timestamp = System.currentTimeMillis(),
                )

            repo.saveExecutionLog(log1)
            repo.saveExecutionLog(log2)

            val recentLogs = repo.getRecentExecutionLogsFlow(50).first()
            assertEquals(2, recentLogs.size)

            val wf1Logs = repo.getLogsForWorkflowFlow("wf_1", 50).first()
            assertEquals(1, wf1Logs.size)
            assertEquals("log_1", wf1Logs[0].id)

            val queuedLog =
                WorkflowExecutionLogEntity(
                    id = "log_queued_1",
                    workflowId = "wf_1",
                    status = "QUEUED",
                    logs = "Waiting for preconditions",
                    timestamp = System.currentTimeMillis(),
                )
            repo.saveExecutionLog(queuedLog)

            repo.clearLogsForWorkflow("wf_1")
            val wf1LogsAfterClear = repo.getLogsForWorkflowFlow("wf_1", 50).first()
            assertEquals(1, wf1LogsAfterClear.size)
            assertEquals("log_queued_1", wf1LogsAfterClear[0].id)
            assertEquals(2, repo.getRecentExecutionLogsFlow(50).first().size)
        }

    @Test
    fun testQueuedLogsOrderedFifoAndPurgePreservesQueuedAndRunningLogs() =
        runTest {
            val fakeDao = FakeWorkflowDao()
            val repo = RoomWorkflowRepository(fakeDao)

            repo.saveExecutionLog(WorkflowExecutionLogEntity("q_late", "wf_1", "QUEUED", logs = "[]", timestamp = 3000L))
            repo.saveExecutionLog(WorkflowExecutionLogEntity("q_early", "wf_1", "QUEUED", logs = "[]", timestamp = 1000L))
            repo.saveExecutionLog(WorkflowExecutionLogEntity("run_1", "wf_1", "RUNNING", logs = "[]", timestamp = 2000L))
            repo.saveExecutionLog(WorkflowExecutionLogEntity("term_old", "wf_1", "SUCCESS", logs = "[]", timestamp = 500L))
            repo.saveExecutionLog(WorkflowExecutionLogEntity("term_new", "wf_1", "FAILED", logs = "[]", timestamp = 4000L))

            val queued = repo.getQueuedWorkflowLogs()
            assertEquals(listOf("q_early", "q_late"), queued.map { it.id })

            repo.purgeOldTerminalExecutionLogs(keepCount = 1)
            assertNull(repo.getExecutionLogById("term_old"))
            assertNotNull(repo.getExecutionLogById("term_new"))
            assertNotNull(repo.getExecutionLogById("q_early"))
            assertNotNull(repo.getExecutionLogById("q_late"))
            assertNotNull(repo.getExecutionLogById("run_1"))
        }

    @Test
    fun testExecutionLogsEncryptedAtRestAndLegacyPlaintextReadable() =
        runTest {
            val fakeDao = FakeWorkflowDao()
            val repo = RoomWorkflowRepository(fakeDao)

            repo.saveExecutionLog(
                WorkflowExecutionLogEntity(
                    id = "log_enc",
                    workflowId = "wf_1",
                    status = "FAILED",
                    logs = "HTTP response secret_body_123",
                    errorReason = "Auth failed for bearer_999",
                ),
            )
            // Legacy unencrypted row already in SQLite prior to upgrade
            fakeDao.insertExecutionLog(
                WorkflowExecutionLogEntity(
                    id = "log_legacy",
                    workflowId = "wf_1",
                    status = "SUCCESS",
                    logs = "Legacy plaintext log line",
                    errorReason = null,
                ),
            )

            val rawEnc = fakeDao.getExecutionLogById("log_enc")!!
            assertTrue(DatabaseEncryption.isEncrypted(rawEnc.logs))
            assertTrue(DatabaseEncryption.isEncrypted(rawEnc.errorReason!!))
            assertTrue(!rawEnc.logs.contains("secret_body_123"))

            val decrypted = repo.getExecutionLogById("log_enc")!!
            assertEquals("HTTP response secret_body_123", decrypted.logs)
            assertEquals("Auth failed for bearer_999", decrypted.errorReason)

            val legacyDecrypted = repo.getExecutionLogById("log_legacy")!!
            assertEquals("Legacy plaintext log line", legacyDecrypted.logs)
        }
}
