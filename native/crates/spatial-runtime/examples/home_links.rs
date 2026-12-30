//! Linux host fixture invoked by FileRepositoryTest in an empty directory.
//! Exercise exactly the same transactions as the installed runtime.
#![allow(dead_code)]

#[macro_use]
#[path = "../src/kernel.rs"]
mod kernel;
use kernel::*;
#[path = "../src/links.rs"]
mod links;
#[path = "../src/vfs.rs"]
mod vfs;

use std::{
    env,
    ffi::CString,
    fs,
    os::unix::{
        ffi::OsStrExt,
        fs::{symlink, MetadataExt},
    },
    ptr,
};

fn main() -> std::io::Result<()> {
    let args: Vec<_> = env::args_os().collect();
    if args.len() == 4 && args[1] == "unlink-home" {
        let path = CString::new(args[2].as_bytes())?;
        let middle = CString::new(args[3].as_bytes())?;
        std::process::exit(unsafe {
            links::unlink_home(path.as_ptr().cast(), middle.as_ptr().cast())
        });
    }
    fs::create_dir("home")?;
    fs::create_dir("home/sub")?;
    let root = env::current_dir()?;
    let options = [
        CString::new(format!("--links={}/.l2s", root.display()))?,
        CString::new(format!("--mount=/home:{}/home", root.display()))?,
    ];
    let root = CString::new(root.as_os_str().as_bytes())?;
    let argv = options.each_ref().map(|opt| opt.as_ptr().cast());
    unsafe {
        vfs::setup_paths(root.as_ptr().cast(), argv.as_ptr(), argv.len());
    }
    fs::File::create("home/data")?;
    fs::File::create("home/sub/data")?;
    symlink("data", "home/link")?;
    let resolve = |name: &[u8], buf: &mut [u8; PATH_MAX], follow| {
        let result = unsafe {
            vfs::map_name(
                libc::AT_FDCWD as i64,
                name.as_ptr(),
                buf.as_mut_ptr(),
                follow,
            )
        }
        .unwrap();
        assert_eq!(result.path, buf.as_ptr());
        result.mount
    };
    let mut from = [0; PATH_MAX];
    let mut to = [0; PATH_MAX];
    let src = resolve(b"/home/link\0", &mut from, 0);
    assert_eq!(src, resolve(b"/home/sub/alias\0", &mut to, 0));
    let store = vfs::mount_store(src);
    let link = |from: *const u8, to: *const u8, flags| {
        assert_eq!(
            unsafe { links::change_names(store, libc::SYS_linkat, from, to, flags) },
            0
        );
    };
    link(from.as_ptr(), to.as_ptr(), 0);
    let a = fs::symlink_metadata("home/link")?;
    let b = fs::symlink_metadata("home/sub/alias")?;
    assert!(a.is_symlink() && a.ino() == b.ino());
    let inode = fs::metadata("home/link")?.ino();
    assert_ne!(inode, fs::metadata("home/sub/alias")?.ino());
    assert_eq!(
        src,
        resolve(b"/home/link\0", &mut from, libc::AT_SYMLINK_FOLLOW)
    );
    assert_eq!(src, resolve(b"/home/final.txt\0", &mut to, 0));
    link(from.as_ptr(), to.as_ptr(), libc::AT_SYMLINK_FOLLOW as i64);
    assert_eq!(
        unsafe { links::change_names(store, libc::SYS_unlinkat, from.as_ptr(), ptr::null(), 0) },
        0
    );
    assert_eq!(inode, fs::metadata("home/final.txt")?.ino());
    assert_eq!(src, resolve(b"/home/sub/second\0", &mut from, 0));
    link(to.as_ptr(), from.as_ptr(), 0);
    Ok(())
}
