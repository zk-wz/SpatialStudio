package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.toArgb
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Quiet drift and the musical response share the Stage clock, not the ring emission cadence. */
internal class AudioOrbMotion {
    private var lastFrame = Long.MIN_VALUE
    private var floatPhase = 0f
    private var turn = 0f
    private var energyEnvelope = 0f
    private var baseline = 0f
    private var accent = 0f
    private var musicBlend = 0f
    var revision = 0L; private set
    var lift = 0f; private set
    var lightRotation = restLightRotation; private set
    var coreScale = 1f; private set
    var rayScale = 1f; private set
    var flareScale = 1f; private set
    var flareGain = REST_FLARE; private set
    var pulse = REST_LIGHT; private set
    var sparkPhase = 0f; private set

    fun sleep() {
        lastFrame = Long.MIN_VALUE
        floatPhase = 0f; turn = 0f
        energyEnvelope = 0f; baseline = 0f; accent = 0f; musicBlend = 0f
        lift = 0f; lightRotation = restLightRotation; coreScale = 1f; rayScale = 1f
        flareScale = 1f; flareGain = REST_FLARE
        pulse = REST_LIGHT; sparkPhase = 0f
        revision++
    }

    fun step(now: Long, reduced: Boolean, energy: Float, onset: Float = 0f) {
        if (reduced) {
            if (lastFrame != Long.MIN_VALUE) sleep()
            return
        }
        val previous = lastFrame
        if (previous == now) return
        lastFrame = now
        if (previous == Long.MIN_VALUE) return
        val dt = minOf(now-previous, 50_000_000L) / 1_000_000_000f
        // Separate the brief rise above the music's local level from sustained loudness.
        // A held note raises the ball but does not trigger repeated flashes.
        val hit = ((energy-baseline)*3f).coerceIn(0f,1f)
        baseline += (energy-baseline) * (1f-exp(-dt/.4f))
        energyEnvelope += (energy-energyEnvelope) * (1f-exp(-dt / if (energy > energyEnvelope) .05f else .2f))
        accent += (hit-accent) * (1f-exp(-dt / if (hit > accent) .03f else .15f))
        val flash = maxOf(accent, (onset * 2.5f).coerceAtMost(1f))
        musicBlend = if (energy > 0f) minOf(1f, musicBlend + dt/.14f)
            else maxOf(0f, musicBlend - dt/.36f)
        val quiet = 1f - musicBlend*musicBlend*(3f-2f*musicBlend)
        floatPhase = (floatPhase + dt * 2.8f) % ORBIT
        turn = (turn + dt * (60f + 40f*energyEnvelope)) % 360f
        sparkPhase = (sparkPhase + dt * (.90f + 1.15f*energyEnvelope + 1.35f*flash)) % 1f
        val drift = sin(floatPhase)
        // Keep quiet notes low and give strong accents more travel without changing the light pulse.
        lift = (12f*quiet*drift + 48f*energyEnvelope*energyEnvelope + 42f*accent) * MM
        lightRotation = EulerAngles(pitch = 24f + 20f*drift, yaw = turn, roll = -20f + 15f*cos(floatPhase)).toQuat()
        coreScale = 1f + .025f*energyEnvelope + .045f*accent
        rayScale = 1f + .1f*energyEnvelope + .24f*flash
        pulse = (REST_LIGHT + .22f*energyEnvelope + .7f*flash).coerceAtMost(1f)
        flareScale = 1f + .17f*energyEnvelope + .22f*flash
        flareGain = REST_FLARE + .25f*energyEnvelope + .29f*flash
        revision++
    }

    private companion object {
        const val REST_LIGHT = .2f
        val restLightRotation: Quat = EulerAngles(pitch = 24f, roll = -5f).toQuat()
    }
}

/** Stage-owned static meshes, texture and paints shared by the Full and portal faces. */
internal class AudioOrbResources(private val bundle: AssetBundle) : AutoCloseable {
    private val materials = ArrayList<Material>(3)
    private lateinit var crystal: ShaderGraphMaterial
    private lateinit var burst: ShaderGraphMaterial
    private lateinit var flare: ShaderGraphMaterial
    private var crystalMesh: MeshResource? = null
    private var burstMesh: MeshResource? = null
    private var flareMesh: MeshResource? = null
    private var flareInk: TextureResource? = null
    private var paintedRevision = -1L
    private var paintedPulse = Float.NaN
    private var paintedFlareGain = Float.NaN
    private var paintedSparkPhase = Float.NaN

    fun prepare() {
        crystal = paint("Crystal", BlendingMode.OPAQUE, MaterialCullingMode.BACK, true)
        burst = paint("Burst", BlendingMode.ADD, MaterialCullingMode.NONE, false)
        crystalMesh = makeCrystal().also { it.toGlobal() }
        burstMesh = makeBurst().also { it.toGlobal() }
        val ink = Bitmap.createBitmap(AudioOrbInk.pixels(), AudioOrbInk.SIZE, AudioOrbInk.SIZE, Bitmap.Config.ARGB_8888)
        val texture = try {
            TextureResource.create(ink).also { it.toGlobal(); flareInk = it }
        } finally { ink.recycle() }
        // Same unlit ADD graph as the ring spill. The aperture binds it in place, so changing RGB
        // reaches the masked and unmasked faces alike without relying on alpha or donor synchronization.
        flare = paint("FilamentGlow", BlendingMode.ADD, MaterialCullingMode.NONE, false).apply {
            setParameter("baseMap", texture)
            setParameter("hasBaseMap", 1)
            setParameter("opacity", 1f)
        }
        paintFlare(REST_FLARE)
        flareMesh = makeFlare().also { it.toGlobal() }
    }

    private fun paint(name: String, mode: BlendingMode, culling: MaterialCullingMode, depthWrite: Boolean) =
        ShaderGraphMaterial.loadFromAssetBundle(bundle, "Scenes/AudioOrb/Root/$name").also(materials::add).apply {
            toGlobal()
            setBlendingMode(mode); setCullingMode(culling)
            setDepthTest(true); setDepthWrite(depthWrite)
        }

    fun present(motion: AudioOrbMotion) {
        if (paintedRevision == motion.revision) return
        paintedRevision = motion.revision
        if (paintedPulse != motion.pulse) {
            paintedPulse = motion.pulse
            crystal.setParameter("pulse", .45f * paintedPulse)
            burst.setParameter("pulse", paintedPulse)
        }
        if (paintedFlareGain != motion.flareGain) paintFlare(motion.flareGain)
        if (paintedSparkPhase != motion.sparkPhase) {
            paintedSparkPhase = motion.sparkPhase
            burst.setParameter("phase", paintedSparkPhase)
        }
    }

    private fun paintFlare(gain: Float) {
        flare.setParameter("baseColor", Vector4(gain, gain, gain, 1f))
        paintedFlareGain = gain
    }

    fun attach(parent: Entity): AudioOrbVisual {
        val light = Entity().also(parent::addChild)
        fun layer(mesh: MeshResource, material: Material): TransformComponent {
            val leaf = Entity().also(light::addChild)
            leaf.components.set(ModelComponent(mesh, material))
            return leaf.components.get<TransformComponent>()!!
        }
        return AudioOrbVisual(light.components.get<TransformComponent>()!!,
            layer(checkNotNull(crystalMesh), crystal), layer(checkNotNull(burstMesh), burst),
            layer(checkNotNull(flareMesh), flare))
    }

    /** Three crossed cards plus explicit normalized white RGBA8 for FilamentGlow's vertex ink. */
    private fun makeFlare(): MeshResource {
        val r = 46f * MM
        val x = Vector3(r, 0f, 0f); val y = Vector3(0f, r, 0f); val z = Vector3(0f, 0f, r)
        val stride = 6 * Float.SIZE_BYTES // XYZ, UV, packed RGBA8
        return RawMeshDescriptorBuilder().use { builder ->
            builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = stride))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2,
                    recordByteOffset = 3 * Float.SIZE_BYTES))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4,
                    isNormalized = true, recordByteOffset = 5 * Float.SIZE_BYTES))
                .vertexCount(12).indexCount(18).indexType(MeshIndexSizeType.UNSIGNED_SHORT)
                .boundingBox(BoundingBox(Vector3(0f), Vector3(r)))
            builder.addSubMesh(0, 18, 0, "Orb light")
            builder.build().use { spec -> RawMesh.create(spec).use { raw ->
                raw.populateVertexBuffer(0, RawMeshBufferWriter { bytes ->
                    bytes.order(ByteOrder.nativeOrder())
                    fun vertex(p: Vector3, u: Float, v: Float) {
                        bytes.putFloat(p.x).putFloat(p.y).putFloat(p.z).putFloat(u).putFloat(v).putInt(-1)
                    }
                    fun card(u: Vector3, v: Vector3) {
                        vertex(u * -1f - v, 0f, 0f); vertex(u - v, 1f, 0f)
                        vertex(v - u, 0f, 1f); vertex(u + v, 1f, 1f)
                    }
                    card(x, y); card(z * -1f, x); card(y, z)
                    true
                })
                raw.populateIndicesBuffer { bytes ->
                    val indices = bytes.order(ByteOrder.nativeOrder()).asShortBuffer()
                    for (base in 0..8 step 4) {
                        val a = base.toShort(); val b = (base + 1).toShort()
                        val c = (base + 2).toShort(); val d = (base + 3).toShort()
                        indices.put(a).put(b).put(c).put(c).put(b).put(d)
                    }
                    true
                }
                MeshResource.createWithRawMesh(raw, "audio-local-flare")
            } }
        }
    }

    private fun makeCrystal(): MeshResource {
        val mesh = EffectMesh()
        val facePalette = floatArrayOf(.10f, .60f, .35f, .85f, .15f, .39f)
        val facetGlints = floatArrayOf(.71f, .21f, .96f, .46f, .71f, .46f)
        for (side in facePalette.indices) {
            val palette = facePalette[side]
            fun corner(radius: Float, y: Float, twist: Float, next: Int): Vector3 {
                val angle = (side+next) * ORBIT/facePalette.size + twist
                return Vector3(radius*cos(angle), y, radius*sin(angle)) * MM
            }
            val a = corner(4.4f,-3.7f,-.14f,0); val b = corner(4.4f,-3.7f,-.14f,1)
            val c = corner(7.15f,.1f,.04f,0); val d = corner(7.15f,.1f,.04f,1)
            val e = corner(4.6f,3.6f,.22f,0); val f = corner(4.6f,3.6f,.22f,1)
            fun facet(u: Float, v0: Vector3, v1: Vector3, v2: Vector3) =
                mesh.triangle(v0, v1, v2, Vector2(u,height(v0)), Vector2(u,height(v1)), Vector2(u,height(v2)))
            facet(palette, Vector3(-.8f,-7.2f,.5f)*MM, a, b)
            facet(palette, a, c, b); facet(palette, b, c, d)
            facet(palette, c, e, d); facet(palette, d, e, f)
            facet(facetGlints[side], e, Vector3(.8f,7.2f,-.5f)*MM, f)
        }
        return mesh.build("audio-prism")
    }

    private fun makeBurst(): MeshResource {
        val mesh = EffectMesh()
        fun crossedGlow(u: Vector3, v: Vector3) {
            mesh.strip(1, .025f/32f, .975f/32f, point = { u * (2f*it-1f) }, span = { v })
        }
        val x = Vector3(22f*MM,0f,0f); val y = Vector3(0f,22f*MM,0f); val z = Vector3(0f,0f,22f*MM)
        crossedGlow(x, y); crossedGlow(z*-1f, x); crossedGlow(y*-1f, z)

        fun strand(row: Int, axis: Vector3, near: Float, far: Float, width: Float, curve: Float) {
            val wing = Vector3.cross(axis, Vector3(0f,1f,0f)).normalize()
            val up = Vector3.cross(axis, wing)
            // The compiled Burst material advances along U. Bend and slow the path in geometry,
            // then keep the narrow emissive spine and broader coloured shoulder on the same strand.
            val start = (row+.025f)/32f; val end = (row+.975f)/32f
            val slices = if (curve == 0f) 1 else 5
            val point: (Float) -> Vector3 = { t ->
                val spread = if (slices == 1) t else t*(1.75f-.75f*t)
                axis*((near + (far-near)*spread)*MM) + wing*(curve*MM*t*t) +
                    up*(.38f*curve*MM*sin(t*ORBIT)*t)
            }
            for (normal in listOf(wing, up)) {
                mesh.strip(slices, start, end, point) { t -> normal*(width*MM*(1f-.54f*t)) }
            }
        }

        // Five paired diffraction-like rays, with different reach at each end. Neither a lens
        // screen effect nor a ring of identical spikes.
        val spokes = floatArrayOf(.14f, .74f, 1.31f, 2.03f, 2.64f)
        for (i in spokes.indices) {
            val angle = spokes[i]
            val axis = Vector3(cos(angle),sin(angle),.24f*cos(2f*angle)).normalize()
            strand(i+1, axis, 2f, 59f+4f*i, 6f-.3f*i, 0f)
            strand(i+1, axis*-1f, 3f, 47f+6f*((i*3)%5), 4.8f, 0f)
        }

        for (row in 6..31) {
            val vertical = (2f*((row*11)%29)+1f)/29f - 1f
            val horizontal = sqrt(1f-vertical*vertical)
            val angle = row * 2.4f
            val axis = Vector3(horizontal*cos(angle), vertical, horizontal*sin(angle))
            val turn = if (row%2 == 0) 1f else -1f
            when (row) {
                in 6..11 -> strand(row, axis, 5f, 24f+4f*(row-6), 3f, turn*4f)
                in 12..23 -> strand(row, axis, 6f+row%4, 34f+4f*(row%5), 3.5f+.35f*(row%3), turn*(7f+row%5))
                else -> strand(row, axis, 12f+row%4, 71f+5f*(row%5), 3f+.5f*(row%4), turn*(13f+row%7))
            }
        }
        return mesh.build("audio-prismatic-burst")
    }

    override fun close() {
        flareMesh?.close(); burstMesh?.close(); crystalMesh?.close()
        materials.forEach { it.close() }
        flareInk?.close()
    }

    private fun height(point: Vector3) = (point.y/MM + 7.2f)/14.4f

    private class EffectMesh {
        private val positions = ArrayList<Vector3>()
        private val coordinates = ArrayList<Vector2>()
        private val indices = ArrayList<Int>()

        fun triangle(a: Vector3, b: Vector3, c: Vector3, ua: Vector2, ub: Vector2, uc: Vector2) {
            val start = positions.size
            positions.add(a); positions.add(b); positions.add(c)
            coordinates.add(ua); coordinates.add(ub); coordinates.add(uc)
            indices.add(start); indices.add(start+1); indices.add(start+2)
        }

        fun strip(slices: Int, left: Float, right: Float, point: (Float) -> Vector3, span: (Float) -> Vector3) {
            for (i in 0..slices) {
                val t = i.toFloat()/slices
                val p = point(t); val cross = span(t)
                val index = positions.size
                positions.add(p-cross); positions.add(p+cross)
                coordinates.add(Vector2(t,left)); coordinates.add(Vector2(t,right))
                if (i != 0) {
                    indices.add(index-2); indices.add(index); indices.add(index-1)
                    indices.add(index-1); indices.add(index); indices.add(index+1)
                }
            }
        }

        fun build(name: String) = MeshResource.createWithMeshModel(MeshModel(positions, indices, uv0 = coordinates), name = name)
    }
}

internal class AudioOrbVisual(private val light: TransformComponent,
    private val crystal: TransformComponent, private val rays: TransformComponent,
    private val flare: TransformComponent) {
    private var revision = -1L
    private var coreScale = 1f
    private var rayScale = 1f
    private var flareScale = 1f

    fun present(motion: AudioOrbMotion) {
        if (revision == motion.revision) return
        revision = motion.revision
        light.position = center + vertical * motion.lift
        light.quaternion = motion.lightRotation
        if (coreScale != motion.coreScale) {
            coreScale = motion.coreScale
            crystal.scaleVector = Vector3(coreScale)
        }
        if (rayScale != motion.rayScale) {
            rayScale = motion.rayScale
            rays.scaleVector = Vector3(rayScale)
        }
        if (flareScale != motion.flareScale) {
            flareScale = motion.flareScale
            flare.scaleVector = Vector3(flareScale)
        }
    }

    private companion object {
        val center = Vector3(0f, 46f*MM, 0f)
        val vertical = discTopTilt.conjugate().rotateVector(Vector3(0f,1f,0f))
    }
}

/** One local texture: separate soft shoulders, a compact white core and tapered, asymmetric glints. */
internal object AudioOrbInk {
    const val SIZE = 128

    fun pixels(): IntArray {
        val angles = floatArrayOf(.17f, 1.06f, 1.83f, 2.58f, 3.54f, 4.51f, 5.44f)
        val lengths = floatArrayOf(.94f, .58f, .82f, .51f, .75f, .91f, .62f)
        val axesX = FloatArray(angles.size) { cos(angles[it]) }
        val axesY = FloatArray(angles.size) { sin(angles[it]) }
        return IntArray(SIZE*SIZE) { pixel ->
            val x = 2f * (pixel % SIZE) / (SIZE - 1) - 1f
            val y = 2f * (pixel / SIZE) / (SIZE - 1) - 1f
            val r2 = x*x + y*y
            if (r2 >= 1f) return@IntArray 0xff000000.toInt()

            val wide = .17f * disk(r2)
            val near = .27f * disk(r2 / .37f)
            val white = .76f * disk(r2 / .135f)
            var spire = 0f
            for (i in angles.indices) {
                val t = (x*axesX[i] + y*axesY[i]) / lengths[i]
                if (t <= 0f || t >= 1f) continue
                val lateral = abs(y*axesX[i] - x*axesY[i])
                val width = (if (i%2 == 0) .074f else .092f) * (1f - .83f*t)
                val spine = (1f - lateral / width).coerceAtLeast(0f)
                val onset = (t / .20f).coerceAtMost(1f)
                spire = maxOf(spire, .78f * onset * (1f - t*t) * spine*spine)
            }
            val hot = maxOf(white, spire)
            // Cyan and violet lobes separate around the white centre. Never tint the whole bloom
            // or the scene beneath it: black is neutral in the existing additive material.
            val streak = .5f + .5f*sin(4f*x - 5f*y + sin(5f*x + 2f*y))
            val air = 1f - hot
            Color(hot + air*((.43f+.49f*streak)*near + (.21f+.28f*streak)*wide),
                .97f*hot + air*((1f-.34f*streak)*near + (.82f-.34f*streak)*wide),
                .92f*hot + air*(near + wide), colorSpace = ColorSpaces.LinearSrgb).toArgb()
        }
    }

    private fun disk(r2: Float): Float {
        val rest = (1f - r2).coerceAtLeast(0f)
        return rest * rest
    }
}

private const val MM = .001f
private const val REST_FLARE = .46f
private val ORBIT = (2 * PI).toFloat()
