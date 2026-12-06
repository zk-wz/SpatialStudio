package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.GuestSpectrum
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** One dynamic mesh: filaments, inner collar and upright meter pins share the same angular ink. */
internal class AudioDiscFilaments(style: AudioDiscStyle) : AutoCloseable {
    private val shape = AudioDiscShape(style)
    private val writeVertices = RawMeshBufferWriter { bytes -> bytes.asFloatBuffer().put(shape.vertices); true }
    val mesh: MeshResource = with(shape) {
        val solidIndices = (style.rings*SIDES+COLLAR_SECTION)*STATIONS*6 + segments*(PIN_SIDES*6+(PIN_SIDES-2)*6)
        val glowIndices = style.rings*STATIONS*12
        RawMeshDescriptorBuilder().use { builder ->
            builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = RECORD * Float.SIZE_BYTES))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, recordByteOffset = 3 * Float.SIZE_BYTES))
                .streamLayout(RawMeshStreamLayout(bufferSlot = 1, stride = Int.SIZE_BYTES))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, isNormalized = true, streamLayoutIndex = 1))
                .vertexCount(vertexCount).indexCount(solidIndices + glowIndices).indexType(MeshIndexSizeType.UNSIGNED_SHORT)
                .boundingBox(BoundingBox(Vector3(0f, .055f, 0f), Vector3(.154f, .065f, .154f))).isDynamic(true)
            builder.addSubMesh(0, solidIndices, 0, "Spectrum")
            builder.addSubMesh(solidIndices, glowIndices, 1, "Local light")
            builder.build().use { spec -> RawMesh.create(spec).use { raw ->
                    raw.populateVertexBuffer(0, writeVertices)
                    // The unlit shader modulates its texture with vertex colour. Never leave that input unspecified.
                    raw.populateVertexBuffer(1) { bytes ->
                        val rgba = bytes.asIntBuffer()
                        repeat(vertexCount) { rgba.put(-1) }
                        true
                    }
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
                        for (s in 0 until STATIONS) for (k in 0 until COLLAR_SECTION) {
                            val a = collar+s*COLLAR_SECTION
                            val b = collar+(s+1)%STATIONS*COLLAR_SECTION
                            val j = (k+1)%COLLAR_SECTION
                            quad(a+k,a+j,b+k,b+j)
                        }
                        for (band in 0 until segments) {
                            val base = pins+band*PIN_SIDES*2
                            for (k in 0 until PIN_SIDES) {
                                val a = base+2*k; val b = base+2*((k+1)%PIN_SIDES)
                                quad(a,b,a+1,b+1)
                                if (k in 1 until PIN_SIDES-1) { tri(base+1,a+1,b+1); tri(base,b,a) }
                            }
                        }
                        for (ring in 0 until style.rings) for (s in 0 until STATIONS) {
                            val a = (ring*STATIONS+s)*SECTION+SIDES
                            val b = (ring*STATIONS+(s+1)%STATIONS)*SECTION+SIDES
                            quad(a,b,a+1,b+1)
                            quad(a+2,b+2,a+3,b+3)
                        }
                        true
                    }
                    MeshResource.createWithRawMesh(raw, "Spectrum filaments and meter").also { it.toGlobal() }
                } }
        }
    }

    fun present(motion: AudioDiscMotion, gain: Float) {
        if (shape.update(motion, gain)) mesh.updateRawMeshVertexBuffer(0, writeVertices)
    }

    override fun close() = mesh.close()
}

/** The rendered vertex stream in model metres, independent of the Stage or native mesh lifetime. */
internal class AudioDiscShape(style: AudioDiscStyle) {
    val segments = style.segments
    val collar = style.rings*STATIONS*SECTION
    val pins = collar+STATIONS*COLLAR_SECTION
    val vertexCount = pins+segments*PIN_SIDES*2
    private val subdivisions = STATIONS/segments
    private val weights = Array(subdivisions) { i ->
        val t = i.toFloat()/subdivisions; val u = 1f-t
        floatArrayOf(u*u*u/6f, (4f-6f*t*t+3f*t*t*t)/6f, (1f+3f*t+3f*t*t-3f*t*t*t)/6f, t*t*t/6f)
    }
    val vertices = FloatArray(vertexCount * RECORD)
    private val heights = FloatArray(STATIONS)
    private val light = FloatArray(STATIONS)
    private val shown = Array(style.rings) { FloatArray(segments) }
    private var amplitude = style.amplitude
    private var revision = -1L

    init {
        initialiseHub()
        for (ring in shown.indices) shape(ring, shown[ring])
        initialiseInk()
    }

    fun update(motion: AudioDiscMotion, gain: Float): Boolean {
        val gainChanged = amplitude != gain
        if (revision == motion.revision && !gainChanged) return false
        revision = motion.revision
        amplitude = gain
        var changed = false
        for (r in shown.indices) {
            val levels = motion.levels(r)
            if (gainChanged || !levels.contentEquals(shown[r])) {
                shape(r, levels); levels.copyInto(shown[r]); changed = true
            }
        }
        return changed
    }

    private fun initialiseInk() {
        // Every surface at this angle samples the same hue, even on the return half of the circle.
        fun paint(vertex: Int, station: Int) {
            val offset = vertex * RECORD + 3
            vertices[offset] = AudioDiscPalette.u(station, STATIONS)
        }
        for (s in 0 until STATIONS) {
            for (ring in shown.indices) {
                val a = (ring*STATIONS+s)*SECTION
                for (k in 0 until SECTION) paint(a+k,s)
                vertices[(a+SIDES+1)*RECORD+4] = 1f
                vertices[(a+SIDES+3)*RECORD+4] = 1f
            }
            val a = collar+s*COLLAR_SECTION
            for (k in 0 until COLLAR_SECTION) paint(a+k,s)
        }
        for (band in 0 until segments) for (k in 0 until PIN_SIDES) {
            val a = pins+(band*PIN_SIDES+k)*2
            paint(a,band*subdivisions); paint(a+1,band*subdivisions)
        }
    }

    private fun initialiseHub() {
        fun base(vertex: Int, x: Float, z: Float) {
            val i = vertex*RECORD
            vertices[i] = x; vertices[i+1] = HUB_FOOT; vertices[i+2] = z
        }
        for (s in 0 until STATIONS) {
            for (k in 0 until COLLAR_SECTION) {
                val r = if (k < 2) .024f else .027f
                base(collar+s*COLLAR_SECTION+k, sinAngle[s]*r, cosAngle[s]*r)
            }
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

    private fun shape(ring: Int, levels: FloatArray) {
        val fraction = ring.toFloat() / shown.lastIndex
        val radius = .043f + .102f*fraction
        val lift = .050f - .017f*fraction
        for (s in heights.indices) {
            val b = s / subdivisions
            val w = weights[s % subdivisions]
            val n = levels.size
            val level = amplitude * (w[0]*levels[(b+n-1)%n] + w[1]*levels[b] + w[2]*levels[(b+1)%n] + w[3]*levels[(b+2)%n])
            val rise = lift * level
            val energy = AudioDiscPalette.excitation(rise)
            light[s] = energy
            heights[s] = WIRE_REST + rise
            if (ring == 0) {
                // Both straddle the idle wire. On a crest the sleeve reveals less and the bars reach further.
                val collarTip = heights[s] + HUB_REVEAL / (1f + 16f*rise)
                val i = (collar+s*COLLAR_SECTION+1)*RECORD+1
                vertices[i] = collarTip; vertices[i+RECORD] = collarTip
                for (k in 0 until COLLAR_SECTION) {
                    val v = if (k == 1 || k == 2) .35f else .24f
                    vertices[(collar+s*COLLAR_SECTION+k)*RECORD+4] = v * (.6f + .4f*energy)
                }
                if (s % subdivisions == 0) {
                    val barTip = heights[s] + HUB_REVEAL + .16f*rise
                    for (k in 0 until PIN_SIDES) {
                        val base = (pins+(b*PIN_SIDES+k)*2)*RECORD
                        vertices[base+4] = .18f + .13f*energy
                        vertices[base+RECORD+1] = barTip
                        vertices[base+RECORD+4] = AudioDiscPalette.ridgeV(energy)
                    }
                }
            }
        }
        val inverseChord = 1f / (2f * radius * sinAngle[1])
        var out = ring*STATIONS*SECTION*RECORD
        for (s in heights.indices) {
            val sn = sinAngle[s]; val cs = cosAngle[s]
            val slope = (heights[(s+1)%STATIONS]-heights[(s+STATIONS-1)%STATIONS])*inverseChord
            val up = 1f/sqrt(1f+slope*slope)
            val energy = light[s]
            val ridge = AudioDiscPalette.ridgeV(energy)
            // Cross the two spill ribbons so the halo stays visible even edge-on to the platter.
            // Both collapse in quiet sectors; only a rising crest develops a wide shoulder.
            val spread = energy * energy
            for (k in radial.indices) {
                val size = if (k < SIDES) 1f else spread
                val r = radius + radial[k]*size
                val height = vertical[k]*size
                val along = -slope*up*height
                vertices[out] = sn*r+cs*along
                vertices[out+1] = heights[s]+up*height
                vertices[out+2] = cs*r-sn*along
                if (k < SIDES) vertices[out+4] = ridge
                out += RECORD
            }
        }
    }
}

private const val WIRE_REST = .005f
private const val HUB_FOOT = -.003f
private const val HUB_REVEAL = WIRE_REST - HUB_FOOT

private const val RECORD = 5 // x, y, z, u, v in one native stream
private const val STATIONS = GuestSpectrum.BANDS*3 // circular silhouette stays smooth at every spectrum resolution
private const val SIDES = 4
private const val SECTION = SIDES+4
private const val COLLAR_SECTION = 4
private const val PIN_SIDES = 4
private val sinAngle = FloatArray(STATIONS) { sin(it*2*PI/STATIONS).toFloat() }
private val cosAngle = FloatArray(STATIONS) { cos(it*2*PI/STATIONS).toFloat() }
private val radial = floatArrayOf(.00078f, 0f, -.00078f, 0f, -.0072f, .0072f, 0f, 0f)
private val vertical = floatArrayOf(0f, .00078f, 0f, -.00078f, 0f, 0f, -.0062f, .0062f)
