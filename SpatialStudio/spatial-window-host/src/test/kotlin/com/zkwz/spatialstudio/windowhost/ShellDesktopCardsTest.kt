package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        val ghosts = specs.filter { it.kind == ShellDesktopCardKind.GHOST }
        assertEquals(listOf(a to targetPose.scale, b to 1f), ghosts.map { it.windowId to it.pose.scale })
        // The pose applies the presentation scale once; the slot stays in local metres.
        assertEquals(.8f, ghosts.first().widthM, 0f)
        assertEquals(.6f, ghosts.first().heightM, 0f)
    }

    @Test fun anExpandedMemberMovesAsItsRealWindowInsteadOfADuplicateGhost() {
        val preview = plan(listOf(planned(a, pose = pose(2f)), planned(b, pose = pose(3f))),
            affected = linkedSetOf(a, b))
        val specs = shellDesktopCandidateSpecs(preview, existing = setOf(a))
        assertEquals(listOf(b), specs.filter { it.kind == ShellDesktopCardKind.GHOST }.map { it.windowId })
    }

    @Test fun dragGhostSpecUsesTheCandidateSlot() {
        val preview = plan(listOf(planned(a, widthM = 1.2, heightM = .5, pose = pose(2f),
            widthPx = 480, heightPx = 200)), affected = linkedSetOf(a))
        val spec = shellDesktopLandingTarget(preview, a, 400f)!!
        assertEquals(1.2f, spec.widthM, 1e-4f)
        assertEquals(.5f, spec.heightM, 1e-4f)
        assertEquals(pose(2f), spec.pose)
    }

    @Test fun aLandingSlotWithoutARealBodySizeIsNotDrawn() {
        val preview = plan(listOf(planned(a, pose = pose(2f))), affected = linkedSetOf(a))
        assertNull(shellDesktopLandingTarget(preview, a, 0f))
        assertNull(shellDesktopLandingTarget(preview, WindowId("win-missing"), 400f))
    }

    @Test fun originOutlineExistsBeforeAnyLayoutCandidateOrAffectedTransaction() {
        val actual = pose(.3f,scale=2f)
        val source = plan(listOf(planned(a,pose=actual)),affected=emptySet())
        assertTrue(shellDesktopCandidateSpecs(source).isEmpty())
        val reference = shellDesktopLandingTarget(source,a,400f)!!
        assertEquals(actual,reference.pose)
        assertEquals(.8f,reference.widthM,0f)
        assertEquals(.6f,reference.heightM,0f)
    }

    @Test fun crossRowLandingOutlineDoesNotNeedToWakeAHiddenBody() {
        val rows = listOf(desktopRow(1,desktopColumn(1,desktopSlot(b))),
            desktopRow(2,desktopColumn(2,desktopSlot(c))),desktopRow(3,desktopColumn(3,desktopSlot(a))))
        val source = ShellDesktopSnapshot(mode=ShellDesktopMode.TILED,activeRow=rows.first().id)
            .withTopology(rows=rows)
        val layout = (ShellTilingLayout().plan(ShellLayoutInput(source,source,0,
            listOf(a,b,c).associateWith { desktopFact(it) },ShellPose(Vector3.ZERO),DesktopPreferences())) as ShellPlanResult.Success).plan
        assertNull(layout.windows.getValue(a).pose)
        val reference = shellDesktopLandingTarget(layout,a,400f)!!
        assertTrue(reference.pose.position.y<0f)
        assertNull(layout.windows.getValue(a).pose)
    }

}
