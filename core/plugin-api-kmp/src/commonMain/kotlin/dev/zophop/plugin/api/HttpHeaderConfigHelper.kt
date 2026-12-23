package dev.zophop.plugin.api

object HttpHeaderConfigHelper {
    /**
     * Ensures that [headerName] is present in the newline/comma-separated [headersText].
     * If not present, appends `[headerName]: ` (with blank value) so the UI can prompt for overrides
     * without exposing secrets in plain text.
     */
    fun ensureHeaderPresent(
        headersText: String?,
        headerName: String,
    ): String {
        val raw = headersText.orEmpty()
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val headerKeyPattern = headerName.trim().lowercase()
        val alreadyPresent =
            lines.any { line ->
                val key = line.substringBefore(':').substringBefore('=').trim().lowercase()
                key == headerKeyPattern
            }
        return if (!alreadyPresent) {
            val prefix = if (raw.isBlank()) "" else raw.trimEnd() + "\n"
            "$prefix$headerName: "
        } else {
            raw
        }
    }
}
