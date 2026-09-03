//! Compositor configuration (passed from Kotlin via JNI at start).

use std::path::PathBuf;
#[derive(Debug, Clone, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CompositorConfig {
    /// Absolute host path of the runtime dir; the Wayland socket binds here as
    /// `wayland-0` (guest sees it as `/run/spatialdesktop/wayland-0`).
    pub socket_dir: PathBuf,
    /// Host path of the extracted xkeyboard-config data root (dir containing
    /// rules/ symbols/ keycodes/ ...). Set as `XKB_CONFIG_ROOT`.
    pub xkb_config_root: Option<PathBuf>,
    /// Debug-only pixel readback enabled (BuildConfig.DEBUG).
    pub readback_enabled: bool,
    /// Fixed window size (G1 baseline: 1920x1080).
    pub window_width: i32,
    pub window_height: i32,
    /// Close-ticket client grace: how long a host-closed window's client may
    /// destroy its toplevel on its own before the connection is cut.
    #[serde(default = "default_close_client_grace_ms")]
    pub close_client_grace_ms: u64,
    /// After a client disconnect, grace before the supervisor TERM/KILLs the
    /// associated launch (guest-init handles its own TERM->KILL ladder).
    #[serde(default = "default_close_process_grace_ms")]
    pub close_process_grace_ms: u64,
    /// How long the compositor polls the closing window's last-frame fence
    /// before escalating (non-blocking polls on the pacing tick).
    #[serde(default = "default_renderer_drain_timeout_ms")]
    pub renderer_drain_timeout_ms: u64,
    /// Session id (`s-…`) of the owning spatial session, recorded on every
    /// window model for diagnostics and topology dumps.
    #[serde(default)]
    pub session_id: Option<String>,
    /// Hard cap on concurrent toplevel windows; above it new toplevels get
    /// an xdg close + `on_window_rejected` instead of a container.
    #[serde(default = "default_max_windows")]
    pub max_windows: usize,
    /// Frame-callback pacing for Visible (non-focused) windows in ms.
    /// Visible matches Focused (16 ms); Hidden windows hold callbacks.
    #[serde(default = "default_visible_pace_ms")]
    pub visible_pace_ms: u64,
}

pub fn default_close_client_grace_ms() -> u64 {
    4000
}

pub fn default_close_process_grace_ms() -> u64 {
    1500
}

pub fn default_renderer_drain_timeout_ms() -> u64 {
    5000
}

pub fn default_max_windows() -> usize {
    8
}

pub fn default_visible_pace_ms() -> u64 {
    16
}

#[cfg(test)]
#[test]
fn visible_pace_matches_focused() {
    assert_eq!(default_visible_pace_ms(), 16);
}
