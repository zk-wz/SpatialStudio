package com.zkwz.spatialstudio.windowhost

/** Stable persisted identities for selectable navigation shortcuts, including direct actions. */
enum class NavigationQuickAction(val wireValue: String) {
    SPACE_MANAGEMENT("space-management"), INPUT_SETTINGS("input-settings"), KEEP_OPEN("keep-open"),
    DISPLAY_CONTROLS("display-controls"), GESTURE_NAVIGATION("gesture-navigation");

    companion object {
        val defaultPinned = listOf(SPACE_MANAGEMENT, INPUT_SETTINGS, KEEP_OPEN)
        fun fromWire(value: String) = entries.firstOrNull { it.wireValue == value }
    }
}

data class NavigationQuickState(
    val pinned: List<NavigationQuickAction> = NavigationQuickAction.defaultPinned,
    val editable: Boolean = false,
    val keyboardVisible: Boolean = false,
    val keyboardEditable: Boolean = false,
    val gazeCursorEnabled: Boolean = true,
    val gazeEditable: Boolean = false,
    val bottomBarAlwaysVisible: Boolean = false,
    val bottomBarEditable: Boolean = false,
)
