package com.zkwz.spatialstudio.diagnostics

/**
 * One structured log record.
 *
 * `toJsonLine()` writes all 13 canonical keys; nullable values serialize as JSON null.
 * Hand-rolled JSON: no kotlinx-serialization dependency, zero reflection, R8 friendly.
 */
data class LogEvent(
    val timestampMono: Long,
    val timestampWall: String,
    val sessionId: String,
    val component: String,
    val level: LogLevel,
    val event: String,
    val windowId: String?,
    val launchId: String?,
    val pid: Int,
    val durationMs: Long?,
    val result: String?,
    val errorCode: Int?,
    val fields: Map<String, String>,
) {
    fun toJsonLine(): String {
        val sb = StringBuilder(256)
        sb.append("{\"timestampMono\":").append(timestampMono)
        sb.append(",\"timestampWall\":\"").append(JsonEscaper.escape(timestampWall)).append('"')
        sb.append(",\"sessionId\":\"").append(JsonEscaper.escape(sessionId)).append('"')
        sb.append(",\"component\":\"").append(JsonEscaper.escape(component)).append('"')
        sb.append(",\"level\":\"").append(level.name).append('"')
        sb.append(",\"event\":\"").append(JsonEscaper.escape(event)).append('"')
        sb.append(",\"windowId\":").append(quoteOrNull(windowId))
        sb.append(",\"launchId\":").append(quoteOrNull(launchId))
        sb.append(",\"pid\":").append(pid)
        sb.append(",\"durationMs\":").append(durationMs ?: "null")
        sb.append(",\"result\":").append(quoteOrNull(result))
        sb.append(",\"errorCode\":").append(errorCode ?: "null")
        sb.append(",\"fields\":{")
        var first = true
        for ((k, v) in fields) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(JsonEscaper.escape(k)).append("\":\"")
                .append(JsonEscaper.escape(v)).append('"')
        }
        sb.append("}}")
        return sb.toString()
    }

    private fun quoteOrNull(v: String?): String =
        if (v == null) "null" else "\"${JsonEscaper.escape(v)}\""
}

/** Minimal JSON string escaper (RFC 8259). */
object JsonEscaper {
    fun escape(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c < ' ') {
                    sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(c)
                }
            }
        }
        return sb.toString()
    }
}
