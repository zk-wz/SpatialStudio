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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    val entryRestoring: Boolean = false,
    val importedModels: List<PlacementModel.Imported> = emptyList(),
    val worlds: List<SavedModelWorld> = emptyList(),
    val worldDeleteMode: Boolean = false,
    val worldOperation: ModelWorldOperation? = ModelWorldOperation.READING,
    val worldResult: ModelWorldResult? = null,
)

internal data class ModelPlacementToolbarKey(val modelId: Long, val locked: Boolean, val widgetId: String? = null)

private const val MODEL_TURN_STEP_DEGREES = 15f
private const val MODEL_TOOLBAR_IDLE_MS = 5_000L
private const val WIDGET_MENU_INITIAL_SCALE = .72f
private const val MODEL_RESTORE_STAGGER_MS = 32L

private fun PlacementModel.attachmentKey(propId: String?): String? =
    if (this is PlacementModel.Widget) {
        if (kind == DeskWidgetKind.NOTEBOOK) "book:$widgetId" else "widget:$widgetId"
    } else propId?.let { "prop:$it" }

/** Keep the saved order where possible, but present an item's saved support before its follower. */
internal fun restoreModelOrder(saved: List<ModelWorldObject>, bindings: Map<String,PropBinding>): List<ModelWorldObject> {
    val remaining = saved.toMutableList()
    val pendingProps = saved.mapNotNullTo(mutableSetOf()) { it.propId }
    val ordered = ArrayList<ModelWorldObject>(saved.size)
    while (remaining.isNotEmpty()) {
        val index = remaining.indexOfFirst { item ->
            val parent = item.model.attachmentKey(item.propId)?.let(bindings::get)?.propId
            parent == null || parent !in pendingProps
        }
        // Inconsistent old relations still use the existing missing-parent/cycle fallback in PropSurfaces.
        val next = remaining.removeAt(if (index >= 0) index else 0)
        next.propId?.let(pendingProps::remove)
        ordered += next
    }
    return ordered
}
private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
private fun length(v: Vector3) = sqrt(dot(v, v))

/** All models use their summon size, not the current or restored scale, as the size reference. */
internal fun PlacementModel.defaultScale(size: Vector3) = when (this) {
    is PlacementModel.Widget -> kind.defaultScale
    PlacementModel.CUBOID, is PlacementModel.Imported -> .6f / maxOf(size.x, size.y, size.z)
    else -> 1f
}
internal fun PlacementModel.scaleRange(size: Vector3) = defaultScale(size).let { it * .5f..it * 2f }

internal fun propSummonDistance(size: Vector3) = maxOf(1.45f, size.y * 1.5f, maxOf(size.x, size.z) * 1.35f)

/** Keep the normal summon-size toolbar baseline; never sample its own distance during movement. */
internal fun PlacementModel.toolbarScale(size: Vector3, body: ShellPose): Float {
    val nominalDepth = when (this) {
        is PlacementModel.Widget -> WIDGET_SUMMON_DISTANCE_M
        PlacementModel.CUBOID, is PlacementModel.Imported -> ModelWindowPlacement.DISTANCE_M
        else -> propSummonDistance(size)
    }
    return ModelWindowPlacement.poseScale(nominalDepth) * body.accessoryScale(defaultScale(size))
}

internal fun propTurn(pose: ShellPose, eye: Vector3): Quat =
    uprightFacing(pose.position, eye, pose.rotation).conjugate().times(EulerAngles(yaw = pose.rotation.toEulerAngles().yaw).toQuat()).normalize()

/** A widget's hands control size only; environment models also follow the yaw of the hand span. */
internal fun PlacementModel.twoHandResize(pose: ShellPose, previous: Vector3, current: Vector3, scaleRange: ClosedFloatingPointRange<Float> = 0f..Float.POSITIVE_INFINITY): ShellPose? {
    val before = length(previous)
    val after = length(current)
    if (!(before > 0f && after > 0f)) return null
    val scale = (pose.scale * after / before).coerceIn(scaleRange)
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
    private val environmentSource get() =
        (scene.activity.applicationContext as SpatialWindowHostProvider).immersiveEnvironments
    private val instances = mutableMapOf<Long, Instance>()
    private val widgetPlacements = WidgetPlacements(scene.activity)
    private val widgets = mutableMapOf<String, Instance>()
    private val pendingWidgetMenus = linkedSetOf<Instance>()
    private val props = mutableMapOf<String, Instance>()
    private val movingModels = mutableListOf<Instance>()
    private var handCorner: Long? = null
    private var handAimAt = 0L
    private var deskAssets: WidgetDeskNoteAssets? = null
    private val propAssets = mutableMapOf<DeskPropKind, DeskPropAssets>()
    private val faceAssets = mutableMapOf<DeskWidgetKind, DeskWidgetAssets>()
    // Only the first acquisition of a shared bundle is serialized; instances never wait for an unrelated model.
    private val propAssetLoads = DeskPropKind.entries.associateWith { Mutex() }
    private val widgetAssetLoads = DeskWidgetKind.entries.associateWith { Mutex() }
    private var stageVisible = true
    fun setStageVisible(visible: Boolean) {
        stageVisible = visible
        if (!visible && sceneContactPreview.isInitialized()) sceneContactPreview.value.hide()
        syncAudioVisibility()
    }
    private fun syncAudioVisibility() {
        (faceAssets[DeskWidgetKind.AUDIO_VISUALIZER] as? AudioDiscAssets)?.setVisible(stageVisible && !onboardingSuspended && scene.entryObjectsReady)
    }
    private var restorePending = true
    private var entryRestoreJob: Job? = null
    private class PreparedModel(val instance: Instance, val parentFirst: String?)
    private class RestoreBatch(val bindings: Map<String,PropBinding>, val entry: Boolean) {
        val prepared = ArrayList<PreparedModel>()
        val pendingProps = mutableSetOf<String>()
        val windows = bindings.filterKeys { it.startsWith("paper:") || it.startsWith("window:") }
            .entries.groupBy { it.value.propId }
        var preparationDone = false
        var admitted = entry
        var nextPresentationNanos = 0L
        val complete = CompletableDeferred<Unit>()
        private val starts = Mutex()
        private var lastModelStartNanos: Long? = null

        // Resource preparation of several objects can finish together (particularly a shared
        // bundle). Space the actual SDK instance starts as well, without holding the lock
        // during loading or waiting for an object's completion.
        suspend fun awaitModelStart() = starts.withLock {
            lastModelStartNanos?.let { last ->
                val remaining = MODEL_RESTORE_STAGGER_MS * 1_000_000L - (System.nanoTime() - last)
                if (remaining > 0L) delay((remaining + 999_999L) / 1_000_000L)
            }
            lastModelStartNanos = System.nanoTime()
        }

        fun discardPrepared() {
            prepared.forEach { it.instance.close() }
            prepared.clear()
        }
    }
    private var restoreBatch: RestoreBatch? = null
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
        instances.values.filter {it!==lessonInstance}.forEach {it.setTutorialHidden(value || !scene.entryObjectsReady)}
        if(!value) {
            suspendedSelection?.takeIf {instances[it.root.getUUID()]===it}?.let(::select)
            suspendedSelection=null
        }
    }
    /** One actual visibility gate, including prebuilt imports and portal mirrors. */
    fun showEntryObjects() {
        syncAudioVisibility()
        if (!onboardingSuspended && !scene.onboarding.active)
            instances.values.filter { it !== lessonInstance }.forEach { it.setTutorialHidden(false) }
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
                    state = state.copy(importedModels = library.read())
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
        val site = failure.stackTrace.firstOrNull { it.className.startsWith("com.zkwz.spatialstudio.") }
        StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "model_world",
            result = "error", fields = buildMap {
                put("reason", failure.javaClass.simpleName)
                site?.let { put("source", "${it.fileName}:${it.lineNumber}") }
            })
    }

    /** Start an empty placement world in the already selected background. Named snapshots stay intact. */
    fun clearWorld() {
        state = state.copy(worldOperation = ModelWorldOperation.CLEARING, worldResult = null, worldDeleteMode = false)
        cancelEntryRestore()
        waitingForHead.clear()
        scope.launch {
            try {
                loadQueue.withLock {
                    clearInstances()
                    releasePlacementAssets()
                    scene.windows.values.forEach { it.prop.relinquish() }
                    widgetPlacements.replace(emptyList())
                    widgetPlacements.replaceBindings(emptyMap())
                    scene.restorePassthroughRegions(emptyList())
                    state = state.copy(worldResult = ModelWorldResult.CLEARED)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { worldFailure(failure) }
            finally { state = state.copy(worldOperation = null) }
        }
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
        val interruptedEntry = restorePending || entryRestoreJob?.isActive == true
        if (interruptedEntry) cancelEntryRestore()
        var committed = false
        scope.launch {
            try {
                loadQueue.withLock {
                    val restoration = RestoreBatch(world.propBindings, entry = false)
                    restoreBatch = restoration
                    try {
                        // Asset failures still leave the old world intact. Preparation uses the same
                        // independent staggered jobs as normal entry, before the background transaction.
                        prepareRestoration(restoration, world.objects)
                        restoration.preparationDone = true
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
                                scene.propSurfaces.load(emptyMap())
                                scene.windows.values.forEach { it.prop.restore() }
                                restoration.admitted = true
                                try { restoration.complete.await() }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (failure: Exception) { clearInstances(); throw failure }
                                scene.windows.values.forEach { it.prop.restore() }
                                widgetPlacements.replaceBindings(scene.propSurfaces.snapshot().filterValues { it.propId in props })
                                widgetPlacements.replace(instances.values.map(Instance::record))
                                scene.host.calendarWidgetMonths.retainOnly(widgets.values.mapNotNullTo(mutableSetOf()) {
                                    it.widget?.takeIf { model -> model.kind == DeskWidgetKind.CALENDAR }?.widgetId
                                })
                                scene.restorePassthroughRegions(world.passthroughRegions)
                                state = state.copy(worldResult = ModelWorldResult.IMPORTED)
                                committed = true
                            } else state = state.copy(worldResult = ModelWorldResult.FAILED)
                        } finally {
                            scene.finishWorldImportPassthrough()
                        }
                    } finally {
                        if (restoreBatch === restoration) restoreBatch = null
                        restoration.discardPrepared()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                restorePending = true
                worldFailure(failure)
            } finally {
                if (interruptedEntry && !committed) restorePending = true
                state = state.copy(worldOperation = null)
            }
        }
    }

    private fun clearInstances() {
        // The whole world is being removed; don't drive its outstanding entrance or
        // snap animations to their endpoints only to destroy their native entities.
        finish(commit = false)
        clearAim()
        clearSelection()
        // Retire the instance from the live set before any native destructor runs. A
        // release failure must not leave a destroyed entity eligible for the next frame.
        while (instances.isNotEmpty()) {
            val (id, instance) = instances.entries.first()
            instances.remove(id)
            instance.close()
        }
    }

    /** Explicit empty-world teardown ends the lifetime of cached model/animation resources.
     * Named imports retain their assets because their prepared instances may still borrow them. */
    private fun releasePlacementAssets() {
        deskAssets.also { deskAssets = null }?.close()
        while (faceAssets.isNotEmpty()) {
            val (kind, assets) = faceAssets.entries.first()
            faceAssets.remove(kind)
            assets.close()
        }
        while (propAssets.isNotEmpty()) {
            val (kind, assets) = propAssets.entries.first()
            propAssets.remove(kind)
            assets.close()
        }
    }

    private suspend fun loadModel(model: PlacementModel, batch: RestoreBatch? = null): Entity = when (model) {
        PlacementModel.CUBOID -> {
            batch?.awaitModelStart()
            scene.activity.assets.open("models/right_cuboid.glb").use { Entity.loadSuspend(it, ModelFormat.GLTF) }
        }
        is PlacementModel.Prop -> {
            val assets = propAssetLoads.getValue(model.kind).withLock {
                propAssets.getOrPut(model.kind) { DeskPropAssets.load(model.kind, scene.activity) }
            }
            batch?.awaitModelStart()
            assets.create()
        }
        is PlacementModel.Widget -> when (model.kind) {
            DeskWidgetKind.NOTEBOOK -> {
                val assets = widgetAssetLoads.getValue(model.kind).withLock {
                    deskAssets ?: WidgetDeskNoteAssets.load().also { deskAssets = it }
                }
                batch?.awaitModelStart()
                assets.create()
            }
            DeskWidgetKind.CALENDAR, DeskWidgetKind.CLOCK, DeskWidgetKind.AUDIO_VISUALIZER -> {
                val assets = widgetAssetLoads.getValue(model.kind).withLock {
                    faceAssets.getOrPut(model.kind) {
                        DeskWidgetAssets.load(model.kind, scene.activity, scene.host.calendarWidgetMonths, apertureMaterials).also {
                            if (it is AudioDiscAssets) it.setVisible(stageVisible && !onboardingSuspended && scene.entryObjectsReady)
                        }
                    }
                }
                batch?.awaitModelStart()
                assets.create()
            }
        }
        is PlacementModel.Imported -> {
            batch?.awaitModelStart()
            library.file(model).inputStream().use { Entity.loadSuspend(it, model.format.sdkFormat) }
        }
    }

    fun importModel(input: File, format: PlacementFileFormat) {
        pending++
        state = state.copy(loading = true)
        scope.launch {
            try {
                loadQueue.withLock {
                    val model = library.import(input, format)
                    state = state.copy(importedModels = state.importedModels + model)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { modelFailure(failure) }
            finally { pending--; state = state.copy(loading = pending > 0) }
        }
    }

    fun deleteImportedModel(model: PlacementModel.Imported) {
        scope.launch {
            try {
                loadQueue.withLock {
                    library.delete(model)
                    state = state.copy(importedModels = state.importedModels.filterNot { it.id == model.id })
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { modelFailure(failure) }
        }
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
        val initialWidgetYaw = instance.widgetYaw
        var startNanos: Long? = null
    }
    private data class Contact(val hit: Vector3, val hand: Vector3?)
    private data class PairSpan(val vector: Vector3, val fromHands: Boolean)
    private var frameSeconds = 0f
    private var previousFrame = 0L
    private data class PlacementContact(val prop: Pair<String, CuboidFace?>?, val floor: Boolean, val wall: Boolean)
    private class Grab(val pointer: Long, val kind: InteractionKind, val instance: Instance, val start: ShellPose,
        val target: Entity, val corner: Vector3?, val first: Vector3, val startedMillis: Long) {
        var moved = false
        var free = start
        var surface = false
        var snapContact: PlacementContact? = null
        var interruptedSnap: ShellPose? = null
        var sceneDrag: ScenePropDrag? = null
        var perspectiveFloor = false
        var floorGrip = start.relative(ShellPose(first)).position
        var cornerResize: ModelCornerResize? = null
        val contacts = linkedMapOf<Long, Contact>()
        var nativeDrag = false
        var pendingMovement = Vector3.ZERO
        var paired = false
        var previousSpan: PairSpan? = null
        val directBody = corner == null && kind == InteractionKind.DirectPinch
        var grip: ModelBodyGrip? = null
        var placementDrag: ModelSpatialDrag? = null
        var gripFrame = WidgetGripFrame.BODY
            private set
        var propTurn: Quat? = null
        var distanceScale = ModelDistanceScale(instance.distanceScale.referenceDistance,
            instance.distanceScale.baseScale, instance.distanceScale.profile)
        fun adoptManualSize(eye: Vector3?) {
            val actual = instance.pose
            distanceScale = ModelDistanceScale(eye?.let { length(actual.position - it) }, actual.scale, instance.distanceScale.profile)
        }
        fun beginPlacementDrag(point: Vector3, depthPivot: Vector3? = null, eye: Vector3? = null) {
            gripFrame = instance.gripFrame()
            floorGrip = free.relative(ShellPose(point)).position
            placementDrag = if (kind == InteractionKind.Pointer) null else gripFrame.beginDrag(free, point, depthPivot, distanceScale.profile)
            eye?.let { distanceScale.capture(length(instance.pose.position - it)) }
            if (instance.deskProp != null && eye != null) propTurn = propTurn(free, eye)
        }
        var trace: ModelDragTrace? = null
        var cursor: ModelGripCursor? = null
        var mouseDevice: Int? = null
        var reach: Float? = null
    }

    fun placeWidget(kind: DeskWidgetKind) =
        summon(PlacementModel.Widget(kind, UUID.randomUUID().toString()))

    fun placeProp(kind: DeskPropKind) = summon(PlacementModel.Prop(kind))

    fun placeImported(windowId: WindowId, model: PlacementModel.Imported) = placeBesideEnvironment(windowId, model, lesson = false)

    private fun summon(model: PlacementModel) {
        val head = if (scene.onboarding.active || !scene.entryObjectsReady) null else scene.placementPose()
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
                var position = eye + facing.rotateVector(Vector3(0f, -.08f, -propSummonDistance(size)))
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
        placeBesideEnvironment(windowId, PlacementModel.CUBOID, lesson = true)
    }

    private fun placeBesideEnvironment(windowId: WindowId, model: PlacementModel, lesson: Boolean) {
        val window = scene.windows[windowId] ?: return
        val orientation = window.root.convertRotationTo(Quat(), scene.owner)
        val rotation = EulerAngles(yaw = orientation.toEulerAngles().yaw).toQuat()
        val at = Vector3(window.presentedGeometry.widthM / 2f + .38f, .12f, .12f)
        val start = window.root.convertPositionTo(at, scene.owner)
        val right = rotation.rotateVector(Vector3(1f, 0f, 0f))
        place(model, lesson = lesson) { size ->
            var position = start
            while (instances.values.any { it.root.enabledInHierarchy && dot(it.pose.position - position, it.pose.position - position) < .64f * .64f }) {
                position += right * .72f
            }
            ShellPose(position, rotation, model.defaultScale(size))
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


    private fun activateInstance(instance: Instance,lesson:Boolean=false, restoredBinding: PropBinding? = null) {
        val key = instance.root.getUUID()
        instances[key] = instance
        try {
            instance.registerSpatialDraw()
            instance.registerProp()
            instance.deskProp?.let { kind ->
                val id = checkNotNull(instance.propId)
                props[id] = instance
                instance.root.components.set(AccessibilityComponent(label = scene.activity.getString(kind.titleRes)).apply {
                    isAccessibilityElement = true
                })
                instance.describeTools(false)
                scene.content?.setAccessibilityActions(instance.root, "prop.${kind.name.lowercase()}.$id") {
                    onClick(label = scene.activity.getString(R.string.model_placement_tools)) {
                        if (!instance.root.enabledInHierarchy || !scene.acceptsInput || onboardingSuspended) false
                        else { toggleToolbar(instance); true }
                    }
                }
            }
            instance.widgetId?.let { id ->
                widgets[id] = instance
                instance.publishActions(id)
                instance.describeTools(false)
                instance.wake()
            }
            if (restoredBinding != null) {
                instance.propKey?.let { scene.propSurfaces.loadBinding(it, restoredBinding) }
                instance.followProp()
            }
            instance.setTutorialHidden(!(lesson || !onboardingSuspended && !scene.onboarding.active && scene.entryObjectsReady))
        } catch (failure: Exception) {
            instances.remove(key)
            instance.close()
            throw failure
        }
        if (instance.receivesAperture) apertureOwners = null else passthroughOwners = null
    }

    private fun cancelEntryRestore() {
        restorePending = false
        entryRestoreJob?.cancel()
        entryRestoreJob = null
        restoreBatch?.takeIf { it.entry }?.let {
            it.discardPrepared()
            restoreBatch = null
        }
        state = state.copy(entryRestoring = false)
    }

    /** Launch each preparation on Main at a small fixed offset. The I/O and SDK
     * suspensions of one instance do not delay launching the next one. */
    private suspend fun prepareRestoration(batch: RestoreBatch, items: List<ModelWorldObject>) = coroutineScope {
        val ordered = restoreModelOrder(items, batch.bindings)
        batch.pendingProps.addAll(ordered.mapNotNull { it.propId })
        val earlierProps = mutableSetOf<String>()
        for ((index, saved) in ordered.withIndex()) {
            if (index > 0) delay(MODEL_RESTORE_STAGGER_MS)
            // A real support dependency affects presentation only, not the preparation schedule.
            val parent = saved.model.attachmentKey(saved.propId)?.let(batch.bindings::get)?.propId
                ?.takeIf { it in earlierProps }
            saved.propId?.let(earlierProps::add)
            launch(Dispatchers.Main) {
                try {
                    val instance = createInstance(saved.model, loadModel(saved.model, batch), saved.propId, saved.locked, saved.widgetYaw,
                        saved.restoredDistanceScale(), saved.menuExpanded) {
                        ShellPose(saved.position, saved.rotation, saved.scale)
                    }
                    batch.prepared.add(PreparedModel(instance, parent))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    saved.propId?.let(batch.pendingProps::remove)
                    if (batch.entry) widgetFailure(saved.model, failure) else throw failure
                }
            }
        }
    }

    private fun restoreWidgets() {
        restorePending = false
        entryRestoreJob = scope.launch {
            var batch: RestoreBatch? = null
            try {
                loadQueue.withLock {
                    val savedItems = widgetPlacements.read()
                    if (savedItems.isNotEmpty()) state = state.copy(entryRestoring = true)
                    val savedBindings = try { widgetPlacements.readBindings() }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { modelFailure(failure); emptyMap() }
                    val restoration = RestoreBatch(savedBindings, entry = true)
                    batch = restoration
                    restoreBatch = restoration
                    props.keys.forEach { restoreWindowBindings(restoration,it) }
                    val missing = savedItems.filterNot { saved ->
                        saved.model is PlacementModel.Widget && saved.model.widgetId in widgets || saved.propId in props
                    }
                    prepareRestoration(restoration, missing)
                    restoration.preparationDone = true
                    restoration.complete.await()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { modelFailure(failure) }
            finally {
                batch?.discardPrepared()
                if (restoreBatch === batch) {
                    restoreBatch = null
                    state = state.copy(entryRestoring = false)
                }
            }
        }
    }

    private fun restoreWindowBindings(batch: RestoreBatch, propId: String) {
        for ((key,binding) in batch.windows[propId].orEmpty()) {
            if (!scene.propSurfaces.bound(key) && scene.propSurfaces.loadBinding(key,binding)) {
                scene.windows.values.forEach { it.prop.restoreLoadedBinding(key) }
            }
        }
    }

    /** One shared actual-frame presentation schedule for entry and named world imports.
     * Never pile up missed intervals after a slow frame, or wait for an unrelated loading object. */
    private fun presentRestoration(timeNanos: Long) {
        val batch = restoreBatch ?: return
        if (!batch.admitted || !scene.entryObjectsReady || !scene.acceptsInput || !stageVisible) return
        if (timeNanos >= batch.nextPresentationNanos) {
            val ready = batch.prepared.firstOrNull { it.parentFirst !in batch.pendingProps }
            if (ready != null) {
                batch.prepared.remove(ready)
                val instance = ready.instance
                batch.nextPresentationNanos = timeNanos + MODEL_RESTORE_STAGGER_MS * 1_000_000L
                try {
                    activateInstance(instance, restoredBinding = instance.propKey?.let(batch.bindings::get))
                    instance.propId?.let { restoreWindowBindings(batch,it) }
                } catch (failure: Exception) {
                    if (batch.entry) widgetFailure(instance.model, failure)
                    else {
                        batch.admitted = false
                        batch.complete.completeExceptionally(failure)
                    }
                } finally { instance.propId?.let(batch.pendingProps::remove) }
            }
        }
        if (batch.admitted && batch.preparationDone && batch.prepared.isEmpty()) {
            pendingWidgetMenus.addAll(widgets.values.filter { it.menuExpanded })
            restoreBatch = null
            if (batch.entry) state = state.copy(entryRestoring = false)
            batch.complete.complete(Unit)
        }
    }

    private fun restoreWidgetMenus() {
        if (pendingWidgetMenus.isEmpty() || !scene.acceptsInput || !scene.entryObjectsReady || onboardingSuspended || !stageVisible) return
        val instance = pendingWidgetMenus.first()
        pendingWidgetMenus.remove(instance)
        instance.restoreMenu()
    }

    fun deskNoteBounds(widgetId: String): WidgetBounds? {
        val instance = widgets[widgetId]?.takeIf { it.root.enabledInHierarchy } ?: return null
        return instance.displayBounds()
    }

    private class BoundMenu(
        private val window: ModelWindow,
        private val side: Float,
        private val locate: (ShellPose) -> ShellPose,
        private val present: (ShellPose, Float) -> Unit,
    ) {
        private val entrance = ShellObjectEntrance(WIDGET_MENU_INITIAL_SCALE)
        private var started = false
        private var target: ShellPose? = null

        operator fun invoke(body: ShellPose) {
            val panel = locate(body)
            target = panel
            val fraction = if (started) entrance.scale else WIDGET_MENU_INITIAL_SCALE
            val alpha = (fraction - WIDGET_MENU_INITIAL_SCALE) / (1f - WIDGET_MENU_INITIAL_SCALE)
            // Scale about the inner edge, not the center: the final 20-degree panel hinge stays fixed.
            val offset = panel.rotation.rotateVector(Vector3(side * window.geometry.widthM * panel.scale * (fraction - 1f) * .5f, 0f, 0f))
            present(panel.copy(position = panel.position + offset, scale = panel.scale * fraction), alpha)
        }

        fun advance(now: Long, reduced: Boolean, body: ShellPose): Boolean {
            if (!started) {
                if (!window.currentContentPrepared) return true
                started = true
                entrance.show(reduced)
            } else if (!entrance.running) return false
            entrance.step(now, reduced)
            invoke(body)
            return entrance.running
        }

        fun includeVisible(bounds: ContactBounds, body: ShellPose): ContactBounds =
            if (window.root.enabledInHierarchy && window.plane.enabledInHierarchy && window.desktopAlpha > 0f && window.hostBodyVisible)
                target?.let { bounds.includePanel(body.relative(it), window.geometry) } ?: bounds
            else bounds
    }

    /** Follow the logical body, never the compressed visual or an animated page. */
    fun bindWidgetMenu(target: WidgetMenuTarget, window: ModelWindow): AutoCloseable {
        val instance = widgets.getValue(target.widgetId)
        if (instance.followEditor == null && instance.followLibrary == null) instance.menuFacing.reset()
        val lease = checkNotNull(scene.scheduler.acquire(window.poseTarget, ShellPoseDriver.ACCESSORY))
        val menu = BoundMenu(window, if (target.libraryFor != null) -1f else 1f, locate = { pose ->
            val geometry = window.geometry
            // Use the real body center and HMD position in the same Stage coordinate space.
            // A manual turn is removed only for the envelope, not for the observer's plane.
            val menuBody = if (instance.actualMenuContact() == DeskPropKind.BLACKBOARD &&
                grab?.let { it.instance === instance && it.surface } == true) pose else widgetMenuReference(pose, instance.widgetYaw)
            val viewer = scene.placementPose()?.let { scene.owner.convertPositionFrom(it.position, null) }
            val neutral = instance.menuFacing.resolve(menuBody, viewer)
            if (target.kind == DeskWidgetKind.AUDIO_VISUALIZER) {
                audioDiscMenuPose(menuBody, instance.center, geometry.widthM, geometry.heightM, neutral)
            } else {
                target.menuPose(menuBody, instance.half, geometry.widthM, geometry.heightM, neutral)
            }
        }, present = { panel, alpha ->
            scene.scheduler.presentDirect(lease, panel.position, panel.rotation, panel.scale, alpha)
        })
        try { menu(instance.presentedPose) } catch (failure: Throwable) { lease.close(); throw failure }
        if (target.libraryFor == null) instance.followEditor = menu else instance.followLibrary = menu
        instance.wake()
        return AutoCloseable {
            if (instance.followEditor === menu) instance.followEditor = null
            if (instance.followLibrary === menu) instance.followLibrary = null
            lease.close()
        }
    }

    fun syncWidgetMenu(id: WindowId) {
        val target = scene.host.registry.windows.value[id]?.widgetMenu ?: return
        widgets[target.widgetId]?.syncMenus()
    }

    fun tearDeskNote(widgetId: String, onComplete: () -> Unit): Boolean {
        val instance = widgets[widgetId]?.takeIf { it.root.enabledInHierarchy && !it.failed } ?: return false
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

    private fun createInstance(model: PlacementModel, loaded: Entity, savedPropId: String?, locked: Boolean = false, widgetYaw: Float = 0f,
        savedDistanceScale: ModelDistanceScale? = null, menuExpanded: Boolean = false,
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
            val apertureBody = (model as? PlacementModel.Prop)?.let { propAssets.getValue(it.kind).bindApertureBody(loaded) }
            return Instance(model, propId, root, visual, bounds.center, bounds.halfExtent, poseFor(bounds.size), rig, face, apertureBody, support, locked, widgetYaw, savedDistanceScale, menuExpanded)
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
            if (grab?.instance !== it && selectionVisual.isInitialized()) selectionVisual.value.detach(it)
            it.describeTools(false)
        }
        toolbarKey?.let { scene.setPanelVisibility(it, false) }
        toolbarKey = null
        selected = null
    }

    private fun select(instance: Instance) {
        // Imported models share the spatial-object toolbar.
        if (selected === instance) return
        clearSelection()
        instance.finishEntrance()
        selected = instance
        if (!instance.locked) selectionVisual.value.attach(instance)
        instance.describeTools(true)
        toolbarKey = ModelPlacementToolbarKey(instance.root.getUUID(), instance.locked, instance.widgetId)
        syncToolbar()
        touchToolbar()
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
    fun isLockedBody(entity: Entity) = instances[entity.getUUID()]?.locked == true
    private fun handle(id: Long) = if (selectionVisual.isInitialized()) selectionVisual.value.hit(id) else null
    fun drawingRoot(entity: Entity): Entity? = entity.getUUID().let { id -> instances[id]?.root ?: handle(id)?.instance?.root }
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
            pointer || hasRay || widgets.isEmpty() && props.isEmpty() -> entity?.getUUID()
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
        val outer = length(it.presentedPose.compose(ShellPose(it.interactionCenter)).position - origin) + length(it.interactionHalf) * it.presentedPose.scale * MODEL_SELECTION_PADDING
        val cornerReach = if (selectionVisual.isInitialized()) selectionVisual.value.reach(it) else 0f
        outer + cornerReach
    } ?: 0f

    private fun contact(info: SpatialPointerInfo): Contact? {
        val point = scene.resolvePointerHit(info).point ?: return null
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
            handCorner = scene.resolvePointerHit(it).entity?.getUUID()?.let(::handle)?.id
            handAimAt = System.nanoTime()
        }
        if (grab == null) {
            val down = infos.firstOrNull {
                it.isDownEvent() && it.pressed && isFrameGrabInput(it.kind) && scene.resolvePointerHit(it).entity?.let(::isDragTarget) == true
            } ?: return null
            val target = checkNotNull(scene.resolvePointerHit(down).entity)
            val id = target.getUUID()
            val cornerHit = handle(id)
            val corner = cornerHit?.sign
            val instance = cornerHit?.instance ?: instances.getValue(id)
            if ((instance.widgetId != null || instance.deskProp != null) && !scene.isPrimaryPlacementContact(down)) return null
            val first = contact(down) ?: return null
            scene.uiInput.selectInputSource(if (down.kind == InteractionKind.Pointer) WorkspaceInputSource.POINTER else WorkspaceInputSource.SPATIAL)
            val pointer = down.pointerId.value
            if (!scene.interactions.begin(ShellInputOwner.MODEL_PLACEMENT, null, pointer, widgetId = instance.widgetId)) return true
            instance.finishEntrance()
            if (instance === lessonInstance) select(instance)
            else if ((instance.widget != null || instance.deskProp != null) && selected !== instance) clearSelection()
            if (selected === instance) stopContinuousTurn()
            val interrupted = if (!instance.locked) instance.interruptSnap() else null
            grab = Grab(pointer, down.kind, instance, instance.pose, target, corner, first.hit, down.uptimeMillis)
                .also {
                    it.interruptedSnap = interrupted
                    it.contacts[pointer] = first
                    if ((instance.widget != null || instance.deskProp != null) && corner == null && !instance.locked) {
                        it.beginPlacementDrag(first.hit, scene.dragDepthPivot(down.kind), traceEye())
                        instance.widget?.let { widget -> traceEye()?.let { eye -> it.trace = ModelDragTrace.start(down.kind,widget.kind.name,
                            eye, first.hit, it.free, traceHand(down, first), it.gripFrame.centerOf(it.free)) } }
                        if (down.kind == InteractionKind.Pointer) bindPlacementMouse(it, scene.claimPlacementMouseDevice(down))
                    }
                }
            if (selected === instance) touchToolbar()
            val held = checkNotNull(grab)
            val source = scene.propSceneSurface
            if (!instance.locked) {
                if (instance.widget != null || instance.deskProp != null) selectionVisual.value.attach(instance)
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
                    if (held.cursor != null && scene.nativePlacementMousePress) continue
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
            if (held.instance.widget != null || held.instance.deskProp != null) held.beginPlacementDrag(point, eye = traceEye())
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
            val resized = instance.model.twoHandResize(pose, last.vector, sample.vector, instance.scaleRange) ?: return
            val center = instance.interactionCenter
            moveGrab(held, resized.copy(position = pose.compose(ShellPose(center)).position - resized.rotation.rotateVector(center * resized.scale)), perspectiveFloor = false)
            if (resized.scale != pose.scale) held.adoptManualSize(traceEye())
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
        val motion = held.placementDrag
        if (motion == null) moveBody(held, bodyGrip(held), point)
        else followPlacementPoint(held, motion, point)
    }

    private fun followPlacementPoint(held: Grab, motion: ModelSpatialDrag, point: Vector3) {
        val head = scene.placementPose() ?: return
        val eye = scene.owner.convertPositionFrom(head.position, null)
        held.distanceScale.capture(length(held.instance.pose.position-eye))
        motion.followPoint(point, eye, held.instance.pose.scale, frameSeconds, followWeight = 1f)
        displayPlacement(held, motion, eye, head)
    }

    private fun movePlacement(held: Grab, motion: ModelSpatialDrag, delta: Vector3, depth: ModelSpatialDepth.Sample? = null) {
        val head = scene.placementPose() ?: run {
            motion.observeHand(null, frameSeconds)
            return
        }
        val eye = scene.owner.convertPositionFrom(head.position, null)
        held.distanceScale.capture(length(held.instance.pose.position-eye))
        val grounded = held.perspectiveFloor && held.sceneDrag?.let { it.floorPatch != null && it.wallPatch == null } == true
        motion.move(delta, eye, held.instance.pose.scale, frameSeconds, depth,
            followWeight = if (grounded) 1f else .3f)
        displayPlacement(held, motion, eye, head, depth)
    }

    private fun displayPlacement(held: Grab, motion: ModelSpatialDrag, eye: Vector3, head: com.pico.spatial.tracking.hmd.HMDPose,
        depth: ModelSpatialDepth.Sample? = null) {
        val kind = held.instance.widget?.kind
        val prop = held.instance.deskProp != null
        val turn = if (prop) held.propTurn ?: propTurn(held.start, eye).also { held.propTurn = it } else kind?.designTurn
        val group = motion.alignedPose(held.free, held.instance.pose.scale, turn) {
            val facing = if (prop || kind == DeskWidgetKind.AUDIO_VISUALIZER) uprightFacing(it, eye, held.free.rotation)
                else scene.spatialFacing(it, eye, head, standardUp = true)
            facing?.let { widgetTurnedRotation(it, held.instance.widgetYaw) }
        }
        val pose = held.gripFrame.scaledBody(group, eye, held.distanceScale, held.instance.scaleRange)
        held.trace?.solve(eye, motion.inputPoint, motion.targetPoint, motion.position, depth)
        if (pose != held.free || !held.surface) moveGrab(held, pose, perspectiveFloor = held.kind == InteractionKind.RayBasedPinch)
    }

    private fun bindPlacementMouse(held: Grab, device: Int?, rebaseOptical: Boolean = false) {
        held.mouseDevice = device
        val group = held.gripFrame.groupPose(held.start)
        val head = scene.placementPose()
        val viewer = head?.let { scene.owner.convertPositionFrom(it.position, null) }
        val facing: ((Vector3) -> Quat?)? = if (head == null || viewer == null) null else { center ->
            val facing = if (held.instance.deskProp != null || held.instance.widget?.kind == DeskWidgetKind.AUDIO_VISUALIZER)
                uprightFacing(center, viewer, group.rotation) else scene.spatialFacing(center, viewer, head, standardUp = true)
            facing?.let { widgetTurnedRotation(it, held.instance.widgetYaw) }
        }
        held.cursor = ModelGripCursor(held.first, group.position, held.startedMillis, scene.mousePlane(), rebaseOptical, group, facing, held.instance.scaleRange, held.distanceScale, held.gripFrame.bodyOffset) { eye, point, pixels, wheel ->
            held.trace?.mouse(eye, point, pixels?.x, pixels?.y)
            if (wheel != 0f) held.trace?.wheel(wheel, true)
            if (wheel != 0f || held.moved || length(point - held.first) > .012f) {
                held.moved = true
            }
        }
    }

    class MouseAnchor(val target: Entity, val pointer: Long, val localPoint: Vector3)

    fun mouseAnchor(): MouseAnchor? {
        val held = grab ?: return null
        if (held.cursor == null) return null
        val displayed = checkNotNull(held.cursor).displayedPoint
        return MouseAnchor(held.instance.root, held.pointer, held.free.relative(ShellPose(displayed)).position)
    }

    fun resumeMouse(anchor: MouseAnchor, device: Int, time: Long): Boolean {
        val instance = instances[anchor.target.getUUID()] ?: return false
        // Resume only the captured live, unlocked widget; its own tools may remain open.
        if (grab != null || selected != null && selected !== instance || instance.locked || instance.root !== anchor.target || !instance.root.enabledInHierarchy) return false
        if (!scene.interactions.begin(ShellInputOwner.MODEL_PLACEMENT, null, anchor.pointer, widgetId = instance.widgetId)) return false
        instance.finishEntrance()
        val interrupted = instance.interruptSnap()
        val pose = instance.pose
        val point = pose.compose(ShellPose(anchor.localPoint)).position
        grab = Grab(anchor.pointer, InteractionKind.Pointer, instance, pose, instance.root, null, point, time).also {
            it.interruptedSnap = interrupted
            it.contacts[anchor.pointer] = Contact(point, null)
            it.moved = true // A continuation can never turn the final release into an edit click.
            it.beginPlacementDrag(point, eye = traceEye())
            instance.widget?.let { widget -> traceEye()?.let { eye -> it.trace = ModelDragTrace.start(it.kind, widget.kind.name,
                eye, point, pose, null, it.gripFrame.centerOf(pose)) } }
            if (instance.deskProp != null) scene.propSceneSurface?.let { source ->
                it.sceneDrag = ScenePropDrag(source, instance.deskProp, checkNotNull(instance.support), pose)
            }
            bindPlacementMouse(it, device, rebaseOptical = true)
        }
        selectionVisual.value.attach(instance)
        instance.press(true)
        if (selected === instance) touchToolbar()
        return true
    }

    fun clearProjectedMousePointer() { grab?.cursor?.clearProjectedPointer() }
    fun placementMouseDevice(device: Int) = grab?.mouseDevice == device
    private fun traceEye() = scene.placementPose()?.position?.let { scene.owner.convertPositionFrom(it,null) }
    fun placementMousePointer(pointer: Long) = grab?.let { it.pointer == pointer && it.cursor != null } == true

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

    private fun presentCursor(held: Grab, finish: Boolean = false) {
        val cursor = held.cursor ?: return
        cursor.flush()
        if (held.moved) {
            val grounded=held.sceneDrag?.let { it.floorPatch!=null && it.wallPatch==null } == true
            val group = cursor.advance(frameSeconds, finish || grounded)
            val pose = held.gripFrame.bodyFrom(group)
            traceEye()?.let { eye -> held.trace?.let { cursor.traceSample(it, eye, group.position) } }
            if (pose != held.free || !held.surface) moveGrab(held, pose, perspectiveFloor = true)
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

    private fun moveGrab(held: Grab, free: ShellPose, perspectiveFloor: Boolean = held.perspectiveFloor) {
        held.perspectiveFloor = perspectiveFloor
        beginSurface(held)
        held.free = free
        val bounds = held.instance.support
        val previous = held.instance.pose
        val onProp = if (bounds == null || !held.surface) free else
            scene.propSurfaces.preview(checkNotNull(held.instance.propKey),free,bounds,previous)
        val drag = held.sceneDrag
        val sight = if (drag != null && perspectiveFloor) {
            held.cursor?.floorSight(held.floorGrip) ?: traceEye()?.let { eye ->
                SceneFloorSight(eye,held.placementDrag?.targetPoint,held.floorGrip) { distance ->
                    held.distanceScale.factor(distance).coerceIn(held.instance.scaleRange)
                }
            }
        } else null
        val actual = drag?.project(previous,onProp,sight) ?: onProp
        val prop = scene.propSurfaces.previewContact.takeIf { bounds != null && held.surface }
        val floor = drag?.floorPatch != null
        val wall = drag?.wallPatch != null
        val contact = if (prop != null || floor || wall) PlacementContact(prop, floor, wall) else null
        val movingBody = held.corner == null && held.contacts.size < 2
        if (movingBody && contact != held.snapContact) held.instance.beginSnap(actual)
        else if (!movingBody) held.instance.clearSnap()
        held.snapContact = contact
        held.instance.pose = actual
        if (sight != null && drag?.floorPatch != null && drag.wallPatch == null) {
            // The contact is the committed display/drag baseline, not just a late transform.
            // No partial free-depth follow remains to run against the support on later frames.
            held.free=actual
            val group=held.gripFrame.groupPose(actual)
            held.cursor?.constrainTo(group)
            held.placementDrag?.constrainTo(group.position,actual.compose(ShellPose(held.floorGrip)).position,actual.scale)
        } else held.cursor?.releaseSurfaceConstraint()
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
        val motion = held.placementDrag ?: return false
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
            held.placementDrag?.observeHand(null, frameSeconds)
            return true
        }
        if (!held.nativeDrag && target == held.target) held.nativeDrag = true
        if (!held.nativeDrag && !held.paired) return false
        if (!held.paired) {
            var movement = scene.dragDisplacement(delta)
            val motion = held.placementDrag
            val depth = if (motion != null) scene.dragDepthSample(held.kind, scene.handPosition(rawHand)) else null
            if (motion != null || held.instance.widgetId != null) {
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
                motion != null -> movePlacement(held, motion, movement, depth)
                held.kind == InteractionKind.Pointer -> moveGrab(held, held.free.copy(position = held.free.position + movement), perspectiveFloor = true)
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
        val resize = held.cornerResize ?: ModelCornerResize(held.start, instance.interactionHalf, sign, held.first, eye, instance.scaleRange, instance.interactionCenter)
            .also { held.cornerResize = it }
        val previousScale = instance.pose.scale
        moveGrab(held, resize.move(movement, eye), perspectiveFloor = false)
        if (instance.pose.scale != previousScale) held.adoptManualSize(traceEye())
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
            if (held.cursor != null) presentCursor(held, finish = true)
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
            if (!held.surface) held.interruptedSnap?.let { instance.beginSnap(it); instance.pose = it }
            if (held.instance.pose.scale != held.start.scale) held.instance.updateBodyShape()
            if (held.surface) {
                instance.support?.let { support ->
                    drop = scene.propSurfaces.finish(checkNotNull(instance.propKey), instance.pose, support)
                    if (drop == PropDrop.BOUND && instance.widgetId != null && instance.actualMenuContact() == DeskPropKind.BLACKBOARD)
                        instance.widgetYaw = 0f
                    instance.followProp()
                }
                instance.distanceScale = held.distanceScale
                instance.persist()
                instance.commitPropMotion()
            }
        } else if (!instance.locked) {
            val restored = held.interruptedSnap ?: held.start
            if (held.snapContact != null || held.interruptedSnap != null) held.instance.beginSnap(restored)
            else held.instance.clearSnap()
            held.instance.pose = restored
            if (held.surface) { scene.propSurfaces.clearPreview(); instance.followProp() }
            selectionVisual.value.updateScale(held.instance)
        }
        val click = commit && releasedAt != null && !held.paired && !held.moved && held.target == instance.root &&
            releasedAt - held.startedMillis < ViewConfiguration.getLongPressTimeout()
        if (click && instance !== lessonInstance) toggleToolbar(instance)
        else if (selected === instance) touchToolbar()
        if (selected !== instance && selectionVisual.isInitialized()) selectionVisual.value.detach(instance)
        held.trace?.let { trace ->
            traceEye()?.let { instance.traceRoot(trace,it) }
            trace.mark(if(commit)"release" else "cancel", drop?.name, dropTarget)
        }
    }

    fun rotate(key: ModelPlacementToolbarKey, direction: Float) {
        val instance = selected?.takeIf { !it.locked && toolbarKey == key } ?: return
        stopContinuousTurn()
        instance.applyToolbarTurn(instance.pose.rotation, instance.widgetYaw, direction * MODEL_TURN_STEP_DEGREES)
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

    fun toggleWidgetMenu(key: ModelPlacementToolbarKey) {
        val instance = selected?.takeIf { !it.locked && toolbarKey == key } ?: return
        instance.toggleMenu()
        touchToolbar(key)
    }

    fun widgetLocked(widgetId: String) = widgets[widgetId]?.locked == true

    fun rememberWidgetMenu(widgetId: String, open: Boolean) {
        widgets[widgetId]?.rememberMenu(open)
    }

    fun collapseWidgetMenu(widgetId: String) {
        widgets[widgetId]?.takeUnless { it.locked }?.setMenuOpen(false)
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
        if (restorePending && scene.entryObjectsReady && scene.content != null && scene.acceptsInput &&
            state.worldOperation == null) restoreWidgets()
        restoreWidgetMenus()
        presentRestoration(timeNanos)
        if (!scene.onboarding.active && scene.entryObjectsReady && waitingForHead.isNotEmpty() && scene.placementPose() != null) {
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
        if (stageVisible) grab?.let { held ->
            val body = held.instance.support
            val propPreview = if (held.instance.widget != null && held.surface && body != null)
                scene.propSurfaces.contactPreview(held.instance.pose,body) else null
            val environment = held.sceneDrag
            when {
                propPreview != null -> sceneContactPreview.value.present(propPreview,timeNanos)
                environment != null && (environment.floorPatch != null || environment.wallPatch != null) ->
                    sceneContactPreview.value.present(environment,timeNanos)
                sceneContactPreview.isInitialized() -> sceneContactPreview.value.hide()
            }
        }
        grab?.let { held -> held.trace?.let { trace -> traceEye()?.let { held.instance.traceRoot(trace,it) } } }
        continuousTurn?.let { turn ->
            val start = turn.startNanos ?: timeNanos.also { turn.startNanos = it }
            val degrees = ((timeNanos - start) / 1_000_000_000.0 * 60.0 * turn.direction % 360.0).toFloat()
            turn.instance.applyToolbarTurn(turn.initialRotation, turn.initialWidgetYaw, degrees)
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
            instance.finishEntrance()
            instance.finishSnap()
            instance.motion?.pause()
        }
    }

    private fun syncToolbar() {
        val instance = selected ?: return
        val key = checkNotNull(toolbarKey)
        val head = scene.placementPose() ?: return
        val eye = scene.owner.convertPositionFrom(head.position, null)
        val pose = instance.presentedPose
        val localUp = pose.rotation.conjugate().rotateVector(Vector3(0f, 1f, 0f))
        val half = instance.interactionHalf
        val extent = (abs(localUp.x) * half.x + abs(localUp.y) * half.y + abs(localUp.z) * half.z) * pose.scale
        val anchor = toolbarAnchor.components.get<TransformComponent>()!!
        val top = pose.compose(ShellPose(instance.interactionCenter)).position + Vector3(0f, extent, 0f)
        val scale = instance.model.toolbarScale(instance.half * 2f, pose)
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
        private val apertureBody: TableApertureBody?, val support: MountBody?, var locked: Boolean, var widgetYaw: Float,
        savedDistanceScale: ModelDistanceScale?, initialMenuExpanded: Boolean,
    ) : AutoCloseable {
        var menuExpanded = initialMenuExpanded
            private set
        private val rootTransform = root.components.get<TransformComponent>()!!
        private val visualTransform = visual.components.get<TransformComponent>()!!
        private var bodyShape: PlacementHitShape? = null
        private val portalVisuals = linkedMapOf<Entity, PortalVisual>()
        private var stageMask: AutoCloseable? = null
        private var spatialDraw: AutoCloseable? = null
        fun registerSpatialDraw() {
            spatialDraw=scene.drawLayers.registerSpatial(root,visual,frontBlend=rig?.cover ?: apertureBody?.stageGlass) {
                ModelObjectBounds(presentedPose.copy(scale=presentedPose.scale*visibleScale),half)
            }
        }
        val scaleRange = model.scaleRange(half * 2f)
        val interactionBounds = if ((model as? PlacementModel.Widget)?.kind == DeskWidgetKind.AUDIO_VISUALIZER)
            AudioDiscShape.subjectBounds(center) else ContactBounds(half * -1f, half)
        val interactionCenter = (interactionBounds.min + interactionBounds.max) * .5f
        val interactionHalf = (interactionBounds.max - interactionBounds.min) * .5f
        val widget = model as? PlacementModel.Widget
        val widgetId = widget?.widgetId
        val deskProp = (model as? PlacementModel.Prop)?.kind
        val receivesAperture get() = widget != null || deskProp != null
        val motion = rig?.let { WidgetMotion() }
        private val spring = motion?.spring ?: if (widget != null || deskProp != null) ShellPressSpring() else null
        private var facePending = face != null
        private var sampledPhase = 0f
        private var sampledTear = false
        private val entrance = ShellObjectEntrance()
        private var visibleScale = 1f
        fun traceRoot(trace: ModelDragTrace, eye: Vector3) {
            trace.root(eye, ShellPose(rootTransform.position,rootTransform.quaternion,presentedPose.scale),visualTransform.scaleVector.x)
        }
        private var follower: AutoCloseable? = null
        // Existing notebook attachments in saved worlds use "book:<id>".
        val propKey = model.attachmentKey(propId)
        var failed = false
            private set
        val menuFacing = WidgetMenuFacing()
        fun actualMenuContact(): DeskPropKind? = propKey?.let {
            scene.propSurfaces.presentedKind(it, grab?.let { held -> held.instance === this && held.surface } == true)
        }
        fun applyToolbarTurn(initial: Quat, initialYaw: Float, degrees: Float) {
            if (widgetId != null) widgetYaw = (initialYaw + degrees) % 360f
            pose = pose.copy(rotation = turned(initial, degrees))
        }
        var followLibrary: BoundMenu? = null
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
            if (followEditor == null && followLibrary == null && interactionCenter == Vector3.ZERO) return WidgetGripFrame.BODY
            var bounds = interactionBounds
            bounds = followEditor?.includeVisible(bounds, pose) ?: bounds
            bounds = followLibrary?.includeVisible(bounds, pose) ?: bounds
            return WidgetGripFrame.from(bounds)
        }

        var distanceScale = savedDistanceScale ?: ModelDistanceScale(base = initialPose.scale, profile = model.distanceProfile)
        private val snapMotion = ShellSnapMotion()
        var presentedPose = initialPose
            private set
        var pose = initialPose
            set(value) {
                field = value
                presentPose(snapMotion.sample(value, previousFrame, reduced))
            }
        fun beginSnap(target: ShellPose) {
            snapMotion.begin(presentedPose, target, previousFrame)
            if (snapMotion.running) wake()
        }
        fun clearSnap() { snapMotion.clear() }
        fun finishSnap() { snapMotion.clear(); presentPose(pose) }
        fun interruptSnap(): ShellPose? {
            if (!snapMotion.running) return null
            val target = pose
            snapMotion.clear()
            pose = presentedPose
            return target
        }
        private fun presentPose(value: ShellPose) {
            val previous = presentedPose
            presentedPose = value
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
            followEditor?.invoke(presentedPose)
            followLibrary?.invoke(presentedPose)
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
            val held = grab?.takeIf { it.instance === this }
            val committed = held?.let { it.interruptedSnap ?: it.start } ?: pose
            return ModelWorldObject(model, committed.position, committed.rotation, committed.scale, propId, locked, widgetYaw,
                distanceScale.referenceDistance, distanceScale.baseScale, menuExpanded = menuExpanded)
        }
        fun persist() { if (widgetId != null || deskProp != null) widgetPlacements.put(record()) }

        fun describeTools(open: Boolean) {
            root.components.get<AccessibilityComponent>()?.value = when {
                locked -> scene.activity.getString(R.string.model_placement_locked_state)
                open -> scene.activity.getString(R.string.model_placement_tools)
                else -> ""
            }
        }

        fun rememberMenu(open: Boolean) {
            pendingWidgetMenus.remove(this)
            if (menuExpanded == open) return
            menuExpanded = open
            persist()
        }

        fun setMenuOpen(open: Boolean): Boolean {
            val item = widget ?: return false
            if (!root.enabledInHierarchy || !scene.acceptsInput || motion?.issuing == true) return false
            if (!scene.setWidgetMenuOpen(item.widgetId, item.kind, open)) return false
            rememberMenu(open)
            return true
        }

        fun toggleMenu(): Boolean = widgetId?.let { setMenuOpen(!scene.widgetMenuOpen(it)) } ?: false

        /** Restore the saved intent even for locked objects, after their parent bindings exist. */
        fun restoreMenu() {
            if (menuExpanded) setMenuOpen(true)
        }

        fun publishActions(id: String) {
            val kind = checkNotNull(widget).kind
            val label = scene.activity.getString(if (kind == DeskWidgetKind.NOTEBOOK) R.string.widget_book_label else kind.menuTitle)
            val role = if (kind == DeskWidgetKind.NOTEBOOK) "desk_note" else kind.name.lowercase()
            root.components.set(AccessibilityComponent(label = label).apply {
                isAccessibilityElement = true
            })
            scene.content?.setAccessibilityActions(root, "widget.$role.$id") {
                onClick(label = scene.activity.getString(R.string.model_placement_tools)) {
                    if (!root.enabledInHierarchy || !scene.acceptsInput || onboardingSuspended) false
                    else { toggleToolbar(this@Instance); true }
                }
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
        fun finishEntrance() {
            if (!entrance.running) return
            entrance.finish()
            syncVisualMotionScale()
        }
        private fun syncVisualMotionScale() {
            val scale = entrance.scale * (spring?.scale ?: 1f)
            if (visibleScale != scale) {
                visibleScale = scale
                updateVisualScale()
            }
        }
        fun tickMotion(now: Long, reduced: Boolean): Boolean {
            if (snapMotion.running) {
                presentPose(snapMotion.sample(pose, now, reduced))
                if (!snapMotion.running && grab?.instance !== this) commitPropMotion()
            }
            val state = motion
            val completed = state?.step(now, reduced)
            if (state == null) spring?.step(now, reduced)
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
                entrance.step(now, reduced)
                syncVisualMotionScale()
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
            val editorMoving = followEditor?.advance(now, reduced, presentedPose) == true
            val libraryMoving = followLibrary?.advance(now, reduced, presentedPose) == true
            return state?.awake == true || spring?.moving == true || facePending || snapMotion.running || entrance.running ||
                editorMoving || libraryMoving
        }

        private fun updateVisualScale() {
            val size = presentedPose.scale * visibleScale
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
            if (hidden) finishEntrance() else {
                entrance.show(reduced)
                syncVisualMotionScale()
                if (entrance.running) wake()
            }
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
                    "portal_copies" to portalVisuals.size.toString(),
                    "table_body_split" to (apertureBody != null && stageMask != null).toString()))
        }

        fun presentInPassthrough(owners: List<Entity>) {
            // A static replica borrows the Stage's visible slots. Drop those borrowers before releasing the graph.
            for (owner in portalVisuals.keys.filterNot { it in owners }) {
                portalVisuals.remove(owner)?.close()
            }
            if (receivesAperture) {
                if (owners.isEmpty()) {
                    stageMask?.close()
                    stageMask = null
                    apertureBody?.present(false)
                } else if (stageMask == null) {
                    apertureBody?.present(true)
                    try { stageMask = apertureMaterials.bind(visual, apertureBody?.source) }
                    catch (failure: Exception) { apertureBody?.present(false); throw failure }
                }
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
                    position = presentedPose.position
                    quaternion = presentedPose.rotation
                }
                copy.components.get<TransformComponent>()!!.apply {
                    position = visualTransform.position
                    scaleVector = visualTransform.scaleVector
                }
                replica.enabled = root.selfEnabled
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
            if (source != apertureBody?.source) source.components.get<ModelComponent>()?.let { model ->
                val slots = model.materials
                target.components.set(ModelComponent(model.mesh, Array(slots.size) { slots[it] }).apply {
                    isVisible = model.isVisible
                })
            }
            for (child in source.getChildren()) {
                // Blend the glass once on the Stage, over the composed Portal background.
                if (child != apertureBody?.stageGlass) copyVisualTree(child, target)
            }
            target.enabled = source.selfEnabled
            return target
        }


        fun updateBodyShape() {
            val previous = bodyShape
            val next = PlacementHitShape.create(deskProp,widget?.kind,center,half,pose.scale)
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
            pendingWidgetMenus.remove(this)
            movingModels.remove(this)
            try {
                if (selectionVisual.isInitialized()) selectionVisual.value.detach(this)
                stopFollowingProp()
                if (registeredProp) scene.propSurfaces.delete(checkNotNull(propId), persist = false)
                if (propId != null && props.remove(propId, this)) scene.content?.clearAccessibilityActions(root)
                val closingWidget = widgetId?.takeIf { widgets.remove(it, this) }
                // Face.close may destroy its own render entities (the audio disc does).
                // Remove the Stage's draw registrations and Portal borrowers while those
                // entities and their materials still exist.
                spatialDraw?.close()
                spatialDraw = null
                presentInPassthrough(emptyList())
                try { face?.close() } finally { rig?.close() }
                closingWidget?.let { id ->
                    scene.content?.clearAccessibilityActions(root)
                    closeMenu(id)
                }
            } finally {
                root.destroy()
                // Same frame retirement as replacing a live collision shape.
                bodyShape?.let { retiredShapes.addLast(scene.presentationFrame + 2 to it) }
                bodyShape = null
            }
        }
    }

    private class Corner(val instance: Instance, val entity: Entity, val visual: Entity, val sign: Vector3,
        val mesh: MeshResource) {
        val id = entity.getUUID()
        val transform = entity.components.get<TransformComponent>()!!
    }

    private class CornerSet(val corners: List<Corner>, val frame: Entity?, val frameMesh: MeshResource?,
        val styleBase: Float, val draws: List<AutoCloseable>) {
        var scale = Float.NaN
    }

    /** One selection box, one style scale and one stroke, including all dashes and corner arms. */
    private inner class SelectionVisual : AutoCloseable {
        private val arm = ShellWindowControlAppearance.cornerRadius + ShellWindowControlAppearance.cornerLeg
        private val stroke = 2f * ShellWindowControlAppearance.cornerHalfStroke
        private val hitRadius = .035f
        private val hitShape = ShapeResource.createSphere(hitRadius).also { it.toGlobal() }
        private val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            val color = ModelControlDimensions.CORNER_COLOR
            setBaseColor(Color4(Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f, 1f))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(false)
            toGlobal()
        }
        private val signs = buildList {
            for (x in listOf(-1f, 1f)) for (y in listOf(-1f, 1f)) for (z in listOf(-1f, 1f)) add(Vector3(x,y,z))
        }
        private val sets = mutableMapOf<Instance, CornerSet>()
        private val hits = mutableMapOf<Long, Corner>()
        private var highlighted: Corner? = null

        private fun appendBox(positions: MutableList<Vector3>, indices: MutableList<Int>, low: Vector3, high: Vector3) {
            val base = positions.size
            for (z in listOf(low.z, high.z)) for (y in listOf(low.y, high.y)) for (x in listOf(low.x, high.x))
                positions.add(Vector3(x, y, z))
            indices.addAll(listOf(0,2,3,0,3,1,4,5,7,4,7,6,0,1,5,0,5,4,
                2,6,7,2,7,3,0,4,6,0,6,2,1,3,7,1,7,5).map { base + it })
        }

        // Units are the shared visual style's metres; short axes limit arm length, never the hit radius or stroke.
        private fun cornerMesh(sign: Vector3, arms: FloatArray): MeshResource {
            val positions = mutableListOf<Vector3>()
            val indices = mutableListOf<Int>()
            val halfStroke = stroke / 2f
            fun box(low: Vector3, high: Vector3) = appendBox(positions, indices, low, high)
            box(Vector3(-halfStroke), Vector3(halfStroke))
            val direction = listOf(sign.x, sign.y, sign.z)
            for (axis in 0..2) {
                val low = FloatArray(3) { -halfStroke }
                val high = FloatArray(3) { halfStroke }
                if (direction[axis] > 0f) { low[axis] = -arms[axis]; high[axis] = -halfStroke }
                else { low[axis] = halfStroke; high[axis] = arms[axis] }
                box(Vector3(low[0], low[1], low[2]), Vector3(high[0], high[1], high[2]))
            }
            return MeshResource.createWithMeshModel(MeshModel(positions, indices), name = "model-selection-corner").also { it.toGlobal() }
        }

        private fun frameMesh(edge: FloatArray, arms: FloatArray, styleBase: Float): MeshResource {
            val positions = mutableListOf<Vector3>()
            val indices = mutableListOf<Int>()
            val line = stroke * styleBase * .5f
            for (axis in 0..2) for (a in listOf(-1f, 1f)) for (b in listOf(-1f, 1f)) {
                val inset = arms[axis] * styleBase
                val length = 2f * (edge[axis] - inset)
                if (length <= 0f) continue
                val count = (length / (.045f * styleBase)).toInt().coerceIn(1, 32)
                val step = length / count
                val first = (axis + 1) % 3; val second = (axis + 2) % 3
                for (dash in 0 until count) {
                    val low = FloatArray(3); val high = FloatArray(3)
                    low[first] = a * edge[first] - line; high[first] = a * edge[first] + line
                    low[second] = b * edge[second] - line; high[second] = b * edge[second] + line
                    low[axis] = -edge[axis] + inset + step * (dash + .20f)
                    high[axis] = -edge[axis] + inset + step * (dash + .80f)
                    appendBox(positions, indices, Vector3(low[0], low[1], low[2]), Vector3(high[0], high[1], high[2]))
                }
            }
            return MeshResource.createWithMeshModel(MeshModel(positions, indices), name = "model-selection-frame").also { it.toGlobal() }
        }

        fun hit(id: Long) = hits[id]
        fun reach(instance: Instance) = sets[instance]?.let { it.styleBase * instance.presentedPose.scale * hitRadius } ?: 0f

        fun highlight(id: Long?) {
            val next = id?.let(hits::get)
            if (next === highlighted) return
            fun show(corner: Corner, active: Boolean) {
                corner.visual.components.get<OpacityControllerComponent>()!!.opacity =
                    if (active) 1f else if (corner.instance.widgetId != null || corner.instance.deskProp != null) .85f
                    else ShellFrameLayout.CLICKED_CORNER_ALPHA
            }
            highlighted?.let { show(it, false) }
            next?.let { show(it, true) }
            highlighted = next
        }

        fun attach(instance: Instance) {
            if (instance in sets) return
            val widget = instance.widgetId != null || instance.deskProp != null
            val pose = instance.presentedPose
            val eye = scene.placementPose()?.let { scene.owner.convertPositionFrom(it.position, null) }
            val styleBase = (eye?.let { ModelDistanceScale.normalizedFactor(length(pose.position-it), ModelWindowPlacement.DISTANCE_M) } ?: 1f) / pose.scale
            val half = instance.interactionHalf
            val edge = floatArrayOf(half.x, half.y, half.z).also { for (i in it.indices) it[i] *= MODEL_SELECTION_PADDING }
            val arms = FloatArray(3) { minOf(arm, edge[it] * .65f / styleBase).coerceAtLeast(stroke * .5f) }
            val corners = signs.map { sign ->
                val mesh = cornerMesh(sign, arms)
                val entity = Entity().also(instance.root::addChild)
                val visual = Entity().also(entity::addChild)
                visual.components.set(ModelComponent(mesh, material))
                visual.components.set(OpacityControllerComponent(if (widget) .85f else ShellFrameLayout.CLICKED_CORNER_ALPHA))
                entity.components.set(InteractableComponent())
                entity.components.set(CollisionComponent(collisionShape = listOf(hitShape), physicsMaterial = physics.value))
                Corner(instance, entity, visual, sign, mesh)
            }
            for (corner in corners) hits[corner.id] = corner
            val frameMesh = if (widget) frameMesh(edge, arms, styleBase) else null
            val frame = frameMesh?.let { mesh -> Entity().also { entity ->
                instance.root.addChild(entity)
                entity.components.set(ModelComponent(mesh, material))
                entity.components.set(OpacityControllerComponent(.85f))
            } }
            val draws = (corners.map { it.visual } + listOfNotNull(frame)).map { scene.drawLayers.registerSpatial(instance.root,it) }
            sets[instance] = CornerSet(corners, frame, frameMesh, styleBase, draws)
            updateScale(instance)
        }

        fun updateScales() { for (instance in sets.keys) if (instance.root.enabledInHierarchy) updateScale(instance) }

        fun updateScale(instance: Instance) {
            val set = sets[instance] ?: return
            val scale = instance.presentedPose.scale
            if (set.scale == scale) return
            set.scale = scale
            set.frame?.components?.get<TransformComponent>()?.apply {
                scaleVector = Vector3(scale)
                position = instance.interactionCenter * scale
            }
            val half = instance.interactionHalf
            val factor = scale * MODEL_SELECTION_PADDING
            for (corner in set.corners) {
                val sign = corner.sign
                corner.transform.position = instance.interactionCenter * scale +
                    Vector3(sign.x * half.x * factor, sign.y * half.y * factor, sign.z * half.z * factor)
                val visualScale = scale * set.styleBase
                // Compact speaker corners must not consume the central grab volume at the new minimum size.
                val collisionScale = if (instance.widget?.kind == DeskWidgetKind.AUDIO_VISUALIZER)
                    minOf(visualScale, minOf(half.x, half.y, half.z) * factor * .8f / hitRadius) else visualScale
                corner.transform.scaleVector = Vector3(collisionScale)
                corner.visual.components.get<TransformComponent>()!!.scaleVector = Vector3(visualScale / collisionScale)
            }
        }

        fun detach(instance: Instance) {
            val set = sets.remove(instance) ?: return
            if (highlighted?.instance === instance) highlight(null)
            set.draws.forEach { it.close() }
            for (corner in set.corners) {
                hits.remove(corner.id)
                corner.entity.destroy()
                corner.mesh.close()
            }
            set.frame?.destroy()
            set.frameMesh?.close()
        }

        override fun close() {
            sets.keys.toList().forEach(::detach)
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
        cancelEntryRestore()
        restoreBatch?.discardPrepared()
        restoreBatch = null
        clearInstances()
        if (sceneContactPreview.isInitialized()) sceneContactPreview.value.close()
        if (toolbar.isInitialized()) toolbar.value.destroy()
        apertureMaterials.close()
        apertureMaps.close()
        if (selectionVisual.isInitialized()) selectionVisual.value.close()
        releasePlacementAssets()
        releaseRetiredShapes(Long.MAX_VALUE)
        if (physics.isInitialized()) physics.value.close()
        selected = null
    }
}
