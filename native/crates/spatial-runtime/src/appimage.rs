//! The Type 2 runtime reads its own image via /proc/self/exe. Pin the actual
//! open inode even if its original name is replaced during startup.

pub(crate) fn type2(ident: &[u8; 16]) -> bool {
    ident[5] == 1 && ident[8..11] == *b"AI\x02"
}

pub(crate) unsafe fn pin(fd: i32) -> i32 {
    if fd >= 3 {
        return if libc::fcntl(fd, libc::F_SETFD, libc::FD_CLOEXEC) < 0 {
            -1
        } else {
            fd
        };
    }
    let image = libc::fcntl(fd, libc::F_DUPFD_CLOEXEC, 3);
    if image >= 0 {
        libc::close(fd);
    }
    image
}

// The first long option decides whether this is a runtime command. argv[0]
// belongs to the caller and is not an option, even for an aliased image.
pub(crate) unsafe fn command(mut argv: *const *const u8) -> bool {
    argv = argv.add(1);
    while !(*argv).is_null() {
        let arg = *argv;
        if *arg == b'-' && *arg.add(1) == b'-' {
            return b"--appimage-"
                .iter()
                .enumerate()
                .all(|(i, &byte)| *arg.add(i) == byte);
        }
        argv = argv.add(1);
    }
    false
}
