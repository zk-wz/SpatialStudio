//! Standard client DnD retained across Host focus/capture transitions.
//! Data offers and FD transfer stay entirely in Smithay; Host carries only a token.
//! Contract: protocol/guest-drag-v1.md.

use std::any::Any;
use std::time::{Duration, Instant};

use runtime_ipc::WindowId;
use smithay::backend::input::{ButtonState, InputTime};
use smithay::input::dnd::{DnDGrab, DndGrabHandler, DndTarget, GrabType, Source};
use smithay::input::pointer::{ButtonEvent, Focus, MotionEvent};
use smithay::input::Seat;
use smithay::reexports::wayland_server::{
    protocol::{wl_data_source::WlDataSource, wl_shm, wl_surface::WlSurface},
    Resource,
};
use smithay::utils::{Logical, Point, Serial, Transform};
use smithay::wayland::compositor::{with_states, SurfaceAttributes};
use smithay::wayland::selection::data_device::WaylandDndGrabHandler;

use crate::{state::CoreState, InputEvent};

pub(crate) struct ClientDrag {
    pub id: String,
    pub origin_window: WindowId,
    pub origin: WlSurface,
    pub source: Option<WlDataSource>,
    pub icon: Option<WlSurface>,
    pub target_window: Option<WindowId>,
    pub host_started: bool,
    pub created: Instant,
    pub icon_dirty: bool,
    pub icon_last_sent: Option<Instant>,
}

impl WaylandDndGrabHandler for CoreState {
    fn dnd_requested<S: Source>(
        &mut self,
        source: S,
        icon: Option<WlSurface>,
        seat: Seat<Self>,
        serial: Serial,
        kind: GrabType,
    ) {
        // The host leases a pointer button; this seat does not advertise touch.
        if kind != GrabType::Pointer || self.client_drag.is_some() {
            source.cancel();
            return;
        }
        let pointer = self.pointer.clone();
        let Some(start) = pointer.grab_start_data() else {
            source.cancel();
            return;
        };
        let Some((origin, _)) = start.focus.as_ref() else {
            source.cancel();
            return;
        };
        let Some(window) = self.owning_window(origin) else {
            source.cancel();
            return;
        };
        // Wayland supplies a WlDataSource or the origin WlSurface for a local
        // drag. Preserve the generic source in Smithay (including local-only
        // targeting); retain just a resource handle to monitor destruction.
        let data_source = (&source as &dyn Any).downcast_ref::<WlDataSource>().cloned();
        let origin = origin.clone();
        let button = start.button;
        let grab = DnDGrab::new_pointer(&self.dh, start, source, seat);
        pointer.set_grab(self, grab, serial, Focus::Keep);

        let window = self.root_window_id(&window);
        let id = uuid::Uuid::new_v4().to_string();
        self.client_drag = Some(ClientDrag {
            id: id.clone(),
            origin_window: window.clone(),
            origin,
            source: data_source,
            icon,
            target_window: None,
            host_started: false,
            created: Instant::now(),
            icon_dirty: true,
            icon_last_sent: None,
        });
        tracing::info!(name: "dnd_bridge_requested", drag_id = id, window_id = window.0, version = 1);
        self.callbacks.on_drag_started(id, window.0, button);
    }
}

impl DndGrabHandler for CoreState {
    fn dropped(
        &mut self,
        target: Option<DndTarget<'_, Self>>,
        validated: bool,
        _seat: Seat<Self>,
        _location: Point<f64, Logical>,
    ) {
        self.client_drag_dropped(target.map(DndTarget::into_inner), validated);
    }

    fn cancelled(&mut self, _seat: Seat<Self>, _location: Point<f64, Logical>) {
        self.client_drag_dropped(None, false);
    }
}

impl CoreState {
    fn client_drag_dropped(&mut self, target: Option<&WlSurface>, validated: bool) {
        // Called while the Smithay pointer is locked. Never query/unset it here.
        if let Some(drag) = self.client_drag.take() {
            let target_id = target.and_then(|surface| self.owning_window(surface));
            tracing::info!(name: "dnd_bridge_finished", drag_id = drag.id, validated, has_target = target_id.is_some());
            self.callbacks.on_drag_ended(drag.id, validated);
        }
    }

    /// v1 actions: 0 motion/leave, 1 drop, 2 cancel, 3 Host start accepted.
    pub(crate) fn handle_drag_event(
        &mut self,
        id: String,
        target: Option<WindowId>,
        action: u8,
        x: f64,
        y: f64,
        time: u32,
    ) {
        if !self.client_drag.as_ref().is_some_and(|drag| drag.id == id) {
            return;
        }
        self.last_input_time_ms = time;
        if action == 3 {
            if let Some(drag) = self.client_drag.as_mut() {
                drag.host_started = true;
            }
            return;
        }
        if !x.is_finite() || !y.is_finite() {
            return;
        }
        let target = target.filter(|window| {
            self.models
                .get(window)
                .is_some_and(|model| model.presented() || model.is_mappable())
        });
        if action == 2 {
            self.drag_motion(None, x, y, time);
        } else {
            self.drag_motion(target, x, y, time);
        }
        if action == 1 || action == 2 {
            // Release without re-targeting to the original press owner. The
            // latest drag target determines the drop; owner tracks buttons only.
            let buttons: Vec<_> = self.pressed_pointer_buttons.drain().collect();
            let pointer = self.pointer.clone();
            for button in buttons {
                let event = ButtonEvent {
                    serial: self.next_serial(),
                    time: InputTime::from_millis(time),
                    button,
                    state: ButtonState::Released,
                };
                pointer.button(&mut *self, &event);
            }
            pointer.frame(&mut *self);
            // A lost/destroyed grab must still produce an idempotent terminal upcall.
            if self.client_drag.is_some() {
                let serial = self.next_serial();
                pointer.unset_grab(self, serial, InputTime::from_millis(time));
                self.client_drag_dropped(None, false);
            }
            let _ = self.dh.flush_clients();
        }
    }

    fn drag_motion(&mut self, target: Option<WindowId>, x: f64, y: f64, time: u32) {
        if let Some(drag) = self.client_drag.as_mut() {
            drag.target_window = target.clone();
        }
        let pointer = self.pointer.clone();
        match target {
            Some(window_id) => self.handle_input(InputEvent::PointerMotion {
                window_id,
                x,
                y,
                time_ms: time,
            }),
            None => {
                let event = MotionEvent {
                    location: Point::from(self.last_pointer),
                    serial: self.next_serial(),
                    time: InputTime::from_millis(time),
                };
                pointer.motion(&mut *self, None, &event);
            }
        }
        pointer.frame(&mut *self);
        let _ = self.dh.flush_clients();
    }

    pub(crate) fn cancel_drag_for_window(&mut self, window: &WindowId) {
        if let Some(id) = self
            .client_drag
            .as_ref()
            .filter(|drag| {
                &drag.origin_window == window || drag.target_window.as_ref() == Some(window)
            })
            .map(|drag| drag.id.clone())
        {
            self.handle_drag_event(id, None, 2, 0.0, 0.0, self.last_input_time_ms);
        }
    }

    pub(crate) fn mark_drag_icon_commit(&mut self, surface: &WlSurface) -> bool {
        let Some(drag) = self.client_drag.as_mut() else {
            return false;
        };
        if drag.icon.as_ref() != Some(surface) {
            return false;
        }
        drag.icon_dirty = true;
        true
    }

    pub(crate) fn drive_drag(&mut self) {
        let now = Instant::now();
        let cancel = self
            .client_drag
            .as_ref()
            .filter(|drag| {
                !drag.origin.is_alive()
                    || drag
                        .source
                        .as_ref()
                        .is_some_and(|source| !source.is_alive())
                    || (!drag.host_started && drag.created.elapsed() > Duration::from_secs(2))
            })
            .map(|drag| drag.id.clone());
        if let Some(id) = cancel {
            self.handle_drag_event(id, None, 2, 0.0, 0.0, self.last_input_time_ms);
            return;
        }
        let Some(drag) = self.client_drag.as_mut() else {
            return;
        };
        let Some(icon) = drag.icon.clone() else {
            return;
        };
        // Icon frame callbacks remain live even though this surface has no toplevel.
        with_states(&icon, |states| {
            let mut attrs = states.cached_state.get::<SurfaceAttributes>();
            for callback in attrs.current().frame_callbacks.drain(..) {
                callback.done(self.now_ms());
            }
        });
        let Some(drag) = self.client_drag.as_mut() else {
            return;
        };
        if !drag.icon_dirty
            || drag
                .icon_last_sent
                .is_some_and(|last| now.duration_since(last) < Duration::from_millis(100))
        {
            return;
        }
        drag.icon_dirty = false;
        drag.icon_last_sent = Some(now);
        let id = drag.id.clone();
        // shm icons are common across toolkits. Other buffer formats retain a
        // generic system shadow; inability to capture an icon never blocks DnD.
        if let Some((width, height, pixels)) = capture_shm_icon(&icon) {
            self.callbacks.on_drag_icon(id, width, height, pixels);
        }
    }
}

fn capture_shm_icon(surface: &WlSurface) -> Option<(u32, u32, Vec<u8>)> {
    use smithay::backend::renderer::utils::with_renderer_surface_state;
    use smithay::wayland::shm::with_buffer_contents;
    let buffer = with_renderer_surface_state(surface, |state| {
        if state.buffer_transform() != Transform::Normal {
            return None;
        }
        state.buffer().cloned()
    })??;
    with_buffer_contents(&buffer, |pointer, length, data| {
        if !matches!(
            data.format,
            wl_shm::Format::Argb8888 | wl_shm::Format::Xrgb8888
        ) {
            return None;
        }
        let width = usize::try_from(data.width).ok()?;
        let height = usize::try_from(data.height).ok()?;
        let stride = usize::try_from(data.stride).ok()?;
        let offset = usize::try_from(data.offset).ok()?;
        if width == 0
            || height == 0
            || width > 4096
            || height > 4096
            || stride < width.checked_mul(4)?
        {
            return None;
        }
        if offset.checked_add(stride.checked_mul(height)?)? > length {
            return None;
        }
        let divisor = width.max(height).div_ceil(512);
        let out_width = width.div_ceil(divisor);
        let out_height = height.div_ceil(divisor);
        let mut rgba = Vec::with_capacity(out_width * out_height * 4);
        for y in 0..out_height {
            for x in 0..out_width {
                let index = offset + y * divisor * stride + x * divisor * 4;
                // wl_shm pixels may be mutated concurrently. Volatile byte
                // reads inside Smithay's SIGBUS guard create no shared slices.
                let pixel = unsafe {
                    [
                        pointer.add(index).read_volatile(),
                        pointer.add(index + 1).read_volatile(),
                        pointer.add(index + 2).read_volatile(),
                        pointer.add(index + 3).read_volatile(),
                    ]
                };
                rgba.extend_from_slice(&[
                    pixel[2],
                    pixel[1],
                    pixel[0],
                    if data.format == wl_shm::Format::Xrgb8888 {
                        255
                    } else {
                        pixel[3]
                    },
                ]);
            }
        }
        Some((out_width as u32, out_height as u32, rgba))
    })
    .ok()?
}
