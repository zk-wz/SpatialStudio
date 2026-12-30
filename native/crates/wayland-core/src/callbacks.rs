//! Upcall interface implemented by `native-bridge` (JNI) — the only
//! compositor→Kotlin direction. Every call happens on the compositor thread;
//! the implementer marshals to the main thread as needed.

use std::sync::atomic::{AtomicU64, Ordering};

/// Handles are process-wide, including across compositor restarts. Do not
/// return a usable endpoint to Kotlin when the control receiver has gone.
pub fn enqueue_surface(send: impl FnOnce(u64) -> bool) -> u64 {
    static NEXT: AtomicU64 = AtomicU64::new(1);
    let handle = NEXT.fetch_add(1, Ordering::Relaxed);
    if send(handle) {
        handle
    } else {
        0
    }
}

#[test]
fn a_closed_control_channel_cannot_issue_a_surface_handle() {
    let (tx, rx) = std::sync::mpsc::channel();
    let queued = enqueue_surface(|handle| tx.send(handle).is_ok());
    assert_ne!(queued, 0);
    assert_eq!(rx.try_recv(), Ok(queued));
    drop(rx);
    assert_eq!(enqueue_surface(|handle| tx.send(handle).is_ok()), 0);
    let (tx, rx) = std::sync::mpsc::channel();
    let remount = enqueue_surface(|handle| tx.send(handle).is_ok());
    assert_ne!(remount, queued);
    assert_eq!(rx.try_recv(), Ok(remount));
}

/// A successful swap, delivery to the UI queue, and the UI actually adopting
/// the frame are different facts. Only the latter certifies a frozen frame.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Delivery {
    Unsent,
    Posted,
    Accepted,
    Rejected,
}

#[derive(Debug, Clone, Copy)]
pub(crate) struct FrameReceipt {
    pub handle: u64,
    pub revision: u32,
    pub rects: [[i32; 4]; 2],
    pub serial: u64,
    delivery: Delivery,
}

impl FrameReceipt {
    pub fn new(handle: u64, revision: u32, rects: [[i32; 4]; 2], serial: u64) -> Self {
        Self {
            handle,
            revision,
            rects,
            serial,
            delivery: Delivery::Unsent,
        }
    }

    pub fn covers(&self, handle: u64, revision: u32, rects: [[i32; 4]; 2]) -> bool {
        self.delivery != Delivery::Rejected
            && self.handle == handle
            && self.revision == revision
            && self.rects == rects
    }

    pub fn post(&mut self, submit: impl FnOnce(&Self) -> bool) -> bool {
        if self.delivery == Delivery::Unsent && submit(self) {
            self.delivery = Delivery::Posted;
        }
        self.delivery != Delivery::Unsent
    }

    pub fn acknowledge(&mut self, handle: u64, serial: u64, accepted: bool) {
        if self.handle == handle && self.serial == serial && self.delivery == Delivery::Posted {
            self.delivery = if accepted {
                Delivery::Accepted
            } else {
                Delivery::Rejected
            };
        }
    }

    pub fn certifies(&self, handle: u64, revision: u32) -> bool {
        self.delivery == Delivery::Accepted && self.handle == handle && self.revision == revision
    }
}

#[test]
fn only_the_current_accepted_swap_certifies_content() {
    let rects = [[0, 0, 640, 480]; 2];
    let mut frame = FrameReceipt::new(7, 3, rects, 11);
    assert!(!frame.post(|_| false));
    frame.acknowledge(7, 11, true);
    assert!(!frame.certifies(7, 3));
    assert!(frame.post(|_| true));
    assert!(frame.post(|_| panic!("already posted")));
    frame.acknowledge(6, 11, true);
    frame.acknowledge(7, 10, true);
    assert!(!frame.certifies(7, 3));
    frame.acknowledge(7, 11, false);
    assert!(!frame.covers(7, 3, rects));
    let mut next = FrameReceipt::new(7, 3, rects, 12);
    assert!(next.post(|_| true));
    next.acknowledge(7, 12, true);
    assert!(next.certifies(7, 3));
    assert!(!next.certifies(7, 4));
    assert!(!next.certifies(8, 3));
}

/// Compositor → host (Kotlin) notifications.
pub trait CompositorCallbacks: Send + Sync + 'static {
    /// A new xdg_toplevel needs a PICO container: open it with this windowId.
    /// `pid` is the guest process pid (0 = unknown), for launch registry
    /// association on the host side. `parent_id` is the business WindowId of
    /// the xdg parent toplevel (None = top-level window).
    /// `width` and `height` suggest a display size; `natural` is the uncapped
    /// geometry in pixels. Returns whether the catalog fixes the Guest raster
    /// to that geometry, or None if no request reached the host queue.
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
    ) -> Option<bool>;

    /// A positive SurfaceReady handle means queued, not attached.
    fn on_window_surface_attach_failed(&self, window_id: &str, handle: u64, revision: u32) -> bool;

    /// Successful output swap for this exact Android endpoint, never a buffer arrival.
    /// `content_rect` is the actually drawn visible body rect inside that Surface in physical
    /// pixels: [left, top, width, height]. `render_rect` is the same body before output zoom.
    fn on_window_frame_submitted(
        &self,
        window_id: &str,
        handle: u64,
        revision: u32,
        serial: u64,
        content_rect: [i32; 4],
        render_rect: [i32; 4],
    ) -> bool;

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
    fn on_window_close(&self, window_id: String) -> bool;

    /// The role survives. Retire only presentations older than this revision.
    fn on_window_unmapped(&self, window_id: String, revision: u32);

    /// Minimize the owning host window without changing guest geometry or lifetime.
    fn on_window_minimize_request(&self, window_id: String, presentation_revision: u32);

    /// Explicit force-stop fallback for a supervisor-owned launch.
    /// Never guess a pid or derive a force-stop from a renderer timeout.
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
