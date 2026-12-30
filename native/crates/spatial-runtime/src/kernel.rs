//! The guest owns TLS after the loader jumps. Return the kernel's negative
//! errno directly; even reading musl's errno at that point would be wrong.
#![deny(unsafe_op_in_unsafe_fn)]

pub(crate) const PATH_MAX: usize = libc::PATH_MAX as usize;
pub(crate) const SYS_BIT: u64 = 1 << (libc::SIGSYS - 1);

#[cfg(target_arch = "aarch64")]
#[inline(never)]
pub(crate) unsafe fn invoke(nr: i64, a: i64, b: i64, c: i64, d: i64, e: i64, f: i64) -> i64 {
    let result;
    // Callers supply kernel ABI words and keep any pointed-to data live.
    // Do not promise nomem: the call can mutate guest or runtime storage.
    unsafe {
        core::arch::asm!(
            "svc 0",
            in("x8") nr, inlateout("x0") a => result,
            in("x1") b, in("x2") c, in("x3") d, in("x4") e, in("x5") f,
            options(nostack),
        );
    }
    result
}

// The Linux host fixture runs the same VFS and link transactions without SRT.
#[cfg(not(target_arch = "aarch64"))]
pub(crate) unsafe fn invoke(nr: i64, a: i64, b: i64, c: i64, d: i64, e: i64, f: i64) -> i64 {
    let rc = unsafe { libc::syscall(nr, a, b, c, d, e, f) };
    if rc == -1 {
        -i64::from(unsafe { *libc::__errno_location() })
    } else {
        rc
    }
}

macro_rules! sys {
    ($nr:expr, $a:expr, $b:expr, $c:expr, $d:expr, $e:expr, $f:expr $(,)?) => {
        $crate::kernel::invoke($nr as i64, $a as i64, $b as i64, $c as i64, $d as i64, $e as i64, $f as i64)
    };
    ($nr:expr $(, $arg:expr)* $(,)?) => { sys!($nr $(, $arg)*, 0) };
}

// A critical section may be entered from a guest handler. Keep the actual
// kernel mask (not the outer ucontext's mask) and restore it after unlocking.
// The mask belongs to the acquiring thread; the guard must not be sent or
// dropped on another task.
pub(crate) struct BlockedSignals(u64, core::marker::PhantomData<*mut ()>);

impl BlockedSignals {
    pub(crate) fn block(mask: u64) -> Result<Self, i64> {
        let mut saved = 0;
        // Both words are local, fully initialized arm64 kernel sigsets.
        let rc = unsafe {
            sys!(
                libc::SYS_rt_sigprocmask,
                libc::SIG_BLOCK,
                &raw const mask,
                &raw mut saved,
                size_of::<u64>()
            )
        };
        if rc == 0 {
            Ok(Self(saved, core::marker::PhantomData))
        } else {
            Err(rc)
        }
    }
}

impl Drop for BlockedSignals {
    fn drop(&mut self) {
        unsafe {
            sys!(
                libc::SYS_rt_sigprocmask,
                libc::SIG_SETMASK,
                &raw const self.0,
                0,
                size_of::<u64>()
            );
        }
    }
}

// Session IPC and hardlink transactions need a fresh open description per
// operation. Block asynchronous delivery (including a sent SIGSYS) before
// taking flock: a guest handler can itself enter the same transaction.
pub(crate) struct DirectoryLock {
    pub(crate) fd: i64,
    pub(crate) shared: bool,
    _deferred: BlockedSignals,
}

impl DirectoryLock {
    // Takes ownership of the freshly opened directory, even on failure.
    pub(crate) fn lock(fd: i64, shared: bool) -> Result<Self, i64> {
        if fd < 0 {
            return Err(fd);
        }
        let deferred = BlockedSignals::block(u64::MAX).inspect_err(|_| unsafe {
            sys!(libc::SYS_close, fd);
        })?;
        let guard = Self {
            fd,
            shared,
            _deferred: deferred,
        };
        let mode = if shared { libc::LOCK_SH } else { libc::LOCK_EX };
        let rc = unsafe { sys!(libc::SYS_flock, fd, mode) };
        if rc == 0 {
            Ok(guard)
        } else {
            Err(rc)
        }
    }
}

impl Drop for DirectoryLock {
    fn drop(&mut self) {
        // A concurrent fork may keep our open description alive. Explicitly
        // unlock before close. Never use this for shmat's lifetime locks.
        unsafe {
            sys!(libc::SYS_flock, self.fd, libc::LOCK_UN);
            sys!(libc::SYS_close, self.fd);
        }
        // _deferred restores delivery only after both syscalls.
    }
}

pub(crate) unsafe fn equals(mut a: *const u8, mut b: *const u8) -> bool {
    // Both arguments are NUL-terminated. Stop on the first mismatch,
    // without needing the full length of either string.
    unsafe {
        while *a != 0 && *a == *b {
            a = a.add(1);
            b = b.add(1);
        }
        *a == *b
    }
}

/// Write a decimal field of the inherited credentials, including its delimiter.
/// `p` must have room for the value's digits and the comma.
pub(crate) unsafe fn write_id(mut p: *mut u8, value: u32) -> *mut u8 {
    let mut divisor = 1;
    while value / divisor >= 10 {
        divisor *= 10;
    }
    while divisor != 0 {
        unsafe { p.write(b'0' + (value / divisor % 10) as u8) };
        p = p.wrapping_add(1);
        divisor /= 10;
    }
    unsafe { p.write(b',') };
    p.wrapping_add(1)
}

/// Startup only, while the loader still owns musl and TLS.
pub(crate) unsafe fn fail(message: *const u8) -> ! {
    // All startup labels are terminated in static or loader-owned storage.
    unsafe {
        libc::perror(message.cast());
        libc::exit(1)
    }
}
