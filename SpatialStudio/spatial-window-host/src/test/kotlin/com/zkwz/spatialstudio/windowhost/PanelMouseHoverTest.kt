package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelMouseHoverTest {
    @Test fun openPagesKeepTheBarExpandedUntilTheLastPageCloses() {
        val bar = ShellRegionBarMotion()
        fun tick(ms: Long, page: ShellRegionPage?, hovered: Boolean = false) {
            bar.update(ms * 1_000_000L, WorkspaceInputSource.POINTER, page, hovered, held = false, reducedMotion = true)
        }
        for (page in ShellRegionPage.entries) {
            bar.reset(expanded = true)
            tick(1_000L, page)
            tick(8_000L, page)
            assertEquals(1f, bar.progress, 0f)
            tick(8_200L, null, hovered = true)
            assertEquals(1f, bar.progress, 0f)
            tick(8_300L, null)
            assertEquals(0f, bar.progress, 0f)
        }
    }

    @Test fun freshExitProjectsOntoTheWholeNavigationGroupAndReturnCancelsClose() {
        val navigation = ShellNavigationBar()
        navigation.open(pointer = true)
        navigation.setFootprints(emptyList())
        val rail = NavigationUtilityLayout.bounds(navigation.quickActions.size)
        navigation.observeMouse(false, rail.center)
        assertTrue(navigation.mouseInside)
        navigation.observeMouse(false, rail.topCenter - Offset(0f, 25f))
        assertFalse(navigation.mouseInside)
        assertTrue(navigation.pointerCloseArmed)
        navigation.leaveMouseWindow()
        assertTrue(navigation.pointerCloseArmed)
        navigation.observeMouse(false, rail.center)
        assertTrue(navigation.mouseInside)
    }

    @Test fun unusedRailSlotsLeaveRoomToDetectUpwardDeparture() {
        val navigation = ShellNavigationBar()
        val layout = NavigationUtilityLayout
        val rail = layout.bounds(navigation.quickActions.size)
        val above = 1f - (rail.top - 25f - layout.globalY(0f)) / layout.Height
        val first = layout.slots(navigation.quickActions.size).first().center
        val projections = navigation.utilityRailHitPolygons.map { slot ->
            ModelOcclusionProjection(Vector3(0f, 0f, 2f), Vector3(-.5f, -.5f, -.001f),
                Vector3(1f, 0f, 0f), Vector3(0f, 1f, 0f), .5f, .5f, slot).region(receiverInFront = null)
        }
        assertTrue(above in 0f..1f)
        assertFalse(projections.any { it.contains(.5f, above) })
        assertTrue(projections.any { it.contains(.5f, 1f - first.y / layout.Height) })
    }

    @Test fun everyButtonReleasesAtItsTopAndBottomAndTheRoundedEndsStayClear() {
        val size = IntSize(340, 96)
        for (x in listOf(56f, 170f, 284f)) {
            assertTrue(regionBarContains(Offset(x, 48f), size))
            assertFalse(regionBarContains(Offset(x, -1f), size))
            assertFalse(regionBarContains(Offset(x, 97f), size))
        }
        assertFalse(regionBarContains(Offset(2f, 2f), size))
        assertFalse(regionBarContains(Offset(336f, 94f), size))
        assertFalse(regionBarContains(Offset(341f, 48f), size))
        val center = Offset(170f, 48f)
        assertEquals(RegionBarRelease.INSIDE, RegionBarRelease.at(center, size, false, false))
        assertEquals(RegionBarRelease.CANCEL, RegionBarRelease.at(center, size, true, false))
        assertEquals(RegionBarRelease.CANCEL, RegionBarRelease.at(center, size, false, true))
        assertEquals(RegionBarRelease.OUTSIDE, RegionBarRelease.at(Offset(170f, 97f), size, true, false))
    }

    @Test fun slowFramesCannotReverseAnOwnedRevealAndLeavingStillCollapsesIt() {
        val bar = ShellRegionBarMotion()
        fun tick(ms: Long, hovered: Boolean) {
            bar.update(ms * 1_000_000L, WorkspaceInputSource.POINTER, null, hovered, held = false, reducedMotion = false)
        }
        var previous = 0f
        for (ms in listOf(0L, 80L, 220L, 330L, 560L, 960L, 1510L)) {
            tick(ms, true)
            assertTrue(bar.progress >= previous)
            if (ms >= 330L) assertEquals(1f, bar.progress, 0f)
            previous = bar.progress
        }
        tick(1609L, false)
        assertEquals(1f, bar.progress, 0f)
        tick(1610L, false)
        tick(1750L, false)
        assertEquals(0f, bar.progress, 0f)
        tick(1780L, true)
        tick(2100L, true)
        assertEquals(1f, bar.progress, 0f)
    }

    @Test fun pointerNeverInheritsTheTapOnlySpatialHold() {
        val bar = ShellRegionBarMotion()
        bar.tap(1L, WorkspaceInputSource.SPATIAL)
        bar.update(50_000_000L, WorkspaceInputSource.SPATIAL, null, hovered = false, held = false, reducedMotion = true)
        assertEquals(1f, bar.progress, 0f)
        bar.update(80_000_000L, WorkspaceInputSource.POINTER, null, hovered = false, held = false, reducedMotion = true)
        assertEquals(0f, bar.progress, 0f)
        bar.tap(100_000_000L, WorkspaceInputSource.POINTER)
        bar.update(200_000_000L, WorkspaceInputSource.POINTER, null, hovered = false, held = false, reducedMotion = true)
        assertEquals(0f, bar.progress, 0f)
    }
}
