package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellDesktopCardsTest {
    private val a = WindowId("win-a")
    private val b = WindowId("win-b")
    private val c = WindowId("win-c")

    private fun pose(x: Float, scale: Float = 1f) =
        ShellPose(Vector3(x, 0f, -1.75f), Quat(Vector3(0f, 1f, 0f), .4f), scale)

    private fun planned(
        id: WindowId, widthM: Double = .8, heightM: Double = .6, pose: ShellPose?,
        preview: Boolean = false, widthPx: Int = 320, heightPx: Int = 240,
    ) = ShellPlannedWindow(id, ShellRect(.0, .0, widthM, heightM),
        ShellContentSize(widthPx, heightPx), pose, interactive = pose != null && !preview, preview = preview)

    private fun plan(windows: List<ShellPlannedWindow>, affected: Set<WindowId> = windows.mapTo(LinkedHashSet<WindowId>()) { it.id }) =
        ShellDesktopPlan(sourceRevision = 1, metadataRevision = 1, topology = ShellDesktopSnapshot(),
            windows = windows.associateByTo(LinkedHashMap<WindowId, ShellPlannedWindow>()) { it.id }, affected = affected,
            reference = ShellPose(Vector3.ZERO), preferences = DesktopPreferences())

    @Test fun ghostCandidatesShowAffectedTargetsOnly() {
        val targetPose = pose(2f, scale = 2f)
        val preview = plan(listOf(
            planned(a, pose = targetPose),
            planned(b, pose = pose(3f)),
            planned(c, pose = null),
            planned(WindowId("win-d"), pose = pose(4f)),
        ), affected = linkedSetOf(a, b, c))
        val specs = shellDesktopCandidateSpecs(preview)
        val ghosts=specs.filter {it.kind==ShellDesktopCardKind.GHOST}
        assertEquals(listOf(a, b), ghosts.map { it.windowId })
        assertTrue(ghosts.all { it.pose.scale == 1f })
    }

    @Test fun anExpandedMemberMovesAsItsRealWindowInsteadOfADuplicateGhost() {
        val preview = plan(listOf(planned(a, pose = pose(2f)), planned(b, pose = pose(3f))),
            affected = linkedSetOf(a, b))
        val specs = shellDesktopCandidateSpecs(preview, existing = setOf(a))
        assertEquals(listOf(b), specs.filter { it.kind == ShellDesktopCardKind.GHOST }.map { it.windowId })
    }

    @Test fun snapGridIsOneStaticRowSurfaceAndHighlightsTheTarget() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b), c to desktopFact(c))
        val snapshot = ShellDesktopSnapshot(mode = ShellDesktopMode.TILED)
            .withTopology(rows = listOf(desktopRow(1,
                desktopColumn(1, desktopSlot(a)),
                desktopColumn(2, desktopSlot(b)),
                desktopColumn(3, desktopSlot(c)))))
            .copy(activeRow = ShellWorkspaceId(1))
        val solved = ShellTilingLayout().plan(ShellLayoutInput(snapshot, snapshot, 0, facts,
            ShellPose(Vector3.ZERO), DesktopPreferences(horizontalCurvature = 0f, verticalCurvature = 0f)))
        val plan = (solved as ShellPlanResult.Success).plan
        val targetColumn = plan.topology.rows.single().columns[1]
        val top = plan.windows.getValue(b).rect.top.toFloat()
        val specs = shellDesktopSnapGridSpecs(plan,
            ShellGridHighlight(targetColumn.id, 30, 12, top, windowId = b))
        assertEquals(1, specs.count { it.kind == ShellDesktopCardKind.SNAP_GRID })
        val target = specs.single()
        assertEquals(b, target.gridHighlight!!.windowId)
        val left = plan.windows.values.minOf { it.rect.left }
        val right = plan.windows.values.maxOf { it.rect.right }
        assertEquals(((right - left) + 2 * SHELL_SNAP_GRID_PADDING_CELLS * ShellDesktopDefaults.CELL_M).toFloat(),
            target.widthM, 1e-3f)
        assertEquals((ShellDesktopDefaults.ROW_HEIGHT + 2 * SHELL_SNAP_GRID_PADDING_CELLS) *
            ShellDesktopDefaults.CELL_M.toFloat(), target.heightM, 1e-3f)
        assertTrue(target.key != null)
    }

    @Test fun dragGhostSpecUsesTheCandidateSlot() {
        val preview = plan(listOf(planned(a, widthM = 1.2, heightM = .5, pose = pose(2f))),
            affected = linkedSetOf(a))
        val spec = shellDesktopDragGhostSpec(preview, a)!!
        assertEquals(shellDesktopDragGhostKey(a), spec.key)
        assertEquals(ShellDesktopCardKind.GHOST, spec.kind)
        assertEquals(1.2f, spec.widthM, 1e-4f)
        assertEquals(.5f, spec.heightM, 1e-4f)
    }

}
