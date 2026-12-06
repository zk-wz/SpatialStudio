package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.sqrt
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellFreeLayoutTest {
    private val a = WindowId("win-a")
    private val b = WindowId("win-b")
    private val eye = ShellPose(Vector3(2f, 1.6f, 3f), Quat(Vector3(0f, 1f, 0f), .7f))
    private val reference = ShellPose(Vector3(0f, 1.6f, -9f), scale = 4f)
    private val flat = DesktopPreferences(distanceM = ModelWindowPlacement.DISTANCE_M)

    private fun plan(visible: List<WindowId>, minimized: Set<WindowId>, facts: Map<WindowId, ShellWindowFacts>,
        preferences: DesktopPreferences = flat, reflow: Boolean = true, occupied: List<ShellWindowFacts> = emptyList()) =
        ShellFreeLayout.plan(visible, minimized, facts, emptyMap(), reference, preferences, reflow, eye, occupied)

    private fun distance(pose: ShellPose): Float {
        val d = pose.position - eye.position
        return sqrt(d.x*d.x+d.y*d.y+d.z*d.z)
    }

    private fun bounds(fact: ShellWindowFacts, target: ShellPlannedWindow) =
        ShellFreeLayout.angularBounds(eye, target.pose!!, ShellFreeLayout.envelope(fact, target.size))

    private fun separated(a: ShellRect, b: ShellRect) =
        a.right < b.left || b.right < a.left || a.top < b.bottom || b.top < a.bottom

    @Test fun freeChromeAndPanelsReserveRealSpacingBetweenWindows() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b))
        val result = plan(listOf(a, b), emptySet(), facts)
        val first = result.windows.getValue(a)
        val second = result.windows.getValue(b)
        val firstPose = first.pose!!
        val secondPose = second.pose!!
        val front = ModelWindowPlacement.position(eye.position, eye.rotation.rotateVector(Vector3(0f, 0f, -1f)))
        assertEquals(front.x, firstPose.position.x, 1e-5f)
        assertEquals(front.y, firstPose.position.y, 1e-5f)
        assertEquals(front.z, firstPose.position.z, 1e-5f)
        assertEquals(ModelWindowPlacement.DISTANCE_M, distance(firstPose), 1e-5f)
        assertEquals(ModelWindowPlacement.DISTANCE_M, distance(secondPose), 1e-5f)
        assertTrue(separated(bounds(facts.getValue(a), first), bounds(facts.getValue(b), second)))
        assertTrue(firstPose.rotation != secondPose.rotation)
        assertTrue(result.limited.isEmpty())
    }


    @Test fun attachedPanelWidensTheEnvelopeOnItsOwnSide() {
        val facts = mapOf(a to desktopFact(a, accessoryLeftM = .3))
        val footprint = ShellFreeLayout.envelope(facts.getValue(a), ShellContentSize(480, 160))
        assertEquals(1.2 + .3 + ShellDesktopDefaults.FREE_SIDE_M, footprint.width, 1e-6)
        assertEquals((ShellDesktopDefaults.FREE_SIDE_M - .3) / 2, footprint.x, 1e-6)
    }

    @Test fun occupiedFrontWindowIsNotMovedAndNewWindowUsesAnOpenAngle() {
        val existing = desktopFact(b, pose = ShellPose(
            ModelWindowPlacement.position(eye.position, eye.rotation.rotateVector(Vector3(0f, 0f, -1f))), eye.rotation))
        val fact = desktopFact(a)
        val result = plan(listOf(a), emptySet(), mapOf(a to fact, b to existing), occupied = listOf(existing))
        val first = result.windows.getValue(a)
        assertTrue(b !in result.windows)
        val occupiedBounds = ShellFreeLayout.angularBounds(eye, existing.pose,
            ShellFreeLayout.envelope(existing, ShellContentSize(480,160)))
        assertTrue(separated(bounds(fact, first), occupiedBounds))
    }

    @Test fun oversizedWindowStillLeavesFarContainerAtOrdinaryDistance() {
        val pose = ShellPose(Vector3(1.2f, .1f, -9f))
        val window = plan(listOf(a), emptySet(), mapOf(a to desktopFact(a, width = 2400, maxWidth = 2400, pose = pose)),
            DesktopPreferences(distanceM = .9f))
        assertEquals(ModelWindowPlacement.DISTANCE_M, distance(window.windows.getValue(a).pose!!), 1e-5f)
        assertEquals(ShellContentSize(2400,160), window.windows.getValue(a).size)
        assertTrue(window.rejected.isEmpty())
    }

    @Test fun nonReflowKeepsTheExistingPose() {
        val pose = ShellPose(Vector3(1.2f, .1f, -2f))
        val result = plan(listOf(a), emptySet(), mapOf(a to desktopFact(a, pose = pose)), reflow = false)
        assertEquals(pose, result.windows.getValue(a).pose)
    }

    @Test fun minimizedFreeWindowsKeepTheirMemoryWithoutAPose() {
        val facts = mapOf(a to desktopFact(a), b to desktopFact(b, minimized = true))
        val result = plan(listOf(a), setOf(b), facts)
        assertEquals(ShellContentSize(480, 160), result.windows.getValue(b).size)
        assertNull(result.windows.getValue(b).pose)
        assertTrue(a in result.windows)
    }
}
