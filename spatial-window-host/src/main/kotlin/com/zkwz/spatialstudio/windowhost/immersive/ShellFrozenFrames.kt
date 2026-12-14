package com.zkwz.spatialstudio.windowhost

import android.graphics.*
import android.hardware.HardwareBuffer
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.*
import java.time.Duration
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.roundToInt

/** Static producer surface, never subscribed to the business content after its one submission. */
internal class ShellFrozenImage(val width: Int, val height: Int, private val released: () -> Unit) : AutoCloseable {
    // Explicit queue bound; reservations include both queue buffers, aligned rows and producer scratch.
    val texture = SurfaceRenderTexture(width, height, maxBufferCount = 2).also { it.toGlobal() }
    val surface = try { checkNotNull(texture.acquireSurface()) } catch(error: Throwable) { texture.close(); throw error }
    val material = try {
        VideoMaterial(BlendingMode.TRANSPARENT, VideoDimensionMode.MONO, MaterialCullingMode.NONE,
            Color4(0f, 0f, 0f, 0f)).apply {
            bindSurfaceRenderTexture(texture); setDepthWrite(false); setDepthTest(false); toGlobal()
        }
    } catch(error: Throwable) {surface.release();texture.close();throw error}
    private var renderer: HardwareRenderer? = null
    private var node: RenderNode? = null
    private var references = 1
    private var closed = false
    fun retain(): ShellFrozenImage { check(!closed); references++; return this }

    /** Hardware Bitmap is GPU-backed; no Bitmap pixels/readback or CPU upload is used. */
    suspend fun draw(bitmap: Bitmap) = withTimeout(1_000) {
        suspendCancellableCoroutine<Unit> { continuation ->
            val root = RenderNode("desktop-frozen-frame").apply { setPosition(0, 0, width, height) }
            node = root
            root.beginRecording(width, height).apply {
                drawColor(Color.TRANSPARENT, BlendMode.CLEAR)
                drawBitmap(bitmap, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            root.endRecording()
            val output = HardwareRenderer().apply { setOpaque(false); setSurface(surface); setContentRoot(root) }
            renderer = output
            val executor = java.util.concurrent.Executor { Handler(Looper.getMainLooper()).post(it) }
            val flags = output.createRenderRequest().setFrameCommitCallback(executor) {
                // Queue consumption has its own Android release/acquire fence. This is not a CPU GPU-fence assertion.
                if (continuation.isActive) continuation.resume(Unit)
            }.syncAndDraw()
            if (flags and (HardwareRenderer.SYNC_CONTEXT_IS_STOPPED or HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND) != 0 && continuation.isActive)
                continuation.resumeWithException(IllegalStateException("Frozen output surface unavailable"))
        }
        // No shared GraphicsLayer remains under this renderer, and no autonomous producer may update it.
        renderer?.destroy(); renderer = null
        node?.discardDisplayList(); node = null
    }
    override fun close() {
        if (closed || --references != 0) return
        closed = true
        renderer?.destroy(); renderer = null
        node?.discardDisplayList(); node = null
        surface.release(); material.close(); texture.close(); released()
    }
}

internal data class ShellFrozenKey(val id: WindowId, val generation: Int, val revision: Int,
    val presenter: ModelWindow, val geometryRevision: Long, val width: Int, val height: Int, val epoch: Long)

/** One transaction owns all pending copies; only bounded immutable thumbnails survive the transfer. */
internal class ShellFrozenFrames(private val scene: ImmersiveScene) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var closed = false
    private var transaction: ShellDesktopPlan? = null
    private var pending: Job? = null
    private var failure = false
    private data class Prepared(val key: ShellFrozenKey, val full: ShellFrozenImage, val thumbnail: ShellFrozenImage) {
        fun close() {full.close();thumbnail.close()}
    }
    private val prepared = LinkedHashMap<WindowId, Prepared>()
    private val cache = LinkedHashMap<WindowId, ShellFrozenImage>(16, .75f, true)
    private var reservedBytes = 0L
    private var cachedBytes = 0L
    private var epoch = 0L
    var version by mutableLongStateOf(0L); private set
    val bytes get() = reservedBytes
    val count get() = cache.size
    var allocatedImages = 0; private set
    val transferCount get() = transfers.size
    fun cachedImages(): List<Triple<WindowId,Int,Int>> = cache.map { (id,image) ->Triple(id,image.width,image.height) }
    private val transfers = LinkedHashMap<WindowId, Transfer>()
    private var onboardingSuspended=false
    fun setOnboardingSuspended(value:Boolean) {
        onboardingSuspended=value
        transfers.values.forEach {it.anchor.enabled=!value}
    }
    val moving get() = transfers.isNotEmpty()
    fun blocked(id: WindowId) = id in transfers
    fun thumbnail(id: WindowId): ShellFrozenImage? = cache[id]

    private fun reserve(width: Int, height: Int): ShellFrozenImage {
        val bytes = imageBytes(width,height)
        // Evict unleased cold entries first; rack/transfer references retain their own allocation.
        while (reservedBytes + bytes > MAX_BYTES && cache.isNotEmpty()) {
            val entry = cache.entries.iterator().next(); dropCached(entry.key); version++
        }
        check(reservedBytes + bytes <= MAX_BYTES) { "Frozen GPU frame budget exhausted" }
        reservedBytes += bytes
        try {
            return ShellFrozenImage(width, height) { reservedBytes -= bytes; allocatedImages-- }.also {allocatedImages++}
        }
        catch (error: Throwable) { reservedBytes -= bytes; throw error }
    }

    private fun imageBytes(width: Int,height: Int)=((width.toLong()*4+255)/256)*256*height*2
    private fun dropCached(id: WindowId) {
        cache.remove(id)?.let {cachedBytes-=imageBytes(it.width,it.height);it.close()}
    }
    private fun cacheImage(id: WindowId,image: ShellFrozenImage) {
        dropCached(id);cache[id]=image;cachedBytes+=imageBytes(image.width,image.height)
        while(cachedBytes>CACHE_BYTES)dropCached(cache.entries.iterator().next().key)
        version++
    }

    /** null = real preparation pending; false = failed, source must remain usable. */
    fun prepare(plan: ShellDesktopPlan): Boolean? {
        if (transaction !== plan) {
            cancelPrepared()
            transaction = plan; failure = false
            val token = ++epoch
            val ids = plan.affected.filter { id ->
                val window = scene.windows[id]
                val wasActive=scene.shell.currentPlan?.windows?.get(id)?.interactive==true
                val nextActive=plan.windows[id]?.interactive==true
                window != null && window.currentContentPrepared &&
                    (wasActive!=nextActive || id in scene.shell.preparedHiddenIds && nextActive)
            }
            pending = scope.launch(start=CoroutineStart.LAZY) {
                try {
                    for (id in ids) {
                        val window = scene.windows[id] ?: error("Frozen source retired")
                        val record = scene.host.registry.windows.value[id] ?: error("Frozen source closed")
                        val geometry = window.contentGeometry
                        val key = ShellFrozenKey(id, record.generation, record.presentationRevision, window,
                            geometry.revision, geometry.widthPx, geometry.heightPx, token)
                        val running=transfers[id]
                        val cached=cache[id]
                        if(running!=null && cached!=null && running.key.generation==key.generation &&
                            running.image.width==key.width && running.image.height==key.height) {
                            prepared[id]=Prepared(running.key,running.image.retain(),cached.retain())
                            continue
                        }
                        val images = capture(window, key)
                        if (closed || epoch != token || !current(key)) {
                            images.close()
                            error("Frozen source changed")
                        }
                        prepared[id] = images
                    }
                } catch (error: CancellationException) { throw error }
                catch (error: Exception) {
                    if(epoch==token)failure = true
                    com.zkwz.spatialstudio.diagnostics.StructuredLog.event(com.zkwz.spatialstudio.diagnostics.LogLevel.WARN,
                        com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST, "desktop_frozen_frame", result = "failed",
                        fields = mapOf("reason" to error.javaClass.simpleName))
                } finally { if (epoch == token) pending = null }
            }
            pending?.start()
        }
        if (pending?.isActive == true) return null
        return !failure
    }

    private fun current(key: ShellFrozenKey): Boolean =
        scene.windows[key.id] === key.presenter && key.presenter.contentGeometry.revision == key.geometryRevision &&
            scene.host.registry.windows.value[key.id]?.let {
                it.generation == key.generation && it.presentationRevision == key.revision
            } == true

    private suspend fun capture(window: ModelWindow, key: ShellFrozenKey): Prepared {
        val fit = min(1f, 384f / maxOf(key.width, key.height))
        val small = reserve((key.width * fit).roundToInt().coerceAtLeast(1),
            (key.height * fit).roundToInt().coerceAtLeast(1))
        var full: ShellFrozenImage? = null
        var retained = false
        try {
            val output = reserve(key.width, key.height)
            full = output
            if (window.hostContent != null) {
                val scratch = ((key.width.toLong() * 4 + 255) / 256) * 256 * key.height
                check(reservedBytes + scratch <= MAX_BYTES) { "Frozen producer budget exhausted" }
                reservedBytes += scratch
                try {
                    withContext(NonCancellable) { checkNotNull(scene.bodyRaster(key.id)).freezeFrame(output, small) }
                } finally { reservedBytes -= scratch }
            } else check(withContext(NonCancellable) {
                scene.sink.freezeFrame(key.id, key.revision, key.width, key.height, output.surface,
                    small.surface, small.width, small.height)
            }) { "Guest frozen copy failed" }
            currentCoroutineContext().ensureActive()
            return Prepared(key, output, small).also { retained = true }
        } finally {
            if (!retained) { full?.close(); small.close() }
        }
    }

    /** Publish is after logical commit and certified target frames; the visual lease is not a body endpoint. */
    fun publish(plan: ShellDesktopPlan) {
        val prior = scene.shell.currentPlan
        val priorRackOffset=scene.desktopPresentation.rackPageOffset
        val targets=ArrayList<ShellTransitionTarget>(prepared.size)
        for ((id, images) in prepared) {
            val target = plan.windows[id]
            val window = scene.windows[id]
            if(target==null || window==null) {images.close();continue}
            val incoming = target.interactive && target.pose != null
            cacheImage(id,images.thumbnail)
            val slot = scene.desktopPresentation.rackMemberPose(if(incoming)prior?:plan else plan, id, window.geometry,
                ensureVisible=!incoming,offset=if(incoming)priorRackOffset else scene.desktopPresentation.rackPageOffset) ?: window.shellPose()
            val from = if (incoming && id in prior?.topology?.membership.orEmpty()) slot else window.shellPose()
            val to = if (incoming) checkNotNull(target.pose) else slot
            val transfer = transfers[id]?.also {it.retarget(images.key,images.full,incoming,window.geometry)}
                ?: Transfer(id,images.key,images.full,from,incoming,window.geometry).also {transfers[id]=it}
            targets+=ShellTransitionTarget(transfer.target,to)
            scene.releaseInput(window)
            val lease = checkNotNull(scene.scheduler.acquire(window.poseTarget, ShellPoseDriver.DESKTOP))
            val current = window.shellPose()
            scene.scheduler.presentDirect(lease, current.position, current.rotation, current.scale, 0f); lease.close()
            if (!incoming) {if(scene.focused==id)scene.activate(null);window.minimize(true)}
        }
        val iterator=transfers.iterator()
        while(iterator.hasNext()) {
            val (id,transfer)=iterator.next()
            if(id in prepared)continue
            val target=plan.windows[id]
            val window=scene.windows[id]
            val pose=if(target?.interactive==true)target.pose
                else if(plan.topology.mode==ShellDesktopMode.FOCUS && window!=null)
                    scene.desktopPresentation.rackMemberPose(plan,id,transfer.geometry,ensureVisible=false)
                else null
            if(pose==null) {transfer.close();iterator.remove();version++;continue}
            transfer.incoming=target?.interactive==true
            targets+=ShellTransitionTarget(transfer.target,pose)
        }
        if(targets.isNotEmpty())scene.scheduler.submit(ShellTransitionBatch(targets,
            (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion))
        prepared.clear(); transaction = null
    }

    fun retargetRack(plan: ShellDesktopPlan) {
        val targets=transfers.values.filter {!it.incoming}.mapNotNull {transfer ->
            scene.desktopPresentation.rackMemberPose(plan,transfer.id,transfer.geometry,ensureVisible=false)
                ?.let {ShellTransitionTarget(transfer.target,it)}
        }
        if(targets.isNotEmpty())scene.scheduler.submit(ShellTransitionBatch(targets,
            (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion))
    }

    private inner class Transfer(val id: WindowId, var key: ShellFrozenKey, var image: ShellFrozenImage, from: ShellPose,
        var incoming: Boolean, var geometry: ModelGeometry) : AutoCloseable {
        val anchor = Entity()
        private val visual = Entity()
        val target = ShellTargetId.Region(scene.nextRegionId())
        private val binding: AutoCloseable
        private val draw: AutoCloseable
        private var drawGeometry=ModelGeometry(image.width,image.height,1,1f,1f)
        init {
            scene.owner.addChild(anchor); anchor.addChild(visual);anchor.enabled=!onboardingSuspended
            visual.components.set(VideoComponent(scene.resources.surfaceMesh, image.material))
            visual.components.get<TransformComponent>()!!.scaleVector = Vector3(geometry.widthM, geometry.heightM, 1f)
            binding = scene.scheduler.bind(target, from) { position, rotation, scale, _ ->
                anchor.components.get<TransformComponent>()!!.apply { this.position = position; quaternion = rotation; scaleVector = Vector3(scale) }
            }
            val lease = checkNotNull(scene.scheduler.acquire(target, ShellPoseDriver.DESKTOP))
            scene.scheduler.presentDirect(lease, from.position, from.rotation, from.scale); lease.close()
            draw = scene.drawLayers.register(visual, target.id, {drawGeometry}) { 2 }
        }
        /** Keep the scheduler binding: a reversal retains both its sampled value and velocity. */
        fun retarget(key: ShellFrozenKey,image: ShellFrozenImage,incoming: Boolean,geometry: ModelGeometry) {
            this.key=key;this.incoming=incoming;this.geometry=geometry
            if(this.image===image)image.close()
            else {
                val previous=this.image;this.image=image
                visual.components.set(VideoComponent(scene.resources.surfaceMesh,image.material));retire(previous)
            }
            visual.components.get<TransformComponent>()!!.scaleVector=Vector3(geometry.widthM,geometry.heightM,1f)
            drawGeometry=ModelGeometry(image.width,image.height,1,1f,1f)
        }
        fun finished() = !scene.scheduler.moving(target)
        override fun close() { draw.close(); binding.close(); anchor.destroy(); retire(image) }
    }
    private val retired = ArrayList<Pair<ShellFrozenImage, Long>>()
    fun retire(image: ShellFrozenImage) { retired += image to (scene.presentationFrame + 2) }
    fun appendStack(output: MutableList<ModelWindowStack.Window>, viewer: Vector3, forward: Vector3) {
        if(onboardingSuspended)return
        for (transfer in transfers.values) {
            val p = transfer.anchor.convertPositionTo(Vector3.ZERO, scene.owner) - viewer
            output += ModelWindowStack.Window(transfer.target.id, false,
                kotlin.math.sqrt(p.x*p.x+p.y*p.y+p.z*p.z), p.x*forward.x+p.y*forward.y+p.z*forward.z)
        }
    }
    fun tick() {
        val stale = retired.iterator()
        while (stale.hasNext()) { val entry = stale.next(); if (entry.second <= scene.presentationFrame) { entry.first.close(); stale.remove() } }
        val iterator = transfers.iterator()
        while (iterator.hasNext()) {
            val (id, transfer) = iterator.next()
            if (scene.host.registry.windows.value[id] == null || transfer.finished()) {
                if (transfer.incoming) scene.windows[id]?.let { window ->
                    val target = scene.shell.currentPlan?.windows?.get(id)
                    if (target?.interactive == true && target.pose != null) {
                        window.minimize(false)
                        val lease = scene.scheduler.acquire(window.poseTarget, ShellPoseDriver.DESKTOP)
                        if (lease != null) { scene.scheduler.presentDirect(lease, target.pose.position, target.pose.rotation, target.pose.scale, 1f); lease.close() }
                    }
                }
                transfer.close(); iterator.remove(); version++
            }
        }
    }
    fun remove(id: WindowId) {
        dropCached(id);transfers.remove(id)?.close()
        prepared.remove(id)?.close(); version++
    }
    fun cancelPrepared() {
        epoch++; pending?.cancel(); pending = null
        prepared.values.forEach {it.close()}; prepared.clear(); transaction = null
    }
    override fun close() {
        if (closed) return
        closed = true; cancelPrepared(); scope.cancel()
        transfers.values.forEach { it.close() }; transfers.clear()
        cache.values.forEach { it.close() }; cache.clear();cachedBytes=0; version++
        retired.forEach {it.first.close()}; retired.clear()
    }
    private companion object {
        const val MAX_BYTES = 96L * 1024 * 1024
        const val CACHE_BYTES = 32L * 1024 * 1024
    }
}
