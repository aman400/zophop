package dev.zophop.domain.engine

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

class ExecutionJobRegistryTest {
    @After
    fun tearDown() {
        ExecutionJobRegistry.cancelAllJobs()
    }

    @Test
    fun testRegisterAndCancelJob() =
        runTest {
            val workflowId = "wf-test-101"
            val job =
                launch {
                    delay(10000L.milliseconds)
                }

            ExecutionJobRegistry.registerJob(workflowId, job)
            assertTrue(ExecutionJobRegistry.isJobRunning(workflowId))

            val cancelled = ExecutionJobRegistry.cancelJob(workflowId)
            assertTrue(cancelled)
            assertFalse(ExecutionJobRegistry.isJobRunning(workflowId))
            assertTrue(job.isCancelled)
        }

    @Test
    fun testCancelAllJobs() =
        runTest {
            val job1 = launch { delay(10000L.milliseconds) }
            val job2 = launch { delay(10000L.milliseconds) }

            ExecutionJobRegistry.registerJob("wf-1", job1)
            ExecutionJobRegistry.registerJob("wf-2", job2)

            assertTrue(ExecutionJobRegistry.isJobRunning("wf-1"))
            assertTrue(ExecutionJobRegistry.isJobRunning("wf-2"))

            ExecutionJobRegistry.cancelAllJobs()

            assertFalse(ExecutionJobRegistry.isJobRunning("wf-1"))
            assertFalse(ExecutionJobRegistry.isJobRunning("wf-2"))
            assertTrue(job1.isCancelled)
            assertTrue(job2.isCancelled)
        }

    @Test
    fun testMultipleJobsForSameWorkflow_completingFirstDoesNotEvictActiveSecond() =
        runTest {
            val workflowId = "wf-concurrent"
            val job1 = launch { delay(50L.milliseconds) }
            val job2 = launch { delay(10000L.milliseconds) }

            ExecutionJobRegistry.registerJob(workflowId, job1)
            ExecutionJobRegistry.registerJob(workflowId, job2)
            assertTrue(ExecutionJobRegistry.isJobRunning(workflowId))

            job1.join()
            // job2 is still active so workflow must still be tracked as running
            assertTrue(ExecutionJobRegistry.isJobRunning(workflowId))

            val cancelled = ExecutionJobRegistry.cancelJob(workflowId)
            assertTrue(cancelled)
            assertTrue(job2.isCancelled)
            assertFalse(ExecutionJobRegistry.isJobRunning(workflowId))
        }

    @Test
    fun testExecutionScopedJobs_cancelExecutionJobIsolatesSiblingExecutions() =
        runTest {
            val workflowId = "wf-shared"
            val job1 = launch { delay(10_000L.milliseconds) }
            val job2 = launch { delay(10_000L.milliseconds) }

            ExecutionJobRegistry.registerExecutionJob(workflowId, "EXEC0001", job1)
            ExecutionJobRegistry.registerExecutionJob(workflowId, "EXEC0002", job2)

            assertTrue(ExecutionJobRegistry.isExecutionRunning("EXEC0001"))
            assertTrue(ExecutionJobRegistry.isExecutionRunning("EXEC0002"))
            assertEquals(2, ExecutionJobRegistry.activeExecutionCount())

            val cancelled = ExecutionJobRegistry.cancelExecutionJob("EXEC0001", fallbackWorkflowId = workflowId)
            assertTrue(cancelled)
            assertTrue(job1.isCancelled)
            assertFalse(job2.isCancelled)
            assertFalse(ExecutionJobRegistry.isExecutionRunning("EXEC0001"))
            assertTrue(ExecutionJobRegistry.isExecutionRunning("EXEC0002"))
            assertEquals(1, ExecutionJobRegistry.activeExecutionCount())
        }

    @Test
    fun testExecutionConcurrencyGate_limitsParallelExecutions() =
        runTest {
            val active = AtomicInteger(0)
            val maxObserved = AtomicInteger(0)

            coroutineScope {
                repeat(8) {
                    launch {
                        ExecutionConcurrencyGate.withPermit(maxParallel = { 2 }) {
                            val current = active.incrementAndGet()
                            maxObserved.updateAndGet { prev -> maxOf(prev, current) }
                            delay(25.milliseconds)
                            active.decrementAndGet()
                        }
                    }
                }
            }

            assertTrue("Expected max concurrent <= 2, was ${maxObserved.get()}", maxObserved.get() <= 2)
            assertEquals(0, active.get())
        }

    @Test
    fun testExecutionConcurrencyGate_higherLimitReleaseDoesNotOverWakeLowerLimitWaiters() =
        runTest {
            val highLimitStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
            val releaseHighLimit = kotlinx.coroutines.CompletableDeferred<Unit>()
            val executionOrder = java.util.Collections.synchronizedList(mutableListOf<String>())

            val highLimitJob =
                launch {
                    ExecutionConcurrencyGate.withPermit(maxParallel = { 3 }) {
                        highLimitStarted.complete(Unit)
                        releaseHighLimit.await()
                    }
                }
            highLimitStarted.await()

            val permit1 = ExecutionConcurrencyGate.reservePermit(1)
            val permit2 = ExecutionConcurrencyGate.reservePermit(1)
            val lowJob1 =
                launch {
                    ExecutionConcurrencyGate.withReservedPermit(permit1, maxParallel = { 1 }) {
                        delay(20.milliseconds)
                        executionOrder.add("FIRST")
                    }
                }
            val lowJob2 =
                launch {
                    ExecutionConcurrencyGate.withReservedPermit(permit2, maxParallel = { 1 }) {
                        executionOrder.add("SECOND")
                    }
                }

            releaseHighLimit.complete(Unit)
            highLimitJob.join()
            lowJob1.join()
            lowJob2.join()

            assertEquals(listOf("FIRST", "SECOND"), executionOrder)
        }
}
