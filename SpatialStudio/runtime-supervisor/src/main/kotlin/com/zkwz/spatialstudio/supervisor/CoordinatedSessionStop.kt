package com.zkwz.spatialstudio.supervisor

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Caller retains the stop admission and actor gate until cleanup completes, even on cancellation. */
internal suspend fun coordinatedSessionStop(
    prepare: suspend () -> Boolean,
    stop: suspend () -> Boolean,
    finish: suspend (Boolean) -> Unit,
): Boolean {
    var stopped = false
    try {
        if (!prepare()) return false
        stopped = stop()
        return stopped
    } finally {
        withContext(NonCancellable) { finish(stopped) }
    }
}
