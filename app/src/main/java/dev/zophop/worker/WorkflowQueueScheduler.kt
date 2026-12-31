package dev.zophop.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.Workflow
import java.util.concurrent.TimeUnit

internal object WorkflowQueueScheduler {
    private const val TAG = "WorkflowQueueScheduler"
    private const val ALARM_REQUEST_CODE = 48120
    private const val BASE_RETRY_BACKOFF_MS = 10_000L

    private val HARDWARE_LOCAL_PRECONDITIONS =
        setOf(
            Precondition.BatteryCheck::class,
            Precondition.GpsCheck::class,
            Precondition.SimCheck::class,
            Precondition.ChainCheck::class,
        )
    private val NETWORK_NODE_TYPES =
        setOf(
            NodeType.HTTP_ACTION,
            NodeType.NTFY_ACTION,
            NodeType.GOTIFY_ACTION,
            NodeType.P2P_MESSAGE_ACTION,
            NodeType.COMPANION_NOTIFICATION_ACTION,
        )

    fun requiresNetworkConstraint(
        workflow: Workflow,
        failedNodeId: String? = null,
    ): Boolean {
        val relevantNodes =
            if (!failedNodeId.isNullOrBlank()) {
                workflow.nodes.filter { it.id == failedNodeId }.ifEmpty { workflow.nodes }
            } else {
                workflow.nodes
            }
        val enabledPrecs = relevantNodes.flatMap { it.preconditions }.filter { it.isEnabled }
        if (enabledPrecs.any { it::class in HARDWARE_LOCAL_PRECONDITIONS }) {
            return false
        }
        val hasNetworkPrec =
            enabledPrecs.any {
                it is Precondition.InternetCheck ||
                    it is Precondition.HealthCheck ||
                    it is Precondition.VpnCheck
            }
        val hasNetworkNode =
            relevantNodes.any { node ->
                node.type in NETWORK_NODE_TYPES ||
                    node.type.contains("HTTP", ignoreCase = true) ||
                    node.type.contains("WEBHOOK", ignoreCase = true) ||
                    node.type.contains("P2P_MESSAGE_ACTION", ignoreCase = true)
            }
        return hasNetworkPrec || hasNetworkNode
    }

    fun scheduleWorkManagerRetry(
        context: Context,
        initialDelayMs: Long = 0L,
        replaceExisting: Boolean = false,
        requiresNetwork: Boolean = false,
    ) {
        val appCtx = context.applicationContext ?: context
        runCatching {
            val wm = WorkManager.getInstance(appCtx)
            val constraintsBuilder = Constraints.Builder()
            if (requiresNetwork) {
                constraintsBuilder.setRequiredNetworkType(NetworkType.CONNECTED)
            }
            val builder =
                OneTimeWorkRequestBuilder<DeliveryWorker>()
                    .setConstraints(constraintsBuilder.build())
                    .setInputData(workDataOf(DeliveryWorker.KEY_QUEUE_MODE to DeliveryWorker.MODE_WORKFLOW_QUEUE))
                    .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        BASE_RETRY_BACKOFF_MS,
                        TimeUnit.MILLISECONDS,
                    )
            if (initialDelayMs > 0L) {
                builder.setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            }
            val policy = if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            wm.enqueueUniqueWork(WorkflowQueueManager.WORK_NAME, policy, builder.build())
        }
    }

    fun scheduleAlarmRetry(
        context: Context,
        triggerAtMs: Long,
    ) {
        val appCtx = context.applicationContext ?: context
        runCatching {
            val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent =
                Intent().apply {
                    setClassName(appCtx, "dev.zophop.receiver.QueueRetryReceiver")
                    action = "dev.zophop.ACTION_RETRY_QUEUED_WORKFLOWS"
                }
            val pi =
                PendingIntent.getBroadcast(
                    appCtx,
                    ALARM_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            val safeTriggerAtMs = maxOf(triggerAtMs, System.currentTimeMillis() + 1_000L)
            val canScheduleExact =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    am.canScheduleExactAlarms()
            if (canScheduleExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTriggerAtMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTriggerAtMs, pi)
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to schedule alarm retry: ${e.message}", e)
        }
    }

    fun cancelAlarmRetry(context: Context) {
        val appCtx = context.applicationContext ?: context
        runCatching {
            val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent =
                Intent().apply {
                    setClassName(appCtx, "dev.zophop.receiver.QueueRetryReceiver")
                    action = "dev.zophop.ACTION_RETRY_QUEUED_WORKFLOWS"
                }
            val pi =
                PendingIntent.getBroadcast(
                    appCtx,
                    ALARM_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
    }

    fun scheduleRetryWakeup(
        context: Context,
        delayMs: Long,
        requiresNetwork: Boolean = false,
        replaceExistingWorkManager: Boolean = true,
    ) {
        val safeDelayMs = delayMs.coerceAtLeast(1_000L)
        scheduleAlarmRetry(context, System.currentTimeMillis() + safeDelayMs)
        if (replaceExistingWorkManager) {
            scheduleWorkManagerRetry(
                context = context,
                initialDelayMs = safeDelayMs,
                replaceExisting = true,
                requiresNetwork = requiresNetwork,
            )
        }
    }
}
