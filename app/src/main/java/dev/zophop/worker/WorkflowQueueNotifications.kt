package dev.zophop.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.NodeStepState
import dev.zophop.domain.engine.WorkflowNotificationFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

internal object WorkflowQueueNotifications {
    private val countdownClearJobs = ConcurrentHashMap<Int, Pair<Any, Job>>()

    internal fun cancelCountdownClearJob(notifId: Int) {
        countdownClearJobs.remove(notifId)?.second?.cancel()
    }

    internal fun notificationIdFor(
        workflowId: String,
        executionId: String,
    ): Int =
        if (executionId.isNotBlank()) {
            "$workflowId:$executionId".hashCode()
        } else {
            workflowId.hashCode()
        }

    private fun ensureExecutionNotificationChannel(nm: NotificationManager): String {
        val channelId = "zophop_execution_channel"
        val channel =
            NotificationChannel(
                channelId,
                "Workflow Updates",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows live progress, retry timers, and alerts for your workflows"
                setShowBadge(false)
            }
        nm.createNotificationChannel(channel)
        return channelId
    }

    private fun buildOpenAppPendingIntent(
        context: Context,
        workflowId: String,
        notifId: Int,
    ): PendingIntent {
        val openAppIntent =
            Intent().apply {
                setClassName(context, "dev.zophop.ui.MainActivity")
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_workflow_id", workflowId)
                putExtra("notification_id", notifId)
                putExtra("show_active_execution", true)
            }
        return PendingIntent.getActivity(
            context,
            notifId + 1000,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildCancelPendingIntent(
        context: Context,
        workflowId: String,
        executionId: String,
        notifId: Int,
    ): PendingIntent {
        val cancelIntent =
            Intent().apply {
                setClassName(context, "dev.zophop.receiver.WorkflowCancelReceiver")
                action = "dev.zophop.ACTION_CANCEL_WORKFLOW"
                putExtra("workflow_id", workflowId)
                if (executionId.isNotBlank()) {
                    putExtra("execution_id", executionId)
                }
                putExtra("notification_id", notifId)
            }
        return PendingIntent.getBroadcast(
            context,
            notifId,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    @Suppress("LongParameterList")
    fun postQueuedRetryCountdownNotification(
        context: Context?,
        workflowId: String,
        executionId: String,
        workflowName: String,
        nextRetryAtMs: Long,
        attemptNumber: Int = 0,
        reason: String? = null,
        showNotifications: Boolean,
        scope: CoroutineScope,
    ) {
        val nm = context?.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notifId = notificationIdFor(workflowId, executionId)
        cancelCountdownClearJob(notifId)
        if (!showNotifications) {
            nm.cancel(notifId)
        } else {
            notifyQueuedRetryCountdown(
                nm = nm,
                context = context,
                workflowId = workflowId,
                executionId = executionId,
                notifId = notifId,
                workflowName = workflowName,
                nextRetryAtMs = nextRetryAtMs,
                attemptNumber = attemptNumber,
                reason = reason,
                scope = scope,
            )
        }
    }

    @Suppress("LongParameterList")
    private fun buildQueuedNotificationBuilder(
        context: Context,
        channelId: String,
        workflowName: String,
        contentText: String,
        pendingOpenIntent: PendingIntent,
        pendingCancelIntent: PendingIntent,
        attemptNumber: Int,
    ): NotificationCompat.Builder {
        val builder =
            NotificationCompat
                .Builder(context, channelId)
                .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
                .setContentTitle(workflowName)
                .setContentText(contentText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pendingOpenIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", pendingCancelIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setAutoCancel(false)
                .setUsesChronometer(false)
                .setChronometerCountDown(false)
                .setShowWhen(false)

        WorkflowNotificationFormatter.formatRetrySubText(attemptNumber)?.let {
            builder.setSubText(it)
        }
        return builder
    }

    @Suppress("LongParameterList")
    private fun notifyQueuedRetryCountdown(
        nm: NotificationManager,
        context: Context,
        workflowId: String,
        executionId: String,
        notifId: Int,
        workflowName: String,
        nextRetryAtMs: Long,
        attemptNumber: Int,
        reason: String?,
        scope: CoroutineScope,
    ) {
        cancelCountdownClearJob(notifId)
        val channelId = ensureExecutionNotificationChannel(nm)
        val pendingOpenIntent = buildOpenAppPendingIntent(context, workflowId, notifId)
        val pendingCancelIntent = buildCancelPendingIntent(context, workflowId, executionId, notifId)

        val nowMs = System.currentTimeMillis()
        val remainingMs = nextRetryAtMs - nowMs
        val contentText =
            if (remainingMs > 1_000L) {
                WorkflowNotificationFormatter.formatQueuedRetryStatus(reason)
            } else {
                "Trying again soon..."
            }
        val builder =
            buildQueuedNotificationBuilder(
                context = context,
                channelId = channelId,
                workflowName = workflowName,
                contentText = contentText,
                pendingOpenIntent = pendingOpenIntent,
                pendingCancelIntent = pendingCancelIntent,
                attemptNumber = attemptNumber,
            )

        if (remainingMs > 1_000L) {
            builder
                .setWhen(nextRetryAtMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setTimeoutAfter(remainingMs)
            val clearToken = Any()
            val clearDelayMs = (remainingMs - 400L).coerceAtLeast(0L)
            val clearJob =
                scope.launch {
                    delay(clearDelayMs.milliseconds)
                    val isStillCurrent = countdownClearJobs[notifId]?.first === clearToken
                    if (isActive && isStillCurrent) {
                        countdownClearJobs.remove(notifId)
                        val settledBuilder =
                            buildQueuedNotificationBuilder(
                                context = context,
                                channelId = channelId,
                                workflowName = workflowName,
                                contentText = "Trying again soon...",
                                pendingOpenIntent = pendingOpenIntent,
                                pendingCancelIntent = pendingCancelIntent,
                                attemptNumber = attemptNumber,
                            )
                        try {
                            nm.notify(notifId, settledBuilder.build())
                        } catch (_: SecurityException) {
                        }
                    }
                }
            countdownClearJobs[notifId] = clearToken to clearJob
        }
        try {
            nm.notify(notifId, builder.build())
        } catch (_: SecurityException) {
        }
    }

    @Suppress("LongParameterList")
    fun postCheckingAgainNotification(
        context: Context?,
        workflowId: String,
        executionId: String,
        workflowName: String,
        attemptNumber: Int = 0,
        showNotifications: Boolean,
    ) {
        if (!showNotifications || context == null) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notifId = notificationIdFor(workflowId, executionId)
        cancelCountdownClearJob(notifId)
        val channelId = ensureExecutionNotificationChannel(nm)
        val pendingOpenIntent = buildOpenAppPendingIntent(context, workflowId, notifId)
        val pendingCancelIntent = buildCancelPendingIntent(context, workflowId, executionId, notifId)
        val text = WorkflowNotificationFormatter.formatCheckingAgainStatus(workflowName)
        val builder =
            buildQueuedNotificationBuilder(
                context = context,
                channelId = channelId,
                workflowName = workflowName,
                contentText = text,
                pendingOpenIntent = pendingOpenIntent,
                pendingCancelIntent = pendingCancelIntent,
                attemptNumber = attemptNumber,
            )
        try {
            nm.notify(notifId, builder.build())
        } catch (_: SecurityException) {
        }
    }

    @Suppress("LongParameterList")
    fun postTerminalFailureNotificationIfNeeded(
        context: Context?,
        workflowId: String,
        executionId: String,
        workflowName: String,
        status: String,
        errorReason: String?,
        steps: List<NodeExecutionStep>,
        showNotifications: Boolean,
        reachableNodeIds: Set<String>? = null,
        hasPendingQueue: Boolean = false,
    ) {
        val nm = context?.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notifId = notificationIdFor(workflowId, executionId)
        cancelCountdownClearJob(notifId)

        val isTerminalFailureStatus = status == "FAILED" || status == "PRECONDITION_FAILED"
        val relevantSteps =
            if (reachableNodeIds != null) {
                steps.filter { it.nodeId in reachableNodeIds }
            } else {
                steps
            }
        val hasIncompleteOrWaitingSteps =
            relevantSteps.any {
                it.state == NodeStepState.PENDING ||
                    it.state == NodeStepState.EXECUTING ||
                    it.isQueueWaiting
            }
        val shouldSuppress =
            !showNotifications ||
                !isTerminalFailureStatus ||
                hasPendingQueue ||
                hasIncompleteOrWaitingSteps
        if (shouldSuppress) {
            nm.cancel(notifId)
        } else {
            notifyTerminalFailure(nm, context, workflowId, notifId, workflowName, errorReason)
        }
    }

    private fun notifyTerminalFailure(
        nm: NotificationManager,
        context: Context,
        workflowId: String,
        notifId: Int,
        workflowName: String,
        errorReason: String?,
    ) {
        val channelId = ensureExecutionNotificationChannel(nm)
        val pendingOpenIntent = buildOpenAppPendingIntent(context, workflowId, notifId)
        val content = WorkflowNotificationFormatter.formatTerminalFailureMessage(errorReason)

        try {
            val notification =
                NotificationCompat
                    .Builder(context, channelId)
                    .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
                    .setContentTitle(workflowName)
                    .setContentText(content)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(content))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true)
                    .setContentIntent(pendingOpenIntent)
                    .setOngoing(false)
                    .setOnlyAlertOnce(true)
                    .setProgress(0, 0, false)
                    .clearActions()
                    .setTimeoutAfter(5_000L)
                    .build()
            nm.notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }
}
