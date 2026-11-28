package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.AssetBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Both actions belong to the visible skeleton's one bound clip. */
internal class WidgetDeskNoteAssets private constructor(private val bundle: AssetBundle) : AutoCloseable {
    fun create(): Entity = bundle.loadModel(SCENE)
    private var coverMesh: DeskNoteCoverTriangles? = null
    fun coverHit(rig: Entity): DeskNoteCoverHit {
        val cover = rig.getChildren().single { it.getName() == "Cover" }
        val skin = cover.findSkinnedMeshEntity(true).single()
        val geometry = coverMesh ?: skin.components.get<ModelComponent>()!!.mesh.let {
            DeskNoteCoverTriangles(it.getPositions(), it.getTriangleIndices()).also { triangles -> coverMesh = triangles }
        }
        return DeskNoteCoverHit(skin, geometry)
    }
    override fun close() {
        try { bundle.releaseModel(SCENE) } finally { bundle.close() }
    }

    companion object {
        private const val SCENE = "Scenes/DeskNote"
        suspend fun load(): WidgetDeskNoteAssets = withContext(Dispatchers.IO) {
            val bundle = AssetBundle.load("asset://models/DeskNote/DeskNote.bundle")
            try {
                bundle.preloadModel(SCENE)
                WidgetDeskNoteAssets(bundle)
            } catch (failure: Throwable) {
                bundle.close()
                throw failure
            }
        }
    }
}

// Some importers name the sole bound clip after the skeleton. Never guess among multiple clips.
private fun Array<AnimationResource>.boundClip(name: String): AnimationResource? =
    firstOrNull { it.getName() == name } ?: singleOrNull()

/** Live rendered skin; the logical collider never inherits the spring or animated bounds. */
internal class WidgetDeskNoteRig private constructor(val back: Entity, private val tracks: List<Track>,
    private val glass: AutoCloseable, val coverHit: DeskNoteCoverHit?) : AutoCloseable {
    private class Track(private val target: Entity, playback: AnimationResource) {
        private val once = lazy(LazyThreadSafetyMode.NONE) { playback.repeat(0) }
        private var player: AnimationPlaybackController? = null
        var sectionSeconds = 0f
            private set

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

    val hoverSeconds get() = tracks.maxOf { it.sectionSeconds }
    fun sample(tear: Boolean, phase: Float) { tracks.forEach { it.sample(tear, phase) } }
    override fun close() { tracks.forEach { it.release() }; glass.close() }

    companion object {
        fun bind(loaded: Entity, assets: WidgetDeskNoteAssets, glass: DeskNoteGlass, pickCover: Boolean = false): WidgetDeskNoteRig {
            val scope = loaded.getChildren().single()
            val roots = scope.getChildren()
            check(roots.size == 3 && roots.map { it.getName() }.toSet() ==
                setOf("DeskNoteGlass", "DeskNoteRig", "DeskNote_TearOffPaper"))
            val rig = roots.single { it.getName() == "DeskNoteRig" }
            val back = rig.getChildren().single { it.getName() == "BackPanel" }
            val tracks = loaded.findSkeletonRootEntity(true).map { target ->
                Track(target, target.getAnimationResources().boundClip("BookPlayback")
                    ?: error("DeskNote bound BookPlayback animation unavailable"))
            }
            check(tracks.isNotEmpty())
            val cover = if (pickCover) assets.coverHit(rig) else null
            val result = WidgetDeskNoteRig(back, tracks, glass.bind(loaded), cover)
            try { result.sample(false, 0f); return result }
            catch (failure: Throwable) { result.close(); throw failure }
        }
    }
}
