package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlin.math.roundToInt

/** One capture; only ranges and displacements relative to pickup, never absolute room coordinates. */
internal class ModelDragTrace private constructor(private val target: String, private val source: String,
    private val firstEye: Vector3, private val firstHit: Vector3, private val firstCenter: Vector3, private val firstRoot: Vector3) {
    private val start = System.nanoTime()
    private val rows = ArrayList<String>(8)
    private var batch = 0
    private val last = LongArray(Stream.entries.size)
    private enum class Stream { HIT, MOUSE, SOLVE, WHEEL, ROOT }

    private inline fun sample(stream: Stream, values: () -> String) {
        val us = (System.nanoTime() - start) / 1000
        if (us > 12_000_000 || us > 3_000_000 && us - last[stream.ordinal] < 50_000) return
        last[stream.ordinal] = us
        rows.add("$us ${stream.name} ${values()}")
        if (rows.size == 8) flush("samples")
    }

    fun mark(phase: String, drop: String? = null, dropTarget: String? = null) = flush(phase, drop, dropTarget)

    private fun flush(phase: String, drop: String? = null, dropTarget: String? = null) {
        val fields = linkedMapOf("grab" to start.toString(), "target" to target, "source" to source,
            "batch" to (batch++).toString(), "phase" to phase)
        drop?.let { fields["propDrop"] = it }
        dropTarget?.let { fields["propTarget"] = it }
        rows.forEachIndexed { index, row -> fields["r$index"] = row }
        rows.clear()
        StructuredLog.event(LogLevel.DEBUG, Component.WINDOW_HOST, Events.DESKTOP_DRAG_TRACE, fields = fields)
    }

    fun hit(eye: Vector3, point: Vector3, hand: Vector3?) = sample(Stream.HIT) {
        "${mm(eye,point)} ${mm(eye,hand)} ${offset(firstHit,point)}"
    }
    fun mouse(eye: Vector3, point: Vector3, dx: Float?, dy: Float?) = sample(Stream.MOUSE) {
        "${mm(eye,point)} ${dx ?: "-"} ${dy ?: "-"} ${offset(firstHit,point)}"
    }
    fun solve(eye: Vector3, input: Vector3, targetGrab: Vector3, center: Vector3, depth: ModelSpatialDepth.Sample? = null) = sample(Stream.SOLVE) {
        "${mm(eye,input)} ${mm(eye,targetGrab)} ${mm(eye,center)} ${depth?.let { mm(it.pivot,it.hand) } ?: "-"} ${offset(firstHit,input)} ${offset(firstCenter,center)}"
    }
    fun wheel(units: Float, routed: Boolean) = sample(Stream.WHEEL) { "$units $routed" }
    fun root(eye: Vector3, pose: ShellPose, visibleScale: Float) = sample(Stream.ROOT) {
        val toEye = eye - pose.position
        val front = pose.rotation.rotateVector(Vector3(0f,0f,1f))
        val cosine = Vector3.dot(front,toEye) / toEye.length()
        "${mm(eye,pose.position)} ${mm(firstEye,pose.position)} ${milli(pose.scale)} ${milli(visibleScale)} ${milli(cosine)} ${offset(firstRoot,pose.position)}"
    }

    companion object {
        private fun milli(value: Float) = if (value.isFinite()) (1000f * value).roundToInt().toString() else "-"
        private fun mm(origin: Vector3, point: Vector3?) = point?.let { milli((it-origin).length()) } ?: "-"
        private fun offset(origin: Vector3, point: Vector3) =
            "${milli(point.x-origin.x)},${milli(point.y-origin.y)},${milli(point.z-origin.z)}"
        fun start(kind: InteractionKind, target: String, eye: Vector3, hit: Vector3, pose: ShellPose, hand: Vector3?, center: Vector3 = pose.position): ModelDragTrace? {
            if (!BuildConfig.DEBUG) return null
            val source = when (kind) {
                InteractionKind.DirectPinch -> "near"
                InteractionKind.RayBasedPinch -> "ray"
                InteractionKind.GazePinch -> "gaze"
                InteractionKind.Pointer -> "mouse"
                else -> kind.toString()
            }
            return ModelDragTrace(target, source, eye, hit, center, pose.position).also {
                it.hit(eye,hit,hand); it.root(eye,pose,pose.scale); it.mark("begin")
            }
        }
    }
}
