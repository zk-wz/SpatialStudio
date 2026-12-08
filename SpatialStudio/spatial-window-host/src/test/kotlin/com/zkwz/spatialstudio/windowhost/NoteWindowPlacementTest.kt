package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteWindowPlacementTest {
    private val eye = Vector3(.3f, 1.6f, .2f)
    private fun assertPoint(expected: Vector3, actual: Vector3) {
        assertEquals(expected.x, actual.x, .00001f)
        assertEquals(expected.y, actual.y, .00001f)
        assertEquals(expected.z, actual.z, .00001f)
    }

    @Test fun bookFacesThirtyDegreesRightOfItsWritingPanel() {
        val book = DeskWidgetKind.NOTEBOOK.summonPose(eye, EulerAngles(yaw = 40f).toQuat())
        val angled = EulerAngles(yaw = 70f).toQuat()
        assertPoint(angled.rotateVector(Vector3(0f, 0f, 1f)), book.rotation.rotateVector(Vector3(0f, 0f, 1f)))
        val panel = WidgetMenuTarget("book", DeskWidgetKind.NOTEBOOK).menuPose(book, Vector3(.1f, .08f, .04f), .52f, .44f)
        assertPoint(EulerAngles(yaw = 40f).toQuat().rotateVector(Vector3(0f, 0f, 1f)),
            panel.rotation.rotateVector(Vector3(0f, 0f, 1f)))
    }

    @Test fun twistedTwoHandResizeKeepsEveryWidgetsOrientationButTurnsTheEnvironmentProp() {
        val pose = ShellPose(eye, EulerAngles(pitch = 12f, yaw = 30f, roll = 8f).toQuat(), .5f)
        val previous = Vector3(0f, 0f, 1f)
        val current = Vector3(2f, 0f, 0f)
        val front = Vector3(0f, 0f, 1f)
        for (kind in DeskWidgetKind.entries) {
            val resized = PlacementModel.Widget(kind, "placed").twoHandResize(pose, previous, current)!!
            assertEquals(pose.rotation, resized.rotation)
            assertPoint(eye, resized.position)
            assertEquals(1f, resized.scale, .00001f)
        }
        val prop = PlacementModel.CUBOID.twoHandResize(pose, previous, current)!!
        assertPoint(EulerAngles(yaw = 90f).toQuat().rotateVector(pose.rotation.rotateVector(front)), prop.rotation.rotateVector(front))
        assertEquals(1f, prop.scale, .00001f)
    }

    @Test fun newWidgetsLandOnTheCurrentHeadRayIncludingPitchWithoutSidewaysDrift() {
        val forward = Vector3(0f, 0f, -1f)
        for (pitch in listOf(-40f, 0f, 28f)) {
            val head = EulerAngles(pitch = pitch, yaw = -65f, roll = 18f).toQuat()
            val expected = eye + head.rotateVector(forward) * .94f
            for (kind in DeskWidgetKind.entries) {
                val pose = kind.summonPose(eye, head)
                assertPoint(expected, pose.position)
                assertPoint(Vector3(0f, 1f, 0f), pose.rotation.rotateVector(Vector3(0f, 1f, 0f)))
            }
        }
    }

    @Test fun clockAndCalendarSpawnSquareToTheViewerAndKeepTheirPanelParallelAfterTurning() {
        val front = Vector3(0f, 0f, 1f)
        val head = EulerAngles(yaw = 37f).toQuat()
        for (kind in listOf(DeskWidgetKind.CALENDAR, DeskWidgetKind.CLOCK)) {
            val pose = kind.summonPose(eye, head)
            assertPoint(head.rotateVector(front), pose.rotation.rotateVector(front))
            val turned = pose.copy(rotation = EulerAngles(yaw = -58f).toQuat())
            val panel = WidgetMenuTarget("clock-or-calendar", kind).menuPose(turned, Vector3(.12f, .09f, .04f), .48f, .44f)
            assertPoint(turned.rotation.rotateVector(front), panel.rotation.rotateVector(front))
        }
    }

    @Test fun audioCardsShareThePlatterDepthAndKeepTheirTopLeftOnExpansion() {
        val modelCenter = Vector3(.012f, .06f, .02f)
        val platter = discTopTilt.rotateVector(Vector3(0f, .005f, 0f)) - modelCenter
        val width = .48f
        val playerHeight = .244f
        val settingsHeight = .554f
        for ((yaw, scale) in listOf(30f to .55f, -55f to 1.6f)) {
            val rotation = EulerAngles(yaw = yaw).toQuat()
            val body = ShellPose(eye, rotation, scale)
            val player = audioDiscMenuPose(body, modelCenter, width, playerHeight)
            val settings = audioDiscMenuPose(body, modelCenter, width, settingsHeight)
            fun topLeft(panel: ShellPose, height: Float) = rotation.conjugate().rotateVector(
                panel.position + panel.rotation.rotateVector(Vector3(-width, height, 0f) * (panel.scale*.5f)) - body.position,
            ) * (1f/scale)
            val expected = platter + Vector3(.154f + NOTE_GAP_M, playerHeight*.5f, 0f)
            assertPoint(expected, topLeft(player, playerHeight))
            assertPoint(expected, topLeft(settings, settingsHeight))
            assertEquals(rotation, player.rotation)
            assertEquals(rotation, settings.rotation)
            assertEquals(scale, settings.scale, .00001f)
        }
    }

    @Test fun bothLeavesMatchTheOpenBookAndStaySeparatedWhenMovedTurnedAndScaled() {
        val half = Vector3(.10f, .08f, .04f)
        val writing = WidgetMenuTarget("book", DeskWidgetKind.NOTEBOOK)
        val history = writing.copy(clipboardFor = WindowId("editor"))
        for (scale in listOf(.5f, 2f)) {
            val book = ShellPose(Vector3(1f, 2f, -3f), EulerAngles(40f, 60f, -15f).toQuat(), scale)
            val width = writing.menuSpec().widthDp * .001f
            val historyWidth = history.menuSpec().widthDp * .001f
            val height = writing.menuSpec().heightDp * .001f
            val panel = writing.menuPose(book, half, width, height)
            val clipboard = history.menuPose(book, half, historyWidth, history.menuSpec().heightDp * .001f, width / height)
            val leftEdge = panel.position + panel.rotation.rotateVector(Vector3(-width * .5f * panel.scale, 0f, 0f))
            val local = book.rotation.conjugate().rotateVector(leftEdge - book.position)
            assertEquals((half.x + NOTE_GAP_M) * scale, local.x, .00001f)
            assertEquals(half.y * scale, local.y, .00001f)
            assertEquals(half.z * scale, local.z, .00001f)
            assertEquals(4f * half.y * scale, panel.scale * height, .00001f)
            assertEquals(panel.scale, clipboard.scale, .00001f)
            assertEquals(panel.rotation, clipboard.rotation)
            val next = panel.rotation.conjugate().rotateVector(clipboard.position - panel.position)
            assertPoint(Vector3((width + historyWidth) * .5f * panel.scale + NOTE_GAP_M * scale, 0f, 0f), next)
        }
    }
}
