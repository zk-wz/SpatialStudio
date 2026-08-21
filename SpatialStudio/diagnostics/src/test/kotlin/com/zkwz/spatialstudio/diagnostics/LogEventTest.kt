package com.zkwz.spatialstudio.diagnostics

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogEventTest {

    private val allKeys = listOf(
        "timestampMono", "timestampWall", "sessionId", "component", "level", "event",
        "windowId", "launchId", "pid", "durationMs", "result", "errorCode", "fields",
    )

    private fun sample(): LogEvent = LogEvent(
        timestampMono = 42L,
        timestampWall = "2026-08-14T00:00:00Z",
        sessionId = "s-1",
        component = "diagnostics",
        level = LogLevel.INFO,
        event = Events.LOG_ROTATION,
        windowId = "win-1",
        launchId = "launch-1",
        pid = 7,
        durationMs = 3L,
        result = "ok",
        errorCode = 0,
        fields = mapOf("a" to "b"),
    )

    @Test
    fun jsonLineParsesAndContainsAll13CanonicalKeys() {
        val line = sample().toJsonLine()
        val obj = JSONObject(line)
        for (key in allKeys) {
            assertTrue("missing key $key", obj.has(key))
        }
        assertEquals(42L, obj.getLong("timestampMono"))
        assertEquals("win-1", obj.getString("windowId"))
        assertEquals(3L, obj.getLong("durationMs"))
        assertEquals(0, obj.getInt("errorCode"))
        assertEquals("b", obj.getJSONObject("fields").getString("a"))
    }

    @Test
    fun nullableValuesSerializeAsNull() {
        val event = sample().copy(
            windowId = null, launchId = null, durationMs = null, result = null, errorCode = null,
        )
        val obj = JSONObject(event.toJsonLine())
        assertTrue(obj.isNull("windowId"))
        assertTrue(obj.isNull("launchId"))
        assertTrue(obj.isNull("durationMs"))
        assertTrue(obj.isNull("result"))
        assertTrue(obj.isNull("errorCode"))
    }

    @Test
    fun escapingKeepsJsonValid() {
        val event = sample().copy(
            event = "line\"break\\slash\nnewline\ttab",
            fields = mapOf("k" to "v\"\\\n"),
        )
        val obj = JSONObject(event.toJsonLine())
        assertEquals("line\"break\\slash\nnewline\ttab", obj.getString("event"))
        assertEquals("v\"\\\n", obj.getJSONObject("fields").getString("k"))
    }

    @Test
    fun unknownKeysDoNotAffectReaders() {
        // Forward-compat contract: a reader must ignore unknown keys. We simulate by
        // appending an extra key to a valid line and parsing it.
        val line = sample().toJsonLine().dropLast(1) + ",\"futureKey\":123}"
        val obj = JSONObject(line)
        assertEquals(123, obj.getInt("futureKey"))
        assertEquals("diagnostics", obj.getString("component"))
    }
}
