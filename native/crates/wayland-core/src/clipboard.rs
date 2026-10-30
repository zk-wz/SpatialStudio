//! Immutable clipboard offers with bounded, off-compositor pipe transfers.
use std::io::{self, Write};
use std::os::fd::{AsRawFd, OwnedFd};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

pub(crate) const MAX_PNG_BYTES: usize = 16 * 1024 * 1024;

#[derive(Clone, Debug)]
pub struct ClipboardOffer {
    bytes: Arc<Vec<u8>>,
    png: bool,
    transfers: Arc<AtomicUsize>,
}

impl ClipboardOffer {
    pub(crate) fn text(text: String, transfers: Arc<AtomicUsize>) -> Self {
        Self {
            bytes: Arc::new(text.into_bytes()),
            png: false,
            transfers,
        }
    }

    pub(crate) fn png(bytes: Vec<u8>, transfers: Arc<AtomicUsize>) -> Option<Self> {
        if bytes.len() > MAX_PNG_BYTES || !bytes.starts_with(b"\x89PNG\r\n\x1a\n") {
            return None;
        }
        Some(Self {
            bytes: Arc::new(bytes),
            png: true,
            transfers,
        })
    }

    pub(crate) fn mimes(&self) -> Vec<String> {
        if self.png {
            vec!["image/png".into()]
        } else {
            vec![
                "text/plain;charset=utf-8".into(),
                "text/plain".into(),
                "UTF8_STRING".into(),
            ]
        }
    }

    pub(crate) fn send(&self, mime: &str, fd: OwnedFd) {
        if !self.mimes().iter().any(|m| m == mime) {
            return;
        }
        if self
            .transfers
            .fetch_update(Ordering::AcqRel, Ordering::Acquire, |n| {
                (n < 4).then_some(n + 1)
            })
            .is_err()
        {
            return;
        }
        let bytes = self.bytes.clone();
        let count = self.transfers.clone();
        let release_on_failure = count.clone();
        if std::thread::Builder::new()
            .name("clipboard-send".into())
            .spawn(move || {
                struct Lease(Arc<AtomicUsize>);
                impl Drop for Lease {
                    fn drop(&mut self) {
                        self.0.fetch_sub(1, Ordering::AcqRel);
                    }
                }
                let _lease = Lease(count);
                let _ = write_bounded(fd, &bytes, Duration::from_secs(5));
            })
            .is_err()
        {
            release_on_failure.fetch_sub(1, Ordering::AcqRel);
        }
    }
}

fn write_bounded(fd: OwnedFd, bytes: &[u8], timeout: Duration) -> io::Result<()> {
    let raw = fd.as_raw_fd();
    let flags = unsafe { libc::fcntl(raw, libc::F_GETFL) };
    if flags < 0 || unsafe { libc::fcntl(raw, libc::F_SETFL, flags | libc::O_NONBLOCK) } < 0 {
        return Err(io::Error::last_os_error());
    }
    let mut file = std::fs::File::from(fd);
    let deadline = Instant::now() + timeout;
    let mut offset = 0;
    while offset < bytes.len() {
        let remaining = deadline.saturating_duration_since(Instant::now());
        if remaining.is_zero() {
            return Err(io::ErrorKind::TimedOut.into());
        }
        let mut poll = libc::pollfd {
            fd: raw,
            events: libc::POLLOUT,
            revents: 0,
        };
        let ready = unsafe { libc::poll(&mut poll, 1, remaining.as_millis().clamp(1, 100) as i32) };
        if ready < 0 {
            let error = io::Error::last_os_error();
            if error.kind() == io::ErrorKind::Interrupted {
                continue;
            }
            return Err(error);
        }
        if ready == 0 {
            continue;
        }
        if poll.revents & (libc::POLLERR | libc::POLLHUP | libc::POLLNVAL) != 0 {
            return Err(io::ErrorKind::BrokenPipe.into());
        }
        match file.write(&bytes[offset..]) {
            Ok(0) => return Err(io::ErrorKind::WriteZero.into()),
            Ok(n) => offset += n,
            Err(error)
                if matches!(
                    error.kind(),
                    io::ErrorKind::WouldBlock | io::ErrorKind::Interrupted
                ) => {}
            Err(error) => return Err(error),
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Read;
    use std::os::fd::FromRawFd;

    fn pipe() -> (OwnedFd, OwnedFd) {
        let mut fds = [-1; 2];
        assert_eq!(unsafe { libc::pipe(fds.as_mut_ptr()) }, 0);
        unsafe { (OwnedFd::from_raw_fd(fds[0]), OwnedFd::from_raw_fd(fds[1])) }
    }

    #[test]
    fn transfers_large_offer_without_blocking_caller() {
        let (reader, writer) = pipe();
        let bytes = vec![37u8; 512 * 1024];
        let offer = ClipboardOffer::text(String::from_utf8(bytes.clone()).unwrap(), Arc::default());
        offer.send("text/plain", writer);
        let mut result = Vec::new();
        std::fs::File::from(reader)
            .read_to_end(&mut result)
            .unwrap();
        assert_eq!(result, bytes);
    }

    #[test]
    fn stalled_reader_has_deadline() {
        let (_reader, writer) = pipe();
        let started = Instant::now();
        let error =
            write_bounded(writer, &vec![0; 512 * 1024], Duration::from_millis(60)).unwrap_err();
        assert_eq!(error.kind(), io::ErrorKind::TimedOut);
        assert!(started.elapsed() < Duration::from_secs(1));
    }

    #[test]
    fn offers_retain_their_own_payload_and_reject_wrong_mime() {
        let budget = Arc::default();
        let old = ClipboardOffer::text("old".into(), budget);
        let (reader, writer) = pipe();
        old.send("image/png", writer);
        let mut result = Vec::new();
        std::fs::File::from(reader)
            .read_to_end(&mut result)
            .unwrap();
        assert!(result.is_empty());
        assert!(ClipboardOffer::png(vec![0; 8], Arc::default()).is_none());
    }

    #[test]
    fn old_offer_survives_a_replacement_and_budget_rejects_extra_transfer() {
        let budget = Arc::new(AtomicUsize::new(0));
        let old = ClipboardOffer::text("old".into(), budget.clone());
        let _new = ClipboardOffer::text("new".into(), budget.clone());
        let (reader, writer) = pipe();
        old.send("text/plain", writer);
        let mut result = Vec::new();
        std::fs::File::from(reader)
            .read_to_end(&mut result)
            .unwrap();
        assert_eq!(result, b"old");
        let limited = Arc::new(AtomicUsize::new(4));
        let blocked = ClipboardOffer::text("blocked".into(), limited.clone());
        let (reader, writer) = pipe();
        blocked.send("text/plain", writer);
        let mut result = Vec::new();
        std::fs::File::from(reader)
            .read_to_end(&mut result)
            .unwrap();
        assert!(result.is_empty());
        assert_eq!(limited.load(Ordering::Acquire), 4);
    }
}
