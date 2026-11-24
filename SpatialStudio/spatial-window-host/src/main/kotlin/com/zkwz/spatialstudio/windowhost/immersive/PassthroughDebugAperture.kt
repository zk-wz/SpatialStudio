package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.tan

internal enum class PassthroughDebugShape(val labelResource: Int) {
    RECTANGLE(R.string.model_environment_passthrough_rectangle),
    POLYGON(R.string.model_environment_passthrough_polygon),
}

internal enum class PassthroughChromePart(val widthDp: Int, val centerDp: Float) {
    TITLE(ModelWindowChrome.TITLE_WIDTH_DP, 0f),
    CLOSE(ModelWindowChrome.ACTION_SIZE_DP + 2 * ModelWindowChrome.ACTION_PADDING_DP,
        (ModelWindowChrome.TITLE_WIDTH_DP + ModelWindowChrome.ACTION_SIZE_DP) / 2f + ModelWindowChrome.ACTION_PADDING_DP);

    val widthM get() = ModelWindowChrome.WIDTH_M * widthDp / ModelWindowChrome.WIDTH_DP
    val centerM get() = ModelWindowChrome.WIDTH_M * centerDp / ModelWindowChrome.WIDTH_DP
}

internal data class PassthroughChromeKey(val aperture: PassthroughDebugAperture, val part: PassthroughChromePart)

internal class PassthroughCornerReveal {
    private var startedAt: Long? = null

    fun begin(now: Long) { startedAt = now }
    fun clear() { startedAt = null }
    fun visible(now: Long): Boolean = startedAt?.let { now - it < 3_000_000_000L } == true
}

/** Stage-owned cutout, controls and one depth estimate for each completed placement. */
internal class PassthroughDebugAperture(
    private val scene: ImmersiveScene,
    val id: Int,
    initialPlacement: EnvironmentCutoutOpening? = null,
) : AutoCloseable {
    val shape = initialPlacement?.shape ?: PassthroughDebugShape.RECTANGLE
    var preparing by mutableStateOf(true)
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var measurement: Job? = null
    private var measurementPending = true
    private var draft = initialPlacement
    private var opening: EnvironmentCutoutOpening? = null
    private var lastOpening: EnvironmentCutoutOpening? = null
    private var riftBorder: PassthroughRiftBorder? = null
    private data class DepthMotion(val from: Float, val to: Float, val durationNanos: Long,
        var elapsedNanos: Long = 0, var lastFrame: Long = 0)
    private var depthMotion: DepthMotion? = null
    val placement get() = opening ?: draft
    private data class Control(val kind: ModelControl, val entity: Entity, val visual: Entity,
        val gpu: ModelControlVisual, val opacity: OpacityControllerComponent, val hit: AutoCloseable,
        val draw: AutoCloseable, var mark: PolygonResizeMark? = null)
    private val controls = linkedMapOf<Entity, Control>()
    private var grip: Control? = null
    val chromeAnchor get() = grip?.entity
    val closeChromeKey = PassthroughChromeKey(this, PassthroughChromePart.CLOSE)
    val chromeKeys = listOf(PassthroughChromeKey(this, PassthroughChromePart.TITLE), closeChromeKey)
    private val chromeMotion = ModelChromeMotion()
    private var chromeLastNear = 0L
    val chromeProgress get() = chromeMotion.progress
    private data class Drag(val control: Control, val opening: EnvironmentCutoutOpening, val start: Vector3,
        val remeasure: Boolean)
    private var drag: Drag? = null
    private var revealedCorner: Control? = null
    private var reveal = 0f
    private var revealFrame = 0L
    private val clickedCorners = PassthroughCornerReveal()

    fun beginPointerClick(now: Long) = clickedCorners.begin(now)
    fun showClickedCorners(now: Long) = clickedCorners.visible(now)

    fun ownsControl(entity: Entity) = entity in controls
    fun ownsControl(entityId: Long) = controls.keys.any { it.getUUID() == entityId }
    fun ownsResize(entity: Entity) = controls[entity]?.kind?.isResize == true

    fun beginDrag(target: Entity, point: Vector3, rayOrigin: Vector3?): Boolean {
        val control = controls[target] ?: return false
        val current = lastOpening ?: return false
        val start = project(current, point, rayOrigin) ?: return false
        val pending = measurementPending || measurement?.isActive == true || depthMotion != null
        cancelMeasurement()
        opening = current
        drag = Drag(control, current, start, pending)
        if (control.kind == ModelControl.DRAG && chromeProgress == 0f) control.opacity.opacity = 1f
        return true
    }

    fun dragTo(point: Vector3, rayOrigin: Vector3?) {
        val held = drag ?: return
        val initial = held.opening
        val projected = project(initial, point, rayOrigin) ?: return
        val delta = initial.rotation.conjugate().rotateVector(projected - held.start)
        if (delta.x == 0f && delta.y == 0f) {
            opening = initial
            return
        }
        val control = held.control.kind
        opening = if (control == ModelControl.DRAG) {
            initial.moveAlongOrbit(delta)
        } else {
            val halfWidth = initial.halfWidth + control.resizeX * delta.x
            val halfHeight = initial.halfHeight + control.resizeY * delta.y
            initial.copy(widthDegrees = degrees(halfWidth, initial.distance).coerceIn(WIDTH_DEGREES),
                heightDegrees = degrees(halfHeight, initial.distance).coerceIn(HEIGHT_DEGREES))
        }
    }

    private fun project(opening: EnvironmentCutoutOpening, point: Vector3, rayOrigin: Vector3?): Vector3? {
        if (rayOrigin == null) return point
        return ModelGesturePlane.intersect(opening.center, opening.forward, point, rayOrigin)
    }

    fun endDrag(remeasure: Boolean = true) {
        val held = drag ?: return
        drag = null
        measurementPending = remeasure && (held.remeasure || opening != held.opening)
    }

    fun nudge(horizontal: Int, vertical: Int) {
        val current = opening ?: return
        cancelMeasurement()
        val step = NUDGE_UNIT_OFFSET * current.distance
        opening = current.moveAlongOrbit(Vector3(horizontal * step, vertical * step, 0f))
        measurementPending = true
    }

    private fun measureDistance(current: EnvironmentCutoutOpening, first: Boolean) {
        measurementPending = false
        measurement = scope.launch {
            val distance = try {
                estimateDistance(current)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (first) {
                opening = current.copy(distance = distance ?: current.distance)
                draft = null
            } else if (distance != null && distance != current.distance) {
                val reducedMotion = (scene.activity.applicationContext as SpatialWindowHostProvider)
                    .desktopPreferences.reducedMotion
                depthMotion = DepthMotion(current.distance, distance, if (reducedMotion) 90_000_000L else 240_000_000L)
            }
        }
    }

    private suspend fun estimateDistance(current: EnvironmentCutoutOpening): Float? {
        val activity = scene.activity as? ImmersiveWorkspaceActivity
        if (activity?.requestApertureMesh() != true) return null
        val origin = scene.owner.convertPositionTo(current.origin, null)
        val forward = scene.owner.convertPositionTo(current.origin + current.forward, null) - origin
        val eye = scene.placementPose()?.position ?: origin
        val samples = current.depthSamples().map { scene.owner.convertPositionTo(it, null) }
        val nearest = scene.passthroughRoomDepth.measure(PassthroughDepthQuery(eye, origin, forward, samples)) ?: return null
        return (nearest - SURFACE_GAP_M).coerceIn(ModelWindowLimits.MIN_DISTANCE_M, AUTO_DISTANCE_CAP_M)
    }

    private fun cancelMeasurement() {
        measurement?.cancel()
        measurement = null
        measurementPending = false
        depthMotion = null
    }

    fun pauseMeasurement() {
        clickedCorners.clear()
        if (measurement?.isActive == true) {
            cancelMeasurement()
            measurementPending = true
        }
        depthMotion?.lastFrame = 0L
    }

    fun present(time: Long): EnvironmentCutoutOpening? {
        val displayed = opening
        if (displayed == null) {
            val pending = draft ?: initialOpening()?.also { draft = it } ?: return null
            if (measurementPending) measureDistance(pending, first = true)
            return null
        }
        val current = advanceDepth(displayed, time)
        opening = current
        if (current != lastOpening) {
            positionControls(current)
            lastOpening = current
        }
        preparing = false
        if (measurementPending && drag == null) measureDistance(current, first = false)
        return current
    }

    fun presentRift(opening: EnvironmentCutoutOpening, time: Long, reducedMotion: Boolean) {
        val border = riftBorder ?: PassthroughRiftBorder(scene, this).also { riftBorder = it }
        border.present(opening, time, reducedMotion)
    }

    fun clearRift() {
        riftBorder?.close()
        riftBorder = null
    }

    private fun advanceDepth(current: EnvironmentCutoutOpening, time: Long): EnvironmentCutoutOpening {
        val motion = depthMotion ?: return current
        if (motion.lastFrame != 0L) motion.elapsedNanos += (time - motion.lastFrame).coerceAtLeast(0L)
        motion.lastFrame = time
        val progress = (motion.elapsedNanos.toFloat() / motion.durationNanos).coerceAtMost(1f)
        if (progress == 1f) {
            depthMotion = null
            return current.copy(distance = motion.to)
        }
        return current.copy(distance = motion.from + (motion.to - motion.from) * FastOutSlowInEasing.transform(progress))
    }

    private fun initialOpening(): EnvironmentCutoutOpening? {
        val view = scene.passthroughView() ?: return null
        return EnvironmentCutoutOpening(view.eye, scene.nextPassthroughDirection(view), INITIAL_DISTANCE_M, 14f, 9f)
    }

    private fun positionControls(opening: EnvironmentCutoutOpening) {
        if (controls.isEmpty()) {
            addControl(ModelControl.DRAG)
            ShellFrameLayout.cornerControls.forEach(::addControl)
        }
        val scale = opening.distance / ModelWindowPlacement.DISTANCE_M
        val rotation = opening.rotation
        val resizeOutline = if (lastOpening?.widthDegrees != opening.widthDegrees || lastOpening?.heightDegrees != opening.heightDegrees) {
            opening.polygon?.resizeOutline(opening.halfWidth / scale, opening.halfHeight / scale, ShellFrameLayout.FRAME_OUTSET)
        } else null
        for (control in controls.values) {
            val kind = control.kind
            val sx = kind.resizeX.toFloat()
            val sy = kind.resizeY.toFloat()
            val local = if (kind == ModelControl.DRAG) {
                Vector3(0f, -opening.halfHeight - ShellFrameLayout.HANDLE_GAP * scale, 0f)
            } else if (opening.polygon != null) {
                resizeOutline?.let { control.mark = it.mark(sx, sy) }
                checkNotNull(control.mark).anchor * scale
            } else {
                val gap = .032f * scale
                Vector3(sx * (opening.halfWidth + gap), sy * (opening.halfHeight + gap), 0f)
            }
            control.entity.components.get<TransformComponent>()!!.apply {
                position = opening.center + rotation.rotateVector(local)
                quaternion = rotation
                scaleVector = Vector3(scale)
            }
            if (kind.isResize && shape == PassthroughDebugShape.RECTANGLE) {
                val flip = if (sy > 0f) PI.toFloat() else 0f
                control.visual.components.get<TransformComponent>()!!.quaternion =
                    Quat(Vector3(0f, 0f, 1f), flip)
            }
        }
    }

    private fun cornerProjection(origin: Vector3?, point: Vector3?): Vector3? {
        val current = lastOpening ?: return null
        return if (origin != null && point != null) project(current, point, origin) else null
    }

    private fun distanceToCorner(point: Vector3?): Float =
        point?.let { sqrt(CORNER_BOUNDS.distanceSquared(it.x, it.y, it.z)) } ?: Float.POSITIVE_INFINITY

    private inline fun nearestCorner(maximumDistance: Float, distanceOf: (Control) -> Float): Pair<Control, Float>? {
        var selected: Control? = null
        var nearest = maximumDistance
        for (control in controls.values) {
            if (!control.kind.isResize) continue
            val distance = distanceOf(control)
            if (distance >= nearest) continue
            nearest = distance
            selected = control
        }
        return selected?.let { it to nearest }
    }

    private fun mouseCorner(origin: Vector3?, point: Vector3?): Control? {
        val projection = cornerProjection(origin, point) ?: return null
        return nearestCorner(MOUSE_DISCOVERY_M) {
            distanceToCorner(it.entity.convertPositionFrom(projection, scene.owner))
        }?.first
    }

    /** Discovery survives a native hover exit in the gap. Down still needs a real collision hit. */
    fun continuesMouseResize(origin: Vector3, point: Vector3) = mouseCorner(origin, point) != null

    fun updateChrome(hit: Entity?, onClose: Boolean, closeCaptured: Boolean, mouse: Boolean,
        available: Boolean, ready: Boolean, now: Long): Boolean {
        val control = grip ?: return false
        val titleCaptured = drag?.control === control
        val near = available && (hit === control.entity || onClose ||
            !mouse && hit == null && scene.handProximity.nearest(control.entity, CHROME_BOUNDS, now) != null)
        val captured = titleCaptured || closeCaptured
        if (near || captured) chromeLastNear = now
        val wasVisible = chromeProgress > 0f
        val expanded = ready && (scene.freeChromeAlwaysVisible || near || captured ||
            chromeLastNear != 0L && now - chromeLastNear < ModelChromeMotion.LEAVE_NS)
        val progress = chromeMotion.update(expanded, now, captured)
        control.visual.enabled = progress < 1f
        val opacity = (1f - progress) * (if (titleCaptured) 1f else ModelWindowChrome.HANDLE_ALPHA)
        if (control.opacity.opacity != opacity) control.opacity.opacity = opacity
        return wasVisible != (progress > 0f)
    }

    fun updateCornerVisibility(hit: Entity?, origin: Vector3?, point: Vector3?, mouse: Boolean,
        available: Boolean, now: Long) {
        val projection = cornerProjection(origin, point)
        val opening = lastOpening
        if (!mouse || !available) clickedCorners.clear()
        if (drag == null && projection != null && opening != null) {
            val local = opening.rotation.conjugate().rotateVector(projection - opening.center)
            val nearWindow = abs(local.x) <= opening.halfWidth + MOUSE_DISCOVERY_M &&
                abs(local.y) <= opening.halfHeight + MOUSE_DISCOVERY_M
            if (!nearWindow && hit !in controls && mouseCorner(origin, point) == null) clickedCorners.clear()
        }
        val showResting = mouse && available && drag == null && showClickedCorners(now)
        updateActiveCorner(hit, origin, point, mouse, available, now, showResting)
        for(control in controls.values) {
            if(!control.kind.isResize || control===revealedCorner)continue
            control.visual.enabled=showResting
            if(showResting) {
                control.opacity.opacity=CLICKED_CORNER_ALPHA
                control.gpu.draw(null,contours=control.mark?.contours)
            }
        }
    }

    private fun updateActiveCorner(hit: Entity?,origin: Vector3?,point: Vector3?,mouse: Boolean,
        available: Boolean, now: Long, showResting: Boolean) {
        val elapsed = if (revealFrame == 0L) 0f else ((now - revealFrame) / 1_000_000_000f).coerceIn(0f, .05f)
        revealFrame = now
        val held = drag?.control
        if (held?.kind == ModelControl.DRAG || !available) {
            hideCorner()
            return
        }
        val target = if (held != null) held.takeIf { it.kind.isResize }
            else controls[hit]?.takeIf { it.kind.isResize }
        var goal = if (target != null) 1f else 0f
        var selected = target
        if (held == null && target == null && hit == null) {
            if (mouse) {
                selected = mouseCorner(origin, point)
                if (selected != null) goal = 1f
            } else {
                val projection = cornerProjection(origin, point)
                nearestCorner(ShellFrameLayout.CONTROL_REVEAL_RADIUS_M) { control ->
                    val local = projection?.let { control.entity.convertPositionFrom(it, scene.owner) }
                    val hand = scene.handProximity.nearest(control.entity, CORNER_BOUNDS, now)
                    minOf(distanceToCorner(local), distanceToCorner(hand))
                }?.let { (control, distance) ->
                    selected = control
                    goal = ShellFrameLayout.cornerHandoff(distance)
                }
            }
        }
        if (selected != null && revealedCorner !== selected) {
            hideCorner()
            revealedCorner = selected
            selected.opacity.opacity = 0f
        }
        val corner = revealedCorner ?: return
        val tau = if (goal > 0f) .055f else .11f
        val restingAlpha = if (showResting) CLICKED_CORNER_ALPHA else 0f
        val alpha = if (held === corner) 1f else maxOf(restingAlpha,goal + (reveal - goal) * exp(-elapsed / tau))
        if (alpha <= .001f && goal == 0f) {
            hideCorner()
            return
        }
        if (alpha != reveal) corner.opacity.opacity = alpha
        reveal = alpha
        corner.visual.enabled = true
        corner.gpu.draw(null, grabbed = held === corner, contours = corner.mark?.contours)
    }

    private fun hideCorner() {
        revealedCorner?.visual?.enabled = false
        revealedCorner = null
        reveal = 0f
    }

    private fun addControl(kind: ModelControl) {
        val entity = Entity().also(scene.owner::addChild)
        val visual = Entity().also(entity::addChild)
        val isGrip = kind == ModelControl.DRAG
        val transform = visual.components.get<TransformComponent>()!!
        transform.position = Vector3(0f, 0f, ModelControlDimensions.VISUAL_PLANE_Z_M)
        if (isGrip) transform.scaleVector = Vector3(1f,
            ShellFrameLayout.HANDLE_VISUAL_HEIGHT / ShellFrameLayout.HANDLE_VISUAL_WIDTH, 1f)
        val opacity = OpacityControllerComponent(if (isGrip) ModelWindowChrome.HANDLE_ALPHA else 0f)
            .also { visual.components.set(it) }
        visual.enabled = isGrip
        val gpu = if (isGrip) WindowDragHandleVisual.create(scene, visual) else {
            val side = if (kind.resizeY > 0) -kind.resizeX else kind.resizeX
            val polygon = shape == PassthroughDebugShape.POLYGON
            val appearance = if (polygon) ModelControlAppearance.GLOW_ARC else ModelControlAppearance.GLOW_CORNER
            val contours = if (polygon) emptyList() else ModelContours.corner(side)
            val tile = if (polygon) PolygonResizeMark.TILE_M else ModelControlDimensions.CORNER_SIZE_M
            ModelControlVisual(scene.occlusion.controlExecutor, visual,
                scene.resources.controlSquareMesh(tile),
                scene.resources.takeControlTarget(appearance), contours,
                ModelWindowChrome.HANDLE_COLOR, appearance)
        }
        val draw = scene.drawLayers.register(visual, this) { 0L }
        val geometry = if (isGrip) GRIP_GEOMETRY else CORNER_GEOMETRY
        val hit = scene.hitPlanes.register(entity, this, entity,
            { if (isGrip && chromeProgress > 0f) TITLE_GEOMETRY else geometry },
            { entity.enabled && (isGrip && chromeProgress > 0f || gpu.prepared) },
            { if (isGrip) ModelWindowChrome.TITLE_ORDER else ShellFrameLayout.CORNER_ORDER })
        val control = Control(kind, entity, visual, gpu, opacity, hit, draw)
        controls[entity] = control
        if (isGrip) grip = control
    }

    override fun close() {
        scope.cancel()
        clearRift()
        for (control in controls.values) {
            control.hit.close()
            control.draw.close()
            control.entity.destroy()
            control.gpu.close()
        }
        controls.clear()
        grip = null
    }

    companion object {
        const val INITIAL_DISTANCE_M = .5f
        val WIDTH_DEGREES = 4f..40f
        val HEIGHT_DEGREES = 4f..30f

        private val NUDGE_UNIT_OFFSET = tan((5.0 * PI / 180.0).toFloat())
        private const val AUTO_DISTANCE_CAP_M = .75f
        private const val SURFACE_GAP_M = .10f
        private const val MOUSE_DISCOVERY_M = .025f
        private const val CLICKED_CORNER_ALPHA = .35f
        private const val CORNER_HALF_HIT_M = ShellFrameLayout.CORNER_HIT_SIZE / 2f
        private val CORNER_BOUNDS = ShellFrameRect(-CORNER_HALF_HIT_M, -CORNER_HALF_HIT_M, CORNER_HALF_HIT_M, CORNER_HALF_HIT_M)
        private val GRIP_GEOMETRY = ModelGeometry(64, 64, 1, ShellFrameLayout.HANDLE_HIT_WIDTH, ShellFrameLayout.HANDLE_HIT_HEIGHT)
        private val TITLE_GEOMETRY = ModelGeometry(ModelWindowChrome.TITLE_WIDTH_DP, ModelWindowChrome.HEIGHT_DP, 2,
            ModelWindowChrome.TITLE_WIDTH_M, ModelWindowChrome.HEIGHT_M)
        private val CHROME_BOUNDS = ShellFrameRect(-ModelWindowChrome.TITLE_WIDTH_M / 2f, -ModelWindowChrome.HEIGHT_M / 2f,
            ModelWindowChrome.TITLE_WIDTH_M / 2f + PassthroughChromePart.CLOSE.widthM, ModelWindowChrome.HEIGHT_M / 2f)
        private val CORNER_GEOMETRY = ModelGeometry(64, 64, 1, ShellFrameLayout.CORNER_HIT_SIZE, ShellFrameLayout.CORNER_HIT_SIZE)
        private fun degrees(halfSize: Float, distance: Float) = (atan(halfSize / distance) * 360.0 / PI).toFloat()
    }
}
