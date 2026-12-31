package com.zkwz.spatialstudio.windowhost

/** Stable persisted identities for selectable navigation shortcuts, including direct actions. */
enum class NavigationQuickAction(val wireValue: String) {
    SPACE_MANAGEMENT("space-management"), INPUT_SETTINGS("input-settings"), KEEP_OPEN("keep-open"),
    GAZE_CURSOR("gaze-cursor"), DRAG_SCROLL("drag-scroll"), EXIT_WORKSPACE("exit-workspace");

    companion object {
        val defaultPinned = listOf(SPACE_MANAGEMENT, INPUT_SETTINGS, EXIT_WORKSPACE)
        /** Display order is the same fixed catalogue order used by the Add page. */
        fun ordered(selection: Collection<NavigationQuickAction>): List<NavigationQuickAction> = entries.filter { it in selection }
        fun fromWire(value: String) = entries.firstOrNull { it.wireValue == value }
    }
}

data class NavigationQuickState(
    val pinned: List<NavigationQuickAction> = NavigationQuickAction.defaultPinned,
    val editable: Boolean = false,
    val keyboardVisible: Boolean = InputMethodSettings.DEFAULT_IMMERSIVE_KEYBOARD_ENTRY_VISIBLE,
    val keyboardEditable: Boolean = false,
    val gazeCursorEnabled: Boolean = false,
    val gazeEditable: Boolean = false,
)
