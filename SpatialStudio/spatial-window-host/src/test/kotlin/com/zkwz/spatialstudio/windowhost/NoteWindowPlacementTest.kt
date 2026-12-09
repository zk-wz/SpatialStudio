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

    @Test fun bookKeepsAuthoredThirtyDegreeTurnWhileRightPanelFoldsInward() {
        val book = DeskWidgetKind.NOTEBOOK.summonPose(eye, EulerAngles(yaw = 40f).toQuat())
        val angled = EulerAngles(yaw = 70f).toQuat()
        assertPoint(angled.rotateVector(Vector3(0f, 0f, 1f)), book.rotation.rotateVector(Vector3(0f, 0f, 1f)))
        val panel = WidgetMenuTarget("book", DeskWidgetKind.NOTEBOOK).menuPose(book, Vector3(.1f, .08f, .04f), .52f, .44f)
        assertPoint(EulerAngles(yaw = 20f).toQuat().rotateVector(Vector3(0f, 0f, 1f)),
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

    @Test fun widgetInitialSizesAndRelativeResizeLimitsShareTheTypeDefault() {
        val expected = mapOf(DeskWidgetKind.NOTEBOOK to 1f, DeskWidgetKind.CALENDAR to .75f,
            DeskWidgetKind.CLOCK to .70f, DeskWidgetKind.AUDIO_VISUALIZER to 1.80f)
        for ((kind, scale) in expected) {
            val pose = kind.summonPose(eye, EulerAngles(yaw = 37f).toQuat())
            val model = PlacementModel.Widget(kind, "new")
            val limits = model.scaleRange(Vector3(.2f,.1f,.05f))
            assertEquals(scale, pose.scale, .00001f)
            assertEquals(scale * .5f, limits.start, .00001f)
            assertEquals(scale * 2f, limits.endInclusive, .00001f)
        }
    }

    @Test fun explicitWidgetTurnsDoNotRotateOrTranslateBusinessPanels() {
        val modelCenter = Vector3(.01f,.06f,.02f)
        val half = Vector3(.12f,.09f,.04f)
        val neutral = ShellPose(eye, EulerAngles(yaw = 38f, pitch = 12f).toQuat(), .8f)
        val up = Vector3(0f,1f,0f)
        val front = Vector3(0f,0f,1f)
        for (kind in DeskWidgetKind.entries) for (contact in listOf(null, DeskPropKind.TABLE, DeskPropKind.BLACKBOARD)) {
            val target = WidgetMenuTarget("turn",kind)
            fun panel(body: ShellPose) = if (kind == DeskWidgetKind.AUDIO_VISUALIZER)
                audioDiscMenuPose(body,modelCenter,.48f,.244f)
                else target.menuPose(body,half,.48f,.44f,contact=contact)
            val original = panel(neutral)
            for (yaw in listOf(-15f, 15f, 127f, -250f)) {
                val turned = neutral.copy(rotation = widgetTurnedRotation(neutral.rotation,yaw))
                val actual = panel(widgetMenuReference(turned,yaw))
                assertPoint(original.position,actual.position)
                assertPoint(original.rotation.rotateVector(up),actual.rotation.rotateVector(up))
                assertPoint(original.rotation.rotateVector(front),actual.rotation.rotateVector(front))
                assertEquals(original.scale,actual.scale,.00001f)
            }
        }
    }

    @Test fun clockAndCalendarSpawnSquareToTheViewerAndFoldTheirRightPanelInward() {
        val front = Vector3(0f, 0f, 1f)
        val head = EulerAngles(yaw = 37f).toQuat()
        for (kind in listOf(DeskWidgetKind.CALENDAR, DeskWidgetKind.CLOCK)) {
            val pose = kind.summonPose(eye, head)
            assertPoint(head.rotateVector(front), pose.rotation.rotateVector(front))
            val turned = pose.copy(rotation = EulerAngles(yaw = -58f).toQuat())
            val panel = WidgetMenuTarget("clock-or-calendar", kind).menuPose(turned, Vector3(.12f, .09f, .04f), .48f, .44f)
            assertPoint(turned.rotation.times(EulerAngles(yaw = -20f).toQuat()).rotateVector(front), panel.rotation.rotateVector(front))
        }
    }

    @Test fun controlAndBusinessPanelsShareThePresentedBodyScaleAcrossDistances() {
        val size = Vector3(.24f,.18f,.08f)
        val half = size * .5f
        val models = DeskWidgetKind.entries.map { PlacementModel.Widget(it,"scale") } +
            DeskPropKind.entries.map { PlacementModel.Prop(it) }
        for (model in models) {
            val defaultScale = model.defaultScale(size)
            val initial = ShellPose(Vector3(0f,0f,-.94f), scale = defaultScale)
            val curve = ModelDistanceScale(.94f, defaultScale, ModelDistanceProfile.OBJECT)
            val nominalToolbar = model.toolbarScale(size, initial)
            fun panels(pose: ShellPose): List<ShellPose> = if (model is PlacementModel.Widget) {
                val target = WidgetMenuTarget("scale",model.kind)
                when (model.kind) {
                    DeskWidgetKind.NOTEBOOK -> listOf(
                        target.menuPose(pose,half,.52f,.44f),
                        target.copy(libraryFor = WindowId("writer")).menuPose(pose,half,.42f,.44f))
                    DeskWidgetKind.AUDIO_VISUALIZER -> listOf(audioDiscMenuPose(pose,Vector3.ZERO,.42f,.384f))
                    else -> listOf(target.menuPose(pose,half,.48f,.44f))
                }
            } else emptyList()
            val nominalPanels = panels(initial)
            for (distance in listOf(.5f, .94f, 1.75f, 5f, 9f, .94f)) {
                val pose = initial.copy(position = Vector3(0f,0f,-distance),
                    scale = curve.factor(distance).coerceIn(model.scaleRange(size)))
                val ratio = pose.scale / defaultScale
                assertEquals(ratio,model.toolbarScale(size,pose)/nominalToolbar,.00001f)
                for ((panel, nominal) in panels(pose).zip(nominalPanels)) {
                    assertEquals(ratio,panel.scale/nominal.scale,.00001f)
                }
                val movedWithoutResize = pose.copy(position = Vector3(.5f,1f,-distance-1f))
                assertEquals(model.toolbarScale(size,pose),model.toolbarScale(size,movedWithoutResize),0f)
            }
        }
    }

    @Test fun everyWidgetSummonsWithAWorldVerticalUpAxisEvenIfTheHeadIsTilted() {
        val head = EulerAngles(pitch=23f,yaw=37f,roll=17f).toQuat()
        val up = Vector3(0f,1f,0f)
        for (kind in DeskWidgetKind.entries) assertPoint(up,kind.summonPose(eye,head).rotation.rotateVector(up))
    }

    @Test fun audioCardUsesANormalSizedPanelAboveThePlatter() {
        val front = Vector3(0f, 0f, 1f)
        val modelCenter = Vector3(.012f, .06f, .02f)
        val platter = Vector3(0f, AudioDiscShape.restHeightM, 0f) - modelCenter
        val width = WindowContainerSpecs.AUDIO_PLAYER.widthDp * .001f
        val height = WindowContainerSpecs.AUDIO_PLAYER.heightDp * .001f
        for ((yaw, scale) in listOf(30f to .9f, -55f to 1.8f, 0f to 3.6f)) {
            val rotation = EulerAngles(yaw = yaw).toQuat()
            val body = ShellPose(eye, rotation, scale)
            val panel = audioDiscMenuPose(body, modelCenter, width, height)
            val center = body.compose(ShellPose(platter)).position
            val leftBottom = panel.position + panel.rotation.rotateVector(Vector3(-width*.5f,-height*.5f,0f)*panel.scale)
            val offset = rotation.conjugate().rotateVector(leftBottom-center)
            assertEquals(scale / DeskWidgetKind.AUDIO_VISUALIZER.defaultScale, panel.scale, .00001f)
            assertPoint(Vector3(AudioDiscShape.meterPickRadiusM*scale+NOTE_GAP_M*panel.scale,AUDIO_PANEL_BOTTOM_GAP_M*panel.scale,0f),offset)
            assertPoint(rotation.times(EulerAngles(yaw = -20f).toQuat()).rotateVector(front), panel.rotation.rotateVector(front))
        }
    }

    @Test fun libraryAndEditorFlankTheOpenBookWhenMovedTurnedAndScaled() {
        val half = Vector3(.10f, .08f, .04f)
        val writing = WidgetMenuTarget("book", DeskWidgetKind.NOTEBOOK)
        val history = writing.copy(libraryFor = WindowId("editor"))
        for (scale in listOf(.5f, 2f)) {
            val book = ShellPose(Vector3(1f, 2f, -3f), EulerAngles(40f, 60f, -15f).toQuat(), scale)
            val width = writing.menuSpec().widthDp * .001f
            val historyWidth = history.menuSpec().widthDp * .001f
            val height = writing.menuSpec().heightDp * .001f
            val panel = writing.menuPose(book, half, width, height)
            val library = history.menuPose(book, half, historyWidth, history.menuSpec().heightDp * .001f)
            val reference = book.rotation.times(EulerAngles(yaw = -30f).toQuat())
            val leftEdge = panel.position + panel.rotation.rotateVector(Vector3(-width * .5f * panel.scale, 0f, 0f))
            val rightEdge = library.position + library.rotation.rotateVector(Vector3(historyWidth * .5f * library.scale, 0f, 0f))
            val rightLocal = reference.conjugate().rotateVector(leftEdge - book.position)
            val leftLocal = reference.conjugate().rotateVector(rightEdge - book.position)
            val projectedWidth = half.x * kotlin.math.sqrt(.75f) + half.z * .5f
            val projectedFront = half.x * .5f + half.z * kotlin.math.sqrt(.75f)
            assertPoint(Vector3((projectedWidth + NOTE_GAP_M) * scale, half.y * scale, projectedFront * scale), rightLocal)
            assertPoint(Vector3(-(projectedWidth + NOTE_GAP_M) * scale, half.y * scale, projectedFront * scale), leftLocal)
            assertEquals(4f * half.y * scale, panel.scale * height, .00001f)
            assertEquals(panel.scale, library.scale, .00001f)
            val front = Vector3(0f, 0f, 1f)
            assertPoint(reference.times(EulerAngles(yaw = -20f).toQuat()).rotateVector(front), panel.rotation.rotateVector(front))
            assertPoint(reference.times(EulerAngles(yaw = 20f).toQuat()).rotateVector(front), library.rotation.rotateVector(front))
            val rightOut = reference.conjugate().rotateVector(panel.rotation.rotateVector(Vector3(width * panel.scale,0f,0f)))
            val leftOut = reference.conjugate().rotateVector(library.rotation.rotateVector(Vector3(-historyWidth * library.scale,0f,0f)))
            org.junit.Assert.assertTrue(rightOut.x > 0f && leftOut.x < 0f && rightOut.z > 0f && leftOut.z > 0f)

        }
    }
}
