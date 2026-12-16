package com.zkwz.spatialstudio.pkgman

import com.zkwz.spatialstudio.runtime.api.ErrorCode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class PackageClientTest {
    @Test fun `finishing retry uses its RPC and unknown commit discovers finishing failure without recommitting`() = runBlocking {
        val factory = ScriptedConnectionFactory("", txSnapshot("tx-7", "PostProcessingFailed", false),
            """{"v":5,"ok":true}""")
        val c = client(factory)
        val commit = c.commit(plan("tx-7"))
        assertTrue(commit is PkgResult.Err && commit.code == ErrorCode.PKG_COMMIT_FAILED)
        assertTrue((commit as PkgResult.Err).detail.startsWith("packages installed"))
        assertTrue(c.retryPostprocessing("tx-7") is PkgResult.Ok)
        assertEquals(listOf("commit", "get_tx", "retry_postprocessing"), factory.ops())
    }
    @Test fun `confirmed repair uses dedicated commit and keeps the conflict code`() = runBlocking {
        val factory = ScriptedConnectionFactory("""{"v":5,"ok":false,"errorCode":7009,"detail":"file_conflicts"}""")
        val result = client(factory).commitRepair(plan("tx-repair")) {}
        assertTrue(result is PkgResult.Err && result.code == ErrorCode.PKG_DEPENDENCY_CONFLICT)
        assertEquals(listOf("commit_repair"), factory.ops())
    }

    @Test fun `install repair requests database recovery without submitting a transaction`() = runBlocking {
        val factory = ScriptedConnectionFactory("""{"v":5,"ok":true}""")
        assertTrue(client(factory).repairInstall() is PkgResult.Ok)
        assertEquals(listOf("repair_install"), factory.ops())
    }

    @Test fun `lock repair uses its explicit RPC and preserves busy errors`() = runBlocking {
        val factory = ScriptedConnectionFactory("""{"v":5,"ok":false,"errorCode":7002,"detail":"in use"}""",
            """{"v":5,"ok":true}""")
        val c = client(factory)
        val blocked = c.repairLock()
        assertTrue(blocked is PkgResult.Err && blocked.code == ErrorCode.PKG_LOCK_BUSY)
        assertTrue(c.repairLock() is PkgResult.Ok)
        assertEquals(listOf("repair_lock", "repair_lock"), factory.ops())
    }

    @Test
    fun `pages share one operation deadline and never publish late final pages`() = runBlocking {
        for (op in listOf("list", "search", "details", "plan")) {
            var now = 0L
            val responses = when (op) {
                "details" -> arrayOf(detailsPage(0, 128, 128), detailsPage(128, 1, null, 129))
                "plan" -> arrayOf(planPage(0, 128, 128, total = 129), planPage(128, 1, null, total = 129))
                else -> arrayOf(page(0, 128, 128), page(128, 1, null))
            }
            val factory = ScriptedConnectionFactory(*responses)
            factory.beforeRead = { now += (if (op == "plan") 100_000L else 80_000L) * 1_000_000 }
            val c = PackageClient({ File("/ignored/package.sock") }, factory, 0, 1000, responseNanoTime = { now })
            val result = when (op) {
                "list" -> c.listInstalled()
                "search" -> c.search("pkg")
                "details" -> c.getDetails("pkg")
                else -> c.planSysupgrade()
            }
            assertTrue(result is PkgResult.Err)
            assertTrue((result as PkgResult.Err).detail.contains("deadline exceeded"))
            assertEquals(2, factory.closedConnections)
        }
    }

    @Test
    fun `recovery queries share total budget and reject late terminal`() = runBlocking {
        for (stepMs in listOf(400L, 600L)) {
            var now = 0L
            val factory = ScriptedConnectionFactory("", txSnapshot("tx-7", "Committing", true),
                txSnapshot("tx-7", "Completed", false))
            factory.beforeRead = { if (it == "get_tx") now += stepMs * 1_000_000 }
            val c = PackageClient({ File("/ignored/package.sock") }, factory, 0, 1000, responseNanoTime = { now })
            val result = c.commit(plan("tx-7"))
            assertEquals(stepMs == 400L, result is PkgResult.Ok)
            if (result is PkgResult.Err) assertTrue(result.detail.contains("recovery timed out"))
            assertEquals(listOf("commit", "get_tx", "get_tx"), factory.ops())
            assertEquals(3, factory.closedConnections)
        }
    }

    @Test
    fun `connection and request write time consume the same rpc budget`() = runBlocking {
        for (lateConnect in listOf(true, false)) {
            var now = 0L
            val delegate = ScriptedConnectionFactory(txSnapshot("tx-7", "Completed", false))
            var read = false
            delegate.beforeRead = { read = true }
            val factory = PackageConnectionFactory { path, timeout ->
                val connection = delegate.connect(path, timeout)
                if (lateConnect) now += 5_000L * 1_000_000
                object : PackageConnection by connection {
                    override val output: OutputStream = object : OutputStream() {
                        override fun write(value: Int) = connection.output.write(value)
                        override fun write(bytes: ByteArray) {
                            connection.output.write(bytes)
                            now += 5_000L * 1_000_000
                        }
                    }
                }
            }
            val c = PackageClient({ File("/ignored/package.sock") }, factory, 0, 1000, responseNanoTime = { now })
            assertTrue(c.getTx() is PkgResult.Err)
            assertTrue(!read)
            assertEquals(1, delegate.closedConnections)
        }
    }

    @Test
    fun `response deadline closes buffered commit events and recovers original tx`() = runBlocking {
        var now = 0L
        val factory = ScriptedConnectionFactory(
            """{"v":5,"type":"event","tx":"tx-7","phase":"Committing"}
               {"v":5,"type":"event","tx":"tx-7","phase":"Committing"}
               {"v":5,"ok":true}""".trimIndent(), txSnapshot("tx-7", "Completed", false))
        val c = PackageClient({ File("/ignored/package.sock") }, factory, 0, 1000, responseNanoTime = { now })
        var delivered = 0
        assertTrue(c.commit(plan("tx-7")) {
            delivered++
            now += 15L * 60 * 1000 * 1_000_000
        } is PkgResult.Ok)
        assertEquals(1, delivered)
        assertEquals(listOf("commit", "get_tx"), factory.ops())
        assertEquals(2, factory.closedConnections)
    }

    @Test
    fun `late readonly terminal returns timeout and closes connection`() = runBlocking {
        var now = 0L
        val factory = ScriptedConnectionFactory(txSnapshot("tx-7", "Completed", false))
        factory.beforeRead = { now += 5_000L * 1_000_000 }
        val c = PackageClient({ File("/ignored/package.sock") }, factory, 0, 1000, responseNanoTime = { now })
        val result = c.getTx() as PkgResult.Err
        assertEquals(ErrorCode.PKG_PROTOCOL_ERROR, result.code)
        assertTrue(result.detail.contains("deadline exceeded"))
        assertEquals(listOf("get_tx"), factory.ops())
        assertEquals(1, factory.closedConnections)
    }

    private val budgetEvent = """{"v":5,"type":"event","tx":"tx-7","phase":"Committing","percent":null}"""

    private fun budgetClient(factory: PackageConnectionFactory, events: Int = 100000, bytes: Long = 64L * 1024 * 1024) =
        PackageClient({ File("/ignored/package.sock") }, factory, 0, 1000, events, bytes)

    @Test
    fun `event count boundary accepts terminal without recovering`() = runBlocking {
        val factory = ScriptedConnectionFactory(List(3) { budgetEvent }.joinToString("\n") +
            "\n" + """{"v":5,"ok":true}""")
        var delivered = 0
        assertTrue(budgetClient(factory, events = 3).commit(plan("tx-7")) { delivered++ } is PkgResult.Ok)
        assertEquals(3, delivered)
        assertEquals(listOf("commit"), factory.ops())
        assertEquals(1, factory.closedConnections)
    }

    @Test
    fun `excess events close stream and recover only original transaction`() = runBlocking {
        for (terminal in listOf("Completed", "Failed", "Cancelled")) {
            val factory = ScriptedConnectionFactory(List(4) { budgetEvent }.joinToString("\n"),
                txSnapshot("tx-7", terminal, false))
            var delivered = 0
            val result = budgetClient(factory, events = 3).commit(plan("tx-7")) { delivered++ }
            assertEquals(3, delivered)
            assertEquals(terminal == "Completed", result is PkgResult.Ok)
            assertEquals(listOf("commit", "get_tx"), factory.ops())
            assertEquals(2, factory.closedConnections)
        }
    }

    @Test
    fun `byte budget includes terminal LF and exact limit succeeds`() = runBlocking {
        val terminal = """{"v":5,"ok":true}"""
        // Request IDs are pkg- plus a 36-character UUID; factory correlates each response.
        val exactBytes = listOf(budgetEvent, terminal).sumOf {
            JSONObject(it).put("id", "x".repeat(40)).toString().toByteArray(Charsets.UTF_8).size.toLong() + 1
        }
        for (short in listOf(false, true)) {
            val factory = if (short) ScriptedConnectionFactory("$budgetEvent\n$terminal", txSnapshot("tx-7", "Completed", false))
                else ScriptedConnectionFactory("$budgetEvent\n$terminal")
            var delivered = 0
            assertTrue(budgetClient(factory, bytes = exactBytes - if (short) 1 else 0)
                .commit(plan("tx-7")) { delivered++ } is PkgResult.Ok)
            assertEquals(1, delivered)
            assertEquals(if (short) listOf("commit", "get_tx") else listOf("commit"), factory.ops())
        }
    }

    @Test
    fun `stream byte budget stops before callback and recovers confirmed result`() = runBlocking {
        val factory = ScriptedConnectionFactory(budgetEvent, txSnapshot("tx-7", "Completed", false))
        var delivered = 0
        assertTrue(budgetClient(factory, bytes = 16).commit(plan("tx-7")) { delivered++ } is PkgResult.Ok)
        assertEquals(0, delivered)
        assertEquals(listOf("commit", "get_tx"), factory.ops())
        assertEquals(2, factory.closedConnections)
    }

    @Test
    fun `details merge every desktop path and preserve filenames`() = runBlocking {
        val factory = ScriptedConnectionFactory(detailsPage(0, 128, 128),
            detailsPage(128, 128, 256), detailsPage(256, 44, null))
        val result = client(factory).getDetails("pkg") as PkgResult.Ok
        assertEquals(300, result.value.desktopFiles.size)
        assertEquals("usr/share/applications/文件299\"\\.desktop", result.value.desktopFiles.last())
        assertEquals(listOf(0, 128, 256), factory.requestObjects().map { it.getInt("offset") })
        assertEquals(listOf("pkg", "pkg", "pkg"), factory.requestObjects().map { it.getString("name") })
        assertEquals("epoch-1", factory.requestObjects()[1].getString("epoch"))
        assertEquals(7, factory.requestObjects()[2].getInt("generation"))
    }

    @Test
    fun `details never publish changed metadata or truncated desktop lists`() = runBlocking {
        val bad = listOf(
            detailsPage(128, 1, null), detailsPage(128, 1, 130), detailsPage(128, 0, 129),
            JSONObject(detailsPage(128, 1, null)).put("generation", 8).toString(),
            JSONObject(detailsPage(128, 1, null)).put("epoch", "changed").toString(),
            JSONObject(detailsPage(128, 1, null)).put("version", "changed").toString(),
            JSONObject(detailsPage(128, 1, null)).put("name", "other").toString(),
            JSONObject(detailsPage(128, 1, null)).put("totalFiles", 129).toString(),
            """{"v":5,"ok":false,"errorCode":7003,"detail":"changed"}""",
        )
        for (second in bad) {
            val factory = ScriptedConnectionFactory(detailsPage(0, 128, 128), second)
            assertTrue(client(factory).getDetails("pkg") is PkgResult.Err)
            assertEquals(2, factory.closedConnections)
        }
    }

    @Test
    fun `details without desktop files are complete and old responses are rejected`() = runBlocking {
        val result = client(ScriptedConnectionFactory(detailsPage(0, 0, null, total = 0))).getDetails("pkg") as PkgResult.Ok
        assertTrue(result.value.desktopFiles.isEmpty())
        for (version in listOf(3, 4)) {
            assertTrue(client(ScriptedConnectionFactory("""{"v":$version,"ok":true,"name":"pkg","desktopFiles":[]}""")).getDetails("pkg") is PkgResult.Err)
        }
    }

    private fun detailsPage(offset: Int, count: Int, next: Int?, total: Int = 300): String {
        val files = org.json.JSONArray()
        repeat(count) { files.put("usr/share/applications/文件${offset + it}\"\\.desktop") }
        return JSONObject().put("v", 5).put("ok", true).put("name", "pkg").put("version", "1.0")
            .put("generation", 7).put("epoch", "epoch-1").put("offset", offset)
            .put("nextOffset", next ?: JSONObject.NULL).put("totalFiles", total).put("desktopFiles", files).toString()
    }

    @Test
    fun `large plans merge every action before publishing confirmation`() = runBlocking {
        for (op in listOf("plan_install", "plan_remove", "plan_sysupgrade")) {
            val factory = ScriptedConnectionFactory(planPage(0, 128, 128),
                planPage(128, 128, 256), planPage(256, 44, null))
            val c = client(factory)
            val result = when (op) {
                "plan_install" -> c.planInstall(listOf("pkg"))
                "plan_remove" -> c.planRemove(listOf("pkg"))
                else -> c.planSysupgrade()
            } as PkgResult.Ok
            assertEquals(100, result.value.adds.size)
            assertEquals(100, result.value.upgrades.size)
            assertEquals(100, result.value.removes.size)
            assertEquals((0 until 300).map { "pkg-$it" }.toSet(),
                (result.value.adds + result.value.upgrades + result.value.removes).map { it.name }.toSet())
            assertEquals(listOf(op, "get_plan_page", "get_plan_page"), factory.ops())
            for (request in factory.requestObjects().drop(1)) {
                assertEquals("tx-8", request.getString("tx"))
                assertEquals(5, request.getInt("generation"))
                assertEquals("new-hash", request.getString("planHash"))
            }
        }
    }

    @Test
    fun `plan page drift truncation and failures never publish partial plan`() = runBlocking {
        val malformed = listOf(
            JSONObject(planPage(128, 1, null)).put("tx", "tx-other").toString(),
            JSONObject(planPage(128, 1, null)).put("generation", 6).toString(),
            JSONObject(planPage(128, 1, null)).put("planHash", "changed").toString(),
            JSONObject(planPage(128, 1, null)).put("downloadBytes", 11).toString(),
            JSONObject(planPage(128, 1, null)).put("unknownSizes", true).toString(),
            planPage(128, 1, null), // prematurely declares final page
            planPage(128, 1, 130), // cursor skips an item
            planPage(128, 0, 129), // empty page promises progress
            planPage(127, 1, null),
            planPage(128, 1, null, total = 129),
            """{"v":5,"ok":false,"errorCode":7003,"detail":"plan snapshot changed"}""",
        )
        for (second in malformed) {
            val factory = ScriptedConnectionFactory(planPage(0, 128, 128), second)
            assertTrue(client(factory).planSysupgrade() is PkgResult.Err)
            assertEquals(2, factory.closedConnections)
            assertEquals(listOf("plan_sysupgrade", "get_plan_page"), factory.ops())
        }
    }

    @Test
    fun `empty plan is complete and old unpaged success is rejected`() = runBlocking {
        assertTrue(client(ScriptedConnectionFactory(planPage(0, 0, null, total = 0))).planSysupgrade() is PkgResult.Ok)
        for (version in listOf(2, 3, 4)) {
            assertTrue(client(ScriptedConnectionFactory("""{"v":$version,"ok":true,"tx":"tx-8"}""")).planSysupgrade() is PkgResult.Err)
        }
    }

    private fun planPage(offset: Int, count: Int, next: Int?, total: Int = 300, tx: String = "tx-8"): String {
        val arrays = List(3) { org.json.JSONArray() }
        repeat(count) { i -> arrays[(offset + i) % 3].put(JSONObject().put("name", "pkg-${offset + i}").put("version", "2.0")) }
        return JSONObject().put("v", 5).put("ok", true).put("tx", tx).put("generation", 5)
            .put("planHash", "new-hash").put("offset", offset).put("nextOffset", next ?: JSONObject.NULL)
            .put("totalItems", total).put("adds", arrays[0]).put("upgrades", arrays[1]).put("removes", arrays[2])
            .put("downloadBytes", 10).put("installBytes", 20).put("unknownSizes", false).toString()
    }

    @Test
    fun `installed packages merge full pages and pin identity`() = runBlocking {
        val factory = ScriptedConnectionFactory(
            page(0, 128, 128), page(128, 128, 256), page(256, 44, null),
        )
        val result = client(factory).listInstalled() as PkgResult.Ok
        assertEquals(300, result.value.size)
        assertEquals("pkg-299", result.value.last().name)
        val requests = factory.requestObjects()
        assertEquals(listOf(0, 128, 256), requests.map { it.getInt("offset") })
        assertTrue(!requests[0].has("epoch"))
        assertEquals("epoch-1", requests[1].getString("epoch"))
        assertEquals(7, requests[2].getInt("generation"))
    }

    @Test
    fun `search repeats query and never returns partial result after stale page`() = runBlocking {
        val factory = ScriptedConnectionFactory(page(0, 128, 128),
            """{"v":5,"ok":false,"errorCode":7003,"detail":"page snapshot changed"}""")
        val result = client(factory).search("pkg*")
        assertTrue(result is PkgResult.Err)
        assertEquals(ErrorCode.PKG_PLAN_STALE, (result as PkgResult.Err).code)
        assertEquals(listOf("pkg*", "pkg*"), factory.requestObjects().map { it.getString("query") })
    }

    @Test
    fun `changed epoch or generation and nonprogressing cursors are rejected`() = runBlocking {
        for (second in listOf(
            page(128, 1, null, epoch = "epoch-2"), page(128, 1, null, generation = 8),
            page(128, 1, 130), page(128, 0, 129),
        )) {
            val factory = ScriptedConnectionFactory(page(0, 128, 128), second)
            assertTrue(client(factory).listInstalled() is PkgResult.Err)
            assertEquals(2, factory.closedConnections)
        }
    }

    @Test
    fun `v2 helper is rejected instead of accepting clipped list`() = runBlocking {
        val factory = ScriptedConnectionFactory("""{"v":2,"ok":true,"packages":[]}""")
        assertTrue(client(factory).listInstalled() is PkgResult.Err)
    }

    private fun page(offset: Int, count: Int, next: Int?, epoch: String = "epoch-1", generation: Int = 7): String {
        val packages = org.json.JSONArray()
        repeat(count) { packages.put(JSONObject().put("name", "pkg-${offset + it}").put("version", "1.0")) }
        return JSONObject().put("v", 5).put("ok", true).put("generation", generation).put("epoch", epoch)
            .put("offset", offset).put("nextOffset", next ?: JSONObject.NULL).put("packages", packages).toString()
    }

    @Test
    fun `invalid transport rows close connection and return protocol error`() = runBlocking {
        for (bytes in listOf("x".repeat(65535).toByteArray(), "{}".toByteArray(), byteArrayOf(0xc3.toByte(), 0x28, 0x0a),
            ("{\"deep\":" + "[".repeat(10000) + "0" + "]".repeat(10000) + "}\n").toByteArray(),
            "{\"private marker\" true}\n".toByteArray())) {
            var closed = false
            val factory = PackageConnectionFactory { _, _ ->
                object : PackageConnection {
                    override val input = ByteArrayInputStream(bytes)
                    override val output = ByteArrayOutputStream()
                    override fun setReadTimeout(timeoutMs: Int) = Unit
                    override fun close() { closed = true }
                }
            }
            val result = client(factory).getTx()
            assertTrue(result is PkgResult.Err)
            assertEquals(ErrorCode.PKG_PROTOCOL_ERROR, (result as PkgResult.Err).code)
            assertTrue(!result.detail.contains("private marker"))
            if (String(bytes).contains("private marker")) assertEquals("invalid package JSON", result.detail)
            assertTrue(closed)
        }
    }

    @Test
    fun `commit disconnect recovers matching completed transaction`() = runBlocking {
        val factory = ScriptedConnectionFactory(
            """
                {"v":5,"type":"event","tx":"tx-7","phase":"Committing","percent":null}
            """.trimIndent() + "\n",
            txSnapshot("tx-7", "Committing", busy = true),
            txSnapshot("tx-7", "Completed", busy = false),
        )
        val client = client(factory)
        val events = mutableListOf<PkgEvent>()

        val result = client.commit(plan("tx-7"), events::add)

        assertTrue(result is PkgResult.Ok)
        assertEquals(listOf("Committing"), events.map { it.phase })
        assertEquals(listOf("commit", "get_tx", "get_tx"), factory.ops())
    }

    @Test
    fun `commit disconnect maps retained recovery terminal`() = runBlocking {
        val factory = ScriptedConnectionFactory(
            "",
            txSnapshot("tx-8", "RecoveryRequired", busy = false),
        )

        val result = client(factory).commit(plan("tx-8"))

        assertTrue(result is PkgResult.Err)
        result as PkgResult.Err
        assertEquals(ErrorCode.PKG_RECOVERY_REQUIRED, result.code)
        assertEquals(listOf("commit", "get_tx"), factory.ops())
    }

    @Test
    fun `commit disconnect maps retained failed and cancelled terminals`() = runBlocking {
        val cases = listOf(
            "Failed" to ErrorCode.PKG_COMMIT_FAILED,
            "Cancelled" to ErrorCode.PKG_CANCELLED,
        )

        cases.forEachIndexed { index, (phase, expected) ->
            val tx = "tx-${index + 20}"
            val factory = ScriptedConnectionFactory("", txSnapshot(tx, phase, busy = false))

            val result = client(factory).commit(plan(tx))

            assertTrue(result is PkgResult.Err)
            result as PkgResult.Err
            assertEquals(expected, result.code)
        }
    }

    @Test
    fun `commit disconnect does not adopt a different transaction`() = runBlocking {
        val factory = ScriptedConnectionFactory(
            "",
            txSnapshot("tx-new", "Completed", busy = false),
        )

        val result = client(factory).commit(plan("tx-old"))

        assertTrue(result is PkgResult.Err)
        result as PkgResult.Err
        assertEquals(ErrorCode.PKG_PROTOCOL_ERROR, result.code)
    }

    @Test
    fun `query rejects empty or mismatched request ids and closes connection`() = runBlocking {
        for (id in listOf("", "other-request")) {
            val factory = ScriptedConnectionFactory(
                """{"v":5,"id":"$id","ok":true,"tx":"tx-7","phase":"Completed"}""",
            )

            val result = client(factory).getTx()

            assertTrue(result is PkgResult.Err)
            assertEquals(ErrorCode.PKG_PROTOCOL_ERROR, (result as PkgResult.Err).code)
            assertEquals(1, factory.closedConnections)
        }
    }

    @Test
    fun `query rejects missing request id`() = runBlocking {
        val factory = ScriptedConnectionFactory(txSnapshot("tx-7", "Completed", false))
        factory.correlateIds = false

        val result = client(factory).getTx()

        assertTrue(result is PkgResult.Err)
        assertEquals(ErrorCode.PKG_PROTOCOL_ERROR, (result as PkgResult.Err).code)
        assertEquals(1, factory.closedConnections)
    }

    @Test
    fun `invalid commit events never reach callback`() = runBlocking {
        val invalidEvents = listOf(
            """{"v":1,"type":"event","tx":"tx-7","phase":"Committing"}""",
            """{"v":5,"id":"other-request","type":"event","tx":"tx-7","phase":"Committing"}""",
            """{"v":5,"type":"event","tx":"other-tx","phase":"Committing"}""",
        )
        for (event in invalidEvents) {
            val factory = ScriptedConnectionFactory(event, txSnapshot("other-tx", "Completed", false))
            val events = mutableListOf<PkgEvent>()

            val result = client(factory).commit(plan("tx-7"), events::add)

            assertTrue(result is PkgResult.Err)
            assertTrue(events.isEmpty())
            assertEquals(2, factory.closedConnections)
        }
    }

    @Test
    fun `query rejects unsolicited commit event`() = runBlocking {
        val factory = ScriptedConnectionFactory(
            """{"v":5,"type":"event","tx":"tx-7","phase":"Committing"}""",
        )

        val result = client(factory).getTx()

        assertTrue(result is PkgResult.Err)
        assertEquals(1, factory.closedConnections)
    }

    @Test
    fun `matching commit error is returned without recovery polling`() = runBlocking {
        val factory = ScriptedConnectionFactory(
            """{"v":5,"ok":false,"errorCode":7003,"detail":"stale"}""",
        )

        val result = client(factory).commit(plan("tx-7"))

        assertEquals(PkgResult.Err(ErrorCode.PKG_PLAN_STALE, "stale"), result)
        assertEquals(listOf("commit"), factory.ops())
        assertEquals(1, factory.closedConnections)
    }

    @Test
    fun `new plan waits until disconnected commit recovery finishes`() = runBlocking {
        val readingRecovery = CountDownLatch(1)
        val releaseRecovery = CountDownLatch(1)
        val factory = ScriptedConnectionFactory(
            "",
            txSnapshot("tx-7", "Completed", false),
            planPage(0, 0, null, total = 0, tx = "tx-8"),
        )
        factory.beforeRead = { op ->
            if (op == "get_tx") {
                readingRecovery.countDown()
                check(releaseRecovery.await(5, TimeUnit.SECONDS))
            }
        }
        val client = client(factory)
        val commit = async(Dispatchers.Default) { client.commit(plan("tx-7")) }
        try {
            assertTrue(readingRecovery.await(5, TimeUnit.SECONDS))
            val nextPlan = async(start = CoroutineStart.UNDISPATCHED) {
                client.planRemove(listOf("git"))
            }
            assertEquals(listOf("commit", "get_tx"), factory.ops())
            assertTrue(!nextPlan.isCompleted)
            releaseRecovery.countDown()
            assertTrue(commit.await() is PkgResult.Ok)
            assertTrue(nextPlan.await() is PkgResult.Ok)
            assertEquals(listOf("commit", "get_tx", "plan_remove"), factory.ops())
        } finally {
            releaseRecovery.countDown()
        }
    }

    private fun client(factory: PackageConnectionFactory) = PackageClient(
        socketPath = { File("/ignored/package.sock") },
        connectionFactory = factory,
        commitRecoveryPollMs = 0,
        commitRecoveryTimeoutMs = 1_000,
    )

    private fun plan(tx: String) = PkgPlan(
        tx = tx,
        generation = 4,
        planHash = "hash",
        adds = emptyList(),
        upgrades = emptyList(),
        removes = emptyList(),
        downloadBytes = 0,
        installBytes = 0,
    )

    private fun txSnapshot(tx: String, phase: String, busy: Boolean) =
        """{"v":5,"ok":true,"tx":"$tx","phase":"$phase","cancelRequested":false,"busy":$busy,"generation":5}
        """.trimIndent()

    private class ScriptedConnectionFactory(vararg responses: String) : PackageConnectionFactory {
        private val responses = ArrayDeque(responses.toList())
        private val requests = mutableListOf<ByteArrayOutputStream>()
        var closedConnections = 0
            private set
        var correlateIds = true
        var beforeRead: (String) -> Unit = {}

        override fun connect(path: File, timeoutMs: Int): PackageConnection {
            val response = responses.removeFirst()
            val request = ByteArrayOutputStream()
            requests += request
            return object : PackageConnection {
                override val input: InputStream
                    get() {
                        val requestObject = JSONObject(request.toString(Charsets.UTF_8.name()))
                        beforeRead(requestObject.getString("op"))
                        val requestId = requestObject.getString("id")
                        val correlated = response.lineSequence().filter { it.isNotBlank() }.map { line ->
                            val obj = JSONObject(line)
                            if (correlateIds && !obj.has("id")) obj.put("id", requestId)
                            obj.toString()
                        }.joinToString("\n", postfix = if (response.isBlank()) "" else "\n")
                        return ByteArrayInputStream(correlated.toByteArray())
                    }
                override val output: OutputStream = request
                override fun setReadTimeout(timeoutMs: Int) = Unit
                override fun close() { closedConnections++ }
            }
        }

        fun ops(): List<String> = requests.map { bytes ->
            Regex("\\\"op\\\":\\\"([^\\\"]+)\\\"")
                .find(bytes.toString(Charsets.UTF_8.name()))
                ?.groupValues
                ?.get(1)
                .orEmpty()
        }
        fun requestObjects(): List<JSONObject> = requests.map { JSONObject(it.toString(Charsets.UTF_8.name())) }
    }
}
