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
                {"v":2,"type":"event","tx":"tx-7","phase":"Committing","percent":null}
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
                """{"v":2,"id":"$id","ok":true,"tx":"tx-7","phase":"Completed"}""",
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
            """{"v":2,"id":"other-request","type":"event","tx":"tx-7","phase":"Committing"}""",
            """{"v":2,"type":"event","tx":"other-tx","phase":"Committing"}""",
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
            """{"v":2,"type":"event","tx":"tx-7","phase":"Committing"}""",
        )

        val result = client(factory).getTx()

        assertTrue(result is PkgResult.Err)
        assertEquals(1, factory.closedConnections)
    }

    @Test
    fun `matching commit error is returned without recovery polling`() = runBlocking {
        val factory = ScriptedConnectionFactory(
            """{"v":2,"ok":false,"errorCode":7003,"detail":"stale"}""",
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
            """{"v":2,"ok":true,"tx":"tx-8","generation":5,"planHash":"new-hash"}""",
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
        """{"v":2,"ok":true,"tx":"$tx","phase":"$phase","cancelRequested":false,"busy":$busy,"generation":5}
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
    }
}
