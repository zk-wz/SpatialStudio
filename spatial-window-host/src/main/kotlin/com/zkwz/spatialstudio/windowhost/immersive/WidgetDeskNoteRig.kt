package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.AssetBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Both actions belong to the visible skeleton's one bound clip. */
internal class WidgetDeskNoteAssets private constructor(private val bundle: AssetBundle) : AutoCloseable {
    fun create(): Entity = bundle.loadModel(SCENE)
    override fun close() {
        try { bundle.releaseModel(SCENE) } finally { bundle.close() }
    }

    companion object {
        private const val SCENE = "Scenes/DeskNote"
        suspend fun load(): WidgetDeskNoteAssets {
            var pending: AssetBundle? = null
            var prepared: WidgetDeskNoteAssets? = null
            return try {
                withContext(Dispatchers.IO) {
                    val bundle = AssetBundle.load("asset://models/DeskNote/DeskNote.bundle").also { pending = it }
                    bundle.preloadModel(SCENE)
                    WidgetDeskNoteAssets(bundle).also { prepared = it; pending = null }
                }.also { prepared = null }
            } finally { prepared?.close(); pending?.close() }
        }
    }
}

// Some importers name the sole bound clip after the skeleton. Never guess among multiple clips.
private fun Array<AnimationResource>.boundClip(name: String): AnimationResource? =
    firstOrNull { it.getName() == name } ?: singleOrNull()

/** Live rendered skin; the logical collider never inherits the spring or animated bounds. */
internal class WidgetDeskNoteRig private constructor(val back: Entity, val cover: Entity, private val tracks: List<Track>) : AutoCloseable {
    private class Track(private val target: Entity, playback: AnimationResource) {
        private val once = lazy(LazyThreadSafetyMode.NONE) { playback.repeat(0) }
        private var player: AnimationPlaybackController? = null
        private var sectionSeconds = 0f

        fun sample(isTear: Boolean, phase: Float) {
            val controller = player ?: target.playAnimation(once.value).also {
                player = it
                check(it.valid)
                it.pause()
                // BookPlayback contains the two original one-second intervals, in order.
                sectionSeconds = it.getDuration() * .5f
                check(sectionSeconds > 0f)
            }
            controller.setTime(((if (isTear) 1f else 0f) + phase) * sectionSeconds)
        }

        private fun stop() {
            player?.let { if (it.valid) it.stop(); it.close() }
            player = null
        }
        fun release() { stop(); if (once.isInitialized()) once.value.close() }
    }

    fun sample(tear: Boolean, phase: Float) { tracks.forEach { it.sample(tear, phase) } }
    override fun close() { tracks.forEach { it.release() } }

    companion object {
        fun bind(loaded: Entity): WidgetDeskNoteRig {
            val scope = loaded.getChildren().single()
            val roots = scope.getChildren()
            check(roots.size == 3 && roots.map { it.getName() }.toSet() ==
                setOf("DeskNoteGlass", "DeskNoteRig", "DeskNote_TearOffPaper"))
            val rig = roots.single { it.getName() == "DeskNoteRig" }
            val back = rig.getChildren().single { it.getName() == "BackPanel" }
            val cover = rig.getChildren().single { it.getName() == "Cover" }
            val tracks = loaded.findSkeletonRootEntity(true).map { target ->
                Track(target, target.getAnimationResources().boundClip("BookPlayback")
                    ?: error("DeskNote bound BookPlayback animation unavailable"))
            }
            check(tracks.isNotEmpty())
            val result = WidgetDeskNoteRig(back, cover, tracks)
            try { result.sample(false, 0f); return result }
            catch (failure: Throwable) { result.close(); throw failure }
        }

    }
}
