package com.zkwz.spatialstudio.windowhost

import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Both tracking managers are SDK singletons; a retiring Stage must release its scan before the next starts.
private val roomScan = Mutex()

/** Stage owner of optional room data: aperture depth and a drag-local floor/wall snapshot. */
internal class RoomSensing(private val scene: ImmersiveScene) : AutoCloseable {
    private val mesh = PassthroughRoomDepth()
    private val planes = RoomPlaneSurfaces()
    val propSurfaces: SceneSurfaceSource get() = planes
    private var planeCapture: Job? = null
    // Stage visibility owns frame dispatch. Activity resume and permission only own the scan.
    fun canMeasure() = scene.activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        ContextCompat.checkSelfPermission(scene.activity, PERMISSION) == PackageManager.PERMISSION_GRANTED

    suspend fun measure(query: PassthroughDepthQuery): Float? {
        // A visible opening measurement must not wait for a missing plane in an overlapping grab.
        planeCapture?.cancel()
        return roomScan.withLock {
            try { mesh.measure(query) } finally { stopMeasurement() }
        }
    }
    fun stopMeasurement() { runCatching(mesh::stop) }

    fun beginPropContact() {
        endPropContact()
        if (!canMeasure()) return
        planeCapture = scene.activity.lifecycleScope.launch {
            try {
                roomScan.withLock { planes.capture(scene.owner) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: RuntimeException) {
                StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, "prop_room_planes",
                    result = "unavailable", fields = mapOf("reason" to failure.javaClass.simpleName))
            }
        }
    }

    fun endPropContact() {
        planeCapture?.cancel()
        planeCapture = null
        planes.clear()
    }

    fun pause() { endPropContact(); stopMeasurement() }
    override fun close() = pause()

    companion object {
        const val PERMISSION="com.picovr.permission.SPATIAL_DATA"
    }
}
