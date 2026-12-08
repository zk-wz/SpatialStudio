package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.pico.spatial.ui.geometry.Offset3D
import androidx.lifecycle.lifecycleScope
import android.view.ViewConfiguration
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import com.pico.spatial.ui.foundation.content.clearAccessibilityActions
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import android.graphics.Color
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.SpatialPointerInfo
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ModelPlacementState(
    val loading: Boolean = false,
    val worlds: List<SavedModelWorld> = emptyList(),
    val worldDeleteMode: Boolean = false,
    val worldOperation: ModelWorldOperation? = ModelWorldOperation.READING,
    val worldResult: ModelWorldResult? = null,
)

internal data class ModelPlacementToolbarKey(val modelId: Long, val locked: Boolean)

private const val MODEL_TURN_STEP_DEGREES = 15f
private const val MODEL_TOOLBAR_IDLE_MS = 5_000L
private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
private fun length(v: Vector3) = sqrt(dot(v, v))

/** A widget's hands control size only; environment models also follow the yaw of the hand span. */
internal fun PlacementModel.twoHandResize(pose: ShellPose, previous: Vector3, current: Vector3): ShellPose? {
    val before = length(previous)
    val after = length(current)
    if (!(before > 0f && after > 0f)) return null
    val scale = pose.scale * after / before
    if (this is PlacementModel.Widget) return pose.copy(scale = scale)
    val yaw = atan2(previous.z * current.x - previous.x * current.z,
        previous.x * current.x + previous.z * current.z) * 180f / kotlin.math.PI.toFloat()
    return pose.copy(scale = scale, rotation = EulerAngles(yaw = yaw).toQuat().times(pose.rotation))
}

/** The scaled, body-local contact stays under the same hand when the logical +Z front turns. */
internal class ModelBodyGrip(pose: ShellPose, point: Vector3, private val keepTurn: Boolean = false,
    initialFacing: Quat? = null) {
    var point = point
        private set
    private val offset = pose.rotation.conjugate().rotateVector(point - pose.position)
    private var turn = initialFacing?.conjugate()?.times(pose.rotation)

    fun moveTo(next: Vector3, pose: ShellPose, facing: Quat?): ShellPose {
        point = next
        val rotation = when {
            facing == null -> pose.rotation
            !keepTurn -> facing
            else -> {
                // Keep the displayed turn on the first valid sample if head tracking was unavailable at pickup.
                val offset = turn ?: facing.conjugate().times(pose.rotation).also { turn = it }
                facing.times(offset).normalize()
            }
        }
        return ShellPose(next - rotation.rotateVector(offset), rotation, pose.scale)
    }
}

internal class ImmersiveModelPlacement(private val scene: ImmersiveScene) : AutoCloseable {
    private val job = SupervisorJob(scene.activity.lifecycleScope.coroutineContext[Job])
    private val scope = CoroutineScope(scene.activity.lifecycleScope.coroutineContext + job)
    private val loadQueue = Mutex()
    private val archive = scene.host.modelWorldArchive
    private val library = PlacementModelLibrary(File(scene.activity.filesDir, "placement-models"))
    private var worlds = emptyList<ModelWorldRecord>()
    private val stagedWorld = mutableListOf<Instance>()
    private val environmentSource get() =
        (scene.activity.applicationContext as SpatialWindowHostProvider).immersiveEnvironments
    private val instances = mutableMapOf<Long, Instance>()
    private val widgetPlacements = WidgetPlacements(scene.activity)
    private val widgets = mutableMapOf<String, Instance>()
    private val props = mutableMapOf<String, Instance>()
    private val movingModels = mutableListOf<Instance>()
    private var handCorner: Long? = null
    private var handAimAt = 0L
    private var deskAssets: WidgetDeskNoteAssets? = null
    private val propAssets = mutableMapOf<DeskPropKind, DeskPropAssets>()
    private val faceAssets = mutableMapOf<DeskWidgetKind, DeskWidgetAssets>()
    private var stageVisible = true
    fun setStageVisible(visible: Boolean) {
        stageVisible = visible
        if (!visible && sceneContactPreview.isInitialized()) sceneContactPreview.value.hide()
        syncAudioVisibility()
    }
    private fun syncAudioVisibility() {
        (faceAssets[DeskWidgetKind.AUDIO_VISUALIZER] as? AudioDiscAssets)?.setVisible(stageVisible && !onboardingSuspended)
    }
    private var restorePending = true
    private val waitingForHead = mutableListOf<PlacementModel>()
    val animating get() = movingModels.isNotEmpty()
    private val reduced get() = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    // A newly activated instance invalidates its own group. Legacy replicas don't depend on mask resources.
    private var passthroughOwners: List<Entity>? = emptyList()
    private var apertureOwners: List<Entity>? = emptyList()
    private val apertureMaterials = WidgetApertureMaterials()
    private val apertureMaps = WidgetApertureMaps(scene.owner, apertureMaterials)
    private val sceneContactPreview = lazy { SceneContactPreview(scene) }
    private val physics = lazy { PhysicsMaterialResource().also { it.toGlobal() } }
    private val selectionVisual = lazy(::SelectionVisual)
    private val toolbar = lazy { Entity().also(scene.owner::addChild) }
    val toolbarAnchor get() = toolbar.value
    var toolbarKey by mutableStateOf<ModelPlacementToolbarKey?>(null)
        private set
    private var toolbarTimeout: Job? = null
    private val retiredShapes = ArrayDeque<Pair<Long, PlacementHitShape>>()
    private var pending = 0
    private var selected: Instance? = null
    private var onboardingSuspended=false
    private var suspendedSelection:Instance?=null
    fun setOnboardingSuspended(value:Boolean) {
        if(onboardingSuspended==value)return
        onboardingSuspended=value
        syncAudioVisibility()
        if(value) {
            pauseMotion()
            suspendedSelection=selected
            clearSelection()
        }
        instances.values.filter {it!==lessonInstance}.forEach {it.setTutorialHidden(value)}
        if(!value) {
            suspendedSelection?.takeIf {instances[it.root.getUUID()]===it}?.let(::select)
            suspendedSelection=null
        }
    }
    private var lessonInstance:Instance?=null
    private var lessonJob:kotlinx.coroutines.Job?=null
    var lessonTurned=false
        private set
    var lessonDeletedPose:ShellPose?=null
        private set
    val lessonSelected get()=lessonInstance!=null && selected===lessonInstance
    fun lessonPose()=lessonInstance?.pose
    fun lessonRadius()=lessonInstance?.let {length(it.half)*it.pose.scale}
    fun relocateLesson(from:ShellPose,to:ShellPose) {
        val instance=lessonInstance?:return
        val pose=instance.pose
        val yaw=to.rotation.toEulerAngles().yaw-from.rotation.toEulerAngles().yaw
        instance.pose=pose.copy(position=to.compose(from.relative(pose)).position,
            rotation=EulerAngles(yaw=yaw).toQuat().times(pose.rotation))
        instance.commitPropMotion()
        syncToolbar()
    }
    fun clearLesson() {
        lessonJob?.cancel();lessonJob=null
        val instance=lessonInstance
        lessonInstance=null;lessonTurned=false;lessonDeletedPose=null
        if(instance!=null) {
            if(selected===instance) {
                finish(commit = false)
                clearSelection()
            }
            instances.remove(instance.root.getUUID())
            instance.close()
        }
    }
    private var grab: Grab? = null
    private var continuousTurn: ContinuousTurn? = null
    val hasGrab get() = grab != null
    var state by mutableStateOf(ModelPlacementState())
        private set

    init {
        scene.propSurfaces.onBindingChanged = widgetPlacements::putBinding
        scope.launch {
            try {
                loadQueue.withLock {
                    publishWorlds(archive.read())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                worldFailure(failure)
            } finally {
                state = state.copy(worldOperation = null)
            }
        }
    }

    private fun publishWorlds(records: List<ModelWorldRecord>) {
        worlds = records
        state = state.copy(worlds = records.map { it.summary })
    }

    fun toggleWorldDeleteMode() {
        state = state.copy(worldDeleteMode = !state.worldDeleteMode)
    }

    fun deleteWorld(id: String) {
        state = state.copy(worldOperation = ModelWorldOperation.DELETING, worldResult = null)
        scope.launch {
            try {
                loadQueue.withLock {
                    publishWorlds(archive.delete(id))
                    state = state.copy(worldResult = ModelWorldResult.DELETED)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                worldFailure(failure)
            } finally {
                state = state.copy(worldOperation = null)
            }
        }
    }

    private fun worldFailure(failure: Exception) {
        state = state.copy(worldResult = ModelWorldResult.FAILED)
        StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "model_world",
            result = "error", fields = mapOf("reason" to failure.javaClass.simpleName))
    }

    fun saveWorld(name: String) {
        state = state.copy(worldOperation = ModelWorldOperation.SAVING, worldResult = null)
        scope.launch {
            try {
                loadQueue.withLock {
                    // A temporarily unreadable model is still a placed item; taking a snapshot must not erase it.
                    val savedItems = widgetPlacements.read()
                    val objects = instances.values.mapTo(ArrayList(instances.size)) { it.record() }
                    val live = objects.mapNotNullTo(mutableSetOf()) { it.desktopKey }
                    savedItems.filterTo(objects) { it.desktopKey !in live }
                    val record = ModelWorldRecord(UUID.randomUUID().toString(), name,
                        environmentSource?.state?.value?.activeId,
                        objects, scene.snapshotPassthroughRegions(), scene.propSurfaces.snapshot())
                    publishWorlds(archive.append(record))
                    state = state.copy(worldResult = ModelWorldResult.SAVED)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                worldFailure(failure)
            } finally {
                state = state.copy(worldOperation = null)
            }
        }
    }

    fun importWorld(id: String) {
        val world = worlds.firstOrNull { it.id == id } ?: return
        state = state.copy(worldOperation = ModelWorldOperation.IMPORTING, worldResult = null)
        scope.launch {
            try {
                loadQueue.withLock {
                    val prepared = stagedWorld
                    try {
                        for (saved in world.objects) {
                            prepared += createInstance(saved.model, loadModel(saved.model), saved.propId, saved.locked) {
                                ShellPose(saved.position, saved.rotation, saved.scale)
                            }
                        }
                        try {
                            scene.concealPassthroughForWorldImport()
                            val source = environmentSource
                            val sameBackground = source?.state?.value?.let {
                                it.activeId == world.environmentId && it.pendingId == null
                            } == true
                            val applied = source?.restoreSelection(world.environmentId) ?: (world.environmentId == null)
                            val presented = applied && when {
                                source == null -> true
                                sameBackground && world.environmentId != null -> scene.replayWorldEnvironment(world.environmentId)
                                else -> scene.awaitEnvironmentPresentation(world.environmentId, source)
                            }
                            if (presented) {
                                clearInstances()
                                prepared.forEach { instance ->
                                    activateInstance(instance)
                                }
                                scene.propSurfaces.load(world.propBindings)
                                restoreFollowers()
                                widgetPlacements.replaceBindings(scene.propSurfaces.snapshot().filterValues { it.propId in props })
                                widgetPlacements.replace(prepared.map(Instance::record))
                                scene.host.calendarWidgetMonths.retainOnly(widgets.values.mapNotNullTo(mutableSetOf()) {
                                    it.widget?.takeIf { model -> model.kind == DeskWidgetKind.CALENDAR }?.widgetId
                                })
                                prepared.clear()
                                scene.restorePassthroughRegions(world.passthroughRegions)
                                state = state.copy(worldResult = ModelWorldResult.IMPORTED)
                            } else state = state.copy(worldResult = ModelWorldResult.FAILED)
                        } finally {
                            scene.finishWorldImportPassthrough()
                        }
                    } finally {
                        for (instance in prepared) if (instance.root.valid) {
                            instances.remove(instance.root.getUUID())
                            instance.close()
                        }
                        prepared.clear()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                restorePending = true
                worldFailure(failure)
            } finally {
                state = state.copy(worldOperation = null)
            }
        }
    }

    private fun clearInstances() {
        pauseMotion()
        clearSelection()
        instances.values.forEach(Instance::close)
        instances.clear()
    }

    private suspend fun loadModel(model: PlacementModel): Entity = when (model) {
        PlacementModel.CUBOID -> scene.activity.assets.open("models/right_cuboid.glb").use { Entity.loadSuspend(it, ModelFormat.GLTF) }
        is PlacementModel.Prop -> propAssets.getOrPut(model.kind) { DeskPropAssets.load(model.kind, scene.activity) }.create()
        is PlacementModel.Widget -> when (model.kind) {
            DeskWidgetKind.NOTEBOOK -> (deskAssets ?: WidgetDeskNoteAssets.load().also { deskAssets = it }).create()
            DeskWidgetKind.CALENDAR, DeskWidgetKind.CLOCK, DeskWidgetKind.AUDIO_VISUALIZER -> faceAssets.getOrPut(model.kind) {
                DeskWidgetAssets.load(model.kind, scene.activity, scene.host.calendarWidgetMonths, apertureMaterials).also {
                    if (it is AudioDiscAssets) it.setVisible(stageVisible && !onboardingSuspended)
                }
            }.create()
        }
        is PlacementModel.Imported -> library.file(model).inputStream().use { Entity.loadSuspend(it, model.format.sdkFormat) }
    }

    private fun modelFailure(failure: Exception, label: Int = R.string.model_placement_load_failed) {
        val site = failure.stackTrace.firstOrNull { it.className.startsWith("com.zkwz.spatialstudio.") }
        StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "model_placement",
            result = "error", fields = buildMap {
                put("reason", failure.javaClass.simpleName)
                site?.let { put("source", "${it.fileName}:${it.lineNumber}") }
            })
        scene.showSystemNotification(scene.activity.getString(label), null, 3500L)
    }

    private fun widgetFailure(model: PlacementModel?, failure: Exception) = modelFailure(failure,
        if ((model as? PlacementModel.Widget)?.kind == DeskWidgetKind.NOTEBOOK) R.string.widget_book_unavailable
        else R.string.model_placement_load_failed)
    private class ContinuousTurn(val instance: Instance, val initialRotation: Quat, val direction: Float) {
        var startNanos: Long? = null
    }
    private data class Contact(val hit: Vector3, val hand: Vector3?)
    private data class PairSpan(val vector: Vector3, val fromHands: Boolean)
    private var frameSeconds = 0f
    private var previousFrame = 0L
    private class Grab(val pointer: Long, val kind: InteractionKind, val instance: Instance, val start: ShellPose,
        val target: Entity, val corner: Vector3?, val first: Vector3, val startedMillis: Long) {
        var moved = false
        var free = start
        var surface = false
        var sceneDrag: ScenePropDrag? = null
        var cornerResize: ModelCornerResize? = null
        val contacts = linkedMapOf<Long, Contact>()
        var nativeDrag = false
        var pendingMovement = Vector3.ZERO
        var paired = false
        var previousSpan: PairSpan? = null
        val directBody = corner == null && kind == InteractionKind.DirectPinch
        var grip: ModelBodyGrip? = null
        var widgetDrag: ModelSpatialDrag? = null
        var widgetFrame = WidgetGripFrame.BODY
            private set
        fun beginWidgetDrag(point: Vector3, depthPivot: Vector3? = null) {
            widgetFrame = instance.gripFrame()
            widgetDrag = widgetFrame.beginDrag(free, point, depthPivot)
        }
        var trace: ModelDragTrace? = null
        var cursor: ModelGripCursor? = null
        var mouseDevice: Int? = null
        var cursorPending = false
        var reach: Float? = null
    }

    fun placeWidget(kind: DeskWidgetKind) =
        summon(PlacementModel.Widget(kind, UUID.randomUUID().toString()))

    fun placeProp(kind: DeskPropKind) = summon(PlacementModel.Prop(kind))

    private fun summon(model: PlacementModel) {
        val head = if (scene.onboarding.active) null else scene.placementPose()
        if (head == null) {
            waitingForHead.add(model)
            return
        }
        val eye = scene.owner.convertPositionFrom(head.position, null)
        val facing = scene.owner.convertRotationFrom(head.rotation, null)
        if (model is PlacementModel.Widget) {
            val pose = model.kind.summonPose(eye,facing)
            place(model) { pose }
        } else {
            val yaw = EulerAngles(yaw = facing.toEulerAngles().yaw).toQuat()
            val right = yaw.rotateVector(Vector3(1f,0f,0f))
            place(model) { size ->
                // Resolve repeated summons after loading, when preceding placements have their measured sizes.
                val width = maxOf(size.x,size.z)
                // Aim the whole prop into the current view; only its orientation is constrained to vertical.
                var position = eye + facing.rotateVector(Vector3(0f, -.08f, -maxOf(1.45f, size.y * 1.5f, width * 1.35f)))
                while (props.values.any { other ->
                    val delta = other.pose.position - position
                    val clearance = width*.5f + maxOf(other.half.x,other.half.z)*other.pose.scale
                    kotlin.math.abs(delta.y) < size.y*.5f + other.half.y*other.pose.scale &&
                        delta.x*delta.x + delta.z*delta.z < clearance*clearance
                }) position += right * (width + .08f)
                ShellPose(position,yaw)
            }
        }
    }

    fun placePracticeCuboid(windowId: WindowId) {
        if (lessonInstance != null || lessonJob?.isActive == true) return
        val window = scene.windows[windowId] ?: return
        val orientation = window.root.convertRotationTo(Quat(), scene.owner)
        val rotation = EulerAngles(yaw = orientation.toEulerAngles().yaw).toQuat()
        val at = Vector3(window.presentedGeometry.widthM / 2f + .38f, .12f, .12f)
        val start = window.root.convertPositionTo(at, scene.owner)
        val right = rotation.rotateVector(Vector3(1f, 0f, 0f))
        place(PlacementModel.CUBOID, lesson = true) { size ->
            var position = start
            while (instances.values.any { it.root.enabled && dot(it.pose.position - position, it.pose.position - position) < .64f * .64f }) {
                position += right * .72f
            }
            ShellPose(position, rotation, .6f / maxOf(size.x, size.y, size.z))
        }
    }

    private fun place(model: PlacementModel,lesson:Boolean=false, poseFor: (Vector3) -> ShellPose) {
        pending++
        state = state.copy(loading = true)
        val loading=scope.launch {
            try {
                loadQueue.withLock {
                    val instance = createInstance(model, loadModel(model), null, poseFor = poseFor)
                    activateInstance(instance,lesson=lesson)
                    if(lesson)lessonInstance=instance else instance.persist()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                widgetFailure(model, failure)
            } finally {
                pending--
                state = state.copy(loading = pending > 0)
            }
        }
        if(lesson)lessonJob=loading
    }


    private fun activateInstance(instance: Instance,lesson:Boolean=false) {
        val key = instance.root.getUUID()
        instances[key] = instance
        try {
            instance.root.enabled = !onboardingSuspended || lesson
            instance.registerProp()
            instance.deskProp?.let { kind ->
                val id = checkNotNull(instance.propId)
                props[id] = instance
                if (!instance.locked) selectionVisual.value.attach(instance)
                instance.root.components.set(AccessibilityComponent(label = scene.activity.getString(kind.titleRes)).apply {
                    isAccessibilityElement = true
                })
                instance.describeTools(false)
                scene.content?.setAccessibilityActions(instance.root, "prop.${kind.name.lowercase()}.$id") {
                    onClick(label = scene.activity.getString(R.string.model_placement_tools)) {
                        if (!instance.root.enabled || !scene.acceptsInput || onboardingSuspended) false
                        else { toggleToolbar(instance); true }
                    }
                }
            }
            instance.widgetId?.let { id ->
                widgets[id] = instance
                selectionVisual.value.attach(instance)
                instance.publishActions(id)
                instance.wake()
            }
        } catch (failure: Exception) {
            instances.remove(key)
            instance.close()
            throw failure
        }
        if (instance.receivesAperture) apertureOwners = null else passthroughOwners = null
    }

    private fun restoreWidgets() {
        restorePending = false
        scope.launch {
            try {
                loadQueue.withLock {
                    val savedItems = widgetPlacements.read()
                    for (saved in savedItems) {
                        if (saved.model is PlacementModel.Widget && saved.model.widgetId in widgets || saved.propId in props) continue
                        try {
                            activateInstance(createInstance(saved.model, loadModel(saved.model), saved.propId, saved.locked) {
                                ShellPose(saved.position, saved.rotation, saved.scale)
                            })
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { widgetFailure(saved.model, failure) }
                    }
                    scene.propSurfaces.load(widgetPlacements.readBindings(savedItems) + scene.propSurfaces.snapshot())
                    restoreFollowers()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { modelFailure(failure) }
        }
    }

    private fun restoreFollowers() {
        instances.values.forEach(Instance::followProp)
        scene.windows.values.forEach { it.prop.restore() }
    }

    fun deskNoteBounds(widgetId: String): WidgetBounds? {
        val instance = widgets[widgetId]?.takeIf { it.root.enabled } ?: return null
        return instance.displayBounds()
    }

    private class BoundMenu(private val window: ModelWindow, private val follow: (ShellPose) -> Unit) {
        operator fun invoke(pose: ShellPose) = follow(pose)
        fun includeVisible(bounds: ContactBounds, body: ShellPose): ContactBounds =
            if (window.root.enabled && window.plane.enabled && window.desktopAlpha > 0f && window.hostBodyVisible)
                bounds.includePanel(body.relative(window.shellPose()), window.geometry)
            else bounds
    }

    /** Follow the logical body, never the compressed visual or an animated page. */
    fun bindWidgetMenu(target: WidgetMenuTarget, window: ModelWindow): AutoCloseable {
        val instance = widgets.getValue(target.widgetId)
        val precedingAspect = target.clipboardFor?.let { scene.windows.getValue(it).geometry.let { g -> g.widthM / g.heightM } }
        val lease = checkNotNull(scene.scheduler.acquire(window.poseTarget, ShellPoseDriver.ACCESSORY))
        val menu = BoundMenu(window) { pose ->
            val geometry = window.geometry
            val panel = if (target.kind == DeskWidgetKind.AUDIO_VISUALIZER) {
                audioDiscMenuPose(pose, instance.center, geometry.widthM, geometry.heightM)
            } else {
                val contact = if (target.kind == DeskWidgetKind.NOTEBOOK) scene.propSurfaces.presentedKind(
                    checkNotNull(instance.propKey), grab?.let { it.instance === instance && it.surface } == true) else null
                target.menuPose(pose, instance.half, geometry.widthM, geometry.heightM, precedingAspect, contact)
            }
            scene.scheduler.presentDirect(lease, panel.position, panel.rotation, panel.scale)
        }
        try { menu(instance.pose) } catch (failure: Throwable) { lease.close(); throw failure }
        if (target.clipboardFor == null) instance.followEditor = menu else instance.followClipboard = menu
        return AutoCloseable {
            if (instance.followEditor === menu) instance.followEditor = null
            if (instance.followClipboard === menu) instance.followClipboard = null
            lease.close()
        }
    }

    fun syncWidgetMenu(id: WindowId) {
        val target = scene.host.registry.windows.value[id]?.widgetMenu ?: return
        widgets[target.widgetId]?.syncMenus()
    }

    fun tearDeskNote(widgetId: String, onComplete: () -> Unit): Boolean {
        val instance = widgets[widgetId]?.takeIf { it.root.enabled && !it.failed } ?: return false
        if (instance.motion?.issue(System.nanoTime(), onComplete) != true) return false
        instance.wake()
        return true
    }

    fun syncPassthroughVisuals(owners: List<Entity>, openings: List<EnvironmentCutoutOpening>): Boolean {
        if (passthroughOwners != owners) {
            passthroughOwners = owners
            for (instance in instances.values) if (!instance.receivesAperture) instance.presentInPassthrough(owners)
        }
        val active = if (widgets.isEmpty() && props.isEmpty()) emptyList() else openings
        if (active.isNotEmpty()) {
            if (!apertureMaterials.prepare(scope)) return false
            apertureMaps.present(active)
        }
        val targets = if (active.isEmpty()) emptyList() else owners
        if (apertureOwners != targets) {
            apertureOwners = targets
            for (instance in instances.values) if (instance.receivesAperture) {
                try {
                    instance.presentInPassthrough(targets)
                    if (active.size == 1) instance.reportApertureDepth(active.single())
                }
                catch (failure: Exception) { widgetFailure(instance.model, failure) }
            }
        }
        if (active.isEmpty()) apertureMaps.present(active)
        return true
    }

    private fun createInstance(model: PlacementModel, loaded: Entity, savedPropId: String?, locked: Boolean = false,
        poseFor: (Vector3) -> ShellPose): Instance {
        val root = Entity()
        val visual = Entity()
        scene.owner.addChild(root)
        root.enabled = false
        root.addChild(visual)
        visual.addChild(loaded)
        var rig: WidgetDeskNoteRig? = null
        var face: DeskWidgetFace? = null
        var instance: Instance? = null
        try {
            val widget = model as? PlacementModel.Widget
            if (widget?.kind == DeskWidgetKind.NOTEBOOK) {
                // Authored front is -Z. Keep its native metres; logical support convention is front +Z.
                loaded.components.get<TransformComponent>()!!.quaternion = EulerAngles(yaw = 180f).toQuat()
                rig = WidgetDeskNoteRig.bind(loaded)
            } else if (widget != null) {
                face = faceAssets.getValue(widget.kind).bind(loaded, widget.widgetId) { instance?.wakeFace() }
            }
            val bounds = visual.getVisualBounds(visual)
            val rigidBack = rig?.back?.getVisualBounds(visual)?.let {
                val offset = it.center - bounds.center
                ContactBounds(offset - it.halfExtent, offset + it.halfExtent)
            }
            val support = MountBody.model(model,bounds.halfExtent,bounds.center,rigidBack)
            val propId = if (model == PlacementModel.CUBOID || model is PlacementModel.Prop) savedPropId ?: UUID.randomUUID().toString() else null
            return Instance(model, propId, root, visual, bounds.center, bounds.halfExtent, poseFor(bounds.size), rig, face, support, locked)
                .also { instance = it }
        } catch (failure: Exception) {
            rig?.close()
            face?.close()
            root.destroy()
            throw failure
        }
    }

    private fun clearSelection() {
        stopContinuousTurn()
        toolbarTimeout?.cancel()
        toolbarTimeout = null
        selected?.let {
            if (it.deskProp == null) selectionVisual.value.detach(it)
            else it.describeTools(false)
        }
        toolbarKey?.let { scene.setPanelVisibility(it, false) }
        toolbarKey = null
        selected = null
    }

    private fun select(instance: Instance) {
        // Legacy saved models share the spatial-object toolbar; there is no separate environment entry.
        val next = instance.takeIf { it.widget == null }
        if (selected === next) return
        clearSelection()
        if (next != null) {
            selected = next
            if (next.deskProp == null && !next.locked) selectionVisual.value.attach(next)
            next.describeTools(true)
            toolbarKey = ModelPlacementToolbarKey(next.root.getUUID(), next.locked)
            syncToolbar()
            touchToolbar()
        }
    }

    private fun toggleToolbar(instance: Instance) {
        if (selected === instance) clearSelection() else select(instance)
    }

    fun dismissToolbar(key: ModelPlacementToolbarKey) {
        if (toolbarKey == key) clearSelection()
    }

    fun touchToolbar(key: ModelPlacementToolbarKey? = toolbarKey) {
        val instance = selected ?: return
        if (toolbarKey != key || instance === lessonInstance) return
        toolbarTimeout?.cancel()
        toolbarTimeout = if (grab?.instance === instance || continuousTurn != null) null else scope.launch {
            delay(MODEL_TOOLBAR_IDLE_MS)
            clearSelection()
        }
    }

    fun toggleLock(key: ModelPlacementToolbarKey) {
        val instance = selected?.takeIf { toolbarKey == key && it !== lessonInstance } ?: return
        stopContinuousTurn()
        if (grab?.instance === instance) finish(commit = true)
        instance.locked = !instance.locked
        if (instance.locked) selectionVisual.value.detach(instance) else selectionVisual.value.attach(instance)
        instance.persist()
        instance.describeTools(true)
        scene.setPanelVisibility(key, false)
        toolbarKey = key.copy(locked = instance.locked)
        syncToolbar()
        touchToolbar()
    }

    fun isBody(entity: Entity) = instances.containsKey(entity.getUUID())
    private fun handle(id: Long) = if (selectionVisual.isInitialized()) selectionVisual.value.hit(id) else null
    fun isDragTarget(entity: Entity) = entity.getUUID().let { id ->
        val instance=instances[id] ?: handle(id)?.instance
        instance!=null && (!scene.onboarding.active || scene.onboarding.environmentObjectInput && instance===lessonInstance)
    }

    fun clearAim() {
        handCorner = null; handAimAt = 0L
        highlight(null)
    }

    fun hoverCorner(entity: Entity?, hasRay: Boolean, pointer: Boolean, time: Long, headSample: Long) {
        if (!selectionVisual.isInitialized()) return
        val hit = when {
            hasRay || widgets.isEmpty() && props.isEmpty() -> entity?.getUUID()
            !pointer && handAimAt != 0L && time - handAimAt <= ShellGazeDwell.STALE_NS -> handCorner
            time - headSample <= ShellGazeDwell.STALE_NS -> scene.placementPose()?.let { head ->
                val eye = scene.owner.convertPositionFrom(head.position, null)
                val direction = scene.owner.convertRotationFrom(head.rotation, null).rotateVector(Vector3(0f, 0f, -1f))
                scene.entityOnRay(eye, eye + direction)?.getUUID()
            }
            else -> null
        }
        highlight(hit)
    }

    private fun highlight(hit: Long?) {
        if (!selectionVisual.isInitialized()) return
        val held = grab
        selectionVisual.value.highlight(if (held?.corner != null) held.target.getUUID() else hit)
    }

    fun rayDistance(origin: Vector3): Float = instances.values.maxOfOrNull {
        val outer = length(it.pose.position - origin) + length(it.half) * it.pose.scale * MODEL_SELECTION_PADDING
        val cornerReach = .025f * ModelDistanceScale.normalizedFactor(outer, ModelWindowPlacement.DISTANCE_M)
        outer + cornerReach
    } ?: 0f

    private fun contact(info: SpatialPointerInfo): Contact? {
        val point = scene.framePoint(info.position3D) ?: return null
        val hand = if (info.isDownEvent() || info.kind == InteractionKind.Pointer || info.kind == InteractionKind.DirectPinch) null
            else scene.handPosition(info.inputDevicePose.rawPosition)
        return Contact(point, hand)
    }

    // Raw Down can describe a gaze origin, not a hand. Retain it as evidence, never as a motion baseline.
    private fun traceHand(info: SpatialPointerInfo, sample: Contact) =
        if (info.kind != InteractionKind.Pointer && (info.isDownEvent() || info.kind == InteractionKind.DirectPinch))
            scene.handPosition(info.inputDevicePose.rawPosition) else sample.hand

    /** Near body grabs use their confirmed pointer; distant one-hand drags use the SDK trajectory. */
    fun pointer(infos: List<SpatialPointerInfo>): Boolean? {
        if (widgets.isNotEmpty() || props.isNotEmpty()) infos.firstOrNull {
            it.kind == InteractionKind.RayBasedPinch || it.kind == InteractionKind.DirectPinch
        }?.let {
            handCorner = it.targetedEntity?.getUUID()?.let(::handle)?.id
            handAimAt = System.nanoTime()
        }
        if (grab == null) {
            val down = infos.firstOrNull {
                it.isDownEvent() && it.pressed && isFrameGrabInput(it.kind) && it.targetedEntity?.let(::isDragTarget) == true
            } ?: return null
            val target = down.targetedEntity!!
            val id = target.getUUID()
            val cornerHit = handle(id)
            val corner = cornerHit?.sign
            val instance = cornerHit?.instance ?: instances.getValue(id)
            if (instance.widgetId != null && !scene.isPrimaryWidgetContact(down)) return null
            val first = contact(down) ?: return null
            scene.uiInput.selectInputSource(if (down.kind == InteractionKind.Pointer) WorkspaceInputSource.POINTER else WorkspaceInputSource.SPATIAL)
            val pointer = down.pointerId.value
            if (!scene.interactions.begin(ShellInputOwner.MODEL_PLACEMENT, null, pointer, widgetId = instance.widgetId)) return true
            if (instance === lessonInstance || instance.widget != null) select(instance)
            if (selected === instance) stopContinuousTurn()
            grab = Grab(pointer, down.kind, instance, instance.pose, target, corner, first.hit, down.uptimeMillis)
                .also {
                    it.contacts[pointer] = first
                    if (instance.widget != null && corner == null) {
                        it.beginWidgetDrag(first.hit, scene.dragDepthPivot(down.kind))
                        traceEye()?.let { eye -> it.trace = ModelDragTrace.start(down.kind,instance.widget.kind.name,
                            eye, first.hit, it.free, traceHand(down, first), it.widgetFrame.centerOf(it.free)) }
                        if (down.kind == InteractionKind.Pointer) bindWidgetMouse(it, scene.claimWidgetMouseDevice(down))
                    }
                }
            if (selected === instance) touchToolbar()
            val held = checkNotNull(grab)
            val source = scene.propSceneSurface
            if (!instance.locked) {
                val kind = instance.deskProp
                if (source != null && kind != null)
                    held.sceneDrag = ScenePropDrag(source, kind, checkNotNull(instance.support), held.start)
                if (corner == null || kind == null) instance.press(true)
            }
            if (corner != null) selectionVisual.value.highlight(target.getUUID())
        }
        val held = grab ?: return null
        var changedCount = false
        var owned = false
        var cancelled = false
        for (info in infos) {
            val pointer = info.pointerId.value
            if (pointer in held.contacts) {
                owned = true
                // Keep the capture across a rehit, but do not feed a distant ray into a near grip.
                val contactSource = !held.directBody || held.paired || info.kind == held.kind
                val sample = if (contactSource && info.pressed && !info.isUpEvent()) contact(info) else null
                if (pointer==held.pointer && sample!=null) held.trace?.let { trace ->
                    traceEye()?.let { eye -> trace.hit(eye,sample.hit,traceHand(info,sample)) }
                }
                if (!held.moved && pointer == held.pointer && (info.pressed || info.isUpEvent()) &&
                    (info.targetedEntity != null || held.directBody && sample != null)) {
                    val point = if (info.isUpEvent()) scene.framePoint(info.position3D) else sample?.hit
                    val cursor = held.cursor
                    val contact = when {
                        cursor == null -> point
                        info.isUpEvent() && point != null -> traceEye()?.let { eye ->
                            ModelTitleCursorRay(eye, point).atRadius(length(cursor.point - eye))
                        }
                        else -> null // Mouse motion is owned by the native/Stage packet, not this detector.
                    }
                    if (contact != null && length(contact - held.first) > .012f) held.moved = true
                }
                if (!info.pressed || info.isUpEvent()) {
                    // A cancelled Android contact may be replaced by wheel/hover reports with the button still held.
                    if (held.cursor != null && scene.nativeWidgetMousePress) continue
                    if (!info.isUpEvent()) cancelled = true
                    held.contacts.remove(pointer)
                    changedCount = true
                } else if (sample != null) held.contacts[pointer] = sample
            } else if (!held.instance.locked && held.corner == null && held.kind != InteractionKind.Pointer && info.kind != InteractionKind.Pointer &&
                info.isDownEvent() && info.pressed && held.contacts.size == 1 &&
                (info.targetedEntity == null || info.targetedEntity == held.instance.root)) {
                contact(info)?.let {
                    held.contacts[pointer] = it
                    held.paired = true // The original finger may lift later in this same batch.
                    changedCount = true
                    owned = true
                }
            }
        }
        if (owned) scene.interactions.refresh(ShellInputOwner.MODEL_PLACEMENT, null, held.pointer, widgetId = held.instance.widgetId)
        val pointerOwnsMotion = held.instance.locked || held.paired || held.directBody || held.cursor != null
        if (cancelled) {
            finish(commit = false)
            return pointerOwnsMotion
        }
        if (held.contacts.isEmpty()) {
            finish(commit = true, releasedAt = infos.firstOrNull { it.pointerId.value == held.pointer && it.isUpEvent() }?.uptimeMillis)
            return pointerOwnsMotion
        }
        if (held.instance.locked) return true
        if (held.contacts.size == 2) beginSurface(held)
        if (held.paired && owned) {
            if (changedCount) rebasePair(held) else movePair(held)
        } else if (held.directBody && held.moved && owned) {
            moveContact(held, held.contacts.getValue(held.pointer).hit)
        }
        return pointerOwnsMotion
    }

    private fun span(held: Grab): PairSpan {
        val pair = held.contacts.values.toList()
        val first = pair[0]; val second = pair[1]
        return if (first.hand != null && second.hand != null) PairSpan(second.hand - first.hand, true)
            else PairSpan(second.hit - first.hit, false)
    }

    private fun pointAtReach(contact: Contact, reach: Float?): Vector3 {
        val hand = contact.hand ?: return contact.hit
        val ray = contact.hit - hand
        val length = length(ray)
        return if (reach != null && length > 0f) hand + ray * (reach / length) else contact.hit
    }

    private fun rebasePair(held: Grab) {
        if (held.contacts.size == 2) {
            held.previousSpan = span(held)
        } else {
            val contact = held.contacts.values.first()
            held.reach = contact.hand?.let { length(contact.hit - it) }
            val point = pointAtReach(contact, held.reach)
            if (held.instance.widget != null) held.beginWidgetDrag(point)
            else held.grip = ModelBodyGrip(held.free, point, keepTurn = true, initialFacing = facing(held.free.position))
        }
    }

    private fun movePair(held: Grab) {
        val instance = held.instance
        val pose = held.free
        if (held.contacts.size == 2) {
            val sample = span(held)
            val last = held.previousSpan
            held.previousSpan = sample
            if (last == null || last.fromHands != sample.fromHands) return
            val resized = instance.model.twoHandResize(pose, last.vector, sample.vector) ?: return
            moveGrab(held, resized)
            selectionVisual.value.updateScale(instance)
        } else {
            val contact = held.contacts.values.first()
            if ((contact.hand != null) != (held.reach != null)) {
                rebasePair(held)
                return
            }
            moveContact(held, pointAtReach(contact, held.reach))
        }
    }

    private fun bodyGrip(held: Grab) = held.grip ?: ModelBodyGrip(held.start, held.first).also { held.grip = it }

    private fun moveContact(held: Grab, point: Vector3) {
        val motion = held.widgetDrag
        if (motion == null) moveBody(held, bodyGrip(held), point)
        else followWidgetPoint(held, motion, point)
    }

    private fun followWidgetPoint(held: Grab, motion: ModelSpatialDrag, point: Vector3) {
        val head = scene.placementPose() ?: return
        val eye = scene.owner.convertPositionFrom(head.position, null)
        motion.followPoint(point, eye, held.free.scale, frameSeconds)
        displayWidget(held, motion, eye, head)
    }

    private fun moveWidget(held: Grab, motion: ModelSpatialDrag, delta: Vector3, depth: ModelSpatialDepth.Sample? = null) {
        val head = scene.placementPose() ?: run {
            motion.observeHand(null, frameSeconds)
            return
        }
        val eye = scene.owner.convertPositionFrom(head.position, null)
        motion.move(delta, eye, held.free.scale, frameSeconds, depth)
        displayWidget(held, motion, eye, head, depth)
    }

    private fun displayWidget(held: Grab, motion: ModelSpatialDrag, eye: Vector3, head: com.pico.spatial.tracking.hmd.HMDPose,
        depth: ModelSpatialDepth.Sample? = null) {
        val kind = held.instance.widget?.kind
        val pose = held.widgetFrame.alignedBody(motion, held.free, kind?.designTurn) {
            if (kind == DeskWidgetKind.AUDIO_VISUALIZER) discFacing(it, eye, held.free.rotation)
            else scene.spatialFacing(it, eye, head, standardUp = true)
        }
        held.trace?.solve(eye, motion.inputPoint, motion.targetPoint, motion.position, depth)
        if (pose != held.free || !held.surface) moveGrab(held, pose)
    }

    private fun bindWidgetMouse(held: Grab, device: Int?, rebaseOptical: Boolean = false) {
        held.mouseDevice = device
        val center = held.widgetFrame.centerOf(held.start)
        held.cursor = ModelGripCursor(held.first, center, held.startedMillis, scene.mousePlane(), rebaseOptical) { eye, point, pixels, wheel ->
            held.trace?.mouse(eye, point, pixels?.x, pixels?.y)
            if (wheel != 0f) held.trace?.wheel(wheel, true)
            if (wheel != 0f || held.moved || length(point - held.first) > .012f) {
                held.moved = true
                held.cursorPending = true
            }
        }
    }

    class MouseAnchor(val widgetId: String, val target: Entity, val pointer: Long, val localPoint: Vector3)

    fun mouseAnchor(): MouseAnchor? {
        val held = grab ?: return null
        if (held.cursor == null) return null
        val displayed = checkNotNull(held.widgetDrag).displayedGrab
        return MouseAnchor(checkNotNull(held.instance.widgetId), held.instance.root, held.pointer, held.free.relative(ShellPose(displayed)).position)
    }

    fun resumeMouse(anchor: MouseAnchor, device: Int, time: Long): Boolean {
        val instance = widgets[anchor.widgetId] ?: return false
        // Widgets never own the environment toolbar selection. Resume only the captured live widget.
        if (grab != null || selected != null || instance.root !== anchor.target || !instance.root.enabled) return false
        if (!scene.interactions.begin(ShellInputOwner.MODEL_PLACEMENT, null, anchor.pointer, widgetId = instance.widgetId)) return false
        val pose = instance.pose
        val point = pose.compose(ShellPose(anchor.localPoint)).position
        grab = Grab(anchor.pointer, InteractionKind.Pointer, instance, pose, instance.root, null, point, time).also {
            it.contacts[anchor.pointer] = Contact(point, null)
            it.moved = true // A continuation can never turn the final release into an edit click.
            it.beginWidgetDrag(point)
            traceEye()?.let { eye -> it.trace = ModelDragTrace.start(it.kind, checkNotNull(instance.widget).kind.name,
                eye, point, pose, null, it.widgetFrame.centerOf(pose)) }
            bindWidgetMouse(it, device, rebaseOptical = true)
        }
        instance.press(true)
        return true
    }

    fun widgetMouseDevice(device: Int) = grab?.mouseDevice == device
    private fun traceEye() = scene.placementPose()?.position?.let { scene.owner.convertPositionFrom(it,null) }
    fun widgetMousePointer(pointer: Long) = grab?.let { it.pointer == pointer && it.cursor != null } == true

    fun bindMouseDevice(pointer: Long, device: Int): Boolean {
        val held = grab ?: return false
        if (held.pointer != pointer || held.cursor == null || held.mouseDevice?.let { it != device } == true) return false
        held.mouseDevice = device
        return true
    }

    fun mousePacket(at: Long, wheel: Float, delta: (Long) -> Offset?, point: () -> Vector3?) {
        val held = grab ?: return
        val cursor = held.cursor ?: return
        val head = scene.placementPose() ?: return
        val eye = scene.owner.convertPositionFrom(head.position, null)
        if (!cursor.offer(at, eye, scene.owner.convertRotationFrom(head.rotation, null), delta(cursor.since(at)), point(), wheel)) return
        scene.interactions.refresh(ShellInputOwner.MODEL_PLACEMENT, null, held.pointer, widgetId = held.instance.widgetId)
    }

    private fun presentCursor(held: Grab) {
        val cursor = held.cursor ?: return
        cursor.flush()
        if (held.moved) {
            followWidgetPoint(held, checkNotNull(held.widgetDrag), cursor.point)
            held.cursorPending = false
        }
    }

    private fun facing(center: Vector3): Quat? {
        val head = scene.placementPose() ?: return null
        return scene.spatialFacing(center, scene.owner.convertPositionFrom(head.position, null), head)
    }

    private fun moveBody(held: Grab, grip: ModelBodyGrip, next: Vector3) {
        if (next == grip.point) return
        val pose = held.free
        val center = pose.position + (next - grip.point)
        moveGrab(held, grip.moveTo(next, pose, if (held.instance.deskProp == null) facing(center) else null))
    }

    private fun beginSurface(held: Grab) {
        if (held.instance.support == null || held.instance === lessonInstance || held.surface) return
        held.surface = true
        held.instance.stopFollowingProp()
        scene.propSurfaces.begin(checkNotNull(held.instance.propKey))
        val source = held.sceneDrag?.source
        if (source === scene.roomSensing.propSurfaces) (scene.activity as ImmersiveWorkspaceActivity).requestRoomData { granted ->
            if (granted && grab === held && scene.propSceneSurface === source) scene.roomSensing.beginPropContact()
        }
    }

    private fun moveGrab(held: Grab, free: ShellPose) {
        beginSurface(held)
        held.free = free
        val bounds = held.instance.support
        val previous = held.instance.pose
        val onProp = if (bounds == null || !held.surface) free else
            scene.propSurfaces.preview(checkNotNull(held.instance.propKey),free,bounds,previous)
        val drag = held.sceneDrag
        held.instance.pose = drag?.project(previous,onProp) ?: onProp
        if (drag != null && drag.floorPatch == null && drag.wallPatch == null && sceneContactPreview.isInitialized())
            sceneContactPreview.value.hide()
    }

    fun beginGesture(target: Entity, current: Vector3?, kind: InteractionKind, rawHand: Offset3D): Boolean {
        val held = grab ?: return false
        if (held.directBody || held.cursor != null || held.nativeDrag || held.target != target || held.kind != kind) return false
        if (held.instance.locked) {
            held.moved = true
            return true
        }
        held.nativeDrag = true
        val motion = held.widgetDrag ?: return false
        if (held.paired || kind == InteractionKind.Pointer) return false
        held.pendingMovement = motion.beginHandGesture(current, scene.dragDepthSample(kind, scene.handPosition(rawHand)), frameSeconds)
            ?: return false
        return true
    }

    fun dragGesture(target: Entity?, delta: Vector3, rawHand: Offset3D, kind: InteractionKind): Boolean {
        val held = grab ?: return false
        if (held.instance.locked) return true
        if (held.directBody || held.cursor != null) return true // Their raw pointer owns motion, never repeat SDK displacement.
        if (held.kind != InteractionKind.Pointer && kind != held.kind) {
            held.widgetDrag?.observeHand(null, frameSeconds)
            return true
        }
        if (!held.nativeDrag && target == held.target) held.nativeDrag = true
        if (!held.nativeDrag && !held.paired) return false
        if (!held.paired) {
            var movement = scene.dragDisplacement(delta)
            val motion = held.widgetDrag
            val depth = if (motion != null) scene.dragDepthSample(held.kind, scene.handPosition(rawHand)) else null
            if (held.instance.widgetId != null) {
                movement += held.pendingMovement
                if (!held.moved && length(movement) <= .012f) {
                    held.pendingMovement = movement
                    motion?.observeHand(depth, frameSeconds)
                    return true
                }
                held.moved = true
                held.pendingMovement = Vector3.ZERO
            }
            if (movement != Vector3.ZERO) held.moved = true
            val corner = held.corner
            when {
                corner != null -> resizeCorner(held, corner, movement)
                motion != null -> moveWidget(held, motion, movement, depth)
                held.kind == InteractionKind.Pointer -> moveGrab(held, held.free.copy(position = held.free.position + movement))
                else -> {
                    val grip = bodyGrip(held)
                    moveBody(held, grip, grip.point + movement)
                }
            }
        }
        return true
    }

    // Hand travel is already spatial; a mouse uses the same fixed projection plane as a Guest window.
    private fun resizeCorner(held: Grab, sign: Vector3, movement: Vector3) {
        val instance = held.instance
        val eye = if (held.kind == InteractionKind.Pointer) scene.placementPose()?.position?.let {
            scene.owner.convertPositionFrom(it, null)
        } else null
        val resize = held.cornerResize ?: ModelCornerResize(held.start, instance.half, sign, held.first, eye)
            .also { held.cornerResize = it }
        moveGrab(held, resize.move(movement, eye))
        selectionVisual.value.updateScale(instance)
    }

    fun finishGesture(target: Entity?, commit: Boolean): Boolean {
        val held = grab ?: return false
        if (held.instance.locked) {
            if (!commit) finish(commit = false)
            return true
        }
        if (held.directBody || held.cursor != null) return true
        if (!held.nativeDrag && (!held.paired || target != held.target)) return false
        if (!held.paired && (!commit || held.moved || held.corner != null || held.instance === lessonInstance)) finish(commit)
        return true
    }

    fun release(pointer: Long, uptimeMillis: Long) {
        val held = grab ?: return
        if (held.contacts.remove(pointer) == null) return
        if (held.contacts.isEmpty()) finish(true, releasedAt = uptimeMillis) else if (held.paired) rebasePair(held)
    }

    fun endSceneDrag() {
        if (grab?.sceneDrag != null) finish(commit = false)
    }

    fun finish(commit: Boolean, releasedAt: Long? = null) {
        val held = grab ?: return
        if (commit) {
            held.cursor?.flush()
            if (held.cursorPending) presentCursor(held)
            // A measured surface can arrive between the last pointer sample and release.
            if (held.surface && held.sceneDrag != null) moveGrab(held, held.free)
        }
        grab = null
        if (sceneContactPreview.isInitialized()) sceneContactPreview.value.hide()
        if (held.sceneDrag?.source === scene.roomSensing.propSurfaces) scene.roomSensing.endPropContact()
        if (held.corner != null) selectionVisual.value.highlight(null)
        val instance = held.instance
        val id = instance.widgetId
        if (!instance.locked) instance.press(false)
        scene.interactions.finish(ShellInputOwner.MODEL_PLACEMENT, null, held.pointer, widgetId = id)
        val dropTarget = if (commit && held.surface && held.trace != null) scene.propSurfaces.previewTargetName else null
        var drop: PropDrop? = null
        if (commit) {
            if (held.instance.pose.scale != held.start.scale) held.instance.updateBodyShape()
            if (held.surface) {
                instance.support?.let { support ->
                    drop = scene.propSurfaces.finish(checkNotNull(instance.propKey), instance.pose, support)
                    instance.followProp()
                }
                instance.persist()
                instance.commitPropMotion()
            }
        } else if (!instance.locked) {
            held.instance.pose = held.start
            if (held.surface) { scene.propSurfaces.clearPreview(); instance.followProp() }
            selectionVisual.value.updateScale(held.instance)
        }
        val click = commit && releasedAt != null && !held.paired && !held.moved && held.target == instance.root &&
            releasedAt - held.startedMillis < ViewConfiguration.getLongPressTimeout()
        if (click && id != null) instance.edit()
        else if (click && instance !== lessonInstance) toggleToolbar(instance)
        else if (selected === instance) touchToolbar()
        held.trace?.let { trace ->
            traceEye()?.let { instance.traceRoot(trace,it) }
            trace.mark(if(commit)"release" else "cancel", drop?.name, dropTarget)
        }
    }

    fun rotate(key: ModelPlacementToolbarKey, direction: Float) {
        val instance = selected?.takeIf { !it.locked && toolbarKey == key } ?: return
        stopContinuousTurn()
        val pose = instance.pose
        instance.pose = pose.copy(rotation = turned(pose.rotation, direction * MODEL_TURN_STEP_DEGREES))
        commitTurn(instance)
        syncToolbar()
        touchToolbar(key)
    }

    private fun turned(rotation: Quat, degrees: Float): Quat = EulerAngles(yaw = degrees).toQuat().times(rotation)

    private fun commitTurn(instance: Instance) {
        instance.adjustAttachment()
        instance.persist()
        instance.commitPropMotion()
    }

    fun beginContinuousTurn(key: ModelPlacementToolbarKey, direction: Float): AutoCloseable {
        val instance = selected?.takeIf { !it.locked && toolbarKey == key } ?: return AutoCloseable {}
        stopContinuousTurn()
        val turn = ContinuousTurn(instance, instance.pose.rotation, direction)
        continuousTurn = turn
        touchToolbar(key)
        return AutoCloseable { if (continuousTurn === turn) stopContinuousTurn() }
    }

    fun stopContinuousTurn() {
        val turn = continuousTurn ?: return
        continuousTurn = null
        if (turn.instance.pose.rotation != turn.initialRotation) {
            commitTurn(turn.instance)
            if (turn.instance === lessonInstance) lessonTurned = true
        }
        touchToolbar()
    }

    fun delete(key: ModelPlacementToolbarKey) {
        val instance = selected?.takeIf { !it.locked && toolbarKey == key } ?: return
        removeInstance(instance)
    }

    fun removeProp(id: String) { props[id]?.let(::removeInstance) }

    fun removeWidget(widgetId: String) {
        widgets[widgetId]?.let(::removeInstance)
    }

    private fun removeInstance(instance: Instance) {
        if (grab?.instance === instance) finish(commit = false)
        if (selected === instance) clearSelection()
        instances.remove(instance.root.getUUID())
        if (instance.deskProp != null) widgetPlacements.remove(checkNotNull(instance.propKey))
        instance.propId?.let { scene.propSurfaces.delete(it) }
        if (instance.deskProp == DeskPropKind.BLACKBOARD) widgets.values.forEach { if (it.widget?.kind == DeskWidgetKind.NOTEBOOK) it.syncMenus() }
        instance.widget?.let { widget ->
            widgetPlacements.remove(widget.widgetId)
            scene.propSurfaces.remove(checkNotNull(instance.propKey))
            if (widget.kind == DeskWidgetKind.NOTEBOOK) scene.host.noteWindows.discardDraft(widget.widgetId)
            if (widget.kind == DeskWidgetKind.CALENDAR) scene.host.calendarWidgetMonths.remove(widget.widgetId)
        }
        val deletedLessonPose=instance.pose.takeIf {instance===lessonInstance}
        instance.close()
        if(deletedLessonPose!=null) {
            lessonInstance=null
            lessonDeletedPose=deletedLessonPose
        }
    }

    fun tick(timeNanos: Long) {
        frameSeconds = if (previousFrame == 0L) 0f else (timeNanos - previousFrame).coerceAtLeast(0L) / 1_000_000_000f
        previousFrame = timeNanos
        grab?.let { if (it.cursor != null) presentCursor(it) }
        if (restorePending && scene.content != null && !scene.onboarding.active) restoreWidgets()
        if (!scene.onboarding.active && waitingForHead.isNotEmpty() && scene.placementPose() != null) {
            val pending = waitingForHead.toList()
            waitingForHead.clear()
            for (model in pending) summon(model)
        }
        val reducedMotion = reduced
        val audio = faceAssets[DeskWidgetKind.AUDIO_VISUALIZER] as? AudioDiscAssets
        audio?.setReducedMotion(reducedMotion)
        if (movingModels.isNotEmpty()) {
            for (i in movingModels.lastIndex downTo 0) {
                val instance = movingModels[i]
                if (!instance.tickMotion(timeNanos, reducedMotion)) movingModels.removeAt(i)
            }
        }
        audio?.presentOrb(timeNanos, reducedMotion)
        if (stageVisible) grab?.sceneDrag?.let { drag ->
            if (drag.floorPatch != null || drag.wallPatch != null) sceneContactPreview.value.present(drag, timeNanos)
        }
        grab?.let { held -> held.trace?.let { trace -> traceEye()?.let { held.instance.traceRoot(trace,it) } } }
        continuousTurn?.let { turn ->
            val start = turn.startNanos ?: timeNanos.also { turn.startNanos = it }
            val degrees = ((timeNanos - start) / 1_000_000_000.0 * 60.0 * turn.direction % 360.0).toFloat()
            val rotation = turned(turn.initialRotation, degrees)
            turn.instance.pose = turn.instance.pose.copy(rotation = rotation)
        }
        syncToolbar()
        if (selectionVisual.isInitialized()) selectionVisual.value.updateScales()
    }
    fun pauseMotion() {
        stopContinuousTurn()
        finish(commit = false)
        clearAim()
        for (instance in movingModels) {
            instance.interruptTear()
            instance.motion?.pause()
        }
    }

    private fun syncToolbar() {
        val instance = selected ?: return
        val key = checkNotNull(toolbarKey)
        val head = scene.placementPose() ?: return
        val eye = scene.owner.convertPositionFrom(head.position, null)
        val pose = instance.pose
        val localUp = pose.rotation.conjugate().rotateVector(Vector3(0f, 1f, 0f))
        val half = instance.half
        val extent = (abs(localUp.x) * half.x + abs(localUp.y) * half.y + abs(localUp.z) * half.z) * pose.scale
        val anchor = toolbarAnchor.components.get<TransformComponent>()!!
        val top = pose.position + Vector3(0f, extent, 0f)
        val scale = ModelDistanceScale.normalizedFactor(length(top - eye), ModelWindowPlacement.DISTANCE_M)
        val position = top + Vector3(0f, (ModelPlacementToolbarLayout.heightM(key.locked) / 2f + ModelWindowChrome.GAP_M) * scale, 0f)
        if (anchor.scaleVector != Vector3(scale)) anchor.scaleVector = Vector3(scale)
        if (anchor.position != position) anchor.position = position
        scene.spatialFacing(position, eye, head)?.let { if (anchor.quaternion != it) anchor.quaternion = it }
    }

    private data class PortalVisual(val root: Entity, val visual: Entity, val rig: WidgetDeskNoteRig?,
        val face: DeskWidgetFace?, val mask: AutoCloseable?) : AutoCloseable {
        override fun close() { mask?.close(); face?.close(); rig?.close(); root.destroy() }
    }

    private inner class Instance(
        val model: PlacementModel, val propId: String?, val root: Entity, val visual: Entity, val center: Vector3,
        val half: Vector3, initialPose: ShellPose, private val rig: WidgetDeskNoteRig?, private val face: DeskWidgetFace?,
        val support: MountBody?, var locked: Boolean,
    ) : AutoCloseable {
        private val rootTransform = root.components.get<TransformComponent>()!!
        private val visualTransform = visual.components.get<TransformComponent>()!!
        private var bodyShape: PlacementHitShape? = null
        private val portalVisuals = linkedMapOf<Entity, PortalVisual>()
        private var stageMask: AutoCloseable? = null
        val widget = model as? PlacementModel.Widget
        val widgetId = widget?.widgetId
        val deskProp = (model as? PlacementModel.Prop)?.kind
        val receivesAperture get() = widget != null || deskProp != null
        val motion = rig?.let { WidgetMotion() }
        private val spring = motion?.spring ?: if (widget != null || deskProp != null) ShellPressSpring() else null
        private var facePending = face != null
        private var sampledPhase = 0f
        private var sampledTear = false
        private var visibleScale = 1f
        fun traceRoot(trace: ModelDragTrace, eye: Vector3) {
            trace.root(eye, ShellPose(rootTransform.position,rootTransform.quaternion,pose.scale),visualTransform.scaleVector.x)
        }
        private var follower: AutoCloseable? = null
        // Existing notebook attachments in saved worlds use "book:<id>".
        val propKey = widget?.let { if (it.kind == DeskWidgetKind.NOTEBOOK) "book:${it.widgetId}" else "widget:${it.widgetId}" }
            ?: propId?.let { "prop:$it" }
        var failed = false
            private set
        var followClipboard: BoundMenu? = null
        var followEditor: BoundMenu? = null
            set(value) {
                field = value
                val state = motion ?: return
                state.setMenuOpen(value != null, System.nanoTime())
                if (!scene.acceptsInput) state.pause()
                wake()
            }
        /** Capture membership only on pickup (or after two-hand resizing), never rebuild a moving grip from animated visuals. */
        fun gripFrame(): WidgetGripFrame {
            if (followEditor == null && followClipboard == null) return WidgetGripFrame.BODY
            var bounds = ContactBounds(half * -1f, half)
            bounds = followEditor?.includeVisible(bounds, pose) ?: bounds
            bounds = followClipboard?.includeVisible(bounds, pose) ?: bounds
            return WidgetGripFrame.from(bounds)
        }

        var pose = initialPose
            set(value) {
                val previous = field
                field = value
                if (value.position != previous.position) {
                    rootTransform.position = value.position
                    portalVisuals.values.forEach { it.root.components.get<TransformComponent>()!!.position = value.position }
                }
                if (value.rotation != previous.rotation) {
                    rootTransform.quaternion = value.rotation
                    portalVisuals.values.forEach { it.root.components.get<TransformComponent>()!!.quaternion = value.rotation }
                }
                if (value.scale != previous.scale) updateVisualScale()
                if (value != previous) propId?.let { scene.propSurfaces.move(it,value) }
                // Contact can change without a different body transform (e.g. an overhanging release).
                syncMenus()
            }
        fun syncMenus() {
            followEditor?.invoke(pose)
            followClipboard?.invoke(pose)
        }

        init {
            rootTransform.position = pose.position
            rootTransform.quaternion = pose.rotation
            updateVisualScale()
            root.components.set(InteractableComponent())
            updateBodyShape()
        }

        fun record(): ModelWorldObject {
            // Saving a world from another input source must not commit an in-flight drag preview.
            val committed = grab?.takeIf { it.instance === this }?.start ?: pose
            return ModelWorldObject(model, committed.position, committed.rotation, committed.scale, propId, locked)
        }
        fun persist() { if (widgetId != null || deskProp != null) widgetPlacements.put(record()) }

        fun describeTools(open: Boolean) {
            root.components.get<AccessibilityComponent>()?.value = when {
                locked -> scene.activity.getString(R.string.model_placement_locked_state)
                open -> scene.activity.getString(R.string.model_placement_tools)
                else -> ""
            }
        }

        fun edit(): Boolean {
            val item = widget ?: return false
            if (!root.enabled || !scene.acceptsInput || motion?.issuing == true) return false
            select(this)
            return if (item.kind == DeskWidgetKind.NOTEBOOK) scene.openDeskNoteEditor(item.widgetId)
                else scene.openWidgetMenu(item.widgetId, item.kind)
        }

        fun publishActions(id: String) {
            val kind = checkNotNull(widget).kind
            val label = scene.activity.getString(if (kind == DeskWidgetKind.NOTEBOOK) R.string.widget_book_label else kind.menuTitle)
            val role = if (kind == DeskWidgetKind.NOTEBOOK) "desk_note" else kind.name.lowercase()
            root.components.set(AccessibilityComponent(label = label).apply {
                isAccessibilityElement = true
            })
            scene.content?.setAccessibilityActions(root, "widget.$role.$id") {
                onClick(label = scene.activity.getString(if (kind == DeskWidgetKind.NOTEBOOK) R.string.widget_book_edit
                    else R.string.placement_widget_menu)) { edit() }
            }
        }

        private fun closeMenu(id: String) {
            if (widget?.kind == DeskWidgetKind.NOTEBOOK) scene.closeDeskNoteEditor(id)
            else scene.closeWidgetMenu(id)
        }

        fun stopFollowingProp() { follower?.close(); follower = null }
        fun followProp() {
            val key = propKey ?: return
            stopFollowingProp()
            follower = scene.propSurfaces.restore(key) { pose = it }
            if (follower == null) syncMenus()
        }

        // Save followers' free-pose fallback only when the prop commits, not on each drag/spin sample.
        private var registeredProp = false
        fun registerProp() {
            val id = propId ?: return
            scene.propSurfaces.add(id,half,pose,deskProp?.let { DeskPropPatch(it,center) })
            registeredProp = true
        }
        fun adjustAttachment() {
            if (propKey != null && support != null) scene.propSurfaces.adjust(propKey,pose,support)
        }
        fun commitPropMotion() {
            val id = propId ?: return
            for (item in instances.values) if (item.propKey?.let { scene.propSurfaces.attachedToTree(it,id) } == true) item.persist()
        }
        fun displayBounds(): WidgetBounds {
            val bounds = visual.getVisualBounds(scene.owner)
            // The independent editor/paper must not inherit press compression.
            val inverse = 1f / visibleScale
            return WidgetBounds(pose.position + (bounds.center - pose.position) * inverse, bounds.halfExtent * inverse)
        }

        fun interruptTear() {
            val state = motion ?: return
            if (!state.issuing && !state.tearing) return
            state.interrupt()
            scene.closeDeskNoteEditor(checkNotNull(widgetId))
        }
        fun wake() {
            if (instances[root.getUUID()] === this && !failed && this !in movingModels) movingModels.add(this)
        }
        fun wakeFace() { facePending = true; wake() }
        fun press(down: Boolean) {
            spring?.press(down, System.nanoTime(), reduced) ?: return
            wake()
        }
        fun tickMotion(now: Long, reduced: Boolean): Boolean {
            val spring = spring ?: return false
            val state = motion
            val completed = state?.step(now, reduced)
            if (state == null) spring.step(now, reduced)
            try {
                if (state != null && (sampledPhase != state.phase || sampledTear != state.tearing)) {
                    rig!!.sample(state.tearing, state.phase)
                    portalVisuals.values.forEach { it.rig?.sample(state.tearing, state.phase) }
                    sampledPhase = state.phase
                    sampledTear = state.tearing
                }
                if (facePending && face != null) {
                    facePending = false
                    if (face.step(now, reduced)) facePending = true
                    for (mirror in portalVisuals.values) if (mirror.face?.step(now, reduced) == true) facePending = true
                }
                if (visibleScale != spring.scale) {
                    visibleScale = spring.scale
                    updateVisualScale()
                }
            } catch (failure: Exception) {
                failed = true
                val duringTear = state?.issuing == true || state?.tearing == true
                state?.interrupt()
                widgetId?.let(::closeMenu)
                if (duringTear) modelFailure(failure, R.string.note_saved_not_shown)
                else widgetFailure(model, failure)
                return false
            }
            completed?.invoke()
            return state?.awake == true || spring.moving || facePending
        }

        private fun updateVisualScale() {
            val size = pose.scale * visibleScale
            visualTransform.position = center * -size
            visualTransform.scaleVector = Vector3(size)
            portalVisuals.values.forEach { instance ->
                instance.visual.components.get<TransformComponent>()!!.apply {
                    position = visualTransform.position
                    scaleVector = visualTransform.scaleVector
                }
            }
        }

        fun setTutorialHidden(hidden:Boolean) {
            root.enabled=!hidden
            portalVisuals.values.forEach {it.root.enabled=!hidden}
        }

        /** One sample at single-window binding, never per frame. Signed cm relative to the plane, not room poses. */
        fun reportApertureDepth(opening: EnvironmentCutoutOpening) {
            val normal = pose.rotation.conjugate().rotateVector(opening.forward)
            val radius = (abs(normal.x) * half.x + abs(normal.y) * half.y + abs(normal.z) * half.z) * pose.scale * visibleScale
            val depth = dot(opening.forward, pose.position - opening.center)
            StructuredLog.event(LogLevel.DEBUG, Component.WINDOW_HOST, "passthrough_model_depth",
                fields = mapOf("kind" to (widget?.kind?.name ?: deskProp!!.name),
                    "opening_cm" to (opening.distance * 100f).roundToInt().toString(),
                    "bounds_near_cm" to ((depth - radius) * 100f).roundToInt().toString(),
                    "bounds_far_cm" to ((depth + radius) * 100f).roundToInt().toString(),
                    "portal_copies" to portalVisuals.size.toString()))
        }

        fun presentInPassthrough(owners: List<Entity>) {
            // A static replica borrows the Stage's visible slots. Drop those borrowers before releasing the graph.
            for (owner in portalVisuals.keys.filterNot { it in owners }) {
                portalVisuals.remove(owner)?.close()
            }
            if (receivesAperture) {
                if (owners.isEmpty()) { stageMask?.close(); stageMask = null }
                else if (stageMask == null) stageMask = apertureMaterials.bind(visual)
            }
            for (owner in owners) {
                if (owner !in portalVisuals) portalVisuals[owner] = createPortalVisual(owner)
            }
        }

        private fun createPortalVisual(owner: Entity): PortalVisual {
            val replica = Entity()
            var mirror: WidgetDeskNoteRig? = null
            var timeMirror: DeskWidgetFace? = null
            try {
                owner.addChild(replica)
                replica.enabled = false
                val copy = if (face != null) {
                    val group = Entity().also(replica::addChild)
                    val item = checkNotNull(widget)
                    val assets = faceAssets.getValue(item.kind)
                    val loaded = assets.create()
                    group.addChild(loaded)
                    timeMirror = assets.bind(loaded, item.widgetId, ::wakeFace)
                    wakeFace()
                    group
                } else if (rig == null) copyVisualTree(visual, replica) else {
                    val group = Entity().also(replica::addChild)
                    val assets = checkNotNull(deskAssets)
                    val loaded = assets.create()
                    group.addChild(loaded)
                    loaded.components.get<TransformComponent>()!!.quaternion = EulerAngles(yaw = 180f).toQuat()
                    mirror = WidgetDeskNoteRig.bind(loaded)
                    mirror.sample(sampledTear, sampledPhase)
                    group
                }
                replica.components.get<TransformComponent>()!!.apply {
                    position = pose.position
                    quaternion = pose.rotation
                }
                copy.components.get<TransformComponent>()!!.apply {
                    position = visualTransform.position
                    scaleVector = visualTransform.scaleVector
                }
                replica.enabled = root.enabled
                // Animated mirrors have their own model slots. copyVisualTree already shares the Stage paints;
                // binding those graphs a second time would mistake replacements for authored donors.
                val mask = if (face != null || rig != null) apertureMaterials.bind(copy) else null
                return PortalVisual(replica, copy, mirror, timeMirror, mask)
            } catch (failure: Exception) {
                mirror?.close()
                timeMirror?.close()
                replica.destroy()
                throw failure
            }
        }

        /** A render-only instance of the supported static model, sharing mesh and material resources. */
        private fun copyVisualTree(source: Entity, parent: Entity): Entity {
            val target = Entity()
            parent.addChild(target)
            val from = source.components.get<TransformComponent>()!!
            target.components.get<TransformComponent>()!!.apply {
                position = from.position
                quaternion = from.quaternion
                scaleVector = from.scaleVector
            }
            source.components.get<ModelComponent>()?.let { model ->
                val slots = model.materials
                target.components.set(ModelComponent(model.mesh, Array(slots.size) { slots[it] }).apply {
                    isVisible = model.isVisible
                })
            }
            source.getChildren().forEach { copyVisualTree(it, target) }
            target.enabled = source.enabled
            return target
        }


        fun updateBodyShape() {
            val previous = bodyShape
            val next = PlacementHitShape.create(deskProp,center,half,pose.scale)
            try {
                val collision = root.components.get<CollisionComponent>()
                if (collision == null) {
                    root.components.set(CollisionComponent(collisionShape = next.shapes, physicsMaterial = physics.value))
                } else {
                    collision.collisionShape = next.shapes
                }
                bodyShape = next
            } catch (failure: Exception) {
                next.close()
                throw failure
            }
            previous?.let { retiredShapes.addLast(scene.presentationFrame + 2 to it) }
        }

        override fun close() {
            movingModels.remove(this)
            if (selectionVisual.isInitialized()) selectionVisual.value.detach(this)
            stopFollowingProp()
            if (registeredProp) scene.propSurfaces.delete(checkNotNull(propId), persist = false)
            if (propId != null && props[propId] === this) {
                props.remove(propId)
                scene.content?.clearAccessibilityActions(root)
            }
            presentInPassthrough(emptyList())
            face?.close()
            rig?.close()
            widgetId?.takeIf { widgets[it] === this }?.let { id ->
                widgets.remove(id)
                scene.content?.clearAccessibilityActions(root)
                closeMenu(id)
            }
            root.destroy()
            bodyShape?.close()
        }
    }

    private class Corner(val instance: Instance, val entity: Entity, val sign: Vector3) {
        val id = entity.getUUID()
        val transform = entity.components.get<TransformComponent>()!!
        var offset = Vector3.ZERO
        var world = Vector3.ZERO
        var markerScale = 1f
    }

    private class CornerSet(val corners: List<Corner>) {
        var pose: ShellPose? = null
        var viewer: Vector3? = null
        var sizeLimit = 1f
    }

    /** Eight independently hittable, square-ended trihedral marks. No connecting edges. */
    private inner class SelectionVisual : AutoCloseable {
        private val arm = ShellWindowControlAppearance.cornerRadius + ShellWindowControlAppearance.cornerLeg
        private val stroke = 2f * ShellWindowControlAppearance.cornerHalfStroke
        private val hitShape = ShapeResource.createSphere(.025f).also { it.toGlobal() }
        private val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            val color = ModelControlDimensions.CORNER_COLOR
            setBaseColor(Color4(Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f, 1f))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(false)
            toGlobal()
        }
        // Unselected widget corners are hittable too; every set shares the same resources.
        private val geometry = buildList {
            for (x in listOf(-1f, 1f)) for (y in listOf(-1f, 1f)) for (z in listOf(-1f, 1f)) {
                val sign = Vector3(x, y, z)
                add(sign to cornerMesh(sign))
            }
        }
        private val sets = mutableMapOf<Instance, CornerSet>()
        private val hits = mutableMapOf<Long, Corner>()
        private var highlighted: Corner? = null

        private fun cornerMesh(sign: Vector3): MeshResource {
            val positions = mutableListOf<Vector3>()
            val indices = mutableListOf<Int>()
            val halfStroke = stroke / 2f
            // The central cube joins three straight bars, whose inner end meets its face.
            fun box(low: Vector3, high: Vector3) {
                val base = positions.size
                for (z in listOf(low.z, high.z)) for (y in listOf(low.y, high.y)) for (x in listOf(low.x, high.x))
                    positions.add(Vector3(x, y, z))
                indices.addAll(listOf(0,2,3,0,3,1,4,5,7,4,7,6,0,1,5,0,5,4,
                    2,6,7,2,7,3,0,4,6,0,6,2,1,3,7,1,7,5).map { base + it })
            }
            box(Vector3(-halfStroke), Vector3(halfStroke))
            val signs = listOf(sign.x, sign.y, sign.z)
            for (axis in 0..2) {
                val low = FloatArray(3) { -halfStroke }
                val high = FloatArray(3) { halfStroke }
                if (signs[axis] > 0f) { low[axis] = -arm; high[axis] = -halfStroke }
                else { low[axis] = halfStroke; high[axis] = arm }
                box(Vector3(low[0], low[1], low[2]), Vector3(high[0], high[1], high[2]))
            }
            return MeshResource.createWithMeshModel(MeshModel(positions, indices), name = "model-selection-corner")
                .also { it.toGlobal() }
        }

        fun hit(id: Long) = hits[id]

        fun highlight(id: Long?) {
            val next = id?.let(hits::get)
            if (next === highlighted) return
            fun show(corner: Corner, active: Boolean) {
                if (corner.instance.widgetId != null || corner.instance.deskProp != null) {
                    corner.entity.components.get<ModelComponent>()!!.isVisible = active
                } else {
                    corner.entity.components.get<OpacityControllerComponent>()!!.opacity =
                        if (active) 1f else ShellFrameLayout.CLICKED_CORNER_ALPHA
                }
            }
            highlighted?.let { show(it, false) }
            next?.let { show(it, true) }
            highlighted = next
        }

        fun attach(instance: Instance) {
            if (instance in sets) return
            val widget = instance.widgetId != null || instance.deskProp != null
            val corners = geometry.map { (sign, mesh) ->
                val entity = Entity().also(instance.root::addChild)
                entity.components.set(ModelComponent(mesh, material).apply { isVisible = !widget })
                if (!widget) entity.components.set(OpacityControllerComponent(ShellFrameLayout.CLICKED_CORNER_ALPHA))
                entity.components.set(InteractableComponent())
                entity.components.set(CollisionComponent(collisionShape = listOf(hitShape), physicsMaterial = physics.value))
                Corner(instance, entity, sign)
            }
            for (corner in corners) hits[corner.id] = corner
            sets[instance] = CornerSet(corners)
            updateScale(instance)
        }

        fun updateScales() {
            if (sets.isEmpty()) return
            val eye = scene.placementPose()?.let { scene.owner.convertPositionFrom(it.position, null) } ?: return
            for (instance in sets.keys) if (instance.root.enabled) updateScale(instance, eye)
        }

        fun updateScale(instance: Instance, eye: Vector3? = scene.placementPose()?.let { scene.owner.convertPositionFrom(it.position, null) }) {
            val set = sets[instance] ?: return
            val pose = instance.pose
            val previous = set.pose
            val moved = pose != previous
            if (!moved && eye == set.viewer) return
            set.pose = pose
            set.viewer = eye
            val resized = previous?.scale != pose.scale
            val half = instance.half
            if (resized) set.sizeLimit = minOf(half.x, half.y, half.z) * pose.scale / (ModelControlDimensions.CORNER_SIZE_M * .75f)
            for (corner in set.corners) {
                if (resized) {
                    val sign = corner.sign
                    val factor = pose.scale * MODEL_SELECTION_PADDING
                    corner.offset = Vector3(sign.x * half.x * factor, sign.y * half.y * factor, sign.z * half.z * factor)
                    corner.transform.position = corner.offset
                }
                if (moved) corner.world = pose.position + pose.rotation.rotateVector(corner.offset)
                val factor = if (eye == null) 1f else {
                    val dx = corner.world.x - eye.x; val dy = corner.world.y - eye.y; val dz = corner.world.z - eye.z
                    ModelDistanceScale.normalizedFactor(sqrt(dx * dx + dy * dy + dz * dz), ModelWindowPlacement.DISTANCE_M)
                }
                val scale = minOf(factor, set.sizeLimit)
                if (corner.markerScale != scale) {
                    corner.markerScale = scale
                    corner.transform.scaleVector = Vector3(scale)
                }
            }
        }

        fun detach(instance: Instance) {
            val set = sets.remove(instance) ?: return
            if (highlighted?.instance === instance) highlight(null)
            for (corner in set.corners) {
                hits.remove(corner.id)
                corner.entity.destroy()
            }
        }

        override fun close() {
            geometry.forEach { (_, mesh) -> mesh.close() }
            hitShape.close()
            material.close()
        }
    }

    fun releaseRetiredShapes(frame: Long) {
        while (retiredShapes.firstOrNull()?.let { it.first <= frame } == true) {
            retiredShapes.removeFirst().second.close()
        }
    }

    override fun close() {
        job.cancel()
        stagedWorld.forEach(Instance::close)
        stagedWorld.clear()
        pauseMotion()
        if (sceneContactPreview.isInitialized()) sceneContactPreview.value.close()
        if (toolbar.isInitialized()) toolbar.value.destroy()
        instances.values.forEach(Instance::close)
        instances.clear()
        apertureMaterials.close()
        apertureMaps.close()
        if (selectionVisual.isInitialized()) selectionVisual.value.close()
        deskAssets?.close()
        deskAssets = null
        faceAssets.values.forEach { it.close() }
        faceAssets.clear()
        propAssets.values.forEach { it.close() }
        propAssets.clear()
        releaseRetiredShapes(Long.MAX_VALUE)
        if (physics.isInitialized()) physics.value.close()
        selected = null
    }
}
