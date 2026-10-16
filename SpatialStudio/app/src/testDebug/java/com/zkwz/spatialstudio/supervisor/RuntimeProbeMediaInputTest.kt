package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.media.MediaCommand
import com.zkwz.spatialstudio.media.MediaQualityPreset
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

    @Test
    fun decoderAndAudioOffsetUseBoundedTypedCommands() {
        assertEquals(MediaCommand.SetDecoderMode(com.zkwz.spatialstudio.media.MediaDecoderMode.SOFTWARE),
            RuntimeProbeMediaInput.command("decoder", 0, 1f, decoder = "software"))
        assertNull(RuntimeProbeMediaInput.command("decoder", 0, 1f, decoder = "raw-option"))
        assertEquals(MediaCommand.SetAudioDelay(-500), RuntimeProbeMediaInput.command("audio-delay", 0, 1f, audioDelayMs = -500))
        assertNull(RuntimeProbeMediaInput.command("audio-delay", 0, 1f, audioDelayMs = Long.MAX_VALUE))
    }

    @Test
    fun advancedControlsRejectRawOptionsAndUnsafeSubtitlePaths() {
        assertEquals(MediaCommand.SetSpeed(1.5f), RuntimeProbeMediaInput.command("speed", 0, 1f, speed = 1.5f))
        assertNull(RuntimeProbeMediaInput.command("speed", 0, 1f, speed = Float.NaN))
        assertNull(RuntimeProbeMediaInput.command("volume", 0, Float.POSITIVE_INFINITY))
        assertEquals(MediaCommand.SetQualityPreset(MediaQualityPreset.QUALITY),
            RuntimeProbeMediaInput.command("quality", 0, 1f, quality = "quality"))
        assertNull(RuntimeProbeMediaInput.command("quality", 0, 1f, quality = "script=anything"))
        assertEquals(MediaCommand.SelectSubtitleTrack(null), RuntimeProbeMediaInput.command("subtitle-track", 0, 1f))
        assertNull(RuntimeProbeMediaInput.command("external-subtitle", 0, 1f, subtitlePath = "linux/home/../secret.srt"))
        assertNull(RuntimeProbeMediaInput.command("external-subtitle", 0, 1f, subtitlePath = "linux/home/plugin.lua"))
        assertEquals(MediaCommand.AddExternalSubtitle("linux/home/video.ass"),
            RuntimeProbeMediaInput.command("external-subtitle", 0, 1f, subtitlePath = "linux/home/video.ass"))
    }
}
