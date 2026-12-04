package dev.zophop.plugin.notification

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Process
import android.provider.Settings
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.INodePluginService
import dev.zophop.plugin.api.NodeCategory
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.NodePluginManifest
import dev.zophop.plugin.api.NodePluginModule
import dev.zophop.plugin.api.RegexSafety
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient

class NotificationTriggerExecutor : NodeExecutor {
    override suspend fun execute(
        node: WorkflowNode,
        context: ExecutionContext,
        appContext: Context?,
    ): NodeExecutionResult {
        val permissionError = checkNotificationPermission(appContext)
        if (permissionError != null) {
            return NodeExecutionResult.Failed(permissionError)
        }
        return evaluateTriggerMatches(node, context)
    }
}

private fun checkNotificationPermission(appContext: Context?): String? {
    if (appContext == null) return null
    val pkg = appContext.packageName
    val flat =
        Settings.Secure
            .getString(appContext.contentResolver, "enabled_notification_listeners")
    val hasPermission =
        flat
            ?.split(":")
            ?.any { entry ->
                ComponentName.unflattenFromString(entry.trim())?.packageName == pkg
            } == true
    return if (!hasPermission) {
        "Missing Notification Listener Service permission (Notification Access)"
    } else {
        null
    }
}

private fun parseConfig(configJson: String): JsonObject = parseJsonObjectSafe(configJson)

private fun evaluateTriggerMatches(
    node: WorkflowNode,
    context: ExecutionContext,
): NodeExecutionResult {
    val config = parseConfig(node.configJson)
    val packageFilter = config.optString("packageFilter", ".*").ifBlank { ".*" }
    val textRegex = config.optString("textRegex", ".*").ifBlank { ".*" }

    val packageName = context.getString("package_name", "").ifEmpty { context.getString("package", "") }
    val title = context.getString("title", "")
    val text = context.getString("text", "").ifEmpty { context.getString("body", "") }

    return when {
        !matchesPackageFilter(packageName, packageFilter) ->
            NodeExecutionResult.Ignored("Package '$packageName' did not match filter '$packageFilter'")
        !matchesTextRegex(title, text, textRegex) ->
            NodeExecutionResult.Ignored("Notification content did not match text regex '$textRegex'")
        else ->
            NodeExecutionResult.Success(logMessage = "Notification trigger matched app: $packageName")
    }
}

private fun matchesPackageFilter(
    packageName: String,
    packageFilter: String,
): Boolean {
    if (packageFilter == ".*") return true
    val filters = packageFilter.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() && it != ".*" }
    return filters.isEmpty() || anyFilterMatches(packageName, filters)
}

private val STANDALONE_WILDCARD_REGEX = Regex("(?<![.\\])+?*])\\*")

private fun anyFilterMatches(
    packageName: String,
    filters: List<String>,
): Boolean =
    filters.any { filter ->
        try {
            val normalized = STANDALONE_WILDCARD_REGEX.replace(filter, ".*")
            val regex = RegexSafety.safeCompile(normalized, setOf(RegexOption.IGNORE_CASE))
            RegexSafety.safeContainsMatchIn(regex, packageName)
        } catch (_: IllegalArgumentException) {
            false
        }
    }

private fun matchesTextRegex(
    title: String,
    text: String,
    textRegex: String,
): Boolean {
    if (textRegex == ".*") return true
    val content = "$title $text"
    return try {
        val regex = RegexSafety.safeCompile(textRegex, setOf(RegexOption.IGNORE_CASE))
        RegexSafety.safeContainsMatchIn(regex, content)
    } catch (_: IllegalArgumentException) {
        false
    }
}

object NotificationPluginModule : NodePluginModule {
    override val moduleId: String = "notification-plugin-module"

    const val NOTIFICATION_TRIGGER = "NOTIFICATION_TRIGGER"

    override fun createExecutor(
        typeId: String,
        okHttpClient: OkHttpClient,
        credentialRepository: Any?,
    ): NodeExecutor? =
        when {
            typeId.contains("NOTIFICATION_TRIGGER") -> NotificationTriggerExecutor()
            else -> null
        }

    override fun validateConfig(
        typeId: String,
        configJson: String,
    ): String? {
        if (!typeId.contains("NOTIFICATION", ignoreCase = true)) return null
        val config = parseConfig(configJson)
        val textRegex = config.optString("textRegex", ".*").trim()
        if (textRegex.isNotBlank() && textRegex != ".*") {
            val error = RegexSafety.validatePattern(textRegex)
            if (error != null) {
                return "Invalid text regex filter: $error"
            }
        }
        return null
    }

    override fun getManifests(): List<NodePluginManifest> =
        listOf(
            NodePluginManifest(
                typeId = "dev.zophop.plugin.notification.NOTIFICATION_TRIGGER",
                displayName = "App Notification Trigger",
                description = "Triggers when a notification from selected apps is intercepted",
                category = NodeCategory.TRIGGER,
                iconResName = "ic_node_notification_trigger",
                requiredPermissions = listOf("NOTIFICATION_LISTENER"),
                outputVariables = listOf("package_name", "title", "text", "sender", "body"),
                defaultConfigJson = """{"packageFilter":".*","textRegex":".*"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "packageFilter",
                            label = "Target App Packages (Comma separated or .* for all)",
                            placeholder = ".*messaging.*",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "textRegex",
                            label = "Notification Text Regex Filter",
                            placeholder = ".*verification code.*",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "testPackageName",
                            label = "Simulated Target Package",
                            placeholder = "com.example.bankapp",
                            singleLine = true,
                            isTestField = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "testTitle",
                            label = "Simulated Notification Title",
                            placeholder = "Bank Alert: OTP Code",
                            singleLine = true,
                            isTestField = true,
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "testText",
                            label = "Simulated Notification Text",
                            minLines = 2,
                            isTestField = true,
                        ),
                    ),
            ),
        )
}

class NotificationNodePluginService : Service() {
    private val binder =
        object : INodePluginService.Stub() {
            override fun getPluginApiVersion(): Int {
                if (!isTrustedCaller()) throw SecurityException("Unauthorized caller")
                return 1
            }

            override fun getManifests(): List<NodePluginManifest> {
                if (!isTrustedCaller()) throw SecurityException("Unauthorized caller")
                return NotificationPluginModule.getManifests()
            }

            override fun executeNode(
                nodeId: String,
                configJson: String,
                inputContextJson: String,
            ): String {
                if (!isTrustedCaller()) {
                    return buildJsonObject {
                        put("isSuccess", false)
                        put("errorReason", "Unauthorized caller")
                    }.toString()
                }
                return buildJsonObject {
                    put("isSuccess", true)
                    put("outputPort", "main")
                    put("logMessage", "Notification plugin executed")
                }.toString()
            }
        }

    private fun isTrustedCaller(): Boolean {
        val callingUid = Binder.getCallingUid()
        val myUid = Process.myUid()
        if (callingUid == myUid) return true
        return packageManager.checkSignatures(myUid, callingUid) == PackageManager.SIGNATURE_MATCH
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
