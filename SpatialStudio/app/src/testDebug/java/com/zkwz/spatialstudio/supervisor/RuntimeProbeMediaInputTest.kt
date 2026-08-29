package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.media.MediaCommand
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuntimeProbeMediaInputTest {
    @Test
    fun mediaPathAcceptsPrivateLinuxHomeAndRejectsTraversalOrShellSyntax() {
        val valid = "linux/home/SpatialStudioTestCases/videos/open-movie/big buck.mp4"
        assertEquals(valid, RuntimeProbeMediaInput.mediaPath(valid))
        assertNull(RuntimeProbeMediaInput.mediaPath("linux/home/../private.mp4"))
        assertNull(RuntimeProbeMediaInput.mediaPath("linux/home/video.mp4;id"))
        assertNull(RuntimeProbeMediaInput.mediaPath("/home/spatialdesktop/video.mp4"))
    }

    @Test
    fun titleDefaultsToFilenameAndIsBounded() {
        val path = "linux/home/videos/movie.mp4"
        assertEquals("movie.mp4", RuntimeProbeMediaInput.title(null, path))
        assertEquals(160, RuntimeProbeMediaInput.title("x".repeat(200), path).length)
    }

    @Test
    fun idsAreValidatedAndExplicitWindowOverridesFallback() {
        val fallback = WindowId("win-fallback")
        assertEquals(WindowId("win-explicit"), RuntimeProbeMediaInput.windowId("win-explicit", fallback))
        assertNull(RuntimeProbeMediaInput.windowId("bad/id", fallback))
        assertEquals("frame-1.ok", RuntimeProbeMediaInput.requestId("frame-1.ok"))
        assertNull(RuntimeProbeMediaInput.requestId("bad/request"))
    }

    @Test
    fun commandsRemainStructured() {
        assertEquals(MediaCommand.Play, RuntimeProbeMediaInput.command("play", 0, 1f))
        assertEquals(MediaCommand.Pause, RuntimeProbeMediaInput.command("pause", 0, 1f))
        assertEquals(MediaCommand.SeekTo(30_000), RuntimeProbeMediaInput.command("seek", 30_000, 1f))
        assertEquals(MediaCommand.SetVolume(0.35f), RuntimeProbeMediaInput.command("volume", 0, 0.35f))
        assertEquals(MediaCommand.Close, RuntimeProbeMediaInput.command("close", 0, 1f))
        assertNull(RuntimeProbeMediaInput.command("shell", 0, 1f))
    }
}
