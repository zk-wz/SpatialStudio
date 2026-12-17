package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class WidgetGripFrameTest {
    private val half = Vector3(.10f, .08f, .04f)
    private val model = ContactBounds(half * -1f, half)
    private val writing = ModelGeometry(400, 400, 1, .4f)
    private val history = ModelGeometry(200, 400, 1, .2f)
    private val notebook = WidgetMenuTarget("book", DeskWidgetKind.NOTEBOOK)
    private val eye = Vector3.ZERO
    private val dt = 1f / 90f
    private fun assertPoint(expected: Vector3, actual: Vector3) = assertEquals(0f, (expected - actual).length(), .00001f)

    private fun ContactBounds.withMenu(body: ShellPose, menu: WidgetMenuTarget, geometry: ModelGeometry, viewer: Vector3 = eye): ContactBounds {
        val pose = menu.menuPose(body, half, geometry.widthM, geometry.heightM,uprightFacing(body.position,viewer,body.rotation))
        return includePanel(body.relative(pose), geometry)
    }

    @Test fun oppositeLibraryAndWritingPanelsExtendThePhysicalBookInBothWidthAndDepth() {
        for (scale in listOf(.6f, 2f)) {
            val body = ShellPose(Vector3(.5f, 1.2f, -2f), EulerAngles(yaw = 70f).toQuat(), scale)
            val viewer = body.position + EulerAngles(yaw=40f).toQuat().rotateVector(Vector3(0f,0f,2f))
            val first = model.withMenu(body, notebook, writing,viewer)
            val both = first.withMenu(body, notebook.copy(libraryFor = WindowId("editor")), history,viewer)
            // Calculate the outer corners in body coordinates from the neutral front line.
            fun cosDeg(angle: Double) = cos(Math.toRadians(angle)).toFloat()
            fun sinDeg(angle: Double) = sin(Math.toRadians(angle)).toFloat()
            val a = half.x*cosDeg(30.0) + half.z*sinDeg(30.0) + NOTE_GAP_M
            val front = half.x*sinDeg(30.0) + half.z*cosDeg(30.0)
            val rightX = a*cosDeg(30.0) - front*sinDeg(30.0) + .32f*cosDeg(50.0)
            val rightZ = a*sinDeg(30.0) + front*cosDeg(30.0) + .32f*sinDeg(50.0)
            val leftX = -a*cosDeg(30.0) - front*sinDeg(30.0) - .16f*cosDeg(10.0)
            val leftZ = -a*sinDeg(30.0) + front*cosDeg(30.0) - .16f*sinDeg(10.0)
            for ((bounds, local) in listOf(
                first to Vector3((rightX-half.x)/2f, .08f, (rightZ-half.z)/2f),
                both to Vector3((rightX+minOf(leftX,-half.x))/2f, .08f, (rightZ+minOf(leftZ,-half.z))/2f))) {
                val group = WidgetGripFrame.from(bounds)
                val center = body.position + body.rotation.rotateVector(local * scale)
                assertPoint(center, group.centerOf(body))
                assertPoint(body.position, group.bodyFrom(body.copy(position = center)).position)
            }
            assertPoint(body.position, WidgetGripFrame.BODY.centerOf(body))
        }
    }

    @Test fun calendarAndClockShareTheBodyRelativeScaleWithoutChangingNominalPanelWidth() {
        for (kind in listOf(DeskWidgetKind.CALENDAR, DeskWidgetKind.CLOCK)) for (scale in listOf(.5f, 2f)) {
            val body = ShellPose(Vector3(.2f, .9f, -1f), EulerAngles(yaw = -80f).toQuat(), scale)
            val viewer = body.position+body.rotation.rotateVector(Vector3(0f,0f,2f))
            val group = WidgetGripFrame.from(model.withMenu(body, WidgetMenuTarget("menu", kind), writing,viewer))
            val factor = scale / kind.defaultScale
            val expected = body.position + body.rotation.rotateVector(
                Vector3((NOTE_GAP_M + .4f * cos(Math.toRadians(20.0)).toFloat()) * .5f, 0f, .2f * sin(Math.toRadians(20.0)).toFloat()) * factor)
            assertPoint(expected, group.centerOf(body))
        }
    }

    @Test fun nearAndFarGripsMoveAndFaceTheVisibleCenterKeepingTheBooksAuthoredTurn() {
        val body = ShellPose(Vector3(-.1f, .1f, -1.2f), notebook.kind.designTurn!!)
        val frame = WidgetGripFrame.from(model.withMenu(body, notebook, writing))
        val start = frame.centerOf(body)
        val hit = body.position + Vector3(-.04f, 0f, .01f)
        val aim = hit + Vector3(.35f, .06f, -.1f)
        for (distant in listOf(false, true)) {
            val drag = frame.beginDrag(body, hit, if (distant) eye else null)
            val target = if (distant) {
                val sample = ModelSpatialDepth.Sample(Vector3(0f, -.2f, -.3f), eye)
                val firstStep = drag.beginHandGesture(aim, sample, dt)!!
                drag.move(firstStep, eye, body.scale, dt, sample)
                aim.normalize() * hit.length()
            } else {
                drag.followPoint(aim, eye, body.scale, dt)
                aim
            }
            val expected = start + (target - hit) * .3f
            val front = Vector3(0f, 0f, 1f)
            val facing = EulerAngles(pitch = -20f, yaw = -50f).toQuat()
            val moved = frame.alignedBody(drag, body, notebook.kind.designTurn) { at -> assertPoint(expected, at); facing }
            assertPoint(expected, frame.centerOf(moved))
            val reference = uprightFacing(moved.position,eye,moved.rotation)
            val menu = notebook.menuPose(moved, half, writing.widthM, writing.heightM,reference)
            assertPoint(reference.times(EulerAngles(yaw = -20f).toQuat()).rotateVector(front), menu.rotation.rotateVector(front))
            assertPoint(hit + (target - hit) * .3f, drag.displayedGrab)
        }
    }

    @Test fun mouseWheelStopsAndReversesAtTheGroupDistanceWithTheBodyGrabOffCenter() {
        val body = ShellPose(Vector3(0f, 0f, -1f))
        val clock = PlacementModel.Widget(DeskWidgetKind.CLOCK, "clock")
        val frame = WidgetGripFrame.from(model.withMenu(body, WidgetMenuTarget(clock.widgetId, clock.kind), writing))
        val hit = body.position
        val group = frame.groupPose(body)
        val curve = ModelDistanceScale(body.position.length(), body.scale, clock.distanceProfile)
        val cursor = ModelGripCursor(hit, group.position, 0, ModelMousePlane(Vector3(.001f, 0f, 0f), Vector3(0f, .001f, 0f)),
            initialPose = group, scaleRange = clock.scaleRange(half * 2f), distanceScale = curve,
            bodyOffset = frame.bodyOffset) { _, _, _, _ -> }
        var time = 0L
        fun wheel(units: Float): ShellPose {
            cursor.offer(++time, eye, Quat(), null, null, units)
            cursor.flush()
            return frame.bodyFrom(cursor.advance(dt, finish = true))
        }
        repeat(80) { wheel(-4f) }
        val close = frame.bodyFrom(cursor.advance(dt, finish = true))
        assertEquals(ModelWindowLimits.MIN_DISTANCE_M, frame.centerOf(close).length(), .001f)
        val away = wheel(1f)
        assertTrue(frame.centerOf(away).length() > frame.centerOf(close).length())
        assertPoint(hit.normalize(), away.position.normalize())
        // The group leaves the stop immediately, but body scale is flat up to half a metre.
        assertTrue(away.position.length() < .5f)
        assertEquals(close.scale, away.scale, 0f)
        val farther = wheel(4f)
        assertTrue(farther.position.length() > .5f)
        assertTrue(farther.scale > away.scale)
        assertEquals(curve.factor(farther.position.length()), farther.scale, .0001f)
    }
}
