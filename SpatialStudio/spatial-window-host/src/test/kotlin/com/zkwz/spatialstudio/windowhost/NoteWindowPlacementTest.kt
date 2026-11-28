package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteWindowPlacementTest {
    private val eye = Vector3(.3f, 1.6f, .2f)
    private val view = NoteView(eye, Vector3(0f, 0f, -1f))

    @Test fun bookTurnsTwoRightClicksFromTheUnturnedWritingPlane() {
        val center = view.newBookCenter(.1f, .24f, emptyList(), 0f)
        assertTrue(view.lateral(center) < 0f)
        val rotation = EulerAngles(yaw = 2f * MODEL_TURN_STEP_DEGREES).toQuat().times(view.uprightFacing(center))
        val panel = noteEditorPose(ShellPose(center, rotation), Vector3(.1f, .08f, .04f), .24f)
        val front = panel.rotation.rotateVector(Vector3(0f, 0f, 1f))
        val inward = eye - center
        val range = hypot(inward.x, inward.z)
        assertEquals(inward.x / range, front.x, .00001f)
        assertEquals(inward.z / range, front.z, .00001f)
    }

    @Test fun reservedLaneLeavesTheEditorLeftOfTheActualSource() {
        val source = -.27f.. .34f
        val center = view.newBookCenter(.14f, hypot(.24f, .16f), listOf(source), 0f)
        val rotation = EulerAngles(yaw = BOOK_RIGHT_TURN).toQuat().times(view.uprightFacing(center))
        val panel = noteEditorPose(ShellPose(center, rotation), Vector3(.10f, .08f, .04f), .24f)
        for (x in listOf(-.24f, .24f)) {
            val edge = panel.position + panel.rotation.rotateVector(Vector3(x, 0f, 0f))
            assertTrue(view.bearing(edge) < source.start)
        }
    }

    @Test fun attachedEditorKeepsItsPhysicalWidthAndClearanceWhenTheBookMovesAndResizes() {
        val half = Vector3(.10f, .08f, .04f)
        for (scale in listOf(.5f, 2f)) {
            val book = ShellPose(Vector3(1f, 2f, -3f), EulerAngles(40f, 60f, -15f).toQuat(), scale)
            val panel = noteEditorPose(book, half, .25f)
            val leftEdge = panel.position + panel.rotation.rotateVector(Vector3(-.25f * panel.scale, 0f, 0f))
            val local = book.rotation.conjugate().rotateVector(leftEdge - book.position)
            assertEquals(half.x * scale + NOTE_GAP_M, local.x, .00001f)
            assertEquals(0f, local.y, .00001f)
            assertEquals(half.z * scale, local.z, .00001f)
            assertEquals(1f, panel.scale, 0f)
        }
    }
}
