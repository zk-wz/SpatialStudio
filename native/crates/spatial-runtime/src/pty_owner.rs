//! The Android owner of a devpts slave never changes. A minor can be reused,
//! so its guest IDs and inode change time must be read and replaced together.

use core::{arch::asm, mem::size_of, ptr};

use crate::identity::host_uid;

// Session ABI on little-endian AArch64: gid, uid, then ctime in nanoseconds.
pub(crate) const PTY_BYTES: usize = (1 << 20) * size_of::<u128>();
static mut TABLE: *mut u128 = ptr::null_mut();
static mut PTS_DEVICE: libc::dev_t = 0;

// The loader supplies a 16-byte-aligned region of the shared session mapping.
pub(crate) unsafe fn init_pty(table: *mut u8, dev: libc::dev_t) {
    TABLE = table.cast();
    PTS_DEVICE = dev;
}

unsafe fn slave_slot(
    device: libc::dev_t,
    rdev: libc::dev_t,
    mode: libc::mode_t,
    uid: u32,
) -> Option<*mut u128> {
    if TABLE.is_null()
        || PTS_DEVICE == 0
        || device != PTS_DEVICE
        || mode & libc::S_IFMT != libc::S_IFCHR
        || uid != host_uid()
        || libc::major(rdev) != 136
    {
        return None;
    }
    // Linux kernel device numbers have 20 minor bits.
    Some(TABLE.add(libc::minor(rdev) as usize))
}

fn slave_time(sec: i64, nsec: i64) -> u64 {
    (sec as u64)
        .wrapping_mul(1_000_000_000)
        .wrapping_add(nsec as u64)
}

pub(crate) unsafe fn slave_ids(
    device: libc::dev_t,
    rdev: libc::dev_t,
    mode: libc::mode_t,
    uid: u32,
    sec: i64,
    nsec: i64,
) -> Option<(u32, u32)> {
    let slot = slave_slot(device, rdev, mode, uid)?;
    let ids: u64;
    let changed: u64;
    // LDAXP alone can tear on baseline ARMv8. A successful exclusive store
    // of the same pair validates the entire 128-bit acquire load.
    asm!(
        "2:",
        "ldaxp {ids}, {changed}, [{slot}]",
        "stxp {status:w}, {ids}, {changed}, [{slot}]",
        "cbnz {status:w}, 2b",
        slot = in(reg) slot,
        ids = out(reg) ids,
        changed = out(reg) changed,
        status = out(reg) _,
        options(nostack, preserves_flags),
    );
    if (ids == 0 && changed == 0) || changed != slave_time(sec, nsec) {
        return None;
    }
    Some(((ids >> 32) as u32, ids as u32))
}

pub(crate) unsafe fn set_slave_owner(st: &libc::stat, uid: u32, gid: u32) -> bool {
    let Some(slot) = slave_slot(st.st_dev, st.st_rdev, st.st_mode, st.st_uid) else {
        return false;
    };
    let changed = slave_time(st.st_ctime, st.st_ctime_nsec);
    let unchanged = |id: u32| if id == u32::MAX { u64::from(id) } else { 0 };
    let keep = (unchanged(uid) << 32) | unchanged(gid);
    let replace = ((u64::from(uid) << 32) | u64::from(gid)) & !keep;

    // Re-evaluate the untouched halves on each retry. A different generation
    // starts with root:root, never with an earlier terminal's credentials.
    asm!(
        "2:",
        "ldaxp {ids}, {old_time}, [{slot}]",
        "cmp {old_time}, {changed}",
        "csel {ids}, {ids}, xzr, eq",
        "and {ids}, {ids}, {keep}",
        "orr {ids}, {ids}, {replace}",
        "stlxp {status:w}, {ids}, {changed}, [{slot}]",
        "cbnz {status:w}, 2b",
        slot = in(reg) slot,
        changed = in(reg) changed,
        keep = in(reg) keep,
        replace = in(reg) replace,
        ids = out(reg) _,
        old_time = out(reg) _,
        status = out(reg) _,
        options(nostack),
    );
    true
}
