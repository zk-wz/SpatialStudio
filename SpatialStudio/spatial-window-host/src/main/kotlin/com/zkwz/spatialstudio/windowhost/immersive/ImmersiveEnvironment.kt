package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.*
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import java.util.ArrayDeque
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private class EnvironmentLifetime {
    var root: Entity? = null
    var closed = false
    var entryEyeHeight by mutableStateOf<Float?>(null)
    fun close() { closed = true; root?.takeIf { it.valid }?.destroy(); root = null; entryEyeHeight = null }
}

/** A complete candidate replaces the previous environment without reopening the Stage. */
@Composable
internal fun ImmersiveEnvironment(scene: ImmersiveScene, source: WorkspaceEnvironmentSource) {
    val state by source.state.collectAsState()
    val lifetime = remember(scene) { EnvironmentLifetime() }
    DisposableEffect(lifetime, source) { onDispose { source.deactivate(); lifetime.close() } }
    LaunchedEffect(scene, source) { source.activate() }
    LaunchedEffect(lifetime, scene.presentationReady) {
        if (!scene.presentationReady || lifetime.entryEyeHeight != null) return@LaunchedEffect
        // Firmware scenes use a viewing origin (their nearby floor is below zero), while Stage uses a foot origin.
        // Capture once for this Stage; changing posture or selecting another scene must not move the environment.
        while (isActive && !lifetime.closed) {
            val position = scene.placementPose()?.position
            if (position != null && position.x.isFinite() && position.y.isFinite() && position.z.isFinite()) {
                val height = scene.owner.convertPositionFrom(position, null).y
                if (height.isFinite()) { lifetime.entryEyeHeight = height; return@LaunchedEffect }
            }
            withFrameNanos { }
        }
    }
    val candidate = state.candidate
    LaunchedEffect(lifetime, state.ready, state.selectedId, state.activeId, state.pendingId, candidate?.ticket, state.stage) {
        if (state.ready && state.stage == "Idle" && state.selectedId == null && state.activeId == null &&
            state.pendingId == null && candidate == null) {
            lifetime.root?.takeIf { it.valid }?.destroy()
            lifetime.root = null
        }
    }
    val entryEyeHeight = lifetime.entryEyeHeight
    LaunchedEffect(scene, scene.presentationReady, candidate?.ticket, entryEyeHeight) {
        if (!scene.presentationReady || candidate == null || entryEyeHeight == null) return@LaunchedEffect
        var root: Entity? = null
        var bundle: AssetBundle? = null
        try {
            withContext(Dispatchers.IO) {
                bundle = AssetBundle.load(candidate.file.absolutePath, LoadType.FROM_STORAGE)
            }
            val loadedBundle = checkNotNull(bundle)
            check(loadedBundle.valid)
            root = Entity.loadSuspend(modelName = candidate.choice.modelName, bundle = loadedBundle)
            val loaded = checkNotNull(root)
            val pending = ArrayDeque<Entity>().apply { add(loaded) }
            var models = 0
            var lights = 0
            while (pending.isNotEmpty()) {
                val entity = pending.removeFirst()
                check(entity.valid)
                if (entity.components[ModelComponent::class.java] != null) models++
                if (entity.components[StageEnvironmentLightingComponent::class.java] != null) lights++
                // Scenery cannot intercept the workspace's real input geometry.
                entity.components.remove(CollisionComponent::class.java)
                entity.components.remove(InteractableComponent::class.java)
                entity.getChildren().forEach(pending::addLast)
            }
            check(models == candidate.choice.modelCount && lights == candidate.choice.lightCount)
            ensureActive()
            if (lifetime.closed || scene.content == null || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            val placed = Entity()
            try { placed.addChild(loaded) }
            catch (failure: Exception) { placed.takeIf { it.valid }?.destroy(); throw failure }
            root = placed
            // Keep the original bundle hierarchy, scale and internal transforms unchanged.
            checkNotNull(placed.components[TransformComponent::class.java]).position = Vector3(0f, entryEyeHeight, 0f)
            scene.owner.addChild(placed)
            val previous = lifetime.root
            lifetime.root = placed
            root = null
            previous?.takeIf { it.valid }?.destroy()
            source.applied(candidate.ticket)
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, Events.SPATIAL_ENVIRONMENT, result = "attached",
                fields = mapOf("scene_id" to candidate.choice.id, "models" to models.toString(), "lights" to lights.toString(),
                    "origin_alignment" to "stage-entry-eye-height"))
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            source.failed(candidate.ticket)
            StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, Events.SPATIAL_ENVIRONMENT, result = "load_failed",
                fields = mapOf("scene_id" to candidate.choice.id, "reason" to failure.javaClass.simpleName))
        } finally {
            root?.takeIf { it.valid }?.destroy()
            bundle?.close()
        }
    }
}
