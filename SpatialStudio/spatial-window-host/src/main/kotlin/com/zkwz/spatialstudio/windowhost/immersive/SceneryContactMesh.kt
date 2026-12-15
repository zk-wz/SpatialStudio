package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ResourceLoadingException
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Names select the supported mesh's role, never a hit. Decorative assets have no surface. */
internal enum class SceneryRole { STRUCTURE, FLOOR, TERRAIN, ROCK }

internal fun sceneryRole(scene: String, n: String, parentName: String? = null): SceneryRole? {
    return when (scene) {
        "ArtGallery" -> when {
            // Despite their names these are the actual broad floor/step receivers in the
            // published Gallery asset. The remaining shadow mesh is not a walkable floor.
            n == "SM_PicoGallery_001_shadow_01" || n == "SM_PicoGallery_002_shadow_01" ||
                n == "SM_PicoGallery_007_shadow_01" -> SceneryRole.FLOOR
            n.startsWith("SM_PicoGallery_") && n.length == "SM_PicoGallery_000".length &&
                n.takeLast(3).all(Char::isDigit) -> SceneryRole.STRUCTURE
            else -> null
        }
        "MinimalistBlack" -> SceneryRole.STRUCTURE.takeIf { n.startsWith("b_jijian_wall_") }
        "CoastalRetreat" -> when {
            n == "m_hbbs_shadi_01_m" -> SceneryRole.TERRAIN
            n.startsWith("m_hbbs_rock_") -> SceneryRole.ROCK
            n.startsWith("b_hbbs_kuangjia") || n == "b_hbbs_louti_01_m" || n == "m_hbbs_ditan_01_m" -> SceneryRole.STRUCTURE
            else -> null
        }
        "BeachfrontCinema" -> when {
            n == "e_guanying_beach_m_2" -> SceneryRole.TERRAIN
            n.startsWith("r_guanying_rock_") -> SceneryRole.ROCK
            n.startsWith("b_guanying_taijie") -> SceneryRole.STRUCTURE
            else -> null
        }
        "HeiduMountain" -> when {
            n.startsWith("g_heidushan_dimian_") -> SceneryRole.TERRAIN
            n.startsWith("r_heidushan_rock_") -> SceneryRole.ROCK
            else -> null
        }
        "MadagascarIsland" -> SceneryRole.TERRAIN.takeIf { n.startsWith("m_mada_ground_") || n.startsWith("e_mada_ground_") }
        "Seychelles" -> when {
            n.startsWith("r_saisheer_rock_") -> SceneryRole.ROCK
            n == "g_saisheer_dibiao_02" || (n == "Mesh" || n == "Mesh_001") &&
                parentName?.startsWith("g_saisheer_dibiao_") == true -> SceneryRole.TERRAIN
            else -> null
        }
        "XiataAncientPath" -> when {
            n.startsWith("g_xiata_dibiao_") || n.startsWith("g_xiata_dimian") -> SceneryRole.TERRAIN
            n == "r_xiata_rock_01_m" -> SceneryRole.ROCK
            else -> null
        }
        "YangShuo" -> when {
            n.startsWith("g_yangshuo_ground_") || n.startsWith("g_yangshuo_dibiao_") -> SceneryRole.TERRAIN
            n.startsWith("r_yangshuo_shitou_") -> SceneryRole.ROCK
            n == "m_yangshuo_zhufa_02_jm1" -> SceneryRole.STRUCTURE
            else -> null
        }
        else -> null
    }
}

/** Arrays come from the attached ModelComponent's actual indexed MeshResource. The loader still
 * exclusively owns the detached hierarchy until this structured readback returns (also on cancel). */
internal class SceneryMeshPart(val entity: Entity, val positions: FloatArray, val indices: IntArray,
    val role: SceneryRole)

internal suspend fun readSceneryParts(scene: String, renderables: List<Entity>): List<SceneryMeshPart> {
    val inputs = ArrayList<Triple<Entity, MeshResource, SceneryRole>>()
    for (entity in renderables) {
        if (!entity.enabledInHierarchy) continue
        val role = sceneryRole(scene, entity.getName(), entity.getParent()?.getName()) ?: continue
        val model = entity.components[ModelComponent::class.java] ?: continue
        if (model.isVisible && model.meshInstances == null) inputs += Triple(entity, model.mesh, role)
    }
    return withContext(Dispatchers.Default) {
        buildList {
            for ((entity, mesh, role) in inputs) {
                ensureActive()
                // An unsupported firmware readback is not an environment-load failure.
                val part = try { readMesh(entity, mesh, role) }
                    catch (_: UnsupportedOperationException) { null }
                    catch (_: ResourceLoadingException) { null }
                if (part != null) add(part)
            }
        }
    }
}

private fun readMesh(entity: Entity, mesh: MeshResource, role: SceneryRole): SceneryMeshPart? {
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
    return SceneryMeshPart(entity, p, indices, role)
}

private class PlacedMesh(val part: SceneryMeshPart, val origin: Vector3, val dx: Vector3, val dy: Vector3, val dz: Vector3) {
    val mirrored = dx.x*(dy.y*dz.z-dy.z*dz.y) + dx.y*(dy.z*dz.x-dy.x*dz.z) + dx.z*(dy.x*dz.y-dy.y*dz.x) < 0f
}

/** One level for the playable ground, with the original terrain's finite XZ footprint. */
internal class FittedTerrainFloor private constructor(val height: Float, private val terrain: List<SceneryTriangles>) {
    private val top = terrain.maxOf { it.topY }

    fun hit(origin: Vector3, direction: Vector3, distance: Float): SceneSurfaceHit? {
        if (direction.y >= 0f) return null
        val t = (height - origin.y) / direction.y
        if (t !in 0f..distance) return null
        val point = origin + direction * t
        // Query the genuine upward-facing triangles only for coverage, not for contact height.
        val footprint = SceneryRay(SceneFace.FLOOR, Vector3(point.x, top, point.z), DOWN, Float.POSITIVE_INFINITY)
        for (mesh in terrain) mesh.cast(footprint)
        return if (footprint.normal == null) null else SceneSurfaceHit(Vector3(point.x, height, point.z), UP)
    }

    companion object {
        private val DOWN = Vector3(0f, -1f, 0f)
        private val UP = Vector3(0f, 1f, 0f)

        /** Fit once at the authored observation origin. Equal-area local samples prevent distant
         * background terrain from overwhelming the ground where the user actually stands. */
        fun fit(terrain: List<SceneryTriangles>, reference: Vector3): FittedTerrainFloor? {
            val heights = ArrayList<Float>(25)
            for (x in -2..2) for (z in -2..2) {
                val ray = SceneryRay(SceneFace.FLOOR,
                    reference + Vector3(x * .5f, 0f, z * .5f), DOWN, Float.POSITIVE_INFINITY)
                for (mesh in terrain) mesh.cast(ray)
                if (ray.normal != null) heights += ray.origin.y - ray.distance
            }
            if (heights.isEmpty()) return null
            heights.sort()
            val middle = heights.size / 2
            val height = if (heights.size % 2 == 0) (heights[middle - 1] + heights[middle]) * .5f else heights[middle]
            return FittedTerrainFloor(height, terrain)
        }
    }
}

/** Capture the complete mesh-local → Stage placement-owner affine basis on Main, *after* attaching
 * the scene and applying its eye-height offset. Transform and index only owned arrays off Main. */
internal suspend fun indexScenery(parts: List<SceneryMeshPart>, owner: Entity, reference: Vector3): SceneryContactMesh? {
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
        val walls = ArrayList<SceneryTriangles>(placed.size)
        val floors = ArrayList<SceneryTriangles>()
        val terrain = ArrayList<SceneryTriangles>()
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
            val tree = SceneryTriangles(p, part.indices, item.mirrored, coroutineContext)
            when (part.role) {
                SceneryRole.TERRAIN -> { walls += tree; terrain += tree }
                SceneryRole.STRUCTURE -> { walls += tree; floors += tree }
                SceneryRole.FLOOR -> floors += tree
                SceneryRole.ROCK -> walls += tree
            }
        }
        SceneryContactMesh(walls, floors, FittedTerrainFloor.fit(terrain, reference), placed.size)
    }
}

internal class SceneryContactMesh(private val walls: MutableList<SceneryTriangles>,
    private val floors: MutableList<SceneryTriangles>,
    private var terrainFloor: FittedTerrainFloor?, val meshCount: Int) : SceneSurfaceSource, AutoCloseable {
    override fun ready(face: SceneFace) = if (face == SceneFace.FLOOR) floors.isNotEmpty() || terrainFloor != null else walls.isNotEmpty()
    override fun hit(face: SceneFace, origin: Vector3, direction: Vector3, distance: Float): SceneSurfaceHit? {
        val ray = SceneryRay(face, origin, direction, distance)
        for (mesh in if (face == SceneFace.FLOOR) floors else walls) mesh.cast(ray)
        if (face == SceneFace.FLOOR) terrainFloor?.hit(origin, direction, ray.distance)?.let { return it }
        val normal = ray.normal ?: return null
        return SceneSurfaceHit(origin + direction * ray.distance, normal)
    }
    override fun close() { terrainFloor = null; floors.clear(); walls.clear() }
}
