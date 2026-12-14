package com.zkwz.spatialstudio.runtime.api

import java.util.UUID

/**
 * Stable cross-process / cross-language ID types.
 *
 * Format contract single source: `protocol/control-schema/v1.md`
 * Rust mirror: `native/crates/runtime-ipc`
 * Rule: any format change MUST bump IpcVersion and update that document.
 */

/** Business window identity, stable across restarts. Format: "win-" + UUID. */
@JvmInline
value class WindowId(val raw: String) {
    override fun toString(): String = raw
}

/** One guest (Linux app) launch attempt. Format: "launch-" + UUID. */
@JvmInline
value class LaunchId(val raw: String) {
    override fun toString(): String = raw
}

/** One app-process session; one per process. Format: "s-" + UUID. */
@JvmInline
value class SessionId(val raw: String) {
    override fun toString(): String = raw
}

/** Guest-side PID, used from Phase 2 onward. */
@JvmInline
value class GuestPid(val raw: Int) {
    override fun toString(): String = raw.toString()
}

object Ids {
    fun newWindowId(): WindowId = WindowId("win-" + UUID.randomUUID())
    fun newLaunchId(): LaunchId = LaunchId("launch-" + UUID.randomUUID())
    fun newSessionId(): SessionId = SessionId("s-" + UUID.randomUUID())
}
