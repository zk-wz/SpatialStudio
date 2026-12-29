//! Copy linear dma-bufs that cannot be imported as EGL images. A transfer
//! owns its source until Vulkan finishes, independently of the lifetime of
//! the window and of the GLES texture that samples its destination.
use std::cell::OnceCell;
use std::ffi::c_void;
use std::os::fd::AsRawFd;
use std::ptr::NonNull;
use std::rc::Rc;
use std::time::Instant;

use smithay::backend::allocator::dmabuf::{Dmabuf, DmabufMapping, DmabufMappingMode};
use smithay::backend::allocator::Fourcc;
use smithay::backend::egl::ffi::egl::types::EGLDisplay;
use smithay::backend::renderer::gles::{ffi, GlesError, GlesRenderer, GlesTexture};
use smithay::backend::renderer::sync::SyncPoint;
use smithay::backend::renderer::utils::Buffer;
use smithay::reexports::wayland_server::{backend::ObjectId, Resource};

use crate::fence::{wait_native_fd, AcquireMode};
use crate::linear::{self, L1BufferContext, L1Layout, L1StageTimings};

extern "C" {
    fn ss_transfer_create() -> *mut c_void;
    fn ss_transfer_destroy(queue: NonNull<c_void>);
    fn ss_slot_create(
        queue: NonNull<c_void>,
        fd: i32,
        width: u32,
        height: u32,
        stride: u32,
        bgra: bool,
        texture: &mut u32,
        tail: &mut u32,
    ) -> *mut c_void;
    fn ss_slot_destroy(slot: NonNull<c_void>);
    fn ss_slot_record(slot: NonNull<c_void>, tail: *const c_void) -> bool;
    fn ss_slot_submit(slot: NonNull<c_void>, fd: &mut i32) -> bool;
    fn ss_slot_status(slot: NonNull<c_void>) -> i32;
    fn ss_slot_finish(slot: NonNull<c_void>);
}

#[derive(Debug)]
struct Device(NonNull<c_void>);

impl Drop for Device {
    fn drop(&mut self) {
        // SAFETY: every slot holds a strong device reference.
        unsafe { ss_transfer_destroy(self.0) };
    }
}

#[derive(Debug)]
struct Allocation {
    slot: NonNull<c_void>,
    _device: Rc<Device>,
}

impl Drop for Allocation {
    fn drop(&mut self) {
        // SAFETY: pending submissions own a reference until the fence signals.
        unsafe { ss_slot_destroy(self.slot) };
    }
}

#[derive(Debug)]
pub(super) struct Image {
    native: Rc<Allocation>,
    texture: GlesTexture,
    read: Option<SyncPoint>,
    tail: u32,
    mapping: Option<DmabufMapping>,
    reusable: bool,
}

impl Image {
    pub fn can_write(&mut self) -> bool {
        self.reusable
            && Rc::strong_count(&self.native) == 1
            && self.texture.is_unique_reference()
            && self.read.as_ref().is_some_and(SyncPoint::is_reached)
    }

    // Leaving this unset on a failed draw prevents a subsequent overwrite.
    pub fn set_read(&mut self, sync: Option<&SyncPoint>) {
        self.read = sync.cloned();
    }

    fn record(
        &self,
        source: &Dmabuf,
        layout: L1Layout,
        context: L1BufferContext<'_>,
        times: &mut L1StageTimings,
    ) -> Result<bool, GlesError> {
        // Only the suffix needs CPU access. Keep its mapping with this exact
        // allocation, not with a surface or an individual frame. Access still
        // requires a fresh producer fence and READ START/END for every copy.
        let Some(mapping) = &self.mapping else {
            return Ok(true);
        };
        let start = Instant::now();
        linear::sync_start(source, context)?;
        times.cpu_sync_us += start.elapsed().as_micros() as u64;
        let end = (layout.height - 1) * layout.stride + layout.width * 4;
        let record = Instant::now();
        // SAFETY: slot creation established the fd covers the validated
        // span. vkCmdUpdateBuffer copies the suffix before returning.
        let recorded = unsafe {
            let base = mapping.ptr().cast::<u8>();
            ss_slot_record(self.native.slot, base.add((end - self.tail) as usize).cast())
        };
        times.texture_us += record.elapsed().as_micros() as u64;
        let end = Instant::now();
        linear::sync_end(source, context)?;
        times.cpu_sync_us += end.elapsed().as_micros() as u64;
        Ok(recorded)
    }
}

#[derive(Debug)]
struct Pending {
    key: ObjectId,
    allocation: Rc<Allocation>,
    source: Option<Buffer>,
    egl_wait: bool,
}

#[derive(Debug, Default)]
pub(super) struct Queue {
    device: OnceCell<Option<Rc<Device>>>,
    pending: Vec<Pending>,
}

impl Queue {
    pub fn allocate(&self, renderer: &GlesRenderer, source: &Dmabuf, layout: L1Layout) -> Option<Image> {
        let device = self.device.get_or_init(|| {
            // SAFETY: the compositor owns a current GLES context on this thread.
            let handle = NonNull::new(unsafe { ss_transfer_create() });
            tracing::info!(name: "linear_gpu_queue", available = handle.is_some());
            handle.map(|ptr| Rc::new(Device(ptr)))
        }).as_ref()?;
        let code = Fourcc::try_from(layout.fourcc).ok()?;
        let bgra = matches!(code, Fourcc::Argb8888 | Fourcc::Xrgb8888);
        let opaque = matches!(code, Fourcc::Xrgb8888 | Fourcc::Xbgr8888);
        let fd = source.handles().next()?.as_raw_fd();
        let mut texture = 0;
        let mut tail = 0;
        // SAFETY: the call borrows fd and returns a new texture in this renderer's context.
        let slot = NonNull::new(unsafe {
            ss_slot_create(device.0, fd, layout.width, layout.height, layout.stride, bgra, &mut texture, &mut tail)
        })?;
        let size = (layout.width as i32, layout.height as i32).into();
        // SAFETY: this transfers the only GL name to Smithay. The Vulkan image
        // and GL texture hold independent references to the hardware buffer.
        // None selects Smithay's samplerExternalOES, but this EGLImage is bound
        // to GL_TEXTURE_2D. Preserve the image's real format and X/alpha flag.
        let format = if bgra { ffi::BGRA_EXT } else { ffi::RGBA8 };
        let texture = unsafe { GlesTexture::from_raw(renderer, Some(format), opaque, texture, size) };
        let native = Rc::new(Allocation { slot, _device: device.clone() });
        // Without a suffix all commands are invariant over the slot lifetime.
        if tail == 0 && !unsafe { ss_slot_record(slot, std::ptr::null()) } {
            return None;
        }
        Some(Image {
            native,
            texture,
            read: Some(SyncPoint::signaled()),
            tail,
            mapping: if tail == 0 {
                None
            } else {
                Some(source.map_plane(0, DmabufMappingMode::READ).ok()?)
            },
            reusable: true,
        })
    }

    pub fn copy(
        &mut self,
        image: &mut Image,
        key: ObjectId,
        display: EGLDisplay,
        source: &Dmabuf,
        layout: L1Layout,
        context: L1BufferContext<'_>,
        times: &mut L1StageTimings,
    ) -> Result<Option<(GlesTexture, u32)>, GlesError> {
        if !image.record(source, layout, context, times)? {
            return Ok(None);
        }
        let submit = Instant::now();
        let mut fd = -1;
        // SAFETY: the previous submit and GLES read have both completed. No
        // command reads a CPU-mapped source after the matching sync_end.
        if !unsafe { ss_slot_submit(image.native.slot, &mut fd) } {
            return Ok(None);
        }
        // SYNC_FD export can return -1 for an already signalled semaphore.
        image.reusable = fd >= -1;
        let egl_wait = fd == -1 || (fd >= 0 && wait_native_fd(display, fd).mode == AcquireMode::EglWaitSync);
        self.pending.push(Pending {
            key,
            allocation: image.native.clone(),
            source: None,
            egl_wait,
        });
        times.texture_us += submit.elapsed().as_micros() as u64;
        Ok(Some((image.texture.clone(), image.tail)))
    }

    // Smithay holds the surface lock while it imports, so the actual release
    // lease is available only on the resulting element. Capture it in the same
    // tree traversal, before any deferred return or Wayland dispatch.
    pub fn hold(&mut self, buffer: &Buffer) -> bool {
        if self.pending.is_empty() {
            return true;
        }
        let key = buffer.id();
        let mut ready = true;
        for job in &mut self.pending {
            if job.key == key {
                job.source.get_or_insert_with(|| buffer.clone());
                ready &= job.egl_wait;
            }
        }
        ready
    }

    pub fn reap(&mut self) {
        self.pending.retain(|job| {
            // SAFETY: pending holds the slot and its device. VK_NOT_READY is
            // the only non-terminal status; never wait on the compositor tick.
            let status = unsafe { ss_slot_status(job.allocation.slot) };
            if status < 0 {
                tracing::error!(name: "linear_gpu_fence_failed", status);
            }
            status > 0
        });
    }

    pub fn len(&self) -> usize {
        self.pending.len()
    }
}

impl Drop for Queue {
    fn drop(&mut self) {
        // SAFETY: only backend teardown reaches this drain. Closing a window
        // just removes its cache entries; outstanding jobs outlive the window.
        for job in &self.pending {
            unsafe { ss_slot_finish(job.allocation.slot) };
        }
    }
}
