package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class OnboardingDragCurveTest {
    private val normal=Vector3(0f,0f,1f)

    @Test fun spatialCurvePreservesEndpointsAndHasVisibleBow() {
        val start=Vector3(0f,-.4f,-1.6f)
        val end=Vector3(.9f,.3f,-1.9f)
        val curve=OnboardingGuideCurve(start,end,normal)
        assertTrue((curve.sample(0f).position-start).length()<.0001f)
        assertTrue((curve.sample(curve.length).position-end).length()<.0001f)
        val chord=end-start
        assertTrue(curve.length>chord.length())
        val center=curve.sample(curve.length/2f).position
        assertTrue(Vector3.cross(center-start,chord.normalize()).length()>.10f)
        assertEquals(1f,curve.sample(curve.length).tangent.length(),.0001f)
    }

    @Test fun depthOnlyPathStillBendsInSpace() {
        val start=Vector3(0f,0f,-1.4f)
        val end=Vector3(0f,0f,-2.4f)
        val curve=OnboardingGuideCurve(start,end,normal)
        val center=curve.sample(curve.length/2f).position
        assertTrue(kotlin.math.abs(center.x)>.08f)
        assertTrue(curve.length>(end-start).length())
    }

    @Test fun distanceChangesDashCountNotPitch() {
        val short=OnboardingGuideCurve(Vector3.ZERO,Vector3(.6f,.2f,-.1f),normal)
        val long=OnboardingGuideCurve(Vector3.ZERO,Vector3(1.8f,.6f,-.3f),normal)
        val appearance=OnboardingDragAppearance
        val small=appearance.dashCenters(short.length)
        val large=appearance.dashCenters(long.length)
        assertTrue(large.size>small.size)
        assertEquals(small,large.take(small.size))
        for(curve in listOf(short,long)) {
            val marks=appearance.dashCenters(curve.length)
            for((a,b) in marks.zipWithNext()) {
                assertEquals(appearance.pitch,b-a,.00001f)
                // Small chord deficit is expected on a curved path; each arc interval stays fixed.
                assertEquals(appearance.pitch,(curve.sample(b).position-curve.sample(a).position).length(),.001f)
            }
            assertTrue(marks.last()+appearance.DashLength/2f<=curve.length-appearance.HeadReserve+.00001f)
        }
    }
    @Test fun viewingDistanceUsesOrdinaryWindowScaleAndCompensatedArcLength() {
        val viewer=Vector3.ZERO
        val near=OnboardingGuideCurve(Vector3(-.5f,0f,-1.75f),Vector3(.5f,0f,-1.75f),normal)
        val far=OnboardingGuideCurve(Vector3(-.5f,0f,-5f),Vector3(.5f,0f,-5f),normal)
        val a=near.distanceMetric(viewer)
        val b=far.distanceMetric(viewer)
        assertEquals(near.length,far.length,.001f)
        assertTrue(a.length>b.length)
        assertTrue(OnboardingDragAppearance.dashCount(a.length)>OnboardingDragAppearance.dashCount(b.length))
        for((curve,metric) in listOf(near to a,far to b)) {
            assertTrue((metric.sample(0f).position-curve.start).length()<.0001f)
            assertTrue((metric.sample(metric.length).position-curve.end).length()<.0001f)
            val center=metric.sample(metric.length/2f).position
            assertEquals(ModelWindowPlacement.poseScale(center.length()),metric.scaleAt(center),.00001f)
            val marks=OnboardingDragAppearance.dashCenters(metric.length)
            for((first,second) in marks.zipWithNext()) {
                val start=metric.sample(first).position
                val end=metric.sample(second).position
                val scale=metric.scaleAt((start+end)*.5f)
                assertEquals(OnboardingDragAppearance.pitch,(end-start).length()/scale,.002f)
            }
        }
    }

    @Test fun ringRadiusStaysOnTargetButInkUsesOrdinaryWindowScale() {
        val style=OnboardingRingAppearance
        val diameter=.12f
        for(distance in listOf(1.75f,3f,5f,10f)) {
            val ratio=style.strokeRatio(diameter,distance)
            assertEquals(style.TextureRadius,style.radialPosition(style.TextureRadius,ratio),.00001f)
            val ink=diameter*(style.radialPosition(style.TextureRadius+.01f,ratio)-style.TextureRadius)
            assertEquals(.01f*style.ReferenceDiameter*ModelWindowPlacement.poseScale(distance),ink,.00001f)
            val bucket=style.meshRatio(ratio)
            assertTrue(kotlin.math.abs(bucket/ratio-1f)<.017f)
        }
    }

    @Test fun movingDashesAdvanceAtFixedSpeedAndKeepTheirPitch() {
        val appearance=OnboardingDragAppearance
        val t0=100_000_000L
        val t1=600_000_000L
        val offset0=appearance.travelOffset(t0)
        val offset1=appearance.travelOffset(t1)
        assertEquals(appearance.TravelSpeed*.5f,offset1-offset0,.00001f)
        for(length in listOf(.8f,2f)) {
            val before=appearance.dashCenters(length,offset0)
            val after=appearance.dashCenters(length,offset1)
            assertEquals(appearance.TravelSpeed*.5f,after.first()-before.first(),.00001f)
            for((a,b) in after.zipWithNext())assertEquals(appearance.pitch,b-a,.00001f)
            assertTrue(after.last()+appearance.DashLength/2f<=length-appearance.HeadReserve+.00001f)
        }
    }

    @Test fun repeatingPatternWrapsWithoutMovingTheDestination() {
        val appearance=OnboardingDragAppearance
        val length=1.2f
        val epsilon=.0001f
        val atEnd=appearance.dashCenters(length,appearance.pitch-epsilon)
        val atStart=appearance.dashCenters(length,epsilon)
        for((a,b) in atEnd.zip(atStart.drop(1)))assertEquals(2f*epsilon,b-a,.00001f)
    }
}
