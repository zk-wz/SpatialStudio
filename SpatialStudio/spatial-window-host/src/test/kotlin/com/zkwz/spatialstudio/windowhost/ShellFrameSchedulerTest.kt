package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class ShellFrameSchedulerTest {
    private val target = ShellTargetId.Window(WindowId("scheduler-target"))
    private fun pose(x: Float) = ShellPose(Vector3(x, 0f, 0f))

    private class Sink {
        var pose = ShellPose(Vector3.ZERO)
        var alpha = 1f
        val present: (Vector3, Quat, Float, Float) -> Unit = { p, q, s, a -> pose = ShellPose(p, q, s); alpha = a }
    }

    @Test fun onlyAutomaticWindowTracksSuspendHitsAndARevealCanStartAfterTick() {
        val scheduler = ShellFrameScheduler()
        val region = ShellTargetId.Region(ShellRegionId(17))
        val navigation = ShellTargetId.Window(ShellNavigationBar.Window)
        val sink = Sink()
        scheduler.bind(region, pose(0f), Sink().present)
        scheduler.bind(navigation, pose(0f), Sink().present)
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        scheduler.submit(ShellTransitionBatch(listOf(
            ShellTransitionTarget(region, pose(1f)), ShellTransitionTarget(navigation, pose(1f), 0f))))
        assertTrue(scheduler.motionCount > 0)
        assertFalse(scheduler.windowMotionActive)

        scheduler.fade(target, 0f)
        scheduler.tick(100_000_000)
        assertTrue(scheduler.windowMotionActive)
        scheduler.currentLease(target)!!.close()
        assertTrue("the alpha handoff outlives its lease", scheduler.windowMotionActive)
        scheduler.tick(3_000_000_000)
        assertEquals(0f, sink.alpha, 0f)
        assertFalse(scheduler.windowMotionActive)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(2f)))))
        assertTrue("afterFrame can redirect the last sample", scheduler.windowMotionActive)
        scheduler.tick(3_100_000_000)
        scheduler.configureMotion(true)
        assertTrue("the endpoint has not yet been presented", scheduler.windowMotionActive)
        scheduler.tick(3_110_000_000)
        assertEquals(2f, sink.pose.position.x, 0f)
        assertEquals(1f, sink.alpha, 0f)
        assertFalse(scheduler.windowMotionActive)
        scheduler.close()
    }

    @Test fun windowRetirementAndExternalLandingReleaseTheLastMotionWithoutAnExtraFrame() {
        var landing = false
        val scheduler = ShellFrameScheduler { landing }
        val binding = scheduler.bind(target, pose(0f), Sink().present)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(1f)))))
        assertTrue(scheduler.windowMotionActive)
        scheduler.tick(1)
        landing = true
        binding.close()
        assertTrue(scheduler.windowMotionActive)
        landing = false
        assertFalse(scheduler.windowMotionActive)
        scheduler.close()
    }

    @Test fun desktopBatchRenewsOwnershipWithoutResettingCurrentVelocity() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        val first = checkNotNull(scheduler.acquire(target, ShellPoseDriver.DESKTOP))
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(2f)))), first)
        assertTrue(first.valid)
        scheduler.tick(200_000_000)
        val before = sink.pose.position.x
        assertTrue(before > 0f)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(4f)))), first)
        assertTrue(first.valid)
        assertTrue(before > 0f)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(4f)))))
        assertFalse(first.valid)
        assertNotNull(scheduler.currentLease(target))
        scheduler.tick(210_000_000)
        assertTrue(sink.pose.position.x >= before)
        scheduler.close()
    }

    @Test fun capturedGridAnimationKeepsItsLeaseAndHandsOffWithoutReplayingItsStart() {
        val scheduler=ShellFrameScheduler();val sink=Sink()
        scheduler.bind(target,pose(0f),sink.present);scheduler.tick(1)
        val lease=checkNotNull(scheduler.acquire(target,ShellPoseDriver.DIRECT))
        assertTrue(scheduler.animateOwned(lease,pose(4f)))
        scheduler.tick(50_000_001)
        assertFalse("the captured drag owns this easing",scheduler.windowMotionActive)
        val first=sink.pose.position.x
        assertTrue(first>0 && first<4)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target,pose(-4f)))))
        scheduler.tick(100_000_001)
        assertTrue(lease.valid);assertTrue(sink.pose.position.x>first)
        val before=sink.pose.position.x
        lease.close();scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target,pose(4f)))))
        assertTrue(scheduler.windowMotionActive)
        assertEquals(before,sink.pose.position.x,0f)
        scheduler.tick(110_000_001);assertTrue(sink.pose.position.x>=before)
        scheduler.tick(2_000_000_001);assertEquals(4f,sink.pose.position.x,1e-5f)
        assertFalse(scheduler.windowMotionActive)
        scheduler.close()
    }

    @Test fun directWriterKeepsTheTargetAgainstADesktopBatch() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        val lease = checkNotNull(scheduler.acquire(target, ShellPoseDriver.DIRECT))
        assertTrue(scheduler.presentDirect(lease, Vector3(1f, 0f, 0f), Quat(), 1f))
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(5f)))))
        scheduler.tick(2_000_000_000)
        assertEquals(1f, sink.pose.position.x, .0001f)
        lease.close()
        assertNull(scheduler.currentLease(target))
        scheduler.close()
    }

    @Test fun aSubmitBeforeTheFirstClockStartsFromThatFrameAndStillConverges() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(10f), alpha = 0f))))
        scheduler.tick(5_000_000_000)
        assertEquals(0f, sink.pose.position.x, .0001f)
        assertEquals(1f, sink.alpha, .0001f)
        assertEquals("queued batch owns the target before the first frame", 1, scheduler.leases(ShellPoseDriver.DESKTOP))
        scheduler.tick(5_050_000_000)
        val first = sink.pose.position.x
        assertTrue(first > 0f)
        assertTrue(first < 10f)
        assertTrue(sink.alpha < 1f)
        scheduler.tick(9_000_000_000)
        assertEquals(10f, sink.pose.position.x, .0001f)
        assertEquals(0f, sink.alpha, .0001f)
        assertEquals(0, scheduler.motionCount)
        scheduler.close()
    }

    @Test fun frameObserversRunOncePerTickAndAreReleased() {
        val scheduler = ShellFrameScheduler()
        var ticks = 0
        val registration = scheduler.registerFrameObserver { ticks++ }
        scheduler.tick(1)
        scheduler.tick(2)
        assertEquals(2, ticks)
        registration.close()
        scheduler.tick(3)
        assertEquals(2, ticks)
        scheduler.close()
    }

    @Test fun observerClosingItselfMidTickDoesNotDoubleOrDropTheOtherObservers() {
        val scheduler = ShellFrameScheduler()
        var self = 0
        lateinit var registration: AutoCloseable
        registration = scheduler.registerFrameObserver { self++; registration.close() }
        var other = 0
        scheduler.registerFrameObserver { other++ }
        scheduler.tick(1)
        assertEquals(1, self)
        assertEquals(1, other)
        scheduler.tick(2)
        assertEquals(1, self)
        assertEquals(2, other)
        scheduler.close()
    }

    @Test fun pauseFreezesValueAndAlphaThenResumeDoesNotConsumeThePause() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(2f), alpha = 0f))))
        scheduler.tick(100_000_000)
        val frozen = sink.pose.position.x
        val frozenAlpha = sink.alpha
        assertTrue(frozenAlpha < 1f)
        scheduler.pause(100_000_000)
        scheduler.tick(3_000_000_000)
        assertEquals(frozen, sink.pose.position.x, .0001f)
        assertEquals(frozenAlpha, sink.alpha, .0001f)
        scheduler.resume(3_000_000_000)
        scheduler.tick(3_050_000_000)
        assertTrue(sink.pose.position.x > frozen)
        assertTrue(sink.alpha < frozenAlpha)
        scheduler.close()
    }

    @Test fun pauseUsesTheLastPresentedStageTimeNotWallClockContinuation() {
        val scheduler = ShellFrameScheduler()
        val control = ShellFrameScheduler()
        val sink = Sink()
        val expected = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        control.bind(target, pose(0f), expected.present)
        scheduler.tick(1)
        control.tick(1)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(2f)))))
        control.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(2f)))))
        scheduler.tick(100_000_000)
        control.tick(100_000_000)
        // An arbitrary later wall clock must not advance (and settle) a motion that was never presented.
        scheduler.pause(9_000_000_000)
        scheduler.tick(12_000_000_000)
        scheduler.resume(12_000_000_000)
        scheduler.tick(12_050_000_000)
        control.tick(150_000_000)
        assertEquals(expected.pose.position.x, sink.pose.position.x, .0001f)
        scheduler.close()
        control.close()
    }

    @Test fun opacityHandoffNeverTakesTheDirectWritersPoseOrLease() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        val lease = checkNotNull(scheduler.acquire(target, ShellPoseDriver.DIRECT))
        assertTrue(scheduler.presentDirect(lease, Vector3(1f, .5f, -2f), Quat(), 1.2f, alpha = 0f))
        assertEquals(1f, sink.pose.position.x, .0001f)
        assertEquals(1.2f, sink.pose.scale, .0001f)
        assertEquals(0f, sink.alpha, .0001f)
        // Fading in is an opacity handoff: it re-presents the captured pose, never a desktop goal.
        scheduler.setAlpha(target, 1f)
        assertEquals(1f, sink.alpha, .0001f)
        assertEquals(1f, sink.pose.position.x, .0001f)
        assertEquals(.5f, sink.pose.position.y, .0001f)
        assertEquals(1.2f, sink.pose.scale, .0001f)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(5f), alpha = 0f))))
        scheduler.tick(2_000_000_000)
        assertTrue("the direct writer still owns the target", lease.valid)
        assertSame(lease, scheduler.currentLease(target))
        assertEquals(1f, sink.pose.position.x, .0001f)
        assertEquals(1f, sink.alpha, .0001f)
        lease.close()
        assertNull(scheduler.currentLease(target))
        // Only after the gesture ends may a normal desktop transition move the target.
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(5f)))))
        scheduler.tick(4_000_000_000)
        assertEquals(5f, sink.pose.position.x, .0001f)
        assertEquals(1f, sink.alpha, .0001f)
        scheduler.close()
    }

    @Test fun anAlphaTrackStillSettlesAfterItsDesktopLeaseIsReleased() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        // The pose already sits on its goal, so only the opacity handoff is running.
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(0f), alpha = 0f))))
        scheduler.tick(200_000_000)
        val moving = sink.alpha
        assertTrue("opacity is mid-track", moving > 0f && moving < 1f)
        val lease = checkNotNull(scheduler.currentLease(target))
        lease.close()
        assertNull(scheduler.currentLease(target))
        scheduler.tick(300_000_000)
        assertTrue("a released desktop lease must not freeze a running alpha track", sink.alpha < moving)
        assertTrue(sink.alpha > 0f)
        scheduler.tick(3_000_000_000)
        assertEquals(0f, sink.alpha, .0001f)
        assertEquals(0f, sink.pose.position.x, .0001f)
        scheduler.close()
    }

    @Test fun cancelRowMotionReleasesOnlyItsOwnLeasesAndKeepsThePresentedPose() {
        val scheduler = ShellFrameScheduler()
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val first = ShellTargetId.Window(WindowId("cancel-first"))
        val second = ShellTargetId.Window(WindowId("cancel-second"))
        val firstSink = Sink()
        val secondSink = Sink()
        scheduler.bind(first, pose(0f), firstSink.present)
        scheduler.bind(second, pose(0f), secondSink.present)
        scheduler.tick(1)
        val row = ShellWorkspaceId(1)
        val targets = listOf(
            ShellRowTarget(first, 0.0, 0.0, ShellTrackLayout.layout(1, 0, viewport.radiusM).single(), Vector3.ZERO, 1f),
            ShellRowTarget(second, 1.2, 0.0, ShellTrackLayout.layout(1, 0, viewport.radiusM).single(), Vector3.ZERO, 1f),
        )
        scheduler.submitRow(row, viewport, 0.0, .6, ShellPose(Vector3.ZERO), targets, reduced = false)
        scheduler.tick(100_000_000)
        val presented = firstSink.pose
        assertTrue(scheduler.rowMoving)
        assertTrue(scheduler.windowMotionActive)
        scheduler.cancelRowMotion(setOf(row))
        assertFalse(scheduler.rowMoving)
        assertFalse(scheduler.windowMotionActive)
        assertEquals(0, scheduler.motionCount)
        assertEquals(presented, firstSink.pose)
        assertNull(scheduler.rowFocus(row))
        // An interrupted row clock no longer owns a window once every member has a new writer.
        scheduler.submitRow(row, viewport, .6, 0.0, ShellPose(Vector3.ZERO), targets, reduced = false)
        val direct = checkNotNull(scheduler.acquire(first, ShellPoseDriver.DIRECT))
        assertTrue(scheduler.windowMotionActive)
        val directSecond = checkNotNull(scheduler.acquire(second, ShellPoseDriver.DIRECT))
        assertFalse(scheduler.windowMotionActive)
        // Direct gestures own their targets and are never cleared by a later row attempt.
        scheduler.submitRow(row, viewport, 0.0, .6, ShellPose(Vector3.ZERO), targets, reduced = false)
        assertTrue(direct.valid)
        assertTrue(directSecond.valid)
        assertFalse(scheduler.rowMoving)
        direct.close()
        directSecond.close()
        scheduler.close()
    }

    @Test fun aRowSwitchMovesAndFadesTogetherAndCanReverseFromThePresentedFrame() {
        val scheduler = ShellFrameScheduler()
        val prefs = DesktopPreferences()
        val viewport = ShellCurvedViewport(prefs)
        val reference = ShellPose(Vector3.ZERO)
        val heights = List(3) { ShellTrackLayout.HEIGHT_M }
        val start = ShellTrackState.from(ShellTrackLayout.layout(heights, 1, viewport.eyeDistanceM))!!
        val end = ShellTrackState.from(ShellTrackLayout.layout(heights, 2, viewport.eyeDistanceM))!!
        val rows = (1L..3L).map(::ShellWorkspaceId)
        val ids = rows.map { ShellTargetId.Window(WindowId("row-fade-${it.raw}")) }
        val sinks = ids.map { Sink() }
        val members = ids.mapIndexed { index, id ->
            val from = if (index == 2) 0f else 1f
            val to = if (index == 0) 0f else 1f
            val pose = viewport.trackPoint(0.0, 0.0, 0.0, start.tracks(heights)[index])
            scheduler.bind(id, pose, sinks[index].present)
            scheduler.setAlpha(id, from)
            ShellTrackMember(id.id, index, ShellRect(0.0, 0.0, 1.0, .5),
                0.0, 0.0, 0f, 0f, to, startVisibility = from)
        }
        scheduler.tick(1)
        scheduler.submitTracks(viewport, reference, heights, start, end, members, false, rows)
        scheduler.tick(1)
        assertEquals("no full-opacity entry frame", 0f, sinks[2].alpha, 0f)
        assertEquals("no exit fade before movement starts", 1f, sinks[0].alpha, 0f)
        val initialY = sinks[0].pose.position.y
        scheduler.tick(100_000_001)
        assertTrue(sinks[0].pose.position.y != initialY)
        assertTrue(sinks[2].alpha > 0f && sinks[2].alpha < 1f)
        assertEquals(1f, sinks[0].alpha + sinks[2].alpha, 1e-6f)
        assertEquals(1f, sinks[1].alpha, 0f)
        val actual = sinks.map { it.pose to it.alpha }
        scheduler.pause(100_000_001)
        scheduler.tick(900_000_001)
        scheduler.resume(900_000_001)
        scheduler.tick(900_000_001)
        for (index in sinks.indices) {
            assertEquals(actual[index].second, sinks[index].alpha, 1e-6f)
            assertEquals(actual[index].first.position.y, sinks[index].pose.position.y, 1e-5f)
        }
        val mid = scheduler.trackState()!!
        assertEquals(rows.toSet(), scheduler.trackProfiles().keys)
        val reverse = members.mapIndexed { index, member ->
            val local = viewport.coordinates(sinks[index].pose.position, 0.0, mid.tracks(heights)[index])
            member.copy(startVisibility = sinks[index].alpha,
                visibility = if (index == 2) 0f else 1f, startU = local.first, startY = local.second)
        }
        scheduler.submitTracks(viewport, reference, heights, mid, start, reverse, false, rows)
        scheduler.tick(900_000_001)
        assertTrue(scheduler.windowMotionActive)
        for (index in sinks.indices) {
            assertEquals(actual[index].second, sinks[index].alpha, 1e-6f)
            assertEquals(actual[index].first.position.y, sinks[index].pose.position.y, 1e-5f)
            assertEquals(actual[index].first.position.z, sinks[index].pose.position.z, 1e-5f)
        }
        scheduler.configureMotion(true)
        scheduler.tick(900_000_002)
        assertFalse(scheduler.windowMotionActive)
        assertEquals(1f, sinks[0].alpha, 0f)
        assertEquals(0f, sinks[2].alpha, 0f)
        assertEquals(0, scheduler.motionCount)
        scheduler.close()
    }

    @Test fun trackMotionMovesTheWholeBandAndSettlesOnTheTargetFold() {
        val scheduler = ShellFrameScheduler()
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val heights = List(2) { ShellTrackLayout.HEIGHT_M }
        val start = ShellTrackState.from(ShellTrackLayout.layout(heights, 0,
            DesktopPreferences().layoutDistanceM.toDouble()))!!
        val target = ShellTrackState.from(ShellTrackLayout.layout(heights, 1,
            DesktopPreferences().layoutDistanceM.toDouble()))!!
        val ids = listOf(ShellTargetId.Window(WindowId("band-0")),
            ShellTargetId.Window(WindowId("band-1")))
        val sinks = ids.map { Sink() }
        ids.forEachIndexed { index, id -> scheduler.bind(id,
            viewport.trackPoint(0.0, 0.0, 0.0, start.tracks(heights)[index]), sinks[index].present) }
        scheduler.tick(1)
        val members = ids.mapIndexed { index, id ->
            ShellTrackMember((id as ShellTargetId.Window).id, index, ShellRect(0.0, 0.0, 1.0, .5),
                0.0, 0.0, 0f, 0f, 1f)
        }
        scheduler.submitTracks(viewport, ShellPose(Vector3.ZERO), heights, start, target, members, reduced = false)
        scheduler.tick(100_000_000)
        assertTrue(scheduler.motionCount > 0)
        val intermediate=scheduler.trackState()!!.tracks(heights)
        for(index in sinks.indices) {
            val expected=viewport.trackPoint(0.0,0.0,0.0,intermediate[index])
            assertEquals(expected.position.y,sinks[index].pose.position.y,1e-5f)
            assertEquals(expected.position.z,sinks[index].pose.position.z,1e-5f)
            assertEquals(1f,sinks[index].pose.scale,0f)
        }
        assertNotNull(scheduler.trackState())
        scheduler.tick(3_000_000_000)
        assertEquals(0, scheduler.motionCount)
        val expected = viewport.trackPoint(0.0, 0.0, 0.0, target.tracks(heights)[0])
        assertEquals(expected.position.x, sinks[0].pose.position.x, 1e-4f)
        assertEquals(expected.position.y, sinks[0].pose.position.y, 1e-4f)
        assertEquals(expected.position.z, sinks[0].pose.position.z, 1e-4f)
        scheduler.close()
    }

    @Test fun horizontalBatchUsesOneFocusWithTheTracksOwnProjection() {
        val scheduler = ShellFrameScheduler()
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val band = ShellTrackLayout.layout(1, 0, viewport.radiusM).single()
        val us = listOf(-.8, 0.0, 1.1)
        val ys = listOf(.1, 0.0, -.2)
        val ids = us.indices.map { ShellTargetId.Window(WindowId("grid-$it")) }
        val sinks = us.indices.map { Sink() }
        for (index in ids.indices) scheduler.bind(ids[index], viewport.surface(us[index], ys[index]), sinks[index].present)
        scheduler.tick(1)
        val row = ShellWorkspaceId(1)
        scheduler.submitRow(row, viewport, 0.0, .7, ShellPose(Vector3.ZERO),
            ids.indices.map { ShellRowTarget(ids[it], us[it], ys[it], band, Vector3.ZERO, 1f) }, reduced = false)
        scheduler.tick(100_000_000)
        val focus = scheduler.rowFocus(row)!!
        for (index in ids.indices) {
            val actual = sinks[index].pose
            val coordinates = viewport.coordinates(actual.position, focus, band)
            assertEquals(us[index], coordinates.first, 1e-5)
            assertEquals(ys[index], coordinates.second, 1e-5)
            assertEquals(viewport.surface(us[index] - focus, ys[index]).scale, actual.scale, 1e-5f)
        }
        scheduler.close()
    }
    @Test fun verticalBatchUsesEachTracksInterpolatedProfileAndConnectedBoundaries() {
        val scheduler=ShellFrameScheduler()
        val viewport=ShellCurvedViewport(DesktopPreferences())
        val heights=List(3) {ShellTrackLayout.HEIGHT_M}
        val start=ShellTrackState.from(ShellTrackLayout.layout(heights,1,viewport.radiusM))!!
        val target=ShellTrackState.from(ShellTrackLayout.layout(heights,2,viewport.radiusM))!!
        val ids=(0 until 3).map {ShellTargetId.Window(WindowId("track-$it"))}
        val sinks=ids.map {Sink()}
        ids.indices.forEach { scheduler.bind(ids[it],viewport.trackPoint(.4,0.0,0.0,start.tracks(heights)[it]),sinks[it].present) }
        scheduler.tick(1)
        val members=ids.indices.map {ShellTrackMember((ids[it] as ShellTargetId.Window).id,it,
            ShellRect(0.0,0.0,1.12,.8),.4,0.0,0f,0f,1f)}
        scheduler.submitTracks(viewport,ShellPose(Vector3.ZERO),heights,start,target,members,false)
        scheduler.tick(100_000_000)
        val current=scheduler.trackState()!!.tracks(heights)
        for(index in ids.indices) {
            val expected=viewport.trackPoint(.4,0.0,0.0,current[index])
            assertEquals(expected.position.x,sinks[index].pose.position.x,1e-5f)
            assertEquals(expected.position.y,sinks[index].pose.position.y,1e-5f)
            assertEquals(expected.position.z,sinks[index].pose.position.z,1e-5f)
            assertEquals(1f,sinks[index].pose.scale,0f)
            if(index<current.lastIndex) {
                assertEquals(current[index].lowerY,current[index+1].upperY,1e-9)
                assertEquals(current[index].lowerZ,current[index+1].upperZ,1e-9)
            }
        }
        scheduler.close()
    }
    @Test fun applyingAPresentedFocusPreviewKeepsCompletedAndInFlightNeighbourMotion() {
        for(completed in listOf(false,true)) for(direction in listOf(-1f,1f)) {
            val scheduler=ShellFrameScheduler();val referenceScheduler=ShellFrameScheduler()
            val a=ShellTargetId.Window(WindowId("preview-a"));val b=ShellTargetId.Window(WindowId("preview-b"))
            val actual=Sink();val expected=Sink();val dragged=Sink()
            scheduler.bind(a,pose(0f),actual.present);scheduler.bind(b,pose(-direction),dragged.present)
            referenceScheduler.bind(a,pose(0f),expected.present)
            scheduler.tick(1);referenceScheduler.tick(1)
            val direct=scheduler.acquire(b,ShellPoseDriver.DIRECT)!!
            scheduler.presentDirect(direct,Vector3(-direction*.2f,0f,0f),Quat(),1f)
            val preview=ShellTransitionBatch(listOf(ShellTransitionTarget(a,pose(direction))))
            scheduler.submit(preview);referenceScheduler.submit(preview)
            val release=if(completed)3_000_000_000L else 100_000_000L
            scheduler.tick(release);referenceScheduler.tick(release)
            val before=actual.pose
            direct.close()
            // publish continues the same per-window goals; it must not create a row scalar from old focus.
            scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(a,pose(direction)),ShellTransitionTarget(b,pose(0f)))))
            assertEquals(before,actual.pose)
            for(frame in 1..10) {
                val time=release+frame*20_000_000L
                scheduler.tick(time);referenceScheduler.tick(time)
                assertEquals(expected.pose,actual.pose)
                assertFalse(scheduler.rowMoving)
            }
            scheduler.tick(release+3_000_000_000L)
            assertEquals(direction,actual.pose.position.x,0f)
            assertEquals(0f,dragged.pose.position.x,0f)
            scheduler.close();referenceScheduler.close()
        }
    }

}
