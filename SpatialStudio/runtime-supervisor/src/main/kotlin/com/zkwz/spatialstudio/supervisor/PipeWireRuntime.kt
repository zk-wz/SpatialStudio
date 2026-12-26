package com.zkwz.spatialstudio.supervisor

import java.io.File

/** Called only after the previous SRT exits. The FIFO belongs to the Android output, not the daemon. */
internal fun cleanupStalePipeWireRuntime(runtimeDir: File): Boolean {
    val targets = listOf(
        // Remove endpoints of pre-migration sessions too; never start their server or touch user profiles.
        File(runtimeDir, "pulse.sock"),
        File(runtimeDir, "pulse/pid"),
        File(runtimeDir, "pulse/native"),
        File(runtimeDir, "microphone.sock"),
        File(runtimeDir, "microphone.sock.new"),
        File(runtimeDir, "pipewire-0"),
        File(runtimeDir, "pipewire-0.lock"),
    )
    return targets.all { target -> !target.exists() || target.delete() }
}
