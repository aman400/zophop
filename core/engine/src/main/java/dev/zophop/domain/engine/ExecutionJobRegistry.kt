package dev.zophop.domain.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import java.util.concurrent.ConcurrentHashMap

/**
 * Registry for tracking and cancelling active workflow execution jobs at both
 * workflow level and individual execution level.
 */
object ExecutionJobRegistry {
    private val activeJobs = ConcurrentHashMap<String, MutableSet<Job>>()
    private val unscopedJobs = ConcurrentHashMap<String, MutableSet<Job>>()
    private val executionJobs = ConcurrentHashMap<String, Pair<String, Job>>()

    /**
     * Registers an unscoped active execution job for a workflow ID.
     */
    fun registerJob(
        workflowId: String,
        job: Job,
    ) {
        addToSet(activeJobs, workflowId, job)
        addToSet(unscopedJobs, workflowId, job)
        job.invokeOnCompletion {
            removeFromSet(activeJobs, workflowId, job)
            removeFromSet(unscopedJobs, workflowId, job)
        }
    }

    /**
     * Registers an execution-scoped job tied to both [workflowId] and [executionId].
     */
    fun registerExecutionJob(
        workflowId: String,
        executionId: String,
        job: Job,
    ) {
        executionJobs[executionId] = workflowId to job
        addToSet(activeJobs, workflowId, job)
        job.invokeOnCompletion {
            executionJobs.computeIfPresent(executionId) { _, existing ->
                if (existing.second === job) null else existing
            }
            removeFromSet(activeJobs, workflowId, job)
        }
    }

    /**
     * Cancels all active execution jobs for a workflow ID if currently running.
     */
    fun cancelJob(workflowId: String): Boolean {
        unscopedJobs.remove(workflowId)
        val jobs = activeJobs.remove(workflowId) ?: return false
        var cancelledAny = false
        for (job in jobs) {
            executionJobs.entries.removeIf { it.value.second === job }
            if (job.isActive) {
                job.cancel()
                cancelledAny = true
            }
        }
        return cancelledAny
    }

    /**
     * Cancels a specific execution job by [executionId] without disturbing sibling executions
     * of the same workflow. If no execution-scoped job matches [executionId] and
     * [fallbackWorkflowId] has legacy unscoped jobs, cancels those unscoped jobs.
     */
    fun cancelExecutionJob(
        executionId: String,
        fallbackWorkflowId: String? = null,
    ): Boolean {
        val entry = executionJobs.remove(executionId)
        return when {
            entry != null -> {
                val (wfId, job) = entry
                removeFromSet(activeJobs, wfId, job)
                if (job.isActive) {
                    job.cancel()
                    true
                } else {
                    false
                }
            }
            fallbackWorkflowId != null -> cancelLegacyUnscopedJobs(fallbackWorkflowId)
            else -> false
        }
    }

    private fun cancelLegacyUnscopedJobs(workflowId: String): Boolean {
        val legacyJobs = unscopedJobs.remove(workflowId) ?: return false
        var cancelledAny = false
        for (job in legacyJobs) {
            removeFromSet(activeJobs, workflowId, job)
            if (job.isActive) {
                job.cancel()
                cancelledAny = true
            }
        }
        return cancelledAny
    }

    /**
     * Returns true if any execution job is currently active for a workflow ID.
     */
    fun isJobRunning(workflowId: String): Boolean = activeJobs[workflowId]?.any { it.isActive } == true

    /**
     * Returns all active execution IDs associated with [workflowId].
     */
    fun getActiveExecutionIds(workflowId: String): Set<String> =
        executionJobs.entries
            .filter { it.value.first == workflowId && it.value.second.isActive }
            .map { it.key }
            .toSet()

    /**
     * Returns true if a specific [executionId] has an active job.
     */
    fun isExecutionRunning(executionId: String): Boolean = executionJobs[executionId]?.second?.isActive == true

    /**
     * Returns all currently active jobs matching [executionId] or [workflowId].
     */
    fun getActiveJobs(
        workflowId: String,
        executionId: String? = null,
    ): List<Job> {
        val result = linkedSetOf<Job>()
        if (!executionId.isNullOrBlank()) {
            executionJobs[executionId]?.second?.takeIf { it.isActive }?.let { result.add(it) }
        }
        activeJobs[workflowId]?.forEach { job ->
            if (job.isActive) result.add(job)
        }
        return result.toList()
    }

    /**
     * Returns true if [executionId] has an active job OR [workflowId] has an unscoped legacy job.
     */
    fun isExecutionOrLegacyWorkflowRunning(
        executionId: String,
        workflowId: String,
    ): Boolean = isExecutionRunning(executionId) || unscopedJobs[workflowId]?.any { it.isActive } == true

    /**
     * Returns the number of currently active workflow execution jobs across all workflows.
     */
    fun activeExecutionCount(): Int {
        val seen = HashSet<Job>()
        for (jobSet in activeJobs.values) {
            for (job in jobSet) {
                if (job.isActive) seen.add(job)
            }
        }
        return seen.size
    }

    /**
     * Cancels all active workflow execution jobs.
     */
    fun cancelAllJobs() {
        val keys = activeJobs.keys.toList()
        for (key in keys) {
            cancelJob(key)
        }
        executionJobs.clear()
        unscopedJobs.clear()
    }

    private fun addToSet(
        map: ConcurrentHashMap<String, MutableSet<Job>>,
        key: String,
        job: Job,
    ) {
        val jobSet = map.computeIfAbsent(key) { ConcurrentHashMap.newKeySet() }
        jobSet.add(job)
    }

    private fun removeFromSet(
        map: ConcurrentHashMap<String, MutableSet<Job>>,
        key: String,
        job: Job,
    ) {
        map.computeIfPresent(key) { _, existing ->
            existing.remove(job)
            if (existing.isEmpty()) null else existing
        }
    }
}

/**
 * Dynamic coroutine concurrency gate that limits simultaneous workflow executions to the
 * configured `maxParallelExecutions` budget.
 */
object ExecutionConcurrencyGate {
    internal class Waiter(
        val maxParallelLimit: Int,
        val deferred: CompletableDeferred<Unit> = CompletableDeferred(),
        var granted: Boolean = false,
    )

    class Permit private constructor(
        private val waiter: Waiter?,
    ) {
        internal var consumed: Boolean = false

        internal suspend fun await(maxParallel: () -> Int) {
            if (waiter == null) return
            try {
                waiter.deferred.await()
            } catch (e: CancellationException) {
                val wasGranted =
                    synchronized(lock) {
                        waiters.remove(waiter)
                        waiter.granted
                    }
                if (wasGranted) {
                    releasePermit(maxParallel().coerceAtLeast(1))
                }
                throw e
            }
        }

        fun cancelIfUnused(maxParallel: () -> Int) {
            val shouldRelease =
                synchronized(lock) {
                    if (consumed) {
                        false
                    } else {
                        consumed = true
                        if (waiter == null) {
                            true
                        } else {
                            waiters.remove(waiter)
                            waiter.granted
                        }
                    }
                }
            if (shouldRelease) {
                releasePermit(maxParallel().coerceAtLeast(1))
            }
        }

        companion object {
            internal fun create(waiter: Waiter?): Permit = Permit(waiter)
        }
    }

    private val lock = Any()
    private var activeCount: Int = 0
    private val waiters = ArrayDeque<Waiter>()

    fun reservePermit(limit: Int): Permit {
        val safeLimit = limit.coerceAtLeast(1)
        val waiter =
            synchronized(lock) {
                if (activeCount < safeLimit) {
                    activeCount++
                    null
                } else {
                    Waiter(maxParallelLimit = safeLimit).also { waiters.addLast(it) }
                }
            }
        return Permit.create(waiter)
    }

    suspend fun <T> withReservedPermit(
        permit: Permit,
        maxParallel: () -> Int,
        block: suspend () -> T,
    ): T {
        synchronized(lock) {
            permit.consumed = true
        }
        permit.await(maxParallel)
        return try {
            block()
        } finally {
            releasePermit(maxParallel().coerceAtLeast(1))
        }
    }

    suspend fun <T> withPermit(
        maxParallel: () -> Int,
        block: suspend () -> T,
    ): T {
        val permit = reservePermit(maxParallel().coerceAtLeast(1))
        return withReservedPermit(permit, maxParallel, block)
    }

    private fun releasePermit(limit: Int) {
        synchronized(lock) {
            activeCount = (activeCount - 1).coerceAtLeast(0)
            while (waiters.isNotEmpty()) {
                val next = waiters.first()
                val effectiveLimit = minOf(limit, next.maxParallelLimit)
                if (activeCount >= effectiveLimit) break
                waiters.removeFirst()
                if (next.deferred.complete(Unit)) {
                    next.granted = true
                    activeCount++
                }
            }
        }
    }
}
