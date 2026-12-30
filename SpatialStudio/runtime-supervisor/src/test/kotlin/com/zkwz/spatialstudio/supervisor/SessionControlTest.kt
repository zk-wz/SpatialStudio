package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.runtime.api.SessionCtlCodec
import com.zkwz.spatialstudio.runtime.api.SessionCtlMessage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PipedOutputStream
import java.io.SequenceInputStream

class SessionControlTest {
    @Test fun `exact limit across reads preserves UTF8 and malformed frames do not discard the next receipt`() = runBlocking {
        val message = SessionCtlMessage.Started(7, "launch-界", 42)
        val line = SessionCtlCodec.encode(message).toByteArray()
        val split = line.indexOfFirst { it < 0 } + 1
        val padding = ByteArray(SessionCtlCodec.MAX_LINE_BYTES - line.size) { ' '.code.toByte() }
        val first = "{\n".toByteArray() + line.copyOfRange(0, split)
        val second = line.copyOfRange(split, line.size) + padding + "\n{\"v\":7,\"type\":\"ack\"}\n".toByteArray()
        val results = mutableListOf<Any>()
        readControlFrames(
            SequenceInputStream(first.inputStream(), second.inputStream()),
            message = { results.add(it) }, error = { results.add(it.javaClass) },
        )
        assertEquals(listOf(SessionCtlCodec.FrameError.Invalid::class.java, message, SessionCtlMessage.Ack(7)), results)
    }

    @Test fun `stale versions are identified before decoding a different payload schema`() = runBlocking {
        val frames = """
            {"v":6,"type":"hello"}
            {"v":8,"type":"exit","id":"launch-old","pid":"unknown"}
            {"v":7,"type":"exit","id":"launch-current","pid":1,"exit_code":42}
        """.trimIndent() + "\n"
        val messages = mutableListOf<SessionCtlMessage>()
        val errors = mutableListOf<SessionCtlCodec.FrameError.VersionMismatch>()
        readControlFrames(
            frames.byteInputStream(),
            message = { messages.add(it) },
            error = { errors.add(it as SessionCtlCodec.FrameError.VersionMismatch) },
        )
        assertEquals(listOf(6, 8), errors.map { it.actual })
        assertEquals(listOf(true, false), errors.map { it.hello })
        assertTrue(errors.all { it.errorCode == ErrorCode.GUEST_INIT_VERSION_MISMATCH })
        assertEquals(SessionCtlMessage.Exit(7, "launch-current", 1, 42, null), messages.single())
    }

    @Test fun `oversize ends the connection without processing a trailing command or duplicate errors`() = runBlocking {
        val oversized = "界".repeat(SessionCtlCodec.MAX_LINE_BYTES / 3 + 1).toByteArray()
        for (tail in listOf("", "\n{\"v\":7,\"type\":\"ack\"}\n")) {
            val errors = mutableListOf<SessionCtlCodec.FrameError>()
            readControlFrames(
                (oversized + tail.toByteArray()).inputStream(),
                message = { throw AssertionError("unexpected frame $it") }, error = { errors.add(it) },
            )
            assertTrue(errors.single() is SessionCtlCodec.FrameError.Oversized)
        }
    }

    @Test fun `local oversize acquires neither a request nor a protected writer lease`() {
        for (protected in listOf(false, true)) {
            val maintenance = SessionMaintenanceAccess()
            val requests = LaunchRequests(maintenance)
            val out = ByteArrayOutputStream()
            val msg = SessionCtlMessage.Launch(
                7, "launch-big", listOf("/bin/true", "界".repeat(24000)), protectOnDisconnect = protected,
            )
            val result = requests.submit(out, msg, observeStart = true) as RegisterResult.Failed
            assertEquals(ErrorCode.GUEST_INIT_PROTOCOL_ERROR, result.failure.errorCode)
            assertEquals(0, out.size())
            assertTrue(requests.pending.isEmpty())
            assertFalse(maintenance.hasProtectedCommands())
            assertEquals(GuestProcessRegistry.Update.UNKNOWN_LAUNCH, requests.registry.started(LaunchId(msg.id), 42))
            val valid = msg.copy(argv = listOf("/bin/true"))
            assertTrue(requests.submit(out, valid, observeStart = true) is RegisterResult.Registered)
            assertEquals(valid, SessionCtlCodec.decode(out.toByteArray(), 0, out.size() - 1))
            assertEquals(protected, maintenance.hasProtectedCommands())
        }
    }

    @Test fun `write failure retains only the protected receipt registration and never a deferred`() {
        for (protected in listOf(false, true)) {
            val maintenance = SessionMaintenanceAccess()
            val requests = LaunchRequests(maintenance)
            val msg = SessionCtlMessage.Launch(7, "launch-write", listOf("/bin/true"), protectOnDisconnect = protected)
            val result = PipedOutputStream().use { requests.submit(it, msg, observeStart = true) } as RegisterResult.Failed
            assertEquals(ErrorCode.GUEST_CMD_LAUNCH_FAILED, result.failure.errorCode)
            assertTrue(requests.pending.isEmpty())
            assertEquals(protected, maintenance.hasProtectedCommands())
            val expected = if (protected) GuestProcessRegistry.Update.APPLIED else GuestProcessRegistry.Update.UNKNOWN_LAUNCH
            assertEquals(expected, requests.registry.exited(LaunchId(msg.id), 0))
        }
    }
}
