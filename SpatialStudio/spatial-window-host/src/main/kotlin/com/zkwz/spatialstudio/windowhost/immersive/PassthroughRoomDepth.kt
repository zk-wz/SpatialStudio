package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

internal data class PassthroughDepthQuery(
    val eye: Vector3,
    val planeOrigin: Vector3,
    val planeForward: Vector3,
    val samples: List<Vector3>,
)

/** A Stage-local scan lease. Room geometry is used only by the in-flight estimate. */
internal class PassthroughRoomDepth {
    private val updates = Channel<Unit>(Channel.CONFLATED)
    private val requests = Mutex()
    private var subscription: Cancellable? = null

    suspend fun measure(query: PassthroughDepthQuery): Float? {
        if (subscription == null) {
            val listener = MeshTrackingManager.subscribeAnchorUpdate { updates.trySend(Unit) }
            try {
                MeshTrackingManager.start()
                subscription = listener
            } catch (failure: Exception) {
                listener.cancel()
                throw failure
            }
        }
        return withTimeoutOrNull(1_500L) {
            var depth: Float? = null
            while (depth == null) {
                if (MeshTrackingManager.state == TrackingState.RUNNING) {
                    val anchors = requests.withLock { MeshTrackingManager.loadAllAnchors() }
                    depth = withContext(Dispatchers.Default) { nearestSurface(query, anchors) }
                }
                if (depth == null) withTimeoutOrNull(200L) { updates.receive() }
            }
            depth
        }
    }

    fun stop() {
        val previous = subscription ?: return
        subscription = null
        try {
            MeshTrackingManager.stop()
        } finally {
            previous.cancel()
        }
    }

    private suspend fun nearestSurface(query: PassthroughDepthQuery, anchors: Array<MeshAnchor>): Float? {
        val rays = query.samples.map { it - query.eye }
        val nearest = FloatArray(rays.size) { Float.POSITIVE_INFINITY }
        val task = currentCoroutineContext()
        for (anchor in anchors) {
            task.ensureActive()
            val pose = anchor.transform
            val inverse = pose.rotation.toQuat().conjugate()
            val eye = inverse.rotateVector(query.eye - pose.position)
            val directions = rays.map(inverse::rotateVector)
            val vertices = anchor.vertices
            val indices = anchor.indices
            for (index in indices.indices step 3) {
                if (index % 768 == 0) task.ensureActive()
                val start = vertices[indices[index]]
                val edgeA = vertices[indices[index + 1]] - start
                val edgeB = vertices[indices[index + 2]] - start
                val fromVertex = eye - start
                val edgeCross = cross(fromVertex, edgeA)
                val plane = dot(edgeB, edgeCross)
                for (ray in directions.indices) {
                    val direction = directions[ray]
                    val normal = cross(direction, edgeB)
                    val determinant = dot(edgeA, normal)
                    if (abs(determinant) < 1e-7f) continue
                    val t = plane / determinant
                    if (t <= 0f || t >= nearest[ray]) continue
                    val u = dot(fromVertex, normal) / determinant
                    if (u < 0f || u > 1f) continue
                    val v = dot(direction, edgeCross) / determinant
                    if (v < 0f || u + v > 1f) continue
                    nearest[ray] = t
                }
            }
        }
        if (!nearest.all { it.isFinite() }) return null
        val eyeDepth = dot(query.eye - query.planeOrigin, query.planeForward)
        return rays.indices.minOf { eyeDepth + nearest[it] * dot(rays[it], query.planeForward) }
    }

    private fun dot(first: Vector3, second: Vector3) =
        first.x * second.x + first.y * second.y + first.z * second.z

    private fun cross(first: Vector3, second: Vector3) = Vector3(
        first.y * second.z - first.z * second.y,
        first.z * second.x - first.x * second.z,
        first.x * second.y - first.y * second.x,
    )
}
