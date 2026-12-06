package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.SortAsUIElementComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

/** Background groups use an invisible sort reference; the visible scenery never moves. */
internal class EnvironmentDrawOrder(private val scene: ImmersiveScene, private val root: Entity,
    renderables: List<Entity>, private val featherBand: Boolean = false) : AutoCloseable {
    private data class Member(val entity: Entity, val order: Int)
    private data class Anchor(val transform: TransformComponent, val reference: Vector3)
    private val anchors = mutableListOf<Anchor>()
    private var registration: AutoCloseable? = null
    private var lastViewer: Vector3? = null
    private var minimumDistance = 0f
    private var lastForeground = 0f
    private var closed = false

    init {
        val groups = linkedMapOf<Any, MutableList<Member>>()
        renderables.forEach { entity ->
            val authored = entity.components[DrawOrderGroupComponent::class.java]?.takeIf { it.drawOrderGroup.isValid() }
            val key: Any = authored?.drawOrderGroup ?: entity
            groups.getOrPut(key) { mutableListOf() }.add(Member(entity, authored?.order ?: 0))
        }
        groups.forEach { (key, members) ->
            val ordered = members.sortedBy { it.order }
            val first = ordered.first().entity
            // Authored groups sort around their first member; ordinary models use visual bounds.
            val bounds = if (key !is DrawOrderGroup) first.getVisualBounds(root, recursive = false) else null
            val reference = if (bounds != null && !bounds.isEmpty()) bounds.center else first.convertPositionTo(Vector3.ZERO, root)
            check(reference.x.isFinite() && reference.y.isFinite() && reference.z.isFinite())
            val group = DrawOrderGroup.create()
            check(group.isValid())
            val anchor = Entity()
            root.addChild(anchor)
            val transform = checkNotNull(anchor.components[TransformComponent::class.java])
            transform.position = Vector3(0f, 0f, -1024f)
            // A valid ModelComponent is required by DrawOrderGroupSortingSystem. Zero opacity
            // removes the marker's pixels, while its Entity remains the group's distance reference.
            anchor.components.set(ModelComponent(scene.resources.previewMesh, scene.resources.loadingPreviewMaterial))
            anchor.components.set(OpacityControllerComponent(0f))
            anchor.components.set(DrawOrderGroupComponent(group, 0))
            anchors += Anchor(transform, reference)
            ordered.forEachIndexed { index, member ->
                member.entity.components.remove(SortAsUIElementComponent::class.java)
                member.entity.components.set(DrawOrderGroupComponent(group, index + 1))
            }
        }
        registration = scene.registerEnvironmentDrawOrder(this)
    }

    fun sync(viewer: Vector3, windowDistance: Float) {
        if (closed || !root.valid) return
        val localViewer = root.convertPositionFrom(viewer, scene.owner)
        // Reverse triangle inequality guarantees that every existing anchor is still beyond
        // every window. Ordinary head movement needs no per-model transform writes.
        val previous = lastViewer
        val foreground = maxOf(windowDistance, ModelWindowLimits.MAX_DISTANCE_M)
        if (previous != null) {
            val motion = distance(localViewer, previous)
            if (featherBand) {
                if (motion + abs(foreground - lastForeground) < 2f) return
            } else if (minimumDistance - motion > foreground + 10f) return
        }
        lastForeground = foreground
        var minimum = Float.POSITIVE_INFINITY
        anchors.forEach { anchor ->
            // Keep the coverage band between scenery (>10 m of margin) and workspace objects.
            val target = if (featherBand) foreground + 6f else foreground + 20f + distance(localViewer, anchor.reference)
            anchor.transform.position = localViewer + Vector3(0f, 0f, -target)
            minimum = minOf(minimum, target)
        }
        minimumDistance = minimum
        lastViewer = localViewer
    }

    override fun close() {
        if (closed) return
        closed = true
        registration?.close(); registration = null
        // Anchor Entities are children of the environment root and die with that root.
        anchors.clear(); lastViewer = null
    }

    private fun distance(a: Vector3, b: Vector3): Float {
        val d = a - b
        return sqrt(d.x * d.x + d.y * d.y + d.z * d.z)
    }
}
