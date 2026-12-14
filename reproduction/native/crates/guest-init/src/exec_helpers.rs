//! Pure helpers shared by guest-init (platform-neutral; host-testable).

/// An exec-status pipe is terminal not only when it carries the one-byte
/// failure marker, but also when the CLOEXEC writer disappears after a
/// successful execve. poll(2) reports that success path as POLLHUP, often
/// without POLLIN; leaving the fd registered would make the main loop spin.
pub fn exec_pipe_ready(revents: libc::c_short) -> bool {
    revents & (libc::POLLIN | libc::POLLHUP | libc::POLLERR | libc::POLLNVAL) != 0
}

/// PATH search (execvp semantics): absolute or slash-containing argv[0] is
/// used as-is; otherwise each PATH directory is tried.
pub fn resolve_in_path(argv: &[String]) -> Vec<String> {
    let cmd = &argv[0];
    if cmd.contains('/') {
        return argv.to_vec();
    }
    let path = std::env::var("PATH").unwrap_or_else(|_| "/usr/bin:/bin".into());
    for dir in path.split(':') {
        let candidate = format!("{dir}/{cmd}");
        let c = std::ffi::CString::new(candidate.clone()).unwrap_or_default();
        let mode = if cfg!(unix) { 1 } else { 0 }; // X_OK on Unix; existence check elsewhere
        if unsafe { libc::access(c.as_ptr(), mode) } == 0 {
            let mut out = argv.to_vec();
            out[0] = candidate;
            return out;
        }
    }
    argv.to_vec()
}

/// GIDs to pass to `setgroups` for `user`: primary gid plus supplementary
/// memberships from `/etc/group`. Root (0) is never included. `setgroups(0)`
/// would drop `video`/`render` and block Turnip/kgsl for uid 1000.
pub fn supplementary_gids(group_file: &str, user: &str, primary_gid: u32) -> Vec<u32> {
    let mut gids: Vec<u32> = Vec::with_capacity(8);
    if primary_gid != 0 {
        gids.push(primary_gid);
    }
    for line in group_file.lines() {
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let mut parts = line.splitn(4, ':');
        let Some(_name) = parts.next() else { continue };
        let _pw = parts.next();
        let Some(gid_s) = parts.next() else { continue };
        let Ok(gid) = gid_s.parse::<u32>() else {
            continue;
        };
        if gid == 0 {
            continue;
        }
        let members = parts.next().unwrap_or("");
        if members.split(',').any(|m| m == user) && !gids.contains(&gid) {
            gids.push(gid);
        }
    }
    gids.truncate(32);
    if gids.is_empty() {
        gids.push(primary_gid);
    }
    gids
}

/// Owns both the C strings and the execve pointer arrays (pointers stay valid
/// as long as this value is alive).
pub struct ExecSpec {
    argv_ptrs: Vec<*const libc::c_char>,
    envp_ptrs: Vec<*const libc::c_char>,
    path: std::ffi::CString,
    _argv_strings: Vec<std::ffi::CString>,
    _env_strings: Vec<std::ffi::CString>,
}

impl ExecSpec {
    pub fn argv(&self) -> *const *const libc::c_char {
        self.argv_ptrs.as_ptr()
    }

    pub fn envp(&self) -> *const *const libc::c_char {
        self.envp_ptrs.as_ptr()
    }

    pub fn path(&self) -> &std::ffi::CString {
        &self.path
    }
}

/// Builds execve argument/envp layout (argv[0] resolved first). Default
/// environment provides clean guest values; caller entries override.
pub fn to_c(
    argv: &[String],
    env: &std::collections::BTreeMap<String, String>,
) -> Result<ExecSpec, String> {
    let mut c_argv: Vec<std::ffi::CString> = argv
        .iter()
        .map(|s| std::ffi::CString::new(s.as_str()).map_err(|e| format!("argv NUL: {e}")))
        .collect::<Result<_, _>>()?;
    let path = c_argv.remove(0);
    // execve argv[0] must be the program name itself
    let mut argv_ptrs: Vec<*const libc::c_char> = vec![path.as_ptr()];

    argv_ptrs.extend(c_argv.iter().map(|c| c.as_ptr()));
    argv_ptrs.push(std::ptr::null());

    let defaults = [
        (
            "PATH",
            "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        ),
        ("HOME", "/root"),
        ("USER", "root"),
        ("LOGNAME", "root"),
        ("LANG", "C.UTF-8"),
        ("TERM", "xterm-256color"),
        // Explicitly naming libpulse's normal local socket disables its automatic
        // daemon spawn (even if the PipeWire payload is unavailable). We never
        // listen here: Pulse-only clients fail rather than creating a second graph.
        ("PULSE_SERVER", "unix:/run/spatialdesktop/pulse/native"),
    ];
    let mut merged = std::collections::BTreeMap::new();
    for (k, v) in defaults {
        merged.insert(k.to_string(), v.to_string());
    }
    for (k, v) in env {
        merged.insert(k.clone(), v.clone());
    }
    let env_strings: Vec<std::ffi::CString> = merged
        .iter()
        .map(|(k, v)| {
            std::ffi::CString::new(format!("{k}={v}")).map_err(|e| format!("env NUL: {e}"))
        })
        .collect::<Result<_, _>>()?;
    let mut envp_ptrs: Vec<*const libc::c_char> = env_strings.iter().map(|c| c.as_ptr()).collect();
    envp_ptrs.push(std::ptr::null());

    Ok(ExecSpec {
        argv_ptrs,
        envp_ptrs,
        path,
        _argv_strings: c_argv,
        _env_strings: env_strings,
    })
}

/// Builds an execve spec that INHERITS the caller's environment (su
/// semantics: TERM/WAYLAND_DISPLAY etc. survive), with `env` entries
/// overriding inherited values. `path` is the execve path; `argv0` is the
/// program name shown in argv (may differ, e.g. "-" for login shells).
pub fn to_c_inheriting_env(
    path: &str,
    argv0: &str,
    rest: &[String],
    env: &std::collections::BTreeMap<String, String>,
) -> Result<ExecSpec, String> {
    let path_c = std::ffi::CString::new(path).map_err(|e| format!("argv NUL: {e}"))?;
    let argv0_c = std::ffi::CString::new(argv0).map_err(|e| format!("argv NUL: {e}"))?;
    let mut argv_strings = vec![argv0_c];
    argv_strings.extend(
        rest.iter()
            .map(|s| std::ffi::CString::new(s.as_str()).map_err(|e| format!("argv NUL: {e}")))
            .collect::<Result<Vec<_>, _>>()?,
    );
    let mut argv_ptrs: Vec<*const libc::c_char> = argv_strings.iter().map(|c| c.as_ptr()).collect();
    argv_ptrs.push(std::ptr::null());

    let mut merged = std::collections::BTreeMap::new();
    for (k, v) in std::env::vars() {
        merged.insert(k, v);
    }
    for (k, v) in env {
        merged.insert(k.clone(), v.clone());
    }
    let env_strings: Vec<std::ffi::CString> = merged
        .iter()
        .map(|(k, v)| {
            std::ffi::CString::new(format!("{k}={v}")).map_err(|e| format!("env NUL: {e}"))
        })
        .collect::<Result<_, _>>()?;
    let mut envp_ptrs: Vec<*const libc::c_char> = env_strings.iter().map(|c| c.as_ptr()).collect();
    envp_ptrs.push(std::ptr::null());

    Ok(ExecSpec {
        argv_ptrs,
        envp_ptrs,
        path: path_c,
        _argv_strings: argv_strings,
        _env_strings: env_strings,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn path_resolution_prefers_absolute() {
        let out = resolve_in_path(&["/usr/bin/true".into()]);
        assert_eq!(out, vec!["/usr/bin/true".to_string()]);
    }

    #[test]
    fn path_resolution_keeps_argv_tail() {
        let out = resolve_in_path(&["bash".into(), "-c".into(), "true".into()]);
        assert_eq!(
            std::path::Path::new(&out[0])
                .file_name()
                .and_then(|name| name.to_str()),
            Some("bash")
        );
        assert_eq!(&out[1..], ["-c", "true"]);
        assert_eq!(out.len(), 3);
    }

    #[test]
    fn to_c_builds_argv_env_layout() {
        let argv = vec!["/bin/echo".to_string(), "hi".to_string()];
        let env = std::collections::BTreeMap::new();
        let spec = to_c(&argv, &env).unwrap();
        assert_eq!(spec.path().to_str().unwrap(), "/bin/echo");
        assert!(!spec.argv().is_null());
        assert!(!spec.envp().is_null());
    }

    #[test]
    fn to_c_defaults_use_persistent_home() {
        let argv = vec!["/bin/sh".to_string()];
        let spec = to_c(&argv, &std::collections::BTreeMap::new()).unwrap();
        let mut cur = spec.envp();
        let mut strings = Vec::new();
        unsafe {
            while !(*cur).is_null() {
                strings.push(
                    std::ffi::CStr::from_ptr(*cur)
                        .to_string_lossy()
                        .into_owned(),
                );
                cur = cur.add(1);
            }
        }
        assert!(
            strings.contains(&"HOME=/root".to_string()),
            "{strings:?}"
        );
        assert!(
            strings.contains(&"USER=root".to_string()),
            "{strings:?}"
        );
    }

    #[test]
    fn to_c_merges_env_over_defaults() {
        let argv = vec!["/bin/sh".to_string()];
        let mut env = std::collections::BTreeMap::new();
        env.insert("HOME".into(), "/home/spatialdesktop".into());
        let spec = to_c(&argv, &env).unwrap();
        let mut cur = spec.envp();
        let mut strings = Vec::new();
        unsafe {
            while !(*cur).is_null() {
                strings.push(
                    std::ffi::CStr::from_ptr(*cur)
                        .to_string_lossy()
                        .into_owned(),
                );
                cur = cur.add(1);
            }
        }
        assert!(strings.contains(&"HOME=/home/spatialdesktop".to_string()));
        assert!(!strings.iter().any(|s| s == "HOME=/root"));
    }

    #[test]
    fn supplementary_gids_includes_video_and_skips_root() {
        let file = "\
root:x:0:root
video:x:985:spatialdesktop
render:x:989:spatialdesktop,nobody
spatialdesktop:x:1000:
";
        let gids = supplementary_gids(file, "spatialdesktop", 1000);
        assert_eq!(gids, vec![1000, 985, 989]);
    }

    #[test]
    fn exec_pipe_hangup_is_terminal_without_pollin() {
        assert!(exec_pipe_ready(libc::POLLHUP));
        assert!(exec_pipe_ready(libc::POLLIN | libc::POLLHUP));
        assert!(exec_pipe_ready(libc::POLLERR));
        assert!(exec_pipe_ready(libc::POLLNVAL));
        assert!(!exec_pipe_ready(0));
        assert!(!exec_pipe_ready(libc::POLLOUT));
    }
}
