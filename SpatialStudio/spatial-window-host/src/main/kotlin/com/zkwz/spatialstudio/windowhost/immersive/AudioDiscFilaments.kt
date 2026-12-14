package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.GuestSpectrum
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One dynamic mesh with independent core, local-light and opaque meter passes. */
internal class AudioDiscFilaments(style: AudioDiscStyle) : AutoCloseable {
    private val shape = AudioDiscShape(style)
    private val writeVertices = RawMeshBufferWriter { bytes -> bytes.asFloatBuffer().put(shape.vertices); true }
    private val writeInk = RawMeshBufferWriter { bytes ->
        bytes.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(shape.ink)
        true
    }
    val mesh: MeshResource = with(shape) {
        val wireIndices = style.rings*SIDES*STATIONS*6
        val glowIndices = style.rings*STATIONS*12
        val pinIndices = segments*(PIN_SIDES*6+(PIN_SIDES-2)*6)
        RawMeshDescriptorBuilder().use { builder ->
            builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = RECORD * Float.SIZE_BYTES))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, recordByteOffset = 3 * Float.SIZE_BYTES))
                .streamLayout(RawMeshStreamLayout(bufferSlot = 1, stride = Int.SIZE_BYTES))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, isNormalized = true, streamLayoutIndex = 1))
                .vertexCount(vertexCount).indexCount(wireIndices + glowIndices + pinIndices).indexType(MeshIndexSizeType.UNSIGNED_SHORT)
                .boundingBox(AudioDiscShape.bounds).isDynamic(true)
            builder.addSubMesh(0, wireIndices, 0, "Spectrum")
            builder.addSubMesh(wireIndices, glowIndices, 1, "Local light")
            builder.addSubMesh(wireIndices + glowIndices, pinIndices, 2, "Meter")
            builder.build().use { spec -> RawMesh.create(spec).use { raw ->
                    raw.populateVertexBuffer(0, writeVertices)
                    raw.populateVertexBuffer(1, writeInk)
                    raw.populateIndicesBuffer { bytes ->
                        val indices = bytes.asShortBuffer()
                        fun tri(a: Int, b: Int, c: Int) { indices.put(a.toShort()).put(b.toShort()).put(c.toShort()) }
                        fun quad(a: Int, b: Int, c: Int, d: Int) { tri(a,b,c); tri(c,b,d) }
                        for (ring in 0 until style.rings) for (s in 0 until STATIONS) {
                            val a = (ring*STATIONS+s)*SECTION
                            val b = (ring*STATIONS+(s+1)%STATIONS)*SECTION
                            for (k in 0 until SIDES) {
                                val j = (k+1) % SIDES
                                quad(a+k,b+k,a+j,b+j)
                            }
                        }
                        for (ring in 0 until style.rings) for (s in 0 until STATIONS) {
                            val a = (ring*STATIONS+s)*SECTION+SIDES
                            val b = (ring*STATIONS+(s+1)%STATIONS)*SECTION+SIDES
                            quad(a,b,a+1,b+1)
                            quad(a+2,b+2,a+3,b+3)
                        }
                        for (band in 0 until segments) {
                            val base = pins+band*PIN_SIDES*2
                            for (k in 0 until PIN_SIDES) {
                                val a = base+2*k; val b = base+2*((k+1)%PIN_SIDES)
                                quad(a,b,a+1,b+1)
                                if (k in 1 until PIN_SIDES-1) { tri(base+1,a+1,b+1); tri(base,b,a) }
                            }
                        }
                        true
                    }
                    MeshResource.createWithRawMesh(raw, "Spectrum filaments and meter").also { it.toGlobal() }
                } }
        }
    }

    fun present(motion: AudioDiscMotion, gain: Float) {
        if (shape.update(motion, gain)) {
            mesh.updateRawMeshVertexBuffer(0, writeVertices)
            if (shape.inkChanged) mesh.updateRawMeshVertexBuffer(1, writeInk)
        }
    }

    override fun close() = mesh.close()
}

/** The rendered vertex stream in model metres, independent of the Stage or native mesh lifetime. */
internal class AudioDiscShape(style: AudioDiscStyle) {
    val segments = style.segments
    val pins = style.rings*STATIONS*SECTION
    val vertexCount = pins+segments*PIN_SIDES*2
    private val subdivisions = STATIONS/segments
    private val riseBlend = FloatArray(subdivisions + 1) { i ->
        val ease = smooth(i.toFloat()/subdivisions)
        ease*ease
    }
    val vertices = FloatArray(vertexCount * RECORD)
    val ink = IntArray(vertexCount).apply { fill(-1, pins) }
    var inkChanged = false; private set
    private val rises = Array(style.rings) { FloatArray(STATIONS) }
    private val progress = FloatArray(style.rings) { -1f }
    private val waveInk = IntArray(style.rings) { -1 }
    private val shownPins = FloatArray(segments)
    private val pinAngles = FloatArray(segments) { 2f * PI.toFloat() * it / segments }
    private var idlePhase = 0f
    private var idleLight = 0f
    private val shown = Array(style.rings) { FloatArray(segments) }
    private var amplitude = style.amplitude
    private var revision = -1L

    init {
        initialisePins()
        drawPins()
        initialiseInk()
        for (ring in shown.indices) setWaveInk(ring, 0)
    }

    fun update(motion: AudioDiscMotion, gain: Float): Boolean {
        val gainChanged = amplitude != gain
        if (revision == motion.revision && !gainChanged) return false
        revision = motion.revision
        amplitude = gain
        inkChanged = false
        var changed = false
        for (r in shown.indices) {
            val age = motion.progress(r)
            if (age < 0f) {
                if (progress[r] >= 0f) {
                    progress[r] = -1f
                    collapseWave(r)
                    setWaveInk(r, 0)
                    changed = true
                }
                continue
            }
            val levels = motion.levels(r)
            val profileChanged = progress[r] < 0f || gainChanged || !levels.contentEquals(shown[r])
            if (profileChanged) {
                sampleProfile(levels, rises[r])
                levels.copyInto(shown[r])
            }
            if (profileChanged || age != progress[r]) {
                progress[r] = age
                drawWave(r, age)
                changed = true
            }
        }
        val idleChanged = idleLight != motion.idleLight || motion.idleLight > 0f && idlePhase != motion.idlePhase
        if (gainChanged || idleChanged || !motion.liveLevels.contentEquals(shownPins)) {
            idlePhase = motion.idlePhase
            idleLight = motion.idleLight
            motion.liveLevels.copyInto(shownPins)
            drawPins()
            changed = true
        }
        return changed
    }

    private fun initialiseInk() {
        // Every surface at this angle samples the same hue, even on the return half of the circle.
        for (s in 0 until STATIONS) {
            val u = AudioDiscPalette.u(s, STATIONS)
            for (ring in shown.indices) {
                val a = (ring*STATIONS+s)*SECTION
                for (k in 0 until SECTION) vertices[(a+k)*RECORD+3] = u
                vertices[(a+SIDES+1)*RECORD+4] = 1f
                vertices[(a+SIDES+3)*RECORD+4] = 1f
            }
        }
        for (band in 0 until segments) {
            val u = AudioDiscPalette.u(band*subdivisions, STATIONS)
            for (k in 0 until PIN_SIDES) {
                val a = pins+(band*PIN_SIDES+k)*2
                vertices[a*RECORD+3] = u
                vertices[(a+1)*RECORD+3] = u
            }
        }
    }

    private fun initialisePins() {
        fun base(vertex: Int, x: Float, z: Float) {
            val i = vertex*RECORD
            vertices[i] = x; vertices[i+1] = PIN_FOOT; vertices[i+2] = z
        }
        for (band in 0 until segments) {
            val s = band*subdivisions
            for (k in 0 until PIN_SIDES) {
                // Four rectangular corners in this band's tangent/radial frame.
                val tangent = if (k < 2) .0015f else -.0015f
                val radius = .034f + if (k == 0 || k == 3) .0015f else -.0015f
                val x = sinAngle[s]*radius + cosAngle[s]*tangent
                val z = cosAngle[s]*radius - sinAngle[s]*tangent
                val i = pins + (band*PIN_SIDES+k)*2
                base(i,x,z); base(i+1,x,z)
            }
        }
    }

    private fun sampleProfile(levels: FloatArray, out: FloatArray) {
        val lift = SPECTRUM_LIFT * amplitude
        val inversePeak = 1f / levels.max() // Only rings born from audible input have profiles.
        fun contour(level: Float): Float {
            val relative = level * inversePeak
            return lift * level * (.55f + .45f*relative*relative)
        }
        var from = contour(levels[0])
        for (band in levels.indices) {
            val to = contour(levels[(band+1)%segments])
            val start = band*subdivisions
            // Keep the crest and valley tangents flat; square the eased distance away from the valley.
            // Pick the high endpoint first so falling and rising shoulders are symmetric.
            if (to >= from) {
                val span = to-from
                for (i in 0 until subdivisions) out[start+i] = from + span*riseBlend[i]
            } else {
                val span = from-to
                for (i in 0 until subdivisions) out[start+i] = to + span*riseBlend[subdivisions-i]
            }
            from = to
        }
    }

    private fun drawPins() {
        val lift = SPECTRUM_LIFT * amplitude
        for (band in 0 until segments) {
            val rise = shownPins[band] * lift
            val excitation = AudioDiscPalette.excitation(rise)
            // Modulate the existing HSV palette along the meter, not the measured column height.
            val ambient = if (idleLight == 0f) 0f else {
                val sweep = .5f + .5f * cos(pinAngles[band] - idlePhase)
                idleLight * (.12f + .46f * sweep * sweep)
            }
            val energy = maxOf(excitation, ambient)
            val tip = restHeightM + PIN_REVEAL + rise
            val footV = .18f + .13f*energy
            val tipV = AudioDiscPalette.ridgeV(energy)
            for (k in 0 until PIN_SIDES) {
                val base = (pins+(band*PIN_SIDES+k)*2)*RECORD
                vertices[base+4] = footV
                vertices[base+RECORD+1] = tip
                vertices[base+RECORD+4] = tipV
            }
        }
    }

    private fun collapseWave(ring: Int) {
        val start = ring * STATIONS * SECTION * RECORD
        for (i in start until start + STATIONS * SECTION * RECORD step RECORD) {
            vertices[i] = 0f; vertices[i+1] = 0f; vertices[i+2] = 0f
        }
    }

    private fun setWaveInk(ring: Int, mask: Int) {
        if (waveInk[ring] == mask) return
        waveInk[ring] = mask
        inkChanged = true
        // Core is straight-alpha white; additive spill needs attenuated RGB, not alpha.
        // Store RGBA bytes as a little-endian int regardless of the buffer's native byte order.
        val core = (mask shl 24) or 0xffffff
        val spill = (255 shl 24) or (mask * 0x010101)
        val start = ring*STATIONS*SECTION
        for (s in start until start + STATIONS*SECTION step SECTION) {
            ink.fill(core, s, s+SIDES)
            ink.fill(spill, s+SIDES, s+SECTION)
        }
    }

    private fun drawWave(ring: Int, age: Float) {
        val radius = INNER_RADIUS + (RIM_RADIUS-INNER_RADIUS)*age
        val birth = (age / BIRTH_EDGE).coerceAtMost(1f)
        // Use distance to the rim measured in ring spacings, never the rank of surviving rings.
        val ringsToRim = (1f-age) * shown.size
        val fade = if (ringsToRim < 1f) OUTER_RING_INK * smooth(ringsToRim)
            else OUTER_RING_INK + (1f-OUTER_RING_INK)*smooth(((ringsToRim-1f)/5f).coerceAtMost(1f))
        setWaveInk(ring, (255f * smooth(birth) * fade).roundToInt())
        val t = ((age-BIRTH_EDGE) / (1f-BIRTH_EDGE-RIM_EDGE)).coerceIn(0f, 1f)
        val taper = 4f*t / (1f+3f*t)
        val width = 1.45f + (.60f-1.45f)*taper
        val heights = rises[ring]
        val inverseChord = 1f / (2f * radius * sinAngle[1])
        var out = ring*STATIONS*SECTION*RECORD
        for (s in heights.indices) {
            val sn = sinAngle[s]; val cs = cosAngle[s]
            val slope = (heights[(s+1)%STATIONS]-heights[(s+STATIONS-1)%STATIONS])*inverseChord
            val up = 1f/sqrt(1f+slope*slope)
            val alongSlope = -slope*up
            val baseHeight = restHeightM+heights[s]
            val energy = AudioDiscPalette.excitation(heights[s])
            val ridge = AudioDiscPalette.ridgeV(energy)
            // Cross the two spill ribbons so the halo stays visible even edge-on to the platter.
            // Both collapse in quiet sectors; only a rising crest develops a wide shoulder.
            val spill = energy * energy
            for (k in radial.indices) {
                val size = if (k < SIDES) width else spill
                val r = radius + radial[k]*size
                val height = vertical[k]*size
                val along = alongSlope*height
                vertices[out] = sn*r+cs*along
                vertices[out+1] = baseHeight+up*height
                vertices[out+2] = cs*r-sn*along
                if (k < SIDES) vertices[out+4] = ridge
                out += RECORD
            }
        }
    }

    companion object {
        const val restHeightM = .005f
        const val meterPickRadiusM = .036f
        const val meterFootM = PIN_FOOT
        const val meterRestTopM = restHeightM + PIN_REVEAL
        const val corePickRadiusM = .020f
        const val corePickBottomM = .013f
        const val corePickTopM = .070f

        // Selection and picking share the horizontal platter's stable central subject.
        private val subjectBottom = minOf(meterFootM, corePickBottomM)
        private val subjectTop = maxOf(meterRestTopM, corePickTopM)
        val subjectHalf = Vector3(maxOf(meterPickRadiusM, corePickRadiusM), (subjectTop - subjectBottom) * .5f,
            maxOf(meterPickRadiusM, corePickRadiusM))
        fun subjectCenter(modelCenter: Vector3) =
            Vector3(0f, (subjectBottom + subjectTop) * .5f, 0f) - modelCenter

        fun subjectBounds(modelCenter: Vector3): ContactBounds {
            val center = subjectCenter(modelCenter)
            return ContactBounds(center - subjectHalf, center + subjectHalf)
        }

        // At 180% and a full band the post tip reaches 127.2 mm; retain the authored center.
        val bounds = BoundingBox(Vector3(0f, .055f, 0f), Vector3(.154f, .073f, .154f))
    }
}

private fun smooth(t: Float) = t*t*(3f-2f*t)

private const val INNER_RADIUS = .043f
private const val RIM_RADIUS = .145f
private const val BIRTH_EDGE = 1f / 24f
private const val RIM_EDGE = 1f / 16f
private const val OUTER_RING_INK = .15f

private const val SPECTRUM_LIFT = .059f
private const val PIN_FOOT = AudioDiscShape.restHeightM
private const val PIN_REVEAL = .016f

private const val RECORD = 5 // x, y, z, u, v in one native stream
private const val STATIONS = GuestSpectrum.BANDS*3 // circular silhouette stays smooth at every spectrum resolution
private const val SIDES = 4
private const val SECTION = SIDES+4
private const val PIN_SIDES = 4
private val sinAngle = FloatArray(STATIONS) { sin(it*2*PI/STATIONS).toFloat() }
private val cosAngle = FloatArray(STATIONS) { cos(it*2*PI/STATIONS).toFloat() }
private val radial = floatArrayOf(.00078f, 0f, -.00078f, 0f, -.0072f, .0072f, 0f, 0f)
private val vertical = floatArrayOf(0f, .00078f, 0f, -.00078f, 0f, 0f, -.0062f, .0062f)
