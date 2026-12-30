//! A shared segment outlives its key. Each shmat holds a byte lock through
//! its mmap's open file description, even across close, fork and process exit.

use crate::ipc::{next_id, seconds_now, Lock, Permissions};
use crate::write_id;
use core::mem::size_of;

const SEGMENTS: usize = 4096;
const SHM_DEST: u32 = 0o1000;
const SHM_RDONLY: u64 = 0o10000;
const SHM_RND: u64 = 0o20000;

#[repr(C)]
#[derive(Clone, Copy, Default)]
struct SegmentInfo {
    perm: Permissions,
    size: u64,
    atime: i64,
    dtime: i64,
    ctime: i64,
    cpid: i32,
    lpid: i32,
    nattch: u64,
    reserved: [u64; 2],
}

const _: () = assert!(size_of::<SegmentInfo>() == 112);

#[repr(C)]
struct Segment {
    info: SegmentInfo,
    id: i32,
    slots: u32,
}

#[repr(C)]
pub(crate) struct Segments {
    next: u32,
    slots: [Segment; SEGMENTS],
}

#[derive(Clone, Copy)]
struct Attachment {
    address: u64,
    size: u64,
    id: i32,
}

// Process-local, inherited with the mappings at fork. Accessed under the
// same session directory lock as the shared segment metadata.
static mut ATTACHED: [Attachment; SEGMENTS] = [Attachment {
    address: 0,
    size: 0,
    id: 0,
}; SEGMENTS];
static mut PAGE_BYTES: u64 = 0;

pub(crate) unsafe fn set_page_size(bytes: u64) {
    PAGE_BYTES = bytes;
}

unsafe fn name(id: i32) -> [u8; 16] {
    let mut bytes = [0; 16];
    *write_id(bytes.as_mut_ptr(), id as u32).sub(1) = 0;
    bytes
}

fn byte_lock(kind: i32, index: u32) -> libc::flock {
    libc::flock {
        l_type: kind as i16,
        l_whence: libc::SEEK_SET as i16,
        l_start: index.into(),
        l_len: 1,
        l_pid: 0,
    }
}

impl Segment {
    fn removed(&self) -> bool {
        self.info.perm.mode & SHM_DEST != 0
    }

    unsafe fn mapping_slots(&mut self, fd: i64) -> Result<u32, i64> {
        let mut count = 0;
        let mut high = 0;
        let mut free = self.slots;
        for i in 0..self.slots {
            let mut lock = byte_lock(libc::F_WRLCK, i);
            let rc = sys!(libc::SYS_fcntl, fd, libc::F_OFD_GETLK, &raw mut lock);
            if rc < 0 {
                return Err(rc);
            }
            if lock.l_type == libc::F_UNLCK as i16 {
                free = free.min(i);
            } else {
                count += 1;
                high = i + 1;
            }
        }
        self.slots = high;
        self.info.nattch = count;
        Ok(free)
    }

    unsafe fn claim(&mut self, fd: i64, free: u32) -> i64 {
        let lock = byte_lock(libc::F_RDLCK, free);
        let rc = sys!(libc::SYS_fcntl, fd, libc::F_OFD_SETLK, &raw const lock);
        if rc == 0 && free >= self.slots {
            self.slots = free + 1;
        }
        rc
    }

    unsafe fn refresh(&mut self, dir: i64) -> Result<u32, i64> {
        let file = name(self.id);
        let fd = sys!(
            libc::SYS_openat,
            dir,
            file.as_ptr(),
            libc::O_RDONLY | libc::O_CLOEXEC
        );
        if fd < 0 {
            return Err(fd);
        }
        let scanned = self.mapping_slots(fd);
        sys!(libc::SYS_close, fd);
        let free = scanned?;
        if self.info.nattch != 0 || !self.removed() {
            return Ok(free);
        }
        let rc = sys!(libc::SYS_unlinkat, dir, file.as_ptr(), 0);
        if rc != 0 {
            return Err(rc);
        }
        self.id = 0;
        Ok(free)
    }

    unsafe fn attach(
        &mut self,
        dir: i64,
        mut address: u64,
        flags: u64,
        local: &mut [Attachment],
        free: Option<u32>,
    ) -> i64 {
        let readonly = flags & SHM_RDONLY != 0;
        if !self.info.perm.permits(if readonly { 4 } else { 6 }) {
            return -i64::from(libc::EACCES);
        }
        if flags & !(SHM_RDONLY | SHM_RND) != 0 {
            return -i64::from(libc::EOPNOTSUPP);
        }
        if flags & SHM_RND != 0 {
            address &= !PAGE_BYTES.wrapping_sub(1);
        }
        let Some(slot) = local.iter_mut().find(|m| m.id == 0) else {
            return -i64::from(libc::ENOMEM);
        };
        let file = name(self.id);
        let access = if readonly {
            libc::O_RDONLY
        } else {
            libc::O_RDWR
        };
        let fd = sys!(
            libc::SYS_openat,
            dir,
            file.as_ptr(),
            libc::O_CLOEXEC | access
        );
        if fd < 0 {
            return fd;
        }
        // A removed segment was just scanned for liveness under this same
        // directory lock. Still claim a lock on the new open description.
        let rc = match free.map_or_else(|| self.mapping_slots(fd), Ok) {
            Ok(index) => self.claim(fd, index),
            Err(rc) => rc,
        };
        if rc != 0 {
            sys!(libc::SYS_close, fd);
            return rc;
        }
        let prot = libc::PROT_READ | if readonly { 0 } else { libc::PROT_WRITE };
        let fixed = if address != 0 {
            libc::MAP_FIXED_NOREPLACE
        } else {
            0
        };
        let size = self.info.size;
        let addr = sys!(
            libc::SYS_mmap,
            address,
            size,
            prot,
            libc::MAP_SHARED | fixed,
            fd
        );
        sys!(libc::SYS_close, fd);
        if addr < 0 {
            return addr;
        }
        *slot = Attachment {
            address: addr as u64,
            size,
            id: self.id,
        };
        self.info.nattch += 1;
        self.info.atime = seconds_now();
        self.info.lpid = sys!(libc::SYS_getpid) as i32;
        addr
    }

    unsafe fn control(&mut self, dir: i64, command: u64, arg: *mut SegmentInfo) -> i64 {
        if command == libc::IPC_STAT as u64 {
            if !self.info.perm.permits(4) {
                return -i64::from(libc::EACCES);
            }
            if arg.is_null() {
                return -i64::from(libc::EFAULT);
            }
            arg.write_unaligned(self.info);
            return 0;
        }
        if command != libc::IPC_RMID as u64 && command != libc::IPC_SET as u64 {
            return -i64::from(libc::EINVAL);
        }
        if !self.info.perm.can_control() {
            return -i64::from(libc::EPERM);
        }
        if command == libc::IPC_SET as u64 {
            if arg.is_null() {
                return -i64::from(libc::EFAULT);
            }
            self.info.perm.update(&raw const (*arg).perm, SHM_DEST);
            self.info.ctime = seconds_now();
            return 0;
        }
        let old = self.info.perm;
        self.info.perm.key = libc::IPC_PRIVATE;
        self.info.perm.mode |= SHM_DEST;
        if let Err(rc) = self.refresh(dir) {
            self.info.perm = old;
            return rc;
        }
        0
    }
}

impl Segments {
    unsafe fn obtain(&mut self, dir: i64, key: i32, size: u64, flags: i32) -> i64 {
        if key != libc::IPC_PRIVATE {
            for slot in &self.slots {
                if slot.id != 0 && slot.info.perm.key == key {
                    return slot
                        .info
                        .perm
                        .existing(slot.id, flags, size > slot.info.size);
                }
            }
            if flags & libc::IPC_CREAT == 0 {
                return -i64::from(libc::ENOENT);
            }
        }
        if size == 0 || size > i64::MAX as u64 - PAGE_BYTES {
            return -i64::from(libc::EINVAL);
        }
        for _ in 0..SEGMENTS {
            let id = next_id(&mut self.next);
            let slot = &mut self.slots[id as usize % SEGMENTS];
            if slot.id != 0 && slot.removed() {
                if let Err(rc) = slot.refresh(dir) {
                    return rc;
                }
            }
            if slot.id != 0 {
                continue;
            }
            let file = name(id);
            let fd = sys!(
                libc::SYS_openat,
                dir,
                file.as_ptr(),
                libc::O_CREAT | libc::O_EXCL | libc::O_RDWR | libc::O_CLOEXEC,
                0o600
            );
            if fd < 0 {
                return fd;
            }
            let rc = sys!(libc::SYS_ftruncate, fd, size);
            sys!(libc::SYS_close, fd);
            if rc < 0 {
                sys!(libc::SYS_unlinkat, dir, file.as_ptr(), 0);
                return rc;
            }
            slot.info = SegmentInfo {
                perm: Permissions::owner(key, flags),
                size,
                ctime: seconds_now(),
                cpid: sys!(libc::SYS_getpid) as i32,
                ..SegmentInfo::default()
            };
            slot.id = id;
            return id.into();
        }
        -i64::from(libc::ENOSPC)
    }

    unsafe fn detach(&mut self, dir: i64, address: u64, local: &mut [Attachment]) -> i64 {
        let Some(slot) = local.iter_mut().find(|m| m.id != 0 && m.address == address) else {
            return -i64::from(libc::EINVAL);
        };
        let rc = sys!(libc::SYS_munmap, address, slot.size);
        if rc != 0 {
            return rc;
        }
        let id = core::mem::replace(&mut slot.id, 0);
        let segment = &mut self.slots[id as usize % SEGMENTS];
        if segment.id == id {
            segment.info.dtime = seconds_now();
            segment.info.lpid = sys!(libc::SYS_getpid) as i32;
            // munmap committed. IPC_STAT or slot reuse can retry a failed reap.
            if segment.removed() {
                let _ = segment.refresh(dir);
            }
        }
        0
    }
}

#[inline(never)]
pub(crate) unsafe fn call(nr: i64, args: &[u64; 31]) -> i64 {
    let mut lock = match Lock::acquire() {
        Ok(lock) => lock,
        Err(rc) => return rc,
    };
    let dir = lock.dir();
    let segments = &mut lock.tables().segments;
    let id = args[0] as i32;
    if nr == libc::SYS_shmget {
        return segments.obtain(dir, id, args[1], args[2] as i32);
    }
    if nr == libc::SYS_shmdt {
        return segments.detach(dir, args[0], &mut *(&raw mut ATTACHED));
    }
    if id <= 0 {
        return -i64::from(libc::EINVAL);
    }
    let segment = &mut segments.slots[id as usize % SEGMENTS];
    if segment.id != id {
        return -i64::from(libc::EINVAL);
    }
    let mut free = None;
    if (nr == libc::SYS_shmctl && args[1] == libc::IPC_STAT as u64) || segment.removed() {
        free = match segment.refresh(dir) {
            Ok(index) => Some(index),
            Err(rc) => return rc,
        };
        if segment.id == 0 {
            return -i64::from(libc::EINVAL);
        }
    }
    if nr == libc::SYS_shmat {
        segment.attach(dir, args[1], args[2], &mut *(&raw mut ATTACHED), free)
    } else {
        segment.control(dir, args[1], args[2] as *mut SegmentInfo)
    }
}
