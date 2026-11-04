package com.zkwz.spatialstudio.content.environments

import com.pico.spatial.ui.platform.containers.StageStyle
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentSource
import kotlinx.coroutines.flow.first

/** Choose once before opening: Progressive zero hides the workspace's Entity UI. */
internal suspend fun workspaceStageStyle(environments: WorkspaceEnvironmentSource?): StageStyle {
    val selection = environments?.state?.first { it.ready }
    return if (selection?.selectedId == null) StageStyle.Mixed else StageStyle.Progressive
}
