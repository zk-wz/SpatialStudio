package com.zkwz.spatialstudio.windowhost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect

/** Use the two separately bound editions. The canonical USD variant alone binds only Forward. */
internal class DeskCalendarAssets(private val context: Context, private val months: CalendarWidgetMonths, bundle: AssetBundle,
    private val aperture: WidgetApertureMaterials) :
    DeskTimeWidgetAssets(bundle, NEXT, PREVIOUS) {
    private val life = SupervisorJob()
    private val press = DeskCalendarPrint(context)
    private val groups = mutableMapOf<String, Group>()
    private val localeChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { groups.values.forEach { it.request() } }
    }

    override fun bind(root: Entity, widgetId: String, wake: () -> Unit): DeskWidgetFace {
        val group = groups.getOrPut(widgetId) {
            if (groups.isEmpty()) context.registerReceiver(localeChanges, IntentFilter(Intent.ACTION_LOCALE_CHANGED), Context.RECEIVER_NOT_EXPORTED)
            Group(widgetId)
        }
        val skins = ArrayList<Skin>(2)
        try {
            // Resolve the manifest's sole top-level child before adding the second scene as a sibling of its scope.
            skins.add(Skin(root, "FlipForward", group))
            val previous = bundle.loadModel(PREVIOUS)
            root.addChild(previous)
            skins.add(Skin(previous, "FlipBackward", group))
            val face = CalendarFace(group, skins, wake)
            skins[if (group.forward) 1 else 0].pose(0f, false) // Arm both editions at bind, not on the first click.
            group.attach(face)
            return face
        } catch (failure: Throwable) {
            skins.forEach { it.close() }; group.releaseIfEmpty(); throw failure
        }
    }

    private inner class Skin(model: Entity, clip: String, group: Group) : AutoCloseable {
        val scope = model.getChildren().single()
        private val tracks: List<Track>
        init {
            val calendar = scope.widgetChild("DeskCalendar")
            val rig = calendar.widgetChild("CalendarRig")
            // USD GeomSubsets are ordered as below. Some imports put their material array on the
            // parent mesh, others expose a one-slot child. Bind the per-instance slots, never the shared donor.
            fun bindMesh(entity: Entity, vararg slots: CalendarInk?) {
                fun visit(part: Entity) {
                    val materials = part.components.get<ModelComponent>()?.materials
                    if (materials != null) for (i in 0 until materials.size) {
                        val donor = materials[i] as PhysicallyBasedMaterial
                        val name = donor.getName().substringAfterLast('/')
                        if (name == "Material_006" || (materials.size == 1 && part.getName() == "Material_006")) {
                            materials[i] = group.material(null, donor)
                            continue
                        }
                        if (name == "paper_2_001") continue
                        val slot = slots.firstOrNull { it != null && (it.materialName == name || it.materialName == part.getName()) }
                            ?: slots.getOrNull(i)
                        if (slot != null) materials[i] = group.material(slot, donor)
                    }
                    part.getChildren().forEach(::visit)
                }
                visit(entity)
            }
            bindMesh(rig.widgetChild("Page_Forward"), CalendarInk.FRONT, CalendarInk.FRONT_BACK)
            bindMesh(rig.widgetChild("Page_Backward"), CalendarInk.BACK, CalendarInk.BACK_FRONT)
            bindMesh(calendar.widgetChild("Front_Stack"), CalendarInk.UNDER, null)
            val stand = calendar.widgetChild("Stand").widgetChild("Plane_028")
            bindMesh(stand, null, CalendarInk.STAND)
            tracks = model.findSkeletonRootEntity(true).map { target ->
                val resources = target.getAnimationResources()
                Track(target, resources.firstOrNull { it.getName() == clip } ?: resources.single())
            }
        }
        fun pose(phase: Float, play: Boolean) { tracks.forEach { it.pose(phase, play) } }
        fun playhead() = tracks.firstOrNull()?.playhead()
        override fun close() { tracks.forEach { it.close() } }
    }

    private class Track(private val entity: Entity, private val clip: AnimationResource) : AutoCloseable {
        private val once = lazy(LazyThreadSafetyMode.NONE) { clip.repeat(0) }
        private var player: AnimationPlaybackController? = null
        private var duration = 0f
        fun playhead(): Float? = player?.let { if (!it.valid || it.isComplete()) 1f else it.getTime() / duration }
        fun pose(phase: Float, play: Boolean) {
            // A finished one-shot is not a paused controller. Re-arm it instead of resuming a completed run.
            player?.let { if (!it.valid || it.isComplete()) { it.close(); player = null } }
            val p = player ?: entity.playAnimation(once.value).also {
                player = it; duration = it.getDuration()
                it.setSpeed(duration / (TURN_NS / 1_000_000_000f))
            }
            p.pause()
            p.setTime(duration * phase)
            if (play) p.resume()
        }
        override fun close() {
            player?.let { if (it.valid) it.stop(); it.close() }
            if (once.isInitialized()) once.value.close()
        }
    }

    private inner class CalendarFace(val group: Group, val skins: List<Skin>, val wake: () -> Unit) : DeskWidgetFace {
        private var active = -1
        fun playhead() = skins[active].playhead()
        fun show(forward: Boolean, phase: Float, play: Boolean = false) {
            val index = if (forward) 0 else 1
            if (active != index) {
                skins[1 - index].scope.enabled = false; skins[index].scope.enabled = true; active = index
            }
            skins[index].pose(phase, play)
        }
        override fun step(nowNs: Long, reduced: Boolean): Boolean = group.step(nowNs, reduced)
        override fun close() {
            if (group.faces.remove(this)) { skins.forEach { it.close() }; group.releaseIfEmpty() }
        }
    }

    private data class Request(val from: YearMonth, val to: YearMonth, val today: LocalDate, val locale: Locale)

    /** One print transaction and one frame cursor per business ID, including newly attached portal replicas. */
    private inner class Group(private val id: String) {
        val faces = mutableSetOf<CalendarFace>()
        // Null is the unprinted blue stand. It shares the donor texture and is never re-inked.
        private val stock = mutableMapOf<CalendarInk?, PhysicallyBasedMaterial>()
        private val leases = mutableMapOf<PrintPlate, TextureResource>()
        private var bound: Map<CalendarInk, PrintPlate> = emptyMap()
        private val month = months.month(id)
        private var current = month.value
        private var requested: Request? = null
        private var turning: Request? = null
        private var landing: Map<CalendarInk, PrintPlate>? = null
        private var printJob: Job? = null
        private var failure: Exception? = null
        private var start = Long.MIN_VALUE
        private var frame = Long.MIN_VALUE
        private var holdingEnd = false
        var forward = true
            private set
        private val scope = CoroutineScope(SupervisorJob(life) + Dispatchers.Main.immediate)
        fun attach(face: CalendarFace) {
            val playing = start != Long.MIN_VALUE && !holdingEnd
            // A portal added between presentation ticks joins the live native playhead, not frame zero.
            val phase = when {
                holdingEnd -> 1f
                playing -> faces.first().playhead() ?: (LIFT_PHASE + (frame - start) / TURN_NS.toFloat()).coerceAtMost(1f)
                else -> 0f
            }
            face.show(forward, phase, playing && phase < 1f)
            faces.add(face)
            if (faces.size == 1) {
                scope.launch { month.collect { request() } }
                scope.launch { months.currentDay.collect { request() } }
            }
        }
        fun material(slot: CalendarInk?, donor: PhysicallyBasedMaterial) = stock.getOrPut(slot) {
            val stand = slot == null || slot == CalendarInk.STAND
            PhysicallyBasedMaterial.create(if (stand) BlendingMode.OPAQUE else donor.getBlendingMode()).apply {
                setCullingMode(donor.getCullingMode()); setPolygonFillMode(donor.getPolygonFillMode())
                setDepthTest(donor.getDepthTest()); setDepthWrite(stand || donor.getDepthWrite())
                setOpacity(if (stand) 1f else donor.getOpacity()); setOpacityThreshold(donor.getOpacityThreshold())
                setBaseColor(donor.getBaseColor()); setRoughness(donor.getRoughness()); setMetallic(donor.getMetallic())
                setAmbientOcclusion(donor.getAmbientOcclusion()); setEmissiveColor(donor.getEmissiveColor())
                val ink = donor.getBaseColorTextureParameter()
                aperture.setBaseMap(this, MaterialTextureParameter(press.blank(stand), ink.sampler, ink.uvIndex))
                toGlobal()
            }
        }
        private fun reink(slot: CalendarInk, texture: TextureResource) {
            val mat = stock.getValue(slot)
            val parameter = mat.getBaseColorTextureParameter()
            aperture.setBaseMap(mat, MaterialTextureParameter(texture, parameter.sampler, parameter.uvIndex))
        }
        fun request() {
            if (turning != null) return // finish the physical sheet already in motion, then consume the latest cursor
            val req = Request(current, month.value, months.currentDay.value, context.resources.configuration.locales[0])
            if (requested == req) return
            requested = req
            printJob?.cancel()
            printJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                var warming = false
                try {
                    val flight = calendarPlates(req.from, req.to, req.today, req.locale)
                    // For either adjacent month, every sheet used in flight is already on the resting desk.
                    // Only cold starts, date/locale refreshes or nonadjacent jumps need new ink here.
                    val rest = if (req.from == req.to) flight else calendarPlates(req.to, req.to, req.today, req.locale)
                    if (req.from == req.to) {
                        if (rest != bound) {
                            retain(bound.values + rest.values)
                            prepare(rest); install(rest); faces.forEach { it.wake() }
                        }
                        // Let the caller commit the visible desk first. A queued turn supersedes speculation.
                        yield()
                        warming = true
                        val direction = if (forward) 1L else -1L
                        val next = req.to.plusMonths(direction)
                        val other = req.to.minusMonths(direction)
                        val ahead = calendarPlates(next, next, req.today, req.locale)
                        val behind = calendarPlates(other, other, req.today, req.locale)
                        retain(rest.values + ahead.values + behind.values)
                        // Warm both landings while idle. Keep partial work if a click interrupts the warm-up.
                        prepare(ahead); prepare(behind)
                    } else {
                        // Bound memory even when turns have been queued continuously with no idle preprint pass.
                        if (flight != bound || rest.values.any { it !in leases }) {
                            retain(bound.values + flight.values + rest.values)
                        }
                        if (flight != bound) { prepare(flight); install(flight) }
                        turning = req; forward = req.to > req.from
                        faces.forEach { it.wake() }
                        // Cold jump or interrupted warm-up: start the physical turn now, finish missing ink off Main.
                        prepare(rest); landing = rest
                        faces.forEach { it.wake() }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (e: Exception) {
                    if (warming) android.util.Log.w("DeskCalendar", "Unable to preprint adjacent month", e)
                    else { failure = e; faces.forEach { it.wake() } }
                }
            }
        }
        private suspend fun prepare(plates: Map<CalendarInk, PrintPlate>) {
            for (key in plates.values) if (key !in leases) leases[key] = press.acquire(key)
        }
        private fun install(plates: Map<CalendarInk, PrintPlate>) {
            for ((slot, key) in plates) if (bound[slot] != key) reink(slot, leases.getValue(key))
            bound = plates
        }
        private fun retain(keys: Collection<PrintPlate>) {
            val old = leases.keys.iterator()
            while (old.hasNext()) {
                val key = old.next()
                if (key !in keys) { old.remove(); press.release(key) }
            }
        }
        fun step(nowNs: Long, reduced: Boolean): Boolean {
            failure?.let { throw it }
            val turn = turning ?: return false
            if (frame == nowNs) return !holdingEnd || landing != null
            frame = nowNs
            if (!reduced && !holdingEnd) {
                if (start == Long.MIN_VALUE) {
                    start = nowNs
                    faces.forEach { it.show(forward, LIFT_PHASE, play = true) }
                }
                // The SDK samples both separately authored forward-in-time clips. No per-frame skeleton JNI.
                if (nowNs - start < TRAVEL_NS) return true
            }
            val rest = landing
            if (!holdingEnd && (!reduced || rest == null)) {
                // Present the authored endpoint once before resetting the rig under the landed print.
                faces.forEach { it.show(forward, 1f) }
                holdingEnd = true
                return rest != null
            }
            if (rest == null) return false // The visible endpoint is correct. The printer wakes us when ready.
            // Re-ink and re-arm in one ECS update, never expose the old month between them.
            install(rest)
            landing = null
            current = turn.to; turning = null; start = Long.MIN_VALUE; holdingEnd = false
            faces.forEach { it.show(forward, 0f) }
            request()
            return turning != null
        }
        fun releaseIfEmpty() {
            if (faces.isNotEmpty()) return
            groups.remove(id, this); scope.cancel()
            stock.values.forEach { aperture.forgetBaseMap(it); it.close() }
            stock.clear(); leases.keys.forEach(press::release); leases.clear()
            if (groups.isEmpty()) { context.unregisterReceiver(localeChanges); press.closeUploads() }
        }
    }
    override fun close() {
        for (group in groups.values.toList()) group.faces.toList().forEach { it.close() }
        life.cancel(); press.closeUploads()
        // Cancellation can race a worker reading the donor substrate. Recycle only after raster work leaves it.
        life.invokeOnCompletion { press.closeBitmaps() }
        super.close()
    }
    companion object {
        const val NEXT = "Scenes/NextMonth"
        const val PREVIOUS = "Scenes/PreviousMonth"
        private const val TURN_NS = 1_200_000_000L
        // In both 0–72 clips the moving hinge has lifted only 0.19° at frame 2 and 2.47° at frame 5.
        private const val LIFT_PHASE = 5f / 72f
        private const val TRAVEL_NS = TURN_NS * (72 - 5) / 72
    }
}
