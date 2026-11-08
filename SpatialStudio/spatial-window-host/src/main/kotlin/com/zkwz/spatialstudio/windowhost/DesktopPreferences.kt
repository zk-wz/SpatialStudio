package com.zkwz.spatialstudio.windowhost

/** Actions are shared by visible controls and keyboard input; context means workspace or task. */
enum class DesktopAction { PREVIOUS_WINDOW, NEXT_WINDOW, PREVIOUS_CONTEXT, NEXT_CONTEXT, OVERVIEW, CENTER, RELOCATE }

data class DesktopPreferences(
    val distanceM: Float = 1.75f,
    val horizontalCurvature: Float = 1f,
    val verticalCurvature: Float = .35f,
    val reducedMotion: Boolean = false,
    val shortcuts: Map<DesktopAction, String?> = defaultShortcuts,
    val conflictedShortcuts: Set<DesktopAction> = emptySet(),
) {
    fun valid(): Boolean = distanceM.isFinite() && distanceM in .9f..3.5f &&
        horizontalCurvature.isFinite() && horizontalCurvature in 0f..1f &&
        verticalCurvature.isFinite() && verticalCurvature in 0f..1f
    fun binding(action: DesktopAction): String? = shortcuts[action]?.takeUnless { action in conflictedShortcuts }
    fun withBinding(action: DesktopAction, value: String?) = copy(shortcuts = shortcuts + (action to value),
        conflictedShortcuts = conflictedShortcuts - action)
    fun hasConflicts(reserved: Collection<String?> = emptyList()): Boolean {
        val used = reserved.filterNotNull().toMutableSet()
        return DesktopAction.entries.any { action -> shortcuts[action]?.let { !used.add(it) } == true }
    }
    companion object {
        // Android semantic key codes; the wire format remains keyCode:modifiers (Ctrl+Alt+Shift).
        val defaultShortcuts: Map<DesktopAction, String?> = mapOf(
            DesktopAction.PREVIOUS_WINDOW to "21:7", DesktopAction.NEXT_WINDOW to "22:7",
            DesktopAction.PREVIOUS_CONTEXT to "19:7", DesktopAction.NEXT_CONTEXT to "20:7",
            DesktopAction.OVERVIEW to "62:7", DesktopAction.CENTER to "122:7", DesktopAction.RELOCATE to "46:7")
    }
}
