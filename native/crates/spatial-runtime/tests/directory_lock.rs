#![cfg(target_os = "linux")]

#[allow(dead_code)]
#[path = "../src/kernel.rs"]
mod kernel;

use std::fs::File;
use std::os::fd::{AsRawFd, FromRawFd, IntoRawFd};

fn mask() -> u64 {
    let mut value = 0u64;
    let rc = unsafe {
        libc::syscall(
            libc::SYS_rt_sigprocmask,
            libc::SIG_SETMASK,
            0,
            &raw mut value,
            size_of::<u64>(),
        )
    };
    assert_eq!(rc, 0);
    value
}

#[test]
fn inherited_description_does_not_strand_directory_lock() {
    let path = std::env::current_dir()
        .unwrap()
        .join(format!("srt-lock-{}", std::process::id()));
    std::fs::create_dir(&path).unwrap();
    let first = File::open(&path).unwrap();
    let contender = File::open(&path).unwrap();
    std::fs::remove_dir(path).unwrap();
    let before = mask();
    let lock = kernel::DirectoryLock::lock(first.into_raw_fd() as i64, false).unwrap();
    let during = mask();
    assert_ne!(during & (1 << (libc::SIGUSR1 - 1)), 0);
    assert_ne!(during & kernel::SYS_BIT, 0);
    // dup holds the same open description as a fork child without cloning
    // the multithreaded test harness or relying on a scheduling race.
    let duplicate = unsafe { libc::dup(lock.fd as i32) };
    assert!(duplicate >= 0);
    let inherited = unsafe { File::from_raw_fd(duplicate) };
    let try_lock = || unsafe { libc::flock(contender.as_raw_fd(), libc::LOCK_EX | libc::LOCK_NB) };
    assert_eq!(try_lock(), -1);
    assert_eq!(
        std::io::Error::last_os_error().raw_os_error(),
        Some(libc::EWOULDBLOCK)
    );
    drop(lock);
    assert_eq!(mask(), before);
    assert_eq!(try_lock(), 0);
    drop(inherited);
}
