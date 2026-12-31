package dev.zophop.core.ui.workflows

import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.plugin.api.NodePluginManifest

/**
 * Pure KMP node configuration validator and default-hydration helpers shared by Android and Desktop.
 */
object NodeConfigValidatorCommon {
    fun validateNodeConfig(
        nodeType: String,
        config: Map<String, String>,
        manifest: NodePluginManifest? = null,
        pluginValidator: ((nodeType: String, config: Map<String, String>) -> String?)? = null,
    ): String? {
        val schemaError = validateAgainstSchema(config, manifest)
        val pluginError = pluginValidator?.invoke(nodeType, config)
        return schemaError ?: pluginError ?: validateByTypeFallback(nodeType, config)
    }

    private fun validateAgainstSchema(
        config: Map<String, String>,
        manifest: NodePluginManifest?,
    ): String? {
        if (manifest == null) return null
        for (field in manifest.configSchema) {
            if (field.isTestField) continue
            val value = config[field.key]?.trim().orEmpty()
            if ((field.key == "url" || field.key == "serverUrl") && value.isNotBlank()) {
                val isHttp = value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)
                if (!isHttp) {
                    return "URL must start with http:// or https://."
                }
            }
        }
        return null
    }

    private fun validateByTypeFallback(
        nodeType: String,
        config: Map<String, String>,
    ): String? =
        when {
            nodeType.contains("SEND_SMS_ACTION", ignoreCase = true) -> validateSmsAction(config)
            nodeType.contains("SEND_NOTIFICATION_ACTION", ignoreCase = true) -> validateNotificationAction(config)
            nodeType.contains("COMPANION_NOTIFICATION_ACTION", ignoreCase = true) -> validateNotificationAction(config)
            nodeType.contains("MESSAGE_SINK_ACTION", ignoreCase = true) -> validateMessageSinkAction(config)
            nodeType.contains("HTTP_ACTION", ignoreCase = true) -> validateHttpAction(config)
            nodeType.contains("TELEGRAM_ACTION", ignoreCase = true) -> validateTelegramAction(config)
            nodeType.contains("REGEX_PARSER", ignoreCase = true) ||
                nodeType.contains("PARSE_NOTIFICATION", ignoreCase = true) -> validateRegexParser(config)
            nodeType.contains("JSON_PARSER", ignoreCase = true) -> validateJsonParser(config)
            nodeType.contains("TEMPLATE_FORMATTER", ignoreCase = true) -> validateTemplateFormatter(config)
            nodeType.contains("CONDITION", ignoreCase = true) -> validateCondition(config)
            nodeType.contains("CRON_TRIGGER", ignoreCase = true) -> validateCronTrigger(config)
            nodeType.contains("SMS_TRIGGER", ignoreCase = true) -> validateSmsTrigger(config)
            nodeType.contains("NOTIFICATION_TRIGGER", ignoreCase = true) -> validateNotificationTrigger(config)
            nodeType.contains("P2P_MESSAGE_TRIGGER", ignoreCase = true) -> validateP2pTrigger(config)
            nodeType.contains("P2P_MESSAGE_ACTION", ignoreCase = true) -> validateP2pAction(config)
            else -> null
        }

    private fun compileRegexError(
        pattern: String,
        label: String,
    ): String? =
        runCatching { Regex(pattern) }
            .exceptionOrNull()
            ?.let { "$label: ${it.message}" }

    private fun validateSmsAction(config: Map<String, String>): String? {
        val recipient = config["recipient"]?.trim().orEmpty()
        val body = config["body"]?.trim().orEmpty()
        return when {
            recipient.isBlank() -> "Recipient phone number cannot be blank."
            body.isBlank() -> "Message body cannot be blank."
            else -> null
        }
    }

    private fun validateNotificationAction(config: Map<String, String>): String? {
        val title = config["title"]?.trim().orEmpty()
        val body = config["body"]?.trim().orEmpty()
        return when {
            title.isBlank() -> "Notification title cannot be blank."
            body.isBlank() -> "Notification content body cannot be blank."
            else -> null
        }
    }

    private fun validateMessageSinkAction(config: Map<String, String>): String? {
        val messageBody = config["messageBody"]?.trim() ?: config["body"]?.trim().orEmpty()
        return if (messageBody.isBlank()) "Message body cannot be blank." else null
    }

    private fun validateHttpAction(config: Map<String, String>): String? {
        val url = config["url"]?.trim() ?: config["serverUrl"]?.trim().orEmpty()
        val credentialId = config["credentialId"]?.trim().orEmpty()
        val isHttp = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
        val expectedStatus = config["expectedStatus"]?.trim().orEmpty()
        val expectedCode = expectedStatus.toIntOrNull()
        return when {
            url.isBlank() && credentialId.isBlank() -> "HTTP URL cannot be blank."
            url.isNotBlank() && !isHttp -> "HTTP URL must start with http:// or https://."
            expectedStatus.isNotBlank() && (expectedCode == null || expectedCode !in 100..599) ->
                "Expected HTTP status must be a valid status code (100-599)."
            else -> null
        }
    }

    private fun validateTelegramAction(config: Map<String, String>): String? {
        val botToken = config["botToken"]?.trim().orEmpty()
        val chatId = config["chatId"]?.trim().orEmpty()
        val credentialId = config["credentialId"]?.trim().orEmpty()
        return when {
            botToken.isBlank() && credentialId.isBlank() -> "Either Telegram Bot Token or an attached credential must be provided."
            chatId.isBlank() -> "Telegram Chat ID cannot be blank."
            else -> null
        }
    }

    private fun validateRegexParser(config: Map<String, String>): String? {
        val regex = config["regex"]?.trim()?.ifEmpty { "\\b\\d{6}\\b" } ?: "\\b\\d{6}\\b"
        val outputKey = config["outputKey"]?.trim()?.ifEmpty { "code" } ?: "code"
        if (regex.isBlank()) return "Regular expression pattern cannot be blank."
        return compileRegexError(regex, "Invalid regular expression")
            ?: if (outputKey.isBlank()) "Output variable name cannot be blank." else null
    }

    private fun validateJsonParser(config: Map<String, String>): String? {
        val jsonKey = config["jsonKey"]?.trim()?.ifEmpty { "data.status" } ?: "data.status"
        val outputKey = config["outputKey"]?.trim()?.ifEmpty { "parsedStatus" } ?: "parsedStatus"
        return when {
            jsonKey.isBlank() -> "JSON path key cannot be blank."
            outputKey.isBlank() -> "Output variable name cannot be blank."
            else -> null
        }
    }

    private fun validateTemplateFormatter(config: Map<String, String>): String? {
        val template = config["template"]?.trim()?.ifEmpty { "\${body}" } ?: "\${body}"
        return if (template.isBlank()) "Template text cannot be blank." else null
    }

    private fun validateCondition(config: Map<String, String>): String? {
        val variable = config["variable"]?.trim()?.ifEmpty { "status" } ?: "status"
        val operator = config["operator"]?.trim()?.ifEmpty { "EQUALS" } ?: "EQUALS"
        return when {
            variable.isBlank() -> "Condition variable cannot be blank."
            operator.isBlank() -> "Condition operator must be selected."
            else -> null
        }
    }

    private fun validateCronTrigger(config: Map<String, String>): String? {
        val cronExpression = config["cronExpression"]?.trim()?.ifEmpty { "every 30m" } ?: "every 30m"
        return if (cronExpression.isBlank()) "Schedule interval or cron expression cannot be blank." else null
    }

    private fun validateSmsTrigger(config: Map<String, String>): String? {
        val allowlist = config["allowlist"]?.trim().orEmpty()
        val keywordRegex = config["keywordRegex"]?.trim().orEmpty()
        val allowlistError =
            if (allowlist.isNotBlank() && allowlist != ".*") {
                compileRegexError(allowlist.replace("*", ".*"), "Invalid sender allowlist regex")
            } else {
                null
            }
        val keywordError =
            if (keywordRegex.isNotBlank() && keywordRegex != ".*") {
                compileRegexError(keywordRegex, "Invalid keyword regex")
            } else {
                null
            }
        return allowlistError ?: keywordError
    }

    private fun validateNotificationTrigger(config: Map<String, String>): String? {
        val textRegex = config["textRegex"]?.trim().orEmpty()
        return if (textRegex.isNotBlank() && textRegex != ".*") {
            compileRegexError(textRegex, "Invalid text regex filter")
        } else {
            null
        }
    }

    private fun validateP2pTrigger(config: Map<String, String>): String? {
        val bodyRegex = config["bodyRegex"]?.trim().orEmpty()
        return if (bodyRegex.isNotBlank() && bodyRegex != ".*") {
            compileRegexError(bodyRegex, "Invalid body filter regex")
        } else {
            null
        }
    }

    private fun validateP2pAction(config: Map<String, String>): String? {
        val credentialId = config["credentialId"]?.trim().orEmpty()
        val endpointOverride = config["endpointOverride"]?.trim().orEmpty()
        val body = config["body"]?.trim().orEmpty()
        return when {
            credentialId.isBlank() && endpointOverride.isBlank() ->
                "Attach a Paired Peer credential (P2P_PEER) to send P2P messages."
            body.isBlank() -> "Message body cannot be blank."
            else -> null
        }
    }

    fun fillMissingDropdownDefaults(
        manifest: NodePluginManifest,
        currentMap: Map<String, String>,
    ): Map<String, String> {
        val updatedMap = currentMap.toMutableMap()
        var changed = false
        manifest.configSchema.forEach { field ->
            if (field is ConfigFieldSpec.DropdownField && field.options.isNotEmpty()) {
                val current = updatedMap[field.key]?.trim().orEmpty()
                if (current.isBlank()) {
                    updatedMap[field.key] = field.options.first().first
                    changed = true
                }
            }
        }
        return if (changed) updatedMap else currentMap
    }

    fun filterCredentialsForNode(
        credentials: List<Credential>,
        requiredCredentialType: String?,
    ): List<Credential> =
        credentials.filter { cred ->
            !cred.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true) &&
                CredentialType.isCompatibleWith(cred.type, requiredCredentialType)
        }
}
