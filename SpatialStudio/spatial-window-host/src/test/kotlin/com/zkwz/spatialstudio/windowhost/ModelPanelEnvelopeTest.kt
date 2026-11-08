package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/** The panel envelope is pure arithmetic over the real target transform; no scene or surface is needed. */
class ModelPanelEnvelopeTest {
    private val eps=.0001f
    private val geometry=ModelGeometry(1200,800,1L,1.2f,.8f)

    private fun corners(geometry: ModelGeometry,position: Vector3,scale: Vector3,rotation: Quat): List<Vector3> {
        val hx=geometry.widthM*scale.x/2f
        val hy=geometry.heightM*scale.y/2f
        return listOf(Vector3(hx,hy,0f),Vector3(hx,-hy,0f),Vector3(-hx,hy,0f),Vector3(-hx,-hy,0f))
            .map {rotation.rotateVector(it)+position}
    }

    private fun assertTightRect(rect: ShellFrameRect,geometry: ModelGeometry,position: Vector3,scale: Vector3,
        rotation: Quat) {
        val points=corners(geometry,position,scale,rotation)
        assertEquals("left",points.minOf {it.x},rect.left,eps)
        assertEquals("right",points.maxOf {it.x},rect.right,eps)
        assertEquals("bottom",points.minOf {it.y},rect.bottom,eps)
        assertEquals("top",points.maxOf {it.y},rect.top,eps)
        for(point in points) assertTrue("every transformed corner stays inside the envelope: $point",
            point.x>=rect.left-eps && point.x<=rect.right+eps && point.y>=rect.bottom-eps && point.y<=rect.top+eps)
    }

    @Test fun rotatedNonUniformScaleCoversEveryCornerTightly() {
        val position=Vector3(.3f,-.2f,.015f)
        val cases=listOf(
            Quat(),
            Quat(Vector3(0f,0f,1f),PI.toFloat()/2f),
            Quat(Vector3(.3f,1f,-.2f).normalize(),.6f),
        )
        for(rotation in cases) for(scale in listOf(Vector3(1.5f,.75f,1f),Vector3(.6f,1.9f,.4f))) {
            val envelope=ModelPanelEnvelope()
            assertNull("no bounds before the target transform is known",envelope.rect)
            assertTrue(envelope.update(geometry,position,scale,rotation))
            assertTightRect(checkNotNull(envelope.rect),geometry,position,scale,rotation)
        }
    }

    @Test fun aQuarterTurnSwapsTheScaledLocalExtents() {
        val position=Vector3(-.1f,.4f,.015f)
        val scale=Vector3(1.5f,.75f,1f)
        val envelope=ModelPanelEnvelope()
        assertTrue(envelope.update(geometry,position,scale,Quat(Vector3(0f,0f,1f),PI.toFloat()/2f)))
        val rect=checkNotNull(envelope.rect)
        // Local X (1.2m*1.5 = 1.8m) now spans Y and local Y (0.8m*0.75 = 0.6m) now spans X.
        assertEquals(1.8f,rect.height,eps)
        assertEquals(.6f,rect.width,eps)
        assertEquals(-.1f,rect.centerX,eps)
        assertEquals(.4f,rect.centerY,eps)
    }

    @Test fun layoutUsesTheFinalTargetAndNotAnIntermediateAnimationFrame() {
        val finalPosition=Vector3(.35f,.1f,.015f)
        val finalScale=Vector3(1.25f,1.25f,1f)
        val rotation=Quat(Vector3(.3f,1f,-.2f).normalize(),.6f)
        val target=ModelPanelEnvelope()
        assertTrue(target.update(geometry,finalPosition,finalScale,rotation))
        val targetRect=checkNotNull(target.rect)
        assertTightRect(targetRect,geometry,finalPosition,finalScale,rotation)

        // Entrance animation samples a smaller scale and a slid position; the target never changes.
        val animated=ModelPanelEnvelope()
        assertTrue(animated.update(geometry,finalPosition+Vector3(0f,-.012f,0f),finalScale*.92f,rotation))
        val midway=checkNotNull(animated.rect)
        assertTrue("an intermediate frame is genuinely a different bound",midway.width<targetRect.width)
        assertTrue(animated.update(geometry,finalPosition,finalScale,rotation))
        assertEquals(targetRect,animated.rect)

        // Once the final target is reached, every remaining animation tick is an O(1) miss.
        val settled=checkNotNull(animated.rect)
        repeat(12) {
            assertFalse("the same target must not rebuild the envelope",
                animated.update(geometry,finalPosition,finalScale,rotation))
        }
    }

    @Test fun equalTargetValuesInFreshInstancesDoNotRebuildTheRect() {
        val envelope=ModelPanelEnvelope()
        val position=Vector3(.2f,-.1f,.015f)
        val scale=Vector3(1f,1f,1f)
        val rotation=Quat(Vector3(0f,1f,0f),.3f)
        assertTrue(envelope.update(geometry,position,scale,rotation))
        val first=checkNotNull(envelope.rect)
        assertFalse(envelope.update(geometry,Vector3(position.x,position.y,position.z),
            Vector3(scale.x,scale.y,scale.z),Quat(rotation.x,rotation.y,rotation.z,rotation.w)))
        val moved=position+Vector3(.05f,0f,0f)
        assertTrue(envelope.update(geometry,moved,scale,rotation))
        val second=checkNotNull(envelope.rect)
        assertEquals(first.left+.05f,second.left,eps)
        assertEquals(first.right+.05f,second.right,eps)
        assertEquals(first.bottom,second.bottom,eps)
        assertEquals(first.top,second.top,eps)
    }

    @Test fun realGeometryChangeRebuildsTheEnvelopeForTheNewPixelExtent() {
        val position=Vector3(0f,0f,.015f)
        val scale=Vector3(1f,1f,1f)
        val rotation=Quat(Vector3(0f,1f,0f),.4f)
        val envelope=ModelPanelEnvelope()
        assertTrue(envelope.update(geometry,position,scale,rotation))
        val narrow=checkNotNull(envelope.rect)
        val wider=ModelGeometry(1600,800,2L,1.6f,.8f)
        assertTrue(envelope.update(wider,position,scale,rotation))
        val broader=checkNotNull(envelope.rect)
        assertTrue(broader.width>narrow.width)
        assertTightRect(broader,wider,position,scale,rotation)
    }
}
