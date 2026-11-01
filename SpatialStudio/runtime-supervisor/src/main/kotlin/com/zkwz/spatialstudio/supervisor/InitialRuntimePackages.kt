package com.zkwz.spatialstudio.supervisor

/** Query ALPM dependencies; an existing newer package must not become an explicit downgrade target. */
internal suspend fun missingInitialRuntimePackages(
    required: List<String>,
    query: suspend (String) -> LaunchOutcome,
): List<String>? {
    val missing = mutableListOf<String>()
    for (name in required) {
        val exit = (query(name) as? LaunchOutcome.Completed)?.exit ?: return null
        if (exit.signal != null) return null
        when (exit.exitCode) {
            0 -> Unit
            127 -> missing += name
            else -> return null
        }
    }
    return missing
}
