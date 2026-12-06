package com.zkwz.spatialstudio.supervisor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PipeWireRuntimeTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `new session removes stale endpoints and locks but preserves client state and host FIFO`() {
        val runtime = tmp.newFolder("runtime")
        val socket = File(runtime, "pulse.sock").apply { writeText("stale endpoint") }
        val pulseDir = File(runtime, "pulse").apply { mkdirs() }
        val pid = File(pulseDir, "pid").apply { writeText("6114\n") }
        val core = File(runtime, "pipewire-0").apply { writeText("stale endpoint") }
        val lock = File(runtime, "pipewire-0.lock").apply { createNewFile() }
        val pcm = File(runtime, "audio.pcm").apply { createNewFile() }
        val preserved = File(pulseDir, "client-state").apply { writeText("keep") }

        assertTrue(cleanupStalePipeWireRuntime(runtime))

        assertFalse(socket.exists())
        assertFalse(pid.exists())
        assertFalse(core.exists())
        assertFalse(lock.exists())
        assertTrue(pcm.exists())
        assertTrue(preserved.isFile)
    }
}
