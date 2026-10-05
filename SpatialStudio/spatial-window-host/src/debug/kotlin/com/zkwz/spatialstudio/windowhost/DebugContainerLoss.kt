@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.os.Looper
import com.pico.spatial.core.container.SpatialContainerManager
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Exercise the same unannounced endpoint loss as the physical system X; Debug only. */
fun SpatialWindowHost.loseLinuxContainerForProbe(windowId: WindowId) {
    check(Looper.myLooper() == Looper.getMainLooper())
    val record = registry.windows.value[windowId] ?: return
    check(record.contentSource == WindowContentSource.LINUX && record.state == WindowState.OPEN)
    SpatialContainerManager.closeWindowContainer(record.containerName, record.tag)
}
