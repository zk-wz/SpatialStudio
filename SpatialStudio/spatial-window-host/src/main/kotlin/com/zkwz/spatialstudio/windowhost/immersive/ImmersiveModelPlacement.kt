package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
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
    val loadFailed: Boolean = false,
    val worlds: List<SavedModelWorld> = emptyList(),
    val importedModels: List<PlacementModel.Imported> = emptyList(),
    val worldDeleteMode: Boolean = false,
    val worldOperation: ModelWorldOperation? = ModelWorldOperation.READING,
    val worldResult: ModelWorldResult? = null,
)

internal data class ModelPlacementToolbarKey(val modelId: Long)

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
                    val record = ModelWorldRecord(UUID.randomUUID().toString(), name,
                        environmentSource?.state?.value?.activeId,
                        instances.values.map { instance ->
                            val pose = instance.pose
                            ModelWorldObject(instance.model, pose.position, pose.rotation, pose.scale)
                        }, scene.snapshotPassthroughRegions())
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
                            prepared += createInstance(saved.model, loadModel(saved.model)) {
                                Pose(saved.position, saved.rotation, saved.scale)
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
                                prepared.clear()
                                scene.restorePassthroughRegions(world.passthroughRegions)
                                state = state.copy(worldResult = ModelWorldResult.IMPORTED)
                            } else state = state.copy(worldResult = ModelWorldResult.FAILED)
                        } finally {
                            scene.finishWorldImportPassthrough()
                        }
                    } finally {
                        prepared.forEach(Instance::close)
                        prepared.clear()
                    }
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

    private fun clearInstances() {
        pauseMotion()
        toolbarKey?.let { scene.setPanelVisibility(it, false) }
        toolbarKey = null
        selected = null
        if (selectionVisual.isInitialized()) selectionVisual.value.hide()
        instances.values.forEach(Instance::close)
        instances.clear()
    }

    private suspend fun loadModel(model: PlacementModel): Entity = when (model) {
        PlacementModel.CUBOID -> scene.activity.assets.open("models/right_cuboid.glb").use { Entity.loadSuspend(it, ModelFormat.GLTF) }
        is PlacementModel.Imported -> library.file(model).inputStream().use { Entity.loadSuspend(it, model.format.sdkFormat) }
    }

    fun importModel(input: File, format: PlacementFileFormat) {
        pending++
        state = state.copy(loading = true, loadFailed = false)
        scope.launch {
            try {
                loadQueue.withLock {
                    val model = library.import(input, format)
                    state = state.copy(importedModels = state.importedModels + model, loadFailed = false)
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

    private fun modelFailure(failure: Exception) {
        state = state.copy(loadFailed = true)
        StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "model_placement",
            result = "error", fields = mapOf("reason" to failure.javaClass.simpleName))
    }

    private data class Spawn(val position: Vector3, val right: Vector3, val rotation: Quat)
    private data class Pose(val position: Vector3, val rotation: Quat, val scale: Float)
    private class ContinuousTurn(val instance: Instance, val initialRotation: Quat, val direction: Float) {
        var startNanos: Long? = null
    }
    private data class Contact(val hit: Vector3, val hand: Vector3?)
    private data class PairSpan(val vector: Vector3, val fromHands: Boolean)
    private class Grab(val pointer: Long, val kind: InteractionKind, val instance: Instance, val start: Pose,
        val target: Entity, val corner: Vector3?) {
        var cornerDisplacement = Vector3.ZERO
        val contacts = linkedMapOf<Long, Contact>()
        var nativeDrag = false
        var paired = false
        var previousSpan: PairSpan? = null
        var previousPoint: Vector3? = null
        var reach: Float? = null
    }

    fun place(windowId: WindowId, model: PlacementModel) {
        val window = scene.windows[windowId] ?: return
        val windowRotation = window.root.convertRotationTo(Quat(), scene.owner)
        val rotation = EulerAngles(yaw = windowRotation.toEulerAngles().yaw).toQuat()
        val at = Vector3(window.presentedGeometry.widthM / 2f + .38f, .12f, .12f)
        val spawn = Spawn(window.root.convertPositionTo(at, scene.owner),
            rotation.rotateVector(Vector3(1f, 0f, 0f)), rotation)
        pending++
        state = state.copy(loading = true, loadFailed = false)
        scope.launch {
            try {
                loadQueue.withLock {
                    mount(model, loadModel(model), spawn)
                    state = state.copy(loadFailed = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state = state.copy(loadFailed = true)
                StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "model_placement",
                    result = "error", fields = mapOf("reason" to failure.javaClass.simpleName))
            } finally {
                pending--
                state = state.copy(loading = pending > 0)
            }
        }
    }

    private fun mount(model: PlacementModel, loaded: Entity, spawn: Spawn) {
        val instance = createInstance(model, loaded) { size ->
            val scale = .6f / maxOf(size.x, size.y, size.z)
            var position = spawn.position
            while (instances.values.any { dot(it.pose.position - position, it.pose.position - position) < .64f * .64f }) {
                position += spawn.right * .72f
            }
            Pose(position, spawn.rotation, scale)
        }
        activateInstance(instance)
    }

    private fun activateInstance(instance: Instance) {
        instances[instance.root.getUUID()] = instance
        instance.root.enabled = true
        passthroughSyncPending = true
    }

    fun syncPassthroughVisuals(owners: List<Entity>) {
        if (passthroughOwners == owners && !passthroughSyncPending) return
        passthroughOwners = owners
        passthroughSyncPending = false
        instances.values.forEach { it.presentInPassthrough(owners) }
    }

    private fun createInstance(model: PlacementModel, loaded: Entity, poseFor: (Vector3) -> Pose): Instance {
        val root = Entity()
        val visual = Entity()
        scene.owner.addChild(root)
        root.enabled = false
        root.addChild(visual)
        visual.addChild(loaded)
        try {
            val bounds = visual.getVisualBounds(visual)
            return Instance(model, root, visual, bounds.center, bounds.halfExtent, poseFor(bounds.size))
        } catch (failure: Exception) {
            root.destroy()
            throw failure
        }
    }

    private fun select(instance: Instance) {
        stopContinuousTurn()
        if (selected === instance) return
        toolbarKey?.let { scene.setPanelVisibility(it, false) }
        selected = instance
        selectionVisual.value.show(instance)
        syncToolbar()
        toolbarKey = ModelPlacementToolbarKey(instance.root.getUUID())
    }

    fun isBody(entity: Entity) = instances.containsKey(entity.getUUID())
    fun isDragTarget(entity: Entity) = isBody(entity) || selected != null &&
        selectionVisual.value.cornerSign(entity) != null

    fun hoverCorner(entity: Entity?) {
        if (selected == null) return
        val held = grab
        selectionVisual.value.highlight(if (held?.corner != null) held.target else entity)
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

    /** A click selects; the existing SDK drag recognizer owns single contact displacement. */
    fun pointer(infos: List<SpatialPointerInfo>): Boolean? {
        if (grab == null) {
            val down = infos.firstOrNull {
                it.isDownEvent() && it.pressed && isFrameGrabInput(it.kind) && it.targetedEntity?.let(::isDragTarget) == true
            } ?: return null
            val target = down.targetedEntity!!
            val corner = if (selected != null) selectionVisual.value.cornerSign(target) else null
            val instance = if (corner != null) checkNotNull(selected) else instances.getValue(target.getUUID())
            val first = contact(down) ?: return null
            scene.uiInput.selectInputSource(if (down.kind == InteractionKind.Pointer) WorkspaceInputSource.POINTER else WorkspaceInputSource.SPATIAL)
            val pointer = down.pointerId.value
            if (!scene.interactions.begin(ShellInputOwner.MODEL_PLACEMENT, null, pointer)) return true
            select(instance)
            grab = Grab(pointer, down.kind, instance, instance.pose, target, corner).also { it.contacts[pointer] = first }
            if (corner != null) selectionVisual.value.highlight(target)
        }
        val held = grab ?: return null
        var changedCount = false
        var owned = false
        var cancelled = false
        for (info in infos) {
            val pointer = info.pointerId.value
            if (pointer in held.contacts) {
                owned = true
                if (!info.pressed || info.isUpEvent()) {
                    if (!info.isUpEvent()) cancelled = true
                    held.contacts.remove(pointer)
                    changedCount = true
                } else contact(info)?.let { held.contacts[pointer] = it }
            } else if (held.corner == null && held.kind != InteractionKind.Pointer && info.kind != InteractionKind.Pointer &&
                info.isDownEvent() && info.pressed && held.contacts.size == 1 &&
                (info.targetedEntity == null || info.targetedEntity == held.instance.root)) {
                contact(info)?.let { held.contacts[pointer] = it; changedCount = true; owned = true }
            }
        }
        if (owned) scene.interactions.refresh(ShellInputOwner.MODEL_PLACEMENT, null, held.pointer)
        if (cancelled) {
            val paired = held.paired
            finish(commit = false)
            return paired
        }
        if (held.contacts.isEmpty()) {
            val paired = held.paired
            finish(commit = true)
            return paired
        }
        if (held.contacts.size == 2) held.paired = true
        if (held.paired && owned) {
            if (changedCount) rebasePair(held) else movePair(held)
        }
        return held.paired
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
            held.previousPoint = pointAtReach(contact, held.reach)
        }
    }

    private fun movePair(held: Grab) {
        val instance = held.instance
        val pose = instance.pose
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
                instance.pose = pose.copy(scale = pose.scale * currentLength / initialLength,
                    rotation = EulerAngles(0f, yaw, 0f).toQuat().times(pose.rotation))
                selectionVisual.value.updateScale(instance)
            }
        } else {
            val contact = held.contacts.values.first()
            if ((contact.hand != null) != (held.reach != null)) {
                rebasePair(held)
                return
            }
            val point = pointAtReach(contact, held.reach)
            held.previousPoint?.let { instance.moveTo(pose.position + point - it) }
            held.previousPoint = point
        }
    }

    fun beginGesture(target: Entity) {
        grab?.let { if (it.target == target) it.nativeDrag = true }
    }

    fun dragGesture(target: Entity?, delta: Vector3): Boolean {
        val held = grab ?: return false
        if (!held.nativeDrag && target == held.target) held.nativeDrag = true
        if (!held.nativeDrag && !held.paired) return false
        if (!held.paired) {
            val movement = scene.dragDisplacement(delta)
            val corner = held.corner
            if (corner == null) held.instance.moveTo(held.instance.pose.position + movement)
            else resizeCorner(held, corner, movement)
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
        instance.pose = start.copy(position = start.position + offset * (ratio - 1f), scale = start.scale * ratio)
        selectionVisual.value.updateScale(instance)
    }

    fun finishGesture(target: Entity?, commit: Boolean): Boolean {
        val held = grab ?: return false
        if (!held.nativeDrag && target != held.target) return false
        if (!held.paired) finish(commit)
        return true
    }

    fun finish(pointer: Long, commit: Boolean) {
        val held = grab ?: return
        if (!commit && pointer in held.contacts) { finish(false); return }
        if (held.contacts.remove(pointer) == null) return
        if (held.contacts.isEmpty()) finish(true) else if (held.paired) rebasePair(held)
    }

    fun finish(commit: Boolean) {
        val held = grab ?: return
        grab = null
        if (held.corner != null) selectionVisual.value.highlight(null)
        scene.interactions.finish(ShellInputOwner.MODEL_PLACEMENT, null, held.pointer)
        if (commit) {
            if (held.instance.pose.scale != held.start.scale) held.instance.updateBodyShape()
        } else {
            held.instance.pose = held.start
            selectionVisual.value.updateScale(held.instance)
        }
    }

    fun rotate(key: ModelPlacementToolbarKey, degrees: Float) {
        val instance = selected?.takeIf { toolbarKey == key } ?: return
        stopContinuousTurn()
        val pose = instance.pose
        instance.pose = pose.copy(rotation = EulerAngles(0f, degrees, 0f).toQuat().times(pose.rotation))
        syncToolbar()
    }

    fun beginContinuousTurn(key: ModelPlacementToolbarKey, direction: Float): AutoCloseable {
        val instance = selected?.takeIf { toolbarKey == key } ?: return AutoCloseable {}
        val turn = ContinuousTurn(instance, instance.pose.rotation, direction)
        continuousTurn = turn
        return AutoCloseable { if (continuousTurn === turn) stopContinuousTurn() }
    }

    fun stopContinuousTurn() { continuousTurn = null }

    fun delete(key: ModelPlacementToolbarKey) {
        val instance = selected?.takeIf { toolbarKey == key } ?: return
        stopContinuousTurn()
        finish(commit = false)
        scene.setPanelVisibility(key, false)
        toolbarKey = null
        selected = null
        selectionVisual.value.hide()
        instances.remove(instance.root.getUUID())
        instance.close()
    }

    fun tick(timeNanos: Long) {
        continuousTurn?.let { turn ->
            val start = turn.startNanos ?: timeNanos.also { turn.startNanos = it }
            val degrees = ((timeNanos - start) / 1_000_000_000.0 * 60.0 * turn.direction % 360.0).toFloat()
            val rotation = EulerAngles(yaw = degrees).toQuat().times(turn.initialRotation)
            turn.instance.pose = turn.instance.pose.copy(rotation = rotation)
        }
        syncToolbar()
    }
    fun pauseMotion() {
        stopContinuousTurn()
        finish(commit = false)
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
        selectionVisual.value.updateScale(instance, eye)
        if (anchor.position != position) anchor.position = position
        scene.spatialFacing(position, eye, head)?.let { if (anchor.quaternion != it) anchor.quaternion = it }
    }

    private data class PortalVisual(val root: Entity, val visual: Entity)

    private inner class Instance(
        val model: PlacementModel, val root: Entity, private val visual: Entity, private val center: Vector3,
        val half: Vector3, initialPose: Pose,
    ) : AutoCloseable {
        private val rootTransform = root.components.get<TransformComponent>()!!
        private val visualTransform = visual.components.get<TransformComponent>()!!
        private var bodyShape: ShapeResource? = null
        private val portalVisuals = linkedMapOf<Entity, PortalVisual>()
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
            }

        init {
            rootTransform.position = pose.position
            rootTransform.quaternion = pose.rotation
            updateVisualScale()
            root.components.set(InteractableComponent())
            updateBodyShape()
        }

        private fun updateVisualScale() {
            visualTransform.position = center * -pose.scale
            visualTransform.scaleVector = Vector3(pose.scale, pose.scale, pose.scale)
            portalVisuals.values.forEach { instance ->
                instance.visual.components.get<TransformComponent>()!!.apply {
                    position = visualTransform.position
                    scaleVector = visualTransform.scaleVector
                }
            }
        }

        fun presentInPassthrough(owners: List<Entity>) {
            for (owner in portalVisuals.keys.filterNot { it in owners }) {
                portalVisuals.remove(owner)?.root?.destroy()
            }
            for (owner in owners) {
                if (owner !in portalVisuals) portalVisuals[owner] = createPortalVisual(owner)
            }
        }

        private fun createPortalVisual(owner: Entity): PortalVisual {
            val replica = Entity()
            try {
                owner.addChild(replica)
                replica.enabled = false
                val copy = copyVisualTree(visual, replica)
                replica.components.get<TransformComponent>()!!.apply {
                    position = pose.position
                    quaternion = pose.rotation
                }
                copy.components.get<TransformComponent>()!!.apply {
                    position = visualTransform.position
                    scaleVector = visualTransform.scaleVector
                }
                replica.enabled = true
                return PortalVisual(replica, copy)
            } catch (failure: Exception) {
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

        fun moveTo(position: Vector3) {
            if (pose.position != position) pose = pose.copy(position = position)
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
            presentInPassthrough(emptyList())
            root.destroy()
            bodyShape?.close()
        }
    }

    private data class Corner(val entity: Entity, val visual: Entity, val sign: Vector3, val mesh: MeshResource)

    /** Eight independently hittable, square-ended trihedral marks. No connecting edges. */
    private inner class SelectionVisual : AutoCloseable {
        private val root = Entity().also { scene.owner.addChild(it); it.enabled = false }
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
        private val corners = buildList {
            for (x in listOf(-1f, 1f)) for (y in listOf(-1f, 1f)) for (z in listOf(-1f, 1f)) {
                val sign = Vector3(x, y, z)
                val entity = Entity().also(root::addChild)
                val visual = Entity().also(entity::addChild)
                val mesh = cornerMesh(sign)
                visual.components.set(ModelComponent(mesh, material))
                visual.components.set(OpacityControllerComponent(ShellFrameLayout.CLICKED_CORNER_ALPHA))
                entity.components.set(InteractableComponent())
                entity.components.set(CollisionComponent(collisionShape = listOf(hitShape), physicsMaterial = physics.value))
                add(Corner(entity, visual, sign, mesh))
            }
        }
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

        fun cornerSign(entity: Entity): Vector3? = corners.firstOrNull { it.entity == entity }?.sign

        fun highlight(entity: Entity?) {
            val next = corners.firstOrNull { it.entity == entity }
            if (next === highlighted) return
            highlighted?.visual?.components?.get<OpacityControllerComponent>()?.opacity = ShellFrameLayout.CLICKED_CORNER_ALPHA
            next?.visual?.components?.get<OpacityControllerComponent>()?.opacity = 1f
            highlighted = next
        }

        fun show(instance: Instance) {
            highlight(null)
            instance.root.addChild(root)
            updateScale(instance)
            root.enabled = true
        }

        fun updateScale(instance: Instance, eye: Vector3? = scene.placementPose()?.let { scene.owner.convertPositionFrom(it.position, null) }) {
            val half = instance.half * instance.pose.scale
            val bounds = half * MODEL_SELECTION_PADDING
            val sizeLimit = minOf(half.x, half.y, half.z) / (ModelControlDimensions.CORNER_SIZE_M * .75f)
            corners.forEach { corner ->
                val sign = corner.sign
                val offset = Vector3(sign.x * bounds.x, sign.y * bounds.y, sign.z * bounds.z)
                val world = instance.pose.position + instance.pose.rotation.rotateVector(offset)
                val distanceFactor = eye?.let { ModelDistanceScale.normalizedFactor(length(world - it), ModelWindowPlacement.DISTANCE_M) } ?: 1f
                val markerScale = minOf(distanceFactor, sizeLimit)
                val transform = corner.entity.components.get<TransformComponent>()!!
                if (transform.position != offset) transform.position = offset
                if (transform.scaleVector != Vector3(markerScale)) transform.scaleVector = Vector3(markerScale)
            }
        }

        fun hide() {
            highlight(null)
            root.enabled = false
            scene.owner.addChild(root)
        }

        override fun close() {
            root.destroy()
            corners.forEach { it.mesh.close() }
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
        if (selectionVisual.isInitialized()) selectionVisual.value.close()
        if (toolbar.isInitialized()) toolbar.value.destroy()
        instances.values.forEach(Instance::close)
        instances.clear()
        releaseRetiredShapes(Long.MAX_VALUE)
        if (physics.isInitialized()) physics.value.close()
        selected = null
    }

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun length(v: Vector3) = sqrt(dot(v,v))
}
