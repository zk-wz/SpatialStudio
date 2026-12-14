//! Consume only the bounded presentation preference from the verified same-UID Wayland peer.
use crate::state::{ClientState, CoreState};
use runtime_ipc::WindowId;
use smithay::output::{Mode, Scale};
use smithay::reexports::wayland_server::protocol::wl_surface::WlSurface;
use smithay::reexports::wayland_server::Resource;
use smithay::wayland::compositor::{SurfaceData, TraversalAction};
use smithay::wayland::fractional_scale::{with_fractional_scale, FractionalScaleHandler};
use std::io::Read;
use window_model::UiScale;

fn peer_scale(pid: u32) -> Option<UiScale> {
    if pid == 0 {
        return None;
    }
    let mut bytes = Vec::new();
    let result = std::fs::File::open(format!("/proc/{pid}/environ"))
        .and_then(|file| file.take(65537).read_to_end(&mut bytes));
    if result.is_err() || bytes.len() > 65536 {
        tracing::warn!(name: "ui_scale_peer_unavailable", pid);
        return None;
    }
    // Never log/persist the environment or unrelated values.
    UiScale::requested_from_environment(&bytes)
}

impl CoreState {
    fn preferred_surface_scale(&self, surface: &WlSurface) -> UiScale {
        if let Some(id) = self.owning_window(surface) {
            return self.ui_scale(&id);
        }
        self.dh
            .get_client(surface.id())
            .ok()
            .and_then(|client| client.get_data::<ClientState>().and_then(|state| state.pid))
            .and_then(peer_scale)
            .unwrap_or_default()
    }

    pub(crate) fn update_surface_output(
        &self,
        surface: &WlSurface,
        mapped: bool,
        owner: Option<&WindowId>,
    ) {
        fn is_mapped(states: &SurfaceData, parent_mapped: bool) -> bool {
            parent_mapped
                && states
                    .data_map
                    .get::<smithay::backend::renderer::utils::RendererSurfaceStateUserData>()
                    .is_some_and(|state| state.lock().unwrap().buffer().is_some())
        }
        // A synchronized child's state becomes current at its parent's commit.
        // Null/destroyed parents unmap descendants even if their buffers survive.
        let scale = owner
            .map(|id| self.ui_scale(id))
            .unwrap_or_else(|| self.preferred_surface_scale(surface));
        smithay::wayland::compositor::with_surface_tree_upward(
            surface,
            mapped,
            |_, states, parent_mapped| {
                TraversalAction::DoChildren(is_mapped(states, *parent_mapped))
            },
            |child, states, parent_mapped| {
                if is_mapped(states, *parent_mapped) {
                    with_fractional_scale(states, |fractional| {
                        fractional.set_preferred_scale(scale.factor());
                    });
                    self.output.enter(child);
                } else {
                    self.output.leave(child);
                }
            },
            |_, _, _| true,
        );
    }

    pub(crate) fn ui_scale(&self, id: &WindowId) -> UiScale {
        self.window_ui_scales
            .get(self.root_window_ref(id))
            .copied()
            .unwrap_or_default()
    }

    pub(crate) fn initialize_ui_scale(&mut self, id: &WindowId, pid: u32) {
        let requested = peer_scale(pid);
        if let Some(scale) = requested {
            self.window_ui_scales.insert(id.clone(), scale);
        }
        let scale = requested.unwrap_or_default();
        self.prepare_output_scale(scale);
        tracing::info!(name: "window_ui_scale", window_id = id.0, factor = scale.factor(), managed = requested.is_some(), buffer_scale = self.ui_buffer_scale);
    }

    /// Advertise the density before the client binds wl_output and creates its EGL surface.
    /// Changing it only at get_toplevel races toolkit initialization: Qt can allocate
    /// HiDPI buffers while its wl_surface still has the previously advertised scale.
    pub(crate) fn prepare_client_output(&mut self, pid: u32) {
        self.prepare_output_scale(peer_scale(pid).unwrap_or_default());
    }

    fn prepare_output_scale(&mut self, scale: UiScale) {
        let buffer_scale = scale.factor().ceil() as i32;
        // Keep the virtual desktop logical dimensions constant. Older GTK needs integer
        // HiDPI buffers; fractional presentation samples those down instead of up.
        if buffer_scale > self.ui_buffer_scale {
            self.ui_buffer_scale = buffer_scale;
            self.output.change_current_state(
                Some(Mode {
                    size: (
                        self.config.window_width * buffer_scale,
                        self.config.window_height * buffer_scale,
                    )
                        .into(),
                    refresh: 60000,
                }),
                None,
                Some(Scale::Integer(buffer_scale)),
                None,
            );
        }
    }
}

impl FractionalScaleHandler for CoreState {
    fn new_fractional_scale(&mut self, surface: WlSurface) {
        let scale = self.preferred_surface_scale(&surface);
        smithay::wayland::compositor::with_states(&surface, |states| {
            with_fractional_scale(states, |fractional| {
                fractional.set_preferred_scale(scale.factor());
            });
        });
    }
}

smithay::delegate_fractional_scale!(CoreState);
