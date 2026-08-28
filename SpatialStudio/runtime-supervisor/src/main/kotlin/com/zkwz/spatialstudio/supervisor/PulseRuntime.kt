package com.zkwz.spatialstudio.supervisor

import java.io.File

/**
 * Remove process-scoped Pulse artifacts before a new PRoot session starts.
 * Persistent Pulse/client configuration lives elsewhere and is not touched.
 */
internal fun cleanupStalePulseRuntime(runtimeDir: File): Boolean {
    val targets = listOf(
        File(runtimeDir, "pulse.sock"),
        File(runtimeDir, "pulse/pid"),
    )
    return targets.all { target -> !target.exists() || target.delete() }
}
