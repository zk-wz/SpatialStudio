package com.zkwz.spatialstudio.windowhost

/** Actions are shared by visible controls and keyboard input; context means workspace or task. */
enum class DesktopAction { PREVIOUS_WINDOW, NEXT_WINDOW, PREVIOUS_CONTEXT, NEXT_CONTEXT }

enum class DesktopTrackSize(internal val scale: Float) { LARGE(1f), MEDIUM(.8f), SMALL(.65f) }

data class DesktopPreferences(
    val distanceM: Float = DEFAULT_DISTANCE_M,
    val reducedMotion: Boolean = false,
    val shortcuts: Map<DesktopAction, String?> = defaultShortcuts,
    val conflictedShortcuts: Set<DesktopAction> = emptySet(),
    val verticalBendDegrees: Float = DEFAULT_VERTICAL_BEND_DEGREES,
    val canopyVerticalBendDegrees: Float = DEFAULT_CANOPY_VERTICAL_BEND_DEGREES,
    val canopyDistanceM: Float = DEFAULT_DISTANCE_M,
    val snapFreeWindows: Boolean = true,
    val trackSize: DesktopTrackSize = DEFAULT_TRACK_SIZE,
) {
    /** Baseline logical sizes remain the sizes of an ordinary newly placed window. */
    internal val presentationScale = ModelWindowPlacement.poseScale(distanceM)
    internal val layoutDistanceM = distanceM / presentationScale
    internal val trackLayoutDistanceM get() = layoutDistanceM.toDouble() / trackSize.scale
    internal val canopySurface by lazy { ShellCanopySurface(this) }
    internal val canopyGeometryKey get() = layoutDistanceM to canopyVerticalBendDegrees
    private val canopyPreferences by lazy {
        if (distanceM == canopyDistanceM) this else copy(distanceM = canopyDistanceM)
    }
    internal fun forMode(mode: ShellDesktopMode): DesktopPreferences =
        if (mode == ShellDesktopMode.CANOPY) canopyPreferences else this

    fun valid(): Boolean = distanceM.isFinite() && distanceM in DISTANCE_RANGE &&
        canopyDistanceM.isFinite() && canopyDistanceM in CANOPY_DISTANCE_RANGE
    fun binding(action: DesktopAction): String? = shortcuts[action]?.takeUnless { action in conflictedShortcuts }
    fun withBinding(action: DesktopAction, value: String?) = copy(shortcuts = shortcuts + (action to value),
        conflictedShortcuts = conflictedShortcuts - action)
    fun hasConflicts(reserved: Collection<String?> = emptyList()): Boolean {
        val used = reserved.filterNotNull().toMutableSet()
        return DesktopAction.entries.any { action -> shortcuts[action]?.let { !used.add(it) } == true }
    }
    companion object {
        const val DEFAULT_DISTANCE_M = 9f
        val DEFAULT_TRACK_SIZE = DesktopTrackSize.SMALL
        const val MIN_DISTANCE_M = .9f
        const val MAX_DISTANCE_M = 15f
        val DISTANCE_RANGE = MIN_DISTANCE_M..MAX_DISTANCE_M
        val CANOPY_DISTANCE_RANGE = 5f..12f
        const val DEFAULT_VERTICAL_BEND_DEGREES = 30f
        val VERTICAL_BEND_RANGE = 10f..30f
        const val VERTICAL_BEND_STEP = 5f
        const val DEFAULT_CANOPY_VERTICAL_BEND_DEGREES = 100f
        val CANOPY_VERTICAL_BEND_RANGE = 100f..200f
        const val CANOPY_VERTICAL_BEND_STEP = 10f
        // Android semantic key codes; the wire format remains keyCode:modifiers (Ctrl+Alt+Shift).
        val defaultShortcuts: Map<DesktopAction, String?> = mapOf(
            DesktopAction.PREVIOUS_WINDOW to "21:7", DesktopAction.NEXT_WINDOW to "22:7",
            DesktopAction.PREVIOUS_CONTEXT to "19:7", DesktopAction.NEXT_CONTEXT to "20:7")
    }
}

/** Adjacent angle stops, including the first tap after a legacy fractional angle. */
private fun angleStep(value: Float,increase: Boolean,step: Float,range: ClosedFloatingPointRange<Float>): Float {
    val next=if(increase)(kotlin.math.floor(value/step)+1)*step else (kotlin.math.ceil(value/step)-1)*step
    return next.coerceIn(range)
}

internal fun canopyBendStep(value: Float,increase: Boolean): Float =
    angleStep(value,increase,DesktopPreferences.CANOPY_VERTICAL_BEND_STEP,DesktopPreferences.CANOPY_VERTICAL_BEND_RANGE)

internal fun trackBendStep(value: Float,increase: Boolean): Float =
    angleStep(value,increase,DesktopPreferences.VERTICAL_BEND_STEP,DesktopPreferences.VERTICAL_BEND_RANGE)
