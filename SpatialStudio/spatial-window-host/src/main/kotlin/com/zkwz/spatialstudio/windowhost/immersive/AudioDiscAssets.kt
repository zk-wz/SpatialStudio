package com.zkwz.spatialstudio.windowhost

import android.os.Handler
import android.os.Looper
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.math.EulerAngles
import com.zkwz.spatialstudio.runtime.api.GuestSpectrum
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Full instances and portals share one reader, visibility lease and motion. */
internal class AudioDiscAssets(private val source: GuestSpectrum, private val settings: AudioDiscSettings,
    private val aperture: WidgetApertureMaterials,
    private val bundle: AssetBundle) : DeskWidgetAssets {
    private val main = Handler(Looper.getMainLooper())
    private val faces = ArrayList<Face>()
    private var graphics: AudioDiscGeometry? = null
    private var orbGraphics: AudioOrbResources? = null
    private var style = settings.state.value
    private val motion = AudioDiscMotion(style)
    private val orbMotion = AudioOrbMotion()
    private var styleObserver: Job? = null
    private var inbox: Inbox? = null
    private var visible = true
    private var reducedMotion = false

    fun setReducedMotion(value: Boolean) {
        if (reducedMotion == value) return
        reducedMotion = value
        if (visible) faces.forEach { it.wake() }
    }

    /** Visible decoration uses the Stage clock even when the waveform has stopped consuming frames. */
    fun presentOrb(nowNs: Long, reduced: Boolean) {
        val graphics = orbGraphics ?: return
        if (!visible) return
        orbMotion.step(nowNs, reduced, (motion.orbDrive * style.amplitude).coerceAtMost(1f),
            (motion.flareOnset * style.amplitude).coerceAtMost(1f))
        graphics.present(orbMotion)
        for (i in faces.indices) faces[i].presentOrb()
    }

    /** The callback's array is borrowed. No Entity, scene list, or mutable animator ever touches the audio thread. */
    private inner class Inbox : Runnable, AutoCloseable {
        private val latest = FloatArray(GuestSpectrum.BANDS)
        private val peaks = FloatArray(latest.size)
        private var open = true
        private var posted = false
        private val lease = source.subscribe { levels ->
            synchronized(latest) {
                if (open && !latest.contentEquals(levels)) {
                    levels.copyInto(latest)
                    for (i in levels.indices) peaks[i] = maxOf(peaks[i], levels[i])
                    if (!posted) { posted = true; main.post(this) }
                }
            }
        }

        override fun run() {
            synchronized(latest) {
                posted = false
                if (!open) return
                motion.input(latest, peaks)
                peaks.fill(0f)
            }
            for (i in faces.indices) faces[i].wake()
        }

        override fun close() {
            synchronized(latest) { open = false }
            lease.close(); main.removeCallbacks(this)
        }
    }

    fun setVisible(value: Boolean) {
        if (value == visible) return
        visible = value
        if (visible) {
            listen()
            faces.forEach { it.wake() }
        } else {
            stopListening(); motion.clear(); orbMotion.sleep()
            faces.forEach { it.invalidate() }
        }
    }
    private fun listen() {
        if (!visible || faces.isEmpty() || inbox != null) return
        inbox = Inbox()
        styleObserver = CoroutineScope(Dispatchers.Main.immediate).launch { settings.state.collect(::applyStyle) }
    }

    private fun stopListening() {
        styleObserver?.cancel(); styleObserver = null
        inbox?.close(); inbox = null
    }

    private fun applyStyle(next: AudioDiscStyle) {
        if (next == style) return
        val geometry = graphics
        if (geometry != null && (next.startColor != style.startColor || next.endColor != style.endColor)) {
            geometry.recolor(next)
        }
        if (next.rings != style.rings || next.segments != style.segments) {
            geometry?.resize(next) { mesh -> faces.forEach { it.model.mesh = mesh } }
            motion.resize(next.rings, next.segments)
        }
        style = next
        geometry?.wires?.present(motion, next.amplitude)
        faces.forEach { it.invalidate() }
    }

    override fun create() = Entity()
    override fun bind(root: Entity, widgetId: String, wake: () -> Unit): DeskWidgetFace {
        applyStyle(settings.state.value)
        val view = Entity().also(root::addChild)
        try {
            val geometry = graphics ?: AudioDiscGeometry(aperture, bundle).also {
                try { it.prepare(style) } catch (failure: Throwable) { it.close(); throw failure }
                graphics = it
            }
            val orb = orbGraphics ?: AudioOrbResources(bundle).also {
                try { it.prepare() } catch (failure: Throwable) { it.close(); throw failure }
                orbGraphics = it
            }
            // The top normal is +Y tilted only 16° towards logical +Z; the menu/grab frame stays upright.
            root.components.get<TransformComponent>()!!.quaternion = discTopTilt
            val face = Face(view, geometry, orb.attach(view), wake)
            faces.add(face)
            try { listen() } catch (failure: Throwable) { faces.remove(face); throw failure }
            return face
        } catch (failure: Throwable) {
            view.destroy()
            if (faces.isEmpty()) release()
            throw failure
        }
    }

    private inner class Face(private val view: Entity, private val g: AudioDiscGeometry,
        private val orb: AudioOrbVisual, val wake: () -> Unit) : DeskWidgetFace {
        private val platter = Entity().also(view::addChild)
        private val spin = platter.components.get<TransformComponent>()!!
        val model = ModelComponent(g.wires.mesh, g.materials)
        init { platter.components.set(model); orb.present(orbMotion) }
        private var drawnTurn = 0f
        private var revision = -1L

        fun presentOrb() = orb.present(orbMotion)
        fun invalidate() { revision = -1L; wake() }
        override fun step(nowNs: Long, reduced: Boolean): Boolean {
            val more = visible && motion.step(nowNs, reduced)
            if (revision == motion.revision) return more
            revision = motion.revision
            g.wires.present(motion, style.amplitude)
            if (motion.turn != drawnTurn) {
                drawnTurn = motion.turn; spin.quaternion = EulerAngles(yaw = drawnTurn).toQuat()
            }
            return more
        }

        override fun close() {
            if (!faces.remove(this)) return
            view.destroy()
            if (faces.isEmpty()) release()
        }
    }

    private fun release() {
        stopListening(); motion.clear(); orbMotion.sleep()
        graphics?.close(); graphics = null
        orbGraphics?.close(); orbGraphics = null
    }
    override fun close() {
        while (faces.isNotEmpty()) faces.last().close()
        bundle.close()
    }

}
