//! Control channel messages (host → compositor thread).

use jni::objects::JObject;
use jni::refs::Global;
use runtime_ipc::WindowId;

use crate::input::{InputEvent, PointerAxisSource};
use host_renderer::SurfaceHandle;

#[derive(Debug)]
pub enum ControlMsg {
    /// The global reference keeps the Android Surface alive until attachment.
    SurfaceReady {
        window_id: WindowId,
        surface: Global<JObject<'static>>,
        handle: SurfaceHandle,
        width: i32,
        height: i32,
        content_corner_radius: i32,
        presentation_revision: u32,
        render_width: i32,
        render_height: i32,
    },
    /// Immutable transition frame and one downsampled rack frame.
    FreezeFrame {
        window_id: WindowId,
        handle: SurfaceHandle,
        revision: u32,
        width: i32,
        height: i32,
        full: Global<JObject<'static>>,
        thumbnail: Global<JObject<'static>>,
        thumbnail_width: i32,
        thumbnail_height: i32,
        reply: std::sync::mpsc::SyncSender<bool>,
    },
    /// The live PICO Surface changed size without being recreated.
    ResizeWindow {
        window_id: WindowId,
        width: i32,
        height: i32,
        render_width: i32,
        render_height: i32,
    },
    /// v4 GPU contour crossfade, tied to the exact target handle and size.
    FeatherMask {
        window_id: WindowId,
        handle: SurfaceHandle,
        width: i32,
        height: i32,
        buffer: Option<host_renderer::FeatherBuffer>,
        previous: Option<host_renderer::FeatherBuffer>,
        blend: f32,
    },
    /// v5 shared GPU caster images + projective rows; no receiver raster required.
    FeatherContours {
        window_id: WindowId,
        handle: SurfaceHandle,
        width: i32,
        height: i32,
        samples: Vec<host_renderer::FeatherSample>,
        current_count: usize,
        blend: f32,
    },
    /// Uniform-only progress; does not acquire/import another HardwareBuffer.
    FeatherBlend {
        window_id: WindowId,
        handle: SurfaceHandle,
        width: i32,
        height: i32,
        blend: f32,
    },
    /// Host focus fade on content edges; fraction 0 clears all axes. Repaints effects only.
    EdgeFade {
        window_id: WindowId,
        left: bool,
        right: bool,
        top: bool,
        bottom: bool,
        fraction: f32,
    },
    /// Android Surface destroyed (stale handles are ignored).
    SurfaceGone {
        window_id: WindowId,
        handle: SurfaceHandle,
    },
    /// Ask the application to close; keep its container, input and rendering alive.
    RequestApplicationClose {
        window_id: WindowId,
    },
    /// Explicit client/instance stop with no save request.
    ForceStopApplication {
        window_id: WindowId,
    },
    /// Read all live protocol toplevel roles, including those not yet mapped/published.
    CountToplevels {
        reply: std::sync::mpsc::SyncSender<usize>,
    },
    /// Atomically require no shell roles and pause client request dispatch.
    BeginSessionStop {
        token: u64,
        /// Only the explicit "all work saved" restart may discard live roles.
        discard_windows: bool,
        reply: std::sync::mpsc::SyncSender<i32>,
    },
    /// Resume client dispatch after an abandoned/failed stop; stale tokens are ignored.
    CancelSessionStop {
        token: u64,
        reply: std::sync::mpsc::SyncSender<bool>,
    },
    /// The Main-thread presentation accepted or rejected an exact swap.
    FramePresented {
        window_id: WindowId,
        handle: u64,
        serial: u64,
        accepted: bool,
    },
    /// Terminal guest-close acknowledgement, not permission to stop a client.
    CloseWindow {
        window_id: WindowId,
    },
    /// Input event from the Android pipeline.
    Input {
        window_id: WindowId,
        time_ms: u32,
        event: InputEvent,
    },
    /// One routed sample, one queue entry, separate motion and axis frames.
    PointerAt {
        window_id: WindowId,
        time_ms: u32,
        motion: Option<(f64, f64)>,
        axis: Option<(f64, f64, PointerAxisSource)>,
    },
    /// Version 1 in-app Host DnD routing; MIME negotiation/data remain in Wayland.
    DragEvent {
        drag_id: String,
        target: Option<WindowId>,
        action: u8,
        x: f64,
        y: f64,
        time_ms: u32,
    },
    /// Launch registry association resolved by the host (peer pid lookup).
    SetLaunchId {
        window_id: WindowId,
        launch_id: String,
    },
    /// Keyboard focus change (container resumed/paused).
    Focus {
        window_id: WindowId,
        focused: bool,
    },
    /// PICO container visibility tier: 0 = Hidden (no frame callbacks, no
    /// render), 1 = Visible (30 Hz pacing), 2 = Focused (60 Hz pacing).
    Visibility {
        window_id: WindowId,
        level: u8,
    },
    /// Debug/diagnostics: emit one `topology_dump` INFO event per window.
    TopologyDump,
    /// Debug override: raise/lower the concurrent toplevel cap.
    SetMaxWindows {
        max: usize,
    },
    /// Debug readback: logs `frame_readback_hash` into the native JSONL.
    Readback {
        window_id: WindowId,
    },
    /// Debug: pin a window's visibility tier (activity updates ignored).
    PinVisibility {
        window_id: WindowId,
        level: u8,
    },
    /// Debug: release a visibility pin (restore the last reported tier).
    UnpinVisibility {
        window_id: WindowId,
    },
    /// Android IME preedit (composition). Body is not logged.
    ImePreedit {
        text: String,
        cursor_begin: i32,
        cursor_end: i32,
    },
    ImeCommit {
        text: String,
    },
    ImeDelete {
        before: u32,
        after: u32,
    },
    /// Android clipboard → Wayland (bounded inline text).
    ClipboardSet {
        text: String,
        copied_at: i64,
    },
    /// Explicit host window screenshot → Wayland. Never logged as content.
    ClipboardSetImage {
        png: Vec<u8>,
    },
    /// Explicit selection translation. Read PRIMARY only for the exact owning window.
    ReadPrimarySelection {
        window_id: WindowId,
        reply: std::sync::mpsc::Sender<Option<String>>,
    },
    /// Shut the compositor down.
    Stop,
}

pub struct StartResult {
    pub control: calloop::channel::Sender<ControlMsg>,
    pub signal: calloop::LoopSignal,
}
