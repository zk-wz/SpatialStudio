package com.zkwz.spatialstudio.diagnostics

/**
 * Unified structured-log schema, component names, and event names.
 *
 * JSON event keys (camelCase), as defined by docs/progress/phases/phase-1.md §4:
 * timestampMono, timestampWall, sessionId, component, level, event,
 * windowId, launchId, pid, durationMs, result, errorCode, fields.
 * Readers MUST ignore unknown keys (forward compatibility).
 */
enum class LogLevel { DEBUG, INFO, WARN, ERROR }

/** Logging component names. */
enum class Component(val id: String) {
    APP_SHELL("app_shell"),
    WINDOW_HOST("window_host"),
    DIAGNOSTICS("diagnostics"),
    NATIVE_BRIDGE("native_bridge"),
    ROOTFS_MANAGER("rootfs_manager"),
    RUNTIME_SUPERVISOR("runtime_supervisor"),
    GUEST_INIT("guest_init"),
    BUFFER_BRIDGE("buffer_bridge"),
    MEDIA_BRIDGE("media_bridge"),
}

/**
 * Canonical event names. New names MUST be added here and reviewed against
 * the schema before use; never emit ad-hoc strings.
 */
object Events {
    const val MICROPHONE = "microphone"
    const val SHARED_HOME_ARTWORK = "shared_home_artwork"
    const val SPATIAL_ENVIRONMENT = "spatial_environment"
    const val WORKSPACE_PRESENTATION = "workspace_presentation"
    const val DESKTOP_DRAG_TRACE = "desktop_drag_trace"
    const val DESKTOP_TRANSITION_REPAIR = "desktop_transition_repair"
    const val DESKTOP_CONTENT_PREPARATION = "desktop_content_preparation"
    const val SETTINGS_STATE = "settings_state"
    const val INPUT_METHOD_FLOW = "input_method_flow"
    const val APP_COLD_START = "app_cold_start"
    const val APP_RESTART = "app_restart"
    const val SPATIAL_APP_READY = "spatial_app_ready"
    const val RUNTIME_WARMUP = "runtime_warmup"
    const val CONTAINER_OPEN_REQUEST = "container_open_request"
    const val CONTAINER_OPENED = "container_opened"
    const val CONTAINER_RESTORE_REQUEST = "container_restore_request"
    const val CONTAINER_MINIMIZE_REQUEST = "container_minimize_request"
    const val CONTAINER_CLOSE_REQUEST = "container_close_request"
    const val CONTAINER_CLOSED = "container_closed"
    const val SURFACE_CREATED = "surface_created"
    const val SURFACE_CHANGED = "surface_changed"
    const val WINDOW_CAPTURE_RESULT = "window_capture_result"
    const val SURFACE_DESTROYED = "surface_destroyed"
    const val ACTIVITY_LIFECYCLE = "activity_lifecycle"
    const val NATIVE_LIBRARY_LOADED = "native_library_loaded"
    const val WINDOW_SPEC_VALIDATED = "window_spec_validated"
    const val DIAG_EXPORT = "diag_export"
    const val LOG_ROTATION = "log_rotation"
    const val LOG_OVERFLOW = "log_overflow"
    const val ROOTFS_STATE = "rootfs_state"
    const val ROOTFS_INSTALL = "rootfs_install"
    const val INITIALIZATION_PROGRESS = "initialization_progress"
    const val ENVIRONMENT_VERSION_CHECK = "environment_version_check"
    const val ENVIRONMENT_PATCH_STEP = "environment_patch_step"
    const val ENVIRONMENT_SHARED_CACHE = "environment_shared_cache"
    const val RESOURCE_CACHE = "resource_cache"
    const val ARTIFACT_TRANSFER = "artifact_transfer"
    const val ROOTFS_VERIFY_FAILED = "rootfs_verify_failed"
    const val SESSION_STATE = "session_state"
    const val SESSION_START = "session_start"
    const val GUEST_CMD_LAUNCH = "guest_cmd_launch"
    const val GUEST_SERVICE_START = "guest_service_start"
    const val GUEST_SERVICE_READY = "guest_service_ready"
    const val GUEST_CMD_EXIT = "guest_cmd_exit"
    const val STORE_DIRECTORY_UPDATE = "store_directory_update"
    const val PACKAGE_SOURCE_UNAVAILABLE = "package_source_unavailable"
    const val PACKAGE_TRANSACTION_FAILURE = "package_transaction_failure"
    const val PACKAGE_TRANSACTION_PROBE = "package_transaction_probe"
    const val PROOT_ACCELERATOR = "proot_accelerator"
    const val SUPERVISOR_RECOVERY = "supervisor_recovery"
    const val GUEST_INIT_READY = "guest_init_ready"
    const val COMPOSITOR_START = "compositor_start"
    const val COMPOSITOR_STOP = "compositor_stop"
    const val COMPOSITOR_FATAL = "compositor_fatal"
    const val CLOSE_ESCALATED = "close_escalated"
    const val WINDOW_PARENT = "window_parent"
    const val WINDOW_TITLE = "window_title"
    const val WINDOW_REJECTED = "window_rejected"
    const val WINDOW_VISIBILITY = "window_visibility"
    const val POINTER_DISPATCH = "pointer_dispatch"
    const val POINTER_BUTTON_ROUTE = "pointer_button_route"
    const val BACK_NAVIGATION = "back_navigation"
    const val BACKGROUND_VIDEO_BENCHMARK_START = "background_video_benchmark_start"
    const val BACKGROUND_VIDEO_BENCHMARK_RESULT = "background_video_benchmark_result"
    const val MEDIA_PLAYBACK_STATE = "media_playback_state"
    const val MEDIA_PLAYBACK_CONTROL = "media_playback_control"
    const val MEDIA_PLAYBACK_METRICS = "media_playback_metrics"
    const val MEDIA_FRAME_PROBE = "media_frame_probe"
    const val MEDIA_SURFACE_LIFECYCLE = "media_surface_lifecycle"
}
