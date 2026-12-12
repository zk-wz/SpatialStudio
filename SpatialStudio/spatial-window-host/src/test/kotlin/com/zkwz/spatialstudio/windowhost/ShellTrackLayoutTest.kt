package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class ShellTrackLayoutTest {
    @Test fun trackAngleButtonsUseFiveDegreeStopsFromTenToThirty() {
        assertEquals(30f, DesktopPreferences().verticalBendDegrees, 0f)
        var angle = 10f
        for (expected in listOf(15f, 20f, 25f, 30f, 30f)) {
            angle = trackBendStep(angle, true)
            assertEquals(expected, angle, 0f)
        }
        for (expected in listOf(25f, 20f, 15f, 10f, 10f)) {
            angle = trackBendStep(angle, false)
            assertEquals(expected, angle, 0f)
        }
        assertEquals(15f, trackBendStep(12.5f, true), 0f)
        assertEquals(10f, trackBendStep(12.5f, false), 0f)
    }

    private val distance=DesktopPreferences().layoutDistanceM.toDouble()
    private val height=ShellTrackLayout.HEIGHT_M

    @Test fun farWindowRayHitsTheSamePointOnAPitchedTrackFromAnOffsetEye() {
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val track = ShellTrackLayout.layout(2, 1, distance).first()
        val target = viewport.trackPoint(.45, .08, 0.0, track).position
        val eye = Vector3(.22f, -.08f, distance.toFloat() + .13f)
        val far = eye + (target - eye) * 4f
        val ray = ShellSnapRay(eye, far.x.toDouble(), far.y.toDouble(), far.z.toDouble(), distance, 1.0)
        val hit = checkNotNull(viewport.snapTrack(track)(ray))
        assertEquals(.45, hit.u, 1e-6)
        assertEquals(.08, hit.v, 1e-6)
        assertEquals(.25, hit.t, 1e-6)
    }

    @Test fun trackSizesScaleRowPitchSpacingAndMapDragPointsBackToTheSameLayoutCoordinates() {
        for ((size, scale) in listOf(DesktopTrackSize.LARGE to 1f, DesktopTrackSize.MEDIUM to .8f,
            DesktopTrackSize.SMALL to .65f)) {
            val preferences = DesktopPreferences(trackSize = size)
            val viewport = ShellCurvedViewport(preferences)
            val (upper, active) = ShellTrackLayout.layout(2, 1, preferences.trackLayoutDistanceM)
            val activeEdge = viewport.trackPoint(0.0, height / 2, 0.0, active)
            val upperEdge = viewport.trackPoint(0.0, -height / 2, 0.0, upper)
            assertEquals(height * scale / 2, activeEdge.position.y.toDouble(), 1e-6)
            assertEquals(activeEdge.position, upperEdge.position)
            val pose = viewport.trackPoint(.45, .08, 0.0, upper)
            assertEquals(scale, pose.scale, 0f)
            val (u, y) = viewport.coordinates(pose.position, 0.0, upper)
            assertEquals(.45, u, 1e-6)
            assertEquals(.08, y, 1e-6)
            val eye = Vector3(.22f, -.08f, distance.toFloat() + .13f)
            val far = eye + (pose.position - eye) * 4f
            val ray = ShellSnapRay(eye, far.x.toDouble(), far.y.toDouble(), far.z.toDouble(), distance, 1.0)
            val hit = checkNotNull(viewport.snapTrack(upper)(ray))
            assertEquals(.45, hit.u, 1e-6)
            assertEquals(.08, hit.v, 1e-6)
        }
    }

    @Test fun smallPerTrackAnglesConvergeToAVerticalCylinderWithoutChangingHorizontalCurvature() {
        val zero = ShellTrackLayout.layout(5, 2, distance, bendDegrees = 0f)
        for ((index, track) in zero.withIndex()) {
            assertEquals(0.0, track.pitch, 0.0)
            assertEquals(0.0, track.lowerZ, 0.0)
            assertEquals((2 - index) * height - height / 2, track.lowerY, 1e-9)
        }
        val small = ShellTrackLayout.layout(5, 2, distance, bendDegrees = 2f)
        for ((index, track) in small.withIndex())
            assertEquals((2 - index) * 2.0 * Math.PI / 180, track.pitch, 1e-9)
        val viewport = ShellCurvedViewport(DesktopPreferences())
        for (u in listOf(-1.2, 0.0, 1.2)) {
            val baseline = viewport.trackPoint(u, 0.0, 0.0, zero[2])
            val tuned = viewport.trackPoint(u, 0.0, 0.0, small[2])
            assertEquals(baseline, tuned)
        }
    }

    @Test fun neighbouringTracksShareTheirEdgesAndHaveIndependentPitch() {
        val tracks=ShellTrackLayout.layout(3,1,distance)
        assertEquals(-height/2,tracks[1].lowerY,1e-9)
        assertEquals(0.0,tracks[1].lowerZ,0.0)
        assertEquals(tracks[1].upperY,tracks[0].lowerY,1e-9)
        assertEquals(tracks[1].upperZ,tracks[0].lowerZ,1e-9)
        assertEquals(tracks[1].lowerY,tracks[2].upperY,1e-9)
        assertEquals(tracks[1].lowerZ,tracks[2].upperZ,1e-9)
        assertTrue(tracks[0].pitch>0 && tracks[2].pitch<0)
    }

    @Test fun trackStateReconstructsBothEndpointsAndKeepsSeamsConnectedMidFlight() {
        val heights=listOf(height,height*.8,height,height)
        val first=ShellTrackLayout.layout(heights,1,distance)
        val last=ShellTrackLayout.layout(heights,2,distance)
        val start=ShellTrackState.from(first)!!
        val target=ShellTrackState.from(last)!!
        for((expected,state) in listOf(first to start,last to start.lerp(target,1f))) {
            val actual=state.tracks(heights)
            for(index in heights.indices) {
                assertEquals(expected[index].lowerY,actual[index].lowerY,1e-9)
                assertEquals(expected[index].lowerZ,actual[index].lowerZ,1e-9)
                assertEquals(expected[index].pitch,actual[index].pitch,1e-9)
            }
        }
        val mid=start.lerp(target,.4f).tracks(heights)
        for(index in 0 until mid.lastIndex) {
            assertEquals(mid[index].lowerY,mid[index+1].upperY,1e-9)
            assertEquals(mid[index].lowerZ,mid[index+1].upperZ,1e-9)
        }
    }

    @Test fun priorGeometryLimitsRemainAndColdTracksKeepTheirTopology() {
        assertTrue(ShellTrackLayout.layout(0,0,distance).isEmpty())
        assertTrue(ShellTrackLayout.layout(2,0,Double.NaN).isEmpty())
        assertTrue(ShellTrackState(0.0,0.0,listOf(0.0)).tracks(listOf(height,height)).isEmpty())
        val tracks=ShellTrackLayout.layout(80,0,distance)
        assertTrue(tracks.first().comfortable)
        assertFalse(tracks.last().comfortable)
        assertEquals(80,tracks.size)
    }
}
