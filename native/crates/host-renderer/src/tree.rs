//! Phase 5 surface-tree render path.
//!
//! For linear dma-bufs EGL cannot import, L1 reuses an upload texture or
//! copies from the shared allocation on the GPU. Neither allocation is a
//! frame: every presentation still has to refresh the changed pixels.
//!
//! Buffer lifecycle: with `on_commit_buffer_handler` running in the commit
//! handler, smithay owns buffer updates and releases (the `Buffer` wrapper
//! releases the `wl_buffer` when the last reference drops). Vulkan copies
//! retain that reference through their own fence. L2 EGLImages remain live
//! views whose sampling is gated by [`crate::fence::acquire_wait`].

use std::cell::RefCell;
use std::collections::{HashMap, VecDeque};
use std::sync::atomic::{AtomicU64, Ordering};

use buffer_bridge::{BufferPath, FormatInfo};
use smithay::backend::allocator::dmabuf::Dmabuf;
use smithay::backend::allocator::format::FormatSet;
use smithay::backend::allocator::Buffer as AllocBuffer;
use smithay::backend::allocator::Format;
use smithay::backend::allocator::Fourcc;
use smithay::backend::egl::ffi::egl::types::EGLDisplay;
use smithay::backend::renderer::element::surface::WaylandSurfaceRenderElement;
use smithay::backend::renderer::element::surface::WaylandSurfaceTexture;
use smithay::backend::renderer::element::{Element, Id, Kind};
use smithay::backend::renderer::gles::{GlesError, GlesRenderer, GlesTexture};
use smithay::backend::renderer::sync::SyncPoint;
use smithay::backend::renderer::utils::{Buffer, CommitCounter, RendererSurfaceStateUserData};
use smithay::backend::renderer::{
    buffer_type, Bind, DebugFlags, ImportDma, ImportDmaWl, ImportMem, ImportMemWl, Renderer,
    RendererSuper, Texture as TextureTrait, TextureFilter,
};
use smithay::reexports::wayland_server::backend::ObjectId;
use smithay::reexports::wayland_server::protocol::wl_buffer::WlBuffer;
use smithay::reexports::wayland_server::protocol::wl_shm;
use smithay::reexports::wayland_server::Resource;
use smithay::utils::{Buffer as BufferCoord, Logical, Physical, Point, Rectangle, Size, Transform};
use smithay::wayland::compositor::{
    with_states, with_surface_tree_downward, SurfaceData, TraversalAction,
};
use smithay::wayland::shell::xdg::SurfaceCachedState;
use smithay::wayland::shm::{with_buffer_contents, BufferData};

use crate::fence::{acquire_wait, AcquireMode};
use crate::linear;

type Region = Rectangle<i32, BufferCoord>;

// Smithay supplies the changes since this renderer last imported the surface,
// not since it last used a particular swapchain slot. Retain only rectangles;
// neither a buffer nor its pixels may outlive the allocation cache.
#[derive(Default)]
struct UploadHistory {
    extent: Option<Region>,
    recent: [Option<(u64, Region)>; 4],
}

impl UploadHistory {
    fn region(&self, previous: u64, changed: Region, full: Region) -> Region {
        if self.extent != Some(full) || changed == full || previous == 0 {
            return full;
        }
        let mut region = changed;
        for &(serial, delta) in self.recent.iter().map_while(Option::as_ref) {
            if serial == previous {
                return region;
            }
            region = region.merge(delta);
            if region == full {
                break;
            }
        }
        full
    }

    fn record(&mut self, changed: Region, full: Region) -> u64 {
        if self.extent != Some(full) {
            self.recent.fill(None);
            self.extent = Some(full);
        }
        // Unique across surfaces, including buffer migration and EGL recreation.
        static NEXT: AtomicU64 = AtomicU64::new(1);
        let serial = NEXT.fetch_add(1, Ordering::Relaxed);
        self.recent.rotate_right(1);
        self.recent[0] = Some((serial, changed));
        serial
    }

    fn invalidate(surface: Option<&SurfaceData>) {
        if let Some(history) = surface.and_then(|s| s.data_map.get::<RefCell<Self>>()) {
            history.take();
        }
    }
}

/// The last published picture can be a transfer slot or the producer's
/// original texture. Only the latter must also keep wl_buffer.release pending.
pub(crate) struct DirectLayer {
    pub texture: GlesTexture,
    pub(crate) source: Rectangle<f64, BufferCoord>,
    pub(crate) destination: Rectangle<i32, Physical>,
    pub(crate) key: ObjectId,
    pub(crate) lease: Option<Buffer>,
}

impl DirectLayer {
    pub(crate) fn read_by(&self, cache: &mut L1TextureCache, fence: Option<&SyncPoint>) {
        #[cfg(target_os = "android")]
        if let Some(buffer) = &self.lease {
            cache.images.sampled(buffer, fence);
            return;
        }
        cache.set_read(&self.key, &self.texture, fence);
    }
}

/// A live wl_buffer owns at most one upload texture or GPU transfer image.
pub struct L1TextureCache {
    map: HashMap<ObjectId, L1CacheEntry>,
    order: VecDeque<ObjectId>,
    next_buffer_id: u64,
    #[cfg(target_os = "android")]
    transfers: crate::transfer::Queue,
    #[cfg(target_os = "android")]
    pub(crate) images: crate::shared::Images,
}

impl std::fmt::Debug for L1TextureCache {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("L1TextureCache")
            .field("allocations", &self.map.len())
            .finish_non_exhaustive()
    }
}

struct L1CacheEntry {
    buffer_id: u64,
    texture: Option<GlesTexture>,
    upload_serial: u64,
    #[cfg(target_os = "android")]
    gpu: Option<crate::transfer::Image>,
    #[cfg(target_os = "android")]
    unsupported: bool,
}

impl L1CacheEntry {
    fn snapshot(&self) -> (u64, u64) {
        (self.buffer_id, self.upload_serial)
    }

    fn begin_cpu_write(&mut self) -> Option<GlesTexture> {
        // START succeeded. From this point a failed upload or END may have
        // changed only part of a slot, so the next refresh must be complete.
        self.upload_serial = 0;
        self.texture.clone()
    }
}

impl L1TextureCache {
    fn set_read(&mut self, key: &ObjectId, texture: &GlesTexture, fence: Option<&SyncPoint>) {
        #[cfg(target_os = "android")]
        if let Some(image) = self.map.get_mut(key).and_then(|entry| entry.gpu.as_mut()) {
            image.set_read(texture.tex_id(), fence);
        }
    }

    /// Cache ceiling: 32 textures (static popups/subsurfaces); beyond that the
    /// oldest entry is evicted and re-uploaded on demand.
    pub const CAPACITY: usize = 32;

    pub fn new() -> Self {
        L1TextureCache {
            map: HashMap::new(),
            order: VecDeque::new(),
            next_buffer_id: 0,
            #[cfg(target_os = "android")]
            transfers: Default::default(),
            #[cfg(target_os = "android")]
            images: Default::default(),
        }
    }

    /// Look up both identity and allocation in one probe. A hit still requires
    /// a fresh acquire and upload, even when the damage list is empty.
    fn lookup(&mut self, buffer: &WlBuffer) -> (u64, u64) {
        let key = buffer.id();
        if let Some(entry) = self.map.get(&key) {
            return entry.snapshot();
        }
        self.next_buffer_id += 1;
        // A commit can outlive its protocol resource. Upload it normally, without creating
        // another cache entry after its one destruction notification has already run.
        if !buffer.is_alive() {
            return (self.next_buffer_id, 0);
        }
        self.map.insert(
            key.clone(),
            L1CacheEntry {
                buffer_id: self.next_buffer_id,
                texture: None,
                upload_serial: 0,
                #[cfg(target_os = "android")]
                gpu: None,
                #[cfg(target_os = "android")]
                unsupported: false,
            },
        );
        self.order.push_back(key);
        while self.order.len() > Self::CAPACITY {
            if let Some(oldest) = self.order.pop_front() {
                self.map.remove(&oldest);
            }
        }
        (self.next_buffer_id, 0)
    }

    fn store(&mut self, buffer: &WlBuffer, texture: &GlesTexture, serial: u64) {
        // A destroyed resource deliberately has no slot.
        if let Some(entry) = self.map.get_mut(&buffer.id()) {
            #[cfg(target_os = "android")]
            {
                entry.gpu = None;
            }
            if entry.texture.is_none() {
                entry.texture = Some(texture.clone());
            }
            entry.upload_serial = serial;
        }
    }

    #[cfg(target_os = "android")]
    pub(crate) fn reap(&mut self) -> bool {
        let cleanup = self.transfers.reap();
        if self.transfers.failed() {
            // Drop all idle slots before handing the pool to its retirement
            // thread. Pending jobs still own their exact allocation and source.
            for entry in self.map.values_mut() {
                entry.gpu = None;
            }
            self.transfers.retire();
            return true;
        }
        cleanup
    }

    pub fn remove(&mut self, key: &ObjectId) -> bool {
        #[cfg(target_os = "android")]
        if self.images.remove(key) {
            return true;
        }
        let removed = self.map.remove(key).is_some();
        if removed {
            self.order.retain(|id| id != key);
        }
        removed
    }
}

impl Default for L1TextureCache {
    fn default() -> Self {
        Self::new()
    }
}

/// Per-frame accounting collected by [`L1ImportRenderer`]: cumulative L1
/// upload bytes/time plus the toplevel buffer's publish path and acquire mode
/// (the first dmabuf imported in tree order is the toplevel's).
#[derive(Debug, Default)]
pub struct TreeUploadStats {
    pub uploaded_bytes: u64,
    pub gpu_copy_bytes: u64,
    pub upload_ms: u64,
    pub path: Option<BufferPath>,
    pub acquire_mode: Option<&'static str>,
    pub l1_timings: linear::L1StageTimings,
    pub deferred: Option<&'static str>,
}

impl TreeUploadStats {
    fn defer_import(&mut self, reason: &'static str, error: GlesError) -> Result<GlesTexture, GlesError> {
        self.deferred = Some(reason);
        Err(error)
    }
}

/// Renderer wrapper that injects the L1 fallback into smithay's
/// `ImportAll::import_buffer` dispatch. All Renderer/Import* operations
/// delegate to the inner `GlesRenderer` except Wayland imports and their
/// cache generation, which must change when a transfer device is retired.
#[derive(Debug)]
pub struct L1ImportRenderer<'a> {
    pub(super) inner: &'a mut GlesRenderer,
    cache: &'a mut L1TextureCache,
    l2_formats: &'a [FormatInfo],
    egl_display: EGLDisplay,
    native_fence_sync: bool,
    stats: &'a mut TreeUploadStats,
    window_id: &'a str,
    #[cfg(target_os = "android")]
    attachment: &'a std::sync::Arc<()>,
    #[cfg(target_os = "android")]
    source: Option<Buffer>,
    /// A transfer must have refreshed the texture in this pass. A shared
    /// image instead has an immutable binding and a fresh Smithay lease.
    copied_texture: Option<u32>,
}

impl<'a> L1ImportRenderer<'a> {
    pub fn deferred(&self) -> Option<&'static str> {
        self.stats.deferred
    }

    pub(crate) fn single_layer(
        &self,
        elements: &[WaylandSurfaceRenderElement<Self>],
        scale: f64,
        output: Rectangle<i32, Physical>,
    ) -> Option<DirectLayer> {
        let [element] = elements else { return None };
        let WaylandSurfaceTexture::Texture(texture) = element.texture() else {
            return None;
        };
        let key = element.buffer().id();
        #[cfg(target_os = "android")]
        let shared = self.cache.images.texture(&key).is_some_and(|t| t.tex_id() == texture.tex_id());
        #[cfg(not(target_os = "android"))]
        let shared = false;
        let source = element.src();
        let destination = element.geometry(scale.into());
        // A shared image is already the immutable source. Retain the exact
        // viewporter crop and location, even if part lies outside the target.
        // Transfer slots retain the original full-window eligibility rule.
        if element.transform() != Transform::Normal
            || element.alpha() != 1.0
            || destination.intersection(output).is_none()
            || (!shared
                && (self.copied_texture != Some(texture.tex_id())
                    || destination != output
                    || source != Rectangle::from_size(texture.size()).to_f64()))
        {
            return None;
        }
        Some(DirectLayer {
            texture: texture.clone(),
            source,
            destination,
            key,
            lease: shared.then(|| element.buffer().clone()),
        })
    }

    #[cfg(target_os = "android")]
    pub(crate) fn check_reads(&mut self, elements: &[WaylandSurfaceRenderElement<Self>]) {
        if elements.iter().any(|element| match element.texture() {
            WaylandSurfaceTexture::Texture(texture) => {
                !self.cache.transfers.can_sample(texture.tex_id())
            }
            WaylandSurfaceTexture::SolidColor(_) => false,
        }) {
            self.stats.deferred = Some("gpu_transfer_pending");
        }
    }

    #[cfg(target_os = "android")]
    pub(crate) fn set_reads(
        &mut self,
        elements: &[WaylandSurfaceRenderElement<Self>],
        fence: Option<&SyncPoint>,
    ) {
        for element in elements {
            if let WaylandSurfaceTexture::Texture(texture) = element.texture() {
                let key = element.buffer().id();
                if self.cache.images.texture(&key).is_some_and(|t| t.tex_id() == texture.tex_id()) {
                    self.cache.images.sampled(element.buffer(), fence);
                } else {
                    self.cache.set_read(&key, texture, fence);
                }
            }
        }
    }

    #[cfg(target_os = "android")]
    fn copy_linear(
        &mut self,
        buffer: &WlBuffer,
        source: &Dmabuf,
        layout: linear::L1Layout,
        context: linear::L1BufferContext<'_>,
    ) -> Result<Option<GlesTexture>, GlesError> {
        let key = buffer.id();
        let Some(entry) = self.cache.map.get_mut(&key) else {
            return Ok(None);
        };
        let queue = &mut self.cache.transfers;
        if entry.unsupported || !queue.available(L1TextureCache::CAPACITY) {
            return Ok(None);
        }
        let started = std::time::Instant::now();
        let allocating = entry.gpu.is_none();
        if allocating {
            entry.gpu = queue.allocate(self.inner, source, layout);
            self.stats.l1_timings.texture_us += started.elapsed().as_micros() as u64;
        }
        let Some(image) = &mut entry.gpu else {
            if queue.failed() {
                return Err(GlesError::MappingError);
            }
            entry.unsupported = true;
            tracing::debug!(name: "linear_gpu_import_unavailable", buffer_id = context.buffer_id);
            return Ok(None);
        };
        if !image.can_write() {
            return Ok(None);
        }
        let Some(lease) = self.source.take() else {
            return Ok(None);
        };
        let times = &mut self.stats.l1_timings;
        let Some((texture, tail)) = queue.copy(
            image,
            lease,
            self.attachment,
            self.egl_display,
            source,
            context,
            times,
        )?
        else {
            if queue.failed() {
                return Err(GlesError::MappingError);
            }
            entry.unsupported = true;
            tracing::warn!(name: "linear_gpu_submit_failed", buffer_id = context.buffer_id);
            return Ok(None);
        };
        entry.texture = None;
        entry.upload_serial = 0;
        let elapsed = started.elapsed();
        times.allocations += u64::from(allocating);
        times.refreshes += u64::from(!allocating);
        self.stats.upload_ms += elapsed.as_millis() as u64;
        self.stats.uploaded_bytes += u64::from(tail);
        self.stats.gpu_copy_bytes += u64::from(layout.width) * u64::from(layout.height) * 4;
        self.stats.acquire_mode = Some("vulkan_buffer_copy");
        self.copied_texture = Some(texture.tex_id());
        tracing::debug!(name: "dmabuf_l1_texture_refresh", window_id = context.window_id,
            buffer_id = context.buffer_id, width = layout.width, height = layout.height,
            uploaded_bytes = tail, mode = "gpu_copy");
        Ok(Some(texture))
    }

    pub fn new(
        inner: &'a mut GlesRenderer,
        cache: &'a mut L1TextureCache,
        l2_formats: &'a [FormatInfo],
        egl_display: EGLDisplay,
        native_fence_sync: bool,
        stats: &'a mut TreeUploadStats,
        window_id: &'a str,
        #[cfg(target_os = "android")] attachment: &'a std::sync::Arc<()>,
    ) -> Self {
        L1ImportRenderer {
            inner,
            cache,
            l2_formats,
            egl_display,
            native_fence_sync,
            stats,
            window_id,
            #[cfg(target_os = "android")]
            attachment,
            #[cfg(target_os = "android")]
            source: None,
            copied_texture: None,
        }
    }
}

impl RendererSuper for L1ImportRenderer<'_> {
    type Error = GlesError;
    type TextureId = GlesTexture;
    type Framebuffer<'buffer> = smithay::backend::renderer::gles::GlesTarget<'buffer>;
    type Frame<'frame, 'buffer>
        = smithay::backend::renderer::gles::GlesFrame<'frame, 'buffer>
    where
        'buffer: 'frame,
        Self: 'frame;
}

impl Bind<GlesTexture> for L1ImportRenderer<'_> {
    fn bind<'a>(
        &mut self,
        texture: &'a mut GlesTexture,
    ) -> Result<Self::Framebuffer<'a>, GlesError> {
        self.inner.bind(texture)
    }
}

impl Renderer for L1ImportRenderer<'_> {
    fn context_id(&self) -> smithay::backend::renderer::ContextId<GlesTexture> {
        #[cfg(target_os = "android")]
        if let Some(id) = &self.cache.transfers.fallback_context {
            return id.clone();
        }
        self.inner.context_id()
    }

    fn downscale_filter(&mut self, filter: TextureFilter) -> Result<(), GlesError> {
        self.inner.downscale_filter(filter)
    }

    fn upscale_filter(&mut self, filter: TextureFilter) -> Result<(), GlesError> {
        self.inner.upscale_filter(filter)
    }

    fn set_debug_flags(&mut self, flags: DebugFlags) {
        self.inner.set_debug_flags(flags);
    }

    fn debug_flags(&self) -> DebugFlags {
        self.inner.debug_flags()
    }

    fn render<'frame, 'buffer>(
        &'frame mut self,
        framebuffer: &'frame mut Self::Framebuffer<'buffer>,
        output_size: Size<i32, smithay::utils::Physical>,
        dst_transform: Transform,
    ) -> Result<Self::Frame<'frame, 'buffer>, GlesError>
    where
        'buffer: 'frame,
    {
        self.inner.render(framebuffer, output_size, dst_transform)
    }

    fn wait(&mut self, sync: &SyncPoint) -> Result<(), GlesError> {
        self.inner.wait(sync)
    }
}

impl ImportMem for L1ImportRenderer<'_> {
    fn import_memory(
        &mut self,
        data: &[u8],
        format: Fourcc,
        size: Size<i32, BufferCoord>,
        flipped: bool,
    ) -> Result<GlesTexture, GlesError> {
        self.inner.import_memory(data, format, size, flipped)
    }

    fn update_memory(
        &mut self,
        texture: &GlesTexture,
        data: &[u8],
        region: Rectangle<i32, BufferCoord>,
    ) -> Result<(), GlesError> {
        self.inner.update_memory(texture, data, region)
    }

    fn mem_formats(&self) -> Box<dyn Iterator<Item = Fourcc>> {
        self.inner.mem_formats()
    }
}

impl ImportMemWl for L1ImportRenderer<'_> {
    fn import_shm_buffer(
        &mut self,
        buffer: &WlBuffer,
        surface: Option<&SurfaceData>,
        damage: &[Rectangle<i32, BufferCoord>],
    ) -> Result<GlesTexture, GlesError> {
        UploadHistory::invalidate(surface);
        self.inner.import_shm_buffer(buffer, surface, damage)
            .or_else(|e| self.stats.defer_import("shm_import_failed", e))
    }
}

impl ImportDma for L1ImportRenderer<'_> {
    fn dmabuf_formats(&self) -> FormatSet {
        self.inner.dmabuf_formats()
    }

    fn has_dmabuf_format(&self, format: Format) -> bool {
        self.inner.has_dmabuf_format(format)
    }

    fn import_dmabuf(
        &mut self,
        dmabuf: &Dmabuf,
        damage: Option<&[Rectangle<i32, BufferCoord>]>,
    ) -> Result<GlesTexture, GlesError> {
        // raw import (L2 attempt); the wrapper's L1 path never reaches here
        // (import_dma_buffer handles the fallback before delegation)
        self.inner.import_dmabuf(dmabuf, damage)
    }
}

impl ImportDmaWl for L1ImportRenderer<'_> {
    fn import_dma_buffer(
        &mut self,
        buffer: &WlBuffer,
        surface: Option<&SurfaceData>,
        damage: &[Rectangle<i32, BufferCoord>],
    ) -> Result<GlesTexture, GlesError> {
        let dmabuf = match smithay::wayland::dmabuf::get_dmabuf(buffer) {
            Ok(d) => d,
            Err(_) => {
                UploadHistory::invalidate(surface);
                return self.inner.import_dma_buffer(buffer, surface, damage)
                    .or_else(|e| self.stats.defer_import("dmabuf_import_failed", e));
            }
        };
        #[cfg(target_os = "android")]
        if let Some(texture) = self.cache.images.texture(&buffer.id()) {
            UploadHistory::invalidate(surface);
            let start = std::time::Instant::now();
            let acquire = acquire_wait(self.egl_display, dmabuf, self.native_fence_sync);
            let mode = if acquire.mode == AcquireMode::EglWaitSync {
                "shared_image"
            } else {
                // A pre-bound texture cannot rely on a fresh EGL import to
                // synchronize it. Keep the previous frame on an uncertain wait.
                let context = linear::L1BufferContext {
                    window_id: self.window_id,
                    buffer_id: u64::from(buffer.id().protocol_id()),
                };
                let fence = linear::wait_fence(dmabuf, context);
                if !fence.ready() {
                    return self.stats.defer_import(fence.result, GlesError::MappingError);
                }
                "shared_image_poll"
            };
            self.stats.l1_timings.fence_wait_us += start.elapsed().as_micros() as u64;
            if self.stats.path.is_none() {
                self.stats.path = Some(BufferPath::L2);
                self.stats.acquire_mode = Some(mode);
            }
            return Ok(texture.clone());
        }
        let format = FormatInfo::new(
            dmabuf.format().code as u32,
            u64::from(dmabuf.format().modifier),
        );
        if self.l2_formats.contains(&format) {
            UploadHistory::invalidate(surface);
            // L2: fence-gate then EGLImage import (never reached on this
            // device: the host EGL cannot import dmabufs - G4 closed)
            let acquire = acquire_wait(self.egl_display, dmabuf, self.native_fence_sync);
            if self.stats.path.is_none() {
                self.stats.path = Some(BufferPath::L2);
                self.stats.acquire_mode = Some(match acquire.mode {
                    AcquireMode::EglWaitSync => "egl_wait_sync",
                    AcquireMode::KernelImplicit => "kernel_implicit",
                    AcquireMode::Unavailable => "unavailable",
                });
            }
            tracing::debug!(
                name: "dmabuf_acquire",
                mode = ?acquire.mode,
                export_ok = acquire.export_ok,
            );
            return self.inner.import_dma_buffer(buffer, surface, damage)
                .or_else(|e| self.stats.defer_import("dmabuf_import_failed", e));
        }
        // L1: validated linear pixels, with one acquire for either transfer method.
        if self.stats.path.is_none() {
            self.stats.path = Some(BufferPath::L1);
            self.stats.acquire_mode = Some("cpu_mmap");
        }
        let layout = match linear::validate_layout(dmabuf) {
            Ok(l) => l,
            Err(e) => {
                tracing::warn!(
                    name: "l1_validate_failed",
                    detail = format!("{e}"),
                );
                return self.stats.defer_import("l1_validate_failed", GlesError::MappingError);
            }
        };
        let (buffer_id, previous) = self.cache.lookup(buffer);
        let context = linear::L1BufferContext {
            window_id: self.window_id,
            buffer_id,
        };
        // bounded fence wait (never hang the compositor on a stuck guest)
        let t_fence = std::time::Instant::now();
        let fence = linear::wait_fence(dmabuf, context);
        self.stats.l1_timings.fence_wait_us += t_fence.elapsed().as_micros() as u64;
        if !fence.ready() {
            // Smithay memoizes Ok(texture) for this commit. Returning a previous picture here
            // would skip the fence on retry; keep the previous Android frame, not a texture alias.
            tracing::debug!(name: "dmabuf_l1_frame_dropped", window_id = context.window_id,
                buffer_id = context.buffer_id, reason = fence.result, hold = "target_previous_frame");
            return self.stats.defer_import(fence.result, GlesError::MappingError);
        }
        let full = Region::from_size((layout.width as i32, layout.height as i32).into());
        let changed = damage.iter().copied().reduce(Region::merge)
            .and_then(|rect| rect.intersection(full))
            .filter(|r| r.size.w > 0 && r.size.h > 0)
            .unwrap_or(full);
        let history = surface.map(|s| s.data_map.get_or_insert(RefCell::<UploadHistory>::default));
        // Don't spin up a Vulkan device for transient UI. Promote only a
        // recycled, full-frame, whole-pixel buffer of at least 1 megapixel.
        #[cfg(target_os = "android")]
        if previous != 0 && changed == full && self.native_fence_sync
            && layout.width * layout.height >= 1_000_000 && layout.stride % 4 == 0
            && dmabuf.offsets().next() == Some(0)
        {
            match self.copy_linear(buffer, dmabuf, layout, context) {
                Ok(Some(texture)) => {
                    if let (Some(history), Some(entry)) = (history, self.cache.map.get_mut(&buffer.id())) {
                        entry.upload_serial = history.borrow_mut().record(changed, full);
                    }
                    return Ok(texture);
                }
                Ok(None) => {}
                Err(error) => {
                    let reason = if self.cache.transfers.failed() {
                        "gpu_transfer_failed"
                    } else {
                        "gpu_suffix_sync_failed"
                    };
                    return self.stats.defer_import(reason, error);
                }
            }
        }
        let t_sync = std::time::Instant::now();
        let sync_start = linear::sync_start(dmabuf, context);
        self.stats.l1_timings.cpu_sync_us += t_sync.elapsed().as_micros() as u64;
        if let Err(error) = sync_start {
            return self.stats.defer_import("cpu_sync_start_failed", error);
        }
        let t_upload = std::time::Instant::now();
        let cached = self
            .cache
            .map
            .get_mut(&buffer.id())
            .and_then(L1CacheEntry::begin_cpu_write);
        let allocating = cached.is_none();
        let result = if let Some(texture) = cached {
            let region = history.map_or(full, |h| h.borrow().region(previous, changed, full));
            linear::update(
                self.inner,
                &texture,
                dmabuf,
                layout,
                region,
                &mut self.stats.l1_timings,
            )
            .map(|bytes| {
                self.stats.uploaded_bytes += bytes;
                tracing::debug!(name: "dmabuf_l1_texture_refresh", window_id = context.window_id,
                    buffer_id = context.buffer_id, width = layout.width, height = layout.height,
                    damage_regions = damage.len(), uploaded_bytes = bytes,
                    mode = if region == full { "full_buffer" } else { "damage_history" });
                texture
            })
        } else {
            linear::upload(self.inner, dmabuf, layout, &mut self.stats.l1_timings)
        };
        let t_sync = std::time::Instant::now();
        // END must run even when mapping/upload fails after a successful START.
        let sync_end = linear::sync_end(dmabuf, context);
        self.stats.l1_timings.cpu_sync_us += t_sync.elapsed().as_micros() as u64;
        if let Err(error) = sync_end {
            return self.stats.defer_import("cpu_sync_end_failed", error);
        }
        let texture = match result {
            Ok(texture) => texture,
            Err(error) => return self.stats.defer_import("texture_upload_failed", error),
        };
        self.stats.upload_ms += t_upload.elapsed().as_millis() as u64;
        if allocating {
            self.stats.uploaded_bytes +=
                texture.size().w.max(0) as u64 * texture.size().h.max(0) as u64 * 4;
        }
        let serial = history.map_or(0, |h| h.borrow_mut().record(changed, full));
        self.cache.store(buffer, &texture, serial);
        Ok(texture)
    }
}

#[cfg(test)]
mod upload_history_tests {
    use super::*;

    #[test]
    fn only_a_write_invalidates_the_previous_damage_baseline() {
        let full = Region::from_size((100, 90).into());
        let changed = Region::new((12, 10).into(), (6, 4).into());
        let mut history = UploadHistory::default();
        let mut entry = L1CacheEntry {
            buffer_id: 1,
            texture: None,
            upload_serial: history.record(full, full),
            #[cfg(target_os = "android")]
            gpu: None,
            #[cfg(target_os = "android")]
            unsupported: false,
        };
        // An acquire timeout skips a write while another slot advances the
        // same surface. Retrying must incorporate both damage regions.
        let (_, previous) = entry.snapshot();
        assert_eq!(history.region(previous, changed, full), changed);
        let other = Region::new((1, 1).into(), (2, 2).into());
        history.record(other, full);
        let (_, retry) = entry.snapshot();
        assert_eq!(history.region(retry, changed, full), other.merge(changed));
        let _ = entry.begin_cpu_write();
        assert_eq!(history.region(entry.upload_serial, changed, full), full);
    }

    #[test]
    fn rotating_slots_include_every_intermediate_change() {
        let full = Region::from_size((101, 90).into());
        let mut h = UploadHistory::default();
        let first = h.record(full, full);
        let left = Region::new((2, 6).into(), (5, 10).into());
        let right = Region::new((73, 28).into(), (7, 3).into());
        let last = Region::new((11, 2).into(), (1, 1).into());
        h.record(left, full);
        h.record(right, full);
        assert_eq!(h.region(first, last, full), Region::new((2, 2).into(), (78, 29).into()));
        assert_eq!(h.region(first, full, full), full);
        let mut other = UploadHistory::default();
        other.record(left, full);
        assert_eq!(other.region(first, right, full), full);
        let small = Region::from_size((90, 50).into());
        assert_eq!(h.region(first, last, small), small);
        h.record(last, full);
        h.record(right, full);
        assert_eq!(h.region(first, last, full), full);
        let old_size = h.record(left, full);
        h.record(right, small);
        assert_eq!(h.region(old_size, left, full), full);
    }
}

/// Assemble the full element list for one window: popup subtrees first, then
/// the toplevel surface tree (with its subsurfaces).
///
/// `draw_render_elements` expects **top-first** order. Popups must precede the
/// opaque 1920×1080 toplevel; appending them after it paints them underneath
/// and the framebuffer hash stays at the bare-orient value (device 2026-08-17).
/// Within one tree, `render_elements_from_surface_tree` already returns
/// subsurfaces before the parent — do not reverse that.
pub fn popup_surface_offset(
    toplevel_geometry_loc: Point<i32, Logical>,
    popup_offset: Point<i32, Logical>,
    popup_geometry_loc: Point<i32, Logical>,
) -> Point<i32, Logical> {
    // xdg_popup configured geometry is relative to its parent's window
    // geometry, while render_elements_from_surface_tree expects the popup
    // wl_surface origin. This is Smithay Window::render_elements' canonical
    // conversion and also has to be shared by input hit-testing.
    toplevel_geometry_loc + popup_offset - popup_geometry_loc
}

// Some clients keep the toplevel as an empty input/positioning surface and
// render into a smaller subsurface. Never treat a popup as that subsurface.
#[derive(Default)]
struct Backdrop(Option<(ObjectId, CommitCounter, bool)>);

/// # Safety
/// `pool` and `data` must belong to the same live Smithay SHM mapping.
unsafe fn empty_backdrop(pool: *const u8, data: BufferData) -> bool {
    if !matches!(
        data.format,
        wl_shm::Format::Argb8888 | wl_shm::Format::Abgr8888
    ) {
        return false;
    }
    // Smithay validated the pool extent and row pitch. The client can still
    // modify the mapping: read pixel values, never form a slice or read slack.
    for y in 0..data.height {
        let offset = (data.offset + y * data.stride) as usize;
        let row = unsafe { pool.add(offset).cast::<[u8; 4]>() };
        for x in 0..data.width as usize {
            if unsafe { row.add(x).read_volatile() } != [0; 4] {
                return false;
            }
        }
    }
    true
}

pub fn assemble_elements<'a>(
    elements: &mut Vec<WaylandSurfaceRenderElement<L1ImportRenderer<'a>>>,
    renderer: &mut L1ImportRenderer<'a>,
    toplevel: &smithay::reexports::wayland_server::protocol::wl_surface::WlSurface,
    content_origin: Point<i32, Physical>,
    scale: f64,
) -> Option<Rectangle<i32, Physical>> {
    let mut geometry_loc = None;
    for (popup, offset) in smithay::desktop::PopupManager::popups_for_surface(toplevel) {
        let toplevel_geometry_loc = *geometry_loc.get_or_insert_with(|| {
            with_states(toplevel, |states| {
                states
                    .cached_state
                    .get::<SurfaceCachedState>()
                    .current()
                    .geometry
                    .map(|geometry| geometry.loc)
                    .unwrap_or_default()
            })
        });
        let popup_origin =
            popup_surface_offset(toplevel_geometry_loc, offset, popup.geometry().loc);
        append_tree(
            elements,
            renderer,
            popup.wl_surface(),
            popup_origin.to_physical_precise_round(scale) + content_origin,
            scale,
        );
        if renderer.deferred().is_some() {
            return None;
        }
    }
    let start = elements.len();
    append_tree(elements, renderer, toplevel, content_origin, scale);
    let [child, parent] = &elements[start..] else {
        return None;
    };
    if parent.id() != &Id::from_wayland_resource(toplevel)
        || smithay::wayland::dmabuf::get_dmabuf(child.buffer()).is_err()
    {
        return None;
    }
    let transparent = with_states(toplevel, |states| {
        let cache = states.data_map.get_or_insert(RefCell::<Backdrop>::default);
        let mut cache = cache.borrow_mut();
        let buffer = parent.buffer();
        let commit = parent.current_commit();
        if let Some((id, previous, empty)) = &cache.0 {
            if *previous == commit && *id == buffer.id() {
                return *empty;
            }
        }
        let empty = with_buffer_contents(buffer, |pool, _, data| {
            // SAFETY: both arguments are from this mapping, used only within the callback.
            unsafe { empty_backdrop(pool, data) }
        })
        .unwrap_or(false);
        cache.0 = Some((buffer.id(), commit, empty));
        empty
    });
    if !transparent {
        return None;
    }
    let visible = child.geometry(scale.into());
    elements.pop();
    Some(visible)
}

/// Follow Smithay's top-first traversal, but borrow the actual release lease
/// *before* from_surface locks RendererSurfaceState for import. On a failed
/// submit there may never be a render element from which to recover it.
fn append_tree<'a>(
    elements: &mut Vec<WaylandSurfaceRenderElement<L1ImportRenderer<'a>>>,
    renderer: &mut L1ImportRenderer<'a>,
    root: &smithay::reexports::wayland_server::protocol::wl_surface::WlSurface,
    origin: Point<i32, Physical>,
    scale: f64,
) {
    with_surface_tree_downward(
        root,
        origin.to_f64(),
        |_, states, location| {
            let view = states
                .data_map
                .get::<RendererSurfaceStateUserData>()
                .and_then(|data| data.lock().unwrap().view());
            match view {
                Some(view) => {
                    TraversalAction::DoChildren(*location + view.offset.to_f64().to_physical(scale))
                }
                None => TraversalAction::SkipChildren,
            }
        },
        |surface, states, location| {
            if renderer.deferred().is_some() {
                return;
            }
            let Some(data) = states.data_map.get::<RendererSurfaceStateUserData>() else {
                return;
            };
            let state = data.lock().unwrap();
            let Some(view) = state.view() else { return };
            #[cfg(target_os = "android")]
            if renderer.native_fence_sync
                && renderer.cache.transfers.available(L1TextureCache::CAPACITY)
            {
                renderer.source = state.buffer().cloned();
            }
            drop(state);
            let element = WaylandSurfaceRenderElement::from_surface(
                renderer,
                surface,
                states,
                *location + view.offset.to_f64().to_physical(scale),
                1.0,
                Kind::Unspecified,
            );
            #[cfg(target_os = "android")]
            {
                renderer.source = None;
            }
            match element {
                Ok(Some(element)) => elements.push(element),
                Ok(None) => {}
                Err(error) => {
                    tracing::debug!(name: "surface_import_failed", %error);
                    renderer
                        .stats
                        .deferred
                        .get_or_insert("surface_import_failed");
                }
            }
        },
        |_, _, _| true,
    );
}

/// One toplevel tree in a host target. Entries are supplied in top-first
/// stacking order so transient children cover their parent exactly like a
/// desktop compositor.
pub struct TreeSurface<'a> {
    pub surface: &'a smithay::reexports::wayland_server::protocol::wl_surface::WlSurface,
    pub content_origin: Point<i32, Physical>,
}

/// Host-side fade on a window's outer edges, in content-rect pixels.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct WindowEdgeFade {
    /// Horizontal edges fade inward; both may be active with a vertical edge.
    pub left: bool,
    pub right: bool,
    pub top: bool,
    pub bottom: bool,
    /// Ramp length as a fraction of the relevant content axis (0 disables the fade).
    pub fraction: f32,
}

/// A render request for one host window. `trees` can contain an explicitly
/// parented toplevel hierarchy; only `window_id` owns the PICO target.
pub struct TreeRenderRequest<'a> {
    pub window_id: &'a runtime_ipc::WindowId,
    /// False replays only a certified content FBO with current presentation effects.
    pub repaint_content: bool,
    pub trees: Vec<TreeSurface<'a>>,
    /// Logical-to-pixel scale used by geometry, subsurfaces, popups and input.
    pub scale: f64,
    /// Actual per-window PICO Surface size.
    pub width: i32,
    pub height: i32,
    /// Actual visible xdg geometry inside the target (may be centered).
    pub content_rect: Rectangle<i32, Physical>,
    /// Rounded radius of the visible Linux content, in target pixels.
    pub content_corner_radius: i32,
    /// Outer-edge alpha ramp; `None` keeps every edge opaque.
    pub edge: Option<WindowEdgeFade>,
}

/// Publish path of the toplevel's current buffer (L0/L1/L2), for the
/// `frame_presented`/`buffer_path` evidence events.
pub fn toplevel_buffer_path(
    surface: &smithay::reexports::wayland_server::protocol::wl_surface::WlSurface,
) -> Option<BufferPath> {
    smithay::wayland::compositor::with_states(surface, |states| {
        states
            .data_map
            .get::<smithay::backend::renderer::utils::RendererSurfaceStateUserData>()
            .and_then(|d| d.lock().ok())
            .and_then(|d| d.buffer().map(|b| buffer_type(&b)))
            .map(|t| match t {
                Some(smithay::backend::renderer::BufferType::Dma) => BufferPath::L1,
                _ => BufferPath::L0,
            })
    })
}

#[cfg(test)]
mod tests {
    use super::{popup_surface_offset, GlesError, TreeUploadStats};
    use smithay::utils::{Logical, Point};

    #[test]
    fn backdrop_ignores_row_padding_but_not_the_last_pixel_or_opaque_formats() {
        use super::{empty_backdrop, wl_shm, BufferData};

        let mut pixels = [0_u8; 25];
        pixels[0] = 1;
        pixels[9..13].fill(255);
        let data = BufferData {
            offset: 1,
            width: 2,
            height: 2,
            stride: 12,
            format: wl_shm::Format::Argb8888,
        };
        // SAFETY: the array includes the offset and both complete strided rows.
        unsafe {
            assert!(empty_backdrop(pixels.as_ptr(), data));
            assert!(!empty_backdrop(
                pixels.as_ptr(),
                BufferData {
                    format: wl_shm::Format::Xrgb8888,
                    ..data
                }
            ));
            pixels[20] = 1;
            assert!(!empty_backdrop(pixels.as_ptr(), data));
        }
    }

    #[test]
    fn fence_miss_defers_target_without_caching_a_texture_for_this_commit() {
        let mut stats = TreeUploadStats::default();
        assert!(stats.defer_import("timeout", GlesError::MappingError).is_err());
        assert_eq!(stats.deferred, Some("timeout"));
    }

    #[test]
    fn popup_surface_offset_matches_smithay_window_coordinates() {
        let toplevel_geometry = Point::<i32, Logical>::from((26, 23));
        let configured_popup = Point::<i32, Logical>::from((85, 64));
        let popup_geometry = Point::<i32, Logical>::from((12, 10));

        assert_eq!(
            popup_surface_offset(toplevel_geometry, configured_popup, popup_geometry),
            Point::from((99, 77)),
        );
    }
}
