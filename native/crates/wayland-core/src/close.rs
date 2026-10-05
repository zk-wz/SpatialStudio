//! CloseTicket: close-convergence bookkeeping that outlives the ToplevelModel.
//!
//! Normal xdg close requests never create a ticket: clients may keep save
//! dialogs open indefinitely. Tickets drain resources after guest destruction
//! or terminal teardown, independently of model/container lifetime. Explicit
//! process stopping uses the authenticated socket peer's pidfd and its own
//! pending-stop list, which survives Wayland disconnection and ticket removal.
//!
//! Terminology (no "close ack" exists in the protocol):
//! - `normal_close_requested`: xdg close, without a terminal ticket;
//! - `close_requested`: terminal model/resource convergence;
//! - `client_converged`: the client destroyed the toplevel/surface or its
//!   connection died;
//! - `close_escalated`: a grace deadline passed and a forcing action ran.

use std::time::Instant;

use smithay::reexports::wayland_server::backend::ClientId;
use smithay::reexports::wayland_server::protocol::wl_buffer::WlBuffer;
use smithay::reexports::wayland_server::Resource;
use window_model::CloseInitiator;
pub use window_model::{EscalationStage, EscalationTimer, TicketAction};

/// Close-convergence ticket. The map key (WindowId) identifies the ticket;
/// the struct carries only what the sweep needs. The timing contract lives in
/// [`EscalationTimer`] (window-model, host-unit-testable).
#[derive(Debug)]
pub struct CloseTicket {
    pub initiator: CloseInitiator,
    pub requested_at: Instant,
    pub timer: EscalationTimer,
    pub client_id: ClientId,
    pub launch_id: Option<String>,
    pub surface_gone: bool,
    pub renderer_drained: bool,
    pub client_converged: bool,
}

impl CloseTicket {
    pub fn new(
        initiator: CloseInitiator,
        client_id: ClientId,
        launch_id: Option<String>,
        now: Instant,
        client_grace_ms: Option<u64>,
    ) -> Self {
        CloseTicket {
            initiator,
            requested_at: now,
            timer: EscalationTimer::new(now, client_grace_ms),
            client_id,
            launch_id,
            surface_gone: false,
            renderer_drained: false,
            client_converged: false,
        }
    }

    /// Current ladder position.
    pub fn escalation_stage(&self) -> EscalationStage {
        self.timer.stage
    }

    /// Advance the escalation ladder; returns the action to take, if any.
    pub fn tick(&mut self, now: Instant, process_grace_ms: u64) -> TicketAction {
        self.timer
            .tick(now, process_grace_ms, self.client_converged)
    }

    /// Fully resolved: the guest side went away AND the container side is
    /// gone AND the renderer drained (or will never drain).
    pub fn is_complete(&self) -> bool {
        self.client_converged && self.surface_gone && self.renderer_drained
    }
}

/// Release the buffers a closing window owned: backend-drained entries, each
/// exactly once. Buffer lifecycle is smithay's (`on_commit_buffer_handler`):
/// the per-surface state releases replaced buffers on replacement and the
/// last one at surface destruction, so only the renderer drain leftovers
/// need explicit release here.
pub(crate) fn release_window_buffers(drained: Vec<WlBuffer>) {
    for buf in drained {
        if buf.is_alive() {
            buf.release();
        }
    }
}
