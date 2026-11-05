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
    /** Prepare the saved candidate while the current view is still visible; no selection is committed here. */
    suspend fun prepareStageEntry(): WorkspaceEnvironmentCandidate?
    /** Main-thread lease keeping the candidate pinned during entry preparation or Stage recreation. */
    fun retainForStageRecreation(): AutoCloseable
    fun cancel()
    fun applied(ticket: Long)
    fun failed(ticket: Long)
    /** Report a failed mode transition only if it still belongs to the same candidate. */
    fun stageChangeFailed(ticket: Long?) {}
}
