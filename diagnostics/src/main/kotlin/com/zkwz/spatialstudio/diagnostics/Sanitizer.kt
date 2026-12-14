package com.zkwz.spatialstudio.diagnostics

/**
 * Write-time redaction (FR-064). Applied to every event's fields before it enters
 * the channel, so no sink can ever observe sensitive plaintext.
 */
object Sanitizer {

    private val sensitiveKey = Regex("(?i)password|secret|token|private_?key|clipboard|keystroke")
    private const val MAX_VALUE_LENGTH = 256

    /**
     * @param filesDirPrefix app filesDir path; absolute-path values with this prefix
     *        are rewritten to `~/...`. Null disables path rewriting.
     */
    fun sanitize(fields: Map<String, String>, filesDirPrefix: String?): Map<String, String> {
        if (fields.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>(fields.size)
        for ((k, v) in fields) {
            var value = v
            value = if (sensitiveKey.containsMatchIn(k)) {
                "[REDACTED]"
            } else if (value.length > MAX_VALUE_LENGTH) {
                value.substring(0, MAX_VALUE_LENGTH) + "[TRUNCATED]"
            } else {
                value
            }
            if (filesDirPrefix != null && value.startsWith(filesDirPrefix)) {
                value = "~" + value.removePrefix(filesDirPrefix)
            }
            out[k] = value
        }
        return out
    }
}
