//! wayland-core: the host-side Smithay compositor (Phase 3 CPU-correctness
//! baseline).
//!
//! Responsibilities: Wayland socket + globals (compositor/shm/xdg/seat/
//! output), window-model lifecycle, input injection, frame callbacks, and
//! rendering through [`host_renderer::RenderBackend`]. All of it runs on one
//! dedicated compositor thread inside a calloop loop.
//!
//! Explicitly NOT here: Android/PICO specifics (those live in `native-bridge`
//! via the [`CompositorCallbacks`] trait and the control channel).

mod callbacks;
mod clipboard;
mod close;
mod config;
mod control;
mod dnd;
mod handlers;
mod input;
mod metadata_updates;
mod peer_process;
mod presentation;
mod primary_selection;
mod run;
mod selection_transfer;
mod state;
mod stop_barrier;
mod ui_scale;

pub use callbacks::CompositorCallbacks;
pub use config::CompositorConfig;
pub use control::{ControlMsg, StartResult};
pub use input::{InputEvent, PointerAxisSource};

use std::sync::Arc;
use std::time::Duration;

use calloop::LoopSignal;
use thiserror::Error;

/// Handle to a running compositor: control channel + stop signal.
pub struct CompositorHandle {
    control: calloop::channel::Sender<ControlMsg>,
    signal: LoopSignal,
    join: std::thread::JoinHandle<()>,
}

#[derive(Debug, Error)]
pub enum StartError {
    #[error("socket path is not absolute or missing parent dir: {0}")]
    BadSocketPath(String),
    #[error("compositor thread did not report readiness within 5s")]
    ReadyTimeout,
    #[error("compositor thread panicked or exited early")]
    ThreadExited,
}

/// Start the compositor on a dedicated thread.
///
/// Blocks until the Wayland socket is bound and EGL is initialized (or 5s
/// timeout). The socket path must be an absolute path inside the runtime dir
pub fn start(
    config: CompositorConfig,
    vm: std::sync::Arc<jni::JavaVM>,
    callbacks: Arc<dyn CompositorCallbacks>,
) -> Result<CompositorHandle, StartError> {
    let (ready_tx, ready_rx) = std::sync::mpsc::channel::<Result<StartResult, StartError>>();
    let config_for_thread = config.clone();
    let builder = std::thread::Builder::new().name("spatial-compositor".into());
    let join = builder
        .spawn(move || {
            run::run(config_for_thread, vm, callbacks, ready_tx);
        })
        .map_err(|_| StartError::ThreadExited)?;

    match ready_rx.recv_timeout(Duration::from_secs(5)) {
        Ok(Ok(result)) => Ok(CompositorHandle {
            control: result.control,
            signal: result.signal,
            join,
        }),
        Ok(Err(e)) => {
            let _ = join.join();
            Err(e)
        }
        Err(_) => Err(StartError::ReadyTimeout),
    }
}

impl CompositorHandle {
    /// Non-blocking ordered control send; a closed receiver rejects the message.
    pub fn send(&self, msg: ControlMsg) {
        let _ = self.control.send(msg);
    }

    /// Clone the channel for a bounded request whose cleanup must target this exact instance.
    pub fn control_sender(&self) -> calloop::channel::Sender<ControlMsg> {
        self.control.clone()
    }

    /// Request shutdown and join the compositor thread.
    pub fn stop(self) {
        let _ = self.control.send(ControlMsg::Stop);
        self.signal.stop();
        let _ = self.join.join();
    }
}
