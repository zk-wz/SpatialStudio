//! Per-provision subreaper: the parent PID represents a whole foreground command tree.
//! No socket writer lives here. Failure to establish ownership refuses to run the command.

#[cfg(unix)]
pub fn run(command: impl FnOnce()) -> ! {
    unsafe {
        libc::signal(libc::SIGCHLD, libc::SIG_DFL);
        if !enable() {
            libc::_exit(127);
        }
        let root = libc::fork();
        if root < 0 {
            libc::_exit(127);
        }
        if root == 0 {
            command();
            libc::_exit(127);
        }
        let mut root_code = 127;
        loop {
            let mut status = 0;
            let pid = libc::waitpid(-1, &mut status, libc::__WALL);
            if pid > 0 {
                if pid == root {
                    root_code = if libc::WIFEXITED(status) {
                        libc::WEXITSTATUS(status)
                    } else if libc::WIFSIGNALED(status) {
                        128 + libc::WTERMSIG(status)
                    } else {
                        127
                    };
                }
                continue;
            }
            let error = std::io::Error::last_os_error().raw_os_error();
            if error == Some(libc::EINTR) {
                continue;
            }
            if error == Some(libc::ECHILD) {
                libc::_exit(root_code);
            }
            // Unknown ownership: never publish a terminal or run another writer.
            loop {
                libc::pause();
            }
        }
    }
}

#[cfg(unix)]
pub fn enable() -> bool {
    unsafe {
        let mut enabled = 0i32;
        libc::prctl(libc::PR_SET_CHILD_SUBREAPER, 1, 0, 0, 0) == 0
            && libc::prctl(libc::PR_GET_CHILD_SUBREAPER, &mut enabled, 0, 0, 0) == 0
            && enabled == 1
    }
}

/// Never retain a dead PID as ownership: a later ordinary child may reuse it.
#[derive(Default)]
pub struct ProtectedTrees {
    live: std::collections::HashSet<u32>,
    unconfirmed: bool,
}

impl ProtectedTrees {
    pub fn insert(&mut self, pid: u32) {
        self.live.insert(pid);
    }
    pub fn contains(&self, pid: &u32) -> bool {
        self.live.contains(pid)
    }
    pub fn is_empty(&self) -> bool {
        self.live.is_empty() && !self.unconfirmed
    }
    /// A failed command is never promoted to success; only an empty session may finish.
    pub fn can_finish_failed_session(&self, no_children: bool) -> bool {
        no_children && self.live.is_empty() && self.unconfirmed
    }
    pub fn finished(&mut self, pid: u32, normal: bool) -> bool {
        if !self.live.remove(&pid) {
            return false;
        }
        if !normal {
            self.unconfirmed = true;
        }
        normal
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn ordinary_pid_reuse_cannot_release_an_unconfirmed_tree() {
        let mut trees = ProtectedTrees::default();
        trees.insert(42);
        assert!(!trees.finished(42, false));
        assert!(!trees.contains(&42));
        assert!(!trees.is_empty());
        assert!(!trees.finished(42, true));
        assert!(!trees.is_empty());
        trees.insert(43);
        assert!(trees.finished(43, true));
        assert!(!trees.is_empty());
    }
    #[test]
    fn failed_session_needs_all_children_reaped_and_no_live_wrapper() {
        let mut trees = ProtectedTrees::default();
        assert!(!trees.can_finish_failed_session(true));
        trees.insert(42);
        trees.finished(42, false);
        assert!(!trees.can_finish_failed_session(false));
        trees.insert(43);
        assert!(!trees.can_finish_failed_session(true));
        trees.finished(43, true);
        assert!(trees.can_finish_failed_session(true));
        assert!(!trees.is_empty()); // This is session recovery, not a successful command receipt.
    }
}
