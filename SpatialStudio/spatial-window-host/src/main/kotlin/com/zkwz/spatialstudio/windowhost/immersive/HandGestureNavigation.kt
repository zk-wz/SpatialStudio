package com.zkwz.spatialstudio.windowhost

/** A confirmed swipe uses the same content-motion command as the existing operation button. */
internal fun HandGesture.navigationAction(mode: ShellDesktopMode): DesktopAction? =
    if (mode == ShellDesktopMode.TILED) {
        when (direction) {
            GestureDirection.LEFT -> ShellOperation.ROTATE_LEFT.action
            GestureDirection.RIGHT -> ShellOperation.ROTATE_RIGHT.action
            GestureDirection.UP -> ShellOperation.MOVE_UP.action
            GestureDirection.DOWN -> ShellOperation.MOVE_DOWN.action
        }
    } else null
