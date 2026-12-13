package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.roundToInt

internal fun windowZoomScale(percent: Int) = (100 + percent) / 100f

internal class WindowDisplayZoom(initial: Int? = null) {
    private var selection by mutableStateOf(initial)
    val active get() = selection != null
    val percent get() = selection ?: 0
    val factor get() = windowZoomScale(percent)
    fun select(percent: Int) { selection = percent }
}

/** Activity-local PICO frame. Retain the unrounded basis across platform size limits. */
internal class SharedNativeZoom(private val activity: Activity, private val host: SpatialWindowHost,
    private val id: WindowId, private val edge: Int) {
    private var baseline = IntSize.Zero
    private var target = IntSize.Zero
    val percent get() = host.windowZoomPercent(id)
    fun select(value: Int) = host.selectWindowZoom(id, value, sharedNative = this)

    @Composable
    fun bodyDensity(): Density {
        val density = LocalDensity.current
        return Density(density.density * host.windowZoomFactor(id), density.fontScale)
    }

    fun initialSize(size: IntSize): IntSize {
        baseline = size
        return frame(host.windowZoomFactor(id)).also { target = it.container }.content
    }

    private fun frame(factor: Float) = framedContentSize((baseline.width * factor).roundToInt(),
        (baseline.height * factor).roundToInt(), edge)

    fun resize(oldFactor: Float, factor: Float): Boolean {
        val root = activity.window.decorView
        val actual = IntSize(root.width, root.height)
        if (actual != target) {
            baseline = IntSize(((actual.width - 2 * edge) / oldFactor).roundToInt(),
                ((actual.height - 2 * edge) / oldFactor).roundToInt())
        }
        val next = frame(factor).container
        if (!host.resizeSharedNative(activity, id, next)) return false
        target = next
        return true
    }
}
