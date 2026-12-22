package dev.zophop.domain.engine.executors

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.ExecutionLogFormatter
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.RegexSafety
import kotlinx.serialization.json.JsonObject

private fun parseTriggerConfig(configJson: String): JsonObject = parseJsonObjectSafe(configJson)

/**
 * Strategy executor for [NodeType.NOTIFICATION_TRIGGER].
 */
class NotificationTriggerExecutor : NodeExecutor {
    override suspend fun execute(
        node: WorkflowNode,
        context: ExecutionContext,
        appContext: Context?,
    ): NodeExecutionResult {
        val permError = checkNotificationPermission(appContext)
        if (permError != null) {
            return NodeExecutionResult.Failed(permError)
        }

        val config = parseTriggerConfig(node.configJson)
        val packageFilter = config.optString("packageFilter", ".*")
        val textRegex = config.optString("textRegex", ".*")

        val packageName = context.getString("package_name", "").ifEmpty { context.getString("package", "") }
        val title = context.getString("title", "")
        val text = context.getString("text", "").ifEmpty { context.getString("body", "") }

        return when {
            !checkPackageFilter(packageFilter, packageName) ->
                NodeExecutionResult.Ignored("Package '$packageName' did not match filter '$packageFilter'")
            !checkTextRegex(textRegex, "$title $text") ->
                NodeExecutionResult.Ignored("Notification content did not match text regex '$textRegex'")
            else -> {
                val details =
                    "App Package: $packageName\nTitle: ${ExecutionLogFormatter.previewText(title, 200)}\n" +
                        "Package Filter: $packageFilter\nText Regex: $textRegex\n" +
                        "Text Length: ${text.length} chars\nVariables Set: package_name, title, text, body"
                val log =
                    ExecutionLogFormatter.buildStructuredLog(
                        summary = "Notification trigger matched app: $packageName",
                        sections =
                            listOf(
                                "Notification Details" to details,
                                "Content Preview" to ExecutionLogFormatter.previewText(text, 500),
                            ),
                    )
                NodeExecutionResult.Success(logMessage = log)
            }
        }
    }

    private fun checkNotificationPermission(appContext: Context?): String? {
        if (appContext == null) return null
        val pkg = appContext.packageName
        val flat = android.provider.Settings.Secure.getString(
            appContext.contentResolver,
            "enabled_notification_listeners",
        )
        val hasPermission =
            flat
                ?.split(":")
                ?.any { entry ->
                    ComponentName.unflattenFromString(entry.trim())?.packageName == pkg
                } == true
        return if (!hasPermission) "Missing Notification Listener Service permission (Notification Access)" else null
    }

    private fun checkPackageFilter(packageFilter: String, packageName: String): Boolean {
        if (packageFilter.isBlank() || packageFilter == ".*") return true
        val filters = packageFilter.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() && it != ".*" }
        if (filters.isEmpty()) return true
        return filters.any { filter ->
            try {
                val normalized = STANDALONE_WILDCARD_REGEX.replace(filter, ".*")
                val regex = RegexSafety.safeCompile(normalized, setOf(RegexOption.IGNORE_CASE))
                RegexSafety.safeContainsMatchIn(regex, packageName)
            } catch (_: IllegalArgumentException) {
                false
            }
        }
    }

    private companion object {
        val STANDALONE_WILDCARD_REGEX = Regex("(?<![.\\])+?*])\\*")
    }

    private fun checkTextRegex(textRegex: String, content: String): Boolean {
        if (textRegex.isBlank() || textRegex == ".*") return true
        return try {
            val regex =
                RegexSafety.safeCompile(
                    textRegex,
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
                )
            RegexSafety.safeContainsMatchIn(regex, content)
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}

/**
 * Strategy executor for [NodeType.SEND_NOTIFICATION_ACTION].
 */
class SendNotificationExecutor : NodeExecutor {
    override suspend fun execute(
        node: WorkflowNode,
        context: ExecutionContext,
        appContext: Context?,
    ): NodeExecutionResult {
        val config = parseTriggerConfig(node.configJson)
        val titleTemplate = config.optString("title", "ZopHop Forwarder")
        val messageTemplate = config.optString("body", "").ifEmpty {
            config.optString("message", "").ifEmpty {
                config.optString("template", "\${body}")
            }
        }

        val title = context.interpolate(titleTemplate).ifBlank { "ZopHop Notification" }
        val text = context.interpolate(messageTemplate).ifBlank { context.getString("body", "Notification alert") }

        val notifSections =
            listOf(
                "Notification Details" to "Channel: Workflow Alerts\nTitle: $title\nBody Length: ${text.length} chars",
                "Notification Body" to ExecutionLogFormatter.previewText(text, 600),
            )
        return if (appContext != null) {
            dispatchNotification(appContext, title, text, notifSections)
        } else {
            NodeExecutionResult.Success(
                logMessage =
                    ExecutionLogFormatter.buildStructuredLog(
                        summary = "Posted system notification: '$title' (headless)",
                        sections = notifSections,
                    ),
            )
        }
    }

    private fun dispatchNotification(
        ctx: Context,
        title: String,
        text: String,
        sections: List<Pair<String, String>>,
    ): NodeExecutionResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPostNotificationPermission(ctx)) {
            return NodeExecutionResult.Failed("Missing Post Notifications Permission (POST_NOTIFICATIONS)")
        }
        return try {
            postSystemNotification(ctx, title, text)
            NodeExecutionResult.Success(
                logMessage =
                    ExecutionLogFormatter.buildStructuredLog(
                        summary = "Posted system notification: '$title'",
                        sections = sections,
                    ),
            )
        } catch (e: SecurityException) {
            NodeExecutionResult.Failed("Notification posting failed: ${e.message}")
        } catch (e: IllegalStateException) {
            NodeExecutionResult.Failed("Notification posting failed: ${e.message}")
        }
    }

    private fun hasPostNotificationPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    private fun postSystemNotification(ctx: Context, title: String, text: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "zophop_workflow_channel_v2"
        val channel =
            NotificationChannel(
                channelId,
                "Workflow Alerts",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Notifications posted by ZopHop Workflows"
                enableVibration(true)
            }
        nm.createNotificationChannel(channel)

        val openAppIntent = Intent().apply {
            setClassName(ctx, "dev.zophop.ui.MainActivity")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingOpenIntent = PendingIntent.getActivity(
            ctx,
            System.currentTimeMillis().toInt(),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pendingOpenIntent)
            .setAutoCancel(true)
            .build()

        nm.notify(System.currentTimeMillis().toInt(), notification)
    }
}
