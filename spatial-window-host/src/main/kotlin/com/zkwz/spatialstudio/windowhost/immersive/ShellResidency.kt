package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId

internal enum class ShellResidencyState { VISIBLE, WARM, PARKED }
internal enum class ShellParkReason { WARM_LIMIT, REPAIR }
internal enum class ShellResidencyProtection { CAPTURE, MODAL_IME, GUEST_DRAG, CONTENT_PREPARATION, MOTION, SCREENSHOT, MEDIA_PLAYBACK, FOCUS_SHELF }
internal interface ShellResidencyPort {
    fun hidden(id: WindowId): Boolean
    fun protections(id: WindowId): Int
    fun restore(id: WindowId): Boolean
    fun park(id: WindowId, reason: ShellParkReason): Boolean
}

/** Cold IDs live only in desktop/registry indices. Frame work visits actual resident endpoints only. */
internal class ShellResidency(private val port: ShellResidencyPort) {
    private class Resident(var state: ShellResidencyState, var protection: Int = 0)
    private val resident = LinkedHashMap<WindowId, Resident>()
    private val derivedHidden=HashSet<WindowId>()
    // Actual hide order, including temporarily protected endpoints. A replan is not a presentation.
    private val hiddenByAge = LinkedHashSet<WindowId>()
    private val failed = LinkedHashSet<WindowId>()
    val residentCount get() = resident.size
    val failures: Set<WindowId> get() = failed
    fun state(id: WindowId) = resident[id]?.state ?: ShellResidencyState.PARKED
    fun protection(id: WindowId) = resident[id]?.protection ?: 0
    fun opened(id: WindowId) { resident.putIfAbsent(id, Resident(ShellResidencyState.VISIBLE)); failed.remove(id) }
    private fun retired(id: WindowId) { resident.remove(id); hiddenByAge.remove(id) }
    fun closed(id: WindowId) { retired(id); failed.remove(id);derivedHidden.remove(id) }
    fun park(id: WindowId): Boolean {
        if(port.protections(id)!=0)return false
        if(!port.park(id, ShellParkReason.REPAIR)) {failed+=id;return false}
        retired(id);failed.remove(id)
        return true
    }
    fun setDerivedHidden(id: WindowId,hidden: Boolean) {if(hidden)derivedHidden+=id else derivedHidden-=id}
    private fun hidden(id: WindowId)=id in derivedHidden || port.hidden(id)

    fun target(plan: ShellDesktopPlan) {
        failed.clear()
        val candidates = (plan.windows as? ShellProjectedWindows)?.projected?.values ?: plan.windows.values
        for (window in candidates) {
            if (!window.interactive || window.pose == null || window.id in resident) continue
            if (port.restore(window.id)) opened(window.id) else failed += window.id
        }
    }
    fun tick(parkBudget: Int = Int.MAX_VALUE) {
        // Publish can precede the real hide, and the previous frame can still carry the exit fade's
        // MOTION bit. Always decide the ordinary quota from this frame's visibility and protection.
        var ordinary = 0
        for ((id, value) in resident) {
            value.protection = port.protections(id)
            if (hidden(id)) {
                if (value.state != ShellResidencyState.WARM) {
                    hiddenByAge.add(id)
                    value.state = ShellResidencyState.WARM
                }
                if (value.protection == 0 && id !in failed) ordinary++
            } else if (value.state != ShellResidencyState.VISIBLE) {
                hiddenByAge.remove(id)
                value.state = ShellResidencyState.VISIBLE
            }
        }
        var remaining = minOf(parkBudget, ordinary - WARM_LIMIT)
        if (remaining <= 0) return
        val iterator = hiddenByAge.iterator()
        while (remaining > 0 && iterator.hasNext()) {
            val id = iterator.next()
            if (resident.getValue(id).protection != 0 || id in failed) continue
            remaining--
            if (port.park(id, ShellParkReason.WARM_LIMIT)) {
                iterator.remove()
                resident.remove(id)
            } else failed += id
        }
    }
    fun snapshot(): Map<WindowId, Pair<ShellResidencyState, Int>> = resident.mapValues { it.value.state to it.value.protection }
    fun clear() { resident.clear(); hiddenByAge.clear(); failed.clear();derivedHidden.clear() }

    private companion object {
        const val WARM_LIMIT = 2
    }
}
