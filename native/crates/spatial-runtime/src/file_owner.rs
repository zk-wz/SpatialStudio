//! Private inodes persist guest ownership across aliases, renames and sessions.
//! These attributes never confer privileges on exec or change Android access.

use core::mem::{size_of, MaybeUninit};
use core::ptr;

use crate::identity::{account_gid, account_uid, current_identity, host_gid, host_uid};
use crate::links::LinkLock;
use crate::managed_files::managed_inode;
use crate::pty_owner::slave_ids;
use crate::vfs::{directory_name, path_length, prefix_at, private_name};
use crate::{write_id, OpenHow, Statx, PATH_MAX};

pub(crate) const OWNER_ATTR: &[u8] = b"user.srt.owner\0";

#[repr(C)]
#[derive(Clone, Copy, PartialEq, Eq)]
pub(crate) struct FileIds {
    uid: u32,
    gid: u32,
}

impl FileIds {
    const ROOT: Self = Self { uid: 0, gid: 0 };

    fn supports_owner(self, mode: libc::mode_t) -> bool {
        self.uid == host_uid() && matches!(mode & libc::S_IFMT, libc::S_IFREG | libc::S_IFDIR)
    }
}

// /run also contains system state such as PAM and sudo timestamps. Only the
// ordinary account's own runtime subtree defaults to that account.
unsafe fn user_runtime(guest: *const u8) -> bool {
    let prefix = b"/run/user";
    if !prefix_at(guest, prefix.as_ptr(), prefix.len()) || *guest.add(prefix.len()) != b'/' {
        return false;
    }
    let mut uid = [0u8; 11];
    let start = uid.as_mut_ptr();
    let end = write_id(start, account_uid()).sub(1);
    end.write(0);
    prefix_at(
        guest.add(prefix.len() + 1),
        start,
        end.offset_from(start) as usize,
    )
}

// Older installations have no ownership xattrs. Preserve existing user trees
// and temporary workspaces while keeping system files owned by guest root.
unsafe fn original_owner(guest: *const u8) -> FileIds {
    let under = |prefix: &[u8]| prefix_at(guest, prefix.as_ptr(), prefix.len());
    if under(b"/home")
        || under(b"/tmp")
        || under(b"/var/tmp")
        || user_runtime(guest)
        || under(b"/dev/shm")
    {
        FileIds {
            uid: account_uid(),
            gid: account_gid(),
        }
    } else {
        FileIds::ROOT
    }
}

unsafe fn file_owner(fd: i64, path: *const u8, guest: *const u8) -> FileIds {
    let mut ids = MaybeUninit::<FileIds>::uninit();
    let mut read = |nr: i64, target: i64| {
        sys!(
            nr,
            target,
            OWNER_ATTR.as_ptr(),
            ids.as_mut_ptr(),
            size_of::<FileIds>()
        )
    };
    let mut n = if fd >= 0 {
        read(libc::SYS_fgetxattr, fd)
    } else {
        0
    };
    // O_PATH descriptors do not support fgetxattr.
    if fd < 0 || n == -i64::from(libc::EBADF) {
        n = read(libc::SYS_lgetxattr, path as i64);
    }
    if n == size_of::<FileIds>() as i64 {
        ids.assume_init()
    } else {
        original_owner(guest)
    }
}

pub(crate) unsafe fn store_owner(fd: i64, path: *const u8, ids: FileIds) -> i64 {
    let (nr, target) = if fd >= 0 {
        (libc::SYS_fsetxattr, fd)
    } else {
        (libc::SYS_lsetxattr, path as i64)
    };
    sys!(
        nr,
        target,
        OWNER_ATTR.as_ptr(),
        &raw const ids,
        size_of::<FileIds>(),
        0
    )
}

// stat and statx expose the same inode, but statx only permits updates to the
// fields named by its result mask. Resolve once before touching guest memory.
struct FileStatus {
    device: libc::dev_t,
    inode: libc::ino_t,
    rdev: libc::dev_t,
    mode: libc::mode_t,
    changed: (i64, i64),
    host: FileIds,
}

impl FileStatus {
    unsafe fn ownership(&self, fd: i64, path: *const u8) -> (FileIds, bool) {
        let (sec, nsec) = self.changed;
        if let Some((uid, gid)) =
            slave_ids(self.device, self.rdev, self.mode, self.host.uid, sec, nsec)
        {
            return (FileIds { uid, gid }, false);
        }
        if let Some(file) = managed_inode(self.device, self.inode, sec, nsec) {
            return (FileIds::ROOT, file.setuid);
        }
        if self.host.uid != host_uid() && self.host.gid != host_gid() {
            return (self.host, false);
        }
        if self.host.supports_owner(self.mode) {
            let mut guest = MaybeUninit::<[u8; PATH_MAX]>::uninit();
            let name = private_name(path, guest.as_mut_ptr().cast());
            if !name.is_null() {
                let mut ids = file_owner(fd, path, name);
                if self.host.gid != host_gid() {
                    ids.gid = self.host.gid;
                }
                return (ids, false);
            }
        }
        let who = current_identity();
        let mut ids = self.host;
        if ids.uid == host_uid() {
            ids.uid = who.user.saved;
        }
        if ids.gid == host_gid() {
            ids.gid = who.group.saved;
        }
        (ids, false)
    }
}

pub(crate) unsafe fn owner(out: *mut libc::stat, fd: i64, path: *const u8) {
    let st = out.read_unaligned();
    let file = FileStatus {
        device: st.st_dev,
        inode: st.st_ino,
        rdev: st.st_rdev,
        mode: st.st_mode,
        changed: (st.st_ctime, st.st_ctime_nsec),
        host: FileIds {
            uid: st.st_uid,
            gid: st.st_gid,
        },
    };
    let (ids, setuid) = file.ownership(fd, path);
    (&raw mut (*out).st_uid).write_unaligned(ids.uid);
    (&raw mut (*out).st_gid).write_unaligned(ids.gid);
    if setuid {
        (&raw mut (*out).st_mode).write_unaligned(st.st_mode | libc::S_ISUID);
    }
}

pub(crate) unsafe fn owner_x(out: *mut Statx, fd: i64, path: *const u8) {
    let st = out.read_unaligned();
    let file = FileStatus {
        device: libc::makedev(st.stx_dev_major, st.stx_dev_minor),
        inode: st.stx_ino,
        rdev: libc::makedev(st.stx_rdev_major, st.stx_rdev_minor),
        mode: st.stx_mode as libc::mode_t,
        changed: (st.stx_ctime.tv_sec, st.stx_ctime.tv_nsec as i64),
        host: FileIds {
            uid: st.stx_uid,
            gid: st.stx_gid,
        },
    };
    let (ids, setuid) = file.ownership(fd, path);
    if st.stx_mask & libc::STATX_UID != 0 {
        (&raw mut (*out).stx_uid).write_unaligned(ids.uid);
    }
    if st.stx_mask & libc::STATX_GID != 0 {
        (&raw mut (*out).stx_gid).write_unaligned(ids.gid);
    }
    if setuid && st.stx_mask & libc::STATX_MODE != 0 {
        (&raw mut (*out).stx_mode).write_unaligned(st.stx_mode | libc::S_ISUID as u16);
    }
}

unsafe fn stat_target(fd: i64, path: *const u8) -> Result<libc::stat, i64> {
    let mut st = MaybeUninit::<libc::stat>::uninit();
    let rc = if fd >= 0 {
        sys!(libc::SYS_fstat, fd, st.as_mut_ptr())
    } else {
        sys!(
            libc::SYS_newfstatat,
            libc::AT_FDCWD,
            path,
            st.as_mut_ptr(),
            libc::AT_SYMLINK_NOFOLLOW
        )
    };
    if rc == 0 {
        Ok(st.assume_init())
    } else {
        Err(rc)
    }
}

struct PrivateFile {
    mode: libc::mode_t,
    host: FileIds,
    guest: FileIds,
}

unsafe fn private_file(fd: i64, path: *const u8) -> Result<Option<PrivateFile>, i64> {
    let mut guest = MaybeUninit::<[u8; PATH_MAX]>::uninit();
    let name = private_name(path, guest.as_mut_ptr().cast());
    if name.is_null() {
        return Ok(None);
    }
    let st = stat_target(fd, path)?;
    let host = FileIds {
        uid: st.st_uid,
        gid: st.st_gid,
    };
    if !host.supports_owner(st.st_mode) {
        return Ok(None);
    }
    Ok(Some(PrivateFile {
        mode: st.st_mode,
        host,
        guest: file_owner(fd, path, name),
    }))
}

// Keep the actual chown on the Android owner. The caller commits any change
// to guest IDs only after the kernel operation succeeds.
pub(crate) unsafe fn prepare_chown(
    fd: i64,
    path: *const u8,
    uid: u32,
    gid: u32,
    regs: &mut [u64; 31],
    off: usize,
) -> Result<Option<FileIds>, i64> {
    let Some(file) = private_file(fd, path)? else {
        return Ok(None);
    };
    let who = current_identity();
    let mut ids = file.guest;
    if who.user.fs != 0
        && (who.user.fs != ids.uid
            || (uid != u32::MAX && uid != ids.uid)
            || (gid != u32::MAX && gid != ids.gid && !who.member_of(who.group.fs, gid)))
    {
        return Err(-i64::from(libc::EPERM));
    }
    if uid != u32::MAX {
        regs[off] = file.host.uid as u64;
        ids.uid = uid;
    }
    if gid != u32::MAX {
        regs[off + 1] = file.host.gid as u64;
        ids.gid = gid;
    }
    Ok((ids != file.guest).then_some(ids))
}

pub(crate) unsafe fn record_creation(fd: i64, path: *const u8) -> i64 {
    let who = current_identity();
    let ids = FileIds {
        uid: who.user.fs,
        gid: who.group.fs,
    };
    let mut rc = store_owner(fd, path, ids);
    if rc != -i64::from(libc::EACCES) {
        return rc;
    }
    // user.* requires write permission even for the owner. Only adjust a new
    // inode, by stable descriptor, then restore its exact post-umask mode.
    let target = if fd >= 0 {
        fd
    } else {
        sys!(
            libc::SYS_openat,
            libc::AT_FDCWD,
            path,
            libc::O_DIRECTORY | libc::O_NOFOLLOW | libc::O_CLOEXEC
        )
    };
    if target < 0 {
        return target;
    }
    if let Ok(st) = stat_target(target, path) {
        if st.st_mode & libc::S_IWUSR == 0
            && sys!(libc::SYS_fchmod, target, st.st_mode | libc::S_IWUSR) == 0
        {
            rc = store_owner(target, path, ids);
            let restore = sys!(libc::SYS_fchmod, target, st.st_mode);
            if restore != 0 {
                rc = restore;
            }
        }
    }
    if fd < 0 {
        sys!(libc::SYS_close, target);
    }
    rc
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub(crate) enum WriteKind {
    WriteFile,
    WriteParent,
    CreateFile,
    ChangeOwner,
}

// These checks constrain only writes to private guest storage. A zero result
// leaves the actual operation and Android's access checks intact.
pub(crate) unsafe fn write_access(fd: i64, path: *const u8, kind: WriteKind, real: bool) -> i64 {
    let who = current_identity();
    let uid = if real { who.user.real } else { who.user.fs };
    if uid == 0 {
        return 0;
    }
    let file = match private_file(fd, path) {
        Ok(Some(file)) => file,
        Err(rc) if rc == -i64::from(libc::ENOENT) && kind == WriteKind::CreateFile => return rc,
        _ => return 0,
    };
    if kind == WriteKind::ChangeOwner {
        return if uid == file.guest.uid {
            0
        } else {
            -i64::from(libc::EPERM)
        };
    }
    let gid = if real { who.group.real } else { who.group.fs };
    let shift = if uid == file.guest.uid {
        6
    } else if who.member_of(gid, file.guest.gid) {
        3
    } else {
        0
    };
    let needed = if kind == WriteKind::WriteParent {
        libc::W_OK | libc::X_OK
    } else {
        libc::W_OK
    } as libc::mode_t;
    if (file.mode >> shift) & needed == needed {
        0
    } else {
        -i64::from(libc::EACCES)
    }
}

pub(crate) unsafe fn parent_access(path: *const u8) -> i64 {
    if current_identity().user.fs == 0 || *path != b'/' {
        return 0;
    }
    let mut n = path_length(path);
    while n != 0 && *path.add(n - 1) != b'/' {
        n -= 1;
    }
    if n <= 1 {
        return 0;
    }
    let mut buffer = MaybeUninit::<[u8; PATH_MAX]>::uninit();
    let parent = buffer.as_mut_ptr().cast::<u8>();
    ptr::copy_nonoverlapping(path, parent, n - 1);
    parent.add(n - 1).write(0);
    write_access(-1, parent, WriteKind::WriteParent, false)
}

pub(crate) unsafe fn fd_access(fd: i64, kind: WriteKind) -> i64 {
    let mut buffer = MaybeUninit::<[u8; PATH_MAX]>::uninit();
    let path = buffer.as_mut_ptr().cast::<u8>();
    if current_identity().user.fs == 0 || directory_name(fd, path) < 0 {
        return 0;
    }
    write_access(fd, path, kind, false)
}

// An O_CREAT reopen must not transfer ownership. Only a successful exclusive
// creation distinguishes a new file from an existing one in the face of races.
pub(crate) unsafe fn open_owned(
    lock: &mut LinkLock,
    nr: i64,
    dir: i64,
    path: *const u8,
    flags: i64,
    mode: i64,
    size: i64,
) -> i64 {
    let modern = nr == libc::SYS_openat2;
    let how = flags as *const OpenHow;
    if modern && (how.is_null() || mode != size_of::<OpenHow>() as i64) {
        return lock.invoke_link(nr, dir, path, flags, mode, size);
    }
    let bits = if modern {
        (&raw const (*how).flags).read_unaligned() as i64
    } else {
        flags
    };
    let requested = bits as i32;
    let temporary = requested & libc::O_TMPFILE == libc::O_TMPFILE;
    let path_only = requested & libc::O_PATH != 0;
    let create = requested & libc::O_CREAT != 0;
    let writing = requested & (libc::O_ACCMODE | libc::O_TRUNC) != 0;
    if !path_only && (writing || create) {
        let kind = if create {
            WriteKind::CreateFile
        } else {
            WriteKind::WriteFile
        };
        let mut rc = write_access(-1, path, kind, false);
        if rc == -i64::from(libc::ENOENT) {
            rc = parent_access(path);
        } else if !writing {
            rc = 0;
        }
        if rc != 0 {
            return rc;
        }
    }
    let mut guest = MaybeUninit::<[u8; PATH_MAX]>::uninit();
    if path_only
        || (!create && !temporary)
        || private_name(path, guest.as_mut_ptr().cast()).is_null()
    {
        return lock.invoke_link(nr, dir, path, flags, mode, size);
    }
    // Name-based link stores cannot publish unnamed inodes. O_EXCL requests
    // a temporary file that cannot be published, so the kernel can provide it.
    if temporary && !lock.store.is_null() && requested & libc::O_EXCL == 0 {
        return -i64::from(libc::EOPNOTSUPP);
    }
    let exclusive = if temporary {
        bits
    } else {
        bits | i64::from(libc::O_EXCL)
    };
    let copy;
    let arg = if modern {
        copy = OpenHow {
            flags: exclusive as u64,
            ..how.read_unaligned()
        };
        (&raw const copy) as i64
    } else {
        exclusive
    };
    let fd = lock.invoke_link(nr, dir, path, arg, mode, size);
    if fd == -i64::from(libc::EEXIST) && exclusive != bits {
        return lock.invoke_link(nr, dir, path, flags, mode, size);
    }
    if fd >= 0 {
        let rc = record_creation(fd, path);
        if rc != 0 {
            sys!(libc::SYS_close, fd);
            return rc;
        }
    }
    fd
}
