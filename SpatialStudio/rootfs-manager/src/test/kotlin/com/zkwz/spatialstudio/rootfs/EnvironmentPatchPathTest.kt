package com.zkwz.spatialstudio.rootfs

import org.junit.Assert.*
import org.junit.Test

class EnvironmentPatchPathTest {
    private val patches = listOf(
        EnvironmentPatchStep("261105", "261105", setOf("260815", "261103")),
        EnvironmentPatchStep("261115", "261115", setOf("261105")),
    )

    @Test fun equalOrNewerInstalledVersionDoesNotNeedAKnownPatch() {
        assertEquals(emptyList<EnvironmentPatchStep>(), environmentPatchPath("261115", "261115", emptyList()))
        assertEquals(emptyList<EnvironmentPatchStep>(), environmentPatchPath("270101", "261115", patches))
    }

    @Test fun followsSupportedSourcesAndStopsOnceTheMinimumIsMet() {
        assertEquals(listOf("261105"), environmentPatchPath("261103", "261105", patches)?.map { it.id })
        assertEquals(listOf("261105", "261115"), environmentPatchPath("260815", "261115", patches)?.map { it.id })
    }

    @Test fun newerPatchWithoutAPathAndInsufficientReachableTargetAreUnavailable() {
        assertNull(environmentPatchPath("261104", "261115", patches))
        assertNull(environmentPatchPath("261103", "261116", patches))
    }

    @Test fun sameDayRevisionComparisonUsesNumericOrder() {
        val wine = listOf(EnvironmentPatchStep("wine-261112-10", "261112-10", setOf("261112-2")))
        assertEquals(wine, environmentPatchPath("261112-2", "261112-3", wine))
    }
}
