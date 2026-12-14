package com.zkwz.spatialstudio.content

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.PortalWorldComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PortalMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.layout.depth
import com.pico.spatial.ui.foundation.layout.sizeIn3D
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val HomePortalCornerPercent = 8
internal const val HomePortalGray = 140
private const val HomePortalShade = HomePortalGray / 255f

private val PreviewDepth = 126.dp

@Composable
internal fun SharedHomeArtwork(
    modifier: Modifier,
    expanded: Boolean,
    reducedMotion: Boolean,
    entryAnimation: CompletableDeferred<Unit>?,
) {
    var scene by remember { mutableStateOf<HomePortalScene?>(null) }
    var measured by remember { mutableStateOf<Vector3?>(null) }
    val spread = remember { Animatable(0f) }
    LaunchedEffect(scene, expanded, reducedMotion, entryAnimation) {
        val mounted = scene
        val target = if (expanded) 1f else 0f
        if (reducedMotion) {
            spread.snapTo(0f)
            mounted?.spread(0f)
        } else if (spread.value == target) {
            mounted?.spread(target)
        } else {
            spread.animateTo(target, tween(if (expanded) 360 else 280)) {
                mounted?.spread(value)
            }
            if (entryAnimation != null) withFrameNanos { } // Leave the final pose visible for a frame.
        }
        entryAnimation?.complete(Unit)
    }
    DisposableEffect(Unit) { onDispose { scene?.close() } }
    SpatialView(
        modifier = modifier.depth(PreviewDepth).onGloballyPositioned {
            val size = it.sizeIn3D
            val next = Vector3(size.width.toFloat(), size.height.toFloat(), size.depth.toFloat())
            if (measured != next) measured = next
        },
        initial = { content, _ ->
            scene = HomePortalScene().also { content.addEntity(it.owner) }
        },
        update = { content, _ ->
            measured?.let {
                val local = content.localSpatialCoordinateSpace
                val extent = content.convertSize(it, ViewCoordinateSpace.Local, local)
                val depth = if (it.z > 0f) abs(extent.z)
                else 2f * abs(content.convertPosition(Vector3.ZERO, ViewCoordinateSpace.Local, local).z)
                // The planar WindowContainer's view space starts at the UI plane, not the
                // center of this volume. Two virtual pixels separate the aperture from system glass.
                val apertureZ = content.convertPosition(
                    Vector3(0f, 0f, 2f), ViewCoordinateSpace.Global, local,
                ).z
                scene?.fit(abs(extent.x), abs(extent.y), depth, apertureZ)
            }
        },
    )
}

private enum class HomeWindow(
    val centerX: Float,
    val centerY: Float,
    val centerZ: Float,
    val widthFraction: Float,
    val heightFraction: Float,
    val attitude: EulerAngles,
    val travel: Vector3,
) {
    Terminal(-.165f, .075f, -.25f, .71f, .85f, EulerAngles(pitch = -2f, yaw = 8f, roll = 6f),
        Vector3(-.035f, .105f, -.065f)),
    ImageEditor(.012f, -.19f, 0f, .80f, .63f, EulerAngles(pitch = 1f, yaw = 2f, roll = -4f),
        Vector3(-.01f, .17f, -.015f)),
    Files(.18f, .015f, .25f, .68f, .85f, EulerAngles(pitch = -2f, yaw = -7f, roll = -6f),
        Vector3(.035f, .13f, .055f)),
}

private class HomePortalScene : AutoCloseable {
    val owner = Entity()
    private val world = Entity()
    private val opening = Entity()
    private val surround = Entity()
    private var maskMesh: MeshResource? = null
    private val surroundMesh = MeshResource.createSphere(1f).also { it.toGlobal() }
    private val portalPaint = PortalMaterial().also { it.toGlobal() }
    private val surroundPaint = UnlitMaterial.create().apply {
        // The inset's matte backdrop harmonizes with, but does not replace, system glass.
        setBaseColor(Color4(HomePortalShade, HomePortalShade, HomePortalShade, 1f))
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.FRONT)
        setDepthWrite(false)
        toGlobal()
    }
    private val paint = UnlitMaterial.create().apply {
        setBaseColor(Color4(1f, 1f, 1f, 1f))
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthTest(true)
        setDepthWrite(true)
        toGlobal()
    }
    private val portal = PortalComponent(targetEntity = world, enable = false, allowEntityCrossing = false)
    private val aperturePose = checkNotNull(opening.components.get<TransformComponent>())
    private val surroundPose = checkNotNull(surround.components.get<TransformComponent>())
    private val panels = HomeWindow.entries.map { HomePanel(it, world, paint) }
    private var fittedSize = Vector3.ZERO
    private var fittedApertureZ = 0f
    private var cavityZ = 0f
    private var spread = 0f

    init {
        world.components.set(PortalWorldComponent())
        surround.components.set(ModelComponent(surroundMesh, surroundPaint))
        world.addChild(surround)
        opening.components.set(portal)
        owner.addChild(world)
        owner.addChild(opening)
    }

    fun fit(width: Float, height: Float, depth: Float, apertureZ: Float) {
        val next = Vector3(width, height, depth)
        if ((next == fittedSize && apertureZ == fittedApertureZ) || width <= 0f || height <= 0f || depth <= 0f) return
        if (width != fittedSize.x || height != fittedSize.y) {
            // Build the arc in measured meters: independent X/Y scale would turn it into an ellipse.
            val outline = WindowMesh().run {
                rounded(-width * .5f, -height * .5f, width * .5f, height * .5f,
                    minOf(width, height) * (HomePortalCornerPercent * .01f), 0f, 0xFFFFFF, segments = 16)
                model()
            }
            val existing = maskMesh
            if (existing == null) {
                val mesh = MeshResource.createWithMeshModel(outline, name = "Shared home aperture").also { it.toGlobal() }
                maskMesh = mesh
                opening.components.set(ModelComponent(mesh, portalPaint))
            } else {
                existing.replaceWithMeshModel(outline)
            }
        }
        fittedSize = next
        fittedApertureZ = apertureZ
        aperturePose.position = Vector3(0f, 0f, apertureZ)
        val radius = 2f * maxOf(width, height, depth)
        surroundPose.scaleVector = Vector3(radius, radius, radius)
        // Preserve the cavity relative to the opening, not to the SpatialView.
        cavityZ = apertureZ - depth * .48f
        for (panel in panels) {
            panel.fit(width, height, depth)
            panel.place(fittedSize, cavityZ, spread)
        }
        if (!portal.enable) {
            portal.enable = true
            reportArtwork("attached", mapOf("setback_mm" to ((-cavityZ * 1000f).roundToInt()).toString()))
        }
    }

    fun spread(value: Float) {
        if (spread == value) return
        spread = value
        if (portal.enable) for (panel in panels) panel.place(fittedSize, cavityZ, value)
    }

    override fun close() {
        portal.enable = false
        owner.destroy()
        for (panel in panels) panel.releaseMesh()
        maskMesh?.close()
        surroundMesh.close()
        portalPaint.close()
        surroundPaint.close()
        paint.close()
        reportArtwork("released")
    }
}

/** One mesh per panel; the portal world owns the entity and the shared paint. */
private class HomePanel(private val kind: HomeWindow, world: Entity, paint: UnlitMaterial) {
    private val entity = Entity()
    private val mesh = homeWindowMesh(kind).also { it.toGlobal() }
    private val transform: TransformComponent

    init {
        entity.components.set(ModelComponent(mesh, paint))
        world.addChild(entity)
        transform = checkNotNull(entity.components.get<TransformComponent>())
        transform.eulerAngles = kind.attitude
    }

    fun fit(width: Float, height: Float, depth: Float) {
        // Fit both ends of the motion inside the aperture, including at narrow window widths.
        val edge = maxOf(abs(kind.centerX), abs(kind.centerX + kind.travel.x))
        val widthLimit = width * (.5f - edge) / .60f
        val scale = minOf(widthLimit, width * kind.widthFraction * .95f, height * kind.heightFraction * .90f, depth * 1.1f)
        transform.scaleVector = Vector3(scale, scale, scale)
    }

    fun place(size: Vector3, cavityZ: Float, spread: Float) {
        transform.position = Vector3(
            size.x * (kind.centerX + kind.travel.x * spread),
            size.y * (kind.centerY + kind.travel.y * spread),
            cavityZ + size.z * (kind.centerZ + kind.travel.z * spread),
        )
    }

    fun releaseMesh() = mesh.close()
}

private fun reportArtwork(result: String, fields: Map<String, String> = emptyMap()) {
    StructuredLog.event(LogLevel.DEBUG, Component.APP_SHELL, Events.SHARED_HOME_ARTWORK, result = result, fields = fields)
}

private fun homeWindowMesh(kind: HomeWindow): MeshResource = WindowMesh().run {
    when (kind) {
        HomeWindow.Terminal -> {
            // Catppuccin Mocha (sRGB): Mantle, Lavender, Base, Surface 0, Mauve, Green, Blue, Teal and Overlay 0.
            housing(side = 0x181825, bevel = 0xB4BEFE, face = 0x1E1E2E)
            rounded(-.465f, -.285f, .465f, .285f, .059f, .025f, 0x313244)
            rounded(-.432f, -.245f, .432f, .166f, .036f, .027f, 0x1E1E2E)
            titleLights(0xCBA6F7, 0x6C7086)
            stroke(-.329f, .072f, -.265f, .012f, .021f, 0xA6E3A1)
            stroke(-.265f, .012f, -.329f, -.046f, .021f, 0xA6E3A1)
            capsule(-.229f, -.058f, -.153f, -.038f, 0xA6E3A1)
            capsule(-.079f, .029f, .306f, .047f, 0x89B4FA)
            capsule(-.079f, -.034f, .221f, -.016f, 0x94E2D5)
            capsule(-.329f, -.153f, .157f, -.132f, 0x6C7086)
            capsule(-.329f, -.202f, -.071f, -.184f, 0x6C7086)
        }
        HomeWindow.ImageEditor -> {
            housing(side = 0x61717C, bevel = 0xB9C7CD, face = 0x3B4A54)
            rounded(-.465f, -.283f, .465f, .283f, .059f, .025f, 0x4B5B65)
            titleLights(0x9BCBBF, 0x899CA7)
            rounded(-.435f, -.250f, -.278f, .167f, .027f, .028f, 0x2E3D47)
            rounded(-.417f, .021f, -.295f, .145f, .019f, .030f, 0x486761)
            // Selected crop tool: two crossed Ls, then a separate brush and its color swatch.
            stroke(-.382f, .125f, -.382f, .061f, .016f, 0xDAF3E9)
            stroke(-.382f, .061f, -.314f, .061f, .016f, 0xDAF3E9)
            stroke(-.398f, .102f, -.330f, .102f, .016f, 0xDAF3E9)
            stroke(-.330f, .102f, -.330f, .041f, .016f, 0xDAF3E9)
            stroke(-.388f, -.100f, -.320f, -.036f, .020f, 0xE0E8EC)
            rounded(-.403f, -.117f, -.367f, -.087f, .012f, .033f, 0xE0E8EC)
            rounded(-.392f, -.207f, -.320f, -.168f, .010f, .031f, 0x89B8AA)
            editorCanvas()
        }
        HomeWindow.Files -> {
            housing(side = 0x82949D, bevel = 0xD8DED9, face = 0xEEEFE9)
            rounded(-.468f, -.288f, .468f, .288f, .06f, .025f, 0xDDE5E4)
            rounded(-.437f, -.257f, .437f, .166f, .038f, .027f, 0xF1F3EE)
            rounded(-.416f, -.228f, -.215f, .136f, .023f, .029f, 0xD6E2E4)
            titleLights(0x76979F, 0xA7BDBF)
            capsule(-.378f, .055f, -.255f, .071f, 0x8AAAB5)
            capsule(-.378f, -.017f, -.281f, -.001f, 0xA4BBC2)
            capsule(-.378f, -.092f, -.257f, -.076f, 0xA4BBC2)
            folder(-.137f, -.112f)
            folder(.113f, -.112f)
        }
    }
    create("Shared home ${kind.name}")
}

private class WindowMesh {
    private val positions = ArrayList<Vector3>()
    private val colors = ArrayList<Color4>()
    private val indices = ArrayList<Int>()

    fun housing(side: Int, bevel: Int, face: Int) {
        val back = outline(-.5f, -.32f, .5f, .32f, .09f, -.032f)
        val rim = outline(-.5f, -.32f, .5f, .32f, .09f, .008f)
        val front = outline(-.484f, -.304f, .484f, .304f, .074f, .022f)
        band(back, rim, side)
        band(rim, front, bevel)
        polygon(back, side)
        polygon(front, face)
    }

    fun titleLights(main: Int, quiet: Int) {
        rounded(-.410f, .204f, -.370f, .244f, .020f, .031f, main)
        rounded(-.351f, .211f, -.323f, .239f, .014f, .031f, quiet)
        rounded(-.309f, .211f, -.281f, .239f, .014f, .031f, quiet)
        capsule(-.099f, .220f, .141f, .234f, quiet)
    }

    fun folder(x: Float, y: Float) {
        rounded(x, y + .082f, x + .085f, y + .144f, .014f, .031f, 0xBD914D)
        rounded(x, y, x + .186f, y + .116f, .018f, .033f, 0xD7A95D)
        rounded(x + .006f, y + .004f, x + .180f, y + .090f, .014f, .035f, 0xEBC27D)
        capsule(x + .031f, y - .052f, x + .157f, y - .039f, 0x9BAEB1)
    }

    fun editorCanvas() {
        rounded(-.258f, -.251f, .431f, .167f, .027f, .028f, 0x25363F)
        rounded(-.221f, -.215f, .352f, .135f, .015f, .029f, 0x9AB6B8)
        rounded(.124f, .025f, .211f, .112f, .0435f, .030f, 0xE7DEC3)
        polygon(listOf(Vector3(-.205f, -.202f, .031f), Vector3(.160f, -.202f, .031f),
            Vector3(-.073f, .063f, .031f)), 0x648B8E)
        polygon(listOf(Vector3(-.046f, -.202f, .032f), Vector3(.337f, -.202f, .032f),
            Vector3(.214f, -.014f, .032f)), 0x406F72)
        // Keep the crop frame on the exposed side of the canvas when the file window overlaps.
        val left = -.153f
        val right = .180f
        val bottom = -.162f
        val top = .094f
        val handle = 0xE3FAF1
        stroke(left, bottom, right, bottom, .012f, handle)
        stroke(left, top, right, top, .012f, handle)
        stroke(left, bottom, left, top, .012f, handle)
        stroke(right, bottom, right, top, .012f, handle)
        for (corner in 0..3) {
            val x = if (corner and 1 == 0) left else right
            val y = if (corner and 2 == 0) bottom else top
            rounded(x - .023f, y - .023f, x + .023f, y + .023f, .006f, .036f, handle)
        }
    }

    fun capsule(x0: Float, y0: Float, x1: Float, y1: Float, color: Int) =
        rounded(x0, y0, x1, y1, (y1 - y0) * .5f, .031f, color)

    fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Int) {
        val angle = kotlin.math.atan2(y1 - y0, x1 - x0)
        val dx = -sin(angle) * width * .5f
        val dy = cos(angle) * width * .5f
        polygon(listOf(Vector3(x0 + dx, y0 + dy, .034f), Vector3(x0 - dx, y0 - dy, .034f),
            Vector3(x1 - dx, y1 - dy, .034f), Vector3(x1 + dx, y1 + dy, .034f)), color)
    }

    fun rounded(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, z: Float, color: Int, segments: Int = 3) =
        polygon(outline(x0, y0, x1, y1, radius, z, segments), color)

    private fun outline(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, z: Float, segments: Int = 3): List<Vector3> = buildList(4 * (segments + 1)) {
        for (corner in 0..3) {
            val cx = if (corner == 0 || corner == 3) x1 - radius else x0 + radius
            val cy = if (corner < 2) y1 - radius else y0 + radius
            for (step in 0..segments) {
                val angle = ((corner + step.toDouble() / segments) * PI / 2).toFloat()
                add(Vector3(cx + radius * cos(angle), cy + radius * sin(angle), z))
            }
        }
    }

    private fun band(a: List<Vector3>, b: List<Vector3>, color: Int) {
        val base = append(a, color)
        val other = append(b, color)
        for (i in a.indices) {
            val j = (i + 1) % a.size
            triangle(base + i, base + j, other + j)
            triangle(base + i, other + j, other + i)
        }
    }

    private fun polygon(points: List<Vector3>, color: Int) {
        val base = append(points, color)
        for (i in 1 until points.lastIndex) triangle(base, base + i, base + i + 1)
    }

    private fun append(points: List<Vector3>, rgb: Int): Int {
        fun linear(shift: Int): Float {
            val srgb = ((rgb shr shift) and 255) / 255f
            return if (srgb <= .04045f) srgb / 12.92f else ((srgb + .055f) / 1.055f).pow(2.4f)
        }
        val color = Color4(linear(16), linear(8), linear(0), 1f)
        val base = positions.size
        positions.addAll(points)
        repeat(points.size) { colors.add(color) }
        return base
    }

    private fun triangle(a: Int, b: Int, c: Int) {
        indices.add(a)
        indices.add(b)
        indices.add(c)
    }

    fun model(): MeshModel = MeshModel(positions, indices, colors = colors)

    fun create(name: String): MeshResource = MeshResource.createWithMeshModel(model(), name = name)
}
