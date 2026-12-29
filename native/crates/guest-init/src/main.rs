#![cfg_attr(not(unix), allow(dead_code))] // unix_main is unavailable on non-Unix hosts
//! Single-threaded Linux session root and protocol writer.
//! Usage: guest-init <control-socket-path>

#[cfg(unix)]
mod appimage;
mod exec_helpers;
#[cfg(unix)]
mod host_open;
mod protected_tree;
mod protocol;

#[cfg(unix)]
mod unix_main {
    use crate::protected_tree::ProtectedTrees;
    use std::collections::HashMap;
    use std::io::{Read, Write};
    use std::os::unix::io::{AsRawFd, RawFd};
    use std::os::unix::net::{UnixListener, UnixStream};
    use std::sync::atomic::{AtomicI32, Ordering};

    use crate::exec_helpers::{exec_pipe_ready, resolve_in_path, to_c};
    use crate::protocol::{decode, Message, PROTOCOL_VERSION};

    // musl's crypt(3): verifies $6$/$5$/$1$ hashes from /etc/shadow.
    // Declared here (not via libc) because the libc crate does not expose
    // `crypt` for the musl target this binary is built for.
    unsafe extern "C" {
        fn crypt(key: *const libc::c_char, salt: *const libc::c_char) -> *mut libc::c_char;
    }

    const SHUTDOWN_GRACE_MS: u64 = 2000;
    const KILL_GRACE_MS: u64 = 2000;

    /// fd of the SIGCHLD self-pipe write end (set before the handler installs).
    static SIG_WRITE_FD: AtomicI32 = AtomicI32::new(-1);

    extern "C" fn sigchld_handler(_sig: libc::c_int) {
        // async-signal-safe: one byte through the self-pipe wakes the poll loop
        let fd = SIG_WRITE_FD.load(Ordering::Relaxed);
        if fd >= 0 {
            let b = [1u8];
            unsafe {
                libc::write(fd, b.as_ptr() as *const libc::c_void, 1);
            }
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
        let mut peer = std::mem::MaybeUninit::<libc::ucred>::uninit();
        let mut len = std::mem::size_of::<libc::ucred>() as libc::socklen_t;
        let fd = stream.as_raw_fd();
        let pid = unsafe {
            if libc::getsockopt(fd, libc::SOL_SOCKET, libc::SO_PEERCRED, peer.as_mut_ptr().cast(), &mut len) != 0 {
                return None;
            }
            peer.assume_init().pid
        };
        let status = std::fs::read_to_string(format!("/proc/{pid}/task/{tid}/status")).ok()?;
        let field = status.lines().find_map(|line| line.strip_prefix("Seccomp_filters:"))?;
        let count = field.trim().parse::<u32>().ok()?.to_ne_bytes();
        unsafe {
            libc::send(fd, count.as_ptr().cast(), count.len(), libc::MSG_DONTWAIT | libc::MSG_NOSIGNAL);
        }
        Some(())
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
        listener.set_nonblocking(true).expect("guest control listener");

        // SIGCHLD self-pipe: handler writes one byte; poll wakes the loop.
        let (sig_read, sig_write) = {
            let mut fds = [0i32; 2];
            if unsafe { libc::pipe2(fds.as_mut_ptr(), libc::O_CLOEXEC | libc::O_NONBLOCK) } != 0 {
                eprintln!("guest-init: pipe failed");
                std::process::exit(1);
            }
            (fds[0], fds[1])
        };
        SIG_WRITE_FD.store(sig_write, Ordering::SeqCst);
        unsafe {
            libc::signal(libc::SIGCHLD, sigchld_handler as usize);
        }

        let hello = Message::Hello {
            v: PROTOCOL_VERSION,
            pid: std::process::id(),
            version: env!("CARGO_PKG_VERSION").into(),
        };
        if send_message(&mut sock, &hello).is_err() {
            eprintln!("guest-init: hello send failed");
            std::process::exit(1);
        }

        // If a protected wrapper dies unexpectedly, this ancestor can still drain its orphans.
        let can_drain = crate::protected_tree::enable();
        let mut protected = ProtectedTrees::default();
        let mut children: HashMap<u32, String> = HashMap::new(); // pid -> launch id
                                                                 // exec-fail pipes: read fd -> (child pid, launch id). The write end is
                                                                 // CLOEXEC: it closes on successful execve (EOF here) and carries one
                                                                 // 'E' byte if execve failed. Only the parent ever writes the protocol
                                                                 // socket (single-writer rule).
        let mut exec_pipes: HashMap<RawFd, (u32, String)> = HashMap::new();
        let sock_fd = fd_of(&sock);
        let mut buffer: Vec<u8> = Vec::with_capacity(crate::protocol::MAX_LINE_BYTES);
        let mut pollfds = Vec::with_capacity(3);

        loop {
            pollfds.clear();
            pollfds.reserve(3 + exec_pipes.len());
            pollfds.push(libc::pollfd {
                fd: sock_fd,
                events: libc::POLLIN,
                revents: 0,
            });
            pollfds.push(libc::pollfd {
                fd: sig_read,
                events: libc::POLLIN,
                revents: 0,
            });
            #[cfg(target_os = "linux")]
            pollfds.push(libc::pollfd {
                fd: listener.as_raw_fd(),
                events: libc::POLLIN,
                revents: 0,
            });
            let first_pipe = pollfds.len();
            for &fd in exec_pipes.keys() {
                pollfds.push(libc::pollfd {
                    fd,
                    events: libc::POLLIN,
                    revents: 0,
                });
            }
            let n = unsafe { libc::poll(pollfds.as_mut_ptr(), pollfds.len() as libc::nfds_t, -1) };
            if n < 0 {
                let err = std::io::Error::last_os_error();
                if err.kind() == std::io::ErrorKind::Interrupted {
                    continue;
                }
                eprintln!("guest-init: poll failed: {err}");
                break;
            }

            // drain SIGCHLD first: exit reports must not be lost behind launches
            if pollfds[1].revents & libc::POLLIN != 0 {
                let mut b = [0u8; 64];
                unsafe {
                    libc::read(sig_read, b.as_mut_ptr() as *mut libc::c_void, b.len());
                }
                let no_children =
                    reap_children(&mut sock, &mut children, &mut exec_pipes, &mut protected);
                if children.is_empty() && protected.can_finish_failed_session(no_children) {
                    // The failed launch remains unconfirmed. End only the now-empty session;
                    // the host must still observe the actual Process exit before releasing use.
                    break;
                }
            }
            #[cfg(target_os = "linux")]
            if pollfds[2].revents & libc::POLLIN != 0 {
                reply_thread_filters(&listener);
            }

            // exec-fail pipes: 'E' byte = execve failed; EOF/POLLHUP = exec
            // succeeded. Ignoring a HUP-only result leaves the fd level-ready
            // forever and spins guest-init at 100% of one CPU.
            for p in &pollfds[first_pipe..] {
                if !exec_pipe_ready(p.revents) {
                    continue;
                }
                let fd = p.fd;
                if let Some((pid, id)) = exec_pipes.remove(&fd) {
                    let mut b = [0u8; 1];
                    let got = unsafe { libc::read(fd, b.as_mut_ptr() as *mut libc::c_void, 1) };
                    unsafe { libc::close(fd) };
                    if got == 1 {
                        // child could not exec: terminal exit, no reap will follow
                        // with a different status (the child _exit(127)s).
                        children.remove(&pid);
                        let _ = send_message(
                            &mut sock,
                            &Message::Exit {
                                v: PROTOCOL_VERSION,
                                id,
                                pid,
                                exit_code: Some(127),
                                signal: None,
                                tree_exited: false,
                            },
                        );
                    }
                }
            }

            if pollfds[0].revents & (libc::POLLIN | libc::POLLHUP | libc::POLLERR) != 0 {
                let mut chunk = [0u8; 4096];
                match sock.read(&mut chunk) {
                    Ok(0) | Err(_) => break, // supervisor closed
                    Ok(n) => buffer.extend_from_slice(&chunk[..n]),
                }
            }

            // consume complete lines
            let mut consumed = 0;
            while let Some(end) = buffer[consumed..].iter().position(|&b| b == b'\n') {
                let newline = consumed + end;
                let line = String::from_utf8_lossy(&buffer[consumed..newline]);
                consumed = newline + 1;
                if line.trim().is_empty() {
                    continue;
                }
                match decode(&line) {
                    Ok(msg) => handle_message(
                        msg,
                        &mut sock,
                        &mut children,
                        &mut exec_pipes,
                        &mut protected,
                        can_drain,
                    ),
                    Err(e) => {
                        let _ = send_message(
                            &mut sock,
                            &Message::Err {
                                v: PROTOCOL_VERSION,
                                code: 4009,
                                detail: e,
                            },
                        );
                    }
                }
            }
            buffer.drain(..consumed);
            if buffer.len() > crate::protocol::MAX_LINE_BYTES {
                let _ = send_message(
                    &mut sock,
                    &Message::Err {
                        v: PROTOCOL_VERSION,
                        code: 4009,
                        detail: "line exceeds 64 KiB".into(),
                    },
                );
                buffer.clear();
            }
        }

        // The socket cannot authorize another launch or a shutdown after EOF.
        drop(sock);
        drop(listener);
        for &fd in exec_pipes.keys() {
            unsafe { libc::close(fd) };
        }
        for &pid in children.keys() {
            if !protected.contains(&pid) {
                unsafe { libc::kill(-(pid as i32), libc::SIGKILL) };
            }
        }
        if protected.is_empty() {
            reap_session();
        } else {
            // Ownership was established before any protected command was forked. Continue
            // waiting for wrappers and adopted descendants; no expiry can authorize SIGKILL.
            loop {
                let waited = unsafe { libc::waitpid(-1, std::ptr::null_mut(), libc::__WALL) };
                if waited > 0 {
                    continue;
                }
                let error = std::io::Error::last_os_error().raw_os_error();
                if error == Some(libc::EINTR) {
                    continue;
                }
                if error == Some(libc::ECHILD) {
                    break;
                }
                loop {
                    unsafe {
                        libc::pause();
                    }
                }
            }
        }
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
    fn fd_of(s: &UnixStream) -> RawFd {
        // caller keeps the stream alive for the fd's lifetime
        s.as_raw_fd()
    }

    fn handle_message(
        msg: Message,
        sock: &mut UnixStream,
        children: &mut HashMap<u32, String>,
        exec_pipes: &mut HashMap<RawFd, (u32, String)>,
        protected: &mut ProtectedTrees,
        can_drain: bool,
    ) {
        match msg {
            Message::Ack { .. } => {}
            Message::Launch {
                id,
                argv,
                env,
                uid,
                gid,
                protect_on_disconnect,
                ..
            } => {
                if protect_on_disconnect && !can_drain {
                    let _ = send_message(
                        sock,
                        &Message::Exit {
                            v: PROTOCOL_VERSION,
                            id,
                            pid: 0,
                            exit_code: Some(127),
                            signal: None,
                            tree_exited: true,
                        },
                    );
                    return;
                }
                launch(
                    id,
                    argv,
                    env,
                    uid,
                    gid,
                    protect_on_disconnect,
                    sock,
                    children,
                    exec_pipes,
                    protected,
                );
            }
            Message::Kill { id, .. } => {
                if children
                    .iter()
                    .any(|(pid, launch)| launch == &id && protected.contains(pid))
                {
                    let _ = send_message(
                        sock,
                        &Message::Err {
                            v: PROTOCOL_VERSION,
                            code: 4009,
                            detail: "protected command cannot be killed".into(),
                        },
                    );
                } else {
                    kill_launch(&id, sock, children, exec_pipes, protected);
                }
            }
            Message::Shutdown { .. } => {
                if protected.is_empty() {
                    shutdown(children);
                } else {
                    let _ = send_message(
                        sock,
                        &Message::Err {
                            v: PROTOCOL_VERSION,
                            code: 4009,
                            detail: "protected commands still active".into(),
                        },
                    );
                }
            }
            _ => {
                let _ = send_message(
                    sock,
                    &Message::Err {
                        v: PROTOCOL_VERSION,
                        code: 4009,
                        detail: "unexpected message".into(),
                    },
                );
            }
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
        id: String,
        argv: Vec<String>,
        env: std::collections::BTreeMap<String, String>,
        uid: Option<u32>,
        gid: Option<u32>,
        protect_on_disconnect: bool,
        sock: &mut UnixStream,
        children: &mut HashMap<u32, String>,
        exec_pipes: &mut HashMap<RawFd, (u32, String)>,
        protected: &mut ProtectedTrees,
    ) {
        if argv.is_empty() {
            let _ = send_message(
                sock,
                &Message::Exit {
                    v: PROTOCOL_VERSION,
                    id,
                    pid: 0,
                    exit_code: Some(127),
                    signal: None,
                    tree_exited: true,
                },
            );
            return;
        }

        // Launch-level identity: uid/gid must be paired (protocol contract).
        if uid.is_some() != gid.is_some() {
            let _ = send_message(
                sock,
                &Message::Err {
                    v: PROTOCOL_VERSION,
                    code: 4009,
                    detail: "uid/gid must be paired".into(),
                },
            );
            let _ = send_message(
                sock,
                &Message::Exit {
                    v: PROTOCOL_VERSION,
                    id,
                    pid: 0,
                    exit_code: Some(127),
                    signal: None,
                    tree_exited: true,
                },
            );
            return;
        }

        let resolved = resolve_in_path(&argv);

        let spec = match to_c(resolved.as_slice(), &env) {
            Ok(v) => v,
            Err(e) => {
                let _ = send_message(
                    sock,
                    &Message::Err {
                        v: PROTOCOL_VERSION,
                        code: 4008,
                        detail: e,
                    },
                );
                let _ = send_message(
                    sock,
                    &Message::Exit {
                        v: PROTOCOL_VERSION,
                        id,
                        pid: 0,
                        exit_code: Some(127),
                        signal: None,
                        tree_exited: true,
                    },
                );
                return;
            }
        };

        // Exec-fail pipe: the write end is CLOEXEC, so a successful execve
        // closes it (parent sees EOF); a failed execve leaves the child a
        // window to write one 'E' byte before _exit(127).
        let mut pipefds = [0i32; 2];
        if unsafe { libc::pipe2(pipefds.as_mut_ptr(), libc::O_CLOEXEC) } != 0 {
            let _ = send_message(
                sock,
                &Message::Err {
                    v: PROTOCOL_VERSION,
                    code: 4008,
                    detail: "pipe2 failed".into(),
                },
            );
            let _ = send_message(
                sock,
                &Message::Exit {
                    v: PROTOCOL_VERSION,
                    id,
                    pid: 0,
                    exit_code: Some(127),
                    signal: None,
                    tree_exited: true,
                },
            );
            return;
        }

        let sock_fd = fd_of(sock);
        let pid = unsafe { libc::fork() };
        match pid {
            -1 => {
                unsafe {
                    libc::close(pipefds[0]);
                    libc::close(pipefds[1]);
                }
                let _ = send_message(
                    sock,
                    &Message::Err {
                        v: PROTOCOL_VERSION,
                        code: 4008,
                        detail: "fork failed".into(),
                    },
                );
                let _ = send_message(
                    sock,
                    &Message::Exit {
                        v: PROTOCOL_VERSION,
                        id,
                        pid: 0,
                        exit_code: Some(127),
                        signal: None,
                        tree_exited: true,
                    },
                );
            }
            0 => {
                // Child never touches the protocol socket again: the parent is
                // the single writer (also keeps EOF semantics honest when the
                // parent dies but children survive).
                unsafe {
                    // Own process group: `kill` targets the whole launch tree
                    // (SIGTERM propagates only to the group members).
                    libc::setpgid(0, 0);
                    libc::close(sock_fd);
                    libc::close(pipefds[0]);
                    let execute = || {
                        // SRT records the guest identity's keep flag at the UID
                        // transition so an authenticated su can restore guest root.
                        if let (Some(u), Some(g)) = (uid, gid) {
                            if !drop_identity(u, g) {
                                let _ = libc::write(
                                    2,
                                    b"guest-init: identity drop failed\n".as_ptr()
                                        as *const libc::c_void,
                                    33,
                                );
                                if !protect_on_disconnect {
                                    libc::write(
                                        pipefds[1],
                                        b"E".as_ptr() as *const libc::c_void,
                                        1,
                                    );
                                }
                                libc::_exit(127);
                            }
                        }
                        libc::execve(spec.path().as_ptr(), spec.argv(), spec.envp());
                        if !protect_on_disconnect {
                            libc::write(pipefds[1], b"E".as_ptr() as *const libc::c_void, 1);
                        }
                        libc::_exit(127);
                    };
                    if protect_on_disconnect {
                        // The wrapper keeps no writer endpoint. The root command's exec failure
                        // is represented by its exit status after the entire subtree is drained.
                        libc::close(pipefds[1]);
                        let sig_write = SIG_WRITE_FD.swap(-1, Ordering::Relaxed);
                        if sig_write >= 0 {
                            libc::close(sig_write);
                        }
                        crate::protected_tree::run(execute);
                    } else {
                        execute();
                    }
                }
            }
            child_pid => {
                unsafe { libc::close(pipefds[1]) };
                children.insert(child_pid as u32, id.clone());
                if protect_on_disconnect {
                    protected.insert(child_pid as u32);
                }
                exec_pipes.insert(pipefds[0], (child_pid as u32, id.clone()));
                // Parent sends Started: the pid is authoritative after fork.
                let started = Message::Started {
                    v: PROTOCOL_VERSION,
                    id,
                    pid: child_pid as u32,
                };
                let _ = send_message(sock, &started);
            }
        }
    }

    /// Per-launch bounded kill: SIGTERM the launch's process group (the child
    /// setpgid(0,0)'d itself), reap for KILL_GRACE_MS, then SIGKILL. The exit
    /// terminal state is delivered by the normal reap path (idempotent).
    fn kill_launch(
        id: &str,
        sock: &mut UnixStream,
        children: &mut HashMap<u32, String>,
        exec_pipes: &mut HashMap<RawFd, (u32, String)>,
        protected: &mut ProtectedTrees,
    ) {
        let Some(pid) = children.iter().find(|(_, lid)| *lid == id).map(|(&p, _)| p) else {
            // Already exited or never launched: terminal state is (or will be)
            // delivered via `exit`; nothing to do.
            return;
        };
        // SAFETY: pid was returned by our own fork and is in the children map.
        unsafe { libc::kill(-(pid as i32), libc::SIGTERM) };
        let deadline = std::time::Instant::now() + std::time::Duration::from_millis(KILL_GRACE_MS);
        while children.contains_key(&pid) && std::time::Instant::now() < deadline {
            reap_children(sock, children, exec_pipes, protected);
            std::thread::sleep(std::time::Duration::from_millis(20));
        }
        if children.contains_key(&pid) {
            // SAFETY: same pid, still tracked as running.
            unsafe { libc::kill(-(pid as i32), libc::SIGKILL) };
        }
    }

    // Collect daemonized descendants adopted by the session subreaper.
    // Called after admission closes, never while a protected tree is active.
    fn reap_session() {
        loop {
            let pid =
                unsafe { libc::waitpid(-1, std::ptr::null_mut(), libc::WNOHANG | libc::__WALL) };
            if pid > 0 {
                continue;
            }
            if pid < 0 && std::io::Error::last_os_error().raw_os_error() == Some(libc::ECHILD) {
                return;
            }
            if let Ok(entries) = std::fs::read_dir("/proc") {
                for entry in entries.flatten() {
                    let Ok(pid) = entry.file_name().to_string_lossy().parse::<i32>() else {
                        continue;
                    };
                    // Ask the kernel for child ownership without consuming an exit.
                    // A live child gives zero with si_pid=0, an unrelated PID gives ECHILD.
                    let mut info = unsafe { std::mem::zeroed::<libc::siginfo_t>() };
                    let rc = unsafe {
                        libc::waitid(
                            libc::P_PID,
                            pid as libc::id_t,
                            &mut info,
                            libc::WEXITED | libc::WNOHANG | libc::WNOWAIT | libc::__WALL,
                        )
                    };
                    if rc == 0 {
                        // Single reaper, so this PID cannot be reused before the next wait.
                        unsafe { libc::kill(pid, libc::SIGKILL) };
                    }
                }
            }
            std::thread::sleep(std::time::Duration::from_millis(20));
        }
    }

    fn shutdown(children: &mut HashMap<u32, String>) {
        for &pid in children.keys() {
            unsafe { libc::kill(pid as i32, libc::SIGTERM) };
        }
        let deadline =
            std::time::Instant::now() + std::time::Duration::from_millis(SHUTDOWN_GRACE_MS);
        while !children.is_empty() && std::time::Instant::now() < deadline {
            let mut status: i32 = 0;
            let r = unsafe { libc::waitpid(-1, &mut status, libc::WNOHANG) };
            if r <= 0 {
                std::thread::sleep(std::time::Duration::from_millis(20));
                continue;
            }
            children.remove(&(r as u32));
        }
        for &pid in children.keys() {
            unsafe { libc::kill(pid as i32, libc::SIGKILL) };
        }
        reap_session();
        std::process::exit(0);
    }

    fn reap_children(
        sock: &mut UnixStream,
        children: &mut HashMap<u32, String>,
        exec_pipes: &mut HashMap<RawFd, (u32, String)>,
        protected: &mut ProtectedTrees,
    ) -> bool {
        loop {
            let mut status: i32 = 0;
            let r = unsafe { libc::waitpid(-1, &mut status, libc::WNOHANG | libc::__WALL) };
            if r == 0 {
                return false;
            }
            if r < 0 {
                let error = std::io::Error::last_os_error().raw_os_error();
                if error == Some(libc::EINTR) {
                    continue;
                }
                return error == Some(libc::ECHILD);
            }
            // The exec-fail pipe for this pid carries nothing useful anymore:
            // close it so fds do not accumulate for long-running sessions.
            if let Some(fd) = exec_pipes
                .iter()
                .find(|(_, (pid, _))| *pid == r as u32)
                .map(|(&fd, _)| fd)
            {
                unsafe { libc::close(fd) };
                exec_pipes.remove(&fd);
            }
            if let Some(id) = children.remove(&(r as u32)) {
                let tree_exited = protected.finished(r as u32, libc::WIFEXITED(status));
                let (exit_code, signal) = if libc::WIFEXITED(status) {
                    (Some(libc::WEXITSTATUS(status)), None)
                } else if libc::WIFSIGNALED(status) {
                    (None, Some(libc::WTERMSIG(status)))
                } else {
                    (None, None)
                };
                let _ = send_message(
                    sock,
                    &Message::Exit {
                        v: PROTOCOL_VERSION,
                        id,
                        pid: r as u32,
                        exit_code,
                        signal,
                        tree_exited,
                    },
                );
            }
        }
    }

    fn send_message(sock: &mut UnixStream, msg: &Message) -> std::io::Result<()> {
        let mut line = msg.encode();
        line.push('\n');
        sock.write_all(line.as_bytes())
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
