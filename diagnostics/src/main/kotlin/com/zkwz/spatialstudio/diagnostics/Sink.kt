package com.zkwz.spatialstudio.diagnostics

/** A destination for structured log events. Implementations must be thread-safe. */
interface LogSink {
    fun write(event: LogEvent)
    fun flush()
}
