package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.windowhost.PassthroughRegionControlState
import com.zkwz.spatialstudio.windowhost.PassthroughRegionEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvironmentCardGridTest {
    @Test fun deleteCardAlwaysFollowsEveryRegionAndTargetsSelection() {
        val entries = (1L..5L).map { PassthroughRegionEntry(it, listOf(it.toFloat() to 0f)) }
        for (id in 1L..5L) {
            var deleted: Long? = null
            val cards = passthroughRegionCards(PassthroughRegionControlState(false, false, false, entries, id),
                "region", "delete", {}, { deleted = it })
            assertEquals(entries.map { it.outline }, cards.dropLast(1).map { it.regionOutline })
            assertEquals(id.toInt() - 1, cards.indexOfFirst { it.selected })
            assertTrue(cards.last().dangerAction)
            cards.last().onClick!!.invoke()
            assertEquals(id, deleted)
        }
        val cards = passthroughRegionCards(PassthroughRegionControlState(false, false, false, entries),
            "region", "delete", {}, {})
        assertEquals(entries.size, cards.size)
        assertTrue(cards.none { it.dangerAction })
    }
}
