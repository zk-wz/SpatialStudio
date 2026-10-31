package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class TranslationPanelLifecycleTest {
    @Test fun resizingFreezesTheRemovedToolbarAndPublishesActualWidthWhenRestored() {
        val lifecycle = TranslationPanelLifecycle()
        val panel = Any()
        lifecycle.request(true, 400f); lifecycle.attached(panel, 400f)
        lifecycle.resizing(panel, true)
        assertTrue(lifecycle.state.value.resizing)
        val hidden = lifecycle.state.value
        lifecycle.attached(panel, 480f)
        assertEquals(hidden, lifecycle.state.value)
        lifecycle.attached(panel, 550f)
        assertEquals(hidden, lifecycle.state.value)
        lifecycle.attached(panel, 350f)
        assertEquals("hidden toolbar must not recompose for live shrinking", hidden, lifecycle.state.value)
        lifecycle.attached(panel, 550f)
        lifecycle.request(true, 550f)
        lifecycle.resizing(panel, false)
        assertFalse(lifecycle.state.value.resizing)
        assertEquals(550f, lifecycle.state.value.widthDp)
    }

    @Test fun endingAnOldResizeCannotEndANewerResize() {
        val lifecycle = TranslationPanelLifecycle()
        val old = Any(); val current = Any()
        lifecycle.resizing(old, true); lifecycle.resizing(current, true)
        lifecycle.resizing(old, false)
        assertTrue(lifecycle.state.value.resizing)
        lifecycle.close()
        lifecycle.resizing(current, true)
        assertFalse(lifecycle.state.value.resizing)
    }

    @Test fun closeKeepsTheArrowOutsideTheRealWindowUntilItDetaches() {
        val lifecycle = TranslationPanelLifecycle()
        val root = Any()
        lifecycle.request(true, 600f)
        lifecycle.attached(root, 600f)
        lifecycle.request(false, 320f)
        val closing = lifecycle.state.value
        assertFalse(closing.visible)
        assertTrue(closing.occupied)
        assertEquals(600f, closing.widthDp)
        val placement = translationSidePlacement(closing.occupied, closing.widthDp)
        assertEquals(608f, kotlin.math.hypot(placement.xDp, placement.zDp), .001f)
        lifecycle.detached(root)
        val closed = lifecycle.state.value
        assertFalse(closed.occupied)
        assertEquals(TranslationSidePlacement(-12f, 0f, false), translationSidePlacement(closed.occupied, closed.widthDp))
    }

    @Test fun oldWindowRemovalCannotMoveTheArrowIntoANewOrResizedPanel() {
        val lifecycle = TranslationPanelLifecycle()
        val outgoing = Any(); val current = Any()
        lifecycle.request(true, 600f); lifecycle.attached(outgoing, 600f)
        lifecycle.request(false, 320f)
        lifecycle.request(true, 320f); lifecycle.attached(current, 320f)
        assertEquals(600f, lifecycle.state.value.widthDp)
        lifecycle.detached(outgoing)
        assertTrue(lifecycle.state.value.occupied)
        assertEquals(320f, lifecycle.state.value.widthDp)
        lifecycle.request(true, 450f); lifecycle.attached(current, 450f)
        lifecycle.detached(outgoing)
        assertEquals(450f, lifecycle.state.value.widthDp)
        lifecycle.request(false, 320f)
        lifecycle.detached(current)
        assertFalse(lifecycle.state.value.occupied)
    }

    @Test fun sourceDestructionRejectsLateNativeCallbacks() {
        val lifecycle = TranslationPanelLifecycle()
        val root = Any()
        lifecycle.request(true, 400f); lifecycle.attached(root, 400f)
        lifecycle.close()
        lifecycle.attached(root, 400f); lifecycle.request(true, 600f); lifecycle.detached(root)
        assertFalse(lifecycle.state.value.visible)
        assertFalse(lifecycle.state.value.occupied)
    }
}
