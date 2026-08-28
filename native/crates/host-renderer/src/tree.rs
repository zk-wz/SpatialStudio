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
    map: HashMap<ObjectId, GlesTexture>,
    order: VecDeque<ObjectId>,
}
impl L1TextureCache {
    /// Cache ceiling: 32 textures (static popups/subsurfaces); beyond that the
    /// oldest entry is evicted and re-uploaded on demand.
    pub const CAPACITY: usize = 32;

    pub fn new() -> Self {
        L1TextureCache {
            map: HashMap::new(),
            order: VecDeque::new(),
        }
    }

    pub fn get(&self, key: &ObjectId) -> Option<GlesTexture> {
        self.map.get(key).cloned()
    }

    pub fn insert(&mut self, key: ObjectId, texture: GlesTexture) {
        if self.map.contains_key(&key) {
            return;
        }
        self.map.insert(key.clone(), texture);
        self.order.push_back(key);
        while self.order.len() > Self::CAPACITY {
            if let Some(oldest) = self.order.pop_front() {
                self.map.remove(&oldest);
            }
        }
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
}

impl<'a> L1ImportRenderer<'a> {
    pub fn new(
        inner: &'a mut GlesRenderer,
        cache: &'a mut L1TextureCache,
        l2_formats: &'a [FormatInfo],
        egl_display: EGLDisplay,
        native_fence_sync: bool,
        stats: &'a mut TreeUploadStats,
    ) -> Self {
        L1ImportRenderer {
            inner,
            cache,
            l2_formats,
            egl_display,
            native_fence_sync,
            stats,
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
            Err(_) => return self.inner.import_dma_buffer(buffer, surface, damage),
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
            return self.inner.import_dma_buffer(buffer, surface, damage);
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
                return Err(GlesError::MappingError);
            }
        };
        let key = buffer.id();
        let cached = self.cache.get(&key);
        // bounded fence wait (never hang the compositor on a stuck guest)
        if !linear::wait_fence(dmabuf) {
            // Do not read a buffer the guest is still rendering into. Reuse
            // the previous host copy for this allocation and drop one frame;
            // an uncached first frame still falls through to the kernel's
            // implicit synchronization as the compatibility path.
            if let Some(texture) = cached.as_ref() {
                tracing::debug!(name: "dmabuf_l1_frame_dropped", reason = "fence_timeout");
                return Ok(texture.clone());
            }
        }
        linear::sync_start(dmabuf);
        let t_upload = std::time::Instant::now();
        let result = if let Some(texture) = cached.as_ref() {
            linear::update(self.inner, texture, dmabuf, layout, damage).map(|bytes| {
                self.stats.uploaded_bytes += bytes;
                texture.clone()
            })
        } else {
            linear::upload(self.inner, dmabuf, layout)
        };
        linear::sync_end(dmabuf);
        let texture = result?;
        self.stats.upload_ms += t_upload.elapsed().as_millis() as u64;
        if cached.is_none() {
            self.stats.uploaded_bytes +=
                texture.size().w.max(0) as u64 * texture.size().h.max(0) as u64 * 4;
            self.cache.insert(key, texture.clone());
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
    renderer: &mut L1ImportRenderer<'a>,
    toplevel: &smithay::reexports::wayland_server::protocol::wl_surface::WlSurface,
    content_origin: Point<i32, Physical>,
) -> Vec<WaylandSurfaceRenderElement<L1ImportRenderer<'a>>> {
    let mut elements: Vec<WaylandSurfaceRenderElement<L1ImportRenderer<'a>>> = Vec::new();
    let toplevel_geometry_loc = with_states(toplevel, |states| {
        states
            .cached_state
            .get::<SurfaceCachedState>()
            .current()
            .geometry
            .map(|geometry| geometry.loc)
            .unwrap_or_default()
    });
    for (popup, offset) in smithay::desktop::PopupManager::popups_for_surface(toplevel) {
        let popup_origin =
            popup_surface_offset(toplevel_geometry_loc, offset, popup.geometry().loc);
        elements.extend(render_elements_from_surface_tree(
            renderer,
            popup.wl_surface(),
            popup_origin.to_physical(1) + content_origin,
            1.0,
            1.0,
            Kind::Unspecified,
        ));
    }
    elements.extend(render_elements_from_surface_tree(
        renderer,
        toplevel,
        content_origin,
        1.0,
        1.0,
        Kind::Unspecified,
    ));
    elements
}

/// Full-window draw damage (1920x1080); the FBO pass redraws everything so
/// moving popups never leave trails. Damage-limited FBO passes are a later
pub fn full_damage(width: i32, height: i32) -> Vec<Rectangle<i32, smithay::utils::Physical>> {
    vec![Rectangle::from_size(Size::from((width, height)))]
}

/// Transparent scanline cutouts outside a rounded rectangle. Rows are
/// mirrored across all four corners so square client decoration cannot make
/// only the bottom corners differ from the top corners.
pub fn rounded_corner_cutouts(
    content_rect: Rectangle<i32, Physical>,
    radius: i32,
) -> Vec<Rectangle<i32, Physical>> {
    let width = content_rect.size.w.max(0);
    let height = content_rect.size.h.max(0);
    let radius = radius.clamp(0, width.min(height) / 2);
    if radius == 0 {
        return Vec::new();
    }
    let radius_f = f64::from(radius);
    let mut cutouts = Vec::with_capacity(radius as usize * 4);
    for y in 0..radius {
        let dy = radius_f - (f64::from(y) + 0.5);
        let boundary = radius_f - (radius_f * radius_f - dy * dy).max(0.0).sqrt();
        // Clear pixels whose centers are outside the circle.
        let clear_width = (boundary - 0.5).ceil().max(0.0) as i32;
        if clear_width == 0 {
            continue;
        }
        let top_y = content_rect.loc.y + y;
        let bottom_y = content_rect.loc.y + height - 1 - y;
        let left_x = content_rect.loc.x;
        let right_x = content_rect.loc.x + width - clear_width;
        cutouts.push(Rectangle::new(
            (left_x, top_y).into(),
            (clear_width, 1).into(),
        ));
        cutouts.push(Rectangle::new(
            (right_x, top_y).into(),
            (clear_width, 1).into(),
        ));
        cutouts.push(Rectangle::new(
            (left_x, bottom_y).into(),
            (clear_width, 1).into(),
        ));
        cutouts.push(Rectangle::new(
            (right_x, bottom_y).into(),
            (clear_width, 1).into(),
        ));
    }
    cutouts
}

/// A render request for one window: the toplevel surface tree (plus popups)
/// rendered into the per-window FBO and blitted to the window surface.
pub struct TreeRenderRequest<'a> {
    pub window_id: &'a runtime_ipc::WindowId,
    pub surface: &'a smithay::reexports::wayland_server::protocol::wl_surface::WlSurface,
    /// Actual per-window PICO Surface size.
    pub width: i32,
    pub height: i32,
    /// Translation from the xdg surface origin into the PICO target. It crops
    /// transparent client-side decoration shadows and, for a fixed client
    /// below PICO's planar floor, centers the visible geometry. Toplevel and
    /// popup positions always share the same translation.
    pub content_origin: Point<i32, Physical>,
    /// Actual visible xdg geometry inside the target (may be centered).
    pub content_rect: Rectangle<i32, Physical>,
    /// Rounded radius of the visible Linux content, in target pixels.
    pub content_corner_radius: i32,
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
    use super::{popup_surface_offset, rounded_corner_cutouts};
    use smithay::utils::{Logical, Point};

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

    #[test]
    fn zero_radius_preserves_legacy_rectangle() {
        assert!(rounded_corner_cutouts(((0, 0), (100, 80)).into(), 0).is_empty());
    }

    #[test]
    fn rounded_cutouts_are_four_way_symmetric_and_in_bounds() {
        let cutouts = rounded_corner_cutouts(((10, 15), (100, 80)).into(), 20);
        assert_eq!(cutouts.len() % 4, 0);
        assert_eq!(cutouts[0].loc.x, 10);
        assert_eq!(cutouts[0].loc.y, 15);
        assert_eq!(cutouts[0].size.w, 16);
        assert_eq!(cutouts[1].loc.x, 94);
        assert_eq!(cutouts[2].loc.y, 94);
        assert_eq!(cutouts[3].loc.x, 94);
        for rect in cutouts {
            assert!(rect.loc.x >= 10 && rect.loc.y >= 15);
            assert!(rect.loc.x + rect.size.w <= 110);
            assert!(rect.loc.y + rect.size.h <= 95);
        }
    }
}
