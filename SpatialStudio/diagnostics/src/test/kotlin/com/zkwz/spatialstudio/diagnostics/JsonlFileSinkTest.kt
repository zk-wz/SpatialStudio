package com.zkwz.spatialstudio.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class JsonlFileSinkTest {

    private fun sampleEvent(): LogEvent = LogEvent(
        timestampMono = 1L,
        timestampWall = "2026-08-14T00:00:00Z",
        sessionId = "s-test",
        component = "diagnostics",
        level = LogLevel.INFO,
        event = Events.LOG_ROTATION,
        windowId = "win-test",
        launchId = null,
        pid = 1,
        durationMs = null,
        result = "ok",
        errorCode = null,
        fields = mapOf("k" to "v".repeat(100)),
    )

    @Test
    fun rotationKeepsAtMostMaxFilesAndEmitsCallback() {
        val dir = Files.createTempDirectory("diag-rotation").toFile()
        try {
            var rotations = 0
            val sink = JsonlFileSink(dir, maxFileBytes = 64 * 1024, maxFiles = 5)
            sink.onRotation = { rotations++ }
            val event = sampleEvent()
            repeat(2000) { sink.write(event) }
            sink.flush()

            val files = dir.listFiles { f -> f.name.startsWith("events-") } ?: emptyArray()
            assertTrue("file count ${files.size} must be <= 5", files.size <= 5)
            assertTrue("rotation must have happened at least once", rotations > 0)
            // events-0 is the fresh file: it must hold only a small tail of writes
            val current = File(dir, "events-0.jsonl")
            assertTrue("current file must exist", current.exists())
            assertTrue(
                "current file ${current.length()} too large",
                current.length() < 64 * 1024 + 4096,
            )
            // oldest content was deleted: total bytes bounded by 5 * (max + one line)
            val total = files.sumOf { it.length() }
            assertTrue("total $total exceeds bound", total <= 5L * (64 * 1024 + 4096))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun writesAppendToEvents0() {
        val dir = Files.createTempDirectory("diag-append").toFile()
        try {
            val sink = JsonlFileSink(dir)
            sink.write(sampleEvent())
            sink.write(sampleEvent())
            sink.flush()
            val lines = File(dir, "events-0.jsonl").readLines()
            assertTrue(lines.size == 2)
        } finally {
            dir.deleteRecursively()
        }
    }
    @Test
    fun multibyteLinesCountUtf8Bytes() {
        val dir = Files.createTempDirectory("diag-utf8").toFile()
        try {
            val sink = JsonlFileSink(dir, maxFileBytes = 1024 * 1024, maxFiles = 3)
            val event = sampleEvent().copy(fields = mapOf("k" to "中文内容".repeat(20)))
            repeat(50) { sink.write(event) }
            sink.flush()
            val expected = (event.toJsonLine().toByteArray(Charsets.UTF_8).size +
                System.lineSeparator().toByteArray(Charsets.UTF_8).size) * 50L
            assertEquals(expected, File(dir, "events-0.jsonl").length())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun reopenInitializesCounterFromExistingFileSize() {
        val dir = Files.createTempDirectory("diag-reopen").toFile()
        try {
            val sink1 = JsonlFileSink(dir, maxFileBytes = 4 * 1024 * 1024, maxFiles = 3)
            sink1.write(sampleEvent())
            sink1.flush()
            val bytesAfterFirst = File(dir, "events-0.jsonl").length()

            // New sink = process restart. With the old counter-reset bug the
            // limit would only see the new line's bytes and never rotate.
            val sink2 = JsonlFileSink(dir, maxFileBytes = bytesAfterFirst + 1, maxFiles = 3)
            var rotations = 0
            sink2.onRotation = { rotations++ }
            sink2.write(sampleEvent())
            sink2.flush()
            assertEquals(
                "old file bytes must count towards the rotation limit",
                1,
                rotations,
            )
        } finally {
            dir.deleteRecursively()
        }
    }
}

