package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlin.math.hypot

/** Stage feedback only. Both leaves are deliberately free of collision and input components. */
internal class PassthroughBrush(private val scene: ImmersiveScene, family: PassthroughDrawing) : AutoCloseable {
    private val tip = Entity().also { it.enabled = false; scene.owner.addChild(it) }
    private val trail = Entity().also { it.enabled = false; scene.owner.addChild(it) }
    private val tipLayer = scene.drawLayers.register(tip, family) { 1L }
    private val trailLayer = scene.drawLayers.register(trail, family) { 0L }
    private val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(.12f, .86f, 1f, 1f))
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthTest(false)
        setDepthWrite(false)
        toGlobal()
    }
    private val tipMesh = MeshResource.createSphere(.007f).also { it.toGlobal() }
    private val tipTransform = checkNotNull(tip.components.get<TransformComponent>())
    private var trailMesh: MeshResource? = null

    init { tip.components.set(ModelComponent(tipMesh, material)) }

    fun moveTip(point: Vector3?, pressed: Boolean = false) {
        if (point != null && tipTransform.position != point) tipTransform.position = point
        val scale = if (pressed) 1.5f else 1f
        if (tipTransform.scaleVector.x != scale) tipTransform.scaleVector = Vector3(scale)
        if (tip.enabled != (point != null)) tip.enabled = point != null
    }

    fun updateTrail(points: List<Vector3>, eye: Vector3) {
        if (points.size < 2) return
        val vertices = ArrayList<Vector3>(points.size * 2)
        val indices = ArrayList<Int>((points.size - 1) * 6)
        var side = Vector3(.002f, 0f, 0f)
        for (index in points.indices) {
            val point = points[index]
            val tangent = points[minOf(index + 1, points.lastIndex)] - points[maxOf(index - 1, 0)]
            val ray = point - eye
            val cross = Vector3(tangent.y * ray.z - tangent.z * ray.y, tangent.z * ray.x - tangent.x * ray.z,
                tangent.x * ray.y - tangent.y * ray.x)
            val length = hypot(hypot(cross.x, cross.y), cross.z)
            if (length > .000001f) side = cross * (.002f / length)
            vertices.add(point - side)
            vertices.add(point + side)
            if (index == 0) continue
            val at = 2 * index
            indices.add(at - 2); indices.add(at - 1); indices.add(at)
            indices.add(at); indices.add(at - 1); indices.add(at + 1)
        }
        val model = MeshModel(vertices, indices)
        val current = trailMesh
        val component = trail.components.get<ModelComponent>()
        if (current != null && current.replaceWithMeshModel(model)) {
            checkNotNull(component).mesh = current
        } else {
            val next = MeshResource.createWithMeshModel(model, name = "passthrough-brush-stroke").also { it.toGlobal() }
            try {
                if (component == null) trail.components.set(ModelComponent(next, material)) else component.mesh = next
            } catch (failure: Exception) {
                next.close()
                throw failure
            }
            trailMesh = next
            current?.close()
        }
        scene.drawLayers.refresh(trail)
        trail.enabled = true
    }

    fun hideTrail() { trail.enabled = false }

    override fun close() {
        trailLayer.close()
        tipLayer.close()
        trail.destroy()
        tip.destroy()
        trailMesh?.close()
        tipMesh.close()
        material.close()
    }
}
