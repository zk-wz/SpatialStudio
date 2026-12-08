package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.pico.spatial.sense.world.WorldTrackingManager
import com.pico.spatial.sense.world.WorldTrackingResult
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

// Both tracking managers are SDK singletons; a retiring Stage must release its scan before the next starts.
private val roomScan = Mutex()

/** Stage owner of optional room data: aperture depth and a drag-local floor/wall snapshot. */
internal class RoomSensing(private val scene: ImmersiveScene) : AutoCloseable {
    private val mesh = PassthroughRoomDepth()
    private val planes = RoomPlaneSurfaces()
    val propSurfaces: SceneSurfaceSource get() = planes
    private var planeCapture: Job? = null
    private var retirement: Job? = null
    private val legacy = scene.activity.getSharedPreferences("room-anchor-bindings",Context.MODE_PRIVATE)

    init {
        // Throw away the old object keys and offsets even if permission to delete the SDK anchors
        // has been revoked. Retain only deletion receipts until the device acknowledges them.
        val old = legacy.all.filterKeys { !it.startsWith(RETIRED) }
        if (old.isNotEmpty()) {
            val edit = legacy.edit()
            for ((key,value) in old) edit.remove(key).putBoolean(RETIRED + (value as String).substringBefore('|'),true)
            edit.apply()
        }
        retireAnchors()
    }
    private fun retireAnchors() {
        if (retirement?.isActive == true || legacy.all.isEmpty() || ContextCompat.checkSelfPermission(scene.activity,
                PERMISSION) != PackageManager.PERMISSION_GRANTED) return
        retirement = scene.activity.lifecycleScope.launch {
            for (key in legacy.all.keys) {
                try {
                    val result = WorldTrackingManager.removeAnchor(UUID.fromString(key.removePrefix(RETIRED)))
                    if (result is WorldTrackingResult.Success || result is WorldTrackingResult.Error && result.errorCode == -7)
                        legacy.edit().remove(key).apply()
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* Keep this deletion receipt for the next authorized session. */ }
            }
        }
    }
    // Stage visibility owns frame dispatch. Activity resume and permission only own the scan.
    fun canMeasure() = scene.activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        ContextCompat.checkSelfPermission(scene.activity, PERMISSION) == PackageManager.PERMISSION_GRANTED

    suspend fun measure(query: PassthroughDepthQuery): Float? {
        retireAnchors()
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

    fun resume() { retireAnchors() }
    fun pause() { endPropContact(); stopMeasurement(); retirement?.cancel(); retirement = null }
    override fun close() = pause()

    companion object {
        const val PERMISSION="com.picovr.permission.SPATIAL_DATA"
        private const val RETIRED = "retire:"
    }
}
