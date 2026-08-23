package com.zkwz.spatialstudio.compositor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PointerButtonOwnershipTest {
    private val buttons = PointerButtonOwnership()

    @Test
    fun releaseFromAnotherActivityReturnsToPressOwner() {
        assertEquals(
            listOf(PointerButtonTransition("old", BTN_LEFT, true)),
            buttons.route("old", BTN_LEFT, true),
        )
        assertEquals(
            listOf(PointerButtonTransition("old", BTN_LEFT, false)),
            buttons.route("new", BTN_LEFT, false),
        )
        assertTrue(buttons.route("new", BTN_LEFT, false).isEmpty())
    }

    @Test
    fun pressInAnotherWindowFirstEndsStaleGrab() {
        buttons.route("old", BTN_LEFT, true)
        assertEquals(
            listOf(
                PointerButtonTransition("old", BTN_LEFT, false),
                PointerButtonTransition("new", BTN_LEFT, true),
            ),
            buttons.route("new", BTN_LEFT, true),
        )
    }

    @Test
    fun focusLossReleasesOnlyButtonsOwnedByThatWindow() {
        buttons.route("one", BTN_LEFT, true)
        buttons.route("two", BTN_RIGHT, true)
        assertEquals(
            listOf(PointerButtonTransition("one", BTN_LEFT, false)),
            buttons.releaseWindow("one"),
        )
        assertTrue(buttons.releaseWindow("one").isEmpty())
        assertEquals(
            listOf(PointerButtonTransition("two", BTN_RIGHT, false)),
            buttons.releaseWindow("two"),
        )
    }

    @Test
    fun duplicatePressIsSuppressedPerSeat() {
        buttons.route("one", BTN_LEFT, true)
        assertTrue(buttons.route("one", BTN_LEFT, true).isEmpty())
    }

    private companion object {
        const val BTN_LEFT = 0x110
        const val BTN_RIGHT = 0x111
    }
}
