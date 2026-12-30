//! One fixed mapping per Wayland test client. The compositor reads only submitted
//! regions; a client must wait for wl_buffer.release before repainting a slot.
use rustix::fs::{ftruncate, memfd_create, MemfdFlags, Mode};
use rustix::mm::{mmap, munmap, MapFlags, ProtFlags};
use rustix::shm::{self, OFlags};
use std::os::fd::OwnedFd;
use std::ptr::NonNull;

pub struct PoolMap {
    start: NonNull<u8>,
    size: usize,
}

impl PoolMap {
    pub fn create(size: usize) -> (Self, OwnedFd) {
        Self::map(size).unwrap_or_else(|error| {
            eprintln!("Wayland probe: cannot create shared pool: {error}");
            std::process::exit(2);
        })
    }

    fn map(size: usize) -> rustix::io::Result<(Self, OwnedFd)> {
        let fd = memfd_create(c"spatialstudio-probe", MemfdFlags::CLOEXEC).or_else(|_| {
            let name = format!("/spatialstudio-probe-{}", std::process::id());
            let fd = shm::open(
                &name,
                OFlags::CREATE | OFlags::RDWR | OFlags::EXCL,
                Mode::RUSR | Mode::WUSR,
            )?;
            shm::unlink(&name)?;
            Ok::<_, rustix::io::Errno>(fd)
        })?;
        ftruncate(&fd, size as u64)?;
        // SAFETY: the newly sized fd is private to this probe. Only read-only
        // consumers receive it, and the pool is never resized after publication.
        let ptr = unsafe {
            mmap(
                std::ptr::null_mut(),
                size,
                ProtFlags::READ | ProtFlags::WRITE,
                MapFlags::SHARED,
                &fd,
                0,
            )?
        };
        let start = NonNull::new(ptr.cast()).expect("kernel-selected mapping address");
        Ok((Self { start, size }, fd))
    }

    pub fn region(&mut self, offset: usize, len: usize) -> &mut [u8] {
        assert!(offset <= self.size && len <= self.size - offset);
        // SAFETY: only the requested, currently writable slot is borrowed. The
        // exclusive borrow also prevents unmapping until the paint completes.
        unsafe { std::slice::from_raw_parts_mut(self.start.as_ptr().add(offset), len) }
    }
}

impl Drop for PoolMap {
    fn drop(&mut self) {
        // SAFETY: this object owns the single live mapping, not the exported fd.
        let _ = unsafe { munmap(self.start.as_ptr().cast(), self.size) };
    }
}
