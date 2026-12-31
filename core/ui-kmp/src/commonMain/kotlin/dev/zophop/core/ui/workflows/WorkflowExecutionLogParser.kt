package dev.zophop.core.ui.workflows

import androidx.compose.runtime.Immutable
import dev.zophop.domain.model.AppJson
import kotlinx.serialization.json.Json

private val SECTION_HEADER_REGEX = Regex("^---\\s*(.+?)\\s*---$")
private val PrettyLogJson =
    Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

enum class LogStepOutcome {
    SUCCESS,
    FAILED,
    SKIPPED,
    ACTIVE,
}

@Immutable
data class LogStepSummaryItem(
    val outcome: LogStepOutcome,
    val durationMs: Long?,
)

@Immutable
data class LogSection(
    val title: String,
    val content: String,
    val isSummary: Boolean = false,
)

@Immutable
data class StepSummaryStats(
    val total: Int,
    val succeeded: Int,
    val failed: Int,
    val skipped: Int,
    val active: Int,
    val totalDurationMs: Long?,
) {
    fun formatCompactSummary(): String =
        buildList {
            add("$succeeded/$total passed")
            if (failed > 0) add("$failed failed")
            if (skipped > 0) add("$skipped skipped")
            if (active > 0) add("$active active")
        }.joinToString(" • ")
}

fun computeStepSummaryStats(steps: List<LogStepSummaryItem>): StepSummaryStats {
    var succeeded = 0
    var failed = 0
    var skipped = 0
    var active = 0
    var durationSum = 0L
    var hasDuration = false

    for (step in steps) {
        when (step.outcome) {
            LogStepOutcome.SUCCESS -> succeeded++
            LogStepOutcome.FAILED -> failed++
            LogStepOutcome.SKIPPED -> skipped++
            LogStepOutcome.ACTIVE -> active++
        }
        step.durationMs?.let {
            durationSum += it
            hasDuration = true
        }
    }
    return StepSummaryStats(
        total = steps.size,
        succeeded = succeeded,
        failed = failed,
        skipped = skipped,
        active = active,
        totalDurationMs = if (hasDuration && durationSum > 0L) durationSum else null,
    )
}

fun parseStructuredLogSections(rawLog: String): List<LogSection> {
    if (rawLog.isBlank()) return emptyList()
    val sections = mutableListOf<LogSection>()
    var currentTitle = "Summary"
    var isSummary = true
    val buffer = mutableListOf<String>()

    fun flush() {
        val text = buffer.joinToString("\n").trim()
        if (text.isNotEmpty()) {
            sections.add(LogSection(title = currentTitle, content = text, isSummary = isSummary))
        }
        buffer.clear()
    }

    for (line in rawLog.lines()) {
        val match = SECTION_HEADER_REGEX.matchEntire(line.trim())
        if (match != null) {
            flush()
            currentTitle = match.groupValues[1].trim()
            isSummary = false
        } else {
            buffer.add(line)
        }
    }
    flush()
    return sections
}

private fun isLikelyJsonText(trimmed: String): Boolean =
    (trimmed.startsWith("{") && trimmed.endsWith("}")) ||
        (trimmed.startsWith("[") && trimmed.endsWith("]"))

fun prettyPrintIfJson(raw: String): Pair<String, Boolean> {
    val trimmed = raw.trim()
    if (!isLikelyJsonText(trimmed)) {
        return raw to false
    }
    return runCatching {
        val element = AppJson.parseToJsonElement(trimmed)
        PrettyLogJson.encodeToString(element) to true
    }.getOrDefault(raw to false)
}
