package com.zkwz.spatialstudio.content.environments

import android.os.Bundle
import com.pico.spatial.ui.platform.containers.StageStyle
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentSource
import kotlinx.coroutines.flow.first

internal class WorkspaceStageEntry(private val preparation: AutoCloseable) : AutoCloseable {
    val style: StageStyle = StageStyle.Progressive
    val bundle: Bundle get() = Bundle()
    override fun close() { preparation.close() }
}

/** Preflight the real-world backdrop; saved scenery loads inside Full over passthrough. */
internal suspend fun prepareWorkspaceStageEntry(host: SpatialWindowHost, environments: WorkspaceEnvironmentSource?): WorkspaceStageEntry {
    environments?.state?.first { it.ready }
    return WorkspaceStageEntry(host.prepareEnvironmentStageEntry())
}
