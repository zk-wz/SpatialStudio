package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId

internal enum class ShellResidencyState { VISIBLE, WARM, PARKED }
internal enum class ShellResidencyProtection { CAPTURE, MODAL_IME, GUEST_DRAG, CONTENT_PREPARATION, MOTION, SCREENSHOT, MEDIA_PLAYBACK, FOCUS_SHELF }
internal interface ShellResidencyPort {
    fun hidden(id: WindowId): Boolean
    fun protections(id: WindowId): Int
    fun restore(id: WindowId): Boolean
    fun park(id: WindowId): Boolean
}

/** Cold IDs live only in desktop/registry indices. Frame work visits actual resident endpoints only. */
internal class ShellResidency(private val port: ShellResidencyPort) {
    private class Resident(var state: ShellResidencyState, var protection: Int = 0)
    private val resident = LinkedHashMap<WindowId, Resident>()
    private val derivedHidden=HashSet<WindowId>()
    private var visible: Set<WindowId> = emptySet()
    private val warm = LinkedHashSet<WindowId>()
    private val failed = LinkedHashSet<WindowId>()
    val residentCount get() = resident.size
    val failures: Set<WindowId> get() = failed
    fun state(id: WindowId) = resident[id]?.state ?: ShellResidencyState.PARKED
    fun protection(id: WindowId) = resident[id]?.protection ?: 0
    fun opened(id: WindowId) { resident.putIfAbsent(id, Resident(ShellResidencyState.VISIBLE)); failed.remove(id) }
    fun retired(id: WindowId) { resident.remove(id); warm.remove(id) }
    fun closed(id: WindowId) { retired(id); failed.remove(id);derivedHidden.remove(id) }
    fun park(id: WindowId): Boolean {
        if(port.protections(id)!=0)return false
        if(!port.park(id)) {failed+=id;return false}
        retired(id);failed.remove(id)
        return true
    }
    fun setDerivedHidden(id: WindowId,hidden: Boolean) {if(hidden)derivedHidden+=id else derivedHidden-=id}
    private fun hidden(id: WindowId)=id in derivedHidden || port.hidden(id)

    fun target(plan: ShellDesktopPlan) {
        val candidates=(plan.windows as? ShellProjectedWindows)?.projected?.values?:plan.windows.values
        visible=candidates.filter {it.interactive && it.pose!=null}.mapTo(LinkedHashSet()) {it.id}
        warm.clear(); failed.clear()
        for(id in plan.affected)resident.remove(id)?.let {resident[id]=it}
        // Keep the two most recently presented ordinary neighbors; protected exceptions are separate.
        for(id in resident.keys)if(hidden(id) && id !in visible && resident.getValue(id).protection==0) {
            warm+=id
            if(warm.size>2)warm.remove(warm.first())
        }
        for (id in visible) if (id !in resident) {
            if (port.restore(id)) opened(id) else failed += id
        }
    }
    fun tick(parkBudget: Int = Int.MAX_VALUE) {
        var remaining = parkBudget
        val iterator = resident.iterator()
        while (iterator.hasNext()) {
            val (id, value) = iterator.next()
            value.protection = port.protections(id)
            if (!hidden(id)) { value.state = ShellResidencyState.VISIBLE; continue }
            if (id in warm || value.protection != 0 || id in failed) { value.state = ShellResidencyState.WARM; continue }
            if (remaining <= 0) { value.state = ShellResidencyState.WARM; continue }
            remaining--
            if (port.park(id)) iterator.remove() else { failed += id; value.state = ShellResidencyState.WARM }
        }
    }
    fun snapshot(): Map<WindowId, Pair<ShellResidencyState, Int>> = resident.mapValues { it.value.state to it.value.protection }
    fun clear() { resident.clear(); warm.clear(); failed.clear();derivedHidden.clear() }
}
