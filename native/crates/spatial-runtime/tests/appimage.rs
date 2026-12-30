//! Keep the closed-stdin case isolated from the rest of the test suite.
#![cfg(target_os = "linux")]

#[path = "../src/appimage.rs"]
mod appimage;
use std::{ffi::CStr, ptr};

fn command(args: &[&CStr]) -> bool {
    let mut argv: Vec<_> = args.iter().map(|arg| arg.as_ptr().cast()).collect();
    argv.push(ptr::null());
    unsafe { appimage::command(argv.as_ptr()) }
}

#[test]
fn only_type_two_and_the_first_long_option_select_the_runtime() {
    let mut ident = [0; 16];
    ident[5] = 1;
    ident[8..11].copy_from_slice(b"AI\x01");
    assert!(!appimage::type2(&ident));
    ident[10] = 2;
    assert!(appimage::type2(&ident));
    ident[9] = 0;
    assert!(!appimage::type2(&ident));
    assert!(command(&[c"alias", c"--appimage-extract", c"*.desktop"]));
    assert!(command(&[c"alias", c"-v", c"--appimage-offset"]));
    assert!(!command(&[c"--appimage-help", c"--version"]));
    assert!(!command(&[c"alias", c"--cli", c"--appimage-version"]));
    assert!(!command(&[c"alias", c"--", c"--appimage-help"]));
    assert!(!command(&[c"alias", c"./--appimage-offset"]));
}

#[test]
fn unaligned_argument_vector_still_skips_the_alias() {
    let mut storage = [0usize; 4];
    let argv = storage
        .as_mut_ptr()
        .cast::<u8>()
        .wrapping_add(1)
        .cast::<*const u8>();
    unsafe {
        argv.write_unaligned(c"alias".as_ptr().cast());
        argv.add(1)
            .write_unaligned(c"--appimage-offset".as_ptr().cast());
        argv.add(2).write_unaligned(ptr::null());
        assert!(appimage::command(argv));
    }
}

#[test]
fn pin_keeps_the_inode_until_exec_without_claiming_stdin() {
    unsafe {
        libc::close(libc::STDIN_FILENO);
        let fd = libc::open(c"/proc/self/exe".as_ptr(), libc::O_RDONLY);
        assert_eq!(fd, libc::STDIN_FILENO);
        let image = appimage::pin(fd);
        assert!(image >= 3);
        assert_eq!(libc::fcntl(image, libc::F_GETFD), libc::FD_CLOEXEC);
        assert_eq!(libc::fcntl(libc::STDIN_FILENO, libc::F_GETFD), -1);
        assert_eq!(
            std::io::Error::last_os_error().raw_os_error(),
            Some(libc::EBADF)
        );
        let other = libc::fcntl(image, libc::F_DUPFD, 3);
        assert!(other >= 3);
        libc::close(image);
        let image = appimage::pin(other);
        assert!(image >= 3);
        assert_eq!(libc::fcntl(image, libc::F_GETFD), libc::FD_CLOEXEC);
        let mut magic = [0u8; 4];
        assert_eq!(libc::read(image, magic.as_mut_ptr().cast(), magic.len()), 4);
        assert_eq!(&magic, b"\x7fELF");
        libc::close(image);
    }
}
