package com.zkwz.spatialstudio.windowhost

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.*
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.*

/** Model-only application: both the arena and its cartoon HUD are children of its Entity root. */
internal class SandboxDuelDemo(private val scene: ImmersiveScene, override val instanceId: WindowId,
    override val title: String) : WorkspaceModelApplication {
    override val applicationId = "sandbox-duel"
    override val modelRoot: Entity? get() = geometry?.root
    override var captured by mutableStateOf(false); private set
    override var running by mutableStateOf(false); private set
    override var visible by mutableStateOf(true); private set
    private var opened = false
    private var geometry: SandboxDuelGeometry? = null
    private var hud: SandboxDuelPanel? = null
    private var input: ControllerSession? = null
    private var lastFrame = 0L
    private var waitingSince = 0L

    private data class Stick(val x: Float, val y: Float, val time: Long)
    private class ControllerSession {
        val provider = ControllerTrackingProvider()
        @Volatile var sample: Stick? = null
        val listener = ControllerTrackingProvider.ControllerActionListener { data ->
            val stick = data.left?.thumbstickValue
            sample = stick?.let { Stick(it.x, it.y, SystemClock.uptimeMillis()) }
        }
        var neutral = false
        fun start() { provider.addControllerActionListener(listener); provider.start() }
        fun close() { provider.removeControllerActionListener(listener); provider.stop(); sample = null }
    }

    override fun open(): Boolean {
        if (!scene.acceptsInput || !scene.presentationReady) return false
        val pose = scene.placementPose() ?: return false
        if (!SandboxDuelGeometry.canPlace(pose)) return false
        if (opened) return true
        val candidate = SandboxDuelGeometry(scene.owner)
        try {
            candidate.initialize()
            geometry = candidate
            // Retain before initialization so a partial texture/mesh failure is closed by the catch path.
            val panel = SandboxDuelPanel(title)
            hud = panel
            panel.initialize(candidate.root)
            candidate.place(pose)
            opened = true; visible = true; running = true
            scene.activate(instanceId)
            return true
        } catch (failure: Exception) {
            hud?.close(); hud = null
            candidate.close(); geometry = null
            Toast.makeText(scene.activity, "模型应用创建失败，请稍后重试", Toast.LENGTH_LONG).show()
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.ERROR,
                com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                com.zkwz.spatialstudio.diagnostics.Events.WORKSPACE_PRESENTATION,
                windowId = instanceId.raw, result = "error", errorCode = com.zkwz.spatialstudio.runtime.api.ErrorCode.UNKNOWN,
                fields = candidate.failureFields(failure))
            return false
        }
    }
    override fun ownsEntity(entity: Entity) = visible && (geometry?.owns(entity) == true || hud?.owns(entity) == true)
    override fun isDragTarget(entity: Entity) = ownsEntity(entity) && hud?.action(entity) == null
    override fun handleTap(entity: Entity): Boolean {
        when (hud?.action(entity) ?: return false) {
            SandboxDuelPanel.Action.PLAY -> scene.modelApplications.capture(instanceId)
            SandboxDuelPanel.Action.PAUSE -> scene.modelApplications.pause(instanceId)
            SandboxDuelPanel.Action.RESET -> { pause(); geometry?.reset() }
            SandboxDuelPanel.Action.CLOSE -> scene.modelApplications.close(instanceId)
        }
        return true
    }
    override fun captureInput() {
        if (!opened || !visible || !scene.acceptsInput || scene.modelDragActive || scene.guestPointerCaptured) return
        if (captured) return
        pause()
        val session = ControllerSession(); input = session
        try { session.start() }
        catch (failure: Exception) { input = null; session.close(); hud?.show(SandboxDuelPanel.State.PAUSED); return }
        captured = true; running = true
        waitingSince = SystemClock.uptimeMillis()
        geometry?.captured(true)
    }
    override fun pause() {
        captured = false; running = false; lastFrame = 0L
        val session = input; input = null; session?.close()
        geometry?.captured(false)
        hud?.show(SandboxDuelPanel.State.PAUSED)
    }
    override fun visibilityChanged(value: Boolean) { visible = value; geometry?.root?.enabled = value; if (!value) pause() }
    override fun recenter() {
        val pose = scene.placementPose() ?: return
        if (SandboxDuelGeometry.canPlace(pose)) geometry?.place(pose)
    }
    override fun tick(time: Long) {
        val view = geometry ?: return
        if (!opened || !visible) return
        if (!scene.acceptsInput) { pause(); return }
        if (scene.modelApplications.draggingId == instanceId) { hud?.show(SandboxDuelPanel.State.MOVING); return }
        hud?.show(when { captured && input?.neutral == true -> SandboxDuelPanel.State.PLAYING
            captured -> SandboxDuelPanel.State.WAITING; running -> SandboxDuelPanel.State.PREVIEW
            else -> SandboxDuelPanel.State.PAUSED })
        val dt = if (lastFrame == 0L) 0f else ((time - lastFrame) / 1_000_000_000.0).toFloat().coerceIn(0f, .05f)
        lastFrame = time
        if (!running) return
        val session = input
        var x = 0f; var y = 0f
        if (captured && session != null) {
            val sample = session.sample
            val now = SystemClock.uptimeMillis()
            val ready = session.provider.state == DataProvider.State.STARTED &&
                session.provider.supportState == DataProvider.SupportState.SUPPORTED &&
                session.provider.latestData?.left != null && sample != null && now - sample.time in 0..350
            if (!ready) {
                if (session.neutral || now - waitingSince > 2500L) pause()
                return
            }
            if (!session.neutral) {
                if (hypot(sample!!.x, sample.y) <= SandboxDuelSimulation.DEAD_ZONE) session.neutral = true
                else return
            }
            x = sample!!.x; y = sample.y
        }
        view.step(dt, x, y)
    }
    override fun dispose() {
        pause(); hud?.close(); hud = null
        geometry?.close(); geometry = null
        opened = false; visible = false
    }
}

/** One-time geometry/resources. All spatial writes occur on the existing Stage Main tick. */
internal class SandboxDuelGeometry(private val placementOwner: Entity) : AutoCloseable {
    val root = Entity()
    private var creationStep = "attach"
    private val resources = mutableListOf<AutoCloseable>()
    private val player = Entity()
    private val opponent = Entity()
    private val interactive = mutableSetOf<Long>()
    private lateinit var edgeMaterial: UnlitMaterial
    private lateinit var simulation: SandboxDuelSimulation
    private var actorY = 0f
    private var closed = false
    private fun <T : AutoCloseable> retain(value: T): T = value.also { resources += it }
    private fun material(color: Color4) = retain(UnlitMaterial.create()).apply {
        setBaseColor(color); toGlobal()
    }
    private fun mesh(value: MeshResource) = retain(value).also { it.toGlobal() }
    private fun body(parent: Entity, mesh: MeshResource, material: Material, position: Vector3 = Vector3.ZERO,
        scale: Vector3 = Vector3(1f)): Entity = Entity().also { entity ->
        parent.addChild(entity)
        entity.components.set(ModelComponent(mesh, material))
        entity.components.get<TransformComponent>()!!.apply { this.position = position; scaleVector = scale }
    }

    fun initialize() {
        placementOwner.addChild(root)
        root.addChild(player); root.addChild(opponent)
        creationStep = "meshes"
        val box = mesh(MeshResource.createBox(Vector3(1f), 0f))
        val arenaMesh = mesh(MeshResource.createCylinder(radius = .6f, height = .012f))
        val rimMesh = mesh(MeshResource.createCylinder(radius = .62f, height = .035f))
        edgeMaterial = material(Color4(.15f, .24f, .32f, 1f))
        val rim = body(root, rimMesh, edgeMaterial)
        val arena = body(root, arenaMesh, material(Color4(.23f, .29f, .34f, 1f)), Vector3(0f, .0235f, 0f))
        creationStep = "collision"
        val physics = retain(PhysicsMaterialResource()).also { it.toGlobal() }
        val arenaShape = retain(ShapeResource.createConvexMesh(arenaMesh)).also { it.toGlobal() }
        val rimShape = retain(ShapeResource.createConvexMesh(rimMesh)).also { it.toGlobal() }
        val actorShape = retain(ShapeResource.createBox(Vector3(.085f, .16f, .085f))).also { it.toGlobal() }
        fun clickable(entity: Entity, shape: ShapeResource) {
            entity.components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = physics))
            entity.components.set(InteractableComponent())
            interactive += entity.getUUID()
        }
        clickable(arena, arenaShape)
        clickable(rim, rimShape)
        creationStep = "actors"
        val white = material(Color4(.96f, .98f, 1f, 1f))
        listOf(player to Color4(.08f, .77f, .85f, 1f), opponent to Color4(.95f, .25f, .30f, 1f)).forEach { (actor, color) ->
            val figure = body(actor, box, material(color), scale = Vector3(.085f, .16f, .085f))
            // Front is +Z. The face marker protrudes 8 mm and participates in footprint measurement.
            body(actor, box, white, Vector3(0f, .025f, .0465f), Vector3(.045f, .04f, .008f))
            clickable(actor, actorShape)
            interactive += figure.getUUID()
        }
        // Measure the actual attached geometry in the common arena-local owner, including markers.
        creationStep = "visual_bounds"
        val floorBounds = arena.getVisualBounds(root, recursive = true, enabledOnly = true)
        val actorBounds = player.getVisualBounds(root, recursive = true, enabledOnly = true)
        require(!floorBounds.isEmpty() && !actorBounds.isEmpty()) { "sandbox_visual_bounds_empty" }
        actorY = floorBounds.max.y - actorBounds.min.y
        val x = max(abs(actorBounds.min.x), abs(actorBounds.max.x))
        val z = max(abs(actorBounds.min.z), abs(actorBounds.max.z))
        val radius = min(floorBounds.size.x, floorBounds.size.z) / 2f
        creationStep = "simulation"
        simulation = SandboxDuelSimulation(radius, hypot(x, z))
        reset()
        creationStep = "floor_contact"
        val finalBounds = player.getVisualBounds(root, recursive = true, enabledOnly = true)
        require(abs(finalBounds.min.y - floorBounds.max.y) < .001f) { "sandbox_floor_contact_mismatch" }
        creationStep = "ready"
    }

    /** Only fixed creation stages and project source locations; never raw exception messages or paths. */
    fun failureFields(failure: Exception): Map<String, String> {
        val site = failure.stackTrace.firstOrNull { it.className.startsWith("com.zkwz.spatialstudio.windowhost.") }
        return mapOf("kind" to "sandbox", "action" to "create", "step" to creationStep,
            "type" to failure.javaClass.simpleName, "site" to (site?.let { "${it.methodName}:${it.lineNumber}" } ?: "unknown"))
    }

    fun place(pose: com.pico.spatial.tracking.hmd.HMDPose) {
        val direction = pose.rotation.rotateVector(Vector3(0f, 0f, -1f))
        val length = hypot(direction.x, direction.z)
        require(length.isFinite() && length > .001f)
        val rotation = EulerAngles(0f, atan2(-direction.x, -direction.z) * 180f / PI.toFloat(), 0f).toQuat()
        val scale = .8f
        val bounds = root.getVisualBounds(root, recursive = true, enabledOnly = true)
        require(!bounds.isEmpty()) { "sandbox_placement_bounds_empty" }
        // Center the complete, measured composition on the CURRENT HMD forward ray.
        val target = placementOwner.convertPositionFrom(pose.position + direction * 1.2f, null)
        root.components.get<TransformComponent>()!!.apply {
            position = target - rotation.rotateVector(bounds.center * scale)
            quaternion = rotation
            scaleVector = Vector3(scale)
        }
    }

    fun owns(entity: Entity): Boolean {
        if (closed || !entity.valid) return false
        var current: Entity? = entity
        while (current != null) {
            if (current.getUUID() in interactive) return true
            if (current === root) return false
            current = current.getParent()
        }
        return false
    }
    fun captured(value: Boolean) { edgeMaterial.setBaseColor(if (value) Color4(.08f, .65f, .61f, 1f) else Color4(.15f, .24f, .32f, 1f)) }
    fun reset() { simulation.reset(); present() }
    fun step(dt: Float, x: Float, y: Float) { simulation.step(dt, x, y); present() }
    private fun present() {
        fun apply(entity: Entity, point: SandboxDuelSimulation.Point, yaw: Float) {
            entity.components.get<TransformComponent>()!!.apply {
                position = Vector3(point.x, actorY, point.z)
                eulerAngles = EulerAngles(0f, yaw * 180f / PI.toFloat(), 0f)
            }
        }
        apply(player, simulation.player, simulation.playerYaw)
        apply(opponent, simulation.opponent, simulation.opponentYaw)
    }
    override fun close() {
        if (closed) return
        closed = true
        root.destroy()
        resources.asReversed().forEach { it.close() }
        resources.clear(); interactive.clear()
    }
    companion object {
        fun canPlace(pose: com.pico.spatial.tracking.hmd.HMDPose): Boolean {
            val forward = pose.rotation.rotateVector(Vector3(0f, 0f, -1f))
            val length = hypot(forward.x, forward.z)
            return pose.position.x.isFinite() && pose.position.y.isFinite() && pose.position.z.isFinite() &&
                length.isFinite() && length > .001f
        }
    }
}
