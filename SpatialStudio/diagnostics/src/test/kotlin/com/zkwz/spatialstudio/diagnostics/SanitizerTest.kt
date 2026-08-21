package com.zkwz.spatialstudio.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class SanitizerTest {

    @Test
    fun sensitiveKeysAreRedacted() {
        val out = Sanitizer.sanitize(
            mapOf("password" to "abc", "api_token" to "x", "PRIVATE_KEY" to "y", "clipboard" to "z"),
            null,
        )
        assertEquals("[REDACTED]", out["password"])
        assertEquals("[REDACTED]", out["api_token"])
        assertEquals("[REDACTED]", out["PRIVATE_KEY"])
        assertEquals("[REDACTED]", out["clipboard"])
    }

    @Test
    fun normalValuesPassThrough() {
        val out = Sanitizer.sanitize(mapOf("user" to "alice", "kind" to "surface"), null)
        assertEquals("alice", out["user"])
        assertEquals("surface", out["kind"])
    }

    @Test
    fun longValuesAreTruncated() {
        val long = "x".repeat(501)
        val out = Sanitizer.sanitize(mapOf("payload" to long), null)
        assertEquals(256 + "[TRUNCATED]".length, out["payload"]!!.length)
        assert(out["payload"]!!.endsWith("[TRUNCATED]"))
    }

    @Test
    fun filesDirPrefixIsRewrittenToHome() {
        val out = Sanitizer.sanitize(
            mapOf("path" to "/data/user/0/com.zkwz.spatialstudio/files/logs/a.jsonl"),
            "/data/user/0/com.zkwz.spatialstudio/files",
        )
        assertEquals("~/logs/a.jsonl", out["path"])
    }

    @Test
    fun emptyMapStaysEmpty() {
        assertEquals(emptyMap<String, String>(), Sanitizer.sanitize(emptyMap(), null))
    }
}
