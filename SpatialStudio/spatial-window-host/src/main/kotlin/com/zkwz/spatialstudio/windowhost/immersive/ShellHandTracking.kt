package com.zkwz.spatialstudio.windowhost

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
    private var provider = HandTrackingProvider()
    @Volatile private var samples: Samples? = null
    private var permissionDenied = false
    val support get() = provider.supportState
    fun start() {
        if (samples != null) return
        val current = Samples { owner, sample -> if (samples === owner) traceSink?.invoke(sample) }
        samples = current
        permissionDenied = false
        provider.addListener(current.listener)
        try { provider.start() }
        catch (_: SecurityException) {
            permissionDenied = true
            provider.removeListener(current.listener)
            samples = null
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
                com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "shell_hand_tracking", result = "permission_denied")
        }
    }
    /** A user-started drawing reuses the Stage subscription; recover a stopped provider,
     * not an ordinary interval with both hands outside its view. */
    fun resumeForDrawing(permissionJustGranted:Boolean=false) {
        if(permissionJustGranted) {
            // The old native provider was created before runtime authorization. Retire its
            // listener and start exactly one new provider with the authorized process state.
            stop()
            provider=HandTrackingProvider()
        } else if(samples!=null && (provider.state!=DataProvider.State.STARTED || samples?.latest==null))stop()
        start()
    }
    fun stop() {
        val current = samples ?: return
        samples = null
        provider.removeListener(current.listener)
        provider.stop()
    }
    fun latest(now: Long): Sample? {
        if (provider.state != DataProvider.State.STARTED || support != DataProvider.SupportState.SUPPORTED) return null
        return samples?.latest?.takeIf { now - it.receivedAt <= SAMPLE_TIMEOUT_NS }
    }
    fun needsPermission() = permissionDenied || support == DataProvider.SupportState.WITHOUT_PERMISSION
    fun status(): Map<String, String> = mapOf(
        "state" to provider.state.name, "support" to support.name,
        "active" to (samples != null).toString(), "fresh" to (latest(java.lang.System.nanoTime()) != null).toString())
    override fun close() = stop()
    companion object {
        const val PERMISSION="com.picovr.permission.HAND_TRACKING"
        const val SAMPLE_TIMEOUT_NS = 150_000_000L
    }
}
