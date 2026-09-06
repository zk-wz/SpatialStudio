package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.media.MediaPlaybackSnapshot
import com.zkwz.spatialstudio.media.MediaPlaybackState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSurfaceRestorationTest {
    @Test fun pausedRestoreMustNotAutoplayOrLosePosition() {
        assertTrue(mediaPositionRestored(MediaPlaybackState.PAUSED, 5000, MediaPlaybackSnapshot(MediaPlaybackState.PAUSED, 5000)))
        assertFalse(mediaPositionRestored(MediaPlaybackState.PAUSED, 5000, MediaPlaybackSnapshot(MediaPlaybackState.PLAYING, 5000)))
        assertFalse(mediaPositionRestored(MediaPlaybackState.PAUSED, 5000, MediaPlaybackSnapshot(MediaPlaybackState.PAUSED, 0)))
    }
    @Test fun playingRestoreRequiresActualProgress() {
        assertTrue(mediaPositionRestored(MediaPlaybackState.PLAYING, 5000, MediaPlaybackSnapshot(MediaPlaybackState.PLAYING, 6000)))
        assertFalse(mediaPositionRestored(MediaPlaybackState.PLAYING, 5000, MediaPlaybackSnapshot(MediaPlaybackState.PLAYING, 5000)))
        assertFalse(mediaPositionRestored(MediaPlaybackState.PREPARING, 0, MediaPlaybackSnapshot(MediaPlaybackState.PLAYING, 5000)))
    }
}
