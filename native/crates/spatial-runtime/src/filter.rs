//! One filter per session, inherited across exec. Only the fixed executable
//! segment of this static loader may perform syscalls on the guest's behalf.
use crate::{fail, files, identity, signals, socket, terminal};
use core::{mem::MaybeUninit, slice};

pub(crate) const LOCAL_EVENT: i32 = 0x534c;

#[inline(never)]
unsafe fn filter_count(registration: bool) -> u32 {
    let fd = sys!(
        libc::SYS_openat,
        libc::AT_FDCWD,
        b"/proc/thread-self/status\0".as_ptr(),
        libc::O_RDONLY | libc::O_CLOEXEC
    );
    if fd == -i64::from(libc::EACCES) && registration {
        return socket::query_thread_filters();
    }
    if fd < 0 {
        return 0;
    }
    let mut status = [MaybeUninit::<u8>::uninit(); 4096];
    let n = sys!(libc::SYS_read, fd, status.as_mut_ptr(), status.len() - 1);
    sys!(libc::SYS_close, fd);
    if n < 0 {
        return 0;
    }
    let bytes = slice::from_raw_parts(status.as_ptr().cast::<u8>(), n as usize);
    for field in bytes.split(|&b| b == b'\n').skip(1) {
        if let Some(value) = field.strip_prefix(b"Seccomp_filters:\t") {
            return value
                .iter()
                .take_while(|b| b.is_ascii_digit())
                .fold(0, |n, &b| n * 10 + u32::from(b - b'0'));
        }
    }
    0
}

pub(crate) unsafe fn session_only(registration: bool) -> bool {
    let filters = identity::session_filters();
    filters != 0 && filter_count(registration) == filters
}

// seccomp_data offsets from the Linux UAPI.
const NR: u32 = 0;
const PC: u32 = 8;
const ARG0: u32 = 16;
const ARG1: u32 = 24;

#[derive(Clone, Copy)]
#[repr(C)]
struct Instruction {
    code: u16,
    yes: u8,
    no: u8,
    k: u32,
}

const fn field(offset: u32) -> Instruction {
    Instruction {
        code: 0x20,
        yes: 0,
        no: 0,
        k: offset,
    }
}
const fn equal(k: u32, yes: u8, no: u8) -> Instruction {
    Instruction {
        code: 0x15,
        yes,
        no,
        k,
    }
}
const fn above(k: u32, yes: u8, no: u8) -> Instruction {
    Instruction {
        code: 0x25,
        yes,
        no,
        k,
    }
}
const PASS: Instruction = Instruction {
    code: 0x06,
    yes: 0,
    no: 0,
    k: 0x7fff0000,
};
const TRAP: Instruction = Instruction {
    k: 0x00030000 | LOCAL_EVENT as u32,
    ..PASS
};

#[repr(C)]
struct Program {
    len: u16,
    filter: *const Instruction,
}

const WATCH: &[i64] = &[
    libc::SYS_openat,
    libc::SYS_fstat,
    libc::SYS_newfstatat,
    libc::SYS_statx,
    libc::SYS_readlinkat,
    libc::SYS_execve,
    libc::SYS_clone,
    libc::SYS_clone3,
    libc::SYS_linkat,
    libc::SYS_mknodat,
    libc::SYS_symlinkat,
    libc::SYS_inotify_add_watch,
    libc::SYS_statfs,
    libc::SYS_truncate,
    libc::SYS_fsetxattr,
    libc::SYS_fremovexattr,
    libc::SYS_getxattr,
    libc::SYS_setxattr,
    libc::SYS_listxattr,
    libc::SYS_removexattr,
    libc::SYS_lgetxattr,
    libc::SYS_lsetxattr,
    libc::SYS_llistxattr,
    libc::SYS_lremovexattr,
    libc::SYS_socket,
    libc::SYS_sendmsg,
    libc::SYS_getsockopt,
    libc::SYS_accept,
    libc::SYS_connect,
    libc::SYS_bind,
    libc::SYS_getcwd,
    libc::SYS_chdir,
    libc::SYS_mkdirat,
    libc::SYS_unlinkat,
    libc::SYS_renameat,
    libc::SYS_renameat2,
    libc::SYS_fchmodat,
    libc::SYS_fchmod,
    libc::SYS_fchown,
    libc::SYS_fchownat,
    libc::SYS_utimensat,
    libc::SYS_rt_sigprocmask,
    libc::SYS_faccessat,
    libc::SYS_faccessat2,
    libc::SYS_openat2,
    libc::SYS_rt_sigaction,
    libc::SYS_getuid,
    libc::SYS_geteuid,
    libc::SYS_getgid,
    libc::SYS_getegid,
    libc::SYS_getresuid,
    libc::SYS_getresgid,
    libc::SYS_setuid,
    libc::SYS_setgid,
    libc::SYS_setresuid,
    libc::SYS_setresgid,
    libc::SYS_setreuid,
    libc::SYS_setregid,
    libc::SYS_setfsuid,
    libc::SYS_setfsgid,
    libc::SYS_getgroups,
    libc::SYS_setgroups,
];
const _: () = assert!(WATCH.len() <= u8::MAX as usize);

unsafe fn install_filter() {
    let headers = slice::from_raw_parts(
        libc::getauxval(libc::AT_PHDR) as *const libc::Elf64_Phdr,
        libc::getauxval(libc::AT_PHNUM) as usize,
    );
    let mut start = 0;
    let mut end = 0;
    for ph in headers {
        if ph.p_type == libc::PT_LOAD && ph.p_flags & libc::PF_X != 0 {
            start = ph.p_vaddr;
            end = start + ph.p_memsz;
        }
    }
    let [get, set, wait, flush] = terminal::REQUESTS;
    const HEAD: usize = 20;
    let head: [Instruction; HEAD] = [
        field(PC + 4),
        equal((start >> 32) as u32, 0, 4),
        field(PC),
        above(start as u32, 0, 2),
        above(end as u32, 1, 0),
        PASS,
        field(NR),
        equal(libc::SYS_prctl as u32, 0, 4),
        field(ARG0),
        equal(libc::PR_SET_NO_NEW_PRIVS as u32, 0, 1),
        TRAP,
        PASS,
        // Most device ioctls do not concern the guest terminal.
        equal(libc::SYS_ioctl as u32, 0, 7),
        field(ARG1),
        equal(get, 4, 0),
        equal(set, 3, 0),
        equal(wait, 2, 0),
        equal(flush, 1, 0),
        PASS,
        TRAP,
    ];
    // Each match skips the remaining comparisons and the final PASS to
    // reach one shared TRAP. The jump distance is relative to the next PC.
    let mut code = [PASS; HEAD + WATCH.len() + 2];
    let (prefix, rest) = code.split_at_mut(HEAD);
    prefix.copy_from_slice(&head);
    for (i, &nr) in WATCH.iter().enumerate() {
        rest[i] = equal(nr as u32, (WATCH.len() - i) as u8, 0);
    }
    rest[WATCH.len() + 1] = TRAP;
    let program = Program {
        len: code.len() as u16,
        filter: code.as_ptr(),
    };
    if libc::prctl(libc::PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) != 0
        || libc::prctl(libc::PR_SET_SECCOMP, 2, &raw const program, 0, 0) != 0
    {
        fail(b"dispatch\0".as_ptr());
    }
}

pub(crate) unsafe fn install(root: i32, exe: *const u8, inherited: bool, image: Option<i32>) {
    files::set_executable(exe, image);
    libc::close(root);
    signals::install();
    if inherited {
        return;
    }
    // Do not inherit Android's per-thread blocked signals into the session.
    // Subsequent exec retains the Linux caller's own mask.
    let empty = 0u64;
    let rc = sys!(
        libc::SYS_rt_sigprocmask,
        libc::SIG_SETMASK,
        &raw const empty,
        0,
        8
    );
    if rc < 0 {
        *libc::__errno_location() = -rc as i32;
        fail(b"signal mask\0".as_ptr());
    }
    let filters = filter_count(false);
    identity::set_session(
        sys!(libc::SYS_getpid) as u32,
        if filters == 0 { 0 } else { filters + 1 },
    );
    install_filter();
}
