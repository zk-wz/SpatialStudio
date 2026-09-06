package com.zkwz.spatialstudio.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibmpvOptionPolicyTest {
    @Test
    fun decodeApiIsNotEvidenceOfHardwareAndUnknownIsNotZero() {
        assertEquals(MediaDecodePath.FFMPEG_SOFTWARE, decodePathFor("no"))
        assertEquals(MediaDecodePath.MEDIACODEC, decodePathFor("mediacodec"))
        assertEquals(MediaDecodePath.MEDIACODEC, decodePathFor("mediacodec-copy"))
        assertEquals(MediaDecodePath.UNKNOWN, decodePathFor(null))
        assertEquals(MediaDecodePath.UNKNOWN, decodePathFor(""))
        assertEquals(-1, knownDropCount(Long.MIN_VALUE, 0))
        assertEquals(5, knownDropCount(2, 3))
        assertEquals(Int.MAX_VALUE, knownDropCount(Long.MAX_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun commandsDuringSurfaceGapPreserveIntentAndRejectNonFiniteNumbers() {
        val initial = MediaPlaybackSnapshot(MediaPlaybackState.PLAYING, positionMs = 500, volume = 0.8f)
        val paused = initial.withDeferred(MediaCommand.Pause)
            .withDeferred(MediaCommand.SeekTo(1200))
            .withDeferred(MediaCommand.SetSpeed(1.5f))
        assertEquals(MediaPlaybackState.PAUSED, paused.state)
        assertEquals(1200L, paused.positionMs)
        assertEquals(1.5f, paused.speed)
        assertEquals(paused, paused.withDeferred(MediaCommand.SetSpeed(Float.NaN)))
        assertEquals(paused, paused.withDeferred(MediaCommand.SetVolume(Float.POSITIVE_INFINITY)))
        assertEquals(0L, paused.withDeferred(MediaCommand.SeekTo(-1)).positionMs)
    }

    @Test
    fun productEngineUsesAndroidHardwareDecodeWithSoftwareFallbackCapableVo() {
        assertEquals("mediacodec", LibmpvOptionPolicy.baseOptions["hwdec"])
        assertEquals("gpu", LibmpvOptionPolicy.baseOptions["vo"])
        assertEquals("android", LibmpvOptionPolicy.baseOptions["gpu-context"])
        assertEquals("audiotrack,opensles", LibmpvOptionPolicy.baseOptions["ao"])
    }

    @Test
    fun arbitraryExtensionAndScriptLoadingRemainDisabled() {
        assertEquals("no", LibmpvOptionPolicy.baseOptions["config"])
        assertEquals("no", LibmpvOptionPolicy.baseOptions["access-references"])
        assertEquals("no", LibmpvOptionPolicy.baseOptions["autoload-files"])
        assertFalse(LibmpvOptionPolicy.baseOptions.keys.any { it.contains("script-opts") })
    }

    @Test
    fun qualityPresetsHaveStableAndDistinctCosts() {
        val performance = LibmpvOptionPolicy.qualityOptions(MediaQualityPreset.PERFORMANCE)
        val balanced = LibmpvOptionPolicy.qualityOptions(MediaQualityPreset.BALANCED)
        val quality = LibmpvOptionPolicy.qualityOptions(MediaQualityPreset.QUALITY)

        assertEquals("bilinear", performance["scale"])
        assertEquals("no", performance["deband"])
        assertEquals("spline36", balanced["scale"])
        assertEquals("ewa_lanczos", quality["scale"])
        assertEquals("yes", quality["deband"])
        assertNotEquals(performance, quality)
        assertTrue(MediaQualityPreset.entries.contains(MediaQualityPreset.BALANCED))
    }
}
