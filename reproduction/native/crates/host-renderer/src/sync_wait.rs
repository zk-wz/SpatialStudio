//! Bounded Linux synchronization calls. Errors never grant CPU access.

use std::io;
use std::os::fd::RawFd;
use std::time::{Duration, Instant};

pub(crate) const WAIT_BUDGET: Duration = Duration::from_millis(5);
const MAX_ATTEMPTS: u32 = 8;

#[derive(Debug, Clone, Copy)]
pub(crate) struct PollWait {
    pub result: &'static str,
    pub rc: i32,
    pub revents: i16,
    pub errno: i32,
    pub attempts: u32,
}

impl PollWait {
    pub fn ready(self) -> bool {
        self.result == "ready"
    }
}

fn classify_poll(rc: i32, revents: i16, errno: i32, attempts: u32) -> PollWait {
    let result = if rc < 0 {
        "poll_failed"
    } else if rc == 0 {
        "timeout"
    } else if revents & libc::POLLNVAL != 0 {
        "invalid_fd"
    } else if revents & libc::POLLERR != 0 {
        "fence_error"
    } else if revents & libc::POLLHUP != 0 {
        "fence_hangup"
    } else if revents & (libc::POLLIN | libc::POLLOUT) != 0 {
        "ready"
    } else {
        "unexpected_event"
    };
    PollWait {
        result,
        rc,
        revents,
        errno,
        attempts,
    }
}

pub(crate) fn poll_fd(fd: RawFd, events: i16) -> PollWait {
    let started = Instant::now();
    for attempts in 1..=MAX_ATTEMPTS {
        let remaining = WAIT_BUDGET.saturating_sub(started.elapsed());
        // Round down: retries must not acquire a fresh 5ms budget.
        let timeout = remaining.as_millis() as i32;
        let mut pfd = libc::pollfd {
            fd,
            events,
            revents: 0,
        };
        // SAFETY: pfd is valid for one entry and fd is borrowed by the caller.
        let rc = unsafe { libc::poll(&mut pfd, 1, timeout) };
        // Capture errno before closing an exported descriptor or logging.
        let errno = if rc < 0 {
            io::Error::last_os_error().raw_os_error().unwrap_or(0)
        } else {
            0
        };
        if rc < 0
            && errno == libc::EINTR
            && attempts < MAX_ATTEMPTS
            && started.elapsed() < WAIT_BUDGET
        {
            continue;
        }
        return classify_poll(rc, pfd.revents, errno, attempts);
    }
    unreachable!("the final poll attempt always returns")
}

/// Restart transient cache-sync failures within a fixed time/attempt budget.
/// The caller must abort CPU access if this still returns an error.
pub(crate) fn retry_sync(mut call: impl FnMut() -> io::Result<()>) -> (io::Result<()>, u32) {
    let started = Instant::now();
    for attempts in 1..=MAX_ATTEMPTS {
        match call() {
            Ok(()) => return (Ok(()), attempts),
            Err(error) => {
                let transient = matches!(error.raw_os_error(), Some(libc::EINTR | libc::EAGAIN));
                if transient && attempts < MAX_ATTEMPTS && started.elapsed() < WAIT_BUDGET {
                    continue;
                }
                return (Err(error), attempts);
            }
        }
    }
    unreachable!("the final sync attempt always returns")
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use std::os::fd::AsRawFd;
    use std::os::unix::net::UnixStream;

    #[test]
    fn real_pending_fd_times_out_without_granting_access() {
        let (reader, _writer) = UnixStream::pair().unwrap();
        let wait = poll_fd(reader.as_raw_fd(), libc::POLLIN);
        assert_eq!(wait.result, "timeout");
        assert_eq!(wait.rc, 0);
        assert!(!wait.ready());
    }

    #[test]
    fn real_readable_fd_grants_access() {
        let (reader, mut writer) = UnixStream::pair().unwrap();
        writer.write_all(b"x").unwrap();
        assert!(poll_fd(reader.as_raw_fd(), libc::POLLIN).ready());
    }

    #[test]
    fn real_hangup_and_invalid_fd_do_not_grant_access() {
        let (reader, writer) = UnixStream::pair().unwrap();
        drop(writer);
        assert_eq!(
            poll_fd(reader.as_raw_fd(), libc::POLLIN).result,
            "fence_hangup"
        );
        let invalid = poll_fd(i32::MAX, libc::POLLIN);
        assert_eq!(invalid.result, "invalid_fd");
        assert_eq!(invalid.revents & libc::POLLNVAL, libc::POLLNVAL);
        assert_eq!(invalid.attempts, 1);
    }

    #[test]
    fn readable_fence_with_error_is_rejected() {
        assert!(!classify_poll(1, libc::POLLIN | libc::POLLERR, 0, 1).ready());
        let failed = classify_poll(-1, 0, libc::EBADF, 1);
        assert_eq!(failed.result, "poll_failed");
        assert_eq!(failed.errno, libc::EBADF);
    }

    #[test]
    fn interrupted_and_busy_sync_are_restarted() {
        let mut errors = [libc::EINTR, libc::EAGAIN].into_iter();
        let (result, attempts) = retry_sync(|| match errors.next() {
            Some(errno) => Err(io::Error::from_raw_os_error(errno)),
            None => Ok(()),
        });
        assert!(result.is_ok());
        assert_eq!(attempts, 3);
    }

    #[test]
    fn permanent_sync_error_is_preserved_without_retry() {
        let (result, attempts) = retry_sync(|| Err(io::Error::from_raw_os_error(libc::ENOTTY)));
        assert_eq!(result.unwrap_err().raw_os_error(), Some(libc::ENOTTY));
        assert_eq!(attempts, 1);
    }

    #[test]
    fn continuous_transient_errors_cannot_loop_forever() {
        let (result, attempts) = retry_sync(|| Err(io::Error::from_raw_os_error(libc::EAGAIN)));
        assert_eq!(result.unwrap_err().raw_os_error(), Some(libc::EAGAIN));
        assert!(attempts <= MAX_ATTEMPTS);
    }
}
