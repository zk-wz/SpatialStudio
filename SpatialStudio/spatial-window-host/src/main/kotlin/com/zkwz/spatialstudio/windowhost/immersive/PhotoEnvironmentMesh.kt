package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import kotlin.math.roundToInt
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import java.io.DataInputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Analytic backdrop shape; DA3 changes radius locally rather than selecting a separate flat surface. */
internal object PhotoSurfaceProfile {
    private const val EDGE_START = .60f
    private const val SIDE_RADIUS = 36f
    private const val VERTICAL_RADIUS = 36f
    private const val FORWARD_RADIUS = 38f

    fun baseRadius(dx: Float, dy: Float, forward: Float): Float {
        val x = dx / SIDE_RADIUS; val y = dy / VERTICAL_RADIUS; val z = forward / FORWARD_RADIUS
        return 1f / sqrt(x * x + y * y + z * z)
    }

    /** Quintic taper: value, first and second derivatives match the dome at the photo boundary. */
    private fun axisWeight(value: Float): Float {
        val t = ((abs(value) - EDGE_START) / (1f - EDGE_START)).coerceIn(0f, 1f)
        // Evaluate smootherstep(1-t) directly to retain precision next to the outer edge.
        val u = 1f - t
        return u * u * u * (10f + u * (6f * u - 15f))
    }

    fun reliefWeight(x: Float, y: Float) = axisWeight(x) * axisWeight(y)

    fun radius(base: Float, depth: Float, weight: Float): Float {
        // A neutral depth leaves the dome intact. The network supplies bounded relief,
        // not a replacement distance that can flatten the whole surface again.
        return base + (depth - .5f) * 20f * weight
    }
}

/** Optional measured relief belongs only to converted 2D photos. */
internal class PhotoDepth(private val width: Int, private val height: Int, private val depth: FloatArray) {
    fun sample(x: Float, y: Float): Float {
        val u = ((x + 1f) * .5f * (width - 1)).coerceIn(0f, (width - 1).toFloat())
        val v = ((1f - y) * .5f * (height - 1)).coerceIn(0f, (height - 1).toFloat())
        val x0 = u.toInt(); val y0 = v.toInt()
        val x1 = minOf(x0 + 1, width - 1); val y1 = minOf(y0 + 1, height - 1)
        val a = u - x0; val b = v - y0
        return (depth[y0 * width + x0] * (1f - a) + depth[y0 * width + x1] * a) * (1f - b) +
            (depth[y1 * width + x0] * (1f - a) + depth[y1 * width + x1] * a) * b
    }

}

/** One curved backdrop for both existing 200° photo relief and direct 180° angular images. */
internal class PhotoGeometry(aspect: Float, private val depth: PhotoDepth? = null) {
    internal val projection = PhotoPanorama.Projection(aspect, direct = depth == null)
    private val columns = 256
    private val rows = 192

    internal fun position(yaw: Float, pitch: Float, dx: Float, dy: Float, forward: Float): Vector3 {
        val base = PhotoSurfaceProfile.baseRadius(dx, dy, forward)
        val relief = depth ?: return Vector3(dx * base, dy * base, -forward * base)
        val px = projection.photoX(yaw); val py = projection.photoY(pitch)
        val weight = PhotoSurfaceProfile.reliefWeight(px, py)
        val radius = if (weight > 0f) PhotoSurfaceProfile.radius(base,
            relief.sample(PhotoPanorama.sourceCoordinate(px, .96f), PhotoPanorama.sourceCoordinate(py)), weight) else base
        return Vector3(dx * radius, dy * radius, -forward * radius)
    }

    fun mesh(): MeshModel {
        val positions = ArrayList<Vector3>((columns + 1) * (rows + 1))
        val uv = ArrayList<Vector2>((columns + 1) * (rows + 1))
        val visibleVertex = BooleanArray((columns + 1) * (rows + 1))
        for (r in 0..rows) {
            val pitch = PhotoPanorama.pitchAt(r.toDouble() / rows)
            val dy = sin(pitch).toFloat(); val horizontal = cos(pitch).toFloat()
            for (c in 0..columns) {
                val yaw = projection.yawAt(c.toDouble() / columns)
                val dx = sin(yaw).toFloat() * horizontal; val forward = cos(yaw).toFloat() * horizontal
                visibleVertex[positions.size] = PhotoPanorama.mayCover(projection, yaw, pitch)
                positions.add(position(yaw.toFloat(), pitch.toFloat(), dx, dy, forward))
                uv.add(Vector2(c.toFloat() / columns, 1f - r.toFloat() / rows))
            }
        }
        val stride = columns + 1
        val indices = ArrayList<Int>()
        for (r in 0 until rows) for (c in 0 until columns) {
            val a = r * stride + c; val b = a + 1; val d = a + stride; val e = d + 1
            // Only discard cells wholly outside the display mask plus filtering margin.
            // There is no subdivision by opacity: all visible pixels use one material and depth policy.
            if (!visibleVertex[a] && !visibleVertex[b] && !visibleVertex[d] && !visibleVertex[e]) continue
            if (r != 0) { indices.add(a); indices.add(d); indices.add(b) }
            if (r != rows - 1) { indices.add(b); indices.add(d); indices.add(e) }
        }
        return MeshModel(positions, indices, uv0 = uv)
    }
}

internal suspend fun preparePhotoEnvironment(candidate: WorkspaceEnvironmentCandidate): PreparedEnvironment {
    val (image, geometry) = withContext(Dispatchers.IO) {
        val imported = File(candidate.file, PhotoPanorama.IMPORTED_FILE_NAME)
        val direct = imported.isFile
        val panorama = if (direct) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(imported)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
                decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
                // Retain native sample pixels; bound larger user images to the existing backdrop texture scale.
                val scale = minOf(1f, 6144f / maxOf(info.size.width, info.size.height))
                decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
            }
        } else BitmapFactory.decodeFile(File(candidate.file, PhotoPanorama.FILE_NAME).absolutePath,
            BitmapFactory.Options().apply { inMutable = true; inPreferredConfig = Bitmap.Config.ARGB_8888 })
        // Mask the private decode in place when its format already matches the display texture.
        val display = if (panorama.isMutable && panorama.config == Bitmap.Config.ARGB_8888) panorama
            else try { panorama.copy(Bitmap.Config.ARGB_8888, true) } finally { panorama.recycle() }
        try {
            val model = if (direct) PhotoGeometry(1f) else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(File(candidate.file, "photo.png").absolutePath, bounds)
                val aspect = bounds.outWidth.toFloat() / bounds.outHeight
                DataInputStream(File(candidate.file, "depth.bin").inputStream().buffered()).use { input ->
                    val w = input.readInt(); val h = input.readInt()
                    PhotoGeometry(aspect, PhotoDepth(w, h, FloatArray(w * h) { input.readFloat() }))
                }
            }
            PhotoPanorama.applyDisplayMask(display, model.projection)
            display to model
        } catch (failure: Throwable) { display.recycle(); throw failure }
    }
    val root = Entity().also { it.enabled = false }
    val resources = mutableListOf<AutoCloseable>()
    try {
        val data = withContext(Dispatchers.Default) { geometry.mesh() }
        val texture = TextureResource.create(image).also { resources += it; it.toGlobal() }
        val mesh = MeshResource.createWithMeshModel(data, name = if (geometry.projection.direct) "photo-panorama-180" else "photo-panorama-200").also { resources += it; it.toGlobal() }
        val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).also { resources += it }.apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f)); setBaseColorTexture(texture); setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE); setDepthTest(true); setDepthWrite(true); toGlobal()
        }
        val part = Entity().also { root.addChild(it); it.components.set(ModelComponent(mesh, material)) }
        return PreparedEnvironment(candidate, root, true, listOf(part), 1, 0, photoSurface = part) {
            resources.asReversed().forEach { it.close() }
        }
    } catch (failure: Throwable) {
        if (root.valid) root.destroy()
        resources.asReversed().forEach { it.close() }
        throw failure
    } finally { image.recycle() }
}
