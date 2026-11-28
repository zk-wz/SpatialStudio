package com.zkwz.spatialstudio.windowhost

/** Frozen for one size gesture, with the opposite corner as the planar grid origin. */
internal data class ShellResizeGrid(val pose: ShellPose,val x0: Double,val x1: Double,val y0: Double,val y1: Double)

/** The original planar helper consumes the common grid renderer without changing its geometry. */
internal class ShellResizeGridPresentation(scene: ImmersiveScene) : AutoCloseable {
    private val visual=ShellGridMeshPresentation(scene,"resize-planar-grid")
    val stackId get()=visual.stackId
    val visible get()=visual.visible
    private data class Key(val x0: Double,val x1: Double,val y0: Double,val y1: Double)
    fun update(grid: ShellResizeGrid?) = visual.update(grid?.let {Key(it.x0,it.x1,it.y0,it.y1)},grid?.pose) {
        grid?.let {ShellPlanarGrid.planeLines(it.x0,it.x1,it.y0,it.y1,ShellDesktopDefaults.SNAP_STEP_M,ShellPreviewAppearance.gridLineWidth)}
    }
    override fun close()=visual.close()
}
