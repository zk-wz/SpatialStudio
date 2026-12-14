package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider

/** One Stage subscription. A retired listener can only update its own retired Samples instance. */
internal class ShellHandTracking : AutoCloseable {
    data class Sample(val data: HandTrackingData, val receivedAt: Long)
    @Volatile var traceSink: ((Sample) -> Unit)? = null
    private class Samples(private val publish: (Samples, Sample) -> Unit) {
        @Volatile var latest: Sample? = null
        val listener = DataProvider.DataListener<HandTrackingData> {
            val sample = Sample(it, java.lang.System.nanoTime())
            latest = sample
            publish(this, sample)
        }
    }
    private var provider: HandTrackingProvider? = null
    @Volatile private var samples: Samples? = null
    var permissionRequired by mutableStateOf(true)
        private set
    val support get() = provider?.supportState

    /** A grant starts a fresh native subscription. Never leave a pre-grant provider pending. */
    fun resume(granted: Boolean) {
        permissionRequired = !granted
        if (!granted) {
            stop()
            return
        }
        if (provider?.state == DataProvider.State.STOPPED || support == DataProvider.SupportState.WITHOUT_PERMISSION) stop()
        if (provider != null) return
        val provider = HandTrackingProvider()
        this.provider = provider
        val current = Samples { owner, sample -> if (samples === owner) traceSink?.invoke(sample) }
        samples = current
        provider.addListener(current.listener)
        try { provider.start() }
        catch (_: SecurityException) {
            permissionRequired = true
            stop()
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
                com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "shell_hand_tracking", result = "permission_denied")
        }
    }
    /** A user-started drawing reuses the Stage subscription; recover a stopped provider,
     * not an ordinary interval with both hands outside its view. */
    fun resumeForDrawing() {
        if (provider?.state != DataProvider.State.STARTED || samples?.latest == null) stop()
        resume(!permissionRequired)
    }
    fun stop() {
        val provider = provider ?: return
        val current = samples ?: return
        samples = null
        this.provider = null
        provider.removeListener(current.listener)
        provider.stop()
    }
    fun latest(now: Long): Sample? {
        if (provider?.state != DataProvider.State.STARTED || support != DataProvider.SupportState.SUPPORTED) return null
        return samples?.latest?.takeIf { now - it.receivedAt <= SAMPLE_TIMEOUT_NS }
    }
    fun needsPermission() = permissionRequired || support == DataProvider.SupportState.WITHOUT_PERMISSION
    fun status(): Map<String, String> = mapOf(
        "state" to (provider?.state?.name ?: "STOPPED"),
        "support" to (support?.name ?: if (permissionRequired) "WITHOUT_PERMISSION" else "NONE"),
        "granted" to (!permissionRequired).toString(),
        "active" to (samples != null).toString(), "fresh" to (latest(java.lang.System.nanoTime()) != null).toString())
    override fun close() = stop()
    companion object {
        const val PERMISSION="com.picovr.permission.HAND_TRACKING"
        const val SAMPLE_TIMEOUT_NS = 150_000_000L
    }
}
