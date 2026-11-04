package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

private class EnvironmentLifetime {
    var root: Entity? = null
    var drawOrder: EnvironmentDrawOrder? = null
    var model: PreparedEnvironment? = null
    var closed = false
    fun clear() {
        drawOrder?.close(); drawOrder = null
        root?.takeIf { it.valid }?.destroy(); root = null
        model?.close(); model = null
    }
    fun close() { closed = true; clear() }
}

/** A complete candidate replaces the previous environment without reopening the Stage. */
@Composable
internal fun ImmersiveEnvironment(scene: ImmersiveScene, source: WorkspaceEnvironmentSource) {
    val state by source.state.collectAsState()
    val lifetime = remember(scene) { EnvironmentLifetime() }
    DisposableEffect(lifetime, source) { onDispose { source.deactivate(); lifetime.close() } }
    LaunchedEffect(scene, source) { source.activate() }
    val candidate = state.candidate
    LaunchedEffect(lifetime, state.ready, state.selectedId, state.activeId, state.pendingId, candidate?.ticket, state.stage) {
        if (state.ready && state.stage == "Idle" && state.selectedId == null && state.activeId == null &&
            state.pendingId == null && candidate == null) {
            lifetime.clear()
            scene.environmentAttached()
        }
    }
    LaunchedEffect(scene, candidate?.ticket) {
        if (candidate == null) return@LaunchedEffect
        if (lifetime.model?.candidate?.ticket == candidate.ticket && lifetime.root?.valid == true) {
            scene.environmentAttached()
            return@LaunchedEffect
        }
        var root: Entity? = null
        var drawOrder: EnvironmentDrawOrder? = null
        var prepared: PreparedEnvironment? = null
        val startedAt = android.os.SystemClock.elapsedRealtime()
        try {
            val reserved = scene.host.environmentPreparation.take(candidate)
            val model = reserved ?: prepareEnvironment(candidate)
            prepared = model
            val loaded = model.root
            // A restored Stage may not have an entry reservation. Start loading it immediately,
            // then wait only for the scene's first valid tracking origin; UI rendering is independent.
            val entryEyeHeight = checkNotNull(snapshotFlow { scene.environmentEyeHeight }.first { it != null })
            ensureActive()
            if (lifetime.closed || scene.content == null || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            val placed = Entity()
            try { placed.addChild(loaded) }
            catch (failure: Exception) { placed.takeIf { it.valid }?.destroy(); throw failure }
            root = placed
            // Keep the original bundle hierarchy, scale and internal transforms unchanged.
            checkNotNull(placed.components[TransformComponent::class.java]).position = Vector3(0f, entryEyeHeight, 0f)
            scene.owner.addChild(placed)
            drawOrder = EnvironmentDrawOrder(scene, placed, model.renderables)
            ensureActive()
            if (lifetime.closed || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            val previous = lifetime.root
            val previousDrawOrder = lifetime.drawOrder
            val previousModel = lifetime.model
            // Candidate instances stay disabled while the previous environment remains visible.
            loaded.enabled = model.initiallyEnabled
            lifetime.root = placed
            lifetime.drawOrder = drawOrder
            lifetime.model = model
            drawOrder = null
            prepared = null
            root = null
            previousDrawOrder?.close()
            previous?.takeIf { it.valid }?.destroy()
            previousModel?.close()
            source.applied(candidate.ticket)
            scene.environmentAttached()
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, Events.SPATIAL_ENVIRONMENT, result = "attached",
                fields = mapOf("scene_id" to candidate.choice.id, "models" to model.models.toString(), "lights" to model.lights.toString(),
                    "origin_alignment" to "stage-entry-eye-height", "layer_policy" to "background-draw-order-anchor-v2",
                    "load_policy" to "environment-before-home-frame-v2",
                    "entry_reservation" to (reserved != null).toString(),
                    "attach_elapsed_ms" to (android.os.SystemClock.elapsedRealtime() - startedAt).toString(),
                    "home_frame_ready" to scene.presentationReady.toString()))
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            source.failed(candidate.ticket)
            StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, Events.SPATIAL_ENVIRONMENT, result = "load_failed",
                fields = mapOf("scene_id" to candidate.choice.id, "reason" to failure.javaClass.simpleName))
        } finally {
            drawOrder?.close()
            root?.takeIf { it.valid }?.destroy()
            prepared?.close()
        }
    }
}
