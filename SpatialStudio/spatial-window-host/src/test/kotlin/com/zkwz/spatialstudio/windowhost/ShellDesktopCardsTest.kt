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
        val specs = shellDesktopCardSpecs(plan = preview, preview = preview)
        assertEquals(listOf(a, b), specs.map { it.windowId })
        assertTrue(specs.all { it.kind == ShellDesktopCardKind.GHOST })
        assertTrue(specs.all { it.pose.scale == 1f })
    }

    @Test fun edgeCardsComeOnlyFromOuterPlanMembers() {
        val source = plan(listOf(
            planned(a, widthM = 1.2, pose = pose(1f), preview = true),
            planned(b, pose = pose(2f)),
            planned(c, pose = null, preview = true),
        ))
        val specs = shellDesktopCardSpecs(plan = source, preview = null)
        assertEquals(listOf(a), specs.map { it.windowId })
        assertTrue(specs.all { it.kind == ShellDesktopCardKind.EDGE })
        assertTrue("edge width must stay bounded", specs[0].widthM < 1.2f)
    }


    @Test fun cardPixelsCapTheLongSideAndKeepAspect() {
        val ghost = shellDesktopCardPixels(2f, 1f, 1000f)
        assertEquals(SHELL_GHOST_CARD_MAX_PX, ghost.width)
        assertEquals(SHELL_GHOST_CARD_MAX_PX / 2, ghost.height)
    }

}
