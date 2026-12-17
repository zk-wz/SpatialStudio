package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ShellCanopySurfaceTest {
    private val preferences=DesktopPreferences()
    private val surface=preferences.canopySurface
    private fun dot(a: Vector3,b: Vector3)=(a.x*b.x+a.y*b.y+a.z*b.z).toDouble()
    private fun length(a: Vector3)=sqrt(dot(a,a))

    @Test fun snapProjectionUsesTheFirstIntersectionOfTheFold() {
        val folded = DesktopPreferences(canopyVerticalBendDegrees = 200f).canopySurface
        val v = (folded.topRow - .5) * folded.step
        val point = folded.point(0.0, v)
        val eye = point + Vector3(0f, 0f, 3f)
        val ray = ShellSnapRay(eye, point.x.toDouble(), point.y.toDouble(), point.z.toDouble() - 1.0,
            folded.radius, 1.0)
        val projected = checkNotNull(folded.snapProjection(ray))
        assertEquals(v, projected.v, .001)
        assertEquals(.75, projected.t, .001)
    }

    @Test fun orthogonalEqualSpeedTangentsReplaceEqualEdgesWithoutShearingTheLattice() {
        val epsilon=surface.step*.01
        for(x in -37..37 step 3)for(y in -12..18) {
            val u=x*surface.step;val v=y*surface.step
            val horizontal=surface.point(u+epsilon,v)-surface.point(u-epsilon,v)
            val vertical=surface.point(u,v+epsilon)-surface.point(u,v-epsilon)
            assertEquals(0.0,dot(horizontal,vertical)/(length(horizontal)*length(vertical)),.002)
            assertEquals(1.0,length(horizontal)/length(vertical),.002)
        }
        assertTrue(length(surface.point(surface.step,19*surface.step)-surface.point(0.0,19*surface.step))<surface.step*.9)
    }

    @Test fun wholeExtentCoordinatesRoundTripAtAllSupportedCurvaturesIncludingTheOverhangingTop() {
        assertEquals(-9f,preferences.centralReference(1.6f).compose(ShellPose(surface.point(0.0,0.0))).position.z)
        for(degrees in listOf(100f,110f,150f,200f)) {
            val bent=preferences.copy(canopyVerticalBendDegrees=degrees).canopySurface
            for(x in -38..38 step 2)for(y in -13..19) {
                val u=x*bent.step;val v=y*bent.step
                val actual=bent.coordinates(bent.point(u,v),u+.2*bent.step to v+.2*bent.step)
                assertEquals(u,actual.first,1e-6);assertEquals(v,actual.second,1e-6)
            }
            assertEquals(degrees.toDouble(),(bent.meridianTurn(19*bent.step)-bent.meridianTurn(-13*bent.step))*180/PI,1e-5)
        }
        assertSame(surface,preferences.canopySurface)
        assertNotSame(surface,preferences.copy(canopyVerticalBendDegrees=110f).canopySurface)
    }

    @Test fun defaultSixteenByTenFootprintsStayNearRectangularAcrossTheFullDomain() {
        val s=surface.step
        fun corners(x: Double,y: Double)=listOf(surface.point(x*s,y*s),surface.point((x+16)*s,y*s),
            surface.point(x*s,(y+10)*s),surface.point((x+16)*s,(y+10)*s))
        fun dimensions(p: List<Vector3>)=listOf(length(p[1]-p[0]),length(p[3]-p[2]),length(p[2]-p[0]),length(p[3]-p[1]))
        val centre=dimensions(corners(-8.0,-5.0))
        for(x in -38..22)for(y in -13..9) {
            val p=corners(x.toDouble(),y.toDouble());val lengths=dimensions(p)
            for((e,f) in listOf((p[1]-p[0]) to (p[2]-p[0]),(p[0]-p[1]) to (p[3]-p[1]),
                (p[0]-p[2]) to (p[3]-p[2]),(p[1]-p[3]) to (p[2]-p[3]))) {
                val angle=acos((dot(e,f)/length(e)/length(f)).coerceIn(-1.0,1.0))*180/PI
                assertTrue(angle in 83.9..96.1)
            }
            for((a,b) in listOf(0 to 1,2 to 3)) {
                val average=(lengths[a]+lengths[b])/2
                assertTrue(abs(lengths[a]-lengths[b])/average<.134)
                assertTrue(abs((lengths[a]+lengths[b])/(centre[a]+centre[b])-1)<.079)
            }
        }
    }

    @Test fun theGridStaysOnTheReferenceSurfaceAndInsideTheInitialExtent() {
        val mesh=surface.mesh()
        assertEquals(((76+1)*32+(32+1)*76)*6,mesh.indices.size)
        for(p in mesh.positions) {
            val (u,v)=surface.coordinates(p)
            assertTrue(u>=-38*surface.step-1e-6 && u<=38*surface.step+1e-6)
            assertTrue(v>=-13*surface.step-1e-6 && v<=19*surface.step+1e-6)
            assertEquals(0.0,length(p-surface.point(u,v)),1e-6)
        }
    }

    @Test fun glassGridUsesTheSharedFineLineWidthWithoutChangingReferenceCoordinates() {
        val grid = surface.mesh()
        val interior = (surface.topRow - surface.bottomRow) * 6
        val (left, _) = surface.coordinates(grid.positions[grid.indices[interior + 1]])
        val (right, _) = surface.coordinates(grid.positions[grid.indices[interior + 2]])
        assertEquals(ShellPreviewAppearance.gridLineWidth, abs(right - left), 1e-6)
        grid.positions.forEach { point ->
            val (u, v) = surface.coordinates(point)
            assertEquals(0.0, length(point - surface.point(u, v)), 1e-6)
        }
    }

    @Test fun glassCandidateUsesTheSameCurvedGridAndFullTextureCoordinates() {
        val member = ShellCanopyMember(WindowId("glass"), -7.0, -5.0, 14.0, 10.0)
        val face = surface.previewFace(member)
        assertEquals(15 * 11, face.positions.size)
        assertEquals(14 * 10 * 6, face.indices.size)
        val uv = checkNotNull(face.uv0)
        assertEquals(face.positions.size, uv.size)
        face.positions.zip(uv).forEach { (point, texture) ->
            val u = (member.x + member.width * texture.x) * surface.step
            val v = (member.y + member.height * texture.y) * surface.step
            assertEquals(0.0, length(point - surface.point(u, v)), .00001)
        }
        assertEquals(0f, uv.first().x, 0f)
        assertEquals(0f, uv.first().y, 0f)
        assertEquals(1f, uv.last().x, 0f)
        assertEquals(1f, uv.last().y, 0f)
    }

    @Test fun landingFaceBoundaryFollowsTheFourContinuousCurvedEdges() {
        val member = ShellCanopyMember(WindowId("landing"), -7.0, -5.0, 14.0, 10.0)
        val face = surface.previewFace(member)
        val uv = checkNotNull(face.uv0)
        val boundary = face.positions.zip(uv).filter { (_, texture) ->
            texture.x == 0f || texture.x == 1f || texture.y == 0f || texture.y == 1f
        }
        assertEquals(2 * (14 + 10), boundary.size)
        boundary.forEach { (point, _) ->
            val (u, v) = surface.coordinates(point)
            val edgeDistance = minOf(abs(u - member.x * surface.step),
                abs(u - (member.x + member.width) * surface.step), abs(v - member.y * surface.step),
                abs(v - (member.y + member.height) * surface.step))
            assertEquals(0.0, edgeDistance, 1e-6)
        }
    }

    @Test fun fittedPoseKeepsTheWindowPlanarAndNeverAddsASizeScale() {
        for((x,y) in listOf(-8.0 to -5.0,-38.0 to 9.0,22.0 to -13.0,22.0 to 9.0)) {
            val fit=surface.regionPose(x,y,16.0,10.0)
            assertEquals(1f,fit.scale,0f)
            val normal=fit.rotation.rotateVector(Vector3(0f,0f,1f))
            for(sx in listOf(-1f,1f))for(sy in listOf(-1f,1f)) {
                val p=fit.compose(ShellPose(Vector3(sx*.64f,sy*.4f,0f))).position
                assertEquals(0.0,dot(p-fit.position,normal),1e-6)
            }
        }
    }

    @Test fun balancedRegionAndEdgeDirectionsDetermineLandingIncludingPitchAndYaw() {
        val right=Vector3(1f,0f,0f);val up=Vector3(0f,1f,0f)
        for(degrees in listOf(100f,150f,200f)) {
            val bent=preferences.copy(canopyVerticalBendDegrees=degrees).canopySurface
            for((x,y) in listOf(-8.0 to -5.0,-8.0 to 9.0,-8.0 to -13.0,-38.0 to 9.0,22.0 to 9.0)) {
                val pose=bent.regionPose(x,y,16.0,10.0)
                val expectedCentre=bent.point((x+8)*bent.step,(y+5)*bent.step)
                val displacement=pose.position-expectedCentre
                assertEquals(0.0,dot(displacement,pose.rotation.rotateVector(Vector3(1f,0f,0f))),1e-6)
                assertEquals(0.0,dot(displacement,pose.rotation.rotateVector(Vector3(0f,0f,1f))),1e-6)
                assertEquals(0.0,projectedGapDifference(bent,x,y,16.0,10.0,pose),1e-5)
                val bl=bent.point(x*bent.step,y*bent.step);val br=bent.point((x+16)*bent.step,y*bent.step)
                val tl=bent.point(x*bent.step,(y+10)*bent.step);val tr=bent.point((x+16)*bent.step,(y+10)*bent.step)
                val horizontal=(br-bl)+(tr-tl);val vertical=(tl-bl)+(tr-br)
                val actualRight=pose.rotation.rotateVector(right);val actualUp=pose.rotation.rotateVector(up)
                assertEquals(1.0,dot(actualRight,horizontal)/length(horizontal),1e-6)
                assertEquals(1.0,dot(actualUp,vertical)/length(vertical),1e-6)
                assertEquals(0.0,dot(actualRight,actualUp),1e-6)
                assertEquals(1f,pose.scale,0f)
            }
        }
        val upper=surface.regionPose(-8.0,9.0,16.0,10.0).rotation.rotateVector(up)
        val lower=surface.regionPose(-8.0,-13.0,16.0,10.0).rotation.rotateVector(up)
        assertEquals(17.0596,atan2(upper.z.toDouble(),upper.y.toDouble())*180/PI,.001)
        assertEquals(-8.5138,atan2(lower.z.toDouble(),lower.y.toDouble())*180/PI,.001)
        // A small patch beyond 90° of meridian turn must keep the ordered edge orientation.
        val overhang=preferences.copy(canopyVerticalBendDegrees=200f).canopySurface
        val pose=overhang.regionPose(-1.0,18.0,2.0,1.0)
        assertTrue(pose.rotation.rotateVector(up).y<0f)
    }

    /** Independent ray/plane construction measures signed top-minus-bottom visual margins. */
    private fun projectedGapDifference(bent: ShellCanopySurface,x: Double,y: Double,w: Double,h: Double,pose: ShellPose): Double {
        val eye=Vector3(0f,0f,bent.radius.toFloat())
        val up=pose.rotation.rotateVector(Vector3(0f,1f,0f))
        val normal=pose.rotation.rotateVector(Vector3(0f,0f,1f))
        val distance=dot(pose.position-eye,normal)
        var difference=0.0;var total=0.0
        for(i in 0..4) {
            val upper=bent.point((x+w*i/4)*bent.step,(y+h)*bent.step)-eye
            val lower=bent.point((x+w*i/4)*bent.step,y*bent.step)-eye
            val a=dot(upper,normal);val b=dot(lower,normal)
            val projectedTop=eye+upper*(distance/a).toFloat()
            val projectedBottom=eye+lower*(distance/b).toFloat()
            val weight=a*a/dot(upper,upper)*b*b/dot(lower,lower)
            difference+=weight*(dot(projectedTop-pose.position,up)+dot(projectedBottom-pose.position,up))
            total+=weight
        }
        return difference/total
    }

    @Test fun upperAndLowerRegionsCorrectOppositeVisualBiasWithoutMovingTheReferenceGrid() {
        for((x,y) in listOf(-8.0 to 9.0,22.0 to 9.0,-8.0 to -13.0)) {
            val pose=surface.regionPose(x,y,16.0,10.0)
            val original=pose.copy(position=surface.point((x+8)*surface.step,(y+5)*surface.step))
            val before=projectedGapDifference(surface,x,y,16.0,10.0,original)
            val after=projectedGapDifference(surface,x,y,16.0,10.0,pose)
            assertTrue(abs(before)>.03)
            assertEquals(0.0,after,1e-5)
            val displacement=dot(pose.position-original.position,pose.rotation.rotateVector(Vector3(0f,1f,0f)))
            assertTrue(if(y>0)displacement>0 else displacement<0)
            assertEquals(original.rotation,pose.rotation);assertEquals(original.scale,pose.scale,0f)
        }
    }

    @Test fun gridCornerResizeKeepsItsOppositeReferenceCorner() {
        val member=ShellCanopyMember(WindowId("resize"),4.0,-3.0,14.0,10.0)
        for(dx in listOf(-1,1))for(dy in listOf(-1,1)) {
            val target=ShellCanopyLayout.resizeFromCorner(member,dx,dy,18.0,7.0)
            assertEquals(18.0,target.width,0.0);assertEquals(7.0,target.height,0.0)
            assertEquals(member.x+if(dx<0)member.width else 0.0,target.x+if(dx<0)target.width else 0.0,1e-10)
            assertEquals(member.y+if(dy<0)member.height else 0.0,target.y+if(dy<0)target.height else 0.0,1e-10)
        }
    }

    @Test fun angleButtonsKeepOneHundredToTwoHundredInTenDegreeStops() {
        assertEquals(100f,DesktopPreferences().canopyVerticalBendDegrees,0f)
        val expected=(100..200 step 10).map {it.toFloat()}
        var degrees=100f;val increasing=mutableListOf(degrees)
        while(degrees<200f) {degrees=canopyBendStep(degrees,true);increasing+=degrees}
        assertEquals(expected,increasing)
        assertEquals(200f,canopyBendStep(degrees,true),0f)
        val decreasing=mutableListOf(degrees)
        while(degrees>100f) {degrees=canopyBendStep(degrees,false);decreasing+=degrees}
        assertEquals(expected.reversed(),decreasing)
        assertEquals(100f,canopyBendStep(degrees,false),0f)
        assertEquals(110f,canopyBendStep(105f,true),0f)
        assertEquals(100f,canopyBendStep(105f,false),0f)
    }

    @Test fun canopyControlsKeepTheFullHeightAnchorRegardlessOfTrackSize() {
        val reference=preferences.centralReference(1.6f)
        fun placement(mode: ShellDesktopMode,size: DesktopTrackSize): ShellRegionPlacement {
            val plan=ShellDesktopPlan(0,0,ShellDesktopSnapshot(mode=mode),
                emptyMap(),emptySet(),reference=reference,preferences=preferences.copy(trackSize=size))
            return shellRegionPlacement(plan,.075f,.72f)
        }
        val fullHeight=placement(ShellDesktopMode.TILED,DesktopTrackSize.LARGE)
        assertEquals(-.5625f,fullHeight.bar.y,1e-5f)
        for(size in DesktopTrackSize.entries) {
            assertEquals(fullHeight,placement(ShellDesktopMode.CANOPY,size))
        }
    }
}
