package com.zkwz.spatialstudio.runtime.api

/**
 * IPC protocol version between Kotlin and Rust/guest.
 * Contract single source: `protocol/control-schema/v1.md`
 * Bump on any ID format, error-code, or wire-field change.
 */
object IpcVersion {
    const val CURRENT = 6
}
