package com.zkwz.spatialstudio.windowhost

import java.io.File
import kotlinx.coroutines.flow.StateFlow

/** Stable app-to-renderer contract. Networking, preferences and cache ownership stay in app. */
data class WorkspaceEnvironmentChoice(
    val id: String, val nameZh: String, val nameEn: String, val bytes: Long,
    val modelName: String, val sha256: String, val modelCount: Int, val lightCount: Int,
)
data class WorkspaceEnvironmentCandidate(val ticket: Long, val choice: WorkspaceEnvironmentChoice, val file: File)
data class WorkspaceEnvironmentState(
    val choices: List<WorkspaceEnvironmentChoice> = emptyList(),
    val ready: Boolean = false, val selectedId: String? = null, val activeId: String? = null,
    val pendingId: String? = null, val candidate: WorkspaceEnvironmentCandidate? = null,
    val stage: String = "Idle", val bytes: Long = 0, val total: Long = 0, val error: String? = null,
)
interface WorkspaceEnvironmentSource {
    val state: StateFlow<WorkspaceEnvironmentState>
    fun activate()
    fun deactivate() {}
    fun select(id: String)
    fun clearSelection()
    /** Main-thread lease keeping the prepared scene pinned across a Stage style recreation. */
    fun retainForStageRecreation(): AutoCloseable
    fun cancel()
    fun applied(ticket: Long)
    fun failed(ticket: Long)
}
