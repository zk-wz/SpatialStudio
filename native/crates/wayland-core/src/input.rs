//! Input events from the Android input pipeline (already translated by the
//! Kotlin `LinuxSurfaceSink` into Wayland terms).
//!
//! Every event carries the target window: routing is per-window, never a
//! global "whatever is focused" fallback.

use runtime_ipc::WindowId;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PointerAxisSource {
    Wheel,
    Finger,
}

#[derive(Debug, Clone, PartialEq)]
pub enum InputEvent {
    /// Absolute pointer motion in buffer coordinates (1920x1080 space).
    PointerMotion {
        window_id: WindowId,
        x: f64,
        y: f64,
        time_ms: u32,
    },
    /// Button press/release (BTN_LEFT=0x110, BTN_RIGHT=0x111, BTN_MIDDLE=0x112).
    PointerButton {
        window_id: WindowId,
        button: u32,
        pressed: bool,
        time_ms: u32,
    },
    /// Scroll axis; one vertical/horizontal delta pair per frame.
    PointerAxis {
        window_id: WindowId,
        vertical: f64,
        horizontal: f64,
        source: PointerAxisSource,
        time_ms: u32,
    },
    /// End of a pointer frame (after motion/buttons/axis).
    PointerFrame { window_id: WindowId, time_ms: u32 },
    /// Keyboard event; scan_code is the Linux evdev code (xkb keycode = +8).
    Key {
        window_id: WindowId,
        scan_code: i32,
        pressed: bool,
        time_ms: u32,
    },
}
