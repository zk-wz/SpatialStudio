package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class WidgetApertureProjection(val plane: Vector4, val u: Vector4, val v: Vector4)

/** The shader evaluates these covectors in the Stage container, not the opening owner's local space. */
internal class WidgetApertureFrame(ownerToStage: Transform) {
    private val rowsToStage = ownerToStage.toMatrix4().inverse().transpose()

    fun project(o: EnvironmentCutoutOpening, left: Float, bottom: Float, width: Float, height: Float): WidgetApertureProjection {
        val scale = o.presentationScale
        val pivot = o.pivot
        val c = o.center
        fun row(axis: Vector3, min: Float = 0f, size: Float = 1f): Vector4 =
            rowsToStage * Vector4(axis.x / size, axis.y / size, axis.z / size,
                -(axis.x * c.x + axis.y * c.y + axis.z * c.z + min) / size)
        return WidgetApertureProjection(row(o.forward),
            row(o.rotation.rotateVector(Vector3(1f, 0f, 0f)), pivot.x + (left - pivot.x) * scale, width * scale),
            row(o.rotation.rotateVector(Vector3(0f, 1f, 0f)), pivot.y + (bottom - pivot.y) * scale, height * scale))
    }
}

/** Stage and portal instances sample the same measured apertures. Head motion does not upload anything. */
internal class WidgetApertureMaps(owner: Entity, private val materials: WidgetApertureMaterials) : AutoCloseable {
    // The owner is fixed in the full-size SpatialView for this Stage's lifetime. Obtain its transform
    // after attach; later moves of the Stage itself are removed by the shader's render-group root inverse.
    private val frame by lazy(LazyThreadSafetyMode.NONE) { WidgetApertureFrame(owner.convertTransformTo(Transform(), null)) }
    private var shown = emptyList<EnvironmentCutoutOpening>()
    private var tiles = emptyList<Tile>()
    private var firstProjection: WidgetApertureProjection? = null
    private var planes: TextureResource? = null
    private var coverage: TextureResource? = null
    private val raw = TextureCreateOption().apply {
        colorSpace = TextureColorSpace.RAW
        textureEncoding = TextureEncoding.LINEAR
        mipmapMode = TextureMipmapMode.NONE
    }

    private class Tile(opening: EnvironmentCutoutOpening) {
        val inner = opening.roundedOutline
        val outer = offsetBoundary(inner, opening.featherWidth)
        val left = outer.minOf { it.x }
        val bottom = outer.minOf { it.y }
        val width = outer.maxOf { it.x } - left
        val height = outer.maxOf { it.y } - bottom

        fun paint(canvas: Canvas, column: Int, row: Int, path: Path, ink: Paint) {
            val span = (TILE - 1).toFloat()
            val x = column * TILE + .5f
            val y = row * TILE + .5f
            // Follow the same inner/outer vertex pairs as the environment's GPU band. The atlas is
            // rasterised only when shape membership changes; animate the plane transform instead.
            for (step in 0..32) {
                val t = step / 32f
                val grey = (255f * t * t * (3f - 2f * t)).roundToInt()
                ink.color = Color.rgb(grey, grey, grey)
                path.rewind()
                for (i in inner.indices) {
                    val a = outer[i]; val b = inner[i]
                    val px = x + (a.x + (b.x - a.x) * t - left) / width * span
                    val py = y + (a.y + (b.y - a.y) * t - bottom) / height * span
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close(); canvas.drawPath(path, ink)
            }
        }
    }

    fun present(openings: List<EnvironmentCutoutOpening>) {
        if (shown == openings) return
        if (openings.isEmpty()) {
            materials.update(0, null, null, null)
            close()
            return
        }
        val countChanged = shown.size != openings.size
        val rebuild = countChanged || openings.indices.any { !shown[it].sameTile(openings[it]) }
        // Opening zero is sent as uniforms. Animating only that opening must not replace the
        // descriptor texture for the other openings, even when its coverage tile changes.
        val replacePlanes = openings.size > 1 && (countChanged ||
            (1 until openings.size).any { !shown[it].sameProjection(openings[it]) })
        val nextTiles = if (rebuild) openings.map(::Tile) else tiles
        val atlas = if (rebuild) atlas(nextTiles) else coverage!!
        var next: TextureResource? = null
        val first = try {
            val opening = openings.first()
            val projection = firstProjection?.takeIf { shown.first().sameProjection(opening) }
                ?: projection(opening, nextTiles.first())
            val map = when {
                openings.size == 1 -> atlas
                replacePlanes -> descriptors(openings, nextTiles).also { next = it }
                else -> planes
            }
            materials.update(openings.size, map, atlas, projection)
            projection
        } catch (failure: Throwable) {
            next?.close()
            if (rebuild) atlas.close()
            throw failure
        }
        if (replacePlanes || openings.size == 1) {
            planes?.close()
            planes = next
        }
        if (rebuild) { coverage?.close(); coverage = atlas; tiles = nextTiles }
        firstProjection = first
        shown = openings
    }

    private fun atlas(tiles: List<Tile>): TextureResource {
        val cols = ceil(sqrt(tiles.size.toDouble())).toInt()
        val image = Bitmap.createBitmap(cols * TILE, (tiles.size + cols - 1) / cols * TILE, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
            canvas.drawColor(Color.BLACK)
            val path = Path(); val ink = Paint(Paint.ANTI_ALIAS_FLAG)
            tiles.forEachIndexed { i, tile -> tile.paint(canvas, i % cols, i / cols, path, ink) }
            return upload(image)
        } finally { image.recycle() }
    }

    private fun EnvironmentCutoutOpening.sameTile(other: EnvironmentCutoutOpening) =
        polygon == other.polygon && distance == other.distance &&
            widthDegrees == other.widthDegrees && heightDegrees == other.heightDegrees

    private fun EnvironmentCutoutOpening.sameProjection(other: EnvironmentCutoutOpening) =
        this === other || (sameTile(other) && origin == other.origin && direction == other.direction &&
            presentationScale.compareTo(other.presentationScale) == 0)

    private fun projection(o: EnvironmentCutoutOpening, tile: Tile) =
        frame.project(o, tile.left, tile.bottom, tile.width, tile.height)

    private fun descriptors(openings: List<EnvironmentCutoutOpening>, tiles: List<Tile>): TextureResource {
        val words = IntArray(16 * openings.size)
        // Row zero comes directly from uniforms: the common single-window case needs no data fetch.
        for (i in 1 until openings.size) {
            val p = projection(openings[i], tiles[i])
            fun put(slot: Int, value: Float) { words[16 * i + slot] = (0xff shl 24) or (value.toRawBits() ushr 8) }
            fun row(slot: Int, v: Vector4) {
                put(slot, v.x); put(slot + 1, v.y); put(slot + 2, v.z); put(slot + 3, v.w)
            }
            row(0, p.plane); row(4, p.u); row(8, p.v)
        }
        val image = Bitmap.createBitmap(words, 16, openings.size, Bitmap.Config.ARGB_8888)
        return try { upload(image) } finally { image.recycle() }
    }

    private fun upload(image: Bitmap) = TextureResource.create(image, raw).also { it.toGlobal() }

    override fun close() {
        planes?.close(); planes = null
        coverage?.close(); coverage = null
        firstProjection = null
        shown = emptyList(); tiles = emptyList()
    }

    private companion object { const val TILE = 128 }
}
