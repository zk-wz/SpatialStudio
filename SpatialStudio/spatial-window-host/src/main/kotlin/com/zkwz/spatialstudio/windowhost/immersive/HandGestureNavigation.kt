package com.zkwz.spatialstudio.windowhost

internal enum class HandGestureActivation {
    INACTIVE, DEBUG, NAVIGATION;

    companion object {
        fun resolve(mode: ShellDesktopMode, navigationEnabled: Boolean, debugVisible: Boolean) = when {
            mode == ShellDesktopMode.TILED && navigationEnabled -> NAVIGATION
            debugVisible -> DEBUG
            else -> INACTIVE
        }
    }
}

/** Navigation uses the same actions as the infinite-track controls. */
internal fun GestureDirection.navigationAction(mode: ShellDesktopMode): DesktopAction? =
    if (mode == ShellDesktopMode.TILED) when (this) {
        GestureDirection.LEFT -> ShellOperation.ROTATE_LEFT.action
        GestureDirection.RIGHT -> ShellOperation.ROTATE_RIGHT.action
        GestureDirection.UP -> ShellOperation.MOVE_UP.action
        GestureDirection.DOWN -> ShellOperation.MOVE_DOWN.action
    } else null
