package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.min

internal object ShellFocusRack {
    const val VISIBLE_TASKS = 3
    const val WIDTH_M = .42f
    const val HEIGHT_M = .30f
    const val GAP_M = .04f

    fun background(plan: ShellDesktopPlan) = plan.topology.tasks.filterNot { it.id == plan.topology.activeTask }
    fun offset(count: Int, requested: Int) = requested.coerceIn(0, ((count - 1).coerceAtLeast(0) / VISIBLE_TASKS) * VISIBLE_TASKS)

    /** Rack shares the fixed reading frame, not a live head or gaze pose. */
    fun pose(plan: ShellDesktopPlan, index: Int): ShellPose {
        val projected = (plan.windows as? ShellProjectedWindows)?.projected?.values ?: plan.windows.values
        val left = projected.filter { it.interactive }.minOfOrNull { it.rect.left }?.toFloat()
            ?: (-ShellDesktopDefaults.FOCUS_WIDTH_M / 2).toFloat()
        return plan.reference.compose(ShellPose(Vector3(left - WIDTH_M / 2 - .16f,
            (VISIBLE_TASKS - 1) * (HEIGHT_M + GAP_M) / 2 - index * (HEIGHT_M + GAP_M), .04f)))
    }

    data class Member(val position: Vector3, val widthM: Float, val heightM: Float)
    fun member(count: Int, index: Int, widthM: Float, heightM: Float): Member {
        val columns = min(2, count.coerceAtLeast(1))
        val rows = (count + columns - 1) / columns
        val cellWidth = .38f / columns
        val cellHeight = .18f / rows.coerceAtLeast(1)
        val scale = min((cellWidth - .01f) / widthM, (cellHeight - .01f) / heightM)
        return Member(Vector3((index % columns + .5f) * cellWidth - .19f,
            .09f - (index / columns + .5f) * cellHeight, .006f), widthM * scale, heightM * scale)
    }

    fun task(plan: ShellDesktopPlan, id: WindowId): ShellTask? =
        (plan.topology.membership[id] as? ShellMembership.Focus)?.task?.let { taskId ->
            plan.topology.tasks.firstOrNull { it.id == taskId }
        }
}
