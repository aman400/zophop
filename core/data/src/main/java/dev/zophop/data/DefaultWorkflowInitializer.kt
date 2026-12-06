package dev.zophop.data

import android.content.Context
import androidx.core.content.edit
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

class DefaultWorkflowInitializer(
    private val workflowRepository: WorkflowRepository,
    context: Context? = null,
) {
    private val prefs =
        context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()

    @Volatile
    private var hasInitializedInMemory = false

    fun markInitialized() {
        hasInitializedInMemory = true
        prefs?.edit { putBoolean(KEY_INITIALIZED, true) }
    }

    suspend fun checkAndInitialize() {
        mutex.withLock {
            val alreadyInitialized =
                hasInitializedInMemory || (prefs?.getBoolean(KEY_INITIALIZED, false) == true)
            if (!alreadyInitialized) {
                if (workflowRepository.getWorkflowCount() > 0) {
                    markInitialized()
                } else {
                    saveDefaultWorkflow()
                    markInitialized()
                }
            }
        }
    }

    private suspend fun saveDefaultWorkflow() {
        val triggerId = UUID.randomUUID().toString()
        val triggerNode =
            WorkflowNode(
                id = triggerId,
                name = "Manual Action Trigger",
                type = "MANUAL_TRIGGER",
                isEnabled = true,
                configJson = "{}",
            )

        val templateId = UUID.randomUUID().toString()
        val templateNode =
            WorkflowNode(
                id = templateId,
                name = "Message Payload Formatter",
                type = "TEMPLATE_FORMATTER",
                isEnabled = true,
                configJson =
                    buildJsonObject {
                        put("template", "Test Alert Payload: \${body}")
                    }.toString(),
            )

        val actionId = UUID.randomUUID().toString()
        val actionNode =
            WorkflowNode(
                id = actionId,
                name = "Send System Notification",
                type = "SEND_NOTIFICATION_ACTION",
                isEnabled = true,
                configJson =
                    buildJsonObject {
                        put("title", "ZopHop Forwarder Test")
                        put("body", "\${formatted_payload}")
                    }.toString(),
            )

        val defaultWorkflow =
            Workflow(
                id = DEFAULT_WORKFLOW_ID,
                name = "Initial Starter Workflow",
                description = "Default starter workflow for on-demand manual trigger testing and system notification delivery",
                isEnabled = true,
                nodes = listOf(triggerNode, templateNode, actionNode),
                connections =
                    listOf(
                        WorkflowConnection(fromNodeId = triggerId, toNodeId = templateId),
                        WorkflowConnection(fromNodeId = templateId, toNodeId = actionId),
                    ),
            )

        workflowRepository.saveWorkflow(defaultWorkflow)
    }

    companion object {
        const val DEFAULT_WORKFLOW_ID = "default_manual_workflow"
        private const val PREFS_NAME = "zophop_workflow_init_prefs"
        private const val KEY_INITIALIZED = "starter_workflow_initialized"
    }
}
