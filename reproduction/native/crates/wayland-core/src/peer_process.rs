//! Kernel-held identity of the same-UID socket peer. No PID/name-based killing.
use std::os::fd::{AsRawFd, FromRawFd, OwnedFd};
use std::os::unix::net::UnixStream;

#[derive(Debug)]
pub(crate) struct PeerProcess(OwnedFd);

impl PeerProcess {
    pub(crate) fn from_socket(stream: &UnixStream, pid: Option<u32>) -> Option<Self> {
        if pid.is_none_or(|p| p <= 1 || p == std::process::id()) {
            return None;
        }
        // Linux 6.6 UAPI SO_PEERPIDFD. It pins the socket's actual peer,
        // unlike opening a numeric PID after the original process exited.
        let mut fd: libc::c_int = -1;
        let mut len = std::mem::size_of_val(&fd) as libc::socklen_t;
        let result = unsafe {
            libc::getsockopt(
                stream.as_raw_fd(),
                libc::SOL_SOCKET,
                77,
                &mut fd as *mut _ as *mut libc::c_void,
                &mut len,
            )
        };
        if result != 0 || fd < 0 {
            return None;
        }
        Some(Self(unsafe { OwnedFd::from_raw_fd(fd) }))
    }

    pub(crate) fn signal(&self, signal: i32) -> std::io::Result<()> {
        let result = unsafe {
            libc::syscall(
                libc::SYS_pidfd_send_signal,
                self.0.as_raw_fd(),
                signal,
                std::ptr::null::<libc::siginfo_t>(),
                0u32,
            )
        };
        if result == 0 {
            Ok(())
        } else {
            Err(std::io::Error::last_os_error())
        }
    }

    pub(crate) fn exited(&self) -> bool {
        let mut poll = libc::pollfd {
            fd: self.0.as_raw_fd(),
            events: libc::POLLIN,
            revents: 0,
        };
        unsafe { libc::poll(&mut poll, 1, 0) > 0 && poll.revents & libc::POLLIN != 0 }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Read;
    #[test]
    fn peer_identity_targets_only_socket_owner_and_observes_exit() {
        let (parent, child) = UnixStream::pair().unwrap();
        // Socketpair peer is the creator, not a later fork: self-targeting must be refused.
        assert!(PeerProcess::from_socket(&parent, Some(std::process::id())).is_none());
        assert!(PeerProcess::from_socket(&parent, None).is_none());
        drop(child);
        // Test the kernel identity/exit contract against a real connecting child.
        let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
            .ancestors()
            .find(|root| root.join("native/Cargo.toml").is_file())
            .unwrap()
            .join(format!("tmp/peer-process-test-{}.sock", std::process::id()));
        std::fs::create_dir_all(path.parent().unwrap()).unwrap();
        let _ = std::fs::remove_file(&path);
        let listener = std::os::unix::net::UnixListener::bind(&path).unwrap();
        let mut child = std::process::Command::new("python3").arg("-c")
            .arg("import socket,sys,time; s=socket.socket(socket.AF_UNIX);s.connect(sys.argv[1]);s.send(b'x');time.sleep(30)")
            .arg(&path).spawn().unwrap();
        let (mut stream, _) = listener.accept().unwrap();
        let mut ready = [0];
        stream.read_exact(&mut ready).unwrap();
        let peer = PeerProcess::from_socket(&stream, Some(child.id()));
        if let Some(peer) = peer {
            assert!(!peer.exited());
            peer.signal(libc::SIGKILL).unwrap();
            child.wait().unwrap();
            assert!(peer.exited());
        } else {
            child.kill().unwrap();
            child.wait().unwrap();
            std::fs::remove_file(path).unwrap();
            panic!(
                "SO_PEERPIDFD is unavailable: this host cannot verify the peer identity contract"
            );
        }
        std::fs::remove_file(path).unwrap();
    }
}
