package dev.zophop.filter

import dev.zophop.plugin.api.RegexSafety

object SmsFilter {
    /**
     * Converts a wildcard pattern (e.g. "*HDFC*", "ICICI-*", "BANK?")
     * into an anchored regular expression string.
     */
    fun wildcardToRegex(wildcard: String): String {
        val sb = StringBuilder("^")
        for (char in wildcard) {
            when (char) {
                '*' -> sb.append(".*")
                '?' -> sb.append(".")
                '.', '+', '(', ')', '[', ']', '{', '}', '^', '$', '|', '\\' -> {
                    sb.append("\\").append(char)
                }
                else -> sb.append(char)
            }
        }
        sb.append("$")
        return sb.toString()
    }

    /**
     * Checks if sender matches any entry in the user-editable allowlist.
     */
    fun matchesAllowlist(
        sender: String,
        allowlist: List<String>,
    ): Boolean {
        val trimmedSender = sender.trim()
        if (trimmedSender.isEmpty()) return false

        val activeList = allowlist.map { it.trim() }.filter { it.isNotEmpty() }
        return if (activeList.isEmpty()) {
            true
        } else {
            activeList.any { matchesPattern(trimmedSender, it) }
        }
    }

    private fun matchesPattern(sender: String, patternStr: String): Boolean =
        if (patternStr == ".*" || patternStr == "*") {
            true
        } else {
            try {
                val regex = RegexSafety.safeCompile(wildcardToRegex(patternStr), setOf(RegexOption.IGNORE_CASE))
                RegexSafety.safeMatches(regex, sender)
            } catch (_: IllegalArgumentException) {
                false
            }
        }

    /**
     * Validates whether a keyword regex pattern string is syntactically valid and ReDoS-safe.
     */
    fun isValidRegex(regexStr: String): Boolean {
        if (regexStr.isBlank()) return false
        return RegexSafety.validatePattern(regexStr) == null
    }

    /**
     * Checks if the message body matches the keyword regex.
     */
    fun matchesKeyword(
        body: String,
        keywordRegexStr: String,
    ): Boolean {
        if (!isValidRegex(keywordRegexStr)) return false
        return try {
            val regex =
                RegexSafety.safeCompile(
                    keywordRegexStr,
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
                )
            RegexSafety.safeContainsMatchIn(regex, body)
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    /**
     * Evaluates if an incoming SMS should be forwarded based on both sender allowlist
     * AND body keyword matching.
     */
    fun shouldForward(
        sender: String,
        body: String,
        allowlist: List<String>,
        keywordRegexStr: String,
    ): Boolean = matchesAllowlist(sender, allowlist) && matchesKeyword(body, keywordRegexStr)
}
