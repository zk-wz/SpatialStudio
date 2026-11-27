package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class ShellNotificationMotionTest {
    @Test fun driftIsMeasuredFromTheIdealSlotAndNotTheCenterOfTheView() {
        for (slot in 0..3) {
            val ideal = ShellNotificationMotion.offset(slot)
            for (distanceScale in listOf(.5f, 1f, 3f)) {
                assertFalse(ShellNotificationMotion.outsideDirection(ideal * distanceScale, slot))
                for (sign in listOf(-1f, 1f)) {
                    val near = Quat(Vector3(1f, 0f, 0f), Math.toRadians(24.9).toFloat() * sign)
                    val far = Quat(Vector3(1f, 0f, 0f), Math.toRadians(25.1).toFloat() * sign)
                    assertFalse(ShellNotificationMotion.outsideDirection(near.rotateVector(ideal) * distanceScale, slot))
                    assertTrue(ShellNotificationMotion.outsideDirection(far.rotateVector(ideal) * distanceScale, slot))
                }
            }
            assertTrue(ShellNotificationMotion.outsideDirection(ideal * -1f, slot))
        }
    }

    @Test fun dismissalDuringFadeStartsAtTheCurrentOpacity() {
        val notice = ShellNotification(ShellNotificationKey(1), 0, "title", null, null)
        notice.begin(ShellNotificationPhase.ENTERING, 1_000_000_000L)
        assertFalse(notice.animate(1_120_000_000L, 1f, 240L))
        assertEquals(.5f, notice.alpha, .00001f)
        notice.begin(ShellNotificationPhase.EXITING, 1_120_000_000L)
        assertFalse(notice.animate(1_120_000_000L, 0f, 180L))
        assertEquals(.5f, notice.alpha, .00001f)
        assertFalse(notice.animate(1_210_000_000L, 0f, 180L))
        assertEquals(.25f, notice.alpha, .00001f)
        assertTrue(notice.animate(1_300_000_000L, 0f, 180L))
        assertEquals(0f, notice.alpha, 0f)
    }
}
