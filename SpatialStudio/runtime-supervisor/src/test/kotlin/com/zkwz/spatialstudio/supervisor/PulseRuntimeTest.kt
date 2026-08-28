package com.zkwz.spatialstudio.supervisor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PulseRuntimeTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `new session removes stale Pulse endpoint and pid only`() {
        val runtime = tmp.newFolder("runtime")
        val socket = File(runtime, "pulse.sock").apply { writeText("stale endpoint") }
        val pulseDir = File(runtime, "pulse").apply { mkdirs() }
        val pid = File(pulseDir, "pid").apply { writeText("6114\n") }
        val preserved = File(pulseDir, "client-state").apply { writeText("keep") }

        assertTrue(cleanupStalePulseRuntime(runtime))

        assertFalse(socket.exists())
        assertFalse(pid.exists())
        assertTrue(preserved.isFile)
    }
}
