package com.zkwz.spatialstudio.compositor

/** A compositor-thread snapshot of all protocol toplevel roles, not only visible containers. */
enum class NativeWindowObservation { EMPTY, PRESENT, UNKNOWN }

internal fun nativeWindowObservation(count: Int): NativeWindowObservation = when {
    count < 0 -> NativeWindowObservation.UNKNOWN
    count == 0 -> NativeWindowObservation.EMPTY
    else -> NativeWindowObservation.PRESENT
}
