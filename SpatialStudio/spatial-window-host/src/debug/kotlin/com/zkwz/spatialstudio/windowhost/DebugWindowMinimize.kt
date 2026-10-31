package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.json.JSONObject

/** Shell-only evidence of a precise endpoint; no task or window selection by title. */
object DebugWindowMinimize {
    fun state(host: SpatialWindowHost, id: WindowId): JSONObject {
        val record = host.registry.windows.value[id]
        val activity = host.linuxSurfaceForDebug(id)?.context as? LinuxContainerActivity
        return JSONObject().put("present", record != null).put("taskId", activity?.taskId ?: -1)
            .put("taskRoot", activity?.isTaskRoot == true).put("focused", activity?.hasWindowFocus() == true)
            .put("lifecycle", activity?.lifecycle?.currentState?.name ?: "absent")
            .put("visibility", record?.visibility ?: -1).put("generation", record?.generation ?: -1)
            .put("presentationRevision", record?.presentationRevision ?: -1)
    }
}
