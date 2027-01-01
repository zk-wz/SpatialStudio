//! Static AArch64 Linux loader and in-process syscall dispatcher.
#![no_std]
#![no_main]

#[macro_use]
mod kernel;
use kernel::*;

mod appimage;
mod arch;
mod dispatch;
mod disposition;
mod exec;
mod file_owner;
mod files;
mod filter;
mod identity;
mod ipc;
mod library_scope;
mod links;
mod loader;
mod managed_files;
mod messages;
mod peers;
mod pty_owner;
mod segments;
mod semaphores;
mod shm;
mod signals;
mod socket;
mod terminal;
mod vfs;

// The static musl crt references the weak _DYNAMIC symbol with ADRP. Keep
// its empty vector within range of our high-address, non-PIE image.
#[no_mangle]
static _DYNAMIC: [u64; 2] = [0; 2];

#[link(name = "c")]
extern "C" {}

#[no_mangle]
unsafe extern "C" fn main(argc: i32, argv: *const *const u8, envp: *const *const u8) -> i32 {
    loader::start(core::slice::from_raw_parts(argv, argc as usize), envp)
}

#[panic_handler]
fn panic(_: &core::panic::PanicInfo<'_>) -> ! {
    // No unwinding, locks, allocator or formatted output in a signal handler.
    unsafe {
        sys!(libc::SYS_exit_group, 127);
        core::arch::asm!("brk #0", options(noreturn));
    }
}

// Kernel UAPI, not musl's libc-private structure versions. Only the prefix
// through stx_dev_minor is accessed; the caller supplies the whole buffer.
#[repr(C)]
#[derive(Clone, Copy)]
struct OpenHow {
    flags: u64,
    mode: u64,
    resolve: u64,
}

#[repr(C)]
struct StatxTime {
    tv_sec: i64,
    tv_nsec: u32,
    reserved: i32,
}

#[repr(C)]
struct Statx {
    stx_mask: u32,
    stx_blksize: u32,
    stx_attributes: u64,
    stx_nlink: u32,
    stx_uid: u32,
    stx_gid: u32,
    stx_mode: u16,
    spare: u16,
    stx_ino: u64,
    stx_size: u64,
    stx_blocks: u64,
    stx_attributes_mask: u64,
    stx_atime: StatxTime,
    stx_btime: StatxTime,
    stx_ctime: StatxTime,
    stx_mtime: StatxTime,
    stx_rdev_major: u32,
    stx_rdev_minor: u32,
    stx_dev_major: u32,
    stx_dev_minor: u32,
}
