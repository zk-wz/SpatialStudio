//! Only the launcher's inode and change-time snapshot can grant setuid on exec.

use core::{mem::size_of, ptr, slice};

pub(crate) struct ManagedFile {
    device: libc::dev_t,
    inode: libc::ino_t,
    seconds: i64,
    nanoseconds: i64,
    pub(crate) setuid: bool,
}

// The loader retains the original argument for exec. Dispatch reads only the
// parsed, immutable prefix of the process-lifetime allocation.
static mut ARGUMENT: *const u8 = ptr::null();
static mut FILES: &[ManagedFile] = &[];

pub(crate) unsafe fn setup_managed_files(arg: *const u8) {
    ARGUMENT = arg;
    let mut p = arg.add(b"--root-inodes=".len());
    let mut count = 0;
    let mut cursor = p;
    while *cursor != 0 {
        if *cursor == b';' {
            count += 1;
        }
        cursor = cursor.add(1);
    }
    if count == 0 {
        return;
    }
    let storage = libc::calloc(count, size_of::<ManagedFile>()).cast::<ManagedFile>();
    if storage.is_null() {
        crate::fail(b"managed files\0".as_ptr());
    }
    let files = slice::from_raw_parts_mut(storage, count);
    let mut parsed = 0;
    for file in files.iter_mut() {
        let mut used = 0i32;
        let mut setuid = 0u32;
        let fields = libc::sscanf(
            p.cast(),
            c"%lu,%lu,%ld,%ld,%u;%n".as_ptr(),
            &raw mut file.device,
            &raw mut file.inode,
            &raw mut file.seconds,
            &raw mut file.nanoseconds,
            &raw mut setuid,
            &raw mut used,
        );
        if fields != 5 || used == 0 {
            break;
        }
        file.setuid = setuid != 0;
        p = p.add(used as usize);
        parsed += 1;
    }
    FILES = &files[..parsed];
}

pub(crate) fn managed_arg() -> *const u8 {
    unsafe { ARGUMENT }
}

pub(crate) fn has_managed_files() -> bool {
    !unsafe { FILES }.is_empty()
}

pub(crate) fn managed_inode(
    dev: libc::dev_t,
    ino: libc::ino_t,
    sec: i64,
    nsec: i64,
) -> Option<&'static ManagedFile> {
    unsafe { FILES }.iter().find(|file| {
        file.inode == ino && file.device == dev && file.seconds == sec && file.nanoseconds == nsec
    })
}

pub(crate) fn managed_stat(st: &libc::stat) -> Option<&'static ManagedFile> {
    managed_inode(st.st_dev, st.st_ino, st.st_ctime, st.st_ctime_nsec)
}
