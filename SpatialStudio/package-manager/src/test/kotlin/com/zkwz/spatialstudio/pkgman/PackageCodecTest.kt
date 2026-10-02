package com.zkwz.spatialstudio.pkgman

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageCodecTest {
    @Test
    fun `transaction snapshot rejects missing fields and coerced types`() {
        val base = """{"tx":"tx-1","phase":"Completed","cancelRequested":false,"busy":false,"generation":1}"""
        for (field in listOf("tx", "phase", "cancelRequested", "busy", "generation")) {
            val obj = JSONObject(base)
            obj.remove(field)
            org.junit.Assert.assertThrows(Exception::class.java) { PackageCodec.parseTx(obj) }
        }
        for ((field, value) in listOf("busy" to "false", "cancelRequested" to 0,
            "generation" to -1, "generation" to 1.5, "phase" to "Unknown", "tx" to "")) {
            val obj = JSONObject(base).put(field, value)
            org.junit.Assert.assertThrows(Exception::class.java) { PackageCodec.parseTx(obj) }
        }
    }

    @Test
    fun `resolving before identity assignment remains a valid snapshot`() {
        val obj = JSONObject("""{"tx":"","phase":"Resolving","cancelRequested":false,"busy":true,"generation":1}""")
        assertEquals("Resolving", PackageCodec.parseTx(obj).phase)
    }

    @Test
    fun `missing v is a protocol error`() {
        val o = JSONObject("""{"id":"x","ok":true}""")
        assertFalse(o.has("v"))
        assertEquals(-1, PackageCodec.protocolVersion(o))
        assertFalse(PackageCodec.isProtocolOk(o))
    }

    @Test
    fun `v1 is a protocol error`() {
        val o = JSONObject("""{"v":1,"id":"x","ok":true}""")
        assertEquals(1, PackageCodec.protocolVersion(o))
        assertFalse(PackageCodec.isProtocolOk(o))
    }

    @Test
    fun `plan hash fields round trip`() {
        val o = JSONObject(
            """
            {"v":2,"ok":true,"tx":"tx-1","generation":3,"planHash":"abc",
             "adds":[{"name":"foot","version":"1.16","description":"term"}],
             "upgrades":[],"removes":[],"downloadBytes":10,"installBytes":20,
             "unknownSizes":false}
            """.trimIndent(),
        )
        assertTrue(PackageCodec.isProtocolOk(o))
        val plan = PackageCodec.parsePlan(o)
        assertEquals("tx-1", plan.tx)
        assertEquals(3, plan.generation)
        assertEquals("abc", plan.planHash)
        assertEquals("foot", plan.adds.single().name)
        assertEquals("term", plan.adds.single().description)
        assertEquals(10L, plan.downloadBytes)
        assertEquals(20L, plan.installBytes)
        assertFalse(plan.unknownSizes)
    }

    @Test
    fun `v2 event json parses null percent`() {
        val o = JSONObject(
            """
            {"v":2,"type":"event","id":"pkg-1","tx":"tx-9","phase":"Downloading",
             "percent":null,"bytes":12,"totalBytes":100,"package":"foot","message":""}
            """.trimIndent(),
        )
        assertEquals(2, PackageCodec.protocolVersion(o))
        val ev = PackageCodec.parseEvent(o)
        assertEquals("tx-9", ev.tx)
        assertEquals("Downloading", ev.phase)
        assertNull(ev.percent)
        assertEquals(12L, ev.bytes)
        assertEquals(100L, ev.totalBytes)
        assertEquals("foot", ev.packageName)
    }

    @Test
    fun `v2 event json parses omitted percent as unknown`() {
        val o = JSONObject(
            """{"v":2,"type":"event","id":"i","tx":"t","phase":"Verifying",
                "bytes":0,"totalBytes":0,"package":"","message":""}""",
        )
        assertNull(PackageCodec.parseEvent(o).percent)
    }

    @Test
    fun `get_tx idle snapshot`() {
        val o = JSONObject(
            """{"v":2,"ok":true,"tx":"","phase":"Idle","cancelRequested":false,
                "busy":false,"generation":4}""",
        )
        val snap = PackageCodec.parseTx(o)
        assertEquals("", snap.tx)
        assertEquals("Idle", snap.phase)
        assertFalse(snap.cancelRequested)
        assertFalse(snap.busy)
        assertEquals(4, snap.generation)
    }

    @Test
    fun `cancel deferred true`() {
        val o = JSONObject("""{"v":2,"ok":true,"deferred":true}""")
        assertTrue(PackageCodec.parseCancelDeferred(o))
    }

    @Test
    fun `get_details extends pkg info`() {
        val o = JSONObject(
            """{"v":2,"ok":true,"name":"foot","version":"1.16.2","description":"term",
                "installed":true,"architecture":"aarch64","repo":"extra",
                "downloadSize":1,"installSize":2,
                "desktopFiles":["usr/share/applications/foot.desktop"]}""",
        )
        val info = PackageCodec.parseDetails(o)
        assertEquals("aarch64", info.arch)
        assertEquals("extra", info.repo)
        assertEquals(2L, info.installSize)
        assertEquals(listOf("usr/share/applications/foot.desktop"), info.desktopFiles)
    }
}
