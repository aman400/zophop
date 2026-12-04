package dev.zophop.plugin.api

import java.util.regex.PatternSyntaxException

class RegexTimeoutException(
    message: String,
) : RuntimeException(message)

class BoundedCharSequence(
    private val delegate: CharSequence,
    private val maxOperations: Int = RegexSafety.DEFAULT_MAX_OPERATIONS,
) : CharSequence {
    private var operations = 0

    override val length: Int
        get() = delegate.length

    override fun get(index: Int): Char {
        if (++operations > maxOperations) {
            throw RegexTimeoutException("Regex evaluation exceeded $maxOperations character reads (ReDoS protection)")
        }
        return delegate[index]
    }

    override fun subSequence(
        startIndex: Int,
        endIndex: Int,
    ): CharSequence = BoundedCharSequence(delegate.subSequence(startIndex, endIndex), maxOperations)

    override fun toString(): String = delegate.toString()
}

object RegexSafety {
    const val MAX_PATTERN_LENGTH = 512
    const val MAX_INPUT_LENGTH = 65_536
    const val DEFAULT_MAX_OPERATIONS = 200_000

    /**
     * Validates a regex pattern for potential ReDoS hazards such as excessive length,
     * backreferences, or nested quantifiers (e.g. `(a+)+`, `(a|aa)+`, `(.*a)*`).
     * Returns an error description if unsafe or syntactically invalid, or null if safe.
     */
    fun validatePattern(pattern: String): String? {
        val lengthError =
            if (pattern.length > MAX_PATTERN_LENGTH) {
                "Regex pattern exceeds maximum allowed length of $MAX_PATTERN_LENGTH characters"
            } else {
                null
            }
        val hazard = if (lengthError == null) detectStructuralHazard(pattern) else null
        return lengthError ?: hazard ?: try {
            Regex(pattern)
            null
        } catch (e: PatternSyntaxException) {
            e.message ?: "Invalid regex syntax"
        } catch (e: IllegalArgumentException) {
            e.message ?: "Invalid regex pattern"
        }
    }

    fun safeCompile(
        pattern: String,
        options: Set<RegexOption> = emptySet(),
    ): Regex {
        val error = validatePattern(pattern)
        if (error != null) {
            throw IllegalArgumentException(error)
        }
        return Regex(pattern, options)
    }

    fun safeMatches(
        regex: Regex,
        input: String,
        maxOperations: Int = DEFAULT_MAX_OPERATIONS,
    ): Boolean =
        try {
            val bounded = BoundedCharSequence(input.take(MAX_INPUT_LENGTH), maxOperations)
            regex.matches(bounded)
        } catch (_: RegexTimeoutException) {
            false
        }

    fun safeContainsMatchIn(
        regex: Regex,
        input: String,
        maxOperations: Int = DEFAULT_MAX_OPERATIONS,
    ): Boolean =
        try {
            val bounded = BoundedCharSequence(input.take(MAX_INPUT_LENGTH), maxOperations)
            regex.containsMatchIn(bounded)
        } catch (_: RegexTimeoutException) {
            false
        }

    fun safeFind(
        regex: Regex,
        input: String,
        maxOperations: Int = DEFAULT_MAX_OPERATIONS,
    ): MatchResult? =
        try {
            val bounded = BoundedCharSequence(input.take(MAX_INPUT_LENGTH), maxOperations)
            regex.find(bounded)
        } catch (_: RegexTimeoutException) {
            null
        }

    private data class GroupFrame(
        var hasInnerQuantifier: Boolean = false,
        var hasAlternation: Boolean = false,
    )

    private data class StepResult(
        val nextIndex: Int,
        val error: String? = null,
    )

    private fun detectStructuralHazard(pattern: String): String? {
        val stack = ArrayDeque<GroupFrame>()
        var inCharClass = false
        var error: String? = null
        var i = 0
        while (i < pattern.length && error == null) {
            val c = pattern[i]
            when {
                c == '\\' -> {
                    val step = processEscapeSequence(pattern, i, inCharClass)
                    error = step.error
                    i = step.nextIndex
                }
                inCharClass -> {
                    if (c == ']') inCharClass = false
                    i++
                }
                else -> {
                    if (c == '[') inCharClass = true
                    val step = processPatternToken(pattern, i, c, stack)
                    error = step.error
                    i = step.nextIndex
                }
            }
        }
        return error
    }

    private fun processEscapeSequence(
        pattern: String,
        index: Int,
        inCharClass: Boolean,
    ): StepResult {
        if (index + 1 >= pattern.length) {
            return StepResult(nextIndex = pattern.length)
        }
        val next = pattern[index + 1]
        val isBackreference = !inCharClass && (next in '1'..'9' || next == 'k')
        return StepResult(
            nextIndex = index + 2,
            error = if (isBackreference) "Backreferences (\\1..\\9, \\k) are disallowed for ReDoS protection" else null,
        )
    }

    private fun processPatternToken(
        pattern: String,
        index: Int,
        c: Char,
        stack: ArrayDeque<GroupFrame>,
    ): StepResult =
        when (c) {
            '(' -> {
                stack.addLast(GroupFrame())
                StepResult(index + 1)
            }
            '|' -> {
                stack.lastOrNull()?.let { it.hasAlternation = true }
                StepResult(index + 1)
            }
            ')' -> handleClosingGroup(pattern, index, stack)
            '+', '*' -> {
                stack.lastOrNull()?.let { it.hasInnerQuantifier = true }
                StepResult(index + 1)
            }
            '{' -> {
                val qEnd = readBracedQuantifierEnd(pattern, index)
                if (qEnd > index) {
                    stack.lastOrNull()?.let { it.hasInnerQuantifier = true }
                    StepResult(qEnd)
                } else {
                    StepResult(index + 1)
                }
            }
            else -> StepResult(index + 1)
        }

    private fun handleClosingGroup(
        pattern: String,
        index: Int,
        stack: ArrayDeque<GroupFrame>,
    ): StepResult {
        val finished = if (stack.isNotEmpty()) stack.removeLast() else null
        val nextIndex = index + 1
        val outerRepeat = readQuantifierEnd(pattern, nextIndex)
        val hasNestedHazard = outerRepeat > nextIndex && finished?.hasInnerQuantifier == true
        if (!hasNestedHazard && (outerRepeat > nextIndex || finished?.hasInnerQuantifier == true)) {
            stack.lastOrNull()?.let { it.hasInnerQuantifier = true }
        }
        return StepResult(
            nextIndex = if (outerRepeat > nextIndex) outerRepeat else nextIndex,
            error = if (hasNestedHazard) "Nested quantifiers inside a repeated group are disallowed for ReDoS protection" else null,
        )
    }

    private fun readQuantifierEnd(
        pattern: String,
        index: Int,
    ): Int {
        if (index >= pattern.length) return index
        return when (pattern[index]) {
            '+', '*' -> consumeQuantifierModifier(pattern, index + 1)
            '{' -> readBracedQuantifierEnd(pattern, index)
            else -> index
        }
    }

    private fun readBracedQuantifierEnd(
        pattern: String,
        start: Int,
    ): Int {
        val close = if (start < pattern.length && pattern[start] == '{') pattern.indexOf('}', start + 1) else -1
        val parts =
            if (close > start + 1) {
                pattern.substring(start + 1, close).split(',')
            } else {
                emptyList()
            }
        val min = if (parts.size in 1..2) parts[0].trim().toIntOrNull() else null
        val isRepeating =
            when {
                min == null -> false
                parts.size == 1 -> min > 1
                else -> {
                    val maxStr = parts[1].trim()
                    maxStr.isEmpty() || (maxStr.toIntOrNull()?.let { it > 1 } == true)
                }
            }
        return if (isRepeating) consumeQuantifierModifier(pattern, close + 1) else start
    }

    private fun consumeQuantifierModifier(
        pattern: String,
        index: Int,
    ): Int =
        if (index < pattern.length && (pattern[index] == '?' || pattern[index] == '+')) {
            index + 1
        } else {
            index
        }
}
