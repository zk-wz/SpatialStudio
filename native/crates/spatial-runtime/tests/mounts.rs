#![cfg(target_os = "linux")]
#![allow(dead_code)]

#[macro_use]
#[path = "../src/kernel.rs"]
mod kernel;
#[path = "../src/links.rs"]
mod links;
#[path = "../src/vfs.rs"]
mod vfs;

use kernel::*;
use std::ffi::{CStr, CString};

#[test]
fn nested_mounts_respect_component_boundaries_and_first_equal_binding() {
    const ARGS: [*const u8; 6] = [
        c"--links=/links".as_ptr().cast(),
        c"--bind=/s:/short".as_ptr().cast(),
        c"--bind=/sys:/first".as_ptr().cast(),
        c"--bind=/sys/class:/devices".as_ptr().cast(),
        c"--bind=/sys:/second".as_ptr().cast(),
        c"--bind=/system:/android".as_ptr().cast(),
    ];
    let args: &'static [*const u8] = &ARGS;
    let root = CString::new("/root").unwrap();
    unsafe { vfs::setup_paths(root.as_ptr().cast(), args.as_ptr(), args.len()) };
    drop(root);
    for (guest, host) in [
        ("/s/a", c"/short/a"),
        ("/sys", c"/first"),
        ("/sys/class/tty", c"/devices/tty"),
        ("/sys/classes", c"/first/classes"),
        ("/system/lib", c"/android/lib"),
        ("/sysctl", c"/root/sysctl"),
        ("/other", c"/root/other"),
    ] {
        let name = guest.as_bytes();
        let mut out = [0u8; PATH_MAX];
        let binding = vfs::binding_at(name);
        let rc = unsafe { vfs::host_name(out.as_mut_ptr(), name, binding) };
        assert_eq!(rc, 0, "{guest}");
        assert_eq!(CStr::from_bytes_until_nul(&out).unwrap(), host, "{guest}");
    }
}
