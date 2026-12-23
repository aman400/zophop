package dev.zophop.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowDao {
    @Query("SELECT * FROM workflows ORDER BY createdAt DESC, id ASC")
    fun getAllWorkflowsFlow(): Flow<List<WorkflowEntity>>

    @Query("SELECT * FROM workflows WHERE isEnabled = 1 ORDER BY createdAt DESC, id ASC")
    suspend fun getActiveWorkflows(): List<WorkflowEntity>

    @Query("SELECT * FROM workflows WHERE id = :id")
    suspend fun getWorkflowById(id: String): WorkflowEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateWorkflow(workflow: WorkflowEntity)

    @Query("DELETE FROM workflows WHERE id = :id")
    suspend fun deleteWorkflowById(id: String)

    @Query("SELECT COUNT(*) FROM workflows")
    suspend fun getWorkflowCount(): Int

    // Execution logs
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExecutionLog(log: WorkflowExecutionLogEntity)

    @Query("SELECT * FROM workflow_execution_logs WHERE id = :id")
    suspend fun getExecutionLogById(id: String): WorkflowExecutionLogEntity?

    @Query("SELECT * FROM workflow_execution_logs ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentExecutionLogsFlow(limit: Int = 50): Flow<List<WorkflowExecutionLogEntity>>

    @Query("SELECT * FROM workflow_execution_logs WHERE workflowId = :workflowId ORDER BY timestamp DESC LIMIT :limit")
    fun getLogsForWorkflowFlow(
        workflowId: String,
        limit: Int = 50,
    ): Flow<List<WorkflowExecutionLogEntity>>

    @Query("SELECT * FROM workflow_execution_logs WHERE status = 'QUEUED' ORDER BY timestamp ASC")
    fun getQueuedWorkflowLogsFlow(): Flow<List<WorkflowExecutionLogEntity>>

    @Query("SELECT * FROM workflow_execution_logs WHERE status = 'QUEUED' ORDER BY timestamp ASC")
    suspend fun getQueuedWorkflowLogs(): List<WorkflowExecutionLogEntity>

    @Query("SELECT * FROM workflow_execution_logs WHERE status = 'RUNNING' ORDER BY timestamp ASC")
    suspend fun getRunningWorkflowLogs(): List<WorkflowExecutionLogEntity>

    @Query("DELETE FROM workflow_execution_logs WHERE id = :id")
    suspend fun deleteExecutionLogById(id: String)

    @Query("DELETE FROM workflow_execution_logs WHERE workflowId = :workflowId AND status != 'QUEUED'")
    suspend fun clearLogsForWorkflow(workflowId: String)

    @Query(
        "DELETE FROM workflow_execution_logs " +
            "WHERE status NOT IN ('QUEUED', 'RUNNING') " +
            "AND id NOT IN (" +
            "SELECT id FROM workflow_execution_logs " +
            "WHERE status NOT IN ('QUEUED', 'RUNNING') " +
            "ORDER BY timestamp DESC LIMIT :keepCount" +
            ")",
    )
    suspend fun purgeOldTerminalExecutionLogs(keepCount: Int = 100)

    @Query("DELETE FROM workflow_execution_logs")
    suspend fun clearAllExecutionLogs()
}
