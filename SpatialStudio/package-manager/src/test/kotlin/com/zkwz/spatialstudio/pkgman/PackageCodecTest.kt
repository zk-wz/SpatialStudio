package com.zkwz.spatialstudio.pkgman

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageCodecTest {

    @Test
    fun `details page requires metadata and complete bounded filesystem paths`() {
        val base = """{"name":"pkg","generation":7,"epoch":"epoch","offset":0,"nextOffset":null,"totalFiles":0,"desktopFiles":[]}"""
        for (field in listOf("generation", "epoch", "offset", "nextOffset", "totalFiles", "desktopFiles")) {
            val obj = JSONObject(base).apply { remove(field) }
            org.junit.Assert.assertThrows(Exception::class.java) { PackageCodec.parseDetailsPage(obj) }
        }
        for ((field, value) in listOf("generation" to -1, "offset" to -1, "totalFiles" to 100001,
            "totalFiles" to "0", "epoch" to 3)) {
            org.junit.Assert.assertThrows(Exception::class.java) { PackageCodec.parseDetailsPage(JSONObject(base).put(field, value)) }
        }
        val prefix = "usr/share/applications/"
        for (path in listOf(prefix + "bad" + 0.toChar() + ".desktop", "/outside.desktop", prefix + "nested/pkg.desktop", prefix + "文件".repeat(43) + ".desktop")) {
            val obj = JSONObject(base).put("totalFiles", 1).put("desktopFiles", org.json.JSONArray().put(path))
            org.junit.Assert.assertThrows(Exception::class.java) { PackageCodec.parseDetailsPage(obj) }
        }
        val exact = prefix + "x".repeat(247) + ".desktop"
        assertEquals(278, exact.toByteArray().size)
        val obj = JSONObject(base).put("totalFiles", 1).put("desktopFiles", org.json.JSONArray().put(exact))
        assertEquals(exact, PackageCodec.parseDetailsPage(obj).info.desktopFiles.single())
        val many = org.json.JSONArray()
        repeat(129) { many.put(prefix + "pkg-$it.desktop") }
        org.junit.Assert.assertThrows(Exception::class.java) {
            PackageCodec.parseDetailsPage(JSONObject(base).put("totalFiles", 129).put("desktopFiles", many))
        }
    }

    @Test
    fun `plan page requires all metadata and bounded item arrays`() {
        val base = """{"tx":"tx-1","generation":3,"planHash":"hash","offset":0,"nextOffset":null,
            "totalItems":0,"adds":[],"upgrades":[],"removes":[],"downloadBytes":10,"installBytes":20,"unknownSizes":false}"""
        for (field in listOf("tx", "generation", "planHash", "offset", "nextOffset", "totalItems",
            "adds", "upgrades", "removes", "downloadBytes", "installBytes", "unknownSizes")) {
            val obj = JSONObject(base).apply { remove(field) }
            org.junit.Assert.assertThrows(Exception::class.java) { PackageCodec.parsePlanPage(obj) }
        }
        for ((field, value) in listOf("tx" to "", "generation" to -1, "offset" to -1,
            "totalItems" to 100001, "totalItems" to 0.5, "downloadBytes" to "10", "installBytes" to -1,
            "unknownSizes" to "false")) {
            org.junit.Assert.assertThrows(Exception::class.java) { PackageCodec.parsePlanPage(JSONObject(base).put(field, value)) }
        }
        val many = org.json.JSONArray()
        repeat(129) { many.put(JSONObject().put("name", "pkg-$it")) }
        org.junit.Assert.assertThrows(Exception::class.java) {
            PackageCodec.parsePlanPage(JSONObject(base).put("totalItems", 129).put("adds", many))
        }
        assertEquals(0, PackageCodec.parsePlanPage(JSONObject(base)).totalItems)
    }

    @Test
    fun `page metadata and item count are required and bounded`() {
        val base = """{"generation":1,"epoch":"epoch","offset":0,"nextOffset":null,"packages":[]}"""
        for (field in listOf("generation", "epoch", "offset", "nextOffset", "packages")) {
            val obj = JSONObject(base)
            obj.remove(field)
            org.junit.Assert.assertThrows(Exception::class.java) { PackageCodec.parsePage(obj) }
        }
        val many = org.json.JSONArray()
        repeat(129) { many.put(JSONObject().put("name", "pkg-$it")) }
        org.junit.Assert.assertThrows(Exception::class.java) { PackageCodec.parsePage(JSONObject(base).put("packages", many)) }
        assertEquals(emptyList<PkgInfo>(), PackageCodec.parsePage(JSONObject(base)).packages)
    }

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
            {"v":5,"ok":true,"tx":"tx-1","generation":3,"planHash":"abc",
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
    fun `v5 event json parses null percent`() {
        val o = JSONObject(
            """
            {"v":5,"type":"event","id":"pkg-1","tx":"tx-9","phase":"Downloading",
             "percent":null,"bytes":12,"totalBytes":100,"package":"foot","message":""}
            """.trimIndent(),
        )
        assertEquals(5, PackageCodec.protocolVersion(o))
        val ev = PackageCodec.parseEvent(o)
        assertEquals("tx-9", ev.tx)
        assertEquals("Downloading", ev.phase)
        assertNull(ev.percent)
        assertEquals(12L, ev.bytes)
        assertEquals(100L, ev.totalBytes)
        assertEquals("foot", ev.packageName)
    }

    @Test
    fun `v5 event json parses omitted percent as unknown`() {
        val o = JSONObject(
            """{"v":5,"type":"event","id":"i","tx":"t","phase":"Verifying",
                "bytes":0,"totalBytes":0,"package":"","message":""}""",
        )
        assertNull(PackageCodec.parseEvent(o).percent)
    }

    @Test
    fun `get_tx idle snapshot`() {
        val o = JSONObject(
            """{"v":5,"ok":true,"tx":"","phase":"Idle","cancelRequested":false,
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
        val o = JSONObject("""{"v":5,"ok":true,"deferred":true}""")
        assertTrue(PackageCodec.parseCancelDeferred(o))
    }

    @Test
    fun `get_details extends pkg info`() {
        val o = JSONObject(
            """{"v":5,"ok":true,"name":"foot","version":"1.16.2","description":"term",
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
