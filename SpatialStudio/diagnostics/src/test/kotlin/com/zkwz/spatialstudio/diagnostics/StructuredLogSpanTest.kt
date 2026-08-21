package com.zkwz.spatialstudio.diagnostics

import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.SessionId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

private class RecordingSink : LogSink {
    val events = CopyOnWriteArrayList<LogEvent>()
    override fun write(event: LogEvent) { events.add(event) }
    override fun flush() = Unit
}

class StructuredLogSpanTest {

    @After
    fun tearDown() {
        StructuredLog.reset()
    }

    private fun init(sink: RecordingSink) {
        StructuredLog.reset()
        StructuredLog.init(
            SessionId("s-test"), sink,
            monotonicNow = { System.nanoTime() },
            pidProvider = { 42 },
        )
    }

    @Test
    fun spanDurationIsMillisecondsNotNanoseconds() = runBlocking {
        val sink = RecordingSink()
        StructuredLog.reset()
        var now = 0L
        StructuredLog.init(
            SessionId("s-test"), sink,
            monotonicNow = { now },
            pidProvider = { 42 },
        )
        StructuredLog.span(Component.RUNTIME_SUPERVISOR, "test_span_ms") {
            now = 5_000_000L
        }
        StructuredLog.awaitDrained()
        val end = sink.events.first { it.event == "test_span_ms" && it.fields["phase"] == "end" }
        assertEquals(5L, end.durationMs)
    }

    @Test
    fun spanEmitsBeginAndEndSharingSpanId() = runBlocking {
        val sink = RecordingSink()
        init(sink)
        val result = StructuredLog.span(Component.DIAGNOSTICS, Events.LOG_ROTATION) { 7 }
        assertEquals(7, result)
        StructuredLog.awaitDrained()

        val begin = sink.events.single { it.fields["phase"] == "begin" }
        val end = sink.events.single { it.fields["phase"] == "end" }
        assertEquals(begin.fields["spanId"], end.fields["spanId"])
        assertTrue(end.durationMs!! >= 0)
        assertEquals("ok", end.result)
        assertEquals(null, end.errorCode)
        assertEquals(42, end.pid)
        assertEquals("s-test", end.sessionId)
    }

    @Test
    fun spanLogsErrorAndRethrows() = runBlocking {
        val sink = RecordingSink()
        init(sink)
        val thrown = assertThrows(RuntimeException::class.java) {
            StructuredLog.span(
                Component.DIAGNOSTICS, Events.DIAG_EXPORT, errorCode = ErrorCode.EXPORT_FAILED,
            ) { throw RuntimeException("boom") }
        }
        assertEquals("boom", thrown.message)
        StructuredLog.awaitDrained()

        val end = sink.events.single { it.fields["phase"] == "end" }
        assertEquals("error", end.result)
        assertEquals(ErrorCode.EXPORT_FAILED.code, end.errorCode)
        assertEquals(LogLevel.ERROR, end.level)
    }

    @Test
    fun minLevelGateDropsVerboseEventsBeforeChannel() = runBlocking {
        val sink = RecordingSink()
        StructuredLog.reset()
        StructuredLog.init(
            SessionId("s-gate"), sink,
            monotonicNow = { System.nanoTime() },
            pidProvider = { 1 },
            minLevel = LogLevel.INFO,
        )
        StructuredLog.event(LogLevel.DEBUG, Component.DIAGNOSTICS, Events.LOG_ROTATION)
        StructuredLog.event(LogLevel.INFO, Component.DIAGNOSTICS, Events.LOG_ROTATION)
        StructuredLog.awaitDrained()
        assertEquals(1, sink.events.size)
        assertEquals(LogLevel.INFO, sink.events[0].level)
    }

    @Test
    fun warnEventsFlushSinks() = runBlocking {
        val sink = RecordingSink()
        init(sink)
        StructuredLog.event(LogLevel.WARN, Component.DIAGNOSTICS, Events.LOG_OVERFLOW)
        StructuredLog.awaitDrained()
        assertEquals(1, sink.events.size)
        assertEquals(LogLevel.WARN, sink.events[0].level)
    }

    @Test
    fun fieldsAreSanitizedBeforeAnySinkSeesThem() = runBlocking {
        val sink = RecordingSink()
        init(sink)
        StructuredLog.event(
            LogLevel.INFO, Component.DIAGNOSTICS, Events.LOG_ROTATION,
            fields = mapOf("password" to "plaintext"),
        )
        StructuredLog.awaitDrained()
        val event = sink.events.single()
        assertEquals("[REDACTED]", event.fields["password"])
    }
}
