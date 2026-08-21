package com.zkwz.spatialstudio.diagnostics

import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter

/**
 * Rolling JSONL file sink, app-private directory.
 *
 * Files: `events-0.jsonl` (current) .. `events-<maxFiles-1>.jsonl` (oldest).
 * Byte counting uses UTF-8 bytes of line + newline, so rotation reflects actual
 * disk usage; re-opening an existing file initializes the counter from its size.
 */
class JsonlFileSink(
    private val dir: File,
    private val maxFileBytes: Long = 4 * 1024 * 1024,
    private val maxFiles: Int = 5,
) : LogSink {

    var onRotation: (() -> Unit)? = null

    /** Directory the rolling files live in (exposed for StructuredLog's log_rotation event). */
    val directory: File get() = dir
    private val lock = Any()
    private var writer: BufferedWriter? = null
    private var currentBytes: Long = 0

    init {
        dir.mkdirs()
    }

    private fun currentFile(): File = File(dir, "events-0.jsonl")

    override fun write(event: LogEvent) {
        synchronized(lock) {
            ensureWriter()
            val line = event.toJsonLine()
            writer!!.write(line)
            writer!!.newLine()
            currentBytes += line.toByteArray(Charsets.UTF_8).size + System.lineSeparator().toByteArray(Charsets.UTF_8).size
            if (currentBytes > maxFileBytes) rotateLocked()
        }
    }

    override fun flush() {
        synchronized(lock) { writer?.flush() }
    }

    private fun ensureWriter() {
        if (writer == null) {
            currentBytes = currentFile().length()
            writer = BufferedWriter(FileWriter(currentFile(), true))
        }
    }

    private fun rotateLocked() {
        writer?.close()
        writer = null
        for (i in maxFiles - 1 downTo 0) {
            val src = File(dir, "events-$i.jsonl")
            if (!src.exists()) continue
            if (i == maxFiles - 1) {
                src.delete()
            } else {
                val dst = File(dir, "events-${i + 1}.jsonl")
                if (dst.exists()) dst.delete()
                if (!src.renameTo(dst)) {
                    // rename failed (e.g. handle still open): drop the block rather than grow events-0 forever
                    src.delete()
                }
            }
        }
        ensureWriter()
        onRotation?.invoke()
    }
}
