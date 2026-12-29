//! Display migration follows precise protocol parents, independent of guest lifetime.
use std::time::{Duration, Instant};

use host_renderer::{DrainState, RenderBackend, RenderError};
use runtime_ipc::WindowId;
use smithay::utils::Size;
use window_model::{Lifecycle, PresentationMode, ToplevelModel};

use crate::state::CoreState;

impl CoreState {
    fn needs_presentation(&self, id: &WindowId, model: &ToplevelModel) -> bool {
        model.presentation_pending() || (model.desired_presentation() == PresentationMode::ParentEmbedded
            && model.presentation == PresentationMode::ParentEmbedded
            && self.host_presentation_revisions.contains_key(id))
    }

    /// Existing maintenance timer retries deferred frames; it never opens another
    /// endpoint for the same revision. Failed destination frames keep the old path.
    pub(crate) fn reconcile_presentations(&mut self) {
        let ids: Vec<_> = self.models.iter()
            .filter(|(id, model)| self.needs_presentation(id, model))
            .map(|(id, _)| id.clone()).collect();
        for id in ids {
            self.reconcile_presentation(&id);
        }
        if let Some(backend) = self.backend.as_mut() {
            self.retired_target_drains.retain(|id| {
                if self.close_tickets.contains_key(id) {
                    return true;
                }
                match backend.poll_window_drain(id) {
                    DrainState::Pending => true,
                    DrainState::Drained { buffers } => {
                        crate::close::release_window_buffers(buffers);
                        false
                    }
                }
            });
        }
    }

    pub(crate) fn reconcile_presentation(&mut self, id: &WindowId) {
        let Some(previous) = self.models.get(id) else {
            return;
        };
        if !previous.presentation_requested()
            || !previous.has_buffer()
            || !previous.configure_acked()
            || matches!(
                previous.lifecycle(),
                Lifecycle::Closing { .. } | Lifecycle::Closed | Lifecycle::Failed(_)
            )
        {
            return;
        }
        let revision = previous.presentation_revision;
        let embedded = previous.desired_presentation() == PresentationMode::ParentEmbedded;
        if !self.needs_presentation(id, previous) {
            return;
        }
        if self.failed_presentation_revisions.get(id) == Some(&revision) {
            return;
        }

        if !embedded && self.host_presentation_revisions.get(id) != Some(&revision) {
            let Some(surface) = self.toplevels.get(id) else {
                return;
            };
            let (min, max) =
                smithay::wayland::compositor::with_states(surface.wl_surface(), |states| {
                    let mut cached = states
                        .cached_state
                        .get::<smithay::wayland::shell::xdg::SurfaceCachedState>();
                    (cached.current().min_size, cached.current().max_size)
                });
            let Some(geometry) = self.window_geometries.get(id) else {
                return;
            };
            let scale = self.window_ui_scales.get(id).copied().unwrap_or_default();
            self.host_presentation_revisions
                .insert(id.clone(), revision);
            let natural = (scale.pixels(geometry.size.w), scale.pixels(geometry.size.h));
            let fixed = self.callbacks.on_window_request(
                id.0.clone(),
                previous.app_id.clone(),
                previous.pid,
                None,
                natural.0,
                natural.1,
                natural,
                scale.pixels(min.w),
                scale.pixels(min.h),
                scale.pixels(max.w),
                scale.pixels(max.h),
                revision,
                false,
            );
            self.models.get_mut(id).unwrap().fixed_render_pixels = fixed.then_some(natural);
            self.publish_window_metadata(id);
            return;
        }
        let destination = if embedded {
            let Some(parent) = previous.parent_id.as_ref() else {
                return;
            };
            let root = self.root_window_id(parent);
            if root == *id
                || !self
                    .models
                    .get(&root)
                    .is_some_and(|m| m.surface_ready() && m.presented())
            {
                return;
            }
            root
        } else {
            if !self.active_surface_handles.contains_key(id) {
                return;
            }
            id.clone()
        };
        let previous = previous.clone(); // rollback snapshot only for a transaction that will draw
        let old_root = self.root_window_id(id);
        let old_position = self.embedded_positions.remove(id);
        let old_order = self.embedded_order.clone();
        let old_size = self.window_sizes.get(id).copied();
        self.models.get_mut(id).unwrap().apply_presentation();
        if embedded {
            if let Some(geometry) = self.window_geometries.get(id) {
                self.window_sizes.insert(id.clone(), geometry.size);
            }
            self.ensure_embedded_position(id);
            self.refresh_embedded_root_capacity(&destination, Some(id));
        } else {
            self.embedded_order.retain(|child| child != id);
            if let Some((w, h)) = self.render_surface_sizes.get(id).copied() {
                let scale = self.ui_scale(id);
                self.window_sizes
                    .insert(id.clone(), Size::from((scale.logical(w), scale.logical(h))));
            }
        }
        let since = *self
            .presentation_attempts
            .entry(id.clone())
            .or_insert_with(Instant::now);
        let result = self.render_tree(&destination);
        if let Err(error) = result {
            // No destination frame: keep the original renderer/input ownership.
            self.models.insert(id.clone(), previous);
            self.embedded_positions.remove(id);
            if let Some(position) = old_position {
                self.embedded_positions.insert(id.clone(), position);
            }
            self.embedded_order = old_order;
            match old_size {
                Some(size) => {
                    self.window_sizes.insert(id.clone(), size);
                }
                None => {
                    self.window_sizes.remove(id);
                }
            }
            self.pending_renders.remove(&destination);
            if !matches!(error, RenderError::FrameDeferred(_))
                || since.elapsed() >= Duration::from_secs(1)
            {
                self.failed_presentation_revisions
                    .insert(id.clone(), revision);
                tracing::warn!(name: "presentation_migration_failed", window_id = id.0,
                    revision, detail = format!("{error}"));
            }
            return;
        }
        self.presentation_attempts.remove(id);
        self.mark_group_presented(&destination);
        if embedded {
            self.host_presentation_revisions.remove(id);
            // Retire the EGL target now, independently of delayed Activity teardown.
            // Its fence drains on the existing timer; guest buffers and identity stay live.
            if let Some(handle) = self.active_surface_handles.remove(id) {
                if let Some(backend) = self.backend.as_mut() {
                    backend.detach(id, handle);
                }
                self.retired_target_drains.insert(id.clone());
            }
        } else {
            self.send_resize_configure(id, false);
        }
        if old_root != destination && self.models.contains_key(&old_root) && old_root != *id {
            self.refresh_embedded_root_capacity(&old_root, None);
            self.render_current(&old_root);
        }
        self.sync_suspension(id);
        self.cancel_drag_for_window(id);
        self.ensure_keyboard_focus(id);
        // Callback order preserves the rendered frame before retiring any old Activity.
        self.callbacks
            .on_window_presentation_changed(id.0.clone(), embedded, revision);
        tracing::info!(name: "presentation_migrated", window_id = id.0, revision,
            embedded, old_root = old_root.0, root_id = destination.0);
    }
}
