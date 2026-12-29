//! Upcall interface implemented by `native-bridge` (JNI) — the only
//! compositor→Kotlin direction. Every call happens on the compositor thread;
//! the implementer marshals to the main thread as needed.

/// Compositor → host (Kotlin) notifications.
pub trait CompositorCallbacks: Send + Sync + 'static {
    /// A new xdg_toplevel needs a PICO container: open it with this windowId.
    /// `pid` is the guest process pid (0 = unknown), for launch registry
    /// association on the host side. `parent_id` is the business WindowId of
    /// the xdg parent toplevel (None = top-level window).
    /// `width` and `height` suggest a display size; `natural` is the uncapped
    /// geometry in pixels. Returns whether the catalog fixes the Guest raster
    /// to that geometry, from the same snapshot queued for presentation.
    fn on_window_request(
        &self,
        window_id: String,
        app_id: String,
        pid: u32,
        parent_id: Option<String>,
        width: i32,
        height: i32,
        natural: (i32, i32),
        min_width: i32,
        min_height: i32,
        max_width: i32,
        max_height: i32,
        presentation_revision: u32,
        preparing: bool,
    ) -> bool;

    /// Successful output swap for this exact Android endpoint, never a buffer arrival.
    /// `content_rect` is the actually drawn visible body rect inside that Surface in physical
    /// pixels: [left, top, width, height]. `render_rect` is the same body before output zoom.
    fn on_window_frame_submitted(
        &self,
        window_id: String,
        handle: u64,
        revision: u32,
        content_rect: [i32; 4],
        render_rect: [i32; 4],
    );

    /// An existing xdg_toplevel autonomously changed its visible window
    /// geometry. The host should resize the matching PICO container; this is
    /// distinct from a client replying to a host-issued resize configure.
    fn on_window_resize_request(
        &self,
        window_id: String,
        width: i32,
        height: i32,
        transient_overflow: bool,
    );

    /// The client destroyed the toplevel. End its session even if its container retired first.
    fn on_window_close(&self, window_id: String);

    /// The role survives. Retire only presentations older than this revision.
    fn on_window_unmapped(&self, window_id: String, revision: u32);

    /// Minimize the owning host window without changing guest geometry or lifetime.
    fn on_window_minimize_request(&self, window_id: String, presentation_revision: u32);

    /// Close escalation: the grace deadline passed and the compositor took a
    /// forcing action. `stage` = "term_sent" means the supervisor should
    /// TERM/KILL the associated launch (`launch_id` None = no association:
    /// the implementer must NOT guess a pid). Runs on the compositor thread.
    fn on_close_escalated(&self, window_id: String, launch_id: Option<String>, stage: String);

    /// The compositor failed fatally and the thread is exiting.
    fn on_fatal(&self, error_code: i32, detail: String);

    /// The client re-parented an existing toplevel (`xdg_toplevel.set_parent`).
    /// `parent_id` None = detached. Only sent on validated changes.
    fn on_window_parent_changed(&self, window_id: String, parent_id: Option<String>);

    /// Destination frame is displayed; retire obsolete endpoints without closing the guest.
    fn on_window_presentation_changed(&self, window_id: String, embedded: bool, revision: u32);

    /// Current app_id and title, coalesced at 250 ms with a trailing update.
    fn on_window_metadata_changed(&self, window_id: String, app_id: String, title: String);

    /// A new toplevel was refused (window cap reached, invalid parent at
    /// creation). The client already received an xdg close.
    fn on_window_rejected(&self, window_id: String, reason: String);

    /// text-input-v3 enable/disable. `purpose`/`hint` are protocol integers;
    /// never includes surrounding text.
    fn on_ime_enable(&self, window_id: String, purpose: u32, hint: u32);
    fn on_ime_disable(&self, window_id: String);
    /// Cursor bounds in the owning container's buffer coordinates, with the
    /// corresponding buffer size. No text is included.
    fn on_ime_cursor(&self, window_id: String, bounds: [i32; 6]);

    /// Non-sensitive client copy dispatched by a bounded pipe worker.
    fn on_guest_copy(&self, bytes: Vec<u8>, mime: &'static str, copied_at: i64, system: bool, history: bool);
    fn on_drag_started(&self, drag_id: String, window_id: String, button: u32);
    fn on_drag_ended(&self, drag_id: String, accepted: bool);
    /// Bounded premultiplied RGBA icon, never logged or persisted.
    fn on_drag_icon(&self, drag_id: String, width: u32, height: u32, rgba: Vec<u8>);
}
