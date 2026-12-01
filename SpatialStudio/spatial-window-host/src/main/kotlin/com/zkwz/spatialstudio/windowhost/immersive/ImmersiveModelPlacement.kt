package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.io.File
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sqrt

data class ModelPlacementState(
    val loading: Boolean = false,
    val worlds: List<SavedModelWorld> = emptyList(),
    val importedModels: List<PlacementModel.Imported> = emptyList(),
    val worldDeleteMode: Boolean = false,
    val worldOperation: ModelWorldOperation? = ModelWorldOperation.READING,
    val worldResult: ModelWorldResult? = null,
)

internal data class ModelPlacementToolbarKey(val modelId: Long)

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
    private val movingWidgets = mutableListOf<Instance>()
    private val lidHover = WidgetHoverDwell<Instance> { instance, open ->
        instance.motion?.hovered = open
        instance.wake()
    }
    private var spatialAim: Long? = null
    private var spatialLidAim: Long? = null
    private var aimReceived = 0L
    private var deskAssets: WidgetDeskNoteAssets? = null
    private var restorePending = true
    private val waitingForHead = mutableListOf<Pair<WindowId?, PlacementModel.DeskNote>>()
    val animating get() = movingWidgets.isNotEmpty()
    private val reduced get() = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    private var passthroughOwners: List<Entity> = emptyList()
    private var passthroughSyncPending = false
    private val physics = lazy { PhysicsMaterialResource().also { it.toGlobal() } }
    private val selectionVisual = lazy(::SelectionVisual)
    private val toolbar = lazy { Entity().also(scene.owner::addChild) }
    val toolbarAnchor get() = toolbar.value
    var toolbarKey by mutableStateOf<ModelPlacementToolbarKey?>(null)
        private set
    private val retiredShapes = ArrayDeque<Pair<Long, ShapeResource>>()
    private var pending = 0
    private var selected: Instance? = null
    private var onboardingSuspended=false
    private var suspendedSelection:Instance?=null
    fun setOnboardingSuspended(value:Boolean) {
        if(onboardingSuspended==value)return
        onboardingSuspended=value
        if(value) {
            pauseMotion()
            suspendedSelection=selected
            selected?.takeIf {it.widgetId==null}?.let {selectionVisual.value.detach(it)}
            toolbarKey?.let {scene.setPanelVisibility(it,false)}
            toolbarKey=null;selected=null
        }
        instances.values.filter {it!==lessonInstance}.forEach {it.setTutorialHidden(value)}
        if(!value) {
            suspendedSelection?.takeIf {instances[it.root.getUUID()]===it}?.let(::select)
            suspendedSelection=null
        }
        scene.sceneColorChanged()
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
    fun placeLesson(windowId:WindowId,model:PlacementModel) {
        if(lessonInstance==null && lessonJob?.isActive!=true)place(windowId,model,lesson=true)
    }
    fun clearLesson() {
        lessonJob?.cancel();lessonJob=null
        val instance=lessonInstance
        lessonInstance=null;lessonTurned=false;lessonDeletedPose=null
        if(instance!=null) {
            if(selected===instance) {
                stopContinuousTurn();finish(commit=false)
                toolbarKey?.let {scene.setPanelVisibility(it,false)}
                toolbarKey=null;selected=null
            }
            instances.remove(instance.root.getUUID())
            instance.close()
            scene.sceneColorChanged()
        }
    }
    private var grab: Grab? = null
    private var continuousTurn: ContinuousTurn? = null
    val hasGrab get() = grab != null
    var state by mutableStateOf(ModelPlacementState())
        private set

    init {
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
        StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "model_world",
            result = "error", fields = mapOf("reason" to failure.javaClass.simpleName))
    }

    fun saveWorld(name: String) {
        state = state.copy(worldOperation = ModelWorldOperation.SAVING, worldResult = null)
        scope.launch {
            try {
                loadQueue.withLock {
                    // A temporarily unreadable model is still a placed item; taking a snapshot must not erase it.
                    val savedWidgets = widgetPlacements.read()
                    val objects = instances.values.mapTo(ArrayList(instances.size)) { it.record() }
                    savedWidgets.filterTo(objects) { (it.model as PlacementModel.DeskNote).widgetId !in widgets }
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
                            prepared += createInstance(saved.model, loadModel(saved.model), saved.propId) {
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
                                widgets.values.forEach(Instance::followProp)
                                scene.windows.values.forEach { it.prop.restore() }
                                widgetPlacements.replace(prepared.map(Instance::record))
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
        toolbarKey?.let { scene.setPanelVisibility(it, false) }
        toolbarKey = null
        selected = null
        instances.values.forEach(Instance::close)
        instances.clear()
        scene.sceneColorChanged()
    }

    private suspend fun loadModel(model: PlacementModel): Entity = when (model) {
        PlacementModel.CUBOID -> scene.activity.assets.open("models/right_cuboid.glb").use { Entity.loadSuspend(it, ModelFormat.GLTF) }
        is PlacementModel.DeskNote -> (deskAssets ?: WidgetDeskNoteAssets.load().also { deskAssets = it }).create()
        is PlacementModel.Imported -> library.file(model).inputStream().use { Entity.loadSuspend(it, model.format.sdkFormat) }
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

    private fun deskFailure(failure: Exception) = modelFailure(failure, R.string.widget_book_unavailable)
    private class ContinuousTurn(val instance: Instance, val initialRotation: Quat, val direction: Float, val surface: Boolean) {
        var startNanos: Long? = null
    }
    private data class Contact(val hit: Vector3, val hand: Vector3?)
    private data class PairSpan(val vector: Vector3, val fromHands: Boolean)
    private class Grab(val pointer: Long, val kind: InteractionKind, val instance: Instance, val start: ShellPose,
        val target: Entity, val corner: Vector3?, val first: Vector3, val startedMillis: Long) {
        var moved = false
        var free = start
        var surface = false
        var cornerDisplacement = Vector3.ZERO
        val contacts = linkedMapOf<Long, Contact>()
        var nativeDrag = false
        var paired = false
        var previousSpan: PairSpan? = null
        val directBody = corner == null && kind == InteractionKind.DirectPinch
        var grip: ModelBodyGrip? = null
        var reach: Float? = null
    }

    fun placeDeskNote(source: WindowId?) = placeBook(source, PlacementModel.DeskNote(UUID.randomUUID().toString()))

    private fun placeBook(source: WindowId?, model: PlacementModel.DeskNote) {
        val seed = if(scene.onboarding.active) null else bookSeed(source)
        if (seed != null) place(model, poseFor=seed) else waitingForHead.add(source to model)
    }

    private fun bookSeed(source: WindowId?): ((Vector3) -> ShellPose)? {
        val head = scene.placementPose() ?: return null
        val eye = scene.owner.convertPositionFrom(head.position, null)
        val yaw = scene.owner.convertRotationFrom(head.rotation, null).toEulerAngles().yaw
        val heading = EulerAngles(yaw = yaw).toQuat()
        return { size ->
            val editor = WindowContainerSpecs.NOTE_EDITOR
            val editorRadius = kotlin.math.hypot(editor.widthDp.toFloat(), editor.heightDp.toFloat()) / (2f * scene.defaultPixelsPerMeter())
            val bookRadius = length(size) * .5f
            val view = NoteView(eye, heading.rotateVector(Vector3(0f, 0f, -1f)))
            val windows = scene.noteObstacles(view, source)
            var left = 0f
            var position: Vector3
            do {
                position = view.newBookCenter(bookRadius, editorRadius, windows, left)
                // Leave the next book its own editor lane rather than stepping back towards the launcher.
                left = view.lateral(position) - (2f * (bookRadius + editorRadius) + 2f * NOTE_GAP_M)
            } while (instances.values.any { it.root.enabled && length(it.pose.position - position) <
                    bookRadius + length(it.half) * it.pose.scale + NOTE_GAP_M })
            ShellPose(position, turned(view.uprightFacing(position), BOOK_RIGHT_TURN, false))
        }
    }

    fun place(windowId: WindowId, model: PlacementModel,lesson:Boolean=false) {
        val window = scene.windows[windowId] ?: return
        if (model is PlacementModel.DeskNote) { placeBook(windowId, model); return }
        val orientation = window.root.convertRotationTo(Quat(), scene.owner)
        val rotation = EulerAngles(yaw = orientation.toEulerAngles().yaw).toQuat()
        val at = Vector3(window.presentedGeometry.widthM / 2f + .38f, .12f, .12f)
        val start = window.root.convertPositionTo(at, scene.owner)
        val right = rotation.rotateVector(Vector3(1f, 0f, 0f))
        place(model,lesson=lesson) { size ->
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
                    val instance = createInstance(model, loadModel(model), null, poseFor)
                    activateInstance(instance,lesson=lesson)
                    if(lesson)lessonInstance=instance else instance.persist()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (model is PlacementModel.DeskNote) deskFailure(failure) else modelFailure(failure)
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
            instance.widgetId?.let { id ->
                widgets[id] = instance
                selectionVisual.value.attach(instance)
                instance.publishActions(id)
            }
        } catch (failure: Exception) {
            instances.remove(key)
            instance.close()
            throw failure
        }
        scene.sceneColorChanged()
        passthroughSyncPending = true
    }

    private fun restoreWidgets() {
        restorePending = false
        scope.launch {
            try {
                loadQueue.withLock {
                    for (saved in widgetPlacements.read()) {
                        val id = (saved.model as PlacementModel.DeskNote).widgetId
                        if (id in widgets) continue
                        try {
                            activateInstance(createInstance(saved.model, loadModel(saved.model), saved.propId) {
                                ShellPose(saved.position, saved.rotation, saved.scale)
                            })
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { deskFailure(failure) }
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { deskFailure(failure) }
        }
    }

    fun deskNoteBounds(widgetId: String): WidgetBounds? {
        val instance = widgets[widgetId]?.takeIf { it.root.enabled } ?: return null
        return instance.displayBounds()
    }

    /** A writing surface follows committed and in-flight book poses, never the animated visual child. */
    fun bindNoteEditor(book: String, window: ModelWindow): AutoCloseable {
        val instance = widgets.getValue(book)
        val lease = checkNotNull(scene.scheduler.acquire(window.poseTarget, ShellPoseDriver.ACCESSORY))
        val follow = { pose: ShellPose ->
            val panel = noteEditorPose(pose, instance.half, window.geometry.widthM * .5f)
            scene.scheduler.presentDirect(lease, panel.position, panel.rotation, panel.scale)
            Unit
        }
        instance.followEditor = follow
        follow(instance.pose)
        return AutoCloseable {
            if (instance.followEditor === follow) instance.followEditor = null
            lease.close()
        }
    }

    fun setDeskNoteEditing(widgetId: String, editing: Boolean) {
        widgets[widgetId]?.let { instance ->
            instance.motion?.editing = editing
            instance.wake()
        }
    }

    fun tearDeskNote(widgetId: String, onComplete: () -> Unit): Boolean {
        val instance = widgets[widgetId]?.takeIf { it.root.enabled && !it.failed } ?: return false
        if (instance.motion?.issue(onComplete) != true) return false
        instance.wake()
        return true
    }

    fun syncPassthroughVisuals(owners: List<Entity>) {
        if (passthroughOwners == owners && !passthroughSyncPending) return
        passthroughOwners = owners
        passthroughSyncPending = false
        instances.values.forEach {
            try { it.presentInPassthrough(owners) }
            catch (failure: Exception) { if (it.widgetId == null) throw failure else deskFailure(failure) }
        }
    }

    private fun createInstance(model: PlacementModel, loaded: Entity, savedPropId: String?, poseFor: (Vector3) -> ShellPose): Instance {
        val root = Entity()
        val visual = Entity()
        scene.owner.addChild(root)
        root.enabled = false
        root.addChild(visual)
        visual.addChild(loaded)
        var rig: WidgetDeskNoteRig? = null
        try {
            if (model is PlacementModel.DeskNote) {
                // Authored front is -Z. Keep its native metres; logical support convention is front +Z.
                loaded.components.get<TransformComponent>()!!.quaternion = EulerAngles(yaw = 180f).toQuat()
                rig = WidgetDeskNoteRig.bind(loaded, checkNotNull(deskAssets), scene.noteGlass, pickCover = true)
            }
            val bounds = visual.getVisualBounds(visual)
            val support = rig?.back?.getVisualBounds(visual)?.let {
                val offset = it.center - bounds.center
                ContactBounds(offset - it.halfExtent, offset + it.halfExtent)
            }
            val propId = if (model == PlacementModel.CUBOID) savedPropId ?: UUID.randomUUID().toString() else null
            return Instance(model, propId, root, visual, bounds.center, bounds.halfExtent, poseFor(bounds.size), rig, support)
        } catch (failure: Exception) {
            rig?.close()
            root.destroy()
            throw failure
        }
    }

    private fun select(instance: Instance) {
        stopContinuousTurn()
        if (selected === instance) return
        selected?.takeIf { it.widgetId == null }?.let(selectionVisual.value::detach)
        toolbarKey?.let { scene.setPanelVisibility(it, false) }
        selected = instance
        selectionVisual.value.attach(instance)
        syncToolbar()
        toolbarKey = ModelPlacementToolbarKey(instance.root.getUUID())
    }

    fun isBody(entity: Entity) = instances.containsKey(entity.getUUID())
    private fun handle(id: Long) = if (selectionVisual.isInitialized()) selectionVisual.value.hit(id) else null
    fun isDragTarget(entity: Entity) = entity.getUUID().let { id ->
        val instance=instances[id] ?: handle(id)?.instance
        instance!=null && (!scene.onboarding.active || scene.onboarding.environmentObjectInput && instance===lessonInstance)
    }

    fun clearAim() {
        spatialAim = null; spatialLidAim = null; aimReceived = 0L
        lidHover.clear()
        highlight(null)
    }

    fun hover(entity: Entity?, origin: Vector3?, point: Vector3?, distance: Float, pointer: Boolean, time: Long, eyeSample: Long, headSample: Long) {
        if (widgets.isEmpty()) { highlight(entity?.getUUID()); return }
        val stamp: Long
        val native: Long?
        val lid: Long?
        if (origin != null && point != null) {
            stamp = if (pointer) time else eyeSample
            native = entity?.getUUID()
            lid = lidOnRay(origin, point, distance, native)
        } else if (!pointer && aimReceived != 0L && time - aimReceived <= ShellGazeDwell.STALE_NS) {
            stamp = aimReceived
            native = spatialAim
            lid = spatialLidAim
        } else {
            stamp = headSample
            val head = scene.placementPose()
            if (head == null || time - headSample > ShellGazeDwell.STALE_NS) { native = null; lid = null }
            else {
                val eye = scene.owner.convertPositionFrom(head.position, null)
                val direction = scene.owner.convertRotationFrom(head.rotation, null).rotateVector(Vector3(0f, 0f, -1f))
                val aim = eye + direction
                val hit = scene.hitOnRay(eye, aim)
                native = hit?.entity?.let(scene.hitPlanes::canonical)?.getUUID()
                lid = lidOnRay(eye, aim, hit?.distance ?: Float.POSITIVE_INFINITY, native)
            }
        }
        highlight(native)
        // The moving glass can sustain only the visual dwell; all actual input keeps its native target.
        lidHover.sample(lid?.let(instances::get)?.takeIf { it.motion != null && it.root.enabled }, stamp, time)
    }

    private fun lidOnRay(origin: Vector3, point: Vector3, nativeDistance: Float, native: Long?): Long? {
        var closest = native
        val span = length(point - origin)
        if (span <= 0f) return native
        var limit = nativeDistance / span
        for (book in widgets.values) {
            if (widgets.size == 1 && book.root.getUUID() == native) return native
            val hit = book.coverHit(origin, point, limit)
            if (hit < limit) { limit = hit; closest = book.root.getUUID() }
        }
        return closest
    }

    private fun highlight(hit: Long?) {
        if (!selectionVisual.isInitialized()) return
        val held = grab
        selectionVisual.value.highlight(if (held?.corner != null) held.target.getUUID() else hit)
    }

    fun rayDistance(origin: Vector3): Float = instances.values.maxOfOrNull {
        val outer = length(it.pose.position - origin) + length(it.half) * it.pose.scale * MODEL_SELECTION_PADDING
        outer + .025f * ModelDistanceScale.normalizedFactor(outer, ModelWindowPlacement.DISTANCE_M)
    } ?: 0f

    private fun contact(info: SpatialPointerInfo): Contact? {
        val point = scene.framePoint(info.position3D) ?: return null
        val hand = if (info.kind == InteractionKind.Pointer || info.kind == InteractionKind.DirectPinch) null
            else scene.handPosition(info.inputDevicePose.rawPosition)
        return Contact(point, hand)
    }

    /** Near body grabs use their confirmed pointer; distant one-hand drags use the SDK trajectory. */
    fun pointer(infos: List<SpatialPointerInfo>): Boolean? {
        if (widgets.isNotEmpty()) infos.firstOrNull {
            it.kind == InteractionKind.RayBasedPinch || it.kind == InteractionKind.DirectPinch
        }?.let {
            spatialAim = it.targetedEntity?.getUUID()
            val origin = if (it.kind == InteractionKind.RayBasedPinch) scene.handPosition(it.inputDevicePose.rawPosition) else null
            val point = if (origin != null) scene.framePoint(it.position3D) else null
            spatialLidAim = if (origin != null && point != null) {
                lidOnRay(origin, point, if (spatialAim == null) Float.POSITIVE_INFINITY else length(point - origin), spatialAim)
            } else spatialAim
            aimReceived = System.nanoTime()
        }
        if (grab == null) {
            val down = infos.firstOrNull {
                it.isDownEvent() && it.pressed && isFrameGrabInput(it.kind) && it.targetedEntity?.let(::isDragTarget) == true
            } ?: return null
            val target = down.targetedEntity!!
            val cornerHit = handle(target.getUUID())
            val corner = cornerHit?.sign
            val instance = cornerHit?.instance ?: instances.getValue(target.getUUID())
            if (instance.widgetId != null && !scene.isPrimaryWidgetContact(down)) return null
            val first = contact(down) ?: return null
            scene.uiInput.selectInputSource(if (down.kind == InteractionKind.Pointer) WorkspaceInputSource.POINTER else WorkspaceInputSource.SPATIAL)
            val pointer = down.pointerId.value
            if (!scene.interactions.begin(ShellInputOwner.MODEL_PLACEMENT, null, pointer, widgetId = instance.widgetId)) return true
            select(instance)
            grab = Grab(pointer, down.kind, instance, instance.pose, target, corner, first.hit, down.uptimeMillis)
                .also { it.contacts[pointer] = first }
            instance.press(true)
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
                val sample = if (info.pressed && !info.isUpEvent()) contact(info) else null
                if (!held.moved && pointer == held.pointer && (info.pressed || info.isUpEvent()) &&
                    (info.targetedEntity != null || held.directBody && sample != null)) {
                    val point = if (info.isUpEvent()) scene.framePoint(info.position3D) else sample?.hit
                    if (point != null && length(point - held.first) > .012f) held.moved = true
                }
                if (!info.pressed || info.isUpEvent()) {
                    if (!info.isUpEvent()) cancelled = true
                    held.contacts.remove(pointer)
                    changedCount = true
                } else if (sample != null) held.contacts[pointer] = sample
            } else if (held.corner == null && held.kind != InteractionKind.Pointer && info.kind != InteractionKind.Pointer &&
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
        val pointerOwnsMotion = held.paired || held.directBody
        if (cancelled) {
            finish(commit = false)
            return pointerOwnsMotion
        }
        if (held.contacts.isEmpty()) {
            finish(commit = true, releasedAt = infos.firstOrNull { it.pointerId.value == held.pointer && it.isUpEvent() }?.uptimeMillis)
            return pointerOwnsMotion
        }
        if (held.contacts.size == 2) beginSurface(held)
        if (held.paired && owned) {
            if (changedCount) rebasePair(held) else movePair(held)
        } else if (held.directBody && held.moved && owned) {
            val grip = bodyGrip(held)
            moveBody(held, grip, held.contacts.getValue(held.pointer).hit)
        }
        return held.paired || held.directBody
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
            held.grip = ModelBodyGrip(held.free, pointAtReach(contact, held.reach), keepTurn = true,
                initialFacing = facing(held.free.position))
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
            val current = sample.vector
            val previous = last.vector
            val initialLength = length(previous)
            val currentLength = length(current)
            if (initialLength > 0f && currentLength > 0f) {
                val yaw = atan2(previous.z * current.x - previous.x * current.z,
                    previous.x * current.x + previous.z * current.z) * 180f / kotlin.math.PI.toFloat()
                moveGrab(held, pose.copy(scale = pose.scale * currentLength / initialLength,
                    rotation = EulerAngles(0f, yaw, 0f).toQuat().times(pose.rotation)))
                selectionVisual.value.updateScale(instance)
            }
        } else {
            val contact = held.contacts.values.first()
            if ((contact.hand != null) != (held.reach != null)) {
                rebasePair(held)
                return
            }
            held.grip?.let { moveBody(held, it, pointAtReach(contact, held.reach)) }
        }
    }

    private fun bodyGrip(held: Grab): ModelBodyGrip = held.grip ?: run {
        val keepTurn = held.instance.widgetId != null && !held.instance.anchored
        ModelBodyGrip(held.start, held.first, keepTurn, if (keepTurn) facing(held.start.position) else null)
            .also { held.grip = it }
    }

    private fun facing(center: Vector3): Quat? {
        val head = scene.placementPose() ?: return null
        return scene.spatialFacing(center, scene.owner.convertPositionFrom(head.position, null), head)
    }

    private fun moveBody(held: Grab, grip: ModelBodyGrip, next: Vector3) {
        if (next == grip.point) return
        val pose = held.free
        val center = pose.position + (next - grip.point)
        moveGrab(held, grip.moveTo(next, pose, facing(center)))
    }

    private fun beginSurface(held: Grab) {
        if (held.instance.widgetId == null || held.surface) return
        held.surface = true
        held.instance.stopFollowingProp()
        scene.propSurfaces.clearPreview()
    }

    private fun moveGrab(held: Grab, free: ShellPose) {
        beginSurface(held)
        held.free = free
        val bounds = held.instance.support
        held.instance.pose = if (bounds == null) free else scene.propSurfaces.preview(free, bounds)
    }

    fun beginGesture(target: Entity) {
        grab?.let { if (!it.directBody && it.target == target) it.nativeDrag = true }
    }

    fun dragGesture(target: Entity?, delta: Vector3): Boolean {
        val held = grab ?: return false
        if (held.directBody) return true // Pointer events already own this contact, including its Z motion.
        if (!held.nativeDrag && target == held.target) held.nativeDrag = true
        if (!held.nativeDrag && !held.paired) return false
        if (!held.paired) {
            val movement = scene.dragDisplacement(delta)
            val corner = held.corner
            when {
                corner != null -> resizeCorner(held, corner, movement)
                held.kind == InteractionKind.Pointer -> moveGrab(held, held.free.copy(position = held.free.position + movement))
                else -> {
                    val grip = bodyGrip(held)
                    moveBody(held, grip, grip.point + movement)
                }
            }
        }
        return true
    }

    // A uniform scale about the opposite bounding-box vertex. Native drag displacement
    // is projected onto the original diagonal; the exponential ratio stays positive.
    private fun resizeCorner(held: Grab, sign: Vector3, movement: Vector3) {
        val instance = held.instance
        val start = held.start
        val local = Vector3(sign.x * instance.half.x, sign.y * instance.half.y, sign.z * instance.half.z)
        val offset = start.rotation.rotateVector(local * (start.scale * MODEL_SELECTION_PADDING))
        held.cornerDisplacement += movement
        val ratio = exp(dot(held.cornerDisplacement, offset) / (2f * dot(offset, offset)))
        moveGrab(held, start.copy(position = start.position + offset * (ratio - 1f), scale = start.scale * ratio))
        selectionVisual.value.updateScale(instance)
    }

    fun finishGesture(target: Entity?, commit: Boolean): Boolean {
        val held = grab ?: return false
        if (held.directBody) return true
        if (!held.nativeDrag && (!held.paired || target != held.target)) return false
        if (!held.paired) finish(commit)
        return true
    }

    fun release(pointer: Long, uptimeMillis: Long) {
        val held = grab ?: return
        if (held.contacts.remove(pointer) == null) return
        if (held.contacts.isEmpty()) finish(true, releasedAt = uptimeMillis) else if (held.paired) rebasePair(held)
    }

    fun finish(commit: Boolean, releasedAt: Long? = null) {
        val held = grab ?: return
        grab = null
        if (held.corner != null) selectionVisual.value.highlight(null)
        val instance = held.instance
        val id = instance.widgetId
        instance.press(false)
        scene.interactions.finish(ShellInputOwner.MODEL_PLACEMENT, null, held.pointer, widgetId = id)
        if (commit) {
            if (held.instance.pose.scale != held.start.scale) held.instance.updateBodyShape()
            if (held.surface && id != null) {
                scene.propSurfaces.finish("book:$id",instance.pose,checkNotNull(instance.support))
                instance.followProp()
                instance.persist()
            }
            instance.commitPropMotion()
            if (releasedAt != null && id != null && !held.nativeDrag && !held.paired && !held.moved && held.corner == null &&
                releasedAt - held.startedMillis < ViewConfiguration.getLongPressTimeout()) {
                instance.edit()
            }
        } else {
            held.instance.pose = held.start
            if (held.surface) { scene.propSurfaces.clearPreview(); instance.followProp() }
            selectionVisual.value.updateScale(held.instance)
        }
    }

    fun rotate(key: ModelPlacementToolbarKey, direction: Float) {
        val instance = selected?.takeIf { toolbarKey == key } ?: return
        stopContinuousTurn()
        val pose = instance.pose
        instance.pose = pose.copy(rotation = turned(pose.rotation, direction * MODEL_TURN_STEP_DEGREES, instance.anchored))
        instance.commitRotation()
        syncToolbar()
    }

    private fun turned(rotation: Quat, degrees: Float, surface: Boolean): Quat =
        if (surface) rotation.times(EulerAngles(roll = degrees).toQuat())
        else EulerAngles(yaw = degrees).toQuat().times(rotation)

    fun beginContinuousTurn(key: ModelPlacementToolbarKey, direction: Float): AutoCloseable {
        val instance = selected?.takeIf { toolbarKey == key } ?: return AutoCloseable {}
        stopContinuousTurn()
        val turn = ContinuousTurn(instance, instance.pose.rotation, direction, instance.anchored)
        instance.stopFollowingProp()
        continuousTurn = turn
        return AutoCloseable { if (continuousTurn === turn) stopContinuousTurn() }
    }

    fun stopContinuousTurn() {
        val turn = continuousTurn ?: return
        continuousTurn = null
        turn.instance.commitRotation()
        if(turn.instance===lessonInstance && turn.instance.pose.rotation!=turn.initialRotation)lessonTurned=true
    }

    fun delete(key: ModelPlacementToolbarKey) {
        val instance = selected?.takeIf { toolbarKey == key } ?: return
        stopContinuousTurn()
        finish(commit = false)
        scene.setPanelVisibility(key, false)
        toolbarKey = null
        selected = null
        instances.remove(instance.root.getUUID())
        instance.widgetId?.let { widgetPlacements.remove(it); scene.propSurfaces.remove("book:$it") }
        val deletedLessonPose=instance.pose.takeIf {instance===lessonInstance}
        instance.close()
        if(deletedLessonPose!=null) {
            lessonInstance=null
            lessonDeletedPose=deletedLessonPose
        }
        scene.sceneColorChanged()
    }

    fun tick(timeNanos: Long) {
        if (restorePending && scene.content != null && !scene.onboarding.active) restoreWidgets()
        if (!scene.onboarding.active && waitingForHead.isNotEmpty() && scene.placementPose() != null) {
            val pending = waitingForHead.toList()
            waitingForHead.clear()
            for ((source, model) in pending) placeBook(source, model)
        }
        if (movingWidgets.isNotEmpty()) {
            val reducedMotion = reduced
            for (i in movingWidgets.lastIndex downTo 0) {
                val instance = movingWidgets[i]
                if (!instance.tickMotion(timeNanos, reducedMotion)) movingWidgets.removeAt(i)
            }
        }
        continuousTurn?.let { turn ->
            val start = turn.startNanos ?: timeNanos.also { turn.startNanos = it }
            val degrees = ((timeNanos - start) / 1_000_000_000.0 * 60.0 * turn.direction % 360.0).toFloat()
            val rotation = turned(turn.initialRotation, degrees, turn.surface)
            turn.instance.pose = turn.instance.pose.copy(rotation = rotation)
        }
        syncToolbar()
        if (selectionVisual.isInitialized()) selectionVisual.value.updateScales()
    }
    fun pauseMotion() {
        stopContinuousTurn()
        finish(commit = false)
        clearAim()
        for (instance in movingWidgets) {
            instance.interruptTear()
            instance.motion?.pause()
        }
    }

    private fun syncToolbar() {
        val instance = selected ?: return
        val head = scene.placementPose() ?: return
        val eye = scene.owner.convertPositionFrom(head.position, null)
        val pose = instance.pose
        val extent = instance.half.y * pose.scale * MODEL_SELECTION_PADDING
        val anchor = toolbarAnchor.components.get<TransformComponent>()!!
        val bottom = pose.position - Vector3(0f, extent, 0f)
        val scale = ModelDistanceScale.normalizedFactor(length(bottom - eye), ModelWindowPlacement.DISTANCE_M)
        val position = bottom - Vector3(0f, (ModelPlacementToolbarLayout.heightM / 2f + ModelWindowChrome.GAP_M) * scale, 0f)
        if (anchor.scaleVector != Vector3(scale)) anchor.scaleVector = Vector3(scale)
        if (anchor.position != position) anchor.position = position
        scene.spatialFacing(position, eye, head)?.let { if (anchor.quaternion != it) anchor.quaternion = it }
    }

    private data class PortalVisual(val root: Entity, val visual: Entity, val rig: WidgetDeskNoteRig? = null) : AutoCloseable {
        override fun close() { rig?.close(); root.destroy() }
    }

    private inner class Instance(
        val model: PlacementModel, val propId: String?, val root: Entity, val visual: Entity, private val center: Vector3,
        val half: Vector3, initialPose: ShellPose, private val rig: WidgetDeskNoteRig?, val support: ContactBounds?,
    ) : AutoCloseable {
        private val rootTransform = root.components.get<TransformComponent>()!!
        private val visualTransform = visual.components.get<TransformComponent>()!!
        private var bodyShape: ShapeResource? = null
        private val portalVisuals = linkedMapOf<Entity, PortalVisual>()
        val widgetId = (model as? PlacementModel.DeskNote)?.widgetId
        val motion = rig?.let { WidgetMotion(it.hoverSeconds) }
        private var sampledPhase = 0f
        private var sampledTear = false
        private var visibleScale = 1f
        fun coverHit(origin: Vector3, point: Vector3, limit: Float): Float {
            if ((!sampledTear && sampledPhase == 0f) || !root.enabled) return limit
            return rig?.coverHit?.ray(scene.owner, origin, point, limit) ?: limit
        }
        private var follower: AutoCloseable? = null
        private val bookKey = widgetId?.let { "book:$it" }
        val anchored get() = bookKey?.let(scene.propSurfaces::bound) == true
        var failed = false
            private set
        var followEditor: ((ShellPose) -> Unit)? = null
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
                if (value != previous) {
                    propId?.let { scene.propSurfaces.move(it,value) }
                    followEditor?.invoke(value)
                    scene.sceneColorChanged()
                }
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
            return ModelWorldObject(model, committed.position, committed.rotation, committed.scale, propId)
        }
        fun persist() { if (widgetId != null) widgetPlacements.put(record()) }

        fun edit(): Boolean {
            val id = widgetId ?: return false
            if (!root.enabled || !scene.acceptsInput || motion?.issuing == true) return false
            return scene.openDeskNoteEditor(id)
        }

        fun publishActions(id: String) {
            root.components.set(AccessibilityComponent(label = scene.activity.getString(R.string.widget_book_label)).apply {
                isAccessibilityElement = true
            })
            scene.content?.setAccessibilityActions(root, "widget.desk_note.$id") {
                onClick(label = scene.activity.getString(R.string.widget_book_edit)) { edit() }
            }
        }

        fun stopFollowingProp() { follower?.close(); follower = null }
        fun followProp() {
            val key = bookKey ?: return
            stopFollowingProp()
            follower = scene.propSurfaces.restore(key) { pose = it }
        }

        // Save followers' free-pose fallback only when the prop commits, not on each drag/spin sample.
        private var registeredProp = false
        fun registerProp() {
            val id = propId ?: return
            scene.propSurfaces.add(id,half,pose)
            registeredProp = true
        }
        fun commitPropMotion() {
            val id = propId ?: return
            for (book in widgets.values) if (scene.propSurfaces.attachedTo(checkNotNull(book.bookKey),id)) {
                book.persist()
            }
        }
        fun displayBounds(): WidgetBounds {
            val bounds = visual.getVisualBounds(scene.owner)
            // The independent editor/paper must not inherit press compression.
            val inverse = 1f / visibleScale
            return WidgetBounds(pose.position + (bounds.center - pose.position) * inverse, bounds.halfExtent * inverse)
        }

        fun commitRotation() {
            val key = bookKey
            if (key != null) {
                scene.propSurfaces.adjust(key,pose,checkNotNull(support))
                followProp()
                persist()
            } else commitPropMotion()
        }

        fun interruptTear() {
            val state = motion ?: return
            if (!state.issuing && !state.tearing) return
            state.interrupt()
            scene.closeDeskNoteEditor(checkNotNull(widgetId))
        }
        fun wake() { if (motion != null && !failed && this !in movingWidgets) movingWidgets.add(this) }
        fun press(down: Boolean) {
            motion?.spring?.press(down, System.nanoTime(), reduced) ?: return
            wake()
        }
        fun tickMotion(now: Long, reduced: Boolean): Boolean {
            val state = motion ?: return false
            val completed = state.step(now, reduced)
            try {
                if (sampledPhase != state.phase || sampledTear != state.tearing) {
                    rig!!.sample(state.tearing, state.phase)
                    portalVisuals.values.forEach { it.rig?.sample(state.tearing, state.phase) }
                    sampledPhase = state.phase
                    sampledTear = state.tearing
                    scene.sceneColorChanged()
                }
                if (visibleScale != state.spring.scale) {
                    visibleScale = state.spring.scale
                    updateVisualScale()
                    scene.sceneColorChanged()
                }
            } catch (failure: Exception) {
                failed = true
                val message = if (state.issuing || state.tearing) R.string.note_saved_not_shown else R.string.widget_book_unavailable
                state.interrupt()
                widgetId?.let(scene::closeDeskNoteEditor)
                modelFailure(failure, message)
                return false
            }
            completed?.invoke()
            if (!state.awake) state.sleep()
            return state.awake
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

        fun presentInPassthrough(owners: List<Entity>) {
            for (owner in portalVisuals.keys.filterNot { it in owners }) {
                portalVisuals.remove(owner)?.close()
            }
            for (owner in owners) {
                if (owner !in portalVisuals) portalVisuals[owner] = createPortalVisual(owner)
            }
        }

        private fun createPortalVisual(owner: Entity): PortalVisual {
            val replica = Entity()
            var mirror: WidgetDeskNoteRig? = null
            try {
                owner.addChild(replica)
                replica.enabled = false
                val copy = if (rig == null) copyVisualTree(visual, replica) else {
                    val group = Entity().also(replica::addChild)
                    val assets = checkNotNull(deskAssets)
                    val loaded = assets.create()
                    group.addChild(loaded)
                    loaded.components.get<TransformComponent>()!!.quaternion = EulerAngles(yaw = 180f).toQuat()
                    mirror = WidgetDeskNoteRig.bind(loaded, assets, scene.noteGlass)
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
                return PortalVisual(replica, copy, mirror)
            } catch (failure: Exception) {
                mirror?.close()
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
                target.components.set(ModelComponent(model.mesh, model.materials.toList().toTypedArray()).apply {
                    isVisible = model.isVisible
                })
            }
            source.getChildren().forEach { copyVisualTree(it, target) }
            target.enabled = source.enabled
            return target
        }


        fun updateBodyShape() {
            val previous = bodyShape
            val next = ShapeResource.createBox(half * (2f * pose.scale)).also { it.toGlobal() }
            try {
                val collision = root.components.get<CollisionComponent>()
                if (collision == null) {
                    root.components.set(CollisionComponent(collisionShape = listOf(next), physicsMaterial = physics.value))
                } else {
                    collision.collisionShape = listOf(next)
                }
                bodyShape = next
            } catch (failure: Exception) {
                next.close()
                throw failure
            }
            previous?.let { retiredShapes.addLast(scene.presentationFrame + 2 to it) }
        }

        override fun close() {
            if (selectionVisual.isInitialized()) selectionVisual.value.detach(this)
            stopFollowingProp()
            if (registeredProp) scene.propSurfaces.delete(checkNotNull(propId))
            rig?.close()
            widgetId?.takeIf { widgets[it] === this }?.let { id ->
                widgets.remove(id)
                lidHover.forget(this)
                movingWidgets.remove(this)
                scene.content?.clearAccessibilityActions(root)
                scene.closeDeskNoteEditor(id)
            }
            presentInPassthrough(emptyList())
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
        private val arm = .035f
        private val stroke = .0026f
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
        // Unselected books are hittable too; every set borrows the same geometry, material and shape.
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
                if (corner.instance.widgetId != null) {
                    corner.entity.components.get<ModelComponent>()!!.isVisible = active
                } else {
                    corner.entity.components.get<OpacityControllerComponent>()!!.opacity =
                        if (active) 1f else ShellFrameLayout.CLICKED_CORNER_ALPHA
                }
            }
            highlighted?.let { show(it, false) }
            next?.let { show(it, true) }
            highlighted = next
            scene.sceneColorChanged()
        }

        fun attach(instance: Instance) {
            if (instance in sets) return
            val widget = instance.widgetId != null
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
        if (toolbar.isInitialized()) toolbar.value.destroy()
        instances.values.forEach(Instance::close)
        instances.clear()
        if (selectionVisual.isInitialized()) selectionVisual.value.close()
        deskAssets?.close()
        deskAssets = null
        releaseRetiredShapes(Long.MAX_VALUE)
        if (physics.isInitialized()) physics.value.close()
        selected = null
    }

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun length(v: Vector3) = sqrt(dot(v,v))
}
