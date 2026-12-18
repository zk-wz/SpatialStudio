//! Phase 5 surface-tree render path.
//!
//! [`L1ImportRenderer`] wraps the shared [`GlesRenderer`] to inject the L1
//! CPU-upload fallback for dmabufs the host EGL cannot import (G4: L2 is
//! closed on this device). Every other operation delegates to the inner
//! renderer. A bounded [`L1TextureCache`] reuses GLES texture allocations;
//! every presentation of a reused WSI buffer still refreshes its pixels.
//!
//! Buffer lifecycle: with `on_commit_buffer_handler` running in the commit
//! handler, smithay owns buffer updates and releases (the `Buffer` wrapper
//! releases the `wl_buffer` when the last reference drops). L1 textures are
//! CPU copies, so no extra frame hold is needed; L2 textures are EGLImages
//! (live views) whose sampling is fence-gated by [`crate::fence::acquire_wait`].

use std::collections::{HashMap, VecDeque};

use buffer_bridge::{BufferPath, FormatInfo};
use smithay::backend::allocator::dmabuf::Dmabuf;
use smithay::backend::allocator::format::FormatSet;
use smithay::backend::allocator::Buffer as AllocBuffer;
use smithay::backend::allocator::Format;
use smithay::backend::allocator::Fourcc;
use smithay::backend::egl::ffi::egl::types::EGLDisplay;
use smithay::backend::renderer::element::surface::{
    render_elements_from_surface_tree, WaylandSurfaceRenderElement,
};
use smithay::backend::renderer::element::Kind;
use smithay::backend::renderer::gles::{GlesError, GlesRenderer, GlesTexture};
use smithay::backend::renderer::sync::SyncPoint;
use smithay::backend::renderer::{
    buffer_type, DebugFlags, ImportDma, ImportDmaWl, ImportMem, ImportMemWl, Renderer,
    RendererSuper, Texture as TextureTrait, TextureFilter,
};
use smithay::reexports::wayland_server::backend::ObjectId;
use smithay::reexports::wayland_server::protocol::wl_buffer::WlBuffer;
use smithay::reexports::wayland_server::Resource;
use smithay::utils::{Buffer as BufferCoord, Logical, Physical, Point, Rectangle, Size, Transform};
use smithay::wayland::compositor::{with_states, SurfaceData};
use smithay::wayland::shell::xdg::SurfaceCachedState;

use crate::fence::{acquire_wait, AcquireMode};
use crate::linear;

/// Bounded per-WlBuffer texture-allocation cache for L1 CPU uploads. Entries
/// hold GPU textures, but their pixels are mutable and refreshed on every
/// presentation; eviction drops the oldest allocation.
#[derive(Debug)]
pub struct L1TextureCache {
    map: HashMap<ObjectId, L1CacheEntry>,
    order: VecDeque<ObjectId>,
    next_buffer_id: u64,
}
#[derive(Debug)]
struct L1CacheEntry {
    buffer_id: u64,
    texture: Option<GlesTexture>,
}
impl L1TextureCache {
    /// Cache ceiling: 32 textures (static popups/subsurfaces); beyond that the
    /// oldest entry is evicted and re-uploaded on demand.
    pub const CAPACITY: usize = 32;

    pub fn new() -> Self {
        L1TextureCache {
            map: HashMap::new(),
            order: VecDeque::new(),
            next_buffer_id: 0,
        }
    }

    /// Look up both identity and allocation in one probe. A hit still requires
    /// a fresh acquire and upload, even when the damage list is empty.
    fn lookup(&mut self, buffer: &WlBuffer) -> (u64, Option<GlesTexture>) {
        let key = buffer.id();
        if let Some(entry) = self.map.get(&key) {
            return (entry.buffer_id, entry.texture.clone());
        }
        self.next_buffer_id += 1;
        // A commit can outlive its protocol resource. Upload it normally, without creating
        // another cache entry after its one destruction notification has already run.
        if !buffer.is_alive() {
            return (self.next_buffer_id, None);
        }
        self.map.insert(
            key.clone(),
            L1CacheEntry {
                buffer_id: self.next_buffer_id,
                texture: None,
            },
        );
        self.order.push_back(key);
        while self.order.len() > Self::CAPACITY {
            if let Some(oldest) = self.order.pop_front() {
                self.map.remove(&oldest);
            }
        }
        (self.next_buffer_id, None)
    }

    fn store(&mut self, buffer: &WlBuffer, texture: &GlesTexture) {
        // A destroyed resource deliberately has no slot.
        if let Some(entry) = self.map.get_mut(&buffer.id()) {
            entry.texture = Some(texture.clone());
        }
    }

    pub fn remove(&mut self, key: &ObjectId) -> bool {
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
/// delegate to the inner `GlesRenderer`; only `import_dma_buffer` is
#[derive(Debug)]
pub struct L1ImportRenderer<'a> {
    inner: &'a mut GlesRenderer,
    cache: &'a mut L1TextureCache,
    l2_formats: &'a [FormatInfo],
    egl_display: EGLDisplay,
    native_fence_sync: bool,
    stats: &'a mut TreeUploadStats,
    window_id: &'a str,
}

impl<'a> L1ImportRenderer<'a> {
    pub fn deferred(&self) -> Option<&'static str> {
        self.stats.deferred
    }

    pub fn new(
        inner: &'a mut GlesRenderer,
        cache: &'a mut L1TextureCache,
        l2_formats: &'a [FormatInfo],
        egl_display: EGLDisplay,
        native_fence_sync: bool,
        stats: &'a mut TreeUploadStats,
        window_id: &'a str,
    ) -> Self {
        L1ImportRenderer {
            inner,
            cache,
            l2_formats,
            egl_display,
            native_fence_sync,
            stats,
            window_id,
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

impl Renderer for L1ImportRenderer<'_> {
    fn context_id(&self) -> smithay::backend::renderer::ContextId<GlesTexture> {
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
            Err(_) => return self.inner.import_dma_buffer(buffer, surface, damage)
                .or_else(|e| self.stats.defer_import("dmabuf_import_failed", e)),
        };
        let format = FormatInfo::new(
            dmabuf.format().code as u32,
            u64::from(dmabuf.format().modifier),
        );
        if self.l2_formats.contains(&format) {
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
        // L1: CPU mmap + upload (the publish path on this device)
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
        let (buffer_id, cached) = self.cache.lookup(buffer);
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
        let t_sync = std::time::Instant::now();
        let sync_start = linear::sync_start(dmabuf, context);
        self.stats.l1_timings.cpu_sync_us += t_sync.elapsed().as_micros() as u64;
        if let Err(error) = sync_start {
            return self.stats.defer_import("cpu_sync_start_failed", error);
        }
        let t_upload = std::time::Instant::now();
        let allocating = cached.is_none();
        let result = if let Some(texture) = cached {
            linear::update(
                self.inner,
                &texture,
                dmabuf,
                layout,
                &mut self.stats.l1_timings,
            )
            .map(|bytes| {
                self.stats.uploaded_bytes += bytes;
                tracing::debug!(name: "dmabuf_l1_texture_refresh", window_id = context.window_id,
                    buffer_id = context.buffer_id, width = layout.width, height = layout.height,
                    damage_regions = damage.len(), uploaded_bytes = bytes, mode = "full_buffer",
                    reason = "buffer_damage_history_unavailable");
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
            self.cache.store(buffer, &texture);
        }
        Ok(texture)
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

pub fn assemble_elements<'a>(
    elements: &mut Vec<WaylandSurfaceRenderElement<L1ImportRenderer<'a>>>,
    renderer: &mut L1ImportRenderer<'a>,
    toplevel: &smithay::reexports::wayland_server::protocol::wl_surface::WlSurface,
    content_origin: Point<i32, Physical>,
    scale: f64,
) {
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
        elements.extend(render_elements_from_surface_tree(
            renderer,
            popup.wl_surface(),
            popup_origin.to_physical_precise_round(scale) + content_origin,
            scale,
            1.0,
            Kind::Unspecified,
        ));
        if renderer.deferred().is_some() {
            return;
        }
    }
    let body = render_elements_from_surface_tree(
        renderer,
        toplevel,
        content_origin,
        scale,
        1.0,
        Kind::Unspecified,
    );
    if elements.is_empty() {
        // A single tree with no popups can use Smithay's vector directly.
        *elements = body;
    } else {
        elements.extend(body);
    }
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
