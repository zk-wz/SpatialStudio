package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.pico.spatial.sense.world.WorldTrackingManager
import com.pico.spatial.sense.world.WorldTrackingResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID

/** Passthrough opening measurement is the only remaining consumer of live room data. */
internal class RoomSensing(private val scene: ImmersiveScene) : AutoCloseable {
    private val mesh = PassthroughRoomDepth()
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
        return mesh.measure(query)
    }
    fun stopMeasurement() { runCatching(mesh::stop) }
    fun resume() { retireAnchors() }
    fun pause() { stopMeasurement(); retirement?.cancel(); retirement = null }
    override fun close() = pause()

    companion object {
        const val PERMISSION="com.picovr.permission.SPATIAL_DATA"
        private const val RETIRED = "retire:"
    }
}
