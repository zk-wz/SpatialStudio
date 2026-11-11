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
        assertEquals(1,specs.count {it.kind==ShellDesktopCardKind.GRID})
        assertTrue(ghosts.all { it.pose.scale == 1f })
    }

    @Test fun anExpandedMemberMovesAsItsRealWindowInsteadOfADuplicateGhost() {
        val preview = plan(listOf(planned(a, pose = pose(2f)), planned(b, pose = pose(3f))),
            affected = linkedSetOf(a, b))
        val specs = shellDesktopCandidateSpecs(preview, existing = setOf(a))
        assertEquals(listOf(b), specs.filter { it.kind == ShellDesktopCardKind.GHOST }.map { it.windowId })
        // The dot grid still spans every target, including the real member that gives way.
        assertEquals(1, specs.count { it.kind == ShellDesktopCardKind.GRID })
    }

}
