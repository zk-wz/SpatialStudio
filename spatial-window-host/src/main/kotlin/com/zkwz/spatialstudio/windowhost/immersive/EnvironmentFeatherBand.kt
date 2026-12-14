package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3

/** Two contour loops on the measured plane. The GPU interpolates coverage, not vertex opacity on a Portal. */
internal fun environmentFeatherBand(openings: List<EnvironmentCutoutOpening>): MeshModel {
    val vertices = ArrayList<Vector3>()
    val uv = ArrayList<Vector2>()
    val triangles = ArrayList<Int>()
    val clear = Vector2(1f, 0f)
    val solid = Vector2(0f, 0f)
    for (opening in openings) {
        val inner = opening.worldOutline()
        val outer = opening.worldRim(opening.featherWidth)
        val base = vertices.size
        for (i in inner.indices) {
            vertices.add(inner[i]); vertices.add(outer[i])
            uv.add(clear); uv.add(solid)
            val a = base + 2 * i
            val b = base + 2 * ((i + 1) % inner.size)
            triangles.add(a); triangles.add(a + 1); triangles.add(b)
            triangles.add(b); triangles.add(a + 1); triangles.add(b + 1)
        }
    }
    return MeshModel(vertices, triangles, uv0 = uv)
}

/** Update all users before releasing the old resource. The photo portal and its feather share one band. */
internal class EnvironmentApertureMesh(private val name: String) : AutoCloseable {
    private var current: MeshResource? = null

    fun update(data: MeshModel, bind: (MeshResource) -> Unit) {
        val old = current
        if (old != null && old.replaceWithMeshModel(data)) {
            bind(old)
            return
        }
        val next = MeshResource.createWithMeshModel(data, name = name)
        try { next.toGlobal(); bind(next) }
        catch (failure: Exception) { next.close(); throw failure }
        current = next
        old?.close()
    }

    override fun close() { current?.close(); current = null }
}

internal fun Entity.bindApertureMesh(mesh: MeshResource, material: Material) {
    val model = components.get<ModelComponent>()
    if (model == null) components.set(ModelComponent(mesh, material)) else model.mesh = mesh
}
