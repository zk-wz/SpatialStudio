package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private class EnvironmentInstance(val root: Entity, val drawOrder: EnvironmentDrawOrder,
    val model: PreparedEnvironment, val opacity: OpacityControllerComponent, val geometry: SceneryContactMesh?) : AutoCloseable {
    var alpha = 0f; private set
    val providesLighting get() = model.lights > 0 && model.initiallyEnabled
    val lightingActive get() = providesLighting && root.valid && root.enabledInHierarchy
    fun show(value: Float) {
        if (!root.valid) return
        alpha = value.coerceIn(0f, 1f)
        root.enabled = true
        opacity.opacity = alpha
    }
    fun hide() { if (root.valid) root.enabled = false }
    override fun close() {
        geometry?.close()
        try { drawOrder.close(); if (root.valid) root.destroy() }
        finally { model.close() }
    }
}

private class EnvironmentLifetime {
    val preparation = Mutex()
    var current: EnvironmentInstance? = null
    var incoming: EnvironmentInstance? = null
    var closed = false
    fun syncLighting(scene: ImmersiveScene) {
        scene.useDefaultEnvironmentLighting(!listOfNotNull(current, incoming).any { it.lightingActive })
    }
    fun discardIncoming() { val previous = incoming; incoming = null; previous?.close() }
    fun clear() {
        try { discardIncoming() }
        finally { val previous = current; current = null; previous?.close() }
    }
    fun close() { closed = true; clear() }
}

/** Drive only scenery opacity on the existing Compose frame clock, never the workspace root. */
private suspend fun EnvironmentLifetime.fadeEnvironment(scene: ImmersiveScene, instances: List<EnvironmentInstance>, target: Float) {
    val changes = instances.map { it to it.alpha }.filter { (_, alpha) -> alpha != target }
    fun updateBackdrop() {
        val visible = listOfNotNull(current, incoming).filter { it.alpha > 0f }
        scene.updateEnvironmentVisibility(visible.isNotEmpty(), visible.lastOrNull()?.model?.photoSurface)
        syncLighting(scene)
    }
    updateBackdrop()
    if (changes.isEmpty()) {
        if (target == 0f) instances.forEach(EnvironmentInstance::hide)
        syncLighting(scene)
        return
    }
    // A retained built-in scene can be re-enabled on failure/cancellation. Disable the
    // fallback before the first enabled frame rather than blending two Stage light sources.
    if (target > 0f && changes.any { it.first.providesLighting }) scene.useDefaultEnvironmentLighting(false)
    val fade = EnvironmentFade()
    var progress = withFrameNanos(fade::advance)
    while (progress < 1f) {
        progress = withFrameNanos(fade::advance)
        changes.forEach { (instance, start) -> instance.show(start + (target - start) * progress) }
        updateBackdrop()
    }
    changes.forEach { (instance, _) -> if (target == 0f) instance.hide() }
    syncLighting(scene)
    // Yield the final alpha update to a display frame before retiring the hidden hierarchy.
    withFrameNanos { }
}

private fun reportEnvironmentTransition(phase: String, candidate: WorkspaceEnvironmentCandidate? = null) {
    StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, Events.SPATIAL_ENVIRONMENT,
        result = "scene_transition", fields = mapOf("phase" to phase,
            "scene_id" to candidate?.choice?.id.orEmpty(), "policy" to "persistent-stage-passthrough-fade-v1",
            "fade_duration_ms" to ENVIRONMENT_FADE_DURATION_MS.toString()))
}

/** A scene update after final opacity/Portal state, not merely an unrelated Compose frame.
 * This is an ECS presentation boundary; SDK 6.2.8 does not expose a GPU scan-out fence here. */
internal suspend fun awaitSceneFrameWithBackdrop(scene: ImmersiveScene) {
    snapshotFlow { scene.entryBackdropAttached }.first { it }
    val updated = CompletableDeferred<Unit>()
    val subscription = checkNotNull(scene.owner.scene).subscribe(SceneEvents.Update::class.java) { updated.complete(Unit) }
    try { updated.await() } finally { subscription.cancel() }
    withFrameNanos { }
}

private suspend fun awaitEntrySceneFrame(scene: ImmersiveScene, workspace: Boolean) {
    if (if (workspace) scene.entryWorkspaceEnvironmentPresented else scene.entryEnvironmentPresented) return
    awaitSceneFrameWithBackdrop(scene)
}

internal suspend fun awaitEntryBackdropFrame(scene: ImmersiveScene, workspace: Boolean = true, stillCurrent: () -> Boolean = { true }) {
    awaitEntrySceneFrame(scene, workspace)
    if (!stillCurrent()) return
    if (workspace) scene.environmentPresented(null)
    scene.markEntryEnvironmentPresented(workspace)
}

internal val WorkspaceEnvironmentState.settledEntryBackdrop get() =
    ready && stage == "Idle" && pendingId == null && candidate == null && activeId == null

/** One persistent Progressive Stage: old scenery → real passthrough → fully loaded new scenery. */
@Composable
internal fun ImmersiveEnvironment(scene: ImmersiveScene, source: WorkspaceEnvironmentSource) {
    val state by source.state.collectAsState()
    if(!scene.onboarding.active) EnvironmentOperationNotifications(scene, state)
    val lifetime = remember(scene) { EnvironmentLifetime() }
    DisposableEffect(lifetime, source) { onDispose { source.deactivate(); lifetime.close() } }
    val originallyRestoreSaved = remember(scene) { !scene.onboarding.active }
    val restoreSaved = originallyRestoreSaved || scene.restoreEntryEnvironmentAfterOnboarding
    var activatedMode by remember(scene, source) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(scene, source, restoreSaved) {
        source.activate(restoreSaved)
        activatedMode = restoreSaved
    }
    val replay = scene.worldEnvironmentReplay
    val initialGuideBackdrop = scene.onboarding.initialPassthrough
    LaunchedEffect(scene, activatedMode, restoreSaved, state.ready, state.pendingId, state.candidate?.ticket,
        state.stage == "Saving" && state.candidate == null, state.settledEntryBackdrop, replay, initialGuideBackdrop) {
        // The preceding source snapshot may describe the temporary idle backdrop before activate()
        // reads the saved selection and begins its download. Only the newly activated mode can commit.
        if (activatedMode != restoreSaved || lifetime.closed) return@LaunchedEffect
        val selection = source.state.value
        if (!selection.ready) return@LaunchedEffect
        val candidate = selection.candidate
        val clearing = selection.stage == "Saving" && candidate == null
        val passthrough = selection.settledEntryBackdrop
        if (initialGuideBackdrop) {
            awaitEntryBackdropFrame(scene, workspace = false) { scene.onboarding.initialPassthrough }
            return@LaunchedEffect
        }
        var root: Entity? = null
        var drawOrder: EnvironmentDrawOrder? = null
        var prepared: PreparedEnvironment? = null
        val startedAt = android.os.SystemClock.elapsedRealtime()
        try {
            if (replay != null && !replay.completed.isCompleted) {
                val retained = lifetime.current
                if (selection.activeId == replay.id && selection.pendingId == null && !clearing &&
                    retained?.model?.candidate?.choice?.id == replay.id) {
                    scene.concealPassthroughForEnvironment()
                    lifetime.fadeEnvironment(scene, listOfNotNull(retained, lifetime.incoming), 0f)
                    lifetime.discardIncoming()
                    lifetime.fadeEnvironment(scene, listOf(retained), 1f)
                    scene.environmentPresented(replay.id, retained.geometry)
                    replay.completed.complete(true)
                    return@LaunchedEffect
                }
                // A newer background selection superseded the retained-scene replay.
                replay.completed.complete(false)
            }
            if (passthrough && lifetime.current == null && lifetime.incoming == null) {
                // There is no scenery to fade out. The committed backdrop is already the target.
                awaitEntryBackdropFrame(scene) { source.state.value.settledEntryBackdrop }
                return@LaunchedEffect
            }
            if (clearing || passthrough || selection.pendingId != null ||
                candidate != null && lifetime.current?.model?.candidate?.ticket != candidate.ticket) {
                scene.concealPassthroughForEnvironment()
                reportEnvironmentTransition("fade_out", candidate)
                lifetime.fadeEnvironment(scene, listOfNotNull(lifetime.current, lifetime.incoming), 0f)
                lifetime.discardIncoming()
                reportEnvironmentTransition("passthrough", candidate)
                if (passthrough) {
                    lifetime.clear()
                    awaitEntryBackdropFrame(scene) { source.state.value.settledEntryBackdrop }
                    return@LaunchedEffect
                }
                if (clearing || candidate == null) return@LaunchedEffect
            }
            if (candidate == null) {
                // Cancel/save/load failures restore the retained old scene rather than leaving it hidden.
                lifetime.fadeEnvironment(scene, listOfNotNull(lifetime.incoming), 0f)
                lifetime.discardIncoming()
                lifetime.fadeEnvironment(scene, listOfNotNull(lifetime.current), 1f)
                val retained = lifetime.current
                if (retained != null) {
                    awaitEntrySceneFrame(scene, workspace = true)
                    if (source.state.value.pendingId != null || source.state.value.candidate != null) return@LaunchedEffect
                    scene.environmentPresented(retained.model.candidate.choice.id, retained.geometry)
                    scene.markEntryEnvironmentPresented(workspace = true)
                } else if (source.state.value.settledEntryBackdrop) awaitEntryBackdropFrame(scene) { source.state.value.settledEntryBackdrop }
                return@LaunchedEffect
            }
            lifetime.current?.takeIf { it.model.candidate.ticket == candidate.ticket }?.let {
                lifetime.fadeEnvironment(scene, listOf(it), 1f)
                awaitEntrySceneFrame(scene, workspace = true)
                if (source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
                scene.environmentPresented(it.model.candidate.choice.id, it.geometry)
                scene.markEntryEnvironmentPresented(workspace = true)
                return@LaunchedEffect
            }
            reportEnvironmentTransition("loading", candidate)
            val model = lifetime.preparation.withLock { prepareEnvironment(candidate) }
            prepared = model
            val entryEyeHeight = checkNotNull(snapshotFlow { scene.environmentEyeHeight }.first { it != null })
            ensureActive()
            if (lifetime.closed || scene.content == null || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            val placed = Entity().also { root = it }
            placed.addChild(model.root)
            checkNotNull(placed.components[TransformComponent::class.java]).position = Vector3(0f, entryEyeHeight, 0f)
            placed.components.set(OpacityControllerComponent(0f))
            if (model.lights > 0 && model.initiallyEnabled) scene.useDefaultEnvironmentLighting(false)
            scene.environmentOwner(photo = model.photoSurface != null).addChild(placed)
            val order = EnvironmentDrawOrder(scene, placed, model.renderables).also { drawOrder = it }
            model.root.enabled = model.initiallyEnabled
            val incoming = EnvironmentInstance(placed, order, model,
                checkNotNull(placed.components[OpacityControllerComponent::class.java]),
                indexScenery(model.takeSceneryParts(), scene.owner, placed.convertPositionTo(Vector3.ZERO, scene.owner)))
            ensureActive()
            if (lifetime.closed || scene.content == null || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            // Lifetime owns partially faded candidates too. Cancellation fades them out in the next
            // request instead of abruptly destroying visible pixels in this coroutine's finally.
            lifetime.incoming = incoming
            lifetime.syncLighting(scene)
            root = null; drawOrder = null; prepared = null
            withFrameNanos { }
            withFrameNanos { }
            ensureActive()
            if (lifetime.closed || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            reportEnvironmentTransition("fade_in", candidate)
            lifetime.fadeEnvironment(scene, listOf(incoming), 1f)
            ensureActive()
            if (lifetime.closed || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            awaitEntrySceneFrame(scene, workspace = true)
            ensureActive()
            if (lifetime.closed || source.state.value.candidate?.ticket != candidate.ticket) return@LaunchedEffect
            val previous = lifetime.current
            lifetime.current = incoming
            lifetime.incoming = null
            previous?.close()
            scene.environmentPresented(candidate.choice.id, incoming.geometry)
            source.applied(candidate.ticket)
            scene.markEntryEnvironmentPresented(workspace = true)
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, Events.SPATIAL_ENVIRONMENT, result = "attached",
                fields = mapOf("scene_id" to candidate.choice.id, "models" to model.models.toString(), "lights" to model.lights.toString(),
                    "contact_meshes" to (incoming.geometry?.meshCount ?: 0).toString(),
                    "origin_alignment" to "stage-entry-eye-height", "layer_policy" to "background-draw-order-anchor-v2",
                    "load_policy" to "persistent-stage-passthrough-fade-v1",
                    "attach_elapsed_ms" to (android.os.SystemClock.elapsedRealtime() - startedAt).toString(),
                    "navigation_frame_ready" to scene.presentationReady.toString()))
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            replay?.completed?.complete(false)
            candidate?.let { source.failed(it.ticket) }
            StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, Events.SPATIAL_ENVIRONMENT, result = "load_failed",
                fields = mapOf("scene_id" to candidate?.choice?.id.orEmpty(), "reason" to failure.javaClass.simpleName))
        } finally {
            try { drawOrder?.close(); root?.takeIf { it.valid }?.destroy() }
            finally {
                prepared?.close()
                if (!lifetime.closed) lifetime.syncLighting(scene)
            }
        }
    }
}


/** One Stage notification projection, independent of whether the catalog window is open. */
@Composable
private fun EnvironmentOperationNotifications(scene: ImmersiveScene, environment: WorkspaceEnvironmentState) {
    val placement = scene.modelPlacement.state
    val waiting = when {
        environment.stage == "Generating" -> R.string.photo_environment_generating
        environment.pendingId != null || placement.entryRestoring -> R.string.system_scene_loading
        placement.worldOperation == ModelWorldOperation.CLEARING -> R.string.model_world_clearing
        placement.worldOperation == ModelWorldOperation.SAVING -> R.string.model_world_saving
        placement.worldOperation == ModelWorldOperation.IMPORTING -> R.string.model_world_importing
        placement.worldOperation == ModelWorldOperation.DELETING -> R.string.model_world_deleting
        placement.loading -> R.string.model_placement_loading
        else -> null
    }
    val download=rememberUpdatedState(environment.downloadFraction)
    DisposableEffect(scene, waiting) {
        val notification = waiting?.let { scene.notifications.show(scene.activity.getString(it),
            if (it == R.string.system_scene_loading) scene.activity.getString(R.string.system_scene_wait) else null,
            sceneDownload=download.takeIf { _ -> it==R.string.system_scene_loading }) }
        onDispose { notification?.close() }
    }
    LaunchedEffect(scene, environment.error) {
        environment.error?.let { error ->
            val label = when (error) {
                "network" -> R.string.model_environment_network_error
                "cache" -> R.string.model_environment_cache_error
                "catalog" -> R.string.model_environment_catalog_error
                "save" -> R.string.model_environment_save_error
                "load" -> R.string.model_environment_load_error
                "stage" -> R.string.model_environment_stage_error
                else -> R.string.model_environment_prepare_error
            }
            scene.notifications.show(scene.activity.getString(label), durationMillis = 3600L)
        }
    }
    LaunchedEffect(scene, placement.worldResult) {
        val label = when (placement.worldResult) {
            ModelWorldResult.CLEARED -> R.string.model_world_cleared
            ModelWorldResult.SAVED -> R.string.model_world_saved
            ModelWorldResult.IMPORTED -> R.string.model_world_imported
            ModelWorldResult.DELETED -> R.string.model_world_deleted
            ModelWorldResult.FAILED -> R.string.model_world_failed
            null -> null
        }
        label?.let { scene.notifications.show(scene.activity.getString(it), durationMillis = 2400L) }
    }
    val apertureFailed = scene.passthroughRegionFailed
    LaunchedEffect(scene, apertureFailed) {
        if (apertureFailed) scene.notifications.show(scene.activity.getString(R.string.model_environment_passthrough_error), durationMillis = 3600L)
    }
}
