package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.media.MediaPlaybackSnapshot
import com.zkwz.spatialstudio.media.MediaPlaybackState

/** State/position only; callers must also check generation, teardown and actual pixels. */
internal fun mediaPositionRestored(
    beforeState: MediaPlaybackState,
    beforePositionMs: Long,
    after: MediaPlaybackSnapshot,
): Boolean = when (beforeState) {
    MediaPlaybackState.PLAYING -> after.state == MediaPlaybackState.PLAYING &&
        after.positionMs - beforePositionMs >= 1_000L
    MediaPlaybackState.PAUSED -> after.state == MediaPlaybackState.PAUSED &&
        after.positionMs - beforePositionMs in -250L..250L
    else -> false
}
