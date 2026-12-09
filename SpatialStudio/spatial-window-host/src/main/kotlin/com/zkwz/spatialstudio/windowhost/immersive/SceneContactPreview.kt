package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.Color
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One Stage mesh for the currently held prop, including simultaneous wall and floor contact. */
internal class SceneContactPreview(scene: ImmersiveScene) : AutoCloseable {
    private val ink = ContactDotInk.texture()
    private val surface = StageEffectMesh(scene, this, "scene-contact-dots", 0L,
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTexture(ink)
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(false)
            toGlobal()
        })
    private val positions = ArrayList<Vector3>()
    private val coordinates = ArrayList<Vector2>()
    private val triangles = ArrayList<Int>()
    private var lastSource: SceneSurfaceSource? = null
    private var lastFloor: SceneContactPatch? = null
    private var lastWall: SceneContactPatch? = null
    private var lastFrame = 0L

    fun present(drag: ScenePropDrag, now: Long) = present(drag.source,drag.floorPatch,drag.wallPatch,now)
    fun present(preview: PropContactPreview, now: Long) = present(preview.source,
        preview.patch.takeIf { it.face == SceneFace.FLOOR }, preview.patch.takeIf { it.face == SceneFace.WALL }, now)

    private fun present(source: SceneSurfaceSource, floor: SceneContactPatch?, wall: SceneContactPatch?, now: Long) {
        // Surface transitions are immediate; sliding only uploads a new mesh for meaningful motion.
        val changedFaces = lastSource !== source || (floor == null) != (lastFloor == null) || (wall == null) != (lastWall == null)
        if (!changedFaces && (now - lastFrame < UPDATE_NS || (samePatch(lastFloor, floor) && samePatch(lastWall, wall)))) return
        lastSource = source
        lastFloor = floor
        lastWall = wall
        lastFrame = now
        positions.clear(); coordinates.clear(); triangles.clear()
        if (floor != null) append(source, floor)
        if (wall != null) append(source, wall)
        if (positions.isNotEmpty()) surface.replace(MeshModel(positions, triangles, uv0 = coordinates))
        surface.entity.enabled = positions.isNotEmpty()
    }

    private fun samePatch(previous: SceneContactPatch?, next: SceneContactPatch?): Boolean {
        if (previous == next) return true
        if (previous == null || next == null || abs(previous.radius - next.radius) >= .01f) return false
        val shift = next.center - previous.center
        return Vector3.dot(shift, shift) < .012f * .012f && Vector3.dot(previous.normal, next.normal) > .999f
    }

    private fun append(source: SceneSurfaceSource, patch: SceneContactPatch) {
        val (face, center, normal, radius) = patch
        val x = if (face == SceneFace.WALL) Vector3.cross(UP, normal).normalize()
            else (RIGHT - normal * normal.x).normalize()
        val y = Vector3.cross(normal, x)
        // The lattice is fixed in the Stage, not dragged under the object. Use coarser spacing for large props.
        val stride = maxOf(.075f, radius / 6f)
        val u = Vector3.dot(center, x)
        val v = Vector3.dot(center, y)
        val outward = normal * SAMPLE_DEPTH
        val direction = normal * -1f
        val offset = normal * .003f
        val halfX = x * HALO_RADIUS
        val halfY = y * HALO_RADIUS
        val diagonal = halfX + halfY
        val cross = halfX - halfY
        val radiusSquared = radius * radius
        for (row in ceil((v - radius) / stride).toInt()..floor((v + radius) / stride).toInt()) {
            val dy = row * stride - v
            val rowStart = center + y * dy + outward
            for (column in ceil((u - radius) / stride).toInt()..floor((u + radius) / stride).toInt()) {
                val dx = column * stride - u
                val radiusFraction = (dx * dx + dy * dy) / radiusSquared
                if (radiusFraction >= 1f) continue
                val intensity = 1f - smoothStep(.05f, 1f, radiusFraction)
                val level = (intensity * ContactDotInk.LEVELS).roundToInt()
                if (level == 0) continue
                // Reuse the collision source for each dot; do not project an infinite rectangle
                // across a wall edge, mesh hole, or onto a neighbouring surface with a different normal.
                val hit = source.hit(face, rowStart + x * dx, direction, 2f * SAMPLE_DEPTH) ?: continue
                if (Vector3.dot(normal, hit.normal) < .97f) continue
                appendDot(hit.point + offset, diagonal, cross, level)
            }
        }
    }

    private fun appendDot(center: Vector3, diagonal: Vector3, cross: Vector3, level: Int) {
        val start = positions.size
        positions.add(center - diagonal); positions.add(center + cross)
        positions.add(center + diagonal); positions.add(center - cross)
        ContactDotInk.addUv(coordinates, level)
        triangles.add(start); triangles.add(start + 1); triangles.add(start + 2)
        triangles.add(start); triangles.add(start + 2); triangles.add(start + 3)
    }

    fun hide() {
        if (lastFloor == null && lastWall == null) return
        surface.entity.enabled = false
        lastSource = null
        lastFloor = null
        lastWall = null
    }

    override fun close() {
        surface.close()
        ink.close()
    }

    private companion object {
        const val UPDATE_NS = 40_000_000L
        const val SAMPLE_DEPTH = .035f
        const val HALO_RADIUS = .009f
        val UP = Vector3(0f, 1f, 0f)
        val RIGHT = Vector3(1f, 0f, 0f)
    }
}

/** A sharp white dot plus one soft local halo. No scene capture, postprocess, or texture updates. */
private object ContactDotInk {
    const val LEVELS = 16
    private const val TILE = 24
    private const val WIDTH = TILE * LEVELS

    private val uv = Array(LEVELS) { tile ->
        val left = (tile * TILE + .5f) / WIDTH
        val right = ((tile + 1) * TILE - .5f) / WIDTH
        val low = .5f / TILE
        val high = 1f - low
        listOf(Vector2(left, low), Vector2(right, low), Vector2(right, high), Vector2(left, high))
    }

    fun addUv(out: MutableList<Vector2>, level: Int) {
        val corners = uv[level - 1]
        for (i in corners.indices) out.add(corners[i])
    }

    fun texture(): TextureResource {
        val pixels = IntArray(WIDTH * TILE) { index ->
            val column = index % WIDTH
            val x = 2f * ((column % TILE) + .5f) / TILE - 1f
            val y = 2f * (index / WIDTH + .5f) / TILE - 1f
            val r = sqrt(x * x + y * y)
            val core = 1f - smoothStep(.12f, .27f, r)
            val halo = 1f - smoothStep(.16f, .94f, r)
            val gain = (column / TILE + 1).toFloat() / LEVELS
            Color.argb((255f * gain * (.82f * core + .17f * halo * halo)).roundToInt(), 255, 255, 255)
        }
        val bitmap = Bitmap.createBitmap(pixels, WIDTH, TILE, Bitmap.Config.ARGB_8888)
        return try { TextureResource.create(bitmap).also { it.toGlobal() } } finally { bitmap.recycle() }
    }
}

private fun smoothStep(from: Float, to: Float, value: Float): Float {
    val t = ((value - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
