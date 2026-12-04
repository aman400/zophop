package dev.zophop.worker

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.zophop.data.DatabaseEncryption
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.ExecutionContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

@Serializable
data class PendingExecutionContextRecord(
    val workflowId: String,
    val variables: Map<String, String> = emptyMap(),
    val booleanVariables: Map<String, Boolean> = emptyMap(),
    val longVariables: Map<String, Long> = emptyMap(),
    val queueDeadlineMs: Long? = null,
    val retryAttemptCount: Int = 0,
    val nextRetryAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

class PendingExecutionContextStore(
    context: Context,
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun saveContext(
        executionId: String,
        workflowId: String,
        context: ExecutionContext,
        queueDeadlineMs: Long? = null,
        retryAttemptCount: Int = 0,
        nextRetryAtMs: Long = 0L,
    ) {
        val stringVars = mutableMapOf<String, String>()
        val boolVars = mutableMapOf<String, Boolean>()
        val longVars = mutableMapOf<String, Long>()
        var detectedDeadline: Long? = queueDeadlineMs

        for ((key, value) in context.getAll()) {
            when {
                key == "_queue_deadline_ms" && value is Number -> {
                    detectedDeadline = detectedDeadline ?: value.toLong()
                }
                value is Boolean -> boolVars[key] = value
                value is Int || value is Long -> longVars[key] = (value as Number).toLong()
                else -> stringVars[key] = value.toString()
            }
        }

        val record =
            PendingExecutionContextRecord(
                workflowId = workflowId,
                variables = stringVars,
                booleanVariables = boolVars,
                longVariables = longVars,
                queueDeadlineMs = detectedDeadline,
                retryAttemptCount = retryAttemptCount,
                nextRetryAtMs = nextRetryAtMs,
                updatedAtMs = System.currentTimeMillis(),
            )
        persistRecord(executionId, record)
    }

    @Synchronized
    fun getRecord(executionId: String): PendingExecutionContextRecord? {
        val stored = prefs.getString(keyFor(executionId), null) ?: return null
        val decrypted = DatabaseEncryption.decrypt(stored)
        return try {
            AppJson.decodeFromString<PendingExecutionContextRecord>(decrypted)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    @Synchronized
    fun restoreExecutionContext(
        executionId: String,
        fallbackDefaults: Map<String, Any> = emptyMap(),
    ): ExecutionContext {
        val merged = LinkedHashMap<String, Any>(fallbackDefaults)
        val record = getRecord(executionId)
        if (record != null) {
            merged.putAll(record.variables)
            merged.putAll(record.booleanVariables)
            merged.putAll(record.longVariables)
            record.queueDeadlineMs?.let { merged["_queue_deadline_ms"] = it }
        }
        return ExecutionContext(merged)
    }

    @Synchronized
    fun saveContextPreservingSchedule(
        executionId: String,
        workflowId: String,
        context: ExecutionContext,
    ) {
        val existing = getRecord(executionId)
        saveContext(
            executionId = executionId,
            workflowId = workflowId,
            context = context,
            queueDeadlineMs = existing?.queueDeadlineMs,
            retryAttemptCount = existing?.retryAttemptCount ?: 0,
            nextRetryAtMs = existing?.nextRetryAtMs ?: 0L,
        )
    }

    @Synchronized
    fun copyContext(
        sourceExecutionId: String,
        targetExecutionId: String,
        workflowId: String,
        fallbackContext: ExecutionContext,
        queueDeadlineMs: Long? = null,
        retryAttemptCount: Int = 0,
        nextRetryAtMs: Long = 0L,
    ) {
        val existing = getRecord(sourceExecutionId)
        if (existing != null) {
            val copied =
                existing.copy(
                    workflowId = workflowId,
                    queueDeadlineMs = queueDeadlineMs ?: existing.queueDeadlineMs,
                    retryAttemptCount = retryAttemptCount,
                    nextRetryAtMs = nextRetryAtMs,
                    updatedAtMs = System.currentTimeMillis(),
                )
            persistRecord(targetExecutionId, copied)
        } else {
            saveContext(
                executionId = targetExecutionId,
                workflowId = workflowId,
                context = fallbackContext,
                queueDeadlineMs = queueDeadlineMs,
                retryAttemptCount = retryAttemptCount,
                nextRetryAtMs = nextRetryAtMs,
            )
        }
    }

    @Synchronized
    fun updateRetrySchedule(
        executionId: String,
        queueDeadlineMs: Long?,
        retryAttemptCount: Int,
        nextRetryAtMs: Long,
    ) {
        val existing = getRecord(executionId) ?: return
        persistRecord(
            executionId,
            existing.copy(
                queueDeadlineMs = queueDeadlineMs ?: existing.queueDeadlineMs,
                retryAttemptCount = retryAttemptCount,
                nextRetryAtMs = nextRetryAtMs,
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
    }

    @Synchronized
    fun remove(executionId: String) {
        prefs.edit { remove(keyFor(executionId)) }
    }

    @Synchronized
    fun removeForWorkflow(workflowId: String) {
        removeNonQueuedForWorkflow(workflowId, emptySet())
    }

    @Synchronized
    fun removeNonQueuedForWorkflow(
        workflowId: String,
        queuedExecutionIds: Set<String>,
    ) {
        val keysToRemove =
            prefs.all.keys.filter { key ->
                if (!key.startsWith(KEY_PREFIX)) return@filter false
                val execId = key.removePrefix(KEY_PREFIX)
                val record = getRecord(execId)
                record?.workflowId == workflowId && execId !in queuedExecutionIds
            }
        if (keysToRemove.isNotEmpty()) {
            prefs.edit {
                keysToRemove.forEach { remove(it) }
            }
        }
    }

    suspend fun pruneMissingLogs(logExists: suspend (String) -> Boolean) {
        val now = System.currentTimeMillis()
        val candidateExecIds =
            synchronized(this) {
                prefs.all.keys
                    .filter { it.startsWith(KEY_PREFIX) }
                    .map { it.removePrefix(KEY_PREFIX) }
            }
        val toRemove = mutableListOf<String>()
        for (execId in candidateExecIds) {
            val record = getRecord(execId)
            val missingInDb = !logExists(execId)
            if (missingInDb && (record == null || now - record.updatedAtMs > ORPHAN_GRACE_MS)) {
                toRemove.add(execId)
            }
        }
        if (toRemove.isNotEmpty()) {
            synchronized(this) {
                prefs.edit {
                    toRemove.forEach { remove(keyFor(it)) }
                }
            }
        }
    }

    private fun persistRecord(
        executionId: String,
        record: PendingExecutionContextRecord,
    ) {
        val json = AppJson.encodeToString(record)
        val encrypted = DatabaseEncryption.encrypt(json)
        prefs.edit { putString(keyFor(executionId), encrypted) }
    }

    private fun keyFor(executionId: String): String = "$KEY_PREFIX$executionId"

    companion object {
        private const val PREFS_NAME = "zophop_pending_execution_contexts"
        private const val KEY_PREFIX = "exec_ctx_"
        private const val ORPHAN_GRACE_MS = 60_000L
    }
}
