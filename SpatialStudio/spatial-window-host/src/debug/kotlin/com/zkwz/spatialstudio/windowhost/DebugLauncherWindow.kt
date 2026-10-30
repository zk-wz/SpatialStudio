@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import com.pico.spatial.core.container.SpatialContainerManager

/** Debug-only request through the same PICO sizing API as spatial resize. */
object DebugLauncherWindow {
    fun resize(activity: Activity, width: Int, height: Int) {
        require(width in PICO_PLANAR_MIN_WIDTH..PICO_PLANAR_MAX_WIDTH)
        require(height in PICO_PLANAR_MIN_HEIGHT..PICO_PLANAR_MAX_HEIGHT)
        SpatialContainerManager.resizeWindowContainer(retrievePicoContainerId(activity), width, height)
    }
}
