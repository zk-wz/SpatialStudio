//! Explicit, bounded PRIMARY read. The compositor only sends the offer; pipe IO is off-thread.
use super::state::CoreState;
use crate::selection_transfer::read_text;
use runtime_ipc::WindowId;
use std::os::fd::{AsRawFd, FromRawFd, OwnedFd};
use std::sync::{
    atomic::{AtomicBool, Ordering},
    mpsc::Sender,
};

static READING: AtomicBool = AtomicBool::new(false);

impl CoreState {
    pub(crate) fn read_primary_selection(
        &mut self,
        window_id: WindowId,
        reply: Sender<Option<String>>,
    ) {
        let source = self
            .primary_selection
            .as_ref()
            .filter(|(owner, _)| owner == &window_id)
            .map(|(_, source)| source.clone());
        let Some(source) = source else {
            let _ = reply.send(None);
            return;
        };
        let focused = self
            .seat
            .get_keyboard()
            .and_then(|keyboard| keyboard.current_focus())
            .and_then(|surface| self.owning_window(&surface));
        if focused.as_ref() != Some(&window_id) || READING.swap(true, Ordering::AcqRel) {
            let _ = reply.send(None);
            return;
        }
        let mime = ["text/plain;charset=utf-8", "text/plain", "UTF8_STRING"]
            .into_iter()
            .find(|candidate| source.mime_types().iter().any(|have| have == candidate));
        let mut fds = [0; 2];
        if mime.is_none()
            || unsafe { libc::pipe2(fds.as_mut_ptr(), libc::O_CLOEXEC | libc::O_NONBLOCK) } != 0
        {
            READING.store(false, Ordering::Release);
            let _ = reply.send(None);
            return;
        }
        let rx = unsafe { OwnedFd::from_raw_fd(fds[0]) };
        let tx = unsafe { OwnedFd::from_raw_fd(fds[1]) };
        // The guest may use a blocking writer; only our read end needs O_NONBLOCK.
        unsafe {
            libc::fcntl(tx.as_raw_fd(), libc::F_SETFL, 0);
        }
        source.send(mime.unwrap().to_string(), tx);
        let outcome = std::thread::Builder::new()
            .name("primary-selection".into())
            .spawn(move || {
                let result = read_text(&rx);
                READING.store(false, Ordering::Release);
                let _ = reply.send(result);
            });
        if outcome.is_err() {
            READING.store(false, Ordering::Release);
        }
    }
}
