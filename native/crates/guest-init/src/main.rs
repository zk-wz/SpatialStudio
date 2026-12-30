#![cfg_attr(not(unix), allow(dead_code))] // unix_main is unavailable on non-Unix hosts
//! Single-threaded Linux session root and protocol writer.
//! Usage: guest-init <control-socket-path>

#[cfg(unix)]
mod appimage;
#[cfg(unix)]
mod children;
mod exec_helpers;
#[cfg(unix)]
mod host_open;
mod protected_tree;
mod protocol;

#[cfg(unix)]
mod unix_main {
    use crate::children::Children;
    use crate::exec_helpers::{resolve_in_path, to_c, ExecSpec};
    use crate::protocol::{send_message, DecodeError, Frames};
    use runtime_ipc::{ErrorCode, SessionCtl, RUNTIME_IPC_VERSION};
    use std::fs::File;
    use std::io::{self, Read, Write};
    use std::os::fd::{AsRawFd, FromRawFd, OwnedFd};
    use std::os::unix::net::{UnixListener, UnixStream};
    use std::sync::atomic::{AtomicI32, Ordering};
    use std::time::Instant;

    // musl's crypt(3): verifies $6$/$5$/$1$ hashes from /etc/shadow.
    // Declared here (not via libc) because the libc crate does not expose
    // `crypt` for the musl target this binary is built for.
    unsafe extern "C" {
        fn crypt(key: *const libc::c_char, salt: *const libc::c_char) -> *mut libc::c_char;
    }

    /// fd of the SIGCHLD self-pipe write end (set before the handler installs).
    static SIG_WRITE_FD: AtomicI32 = AtomicI32::new(-1);

    extern "C" fn sigchld_handler(_sig: libc::c_int) {
        // async-signal-safe: one byte through the self-pipe wakes the poll loop
        #[cfg(target_os = "linux")]
        let errno = unsafe { *libc::__errno_location() };
        let fd = SIG_WRITE_FD.load(Ordering::Relaxed);
        if fd >= 0 {
            let b = [1u8];
            unsafe {
                libc::write(fd, b.as_ptr() as *const libc::c_void, 1);
            }
        }
        #[cfg(target_os = "linux")]
        unsafe {
            *libc::__errno_location() = errno;
        }
    }

    // Only the first connection speaks the launch protocol. Subsequent
    // probes have no request body and can only inspect a task of their peer.
    #[cfg(target_os = "linux")]
    fn reply_thread_filters(listener: &UnixListener) -> Option<()> {
        use std::os::linux::net::SocketAddrExt;

        let (stream, addr) = listener.accept().ok()?;
        let name = addr.as_abstract_name()?.strip_prefix(b"srt-fc:")?;
        let tid = u32::from_ne_bytes(name.try_into().ok()?);
        let mut peer = libc::ucred {
            pid: 0,
            uid: 0,
            gid: 0,
        };
        let mut len = std::mem::size_of::<libc::ucred>() as libc::socklen_t;
        let fd = stream.as_raw_fd();
        let rc = unsafe {
            libc::getsockopt(
                fd,
                libc::SOL_SOCKET,
                libc::SO_PEERCRED,
                (&raw mut peer).cast(),
                &mut len,
            )
        };
        if rc != 0 {
            return None;
        }
        let pid = peer.pid;
        let status = std::fs::read_to_string(format!("/proc/{pid}/task/{tid}/status")).ok()?;
        let field = status
            .lines()
            .find_map(|line| line.strip_prefix("Seccomp_filters:"))?;
        let count = field.trim().parse::<u32>().ok()?.to_ne_bytes();
        unsafe {
            libc::send(
                fd,
                count.as_ptr().cast(),
                count.len(),
                libc::MSG_DONTWAIT | libc::MSG_NOSIGNAL,
            );
        }
        Some(())
    }

    fn pipe(flags: i32) -> io::Result<(File, OwnedFd)> {
        let mut fds = [0; 2];
        if unsafe { libc::pipe2(fds.as_mut_ptr(), libc::O_CLOEXEC | flags) } != 0 {
            return Err(io::Error::last_os_error());
        }
        // A successful pipe2 creates two distinct, newly owned descriptors.
        Ok(unsafe { (File::from_raw_fd(fds[0]), OwnedFd::from_raw_fd(fds[1])) })
    }

    struct Control {
        sock: UnixStream,
        listener: UnixListener,
        sig_read: File,
        sig_write: OwnedFd,
        children: Children,
        can_drain: bool,
    }

    fn readable(fd: i32) -> libc::pollfd {
        libc::pollfd {
            fd,
            events: libc::POLLIN,
            revents: 0,
        }
    }

    pub fn run() {
        let socket_path = std::env::args()
            .nth(1)
            .expect("usage: guest-init <control-socket-path>");

        // guest-init OWNS the control socket (FILESYSTEM namespace): SRT
        // binds the runtime dir into the guest, so a path bound here is the
        // same file the Android-side supervisor connects to. This avoids
        // Android's abstract-only LocalServerSocket limitation.
        let _ = std::fs::remove_file(&socket_path);
        let listener = UnixListener::bind(&socket_path).unwrap_or_else(|e| {
            eprintln!("guest-init: bind {socket_path} failed: {e}");
            std::process::exit(1);
        });

        let (mut sock, _peer) = listener.accept().unwrap_or_else(|e| {
            eprintln!("guest-init: accept failed: {e}");
            std::process::exit(1);
        });
        #[cfg(target_os = "linux")]
        listener
            .set_nonblocking(true)
            .expect("guest control listener");

        let (sig_read, sig_write) = pipe(libc::O_NONBLOCK).expect("guest SIGCHLD pipe");
        SIG_WRITE_FD.store(sig_write.as_raw_fd(), Ordering::Relaxed);
        unsafe {
            libc::signal(
                libc::SIGCHLD,
                sigchld_handler as *const () as libc::sighandler_t,
            );
        }

        let hello = SessionCtl::Hello {
            v: RUNTIME_IPC_VERSION,
            pid: std::process::id(),
            version: env!("CARGO_PKG_VERSION").into(),
        };
        if send_message(&mut sock, &hello).is_err() {
            eprintln!("guest-init: hello send failed");
            std::process::exit(1);
        }

        let mut control = Control {
            sock,
            listener,
            sig_read,
            sig_write,
            children: Children::default(),
            // Adopt orphans if a protected wrapper dies unexpectedly.
            can_drain: crate::protected_tree::enable(),
        };
        let mut frames = Frames::default();
        let mut pollfds = Vec::with_capacity(3);
        let mut pipe_owners = Vec::new();
        loop {
            pollfds.clear();
            // Shutdown stops admitting frames, but the filter listener remains
            // available throughout the same grace period as a per-launch TERM.
            let control_fd = if control.children.shutting_down() {
                -1
            } else {
                control.sock.as_raw_fd()
            };
            pollfds.push(readable(control_fd));
            pollfds.push(readable(control.sig_read.as_raw_fd()));
            #[cfg(target_os = "linux")]
            pollfds.push(readable(control.listener.as_raw_fd()));
            let first_pipe = pollfds.len();
            control.children.poll_pipes(&mut pollfds, &mut pipe_owners);
            let deadline = control.children.deadline();
            let timeout = deadline.map_or(-1, |at| {
                at.saturating_duration_since(Instant::now())
                    .as_nanos()
                    .div_ceil(1_000_000) as i32
            });
            let n =
                unsafe { libc::poll(pollfds.as_mut_ptr(), pollfds.len() as libc::nfds_t, timeout) };
            if n < 0 {
                let err = std::io::Error::last_os_error();
                if err.kind() == std::io::ErrorKind::Interrupted {
                    continue;
                }
                eprintln!("guest-init: poll failed: {err}");
                break;
            }

            #[cfg(target_os = "linux")]
            if pollfds[2].revents & libc::POLLIN != 0 {
                reply_thread_filters(&control.listener);
            }
            let signaled = pollfds[1].revents & libc::POLLIN != 0;
            if signaled {
                let _ = control.sig_read.read(&mut [0; 256]);
            }
            let now = Instant::now();
            if (signaled || deadline.is_some_and(|at| at <= now))
                && !control.children.advance(&mut control.sock, now)
            {
                break;
            }
            for (&pid, p) in pipe_owners.iter().zip(&pollfds[first_pipe..]) {
                control
                    .children
                    .finish_exec(pid, p.revents, &mut control.sock);
            }
            if pollfds[0].revents & (libc::POLLIN | libc::POLLHUP | libc::POLLERR) != 0 {
                let mut chunk = [0u8; 4096];
                let n = match control.sock.read(&mut chunk) {
                    Ok(0) => break,
                    Ok(n) => n,
                    Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
                    Err(_) => break,
                };
                if !frames.feed(&chunk[..n], |frame| {
                    handle_frame(&mut control, frame);
                    !control.children.shutting_down()
                }) {
                    break;
                }
            }
        }

        // Close admission before waiting, even if protected writers outlive EOF.
        drop(control.sock);
        drop(control.listener);
        SIG_WRITE_FD.store(-1, Ordering::Relaxed);
        control.children.drain();
    }

    // --- su mode (argv[0] dispatch: /usr/local/bin/su -> /sbin/guest-init) ---

    fn root_hash() -> Option<String> {
        let content = std::fs::read_to_string("/etc/shadow").ok()?;
        for line in content.lines() {
            if let Some(rest) = line.strip_prefix("root:") {
                let hash = rest.split(':').next().unwrap_or("").to_string();
                return if hash.is_empty() { None } else { Some(hash) };
            }
        }
        None
    }

    /// Reads one line; on a tty the echo is disabled and a prompt printed.
    /// Returns None on EOF/read error.
    fn read_secret() -> Option<String> {
        let tty = unsafe { libc::isatty(libc::STDIN_FILENO) } == 1;
        let mut saved: Option<libc::termios> = None;
        if tty {
            let mut t: libc::termios = unsafe { std::mem::zeroed() };
            if unsafe { libc::tcgetattr(libc::STDIN_FILENO, &mut t) } == 0 {
                let mut noecho = t;
                noecho.c_lflag &= !(libc::ECHO as libc::tcflag_t);
                unsafe { libc::tcsetattr(libc::STDIN_FILENO, libc::TCSANOW, &noecho) };
                saved = Some(t);
            }
            eprint!("Password: ");
            let _ = std::io::stderr().flush();
        }
        let mut line = String::new();
        let read = std::io::stdin().read_line(&mut line);
        if tty {
            if let Some(t) = saved {
                unsafe { libc::tcsetattr(libc::STDIN_FILENO, libc::TCSANOW, &t) };
            }
            eprintln!();
        }
        match read {
            Ok(0) => None,
            Ok(_) => {
                while line.ends_with('\n') || line.ends_with('\r') {
                    line.pop();
                }
                Some(line)
            }
            Err(_) => None,
        }
    }

    /// su env overrides: target root. Login additionally resets HOME.
    fn su_env(login: bool) -> std::collections::BTreeMap<String, String> {
        let mut env = std::collections::BTreeMap::new();
        env.insert("USER".into(), "root".into());
        env.insert("LOGNAME".into(), "root".into());
        if login {
            env.insert("HOME".into(), "/root".into());
        }
        env
    }

    fn authenticate_root() {
        let hash = match root_hash() {
            Some(h) if h.starts_with('$') => h,
            _ => {
                eprintln!("su: authentication failure");
                std::process::exit(1);
            }
        };
        let mut authed = false;
        for _ in 0..3 {
            let Some(password) = read_secret() else {
                break;
            };
            let (Ok(password_c), Ok(hash_c)) = (
                std::ffi::CString::new(password.as_str()),
                std::ffi::CString::new(hash.as_str()),
            ) else {
                break;
            };
            let out = unsafe { crypt(password_c.as_ptr(), hash_c.as_ptr()) };
            if !out.is_null() {
                let out_s = unsafe { std::ffi::CStr::from_ptr(out) };
                if out_s.to_bytes() == hash.as_bytes() {
                    authed = true;
                    break;
                }
            }
        }
        if !authed {
            eprintln!("su: authentication failure");
            std::process::exit(1);
        }
    }

    /// Standard-Linux `su` for the root target only:
    ///   su | su - (login) | su -c CMD
    /// For non-root callers, authenticates against /etc/shadow with musl crypt(3) ($6$/$5$/$1$),
    /// then setuid(0) and execs the target shell. Never returns.
    pub fn su_mode() -> ! {
        let args: Vec<String> = std::env::args().skip(1).collect();
        let mut login = false;
        let mut command: Option<String> = None;
        let mut idx = 0;
        while idx < args.len() {
            match args[idx].as_str() {
                "-" | "-l" | "--login" => login = true,
                "-c" => {
                    if idx + 1 >= args.len() {
                        eprintln!("su: -c requires a command");
                        std::process::exit(1);
                    }
                    command = Some(args[idx + 1..].join(" "));
                    break;
                }
                _ => {
                    eprintln!("su: only target root with - or -c CMD is supported");
                    std::process::exit(1);
                }
            }
            idx += 1;
        }

        // sudo runs the command with both IDs set to the target user.
        // A setuid effective ID alone does not authenticate the invoking user.
        let already_root = unsafe { libc::getuid() == 0 && libc::geteuid() == 0 };
        if !already_root {
            authenticate_root();
        }

        // Restore the guest identity in kernel order: groups, gid, then uid.
        let elevated = unsafe {
            libc::setgroups(0, std::ptr::null()) == 0
                && libc::setresgid(0, 0, 0) == 0
                && libc::setresuid(0, 0, 0) == 0
                && libc::getuid() == 0
        };
        if !elevated {
            eprintln!("su: setuid failed");
            std::process::exit(1);
        }

        let shell = std::env::var("SHELL").unwrap_or_else(|_| "/bin/bash".into());
        let shell_path = if shell.starts_with('/') {
            shell.clone()
        } else {
            "/bin/bash".into()
        };
        let spec = if let Some(cmd) = command {
            crate::exec_helpers::to_c_inheriting_env(
                "/bin/bash",
                "bash",
                &["-c".into(), cmd],
                &su_env(false),
            )
        } else if login {
            crate::exec_helpers::to_c_inheriting_env(&shell_path, "-", &[], &su_env(true))
        } else {
            let argv0 = shell_path.split('/').last().unwrap_or("bash").to_string();
            crate::exec_helpers::to_c_inheriting_env(&shell_path, &argv0, &[], &su_env(false))
        };
        let spec = match spec {
            Ok(s) => s,
            Err(e) => {
                eprintln!("su: {e}");
                std::process::exit(127);
            }
        };
        unsafe {
            libc::execve(spec.path().as_ptr(), spec.argv(), spec.envp());
        }
        eprintln!("su: exec failed");
        std::process::exit(127);
    }

    fn reject(sock: &mut UnixStream, code: ErrorCode, detail: String) {
        let _ = send_message(
            sock,
            &SessionCtl::Err {
                v: RUNTIME_IPC_VERSION,
                code: code.0,
                detail,
            },
        );
    }

    fn not_started(sock: &mut UnixStream, id: String) {
        let _ = send_message(
            sock,
            &SessionCtl::Exit {
                v: RUNTIME_IPC_VERSION,
                id,
                pid: 0,
                exit_code: Some(127),
                signal: None,
                tree_exited: true,
            },
        );
    }

    fn handle_frame(control: &mut Control, frame: Result<SessionCtl, DecodeError>) {
        let result = match frame {
            Err(error) => {
                let _ = send_message(&mut control.sock, &error.reply());
                if let DecodeError::Invalid { launch: Some(id) } = error {
                    not_started(&mut control.sock, id);
                }
                return;
            }
            Ok(SessionCtl::Ack { .. }) => return,
            Ok(SessionCtl::Launch {
                id,
                mut argv,
                env,
                uid,
                gid,
                protect_on_disconnect,
                ..
            }) => {
                if uid.is_some() != gid.is_some() {
                    reject(
                        &mut control.sock,
                        ErrorCode::GUEST_INIT_PROTOCOL_ERROR,
                        "uid/gid must be paired".into(),
                    );
                    not_started(&mut control.sock, id);
                    return;
                }
                if argv.is_empty() || (protect_on_disconnect && !control.can_drain) {
                    not_started(&mut control.sock, id);
                    return;
                }
                resolve_in_path(&mut argv);
                let started = to_c(&argv, &env)
                    .and_then(|spec| launch(control, &spec, uid.zip(gid), protect_on_disconnect));
                match started {
                    Ok((pid, pipe)) => {
                        control
                            .children
                            .started(pid, id.clone(), pipe, protect_on_disconnect);
                        let _ = send_message(
                            &mut control.sock,
                            &SessionCtl::Started {
                                v: RUNTIME_IPC_VERSION,
                                id,
                                pid,
                            },
                        );
                    }
                    Err(error) => {
                        reject(&mut control.sock, ErrorCode::GUEST_CMD_LAUNCH_FAILED, error);
                        not_started(&mut control.sock, id);
                    }
                }
                return;
            }
            Ok(SessionCtl::Kill { id, .. }) => control.children.terminate(&id),
            Ok(SessionCtl::Shutdown { .. }) => control.children.shutdown(),
            Ok(_) => Err("unexpected message"),
        };
        if let Err(detail) = result {
            reject(
                &mut control.sock,
                ErrorCode::GUEST_INIT_PROTOCOL_ERROR,
                detail.into(),
            );
        }
    }

    /// Drop to launch uid/gid but keep supplementary groups from /etc/group
    /// (video/render/audio). `setgroups(0)` would make Turnip fail to open
    /// `/dev/kgsl-3d0` for uid 1000.
    fn drop_identity(uid: u32, gid: u32) -> bool {
        let group_txt = std::fs::read_to_string("/etc/group").unwrap_or_default();
        let name = unsafe {
            let account = libc::getpwuid(uid);
            if account.is_null() {
                return false;
            }
            std::ffi::CStr::from_ptr((*account).pw_name)
                .to_string_lossy()
                .into_owned()
        };
        let gids = crate::exec_helpers::supplementary_gids(&group_txt, &name, gid);
        unsafe {
            if libc::prctl(libc::PR_SET_KEEPCAPS, 1) != 0 {
                return false;
            }
            if libc::setgroups(gids.len() as libc::size_t, gids.as_ptr()) != 0 {
                let primary = [gid];
                if libc::setgroups(1, primary.as_ptr()) != 0 {
                    return false;
                }
            }
            libc::setresgid(gid, gid, gid) == 0
                && libc::setresuid(uid, uid, uid) == 0
                && libc::getuid() == uid
                && libc::getgid() == gid
        }
    }

    fn launch(
        control: &Control,
        spec: &ExecSpec,
        identity: Option<(u32, u32)>,
        protected: bool,
    ) -> Result<(u32, File), String> {
        let (read, write) = pipe(0).map_err(|_| "pipe2 failed")?;
        // Single-threaded parent. The child either execs or uses _exit; it
        // cannot return into the parent's protocol loop or descriptor owners.
        let pid = unsafe { libc::fork() };
        if pid < 0 {
            return Err("fork failed".into());
        }
        if pid == 0 {
            SIG_WRITE_FD.store(-1, Ordering::Relaxed);
            unsafe {
                libc::signal(libc::SIGCHLD, libc::SIG_DFL);
                libc::close(control.sock.as_raw_fd());
                libc::close(control.listener.as_raw_fd());
                libc::close(control.sig_read.as_raw_fd());
                libc::close(control.sig_write.as_raw_fd());
                libc::setpgid(0, 0);
            }
            drop(read);
            if protected {
                // The wrapper reports root failure only after its entire tree exits.
                drop(write);
                crate::protected_tree::run(|| execute(spec, identity, None));
            }
            execute(spec, identity, Some(write));
        }
        // Close the fork-to-setpgid race with an immediate Kill after Started.
        // If exec already won the race, the child established its own group.
        unsafe { libc::setpgid(pid, pid) };
        Ok((pid as u32, read))
    }

    fn execute(spec: &ExecSpec, identity: Option<(u32, u32)>, failure: Option<OwnedFd>) -> ! {
        if identity.is_some_and(|(uid, gid)| !drop_identity(uid, gid)) {
            let _ = io::stderr().write_all(b"guest-init: identity drop failed\n");
        } else {
            // ExecSpec owns all strings and both null-terminated pointer arrays.
            unsafe { libc::execve(spec.path().as_ptr(), spec.argv(), spec.envp()) };
        }
        if let Some(fd) = failure {
            let _ = File::from(fd).write_all(b"E");
        }
        unsafe { libc::_exit(127) }
    }
}

fn main() {
    #[cfg(unix)]
    {
        if std::env::args_os()
            .next()
            .and_then(|a| std::path::Path::new(&a).file_name().map(|n| n.to_owned()))
            .is_some_and(|n| n == "spatial-host-open")
        {
            if let Err(reason) = host_open::run() {
                eprintln!("spatial-host-open: {reason}");
                std::process::exit(1);
            }
            return;
        }
        let invoked_as_su = std::env::args_os()
            .next()
            .and_then(|a| {
                std::path::Path::new(&a)
                    .file_name()
                    .map(|n| n.to_os_string())
            })
            .map(|n| n.as_os_str() == "su")
            .unwrap_or(false);
        if invoked_as_su {
            unix_main::su_mode();
        } else if let Some(status) = appimage::dispatch() {
            std::process::exit(status);
        } else {
            unix_main::run();
        }
    }

    // Non-Unix host builds never run this binary; keep the stub compiling so
    // protocol/helpers unit tests remain host-runnable.
    #[cfg(not(unix))]
    {
        eprintln!("guest-init requires unix (Android/SRT guest only)");
    }
}
