//! Session IPC metadata follows the PID slots in the shared peer file.
//! Only the directory lock authorizes a lookup or mutation. A waiter keeps
//! the address and generation of a slot, never a borrow of its contents.

use crate::{identity::current_identity, messages, semaphores, shm, PATH_MAX};
use core::ptr;
use core::sync::atomic::{AtomicPtr, AtomicU32, Ordering};

#[repr(C)]
pub(crate) struct Tables {
    pub(crate) segments: shm::Segments,
    pub(crate) queues: messages::Queues,
    pub(crate) sets: semaphores::Sets,
}

static TABLES: AtomicPtr<Tables> = AtomicPtr::new(ptr::null_mut());
static mut DIRECTORY: [u8; PATH_MAX] = [0; PATH_MAX];

// Startup only. The directory and mapping live until exec or process exit.
pub(crate) unsafe fn attach(source: *const u8, tables: *mut Tables, leader: bool) -> i32 {
    let dir = (&raw mut DIRECTORY).cast::<libc::c_char>();
    libc::snprintf(dir, PATH_MAX, c"%s.shm".as_ptr(), source);
    shm::set_page_size(libc::getauxval(libc::AT_PAGESZ));
    if leader && libc::mkdir(dir, 0o700) != 0 && *libc::__errno_location() != libc::EEXIST {
        return -1;
    }
    TABLES.store(tables, Ordering::Release);
    0
}

pub(crate) fn available() -> bool {
    !TABLES.load(Ordering::Acquire).is_null()
}

pub(crate) unsafe fn call(nr: i64, regs: &[u64; 31]) -> i64 {
    match nr {
        libc::SYS_msgget | libc::SYS_msgctl | libc::SYS_msgsnd | libc::SYS_msgrcv => {
            messages::call(nr, regs)
        }
        libc::SYS_semget | libc::SYS_semctl | libc::SYS_semop | libc::SYS_semtimedop => {
            semaphores::call(nr, regs)
        }
        libc::SYS_shmget | libc::SYS_shmctl | libc::SYS_shmat | libc::SYS_shmdt => {
            shm::call(nr, regs)
        }
        _ => unreachable!(),
    }
}

pub(crate) struct Lock(i64);

impl Lock {
    // Every acquisition needs an independent open file description, including
    // concurrent operations in one process or its fork children.
    pub(crate) unsafe fn acquire() -> Result<Self, i64> {
        let fd = sys!(
            libc::SYS_openat,
            libc::AT_FDCWD,
            &raw const DIRECTORY,
            libc::O_DIRECTORY | libc::O_CLOEXEC
        );
        if fd < 0 {
            return Err(fd);
        }
        let guard = Self(fd);
        let rc = sys!(libc::SYS_flock, fd, libc::LOCK_EX);
        if rc != 0 {
            return Err(rc);
        }
        Ok(guard)
    }

    pub(crate) fn dir(&self) -> i64 {
        self.0
    }

    pub(crate) fn tables(&mut self) -> &mut Tables {
        // All participants use LOCK_EX; the only accesses outside the lock
        // are the kernel's atomic futex comparisons on permanent wait words.
        unsafe { &mut *TABLES.load(Ordering::Acquire) }
    }
}

impl Drop for Lock {
    fn drop(&mut self) {
        unsafe { sys!(libc::SYS_close, self.0) };
    }
}

#[repr(transparent)]
pub(crate) struct Generation(AtomicU32);

pub(crate) struct Wait {
    address: usize,
    previous: u32,
}

impl Generation {
    pub(crate) fn observe(&self) -> Wait {
        Wait {
            address: self.0.as_ptr() as usize,
            previous: self.0.load(Ordering::Relaxed),
        }
    }

    pub(crate) unsafe fn changed(&self) {
        // Writers already hold LOCK_EX. Never reset the word on slot reuse.
        let next = self.0.load(Ordering::Relaxed).wrapping_add(1);
        self.0.store(next, Ordering::Release);
        sys!(libc::SYS_futex, self.0.as_ptr(), libc::FUTEX_WAKE, i32::MAX);
    }
}

impl Wait {
    pub(crate) unsafe fn sleep(self, timeout: *const libc::timespec) -> i64 {
        sys!(
            libc::SYS_futex,
            self.address,
            libc::FUTEX_WAIT,
            self.previous,
            timeout
        )
    }
}

pub(crate) unsafe fn seconds_now() -> i64 {
    let mut time = libc::timespec {
        tv_sec: 0,
        tv_nsec: 0,
    };
    if sys!(libc::SYS_clock_gettime, libc::CLOCK_REALTIME, &raw mut time) == 0 {
        time.tv_sec
    } else {
        0
    }
}

pub(crate) fn next_id(next: &mut u32) -> i32 {
    let id = (*next % i32::MAX as u32) as i32 + 1;
    *next = next.wrapping_add(1);
    id
}

// Linux arm64 ipc64_perm. Make the padding explicit so IPC_STAT copies
// initialized bytes, including the gap before the two reserved longs.
#[repr(C)]
#[derive(Clone, Copy, Default)]
pub(crate) struct Permissions {
    pub(crate) key: i32,
    uid: u32,
    gid: u32,
    cuid: u32,
    cgid: u32,
    pub(crate) mode: u32,
    sequence: u16,
    padding: [u16; 3],
    reserved: [u64; 2],
}

const _: () = assert!(size_of::<Permissions>() == 48);

impl Permissions {
    pub(crate) unsafe fn owner(key: i32, flags: i32) -> Self {
        let who = current_identity();
        let uid = who.user.effective;
        let gid = who.group.effective;
        Self {
            key,
            uid,
            gid,
            cuid: uid,
            cgid: gid,
            mode: flags as u32 & 0o777,
            ..Self::default()
        }
    }

    pub(crate) unsafe fn can_control(&self) -> bool {
        let uid = current_identity().user.effective;
        uid == 0 || self.uid == uid || self.cuid == uid
    }

    pub(crate) unsafe fn permits(&self, bits: u32) -> bool {
        let who = current_identity();
        let uid = who.user.effective;
        if uid == 0 {
            return true;
        }
        let group = |gid| self.gid == gid || self.cgid == gid;
        let shift = if self.uid == uid || self.cuid == uid {
            6
        } else if group(who.group.effective)
            || (0..who.count).any(|i| group(*who.groups.add(i as usize)))
        {
            3
        } else {
            0
        };
        (self.mode >> shift) & bits == bits
    }

    pub(crate) unsafe fn existing(&self, id: i32, flags: i32, too_small: bool) -> i64 {
        if flags & libc::IPC_CREAT != 0 && flags & libc::IPC_EXCL != 0 {
            return -i64::from(libc::EEXIST);
        }
        if too_small {
            return -i64::from(libc::EINVAL);
        }
        let requested = (flags | flags >> 3 | flags >> 6) & 7;
        if !self.permits(requested as u32) {
            return -i64::from(libc::EACCES);
        }
        i64::from(id)
    }

    // IPC_SET takes just these fields, not the creator or the key.
    pub(crate) unsafe fn update(&mut self, src: *const Self, preserve: u32) {
        self.uid = (&raw const (*src).uid).read_unaligned();
        self.gid = (&raw const (*src).gid).read_unaligned();
        self.mode = self.mode & preserve | ((&raw const (*src).mode).read_unaligned() & 0o777);
    }
}
