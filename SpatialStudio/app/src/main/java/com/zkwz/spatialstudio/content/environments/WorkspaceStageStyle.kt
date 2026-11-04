package com.zkwz.spatialstudio.content.environments

import com.pico.spatial.ui.platform.containers.StageStyle
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentSource
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import kotlinx.coroutines.flow.first

internal class WorkspaceStageEntry(val style: StageStyle, private val preparation: AutoCloseable? = null) : AutoCloseable {
    override fun close() { preparation?.close() }
}

/** Keep the current image until the saved model is instantiated; Progressive zero would hide Entity UI. */
internal suspend fun prepareWorkspaceStageEntry(host: SpatialWindowHost, environments: WorkspaceEnvironmentSource?): WorkspaceStageEntry {
    val selection = environments?.state?.first { it.ready }
    return if (selection?.selectedId == null) WorkspaceStageEntry(StageStyle.Mixed)
        else WorkspaceStageEntry(StageStyle.Progressive, host.prepareEnvironmentStageEntry(checkNotNull(environments)))
}
