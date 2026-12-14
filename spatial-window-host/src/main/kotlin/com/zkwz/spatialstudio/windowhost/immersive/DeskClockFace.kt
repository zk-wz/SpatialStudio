package com.zkwz.spatialstudio.windowhost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import java.io.DataInputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Immutable evaluated donor outlines, bevel normals, depths, baselines and advances, in scene metres. */
internal class ClockGlyphBook private constructor(private val divider: Glyph, private val rows: List<Map<Char, Glyph>>) {
    private class Glyph(val advance: Float, val vertices: FloatArray, val indices: ShortArray) {
        val low = FloatArray(3) { Float.POSITIVE_INFINITY }
        val high = FloatArray(3) { Float.NEGATIVE_INFINITY }
        init {
            for (i in vertices.indices step 6) for (axis in 0..2) {
                val v = vertices[i + axis]
                low[axis] = minOf(low[axis], v); high[axis] = maxOf(high[axis], v)
            }
        }
    }
    private class Run(val glyph: Glyph, val offsetX: Float)

    fun time(text: String): MeshResource = mesh("Clock hours and minutes", listOf(text), 0)
    fun date(date: String, weekday: String, lunar: String): MeshResource = mesh("Clock date and divider", listOf(date, weekday, lunar), 1)

    /** One 54 mm atlas cell per emitting glyph, registered to the front bevel, behind its face. */
    fun timeSpill(text: String): MeshResource {
        val positions = ArrayList<Vector3>(4 * text.length)
        val uv = ArrayList<Vector2>(4 * text.length)
        val indices = ArrayList<Int>(6 * text.length)
        var x = 0f
        for (c in text) {
            val g = rows[0].getValue(c)
            val cx = x + (g.low[0] + g.high[0]) * .5f
            val cy = (g.low[1] + g.high[1]) * .5f
            val z = g.high[2] - .0001f
            val slot = c - '0'
            val u = (slot % 4) * .25f; val v = (slot / 4) * .25f
            val start = positions.size
            for (j in 0..1) for (i in 0..1) {
                positions += Vector3(cx + (i - .5f) * .054f, cy + (.5f - j) * .054f, z)
                // Bitmap rows start at the top; the SDK's textured MeshModel has V=0 at the bottom.
                uv += Vector2(u + i * .25f, 1f - (v + j * .25f))
            }
            indices.addAll(listOf(start, start + 2, start + 1, start + 1, start + 2, start + 3))
            x += g.advance
        }
        return MeshResource.createWithMeshModel(MeshModel(positions, indices, uv0 = uv), name = "Clock digit light").also { it.toGlobal() }
    }

    // Solid time and date meshes update independently; accessory mirrors borrow the same meshes.
    private fun mesh(name: String, lines: List<String>, first: Int): MeshResource {
        val runs = ArrayList<Run>()
        if (first != 0) runs.add(Run(divider, 0f))
        for ((line, text) in lines.withIndex()) {
            var x = 0f
            for (c in text) {
                val glyph = rows[first + line].getValue(c)
                runs.add(Run(glyph, x))
                x += glyph.advance
            }
        }
        val vertexCount = runs.sumOf { it.glyph.vertices.size / 6 }
        val indexCount = runs.sumOf { it.glyph.indices.size }
        fun lo(axis: Int) = runs.minOf { it.glyph.low[axis] + if (axis == 0) it.offsetX else 0f }
        fun hi(axis: Int) = runs.maxOf { it.glyph.high[axis] + if (axis == 0) it.offsetX else 0f }
        val low = Vector3(lo(0), lo(1), lo(2)); val high = Vector3(hi(0), hi(1), hi(2))
        return RawMeshDescriptorBuilder().use { builder ->
            builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = 24))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, recordByteOffset = 12))
                .vertexCount(vertexCount).indexCount(indexCount).indexType(MeshIndexSizeType.UNSIGNED_INT)
                .boundingBox(BoundingBox((low + high) * .5f, (high - low) * .5f))
                .addSubMesh(indexStart = 0, indexCount = indexCount, materialIndex = 0, name = name)
                .build().use { spec -> RawMesh.create(spec).use { raw ->
                    raw.populateVertexBuffer(0) { bytes ->
                        val dest = bytes.asFloatBuffer()
                        for (run in runs) {
                            val data = run.glyph.vertices
                            val start = dest.position()
                            dest.put(data)
                            if (run.offsetX != 0f) for (i in data.indices step 6) dest.put(start + i, data[i] + run.offsetX)
                        }
                        true
                    }
                    raw.populateIndicesBuffer { bytes ->
                        val dest = bytes.asIntBuffer()
                        var start = 0
                        for (run in runs) {
                            for (i in run.glyph.indices) dest.put(start + (i.toInt() and 65535))
                            start += run.glyph.vertices.size / 6
                        }
                        true
                    }
                    MeshResource.createWithRawMesh(raw, name).also { it.toGlobal() }
                } }
        }
    }

    companion object {
        fun read(context: Context): ClockGlyphBook = DataInputStream(context.assets.open("models/Clock/glyphs.bin").buffered()).use { input ->
            fun glyph(advance: Float): Glyph {
                val vertices = input.readInt()
                val indices = input.readInt()
                return Glyph(advance, FloatArray(vertices * 6) { input.readFloat() }, ShortArray(indices) { input.readShort() })
            }
            ClockGlyphBook(glyph(0f), List(4) {
                buildMap { repeat(input.readUnsignedShort()) { put(input.readChar(), glyph(input.readFloat())) } }
            })
        }
    }
}

internal class DeskClockAssets(private val context: Context, bundle: AssetBundle, private val glyphs: ClockGlyphBook) :
    DeskTimeWidgetAssets(bundle, SCENE) {
    private val views = mutableSetOf<ClockFace>()
    private var timeMesh: MeshResource? = null
    private var spillMesh: MeshResource? = null
    private val spillAtlas = lazy(LazyThreadSafetyMode.NONE) {
        val bitmap = context.assets.open("models/Clock/DigitSpill.png").use { BitmapFactory.decodeStream(it) }
        try { TextureResource.create(bitmap).also { it.toGlobal() } } finally { bitmap.recycle() }
    }
    private val spillMaterial = lazy(LazyThreadSafetyMode.NONE) { localLightSpill(spillAtlas.value, depthTest = true) }
    private val crystal = lazy(LazyThreadSafetyMode.NONE) {
        PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(.94f, .98f, 1f, 1f)); setOpacity(.075f)
            setMetallic(0f); setRoughness(.10f)
            setDepthTest(true); setDepthWrite(false); toGlobal()
        }
    }
    private var dateMesh: MeshResource? = null
    private var time = -1
    private var day: LocalDate? = null
    private var language: Locale? = null
    private var dirty = true
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            dirty = true
            views.forEach { it.wake() }
        }
    }

    private fun refresh() {
        if (!dirty) return
        val now = LocalDateTime.now()
        val minute = now.hour * 60 + now.minute
        val date = now.toLocalDate()
        val locale = context.resources.configuration.locales[0]
        if (time != minute) {
            val text = now.format(TIME)
            val next = glyphs.time(text)
            val spill = glyphs.timeSpill(text)
            views.forEach { it.digits.mesh = next; it.spill.mesh = spill }
            spillMesh?.close(); spillMesh = spill
            timeMesh?.close(); timeMesh = next; time = minute
        }
        if (day != date || language != locale) {
            val weekday = context.resources.getStringArray(R.array.widget_clock_weekdays)[date.dayOfWeek.value - 1]
            val lunar = CalendarWidgetDates.shortLunar(context, CalendarWidgetDates.lunar(date))
            val next = glyphs.date(date.format(DATE), weekday, lunar)
            views.forEach { it.footer.mesh = next }
            dateMesh?.close(); dateMesh = next; day = date; language = locale
        }
        dirty = false
    }

    /** GeomSubsets may be slots of the parent or individual child draws. Preserve the opaque enamel slots. */
    private fun bindCrystal(entity: Entity) {
        entity.getChildren().forEach(::bindCrystal)
        val slots = entity.components.get<ModelComponent>()?.materials ?: return
        for (i in 0 until slots.size) {
            val name = (slots[i] as? PhysicallyBasedMaterial)?.getName()?.substringAfterLast('/')
            if (name in CRYSTAL || (slots.size == 1 && entity.getName() in CRYSTAL)) slots[i] = crystal.value
        }
    }

    override fun bind(root: Entity, widgetId: String, wake: () -> Unit): DeskWidgetFace {
        val clock = root.getChildren().single().widgetChild("DeskClock")
        val old = clock.widgetChild("Cube_010").widgetChild("Mesh").components.get<ModelComponent>()!!
        val solidWhite = old.materials[0]
        dirty = true
        refresh()
        // The original mesh is in the donor's local Z-up basis. Generated type is already in
        // scene Y-up space, so attach at the SDK return, NOT under the converted DeskClock root.
        val digits = ModelComponent(timeMesh!!, solidWhite)
        val footer = ModelComponent(dateMesh!!, solidWhite)
        Entity().also { root.addChild(it); it.components.set(digits) }
        Entity().also { root.addChild(it); it.components.set(footer) }
        val spill = ModelComponent(spillMesh!!, spillMaterial.value)
        Entity().also { root.addChild(it); it.components.set(spill) }
        old.isVisible = false
        bindCrystal(clock.widgetChild("Cube_008").widgetChild("Cube_001"))
        bindCrystal(clock.widgetChild("Cube_011").widgetChild("Cube_003"))
        if (views.isEmpty()) context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_LOCALE_CHANGED)
        }, Context.RECEIVER_NOT_EXPORTED)
        return ClockFace(digits, footer, spill, wake).also(views::add)
    }

    private inner class ClockFace(val digits: ModelComponent, val footer: ModelComponent, val spill: ModelComponent,
                                  val wake: () -> Unit) : DeskWidgetFace {
        override fun step(nowNs: Long, reduced: Boolean): Boolean { refresh(); return false }
        override fun close() {
            if (!views.remove(this)) return
            if (views.isEmpty()) { context.unregisterReceiver(receiver); releaseMeshes() }
        }
    }
    private fun releaseMeshes() {
        timeMesh?.close(); timeMesh = null; dateMesh?.close(); dateMesh = null
        spillMesh?.close(); spillMesh = null
        time = -1; day = null; dirty = true
    }
    override fun close() {
        views.toList().forEach { it.close() }; releaseMeshes()
        if (spillMaterial.isInitialized()) spillMaterial.value.close()
        if (spillAtlas.isInitialized()) spillAtlas.value.close()
        if (crystal.isInitialized()) crystal.value.close()
        super.close()
    }
    companion object {
        const val SCENE = "Scenes/Clock"
        private val CRYSTAL = setOf("CrystalEdge_Cube_008", "Crystal_Cube_008", "CrystalEdge_Cube_011", "Crystal_Cube_011")
        private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
        private val DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ROOT)
    }
}
