//! The guest owns TLS after the loader jumps. Return the kernel's negative
//! errno directly; even reading musl's errno at that point would be wrong.

pub(crate) const PATH_MAX: usize = libc::PATH_MAX as usize;
pub(crate) const SYS_BIT: u64 = 1 << (libc::SIGSYS - 1);

#[cfg(target_arch = "aarch64")]
#[inline(never)]
pub(crate) unsafe fn invoke(nr: i64, a: i64, b: i64, c: i64, d: i64, e: i64, f: i64) -> i64 {
    let result;
    core::arch::asm!(
        "svc 0",
        in("x8") nr, inlateout("x0") a => result,
        in("x1") b, in("x2") c, in("x3") d, in("x4") e, in("x5") f,
        options(nostack),
    );
    result
}

// The Linux host fixture runs the same VFS and link transactions without SRT.
#[cfg(not(target_arch = "aarch64"))]
pub(crate) unsafe fn invoke(nr: i64, a: i64, b: i64, c: i64, d: i64, e: i64, f: i64) -> i64 {
    let rc = libc::syscall(nr, a, b, c, d, e, f);
    if rc == -1 {
        -i64::from(*libc::__errno_location())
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

pub(crate) unsafe fn equals(mut a: *const u8, mut b: *const u8) -> bool {
    while *a != 0 && *a == *b {
        a = a.add(1);
        b = b.add(1);
    }
    *a == *b
}

/// Write a decimal field of the inherited credentials, including its delimiter.
pub(crate) unsafe fn write_id(mut p: *mut u8, value: u32) -> *mut u8 {
    let mut divisor = 1;
    while value / divisor >= 10 {
        divisor *= 10;
    }
    while divisor != 0 {
        *p = b'0' + (value / divisor % 10) as u8;
        p = p.add(1);
        divisor /= 10;
    }
    *p = b',';
    p.add(1)
}

/// Startup only, while the loader still owns musl and TLS.
pub(crate) unsafe fn fail(message: *const u8) -> ! {
    libc::perror(message.cast());
    libc::exit(1)
}
