package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

class ModelHitTriangleTest {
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
