package com.zkwz.spatialstudio.runtime.api

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SessionCtlCodecTest {

    @Test
    fun `hello roundtrip`() {
        val msg = SessionCtlMessage.Hello(v = 4, pid = 42, version = "0.1.0")
        val back = SessionCtlCodec.decode(SessionCtlCodec.encode(msg))
        assertEquals(msg, back)
    }

    @Test
    fun `launch roundtrip keeps argv and env`() {
        val msg = SessionCtlMessage.Launch(
            v = 4,
            id = "launch-1",
            argv = listOf("/usr/bin/bash", "-c", "echo hi"),
            env = mapOf("HOME" to "/home/spatialdesktop", "TERM" to "xterm-256color"),
        )
        val back = SessionCtlCodec.decode(SessionCtlCodec.encode(msg))
        assertEquals(msg, back)
    }

    @Test
    fun `launch roundtrip keeps uid and gid`() {
        val msg = SessionCtlMessage.Launch(
            v = 7,
            id = "launch-2",
            argv = listOf("/usr/bin/foot"),
            env = mapOf("TERM" to "foot"),
            uid = 1000,
            gid = 1000,
        )
        val back = SessionCtlCodec.decode(SessionCtlCodec.encode(msg))
        assertEquals(msg, back)
    }

    @Test
    fun `launch roundtrip without identity keeps null`() {
        val msg = SessionCtlMessage.Launch(
            v = 7,
            id = "launch-3",
            argv = listOf("/usr/bin/id"),
        )
        val back = SessionCtlCodec.decode(SessionCtlCodec.encode(msg)) as SessionCtlMessage.Launch
        assertNull(back.uid)
        assertNull(back.gid)
    }

    @Test
    fun `exit roundtrip with both optional fields`() {
        val msg = SessionCtlMessage.Exit(v = 4, id = "x", pid = 7, exitCode = 0, signal = null)
        val back = SessionCtlCodec.decode(SessionCtlCodec.encode(msg)) as SessionCtlMessage.Exit
        assertEquals(0, back.exitCode)
        assertNull(back.signal)
    }

    @Test
    fun `exit roundtrip with signal only`() {
        val msg = SessionCtlMessage.Exit(v = 4, id = "x", pid = 8, exitCode = null, signal = 9)
        val back = SessionCtlCodec.decode(SessionCtlCodec.encode(msg)) as SessionCtlMessage.Exit
        assertNull(back.exitCode)
        assertEquals(9, back.signal)
    }

    @Test
    fun `err roundtrip`() {
        val msg = SessionCtlMessage.Err(v = 4, code = 4009, detail = "line exceeds 64 KiB")
        assertEquals(msg, SessionCtlCodec.decode(SessionCtlCodec.encode(msg)))
    }

    @Test
    fun `oversized line rejected`() {
        val big = "\"" + "x".repeat(SessionCtlCodec.MAX_LINE_BYTES + 1) + "\""
        assertThrows(IllegalArgumentException::class.java) { SessionCtlCodec.decode(big) }
    }

    @Test
    fun `UTF8 byte boundary excludes only the newline`() {
        val base = SessionCtlMessage.Kill(7, "launch-界")
        val padding = SessionCtlCodec.MAX_LINE_BYTES - SessionCtlCodec.encode(base).toByteArray().size
        val exact = base.copy(id = base.id + "a".repeat(padding))
        val frame = SessionCtlCodec.encodeFrame(exact)
        assertEquals(SessionCtlCodec.MAX_LINE_BYTES + 1, frame.size)
        assertEquals('\n'.code.toByte(), frame.last())
        assertEquals(exact, SessionCtlCodec.decode(frame, 0, frame.lastIndex))
        assertEquals(exact, SessionCtlCodec.decode(SessionCtlCodec.encode(exact)))
        val tooLong = exact.copy(id = exact.id + "x")
        assertThrows(SessionCtlCodec.FrameError.Oversized::class.java) { SessionCtlCodec.encodeFrame(tooLong) }
        assertThrows(SessionCtlCodec.FrameError.Oversized::class.java) {
            SessionCtlCodec.decode(SessionCtlCodec.encode(tooLong))
        }
    }

    @Test
    fun `invalid UTF8 is a syntax error rather than a rewritten launch id`() {
        val bytes = """{"type":"kill","id":"x","v":7}""".toByteArray()
        bytes[bytes.indexOf('x'.code.toByte())] = 0xff.toByte()
        assertThrows(SessionCtlCodec.FrameError.Invalid::class.java) {
            SessionCtlCodec.decode(bytes, 0, bytes.size)
        }
    }

    @Test
    fun `quoted fractional and wrapping versions never become current`() {
        for (v in listOf("\"7\"", "7.0", "7.9", "7e0", "4294967303", "null", "true")) {
            assertThrows(SessionCtlCodec.FrameError.Invalid::class.java) {
                SessionCtlCodec.decode("""{"type":"ack","v":$v}""")
            }
        }
    }

    @Test
    fun `garbage rejected`() {
        assertThrows(IllegalArgumentException::class.java) { SessionCtlCodec.decode("{not json") }
    }

    @Test
    fun `unknown type rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            SessionCtlCodec.decode("""{"type":"nope"}""")
        }
    }

    // --- Golden fixtures shared with both Rust endpoints. ---
    // Module working dir = SpatialStudio/runtime-supervisor-api.
    private fun fixture(name: String): String =
        File("../../protocol/golden", name).readText().trim()

    @Test
    fun `golden fixtures semantic roundtrip`() {
        val hello = SessionCtlCodec.decode(fixture("hello.json"))
        assertEquals(SessionCtlMessage.Hello(v = 7, pid = 4242, version = "0.2.0"), hello)

        assertEquals(SessionCtlMessage.Ack(v = 7), SessionCtlCodec.decode(fixture("ack.json")))

        assertEquals(
            SessionCtlMessage.Launch(
                v = 7,
                id = "launch-fixture",
                argv = listOf("/usr/bin/bash", "-c", "echo hi"),
                env = mapOf("HOME" to "/home/spatialdesktop"),
                uid = 1000,
                gid = 1000,
                protectOnDisconnect = true,
            ),
            SessionCtlCodec.decode(fixture("launch.json")),
        )

        assertEquals(
            SessionCtlMessage.Started(v = 7, id = "launch-fixture", pid = 1234),
            SessionCtlCodec.decode(fixture("started.json")),
        )

        assertEquals(
            SessionCtlMessage.Exit(v = 7, id = "launch-fixture", pid = 1234, exitCode = 0, signal = null, treeExited = true),
            SessionCtlCodec.decode(fixture("exit.json")),
        )

        assertEquals(
            SessionCtlMessage.Event(
                v = 7,
                level = "info",
                event = "guest_cmd_launch",
                fields = mapOf("launchId" to "launch-fixture"),
            ),
            SessionCtlCodec.decode(fixture("event.json")),
        )

        assertEquals(
            SessionCtlMessage.Shutdown(v = 7),
            SessionCtlCodec.decode(fixture("shutdown.json")),
        )

        assertEquals(
            SessionCtlMessage.Err(v = 7, code = 4001, detail = "rootfs absent"),
            SessionCtlCodec.decode(fixture("err.json")),
        )

        assertEquals(
            SessionCtlMessage.Kill(v = 7, id = "launch-fixture"),
            SessionCtlCodec.decode(fixture("kill.json")),
        )

        // Re-encode/decode of every fixture must be stable (semantic roundtrip).
        for (name in listOf("hello", "ack", "launch", "started", "exit", "kill", "event", "shutdown", "err")) {
            val once = SessionCtlCodec.decode(fixture("$name.json"))
            val twice = SessionCtlCodec.decode(SessionCtlCodec.encode(once))
            assertEquals("fixture $name unstable after re-encode", once, twice)
        }
    }

    @Test
    fun `missing v field rejected as protocol error`() {
        assertThrows(IllegalArgumentException::class.java) {
            SessionCtlCodec.decode(fixture("malformed.json"))
        }
    }

    @Test
    fun `stale v value survives decode for caller policy`() {
        // Version mismatch is handshake policy (supervisor fails the session
        // with 4011), not a codec parse error.
        val hello = SessionCtlCodec.decode(fixture("stale-hello.json")) as SessionCtlMessage.Hello
        assertEquals(2, hello.v)
    }
    @Test fun `protection flags reject non boolean and absent means unproven`() {
        for (bad in listOf("1", "null", "\"true\"")) {
            assertThrows(IllegalArgumentException::class.java) {
                SessionCtlCodec.decode("""{"v":7,"type":"launch","id":"l","argv":["true"],"protect_on_disconnect":$bad}""")
            }
            assertThrows(IllegalArgumentException::class.java) {
                SessionCtlCodec.decode("""{"v":7,"type":"exit","id":"l","pid":1,"tree_exited":$bad}""")
            }
        }
        val exit = SessionCtlCodec.decode("""{"v":7,"type":"exit","id":"l","pid":1}""") as SessionCtlMessage.Exit
        assertEquals(false, exit.treeExited)
    }
}
