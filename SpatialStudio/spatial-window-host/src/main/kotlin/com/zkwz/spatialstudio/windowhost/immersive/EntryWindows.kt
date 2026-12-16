package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId

/** Stage-local opening sequence. A window closed during the sequence drops out by identity. */
internal class EntryWindows(private val scene: ImmersiveScene) {
    private val host get() = scene.host
    private var pending: ArrayDeque<WindowId>? = null
    private var poses = emptyMap<WindowId, ShellPose>()
    private var revealing: ModelWindow? = null
    private var fade: EnvironmentFade? = null

    fun pose(id: WindowId) = poses[id]

    private fun prepare(): Boolean {
        val head = scene.placementPose() ?: return false
        val eye = scene.owner.convertPositionFrom(head.position, null)
        val navigation = scene.navigationBar.presentation?.shellPose() ?: return false
        val ids = host.entryWindowIds().filterNot { it in scene.windows }
        val ppm = scene.defaultPixelsPerMeter()
        val occupied = scene.windows.values.filter { !it.minimized && it.placed && it.hasWindowFrame }
            .mapTo(mutableListOf()) { it.shellPose() to it.geometry }
        val stage = scene.stageReference()
        val free = ids.mapNotNull { id ->
            if (id in host.workspace.desktop.state.value.membership) return@mapNotNull null
            val size = host.immersiveWindowSizing(id) ?: return@mapNotNull null
            val memory = host.workspace.presentation(id)
            if (memory != null) {
                val pose = memory.resolve(stage.position, stage.rotation, stage.scale)
                occupied += pose to ModelGeometry(size.width, size.height, 0, size.width / memory.pixelsPerMeter)
                return@mapNotNull null
            }
            val density = ModelWindowPlacement.layoutPixelsPerMeter(ppm, host.immersiveLogicalDensity(id)) /
                host.windowZoomFactor(id)
            id to ModelGeometry(size.width, size.height, 0, size.width / density)
        }
        val orb = navigation.compose(ShellPose(NavigationCardGeometry.local(ShellNavigationBar.OrbCenterPoint)))
        val row = WindowArcPlacement.entryRow(eye, navigation.position, orb.position.y + .20f * navigation.scale,
            free.map { it.second }, occupied)
        poses = free.map { it.first }.zip(row).toMap()
        pending = ArrayDeque(ids)
        return true
    }

    /** Use the shell's drawable loading preview while a Guest waits for its first buffer.
     * A slow client cannot hold up the rest of the workspace. */
    fun present(time: Long): Boolean {
        if (pending == null && !prepare()) return false
        val reduced = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        revealing?.let { window ->
            if (scene.windows[window.id] === window && !window.managed && !window.minimized) {
                // Native panels have no Linux loading preview. Start their fade at the real
                // raster commit so a slow directory listing cannot appear after the props.
                if (window.hostContent != null && !window.currentContentPrepared) return false
                val alpha = if (reduced) 1f else (fade ?: EnvironmentFade(durationMillis = 180L)
                    .also { fade = it }).advance(time)
                scene.scheduler.setAlpha(window.poseTarget, alpha)
                if (alpha < 1f) return false
            }
            revealing = null
            fade = null
        }
        val queue = checkNotNull(pending)
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (id in scene.windows || host.registry.windows.value[id]?.state != WindowState.OPEN) continue
            if (!host.recreateImmersiveEndpoint(id)) {
                host.workspace.entryWindowFailed()
                continue
            }
            val window = scene.windows[id] ?: continue
            if (!window.managed && !window.minimized && window.hasWindowFrame) {
                revealing = window
                if (!reduced) scene.scheduler.setAlpha(window.poseTarget, 0f)
            }
            return false
        }
        poses = emptyMap()
        return true
    }
}
