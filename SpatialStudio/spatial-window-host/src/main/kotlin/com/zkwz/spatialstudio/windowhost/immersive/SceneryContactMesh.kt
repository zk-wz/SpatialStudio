package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ResourceLoadingException
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Structural render meshes in the deployed SpatialSystemEnv bundles. Names select the asset,
 * never a hit: sky domes, clouds, shadows, water cards, foliage and unknown assets have no surface. */
private fun isStructure(scene: String, entity: Entity): Boolean {
    val n = entity.getName()
    return when (scene) {
        "ArtGallery" -> n.startsWith("SM_PicoGallery_") && n.length == "SM_PicoGallery_000".length && n.takeLast(3).all(Char::isDigit)
        "MinimalistBlack" -> n.startsWith("b_jijian_wall_")
        "CoastalRetreat" -> n.startsWith("b_hbbs_kuangjia") || n == "b_hbbs_louti_01_m" ||
            n == "m_hbbs_ditan_01_m" || n == "m_hbbs_shadi_01_m" || n.startsWith("m_hbbs_rock_")
        "BeachfrontCinema" -> n.startsWith("b_guanying_taijie") || n == "e_guanying_beach_m_2" || n.startsWith("r_guanying_rock_")
        "HeiduMountain" -> n.startsWith("g_heidushan_dimian_") || n.startsWith("r_heidushan_rock_")
        "MadagascarIsland" -> n.startsWith("m_mada_ground_") || n.startsWith("e_mada_ground_")
        "Seychelles" -> n.startsWith("r_saisheer_rock_") || n == "g_saisheer_dibiao_02" ||
            (n == "Mesh" || n == "Mesh_001") && entity.getParent()?.getName()?.startsWith("g_saisheer_dibiao_") == true
        "XiataAncientPath" -> n.startsWith("g_xiata_dibiao_") || n.startsWith("g_xiata_dimian") || n == "r_xiata_rock_01_m"
        "YangShuo" -> n.startsWith("g_yangshuo_ground_") || n.startsWith("g_yangshuo_dibiao_") ||
            n.startsWith("r_yangshuo_shitou_") || n == "m_yangshuo_zhufa_02_jm1"
        else -> false
    }
}

/** Arrays come from the attached ModelComponent's actual indexed MeshResource. The loader still
 * exclusively owns the detached hierarchy until this structured readback returns (also on cancel). */
internal class SceneryMeshPart(val entity: Entity, val positions: FloatArray, val indices: IntArray)

internal suspend fun readSceneryParts(scene: String, renderables: List<Entity>): List<SceneryMeshPart> {
    val inputs = ArrayList<Pair<Entity, MeshResource>>()
    for (entity in renderables) {
        if (!entity.enabled || !isStructure(scene, entity)) continue
        val model = entity.components[ModelComponent::class.java] ?: continue
        if (model.isVisible && model.meshInstances == null) inputs += entity to model.mesh
    }
    return withContext(Dispatchers.Default) {
        buildList {
            for ((entity, mesh) in inputs) {
                ensureActive()
                // An unsupported firmware readback is not an environment-load failure.
                val part = try { readMesh(entity, mesh) }
                    catch (_: UnsupportedOperationException) { null }
                    catch (_: ResourceLoadingException) { null }
                if (part != null) add(part)
            }
        }
    }
}

private fun readMesh(entity: Entity, mesh: MeshResource): SceneryMeshPart? {
    if (!mesh.valid || mesh.isDynamic() || mesh.hasSkeleton() || mesh.getBlendShapeNames().isNotEmpty()) return null
    val indices = mesh.getTriangleIndices()
    if (indices.isEmpty()) return null
    val p = mesh.getPositions()
    if (p.isEmpty()) return null
    // Importers need not encode outward faces with the same winding. When available, use authored
    // normals only for the sign; contact always uses the flat triangle, not a smoothed lighting normal.
    mesh.getNormals()?.let { normals ->
        for (i in indices.indices step 3) {
            val a = indices[i] * 3; val b = indices[i+1] * 3; val c = indices[i+2] * 3
            val ux = p[b]-p[a]; val uy = p[b+1]-p[a+1]; val uz = p[b+2]-p[a+2]
            val vx = p[c]-p[a]; val vy = p[c+1]-p[a+1]; val vz = p[c+2]-p[a+2]
            val dot = (uy*vz-uz*vy)*(normals[a]+normals[b]+normals[c]) +
                (uz*vx-ux*vz)*(normals[a+1]+normals[b+1]+normals[c+1]) +
                (ux*vy-uy*vx)*(normals[a+2]+normals[b+2]+normals[c+2])
            if (dot < 0f) { val swap = indices[i+1]; indices[i+1] = indices[i+2]; indices[i+2] = swap }
        }
    }
    return SceneryMeshPart(entity, p, indices)
}

private class PlacedMesh(val part: SceneryMeshPart, val origin: Vector3, val dx: Vector3, val dy: Vector3, val dz: Vector3)

/** Capture the complete mesh-local → Stage placement-owner affine basis on Main, *after* attaching
 * the scene and applying its eye-height offset. Transform and index only owned arrays off Main. */
internal suspend fun indexScenery(parts: List<SceneryMeshPart>, owner: Entity): SceneryContactMesh? {
    if (parts.isEmpty()) return null
    val placed = parts.map { part ->
        val entity = part.entity
        val origin = entity.convertPositionTo(Vector3.ZERO, owner)
        val dx = entity.convertPositionTo(Vector3(1f, 0f, 0f), owner) - origin
        val dy = entity.convertPositionTo(Vector3(0f, 1f, 0f), owner) - origin
        val dz = entity.convertPositionTo(Vector3(0f, 0f, 1f), owner) - origin
        PlacedMesh(part, origin, dx, dy, dz)
    }
    return withContext(Dispatchers.Default) {
        val trees = ArrayList<SceneryTriangles>(placed.size)
        for (item in placed) {
            ensureActive()
            val part = item.part; val origin = item.origin; val dx = item.dx; val dy = item.dy; val dz = item.dz
            val p = part.positions
            for (i in p.indices step 3) {
                val x = p[i]; val y = p[i+1]; val z = p[i+2]
                p[i] = origin.x + dx.x*x + dy.x*y + dz.x*z
                p[i+1] = origin.y + dx.y*x + dy.y*y + dz.y*z
                p[i+2] = origin.z + dx.z*x + dy.z*y + dz.z*z
            }
            val mirrored = dx.x*(dy.y*dz.z-dy.z*dz.y) + dx.y*(dy.z*dz.x-dy.x*dz.z) + dx.z*(dy.x*dz.y-dy.y*dz.x) < 0f
            trees += SceneryTriangles(p, part.indices, mirrored, coroutineContext)
        }
        SceneryContactMesh(trees)
    }
}

internal class SceneryContactMesh(private val meshes: MutableList<SceneryTriangles>) : SceneSurfaceSource, AutoCloseable {
    val meshCount get() = meshes.size
    override fun ready(face: SceneFace) = meshes.isNotEmpty()
    override fun hit(face: SceneFace, origin: Vector3, direction: Vector3, distance: Float): SceneSurfaceHit? {
        val ray = SceneryRay(face, origin, direction, distance)
        for (mesh in meshes) mesh.cast(ray)
        val normal = ray.normal ?: return null
        return SceneSurfaceHit(origin + direction * ray.distance, normal)
    }
    override fun close() = meshes.clear()
}
