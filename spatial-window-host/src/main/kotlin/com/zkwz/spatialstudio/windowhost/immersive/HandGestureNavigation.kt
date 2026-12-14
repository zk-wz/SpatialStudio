package com.zkwz.spatialstudio.windowhost

internal enum class HandGestureActivation {
    INACTIVE, DEBUG, NAVIGATION;

    companion object {
        fun resolve(mode: ShellDesktopMode, navigationEnabled: Boolean, debugVisible: Boolean) = when {
            (mode == ShellDesktopMode.TILED || mode == ShellDesktopMode.CANOPY) && navigationEnabled -> NAVIGATION
            debugVisible -> DEBUG
            else -> INACTIVE
        }
    }
}

/** The initial profile defaults to enabled before its saved setting has been read. */
internal fun shouldRequestHandTracking(
    mode: ShellDesktopMode, profile: GestureProfileState, onboarding: Boolean, practicing: Boolean,
    previouslyRequested: Boolean, explicit: Boolean,
): Boolean {
    if (explicit) return true
    if (previouslyRequested) return false
    if (onboarding) return practicing
    return profile.phase != GestureProfilePhase.LOADING &&
        HandGestureActivation.resolve(mode, profile.enabled, false) == HandGestureActivation.NAVIGATION
}

/** Hand motion follows content direction. Canopy gestures switch whole workspaces, not members. */
internal fun GestureDirection.navigationAction(mode: ShellDesktopMode): DesktopAction? = when (mode) {
    ShellDesktopMode.TILED -> when (this) {
        GestureDirection.LEFT -> ShellOperation.ROTATE_LEFT.action
        GestureDirection.RIGHT -> ShellOperation.ROTATE_RIGHT.action
        GestureDirection.UP -> ShellOperation.MOVE_UP.action
        GestureDirection.DOWN -> ShellOperation.MOVE_DOWN.action
    }
    ShellDesktopMode.CANOPY -> when (this) {
        GestureDirection.LEFT -> DesktopAction.NEXT_CONTEXT
        GestureDirection.RIGHT -> DesktopAction.PREVIOUS_CONTEXT
        GestureDirection.UP, GestureDirection.DOWN -> null
    }
    else -> null
}
