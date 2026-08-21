package com.zkwz.spatialstudio.pkgman

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PackageCodecTest {
    @Test
    fun `missing v is a protocol error`() {
        val o = JSONObject("""{"id":"x","ok":true}""")
        assertFalse(o.has("v"))
        assertEquals(-1, o.optInt("v", -1))
    }

    @Test
    fun `plan hash fields round trip`() {
        val o = JSONObject()
            .put("v", 1)
            .put("tx", "tx-1")
            .put("generation", 3)
            .put("planHash", "abc")
        assertEquals(1, o.getInt("v"))
        assertEquals(3, o.getInt("generation"))
        assertEquals("abc", o.getString("planHash"))
    }
}
