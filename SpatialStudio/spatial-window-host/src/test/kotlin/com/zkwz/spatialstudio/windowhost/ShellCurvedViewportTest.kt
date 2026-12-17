package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ShellCurvedViewportTest {
    private val preferences=DesktopPreferences()
    private val viewport=ShellCurvedViewport(preferences)
    private val distance=preferences.layoutDistanceM.toDouble()
    private val tracks=ShellTrackLayout.layout(3,1,preferences.trackLayoutDistanceM)
    private val trackScale=preferences.trackSize.scale

    @Test fun everyTrackUsesItsOwnDepthProfileAndOnePitchForAllMemberHeights() {
        for(track in tracks) for(u in listOf(-.8,0.0,1.1)) for(y in listOf(-.3,0.0,.3)) {
            val pose=viewport.trackPoint(u,y,0.0,track)
            val fraction=.5+y/track.height
            val profileY=track.lowerY+(track.upperY-track.lowerY)*fraction
            val profileZ=track.lowerZ+(track.upperZ-track.lowerZ)*fraction
            val radius=hypot(pose.position.x.toDouble(),distance-pose.position.z)
            assertEquals(profileY*trackScale,pose.position.y.toDouble(),1e-5)
            assertEquals(profileZ*trackScale,distance-radius,1e-5)
            assertEquals(-sin(track.pitch),pose.rotation.rotateVector(Vector3(0f,0f,1f)).y.toDouble(),1e-5)
            assertEquals(trackScale,pose.scale,0f)
        }
        assertTrue(tracks[0].pitch>0 && tracks[2].pitch<0)
        assertEquals(0.0,tracks[1].pitch,0.0)
    }

    @Test fun aShorterOrTallerWindowDoesNotBendOrGainAnExtraProjectionScale() {
        val low=viewport.trackPoint(.6,-.3,0.0,tracks[1])
        val high=viewport.trackPoint(.6,.3,0.0,tracks[1])
        assertEquals(low.rotation,high.rotation)
        assertEquals(low.position.x,high.position.x,1e-6f)
        assertEquals(low.position.z,high.position.z,1e-6f)
        assertEquals(.6f*trackScale,high.position.y-low.position.y,1e-6f)
        assertEquals(trackScale,low.scale,0f)
        assertEquals(low.scale,high.scale,0f)
    }

    @Test fun nineMetreReferenceAppliesDistanceCompensationOnceToEveryTrack() {
        val reference=preferences.centralReference(1.6f)
        val front=reference.compose(viewport.trackPoint(0.0,0.0,0.0,tracks[1]))
        assertEquals(-9f,front.position.z,1e-5f)
        for(track in tracks) for(u in listOf(-1.0,0.0,1.0)) {
            val pose=reference.compose(viewport.trackPoint(u,.15,0.0,track))
            assertEquals(preferences.presentationScale*trackScale,pose.scale,0f)
        }
    }

    @Test fun inverseAndSpatialReceiverFollowEachTrackInsteadOfAnImaginaryGlobalSurface() {
        val byId=tracks.mapIndexed { index,track -> ShellWorkspaceId(index+1L) to track }.toMap()
        for((id,track) in byId) for(u in listOf(-.8,.7)) for(y in listOf(-.25,.2)) {
            val point=viewport.trackPoint(u,y,0.0,track).position
            val inverse=viewport.coordinates(point,.4,track)
            assertEquals(u+.4,inverse.first,1e-5)
            assertEquals(y,inverse.second,1e-5)
            val hit=viewport.closestTrack(point,byId)!!
            assertEquals(id,hit.workspace)
            assertEquals(u,hit.relativeU,1e-5)
            assertEquals(y,hit.localY,1e-5)
        }
    }

    @Test fun aSharedBoundaryKeepsThePreviousReceiverOnAnExactTie() {
        val byId=mapOf(ShellWorkspaceId(1) to tracks[0],ShellWorkspaceId(2) to tracks[1])
        val point=viewport.trackPoint(.3,tracks[1].height/2,0.0,tracks[1]).position
        assertEquals(ShellWorkspaceId(2),viewport.closestTrack(point,byId,ShellWorkspaceId(2))!!.workspace)
        assertEquals(ShellWorkspaceId(1),viewport.closestTrack(point,byId,ShellWorkspaceId(1))!!.workspace)
    }

    @Test fun navigationAndThickEnvelopeChecksRemainActive() {
        val reference=ShellPose(Vector3.ZERO)
        val rect=ShellRect(0.0,0.0,.5,.3)
        val track=tracks[1]
        assertEquals(0.0,viewport.navigate(rect,0.0,0.0,reference,track)!!,1e-9)
        val focus=viewport.navigate(rect,0.0,2.0,reference,track)!!
        assertTrue(focus in .1..1.9)
        assertTrue(viewport.project(rect,0.0,focus,reference,track)!!.comfortable)
        val first=viewport.project(rect,0.0,0.0,reference,track)!!
        val other=viewport.project(rect,1.0,0.0,reference,track)!!
        assertTrue(viewport.intersects(first,rect,first,rect))
        assertFalse(viewport.intersects(first,rect,other,rect))
        assertNull(viewport.project(rect.copy(width=-1.0),0.0,0.0,reference,track))
    }
}
