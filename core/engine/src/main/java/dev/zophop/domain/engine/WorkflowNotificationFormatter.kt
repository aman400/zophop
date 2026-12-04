package dev.zophop.domain.engine

import dev.zophop.plugin.api.ExecutionLogFormatter

/**
 * Formats workflow execution, queue countdown, and failure notifications in clear,
 * human-friendly language with automatic secret redaction.
 */
object WorkflowNotificationFormatter {
    private val QUEUE_TIMEOUT_MINUTES_REGEX = Regex("""(\d+)\s*m\b""", RegexOption.IGNORE_CASE)
    private val HTTP_CODE_REGEX = Regex("""\bHTTP\s+(\d{3})(?:\s+([^\n(;]+))?""", RegexOption.IGNORE_CASE)
    private val ATTEMPT_SLASH_REGEX = Regex("""(\d+)\s*/\s*(\d+)""")
    private val STEP_SUFFIX_NUMBER_REGEX = Regex("""_(\d+)$""")
    private val TRANSIENT_ERROR_KEYWORDS =
        listOf("http ", "timed out", "timeout", "connect", "unreachable")

    const val STARTING_STATUS = "Getting started..."

    fun formatStepExecutingStatus(nodeName: String): String {
        val cleanName = nodeName.trim()
        return if (cleanName.isNotEmpty()) {
            "Working on '$cleanName'..."
        } else {
            "Working on the next step..."
        }
    }

    fun formatCheckingAgainStatus(workflowName: String): String {
        val cleanName = workflowName.trim()
        return if (cleanName.isNotEmpty()) {
            "Checking '$cleanName' again..."
        } else {
            "Checking again..."
        }
    }

    fun formatRetrySubText(
        attemptNumber: Int,
        maxRetries: Int? = null,
    ): String? {
        if (attemptNumber <= 0) return null
        return if (maxRetries != null && maxRetries > 0) {
            "Retry $attemptNumber of $maxRetries"
        } else {
            "Retry $attemptNumber"
        }
    }

    fun extractRetrySubText(
        stepNodeId: String,
        stepNodeName: String,
    ): String? {
        val isRetryStep =
            stepNodeId.startsWith("retry_delay_") ||
                stepNodeId.startsWith("retry_checking_") ||
                stepNodeId.startsWith("queue_waiting_") ||
                stepNodeId.startsWith("queue_checking_")
        val slashMatch = if (isRetryStep) ATTEMPT_SLASH_REGEX.find(stepNodeName) else null
        return when {
            !isRetryStep -> null
            slashMatch != null -> {
                val current = slashMatch.groupValues[1].toIntOrNull() ?: 0
                val max = slashMatch.groupValues[2].toIntOrNull()
                formatRetrySubText(current, max)
            }
            else -> {
                val suffixAttempt =
                    STEP_SUFFIX_NUMBER_REGEX
                        .find(stepNodeId)
                        ?.groupValues
                        ?.getOrNull(1)
                        ?.toIntOrNull() ?: 0
                formatRetrySubText(suffixAttempt)
            }
        }
    }

    fun formatPreconditionStatus(
        stepNodeId: String,
        nodeName: String,
        logMessage: String,
    ): String {
        val cleanNodeName = nodeName.trim().ifEmpty { "this step" }
        return when {
            stepNodeId.startsWith("queue_waiting") -> {
                val safeMsg = ExecutionLogFormatter.redactSecrets(logMessage)
                when {
                    safeMsg.contains("internet", ignoreCase = true) ||
                        safeMsg.contains("network", ignoreCase = true) ->
                        "Waiting for an internet connection before continuing '$cleanNodeName'"
                    safeMsg.contains("vpn", ignoreCase = true) ->
                        "Waiting for your VPN to connect before continuing '$cleanNodeName'"
                    safeMsg.contains("battery", ignoreCase = true) ->
                        "Waiting for battery level requirements before continuing '$cleanNodeName'"
                    safeMsg.contains("gps", ignoreCase = true) ||
                        safeMsg.contains("location", ignoreCase = true) ->
                        "Waiting for location services before continuing '$cleanNodeName'"
                    else ->
                        "Waiting for conditions to be met before continuing '$cleanNodeName'"
                }
            }
            stepNodeId.startsWith("retry_delay") ->
                "Taking a short pause before trying '$cleanNodeName' again"
            stepNodeId.startsWith("queue_checking") || stepNodeId.startsWith("retry_checking") ->
                "Checking conditions again for '$cleanNodeName'..."
            stepNodeId.startsWith("queue_resolved") ->
                "Everything's ready — continuing with '$cleanNodeName'..."
            else ->
                "Checking conditions for '$cleanNodeName'..."
        }
    }

    fun formatQueuedRetryStatus(rawReason: String?): String {
        val sanitized = ExecutionLogFormatter.redactSecrets(rawReason.orEmpty())
        val lower = sanitized.lowercase()
        return when {
            lower.contains("internet") || lower.contains("no connection") || lower.contains("network") ->
                "Waiting for an internet connection — trying again when the timer ends"
            lower.contains("vpn") ->
                "Waiting for a VPN connection — trying again when the timer ends"
            lower.contains("battery") ->
                "Waiting for battery conditions to improve — checking again soon"
            TRANSIENT_ERROR_KEYWORDS.any { lower.contains(it) } ->
                "Couldn't reach the server right now — trying again soon"
            else ->
                "Waiting for conditions to be ready — checking again soon"
        }
    }

    @Suppress("CyclomaticComplexMethod")
    fun formatTerminalFailureMessage(rawReason: String?): String {
        val sanitized =
            ExecutionLogFormatter
                .redactSecrets(rawReason ?: "")
                .lineSequence()
                .firstOrNull()
                ?.trim()
                .orEmpty()
                .removePrefix("❌ Failed:")
                .removePrefix("❌")
                .removePrefix("Precondition failed:")
                .trim()

        if (sanitized.isBlank()) {
            return "Something went wrong and this workflow couldn't finish."
        }

        val lower = sanitized.lowercase()
        return when {
            lower.contains("workflow is disabled") ||
                lower.contains("workflow was disabled") ||
                (lower.contains("is disabled") && lower.contains("workflow")) ->
                "Stopped because this workflow was turned off."
            lower.contains("queue timeout") ||
                (lower.contains("unsatisfied after") && lower.contains("timeout")) -> {
                val mins = QUEUE_TIMEOUT_MINUTES_REGEX.find(sanitized)?.groupValues?.getOrNull(1)
                if (mins != null) {
                    "Gave up after waiting ${mins}m because conditions were never met."
                } else {
                    "Gave up after waiting too long because conditions were never met."
                }
            }
            lower.contains("execution queue full") ->
                "Too many tasks were already waiting in line, so this run couldn't start."
            lower.contains("no trigger or entry nodes") ->
                "This workflow doesn't have a starting step configured yet."
            lower.startsWith("permanent failure (not retried):") -> {
                val inner = sanitized.substringAfter(":").trim()
                val friendlyInner = humanizeCausePhrase(inner)
                "Stopped because this step can't succeed as configured: $friendlyInner"
            }
            lower.contains("failed after") && lower.contains("retries") -> {
                val inner = sanitized.substringAfter(":").trim()
                if (inner.isNotBlank() && inner != sanitized) {
                    "Tried several times but couldn't finish: ${humanizeCausePhrase(inner)}"
                } else {
                    "Tried several times, but this workflow still couldn't finish."
                }
            }
            else -> humanizeCausePhrase(sanitized)
        }
    }

    private fun humanizeCausePhrase(cause: String): String {
        val clean = cause.trim()
        val lower = clean.lowercase()
        val httpMatch = HTTP_CODE_REGEX.find(clean)
        val httpCode = httpMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        val httpDetail = httpMatch?.groupValues?.getOrNull(2)?.trim().orEmpty()

        return when {
            lower.contains("internet connection unavailable") ||
                lower == "internet unavailable" ||
                lower.contains("no internet") ->
                "Couldn't finish because there's no internet connection."
            lower.contains("vpn connection required") ->
                "Couldn't finish because a VPN connection is needed."
            httpCode == 401 ->
                "The server rejected your login credentials (HTTP 401)."
            httpCode == 403 ->
                "The server denied access to this request (HTTP 403)."
            httpCode == 404 ->
                "The server couldn't find that endpoint (HTTP 404)."
            httpCode != null && httpCode >= 500 -> {
                val label = if (httpDetail.isNotBlank()) "HTTP $httpCode $httpDetail" else "HTTP $httpCode"
                "The server returned an error ($label) and couldn't process the request."
            }
            httpCode != null -> {
                val label = if (httpDetail.isNotBlank()) "HTTP $httpCode $httpDetail" else "HTTP $httpCode"
                "The server rejected the request ($label)."
            }
            lower.contains("timed out") || lower.contains("timeout") ->
                "The request timed out before the server responded."
            lower.contains("failed to connect") || lower.contains("unable to resolve host") ->
                "Couldn't connect to the server — please check your network or address."
            else -> clean
        }
    }
}
