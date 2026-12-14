package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Keep both the shapes published to CollisionComponent and their backing mesh/offset resources alive. */
internal class PlacementHitShape private constructor() : AutoCloseable {
    private val owned = mutableListOf<AutoCloseable>()
    val shapes = mutableListOf<ShapeResource>()

    override fun close() { for (i in owned.indices.reversed()) owned[i].close() }
    private fun shape(value: ShapeResource) = value.also { owned.add(it); it.toGlobal() }
    private fun box(size: Vector3, at: Vector3) {
        val base = shape(ShapeResource.createBox(size))
        shapes += if (at == Vector3.ZERO) base else shape(base.offsetByTranslation(at))
    }
    private fun disk(center: Vector3, scale: Float, radius: Float, low: Float, high: Float) {
        val vertices = List(2 * SIDES) { i ->
            val radial = ring[i % SIDES] * radius
            val point = Vector3(radial.x, if (i < SIDES) low else high, radial.z)
            (point - center) * scale
        }
        convex(vertices,diskIndices,"table-pick")
    }

    private fun convex(vertices: List<Vector3>, indices: List<Int>, name: String) {
        val mesh = MeshResource.createWithMeshModel(MeshModel(vertices, indices), name = name)
        owned.add(mesh); mesh.toGlobal()
        shapes += shape(ShapeResource.createConvexMesh(mesh))
    }

    /** Two narrow sloping straps leave the triangle above the frame open to pointing through. */
    private fun boardStrap(center: Vector3, scale: Float, left: Boolean) {
        val vertices = List(8) { i ->
            val pin = if (left) i >= 4 else i < 4
            val x = if (pin) 0f else if (left) -.26f else .26f
            val y = (if (pin) 1.815f else 1.630f) + (if (i and 2 == 0) -.005f else .005f)
            (Vector3(x,y,if (i and 1 == 0) .00067f else .00661f) - center) * scale
        }
        convex(vertices,strapIndices,"board-strap-pick")
    }

    companion object {
        private const val SIDES = 16
        private val strapIndices = listOf(0,1,3, 0,3,2, 4,6,7, 4,7,5, 0,4,5, 0,5,1,
            2,3,7, 2,7,6, 0,2,6, 0,6,4, 1,5,7, 1,7,3)
        private val ring by lazy { List(SIDES) { i -> val a = i * 2 * PI / SIDES; Vector3(cos(a).toFloat(),0f,sin(a).toFloat()) } }
        private val diskIndices by lazy { buildList {
            for (i in 1 until SIDES-1) addAll(listOf(0,i,i+1,SIDES,SIDES+i+1,SIDES+i))
            for (i in 0 until SIDES) {
                val j = (i+1) % SIDES
                addAll(listOf(i,i+SIDES,j, j,i+SIDES,j+SIDES))
            }
        } }
        fun create(kind: DeskPropKind?, widget: DeskWidgetKind?, center: Vector3, half: Vector3, scale: Float): PlacementHitShape {
            val hit = PlacementHitShape()
            fun authoredBox(min: Vector3,max: Vector3) = hit.box((max-min)*scale, ((max+min)*.5f-center)*scale)
            try {
                when(kind) {
                    null -> if (widget == DeskWidgetKind.AUDIO_VISUALIZER) {
                        // The outer travelling rings and translucent light have no solid body.
                        hit.disk(center, scale, AudioDiscShape.meterPickRadiusM, AudioDiscShape.meterFootM,
                            AudioDiscShape.meterRestTopM)
                        hit.disk(center, scale, AudioDiscShape.corePickRadiusM, AudioDiscShape.corePickBottomM,
                            AudioDiscShape.corePickTopM)
                    } else hit.box(half*(2f*scale),Vector3.ZERO)
                    DeskPropKind.TABLE -> {
                        hit.disk(center,scale,.46774f,.742f,TABLETOP_Y)
                        hit.disk(center,scale,.2323f,.726f,.762f)
                        hit.disk(center,scale,.0179f,.025f,.727f)
                        hit.disk(center,scale,.21486f,0f,.028f)
                    }
                    DeskPropKind.BLACKBOARD -> {
                        // The slate is recessed. Only the narrow rim and chalk tray project in front of it.
                        authoredBox(Vector3(-.5f,.895344f,-.0325f),Vector3(.5f,1.645344f,BlackboardGeometry.WRITING_Z))
                        authoredBox(Vector3(-.5f,.895344f,BlackboardGeometry.WRITING_Z),Vector3(.5f,.927019f,0f))
                        authoredBox(Vector3(-.5f,1.613669f,BlackboardGeometry.WRITING_Z),Vector3(.5f,1.645344f,0f))
                        for (x in listOf(-.5f,.468325f))
                            authoredBox(Vector3(x,.927019f,BlackboardGeometry.WRITING_Z),Vector3(x+.031675f,1.613669f,0f))
                        authoredBox(Vector3(-.43284f,.908714f,0f),Vector3(.43284f,.919568f,.051603f))
                        hit.boardStrap(center,scale,true)
                        hit.boardStrap(center,scale,false)
                        authoredBox(Vector3(-.015f,1.777f,BlackboardGeometry.BACK_Z),Vector3(.015f,1.821364f,.026471f))
                    }
                }
                return hit
            } catch (failure: Throwable) { hit.close(); throw failure }
        }
    }
}
