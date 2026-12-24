package dev.zophop.domain.engine

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.fromContext
import dev.zophop.domain.engine.executors.ChatNotificationDispatchOutcome
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.domain.model.Precondition
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.ExecutionLogFormatter
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.PlatformContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

private val countdownExceptionHandler =
    CoroutineExceptionHandler { _, throwable ->
        Log.w("WorkflowEngine", "Unhandled error in countdown scope: ${throwable.message}", throwable)
    }
private val countdownScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + countdownExceptionHandler)
private val countdownClearJobs = ConcurrentHashMap<Int, Pair<Any, Job>>()

private fun cancelCountdownClearJob(notificationId: Int) {
    countdownClearJobs.remove(notificationId)?.second?.cancel()
}

private fun getNotificationIcon(context: Context): Int =
    context.resources
        .getIdentifier("ic_notification", "drawable", context.packageName)
        .takeIf { it != 0 } ?: android.R.drawable.stat_notify_more

internal actual fun createDefaultExternalPluginLookup(context: PlatformContext?): ExternalNodePluginLookup? {
    val ctx = context ?: return null
    return runCatching {
        val clazz = Class.forName("dev.zophop.domain.engine.plugin.ExternalPluginRegistry")
        clazz.getConstructor(Context::class.java).newInstance(ctx) as? ExternalNodePluginLookup
    }.getOrNull()
}

internal actual fun engineLogI(
    tag: String,
    msg: String,
    throwable: Throwable?,
) {
    if (throwable != null) {
        Log.i(tag, msg, throwable)
    } else {
        Log.i(tag, msg)
    }
}

internal actual fun engineLogW(
    tag: String,
    msg: String,
    throwable: Throwable?,
) {
    if (throwable != null) {
        Log.w(tag, msg, throwable)
    } else {
        Log.w(tag, msg)
    }
}

internal actual fun engineLogD(
    tag: String,
    msg: String,
) {
    Log.d(tag, msg)
}

internal actual fun engineLogE(
    tag: String,
    msg: String,
    throwable: Throwable?,
) {
    if (throwable != null) {
        Log.e(tag, msg, throwable)
    } else {
        Log.e(tag, msg)
    }
}

internal actual fun isEngineWorkflowNotificationsAllowed(context: PlatformContext?): Boolean =
    context?.let {
        runCatching { EncryptedSettingsRepository(it).getSettings().showWorkflowNotifications }.getOrDefault(false)
    } ?: false

internal actual fun isEngineInsecureHttpAllowed(context: PlatformContext?): Boolean =
    context?.let {
        runCatching { EncryptedSettingsRepository(it).getSettings().allowInsecureHttp }.getOrDefault(false)
    } ?: false

@Suppress("LongParameterList")
internal actual fun postWorkflowProgressNotification(
    context: PlatformContext?,
    execContext: ExecutionContext?,
    notificationId: Int,
    workflowName: String,
    statusText: String,
    isFinished: Boolean,
    isSuccess: Boolean,
    isQueued: Boolean,
    isWorkflowComplete: Boolean,
    nextRetryAtMs: Long?,
    subText: String?,
) {
    if (execContext?.get("_suppress_notifications") as? Boolean == true) return
    val showNotif = execContext?.get("show_workflow_notifications") as? Boolean
        ?: isEngineWorkflowNotificationsAllowed(context)
    if (!showNotif || context == null) return

    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    val channelId = "zophop_execution_channel"
    ensureNotificationChannel(nm, channelId)

    val workflowId = execContext?.getString("workflow_id", "") ?: ""
    val executionId = execContext?.getString("execution_id", "") ?: ""
    val openAppIntent =
        Intent().apply {
            setClassName(context, "dev.zophop.ui.MainActivity")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_workflow_id", workflowId)
            putExtra("notification_id", notificationId)
            putExtra("show_active_execution", true)
        }
    val pendingOpenIntent =
        PendingIntent.getActivity(
            context,
            notificationId + 1000,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    val deferFailureNotif = execContext?.get("_defer_failure_notification") as? Boolean == true

    try {
        if (isFinished) {
            showFinishedNotification(
                ctx = context,
                nm = nm,
                channelId = channelId,
                notificationId = notificationId,
                workflowName = workflowName,
                statusText = statusText,
                isSuccess = isSuccess,
                isQueued = isQueued,
                isWorkflowComplete = isWorkflowComplete,
                deferFailureNotification = deferFailureNotif,
                pendingOpenIntent = pendingOpenIntent,
            )
        } else {
            showOngoingNotification(
                ctx = context,
                nm = nm,
                channelId = channelId,
                notificationId = notificationId,
                workflowName = workflowName,
                statusText = statusText,
                workflowId = workflowId,
                executionId = executionId,
                pendingOpenIntent = pendingOpenIntent,
                nextRetryAtMs = nextRetryAtMs,
                subText = subText,
            )
        }
    } catch (_: SecurityException) {
    }
}

internal actual fun cancelWorkflowNotification(
    context: PlatformContext?,
    notificationId: Int,
) {
    cancelCountdownClearJob(notificationId)
    context?.let { ctx ->
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(notificationId)
    }
}

private fun ensureNotificationChannel(
    nm: NotificationManager,
    channelId: String,
) {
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
}

@Suppress("LongParameterList")
private fun showFinishedNotification(
    ctx: Context,
    nm: NotificationManager,
    channelId: String,
    notificationId: Int,
    workflowName: String,
    statusText: String,
    isSuccess: Boolean,
    isQueued: Boolean,
    isWorkflowComplete: Boolean,
    deferFailureNotification: Boolean,
    pendingOpenIntent: PendingIntent,
) {
    cancelCountdownClearJob(notificationId)
    val isCancelled = statusText.contains("Cancelled", ignoreCase = true)
    val isFailureOutcome = !isSuccess && !isCancelled && !isQueued
    if (!isFailureOutcome || deferFailureNotification || !isWorkflowComplete) {
        nm.cancel(notificationId)
        return
    }

    val content = WorkflowNotificationFormatter.formatTerminalFailureMessage(statusText)

    val notification =
        NotificationCompat
            .Builder(ctx, channelId)
            .setSmallIcon(getNotificationIcon(ctx))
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

    nm.notify(notificationId, notification)
}

@Suppress("LongParameterList")
private fun showOngoingNotification(
    ctx: Context,
    nm: NotificationManager,
    channelId: String,
    notificationId: Int,
    workflowName: String,
    statusText: String,
    workflowId: String,
    executionId: String,
    pendingOpenIntent: PendingIntent,
    nextRetryAtMs: Long? = null,
    subText: String? = null,
) {
    cancelCountdownClearJob(notificationId)
    val cancelIntent =
        Intent().apply {
            setClassName(ctx, "dev.zophop.receiver.WorkflowCancelReceiver")
            action = "dev.zophop.ACTION_CANCEL_WORKFLOW"
            putExtra("workflow_id", workflowId)
            if (executionId.isNotBlank()) {
                putExtra("execution_id", executionId)
            }
            putExtra("notification_id", notificationId)
        }
    val pendingCancelIntent =
        PendingIntent.getBroadcast(
            ctx,
            notificationId,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    val rawCleanContent =
        ExecutionLogFormatter.redactSecrets(statusText).lineSequence().firstOrNull()?.trim() ?: "Running..."
    val nowMs = System.currentTimeMillis()
    val remainingMs = if (nextRetryAtMs != null) nextRetryAtMs - nowMs else 0L
    val cleanContent =
        if (nextRetryAtMs != null && remainingMs <= 1_000L) {
            "Checking conditions soon..."
        } else {
            rawCleanContent
        }
    val builder =
        buildOngoingNotificationBuilder(
            ctx = ctx,
            channelId = channelId,
            workflowName = workflowName,
            cleanContent = cleanContent,
            pendingOpenIntent = pendingOpenIntent,
            pendingCancelIntent = pendingCancelIntent,
            subText = subText,
        )

    if (nextRetryAtMs != null && remainingMs > 1_000L) {
        builder
            .setWhen(nextRetryAtMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(remainingMs)
        val clearToken = Any()
        val clearDelayMs = (remainingMs - 400L).coerceAtLeast(0L)
        val clearJob =
            countdownScope.launch {
                delay(clearDelayMs.milliseconds)
                val isStillCurrent = countdownClearJobs[notificationId]?.first === clearToken
                if (isActive && isStillCurrent) {
                    countdownClearJobs.remove(notificationId)
                    val settledBuilder =
                        buildOngoingNotificationBuilder(
                            ctx = ctx,
                            channelId = channelId,
                            workflowName = workflowName,
                            cleanContent = "Checking conditions soon...",
                            pendingOpenIntent = pendingOpenIntent,
                            pendingCancelIntent = pendingCancelIntent,
                            subText = subText,
                        )
                    try {
                        nm.notify(notificationId, settledBuilder.build())
                    } catch (_: SecurityException) {
                    }
                }
            }
        countdownClearJobs[notificationId] = clearToken to clearJob
    }

    nm.notify(notificationId, builder.build())
}

@Suppress("LongParameterList")
private fun buildOngoingNotificationBuilder(
    ctx: Context,
    channelId: String,
    workflowName: String,
    cleanContent: String,
    pendingOpenIntent: PendingIntent,
    pendingCancelIntent: PendingIntent,
    subText: String? = null,
): NotificationCompat.Builder {
    val builder =
        NotificationCompat
            .Builder(ctx, channelId)
            .setSmallIcon(getNotificationIcon(ctx))
            .setContentTitle(workflowName)
            .setContentText(cleanContent)
            .setStyle(NotificationCompat.BigTextStyle().bigText(cleanContent))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingOpenIntent)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", pendingCancelIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(false)
            .setChronometerCountDown(false)
            .setShowWhen(false)

    if (!subText.isNullOrBlank()) {
        builder.setSubText(subText)
    }
    return builder
}

@SuppressLint("MissingPermission")
internal actual fun checkPlatformInternetConnected(context: PlatformContext?): Boolean {
    val ctx = context ?: return true
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val activeNetwork = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
internal actual fun checkPlatformVpnActive(context: PlatformContext?): Boolean {
    val ctx = context ?: return false
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    return runCatching {
        val networks = (listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()).distinct()
        networks.any { network ->
            runCatching {
                cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }.getOrDefault(false)
        }
    }.getOrDefault(false)
}

@SuppressLint("MissingPermission")
internal actual fun checkPlatformSimState(
    context: PlatformContext?,
    check: Precondition.SimCheck,
): PreconditionResult? {
    val ctx = context ?: return PreconditionResult.Passed()
    val hasPhoneState =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
    val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    return when {
        !hasPhoneState -> PreconditionResult.Failed("Missing Phone State Permission (READ_PHONE_STATE)")
        tm == null -> PreconditionResult.Failed("Telephony service unavailable")
        tm.simState != TelephonyManager.SIM_STATE_READY -> PreconditionResult.Failed("SIM card not ready")
        check.requiredSlot >= 0 -> validateSlotCarrier(ctx, check)
        check.requiredCarrier.isNotBlank() &&
            !tm.simOperatorName.orEmpty().contains(check.requiredCarrier, ignoreCase = true) ->
            PreconditionResult.Failed("Carrier '${tm.simOperatorName}' does not match required '${check.requiredCarrier}'")
        else -> null
    }
}

@SuppressLint("MissingPermission")
private fun validateSlotCarrier(
    ctx: Context,
    check: Precondition.SimCheck,
): PreconditionResult? {
    val sm = ctx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
    val subInfo =
        try {
            sm?.getActiveSubscriptionInfoForSimSlotIndex(check.requiredSlot)
        } catch (_: SecurityException) {
            null
        }
    val slotCarrier = subInfo?.carrierName?.toString().orEmpty()
    return when {
        subInfo == null ->
            PreconditionResult.Failed("No active SIM card in slot ${check.requiredSlot + 1}")
        check.requiredCarrier.isNotBlank() &&
            !slotCarrier.contains(check.requiredCarrier, ignoreCase = true) ->
            PreconditionResult.Failed(
                "Carrier '$slotCarrier' in slot ${check.requiredSlot + 1} does not match required '${check.requiredCarrier}'",
            )
        else -> null
    }
}

internal actual fun checkPlatformGpsState(
    context: PlatformContext?,
    check: Precondition.GpsCheck,
): PreconditionResult? {
    val ctx = context ?: return PreconditionResult.Passed()
    val hasFineLoc =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    val hasCoarseLoc =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    if (!hasFineLoc && !hasCoarseLoc) return PreconditionResult.Failed("Missing Location Permission (ACCESS_FINE_LOCATION)")

    val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    val isGpsOn =
        lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
            lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
    return when {
        lm == null -> PreconditionResult.Failed("Location service unavailable")
        check.requireGpsEnabled && !isGpsOn -> PreconditionResult.Failed("GPS/Location is disabled on device")
        else -> null
    }
}

internal actual fun checkPlatformBatteryState(
    context: PlatformContext?,
    check: Precondition.BatteryCheck,
): PreconditionResult? {
    val ctx = context ?: return PreconditionResult.Passed()
    val batteryIntent =
        try {
            ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: SecurityException) {
            null
        } ?: return PreconditionResult.Failed("Unable to read device battery state")

    val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) {
        return PreconditionResult.Failed("Unable to read device battery level")
    }
    val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)

    val isCharging =
        status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    val percent = (level * 100) / scale

    return when {
        percent < check.minBatteryPercent ->
            PreconditionResult.Failed("Battery level is $percent% (requires at least ${check.minBatteryPercent}%)")
        check.requireCharging && !isCharging ->
            PreconditionResult.Failed("Device is not connected to a charger (charging required)")
        else -> null
    }
}

internal actual fun tryCreateAndroidCoreExecutor(typeId: String): NodeExecutor? =
    runCatching {
        val clazz = Class.forName("dev.zophop.domain.engine.executors.AndroidCoreExecutorFactory")
        val instance = clazz.getField("INSTANCE").get(null)
        clazz.getMethod("createExecutor", String::class.java).invoke(instance, typeId) as? NodeExecutor
    }.getOrNull()

internal actual fun createChatRepositoryFromContext(context: PlatformContext?): ChatRepository? =
    context?.let { ChatRepository.fromContext(it) }

internal actual fun platformPostNotificationsPermissions(): List<String> =
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        listOf(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        emptyList()
    }

@Suppress("LongParameterList")
internal actual fun dispatchPlatformChatNotification(
    context: PlatformContext,
    mode: ChatNotifyMode,
    chatId: String,
    displayTitle: String,
    latestMessage: ChatMessageEntity,
    unreadMessages: List<ChatMessageEntity>,
    externalReplyKey: String,
): ChatNotificationDispatchOutcome =
    runCatching {
        val clazz = Class.forName("dev.zophop.domain.engine.executors.ChatNotificationHelper")
        val instance = clazz.getField("INSTANCE").get(null)
        val method =
            clazz.getMethod(
                "dispatchChatNotification",
                Context::class.java,
                ChatNotifyMode::class.java,
                String::class.java,
                String::class.java,
                ChatMessageEntity::class.java,
                List::class.java,
                String::class.java,
            )
        method.invoke(
            instance,
            context,
            mode,
            chatId,
            displayTitle,
            latestMessage,
            unreadMessages,
            externalReplyKey,
        ) as ChatNotificationDispatchOutcome
    }.getOrElse { err ->
        ChatNotificationDispatchOutcome.Failed(err.message ?: "Notification dispatch unavailable")
    }
