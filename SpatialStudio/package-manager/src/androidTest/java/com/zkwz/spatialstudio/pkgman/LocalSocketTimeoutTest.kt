package com.zkwz.spatialstudio.pkgman

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.io.File
import java.util.UUID

/** Real Android AF_UNIX checks; this does not substitute for the guest PackageService Gate. */
@RunWith(AndroidJUnit4::class)
class LocalSocketTimeoutTest {
    @Test(timeout = 10_000)
    fun missingSocketFactoryRetriesRespectBudget() {
        val path = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            "missing-${UUID.randomUUID()}.sock")
        val started = System.nanoTime()
        try {
            AndroidPackageConnectionFactory.connect(path, 200)
            fail("missing endpoint unexpectedly connected")
        } catch (_: IOException) {
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            Log.i("PackageSocketTest", "factory-retry elapsedMs=$elapsedMs")
            assertTrue("retry budget elapsedMs=$elapsedMs", elapsedMs in 180..1000)
        }
    }

    @Test(timeout = 10_000)
    fun silentPeerReadTimesOut() = withPair { client, _ ->
        expectBoundedFailure("read") { client.inputStream.read() }
    }

    @Test(timeout = 10_000)
    fun nonReadingPeerWriteTimesOut() = withPair { client, _ ->
        client.sendBufferSize = 4096
        expectBoundedFailure("write") { client.outputStream.write(ByteArray(1024 * 1024)) }
    }

    @Test(timeout = 10_000)
    fun fullAcceptQueueConnectTimesOut() {
        withFilesystemServer { path, _ ->
            val clients = mutableListOf<PackageConnection>()
            try {
                var saturated = false
                for (attempt in 0 until 128) {
                    val started = System.nanoTime()
                    try {
                        clients += AndroidPackageConnectionFactory.connect(path, 100)
                    } catch (_: IOException) {
                        assertElapsed("connect", started)
                        saturated = true
                        break
                    }
                }
                assertTrue("no connections reached the listening socket", clients.isNotEmpty())
                assertTrue("accept queue did not saturate", saturated)
            } finally {
                clients.forEach { runCatching { it.close() } }
            }
        }
    }

    @Test(timeout = 10_000)
    fun factoryConnectsToFilesystemSocket() = withFilesystemServer { path, server ->
        val connection = AndroidPackageConnectionFactory.connect(path, 500)
        val peer = server.accept()
        try {
            connection.setReadTimeout(100)
            peer.outputStream.write(42)
            org.junit.Assert.assertEquals(42, connection.input.read())
        } finally {
            peer.close()
            connection.close()
        }
    }

    private fun withFilesystemServer(block: (File, LocalServerSocket) -> Unit) {
        val path = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            "s-${UUID.randomUUID().toString().take(8)}")
        val bound = LocalSocket()
        var server: LocalServerSocket? = null
        try {
            bound.bind(LocalSocketAddress(path.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM))
            server = LocalServerSocket(bound.fileDescriptor)
            block(path, server)
        } finally {
            runCatching { server?.close() }
            runCatching { bound.close() }
            path.delete()
        }
    }

    private fun withPair(block: (LocalSocket, LocalSocket) -> Unit) {
        val server = LocalServerSocket("pkg-timeout-${UUID.randomUUID()}")
        val client = LocalSocket()
        var peer: LocalSocket? = null
        try {
            client.connect(server.localSocketAddress)
            peer = server.accept()
            client.soTimeout = 100
            block(client, peer)
        } finally {
            runCatching { peer?.close() }
            runCatching { client.close() }
            server.close()
        }
    }

    private fun expectBoundedFailure(operation: String, block: () -> Unit) {
        val started = System.nanoTime()
        try {
            block()
            fail("$operation unexpectedly succeeded")
        } catch (_: IOException) {
            assertElapsed(operation, started)
        }
    }

    private fun assertElapsed(operation: String, started: Long) {
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        Log.i("PackageSocketTest", "$operation elapsedMs=$elapsedMs")
        assertTrue("$operation failed before the configured timeout: $elapsedMs", elapsedMs >= 50)
        assertTrue("$operation exceeded timeout tolerance: $elapsedMs", elapsedMs < 2000)
    }
}
