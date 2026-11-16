package com.zkwz.spatialstudio.windowhost

/** Actions are shared by visible controls and keyboard input; context means workspace or task. */
enum class DesktopAction { PREVIOUS_WINDOW, NEXT_WINDOW, PREVIOUS_CONTEXT, NEXT_CONTEXT }

data class DesktopPreferences(
    val distanceM: Float = DEFAULT_DISTANCE_M,
    val reducedMotion: Boolean = false,
    val shortcuts: Map<DesktopAction, String?> = defaultShortcuts,
    val conflictedShortcuts: Set<DesktopAction> = emptySet(),
    val verticalBendDegrees: Float = DEFAULT_VERTICAL_BEND_DEGREES,
) {
    /** Baseline logical sizes remain the sizes of an ordinary newly placed window. */
    internal val presentationScale = ModelDistanceScale.normalizedFactor(distanceM, ModelWindowPlacement.DISTANCE_M)
    internal val layoutDistanceM = distanceM / presentationScale
    fun valid(): Boolean = distanceM.isFinite() && distanceM in DISTANCE_RANGE
    fun binding(action: DesktopAction): String? = shortcuts[action]?.takeUnless { action in conflictedShortcuts }
    fun withBinding(action: DesktopAction, value: String?) = copy(shortcuts = shortcuts + (action to value),
        conflictedShortcuts = conflictedShortcuts - action)
    fun hasConflicts(reserved: Collection<String?> = emptyList()): Boolean {
        val used = reserved.filterNotNull().toMutableSet()
        return DesktopAction.entries.any { action -> shortcuts[action]?.let { !used.add(it) } == true }
    }
    companion object {
        const val DEFAULT_DISTANCE_M = 9f
        const val MIN_DISTANCE_M = .9f
        const val MAX_DISTANCE_M = 15f
        val DISTANCE_RANGE = MIN_DISTANCE_M..MAX_DISTANCE_M
        const val DEFAULT_VERTICAL_BEND_DEGREES = 10f
        val VERTICAL_BEND_RANGE = 0f..20f
        // Android semantic key codes; the wire format remains keyCode:modifiers (Ctrl+Alt+Shift).
        val defaultShortcuts: Map<DesktopAction, String?> = mapOf(
            DesktopAction.PREVIOUS_WINDOW to "21:7", DesktopAction.NEXT_WINDOW to "22:7",
            DesktopAction.PREVIOUS_CONTEXT to "19:7", DesktopAction.NEXT_CONTEXT to "20:7")
    }
}
