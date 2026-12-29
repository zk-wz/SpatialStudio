package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class LinuxWindowSizingStateTest {
    private val recoveryParent = LinuxWindowSizing(805, 295, 805, 295, 805, 295)

    @Test fun lateSurfaceAndNaturalUpdatesKeepRecoveryDialogBoundsUntilExplicitRestore() {
        val state = LinuxWindowSizingState(recoveryParent)
        state.requestResize(923, 543, true)
        state.onSurfaceSize(805, 360) // old size arrives after the expansion request
        state.updateNatural(recoveryParent) // repeated window metadata
        val active = state.effective.withTransparentEdge(24)
        assertEquals(923, active.content.minWidth)
        assertEquals(923, active.content.maxWidth)
        assertEquals(543, active.content.minHeight)
        assertEquals(543, active.content.maxHeight)
        assertEquals(971, active.container.width)
        assertEquals(591, active.container.height)

        state.requestResize(805, 360, true) // compositor removed the last overflowing child
        assertEquals(805, state.effective.maxWidth)
        assertEquals(360, state.effective.maxHeight)
    }

    @Test fun ordinaryResizeCannotCancelActiveChildContainmentOrExceedNaturalBounds() {
        val state = LinuxWindowSizingState(recoveryParent)
        state.requestResize(923, 543, true)
        state.requestResize(1400, 900, false)
        assertEquals(923, state.effective.width)
        assertEquals(543, state.effective.height)
        state.requestResize(805, 360, true)
        state.requestResize(1400, 900, false)
        assertEquals(805, state.effective.width)
        assertEquals(360, state.effective.height)
    }

    @Test fun resizableWindowRetainsItsNaturalRangeAfterChildCloses() {
        val state = LinuxWindowSizingState(LinuxWindowSizing(800, 600, 640, 360, 1000, 900))
        state.requestResize(1200, 700, true)
        state.onSurfaceSize(800, 600)
        assertEquals(1200, state.effective.width)
        assertEquals(1200, state.effective.maxWidth)
        assertEquals(640, state.effective.minWidth)
        assertEquals(900, state.effective.maxHeight)
        state.requestResize(800, 600, true)
        assertEquals(800, state.effective.width)
        assertEquals(1000, state.effective.maxWidth)
    }

    @Test fun fixedRasterKeepsTheStartupBudgetUntilADisplaySizeCommits() {
        val state = LinuxWindowSizingState(LinuxWindowSizing(1872, 1032))
        val raster = IntSize(2410, 1393)
        state.updateNatural(LinuxWindowSizing(2151, 1243))
        assertEquals(IntSize(2151, 1243), state.fixedDisplaySeed(raster, null))
        assertEquals(IntSize(2151, 1243), state.fixedDisplaySeed(raster, raster))

        val dragged = IntSize(1800, 1040)
        state.onPresentationCommitted(dragged.width, dragged.height)
        state.changeSpace()
        assertEquals(dragged, state.fixedDisplaySeed(raster, raster))
        val overflow = IntSize(2600, 1600)
        state.updateTemporaryRenderSize(overflow)
        assertEquals(overflow, state.fixedDisplaySeed(overflow, raster))
        state.updateTemporaryRenderSize(null)
        assertEquals(dragged, state.fixedDisplaySeed(raster, raster))

        val changed = IntSize(1600, 900)
        state.requestResize(changed.width, changed.height, false)
        assertEquals(changed, state.fixedDisplaySeed(changed, raster))
    }

    @Test fun spaceRoundTripKeepsCommittedSizesAndCurrentGuestBounds() {
        val state = LinuxWindowSizingState(LinuxWindowSizing(800,600,640,360,1600,1200))
        state.onPresentationCommitted(900,500)
        state.changeSpace()
        state.onPresentationCommitted(1400,800)
        state.changeSpace()
        assertEquals(900, state.effective.width)
        state.updateNatural(LinuxWindowSizing(900,500,640,360,1200,900))
        state.changeSpace()
        assertEquals(1200, state.effective.width)
        assertEquals(800, state.effective.height)
    }

    @Test fun coldRestoreUsesTheCommittedPresentationNotTheHostSurface() {
        val state=LinuxWindowSizingState(LinuxWindowSizing(800,600,640,360,1600,1200))
        state.requestResize(1200,700,false)
        state.onSurfaceSize(1200,700)
        assertEquals(1200,state.restorable.width)
        state.onPresentationCommitted(900,500)
        assertEquals(900,state.restorable.width)
        assertEquals(500,state.restorable.height)
        // A later host Surface observation must not rewrite the recovery baseline.
        state.onSurfaceSize(1200,700)
        assertEquals(900,state.restorable.width)
        assertEquals(500,state.restorable.height)
    }

    @Test fun aCommittedSizeOutsideCurrentBoundsIsClampedForRestore() {
        val state=LinuxWindowSizingState(LinuxWindowSizing(800,600,640,360,1600,1200))
        state.onPresentationCommitted(2000,200)
        assertEquals(1600,state.restorable.width)
        assertEquals(360,state.restorable.height)
    }
}
