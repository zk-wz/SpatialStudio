package com.zkwz.spatialstudio.windowhost

import java.io.File
import kotlinx.coroutines.flow.StateFlow

/** Stable app-to-renderer contract. Networking, preferences and cache ownership stay in app. */
data class WorkspaceEnvironmentChoice(
    val id: String, val nameZh: String, val nameEn: String, val bytes: Long,
    val modelName: String, val sha256: String, val modelCount: Int, val lightCount: Int,
    val photoDirectory: File? = null,
)
data class WorkspaceEnvironmentCandidate(val ticket: Long, val choice: WorkspaceEnvironmentChoice, val file: File)
enum class WorkspacePhotoKind { PHOTO, PANORAMA }
enum class WorkspacePhotoCapabilityStage { CHECKING, REQUIRED, DOWNLOADING, INSTALLING, READY, FAILED }

data class WorkspacePhotoCapability(val stage: WorkspacePhotoCapabilityStage = WorkspacePhotoCapabilityStage.CHECKING,
    val downloadBytes: Long = 0, val percent: Int = 0)

data class WorkspacePhotoImage(val id: String, val name: String, val file: File, val builtInIndex: Int? = null,
    val kind: WorkspacePhotoKind = WorkspacePhotoKind.PHOTO,
    val preview: File = file, val originalAvailable: Boolean = true)
data class WorkspacePendingPhoto(val id: String, val name: String, val preview: File,
    val kind: WorkspacePhotoKind = WorkspacePhotoKind.PHOTO)

data class WorkspaceEnvironmentState(
    val choices: List<WorkspaceEnvironmentChoice> = emptyList(),
    val ready: Boolean = false, val selectedId: String? = null, val activeId: String? = null,
    val pendingId: String? = null, val candidate: WorkspaceEnvironmentCandidate? = null,
    val stage: String = "Idle", val bytes: Long = 0, val total: Long = 0, val error: String? = null,
    val photoDirectories: Map<String, File> = emptyMap(),
    val photoImages: List<WorkspacePhotoImage> = emptyList(),
    val photoLibraryReady: Boolean = false,
    val pendingPhoto: WorkspacePendingPhoto? = null,
) {
    /** Only actual network transfer contributes to a determinate download indicator. */
    val downloadFraction: Float? get() = if(pendingId!=null && stage=="Downloading" && total>0)
        (bytes.toDouble()/total).toFloat().coerceIn(0f,1f) else null

    /** Selection result is the real displayed and durable identity, not unrelated library status. */
    fun selectionCommitted(id: String?): Boolean = activeId == id && selectedId == id && pendingId == null
    val selectionEnabled get() = ready && stage != "Saving"
    val passthroughCurrent get() = ready && selectedId == null && activeId == null && pendingId == null && stage == "Idle"
    fun canSelect(id: String?) = selectionEnabled && if (id == null) !passthroughCurrent || error != null
        else (id != activeId || error != null) && id != pendingId
}
interface WorkspaceEnvironmentSource {
    val state: StateFlow<WorkspaceEnvironmentState>
    val photoCapability: StateFlow<WorkspacePhotoCapability>
    fun acquirePhotoCapability()
    /** Returns only after this Stage has started its saved-scene transaction or established no restore. */
    suspend fun activate(restoreSaved: Boolean = true)
    fun deactivate() {}
    fun generatePhoto(image: WorkspacePhotoImage, longEdge: Int) {}
    fun importPhotoImage(input: File, kind: WorkspacePhotoKind = WorkspacePhotoKind.PHOTO) {}
    fun deletePhotoImage(id: String) {}
    fun deletePhoto(id: String) {}
    fun select(id: String)
    fun clearSelection()
    /** Restore a world using the same environment transaction and await its outcome. */
    suspend fun restoreSelection(id: String?): Boolean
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


/** Transient projection of the existing Stage drawing operation, not another drawing owner. */
data class PassthroughRegionEntry(val id: Long, val outline: List<Pair<Float, Float>>)

data class PassthroughRegionControlState(val drawing: Boolean, val placing: Boolean, val failed: Boolean,
    val entries: List<PassthroughRegionEntry> = emptyList(), val selectedId: Long? = null,
    val handPermissionDenied:Boolean=false) {
    val actionLabel get() = if (drawing) R.string.model_environment_passthrough_draw_cancel
        else R.string.model_environment_passthrough_draw
}

/** Built-in environment previews shared by the catalog and the onboarding picker. */
@androidx.annotation.DrawableRes
fun workspaceEnvironmentThumbnail(id: String?): Int = when (id) {
    "ArtGallery" -> R.drawable.env_preview_art_gallery
    "BeachfrontCinema" -> R.drawable.env_preview_beachfront_cinema
    "CoastalRetreat" -> R.drawable.env_preview_coastal_retreat
    "HeiduMountain" -> R.drawable.env_preview_heidu_mountain
    "MadagascarIsland" -> R.drawable.env_preview_madagascar_island
    "MinimalistBlack" -> R.drawable.env_preview_minimalist_black
    "Seychelles" -> R.drawable.env_preview_seychelles
    "XiataAncientPath" -> R.drawable.env_preview_xiata_ancient_path
    "YangShuo" -> R.drawable.env_preview_yang_shuo
    else -> R.drawable.env_preview_passthrough
}
