package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal val shellSmoke = Color(0xFF294468) // design-style: fixed-figma-color navigation orb smoke-blue glass
internal val shellHighlight = Color(0xFFD8ECFF) // design-style: fixed-figma-color navigation orb cool reflection
internal val frontHalo = Color(0xFF19CDE9) // design-style: fixed-figma-color navigation orb cyan halo
internal val frontCore = Color(0xFFD2FFF5) // design-style: fixed-figma-color navigation orb pale cyan core
internal val rearHalo = Color(0xFF7852FF) // design-style: fixed-figma-color navigation orb indigo halo
internal val rearCore = Color(0xFFF4A7FF) // design-style: fixed-figma-color navigation orb orchid core

/** Builds the navigation orb's layers and aligns its halo to the viewer. */
private class ShellNavigationOrbLayers(scene: ImmersiveScene, root: Entity, center: Vector3, diameter: Float) : AutoCloseable {
    private val visual = Entity()
    val transform = TransformComponent()
    private val orbRadius = diameter * ShellOrbResources.SPHERE_RADIUS
    private val haloSize = diameter * ShellOrbResources.HALO_SIZE
    private val mesh = scene.resources.orb.mesh(orbRadius)
    private val materials = scene.resources.orb.navigation
    private val family = ShellNavigationBar.Window
    // Sorting projects leaf-local coordinates: the arcs use a unit sphere, the halo a unit quad.
    private fun bounds(size: Float) = ModelGeometry(64, 64, 1, size, size)
    // Restore the original one-sided spherical UV ink. The newer additive volume
    // remains an effect of the same arc, not another visible near/far ink stripe.
    inner class Arc(scene: ImmersiveScene, geometry: ShellOrbArc, front: Boolean) : AutoCloseable {
        private val pivot = Entity()
        private val pose = TransformComponent()
        private val baseOpacity = if (front) .91f else .85f
        private val ink = ShellOrbSurface(scene, pivot, scene.resources.orb.mesh(1f),
            if (front) materials.frontArc else materials.rearArc, family, if (front) 7L else 1L, bounds(2f))
        private val glow = ShellOrbSurface(scene, pivot, geometry.glow, materials.spill, family,
            if (front) 5L else 4L, bounds(2f * (1f + ShellOrbArc.GlowReach)))

        init {
            visual.addChild(pivot)
            pose.scaleVector = Vector3(orbRadius)
            pivot.components.set(pose)
        }

        fun rotate(rotation: ShellOrbRotation) {
            pose.quaternion = EulerAngles(0f, rotation.yaw, rotation.roll).toQuat()
        }

        fun brighten(amount: Float) {
            ink.opacity.opacity = baseOpacity + (1f - baseOpacity) * amount
        }

        override fun close() { glow.close(); ink.close(); pivot.destroy() }
    }
    val rear = Arc(scene, scene.resources.orb.rear, front = false)
    val front = Arc(scene, scene.resources.orb.front, front = true)
    private val shell = ShellOrbSurface(scene, visual, mesh, materials.shell, family, 3L, bounds(2f * orbRadius))
    val halo = ShellOrbSurface(scene, visual, scene.resources.surfaceMesh, scene.resources.orb.navigationHalo, family, 8L, bounds(1f))

    init {
        root.addChild(visual)
        transform.position = center
        visual.components.set(transform)
        halo.transform.scaleVector = Vector3(haloSize)
    }

    fun orientHalo(viewer: Vector3) {
        val eye = visual.convertPositionFrom(viewer, null)
        val distance = sqrt(eye.x * eye.x + eye.y * eye.y + eye.z * eye.z)
        // Fit the plane to the perspective silhouette in the sphere's unscaled space.
        val fraction = orbRadius / distance.coerceAtLeast(orbRadius * 1.05f)
        halo.transform.position = eye * (fraction * fraction)
        halo.transform.scaleVector = Vector3(haloSize * sqrt(1f - fraction * fraction))
        halo.transform.quaternion = shellFacingViewer(Vector3.ZERO, eye)
    }

    override fun close() {
        halo.close()
        front.close()
        shell.close()
        rear.close()
        visual.destroy()
    }
}

/** An input-free render leaf on the common Stage stack. */
internal class ShellOrbSurface(scene: ImmersiveScene, root: Entity, mesh: MeshResource, material: UnlitMaterial,
    family: Any, order: Long, geometry: ModelGeometry? = null) : AutoCloseable {
    val opacity = OpacityControllerComponent(1f)
    val transform = TransformComponent()
    private val entity = Entity()
    private val layer = scene.drawLayers.register(entity, family, { geometry }) { order }

    init {
        root.addChild(entity)
        entity.components.set(transform)
        entity.components.set(ModelComponent(mesh, material))
        entity.components.set(opacity)
    }

    override fun close() {
        layer.close()
        entity.destroy()
    }
}

internal data class ShellOrbRotation(val yaw: Float, val roll: Float)

/** Restore the pre-pull trajectory without restoring its old shell/lighting implementation. */
internal class ShellOrbFlow {
    private var phase = 0.0
    private var breathPhase = 0.0
    private var lastFrame = 0L
    val front get() = ShellOrbRotation(44f * sin(phase + .8).toFloat(), 18f * sin(phase - .6).toFloat())
    val rear get() = ShellOrbRotation(-48f * sin(phase + .8).toFloat(), 27f * sin(phase - .6).toFloat())
    val breath get() = sin(breathPhase).toFloat()

    fun step(time: Long, hover: Float, reducedMotion: Boolean, flowHover: Float = hover): Boolean {
        val elapsed = if (lastFrame == 0L) 0L else (time - lastFrame).coerceIn(0L, 33_000_000L)
        lastFrame = time
        if (reducedMotion || elapsed == 0L) return false
        val amount = hover.coerceIn(0f, 1f)
        phase = (phase + elapsed * (2 * PI / 3_375_000_000.0) * (1.0 + .85 * flowHover.coerceIn(0f, 1f))) % (2 * PI)
        // The current gentle breathing/shape is independent of the restored light trajectory.
        breathPhase = (breathPhase + elapsed * (2 * PI / 9_000_000_000.0) * (1.0 + .20 * amount)) % (2 * PI)
        return true
    }
}

internal class ShellNavigationOrb(scene: ImmersiveScene, root: Entity, center: Vector3, diameter: Float) : AutoCloseable {
    private val layers = ShellNavigationOrbLayers(scene, root, center, diameter)
    private val hover = ShellScalarMotion(0f)
    private val flowHover = ShellScalarMotion(0f)
    private val press = ShellPressSpring()
    private val host = scene.activity.applicationContext as SpatialWindowHostProvider
    private val flow = ShellOrbFlow()
    private var lastAmount = Float.NaN
    private var lastScale = Float.NaN
    private var lastSwell = Float.NaN
    private var lastHalo = Float.NaN

    init { applyFlow(); present(0f, false, false) }

    fun pressed(down: Boolean) = press.press(down, System.nanoTime(), host.desktopPreferences.reducedMotion)

    fun tick(time: Long, targeted: Boolean, grabbed: Boolean, reducedMotion: Boolean, viewer: Vector3?) {
        val hovering = targeted && !grabbed
        hover.target(if (hovering) 1f else 0f, time, reducedMotion)
        hover.tick(time)
        // Grab keeps most of the hover acceleration, independent of the visual press feedback.
        flowHover.target(if (grabbed) .8f else if (targeted) 1f else 0f, time, reducedMotion)
        flowHover.tick(time)
        press.step(time, reducedMotion)
        if (flow.step(time, hover.value, reducedMotion, flowHover.value)) applyFlow()
        present(if (reducedMotion) 0f else flow.breath, reducedMotion, grabbed)
        if (viewer != null) layers.orientHalo(viewer)
    }

    private fun applyFlow() {
        layers.front.rotate(flow.front)
        layers.rear.rotate(flow.rear)
    }

    private fun present(breath: Float, reducedMotion: Boolean, grabbed: Boolean) = with(layers) {
        val amount = hover.value.coerceIn(0f, 1f)
        val compression = press.compression
        val idle = if (reducedMotion) 0f else 1f - compression
        val swell = (.012f * breath + .052f * amount) * idle
        if (press.scale != lastScale || swell != lastSwell || amount != lastAmount) {
            val radius = press.scale * (1f + swell)
            transform.scaleVector = Vector3(radius, radius * .96f, radius)
            lastSwell = swell
        }
        if (amount != lastAmount) {
            front.brighten(amount)
            rear.brighten(amount)
        }
        val pressLight = if (reducedMotion && grabbed) 1f else compression
        val haloLight = .56f + .17f * amount + .25f * pressLight
        if (haloLight != lastHalo) { halo.opacity.opacity = haloLight; lastHalo = haloLight }
        lastScale = press.scale
        lastAmount = amount
    }

    override fun close() = layers.close()
}

internal class ShellOrbMaterials(val rearArc: UnlitMaterial, val shell: UnlitMaterial,
    val frontArc: UnlitMaterial, val spill: UnlitMaterial)

/** Local light only: black texels add nothing. World-space emitters still obey opaque depth. */
internal fun localLightSpill(texture: TextureResource, depthTest: Boolean) = UnlitMaterial.create(BlendingMode.ADD).apply {
    setBaseColorTexture(texture)
    setCullingMode(MaterialCullingMode.NONE)
    setDepthTest(depthTest)
    setDepthWrite(false)
    setApplyToneMapping(false)
    toGlobal()
}

/** Stage-owned meshes and materials; each ink uses its original spherical UV face. */
internal class ShellOrbResources(private val latitudes: Int = 32, private val longitudes: Int = 56) : AutoCloseable {
    private val meshes = mutableMapOf<Float, MeshResource>()
    private val textures = mutableListOf<TextureResource>()
    private val materials = mutableListOf<UnlitMaterial>()
    private val frontArc = lazy { ShellOrbArc(front = true) }
    private val rearArc = lazy { ShellOrbArc(front = false) }
    val front by frontArc
    val rear by rearArc
    private class Inks(val rear: TextureResource, val glass: TextureResource, val front: TextureResource)
    private val navigationInks = lazy { inks(256, 192) }
    private val spillTexture by lazy { texture(arcGlowAtlas()) }
    val navigation by lazy { surfaces(navigationInks.value, depthTest = false) }
    val navigationHalo by lazy {
        material(MaterialCullingMode.NONE, texture(createTexture(256, 192, ::haloColor)), depthTest = false)
    }

    private fun inks(width: Int, height: Int) = Inks(
        texture(createTexture(width, height) { u, v -> arcColor(u, v, .76f, .34f, .55f, -.22f, rearHalo, rearCore) }),
        texture(createTexture(width, height, ::shellColor)),
        texture(createTexture(width, height) { u, v -> arcColor(u, v, .25f, .40f, .49f, .25f, frontHalo, frontCore) }),
    )

    private fun surfaces(inks: Inks, depthTest: Boolean) = ShellOrbMaterials(
        rearArc = material(MaterialCullingMode.FRONT, inks.rear, depthTest),
        shell = material(MaterialCullingMode.BACK, inks.glass, depthTest),
        frontArc = material(MaterialCullingMode.BACK, inks.front, depthTest),
        spill = localLightSpill(spillTexture, depthTest).also(materials::add),
    )

    fun mesh(radius: Float): MeshResource = meshes.getOrPut(radius) { createMesh(radius).also { it.toGlobal() } }

    private fun texture(bitmap: Bitmap) = try {
        TextureResource.create(bitmap).also { it.toGlobal(); textures.add(it) }
    } finally { bitmap.recycle() }

    private fun material(culling: MaterialCullingMode, texture: TextureResource, depthTest: Boolean) =
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColorTexture(texture)
            setCullingMode(culling)
            setDepthTest(depthTest)
            setDepthWrite(false)
            setApplyToneMapping(false)
            toGlobal()
            materials.add(this)
        }

    override fun close() {
        materials.forEach { it.close() }
        textures.forEach { it.close() }
        meshes.values.forEach { it.close() }
        if (frontArc.isInitialized()) front.close()
        if (rearArc.isInitialized()) rear.close()
    }

    private fun createMesh(radius: Float): MeshResource {
        val positions = ArrayList<Vector3>()
        val uv = ArrayList<Vector2>()
        for (row in 0..latitudes) {
            val v = row.toFloat() / latitudes
            val polar = PI * v
            val y = cos(polar).toFloat()
            val radial = sin(polar).toFloat()
            for (column in 0..longitudes) {
                val u = column.toFloat() / longitudes
                val azimuth = 2 * PI * u
                val side = cos(azimuth).toFloat()
                val front = sin(azimuth).toFloat()
                positions += Vector3(
                    radius * radial * side,
                    radius * y,
                    radius * radial * front,
                )
                uv += Vector2(u, v)
            }
        }
        val triangles = buildList {
            for (row in 0 until latitudes) for (column in 0 until longitudes) {
                val top = row * (longitudes + 1) + column
                val bottom = top + longitudes + 1
                if (row > 0) {
                    add(top)
                    add(top + 1)
                    add(bottom + 1)
                }
                if (row < latitudes - 1) {
                    add(top)
                    add(bottom + 1)
                    add(bottom)
                }
            }
        }
        return MeshResource.createWithMeshModel(MeshModel(positions, triangles, uv0 = uv), name = "shell-orb")
    }

    private fun createTexture(width: Int, height: Int, color: (Float, Float) -> Color): Bitmap {
        val pixels = IntArray(width * height) { index ->
            val u = (index % width).toFloat() / (width - 1)
            val v = (index / width).toFloat() / (height - 1)
            color(u, v).toArgb()
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun shellColor(u: Float, v: Float): Color {
        val azimuth = 2 * PI * u
        val polar = PI * v
        val y = cos(polar).toFloat()
        val radial = sin(polar).toFloat()
        val x = radial * cos(azimuth).toFloat()
        val z = radial * sin(azimuth).toFloat()
        val edge = (1f - abs(z)).coerceIn(0f, 1f).pow(2.5f)
        val upperReflection = (-.45f * x + .79f * y + .40f * abs(z)).coerceIn(0f, 1f).pow(14f)
        val lowerReflection = (.73f * x - .61f * y + .31f * abs(z)).coerceIn(0f, 1f).pow(19f)
        val glint = .63f * upperReflection + .32f * lowerReflection
        val tint = lerp(shellSmoke, shellHighlight, .20f * edge + glint)
        return tint.copy(alpha = .15f + .29f * edge + .47f * glint)
    }

    private fun haloColor(u: Float, v: Float): Color {
        val x = 2f * u - 1f
        val y = 2f * v - 1f
        val radius = hypot(x, y)
        val edgeDistance = abs(radius - 2f * SPHERE_RADIUS / HALO_SIZE)
        val rim = exp(-edgeDistance * edgeDistance / .00065f)
        val tint = lerp(frontHalo, rearCore, (.52f * y + .26f * x + .5f).coerceIn(0f, 1f))
        return lerp(tint, shellHighlight, .58f * rim).copy(alpha = .56f * rim)
    }

    // U: cyan/violet atlas half and endpoint fade; V: signed distance across the ribbon.
    // ADD uses radiance in RGB (black adds nothing).
    private fun arcGlowAtlas(): Bitmap {
        val width = 128
        val height = 64
        val pixels = IntArray(width * height)
        for (arc in 0..1) {
            val tint = if (arc == 0) frontHalo else rearHalo
            val light = tint.convert(ColorSpaces.LinearSrgb)
            for (y in 0 until height) {
                val d = (2f * y + 1f) / height - 1f
                val d2 = d * d
                val skirt = (1f - d2) * (1f - d2)
                val radiance = (.16f * exp(-12f * d2) + .063f * exp(-2.8f * d2)) * skirt
                for (x in 0 until width / 2) {
                    val strength = (((x + .5f) / (width / 2) - .08f) / .84f).coerceIn(0f, 1f)
                    val energy = strength * radiance
                    pixels[y * width + arc * (width / 2) + x] =
                        Color(light.red * energy, light.green * energy, light.blue * energy, colorSpace = ColorSpaces.LinearSrgb).toArgb()
                }
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    // The original texture mapping, width and endpoint attenuation are intentional:
    // a moving strip rendered on both sides does not reproduce the pre-pull trajectory.
    private fun arcColor(
        u: Float,
        v: Float,
        centerU: Float,
        extent: Float,
        centerV: Float,
        rise: Float,
        haloColor: Color,
        coreColor: Color,
    ): Color {
        val longitude = (u - centerU + 1.5f) % 1f - .5f
        val along = longitude / extent
        val taper = (1f - along * along).coerceAtLeast(0f)
        val wave = 2 * PI * longitude
        val latitude = centerV + rise * sin(wave).toFloat() - .064f * cos(2 * wave).toFloat()
        val distance = abs(v - latitude)
        val width = .065f + .105f * taper
        val halo = (1f - distance / width).coerceAtLeast(0f).pow(1.55f)
        val ribbon = (1f - distance / (.64f * width)).coerceAtLeast(0f).pow(.72f)
        val core = (1f - distance / (.32f * width)).coerceAtLeast(0f).pow(1.25f)
        val intensity = taper.pow(.62f) * (.75f + .25f * cos(wave - .50).toFloat())
        val color = lerp(haloColor, coreColor, .24f * ribbon + .76f * core)
        return color.copy(alpha = intensity * (.32f * halo + .45f * ribbon + .23f * core))
    }

    companion object {
        const val SPHERE_RADIUS = .445f
        const val HALO_SIZE = 1.08f
    }
}
