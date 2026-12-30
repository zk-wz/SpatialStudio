//! A record lock on each participant's PID byte authenticates a live entry.
//! The PID-indexed identity itself is a single release/acquire publication.

use crate::identity::{current_identity, host_gid, host_uid};
use crate::{ipc, pty_owner, PATH_MAX};
use core::mem::{size_of, MaybeUninit};
use core::ptr;
use core::sync::atomic::{AtomicI64, AtomicPtr, AtomicU64, Ordering};

const ID_BYTES: usize = (1 << 22) * size_of::<AtomicU64>();
const PTS_OFFSET: usize = (ID_BYTES + size_of::<ipc::Tables>() + 15) & !15;
const FILE_BYTES: usize = PTS_OFFSET + pty_owner::PTY_BYTES;

static IDS: AtomicPtr<AtomicU64> = AtomicPtr::new(ptr::null_mut());
static FD: AtomicI64 = AtomicI64::new(-1);
// Established once at startup, before publishing IDS.
static mut FILE: [u8; PATH_MAX] = [0; PATH_MAX];
static mut BACKING: (libc::dev_t, libc::ino_t) = (0, 0);

pub(crate) fn peer_file() -> *const u8 {
    (&raw const FILE).cast()
}

unsafe fn open_table(path: *const u8, flags: i32) -> i64 {
    let fd = sys!(
        libc::SYS_openat,
        libc::AT_FDCWD,
        path,
        libc::O_RDWR | libc::O_CLOEXEC | flags,
        0o600
    );
    if fd < 0 || fd > i64::from(libc::STDERR_FILENO) {
        return fd;
    }
    // Leave closed standard streams closed. Move before locking: closing
    // any descriptor to this file would drop the process's record locks.
    let moved = sys!(
        libc::SYS_fcntl,
        fd,
        libc::F_DUPFD_CLOEXEC,
        libc::STDERR_FILENO + 1
    );
    sys!(libc::SYS_close, fd);
    moved
}

unsafe fn same_table(fd: i64) -> bool {
    let mut stat = MaybeUninit::<libc::stat>::uninit();
    if sys!(libc::SYS_fstat, fd, stat.as_mut_ptr()) != 0 {
        return false;
    }
    let stat = stat.assume_init_ref();
    (stat.st_dev, stat.st_ino) == BACKING
}

unsafe fn session_fd() -> i64 {
    let fd = FD.load(Ordering::Relaxed);
    if same_table(fd) {
        return fd;
    }
    let fd = open_table(peer_file(), 0);
    if fd < 0 {
        return -1;
    }
    if !same_table(fd) {
        sys!(libc::SYS_close, fd);
        return -1;
    }
    FD.store(fd, Ordering::Relaxed);
    fd
}

fn pid_lock(pid: i64) -> libc::flock {
    libc::flock {
        l_type: libc::F_WRLCK as i16,
        l_whence: libc::SEEK_SET as i16,
        l_start: pid,
        l_len: 1,
        l_pid: 0,
    }
}

pub(crate) unsafe fn publish_identity() {
    let ids = IDS.load(Ordering::Acquire);
    if ids.is_null() {
        return;
    }
    publish(ids, session_fd());
}

unsafe fn publish(ids: *mut AtomicU64, fd: i64) {
    let pid = sys!(libc::SYS_getpid);
    let lock = pid_lock(pid);
    if sys!(libc::SYS_fcntl, fd, libc::F_SETLK, &raw const lock) == 0 {
        let who = current_identity();
        let pair = (u64::from(who.user.effective) << 32) | u64::from(who.group.effective);
        (*ids.add(pid as usize)).store(pair, Ordering::Release);
    }
}

// Only the initial loader calls this path; musl still owns TLS and errno.
pub(crate) unsafe fn attach_peers(source: *const u8, leader: bool) -> i32 {
    if source.is_null() || *source == 0 {
        return 0;
    }
    let flags = if leader {
        libc::O_CREAT | libc::O_TRUNC
    } else {
        0
    };
    let fd = open_table(source, flags);
    if fd < 0 {
        *libc::__errno_location() = -fd as i32;
        return -1;
    }
    if leader && libc::ftruncate(fd as i32, FILE_BYTES as i64) != 0 {
        return -1;
    }
    libc::snprintf((&raw mut FILE).cast(), PATH_MAX, c"%s".as_ptr(), source);
    let base = libc::mmap(
        ptr::null_mut(),
        FILE_BYTES,
        libc::PROT_READ | libc::PROT_WRITE,
        libc::MAP_SHARED,
        fd as i32,
        0,
    );
    let mut stat = MaybeUninit::<libc::stat>::uninit();
    if base == libc::MAP_FAILED || libc::fstat(fd as i32, stat.as_mut_ptr()) != 0 {
        return -1;
    }
    let backing = stat.assume_init_ref();
    BACKING = (backing.st_dev, backing.st_ino);
    let base = base.cast::<u8>();
    if libc::stat(c"/dev/pts".as_ptr(), stat.as_mut_ptr()) == 0 {
        pty_owner::init_pty(base.add(PTS_OFFSET), stat.assume_init_ref().st_dev);
    }
    if ipc::attach(source, base.add(ID_BYTES).cast(), leader) != 0 {
        return -1;
    }
    FD.store(fd, Ordering::Relaxed);
    IDS.store(base.cast(), Ordering::Release);
    publish(base.cast(), fd);
    0
}

pub(crate) unsafe fn peer_option(fd: i64, level: i64, option: i64, value: i64, length: i64) -> i64 {
    let size = if length != 0 {
        (length as *const libc::socklen_t).read_unaligned() as usize
    } else {
        0
    };
    let rc = sys!(libc::SYS_getsockopt, fd, level, option, value, length);
    let ids = IDS.load(Ordering::Acquire);
    if rc != 0
        || ids.is_null()
        || level != i64::from(libc::SOL_SOCKET)
        || option != i64::from(libc::SO_PEERCRED)
        || size < size_of::<libc::ucred>()
    {
        return rc;
    }
    let peer = value as *mut libc::ucred;
    let creds = peer.read_unaligned();
    if creds.pid <= 0 || creds.uid != host_uid() {
        return rc;
    }
    let pid = i64::from(creds.pid);
    if pid != sys!(libc::SYS_getpid) {
        let mut lock = pid_lock(pid);
        if sys!(libc::SYS_fcntl, session_fd(), libc::F_GETLK, &raw mut lock) != 0
            || lock.l_type != libc::F_WRLCK as i16
            || lock.l_pid != creds.pid
        {
            return rc;
        }
    }
    let pair = (*ids.add(pid as usize)).load(Ordering::Acquire);
    (&raw mut (*peer).uid).write_unaligned((pair >> 32) as u32);
    (&raw mut (*peer).gid).write_unaligned(pair as u32);
    rc
}

const HEADER: usize = size_of::<libc::cmsghdr>();
const CRED_LEN: usize = HEADER + size_of::<libc::ucred>();
const CRED_SPACE: usize = (CRED_LEN + 7) & !7;
const _: () = assert!(HEADER == 16 && CRED_LEN == 28 && size_of::<libc::msghdr>() == 56);

unsafe fn own_credentials(control: *const u8, length: usize) -> Option<usize> {
    let mut next = 0;
    while next + HEADER <= length {
        let pos = next;
        let header = control.add(pos).cast::<libc::cmsghdr>().read_unaligned();
        let len = header.cmsg_len as usize;
        if len < HEADER || len > length - pos {
            break;
        }
        next += (len + 7) & !7;
        if header.cmsg_level != libc::SOL_SOCKET
            || header.cmsg_type != libc::SCM_CREDENTIALS
            || len != CRED_LEN
        {
            continue;
        }
        let who = current_identity();
        let offset = pos + HEADER;
        let from = control.add(offset).cast::<libc::ucred>().read_unaligned();
        if i64::from(from.pid) == sys!(libc::SYS_getpid)
            && (from.uid == who.user.real || from.uid == who.user.effective)
            && (from.gid == who.group.real || from.gid == who.group.effective)
        {
            return Some(offset);
        }
    }
    None
}

pub(crate) unsafe fn send_message(fd: i64, msg: *const libc::msghdr, flags: i64) -> i64 {
    if msg.is_null() {
        return sys!(libc::SYS_sendmsg, fd, msg, flags);
    }
    let control = (&raw const (*msg).msg_control)
        .read_unaligned()
        .cast::<u8>();
    if control.is_null() {
        return sys!(libc::SYS_sendmsg, fd, msg, flags);
    }
    let length = (&raw const (*msg).msg_controllen).read_unaligned() as usize;
    if length < CRED_LEN {
        return sys!(libc::SYS_sendmsg, fd, msg, flags);
    }
    let Some(offset) = own_credentials(control, length) else {
        return sys!(libc::SYS_sendmsg, fd, msg, flags);
    };

    // Only replace the sender's own IDs. Preserve all other ancillary data
    // (including passed descriptors), and let the kernel authenticate the PID.
    let mut small = MaybeUninit::<[u64; CRED_SPACE / 8]>::uninit();
    let buf = if length > CRED_SPACE {
        let addr = sys!(
            libc::SYS_mmap,
            0,
            length,
            libc::PROT_READ | libc::PROT_WRITE,
            libc::MAP_ANONYMOUS | libc::MAP_PRIVATE,
            -1
        );
        if addr < 0 {
            return addr;
        }
        addr as *mut u8
    } else {
        small.as_mut_ptr().cast()
    };
    ptr::copy_nonoverlapping(control, buf, length);
    let translated = buf.add(offset).cast::<libc::ucred>();
    (&raw mut (*translated).uid).write_unaligned(host_uid());
    (&raw mut (*translated).gid).write_unaligned(host_gid());

    // musl uses 32-bit lengths with padding in the kernel's 64-bit slots.
    // Copy the complete wire header, not just musl's named fields.
    let mut local = MaybeUninit::<libc::msghdr>::uninit();
    let out = local.as_mut_ptr();
    ptr::copy_nonoverlapping(msg.cast::<u8>(), out.cast(), size_of::<libc::msghdr>());
    (&raw mut (*out).msg_control).write(buf.cast());
    let rc = sys!(libc::SYS_sendmsg, fd, out, flags);
    if length > CRED_SPACE {
        sys!(libc::SYS_munmap, buf, length);
    }
    rc
}
