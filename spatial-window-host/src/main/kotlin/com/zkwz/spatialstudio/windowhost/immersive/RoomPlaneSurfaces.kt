package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneTrackingManager
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.util.UUID
import kotlin.math.sqrt

/** Main-thread, drag-local snapshot. Only the SDK callback crosses threads, via its own acquisition channel. */
internal class RoomPlaneSurfaces : SceneSurfaceSource {
    private class Patch(val id: UUID, val face: SceneFace, val triangles: List<Triangle>)
    private class Triangle(val a: Vector3, val normal: Vector3, val uAxis: Vector3, val vAxis: Vector3)
    private val patches = ArrayList<Patch>()
    override fun ready(face: SceneFace) = patches.any { it.face == face }

    suspend fun capture(owner: Entity) {
        val updates = Channel<AnchorUpdate<PlaneAnchor>>(Channel.UNLIMITED)
        val subscription = PlaneTrackingManager.subscribeAnchorUpdate { updates.trySend(it) }
        try {
            PlaneTrackingManager.start()
            try {
                // loadAllAnchors returns empty while starting. Issue just one bulk query per grab.
                while (PlaneTrackingManager.state != TrackingState.RUNNING) delay(50L)
                val task = currentCoroutineContext()
                val anchors = PlaneTrackingManager.loadAllAnchors()
                task.ensureActive()
                for (anchor in anchors) replace(anchor, owner)
                // Other walls may appear later than the floor. Keep updates only for the
                // active grab; release or a competing opening measurement cancels capture.
                for (event in updates) {
                    task.ensureActive()
                    if (event.event == AnchorUpdate.Event.REMOVED) remove(event.anchor.anchorUUID)
                    else replace(event.anchor, owner)
                }
            } finally {
                PlaneTrackingManager.stop()
            }
        } finally {
            updates.cancel()
            subscription.cancel()
        }
    }

    private fun remove(id: UUID) {
        val index = patches.indexOfFirst { it.id == id }
        if (index >= 0) patches.removeAt(index)
    }

    fun clear() = patches.clear()

    private fun replace(anchor: PlaneAnchor, owner: Entity) {
        val id = anchor.anchorUUID
        remove(id)
        val face = when (anchor.semantics) {
            SemanticLabelType.FLOOR -> SceneFace.FLOOR
            SemanticLabelType.WALL -> SceneFace.WALL
            else -> return
        }
        val indices = anchor.indices
        if (indices.isEmpty()) return
        // Vertices are anchor-local metres. The reported pose maps them to Stage; convert once
        // to the same owner space as ShellPose rather than assuming the Stage origin is the floor.
        val transform = owner.convertTransformFrom(anchor.transform, null)
        val rotation = transform.rotation.toQuat()
        val vertices = anchor.vertices.map { transform.position + rotation.rotateVector(it * transform.scale) }
        val triangles = ArrayList<Triangle>(indices.size / 3)
        for (i in indices.indices step 3) {
            val a = vertices[indices[i]]
            val ab = vertices[indices[i + 1]] - a
            val ac = vertices[indices[i + 2]] - a
            val n = cross(ab, ac)
            val area2 = dot(n, n)
            if (area2 == 0f) continue
            triangles.add(Triangle(a, n / sqrt(area2), cross(ac, n) / area2, cross(n, ab) / area2))
        }
        if (triangles.isNotEmpty()) patches.add(Patch(id, face, triangles))
    }

    override fun hit(face: SceneFace, origin: Vector3, direction: Vector3, distance: Float): SceneSurfaceHit? {
        var nearest = distance
        var normal: Vector3? = null
        for (p in patches.indices) {
            val patch = patches[p]
            if (patch.face != face) continue
            for (i in patch.triangles.indices) {
                val tri = patch.triangles[i]
                val n = tri.normal
                val angle = dot(n, direction)
                if (angle == 0f) continue
                val dx = origin.x - tri.a.x
                val dy = origin.y - tri.a.y
                val dz = origin.z - tri.a.z
                val t = -(dx * n.x + dy * n.y + dz * n.z) / angle
                if (!(t >= 0f && t <= nearest)) continue
                val x = dx + t * direction.x
                val y = dy + t * direction.y
                val z = dz + t * direction.z
                val u = x * tri.uAxis.x + y * tri.uAxis.y + z * tri.uAxis.z
                val v = x * tri.vAxis.x + y * tri.vAxis.y + z * tri.vAxis.z
                if (u >= 0f && v >= 0f && u + v <= 1f) {
                    nearest = t
                    normal = n
                }
            }
        }
        val n = normal ?: return null
        val flip = if (face == SceneFace.FLOOR) n.y < 0f else dot(n, direction) > 0f
        return SceneSurfaceHit(origin + direction * nearest, if (flip) -n else n)
    }

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x,
    )
}
