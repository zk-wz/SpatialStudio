package com.zkwz.spatialstudio.content.environments

import android.os.Bundle
import com.pico.spatial.ui.platform.containers.StageStyle
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentSource
import com.zkwz.spatialstudio.windowhost.WorkspaceController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

internal class WorkspaceStageEntry(private val preparation: AutoCloseable) : AutoCloseable {
    val style: StageStyle = StageStyle.Progressive
    val bundle: Bundle get() = Bundle()
    /** The first real Stage frame admits the handoff; leave the native opening animation its
     * own interval before starting the old Shared launcher's independent closing animation.
     * Swan OS 6.3.1 reports a 720 ms Stage-open animation timeout. This is visual choreography,
     * not a replacement for the presenter's actual frame readiness. */
    suspend fun awaitLauncherHandoff(workspace: WorkspaceController): Boolean {
        if (!workspace.awaitPresenter()) return false
        delay(STAGE_OPEN_HANDOFF_MS)
        return true
    }
    override fun close() { preparation.close() }

    private companion object {
        const val STAGE_OPEN_HANDOFF_MS = 720L
    }
}

/** Preflight the real-world backdrop; saved scenery loads inside Full over passthrough. */
internal suspend fun prepareWorkspaceStageEntry(host: SpatialWindowHost, environments: WorkspaceEnvironmentSource?): WorkspaceStageEntry {
    environments?.state?.first { it.ready }
    return WorkspaceStageEntry(host.prepareEnvironmentStageEntry())
}
