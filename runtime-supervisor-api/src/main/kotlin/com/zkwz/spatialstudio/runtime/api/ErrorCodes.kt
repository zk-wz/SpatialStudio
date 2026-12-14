package com.zkwz.spatialstudio.runtime.api

/**
 * Stable error code table.
 *
 * Contract single source: `protocol/control-schema/v1.md`
 * Rust mirror: `native/crates/runtime-ipc`
 * Rule: any code change that affects the session control socket MUST bump
 * IpcVersion. Codes in the 7000+ ranges belong to package-schema/v5.md and
 * do not bump the session protocol.
 * Ranges: 1000 window host, 2000 diagnostics, 3000 native bridge,
 * 4000 rootfs/supervisor, 5000 compositor, 6000 GPU, 7000 packages,
 * 7100 catalog, 7200 input/clipboard, 7300 audio, 9999 unknown.
 */
@JvmInline
value class ErrorCode(val code: Int) {
    override fun toString(): String = code.toString()

    companion object {
        val OK = ErrorCode(0)

        // Window host (1000)
        val CONTAINER_NOT_REGISTERED = ErrorCode(1001)
        val CONTAINER_OPEN_FAILED = ErrorCode(1002)
        val CONTAINER_CLOSE_FAILED = ErrorCode(1003)
        val SURFACE_INVALID = ErrorCode(1004)
        val DENSITY_MISMATCH = ErrorCode(1005)

        // Diagnostics (2000)
        val LOG_WRITE_FAILED = ErrorCode(2001)
        val LOG_OVERFLOW_DROPPED = ErrorCode(2002)
        val EXPORT_FAILED = ErrorCode(2003)

        // Native bridge (3000)
        val NATIVE_LOAD_FAILED = ErrorCode(3001)
        val NATIVE_CALL_FAILED = ErrorCode(3002)

        // Rootfs manager + runtime supervisor (4000)
        val ROOTFS_ABSENT = ErrorCode(4001)
        val ROOTFS_INSTALL_FAILED = ErrorCode(4002)
        val ROOTFS_VERIFY_FAILED = ErrorCode(4003)
        val ROOTFS_SPACE_INSUFFICIENT = ErrorCode(4004)
        val ROOTFS_MANIFEST_INVALID = ErrorCode(4005)
        val SESSION_START_FAILED = ErrorCode(4006)
        val SESSION_STOP_TIMEOUT = ErrorCode(4007)
        val GUEST_CMD_LAUNCH_FAILED = ErrorCode(4008)
        val GUEST_INIT_PROTOCOL_ERROR = ErrorCode(4009)
        val GUEST_INIT_VERSION_MISMATCH = ErrorCode(4011)
        val ROOTFS_INSTALL_IN_PROGRESS = ErrorCode(4012)
        val WINE_INITIALIZATION_FAILED = ErrorCode(4013)
        val SUPERVISOR_STALE_STATE_RECOVERED = ErrorCode(4010)

        // Compositor host (5000)
        val COMPOSITOR_START_FAILED = ErrorCode(5001)
        val COMPOSITOR_EGL_INIT_FAILED = ErrorCode(5002)
        val COMPOSITOR_SURFACE_INVALID = ErrorCode(5003)
        val COMPOSITOR_CLIENT_PROTOCOL_ERROR = ErrorCode(5004)

        // Buffer bridge / GPU (6000)
        val DMABUF_IMPORT_FAILED = ErrorCode(6001)
        val DMABUF_GLOBAL_UNAVAILABLE = ErrorCode(6002)
        val GPU_PROBE_FAILED = ErrorCode(6003)

        // Package / catalog / IME / audio (7000+). These codes are owned by
        // protocol/package-schema/v5.md and do NOT bump session IpcVersion.
        val PKG_PROTOCOL_ERROR = ErrorCode(7001)
        val PKG_LOCK_BUSY = ErrorCode(7002)
        val PKG_PLAN_STALE = ErrorCode(7003)
        val PKG_ARCHIVE_INVALID = ErrorCode(7004)
        val PKG_SPACE_INSUFFICIENT = ErrorCode(7005)
        val PKG_RECOVERY_REQUIRED = ErrorCode(7006)
        val PKG_COMMIT_FAILED = ErrorCode(7007)
        val PKG_CANCELLED = ErrorCode(7008)
        val PKG_DEPENDENCY_CONFLICT = ErrorCode(7009)
        val CATALOG_PARSE_FAILED = ErrorCode(7101)
        val CATALOG_EXEC_REJECTED = ErrorCode(7102)
        val IME_UNAVAILABLE = ErrorCode(7201)
        val CLIPBOARD_DENIED = ErrorCode(7202)
        val AUDIO_START_FAILED = ErrorCode(7301)

        val UNKNOWN = ErrorCode(9999)
    }
}
