//! CoreState: the single-threaded compositor state + smithay handler impls +
//! the calloop run function.

use std::collections::{HashMap, HashSet, VecDeque};
use std::sync::Arc;
use std::time::{Duration, Instant};

use jni::objects::JObject;
use jni::refs::Global;
use runtime_ipc::WindowId;
use smithay::backend::input::{Axis, AxisSource, ButtonState, InputTime, KeyState};
use smithay::desktop::WindowSurfaceType;
use smithay::input::keyboard::KeyboardHandle;
use smithay::input::pointer::{
    AxisFrame, ButtonEvent, MotionEvent, PointerHandle, RelativeMotionEvent,
};
use smithay::input::SeatState;
use smithay::output::Output;
use smithay::reexports::wayland_server::backend::{
    ClientData, ClientId, DisconnectReason, ObjectId,
};
use smithay::reexports::wayland_server::protocol::wl_surface::WlSurface;
use smithay::reexports::wayland_server::DisplayHandle;
use smithay::reexports::wayland_server::Resource;
use smithay::utils::{Logical, Point, Rectangle, Serial, Size};
use smithay::wayland::compositor::{CompositorClientState, CompositorState};
use smithay::wayland::selection::data_device::DataDeviceState;
use smithay::wayland::shell::xdg::{ToplevelSurface, XdgShellState};
use smithay::wayland::shm::ShmState;

use tracing::{debug, info, warn};
use window_model::{
    centered_child_position, embedded_root_target, is_late_terminal_host_close, CloseInitiator,
    CommitRateLimiter, ParentError, PresentationMode, ToplevelModel, VisibilityLevel, WindowEvent,
};

use crate::callbacks::CompositorCallbacks;
use crate::close::{release_window_buffers, CloseTicket, EscalationStage, TicketAction};
use crate::config::CompositorConfig;
use crate::input::InputEvent;
use host_renderer::{DrainState, EglBackend, RenderBackend as _, RenderError};

pub(crate) const FRAME_PACING_MS: u64 = 16;
const RESIZE_CONFIGURE_INTERVAL_MS: u64 = 32;
const RESIZE_SETTLE_MS: u64 = 120;

/// A click activates its toplevel before the client receives the button.
/// Existing pointer/keyboard grabs own focus until their protocol completes.
fn should_focus_on_pointer_press(
    pressed: bool,
    pointer_grabbed: bool,
    keyboard_grabbed: bool,
) -> bool {
    pressed && !pointer_grabbed && !keyboard_grabbed
}

fn surface_pointer_location(x: f64, y: f64, content_origin: Point<i32, Logical>) -> (f64, f64) {
    // Rendering maps surface -> container by adding content_origin. Input is
    // the exact inverse so centered PICO-floor padding cannot shift clicks.
    (
        x - f64::from(content_origin.x),
        y - f64::from(content_origin.y),
    )
}

fn size_limits(toplevel: &ToplevelSurface) -> (Size<i32, Logical>, Size<i32, Logical>) {
    smithay::wayland::compositor::with_states(toplevel.wl_surface(), |states| {
        let mut guard = states
            .cached_state
            .get::<smithay::wayland::shell::xdg::SurfaceCachedState>();
        let current = guard.current();
        (current.min_size, current.max_size)
    })
}

fn fixed_size(min: Size<i32, Logical>, max: Size<i32, Logical>) -> Option<Size<i32, Logical>> {
    (min.w > 0 && min.h > 0 && min == max).then_some(min)
}

fn fixed_content_origin(
    target: Size<i32, Logical>,
    geometry: Rectangle<i32, Logical>,
    min_size: Size<i32, Logical>,
    max_size: Size<i32, Logical>,
) -> Point<i32, Logical> {
    let padding: Point<i32, Logical> = if fixed_size(min_size, max_size).is_some() {
        Point::from((
            (target.w - geometry.size.w).max(0) / 2,
            (target.h - geometry.size.h).max(0) / 2,
        ))
    } else {
        Point::default()
    };
    Point::from((padding.x - geometry.loc.x, padding.y - geometry.loc.y))
}

fn constrain_configure_size(
    target: Size<i32, Logical>,
    min_size: Size<i32, Logical>,
    max_size: Size<i32, Logical>,
) -> Size<i32, Logical> {
    let min_w = min_size.w.max(1);
    let min_h = min_size.h.max(1);
    let max_w = if max_size.w > 0 { max_size.w } else { i32::MAX };
    let max_h = if max_size.h > 0 { max_size.h } else { i32::MAX };
    Size::from((target.w.clamp(min_w, max_w), target.h.clamp(min_h, max_h)))
}

/// Per-client state (one wayland client = one guest process).
pub struct ClientState {
    pub(crate) compositor_state: CompositorClientState,
    pub(crate) pid: Option<u32>,
    pub(crate) process: Option<Arc<crate::peer_process::PeerProcess>>,
    pub(crate) limiter: parking_lot::Mutex<CommitRateLimiter>,
}

impl ClientState {
    pub(crate) fn with_pid(
        pid: Option<u32>,
        process: Option<Arc<crate::peer_process::PeerProcess>>,
    ) -> Self {
        ClientState {
            compositor_state: CompositorClientState::default(),
            pid,
            process,
            limiter: parking_lot::Mutex::new(CommitRateLimiter::new()),
        }
    }
}

impl ClientData for ClientState {
    fn initialized(&self, _client_id: ClientId) {
        info!(name: "client_connected", pid = self.pid);
    }

    fn disconnected(&self, _client_id: ClientId, reason: DisconnectReason) {
        warn!(
            name: "client_disconnected",
            pid = self.pid,
            reason = format!("{reason:?}"),
        );
    }
}

/// Pending frame callbacks for one window; the pacing timer drains entries
/// after the minimum spacing.
pub(crate) struct PendingCallbacks {
    queued_at: Instant,
    pub(crate) callbacks:
        Vec<smithay::reexports::wayland_server::protocol::wl_callback::WlCallback>,
}

/// Mailbox clients can ignore both suspended and wl_surface.frame. Return
/// one slot at a time instead of waking the entire swapchain in bursts.
pub(crate) struct HiddenBuffers {
    release_at: Instant,
    buffers: VecDeque<smithay::backend::renderer::utils::Buffer>,
}

impl HiddenBuffers {
    const SLOTS: usize = 4;
    const INTERVAL: Duration = Duration::from_millis(4 * FRAME_PACING_MS);

    fn retain_pending(&mut self, tick: Instant) -> bool {
        if tick >= self.release_at {
            self.buffers.pop_front();
            self.release_at = tick + Self::INTERVAL;
        }
        !self.buffers.is_empty()
    }
}

/// Active client-authorized xdg_toplevel.move for an embedded child.
pub(crate) struct EmbeddedMove {
    pub(crate) window_id: WindowId,
    pub(crate) root_id: WindowId,
    pub(crate) start_pointer: Point<f64, Logical>,
    pub(crate) start_location: Point<i32, Logical>,
}

pub(crate) struct PendingForceStop {
    process: Arc<crate::peer_process::PeerProcess>,
    window_id: WindowId,
    requested_at: Instant,
    kill_sent: bool,
}

pub struct CoreState {
    pub dh: DisplayHandle,
    pub(crate) loop_handle: calloop::LoopHandle<'static, CoreState>,
    pub(crate) acquires: Vec<crate::acquire::Acquire>,
    pub compositor_state: CompositorState,
    pub shm_state: ShmState,
    /// minimal wl_data_device_manager (foot requires the global at startup;
    /// clipboard backend itself is Phase 6)
    pub data_device_state: DataDeviceState,
    pub primary_selection_state:
        smithay::wayland::selection::primary_selection::PrimarySelectionState,
    pub xdg_state: XdgShellState,
    pub(crate) stop_barrier: crate::stop_barrier::StopBarrier,
    /// Held so the wp_viewporter global is not destroyed.
    #[allow(dead_code)]
    pub(crate) viewporter_state: smithay::wayland::viewporter::ViewporterState,
    /// Fractional-aware clients may render at the actual presentation density.
    #[allow(dead_code)]
    pub(crate) fractional_scale_state:
        smithay::wayland::fractional_scale::FractionalScaleManagerState,
    /// Held so the zxdg_output_manager_v1 global is not destroyed.
    #[allow(dead_code)]
    pub(crate) output_manager_state: smithay::wayland::output::OutputManagerState,
    #[allow(dead_code)]
    pub(crate) output: Output,
    pub seat_state: SeatState<CoreState>,
    pub pointer: PointerHandle<CoreState>,
    pub keyboard: KeyboardHandle<CoreState>,
    pub backend: Option<EglBackend>,
    /// linux-dmabuf global state (Phase 4; global created iff the host EGL
    /// can import dmabuf - capability evidence lives in the startup
    /// gpu_capability event and files/linux/runtime/gpu-capability.json)
    pub dmabuf_state: smithay::wayland::dmabuf::DmabufState,
    pub vm: jni::JavaVM,
    pub models: HashMap<WindowId, ToplevelModel>,
    /// Globally unique Wayland object id → window. `protocol_id()` alone is
    /// client-local and collides as soon as two applications both create
    /// wl_surface#3.
    pub surface_to_window: HashMap<ObjectId, WindowId>,
    /// window → xdg toplevel handle (send_close / pending state)
    pub toplevels: HashMap<WindowId, ToplevelSurface>,
    /// Logical layout size of each target; physical Surface pixels are tracked separately.
    pub window_sizes: HashMap<WindowId, Size<i32, Logical>>,
    pub(crate) window_ui_scales: HashMap<WindowId, window_model::UiScale>,
    pub(crate) physical_surface_sizes: HashMap<WindowId, (i32, i32)>,
    /// Guest raster budget is independent of output allocation (Shared display zoom).
    pub(crate) render_surface_sizes: HashMap<WindowId, (i32, i32)>,
    pub(crate) ui_buffer_scale: i32,
    /// Radius applied to all four corners of the rendered Linux content.
    pub window_corner_radii: HashMap<WindowId, i32>,
    /// Host focus fade applied by the final content blit, never by the content pass.
    pub(crate) window_edge_fades: HashMap<WindowId, host_renderer::WindowEdgeFade>,
    /// Current xdg window geometry inside the client buffer. GTK includes
    /// transparent client-side shadow pixels outside this rectangle; the
    /// PICO container represents the geometry itself, not that shadow atlas.
    pub(crate) window_geometries: HashMap<WindowId, Rectangle<i32, Logical>>,
    /// Visible xdg geometry origin of embedded children in root-target
    /// coordinates. Only exact xdg-parented toplevels are present here.
    pub(crate) embedded_positions: HashMap<WindowId, Point<i32, Logical>>,
    /// Bottom-to-top activation order for embedded children.
    pub(crate) embedded_order: Vec<WindowId>,
    pub(crate) embedded_move: Option<EmbeddedMove>,
    /// Original root target before an oversized transient temporarily grows
    /// the PICO container. The size is restored after the last such child is
    /// gone, matching desktop dialog ownership without creating a second
    /// spatial window.
    pub(crate) embedded_root_restore_sizes: HashMap<WindowId, Size<i32, Logical>>,
    /// Last temporary target sent to the Android host. This suppresses
    /// geometry-commit feedback while PICO applies the asynchronous resize.
    pub(crate) embedded_root_requested_sizes: HashMap<WindowId, Size<i32, Logical>>,
    /// Children which must be centered after their root Surface reaches the
    /// requested temporary size. Other (possibly user-dragged) dialogs keep
    /// their current location when the root is resized.
    pub(crate) embedded_recenter_pending: HashSet<WindowId>,
    pub(crate) last_resize_configure: HashMap<WindowId, Instant>,
    pub(crate) resize_settle_deadlines: HashMap<WindowId, Instant>,
    pub(crate) resize_feedback: HashMap<WindowId, window_model::ResizeFeedback>,
    pub callbacks: Arc<dyn CompositorCallbacks>,
    pub config: CompositorConfig,
    pub pending_callbacks: HashMap<WindowId, PendingCallbacks>,
    pub(crate) hidden_buffers: HashMap<WindowId, HiddenBuffers>,
    /// Deferred imports retry on the existing timer even for static first frames.
    pub(crate) pending_renders: HashMap<WindowId, Instant>,
    /// Overloaded clients keep their newest surface state; one dirty root per target.
    pub(crate) coalesced_renders: HashSet<WindowId>,
    /// Latest effect state only; no Guest imports or new-content callbacks.
    pub(crate) pending_effect_renders: HashSet<WindowId>,
    pub(crate) effect_flush_scheduled: bool,
    pub(crate) host_presentation_revisions: HashMap<WindowId, u32>,
    pub(crate) active_surface_handles: HashMap<WindowId, host_renderer::SurfaceHandle>,
    pub(crate) submitted_surface_handles: HashMap<WindowId, (host_renderer::SurfaceHandle, u32, [[i32; 4]; 2])>,
    pub(crate) retired_target_drains: HashSet<WindowId>,
    pub(crate) presentation_attempts: HashMap<WindowId, Instant>,
    pub(crate) failed_presentation_revisions: HashMap<WindowId, u32>,
    pub last_callback_tick: HashMap<WindowId, Instant>,
    /// Latest timer permission, also consumable by a commit arriving after
    /// that timer ran without a pending callback. One permission per window.
    pub(crate) current_callback_tick: Option<Instant>,
    /// input serial counter
    pub serial: u32,
    /// keyboard/pointer focused window
    pub focused: Option<WindowId>,
    /// focus requested before the window mapped; applied on first present
    pub(crate) pending_focus: Option<WindowId>,
    /// the single wl_seat (popup grabs need the seat handle)
    pub seat: smithay::input::Seat<CoreState>,
    pub(crate) last_buffer_path_event: HashMap<WindowId, Instant>,
    /// Coalesced presentation metadata; the final title must never be dropped.
    pub(crate) metadata_updates: crate::metadata_updates::MetadataUpdates<WindowId>,
    /// xdg popup tracking/grab state (Phase 5)
    pub popup_manager: smithay::desktop::PopupManager,
    /// active popup grab (dismissed on outside press / window close)
    pub(crate) popup_grab: Option<smithay::desktop::PopupGrab<CoreState>>,
    /// per-surface last-rendered commit counter (new-buffer damage triggers)
    pub(crate) rendered_commits:
        HashMap<ObjectId, smithay::backend::renderer::utils::CommitCounter>,
    /// debug visibility pins + the last activity-reported tier per window
    pub(crate) pinned_visibility: HashMap<WindowId, VisibilityLevel>,
    pub(crate) last_reported_visibility: HashMap<WindowId, VisibilityLevel>,
    /// monotonic epoch for frame callback timestamps
    pub(crate) started: Instant,
    pub(crate) last_pointer: (f64, f64),
    /// Exact Debug trace closes the Android -> seat batching evidence gap.
    /// Set by a drag-relevant motion/button and consumed by PointerFrame.
    pub(crate) pointer_trace_pending: bool,
    pub(crate) last_pointer_flush: Option<(WindowId, Instant)>,
    /// Open close tickets (survive model removal until fully converged).
    pub(crate) close_tickets: HashMap<WindowId, CloseTicket>,
    pub(crate) force_stops: Vec<PendingForceStop>,
    /// window -> wayland client id (session-local association; filled at
    /// toplevel creation, never persisted)
    pub(crate) window_to_client: HashMap<WindowId, ClientId>,
    pub(crate) last_ime_enabled: bool,
    pub(crate) last_ime_window: Option<WindowId>,
    pub(crate) last_ime_config: (u32, u32),
    pub(crate) last_ime_cursor: Option<[i32; 6]>,
    pub(crate) ime_generation: u64,
    pub(crate) last_ime_generation: u64,
    pub(crate) clipboard_transfers: Arc<std::sync::atomic::AtomicUsize>,
    pub(crate) clipboard_readers: Arc<std::sync::atomic::AtomicUsize>,
    pub(crate) guest_selection: Option<(smithay::wayland::selection::SelectionSource, i64)>,
    pub(crate) primary_selection: Option<(WindowId, smithay::wayland::selection::SelectionSource)>,
    pub(crate) client_drag: Option<crate::dnd::ClientDrag>,
    pub(crate) last_input_time_ms: u32,
    pub(crate) pressed_pointer_buttons: std::collections::HashSet<u32>,
    pub fatal: Option<(i32, String)>,
}


fn event_window_id(event: &InputEvent) -> &WindowId {
    match event {
        InputEvent::PointerMotion { window_id, .. }
        | InputEvent::PointerButton { window_id, .. }
        | InputEvent::PointerAxis { window_id, .. }
        | InputEvent::PointerFrame { window_id, .. }
        | InputEvent::Key { window_id, .. } => window_id,
    }
}

/// Resolve the actual render target, not a requested but uncommitted migration.
fn presentation_root<'a>(
    models: &'a HashMap<WindowId, ToplevelModel>,
    window_id: &'a WindowId,
) -> &'a WindowId {
    let mut current = window_id;
    for _ in 0..=models.len() {
        let Some(model) = models.get(current) else {
            break;
        };
        if model.presentation != PresentationMode::ParentEmbedded {
            break;
        }
        let Some(parent) = model.presentation_parent_id.as_ref() else {
            break;
        };
        current = parent;
    }
    current
}

/// Embedded dialogs do not receive host visibility updates of their own.
/// Resolve the live tier rather than copying it across reparent/rollback.
fn frame_visibility(
    models: &HashMap<WindowId, ToplevelModel>,
    pins: &HashMap<WindowId, VisibilityLevel>,
    window_id: &WindowId,
) -> Option<VisibilityLevel> {
    let model = models.get(window_id).filter(|m| !m.unmapped())?;
    if model.presentation == PresentationMode::ParentEmbedded && !pins.contains_key(window_id) {
        if let Some(root) = models.get(presentation_root(models, window_id)) {
            return Some(root.visibility);
        }
    }
    Some(model.visibility)
}

impl CoreState {
    pub(crate) fn is_embedded(&self, window_id: &WindowId) -> bool {
        self.models
            .get(window_id)
            .is_some_and(|model| model.presentation == PresentationMode::ParentEmbedded)
    }

    pub(super) fn root_window_ref<'a>(&'a self, window_id: &'a WindowId) -> &'a WindowId {
        presentation_root(&self.models, window_id)
    }

    pub(crate) fn root_window_id(&self, window_id: &WindowId) -> WindowId {
        self.root_window_ref(window_id).clone()
    }

    fn embedded_children_top_first<'a>(&'a self, root_id: &'a WindowId) -> impl Iterator<Item = &'a WindowId> + 'a {
        self.embedded_order
            .iter()
            .rev()
            .filter(move |id| {
                self.root_window_ref(id) == root_id
                    && self.models.get(*id).is_some_and(|model| {
                        model.presentation == PresentationMode::ParentEmbedded
                            && (model.presented() || model.is_mappable())
                    })
            })
    }

    fn preferred_focus_window(&self, root_id: &WindowId) -> WindowId {
        self.embedded_children_top_first(root_id)
            .next()
            .unwrap_or(root_id).clone()
    }

    fn embedded_visible_rect(&self, window_id: &WindowId) -> Option<Rectangle<i32, Logical>> {
        let location = self.embedded_positions.get(window_id).copied()?;
        let geometry = self.window_geometries.get(window_id).copied()?;
        Some(Rectangle::new(location, geometry.size))
    }

    pub(crate) fn clamp_embedded_location(
        &self,
        root_id: &WindowId,
        size: Size<i32, Logical>,
        location: Point<i32, Logical>,
    ) -> Point<i32, Logical> {
        let target = self
            .window_sizes
            .get(root_id)
            .copied()
            .unwrap_or(Size::from((
                self.config.window_width,
                self.config.window_height,
            )));
        let max_x = (target.w - size.w).max(0);
        let max_y = (target.h - size.h).max(0);
        Point::from((location.x.clamp(0, max_x), location.y.clamp(0, max_y)))
    }

    /// Center a newly mapped dialog over its immediate parent, then clamp it
    /// into the root target so small PICO minimum surfaces never pin content
    /// to the upper-left corner.
    pub(crate) fn ensure_embedded_position(&mut self, window_id: &WindowId) {
        if self.embedded_positions.contains_key(window_id) {
            return;
        }
        let Some(model) = self.models.get(window_id) else {
            return;
        };
        let Some(parent_id) = model.presentation_parent_id.clone() else {
            return;
        };
        let root_id = self.root_window_id(window_id);
        let Some(geometry) = self.window_geometries.get(window_id).copied() else {
            return;
        };
        let parent_rect = if parent_id == root_id {
            self.window_content_layout(&root_id).1
        } else {
            self.embedded_visible_rect(&parent_id)
                .unwrap_or_else(|| self.window_content_layout(&root_id).1)
        };
        let target = self
            .window_sizes
            .get(&root_id)
            .copied()
            .unwrap_or(Size::from((
                self.config.window_width,
                self.config.window_height,
            )));
        let centered = centered_child_position(
            (target.w, target.h),
            (parent_rect.loc.x, parent_rect.loc.y),
            (parent_rect.size.w, parent_rect.size.h),
            (geometry.size.w, geometry.size.h),
        );
        let location = Point::from(centered);
        self.embedded_positions.insert(window_id.clone(), location);
        self.embedded_order.retain(|id| id != window_id);
        self.embedded_order.push(window_id.clone());
        info!(
            name: "embedded_toplevel_positioned",
            window_id = window_id.0,
            parent_id = parent_id.0,
            root_id = root_id.0,
            x = location.x,
            y = location.y,
            width = geometry.size.w,
            height = geometry.size.h,
        );
    }

    /// Ensure every explicitly parented toplevel fits inside its one PICO
    /// root Surface. PICO has no child WindowContainer ownership API in this
    /// path, so an oversized desktop dialog temporarily grows the existing
    /// root container; it never becomes an independent spatial window.
    pub(crate) fn refresh_embedded_root_capacity(
        &mut self,
        root_id: &WindowId,
        recenter_window: Option<&WindowId>,
    ) {
        let Some(current) = self.window_sizes.get(root_id).copied() else {
            return;
        };
        let restore = self
            .embedded_root_restore_sizes
            .get(root_id)
            .copied()
            .unwrap_or(current);
        let child_sizes = self
            .embedded_order
            .iter()
            .filter(|child_id| self.root_window_ref(child_id) == root_id)
            .filter_map(|child_id| self.window_geometries.get(child_id).map(|g| g.size))
            .map(|size| (size.w, size.h));
        let required = embedded_root_target((restore.w, restore.h), child_sizes);
        let required = Size::from(required);

        if !self.embedded_root_restore_sizes.contains_key(root_id) {
            if required.w <= current.w && required.h <= current.h {
                return;
            }
            self.embedded_root_restore_sizes
                .insert(root_id.clone(), current);
        }

        if self.embedded_root_requested_sizes.get(root_id) == Some(&required) {
            return;
        }
        if let Some(window_id) = recenter_window {
            self.embedded_recenter_pending.insert(window_id.clone());
        }

        self.embedded_root_requested_sizes
            .insert(root_id.clone(), required);
        let scale = self.ui_scale(root_id);
        self.callbacks.on_window_resize_request(
            root_id.0.clone(),
            scale.pixels(required.w),
            scale.pixels(required.h),
            true,
        );
        if required == restore {
            self.embedded_root_restore_sizes.remove(root_id);
            self.embedded_root_requested_sizes.remove(root_id);
            info!(
                name: "embedded_root_resize_restored",
                root_id = root_id.0,
                width = required.w,
                height = required.h,
            );
        } else {
            info!(
                name: "embedded_root_resize_requested",
                root_id = root_id.0,
                current_width = current.w,
                current_height = current.h,
                restore_width = restore.w,
                restore_height = restore.h,
                required_width = required.w,
                required_height = required.h,
            );
        }
    }

    fn tree_origin_in_target(&self, window_id: &WindowId) -> Point<i32, Logical> {
        if self.is_embedded(window_id) {
            let visible = self
                .embedded_positions
                .get(window_id)
                .copied()
                .unwrap_or_default();
            let geometry_loc = self
                .window_geometries
                .get(window_id)
                .map(|geometry| geometry.loc)
                .unwrap_or_default();
            visible - geometry_loc
        } else {
            self.window_content_layout(window_id).0
        }
    }

    fn render_budget(&self, id: &WindowId, width: i32, height: i32) -> (i32, i32) {
        let host = (width.max(1), height.max(1));
        self.models.get(id).map_or(host, |model| {
            model.render_pixels(host, self.embedded_root_requested_sizes.contains_key(id))
        })
    }

    /// Paint/input scale only. Never advertise this to Wayland or use it for configure.
    pub(crate) fn presentation_scale(&self, id: &WindowId) -> f64 {
        let root = self.root_window_ref(id);
        let zoom = self.physical_surface_sizes.get(root)
            .zip(self.render_surface_sizes.get(root))
            .map(|((w, h), (rw, rh))| (*w as f64 / *rw as f64).min(*h as f64 / *rh as f64))
            .unwrap_or(1.0);
        self.ui_scale(root).factor() * zoom
    }

    fn window_content_layout(
        &self,
        window_id: &WindowId,
    ) -> (Point<i32, Logical>, Rectangle<i32, Logical>) {
        let target = self
            .window_sizes
            .get(window_id)
            .copied()
            .unwrap_or(Size::from((
                self.config.window_width,
                self.config.window_height,
            )));
        let target_rect = Rectangle::from_size(target);
        let Some(geometry) = self.window_geometries.get(window_id).copied() else {
            return (Point::default(), target_rect);
        };
        let origin = if let Some(toplevel) = self.toplevels.get(window_id) {
            let (min_size, max_size) = size_limits(toplevel);
            fixed_content_origin(target, geometry, min_size, max_size)
        } else {
            Point::from((-geometry.loc.x, -geometry.loc.y))
        };
        let visible = Rectangle::new(origin + geometry.loc, geometry.size)
            .intersection(target_rect)
            .unwrap_or_else(|| Rectangle::new(Point::default(), Size::from((0, 0))));
        (origin, visible)
    }

    /// Queue every frame callback owned by a window until a pacing tick is
    /// available. Multiple surfaces can commit within one timer interval;
    /// replacing the existing entry would permanently orphan the older
    /// callbacks and can stall a frame-driven client such as GTK.
    pub(crate) fn queue_frame_callbacks(
        &mut self,
        window_id: WindowId,
        callbacks: Vec<smithay::reexports::wayland_server::protocol::wl_callback::WlCallback>,
    ) {
        use std::collections::hash_map::Entry;

        if callbacks.is_empty() {
            return;
        }
        match self.pending_callbacks.entry(window_id.clone()) {
            Entry::Occupied(mut entry) => {
                entry.get_mut().callbacks.extend(callbacks);
            }
            Entry::Vacant(entry) => {
                entry.insert(PendingCallbacks {
                    queued_at: Instant::now(),
                    callbacks,
                });
            }
        }
        // A client can finish just after the timer inspected an empty queue.
        // Do not add another whole interval if this window has not consumed
        // the current tick. This is still paced, not callback-on-every-commit.
        if let Some(tick) = self.current_callback_tick {
            if self.send_due_frame_callbacks(&window_id, tick) {
                let _ = self.dh.flush_clients();
            }
        }
    }

    fn send_due_frame_callbacks(&mut self, window: &WindowId, tick: Instant) -> bool {
        // A pending import has not consumed the current content yet. Keep its
        // callbacks queued while the maintenance timer retries the fence;
        // otherwise the producer can continually replace the pending image.
        if self
            .pending_renders
            .contains_key(self.root_window_ref(window))
        {
            return false;
        }
        let Some(pace) = self.callback_pace(window) else {
            return false;
        };
        if !window_model::callback_due(self.last_callback_tick.get(window).copied(), tick, pace) {
            return false;
        }
        let Some((queued_window, pending)) = self.pending_callbacks.remove_entry(window) else {
            return false;
        };
        let now_ms = self.now_ms();
        let count = pending.callbacks.len();
        for callback in pending.callbacks {
            callback.done(now_ms);
        }
        if let Some(flush) = self.recent_pointer_flush(window) {
            debug!(
                name: "pointer_callback_done",
                window_id = window.0,
                flush_us = flush.duration_since(self.started).as_micros() as u64,
                since_flush_us = flush.elapsed().as_micros() as u64,
                oldest_queue_us = pending.queued_at.elapsed().as_micros() as u64,
                count,
            );
        }
        self.last_callback_tick.insert(queued_window, tick);
        true
    }

    pub(crate) fn next_serial(&mut self) -> Serial {
        self.serial = self.serial.wrapping_add(1);
        Serial::from(self.serial)
    }

    /// Monotonic timestamp for Wayland events: ms since compositor start.
    pub(crate) fn now_ms(&self) -> u32 {
        self.started.elapsed().as_millis() as u32
    }

    /// The surface that input targeting `window_id` should reach, if the
    /// window is (or is about to be) presentable.
    fn focus_target(&self, window_id: &WindowId) -> Option<WlSurface> {
        let model = self.models.get(window_id)?;
        if !(model.presented() || model.is_mappable()) {
            return None;
        }
        self.toplevels
            .get(window_id)
            .map(|t| t.wl_surface().clone())
    }

    fn focused_surface(&self) -> Option<WlSurface> {
        let window = self.focused.as_ref()?;
        self.focus_target(window)
    }

    fn tree_origin_in_root_space(
        &self,
        window_id: &WindowId,
        root_id: &WindowId,
    ) -> Point<i32, Logical> {
        if window_id == root_id {
            (0, 0).into()
        } else {
            self.tree_origin_in_target(window_id) - self.tree_origin_in_target(root_id)
        }
    }

    fn pointer_focus_in_tree(
        &self,
        window_id: &WindowId,
        root_id: &WindowId,
        point: Point<f64, Logical>,
    ) -> Option<(WlSurface, Point<f64, Logical>)> {
        let toplevel = self.focus_target(window_id)?;
        let tree_origin = self.tree_origin_in_root_space(window_id, root_id);
        let toplevel_geometry_loc = self
            .window_geometries
            .get(window_id)
            .map(|geometry| geometry.loc)
            .unwrap_or_default();
        for (popup, popup_offset) in smithay::desktop::PopupManager::popups_for_surface(&toplevel) {
            let popup_origin = tree_origin
                + host_renderer::popup_surface_offset(
                    toplevel_geometry_loc,
                    popup_offset,
                    popup.geometry().loc,
                );
            if let Some((surface, origin)) = smithay::desktop::utils::under_from_surface_tree(
                popup.wl_surface(),
                point,
                popup_origin,
                WindowSurfaceType::ALL,
            ) {
                return Some((surface, origin.to_f64()));
            }
        }
        smithay::desktop::utils::under_from_surface_tree(
            &toplevel,
            point,
            tree_origin,
            WindowSurfaceType::ALL,
        )
        .map(|(surface, origin)| (surface, origin.to_f64()))
    }

    /// Hit-test the same parent/child/popup tree and offsets used by the
    /// renderer. Coordinates are in the root toplevel wl_surface space.
    fn pointer_focus_at(
        &self,
        window_id: &WindowId,
        x: f64,
        y: f64,
    ) -> Option<(WlSurface, Point<f64, Logical>)> {
        let root_id = self.root_window_ref(window_id);
        let point = Point::<f64, Logical>::from((x, y));
        for child in self.embedded_children_top_first(root_id) {
            if let Some(focus) = self.pointer_focus_in_tree(child, root_id, point) {
                return Some(focus);
            }
            // A miss on the first modal blocks everything beneath it, including the root.
            if self.models.get(child).is_some_and(|model| model.modal) {
                return None;
            }
        }
        self.pointer_focus_in_tree(root_id, root_id, point)
    }

    fn popup_contains_point(
        &self,
        window_id: &WindowId,
        popup_surface: &WlSurface,
        x: f64,
        y: f64,
    ) -> bool {
        let root_id = self.root_window_ref(window_id);
        let point = Point::<f64, Logical>::from((x, y));
        self.embedded_children_top_first(root_id).chain(std::iter::once(root_id)).any(|candidate| {
            let Some(toplevel) = self.focus_target(candidate) else {
                return false;
            };
            let tree_origin = self.tree_origin_in_root_space(candidate, root_id);
            let geometry_loc = self
                .window_geometries
                .get(candidate)
                .map(|geometry| geometry.loc)
                .unwrap_or_default();
            smithay::desktop::PopupManager::popups_for_surface(&toplevel).any(
                |(popup, popup_offset)| {
                    if popup.wl_surface() != popup_surface {
                        return false;
                    }
                    let popup_origin = tree_origin
                        + host_renderer::popup_surface_offset(
                            geometry_loc,
                            popup_offset,
                            popup.geometry().loc,
                        );
                    smithay::desktop::utils::under_from_surface_tree(
                        popup.wl_surface(),
                        point,
                        popup_origin,
                        WindowSurfaceType::ALL,
                    )
                    .is_some()
                },
            )
        })
    }

    fn send_pointer_motion(&mut self, window_id: &WindowId, time_ms: u32) {
        let (x, y) = self.last_pointer;
        let target = self.pointer_focus_at(window_id, x, y);
        let pointer = self.pointer.clone();
        let location = Point::from((x, y));
        let time = InputTime::from_millis(time_ms);
        // A surface transition establishes a new coordinate origin. Within a
        // surface, pair each position (including scroll re-positioning) with
        // its delta so Xwayland keeps motion and axes on one XI2 device.
        if let Some((surface, _)) = &target {
            if pointer.current_focus().as_ref() == Some(surface) {
                let delta = location - pointer.current_location();
                pointer.relative_motion(
                    &mut *self,
                    target.clone(),
                    &RelativeMotionEvent {
                        delta,
                        // Host positions already include pointer acceleration.
                        delta_unaccel: delta,
                        time,
                    },
                );
            }
        }
        let event = MotionEvent { location, serial: self.next_serial(), time };
        pointer.motion(&mut *self, target, &event);
    }

    pub(crate) fn ensure_keyboard_focus(&mut self, window_id: &WindowId) {
        let Some(surface) = self.focus_target(window_id) else {
            return;
        };
        let current = self.keyboard.current_focus();
        if current.as_ref().map(|s| s == &surface).unwrap_or(false) {
            return;
        }
        self.focused = Some(window_id.clone());
        let serial = self.next_serial();
        let keyboard = self.keyboard.clone();
        keyboard.set_focus(&mut *self, Some(surface), serial);
        info!(name: "seat_focus", window_id = window_id.0, focused = true);
    }
    // Only correlate nearby events on the same window tree. A commit is
    // not an acknowledgement that the client processed a particular input.
    pub(super) fn recent_pointer_flush(&self, window: &WindowId) -> Option<Instant> {
        let (root, at) = self.last_pointer_flush.as_ref()?;
        (root == self.root_window_ref(window) && at.elapsed() < Duration::from_secs(2))
            .then_some(*at)
    }

    pub(crate) fn handle_input(&mut self, event: InputEvent) {
        if self.is_embedded(event_window_id(&event))
            && !matches!(
                &event,
                InputEvent::PointerButton { pressed: false, .. }
                    | InputEvent::PointerFrame { .. }
                    | InputEvent::Key { pressed: false, .. }
            )
        {
            return;
        }
        self.last_input_time_ms = match &event {
            InputEvent::PointerMotion { time_ms, .. }
            | InputEvent::PointerButton { time_ms, .. }
            | InputEvent::PointerAxis { time_ms, .. }
            | InputEvent::PointerFrame { time_ms, .. }
            | InputEvent::Key { time_ms, .. } => *time_ms,
        };
        // 1Hz-aggregated receipt (native JSONL layer rate-limits by event
        // name); type + count only, never key codes or content
        let kind = match &event {
            InputEvent::PointerMotion { .. }
            | InputEvent::PointerButton { .. }
            | InputEvent::PointerAxis { .. }
            | InputEvent::PointerFrame { .. } => "pointer",
            InputEvent::Key { .. } => "key",
        };
        debug!(
            name: "input_event",
            window_id = event_window_id(&event).0,
            kind = kind,
            count = 1,
        );
        // clone the handles first: the input methods take &mut *self while the
        // handle itself borrows self (smithay's canonical pattern)
        let pointer = self.pointer.clone();
        let keyboard = self.keyboard.clone();
        match event {
            InputEvent::PointerMotion {
                window_id,
                x,
                y,
                time_ms,
            } => {
                let root_id = self.root_window_id(&window_id);
                let (content_origin, _) = self.window_content_layout(&root_id);
                let scale = self.presentation_scale(&root_id);
                let (x, y) = surface_pointer_location(
                    x / scale,
                    y / scale,
                    content_origin,
                );
                let pointer_location = Point::<f64, Logical>::from((x, y));
                if let Some(active) = self.embedded_move.as_ref().filter(|m| m.root_id == root_id) {
                    let delta = pointer_location - active.start_pointer;
                    let requested = active.start_location.to_f64() + delta;
                    let moving_id = active.window_id.clone();
                    let size = self
                        .window_geometries
                        .get(&moving_id)
                        .map(|geometry| geometry.size)
                        .unwrap_or(Size::from((1, 1)));
                    let location =
                        self.clamp_embedded_location(&root_id, size, requested.to_i32_round());
                    self.embedded_positions.insert(moving_id.clone(), location);
                    self.render_current(&moving_id);
                }
                let grabbed_before = pointer.is_grabbed();
                if grabbed_before {
                    debug!(
                        name: "pointer_motion_detail",
                        window_id = window_id.0,
                        x = x,
                        y = y,
                        time_ms = time_ms,
                        grabbed_before = grabbed_before,
                    );
                    self.pointer_trace_pending = true;
                }
                self.last_pointer = (x, y);
                self.send_pointer_motion(&window_id, time_ms);
            }
            InputEvent::PointerButton {
                window_id,
                button,
                pressed,
                time_ms,
            } => {
                // Android hands pointer capture to its drag layer with CANCEL,
                // and focus cleanup can arrive through either Activity. Only
                // the versioned drag channel may finish an active DnD grab.
                if self.client_drag.is_some() {
                    return;
                }
                if pressed {
                    self.pressed_pointer_buttons.insert(button);
                } else {
                    self.pressed_pointer_buttons.remove(&button);
                }
                let grabbed_before = pointer.is_grabbed();
                // Match Smithay's anvil/smallvil click-to-focus ordering:
                // keyboard.enter must precede the activating pointer.button.
                // PICO can report container focus a few milliseconds after
                // dispatching the first re-entry click, so relying only on
                // that asynchronous callback makes GTK consume the click as
                // activation without delivering the intended operation.
                if should_focus_on_pointer_press(pressed, grabbed_before, keyboard.is_grabbed()) {
                    let target_window = self
                        .pointer_focus_at(&window_id, self.last_pointer.0, self.last_pointer.1)
                        .and_then(|(surface, _)| self.owning_window(&surface))
                        .unwrap_or_else(|| self.preferred_focus_window(&window_id));
                    self.ensure_keyboard_focus(&target_window);
                    if self.is_embedded(&target_window) {
                        self.embedded_order.retain(|id| id != &target_window);
                        self.embedded_order.push(target_window.clone());
                        self.render_current(&target_window);
                    }
                }
                if !self.is_embedded(&window_id) {
                    self.send_pointer_motion(&window_id, time_ms);
                }
                if pressed {
                    // popup grab dismissal: press outside the topmost popup
                    self.dismiss_popup_on_outside_press(
                        &window_id,
                        self.last_pointer.0,
                        self.last_pointer.1,
                    );
                }
                let event = ButtonEvent {
                    serial: self.next_serial(),
                    time: InputTime::from_millis(time_ms),
                    button,
                    state: if pressed {
                        ButtonState::Pressed
                    } else {
                        ButtonState::Released
                    },
                };
                pointer.button(&mut *self, &event);
                if !pressed {
                    if let Some(active) = self.embedded_move.take() {
                        info!(
                            name: "embedded_toplevel_move_ended",
                            window_id = active.window_id.0,
                        );
                    }
                }
                let grabbed_after = pointer.is_grabbed();
                debug!(
                    name: "pointer_button_detail",
                    window_id = window_id.0,
                    button = button,
                    pressed = pressed,
                    time_ms = time_ms,
                    serial = self.serial,
                    x = self.last_pointer.0,
                    y = self.last_pointer.1,
                    grabbed_before = grabbed_before,
                    grabbed_after = grabbed_after,
                );
                self.pointer_trace_pending = true;
            }
            InputEvent::PointerAxis {
                window_id,
                vertical,
                horizontal,
                source,
                time_ms,
            } => {
                // The caller has already committed pointer motion in its own
                // frame. GTK 3 delivers only the motion when a compositor
                // combines motion and axis in one wl_pointer frame, silently
                // starving the scroll event (Chromium tolerates that form).
                let axis_source = match source {
                    crate::input::PointerAxisSource::Wheel => AxisSource::Wheel,
                    crate::input::PointerAxisSource::Finger => AxisSource::Finger,
                };
                let scale = self.presentation_scale(&window_id);
                let (vertical, horizontal) = if source == crate::input::PointerAxisSource::Finger {
                    (vertical / scale, horizontal / scale)
                } else {
                    (vertical, horizontal)
                };
                let mut frame = AxisFrame::new(InputTime::from_millis(time_ms)).source(axis_source);
                // A zero finger batch is the host's explicit gesture end/cancel.
                // wl_pointer requires axis_stop on release; wheel zero remains a no-op.
                if source == crate::input::PointerAxisSource::Finger
                    && vertical == 0.0
                    && horizontal == 0.0
                {
                    frame = frame.stop(Axis::Vertical).stop(Axis::Horizontal);
                }
                if vertical != 0.0 {
                    frame = frame.value(Axis::Vertical, vertical);
                    if source == crate::input::PointerAxisSource::Wheel {
                        frame = frame.v120(Axis::Vertical, (vertical / 8.0 * 120.0).round() as i32);
                    }
                }
                if horizontal != 0.0 {
                    frame = frame.value(Axis::Horizontal, horizontal);
                    if source == crate::input::PointerAxisSource::Wheel {
                        frame =
                            frame.v120(Axis::Horizontal, (horizontal / 8.0 * 120.0).round() as i32);
                    }
                }
                pointer.axis(&mut *self, frame);
            }
            InputEvent::PointerFrame { window_id, time_ms } => {
                let trace = self.pointer_trace_pending && tracing::enabled!(tracing::Level::DEBUG);
                let start = trace.then(Instant::now);
                pointer.frame(&mut *self);
                // Finish the whole pointer batch before returning to calloop.
                // Otherwise an idle client may wait until the maintenance tick.
                let _ = self.dh.flush_clients();
                if let Some(start) = start {
                    let flushed = Instant::now();
                    self.last_pointer_flush = Some((self.root_window_id(&window_id), flushed));
                    debug!(
                        name: "pointer_frame_detail",
                        window_id = window_id.0,
                        time_ms = time_ms,
                        flush_us = flushed.duration_since(self.started).as_micros() as u64,
                        frame_flush_us = flushed.duration_since(start).as_micros() as u64,
                        grabbed_before = pointer.is_grabbed(),
                    );
                }
                self.pointer_trace_pending = false;
            }
            InputEvent::Key {
                window_id,
                scan_code,
                pressed,
                time_ms,
            } => {
                if scan_code <= 0 || scan_code > 255 {
                    return; // KEYCODE_UNKNOWN / out of range: drop
                }
                let focus_window = self.preferred_focus_window(&self.root_window_id(&window_id));
                self.ensure_keyboard_focus(&focus_window);
                let keycode = smithay::input::keyboard::Keycode::new((scan_code as u32) + 8);
                let state = if pressed {
                    KeyState::Pressed
                } else {
                    KeyState::Released
                };
                let serial = self.next_serial();
                keyboard.input(
                    self,
                    keycode,
                    state,
                    serial,
                    InputTime::from_millis(time_ms),
                    |_, _, _| smithay::input::keyboard::FilterResult::<()>::Forward,
                );
            }
        }
    }

    /// Keep xdg activation tied to the actual seat owner, including popup and
    /// subsurface focus. An unrelated visibility/resize configure must never
    /// replay a stale Activated state to a client.
    pub(crate) fn sync_toplevel_activation(&mut self, focused: Option<&WlSurface>) {
        use smithay::reexports::wayland_protocols::xdg::shell::server::xdg_toplevel::State;
        let owner = focused.and_then(|surface| self.owning_window(surface));
        for (id, toplevel) in &self.toplevels {
            let activated = owner.as_ref() == Some(id);
            let changed = toplevel.with_pending_state(|state| {
                let changed = state.states.contains(State::Activated) != activated;
                if activated {
                    state.states.set(State::Activated);
                } else {
                    state.states.unset(State::Activated);
                }
                changed
            });
            if changed {
                if toplevel.is_initial_configure_sent() {
                    toplevel.send_pending_configure();
                }
                info!(name: "toplevel_activation_changed", window_id = id.0, activated);
            }
        }
        let _ = self.dh.flush_clients();
    }

    pub(crate) fn handle_focus(&mut self, window_id: WindowId, focused: bool) {
        if self.is_embedded(&window_id) {
            return;
        }
        let keyboard = self.keyboard.clone();
        if focused {
            let root_id = self.root_window_id(&window_id);
            let focus_window = self.preferred_focus_window(&root_id);
            self.focused = Some(focus_window.clone());
            let surface = self.focused_surface();
            if let Some(s) = surface {
                self.pending_focus = None;
                let serial = self.next_serial();
                keyboard.set_focus(&mut *self, Some(s), serial);
            } else {
                // window not ready yet: apply when it maps
                self.pending_focus = Some(focus_window);
            }
        } else if self
            .focused
            .as_ref()
            .is_some_and(|focused_id| self.root_window_id(focused_id) == window_id)
        {
            self.focused = None;
            self.pending_focus = None;
            let serial = self.next_serial();
            keyboard.set_focus(&mut *self, None, serial);
        }
    }

    /// Applies a focus that was requested before the window mapped.
    pub(crate) fn maybe_apply_pending_focus(&mut self, window_id: &WindowId) {
        if self.pending_focus.as_ref() != Some(window_id) {
            return;
        }
        let Some(surface) = self.focus_target(window_id) else {
            return;
        };
        self.pending_focus = None;
        let serial = self.next_serial();
        let keyboard = self.keyboard.clone();
        keyboard.set_focus(&mut *self, Some(surface), serial);
    }

    /// A reveal can precede SurfaceReady. In that case the attach replays
    /// Smithay's retained buffer; an embedded window uses its root's target.
    pub(crate) fn render_current(&mut self, window_id: &WindowId) {
        if !self.toplevels.contains_key(window_id)
            || !self.active_surface_handles.contains_key(self.root_window_ref(window_id))
        {
            return;
        }
        let render_result = self.render_tree(window_id);
        match render_result {
            Ok(stats) => self.emit_buffer_path(window_id, &stats),
            Err(RenderError::FrameDeferred(_)) => return,
            Err(e) => {
                warn!(
                    name: "render_failed",
                    window_id = window_id.0,
                    detail = format!("{e}"),
                );
                return;
            }
        }
        self.mark_group_presented(window_id);
    }

    /// One root-target swap can present several toplevels. Mark every tree
    /// that satisfied its map gate, including a child that committed before
    /// the parent's Android Surface arrived.
    pub(crate) fn mark_group_presented(&mut self, window_id: &WindowId) {
        let root_id = self.root_window_id(window_id);
        let real_content = self.models.get(&root_id).is_some_and(|model| {
            model.has_buffer()
                && model.configure_acked()
                && (model.presented() || model.is_mappable())
        });
        let resize_committed = self
            .resize_feedback
            .get(&root_id)
            .is_none_or(|feedback| !feedback.awaiting_reply());
        // Snapshot once: presentation and pending focus below mutate the window group.
        let children: Vec<_> = self.embedded_children_top_first(&root_id).cloned().collect();
        if real_content && resize_committed {
            if let (Some(handle), Some(revision)) = (
                self.active_surface_handles.get(&root_id).copied(),
                self.host_presentation_revisions.get(&root_id).copied(),
            ) {
                // The visible body rect inside the target Surface, never its allocation size.
                // A root that hosts embedded children keeps the full target as its interactive area.
                let (content_rect, render_rect) = if children.is_empty() {
                    let (_, rect) = self.window_content_layout(&root_id);
                    // A later Android layout may already have a different output scale
                    // when the host receives this frame. Preserve both coordinate spaces.
                    let pixels = |scale| {
                        let r = rect.to_physical_precise_round(scale);
                        [r.loc.x, r.loc.y, r.size.w, r.size.h]
                    };
                    (pixels(self.presentation_scale(&root_id)), pixels(self.ui_scale(&root_id).factor()))
                } else {
                    let scale = self.ui_scale(&root_id);
                    let (width, height) = self
                        .physical_surface_sizes
                        .get(&root_id)
                        .copied()
                        .unwrap_or_else(|| {
                            let logical = self.window_sizes.get(&root_id).copied().unwrap_or(Size::from((
                                self.config.window_width,
                                self.config.window_height,
                            )));
                            (scale.pixels(logical.w), scale.pixels(logical.h))
                        });
                    let (rw, rh) = self.render_surface_sizes.get(&root_id).copied().unwrap_or((width, height));
                    ([0, 0, width, height], [0, 0, rw, rh])
                };
                let submitted = (handle, revision, [content_rect, render_rect]);
                if self.submitted_surface_handles.get(&root_id) != Some(&submitted) {
                    let previous = self.submitted_surface_handles.insert(root_id.clone(), submitted);
                    // Trace a new endpoint or client raster, not every step of a display drag.
                    if self.models[&root_id].fixed_render_pixels.is_some()
                        && previous.is_none_or(|(old, _, rects)| old != handle || rects[1] != render_rect)
                    {
                        info!(
                            name: "window_frame_geometry",
                            window_id = root_id.0,
                            handle = handle.0,
                            revision,
                            output = ?self.physical_surface_sizes.get(&root_id),
                            render = ?self.render_surface_sizes.get(&root_id),
                            geometry = ?self.window_geometries.get(&root_id),
                            target = ?self.window_sizes.get(&root_id),
                            scale = self.presentation_scale(&root_id),
                            ?content_rect,
                            ?render_rect,
                        );
                    }
                    self.callbacks.on_window_frame_submitted(
                        root_id.0.clone(),
                        handle.0,
                        revision,
                        content_rect,
                        render_rect,
                    );
                }
            }
        }
        for id in children.iter().chain(std::iter::once(&root_id)) {
            if let Some(model) = self.models.get_mut(id) {
                if model.is_mappable() {
                    model.mark_presented();
                }
            }
            self.maybe_apply_pending_focus(id);
        }
    }

    /// Shared render entry: tree-render the window via the host backend.
    pub(crate) fn render_tree(
        &mut self,
        window_id: &WindowId,
    ) -> Result<host_renderer::FrameStats, RenderError> {
        self.render_tree_content(window_id, true)
    }
    fn render_tree_content(
        &mut self,
        window_id: &WindowId,
        repaint_content: bool,
    ) -> Result<host_renderer::FrameStats, RenderError> {
        let root_id = self.root_window_id(window_id);
        let (root_origin, content_rect) = self.window_content_layout(&root_id);
        let scale = self.presentation_scale(&root_id);
        let (width, height) = self
            .physical_surface_sizes
            .get(&root_id)
            .copied()
            .unwrap_or_else(|| {
                let size = self.window_sizes.get(&root_id).copied().unwrap_or(Size::from((
                    self.config.window_width,
                    self.config.window_height,
                )));
                ((size.w as f64 * scale).round() as i32, (size.h as f64 * scale).round() as i32)
            });
        let content_rect = content_rect.to_physical_precise_round(scale);
        let content_corner_radius = self
            .window_corner_radii
            .get(&root_id)
            .copied()
            .unwrap_or_default();
        let edge = self
            .window_edge_fades
            .get(&root_id)
            .copied()
            .filter(|fade| fade.fraction > 0.0);
        let toplevels = &self.toplevels;
        let trees = if repaint_content {
            self.embedded_children_top_first(&root_id).chain(std::iter::once(&root_id)).filter_map(|id| {
                let surface = toplevels.get(id)?.wl_surface();
                let origin = if id == &root_id && !self.is_embedded(id) {
                    root_origin
                } else {
                    self.tree_origin_in_target(id)
                };
                Some(host_renderer::TreeSurface {
                    surface,
                    content_origin: origin.to_physical_precise_round(scale),
                })
            }).collect()
        } else {
            Vec::new() // effect-only blits consume the certified FBO, not the Guest tree
        };
        let backend = self
            .backend
            .as_mut()
            .ok_or_else(|| RenderError::NoSurface("no backend".into()))?;
        let request = host_renderer::TreeRenderRequest {
            window_id: &root_id,
            repaint_content,
            trees,
            width,
            height,
            content_rect,
            content_corner_radius,
            edge,
            scale: scale,
        };
        let result = backend.render_tree(&request);
        if !repaint_content {
            return result;
        }
        match &result {
            Ok(_) => {
                self.pending_effect_renders.remove(&root_id);
                self.pending_renders.remove(&root_id);
                self.coalesced_renders.remove(&root_id);
            }
            Err(RenderError::FrameDeferred(_)) => {
                self.pending_renders
                    .entry(root_id)
                    .or_insert_with(Instant::now);
            }
            Err(_) => {
                self.pending_renders.remove(&root_id);
            }
        }
        result
    }

    /// 1Hz-aggregated buffer_path evidence event (L0/L1/L2 + acquire mode).
    pub(crate) fn emit_buffer_path(
        &mut self,
        window_id: &WindowId,
        stats: &host_renderer::FrameStats,
    ) {
        let now = Instant::now();
        let emit = self
            .last_buffer_path_event
            .get(window_id)
            .map(|t| now.duration_since(*t) >= Duration::from_secs(1))
            .unwrap_or(true);
        if !emit {
            return;
        }
        self.last_buffer_path_event.insert(window_id.clone(), now);
        tracing::debug!(
            name: "buffer_path",
            window_id = window_id.0,
            level = format!("{:?}", stats.path),
            acquire_mode = stats.acquire_mode.unwrap_or("none"),
        );
    }

    /// Refreshes the app_id from the live surface data (clients usually call
    /// set_app_id after toplevel creation).
    pub(crate) fn refresh_app_id(&mut self, window_id: &WindowId) {
        let Some(surface) = self.toplevels.get(window_id) else {
            return;
        };
        let Some(model) = self.models.get_mut(window_id) else {
            return;
        };
        let changed = smithay::wayland::compositor::with_states(surface.wl_surface(), |states| {
            let attrs = states
                .data_map
                .get::<smithay::wayland::shell::xdg::XdgToplevelSurfaceData>()
                .and_then(|d| d.lock().ok());
            let app_id = attrs.as_ref().and_then(|a| a.app_id.as_deref()).unwrap_or_default();
            if model.app_id == app_id {
                return false;
            }
            model.set_app_id(app_id.to_owned());
            true
        });
        if changed && self.metadata_updates.changed(window_id.clone(), Instant::now()) {
            self.publish_window_metadata(window_id);
        }
    }

    pub(crate) fn publish_window_metadata(&self, window_id: &WindowId) {
        if let Some(model) = self.models.get(window_id) {
            self.callbacks.on_window_metadata_changed(
                window_id.0.clone(),
                model.app_id.clone(),
                model.title.clone(),
            );
        }
    }

    /// Validate a parent candidate for a toplevel that is not inserted yet
    /// (creation-time resolution): the candidate must exist, not be terminal,
    /// and its ancestor chain must be acyclic. A fresh window id can never
    /// appear in an existing chain, so cycle/sel-parent checks reduce to
    /// pre-existing corruption detection.
    pub(crate) fn validate_parent_for_new(&self, candidate: &WindowId) -> Result<(), ParentError> {
        let mut seen: Vec<&WindowId> = vec![candidate];
        let mut current = Some(candidate);
        while let Some(id) = current {
            let model = self.models.get(id).ok_or(ParentError::UnknownParent)?;
            if matches!(
                model.lifecycle(),
                window_model::Lifecycle::Closed | window_model::Lifecycle::Failed(_)
            ) {
                return Err(ParentError::ParentClosed);
            }
            current = model.parent_id.as_ref();
            if let Some(c) = current {
                if seen.contains(&c) {
                    return Err(ParentError::Cycle);
                }
                seen.push(c);
            }
        }
        Ok(())
    }

    /// Resolve the owning window of a non-toplevel surface (popup or
    /// subsurface): walk the popup-parent chain first, then the wl_surface
    /// parent chain, until a known toplevel is reached.
    pub(crate) fn owning_window(&self, surface: &WlSurface) -> Option<WindowId> {
        let mut current = surface.clone();
        loop {
            if let Some(w) = self.surface_to_window.get(&current.id()) {
                return Some(w.clone());
            }
            if let Some(kind) = self.popup_manager.find_popup(&current) {
                current = smithay::desktop::find_popup_root_surface(&kind).ok()?;
                continue;
            }
            // PopupManager miss: still walk the xdg role parent (not a
            // wl_subsurface parent). Without this, a tracked-but-unlisted
            // popup commit returns None and skips the owning-window redraw.
            let xdg_parent = smithay::wayland::compositor::with_states(&current, |states| {
                states
                    .data_map
                    .get::<smithay::wayland::shell::xdg::XdgPopupSurfaceData>()
                    .and_then(|d| d.lock().ok())
                    .and_then(|attrs| attrs.parent.clone())
            });
            if let Some(p) = xdg_parent {
                current = p;
                continue;
            }
            let Some(p) = smithay::wayland::compositor::get_parent(&current) else {
                return None;
            };
            current = p;
        }
    }

    /// Constrain in immediate-parent geometry coordinates using the actual root target.
    /// Smithay applies the client's declared flip/slide/resize adjustments in protocol order.
    pub(crate) fn constrain_popup(
        &self,
        popup: &smithay::wayland::shell::xdg::PopupSurface,
        positioner: smithay::wayland::shell::xdg::PositionerState,
    ) -> Rectangle<i32, Logical> {
        let Some(owner) = self.owning_window(popup.wl_surface()) else {
            return positioner.get_geometry();
        };
        let root = self.root_window_id(&owner);
        let target = self.window_content_layout(&root).1;
        let geometry_origin = self
            .window_geometries
            .get(&owner)
            .map(|g| g.loc)
            .unwrap_or_default();
        let nested_offset = smithay::desktop::get_popup_toplevel_coords(
            &smithay::desktop::PopupKind::Xdg(popup.clone()),
        );
        let parent_origin = self.tree_origin_in_target(&owner) + geometry_origin + nested_offset;
        positioner
            .get_unconstrained_geometry(Rectangle::new(target.loc - parent_origin, target.size))
    }

    /// Outside-press dismissal: if a popup grab is active and the press
    /// landed outside the topmost popup's surface tree, dismiss all popups
    /// of the grab.
    pub(crate) fn dismiss_popup_on_outside_press(&mut self, window_id: &WindowId, x: f64, y: f64) {
        let Some(grab) = self.popup_grab.as_ref() else {
            return;
        };
        let Some(topmost) = grab.current_grab() else {
            self.popup_grab = None;
            return;
        };
        let inside = self.popup_contains_point(window_id, &topmost, x, y);
        if !inside {
            if let Some(grab) = self.popup_grab.as_mut() {
                grab.ungrab(smithay::desktop::PopupUngrabStrategy::All);
            }
            self.popup_grab = None;
            info!(
                name: "popup_dismissed",
                window_id = window_id.0,
                reason = "outside_press",
            );
        }
    }

    /// Dismiss popups whose grab root is `toplevel` (parent close path).
    pub(crate) fn dismiss_window_popups(&mut self, toplevel: &WlSurface, window_id: &WindowId) {
        let Some(grab) = self.popup_grab.as_mut() else {
            return;
        };
        let Some(topmost) = grab.current_grab() else {
            self.popup_grab = None;
            return;
        };
        let belongs = if topmost == *toplevel {
            false // grab ended: nothing to dismiss
        } else {
            smithay::desktop::PopupManager::popups_for_surface(toplevel)
                .any(|(popup, _)| popup.wl_surface() == &topmost)
        };
        if belongs {
            grab.ungrab(smithay::desktop::PopupUngrabStrategy::All);
            self.popup_grab = None;
            info!(
                name: "popup_dismissed",
                window_id = window_id.0,
                reason = "parent_close",
            );
        }
    }

    pub(crate) fn handle_surface_ready(
        &mut self,
        window_id: WindowId,
        surface: Global<JObject<'static>>,
        handle: host_renderer::SurfaceHandle,
        width: i32,
        height: i32,
        content_corner_radius: i32,
        presentation_revision: u32,
        render_width: i32,
        render_height: i32,
    ) {
        if self.host_presentation_revisions.get(&window_id) != Some(&presentation_revision) {
            return;
        }
        let width = width.max(1);
        let height = height.max(1);
        let Some(backend) = self.backend.as_mut() else {
            return;
        };
        let attached = self.vm.attach_current_thread(|env| -> jni::errors::Result<_> {
            Ok(backend.attach(env, &window_id, &surface, handle, width, height))
        });
        let result = match attached {
            Ok(result) => result,
            Err(e) => {
                warn!(name: "jni_attach_failed", detail = format!("{e}"));
                return;
            }
        };
        if let Err(e) = result {
            warn!(
                name: "surface_attach_failed",
                window_id = window_id.0,
                detail = format!("{e}"),
            );
            return;
        }
        self.window_corner_radii.insert(
            window_id.clone(),
            content_corner_radius.clamp(0, width.min(height) / 2),
        );
        let previous_output = self.physical_surface_sizes
            .insert(window_id.clone(), (width, height));
        let scale = self.ui_scale(&window_id);
        let render_size = self.render_budget(&window_id, render_width, render_height);
        let previous_render = self.render_surface_sizes.insert(window_id.clone(), render_size);
        let output_only = previous_render == Some(render_size) && previous_output != Some((width, height));
        let actual_size = Size::from((scale.logical(render_size.0), scale.logical(render_size.1)));
        let has_buffer = self.models.get(&window_id).is_some_and(|m| m.has_buffer());
        // Loading Surface creation must not configure a provisional size into
        // the client before it has chosen its own natural geometry.
        let size_changed = has_buffer && !output_only
            && self.window_sizes.insert(window_id.clone(), actual_size) != Some(actual_size);
        self.active_surface_handles
            .insert(window_id.clone(), handle);
        self.failed_presentation_revisions.remove(&window_id);
        if self.is_embedded(&window_id) {
            self.reconcile_presentation(&window_id);
            return;
        }
        let map_event = self
            .models
            .get_mut(&window_id)
            .and_then(|m| m.on_surface_ready());
        if size_changed {
            // A padded target changes the host layout only. A static fixed-size client
            // may never commit again after a redundant configure of its current size.
            let already_fixed = self.toplevels.get(&window_id).is_some_and(|toplevel| {
                let (min, max) = size_limits(toplevel);
                fixed_size(min, max).is_some_and(|size| {
                    self.window_geometries
                        .get(&window_id)
                        .is_some_and(|g| g.size == size)
                })
            });
            if !already_fixed {
                self.send_resize_configure(&window_id, false);
                let _ = self.dh.flush_clients();
            }
        }
        match map_event {
            Some(WindowEvent::Mapped) => {
                self.refresh_app_id(&window_id);
                info!(
                    name: "toplevel_mapped",
                    window_id = window_id.0,
                    width,
                    height,
                );
                self.render_current(&window_id);
            }
            Some(WindowEvent::Remapped) => {
                info!(name: "toplevel_remapped", window_id = window_id.0);
                self.render_current(&window_id);
            }
            _ => {}
        }
    }

    pub(crate) fn handle_window_resize(
        &mut self,
        window_id: WindowId,
        width: i32,
        height: i32,
        render_width: i32,
        render_height: i32,
    ) {
        if !self.toplevels.contains_key(&window_id) || self.is_embedded(&window_id) {
            return;
        }
        // The render target always follows the real PICO Surface. The xdg
        // configure is constrained separately in send_resize_configure: a
        // fixed client below PICO's planar floor must keep its declared size
        // while the extra host pixels remain transparent.
        let target_size = (width.max(1), height.max(1));
        let target_changed = self
            .physical_surface_sizes
            .insert(window_id.clone(), target_size)
            != Some(target_size);
        // A desired logical size may already equal the new Surface size even
        // while EGL still holds the provisional loading target. Resize the
        // real target independently of configure feedback suppression.
        if target_changed {
            if let Some(backend) = self.backend.as_mut() {
                if let Err(error) = backend.resize(&window_id, target_size.0, target_size.1) {
                    warn!(name: "surface_resize_failed", window_id = window_id.0,
                        detail = format!("{error}"));
                    return;
                }
            }
        }
        let render_size = self.render_budget(&window_id, render_width, render_height);
        let render_changed = self.render_surface_sizes.insert(window_id.clone(), render_size)
            != Some(render_size);
        if !self
            .models
            .get(&window_id)
            .is_some_and(|model| model.has_buffer())
        {
            return;
        }
        // A display-only transaction must never turn an outstanding client geometry request
        // into a new configure. The Guest target is unchanged even if EGL was reallocated.
        if target_changed && !render_changed {
            self.render_current(&window_id);
            return;
        }
        let scale = self.ui_scale(&window_id);
        let size = Size::from((scale.logical(render_size.0), scale.logical(render_size.1)));
        if self.window_sizes.get(&window_id) == Some(&size) {
            if target_changed || render_changed {
                self.render_current(&window_id);
            }
            return;
        }
        self.window_sizes.insert(window_id.clone(), size);
        let embedded_ids = self.embedded_order.clone();
        for child_id in embedded_ids {
            if self.root_window_id(&child_id) != window_id {
                continue;
            }
            if self.embedded_recenter_pending.remove(&child_id) {
                self.embedded_positions.remove(&child_id);
                self.ensure_embedded_position(&child_id);
                continue;
            }
            let Some(child_size) = self
                .window_geometries
                .get(&child_id)
                .map(|geometry| geometry.size)
            else {
                continue;
            };
            let Some(location) = self.embedded_positions.get(&child_id).copied() else {
                continue;
            };
            let location = self.clamp_embedded_location(&window_id, child_size, location);
            self.embedded_positions.insert(child_id, location);
        }
        let now = Instant::now();
        self.resize_settle_deadlines.insert(
            window_id.clone(),
            now + Duration::from_millis(RESIZE_SETTLE_MS),
        );
        let should_configure = self
            .last_resize_configure
            .get(&window_id)
            .map(|last| {
                now.duration_since(*last) >= Duration::from_millis(RESIZE_CONFIGURE_INTERVAL_MS)
            })
            .unwrap_or(true);
        if should_configure {
            self.send_resize_configure(&window_id, true);
            self.last_resize_configure.insert(window_id.clone(), now);
        }
        // Render the previous committed buffer 1:1 in the new target until
        // the client acks and commits its reflowed replacement.
        self.render_current(&window_id);
        let _ = self.dh.flush_clients();
    }

    pub(crate) fn send_resize_configure(&mut self, window_id: &WindowId, resizing: bool) {
        let Some(toplevel) = self.toplevels.get(window_id).cloned() else {
            return;
        };
        let Some(size) = self.window_sizes.get(window_id).copied() else {
            return;
        };
        let (min_size, max_size) = size_limits(&toplevel);
        let configure_size = constrain_configure_size(size, min_size, max_size);
        toplevel.with_pending_state(|state| {
            state.size = Some(configure_size);
            if resizing {
                state.states.set(
                    smithay::reexports::wayland_protocols::xdg::shell::server::xdg_toplevel::State::Resizing,
                );
            } else {
                state.states.unset(
                    smithay::reexports::wayland_protocols::xdg::shell::server::xdg_toplevel::State::Resizing,
                );
            }
        });
        let serial = toplevel.send_configure();
        self.resize_feedback
            .entry(window_id.clone())
            .or_default()
            .configured(u32::from(serial));
        info!(
            name: "window_resize_configure",
            window_id = window_id.0,
            width = configure_size.w,
            height = configure_size.h,
            target_width = size.w,
            target_height = size.h,
            resizing,
            serial = u32::from(serial),
        );
    }

    fn settle_resizes(&mut self) {
        let now = Instant::now();
        let settled: Vec<WindowId> = self
            .resize_settle_deadlines
            .iter()
            .filter(|(_, deadline)| now >= **deadline)
            .map(|(id, _)| id.clone())
            .collect();
        for window_id in settled {
            self.resize_settle_deadlines.remove(&window_id);
            self.last_resize_configure.remove(&window_id);
            self.send_resize_configure(&window_id, false);
        }
    }

    fn clear_presentation(&mut self, window_id: &WindowId) {
        self.window_sizes.remove(window_id);
        self.physical_surface_sizes.remove(window_id);
        self.render_surface_sizes.remove(window_id);
        self.window_corner_radii.remove(window_id);
        self.window_edge_fades.remove(window_id);
        self.window_geometries.remove(window_id);
        self.embedded_positions.remove(window_id);
        self.embedded_recenter_pending.remove(window_id);
        self.embedded_order.retain(|id| id != window_id);
        if self
            .embedded_move
            .as_ref()
            .is_some_and(|active| &active.window_id == window_id)
        {
            self.embedded_move = None;
        }
        self.last_resize_configure.remove(window_id);
        self.resize_settle_deadlines.remove(window_id);
        self.resize_feedback.remove(window_id);
        self.hidden_buffers.remove(window_id);
        self.pending_renders.remove(window_id);
        self.coalesced_renders.remove(window_id);
        self.pending_effect_renders.remove(window_id);
        self.last_callback_tick.remove(window_id);
        self.last_buffer_path_event.remove(window_id);
        self.last_reported_visibility.remove(window_id);
        self.pinned_visibility.remove(window_id);
    }

    /// Withdraw display ownership, keeping the Wayland role, launch and client.
    pub(crate) fn unmap_toplevel(&mut self, id: &WindowId) {
        let root = self.root_window_id(id);
        let parent = self.models[id].parent_id.clone();
        let children = self.models[id].children(&self.models);
        self.cancel_drag_for_window(id);
        if let Some(top) = self.toplevels.get(id).cloned() {
            self.dismiss_window_popups(top.wl_surface(), id);
        }
        if self.focused.as_ref() == Some(id) {
            self.handle_focus(root.clone(), false);
        }
        if self.pending_focus.as_ref() == Some(id) {
            self.pending_focus = None;
        }
        if let Some(handle) = self.active_surface_handles.get(id).copied() {
            self.handle_surface_gone(id.clone(), handle);
        }
        self.submitted_surface_handles.remove(id);
        self.presentation_attempts.remove(id);
        self.failed_presentation_revisions.remove(id);
        self.clear_presentation(id);
        self.embedded_root_restore_sizes.remove(id);
        self.embedded_root_requested_sizes.remove(id);
        let model = self.models.get_mut(id).unwrap();
        model.unmap();
        let revision = model.presentation_revision;
        if self.host_presentation_revisions.remove(id).is_some() {
            self.callbacks.on_window_unmapped(id.0.clone(), revision);
        }
        // xdg-shell promotes surviving children to the former grandparent.
        for child in children {
            let model = self.models.get_mut(&child).unwrap();
            model.set_parent(parent.clone());
            self.callbacks.on_window_parent_changed(
                child.0.clone(),
                parent.as_ref().map(|p| p.0.clone()),
            );
            self.reconcile_presentation(&child);
        }
        if root != *id && self.models.contains_key(&root) {
            self.refresh_embedded_root_capacity(&root, None);
            self.render_current(&root);
            let focus = self.preferred_focus_window(&root);
            self.ensure_keyboard_focus(&focus);
        }
        info!(name: "toplevel_unmapped", window_id = id.0, revision);
    }

    /// Shared terminal cleanup for a closed window (single entry point from
    /// surface-gone, host close completion and window destruction paths).
    /// Buffer ownership moves to the close ticket/drain: the last frame's
    /// fence and the current buffer are released together, exactly once.
    pub(crate) fn finish_closed(&mut self, window_id: &WindowId, by: CloseInitiator) {
        self.cancel_drag_for_window(window_id);
        let was_embedded = self.is_embedded(window_id);
        let root_id = self.root_window_id(window_id);
        info!(
            name: "toplevel_closed",
            window_id = window_id.0,
            by = format!("{by:?}"),
        );
        // dismiss popups owned by the closing window before teardown
        if let Some(toplevel) = self.toplevels.get(window_id).cloned() {
            self.dismiss_window_popups(toplevel.wl_surface(), window_id);
        }
        self.models.remove(window_id);
        self.host_presentation_revisions.remove(window_id);
        let active_handle = self.active_surface_handles.remove(window_id);
        self.submitted_surface_handles.remove(window_id);
        self.presentation_attempts.remove(window_id);
        self.failed_presentation_revisions.remove(window_id);
        let retired_target_pending = self.retired_target_drains.remove(window_id);
        self.metadata_updates.forget(window_id);
        self.toplevels.remove(window_id);
        self.window_to_client.remove(window_id);
        self.window_ui_scales.remove(window_id);
        self.pending_callbacks.remove(window_id);
        self.clear_presentation(window_id);
        if let Some(ticket) = self.close_tickets.get_mut(window_id) {
            ticket.surface_gone = true;
        }
        let drained_buffers = match (
            was_embedded && !retired_target_pending && active_handle.is_none(),
            self.backend.as_mut(),
        ) {
            (true, _) => Some(Vec::new()),
            (false, Some(backend)) => {
                // The logical window is gone. Its Android SurfaceGone can arrive later (or
                // not at all); release this generation now, retaining its GPU fence below.
                if let Some(handle) = active_handle {
                    backend.detach(window_id, handle);
                } else {
                    backend.begin_window_close(window_id);
                }
                match backend.poll_window_drain(window_id) {
                    DrainState::Drained { buffers } => Some(buffers),
                    DrainState::Pending => None,
                }
            }
            (false, None) => None,
        };
        if let Some(buffers) = drained_buffers {
            release_window_buffers(buffers);
            if let Some(ticket) = self.close_tickets.get_mut(window_id) {
                ticket.renderer_drained = true;
            }
        } else if let Some(ticket) = self.close_tickets.get_mut(window_id) {
            ticket.renderer_drained = false;
        } else if self.backend.is_some() {
            self.retired_target_drains.insert(window_id.clone());
        }
        if self.focused.as_ref() == Some(window_id) {
            self.focused = None;
        }
        if self.pending_focus.as_ref() == Some(window_id) {
            self.pending_focus = None;
        }
        if was_embedded && self.models.contains_key(&root_id) {
            self.refresh_embedded_root_capacity(&root_id, None);
            self.render_current(&root_id);
            let focus_window = self.preferred_focus_window(&root_id);
            self.ensure_keyboard_focus(&focus_window);
        } else if !was_embedded {
            self.embedded_root_restore_sizes.remove(window_id);
            self.embedded_root_requested_sizes.remove(window_id);
        }
    }

    pub(crate) fn handle_surface_gone(
        &mut self,
        window_id: WindowId,
        handle: host_renderer::SurfaceHandle,
    ) {
        if self.active_surface_handles.get(&window_id) != Some(&handle) {
            return;
        }
        self.active_surface_handles.remove(&window_id);
        if let Some(backend) = self.backend.as_mut() {
            backend.detach(&window_id, handle);
        }
        if self.is_embedded(&window_id) {
            self.retired_target_drains.insert(window_id);
            return;
        }
        let Some(model) = self.models.get_mut(&window_id) else {
            // A late SurfaceGone may outlive the ticket, but not the submitted GPU work.
            if let Some(ticket) = self.close_tickets.get_mut(&window_id) {
                ticket.surface_gone = true;
            } else if self.backend.is_some() {
                self.retired_target_drains.insert(window_id);
            }
            return;
        };
        if let Some(WindowEvent::Closed { by }) = model.on_surface_gone() {
            self.finish_closed(&window_id, by);
        } else if self.backend.is_some() {
            self.retired_target_drains.insert(window_id);
        }
    }

    /// Launch registry association resolved by the host.
    pub(crate) fn handle_set_launch_id(&mut self, window_id: WindowId, launch_id: String) {
        if let Some(model) = self.models.get_mut(&window_id) {
            model.set_launch_id(launch_id.clone());
            info!(
                name: "launch_associated",
                window_id = window_id.0,
                launch_id = launch_id,
            );
        }
    }

    /// User intent only: the client may open a save dialog or refuse the close.
    /// Do not open an escalation ticket or change model/Surface/input state.
    pub(crate) fn request_application_close(&mut self, window_id: WindowId) {
        if self.close_tickets.contains_key(&window_id) || !self.models.contains_key(&window_id) {
            return;
        }
        if let Some(toplevel) = self.toplevels.get(&window_id) {
            self.hidden_buffers.remove(&window_id);
            toplevel.send_close();
            let _ = self.dh.flush_clients();
            info!(name: "normal_close_requested", window_id = window_id.0);
        }
    }

    /// Explicit instance stop. Never emit xdg close; save interaction is impossible here.
    pub(crate) fn force_stop_application(&mut self, window_id: WindowId) {
        let Some(client_id) = self.window_to_client.get(&window_id).cloned() else {
            return;
        };
        let process = self
            .toplevels
            .get(&window_id)
            .and_then(|t| t.wl_surface().client())
            .and_then(|c| c.get_data::<ClientState>().and_then(|d| d.process.clone()));
        let launch_id = self
            .models
            .get(&window_id)
            .and_then(|m| m.launch_id.clone());
        if let Some(process) = process {
            if !self
                .force_stops
                .iter()
                .any(|p| Arc::ptr_eq(&p.process, &process))
            {
                let result = process.signal(libc::SIGTERM);
                info!(name: "force_process_signal", window_id = window_id.0, signal = "TERM", ok = result.is_ok());
                self.force_stops.push(PendingForceStop {
                    process,
                    window_id: window_id.clone(),
                    requested_at: Instant::now(),
                    kill_sent: false,
                });
            }
        } else if let Some(launch_id) = launch_id.clone() {
            // Only the supervisor's registered identity is an acceptable fallback.
            self.callbacks.on_close_escalated(
                window_id.0.clone(),
                Some(launch_id),
                "term_sent".to_string(),
            );
        } else {
            warn!(name: "force_process_identity_unavailable", window_id = window_id.0);
        }
        info!(name: "close_escalated", window_id = window_id.0, launch_id, stage = "client_disconnect", force = true);
        self.dh
            .backend_handle()
            .kill_client(client_id, DisconnectReason::ConnectionClosed);
    }

    fn sweep_force_stops(&mut self) {
        self.force_stops.retain_mut(|pending| {
            if pending.process.exited() {
                info!(name: "force_process_exited", window_id = pending.window_id.0,
                    elapsed_ms = pending.requested_at.elapsed().as_millis());
                return false;
            }
            if !pending.kill_sent && pending.requested_at.elapsed() >= Duration::from_millis(2000) {
                let result = pending.process.signal(libc::SIGKILL);
                pending.kill_sent = true;
                info!(name: "force_process_signal", window_id = pending.window_id.0, signal = "KILL", ok = result.is_ok());
            }
            true
        });
    }

    /// Terminal container acknowledgement. Unexpected loss is recovered by Host;
    /// unrecoverable/explicit teardown forces the instance without a save request.
    /// Guest acknowledgements only finish the existing drain ticket.
    pub(crate) fn handle_close_window(&mut self, window_id: WindowId) {
        if self.close_tickets.contains_key(&window_id) {
            let event = self
                .models
                .get_mut(&window_id)
                .filter(|m| !m.surface_ready())
                .and_then(|m| m.on_container_close_completed());
            if let Some(WindowEvent::Closed { by }) = event {
                self.finish_closed(&window_id, by);
            }
            return;
        }
        if is_late_terminal_host_close(
            self.models.contains_key(&window_id),
            self.close_tickets.contains_key(&window_id),
        ) {
            // Guest close calls back into Kotlin to close the PICO container.
            // That container callback is asynchronous and may outlive both
            // the model and its guest drain ticket.  The window is already
            // terminal; never turn this acknowledgement into a new client-
            // wide disconnect ticket.
            self.window_to_client.remove(&window_id);
            tracing::debug!(
                name: "close_request_ignored",
                window_id = window_id.0,
                reason = "terminal_window",
            );
            return;
        }
        self.force_stop_application(window_id.clone());
        let client_id = self.window_to_client.get(&window_id).cloned();
        let launch_id = self
            .models
            .get(&window_id)
            .and_then(|m| m.launch_id.clone());
        let now = Instant::now();
        let grace_ms = 0;
        let mut complete_now = false;
        if let Some(model) = self.models.get_mut(&window_id) {
            let _ = model.close(CloseInitiator::Host);
            complete_now = !model.surface_ready();
        }
        let Some(client_id) = client_id else {
            // client already gone: nothing to escalate; the container
            // teardown path completes the model as before
            if complete_now {
                if let Some(model) = self.models.get_mut(&window_id) {
                    if let Some(WindowEvent::Closed { by }) = model.on_container_close_completed() {
                        self.finish_closed(&window_id, by);
                    }
                }
            }
            return;
        };
        let mut ticket = CloseTicket::new(
            CloseInitiator::Host,
            client_id,
            launch_id.clone(),
            now,
            Some(grace_ms),
        );
        info!(
            name: "close_requested",
            window_id = window_id.0,
            initiator = "host",
            grace_ms = grace_ms,
            launch_id = launch_id,
        );
        if complete_now {
            // surface never attached (or already gone): the renderer holds
            // nothing for this window
            ticket.surface_gone = true;
            ticket.renderer_drained = true;
            if let Some(model) = self.models.get_mut(&window_id) {
                if let Some(WindowEvent::Closed { by }) = model.on_container_close_completed() {
                    self.finish_closed(&window_id, by);
                }
            }
        }
        let cascade_id = window_id.clone();
        self.close_tickets.insert(window_id, ticket);
        // dialog/parent semantics: children close with their parent
        self.cascade_close_children(&cascade_id);
    }

    /// Close-ticket sweep: polls renderer drains (non-blocking), advances
    /// the escalation ladder, applies disconnect/TERM actions and forgets
    /// completed tickets. Runs on the pacing timer.
    fn sweep_close_tickets(&mut self) {
        self.sweep_force_stops();
        let now = Instant::now();
        let process_grace = Duration::from_millis(self.config.close_process_grace_ms);
        let drain_timeout = Duration::from_millis(self.config.renderer_drain_timeout_ms);

        let mut actions: Vec<(WindowId, TicketAction)> = Vec::new();
        let mut complete: Vec<WindowId> = Vec::new();
        for (id, ticket) in &mut self.close_tickets {
            let drained = match self.backend.as_mut() {
                Some(b) => match b.poll_window_drain(id) {
                    DrainState::Pending => false,
                    DrainState::Drained { buffers } => {
                        release_window_buffers(buffers);
                        true
                    }
                },
                None => true,
            };

            if !ticket.client_converged {
                // Err(InvalidId) = the client is gone (wayland-backend
                // invalidates the id on disconnect)
                let alive = self
                    .dh
                    .backend_handle()
                    .get_client_data(ticket.client_id.clone())
                    .is_ok();
                if !alive {
                    ticket.client_converged = true;
                }
            }
            if drained {
                ticket.renderer_drained = true;
            } else if !ticket.renderer_drained
                && now.duration_since(ticket.requested_at) >= drain_timeout
            {
                warn!(
                    name: "renderer_drain_timeout",
                    window_id = id.0,
                    launch_id = ticket.launch_id,
                );
                // Explicit drain timeout: retire this fence, never a newer active target's fence.
                if let Some(backend) = self.backend.as_mut() {
                    backend.forget_window(id);
                }
                ticket.renderer_drained = true;
                match ticket.escalation_stage() {
                    EscalationStage::None => {
                        ticket.timer.stage = EscalationStage::ClientDisconnected;
                        ticket.timer.process_deadline = Some(now + process_grace);
                        actions.push((id.clone(), TicketAction::KillClient));
                    }
                    EscalationStage::ClientDisconnected => {
                        ticket.timer.stage = EscalationStage::TermSent;
                        ticket.timer.process_deadline = Some(now + process_grace);
                        actions.push((id.clone(), TicketAction::TermLaunch));
                    }
                    EscalationStage::TermSent => {
                        ticket.timer.stage = EscalationStage::KillSent;
                        complete.push(id.clone());
                    }
                    EscalationStage::KillSent => {}
                }
            }
            if !ticket.client_converged {
                match ticket.tick(now, self.config.close_process_grace_ms) {
                    TicketAction::KillClient => {
                        actions.push((id.clone(), TicketAction::KillClient));
                    }
                    TicketAction::TermLaunch => {
                        actions.push((id.clone(), TicketAction::TermLaunch));
                    }
                    TicketAction::None => {}
                }
            }
            if ticket.escalation_stage() == EscalationStage::KillSent || ticket.is_complete() {
                complete.push(id.clone());
            }
        }

        for (id, action) in actions {
            let Some(ticket) = self.close_tickets.get(&id) else {
                continue;
            };
            match action {
                TicketAction::KillClient => {
                    info!(
                        name: "close_escalated",
                        window_id = id.0,
                        launch_id = ticket.launch_id,
                        stage = "client_disconnect",
                    );
                    self.dh
                        .backend_handle()
                        .kill_client(ticket.client_id.clone(), DisconnectReason::ConnectionClosed);
                }
                TicketAction::TermLaunch => {
                    info!(
                        name: "close_escalated",
                        window_id = id.0,
                        launch_id = ticket.launch_id,
                        stage = "term_sent",
                    );
                    self.callbacks.on_close_escalated(
                        id.0.clone(),
                        ticket.launch_id.clone(),
                        "term_sent".to_string(),
                    );
                }
                TicketAction::None => {}
            }
        }

        for id in complete {
            let Some(ticket) = self.close_tickets.remove(&id) else {
                continue;
            };
            if !ticket.renderer_drained {
                if let Some(backend) = self.backend.as_mut() {
                    backend.forget_window(&id);
                }
            }
            info!(
                name: "close_ticket_closed",
                window_id = id.0,
                initiator = format!("{:?}", ticket.initiator),
                elapsed_ms = now.duration_since(ticket.requested_at).as_millis(),
            );
        }
    }

    pub(crate) fn handle_readback(&mut self, window_id: WindowId) {
        // arm the one-shot pre-swap readback and re-present the current
        // buffer: the NEXT render performs the hash inside the draw (the
        // only point where the framebuffer is guaranteed fresh)
        if let Some(backend) = self.backend.as_mut() {
            backend.request_readback(&window_id);
        }
        self.render_current(&window_id);
    }

    pub(super) fn pace_hidden_dmabuf(&mut self, id: &WindowId, surface: &WlSurface) {
        use smithay::backend::renderer::utils::with_renderer_surface_state;
        use smithay::wayland::dmabuf::get_dmabuf;

        let Some(client) = self.window_to_client.get(id) else {
            return;
        };
        // A client may draw several toplevels on the same thread.
        if self.window_to_client.iter().any(|(other, owner)| {
            owner == client && self.callback_pace(other).is_some()
        }) {
            return;
        }
        with_renderer_surface_state(surface, |state| {
            let Some(buffer) = state.buffer().filter(|b| get_dmabuf(b).is_ok()) else {
                return;
            };
            // A new commit must not extend the deadline: the producer may
            // also drive input or audio. Only retain distinct swapchain slots.
            let queue = match self.hidden_buffers.get_mut(id) {
                Some(queue) => queue,
                None => self.hidden_buffers.entry(id.clone()).or_insert_with(|| HiddenBuffers {
                    release_at: Instant::now() + HiddenBuffers::INTERVAL,
                    buffers: VecDeque::with_capacity(HiddenBuffers::SLOTS),
                }),
            };
            if queue.buffers.len() < HiddenBuffers::SLOTS
                && !queue.buffers.iter().any(|b| b == &**buffer)
            {
                queue.buffers.push_back(buffer.clone());
            }
        });
    }

    /// Publish the standard suspension hint for every toplevel rendered in
    /// this root. Clients need this independently of frame-callback pacing.
    pub(crate) fn sync_suspension(&mut self, window_id: &WindowId) {
        use smithay::reexports::wayland_protocols::xdg::shell::server::xdg_toplevel::State;
        let root = presentation_root(&self.models, window_id);
        let suspended = self
            .models
            .get(root)
            .is_some_and(|model| model.visibility == VisibilityLevel::Hidden);
        if !suspended && !self.hidden_buffers.is_empty() {
            let clients = &self.window_to_client;
            let resumed = clients.get(root);
            self.hidden_buffers.retain(|id, _| clients.get(id) != resumed);
        }
        for (id, toplevel) in &self.toplevels {
            if self.root_window_ref(id) != root {
                continue;
            }
            toplevel.with_pending_state(|state| {
                if suspended {
                    state.states.set(State::Suspended);
                } else {
                    state.states.unset(State::Suspended);
                }
            });
            if toplevel.is_initial_configure_sent() {
                toplevel.send_pending_configure();
            }
        }
        let _ = self.dh.flush_clients();
    }

    /// Host-reported visibility tier (PICO container state): drives the
    /// frame-callback pacing and render suppression.
    pub(crate) fn handle_visibility(&mut self, window_id: WindowId, level: u8) {
        if self.is_embedded(&window_id) {
            return;
        }
        let lvl = match level {
            2 => VisibilityLevel::Focused,
            1 => VisibilityLevel::Visible,
            _ => VisibilityLevel::Hidden,
        };
        let Some(model) = self.models.get_mut(&window_id) else {
            return;
        };
        // pinned windows ignore activity-reported updates
        if self.pinned_visibility.contains_key(&window_id) {
            self.last_reported_visibility.insert(window_id.clone(), lvl);
            return;
        }
        self.last_reported_visibility.insert(window_id.clone(), lvl);
        let was_hidden = model.visibility == VisibilityLevel::Hidden;
        if !model.set_visibility(lvl) {
            return;
        }
        self.sync_suspension(&window_id);
        info!(
            name: "window_visibility",
            window_id = window_id.0,
            visibility_level = level,
        );
        if was_hidden && lvl != VisibilityLevel::Hidden {
            // reveal: re-present the current buffer; held callbacks resume
            // through the pacing timer on the next tick
            self.render_current(&window_id);
        }
    }

    /// Debug visibility pin: force a tier; subsequent activity-reported
    /// updates are ignored until unpinned.
    pub(crate) fn handle_pin_visibility(&mut self, window_id: WindowId, level: u8) {
        let lvl = match level {
            2 => VisibilityLevel::Focused,
            1 => VisibilityLevel::Visible,
            _ => VisibilityLevel::Hidden,
        };
        let Some(model) = self.models.get_mut(&window_id) else {
            return;
        };
        let was_hidden = model.visibility == VisibilityLevel::Hidden;
        if !model.set_visibility(lvl) && self.pinned_visibility.contains_key(&window_id) {
            return;
        }
        self.pinned_visibility.insert(window_id.clone(), lvl);
        self.sync_suspension(&window_id);
        info!(
            name: "window_visibility_pin",
            window_id = window_id.0,
            visibility_level = level,
        );
        if was_hidden && lvl != VisibilityLevel::Hidden {
            self.render_current(&window_id);
        }
    }

    /// Release a visibility pin; the activity's last reported tier is
    /// re-applied.
    pub(crate) fn handle_unpin_visibility(&mut self, window_id: WindowId) {
        let Some(restore) = self.pinned_visibility.remove(&window_id) else {
            return;
        };
        let last = self.last_reported_visibility.get(&window_id).copied();
        let Some(model) = self.models.get_mut(&window_id) else {
            return;
        };
        let target = last.unwrap_or(VisibilityLevel::Visible);
        let was_hidden = model.visibility == VisibilityLevel::Hidden;
        let _ = model.set_visibility(target);
        self.sync_suspension(&window_id);
        let _ = restore;
        info!(
            name: "window_visibility_pin",
            window_id = window_id.0,
            visibility_level = 99,
            unpinned = true,
        );
        if was_hidden && target != VisibilityLevel::Hidden {
            self.render_current(&window_id);
        }
    }
    /// Diagnostics: one INFO event per window with the full model state.
    pub(crate) fn dump_topology(&mut self) {
        let mut list: Vec<&ToplevelModel> = self.models.values().collect();
        list.sort_by(|a, b| a.window_id.0.cmp(&b.window_id.0));
        for m in list {
            info!(
                name: "topology_dump",
                window_id = m.window_id.0,
                app_id = %m.app_id,
                title_len = m.title.chars().count(),
                parent_id = m.parent_id.clone().map(|p| p.0).unwrap_or_default(),
                launch_id = m.launch_id.clone().unwrap_or_default(),
                role = format!("{:?}", m.role),
                presentation = format!("{:?}", m.presentation),
                presentation_parent_id = m.presentation_parent_id.clone().map(|p| p.0).unwrap_or_default(),
                presentation_revision = m.presentation_revision,
                visibility = format!("{:?}", m.visibility),
                presented = m.presented(),
                has_buffer = m.has_buffer(),
                configure_acked = m.configure_acked(),
                surface_ready = m.surface_ready(),
                lifecycle = format!("{:?}", m.lifecycle()),
                session_id = m.session_id.clone().unwrap_or_default(),
            );
        }
    }

    /// Close every live child of a closing window (xdg close + ticket each;
    /// tickets converge independently).
    pub(crate) fn cascade_close_children(&mut self, window_id: &WindowId) {
        let children: Vec<WindowId> = self
            .models
            .get(window_id)
            .map(|m| m.children(&self.models))
            .unwrap_or_default();
        for child in children {
            if self.is_embedded(&child) {
                if let Some(toplevel) = self.toplevels.get(&child) {
                    toplevel.send_close();
                    info!(
                        name: "embedded_xdg_close_sent",
                        window_id = child.0,
                        parent_id = window_id.0,
                    );
                }
                self.cascade_close_children(&child);
            } else {
                self.request_application_close(child);
            }
        }
        let _ = self.dh.flush_clients();
    }

    /// Pacing interval for a window's pending frame callbacks:
    /// None = hold (hidden window).
    pub(crate) fn callback_pace(&self, window_id: &WindowId) -> Option<Duration> {
        match frame_visibility(&self.models, &self.pinned_visibility, window_id) {
            Some(VisibilityLevel::Focused) => Some(Duration::from_millis(FRAME_PACING_MS)),
            Some(VisibilityLevel::Visible) => {
                Some(Duration::from_millis(self.config.visible_pace_ms))
            }
            _ => None,
        }
    }
    /// Pure effects follow incoming Stage frames, without advancing Guest frame callback pacing.
    pub(crate) fn present_pending_effects(&mut self) {
        self.effect_flush_scheduled = false;
        // One cached output per latest window state after the current control dispatch batch.
        let effects: Vec<_> = self.pending_effect_renders.drain().collect();
        for window in effects {
            if self.callback_pace(&window).is_some() {
                // No mark_group_presented: cached pixels never certify a new configure/Surface revision.
                if let Err(error) = self.render_tree_content(&window, false) {
                    tracing::debug!(name="effect_present_deferred",window_id=window.0,detail=%error);
                }
            }
        }
    }

    /// Pacing timer: close-ticket sweep + frame callback permissions.
    pub(crate) fn drive_timer(&mut self, tick: Instant) {
        self.drive_drag();
        self.current_callback_tick = Some(tick);
        self.expire_acquires(tick);
        self.hidden_buffers.retain(|_, queue| queue.retain_pending(tick));
        for window in self.metadata_updates.due(tick) {
            self.publish_window_metadata(&window);
        }
        // close tickets first: escalation deadlines are wall-clock facts and
        // must advance even when no client data is inbound
        self.sweep_close_tickets();
        self.settle_resizes();
        self.reconcile_presentations();
        // Hidden targets retain the newest state until visible; detached
        // targets are re-presented by SurfaceReady. Never spin on NoSurface.
        self.coalesced_renders.retain(|id| self.models.contains_key(id));
        let coalesced: Vec<_> = self.coalesced_renders.iter()
            .filter(|id| self.models[*id].surface_ready() && self.callback_pace(id).is_some())
            .cloned()
            .collect();
        for window in &coalesced {
            self.coalesced_renders.remove(window);
            self.render_current(window);
        }
        let deferred: Vec<_> = self
            .pending_renders
            .iter()
            .map(|(window, since)| (window.clone(), *since))
            .collect();
        for (window, since) in deferred {
            if !self.toplevels.contains_key(&window)
                || tick.saturating_duration_since(since) >= Duration::from_secs(1)
            {
                self.pending_renders.remove(&window);
                warn!(name: "render_retry_exhausted", window_id = window.0);
            } else if !coalesced.contains(&window) && self.callback_pace(&window).is_some() {
                // A coalesced draw can itself defer. Preserve its original
                // deadline but never spend another fence wait on it this tick.
                self.render_current(&window);
            }
        }
        // Smithay requires periodic popup cleanup. It moves client-destroyed
        // popup resources out of the active grab stack so the installed
        // keyboard/pointer grabs can converge on the next input event.
        self.popup_manager.cleanup();
        self.output.cleanup();
        if self
            .popup_grab
            .as_ref()
            .is_some_and(|grab| grab.has_ended())
        {
            self.popup_grab = None;
            info!(name: "popup_grab_ended", reason = "timer_cleanup");
        }
        self.poll_ime();
        // flush server-initiated events even when no client data is inbound
        let _ = self.dh.flush_clients();
        let pending_windows: Vec<_> = self.pending_callbacks.keys().cloned().collect();
        let mut sent = false;
        for window in pending_windows {
            sent |= self.send_due_frame_callbacks(&window, tick);
        }
        // Send newly completed callbacks now, not on the next maintenance tick.
        if sent {
            let _ = self.dh.flush_clients();
        }
    }

    fn poll_ime(&mut self) {
        use smithay::wayland::text_input::TextInputSeat;
        let handle = self.seat.text_input().clone();
        let (enabled, purpose, hint) = handle.ime_state();
        let generation = self.ime_generation;
        let focused = handle
            .focus()
            .and_then(|surface| self.owning_window(&surface))
            .map(|id| self.root_window_id(&id));
        let changed = enabled != self.last_ime_enabled
            || focused != self.last_ime_window
            || generation != self.last_ime_generation;
        if changed && self.last_ime_enabled {
            if let Some(previous) = self.last_ime_window.as_ref() {
                info!(name: "ime_disable", window_id = previous.0.as_str());
                self.callbacks.on_ime_disable(previous.0.clone());
            }
        }
        if changed {
            self.last_ime_cursor = None;
        }
        let config_changed = (purpose, hint) != self.last_ime_config;
        self.last_ime_enabled = enabled;
        self.last_ime_window = focused.clone();
        self.last_ime_config = (purpose, hint);
        self.last_ime_generation = generation;
        if enabled {
            let Some(window_id) = focused else {
                info!(name: "ime_fallback", fallback = "no_focused_window");
                return;
            };
            if changed || config_changed {
                info!(
                    name: "ime_enable",
                    window_id = window_id.0.as_str(),
                    purpose,
                    hint,
                );
                self.callbacks
                    .on_ime_enable(window_id.0.clone(), purpose, hint);
            }
            if let Some(rect) = handle.ime_cursor_rectangle() {
                if let Some(surface) = handle.focus() {
                    if let Some(origin) = self.ime_surface_origin(&surface) {
                        let size =
                            self.window_sizes
                                .get(&window_id)
                                .copied()
                                .unwrap_or(Size::from((
                                    self.config.window_width,
                                    self.config.window_height,
                                )));
                        let scale = self.presentation_scale(&window_id);
                        let pixels = |value: i32| (value as f64 * scale).round() as i32;
                        let physical = self
                            .physical_surface_sizes
                            .get(&window_id)
                            .copied()
                            .unwrap_or((pixels(size.w), pixels(size.h)));
                        let bounds = [
                            pixels(rect.loc.x.saturating_add(origin.x)),
                            pixels(rect.loc.y.saturating_add(origin.y)),
                            pixels(rect.size.w.max(0)),
                            pixels(rect.size.h.max(0)),
                            physical.0,
                            physical.1,
                        ];
                        if self.last_ime_cursor != Some(bounds) {
                            self.last_ime_cursor = Some(bounds);
                            self.callbacks.on_ime_cursor(window_id.0, bounds);
                        }
                    }
                }
            }
        }
    }

    /// Match the renderer's root/embedded/popup/subsurface origins. An
    /// unknown role has no anchor rather than an invented top-left position.
    fn ime_surface_origin(&self, surface: &WlSurface) -> Option<Point<i32, Logical>> {
        let mut current = surface.clone();
        let mut offset = Point::<i32, Logical>::default();
        while let Some(parent) = smithay::wayland::compositor::get_parent(&current) {
            offset += smithay::wayland::compositor::with_states(&current, |states| {
                states
                    .cached_state
                    .get::<smithay::wayland::compositor::SubsurfaceCachedState>()
                    .current()
                    .location
            });
            current = parent;
        }
        let owner = self.owning_window(&current)?;
        let tree_origin = self.tree_origin_in_target(&owner);
        if self.focus_target(&owner).as_ref() == Some(&current) {
            return Some(tree_origin + offset);
        }
        let toplevel = self.focus_target(&owner)?;
        let geometry_loc = self
            .window_geometries
            .get(&owner)
            .map(|r| r.loc)
            .unwrap_or_default();
        for (popup, popup_offset) in smithay::desktop::PopupManager::popups_for_surface(&toplevel) {
            if popup.wl_surface() == &current {
                return Some(
                    tree_origin
                        + host_renderer::popup_surface_offset(
                            geometry_loc,
                            popup_offset,
                            popup.geometry().loc,
                        )
                        + offset,
                );
            }
        }
        None
    }

    pub(crate) fn handle_ime_preedit(&mut self, text: String, cursor_begin: i32, cursor_end: i32) {
        use smithay::wayland::text_input::TextInputSeat;
        let (enabled, _, _) = self.seat.text_input().ime_state();
        if !enabled {
            info!(name: "ime_fallback", fallback = "preedit_without_enable");
            return;
        }
        let handle = self.seat.text_input();
        let mut text = Some(text);
        handle.with_active_text_input(|input, _| {
            input.preedit_string(text.take(), cursor_begin, cursor_end);
        });
        handle.done(false);
        let _ = self.dh.flush_clients();
    }

    pub(crate) fn handle_ime_commit(&mut self, text: String) {
        use smithay::wayland::text_input::TextInputSeat;
        let (enabled, _, _) = self.seat.text_input().ime_state();
        if !enabled {
            info!(name: "ime_fallback", fallback = "key");
            return;
        }
        let len = text.len();
        info!(name: "ime_commit", bytes = len as u32);
        let handle = self.seat.text_input();
        let mut text = Some(text);
        handle.with_active_text_input(|input, _| input.commit_string(text.take()));
        handle.done(false);
        let _ = self.dh.flush_clients();
    }

    pub(crate) fn handle_ime_delete(&mut self, before: u32, after: u32) {
        use smithay::wayland::text_input::TextInputSeat;
        let (enabled, _, _) = self.seat.text_input().ime_state();
        if !enabled {
            info!(name: "ime_fallback", fallback = "delete_without_enable");
            return;
        }
        let handle = self.seat.text_input();
        handle.with_active_text_input(|input, _| input.delete_surrounding_text(before, after));
        handle.done(false);
        let _ = self.dh.flush_clients();
    }

    pub(crate) fn handle_clipboard_set(&mut self, text: String, copied_at: i64) {
        use smithay::utils::IsAlive;
        use smithay::wayland::selection::data_device::set_data_device_selection;
        if self.guest_selection.as_ref().is_some_and(|(source, time)| source.alive() && *time >= copied_at) {
            return;
        }
        self.guest_selection = None;
        info!(name: "clipboard_set", mime = "text/plain", bytes = text.len() as u32);
        let offer = crate::clipboard::ClipboardOffer::text(text, self.clipboard_transfers.clone());
        set_data_device_selection::<CoreState>(&self.dh, &self.seat, offer.mimes(), offer);
    }

    pub(crate) fn handle_clipboard_image(&mut self, png: Vec<u8>) {
        use smithay::wayland::selection::data_device::set_data_device_selection;
        let Some(offer) =
            crate::clipboard::ClipboardOffer::png(png, self.clipboard_transfers.clone())
        else {
            return;
        };
        self.guest_selection = None;
        info!(name: "clipboard_set", mime = "image/png");
        set_data_device_selection::<CoreState>(&self.dh, &self.seat, offer.mimes(), offer);
    }

}

#[cfg(test)]
mod tests {
    use super::{
        constrain_configure_size, fixed_content_origin, frame_visibility, should_focus_on_pointer_press,
        surface_pointer_location, HashMap, ToplevelModel, VisibilityLevel, WindowId,
    };
    use smithay::utils::{Logical, Point, Rectangle, Size};

    #[test]
    fn nested_dialog_tracks_presented_root_through_hide_reveal_and_reparent() {
        let root = WindowId("root".into());
        let child = WindowId("child".into());
        let dialog = WindowId("dialog".into());
        let mut models = HashMap::new();
        let mut pins = HashMap::new();
        for (id, parent) in [(&root, None), (&child, Some(&root)), (&dialog, Some(&child))] {
            let mut model = ToplevelModel::new(id.clone(), String::new(), parent.cloned(), None, 1);
            model.request_presentation();
            models.insert(id.clone(), model);
        }
        models.get_mut(&root).unwrap().set_visibility(VisibilityLevel::Hidden);
        assert_eq!(frame_visibility(&models, &pins, &dialog), Some(VisibilityLevel::Hidden));
        pins.insert(dialog.clone(), VisibilityLevel::Visible);
        assert_eq!(frame_visibility(&models, &pins, &dialog), Some(VisibilityLevel::Visible));
        pins.clear();
        models.get_mut(&root).unwrap().set_visibility(VisibilityLevel::Focused);
        assert_eq!(frame_visibility(&models, &pins, &dialog), Some(VisibilityLevel::Focused));
        models.get_mut(&child).unwrap().set_parent(None);
        assert_eq!(frame_visibility(&models, &pins, &dialog), Some(VisibilityLevel::Focused));
        models.get_mut(&child).unwrap().apply_presentation();
        assert_eq!(frame_visibility(&models, &pins, &dialog), Some(VisibilityLevel::Visible));
        models.get_mut(&dialog).unwrap().unmap();
        assert_eq!(frame_visibility(&models, &pins, &dialog), None);
    }

    #[test]
    fn ungrabbed_press_focuses_before_button_delivery() {
        assert!(should_focus_on_pointer_press(true, false, false));
    }

    #[test]
    fn release_and_protocol_grabs_do_not_steal_focus() {
        assert!(!should_focus_on_pointer_press(false, false, false));
        assert!(!should_focus_on_pointer_press(true, true, false));
        assert!(!should_focus_on_pointer_press(true, false, true));
    }

    #[test]
    fn container_pointer_is_translated_into_xdg_surface_coordinates() {
        let origin = Point::<i32, Logical>::from((-25, -25));
        assert_eq!(surface_pointer_location(0.0, 0.0, origin), (25.0, 25.0));
        assert_eq!(
            surface_pointer_location(100.0, 200.0, Point::default()),
            (100.0, 200.0)
        );
    }

    #[test]
    fn fixed_content_is_centered_inside_pico_floor_and_input_is_inverse() {
        let target = Size::<i32, Logical>::from((640, 360));
        let geometry = Rectangle::<i32, Logical>::new((10, 10).into(), (539, 152).into());
        let fixed = Size::<i32, Logical>::from((539, 152));
        let origin = fixed_content_origin(target, geometry, fixed, fixed);

        assert_eq!(origin, Point::from((40, 94)));
        assert_eq!(surface_pointer_location(50.0, 104.0, origin), (10.0, 10.0));
    }

    #[test]
    fn resizable_content_keeps_top_left_geometry_crop_during_reflow() {
        let target = Size::<i32, Logical>::from((1200, 800));
        let geometry = Rectangle::<i32, Logical>::new((26, 23).into(), (900, 600).into());
        let origin =
            fixed_content_origin(target, geometry, Size::from((122, 65)), Size::from((0, 0)));

        assert_eq!(origin, Point::from((-26, -23)));
    }

    #[test]
    fn fixed_client_keeps_geometry_inside_larger_pico_surface() {
        let target = Size::<i32, Logical>::from((640, 360));
        let fixed = Size::<i32, Logical>::from((634, 249));
        assert_eq!(constrain_configure_size(target, fixed, fixed), fixed);
        assert_eq!(
            constrain_configure_size(target, (122, 65).into(), (0, 0).into()),
            target
        );
    }
}
