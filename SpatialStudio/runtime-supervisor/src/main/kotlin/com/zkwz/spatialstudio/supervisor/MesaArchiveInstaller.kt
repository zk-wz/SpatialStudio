package com.zkwz.spatialstudio.supervisor

internal enum class MesaArchiveStep { MKDIR, EXTRACT, CLEANUP }

/** Each confirmed success permits the next step; unknown outcomes cannot submit later work. */
internal suspend fun installMesaArchive(
    run: suspend (List<String>, Long) -> LaunchOutcome,
    markReady: () -> Unit,
): MesaArchiveStep? {
    val steps = listOf(
        Triple(MesaArchiveStep.MKDIR, listOf("/usr/bin/mkdir", "-p", "/opt/spatial-gpu"), 30_000L),
        Triple(MesaArchiveStep.EXTRACT,
            listOf("/usr/bin/tar", "--zstd", "-xf", "/opt/.gpu-mesa.tar.zst", "-C", "/opt/spatial-gpu"), 600_000L),
        Triple(MesaArchiveStep.CLEANUP, listOf("/usr/bin/rm", "-f", "/opt/.gpu-mesa.tar.zst"), 30_000L),
    )
    for ((step, argv, timeout) in steps) {
        val result = run(argv, timeout) as? LaunchOutcome.Completed ?: return step
        if (result.exit.exitCode != 0 || result.exit.signal != null) return step
    }
    markReady()
    return null
}
