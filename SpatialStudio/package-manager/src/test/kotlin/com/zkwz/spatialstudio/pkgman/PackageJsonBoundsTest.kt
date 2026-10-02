package com.zkwz.spatialstudio.pkgman

import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PackageJsonBoundsTest {
    @Test fun exactDepthAccepted() {
        val row = nested(PackageJsonBounds.MAX_DEPTH - 1)
        PackageJsonBounds.check(row)
        JSONObject(row)
    }

    @Test fun oneExcessLevelAndDeepPayloadRejectedBeforeParser() {
        for (levels in listOf(PackageJsonBounds.MAX_DEPTH, 10000)) {
            val row = nested(levels)
            assertTrue(row.length < PackageResponseReader.MAX_PAYLOAD_BYTES)
            rejected(row)
        }
    }

    @Test fun quotedBracketsAndEscapedQuotesDoNotCountAsDepth() {
        val text = "[]{}".repeat(1000) + "\"\\ / 中文"
        val row = JSONObject().put("message", text).toString()
        PackageJsonBounds.check(row)
        assertEquals(text, JSONObject(row).getString("message"))
    }

    @Test fun malformedStructureRejected() {
        for (row in listOf("", "[]", "{]", "{\"a\":[]", "{\"a\":\"unfinished}", "{}{}", "{} false")) rejected(row)
    }

    @Test fun parserExtensionsCannotBypassStringTracking() {
        for (row in listOf("{'a':1}", "{/*comment*/\"a\":1}", "{#comment\n\"a\":1}", "{\"a\"=1}", "{\"a\":\"\\q\"}")) rejected(row)
    }

    @Test fun normalPlanAndUnicodeEscapesAccepted() {
        PackageJsonBounds.check(""" {"v":2,"adds":[{"name":"foot"}],"ok":true,"percent":null,"message":"\u4e2d","bytes":1e2} """)
    }

    private fun nested(arrays: Int) = "{\"value\":" + "[".repeat(arrays) + "0" + "]".repeat(arrays) + "}"
    private fun rejected(row: String) {
        assertThrows(IOException::class.java) { PackageJsonBounds.check(row) }
    }
}
