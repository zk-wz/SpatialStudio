package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

class ModelHitTriangleTest {
    @Test fun clippedFanPreservesPhysicalExtentAndBothSidesOfTheDiagonal() {
        val mesh=mutableListOf<ModelHitTriangle.Instance>()
        ModelHitTriangle.appendFan(listOf(
            ModelHitTriangle.Point(.25f,.125f),ModelHitTriangle.Point(.75f,.125f),
            ModelHitTriangle.Point(.75f,.5f),ModelHitTriangle.Point(.25f,.5f)
        ),4f,2f,mesh)
        assertEquals(2,mesh.size)
        assertEquals(1.5,mesh.sumOf {it.width.toDouble()*it.height/2},1e-7)
        assertEquals(setOf(1f to -.75f,-1f to 0f),mesh.map {it.x to it.y}.toSet())
    }

    private class Target {
        var geometry: ModelHitTriangle.Instance?=null
        var enabled=false
    }
    private class Aperture(capacity: Int) : ModelHitTriangle.Pool<Target>(capacity) {
        val targets=mutableSetOf<Target>()
        var visible=false
        var transforms=0
        var switches=0
        val hits get()=targets.filter {visible && it.enabled}.map {it.geometry}
        override fun create()=Target().also {targets.add(it)}
        override fun transform(target: Target,value: ModelHitTriangle.Instance) {
            transforms++
            target.geometry=value
        }
        override fun enable(target: Target,enabled: Boolean) {
            switches++
            target.enabled=enabled
        }
        override fun showGroup(enabled: Boolean) {visible=enabled}
        override fun destroy(target: Target) {targets.remove(target)}
    }

    @Test fun suspensionAndReturnDoNotRestoreTheOtherApertureOrRewriteAnUnchangedLeaf() {
        val a=ModelHitTriangle.Instance(0f,0f,1f,1f,0f)
        val b=a.copy(x=1f)
        val c=a.copy(x=-1f)
        val pool=Aperture(3)
        pool.apply(mutableListOf(a,b))
        val writes=pool.switches
        pool.hide()
        assertTrue(pool.hits.isEmpty())
        pool.apply(mutableListOf(b,a))
        assertEquals(writes,pool.switches)
        assertEquals(2,pool.transforms)
        pool.hide()
        pool.apply(mutableListOf(c,b))
        assertEquals(setOf(c,b),pool.hits.toSet())
        pool.hide()
        pool.apply(mutableListOf(a,b))
        assertEquals(setOf(a,b),pool.hits.toSet())
        assertEquals(3,pool.transforms)
        // Even a subpixel change on resume must replace the old physical edge.
        val narrower=a.copy(width=1f.nextDown())
        pool.hide()
        pool.apply(mutableListOf(narrower,b))
        assertEquals(setOf(narrower,b),pool.hits.toSet())
        assertEquals(4,pool.transforms)
        pool.close()
        assertTrue(pool.targets.isEmpty())
    }

    @Test fun retainedLimitNeverTruncatesLiveClippingAndMatchesAreConsumedOnce() {
        val a=ModelHitTriangle.Instance(0f,0f,1f,1f,0f)
        val b=a.copy(x=1f)
        val c=a.copy(x=2f)
        val pool=Aperture(2)
        pool.apply(mutableListOf(a,b,c))
        assertEquals(setOf(a,b,c),pool.hits.toSet())
        pool.apply(mutableListOf(c,c,a))
        assertEquals(2,pool.hits.count {it==c})
        assertEquals(1,pool.hits.count {it==a})
        assertEquals(4,pool.transforms)
        pool.hide()
        assertEquals(2,pool.targets.size)
        pool.apply(mutableListOf(b))
        assertEquals(listOf(b),pool.hits)
    }
    @Test fun partitionsKeepAreaAndStayInsideOriginalTriangles() {
        val random=Random(137)
        repeat(2000) {
            fun point()=ModelHitTriangle.Point(random.nextFloat()*4-2,random.nextFloat()*4-2)
            val a=point();val b=point();val c=point()
            fun side(p: ModelHitTriangle.Point,q: ModelHitTriangle.Point,r: ModelHitTriangle.Point)=
                (q.x-p.x)*(r.y-p.y)-(q.y-p.y)*(r.x-p.x)
            val signed=side(a,b,c)
            val parts=ModelHitTriangle.partition(a,b,c)
            assertEquals(abs(signed)/2.0,parts.sumOf {it.width.toDouble()*it.height/2},2e-6)
            parts.forEach {part ->
                assertTrue(part.width>0 && part.height>0)
                val cs=cos(part.angle);val sn=sin(part.angle)
                val vertices=listOf(ModelHitTriangle.Point(part.x,part.y),
                    ModelHitTriangle.Point(part.x+part.width*cs,part.y+part.width*sn),
                    ModelHitTriangle.Point(part.x-part.height*sn,part.y+part.height*cs))
                vertices.forEach {p ->
                    for((x,y) in listOf(a to b,b to c,c to a))
                        assertTrue("instance exceeds original triangle a=$a b=$b c=$c part=$part vertex=$p side=${side(x,y,p)*sign(signed)}",side(x,y,p)*sign(signed)>=-3e-6)
                }
            }
        }
    }
    @Test fun degenerateTriangleDoesNotProduceInvalidPhysicsTransforms() {
        val p=ModelHitTriangle.Point(1f,2f)
        assertTrue(ModelHitTriangle.partition(p,p,p).isEmpty())
        assertTrue(ModelHitTriangle.partition(p,ModelHitTriangle.Point(2f,2f),ModelHitTriangle.Point(3f,2f)).isEmpty())
    }
}
