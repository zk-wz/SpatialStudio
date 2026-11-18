package com.zkwz.spatialstudio.rootfs

data class EnvironmentPatchStep(val id: String, val version: String, val sources: Set<String>)

/** Find a supplied, executable upgrade path; already sufficient versions need no patch. */
fun environmentPatchPath(current: String, minimum: String, patches: List<EnvironmentPatchStep>): List<EnvironmentPatchStep>? {
    val required = EnvironmentVersion.parse(minimum)
    if (EnvironmentVersion.parse(current) >= required) return emptyList()
    val queue = ArrayDeque<Pair<String, List<EnvironmentPatchStep>>>()
    val seen = mutableSetOf(current)
    queue.add(current to emptyList())
    val ordered = patches.sortedBy { EnvironmentVersion.parse(it.version) }
    while (queue.isNotEmpty()) {
        val (source, path) = queue.removeFirst()
        for (patch in ordered) {
            if (source !in patch.sources || EnvironmentVersion.parse(patch.version) <= EnvironmentVersion.parse(source)) continue
            val next = path + patch
            if (EnvironmentVersion.parse(patch.version) >= required) return next
            if (seen.add(patch.version)) queue.add(patch.version to next)
        }
    }
    return null
}
