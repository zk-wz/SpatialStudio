//! The event loop is the only reaper. An outstanding TERM keeps its original
//! group leader waitable, even after the host has received the root's Exit.

use crate::exec_helpers::exec_pipe_ready;
use crate::protected_tree::ProtectedTrees;
use crate::protocol::send_message;
use runtime_ipc::{SessionCtl, RUNTIME_IPC_VERSION};
use std::collections::HashMap;
use std::fs::File;
use std::io::{self, Read};
use std::os::fd::AsRawFd;
use std::os::unix::net::UnixStream;
use std::time::{Duration, Instant};

const TERM_GRACE: Duration = Duration::from_secs(2);

struct Child {
    // Taken exactly once on terminal delivery. A stopped, waitable leader can
    // therefore reserve its PID without remaining addressable by launch ID.
    id: Option<String>,
    exec_pipe: Option<File>,
    deadline: Option<Instant>,
}

impl Child {
    fn report(
        &mut self,
        sock: &mut UnixStream,
        pid: u32,
        exit_code: Option<i32>,
        signal: Option<i32>,
        tree_exited: bool,
    ) {
        self.exec_pipe = None;
        if let Some(id) = self.id.take() {
            let _ = send_message(
                sock,
                &SessionCtl::Exit {
                    v: RUNTIME_IPC_VERSION,
                    id,
                    pid,
                    exit_code,
                    signal,
                    tree_exited,
                },
            );
        }
    }
}

#[derive(Default)]
pub struct Children {
    roots: HashMap<u32, Child>,
    protected: ProtectedTrees,
    shutdown: Option<Instant>,
}

impl Children {
    pub fn started(&mut self, pid: u32, id: String, pipe: File, protected: bool) {
        self.roots.insert(
            pid,
            Child {
                id: Some(id),
                exec_pipe: Some(pipe),
                deadline: None,
            },
        );
        if protected {
            self.protected.insert(pid);
        }
    }

    pub fn poll_pipes(&self, pollfds: &mut Vec<libc::pollfd>, owners: &mut Vec<u32>) {
        owners.clear();
        for (&pid, child) in &self.roots {
            if let Some(pipe) = &child.exec_pipe {
                owners.push(pid);
                pollfds.push(libc::pollfd {
                    fd: pipe.as_raw_fd(),
                    events: libc::POLLIN,
                    revents: 0,
                });
            }
        }
    }

    pub fn finish_exec(&mut self, pid: u32, events: libc::c_short, sock: &mut UnixStream) {
        if !exec_pipe_ready(events) {
            return;
        }
        // SIGCHLD may already have consumed the child and closed its pipe.
        let Some(child) = self.roots.get_mut(&pid) else {
            return;
        };
        if let Some(mut pipe) = child.exec_pipe.take() {
            let mut byte = [0];
            if pipe.read(&mut byte).ok() == Some(1) && self.shutdown.is_none() {
                child.report(sock, pid, Some(127), None, false);
            }
        }
    }

    pub fn terminate(&mut self, id: &str) -> Result<(), &'static str> {
        if self
            .roots
            .iter()
            .any(|(pid, child)| child.id.as_deref() == Some(id) && self.protected.contains(pid))
        {
            return Err("protected command cannot be killed");
        }
        if let Some((&pid, child)) = self
            .roots
            .iter_mut()
            .find(|(_, child)| child.id.as_deref() == Some(id))
        {
            if child.deadline.is_none() {
                // The parent also established this group before sending Started.
                unsafe { libc::kill(-(pid as i32), libc::SIGTERM) };
                child.deadline = Some(Instant::now() + TERM_GRACE);
            }
        }
        Ok(())
    }

    pub fn shutdown(&mut self) -> Result<(), &'static str> {
        if !self.protected.is_empty() {
            return Err("protected commands still active");
        }
        for &pid in self.roots.keys() {
            // Session shutdown retains its direct-child grace, not per-launch Exit.
            unsafe { libc::kill(pid as i32, libc::SIGTERM) };
        }
        self.shutdown = Some(Instant::now() + TERM_GRACE);
        Ok(())
    }

    pub fn shutting_down(&self) -> bool {
        self.shutdown.is_some()
    }

    pub fn deadline(&self) -> Option<Instant> {
        if self.roots.is_empty() {
            if self.shutting_down() {
                return Some(Instant::now());
            }
            if self.protected.unconfirmed() {
                // An adopted clone may not send SIGCHLD. Only waitpid's ECHILD,
                // never this wakeup, can end a failed protected session.
                return Some(Instant::now() + Duration::from_millis(100));
            }
        }
        self.roots
            .values()
            .filter_map(|child| child.deadline)
            .chain(self.shutdown)
            .min()
    }

    /// Returns false when the session should close admission and drain.
    pub fn advance(&mut self, sock: &mut UnixStream, now: Instant) -> bool {
        if self.shutdown.is_some_and(|deadline| deadline <= now) {
            return false;
        }
        let mut holding_groups = false;
        for (&pid, child) in &mut self.roots {
            if let Some(deadline) = child.deadline {
                if deadline <= now {
                    // WNOWAIT proves this is still our unreaped leader. The PID
                    // (and therefore PGID) cannot be reused between here and kill.
                    if observe(pid).is_ok() {
                        unsafe { libc::kill(-(pid as i32), libc::SIGKILL) };
                    }
                    child.deadline = None;
                } else {
                    holding_groups = true;
                }
            }
        }
        if holding_groups {
            // A global waitpid would consume the very leader reserving a PGID.
            // Observe stopped roots without reaping; reap unrelated launches now.
            // The global drain resumes on the final deadline even without SIGCHLD.
            self.reap_roots(sock);
            return true;
        }
        let no_children = self.reap_all(sock);
        !(self.roots.is_empty()
            && (self.shutting_down() || self.protected.can_finish_failed_session(no_children)))
    }

    fn reap_roots(&mut self, sock: &mut UnixStream) {
        let reporting = !self.shutting_down();
        self.roots.retain(|&pid, child| {
            if child.deadline.is_some() {
                if reporting && child.id.is_some() {
                    if let Ok(Some((code, signal))) = observe(pid) {
                        child.report(sock, pid, code, signal, false);
                    }
                }
                return true;
            }
            let Ok(Some((_, status))) = reap(pid as i32) else {
                return true;
            };
            let tree_exited = self.protected.finished(pid, libc::WIFEXITED(status));
            if reporting {
                let (code, signal) = exit_status(status);
                child.report(sock, pid, code, signal, tree_exited);
            }
            false
        });
    }

    fn reap_all(&mut self, sock: &mut UnixStream) -> bool {
        loop {
            match reap(-1) {
                Ok(Some((pid, status))) => {
                    if let Some(mut child) = self.roots.remove(&pid) {
                        let tree_exited = self.protected.finished(pid, libc::WIFEXITED(status));
                        if !self.shutting_down() {
                            let (code, signal) = exit_status(status);
                            child.report(sock, pid, code, signal, tree_exited);
                        }
                    }
                }
                Ok(None) => return false,
                Err(error) => return error.raw_os_error() == Some(libc::ECHILD),
            }
        }
    }

    pub fn drain(self) {
        for &pid in self.roots.keys() {
            if !self.protected.contains(&pid) {
                let target = if self.shutting_down() {
                    pid as i32
                } else {
                    -(pid as i32)
                };
                unsafe { libc::kill(target, libc::SIGKILL) };
            }
        }
        drop(self.roots);
        if !self.protected.is_empty() {
            // No deadline authorizes a kill while a writer might still exist.
            crate::protected_tree::drain(None);
        } else {
            drain_session();
        }
    }
}

fn exit_status(status: i32) -> (Option<i32>, Option<i32>) {
    (
        libc::WIFEXITED(status).then(|| libc::WEXITSTATUS(status)),
        libc::WIFSIGNALED(status).then(|| libc::WTERMSIG(status)),
    )
}

fn reap(target: i32) -> io::Result<Option<(u32, i32)>> {
    loop {
        let mut status = 0;
        let pid = unsafe { libc::waitpid(target, &mut status, libc::WNOHANG | libc::__WALL) };
        if pid >= 0 {
            return Ok((pid > 0).then_some((pid as u32, status)));
        }
        let error = io::Error::last_os_error();
        if error.kind() != io::ErrorKind::Interrupted {
            return Err(error);
        }
    }
}

/// Ok(None) is a live child. Ok(Some(...)) is an exited *unreaped* child.
/// Both retain the PID until our single reaper explicitly consumes the status.
fn observe(pid: u32) -> io::Result<Option<(Option<i32>, Option<i32>)>> {
    loop {
        // A zeroed si_pid distinguishes a WNOHANG result with no status.
        let mut info = unsafe { std::mem::zeroed::<libc::siginfo_t>() };
        let rc = unsafe {
            libc::waitid(
                libc::P_PID,
                pid,
                &mut info,
                libc::WEXITED | libc::WNOHANG | libc::WNOWAIT | libc::__WALL,
            )
        };
        if rc == 0 {
            // WEXITED selects the child-status arm of siginfo_t.
            if unsafe { info.si_pid() } == 0 {
                return Ok(None);
            }
            let status = unsafe { info.si_status() };
            return Ok(Some((
                (info.si_code == libc::CLD_EXITED).then_some(status),
                matches!(info.si_code, libc::CLD_KILLED | libc::CLD_DUMPED).then_some(status),
            )));
        }
        let error = io::Error::last_os_error();
        if error.kind() != io::ErrorKind::Interrupted {
            return Err(error);
        }
    }
}

/// After admission closes, collect even detached, newly adopted descendants.
/// Never use this sweep while protected ownership is active or unknown.
fn drain_session() {
    loop {
        match reap(-1) {
            Ok(Some(_)) => continue,
            Err(error) if error.raw_os_error() == Some(libc::ECHILD) => return,
            _ => {}
        }
        if let Ok(entries) = std::fs::read_dir("/proc") {
            for entry in entries.flatten() {
                let Ok(pid) = entry.file_name().to_string_lossy().parse::<u32>() else {
                    continue;
                };
                if observe(pid).is_ok() {
                    unsafe { libc::kill(pid as i32, libc::SIGKILL) };
                }
            }
        }
        std::thread::sleep(Duration::from_millis(20));
    }
}
