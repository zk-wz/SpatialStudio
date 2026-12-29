//! Smithay protocol dispatch and handlers for the single-threaded compositor.

use std::time::Instant;

use runtime_ipc::WindowId;
use smithay::backend::allocator::Buffer as _;
use smithay::desktop::{PopupKeyboardGrab, PopupPointerGrab, PopupUngrabStrategy};
use smithay::input::pointer::Focus;
use smithay::input::{Seat, SeatHandler, SeatState};
use smithay::reexports::wayland_protocols::xdg::shell::server::xdg_toplevel;
use smithay::reexports::wayland_protocols::wp::text_input::zv3::server::zwp_text_input_v3::{
    ContentHint, ContentPurpose,
};
use smithay::reexports::wayland_server::protocol::wl_surface::WlSurface;
use smithay::reexports::wayland_server::Client;
use smithay::reexports::wayland_server::Resource;
use smithay::utils::{Logical, Rectangle, Serial, Size};
use smithay::wayland::buffer::BufferHandler;
use smithay::wayland::compositor::{
    CompositorClientState, CompositorHandler, CompositorState, SurfaceAttributes,
};
use smithay::wayland::output::OutputHandler;
use smithay::wayland::seat::WaylandFocus;
use smithay::wayland::selection::data_device::{
    set_data_device_focus, DataDeviceHandler, DataDeviceState,
};
use smithay::wayland::selection::SelectionHandler;
use smithay::wayland::shell::xdg::dialog::{ToplevelDialogHint, XdgDialogHandler};
use smithay::wayland::shell::xdg::{
    Configure, PopupSurface, PositionerState, ShellClient, SurfaceCachedState, ToplevelSurface,
    ToplevelCachedState, XdgShellHandler, XdgShellState,
};
use smithay::wayland::shm::{ShmHandler, ShmState};
use smithay::wayland::text_input::{TextInputActivation, TextInputSeat};

use tracing::{info, warn};
use window_model::{
    client_geometry_resize, CloseInitiator, RateVerdict, ToplevelModel, WindowEvent,
};

use host_renderer::RenderBackend as _;

use super::state::{ClientState, CoreState};
use crate::close::CloseTicket;

// ---------------------------------------------------------------------------
// compositor handler
// ---------------------------------------------------------------------------

impl CompositorHandler for CoreState {
    fn compositor_state(&mut self) -> &mut CompositorState {
        &mut self.compositor_state
    }

    fn client_compositor_state<'a>(&self, client: &'a Client) -> &'a CompositorClientState {
        &client
            .get_data::<ClientState>()
            .expect("client state registered at insert")
            .compositor_state
    }

    fn new_surface(&mut self, surface: &WlSurface) {
        smithay::wayland::compositor::add_pre_commit_hook::<Self, _>(surface, Self::await_buffer);
    }

    fn commit(&mut self, surface: &WlSurface) {
        let entered = self.last_pointer_flush.as_ref().map(|_| Instant::now());
        // smithay takes over buffer management (Phase 5): consumes the
        // attached buffer + damage into the per-surface RendererSurfaceState
        // and releases replaced buffers when the last reference drops.
        smithay::backend::renderer::utils::on_commit_buffer_handler::<CoreState>(surface);
        // Must run even when the owning toplevel is not yet resolved:
        // PopupManager::popups_for_surface reads state that commit() publishes.
        // Returning before this left popups tracked-but-uncommitted, so the
        // FBO tree blit never included them (orient hash unchanged).
        self.popup_manager.commit(surface);
        if self.mark_drag_icon_commit(surface) {
            return;
        }

        let surface_id = surface.id();
        let (window_id, is_toplevel) = match self.surface_to_window.get(&surface_id) {
            Some(w) => (w.clone(), true),
            // popup/subsurface surface: route to its owning toplevel window
            None => match self.owning_window(surface) {
                Some(w) => (w, false),
                None => return,
            },
        };
        let mut throttle_render = false;
        if let Ok(client) = self.dh.get_client(surface_id.clone()) {
            if let Some(cs) = client.get_data::<ClientState>() {
                match cs.limiter.lock().record(Instant::now()) {
                    RateVerdict::Throttled { report } => {
                        throttle_render = true;
                        if report {
                            warn!(
                                name: "client_commit_throttled",
                                window_id = window_id.0,
                                pid = cs.pid,
                                limit_per_second = window_model::CommitRateLimiter::MAX_COMMITS_PER_SECOND,
                                action = "coalesce_render",
                            );
                        }
                    }
                    RateVerdict::Ok => {}
                }
            }
        }
        // Smithay consumes damage on attach. A damage-only commit is also
        // one-shot: leaving it in current() redraws on every later frame
        // request and accumulates rectangles until a buffer is replaced.
        let take_update = || {
            smithay::wayland::compositor::with_states(surface, |data| {
                let mut guard = data.cached_state.get::<SurfaceAttributes>();
                let attrs = guard.current();
                let damaged = !attrs.damage.is_empty();
                // A synchronized subsurface can still await its parent's import.
                if attrs.buffer.is_none() {
                    attrs.damage.clear();
                }
                (damaged, std::mem::take(&mut attrs.frame_callbacks))
            })
        };
        // closing windows: never render new content. Buffer lifecycle is
        // smithay's (update_buffer above already ran); only the frame
        // callbacks converge right away so the client event loop keeps
        // processing the close.
        let closing = self
            .models
            .get(&window_id)
            .map(|m| matches!(m.lifecycle(), window_model::Lifecycle::Closing { .. }))
            .unwrap_or(false);
        if closing {
            for cb in take_update().1 {
                cb.done(self.now_ms());
            }
            let _ = self.dh.flush_clients();
            return;
        }

        // Smithay carries the last ack through damage-only commits and clears
        // it on a committed null attachment. Observe this before host throttling.
        let has_buffer = if is_toplevel {
            let Some(top) = self.toplevels.get(&window_id) else {
                return;
            };
            let mapped = top.with_committed_state(|state| state.is_some());
            if !mapped && self.models.get(&window_id).is_some_and(|m| m.has_buffer()) {
                self.update_surface_output(surface, false, None);
                self.rendered_commits.remove(&surface_id);
                self.unmap_toplevel(&window_id);
                return;
            }
            if !mapped && self.models.get(&window_id).is_some_and(|m| m.unmapped()) {
                // A new initial commit asks for configure, not a loading window.
                if !top.is_initial_configure_sent() {
                    top.send_configure();
                }
                return;
            }
            mapped
        } else {
            smithay::backend::renderer::utils::with_renderer_surface_state(surface, |d| {
                d.buffer().is_some()
            })
            .unwrap_or(false)
        };

        let (damage_nonempty, frame_callbacks) = take_update();
        // Hidden windows hold frame callbacks until visible again.
        let hidden = self.callback_pace(&window_id).is_none();
        if hidden && self.models.get(&window_id).is_some_and(|m| m.presented())
            && !self.is_embedded(&window_id)
        {
            if is_toplevel && has_buffer {
                self.pace_hidden_dmabuf(&window_id, surface);
            }
            self.queue_frame_callbacks(window_id, frame_callbacks);
            return;
        }
        self.update_surface_output(surface, has_buffer, Some(&window_id));
        // The initial empty commit has published parent/metadata. Prepare only
        // independent windows now; embedded dialogs never get a loading container.
        if !has_buffer && is_toplevel {
            self.refresh_app_id(&window_id);
            let request = self
                .models
                .get_mut(&window_id)
                .and_then(|m| m.request_presentation());
            if request == Some(WindowEvent::OpenContainerRequested) {
                let scale = self.ui_scale(&window_id);
                let size = scale.initial_size(
                    (self.config.window_width, self.config.window_height),
                    (0, 0),
                    (0, 0),
                    (
                        self.config.initial_window_max_width,
                        self.config.initial_window_max_height,
                    ),
                    self.config.initial_window_transparent_edge_px,
                );
                let model = &self.models[&window_id];
                self.host_presentation_revisions
                    .insert(window_id.clone(), model.presentation_revision);
                self.callbacks.on_window_request(
                    window_id.0.clone(),
                    model.app_id.clone(),
                    model.pid,
                    model.parent_id.clone().map(|p| p.0),
                    scale.pixels(size.0),
                    scale.pixels(size.1),
                    (scale.pixels(size.0), scale.pixels(size.1)),
                    0,
                    0,
                    0,
                    0,
                    model.presentation_revision,
                    true,
                );
                self.publish_window_metadata(&window_id);
                info!(name: "window_loading_requested", window_id = window_id.0);
            }
        }
        // The initial configure intentionally carries 0x0 so the client can
        // choose its natural size. Its first buffer reconciles the loading
        // container's geometry and publishes the client's real resize bounds.
        let mut resize_applied = false;
        if has_buffer && is_toplevel {
            self.refresh_app_id(&window_id);
            let natural_size =
                smithay::backend::renderer::utils::with_renderer_surface_state(surface, |state| {
                    state.surface_size()
                })
                .flatten()
                .unwrap_or_else(|| {
                    Size::from((self.config.window_width, self.config.window_height))
                });
            let (geometry, min_size, max_size, committed_serial) =
                smithay::wayland::compositor::with_states(surface, |states| {
                    let mut guard = states.cached_state.get::<SurfaceCachedState>();
                    let current = guard.current();
                    (
                        current
                            .geometry
                            .unwrap_or_else(|| Rectangle::<i32, Logical>::from_size(natural_size)),
                        current.min_size,
                        current.max_size,
                        // The role's last ack can be newer than this surface commit.
                        states
                            .cached_state
                            .get::<ToplevelCachedState>()
                            .current()
                            .last_acked
                            .as_ref()
                            .map(|configure| u32::from(configure.serial)),
                    )
                });
            let previous_geometry = self.window_geometries.get(&window_id).copied();
            if previous_geometry != Some(geometry) {
                self.window_geometries.insert(window_id.clone(), geometry);
            }
            let resize_response = self.resize_feedback.get_mut(&window_id).is_some_and(|feedback| {
                let response = feedback.committed_response(committed_serial);
                resize_applied = response && !feedback.awaiting_reply();
                response
            });
            if resize_response
                && previous_geometry.is_some_and(|previous| previous.size != geometry.size)
                && !self.resize_settle_deadlines.contains_key(&window_id)
            {
                info!(
                    name: "resize_response_geometry_retained",
                    window_id = window_id.0,
                    committed_serial,
                    width = geometry.size.w,
                    height = geometry.size.h,
                    target_width = self.window_sizes.get(&window_id).map(|size| size.w),
                    target_height = self.window_sizes.get(&window_id).map(|size| size.h),
                );
            }
            let request = self
                .models
                .get_mut(&window_id)
                .and_then(|model| model.request_presentation());
            if request == Some(WindowEvent::OpenContainerRequested)
                || (previous_geometry.is_none()
                    && self.models[&window_id].presentation
                        == window_model::PresentationMode::HostContainer
                    && self.models[&window_id].parent_id.is_none())
            {
                let scale = self.ui_scale(&window_id);
                let suggested = if self.window_ui_scales.contains_key(&window_id) {
                    scale.initial_size(
                        (geometry.size.w, geometry.size.h),
                        (min_size.w, min_size.h),
                        (max_size.w, max_size.h),
                        (
                            self.config.initial_window_max_width,
                            self.config.initial_window_max_height,
                        ),
                        self.config.initial_window_transparent_edge_px,
                    )
                } else {
                    (geometry.size.w, geometry.size.h)
                };
                let display_size = (scale.pixels(suggested.0), scale.pixels(suggested.1));
                let natural = (scale.pixels(geometry.size.w), scale.pixels(geometry.size.h));
                let model = self.models.get_mut(&window_id).expect("model still present");
                self.host_presentation_revisions
                    .insert(window_id.clone(), model.presentation_revision);
                let fixed = self.callbacks.on_window_request(
                    window_id.0.clone(),
                    model.app_id.clone(),
                    model.pid,
                    model.parent_id.clone().map(|p| p.0),
                    display_size.0,
                    display_size.1,
                    natural,
                    scale.pixels(min_size.w),
                    scale.pixels(min_size.h),
                    scale.pixels(max_size.w),
                    scale.pixels(max_size.h),
                    model.presentation_revision,
                    false,
                );
                model.fixed_render_pixels = fixed.then_some(natural);
                let target = if fixed {
                    // The loading Surface may already be attached. Fit the whole
                    // tree into it from the very first draw, before Android resizes.
                    self.render_surface_sizes.insert(window_id.clone(), natural);
                    geometry.size
                } else {
                    Size::from(suggested)
                };
                self.window_sizes.insert(window_id.clone(), target);
                if target != geometry.size {
                    self.send_resize_configure(&window_id, false);
                    self.resize_settle_deadlines.insert(
                        window_id.clone(),
                        Instant::now() + std::time::Duration::from_millis(500),
                    );
                }
                self.publish_window_metadata(&window_id);
                info!(
                    name: "container_size_requested",
                    window_id = window_id.0,
                    width = geometry.size.w,
                    height = geometry.size.h,
                    fixed,
                    target_width = target.w,
                    target_height = target.h,
                    display_width = display_size.0,
                    display_height = display_size.1,
                    committed_serial,
                    buffer_width = natural_size.w,
                    buffer_height = natural_size.h,
                    geometry_x = geometry.loc.x,
                    geometry_y = geometry.loc.y,
                    min_width = min_size.w,
                    min_height = min_size.h,
                    max_width = max_size.w,
                    max_height = max_size.h,
                );
            } else if self.is_embedded(&window_id) {
                self.window_sizes.insert(window_id.clone(), geometry.size);
                self.ensure_embedded_position(&window_id);
                if previous_geometry.is_some_and(|previous| previous.size != geometry.size) {
                    let root_id = self.root_window_id(&window_id);
                    if let Some(location) = self.embedded_positions.get(&window_id).copied() {
                        let location =
                            self.clamp_embedded_location(&root_id, geometry.size, location);
                        self.embedded_positions.insert(window_id.clone(), location);
                    }
                }
                let root_id = self.root_window_id(&window_id);
                self.refresh_embedded_root_capacity(&root_id, Some(&window_id));
            } else if let Some((previous_size, requested_size)) = client_geometry_resize(
                previous_geometry.map(|value| (value.size.w, value.size.h)),
                (geometry.size.w, geometry.size.h),
                self.window_sizes
                    .get(&window_id)
                    .map(|value| (value.w, value.h)),
                resize_response || self.resize_settle_deadlines.contains_key(&window_id),
            ) {
                let scale = self.ui_scale(&window_id);
                let pixels = (scale.pixels(requested_size.0), scale.pixels(requested_size.1));
                if let Some(fixed) = self.models.get_mut(&window_id)
                    .and_then(|model| model.fixed_render_pixels.as_mut())
                {
                    *fixed = pixels;
                    self.window_sizes.insert(window_id.clone(), geometry.size);
                    self.render_surface_sizes.insert(window_id.clone(), pixels);
                    resize_applied = true;
                }
                self.callbacks.on_window_resize_request(
                    window_id.0.clone(),
                    pixels.0,
                    pixels.1,
                    false,
                );
                info!(
                    name: "client_geometry_resize_requested",
                    window_id = window_id.0,
                    previous_width = previous_size.0,
                    previous_height = previous_size.1,
                    requested_width = requested_size.0,
                    requested_height = requested_size.1,
                    target_width = self.window_sizes.get(&window_id).map(|size| size.w),
                    target_height = self.window_sizes.get(&window_id).map(|size| size.h),
                    buffer_width = natural_size.w,
                    buffer_height = natural_size.h,
                    committed_serial,
                );
            }
        }
        let is_popup = self.popup_manager.find_popup(surface).is_some();
        if is_popup {
            tracing::info!(
                name: "popup_commit",
                window_id = window_id.0,
                has_buffer,
            );
        }
        let map_event = if is_toplevel && has_buffer {
            self.models
                .get_mut(&window_id)
                .and_then(|m| m.on_buffer_committed())
        } else {
            None
        };
        if map_event.is_some() {
            info!(
                name: "toplevel_mapped",
                window_id = window_id.0,
                width = self.config.window_width,
                height = self.config.window_height,
            );
        }

        // new-buffer commits consumed their damage into smithay's surface
        // state: the commit counter change is the render trigger; same-buffer
        // damage commits keep their damage in attrs (checked below)
        let commit_changed =
            smithay::backend::renderer::utils::with_renderer_surface_state(surface, |d| {
                self.rendered_commits.get(&surface_id) != Some(&d.current_commit())
            })
            .unwrap_or(false);

        // render decision: first map, or a presented window with real
        // content change (new buffer or same-buffer damage). Frame-only
        // commits skip the render but still converge their callbacks.
        let presented = self
            .models
            .get(&window_id)
            .map(|m| m.presented())
            .unwrap_or(false);
        let surface_ok = self
            .models
            .get(&window_id)
            .map(|m| m.surface_ready())
            .unwrap_or(false);
        // A popup/subsurface buffer commit must redraw the owning toplevel
        // even when the parent's commit counter did not move. New-buffer
        // commits have their attrs.damage consumed by on_commit_buffer_handler,
        // so relying on damage_nonempty alone misses the first popup map.
        // Hidden dialogs still track geometry and parent capacity for the
        // root's reveal. Only suppress their steady-state presentation.
        // A static client may accept the new size without attaching new
        // pixels. Render the existing buffer once for this target revision.
        let should_render = map_event.is_some()
            || (!hidden
                && presented
                && surface_ok
                && (resize_applied || damage_nonempty || commit_changed || (is_popup && has_buffer)));

        let timing = entered.and_then(|at| {
            self.recent_pointer_flush(&window_id)
                .map(|flush| (at, flush, Instant::now()))
        });
        if should_render && throttle_render && presented {
            // Keep every committed state and callback. Smithay owns the latest
            // buffers and releases superseded ones; retain only one dirty root,
            // never a queue of buffers or full frames per incoming commit.
            let root = self.root_window_id(&window_id);
            self.coalesced_renders.insert(root);
        } else if should_render {
            // render the TOPLEVEL surface tree (popups + subsurfaces attach
            // to the toplevel, never to the committing sub-surface)
            let render_result = self.render_tree(&window_id);
            match render_result {
                Ok(stats) => {
                    self.emit_buffer_path(&window_id, &stats);
                    self.mark_group_presented(&window_id);
                    if map_event.is_some() && self.is_embedded(&window_id) {
                        self.ensure_keyboard_focus(&window_id);
                    }
                }
                Err(host_renderer::RenderError::FrameDeferred(_)) => {}
                Err(e) => {
                    warn!(
                        name: "render_failed",
                        window_id = window_id.0,
                        detail = format!("{e}"),
                    );
                }
            }
        }
        if should_render {
            // Record consumed damage for both immediate and scheduled work.
            // The dirty root retains the final state until the timer presents it.
            let _ = smithay::backend::renderer::utils::with_renderer_surface_state(surface, |d| {
                self.rendered_commits.insert(surface_id, d.current_commit());
            });
        }
        // Frame callbacks consume at most one permission per pacing tick.
        if let Some((at, flush, decision)) = timing {
            tracing::debug!(
                name: "pointer_surface_commit",
                window_id = window_id.0,
                flush_us = flush.duration_since(self.started).as_micros() as u64,
                since_flush_us = at.duration_since(flush).as_micros() as u64,
                prepare_us = decision.duration_since(at).as_micros() as u64,
                dispatch_us = decision.elapsed().as_micros() as u64,
                should_render,
                coalesced = should_render && throttle_render && presented,
                callbacks = frame_callbacks.len(),
            );
        }
        self.queue_frame_callbacks(window_id, frame_callbacks);
    }

    fn destroyed(&mut self, surface: &WlSurface) {
        self.update_surface_output(surface, false, None);
        self.rendered_commits.remove(&surface.id());
        if let Some(backend) = self.backend.as_mut() {
            backend.surface_destroyed();
        }
        let Some(window_id) = self.surface_to_window.remove(&surface.id()) else {
            // Client-side popup destruction only marks the Smithay resource
            // dead. cleanup() must run before PopupGrab::has_ended() observes
            // the empty active-grab stack; otherwise the seat can retain a
            // stale popup grab indefinitely.
            tracing::debug!(
                name: "non_toplevel_surface_destroyed",
                surface_id = surface.id().protocol_id(),
            );
            self.popup_manager.cleanup();
            if self.popup_grab.as_ref().is_some_and(|g| g.has_ended()) {
                self.popup_grab = None;
                info!(name: "popup_grab_ended", reason = "client_destroy");
            }
            return;
        };
        self.guest_toplevel_destroyed(window_id);
    }
}

fn close_guest_presentation(
    model: &mut ToplevelModel,
    host_requested: bool,
    close_host: impl FnOnce(),
) -> Option<CloseInitiator> {
    let event = model.close(CloseInitiator::Guest)?;
    // A pending promotion already owns a host request. Conversely, unmap and
    // reparent advance the revision and can retire that request before destroy.
    // Kotlin still owns the window's session until this terminal notification.
    if host_requested || model.presentation_revision != 0 {
        close_host();
    }
    match event {
        WindowEvent::Closed { by } => Some(by),
        _ => None,
    }
}

#[test]
fn destroying_embedded_child_distinguishes_initial_embedding_from_pending_promotion() {
    let mut child = ToplevelModel::new(
        WindowId("child".into()),
        "dialog".into(),
        Some(WindowId("parent".into())),
        None,
        7,
    );
    child.request_presentation();
    child.on_configure_acked();
    child.on_buffer_committed();
    child.mark_presented();
    close_guest_presentation(&mut child.clone(), false, || panic!("no host requested"));

    child.set_parent(None);
    assert!(child.presentation_pending());
    let mut closes = 0;
    let closed = close_guest_presentation(&mut child, true, || closes += 1);
    assert_eq!(closed, Some(CloseInitiator::Guest));
    close_guest_presentation(&mut child, true, || closes += 1);
    assert_eq!(closes, 1);
}

#[test]
fn destroying_a_retired_presentation_finishes_the_host_session_once() {
    let mut root = ToplevelModel::new(WindowId("root".into()), "editor".into(), None, None, 7);
    root.request_presentation();
    root.on_surface_ready();
    root.on_configure_acked();
    root.on_buffer_committed();
    root.mark_presented();

    let mut unmapped = root.clone();
    unmapped.unmap();
    root.set_parent(Some(WindowId("parent".into())));
    root.apply_presentation();
    for mut model in [unmapped, root] {
        let mut closes = 0;
        let closed = close_guest_presentation(&mut model, false, || closes += 1);
        assert_eq!(closed, Some(CloseInitiator::Guest));
        close_guest_presentation(&mut model, false, || closes += 1);
        assert_eq!(closes, 1);
    }
}

impl CoreState {
    fn guest_toplevel_destroyed(&mut self, window_id: WindowId) {
        // protocol-level convergence: an open ticket stops escalating (the
        // toplevel it was closing is gone)
        if let Some(ticket) = self.close_tickets.get_mut(&window_id) {
            ticket.client_converged = true;
        }
        let mut failed = false;
        let mut closed_embedded = None;
        if let Some(model) = self.models.get_mut(&window_id) {
            failed = matches!(model.lifecycle(), window_model::Lifecycle::Failed(_));
            closed_embedded = close_guest_presentation(
                model,
                self.host_presentation_revisions.contains_key(&window_id),
                || self.callbacks.on_window_close(window_id.0.clone()),
            );
        }
        if let Some(by) = closed_embedded {
            self.cascade_close_children(&window_id);
            self.finish_closed(&window_id, by);
            return;
        }
        if failed {
            // rejected window (cap/etc.): no container exists, drop the model
            self.models.remove(&window_id);
            self.metadata_updates.forget(&window_id);
        }
        // ensure a ticket exists for the drain bookkeeping (guest-initiated
        // closes get a converged, no-escalation ticket; the container side
        // completes via SurfaceGone as before)
        if !self.close_tickets.contains_key(&window_id) {
            let client_id = self.window_to_client.get(&window_id).cloned();
            let launch_id = self
                .models
                .get(&window_id)
                .and_then(|m| m.launch_id.clone());
            if let Some(client_id) = client_id {
                let mut ticket = CloseTicket::new(
                    CloseInitiator::Guest,
                    client_id,
                    launch_id,
                    Instant::now(),
                    None, // guest-initiated: no escalation deadlines
                );
                ticket.client_converged = true;
                self.close_tickets.insert(window_id.clone(), ticket);
            }
        }
        // dialog/parent semantics: children close with their parent
        self.cascade_close_children(&window_id);
        // buffer lifecycle is smithay's: the per-surface state releases the
        // last buffer via its destruction hook (reset on surface destroy)
    }
}

smithay::delegate_dispatch2!(CoreState);

// ---------------------------------------------------------------------------
// wl_shm global
// ---------------------------------------------------------------------------

impl BufferHandler for CoreState {
    fn buffer_destroyed(
        &mut self,
        buffer: &smithay::reexports::wayland_server::protocol::wl_buffer::WlBuffer,
    ) {
        if let Some(backend) = self.backend.as_mut() {
            backend.buffer_destroyed(buffer);
        }
    }
}

impl ShmHandler for CoreState {
    fn shm_state(&self) -> &ShmState {
        &self.shm_state
    }
}

// ---------------------------------------------------------------------------
// wl_data_device_manager + text clipboard (Phase 6)
// ---------------------------------------------------------------------------

impl DataDeviceHandler for CoreState {
    fn data_device_state(&mut self) -> &mut DataDeviceState {
        &mut self.data_device_state
    }
}

fn clipboard_pipe() -> Option<(std::os::fd::OwnedFd, std::os::fd::OwnedFd)> {
    use std::os::fd::{FromRawFd, OwnedFd};
    let mut fds = [0i32; 2];
    let rc = unsafe { libc::pipe2(fds.as_mut_ptr(), libc::O_CLOEXEC) };
    if rc != 0 {
        return None;
    }
    // SAFETY: freshly created pipe fds, exclusive ownership.
    unsafe { Some((OwnedFd::from_raw_fd(fds[0]), OwnedFd::from_raw_fd(fds[1]))) }
}

impl SelectionHandler for CoreState {
    type SelectionUserData = crate::clipboard::ClipboardOffer;

    fn new_selection(
        &mut self,
        ty: smithay::wayland::selection::SelectionTarget,
        source: Option<smithay::wayland::selection::SelectionSource>,
        _seat: Seat<Self>,
    ) {
        if ty != smithay::wayland::selection::SelectionTarget::Clipboard {
            if ty == smithay::wayland::selection::SelectionTarget::Primary {
                let owner = self
                    .seat
                    .get_keyboard()
                    .and_then(|keyboard| keyboard.current_focus())
                    .and_then(|surface| self.owning_window(&surface));
                self.primary_selection = owner.zip(source);
            }
            return;
        }
        // Android's ClipDescription timestamp is Unix epoch milliseconds, not event uptime.
        let copied_at = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH)
            .unwrap_or_default().as_millis() as i64;
        self.guest_selection = source.clone().map(|s| (s, copied_at));
        let Some(source) = source else {
            return;
        };
        let mimes = source.mime_types();
        if crate::clipboard::is_private_offer(&mimes, self.seat.text_input().ime_state()) {
            return;
        }
        let Some(mime) = crate::clipboard::offered_format(&mimes) else {
            return;
        };
        let Some((rx, tx)) = clipboard_pipe() else {
            return;
        };
        // The system clipboard prefers an application-provided plain-text representation.
        // Keep the original selection and the existing image-preferred history capture.
        let text_pipe = if mime.starts_with("image/") {
            crate::clipboard::offered_text(&mimes).and_then(|text_mime| {
                clipboard_pipe().map(|(rx, tx)| (text_mime, rx, tx))
            })
        } else { None };
        let (text_read, text_send) = match text_pipe {
            Some((mime, rx, tx)) => (Some((mime, rx)), Some((mime, tx))),
            None => (None, None),
        };
        use std::sync::atomic::Ordering;
        let readers = self.clipboard_readers.clone();
        if readers.try_update(Ordering::AcqRel, Ordering::Acquire, |n| (n < 4).then_some(n + 1)).is_err() {
            return;
        }
        let callbacks = self.callbacks.clone();
        if std::thread::Builder::new().name("guest-clipboard".into()).spawn(move || {
            let mut published_text = false;
            if let Some((text_mime, text_rx)) = text_read {
                if let Some(bytes) = crate::clipboard::read_copy(text_rx, text_mime) {
                    callbacks.on_guest_copy(bytes, text_mime, copied_at, true, false);
                    published_text = true;
                }
            }
            if let Some(bytes) = crate::clipboard::read_copy(rx, mime) {
                callbacks.on_guest_copy(bytes, mime, copied_at, !published_text, true);
            }
            readers.fetch_sub(1, Ordering::AcqRel);
        }).is_ok() {
            if let Some((text_mime, text_tx)) = text_send {
                source.send(text_mime.to_owned(), text_tx);
            }
            source.send(mime.to_owned(), tx);
        } else {
            self.clipboard_readers.fetch_sub(1, Ordering::AcqRel);
        }
    }

    fn send_selection(
        &mut self,
        ty: smithay::wayland::selection::SelectionTarget,
        mime_type: String,
        fd: std::os::unix::io::OwnedFd,
        _seat: Seat<Self>,
        user_data: &Self::SelectionUserData,
    ) {
        if ty != smithay::wayland::selection::SelectionTarget::Clipboard {
            return;
        }
        user_data.send(&mime_type, fd);
    }
}

impl TextInputActivation for CoreState {
    fn activated(&mut self, _content_type: Option<(ContentHint, ContentPurpose)>) {
        // A new editor may become active on the same surface between maintenance ticks.
        self.ime_generation = self.ime_generation.wrapping_add(1);
    }
}

impl smithay::wayland::selection::primary_selection::PrimarySelectionHandler for CoreState {
    fn primary_selection_state(
        &mut self,
    ) -> &mut smithay::wayland::selection::primary_selection::PrimarySelectionState {
        &mut self.primary_selection_state
    }
}

// ---------------------------------------------------------------------------
// xdg shell handler
// ---------------------------------------------------------------------------
impl CoreState {
    /// Fullscreen fills this toplevel's current content area. Each root has
    /// its own spatial plane, so the shared virtual output is not a desktop
    /// whose dimensions should replace the user's chosen window size.
    fn configure_fullscreen(&mut self, surface: &ToplevelSurface, fullscreen: bool) {
        let Some(window_id) = self.surface_to_window.get(&surface.wl_surface().id()) else {
            return;
        };
        if !self.models.get(window_id).is_some_and(|model| {
            matches!(
                model.lifecycle(),
                window_model::Lifecycle::Creating | window_model::Lifecycle::Active
            )
        }) {
            return;
        }
        let size = self.window_sizes.get(window_id).copied();
        surface.with_pending_state(|state| {
            if fullscreen {
                state.states.set(xdg_toplevel::State::Fullscreen);
            } else {
                state.states.unset(xdg_toplevel::State::Fullscreen);
            }
            if let Some(size) = size {
                state.size = Some(size);
            }
        });
        let serial = surface.send_configure();
        info!(
            name: "window_fullscreen_configure",
            window_id = window_id.0,
            fullscreen,
            serial = u32::from(serial),
        );
        let _ = self.dh.flush_clients();
    }
}

impl XdgShellHandler for CoreState {
    fn xdg_shell_state(&mut self) -> &mut XdgShellState {
        &mut self.xdg_state
    }

    fn toplevel_destroyed(&mut self, surface: ToplevelSurface) {
        // The underlying wl_surface may outlive the role. Consume the same
        // ownership entry as wl_surface destruction to finish exactly once.
        let wl = surface.wl_surface();
        if let Some(id) = self.surface_to_window.remove(&wl.id()) {
            self.update_surface_output(wl, false, None);
            self.rendered_commits.remove(&wl.id());
            self.guest_toplevel_destroyed(id);
        }
    }

    fn new_toplevel(&mut self, surface: ToplevelSurface) {
        let (app_id, title, attrs_parent, modal) =
            smithay::wayland::compositor::with_states(surface.wl_surface(), |states| {
                states
                    .data_map
                    .get::<smithay::wayland::shell::xdg::XdgToplevelSurfaceData>()
                    .and_then(|d| d.lock().ok())
                    .map(|attrs| {
                        (
                            attrs.app_id.clone().unwrap_or_default(),
                            attrs.title.clone().unwrap_or_default(),
                            attrs.parent.clone(),
                            attrs.dialog_hint == ToplevelDialogHint::Modal,
                        )
                    })
                    .unwrap_or_default()
            });
        let window_id = WindowId(format!("win-{}", uuid::Uuid::new_v4()));
        let pid = match self.dh.get_client(surface.wl_surface().id()) {
            Ok(client) => client
                .get_data::<ClientState>()
                .map(|s| s.pid)
                .unwrap_or(None),
            Err(_) => None,
        }
        .unwrap_or(0);

        self.initialize_ui_scale(&window_id, pid);

        // window cap: refuse new toplevels above the configured limit (no
        // container request, immediate xdg close + upcall)
        if self.models.len() >= self.config.max_windows {
            let mut model = ToplevelModel::new(
                window_id.clone(),
                app_id.clone(),
                None,
                self.config.session_id.clone(),
                pid,
            );
            let _ = model.fail("window_cap_reached".into());
            self.surface_to_window
                .insert(surface.wl_surface().id(), window_id.clone());
            if let Ok(client) = self.dh.get_client(surface.wl_surface().id()) {
                self.window_to_client.insert(window_id.clone(), client.id());
            }
            self.toplevels.insert(window_id.clone(), surface.clone());
            self.models.insert(window_id.clone(), model);
            surface.with_pending_state(|s| {
                s.size = Some(Size::from((
                    self.config.window_width,
                    self.config.window_height,
                )));
            });
            surface.send_configure();
            surface.send_close();
            self.callbacks
                .on_window_rejected(window_id.0.clone(), "window_cap_reached".into());
            warn!(
                name: "window_rejected",
                window_id = window_id.0,
                reason = "window_cap_reached",
            );
            let _ = self.dh.flush_clients();
            return;
        }
        // Resolve + validate the parent given at creation. Unknown parent
        // surfaces are ignored (clients may re-set the parent later via
        // set_parent, which lands in parent_changed).
        let parent_id = match attrs_parent {
            Some(p) => match self.surface_to_window.get(&p.id()).cloned() {
                Some(w) => match self.validate_parent_for_new(&w) {
                    Ok(()) => Some(w),
                    Err(e) => {
                        warn!(
                            name: "parent_rejected",
                            window_id = window_id.0,
                            parent_id = w.0,
                            reason = format!("{e:?}"),
                        );
                        None
                    }
                },
                None => {
                    tracing::debug!(
                        name: "parent_resolve_failed",
                        window_id = window_id.0,
                    );
                    None
                }
            },
            None => None,
        };

        let mut model = ToplevelModel::new(
            window_id.clone(),
            app_id.clone(),
            parent_id.clone(),
            self.config.session_id.clone(),
            pid,
        );
        model.modal = modal;
        let _ = model.set_title(title);
        self.surface_to_window
            .insert(surface.wl_surface().id(), window_id.clone());
        // session-local client association for the close-ticket sweep
        if let Ok(client) = self.dh.get_client(surface.wl_surface().id()) {
            self.window_to_client.insert(window_id.clone(), client.id());
        }
        self.toplevels.insert(window_id.clone(), surface.clone());
        self.models.insert(window_id.clone(), model);

        // Initial 0x0 configure: xdg-shell asks the client to choose its
        // natural size. The first committed buffer drives container creation.
        surface.with_pending_state(|s| {
            s.size = None;
        });
        self.sync_suspension(&window_id);
        surface.send_configure();
        info!(name: "toplevel_created", window_id = window_id.0, app_id = app_id,);
    }

    fn fullscreen_request(
        &mut self,
        surface: ToplevelSurface,
        _output: Option<smithay::reexports::wayland_server::protocol::wl_output::WlOutput>,
    ) {
        self.configure_fullscreen(&surface, true);
    }

    fn minimize_request(&mut self, surface: ToplevelSurface) {
        let Some(id) = self.surface_to_window.get(&surface.wl_surface().id()) else {
            return;
        };
        // An embedded dialog shares its committed presentation root's PICO target.
        let root = self.root_window_id(id);
        let Some(model) = self.models.get(&root) else {
            return;
        };
        if !matches!(model.lifecycle(), window_model::Lifecycle::Active) {
            return;
        }
        self.callbacks
            .on_window_minimize_request(root.0.clone(), model.presentation_revision);
    }

    fn unfullscreen_request(&mut self, surface: ToplevelSurface) {
        self.configure_fullscreen(&surface, false);
    }

    fn parent_changed(&mut self, surface: ToplevelSurface) {
        let Some(window_id) = self
            .surface_to_window
            .get(&surface.wl_surface().id())
            .cloned()
        else {
            return;
        };
        let attrs_parent =
            smithay::wayland::compositor::with_states(surface.wl_surface(), |states| {
                states
                    .data_map
                    .get::<smithay::wayland::shell::xdg::XdgToplevelSurfaceData>()
                    .and_then(|d| d.lock().ok())
                    .and_then(|attrs| attrs.parent.clone())
            });
        let parent_id = match attrs_parent {
            None => None,
            Some(p) => match self.surface_to_window.get(&p.id()).cloned() {
                Some(w) => Some(w),
                None => {
                    // unknown parent surface: ignore the request, keep old
                    tracing::debug!(
                        name: "parent_resolve_failed",
                        window_id = window_id.0,
                    );
                    return;
                }
            },
        };
        let verdict = self
            .models
            .get(&window_id)
            .map(|m| m.validate_parent(parent_id.as_ref(), &self.models));
        match verdict {
            Some(Ok(())) => {}
            Some(Err(e)) => {
                warn!(
                    name: "parent_rejected",
                    window_id = window_id.0,
                    parent_id = parent_id.map(|p| p.0.clone()).unwrap_or_default(),
                    reason = format!("{e:?}"),
                );
                return;
            }
            None => return,
        }
        let changed = self
            .models
            .get_mut(&window_id)
            .map(|m| m.set_parent(parent_id.clone()))
            .unwrap_or(false);
        if changed {
            info!(
                name: "toplevel_parent_changed",
                window_id = window_id.0,
                parent_id = parent_id.as_ref().map(|parent| parent.0.as_str()),
            );
            self.sync_suspension(&window_id);
            self.callbacks
                .on_window_parent_changed(window_id.0.clone(), parent_id.map(|p| p.0.clone()));
            self.presentation_attempts.remove(&window_id);
            self.failed_presentation_revisions.remove(&window_id);
            self.reconcile_presentation(&window_id);
        }
    }

    fn app_id_changed(&mut self, surface: ToplevelSurface) {
        if let Some(id) = self
            .surface_to_window
            .get(&surface.wl_surface().id())
            .cloned()
        {
            self.refresh_app_id(&id);
        }
    }

    fn title_changed(&mut self, surface: ToplevelSurface) {
        let Some(window_id) = self
            .surface_to_window
            .get(&surface.wl_surface().id())
            .cloned()
        else {
            return;
        };
        let title = smithay::wayland::compositor::with_states(surface.wl_surface(), |states| {
            states
                .data_map
                .get::<smithay::wayland::shell::xdg::XdgToplevelSurfaceData>()
                .and_then(|d| d.lock().ok())
                .and_then(|attrs| attrs.title.clone())
                .unwrap_or_default()
        });
        let changed = self
            .models
            .get_mut(&window_id)
            .map(|m| m.set_title(title.clone()))
            .unwrap_or(false);
        if !changed {
            return;
        }
        if self
            .metadata_updates
            .changed(window_id.clone(), Instant::now())
        {
            self.publish_window_metadata(&window_id);
        }
    }

    fn ack_configure(&mut self, surface: WlSurface, _configure: Configure) {
        let Some(window_id) = self.surface_to_window.get(&surface.id()).cloned() else {
            return;
        };
        if let Some(model) = self.models.get_mut(&window_id) {
            model.on_configure_acked();
        }
    }

    fn new_popup(&mut self, surface: PopupSurface, positioner: PositionerState) {
        // track first (renders + grab bookkeeping depend on it)
        if let Err(e) = self
            .popup_manager
            .track_popup(smithay::desktop::PopupKind::Xdg(surface.clone()))
        {
            warn!(name: "popup_track_failed", detail = format!("{e:?}"));
        }
        let window_id = self.owning_window(surface.wl_surface());
        let geometry = self.constrain_popup(&surface, positioner);
        surface.with_pending_state(|s| s.geometry = geometry);
        if let Err(e) = surface.send_configure() {
            warn!(name: "popup_configure_failed", detail = format!("{e}"));
        }
        info!(
            name: "popup_configured",
            window_id = window_id.map(|w| w.0).unwrap_or_default(),
            x = geometry.loc.x,
            y = geometry.loc.y,
            w = geometry.size.w,
            h = geometry.size.h,
        );
    }

    fn grab(
        &mut self,
        surface: PopupSurface,
        _seat: smithay::reexports::wayland_server::protocol::wl_seat::WlSeat,
        serial: Serial,
    ) {
        let kind = smithay::desktop::PopupKind::Xdg(surface);
        let Ok(root) = smithay::desktop::find_popup_root_surface(&kind) else {
            warn!(name: "popup_grab_failed", detail = "no popup root");
            return;
        };
        let seat = self.seat.clone();
        match self
            .popup_manager
            .grab_popup::<CoreState>(root, kind, &seat, serial)
        {
            Ok(mut grab) => {
                if let Some(keyboard) = seat.get_keyboard() {
                    if keyboard.is_grabbed()
                        && !(keyboard.has_grab(serial)
                            || keyboard.has_grab(grab.previous_serial().unwrap_or(serial)))
                    {
                        grab.ungrab(PopupUngrabStrategy::All);
                        warn!(name: "popup_grab_failed", detail = "keyboard already grabbed");
                        return;
                    }
                    keyboard.set_focus(self, grab.current_grab(), serial);
                    keyboard.set_grab(self, PopupKeyboardGrab::new(&grab), serial);
                }
                if let Some(pointer) = seat.get_pointer() {
                    if pointer.is_grabbed()
                        && !(pointer.has_grab(serial)
                            || pointer
                                .has_grab(grab.previous_serial().unwrap_or_else(|| grab.serial())))
                    {
                        grab.ungrab(PopupUngrabStrategy::All);
                        warn!(name: "popup_grab_failed", detail = "pointer already grabbed");
                        return;
                    }
                    pointer.set_grab(self, PopupPointerGrab::new(&grab), serial, Focus::Keep);
                }
                info!(name: "popup_grab_started", serial = u32::from(serial));
                self.popup_grab = Some(grab);
            }
            Err(e) => {
                warn!(name: "popup_grab_failed", detail = format!("{e:?}"));
            }
        }
    }

    fn reposition_request(
        &mut self,
        surface: PopupSurface,
        positioner: PositionerState,
        _token: u32,
    ) {
        let geometry = self.constrain_popup(&surface, positioner);
        surface.with_pending_state(|s| s.geometry = geometry);
        let _ = surface.send_configure();
        let window_id = self.owning_window(surface.wl_surface());
        tracing::debug!(
            name: "popup_configured",
            window_id = window_id.map(|w| w.0).unwrap_or_default(),
            x = geometry.loc.x,
            y = geometry.loc.y,
            w = geometry.size.w,
            h = geometry.size.h,
        );
    }

    fn move_request(
        &mut self,
        surface: ToplevelSurface,
        seat_resource: smithay::reexports::wayland_server::protocol::wl_seat::WlSeat,
        serial: Serial,
    ) {
        let Some(window_id) = self
            .surface_to_window
            .get(&surface.wl_surface().id())
            .cloned()
        else {
            return;
        };
        if !self.is_embedded(&window_id) {
            return;
        }
        let Some(seat) = Seat::<CoreState>::from_resource(&seat_resource) else {
            return;
        };
        let Some(pointer) = seat.get_pointer() else {
            return;
        };
        if !pointer.has_grab(serial) {
            warn!(
                name: "embedded_toplevel_move_rejected",
                window_id = window_id.0,
                reason = "invalid_serial",
            );
            return;
        }
        let Some(start_data) = pointer.grab_start_data() else {
            return;
        };
        if !start_data
            .focus
            .as_ref()
            .is_some_and(|(focus, _)| focus.same_client_as(&surface.wl_surface().id()))
        {
            warn!(
                name: "embedded_toplevel_move_rejected",
                window_id = window_id.0,
                reason = "focus_client_mismatch",
            );
            return;
        }
        self.ensure_embedded_position(&window_id);
        let Some(start_location) = self.embedded_positions.get(&window_id).copied() else {
            return;
        };
        let root_id = self.root_window_id(&window_id);
        self.embedded_order.retain(|id| id != &window_id);
        self.embedded_order.push(window_id.clone());
        self.embedded_move = Some(crate::state::EmbeddedMove {
            window_id: window_id.clone(),
            root_id,
            start_pointer: start_data.location,
            start_location,
        });
        info!(
            name: "embedded_toplevel_move_started",
            window_id = window_id.0,
            serial = u32::from(serial),
        );
    }

    fn new_client(&mut self, _client: ShellClient) {}
}

impl XdgDialogHandler for CoreState {
    fn dialog_hint_changed(&mut self, toplevel: ToplevelSurface, hint: ToplevelDialogHint) {
        let is_modal = hint == ToplevelDialogHint::Modal;
        let Some(window_id) = self
            .surface_to_window
            .get(&toplevel.wl_surface().id())
            .cloned()
        else {
            return;
        };
        let Some(model) = self.models.get_mut(&window_id) else {
            return;
        };
        model.modal = is_modal;
        info!(
            name: "toplevel_modal_changed",
            window_id = window_id.0,
            modal = is_modal,
        );
        if is_modal && self.is_embedded(&window_id) {
            self.ensure_keyboard_focus(&window_id);
        }
    }
}

// ---------------------------------------------------------------------------
// seat handler
// ---------------------------------------------------------------------------

impl SeatHandler for CoreState {
    type KeyboardFocus = WlSurface;
    type PointerFocus = WlSurface;
    type TouchFocus = WlSurface;

    fn seat_state(&mut self) -> &mut SeatState<Self> {
        &mut self.seat_state
    }

    fn focus_changed(&mut self, seat: &Seat<Self>, focused: Option<&WlSurface>) {
        // The keyboard lock is held by Smithay here. Use the supplied surface,
        // never query keyboard.current_focus() from this callback.
        self.sync_toplevel_activation(focused);
        // wl_data_device selection offers are scoped to the seat's focused
        // client. Without this, Android clipboard text is stored but never
        // offered to foot/Chromium, so Ctrl+V has nothing to request.
        let clipboard_client = focused.and_then(|surface| self.dh.get_client(surface.id()).ok());
        set_data_device_focus::<CoreState>(&self.dh, seat, clipboard_client.clone());
        smithay::wayland::selection::primary_selection::set_primary_focus::<CoreState>(
            &self.dh,
            seat,
            clipboard_client,
        );
        match focused {
            Some(s) => {
                if let Some(window) = self.surface_to_window.get(&s.id()) {
                    info!(name: "seat_focus", window_id = window.0, focused = true);
                }
            }
            None => {
                info!(name: "seat_focus", window_id = "", focused = false);
            }
        }
    }

    fn cursor_image(
        &mut self,
        _seat: &Seat<Self>,
        _image: smithay::input::pointer::CursorImageStatus,
    ) {
    }
}

impl smithay::wayland::pointer_constraints::PointerConstraintsHandler for CoreState {}

// ---------------------------------------------------------------------------
// output handler
// ---------------------------------------------------------------------------

impl OutputHandler for CoreState {}

// ---------------------------------------------------------------------------
// linux-dmabuf handler
// ---------------------------------------------------------------------------

impl smithay::wayland::dmabuf::DmabufHandler for CoreState {
    fn dmabuf_state(&mut self) -> &mut smithay::wayland::dmabuf::DmabufState {
        &mut self.dmabuf_state
    }

    fn dmabuf_imported(
        &mut self,
        _global: &smithay::wayland::dmabuf::DmabufGlobal,
        dmabuf: smithay::backend::allocator::dmabuf::Dmabuf,
        notifier: smithay::wayland::dmabuf::ImportNotifier,
    ) {
        let fourcc = dmabuf.format().code as u32;
        let modifier = u64::from(dmabuf.format().modifier);
        let planes = dmabuf.num_planes();
        let Some(backend) = self.backend.as_mut() else {
            tracing::warn!(
                name: "dmabuf_import_failed",
                fourcc = fourcc,
                modifier = modifier,
                error_code = 6001,
                reason = "no render backend",
            );
            notifier.failed();
            return;
        };
        // importer selection: L2 (EGLImage) first, then L1 (CPU mapper).
        // Both must succeed at creation or the buffer is rejected.
        let l2_ok = backend
            .import_formats()
            .contains(&buffer_bridge::FormatInfo::new(fourcc, modifier));
        let imported = if l2_ok {
            backend.test_import_dmabuf(&dmabuf).is_ok()
        } else {
            backend.test_map_dmabuf(&dmabuf).is_ok()
        };
        if imported {
            tracing::debug!(
                name: "dmabuf_buffer_created",
                fourcc = fourcc,
                modifier = modifier,
                planes = planes,
                path = if l2_ok { "L2" } else { "L1" },
            );
            // accept: the client gets the buffer and will use dmabuf
            match notifier.successful::<CoreState>() {
                Ok(_) => {}
                Err(_) => {
                    tracing::debug!("dmabuf_import_notifier_stale_client");
                }
            }
        } else {
            tracing::warn!(
                name: "dmabuf_import_failed",
                fourcc = fourcc,
                modifier = modifier,
                error_code = 6001,
                reason = if l2_ok {
                    "L2 EGLImage import failed"
                } else {
                    "L1 CPU mapper validation failed"
                },
            );
            // reject: the client (Mesa WSI) falls back to shm
            notifier.failed();
        }
    }
}
