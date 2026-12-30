# guest-init

The root process of the single SRT session is a static `aarch64-unknown-linux-musl` executable built with Zig. It binds the guest filesystem control socket `/run/spatialdesktop/control.sock` and handles launch, started, exit and shutdown.

## Process and protocol invariants

- Use single-threaded poll over the socket, a SIGCHLD self-pipe and one CLOEXEC exec-failure pipe per launch.
- Only the parent writes the protocol. After fork, the child closes the socket fd. On `execve` failure it writes one byte to the pipe and calls `_exit(127)`; the parent reports `exit(127)`. Successful exec closes the write end via CLOEXEC.
- Use `runtime-ipc::SessionCtl` for the wire type. Only `protocol::decode` checks the incoming version against `RUNTIME_IPC_VERSION` (7). Root defaults to `HOME=/root`, `USER=root`; the host supplies the actual account environment for ordinary processes. Resolve usernames by UID for supplementary groups.
- Launch accepts optional uid and gid as a pair. If only one is present, return `err` 4009 and `exit` (pid=0, status=127). After fork, apply `PR_SET_KEEPCAPS`, `setgroups` (video/render/etc. from `/etc/group`), `setresgid`, `setresuid`, then verify with `getuid/getgid`. On failure report to stderr, write `E` and call `_exit(127)`. Never use `setgroups(0)` here: losing video group membership prevents Turnip from opening kgsl.
- `argv[0]==su` selects su mode. Callers with both real and effective guest UID 0 are already the target user. For others, verify the root `$6$` entry in `/etc/shadow` via musl crypt (extern declaration), apply `setgroups(0)`, `setresgid(0)`, `setresuid(0)`, verify `getuid()==0`, then exec the target shell. Support only root and `-`/`-c CMD`. Disable tty echo for passwords; use stdin without a tty for smoke tests. After three failures report `su: authentication failure`.
- Do not call setsid or daemonize. Keep serving thread-filter queries during TERM grace. For a launch kill, report the root status once but keep its leader waitable until group escalation, so the PGID cannot be recycled. Shutdown sends SIGTERM, waits 2s, then sends SIGKILL without protocol exit messages.

## Protected provisioning

- A v7 provisioning Launch carries `protect_on_disconnect`. A private subreaper supervisor exits normally only after reaping all descendants. Started reports the supervisor PID. The main process must also verify its subreaper status to adopt descendants if a supervisor dies unexpectedly. Reject provisioning if setup fails. While protection is active, reject kill for that launch and reject shutdown.
- EOF must not kill protected processes. Kill the process groups of ordinary direct launches and wait for supervisors and orphans until ECHILD. Report `tree_exited` only after normal supervisor exit or a pre-fork failure. Never report success on unknown wait errors. The control self-pipe is nonblocking and CLOEXEC; supervisors never hold the protocol writer. This cannot withstand Android force-stop.
- Never infer success from an abnormal supervisor's unknown outcome. With the control connection open, let a failed session end naturally only when `waitpid(-1, __WALL)` explicitly reports ECHILD and all registered children and protected supervisors have been reaped. Wait for remaining ordinary apps; never force-kill them. The host must observe actual `Process` exit before releasing ownership. `__WALL` includes clones that do not signal SIGCHLD.

## Host app launch

When invoked as `spatial-host-open`, the same static ELF dispatches the host app launch CLI. Use separate argv entries and an optional local file URI. Check the real path and regular file type before sending a bounded v1 request. Verify response version and request ID and propagate failures. Never invoke a shell, change session control v7 or print requests or file paths. See [Host launch v1](../../../protocol/host-open/v1.md).

## Build and acceptance

- Build with `scripts/build-guest-rust.sh guest-init` (cargo-zigbuild 0.23.0 and the project's Linux Zig).
- Host unit tests cover protocol v7 and golden fixtures, launch identity serialization and exec_helpers (PATH, environment defaults and the argv0 invariant). For device runtime changes, `scripts/smoke-device-linux.sh` is read-only. Add `--full` only for window or GPU work; it checks static provisioning, not live behavior.
- The overall host gate includes 25 real socket/process tests in `scripts/test-guest-init-linux.sh`, including preserving failure after a nonzero or signaled root command exit, disconnects with unread Started or a partial next frame, group escalation, filter service during TERM and oversized frames. Native host results do not replace ARM SRT subreaper and real provisioning acceptance.
