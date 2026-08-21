package com.zkwz.spatialstudio.runtime.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IdsTest {

    @Test
    fun windowIdHasWinPrefix() {
        assertTrue(Ids.newWindowId().raw.startsWith("win-"))
    }

    @Test
    fun launchIdHasLaunchPrefix() {
        assertTrue(Ids.newLaunchId().raw.startsWith("launch-"))
    }

    @Test
    fun sessionIdHasSPrefix() {
        assertTrue(Ids.newSessionId().raw.startsWith("s-"))
    }

    @Test
    fun tenThousandWindowIdsAreUnique() {
        val seen = HashSet<String>(10000)
        repeat(10000) { seen.add(Ids.newWindowId().raw) }
        assertEquals(10000, seen.size)
    }
}
