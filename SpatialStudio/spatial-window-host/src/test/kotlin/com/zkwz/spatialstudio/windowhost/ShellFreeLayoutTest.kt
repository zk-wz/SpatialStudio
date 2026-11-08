package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellFreeLayoutTest {
    private val a = WindowId("win-a")
    private val b = WindowId("win-b")
    private val reference = ShellPose(Vector3.ZERO)
    private val flat = DesktopPreferences(horizontalCurvature = 0f, verticalCurvature = 0f)

    private fun plan(visible: List<WindowId>, minimized: Set<WindowId>, facts: Map<WindowId, ShellWindowFacts>,
        preferences: DesktopPreferences = flat, reflow: Boolean = true) =
        ShellFreeLayout.plan(visible, minimized, facts, emptyMap(), reference, preferences, reflow)

    @Test fun freeChromeAndPanelsReserveRealSpacingBetweenWindows() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b))
        val result = plan(listOf(a, b), emptySet(), facts)
        val first = result.windows.getValue(a)
        val second = result.windows.getValue(b)
        val side = ShellDesktopDefaults.FREE_SIDE_M
        val bottom = ShellDesktopDefaults.FREE_BOTTOM_M
        assertEquals(1.2 + 2 * side, first.rect.width, 1e-6)
        assertEquals(.4 + side + bottom, first.rect.height, 1e-6)
        // The body pose is not the envelope centre; the lower toolbar owns the bottom band.
        assertEquals((side - bottom) / 2, first.rect.y - first.pose!!.position.y.toDouble(), 1e-6)
        assertTrue(second.rect.left - first.rect.right >= ShellDesktopDefaults.GAP_M - 1e-9)
        assertEquals(1.2 + 2 * side + ShellDesktopDefaults.GAP_M,
            second.pose!!.position.x.toDouble() - first.pose!!.position.x.toDouble(), 1e-4)
        assertTrue(result.limited.isEmpty())
    }


    @Test fun attachedPanelWidensTheEnvelopeOnItsOwnSide() {
        val facts = mapOf(a to desktopFact(a, accessoryLeftM = .3))
        val window = plan(listOf(a), emptySet(), facts).windows.getValue(a)
        assertEquals(1.2 + .3 + ShellDesktopDefaults.FREE_SIDE_M, window.rect.width, 1e-6)
        assertEquals((ShellDesktopDefaults.FREE_SIDE_M - .3) / 2,
            window.rect.x - window.pose!!.position.x.toDouble(), 1e-6)
    }

    @Test fun aWindowThatCannotFitKeepsItsLegalPoseAndIsReportedLimited() {
        val pose = ShellPose(Vector3(1.2f, .1f, .2f))
        val window = plan(listOf(a), emptySet(), mapOf(a to desktopFact(a, width = 1200, pose = pose)),
            DesktopPreferences(distanceM = .9f, horizontalCurvature = 0f, verticalCurvature = 0f))
        assertEquals(pose, window.windows.getValue(a).pose)
        assertEquals(ShellPlanRejection.NO_FEASIBLE_LAYOUT, window.limited[a])
        assertTrue(window.rejected.isEmpty())
    }

    @Test fun minimizedFreeWindowsKeepTheirMemoryWithoutAPose() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b, minimized = true))
        val result = plan(listOf(a), setOf(b), facts)
        assertEquals(ShellContentSize(480, 160), result.windows.getValue(b).size)
        assertNull(result.windows.getValue(b).pose)
        assertTrue(a in result.windows)
    }
}
