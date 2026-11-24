package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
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
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private val shellSmoke = Color(0xFF294468) // design-style: fixed-figma-color navigation orb smoke-blue glass
private val shellHighlight = Color(0xFFD8ECFF) // design-style: fixed-figma-color navigation orb cool reflection
private val frontHalo = Color(0xFF19CDE9) // design-style: fixed-figma-color navigation orb cyan halo
private val frontCore = Color(0xFFD2FFF5) // design-style: fixed-figma-color navigation orb pale cyan core
private val rearHalo = Color(0xFF7852FF) // design-style: fixed-figma-color navigation orb indigo halo
private val rearCore = Color(0xFFF4A7FF) // design-style: fixed-figma-color navigation orb orchid core
private val tipGlass = Color(0xFF075966)
private val tipMint = Color(0xFF29E8B7)
private val tipWhite = Color(0xFFDEFFF1)

/** Builds the navigation orb's layers and aligns its halo to the viewer. */
private class ShellNavigationOrbLayers(scene: ImmersiveScene, root: Entity, center: Vector3, diameter: Float) : AutoCloseable {
    private val visual = Entity()
    val transform = TransformComponent()
    private val orbRadius = diameter * ShellOrbResources.SPHERE_RADIUS
    private val haloSize = diameter * ShellOrbResources.HALO_SIZE
    private val mesh = scene.resources.orb.mesh(orbRadius)
    private val materials = scene.resources.orb.navigation
    private val family = ShellNavigationBar.Window
    private val geometry = ModelGeometry(64, 64, 1, haloSize, haloSize)
    val rearArc = ShellOrbSurface(scene, visual, mesh, materials.rearArc, family, 1L, geometry)
    val shell = ShellOrbSurface(scene, visual, mesh, materials.shell, family, 2L, geometry)
    val frontArc = ShellOrbSurface(scene, visual, mesh, materials.frontArc, family, 3L, geometry)
    val halo = ShellOrbSurface(scene, visual, scene.resources.surfaceMesh, materials.halo, family, 4L, geometry)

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
        frontArc.close()
        shell.close()
        rearArc.close()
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

internal class ShellNavigationOrb(scene: ImmersiveScene, root: Entity, center: Vector3, diameter: Float) : AutoCloseable {
    private val layers = ShellNavigationOrbLayers(scene, root, center, diameter)
    private val hover = ShellScalarMotion(0f)
    private val press = ShellScalarMotion(0f)
    private var phase = 0.0
    private var lastFrame: Long? = null

    init { present(reducedMotion = false) }

    fun tick(time: Long, targeted: Boolean, grabbed: Boolean, reducedMotion: Boolean, viewer: Vector3?) {
        val elapsed = time - (lastFrame ?: time)
        lastFrame = time
        val hoverTarget = if (targeted && !grabbed) 1f else 0f
        val pressTarget = if (grabbed) 1f else 0f
        hover.target(hoverTarget, time, reducedMotion)
        press.target(pressTarget, time, reducedMotion)
        hover.tick(time)
        press.tick(time)
        if (!grabbed && !reducedMotion) {
            // Limit the phase step across a suspended Stage.
            val speed = 1.0 + .85 * hover.value
            phase = (phase + elapsed.coerceAtMost(33_000_000L) * (2 * PI / 2_700_000_000.0) * speed) % (2 * PI)
        }
        present(reducedMotion)
        if (viewer != null) layers.orientHalo(viewer)
    }

    private fun present(reducedMotion: Boolean) = with(layers) {
        val hoverAmount = hover.value.coerceIn(0f, 1f)
        val pressAmount = press.value.coerceIn(0f, 1f)
        val feedback = .20f * hoverAmount + .32f * pressAmount
        if (reducedMotion) {
            transform.scaleVector = Vector3(1f, .96f, 1f)
            frontArc.transform.quaternion = Quat()
            rearArc.transform.quaternion = Quat()
            shell.opacity.opacity = 1f
            frontArc.opacity.opacity = 1f
            rearArc.opacity.opacity = 1f
            halo.opacity.opacity = .67f + feedback
            return@with
        }
        val breath = sin(phase).toFloat()
        val swell = .032f * breath + .052f * hoverAmount - .11f * pressAmount
        val radius = 1f + swell
        transform.scaleVector = Vector3(radius, .96f + swell - .055f * breath, radius)
        val flow = sin(phase + .8).toFloat()
        val roll = sin(phase - .6).toFloat()
        frontArc.transform.quaternion = EulerAngles(0f, 44f * flow, 18f * roll).toQuat()
        rearArc.transform.quaternion = EulerAngles(0f, -48f * flow, 27f * roll).toQuat()
        shell.opacity.opacity = 1f
        frontArc.opacity.opacity = (.89f + .09f * breath + .1f * hoverAmount).coerceAtMost(1f)
        rearArc.opacity.opacity = (.86f - .11f * breath + .13f * hoverAmount).coerceAtMost(1f)
        halo.opacity.opacity = (.66f + .10f * roll + feedback).coerceAtMost(1f)
    }

    override fun close() = layers.close()
}

internal class ShellOrbMaterials(val rearArc: UnlitMaterial, val shell: UnlitMaterial,
    val frontArc: UnlitMaterial, val halo: UnlitMaterial)

/** A common mesh cache and independently generated treatments for the two orbs. */
internal class ShellOrbResources : AutoCloseable {
    private val meshes = mutableMapOf<Float, MeshResource>()
    private val textures = mutableListOf<TextureResource>()
    private val materials = mutableListOf<UnlitMaterial>()
    val navigation: ShellOrbMaterials by lazy {
        ShellOrbMaterials(
            rearArc = material(MaterialCullingMode.FRONT) { u, v ->
                arcColor(u, v, .76f, .34f, .55f, -.22f, rearHalo, rearCore)
            },
            shell = material(MaterialCullingMode.BACK, ::shellColor),
            frontArc = material(MaterialCullingMode.BACK) { u, v ->
                arcColor(u, v, .25f, .40f, .49f, .25f, frontHalo, frontCore)
            },
            halo = material(MaterialCullingMode.NONE, ::haloColor),
        )
    }
    val drawingTipShell by lazy { material(MaterialCullingMode.BACK, ::tipShellColor) }
    val drawingTipLight by lazy { material(MaterialCullingMode.NONE, ::tipLightColor) }

    fun mesh(radius: Float): MeshResource = meshes.getOrPut(radius) { createMesh(radius).also { it.toGlobal() } }

    private fun material(culling: MaterialCullingMode, color: (Float, Float) -> Color): UnlitMaterial {
        val texture = TextureResource.create(createTexture(color)).also {
            it.toGlobal()
            textures.add(it)
        }
        return UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColorTexture(texture)
            setCullingMode(culling)
            setDepthTest(false)
            setDepthWrite(false)
            setApplyToneMapping(false)
            toGlobal()
            materials.add(this)
        }
    }

    override fun close() {
        materials.forEach { it.close() }
        textures.forEach { it.close() }
        meshes.values.forEach { it.close() }
    }

    private fun createMesh(radius: Float): MeshResource {
        val latitudes = 32
        val longitudes = 56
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

    private fun createTexture(color: (Float, Float) -> Color): Bitmap {
        val width = 256
        val height = 192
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
        val softEdge = (1f - edgeDistance / .14f).coerceAtLeast(0f).pow(2f)
        val rim = (1f - edgeDistance / .041f).coerceAtLeast(0f).pow(.72f)
        val center = (1f - radius / .66f).coerceAtLeast(0f).pow(3f)
        val tint = lerp(frontHalo, rearCore, (.52f * y + .26f * x + .5f).coerceIn(0f, 1f))
        val color = lerp(tint, shellHighlight, (.82f * rim + .91f * center).coerceAtMost(1f))
        return color.copy(alpha = .38f * softEdge + .62f * rim + .46f * center)
    }

    private fun tipShellColor(u: Float, v: Float): Color {
        val polar = PI * v
        val y = cos(polar).toFloat()
        val z = (sin(polar) * sin(2 * PI * u)).toFloat()
        val rim = (1f - abs(z)).coerceAtLeast(0f).pow(3.5f)
        val light = (.67f * y + .74f * abs(z)).coerceIn(0f, 1f).pow(7f)
        return lerp(tipGlass, tipMint, .35f * rim + .48f * light).copy(alpha = .16f + .42f * rim + .19f * light)
    }

    private fun tipLightColor(u: Float, v: Float): Color {
        val radius = hypot(2f * u - 1f, 2f * v - 1f)
        val glow = (1f - radius).coerceAtLeast(0f).pow(2f)
        val core = (1f - radius / .42f).coerceAtLeast(0f).pow(1.2f)
        return lerp(tipMint, tipWhite, core).copy(alpha = .48f * glow + .52f * core)
    }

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
