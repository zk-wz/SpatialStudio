package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.pico.spatial.core.ecs.AntiAliasingMode
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.SceneCaptureCameraPoseMode
import com.pico.spatial.core.ecs.SceneCaptureComponent
import com.pico.spatial.core.ecs.SceneCaptureFilterMode
import com.pico.spatial.core.ecs.SceneCaptureMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.RenderTextureDescriptor
import com.pico.spatial.core.ecs.resource.SamplerBorderColor
import com.pico.spatial.core.ecs.resource.SamplerMagFilter
import com.pico.spatial.core.ecs.resource.SamplerMinFilter
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.ecs.resource.TexturePixelFormat
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

/** Main-thread only. One pair of offscreen views for all cover skins in this Stage, including portal skins. */
internal class DeskNoteGlass(private val owner: Entity) : AutoCloseable {
    private class Receiver(val cover: Entity, val materials: Set<ShaderGraphMaterial>)
    private val receivers = ArrayList<Receiver>()
    val hasReceivers get() = receivers.isNotEmpty()
    private var pass: StereoPass? = null
    private var failed = false
    private var dirty = true
    // The authored inactive inputs are empty 1x1 RGBA. An imported material's old texture is not
    // ours to hold after replacing its slot (or after destroying the first portal replica).
    private var emptyCapture: MaterialTextureParameter? = null

    private fun inactiveInput(): MaterialTextureParameter {
        emptyCapture?.let { return it }
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        try {
            return MaterialTextureParameter(TextureResource.create(pixel).also { it.toGlobal() }, captureSampler())
                .also { emptyCapture = it }
        } finally { pixel.recycle() }
    }
    private var lastManualCapture = 0L
    private var lastViewChange = 0L
    private var lastPosition: Vector3? = null
    private var lastRotation: Quat? = null

    fun invalidate() { dirty = true }

    // Called after load, before insertion. The compiled cover defaults to transparent ink, not a paper image.
    fun bind(loadedScene: Entity): AutoCloseable {
        val scope = loadedScene.getChildren().single()
        val rig = scope.getChildren().single { it.getName() == "DeskNoteRig" }
        val cover = rig.getChildren().single { it.getName() == "Cover" }
        val materials = LinkedHashSet<ShaderGraphMaterial>()
        fun collect(entity: Entity) {
            entity.components[ModelComponent::class.java]?.materials?.forEach {
                if (it is ShaderGraphMaterial) materials.add(it)
            }
            entity.getChildren().forEach(::collect)
        }
        collect(cover)
        if (materials.isEmpty()) warn("cover_material_absent")
        val receiver = Receiver(cover, materials)
        receivers.add(receiver)
        // Both normal and portal skins are still hidden here. Exclude this subtree before a
        // previously bound, shared material can draw it into its own target.
        try { pass?.attach(receiver) } catch (failure: Exception) { stopFailed(failure) }
        dirty = true
        return AutoCloseable {
            if (receivers.remove(receiver)) {
                try { pass?.detach(receiver) } catch (failure: Exception) { stopFailed(failure) }
                dirty = true
                if (!hasReceivers) pause()
            }
        }
    }

    /** Motion selects the cadence only. Native captures obtain the optical pose of their own render frame. */
    fun tick(timeNanos: Long, position: Vector3?, rotation: Quat?, dynamicScene: Boolean) {
        if (!hasReceivers || failed) return
        if (dynamicScene) dirty = true
        if (position == null || rotation == null) {
            if (pass != null) pause()
            return
        }
        val p = lastPosition
        val q = lastRotation
        val first = p == null || q == null
        if (p == null || q == null || moved(p, position) || abs(Quat.dot(q, rotation)) < .9999985f) {
            if (!first) lastViewChange = timeNanos
            dirty = true
            lastPosition = position
            lastRotation = rotation
        }
        try {
            val active = pass ?: StereoPass(inactiveInput()).also {
                pass = it // owns partial allocations, too
                it.open()
                receivers.forEach(it::attach)
            }
            // Keep the render-loop pair synchronized through gaps between tracking samples.
            if (lastViewChange != 0L && timeNanos - lastViewChange < MOTION_TAIL_NS) {
                active.followView(true)
                return
            }
            val settled = active.followView(false)
            if (!settled && !first && (!dirty || timeNanos - lastManualCapture < STILL_SCENE_INTERVAL_NS)) return
            active.capture()
            dirty = false
            lastManualCapture = timeNanos
        } catch (failure: Exception) { stopFailed(failure) }
    }

    private fun stopFailed(failure: Exception) {
        failed = true
        releasePass()
        warn("capture_unavailable", failure)
    }

    private fun releasePass() {
        val active = pass
        pass = null
        active?.close()
        dirty = true
        lastPosition = null
        lastRotation = null
        lastManualCapture = 0L
        lastViewChange = 0L
    }

    fun pause() { releasePass(); failed = false }
    override fun close() {
        pause()
        receivers.clear()
        emptyCapture?.texture?.close()
        emptyCapture = null
    }

    private inner class StereoPass(private val empty: MaterialTextureParameter) : AutoCloseable {
        private val views = ArrayList<Entity>(2)
        private val components = ArrayList<SceneCaptureComponent>(2)
        private val targets = ArrayList<MaterialTextureParameter>(2)
        private val bound = LinkedHashSet<ShaderGraphMaterial>()
        private var following = false

        fun open() {
            val format = TexturePixelFormat.RGBA8_UNORM
            val descriptor = RenderTextureDescriptor(SIZE, SIZE, format)
            val sampler = captureSampler()
            for (eye in 0..1) {
                val texture = TextureResource.createRenderTexture(descriptor, "DeskNote stereo $eye")
                targets.add(MaterialTextureParameter(texture, sampler))
                texture.toGlobal()
            }
            for (eye in 0..1) {
                val entity = Entity()
                views.add(entity)
                val capture = SceneCaptureComponent().apply {
                    captureMode = SceneCaptureMode.MANUAL
                    captureIntervalSeconds = 0f // LOOP: one capture per native render frame, no Java submission.
                    cameraPoseMode = if (eye == 0) SceneCaptureCameraPoseMode.LEFT_EYE else SceneCaptureCameraPoseMode.RIGHT_EYE
                    filterMode = SceneCaptureFilterMode.EXCLUDE_RENDER_LIST
                    // Resolve subpixel geometry coverage *before* the cover magnifies this view.
                    antiAliasingMode = AntiAliasingMode.MSAA_2X
                    backgroundColor = Color4(0f, 0f, 0f, 0f)
                    useGlobalIBL = true
                    shadowingEnabled = true
                }
                entity.components.set(capture)
                owner.addChild(entity)
                components.add(capture)
                // The graph projects each eye's post-skin position into this exact symmetric frustum.
                capture.setPerspectiveCameraParameters(90f, 1f, .01f, 100f)
                check(capture.setColorRenderTarget(targets[eye].texture)) { "Color target rejected" }
            }
            for (component in components) for (view in views) component.addEntityToRenderList(view)
        }

        fun attach(receiver: Receiver) {
            for (component in components) component.addEntityToRenderList(receiver.cover, includeChildren = true)
            for (material in receiver.materials) if (bound.add(material)) {
                material.setParameter("LeftScene", targets[0])
                material.setParameter("RightScene", targets[1])
                material.setParameter("CaptureSize", SIZE.toFloat())
                material.setParameter("CaptureWeight", 1f)
            }
        }

        fun detach(receiver: Receiver) {
            // Rig teardown destroys this cover. A shared material stays bound on surviving skins;
            // retire the outgoing draw before removing its capture exclusion.
            receiver.cover.enabled = false
            for (material in receiver.materials) if (receivers.none { material in it.materials }) {
                if (bound.remove(material)) unbind(material)
            }
            for (component in components) component.removeEntityFromRenderList(receiver.cover)
        }

        fun followView(enable: Boolean): Boolean {
            if (following == enable) return false
            val mode = if (enable) SceneCaptureMode.LOOP else SceneCaptureMode.MANUAL
            for (component in components) component.captureMode = mode
            following = enable
            return true
        }

        fun capture() {
            views[0].captureSceneOnce()
            views[1].captureSceneOnce()
        }

        private fun unbind(material: ShaderGraphMaterial) {
            if (!material.valid) return
            try {
                material.setParameter("CaptureWeight", 0f)
                material.setParameter("LeftScene", empty)
                material.setParameter("RightScene", empty)
            } catch (failure: Exception) { warn("cover_reset_failed", failure) }
        }

        override fun close() {
            views.forEach { if (it.valid) it.destroy() }
            bound.forEach(::unbind)
            targets.forEach { it.texture.close() }
        }
    }

    private companion object {
        fun warn(reason: String, failure: Exception? = null) =
            StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, "desk_note_glass",
                result = reason, fields = failure?.let { mapOf("reason" to it.javaClass.simpleName) }.orEmpty())
        fun captureSampler() = MaterialTextureSampler().apply {
            magFilter = SamplerMagFilter.LINEAR
            minFilter = SamplerMinFilter.LINEAR
            sWrapMode = SamplerWrapMode.CLAMP_TO_BORDER
            tWrapMode = SamplerWrapMode.CLAMP_TO_BORDER
            borderColor = SamplerBorderColor.TRANSPARENT_BLACK
        }
        const val SIZE = 384 // actual texel grid passed to the phase-correct reconstruction
        const val STILL_SCENE_INTERVAL_NS = 33_333_333L
        const val MOTION_TAIL_NS = 60_000_000L
        fun moved(a: Vector3, b: Vector3): Boolean {
            val x = a.x - b.x; val y = a.y - b.y; val z = a.z - b.z
            return x*x + y*y + z*z > .00000025f
        }
    }
}
