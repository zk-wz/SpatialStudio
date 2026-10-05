//! Consume only the bounded presentation preference from the verified same-UID Wayland peer.
use crate::state::CoreState;
use runtime_ipc::WindowId;
use smithay::output::{Mode, Scale};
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
    pub(crate) fn ui_scale(&self, id: &WindowId) -> UiScale {
        self.window_ui_scales
            .get(&self.root_window_id(id))
            .copied()
            .unwrap_or_default()
    }

    pub(crate) fn initialize_ui_scale(&mut self, id: &WindowId, pid: u32) {
        let requested = peer_scale(pid);
        if let Some(scale) = requested {
            self.window_ui_scales.insert(id.clone(), scale);
        }
        let scale = requested.unwrap_or_default();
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
        tracing::info!(name: "window_ui_scale", window_id = id.0, factor = scale.factor(), managed = requested.is_some(), buffer_scale = self.ui_buffer_scale);
    }
}
