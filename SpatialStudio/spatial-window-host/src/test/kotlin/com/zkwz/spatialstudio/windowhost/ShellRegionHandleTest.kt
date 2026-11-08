package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The region handle owns real hit/draw/occlusion/GPU leases, so its exposure is the only switch
 * between drawing pixels and accepting a grab. This locks the consumer-visible boundaries.
 */
class ShellRegionHandleTest {
    private fun context(ready: Boolean, visible: Boolean = true, modal: Boolean = false) =
        ShellComponentContext(ShellComponentRole.MANAGED_REGION, ready, visible, modal = modal)

    /** The first real control frame is not ready yet: draw the pill, never accept input there. */
    @Test fun notReadyRegionDrawsWithoutARealHit() {
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.REGION_HANDLE, context(ready = false)))
    }

    @Test fun readyRegionHandleOwnsARealInteractiveHit() {
        assertEquals(ShellComponentExposure.INTERACTIVE,
            ShellComponents.resolve(ShellComponentKind.REGION_HANDLE, context(ready = true)))
    }

    /** An inactive region releases every handle leaf instead of leaving a hidden hit behind. */
    @Test fun inactiveRegionReleasesTheHandle() {
        assertEquals(ShellComponentExposure.NONE,
            ShellComponents.resolve(ShellComponentKind.REGION_HANDLE, context(ready = true, visible = false)))
    }

    /** A real modal keeps the pixels but never hands the body a grab. */
    @Test fun modalRegionOnlyDraws() {
        assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.REGION_HANDLE, context(ready = true, modal = true)))
    }

    @Test fun aFreeWindowNeverOwnsTheRegionHandle() {
        val free = ShellComponentContext(ShellComponentRole.FREE_WINDOW, ready = true, visible = true)
        assertEquals(ShellComponentExposure.NONE, ShellComponents.resolve(ShellComponentKind.REGION_HANDLE, free))
    }
}
