//! File syscall routing. Resolve names before checking guest ownership; the
//! backing kernel still makes its own decision on the actual operation.
use crate::{
    equals,
    file_owner::{
        self,
        WriteKind::{ChangeOwner, WriteFile},
    },
    identity,
    links::{self, LinkLock},
    pty_owner, vfs, write_id, OpenHow, Statx, PATH_MAX,
};
use core::{
    mem::{size_of, MaybeUninit},
    ptr,
};

type Name = *const u8;
type Path = MaybeUninit<[u8; PATH_MAX]>;
type Regs = [u64; 31];
type Outcome = Result<i64, i64>;
const CWD: i64 = libc::AT_FDCWD as i64;
const NO_FOLLOW: u64 = libc::AT_SYMLINK_NOFOLLOW as u64;

// Set once at loader startup, never changed while guest threads are live.
static mut EXECUTABLE: Name = ptr::null();
static mut IMAGE_SOURCE: [u8; 32] = [0; 32];

pub(crate) unsafe fn set_executable(exe: Name, pin: Option<i32>) {
    EXECUTABLE = exe;
    if let Some(fd) = pin {
        let prefix = b"/proc/self/fd/";
        let out = (&raw mut IMAGE_SOURCE).cast::<u8>();
        ptr::copy_nonoverlapping(prefix.as_ptr(), out, prefix.len());
        *write_id(out.add(prefix.len()), fd as u32).sub(1) = 0;
    }
}

pub(crate) unsafe fn executable() -> Name {
    EXECUTABLE
}

fn checked(rc: i64) -> Result<(), i64> {
    if rc == 0 {
        Ok(())
    } else {
        Err(rc)
    }
}

unsafe fn private(path: Name) -> bool {
    let mut guest = Path::uninit();
    !vfs::private_name(path, guest.as_mut_ptr().cast()).is_null()
}

unsafe fn owner_attribute(key: u64) -> bool {
    key != 0 && equals(key as Name, file_owner::OWNER_ATTR.as_ptr())
}

#[inline(never)]
pub(crate) unsafe fn working_directory(dst: *mut u8, size: usize) -> i64 {
    if size == 0 {
        return -i64::from(libc::EINVAL);
    }
    let mut buf = Path::uninit();
    let host = buf.as_mut_ptr().cast();
    let rc = sys!(libc::SYS_getcwd, host, PATH_MAX);
    if rc < 0 {
        return rc;
    }
    let mut guest = Path::uninit();
    let name = guest.as_mut_ptr().cast();
    let len = vfs::guest_name(name, host);
    if len < 0 && len != -i64::from(libc::ENOENT) {
        return len;
    }
    let (visible, count) = if len < 0 {
        (host.cast_const(), rc as usize)
    } else if len == 0 {
        (b"/\0".as_ptr(), 2)
    } else {
        (name.cast_const(), len as usize + 1)
    };
    if size < count {
        return -i64::from(libc::ERANGE);
    }
    ptr::copy_nonoverlapping(visible, dst, count);
    count as i64
}

unsafe fn in_proc(path: Name) -> bool {
    vfs::prefix_at(path, b"/proc\0".as_ptr(), 5)
}

unsafe fn own_executable_link(path: Name) -> bool {
    if !in_proc(path) || *path.add(5) != b'/' {
        return false;
    }
    let entry = path.add(6);
    if equals(entry, b"self/exe\0".as_ptr()) {
        return true;
    }
    let mut end = entry;
    while (*end).is_ascii_digit() {
        end = end.add(1);
    }
    if end == entry || !equals(end, b"/exe\0".as_ptr()) {
        return false;
    }
    // A fork inherits this image. Compare against the current process now.
    let mut pid = sys!(libc::SYS_getpid);
    while pid != 0 && end != entry {
        end = end.sub(1);
        if *end != b'0' + (pid % 10) as u8 {
            return false;
        }
        pid /= 10;
    }
    pid == 0 && end == entry
}

unsafe fn copy_link(path: Name, r: &Regs) -> i64 {
    let n = vfs::path_length(path).min(r[3] as usize);
    if n != 0 {
        ptr::copy_nonoverlapping(path, r[2] as *mut u8, n);
    }
    n as i64
}

#[inline(never)]
unsafe fn read_proc_link(dir: i64, path: Name, r: &Regs) -> i64 {
    let mut target = Path::uninit();
    let host = target.as_mut_ptr().cast::<u8>();
    let n = sys!(libc::SYS_readlinkat, dir, path, host, PATH_MAX - 1);
    if n < 0 {
        return n;
    }
    host.add(n as usize).write(0);
    let mut guest = Path::uninit();
    let name = guest.as_mut_ptr().cast();
    let len = vfs::guest_name(name, host);
    copy_link(
        if len < 0 {
            host
        } else if len == 0 {
            b"/\0".as_ptr()
        } else {
            name
        },
        r,
    )
}

#[inline(never)]
unsafe fn two_names(nr: i64, r: &Regs, from: vfs::Resolved) -> Outcome {
    let mut buf = Path::uninit();
    let to = vfs::map_name(r[2] as i64, r[3] as Name, buf.as_mut_ptr().cast(), 0)?;
    // Descriptor-only and unresolved names must keep kernel EBADF/ENOTDIR.
    if from.mount.is_some() && to.mount.is_some() && from.mount != to.mount {
        return Err(-i64::from(libc::EXDEV));
    }
    checked(file_owner::parent_access(to.path))?;
    if nr != libc::SYS_linkat {
        checked(file_owner::parent_access(from.path))?;
    }
    let store = vfs::mount_store(from.mount);
    if !store.is_null() && from.mount == to.mount {
        let flags = if nr == libc::SYS_renameat {
            0
        } else {
            r[4] as i64
        };
        return Ok(links::change_names(store, nr, from.path, to.path, flags));
    }
    Ok(sys!(nr, r[0], from.path, r[2], to.path, r[4]))
}

unsafe fn fd_stat(r: &Regs, mapped: *mut u8) -> Outcome {
    let fd = r[0] as i64;
    let st = r[1] as *mut libc::stat;
    checked(sys!(libc::SYS_fstat, fd, st))?;
    // Linux accepts an unaligned result buffer. Never form a reference to
    // it, even when we only inspect a single field after a successful call.
    let kind = (&raw const (*st).st_mode).read_unaligned() & libc::S_IFMT;
    // Private ownership metadata and link stores belong to the Android UID.
    // A sysfs descriptor needs neither a /proc walk nor a stored link count.
    let named = (&raw const (*st).st_uid).read_unaligned() == identity::host_uid()
        && matches!(kind, libc::S_IFREG | libc::S_IFDIR)
        && vfs::directory_name(fd, mapped) >= 0;
    file_owner::owner(st, fd, if named { mapped } else { ptr::null() });
    if named && kind == libc::S_IFREG {
        let count = links::stored_count(mapped);
        if count != 0 {
            (&raw mut (*st).st_nlink).write_unaligned(count as _);
        }
    }
    Ok(0)
}

unsafe fn translate_ids(r: &mut Regs, off: usize) -> (u32, u32) {
    let (uid, gid) = (r[off] as u32, r[off + 1] as u32);
    let who = identity::current_identity();
    let root = who.user.effective == 0;
    if uid == who.user.saved || (root && uid == identity::account_uid()) {
        r[off] = identity::host_uid() as u64;
    }
    if gid == who.group.saved || (root && gid == identity::account_gid()) {
        r[off + 1] = identity::host_gid() as u64;
    }
    (uid, gid)
}

unsafe fn fd_change(nr: i64, r: &mut Regs, mapped: *mut u8) -> Outcome {
    let fd = r[0] as i64;
    let attr = matches!(nr, libc::SYS_fsetxattr | libc::SYS_fremovexattr);
    let rc = file_owner::fd_access(fd, if attr { WriteFile } else { ChangeOwner });
    if attr && owner_attribute(r[1]) && vfs::directory_name(fd, mapped) >= 0 && private(mapped) {
        return Err(-i64::from(libc::EPERM));
    }
    checked(rc)?;
    if nr != libc::SYS_fchown {
        return Ok(sys!(nr, fd, r[1], r[2], r[3], r[4]));
    }
    let (uid, gid) = translate_ids(r, 1);
    let mut st = MaybeUninit::<libc::stat>::uninit();
    if identity::current_identity().user.effective == 0
        && sys!(libc::SYS_fstat, fd, st.as_mut_ptr()) == 0
        && pty_owner::set_slave_owner(st.assume_init_ref(), uid, gid)
    {
        return Ok(0);
    }
    let change = if vfs::directory_name(fd, mapped) >= 0 {
        file_owner::prepare_chown(fd, mapped, uid, gid, r, 1)?
    } else {
        None
    };
    checked(sys!(nr, fd, r[1], r[2]))?;
    Ok(change.map_or(0, |ids| file_owner::store_owner(fd, mapped, ids)))
}

unsafe fn plain_name(nr: i64, r: &Regs, mapped: *mut u8) -> Outcome {
    let follow = !matches!(
        nr,
        libc::SYS_lgetxattr | libc::SYS_lsetxattr | libc::SYS_llistxattr | libc::SYS_lremovexattr
    );
    let target = vfs::map_name(CWD, r[0] as Name, mapped, follow as i32)?;
    let name = target.path;
    let mut lock = LinkLock::new(target);
    lock.link_data(target, mapped)?;
    let attr = matches!(
        nr,
        libc::SYS_setxattr | libc::SYS_lsetxattr | libc::SYS_removexattr | libc::SYS_lremovexattr
    );
    if nr == libc::SYS_truncate || attr {
        let rc = file_owner::write_access(-1, name, WriteFile, false);
        if attr && owner_attribute(r[1]) && private(name) {
            return Err(-i64::from(libc::EPERM));
        }
        checked(rc)?;
    }
    Ok(sys!(nr, name, r[1], r[2], r[3], r[4]))
}

/// None means openat2 supplied its own root. Translating '/' or '..' first
/// would change the meaning of RESOLVE_IN_ROOT and RESOLVE_BENEATH.
unsafe fn follow_mode(nr: i64, r: &Regs, path: &mut Name) -> Option<i32> {
    Some(match nr {
        libc::SYS_readlinkat
        | libc::SYS_renameat
        | libc::SYS_renameat2
        | libc::SYS_unlinkat
        | libc::SYS_mknodat => 0,
        libc::SYS_mkdirat => -1,
        libc::SYS_linkat => r[4] as i32 & libc::AT_SYMLINK_FOLLOW,
        libc::SYS_statx => (r[2] & NO_FOLLOW == 0) as i32,
        libc::SYS_newfstatat | libc::SYS_utimensat | libc::SYS_faccessat2 => {
            (r[3] & NO_FOLLOW == 0) as i32
        }
        libc::SYS_fchownat => (r[4] & NO_FOLLOW == 0) as i32,
        libc::SYS_openat | libc::SYS_openat2 => {
            let mut plain = nr == libc::SYS_openat;
            let mut flags = r[2] as i32;
            if !plain && r[2] != 0 && r[3] >= size_of::<OpenHow>() as u64 {
                let how = (r[2] as *const OpenHow).read_unaligned();
                if how.resolve & (libc::RESOLVE_IN_ROOT | libc::RESOLVE_BENEATH) != 0 {
                    return None;
                }
                if how.resolve & libc::RESOLVE_NO_SYMLINKS != 0 {
                    return Some(vfs::KEEP_SYMLINKS);
                }
                flags = how.flags as i32;
                plain = how.resolve == 0;
            }
            let exclusive = libc::O_CREAT | libc::O_EXCL;
            let follow = flags & libc::O_NOFOLLOW == 0 && flags & exclusive != exclusive;
            // Only the embedded AppImage runtime's ordinary read gets the
            // pinned inode. Leave restricted opens and magic links to Linux.
            if IMAGE_SOURCE[0] != 0
                && plain
                && follow
                && flags & (libc::O_ACCMODE | libc::O_PATH | libc::O_CREAT | libc::O_TRUNC) == 0
                && equals(*path, b"/proc/self/exe\0".as_ptr())
            {
                *path = (&raw const IMAGE_SOURCE).cast();
            }
            follow as i32
        }
        _ => 1,
    })
}

unsafe fn became_link(nr: i64, r: &Regs, rc: i64) -> bool {
    match nr {
        libc::SYS_openat | libc::SYS_openat2 => {
            rc == -i64::from(libc::ELOOP) || rc == -i64::from(libc::ENOENT)
        }
        libc::SYS_newfstatat if rc == 0 => {
            let st = r[2] as *const libc::stat;
            (&raw const (*st).st_mode).read_unaligned() & libc::S_IFMT == libc::S_IFLNK
        }
        libc::SYS_statx if rc == 0 => {
            let st = r[4] as *const Statx;
            u32::from((&raw const (*st).stx_mode).read_unaligned()) & libc::S_IFMT == libc::S_IFLNK
        }
        _ => false,
    }
}

unsafe fn at(nr: i64, r: &mut Regs, mapped: *mut u8) -> Outcome {
    let dir = r[0] as i64;
    let ids = if nr == libc::SYS_fchownat {
        translate_ids(r, 2)
    } else {
        (0, 0)
    };
    let mut path = r[1] as Name;
    if path.is_null() {
        return Ok(sys!(nr, dir, 0, r[2], r[3], r[4]));
    }
    if nr == libc::SYS_readlinkat && own_executable_link(path) {
        return Ok(copy_link(executable(), r));
    }
    let Some(follow) = follow_mode(nr, r, &mut path) else {
        return Ok(sys!(nr, dir, path, r[2], r[3]));
    };
    let target = vfs::map_name(dir, path, mapped, follow)?;
    if matches!(
        nr,
        libc::SYS_linkat | libc::SYS_renameat | libc::SYS_renameat2
    ) {
        return two_names(nr, r, target);
    }
    path = target.path;
    if nr == libc::SYS_fchownat && identity::current_identity().user.effective == 0 {
        let mut st = MaybeUninit::<libc::stat>::uninit();
        if sys!(libc::SYS_newfstatat, dir, path, st.as_mut_ptr(), r[4]) == 0
            && pty_owner::set_slave_owner(st.assume_init_ref(), ids.0, ids.1)
        {
            return Ok(0);
        }
    }
    if nr == libc::SYS_readlinkat
        && r[3] != 0
        && (in_proc(path)
            || (*path != b'/' && vfs::directory_name(dir, mapped) >= 0 && in_proc(mapped)))
    {
        return Ok(read_proc_link(dir, path, r));
    }
    let parent = matches!(
        nr,
        libc::SYS_unlinkat | libc::SYS_mkdirat | libc::SYS_mknodat
    );
    if parent {
        checked(file_owner::parent_access(path))?;
    }
    let by_fd = *path == 0
        && matches!(
            nr,
            libc::SYS_statx | libc::SYS_newfstatat | libc::SYS_fchownat | libc::SYS_faccessat2
        )
        && vfs::directory_name(dir, mapped) >= 0;
    let mut lock = LinkLock::new(target);
    let mut count = if by_fd {
        links::stored_count(mapped)
    } else if parent {
        if nr == libc::SYS_unlinkat && r[2] == 0 && path == mapped && !lock.store.is_null() {
            return Ok(links::change_names(lock.store, nr, path, ptr::null(), 0));
        }
        0
    } else {
        lock.link_data(target, mapped)?
    };
    let (fd, name) = if by_fd {
        (dir, mapped.cast_const())
    } else {
        (-1, path)
    };
    if matches!(nr, libc::SYS_faccessat | libc::SYS_faccessat2) && r[2] & libc::W_OK as u64 != 0 {
        let real = nr == libc::SYS_faccessat || r[3] & libc::AT_EACCESS as u64 == 0;
        checked(file_owner::write_access(fd, name, WriteFile, real))?;
    }
    if matches!(nr, libc::SYS_fchmodat | libc::SYS_fchownat) {
        checked(file_owner::write_access(fd, name, ChangeOwner, false))?;
    }
    let change = if nr == libc::SYS_fchownat {
        file_owner::prepare_chown(fd, name, ids.0, ids.1, r, 2)?
    } else {
        None
    };
    let (flags, arg, last) = (r[2] as i64, r[3] as i64, r[4] as i64);
    let mut rc = if matches!(nr, libc::SYS_openat | libc::SYS_openat2) {
        file_owner::open_owned(&mut lock, nr, dir, path, flags, arg, last)
    } else {
        lock.invoke_link(nr, dir, path, flags, arg, last)
    };
    // First link can replace the inode between readlinkat and open/lstat.
    // Only a confirmed alias justifies repeating the original operation.
    if lock.was_file && became_link(nr, r, rc) {
        count = lock.lookup(mapped, true)?;
        if count != 0 {
            rc = lock.invoke_link(nr, dir, path, flags, arg, last);
        }
    }
    drop(lock);
    if rc != 0 {
        return Ok(rc);
    }
    match nr {
        libc::SYS_newfstatat => {
            let st = r[2] as *mut libc::stat;
            file_owner::owner(st, fd, name);
            if count != 0 {
                (&raw mut (*st).st_nlink).write_unaligned(count as _);
            }
        }
        libc::SYS_statx => {
            let st = r[4] as *mut Statx;
            file_owner::owner_x(st, fd, name);
            if count != 0 {
                (&raw mut (*st).stx_nlink).write_unaligned(count as _);
            }
        }
        libc::SYS_mkdirat if private(name) => return Ok(file_owner::record_creation(-1, name)),
        _ => (),
    }
    Ok(change.map_or(0, |ids| file_owner::store_owner(fd, name, ids)))
}

#[inline(never)]
pub(crate) unsafe fn call(nr: i64, r: &mut Regs) -> Outcome {
    let mut buf = Path::uninit();
    let mapped = buf.as_mut_ptr().cast();
    match nr {
        libc::SYS_fstat => fd_stat(r, mapped),
        libc::SYS_fchmod | libc::SYS_fchown | libc::SYS_fsetxattr | libc::SYS_fremovexattr => {
            fd_change(nr, r, mapped)
        }
        libc::SYS_symlinkat => {
            let name = vfs::map_name(r[1] as i64, r[2] as Name, mapped, 0)?;
            Ok(sys!(nr, r[0], r[1], name.path))
        }
        libc::SYS_inotify_add_watch => {
            let follow = (r[2] & libc::IN_DONT_FOLLOW as u64 == 0) as i32;
            let name = vfs::map_name(CWD, r[1] as Name, mapped, follow)?;
            Ok(sys!(nr, r[0], name.path, r[2]))
        }
        libc::SYS_statfs
        | libc::SYS_truncate
        | libc::SYS_getxattr
        | libc::SYS_setxattr
        | libc::SYS_listxattr
        | libc::SYS_removexattr
        | libc::SYS_lgetxattr
        | libc::SYS_lsetxattr
        | libc::SYS_llistxattr
        | libc::SYS_lremovexattr => plain_name(nr, r, mapped),
        libc::SYS_chdir => {
            let name = vfs::map_name(CWD, r[0] as Name, mapped, 1)?;
            Ok(sys!(nr, name.path))
        }
        _ => at(nr, r, mapped),
    }
}
