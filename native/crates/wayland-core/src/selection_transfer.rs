//! Bounded, strict UTF-8 selection transfers; callable from a worker only.
use std::os::fd::{AsRawFd, OwnedFd};
use std::time::{Duration, Instant};

pub(crate) fn read_text(fd: &OwnedFd) -> Option<String> {
    let deadline = Instant::now() + Duration::from_millis(1500);
    let mut bytes = Vec::new();
    let mut buffer = [0u8; 4096];
    while Instant::now() < deadline {
        let count = unsafe { libc::read(fd.as_raw_fd(), buffer.as_mut_ptr().cast(), buffer.len()) };
        if count == 0 {
            return String::from_utf8(bytes).ok();
        }
        if count > 0 {
            if bytes.len() + count as usize > 64 * 1024 {
                return None;
            }
            bytes.extend_from_slice(&buffer[..count as usize]);
            continue;
        }
        let error = std::io::Error::last_os_error();
        if error.kind() == std::io::ErrorKind::Interrupted {
            continue;
        }
        if error.kind() != std::io::ErrorKind::WouldBlock {
            return None;
        }
        let mut poll = libc::pollfd {
            fd: fd.as_raw_fd(),
            events: libc::POLLIN,
            revents: 0,
        };
        unsafe {
            libc::poll(&mut poll, 1, 50);
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use std::os::unix::net::UnixStream;

    #[test]
    fn waits_for_complete_utf8_and_eof() {
        let (rx, mut tx) = UnixStream::pair().unwrap();
        rx.set_nonblocking(true).unwrap();
        let writer = std::thread::spawn(move || {
            tx.write_all(&[0xe4, 0xbd]).unwrap();
            std::thread::sleep(Duration::from_millis(20));
            tx.write_all(&[0xa0, b'!']).unwrap();
        });
        assert_eq!(read_text(&rx.into()), Some("你!".to_string()));
        writer.join().unwrap();
    }

    #[test]
    fn refuses_invalid_utf8_and_oversized_transfers() {
        for bytes in [vec![0xff, 0xfe], vec![b'x'; 64 * 1024 + 1]] {
            let (rx, mut tx) = UnixStream::pair().unwrap();
            rx.set_nonblocking(true).unwrap();
            let writer = std::thread::spawn(move || {
                let _ = tx.write_all(&bytes);
            });
            assert_eq!(read_text(&rx.into()), None);
            writer.join().unwrap();
        }
    }

    #[test]
    fn unfinished_transfer_has_a_deadline() {
        let (rx, _tx) = UnixStream::pair().unwrap();
        rx.set_nonblocking(true).unwrap();
        let start = Instant::now();
        assert_eq!(read_text(&rx.into()), None);
        assert!(start.elapsed() >= Duration::from_millis(1500));
        assert!(start.elapsed() < Duration::from_secs(3));
    }
}
