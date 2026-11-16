package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

class ShellEmptyRegionTest {
    @Test fun emptyContainerNeverAcquiresInputEvenAfterItsPixelsAreReady() {
        for (ready in listOf(false, true)) assertEquals(ShellComponentExposure.VISUAL_ONLY,
            ShellComponents.resolve(ShellComponentKind.REGION_EMPTY,
                ShellComponentContext(ShellComponentRole.MANAGED_REGION, ready, true)))
    }

    @Test fun retiredContainerReleasesItsPresentation() {
        assertEquals(ShellComponentExposure.NONE, ShellComponents.resolve(ShellComponentKind.REGION_EMPTY,
            ShellComponentContext(ShellComponentRole.MANAGED_REGION, true, false)))
    }

    @Test fun emptyContainerIsNeverABusinessWindowComponent() {
        assertEquals(ShellComponentExposure.NONE, ShellComponents.resolve(ShellComponentKind.REGION_EMPTY,
            ShellComponentContext(ShellComponentRole.FREE_WINDOW, true, true)))
    }
}
