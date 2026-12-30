//! Queue mappings own their original descriptors. Each public mmap or exported
//! descriptor has an independent kernel reference, including after REQBUFS(0).
use super::{errno, Result, CAP_BASE, PACKET_MAX};
use libc::{c_int, c_void, EINVAL, ENOMEM, EOPNOTSUPP};
use std::fs::File;
use std::os::fd::{AsRawFd, FromRawFd, IntoRawFd, OwnedFd, RawFd};
use std::ptr;

// UAPI layout and ioctl numbers come from the target's linux/dma-*.h.
#[derive(Clone, Copy)]
pub struct Dma {
    pub allocate: extern "C" fn(RawFd, usize) -> RawFd,
    pub sync: extern "C" fn(RawFd, bool) -> c_int,
}

struct Mapping {
    fd: Option<OwnedFd>,
    base: *mut u8,
    size: usize,
}

impl Mapping {
    fn new(fd: OwnedFd, size: usize) -> Result<Self> {
        let base = map(fd.as_raw_fd(), size, libc::PROT_READ | libc::PROT_WRITE, 0)?;
        Ok(Self {
            fd: Some(fd),
            base: base.cast(),
            size,
        })
    }

    fn shared(size: usize) -> Result<Self> {
        // SAFETY: constant C string; memfd_create returns a new owned descriptor.
        let fd = unsafe {
            let fd = libc::memfd_create(
                c"spatial-v4l2-mmap".as_ptr(),
                libc::MFD_CLOEXEC | libc::MFD_ALLOW_SEALING,
            );
            if fd < 0 {
                return Err(errno());
            }
            let owned = OwnedFd::from_raw_fd(fd);
            let seals = libc::F_SEAL_GROW | libc::F_SEAL_SHRINK | libc::F_SEAL_SEAL;
            if libc::ftruncate(fd, size as _) < 0 || libc::fcntl(fd, libc::F_ADD_SEALS, seals) < 0 {
                return Err(errno());
            }
            owned
        };
        Self::new(fd, size)
    }

    fn raw(&self) -> RawFd {
        // Child-detached devices cannot be used again (the worker did not survive fork).
        self.fd.as_ref().unwrap().as_raw_fd()
    }
}

impl Drop for Mapping {
    fn drop(&mut self) {
        // SAFETY: exactly the private mapping returned by Mapping::new.
        unsafe { libc::munmap(self.base.cast(), self.size) };
    }
}

fn map(fd: RawFd, size: usize, prot: c_int, offset: libc::off_t) -> Result<*mut c_void> {
    // SAFETY: no fixed address; failed mappings are never converted to slices.
    let p = unsafe { libc::mmap(ptr::null_mut(), size, prot, libc::MAP_SHARED, fd, offset) };
    if p == libc::MAP_FAILED {
        Err(errno())
    } else {
        Ok(p)
    }
}

pub fn detach(fd: OwnedFd) {
    // SAFETY: only in the atfork child, without libc interposition or a later Drop.
    unsafe { libc::syscall(libc::SYS_close, fd.into_raw_fd()) };
}

pub struct Storage {
    shared: Mapping,
    dma: Result<Vec<Mapping>>,
    pub stride: usize,
}

impl Storage {
    pub fn input() -> Result<Self> {
        Ok(Self {
            shared: Mapping::shared(CAP_BASE)?,
            dma: Err(EOPNOTSUPP),
            stride: PACKET_MAX,
        })
    }

    pub fn capture(bytes: usize, count: usize, api: Dma) -> Result<Self> {
        let stride = bytes.next_multiple_of(4096);
        let total = count * stride;
        if total > 128 * 1024 * 1024 {
            return Err(ENOMEM);
        }
        let shared = Mapping::shared(total)?;
        // A partial allocation must never mix memfd and dma-buf slots. Keep the
        // actual allocation error for EXPBUF; CPU MMAP remains available.
        let dma = Self::allocate_heap(api, count, stride);
        Ok(Self {
            shared,
            dma,
            stride,
        })
    }

    fn allocate_heap(api: Dma, count: usize, stride: usize) -> Result<Vec<Mapping>> {
        let heap = File::open("/dev/dma_heap/system").map_err(|e| e.raw_os_error().unwrap())?;
        let mut mappings = Vec::new();
        mappings.try_reserve_exact(count).map_err(|_| ENOMEM)?;
        for _ in 0..count {
            let fd = (api.allocate)(heap.as_raw_fd(), stride);
            if fd < 0 {
                return Err(errno());
            }
            // SAFETY: successful DMA_HEAP_IOCTL_ALLOC transfers a new descriptor.
            mappings.push(Mapping::new(unsafe { OwnedFd::from_raw_fd(fd) }, stride)?);
        }
        Ok(mappings)
    }

    pub fn child_detach(&mut self) {
        if let Some(fd) = self.shared.fd.take() {
            detach(fd);
        }
        if let Ok(slots) = &mut self.dma {
            for slot in slots {
                if let Some(fd) = slot.fd.take() {
                    detach(fd);
                }
            }
        }
    }

    pub fn memory_fd(&self) -> RawFd {
        self.shared.raw()
    }

    pub fn export(&self, index: usize, flags: c_int) -> Result<RawFd> {
        let slots = self.dma.as_ref().map_err(|e| *e)?;
        if flags & libc::O_ACCMODE == libc::O_WRONLY {
            return Err(EOPNOTSUPP);
        }
        let cmd = if flags & libc::O_CLOEXEC != 0 {
            libc::F_DUPFD_CLOEXEC
        } else {
            libc::F_DUPFD
        };
        // SAFETY: duplicate the private dma-buf directly, never via the virtual
        // alias registry's fork gate while holding the device lock. Caller owns fd.
        let fd = unsafe { libc::syscall(libc::SYS_fcntl, slots[index].raw(), cmd, 0) };
        if fd < 0 {
            Err(errno())
        } else {
            Ok(fd as RawFd)
        }
    }

    pub fn mmap(
        &self,
        count: usize,
        offset: usize,
        len: usize,
        prot: c_int,
    ) -> Result<*mut c_void> {
        let index = offset / self.stride;
        if offset % self.stride != 0 || index >= count || len > self.stride {
            return Err(EINVAL);
        }
        match &self.dma {
            Ok(slots) => map(slots[index].raw(), len, prot, 0),
            Err(_) => map(self.shared.raw(), len, prot, offset as _),
        }
    }

    pub fn packet(&self, index: usize, bytes: usize) -> &[u8] {
        let offset = index * PACKET_MAX;
        assert!(offset + bytes <= self.shared.size);
        // SAFETY: only queued OUTPUT slots are read. QBUF transfers ownership
        // until DQBUF; the mapping is sealed against shrink and pinned by the pump.
        unsafe { std::slice::from_raw_parts(self.shared.base.add(offset), bytes) }
    }

    pub fn copy_frame(&self, api: Dma, index: usize, frame: &[u8]) -> Result<()> {
        let (target, offset) = match &self.dma {
            Ok(slots) => (&slots[index], 0),
            Err(_) => (&self.shared, index * self.stride),
        };
        assert!(offset + frame.len() <= target.size);
        let sync = |end| {
            if self.dma.is_ok() && (api.sync)(target.raw(), end) < 0 {
                return Err(errno());
            }
            Ok(())
        };
        sync(false)?;
        // SAFETY: worker exclusively owns this queued CAPTURE slot until DONE;
        // the validated frame fits and no borrow survives the CPU write interval.
        let out = unsafe { std::slice::from_raw_parts_mut(target.base.add(offset), frame.len()) };
        let y = frame.len() / 3 * 2;
        out[..y].copy_from_slice(&frame[..y]);
        let (u, v) = frame[y..].split_at(y / 4);
        for ((pair, u), v) in out[y..].chunks_exact_mut(2).zip(u).zip(v) {
            pair.copy_from_slice(&[*u, *v]);
        }
        sync(true)
    }
}
