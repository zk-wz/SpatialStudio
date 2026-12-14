package com.zkwz.spatialstudio.compositor

/**
 * Tracks physical pointer buttons for the compositor's single Wayland seat.
 *
 * Android/PICO delivers input through one Activity per spatial window, but
 * Wayland button state is global to the seat. A release may therefore arrive
 * through a different Activity than its press. Keeping ownership here lets us
 * route that release back to the grabbed surface and prevents a stale Smithay
 * click grab from swallowing input for every later window.
 */
internal class PointerButtonOwnership {
    private val owners = linkedMapOf<Int, String>()

    @Synchronized
    fun owns(windowId: String, button: Int): Boolean = owners[button] == windowId

    @Synchronized
    fun route(sourceWindowId: String, button: Int, pressed: Boolean): List<PointerButtonTransition> {
        val owner = owners[button]
        if (!pressed) {
            if (owner == null) return emptyList()
            owners.remove(button)
            return listOf(PointerButtonTransition(owner, button, false))
        }
        if (owner == sourceWindowId) return emptyList()

        val transitions = mutableListOf<PointerButtonTransition>()
        if (owner != null) {
            transitions += PointerButtonTransition(owner, button, false)
        }
        owners[button] = sourceWindowId
        transitions += PointerButtonTransition(sourceWindowId, button, true)
        return transitions
    }

    @Synchronized
    fun releaseWindow(windowId: String): List<PointerButtonTransition> {
        val buttons = owners.filterValues { it == windowId }.keys.toList().asReversed()
        buttons.forEach(owners::remove)
        return buttons.map { PointerButtonTransition(windowId, it, false) }
    }

    @Synchronized
    fun clear() {
        owners.clear()
    }
}

internal data class PointerButtonTransition(
    val windowId: String,
    val button: Int,
    val pressed: Boolean,
)
