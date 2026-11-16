package com.zkwz.spatialstudio.windowhost

/** Container-local ordering and casting; never a global pin or a new window family. */
internal data class ModelContainerPolicy(
    val controls: Any,
    val members: Set<Any>,
    val inactiveCasters: Set<Any>,
) {
    /** Keep the controls' relation to free windows; move only their own members behind them. */
    fun arrange(order: List<Any>): List<Any> {
        val anchor=order.indexOf(controls)
        if(anchor<0)return order
        val ahead=order.drop(anchor+1).filter {it in members}
        if(ahead.isEmpty())return order
        val moving=ahead.toHashSet()
        val result=order.filterNot {it in moving}.toMutableList()
        result.addAll(result.indexOf(controls),ahead)
        return result
    }

    fun canCast(source: Any, receiver: Any): Boolean = source !in inactiveCasters &&
        !(receiver==controls && source in members)
}

/** Casting is restored at the same complete endpoint as the shared track fade. */
internal fun shellManagedCasterReady(window: ShellPlannedWindow?, alpha: Float): Boolean =
    window?.interactive==true && window.pose!=null && alpha>=1f
