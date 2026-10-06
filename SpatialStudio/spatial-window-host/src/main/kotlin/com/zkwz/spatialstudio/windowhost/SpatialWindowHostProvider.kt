package com.zkwz.spatialstudio.windowhost

/**
 * App-level accessor for Activities/receivers that cannot receive the
 * composition-root graph directly. Implemented by `SpatialApplication`.
 */
interface SpatialWindowHostProvider {
    val windowHost: SpatialWindowHost

    /** Surface + input sink for the Linux window (null = compositor absent). */
    val surfaceSink: LinuxSurfaceSink?
        get() = null

    /** App-owned preference; never changes the system IME or keyboard settings. */
    val linuxSoftKeyboardOnClick: kotlinx.coroutines.flow.Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(false)
}
