//! L1 dma-buf -> Android hardware image -> GLES. Submission lifetime is
//! independent of texture-cache eviction and of the target's attachment.
mod vulkan;

use std::cell::OnceCell;
use std::sync::Arc;
use std::time::Instant;

use ash::vk;
use ndk::hardware_buffer::{HardwareBuffer, HardwareBufferDesc, HardwareBufferUsage};
use ndk::hardware_buffer_format::HardwareBufferFormat;
use smithay::backend::allocator::dmabuf::Dmabuf;
use smithay::backend::allocator::Fourcc;
use smithay::backend::egl::ffi::egl::types::EGLDisplay;
use smithay::backend::renderer::gles::{ffi, GlesError, GlesRenderer, GlesTexture};
use smithay::backend::renderer::sync::SyncPoint;
use smithay::backend::renderer::utils::Buffer;
use smithay::backend::renderer::ContextId;

use crate::fence::{wait_native_fd, AcquireMode};
use crate::hardware::HardwareImport;
use crate::lifetime::{Order, Pending};
use crate::linear::{self, L1BufferContext, L1Layout, L1StageTimings};
use vulkan::{Device, ImportError, Slot, Submission};

pub(super) struct Image {
    slot: Arc<Slot>,
    texture: GlesTexture,
    read: Option<SyncPoint>,
    reusable: bool,
}

impl Image {
    pub fn can_write(&mut self) -> bool {
        self.reusable
            && Arc::strong_count(&self.slot) == 1
            && self.texture.is_unique_reference()
            && self.read.as_ref().is_some_and(SyncPoint::is_reached)
    }

    pub fn set_read(&mut self, texture: u32, sync: Option<&SyncPoint>) {
        if self.texture.tex_id() == texture {
            self.read = sync.cloned();
        }
    }
}

struct Lease {
    slot: Arc<Slot>,
    // Cloning a WlBuffer alone does not delay Smithay's release event.
    _source: Buffer,
    _attachment: Arc<()>,
    // Keep the GL name unique even if both caches evict it during a copy.
    texture: GlesTexture,
}

#[derive(Default)]
pub(super) struct Queue {
    device: OnceCell<Option<(Arc<Device>, HardwareImport)>>,
    pending: Vec<Pending<Lease>>,
    retiring: Option<std::thread::JoinHandle<()>>,
    failed: bool,
    // One permanent cache generation change on device failure. Smithay must
    // not return a memoized external image from a retired Vulkan device.
    pub fallback_context: Option<ContextId<GlesTexture>>,
}

impl Queue {
    pub fn allocate(
        &mut self,
        renderer: &GlesRenderer,
        source: &Dmabuf,
        layout: L1Layout,
    ) -> Option<Image> {
        let (device, import) = self
            .device
            .get_or_init(|| {
                let queue = HardwareImport::load()
                    .ok()
                    .and_then(|import| Device::new().map(|device| (Arc::new(device), import)));
                tracing::info!(name: "linear_gpu_queue", available = queue.is_some());
                queue
            })
            .as_ref()?;
        let code = Fourcc::try_from(layout.fourcc).ok()?;
        let opaque = matches!(code, Fourcc::Xrgb8888 | Fourcc::Xbgr8888);
        // HAL_PIXEL_FORMAT_BGRA_8888 is optional. Slot::new verifies the
        // actual Vulkan format rather than assuming a channel swizzle.
        let (hal, vk, gl) = if matches!(code, Fourcc::Argb8888 | Fourcc::Xrgb8888) {
            (
                HardwareBufferFormat::from(5),
                vk::Format::B8G8R8A8_UNORM,
                ffi::BGRA_EXT,
            )
        } else {
            (
                HardwareBufferFormat::R8G8B8A8_UNORM,
                vk::Format::R8G8B8A8_UNORM,
                ffi::RGBA8,
            )
        };
        let buffer = HardwareBuffer::allocate(HardwareBufferDesc {
            width: layout.width,
            height: layout.height,
            layers: 1,
            format: hal,
            usage: HardwareBufferUsage::GPU_SAMPLED_IMAGE | HardwareBufferUsage::GPU_COLOR_OUTPUT,
            stride: 0,
        })
        .ok()?;
        let slot = match Slot::new(device, source, layout, &buffer, vk) {
            Ok(slot) => slot,
            Err(ImportError::Unsupported) => return None,
            Err(ImportError::Lost) => {
                self.failed = true;
                tracing::error!(name: "linear_gpu_import_failed", status = vk::Result::ERROR_DEVICE_LOST.as_raw());
                return None;
            }
        };
        // Both Vulkan and the GL_TEXTURE_2D sibling retain independent AHB
        // references. A real internal format selects Smithay's 2D sampler.
        let size = (layout.width as i32, layout.height as i32).into();
        let (texture, _image) = import.texture(renderer, &buffer, gl, opaque, size).ok()?;
        Some(Image {
            slot: Arc::new(slot),
            texture,
            read: Some(SyncPoint::signaled()),
            reusable: true,
        })
    }

    pub fn copy(
        &mut self,
        image: &mut Image,
        lease: Buffer,
        attachment: &Arc<()>,
        display: EGLDisplay,
        source: &Dmabuf,
        context: L1BufferContext<'_>,
        times: &mut L1StageTimings,
    ) -> Result<Option<(GlesTexture, u32)>, GlesError> {
        let slot = Arc::get_mut(&mut image.slot).expect("only idle images are writable");
        if slot.plan.tail_bytes != 0 {
            let start = Instant::now();
            linear::sync_start(source, context)?;
            times.cpu_sync_us += start.elapsed().as_micros() as u64;
            let record = Instant::now();
            let recorded = slot.record();
            times.texture_us += record.elapsed().as_micros() as u64;
            let end = Instant::now();
            let released = linear::sync_end(source, context);
            times.cpu_sync_us += end.elapsed().as_micros() as u64;
            if let Err(error) = recorded {
                self.failed |= error == vk::Result::ERROR_DEVICE_LOST;
                released?;
                return Ok(None);
            }
            released?;
        }
        let start = Instant::now();
        let tail = slot.plan.tail_bytes;
        let order = match slot.submit() {
            Submission::Rejected(error) => {
                self.failed |= error == vk::Result::ERROR_DEVICE_LOST;
                tracing::warn!(name: "linear_gpu_submit_rejected", status = error.as_raw());
                return Ok(None);
            }
            Submission::Uncertain(error) => {
                self.failed = true;
                tracing::error!(name: "linear_gpu_submit_uncertain", status = error.as_raw());
                Order::Failed
            }
            Submission::Submitted(Err(error)) => {
                // Export did not consume this binary semaphore's signal. It
                // may never be signalled again, even after the fence completes.
                image.reusable = false;
                self.failed |= error == vk::Result::ERROR_DEVICE_LOST;
                tracing::debug!(name: "linear_gpu_export_failed", status = error.as_raw());
                Order::FenceOnly
            }
            Submission::Submitted(Ok(fd)) => Order::exported(fd, |fd| {
                wait_native_fd(display, fd).mode == AcquireMode::EglWaitSync
            }),
        };
        self.pending.push(Pending {
            lease: Lease {
                slot: image.slot.clone(),
                _source: lease,
                _attachment: attachment.clone(),
                texture: image.texture.clone(),
            },
            order,
        });
        times.texture_us += start.elapsed().as_micros() as u64;
        if self.failed {
            return Err(GlesError::MappingError);
        }
        Ok(Some((image.texture.clone(), tail)))
    }

    pub fn can_sample(&self, texture: u32) -> bool {
        !self.failed
            && self
                .pending
                .iter()
                .all(|job| job.can_sample() || job.lease.texture.tex_id() != texture)
    }

    pub fn available(&self, limit: usize) -> bool {
        !self.failed && self.fallback_context.is_none() && self.pending.len() < limit
    }

    pub fn failed(&self) -> bool {
        self.failed
    }

    /// True when dropping a last texture reference may have queued GL
    /// deletion after eviction, even if there is no next draw.
    pub fn reap(&mut self) -> bool {
        if self.failed {
            // A failed submit may never have associated its fence. Only
            // retiring the queue can establish the end of that use.
            return false;
        }
        if self.fallback_context.is_some() {
            if let Some(worker) = &self.retiring {
                if worker.is_finished() {
                    self.retiring = None;
                    return true;
                }
                return false;
            }
            // A retirement thread could not be started. Keep the leases on
            // the existing pacing clock; never wait here.
            let before = self.pending.len();
            self.pending.retain(|job| !job.lease.slot.released());
            return self.pending.len() != before;
        }
        let mut cleanup = false;
        self.pending.retain_mut(|job| {
            let status = job.lease.slot.complete();
            match job.poll(status) {
                Ok(done) => {
                    cleanup |= done && job.lease.texture.is_unique_reference();
                    !done
                }
                Err(error) => {
                    tracing::error!(name: "linear_gpu_fence_failed", status = error.as_raw());
                    self.failed = true;
                    true
                }
            }
        });
        cleanup
    }

    /// Called after dropping every cache slot, so the retiring thread has
    /// exclusive access to the old command pool. No other window waits on it.
    pub fn retire(&mut self) {
        self.fallback_context = Some(ContextId::new());
        self.failed = false;
        self.handoff();
    }

    fn handoff(&mut self) {
        if self.pending.is_empty() {
            self.device.take();
            return;
        }
        let (sender, receiver) = std::sync::mpsc::sync_channel(1);
        // Transfer ownership only after the OS actually created the worker.
        let worker = std::thread::Builder::new()
            .name("gpu-retire".into())
            .spawn(move || {
                if let Ok(jobs) = receiver.recv() {
                    drain(jobs);
                }
            });
        match worker {
            Ok(worker) => self.retiring = Some(worker),
            Err(error) => {
                tracing::error!(name: "linear_gpu_retire_failed", %error);
                return;
            }
        }
        self.device.take();
        if let Err(error) = sender.send(std::mem::take(&mut self.pending)) {
            self.pending = error.0;
        }
    }
}

fn drain(mut jobs: Vec<Pending<Lease>>) {
    // Loss is equivalent to idle ONLY for resource lifetime (Vulkan, Lost
    // Device), never pixel validity. A different error is not a completion.
    match jobs[0].lease.slot.drain_queue() {
        Ok(()) | Err(vk::Result::ERROR_DEVICE_LOST) => return,
        Err(error) => tracing::error!(name: "linear_gpu_drain_failed", status = error.as_raw()),
    }
    // If idle itself failed (e.g. host memory pressure), retire individual
    // leases as their fences become available, not the whole batch on error.
    loop {
        jobs.retain(|job| !job.lease.slot.released());
        if jobs.is_empty() {
            return;
        }
        std::thread::park_timeout(std::time::Duration::from_millis(100));
    }
}

impl Drop for Queue {
    fn drop(&mut self) {
        self.handoff();
        if !self.pending.is_empty() {
            // Only on final backend destruction with no windows left and
            // an OS refusal to start the retirement thread.
            drain(std::mem::take(&mut self.pending));
        }
    }
}
