package com.zkwz.spatialstudio.supervisor

import org.junit.Assert.assertEquals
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
    fun `desktop opener precedes system utilities only for graphical clients`() {
        val bin = com.zkwz.spatialstudio.rootfs.DesktopIntegration.OPEN_DIRECTORY
        assertFalse(bin in GUEST_PATH.split(':'))
        val env = mutableMapOf("PATH" to DESKTOP_PATH)
        GuestAudioComponent("test", tmp.newFolder(), null).configureClient(env)
        assertEquals("/run/spatialdesktop/guest-audio/test/bin/client:/usr/local/sbin:/usr/local/bin:" +
            "$bin:/usr/sbin:/usr/bin:/sbin:/bin", env["PATH"])
    }

    @Test
    fun `installing libpipewire alone keeps playback configured without mixing module paths`() {
        val root = tmp.newFolder("rootfs")
        val component = GuestAudioComponent("test", root, null)
        fun launch() = mutableMapOf("LD_LIBRARY_PATH" to "/opt/app").also(component::configureClient)

        val bundled = launch()
        assertTrue("PIPEWIRE_MODULE_DIR" in bundled)
        fun desktop() = mutableMapOf("PATH" to GUEST_PATH).also { component.configureSearchPaths(it) }
        assertEquals(bundled["PATH"], desktop()["PATH"])
        assertEquals("/run/spatialdesktop/guest-audio/test/client-lib", desktop()["LD_LIBRARY_PATH"])
        assertEquals("/opt/app:" + desktop()["LD_LIBRARY_PATH"], bundled["LD_LIBRARY_PATH"])
        val protocol = root.resolve("usr/lib/pipewire-0.3/libpipewire-module-protocol-native.so")
        protocol.parentFile!!.mkdirs()
        protocol.createNewFile()

        val client = launch()
        assertEquals("/run/spatialdesktop/guest-audio/test", client["PIPEWIRE_CONFIG_DIR"])
        assertEquals("/opt/app", client["LD_LIBRARY_PATH"])
        assertFalse("LD_LIBRARY_PATH" in desktop())
        assertFalse("PIPEWIRE_MODULE_DIR" in client)
        assertFalse("SPA_PLUGIN_DIR" in client)

        protocol.delete()
        assertEquals(bundled, launch())
    }

    @Test
    fun `native clients keep application user and system configuration`() {
        val root = tmp.newFolder("rootfs")
        val home = tmp.newFolder("home")
        val component = GuestAudioComponent("test", root, home)
        val protocol = root.resolve("usr/lib/pipewire-0.3/libpipewire-module-protocol-native.so")
        protocol.parentFile!!.mkdirs()
        protocol.createNewFile()

        val explicit = mutableMapOf("PIPEWIRE_CONFIG_DIR" to "/opt/app/pipewire")
        component.configureClient(explicit)
        assertEquals("/opt/app/pipewire", explicit["PIPEWIRE_CONFIG_DIR"])

        for (config in listOf(
            home.resolve(".config/pipewire/client.conf"),
            root.resolve("etc/pipewire/client.conf"),
            root.resolve("usr/share/pipewire/client.conf"),
        )) {
            config.parentFile!!.mkdirs()
            config.createNewFile()
            val env = mutableMapOf<String, String>()
            component.configureClient(env)
            assertFalse("PIPEWIRE_CONFIG_DIR" in env)
            assertTrue(config.delete())
        }
    }

    @Test
    fun `new session removes stale endpoints and locks but preserves client state and host FIFO`() {
        val runtime = tmp.newFolder("runtime")
        val socket = File(runtime, "pulse.sock").apply { writeText("stale endpoint") }
        val pulseDir = File(runtime, "pulse").apply { mkdirs() }
        val nativeSocket = File(pulseDir, "native").apply { createNewFile() }
        val pid = File(pulseDir, "pid").apply { writeText("6114\n") }
        val core = File(runtime, "pipewire-0").apply { writeText("stale endpoint") }
        val lock = File(runtime, "pipewire-0.lock").apply { createNewFile() }
        val pcm = File(runtime, "audio.pcm").apply { createNewFile() }
        val preserved = File(pulseDir, "client-state").apply { writeText("keep") }

        assertTrue(cleanupStalePipeWireRuntime(runtime))

        assertFalse(socket.exists())
        assertFalse(nativeSocket.exists())
        assertFalse(pid.exists())
        assertFalse(core.exists())
        assertFalse(lock.exists())
        assertTrue(pcm.exists())
        assertTrue(preserved.isFile)
    }
}
