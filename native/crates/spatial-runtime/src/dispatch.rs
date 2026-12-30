//! A trap tagged by our own filter and a trap raised by Android or a guest
//! sandbox have distinct owners. Never silently consume a guest's SIGSYS.
use crate::{
    exec, files, filter, identity, ipc, peers,
    signals::{self, Context, Info, SpawnArea},
    socket, terminal,
};

const UNSUPPORTED: i64 = -(libc::ENOSYS as i64);
// Linux generic syscall table; libc 0.2.191 omits this on AArch64 musl.
const FCHMODAT2: i64 = 452;

unsafe fn external(nr: i64, regs: &[u64; 31], spawn: Option<&SpawnArea>) -> Option<i64> {
    if matches!(
        nr,
        libc::SYS_semget
            | libc::SYS_semctl
            | libc::SYS_semop
            | libc::SYS_semtimedop
            | libc::SYS_msgget
            | libc::SYS_msgctl
            | libc::SYS_msgsnd
            | libc::SYS_msgrcv
            | libc::SYS_shmget
            | libc::SYS_shmat
            | libc::SYS_shmctl
            | libc::SYS_shmdt
    ) {
        return (ipc::available() && filter::session_only(false)).then(|| ipc::call(nr, regs));
    }
    // libc can fall back for unavailable host calls. Linux reserves 295..402
    // on generic architectures, with the same semantics as sys_ni_syscall.
    let unhandled = !signals::has_handler(spawn);
    let registration = matches!(nr, libc::SYS_set_robust_list | libc::SYS_rseq);
    let fallback = registration
        || matches!(
            nr,
            libc::SYS_faccessat2 | FCHMODAT2 | libc::SYS_io_uring_setup
        )
        || unhandled
            && matches!(
                nr,
                libc::SYS_keyctl
                    | libc::SYS_openat2
                    | libc::SYS_get_mempolicy
                    | libc::SYS_futex_waitv
                    | 295..=402
            );
    (fallback && filter::session_only(unhandled && registration)).then_some(UNSUPPORTED)
}

pub(crate) unsafe fn handle(
    sig: i32,
    info: *mut Info,
    ctx: *mut Context,
    spawn: Option<&SpawnArea>,
) {
    let nr = (*info).syscall as i64;
    let local = (*info).code == signals::SYS_SECCOMP && (*info).errno == filter::LOCAL_EVENT;
    if !local {
        if (*info).code == signals::SYS_SECCOMP && (*info).errno == 0 {
            if let Some(rc) = external(nr, &(*ctx).machine.regs, spawn) {
                (*ctx).machine.regs[0] = rc as u64;
                return;
            }
        }
        signals::forward(sig, info, ctx, spawn);
        return;
    }
    if matches!(nr, libc::SYS_clone | libc::SYS_clone3) {
        signals::prepare_clone(&mut (*ctx).machine, nr, spawn);
        return;
    }
    let rc = match nr {
        libc::SYS_rt_sigaction => signals::change_action(&(*ctx).machine.regs, spawn),
        libc::SYS_rt_sigprocmask => signals::change_mask(ctx),
        _ => local_call(nr, &mut (*ctx).machine.regs, spawn),
    };
    (*ctx).machine.regs[0] = rc as u64;
}

#[inline(never)]
unsafe fn local_call(nr: i64, regs: &mut [u64; 31], spawn: Option<&SpawnArea>) -> i64 {
    let (a, b, c) = (regs[0] as i64, regs[1] as i64, regs[2] as i64);
    match nr {
        libc::SYS_prctl => {
            let rc = sys!(nr, a, b, c, regs[3], regs[4]);
            if rc != 0 || a != i64::from(libc::PR_SET_NO_NEW_PRIVS) {
                return rc;
            }
            let mut next = *identity::current_identity();
            next.no_new_privs = 1;
            identity::set_identity(&next)
        }
        libc::SYS_socket => socket::create(a as i32, b, c as i32),
        libc::SYS_connect | libc::SYS_bind => {
            socket::named(nr, a, b, c as usize).unwrap_or_else(|e| e)
        }
        libc::SYS_sendmsg => peers::send_message(a, b as _, c),
        libc::SYS_getsockopt => peers::peer_option(a, b, c, regs[3] as i64, regs[4] as i64),
        libc::SYS_accept => sys!(libc::SYS_accept4, a, b, c, 0),
        libc::SYS_ioctl => terminal::ioctl(a, b as u32, c),
        libc::SYS_execve => exec::execute(a as _, b as _, c, spawn).unwrap_or_else(|e| e),
        libc::SYS_getcwd => files::working_directory(a as _, b as usize),
        _ => {
            let rc = identity::credential(nr, a, b, c);
            if rc == UNSUPPORTED {
                return files::call(nr, regs).unwrap_or_else(|e| e);
            }
            if rc == 0
                && matches!(
                    nr,
                    libc::SYS_setresuid
                        | libc::SYS_setresgid
                        | libc::SYS_setuid
                        | libc::SYS_setgid
                        | libc::SYS_setreuid
                        | libc::SYS_setregid
                )
            {
                peers::publish_identity();
            }
            rc
        }
    }
}
