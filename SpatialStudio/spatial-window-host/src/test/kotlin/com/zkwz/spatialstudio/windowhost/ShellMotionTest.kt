package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.GuestTrayItem
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.atan2

class ShellMotionTest {
    private fun pose(x: Float) = ShellPose(Vector3(x, 0f, 0f))
    @Test fun objectEntranceStartsOnItsFirstPresentedFrameAndFinishesAtNormalScale() {
        val motion = ShellObjectEntrance()
        motion.step(10_000_000L,false) // Asset preparation does not consume the entrance.
        assertEquals(1f,motion.scale,0f)
        motion.show(false)
        assertTrue(motion.running)
        assertEquals(ShellObjectEntrance.INITIAL_SCALE,motion.scale,0f)
        val firstFrame = 5_000_000_000L
        motion.step(firstFrame,false)
        assertEquals(ShellObjectEntrance.INITIAL_SCALE,motion.scale,1e-6f)
        var previous = motion.scale
        for (i in 1..4) {
            motion.step(firstFrame + ShellObjectEntrance.DURATION_NS*i/4,false)
            assertTrue(motion.scale > previous)
            assertTrue(motion.scale <= 1f)
            previous = motion.scale
        }
        assertEquals(1f,motion.scale,0f)
        assertFalse(motion.running)
        motion.show(false) // Returning from a temporarily hidden Stage is not another summon.
        assertFalse(motion.running)
        assertEquals(1f,motion.scale,0f)
    }

    @Test fun objectEntranceCanCompleteForImmediateInteractionOrReducedMotion() {
        val immediate = ShellObjectEntrance()
        immediate.show(false)
        immediate.finish()
        assertEquals(1f,immediate.scale,0f)
        assertFalse(immediate.running)
        val reduced = ShellObjectEntrance()
        reduced.show(true)
        assertEquals(1f,reduced.scale,0f)
        assertFalse(reduced.running)
        reduced.show(false)
        assertFalse(reduced.running)
        val changing = ShellObjectEntrance()
        changing.show(false)
        changing.step(50L,true)
        assertEquals(1f,changing.scale,0f)
        assertFalse(changing.running)
    }

    @Test fun contactTransitionInterpolatesPositionRotationAndScaleAndEndsExactly() {
        val start = ShellPose(Vector3(0f,1f,-1f), scale=.5f)
        val goal = ShellPose(Vector3(2f,0f,-3f), Quat(Vector3(0f,1f,0f),1f), 1.5f)
        val motion = ShellSnapMotion()
        motion.begin(start,goal,0L)
        val initial = motion.sample(goal,0L,false)
        assertEquals(0f,(initial.position-start.position).length(),.0001f)
        assertEquals(start.scale,initial.scale,.0001f)
        val middle = motion.sample(goal,50_000_000L,false)
        assertTrue(middle.position.x in 0f..2f)
        assertTrue(middle.position.x>0f && middle.position.x<2f)
        assertTrue(middle.scale>.5f && middle.scale<1.5f)
        assertTrue(middle.rotation.y>0f && middle.rotation.y<goal.rotation.y)
        assertEquals(goal,motion.sample(goal,ShellSnapMotion.DURATION_NS,false))
        assertFalse(motion.running)
    }

    @Test fun contactTransitionTracksAMovingTargetWithoutRestartingAndCanBeInterrupted() {
        val motion = ShellSnapMotion()
        motion.begin(pose(0f),pose(2f),0L)
        val now = 60_000_000L
        val before = motion.sample(pose(2f),now,false)
        val moved = motion.sample(pose(5f),now,false)
        assertEquals(before.position.x+3f,moved.position.x,.0001f)
        motion.begin(moved,pose(-2f),now)
        assertEquals(moved.position.x,motion.sample(pose(-2f),now,false).position.x,.0001f)
        assertEquals(pose(-2f),motion.sample(pose(-2f),now,true))
        assertFalse(motion.running)
    }

    @Test fun canopyOrbitRotatesPositionAndFacingAroundTheEnvironmentAxis() {
        val center = Vector3(3f,1.6f,2f)
        val orbit = ShellCanopyOrbit(center,Vector3(0f,1f,0f),kotlin.math.PI.toFloat())
        val base = ShellPose(center+Vector3(0f,.5f,-9f),Quat(),2f)
        val halfway = orbit.pose(base,.5f)
        assertEquals(center.x-9f,halfway.position.x,.0001f)
        assertEquals(base.position.y,halfway.position.y,.0001f)
        assertEquals(center.z,halfway.position.z,.0001f)
        val normal = halfway.rotation.rotateVector(Vector3(0f,0f,1f))
        assertEquals(1f,normal.x,.0001f)
        assertEquals(0f,normal.z,.0001f)
        assertEquals(base.scale,halfway.scale,0f)
        assertEquals(1f,orbit.visibility(.5f),0f)
        assertEquals(0f,orbit.visibility(1f),0f)
        assertEquals(0f,orbit.visibility(2f),0f)
        assertEquals(base,orbit.pose(base,0f))
    }

    @Test fun canopyPagesShareOneCircularCoordinateAndRetargetFromTheActualPose() {
        val scheduler = ShellFrameScheduler()
        val orbit = ShellCanopyOrbit(Vector3.ZERO,Vector3(0f,1f,0f),kotlin.math.PI.toFloat())
        val a = ShellTargetId.Window(WindowId("canopy-a"))
        val b = ShellTargetId.Window(WindowId("canopy-b"))
        val aBase = ShellPose(Vector3(0f,.2f,-9f))
        val bBase = ShellPose(Vector3(1f,.8f,-8f))
        val alpha = mutableMapOf<ShellTargetId,Float>()
        scheduler.bind(a,aBase) {_,_,_,value -> alpha[a]=value}
        scheduler.bind(b,orbit.pose(bBase,-1f)) {_,_,_,value -> alpha[b]=value}
        scheduler.setAlpha(b,0f)
        scheduler.tick(0L)
        val targets = listOf(ShellCanopyOrbitTarget(a,ShellCanopyWorkspace.FIRST,aBase),
            ShellCanopyOrbitTarget(b,ShellCanopyWorkspace.SECOND,bBase))
        scheduler.submitCanopyOrbit(orbit,ShellCanopyWorkspace.FIRST,ShellCanopyWorkspace.SECOND,targets)
        scheduler.tick(100_000_000)
        val page = scheduler.canopyPagePosition(orbit,ShellCanopyWorkspace.SECOND)
        assertTrue(page in 0f..1f)
        val aNow = scheduler.presented(a)!!
        val bNow = scheduler.presented(b)!!
        fun assertPosition(expected: ShellPose,actual: ShellPose) {
            assertEquals(expected.position.x,actual.position.x,.0001f)
            assertEquals(expected.position.y,actual.position.y,.0001f)
            assertEquals(expected.position.z,actual.position.z,.0001f)
        }
        assertPosition(orbit.pose(aBase,page),aNow)
        assertPosition(orbit.pose(bBase,page-1f),bNow)
        assertTrue(aNow.position.x<0f)
        assertEquals(9f,kotlin.math.hypot(aNow.position.x,aNow.position.z),.0001f)
        scheduler.submitCanopyOrbit(orbit,ShellCanopyWorkspace.SECOND,ShellCanopyWorkspace.FIRST,targets)
        assertTrue(scheduler.windowMotionActive)
        assertEquals(aNow,scheduler.presented(a))
        assertEquals(bNow,scheduler.presented(b))
        scheduler.tick(2_000_000_000)
        assertPosition(aBase,scheduler.presented(a)!!)
        assertPosition(orbit.pose(bBase,-1f),scheduler.presented(b)!!)
        assertEquals(1f,alpha[a]!!,0f)
        assertEquals(0f,alpha[b]!!,0f)
        assertFalse(scheduler.canopyMoving)
        assertFalse(scheduler.windowMotionActive)
        scheduler.close()
    }

    @Test fun emptyCanopyPagesAdvanceAndReverseWithoutWindowTargets() {
        val scheduler=ShellFrameScheduler()
        val orbit=ShellCanopyOrbit(Vector3.ZERO,Vector3(0f,1f,0f),kotlin.math.PI.toFloat())
        val base=ShellPose(Vector3(0f,0f,-9f))
        scheduler.tick(0)
        scheduler.submitCanopyOrbit(orbit,ShellCanopyWorkspace.FIRST,ShellCanopyWorkspace.SECOND,emptyList())
        assertTrue(scheduler.canopyMoving)
        assertFalse("empty-page controls are not moving windows",scheduler.windowMotionActive)
        assertEquals(base,scheduler.canopyPagePresentation(ShellCanopyWorkspace.FIRST,base)?.first)
        assertEquals(0f,scheduler.canopyPagePresentation(ShellCanopyWorkspace.SECOND,base)!!.second,0f)
        scheduler.tick(100_000_000)
        val progress=scheduler.canopyPagePosition(orbit,ShellCanopyWorkspace.FIRST)
        assertTrue(progress>0f && progress<1f)
        val outgoing=scheduler.canopyPagePresentation(ShellCanopyWorkspace.FIRST,base)
        val incoming=scheduler.canopyPagePresentation(ShellCanopyWorkspace.SECOND,base)
        assertEquals(orbit.pose(base,progress),outgoing?.first)
        assertEquals(orbit.pose(base,progress-1f),incoming?.first)
        scheduler.submitCanopyOrbit(orbit,ShellCanopyWorkspace.SECOND,ShellCanopyWorkspace.FIRST,emptyList())
        assertEquals(outgoing,scheduler.canopyPagePresentation(ShellCanopyWorkspace.FIRST,base))
        assertEquals(incoming,scheduler.canopyPagePresentation(ShellCanopyWorkspace.SECOND,base))
        scheduler.tick(3_000_000_000)
        assertFalse(scheduler.canopyMoving)
        assertNull(scheduler.canopyPagePresentation(ShellCanopyWorkspace.FIRST,base))
        scheduler.close()
    }

    @Test fun canopyOrbitUsesExistingLeaseAndReduceMotionContract() {
        val scheduler = ShellFrameScheduler()
        val orbit = ShellCanopyOrbit(Vector3.ZERO,Vector3(0f,1f,0f),kotlin.math.PI.toFloat())
        val a = ShellTargetId.Window(WindowId("canopy-a"))
        val b = ShellTargetId.Window(WindowId("canopy-b"))
        val base = ShellPose(Vector3(0f,0f,-9f))
        scheduler.bind(a,base) {_,_,_,_->}
        scheduler.bind(b,orbit.pose(base,-1f)) {_,_,_,_->}
        scheduler.tick(0)
        scheduler.submitCanopyOrbit(orbit,ShellCanopyWorkspace.FIRST,ShellCanopyWorkspace.SECOND,listOf(
            ShellCanopyOrbitTarget(a,ShellCanopyWorkspace.FIRST,base),
            ShellCanopyOrbitTarget(b,ShellCanopyWorkspace.SECOND,base)))
        scheduler.tick(100_000_000)
        val captured = scheduler.presented(b)!!
        val lease = scheduler.acquire(b,ShellPoseDriver.DIRECT)!!
        assertTrue(lease.valid)
        assertTrue("the outgoing window still owns an orbit lease",scheduler.windowMotionActive)
        scheduler.configureMotion(true)
        scheduler.tick(110_000_000)
        assertEquals(captured,scheduler.presented(b))
        assertEquals(orbit.pose(base,1f),scheduler.presented(a))
        assertFalse(scheduler.canopyMoving)
        assertFalse(scheduler.windowMotionActive)
        assertTrue(lease.valid)
        lease.close()
        scheduler.close()
    }

    @Test fun redirectionPreservesValueAndVelocityInsteadOfJumpingOrReversingInstantly() {
        val motion = ShellMotion(pose(0f))
        motion.target(pose(2f), 0)
        motion.tick(100_000_000)
        val before = motion.presented
        val velocity = motion.linearVelocity
        motion.target(pose(-2f), 100_000_000)
        assertEquals(before, motion.presented)
        assertEquals(velocity.x, motion.linearVelocity.x, .0001f)
        motion.tick(100_010_000)
        assertTrue(motion.presented.position.x > before.position.x)
        motion.tick(3_000_000_000)
        assertEquals(-2f, motion.presented.position.x, .0001f)
        assertFalse(motion.running)
    }
    @Test fun frameStepChangesDoNotChangeTheTrajectory() {
        val sparse = ShellMotion(pose(0f)); val dense = ShellMotion(pose(0f))
        val target = ShellPose(Vector3(2f, 1f, -1f), Quat(Vector3(0f, 1f, 0f), 1.1f), .7f)
        sparse.target(target, 0); dense.target(target, 0)
        for (i in 1..37) dense.tick(i * 10_000_000L)
        sparse.tick(370_000_000)
        assertEquals(sparse.presented, dense.presented)
        val q = dense.presented.rotation
        assertEquals(1f, q.x*q.x + q.y*q.y + q.z*q.z + q.w*q.w, .00001f)
    }
    @Test fun pauseFreezesClockAndResumeDoesNotSwallowPauseDuration() {
        val motion = ShellMotion(pose(0f)); val control = ShellMotion(pose(0f))
        motion.target(pose(1f), 0); control.target(pose(1f), 0)
        motion.pause(100_000_000)
        val frozen = motion.presented
        assertFalse(motion.tick(9_000_000_000))
        assertEquals(frozen, motion.presented)
        motion.resume(9_000_000_000)
        motion.tick(9_050_000_000); control.tick(150_000_000)
        assertEquals(control.presented, motion.presented)
    }
    @Test fun sameTargetDoesNotRestartAndInterruptionCannotRestoreOldGoal() {
        val motion = ShellMotion(pose(0f))
        motion.target(pose(1f), 0)
        motion.tick(100_000_000)
        motion.target(pose(1f), 100_000_000)
        motion.tick(3_000_000_000)
        assertEquals(1f, motion.presented.position.x, .00001f)
        motion.target(pose(2f), 3_000_000_000)
        motion.tick(3_100_000_000)
        val actual = motion.interrupt()
        assertFalse(motion.tick(9_000_000_000))
        assertEquals(actual, motion.presented)
    }
    @Test fun reducedMotionChangesPresentationButDoesNotRetainAnOldTrack() {
        val motion = ShellMotion(pose(0f))
        motion.target(pose(1f), 0)
        motion.tick(100_000_000)
        motion.target(pose(2f), 100_000_000, reduced = true)
        assertEquals(pose(2f), motion.presented)
        assertFalse(motion.tick(9_000_000_000))
    }

    @Test fun reducedScalarReachesTheSameGoalImmediatelyInsteadOfFinishingTheOldTrack() {
        val alpha = ShellScalarMotion(1f)
        alpha.target(0f, 0)
        alpha.tick(40_000_000)
        assertTrue(alpha.running)
        assertTrue(alpha.value > 0f && alpha.value < 1f)
        alpha.target(0f, 40_000_000, reduced = true)
        assertEquals(0f, alpha.value, 0f)
        assertFalse(alpha.running)
        alpha.tick(9_000_000_000)
        assertEquals(0f, alpha.value, 0f)
    }

    @Test fun navigationCanReturnToTheCollapsedEndpointAndReopenWithoutRasterCallbacks() {
        val navigation = ShellNavigationBar()
        for (start in listOf(1L, 3_000_000_001L)) {
            navigation.open(pointer = true)
            navigation.tickOrb(start, true, null, false, null)
            navigation.tickOrb(start + 1_000_000_000L, true, null, false, null)
            assertEquals(1f, navigation.revealProgress, 0f)
            assertTrue(navigation.controlsReady)

            navigation.collapse()
            navigation.tickOrb(start + 1_100_000_000L, true, null, false, null)
            navigation.tickOrb(start + 2_100_000_000L, true, null, false, null)
            assertEquals(0f, navigation.revealProgress, 0f)
            assertFalse(navigation.controlsReady)
        }
    }

    @Test fun navigationKeepsMousePresenceAcrossOrbCardGapAndDropsItOutside() {
        val navigation = ShellNavigationBar()
        navigation.open(pointer = true)
        navigation.setFootprints(listOf(listOf(
            Offset(210f, 150f), Offset(210f, 240f), Offset(290f, 240f), Offset(290f, 150f),
        )))

        navigation.observeMouse(overOrb = false, Offset(252f, 280f))
        assertTrue(navigation.mouseInside)
        navigation.observeMouse(overOrb = false, Offset(252f, 165f))
        assertTrue(navigation.mouseInside)
        navigation.observeMouse(overOrb = false, Offset(740f, 280f))
        assertFalse(navigation.mouseInside)
        assertTrue(navigation.pointerCloseArmed)
    }

    @Test fun navigationDropsPreviewBeforeLeavingTheWholeGroup() {
        val navigation = ShellNavigationBar()
        val card = NavigationCardKey.Window(WindowId("preview"))
        val onCard = Offset(255f, 239.9f)
        navigation.open(pointer = true)
        navigation.setFootprints(listOf(listOf(
            Offset(210f, 150f), Offset(210f, 240f), Offset(290f, 240f), Offset(290f, 150f),
        )))
        navigation.tickOrb(1L, true, null, false, null)
        navigation.tickOrb(1_000_000_001L, true, null, false, null)
        val pose = NavigationCardPose(onCard - Offset(0f, NavigationCardGeometry.CardHeight / 2f), 0f, 0f)
        val eye = Vector3(0f, .35f, 1.6f)
        val on = NavigationMouseAim(eye, onCard - Offset(0f, .1f))
        val off = NavigationMouseAim(eye, onCard + Offset(0f, .1f))
        navigation.readyCards = setOf(card)
        navigation.presentedCardFaces = listOf(NavigationCardFace(card, pose, 1f, entering = false, previewSettled = false))
        navigation.observeMouse(overOrb = false, on.point, card = navigation.cardAt(on)?.id, aim = on)
        assertEquals(card, navigation.hoveredCard)
        navigation.observeMouse(overOrb = false, off.point, card = navigation.cardAt(off)?.id, aim = off)

        assertNull(navigation.hoveredCard)
        assertTrue(navigation.mouseInside)
        navigation.observeMouse(overOrb = false, Offset(740f, 280f))
        assertFalse(navigation.mouseInside)
        assertTrue(navigation.pointerCloseArmed)
        navigation.observeMouse(overOrb = false, Offset(255f, 280f))
        assertTrue(navigation.mouseInside)
    }

    @Test fun navigationUsesPresentedDepthAndKeepsAStationaryCursorDuringLift() {
        val navigation = ShellNavigationBar()
        val back = NavigationCardKey.Window(WindowId("back"))
        val front = NavigationCardKey.Background(GuestTrayItem("session:4", 31, "Editor", "editor", true, true))
        val eye = Vector3(0f, .35f, 1.6f)
        val aim = NavigationMouseAim(eye, Offset(252f, 160f))
        val face = NavigationCardFace(back, NavigationCardPose(aim.point, 0f, 0f), 1f,
            entering = false, previewSettled = false)
        val raised = face.copy(id = front, pose = face.pose.copy(depth = .12f))
        navigation.open(pointer = true)
        navigation.tickOrb(1L, true, null, false, null)
        navigation.tickOrb(1_000_000_001L, true, null, false, null)
        navigation.readyCards = setOf(back, front)
        navigation.cardFaces = listOf(face.copy(pose = face.pose.copy(center = Offset.Zero)))
        navigation.presentedCardFaces = listOf(face, raised)

        navigation.observeMouse(false, aim.point, navigation.cardAt(aim)?.id, aim)
        assertEquals(front, navigation.hoveredCard)
        assertTrue(navigation.mousePreviewInFlight)

        navigation.presentedCardFaces = listOf(face, raised.copy(previewSettled = true))
        assertFalse(navigation.mousePreviewInFlight)
        navigation.leaveMouseWindow()
        assertNull(navigation.hoveredCard)
        assertNull(navigation.previewAim)
        assertFalse(navigation.mouseInside)
        assertTrue(navigation.pointerCloseArmed)
    }

    @Test fun navigationBoundaryCanKeepAStationaryCursorWithoutASpatialPoint() {
        val cursor = NavigationCursorPosition(Offset(510f, 290f), Offset(250f, 145f))
        assertTrue(cursor.sameBoundary(cursor.screen, null, relativeMove = false))
        assertTrue(cursor.sameBoundary(cursor.screen, cursor.aim + Offset(0f, -.25f), relativeMove = false))
        assertTrue(cursor.sameBoundary(cursor.screen + Offset(1f, 0f), cursor.aim, relativeMove = false))
        assertFalse(cursor.sameBoundary(cursor.screen, cursor.aim, relativeMove = true))
        assertFalse(cursor.sameBoundary(cursor.screen + Offset(0f, -1f), cursor.aim + Offset(0f, -.25f), relativeMove = false))
    }

    @Test fun navigationAimIsStableWhenOnlyTheColliderDepthChanges() {
        val eye = Vector3(.04f, .31f, 1.47f)
        val point = NavigationCardGeometry.local(Offset(256f, 240f))
        val direction = point - eye
        val near = checkNotNull(NavigationCardGeometry.mouseAim(eye, eye + direction * .8f))
        val far = checkNotNull(NavigationCardGeometry.mouseAim(eye, eye + direction * 1.1f))
        assertEquals(256f, near.point.x, .001f)
        assertEquals(240f, near.point.y, .001f)
        assertEquals(near.point.x, far.point.x, .001f)
        assertEquals(near.point.y, far.point.y, .001f)
    }

    @Test fun navigationCardHoverUsesItsRoundedSurface() {
        val size = IntSize(148, 204)
        assertTrue(NavigationCardGeometry.containsSurface(Offset(20f, 14f), size))
        assertFalse(NavigationCardGeometry.containsSurface(Offset(1f, 1f), size))
        assertFalse(NavigationCardGeometry.containsSurface(Offset(149f, 100f), size))
    }

    @Test fun navigationGlassCardsAreOnlyCutByLaterDrawnOverlappingFaces() {
        val eye = Vector3(0f, .35f, 1.6f)
        val back = NavigationOcclusionFace("back", NavigationCardPose(Offset(252f, 220f), 0f, 0f))
        val front = NavigationOcclusionFace("front", NavigationCardPose(Offset(272f, 220f), 0f, 0f, .12f))
        val distant = NavigationOcclusionFace("distant", NavigationCardPose(Offset(550f, 220f), 0f, 0f))
        val masks = navigationCardOcclusions(listOf(back, front, distant), listOf(eye))
        assertEquals(1, masks.getValue(back.key).size)
        assertFalse(masks.containsKey(front.key))
        assertFalse(masks.containsKey(distant.key))
        assertTrue(navigationCardOcclusions(listOf(back), listOf(eye)).isEmpty())
    }

    @Test fun navigationGlassMaskCoversTheConservativeEyeRange() {
        val eye = Vector3(0f, .35f, 1.6f)
        val back = NavigationOcclusionFace("back", NavigationCardPose(Offset(252f, 220f), 0f, 0f))
        val front = NavigationOcclusionFace("front", NavigationCardPose(Offset(272f, 220f), 0f, 0f, .12f))
        val faces = listOf(back, front)
        val middle = navigationCardOcclusions(faces, listOf(eye)).getValue(back.key).single()
        val binocular = navigationCardOcclusions(faces, listOf(eye - Vector3(.04f, 0f, 0f),
            eye, eye + Vector3(.04f, 0f, 0f))).getValue(back.key).single()
        assertTrue(binocular.minOf { it.x } <= middle.minOf { it.x })
        assertTrue(binocular.maxOf { it.x } >= middle.maxOf { it.x })
    }

    @Test fun navigationStartsWithAppsAndRemembersTheLastSelectedPage() {
        val nav = ShellNavigationBar()
        assertEquals(listOf(NavigationShortcutPage.APPS, NavigationShortcutPage.WIDGETS), NavigationShortcutPage.entries.toList())
        nav.open(pointer = false)
        assertEquals(NavigationShortcutPage.APPS, nav.shortcutPage)
        nav.shortcutPage = NavigationShortcutPage.WIDGETS
        nav.collapse()
        nav.open(pointer = true)
        assertEquals(NavigationShortcutPage.WIDGETS, nav.shortcutPage)
        nav.shortcutPage = NavigationShortcutPage.APPS
        nav.collapse()
        nav.open(pointer = false)
        assertEquals(NavigationShortcutPage.APPS, nav.shortcutPage)
    }

    @Test fun navigationOrbUsesPrePullMotionAndOnlyReducedMotionPausesWithoutCatchup() {
        val flow = ShellOrbFlow()
        val hover = ShellOrbFlow()
        val grabbed = ShellOrbFlow()
        val start = 1_000_000_000L
        flow.step(start, 0f, false)
        hover.step(start, 1f, false)
        grabbed.step(start, 0f, false, flowHover = .8f)
        for (i in 1..50) {
            flow.step(start + i * 20_000_000L, 0f, false)
            hover.step(start + i * 20_000_000L, 1f, false)
            grabbed.step(start + i * 20_000_000L, 0f, false, flowHover = .8f)
        }
        fun checkRotation(value: ShellOrbFlow, phase: Double) {
            val yaw = kotlin.math.sin(phase + .8).toFloat()
            val roll = kotlin.math.sin(phase - .6).toFloat()
            assertEquals(44f * yaw, value.front.yaw, .001f)
            assertEquals(18f * roll, value.front.roll, .001f)
            assertEquals(-48f * yaw, value.rear.yaw, .001f)
            assertEquals(27f * roll, value.rear.roll, .001f)
        }
        val phase = 2 * kotlin.math.PI / 3.375
        checkRotation(flow, phase)
        checkRotation(hover, phase * 1.85)
        checkRotation(grabbed, phase * 1.68)
        assertEquals(flow.breath, grabbed.breath, .001f)
        assertEquals(kotlin.math.sin(2 * kotlin.math.PI / 9).toFloat(), flow.breath, .001f)
        val front = flow.front
        val rear = flow.rear
        assertFalse(flow.step(start + 8_000_000_000L, 0f, true))
        assertEquals(front, flow.front)
        assertEquals(rear, flow.rear)
        assertTrue(flow.step(start + 8_020_000_000L, 0f, false))
        checkRotation(flow, phase * 1.02)
    }

    @Test fun navigationOrbRibbonCenterlineMatchesPrePullUvCurve() {
        for (front in listOf(true, false)) {
            val centerU = if (front) .25 else .76
            val extent = if (front) .40 else .34
            val centerV = if (front) .49 else .55
            val rise = if (front) .25 else -.22
            for (t in listOf(-1f, -.5f, 0f, .5f, 1f)) {
                val q = 2 * kotlin.math.PI * extent * t
                val v = centerV + rise * kotlin.math.sin(q) - .064 * kotlin.math.cos(2 * q)
                val sample = shellOrbPath(front, t)
                assertEquals((2 * kotlin.math.PI * centerU + q).toFloat(), sample.azimuth, .0001f)
                assertEquals((kotlin.math.PI * (.5 - v)).toFloat(), sample.latitude, .0001f)
            }
        }
    }

    @Test fun navigationOrbSecondClickCollapsesEvenWhenPinnedOrShowingOperations() {
        val nav = ShellNavigationBar()
        nav.toggle(pointer = true)
        assertTrue(nav.expanded)
        nav.toggleAlwaysVisible()
        nav.openOperation(NavigationOperationPage.SPACE_MANAGEMENT)
        nav.toggle(pointer = true)
        assertFalse(nav.expanded)
        assertFalse(nav.operationOpen)
        assertTrue(nav.alwaysVisible)
        nav.toggle(pointer = false)
        assertTrue(nav.expanded)
        nav.toggle(pointer = false)
        assertFalse(nav.expanded)
    }

    @Test fun navigationQuickActionsFollowCatalogueOrderRegardlessOfSelectionHistory() {
        val nav=ShellNavigationBar()
        val chosen=listOf(NavigationQuickAction.EXIT_WORKSPACE,NavigationQuickAction.DRAG_SCROLL,NavigationQuickAction.KEEP_OPEN,NavigationQuickAction.SPACE_MANAGEMENT)
        nav.updateQuickActions(chosen)
        val expected=listOf(NavigationQuickAction.SPACE_MANAGEMENT,NavigationQuickAction.KEEP_OPEN,NavigationQuickAction.DRAG_SCROLL,NavigationQuickAction.EXIT_WORKSPACE)
        assertEquals(expected,nav.quickActions)
        assertEquals(expected,NavigationUtilityLayout.items(chosen).filterIsInstance<NavigationUtilityItem.Quick>().map {it.action})
        nav.updateQuickActions(chosen-NavigationQuickAction.SPACE_MANAGEMENT)
        nav.updateQuickActions(nav.quickActions+NavigationQuickAction.SPACE_MANAGEMENT)
        assertEquals(expected,nav.quickActions)
    }

    @Test fun navigationUtilityRailKeepsSelectablePinAndAddInOneColumn() {
        val rail = NavigationUtilityLayout
        val nav = ShellNavigationBar()
        assertEquals(NavigationQuickAction.defaultPinned, nav.quickActions)
        val items = rail.items(nav.quickActions)
        assertEquals(8, items.size)
        assertEquals(R.string.full_navigation_apps, items[0].labelRes)
        assertEquals(R.string.full_navigation_library, items[1].labelRes)
        assertEquals(R.string.full_navigation_settings, items[2].labelRes)
        assertEquals(R.string.full_navigation_guide, items[3].labelRes)
        assertEquals(NavigationUtilityItem.Quick(NavigationQuickAction.SPACE_MANAGEMENT), items[4])
        assertEquals(NavigationUtilityItem.Quick(NavigationQuickAction.INPUT_SETTINGS), items[5])
        assertEquals(NavigationUtilityItem.Quick(NavigationQuickAction.EXIT_WORKSPACE), items[6])
        val defaultSlots = rail.slots(nav.quickActions.size)
        assertEquals(defaultSlots[1].top-defaultSlots[0].bottom, defaultSlots[2].top-defaultSlots[1].bottom, .0001f)
        assertEquals(defaultSlots[5].top-defaultSlots[4].bottom, defaultSlots[6].top-defaultSlots[5].bottom, .0001f)
        assertEquals(defaultSlots[6].top-defaultSlots[5].bottom, defaultSlots[7].top-defaultSlots[6].bottom, .0001f)
        assertEquals(1, rail.dividers(nav.quickActions.size).size)
        assertEquals(NavigationUtilityItem.Add, items[7])
        assertEquals(NavigationQuickAction.EXIT_WORKSPACE, NavigationQuickAction.entries.last())
        assertEquals(listOf(NavigationUtilityItem.Add), rail.items(emptyList()).drop(4))
        assertEquals(items[6], rail.items(NavigationQuickAction.entries.reversed()).dropLast(1).last())
        for (count in 0..NavigationQuickAction.entries.size) {
            val slots = rail.slots(count)
            assertEquals(count + 5, slots.size)
            assertEquals(ShellNavigationBar.ShortcutBounds.bottom, rail.bounds(count).bottom, .0001f)
            assertTrue(rail.bodyHeight(count) <= rail.Height)
            slots.forEachIndexed { i, slot -> assertEquals(i, rail.slotAt(slot.center, slots)) }
            val divider = rail.dividers(count).single()
            assertEquals((slots[3].bottom+slots[4].top)/2f, divider, .0001f)
            assertNull(rail.slotAt(Offset(rail.Width/2f, divider), slots))
            for (index in 4 until slots.lastIndex) {
                assertEquals(slots[1].top-slots[0].bottom, slots[index+1].top-slots[index].bottom, .0001f)
            }
        }
        nav.observeUtilityHover(1)
        val tooltipY = rail.globalY(rail.slots(nav.quickActions.size)[1].center.y)
        assertEquals(NavigationCardGeometry.local(Offset(rail.Left, tooltipY)).y, nav.utilityTooltipPosition.y, .0001f)
        assertTrue(nav.utilityTooltipPosition.x < nav.utilityGlassPosition.x)
        assertEquals(-.025f, nav.utilityGlassPosition.z, .0001f)
        nav.invokeQuickAction(NavigationQuickAction.KEEP_OPEN) { fail("Pin must not toggle gaze") }
        assertTrue(nav.alwaysVisible)
        assertFalse(nav.operationOpen)
        var gaze = true
        nav.invokeQuickAction(NavigationQuickAction.GAZE_CURSOR) { gaze = !gaze }
        assertFalse(gaze)
        assertTrue(nav.alwaysVisible)
        assertFalse(nav.operationOpen)
        nav.invokeQuickAction(NavigationQuickAction.GAZE_CURSOR) { gaze = !gaze }
        assertTrue(gaze)
        assertFalse(nav.operationOpen)
        assertEquals(setOf("space-management", "input-settings", "keep-open", "gaze-cursor", "drag-scroll", "exit-workspace"),
            NavigationQuickAction.entries.map { it.wireValue }.toSet())
        nav.observeUtilityHover(6)
        assertEquals(R.string.full_navigation_return_shared, nav.tooltipLabel)
        nav.invokeQuickAction(NavigationQuickAction.EXIT_WORKSPACE) { fail("Exit must not toggle gaze") }
        assertTrue(nav.operationOpen)
        assertEquals(NavigationOperationPage.EXIT_WORKSPACE, nav.operationPage)
        nav.closeOperation()
        nav.updateQuickActions(emptyList())
        assertTrue(nav.alwaysVisible)
        assertEquals(5, nav.utilityRailHitPolygons.size)
        nav.observeUtilityHover(4)
        assertEquals(R.string.full_navigation_quick_add, nav.tooltipLabel)
        nav.open(pointer = false)
        nav.tickOrb(0L, true, null, true, null)
        nav.tickOrb(1_000_000_000L, true, null, true, null)
        assertTrue(nav.navigationInputEnabled(ShellNavigationBar.UTILITY_RAIL_KEY))
        nav.openOperation(NavigationOperationPage.CUSTOMIZE)
        assertFalse(nav.navigationInputEnabled(ShellNavigationBar.UTILITY_RAIL_KEY))
        nav.tickOrb(1_100_000_000L, true, null, true, null)
        assertTrue(nav.operationInputEnabled)
        assertEquals(ShellNavigationBar.OperationSettingsHeight, nav.operationHeight)
    }

    @Test fun navigationFreshOperationsStartWithTheirRequestedRootHeight() {
        val nav = ShellNavigationBar()
        assertEquals(NavigationOperationPage.SPACE_MANAGEMENT, nav.operationPage)
        assertEquals(ShellNavigationBar.OperationHomeHeight, nav.operationHeight)
        val pages = listOf(
            NavigationOperationPage.CUSTOMIZE to ShellNavigationBar.OperationSettingsHeight,
            NavigationOperationPage.SPACE_MANAGEMENT to ShellNavigationBar.OperationHomeHeight,
            NavigationOperationPage.EXIT_WORKSPACE to ShellNavigationBar.OperationHeight,
            NavigationOperationPage.INPUT_SETTINGS to ShellNavigationBar.OperationSettingsHeight,
            NavigationOperationPage.CUSTOMIZE to ShellNavigationBar.OperationSettingsHeight,
        )
        for ((page, height) in pages) {
            nav.openOperation(page)
            assertEquals(page, nav.operationPage)
            assertEquals(height, nav.operationHeight)
            assertEquals(height, page.rootHeight)
            nav.closeOperation()
        }
    }

    @Test fun navigationSpaceMenuMovesTheBackgroundAndOwnsOnlyItsVisibleFace() {
        val nav = ShellNavigationBar()
        nav.open(pointer = false)
        nav.tickOrb(0L, true, null, true, null)
        nav.tickOrb(1_000_000_000L, true, null, true, null)
        assertTrue(nav.backgroundInputEnabled)
        val normal = nav.utilityPosition
        nav.openOperation(NavigationOperationPage.SPACE_MANAGEMENT)
        assertFalse(nav.navigationInputEnabled(ShellNavigationBar.KEY))
        assertFalse(nav.navigationInputEnabled(ShellNavigationBar.SHORTCUTS_KEY))
        nav.tickOrb(1_100_000_000L, true, null, true, null)
        assertTrue(nav.operationInputEnabled)
        assertTrue(nav.utilityPosition.z < normal.z)
        assertTrue(nav.utilityPosition.y < normal.y)
        assertTrue(nav.operationPosition.z > normal.z)
        assertTrue(nav.backgroundAlpha in 0f..1f)
        val home = nav.operationHitPolygons.single()
        val half = ShellNavigationBar.OperationHomeHeight.value / (2f*ShellNavigationBar.OperationHeight.value)
        assertTrue(home.all { it.y in (.5f-half-.001f)..(.5f+half+.001f) })
        nav.presentOperationHeight(270.dp)
        val halfway = nav.operationHitPolygons.single().minOf { it.y }
        assertTrue(halfway < home.minOf { it.y })
        nav.presentOperationHeight(ShellNavigationBar.OperationHeight)
        assertTrue(nav.operationHitPolygons.single().minOf { it.y } < halfway)
        assertTrue(nav.operationHitPolygons.single().minOf { it.y } < .1f)
        nav.closeOperation()
        assertFalse(nav.operationInputEnabled)
        nav.tickOrb(1_200_000_000L, true, null, true, null)
        assertTrue(nav.backgroundInputEnabled)
        assertEquals(normal, nav.utilityPosition)
    }

    @Test fun navigationDetailFadesWithoutInputAndCanBeReplacedBeforeItDisappears() {
        val nav = ShellNavigationBar()
        nav.open(pointer = false)
        nav.tickOrb(0L, true, null, true, null)
        nav.openOperation(NavigationOperationPage.SPACE_MANAGEMENT)
        nav.tickOrb(1_000_000_000L, true, null, true, null)
        nav.presentOperationHeight(ShellNavigationBar.OperationHeight)
        nav.closeOperation()
        nav.tickOrb(1_100_000_000L, true, null, false, null)
        nav.tickOrb(1_250_000_000L, true, null, false, null)
        assertTrue(nav.operationFading)
        assertEquals(ShellNavigationBar.OperationHeight, nav.operationHeight)
        assertFalse(nav.navigationInputEnabled(ShellNavigationBar.OPERATION_KEY))
        assertFalse(nav.backgroundInputEnabled)

        nav.tickOrb(1_450_000_000L, true, null, false, null)
        assertTrue(nav.operationFading)
        assertTrue(nav.backgroundInputEnabled)
        nav.openOperation(NavigationOperationPage.INPUT_SETTINGS)
        assertFalse(nav.operationFading)
        assertEquals(ShellNavigationBar.OperationSettingsHeight, nav.operationHeight)
        assertFalse(nav.backgroundInputEnabled)
        nav.closeOperation()
        nav.tickOrb(1_500_000_000L, true, null, true, null)
        assertFalse(nav.operationFading)
        assertTrue(nav.backgroundInputEnabled)
    }

    @Test fun navigationOperationMeasuredDetailIncludesHeaderAndFooterAfterExpansion() {
        val nav = ShellNavigationBar()
        nav.openOperation(NavigationOperationPage.SPACE_MANAGEMENT)
        val surfaceHeight = ShellNavigationBar.OperationHeight.value
        // The detail page's header and footer are above/below the compact mode page.
        val allY = 1f - (8f + 38f / 2f) / surfaceHeight
        val footerY = (8f + 44f / 2f) / surfaceHeight
        val compact = nav.operationHitPolygons.single()
        assertTrue(allY > compact.maxOf { it.y })
        assertTrue(footerY < compact.minOf { it.y })
        nav.presentOperationHeight(ShellNavigationBar.OperationHeight)
        val expanded = nav.operationHitPolygons.single()
        assertTrue(allY < expanded.maxOf { it.y })
        assertTrue(footerY > expanded.minOf { it.y })
        assertEquals(0f, expanded.minOf { it.y }, .0001f)
        assertEquals(1f, expanded.maxOf { it.y }, .0001f)
        nav.presentOperationHeight(ShellNavigationBar.OperationHomeHeight)
        assertEquals(compact, nav.operationHitPolygons.single())
    }

    @Test fun modeSelectionAllUsesTheCurrentCandidateSetAndPreservesTheFlow() {
        val selection = ShellModeSelection()
        val first = WindowId("first")
        val second = WindowId("second")
        for (mode in listOf(ShellDesktopMode.CANOPY, ShellDesktopMode.TILED)) {
            selection.begin(mode, additive = false, initial = setOf(WindowId("previous")))
            selection.selectAll(listOf(first, second))
            assertEquals(setOf(first, second), selection.selected)
            selection.clear()
            assertTrue(selection.selected.isEmpty())
            assertEquals(ShellModeSelection.Flow(mode, false), selection.flow)
            selection.finish()
            assertNull(selection.flow)
        }
    }

    @Test fun navigationShortcutGlassIsBehindTheUnchangedInputPlane() {
        val icons = ShellNavigationBar.ShortcutPosition
        val glass = ShellNavigationBar.ShortcutGlassPosition
        assertEquals(icons.x, glass.x, .00001f)
        assertEquals(icons.y, glass.y, .00001f)
        assertEquals(.025f, icons.z - glass.z, .00001f)
    }

    @Test fun navigationCardColliderHasAConvexRoundedOutline() {
        val outline = NavigationCardGeometry.collisionOutline
        val halfWidth = NavigationCardGeometry.CardWidth / 2f
        val halfHeight = NavigationCardGeometry.CardHeight / 2f
        assertEquals(halfWidth, outline.maxOf { it.x }, .001f)
        assertEquals(halfHeight, outline.maxOf { it.y }, .001f)
        assertFalse(Offset(halfWidth, halfHeight) in outline)
        for (index in outline.indices) {
            val point = outline[index]
            val next = outline[(index + 1) % outline.size]
            val after = outline[(index + 2) % outline.size]
            val first = next - point
            val second = after - next
            assertTrue(first.x * second.y - first.y * second.x > 0f)
            assertTrue(NavigationCardGeometry.containsCenteredFace(Offset(point.x, -point.y) * .999f))
        }
    }

    @Test fun navigationLiftKeepsUpperEdgeAndCornerAimsInsideTheRaisedFace() {
        val rest = NavigationFanLayout(8).pose(3)
        val card = NavigationCard(NavigationCardKey.Window(WindowId("preview")), 3, rest)
        val eye = Vector3(.04f, .31f, 1.47f)
        val upperRim = -NavigationCardGeometry.CardHeight / 2f
        for (point in listOf(Offset(0f, upperRim + .2f), Offset(-27f, upperRim + .2f))) {
            val anchor = NavigationMouseAim(eye, rest.project(point, eye))
            assertTrue(rest.contains(anchor))
            for (lift in listOf(.1f, .5f, 1f)) {
                val raised = card.pose(lift).keepingMouseAim(anchor)
                val anchored = checkNotNull(raised.pointOnCard(eye, anchor.point))
                assertTrue(anchored.y >= upperRim + 3.99f)
                assertTrue(raised.contains(anchor))
                val outside = NavigationMouseAim(eye, raised.project(Offset(0f, upperRim - .1f), eye))
                assertFalse(raised.contains(outside))
            }
        }
    }

    @Test fun navigationPreviewRaisesDepthAndUsesTheSameVerticalTravel() {
        val rest = NavigationCardPose(Offset(309f, 202f), -7f, 4f)
        val card = NavigationCard(NavigationCardKey.Window(WindowId("preview")), 0, rest)
        val neighbor = card.pose(.4f)
        val preview = card.pose(1f)
        assertEquals(17f, rest.center.y - preview.center.y, .001f)
        assertEquals(0f, rest.position.z, .001f)
        assertEquals(.048f, neighbor.position.z, .001f)
        assertEquals(.12f, preview.position.z, .001f)
        assertEquals(rest.rotation, preview.rotation)
        val eye = Vector3(0f, .35f, 1.6f)
        assertTrue(preview.project(Offset.Zero, eye).x > rest.project(Offset.Zero, eye).x)
    }

    @Test fun navigationLiftKeepsAStationaryPointerOnTheRoundedFace() {
        val rest = NavigationCardPose(Offset(252f, 202f), -7f, -20f)
        val card = NavigationCard(NavigationCardKey.Window(WindowId("preview")), 0, rest)
        val eye = Vector3(0f, .35f, 1.6f)
        val aim = rest.project(Offset(0f, 48f), eye)
        val correction = card.pose(1f).previewCorrection(eye, aim)
        val size = IntSize(NavigationCardGeometry.CardWidth.toInt(), NavigationCardGeometry.CardHeight.toInt())
        val center = Offset(NavigationCardGeometry.CardWidth / 2f, NavigationCardGeometry.CardHeight / 2f)
        assertNotEquals(Offset.Zero, correction)
        for (lift in listOf(0f, .25f, .5f, .75f, 1f)) {
            val raised = card.pose(lift).keepingMouseAim(NavigationMouseAim(eye, aim))
            val onCard = checkNotNull(raised.pointOnCard(eye, aim))
            assertTrue(NavigationCardGeometry.containsSurface(center + onCard, size))
        }
    }

    @Test fun navigationFanUsesTheOrbCenterAndTapersTheCounterclockwiseTilt() {
        val pivot = ShellNavigationBar.OrbCenterPoint
        val radiansToDegrees = (180 / Math.PI).toFloat()
        val tiltsByFanSize = listOf(
            listOf(4f),
            listOf(20f, 10f),
            listOf(20f, 15f, 10f),
            listOf(20f, 18f, 16f, 14f, 12f, 10f),
        )
        for (expectedTilts in tiltsByFanSize) {
            val layout = NavigationFanLayout(expectedTilts.size)
            expectedTilts.forEachIndexed { index, tilt ->
                val face = layout.pose(index)
                val radial = face.center - pivot
                val up = face.rotation.rotateVector(Vector3(0f, 1f, 0f))
                val axisAngle = atan2(up.x, up.y)
                val radiusAngle = atan2(radial.x, -radial.y)
                assertEquals(layout.radius, radial.getDistance(), .001f)
                assertEquals(-tilt, (axisAngle - radiusAngle) * radiansToDegrees, .001f)
                assertEquals(0f, up.z, .001f)
            }
        }
    }

    @Test fun navigationFanExposesEachCardsUpperLeftCorner() {
        val eye = Vector3(0f, .35f, 1.6f)
        val corner = NavigationCardGeometry.outline.first() + Offset(3.3f, 3.3f)
        for (count in listOf(3, NavigationFanLayout.VisibleCards)) {
            val layout = NavigationFanLayout(count)
            val faces = (0 until count).map(layout::pose)
            val outlines = faces.map {face -> NavigationCardGeometry.outline.map {face.project(it, eye)}}
            faces.forEachIndexed {index, face ->
                val point = face.project(corner, eye)
                val covered = outlines.drop(index + 1).any {outline ->
                    outline.indices.all {side ->
                        val a = outline[side]
                        val b = outline[(side + 1) % outline.size]
                        (b.x - a.x) * (point.y - a.y) <= (b.y - a.y) * (point.x - a.x)
                    }
                }
                assertFalse(covered)
            }
        }
    }

    @Test fun navigationFanExtendsAtADecreasingRateWithoutChangingRadius() {
        val layouts = (1..NavigationFanLayout.VisibleCards).map(::NavigationFanLayout)
        val increments = layouts.zipWithNext { previous, next -> next.sweep - previous.sweep }
        assertEquals(listOf(23f, 19f, 17f, 16f), increments.take(4))
        assertTrue(increments.drop(4).all {it == 15f})
        assertTrue(layouts.all {it.radius == 109f && it.crown == layouts.first().crown})

        assertEquals(16, NavigationFanLayout.VisibleCards)
        assertEquals(240f, layouts.last().sweep, .001f)
        assertEquals(255f, NavigationFanLayout(17).sweep, .001f)
    }

    @Test fun navigationKeepsOverflowWaitingUntilAVisibleCardLeaves() {
        val capacity = NavigationFanLayout.VisibleCards
        val visible = List(capacity) { NavigationCardKey.Window(WindowId("visible-$it")) }
        val firstWaiting = NavigationCardKey.Background(GuestTrayItem("session:1", 31, "Editor", "editor", true, true))
        val secondWaiting = NavigationCardKey.Window(WindowId("waiting-second"))
        val queue = visible + firstWaiting + secondWaiting
        assertEquals(visible, visibleNavigationCards(queue))
        assertEquals(visible, visibleNavigationCards(queue - firstWaiting))
        assertFalse(hasNewNavigationOverflow(visible.dropLast(1), visible))
        assertTrue(hasNewNavigationOverflow(visible, visible + firstWaiting))
        assertTrue(hasNewNavigationOverflow(visible + firstWaiting, queue))
        assertFalse(hasNewNavigationOverflow(queue, queue))

        val afterClose = queue - visible[2]
        assertEquals(visible - visible[2] + firstWaiting, visibleNavigationCards(afterClose))
        assertFalse(hasNewNavigationOverflow(queue, afterClose))
        assertEquals(visible - visible[2] - visible[5] + firstWaiting + secondWaiting,
            visibleNavigationCards(afterClose - visible[5]))
    }
}
