package com.zkwz.spatialstudio.diagnostics

import android.util.Log

/** Human-readable one-line logcat summary. Never parsed for control flow. */
class LogcatSink(private val tag: String = "SpatialDesktop") : LogSink {

    override fun write(event: LogEvent) {
        val priority = when (event.level) {
            LogLevel.DEBUG -> Log.DEBUG
            LogLevel.INFO -> Log.INFO
            LogLevel.WARN -> Log.WARN
            LogLevel.ERROR -> Log.ERROR
        }
        val levelChar = event.level.name.first()
        val sb = StringBuilder(128)
        sb.append(levelChar).append(' ').append(event.component).append(' ').append(event.event)
        if (event.errorCode != null) sb.append(" code=").append(event.errorCode)
        if (event.durationMs != null) sb.append(" dur=").append(event.durationMs)
        if (event.windowId != null) sb.append(" win=").append(event.windowId)
        if (event.fields.isNotEmpty()) {
            sb.append(" fields=")
            var first = true
            for ((k, v) in event.fields) {
                if (!first) sb.append(',')
                first = false
                sb.append(k).append('=').append(v)
            }
        }
        Log.println(priority, tag, sb.toString())
    }

    override fun flush() = Unit
}
