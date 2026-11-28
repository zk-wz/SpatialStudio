package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.LaunchId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class GuestSessionBusTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `concurrent application opens share one authenticated daemon`() = runBlocking {
        var daemon: GuestProcess? = null
        var starts = 0
        var pings = 0
        val id = LaunchId("bus-one")
        val bus = GuestSessionBus(
            sessionIdentity = { "session-one" }, registeredDaemon = { daemon },
            start = {
                starts++
                delay(10)
                daemon = GuestProcess(id, 123, sessionBusCommand())
                id
            },
            ping = { pings++; true },
        )
        assertTrue((1..12).map { async { bus.ensureReady() } }.awaitAll().all { it })
        assertEquals(1, starts)
        assertEquals(12, pings)
    }

    @Test fun `unknown startup never launches a competing daemon`() = runBlocking {
        var starts = 0
        val bus = GuestSessionBus({ "one" }, { null }, {
            starts++
            null
        }, { error("must not ping without registered daemon") })
        assertFalse(bus.ensureReady())
        assertFalse(bus.ensureReady())
        assertEquals(1, starts)
    }

    @Test fun `cancelled startup remains unknown until next session`() = runBlocking {
        var session = "one"
        var starts = 0
        val bus = GuestSessionBus({ session }, { null }, {
            starts++
            throw CancellationException("unknown remote delivery")
        }, { true })
        try { bus.ensureReady(); error("cancellation must propagate") }
        catch (_: CancellationException) { }
        assertFalse(bus.ensureReady())
        assertEquals(1, starts)
        session = "two"
        try { bus.ensureReady(); error("cancellation must propagate") }
        catch (_: CancellationException) { }
        assertEquals(2, starts)
    }

    @Test fun `registered process without authenticated response is not ready`() = runBlocking {
        val daemon = GuestProcess(LaunchId("live"), 123, sessionBusCommand())
        val bus = GuestSessionBus({ "one" }, { daemon }, { error("already registered") }, { false })
        assertFalse(bus.ensureReady())
    }

    @Test fun `fresh daemon waits for real response rather than exit timeout`() = runBlocking {
        var daemon: GuestProcess? = null
        var pings = 0
        val id = LaunchId("fresh")
        val bus = GuestSessionBus({ "one" }, { daemon }, {
            daemon = GuestProcess(id, 123, sessionBusCommand())
            id
        }, { ++pings == 2 })
        assertTrue(bus.ensureReady())
        assertEquals(2, pings)
    }

    @Test fun `fresh daemon exits before readiness does not retry or succeed`() = runBlocking {
        var daemon: GuestProcess? = null
        var pings = 0
        val id = LaunchId("exited")
        val bus = GuestSessionBus({ "one" }, { daemon }, {
            daemon = GuestProcess(id, 123, sessionBusCommand())
            id
        }, { pings++; daemon = null; false })
        assertFalse(bus.ensureReady())
        assertFalse(bus.ensureReady())
        assertEquals(1, pings)
    }

    @Test fun `daemon exit during readiness check does not permit application launch`() = runBlocking {
        var daemon: GuestProcess? = GuestProcess(LaunchId("live"), 123, sessionBusCommand())
        val bus = GuestSessionBus({ "one" }, { daemon }, { error("already registered") }, {
            daemon = null
            true
        })
        assertFalse(bus.ensureReady())
    }

    @Test fun `new session may start a replacement after prior unknown launch`() = runBlocking {
        var session = "one"
        var daemon: GuestProcess? = null
        var starts = 0
        val bus = GuestSessionBus({ session }, { daemon }, {
            starts++
            val id = LaunchId("bus-$session")
            if (session == "two") daemon = GuestProcess(id, 124, sessionBusCommand())
            id.takeIf { daemon != null }
        }, { true })
        assertFalse(bus.ensureReady())
        session = "two"
        assertTrue(bus.ensureReady())
        assertEquals(2, starts)
    }

    @Test fun `stale endpoint cleanup preserves symlink target and unrelated runtime`() {
        val runtime = temporary.newFolder("runtime")
        val target = temporary.newFile("user-data")
        val unrelated = File(runtime, "unrelated").apply { writeText("preserve") }
        val link = File(runtime, SESSION_BUS_SOCKET).toPath()
        Files.createSymbolicLink(link, target.toPath())
        assertTrue(cleanupStaleSessionBus(runtime))
        assertFalse(Files.exists(link, java.nio.file.LinkOption.NOFOLLOW_LINKS))
        assertTrue(target.exists())
        assertTrue(unrelated.exists())
    }

    @Test fun `unexpected directory at managed endpoint fails without deleting contents`() {
        val runtime = temporary.newFolder("runtime")
        val directory = File(runtime, SESSION_BUS_SOCKET).apply { mkdir() }
        val preserved = File(directory, "keep").apply { writeText("preserve") }
        assertFalse(cleanupStaleSessionBus(runtime))
        assertTrue(preserved.exists())
    }
}
