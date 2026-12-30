//! The Type 2 runtime reads its own image via /proc/self/exe. Pin the actual
//! open inode even if its original name is replaced during startup.
#![deny(unsafe_op_in_unsafe_fn)]

pub(crate) fn type2(ident: &[u8; 16]) -> bool {
    ident[5] == 1 && ident[8..11] == *b"AI\x02"
}

pub(crate) unsafe fn pin(fd: i32) -> i32 {
    if fd >= 3 {
        return if unsafe { libc::fcntl(fd, libc::F_SETFD, libc::FD_CLOEXEC) } < 0 {
            -1
        } else {
            fd
        };
    }
    let image = unsafe { libc::fcntl(fd, libc::F_DUPFD_CLOEXEC, 3) };
    if image >= 0 {
        unsafe { libc::close(fd) };
    }
    image
}

// The first long option decides whether this is a runtime command. argv[0]
// belongs to the caller and is not an option, even for an aliased image.
pub(crate) unsafe fn command(mut argv: *const *const u8) -> bool {
    // argv points at guest pointer-sized words through the terminating
    // null; each non-null entry names a NUL-terminated byte string.
    argv = argv.wrapping_add(1);
    loop {
        let arg = unsafe { argv.read_unaligned() };
        if arg.is_null() {
            return false;
        }
        if unsafe { *arg == b'-' && *arg.add(1) == b'-' } {
            return b"--appimage-"
                .iter()
                .enumerate()
                .all(|(i, &byte)| unsafe { *arg.add(i) == byte });
        }
        argv = argv.wrapping_add(1);
    }
}
