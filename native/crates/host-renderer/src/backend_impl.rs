//! The host EGL backend. One transfer or shared image with its exact view can
//! be sampled in the final blit. Other trees are composed into a window FBO.

use std::collections::{HashMap, HashSet};

use crate::egl::EglInitError;
use crate::lifetime::FrameUse;
use crate::linear;
use crate::readback;
use crate::tree::{
    self, L1ImportRenderer, L1TextureCache, TreeRenderRequest, TreeUploadStats, WindowEdgeFade,
};
use crate::window::{SurfaceHandle, TargetError, WindowTarget};
use buffer_bridge::{BufferPath, FormatInfo};
use jni::objects::JObject;
use jni::refs::Global;
use jni::Env;
use runtime_ipc::WindowId;
use smithay::backend::allocator::dmabuf::Dmabuf;
use smithay::backend::allocator::Fourcc;
use smithay::backend::egl::fence::EGLFence;
use smithay::backend::renderer::gles::{
    GlesError, GlesTexProgram, GlesTexture, Uniform, UniformName, UniformType,
};
use smithay::backend::renderer::sync::SyncPoint;
use smithay::backend::renderer::{
    Bind as _, Color32F, Frame as _, ImportDma, Offscreen, Renderer as _, Texture as _,
};
use smithay::reexports::wayland_server::protocol::wl_buffer::WlBuffer;
use smithay::utils::{Physical, Rectangle, Size, Transform};
use thiserror::Error;

#[derive(Debug, Error)]
pub enum RenderError {
    #[error("egl init failed: {0}")]
    EglInit(#[from] EglInitError),
    #[error("window {0} has no surface attached")]
    NoSurface(String),
    #[error("frame deferred: {0}")]
    FrameDeferred(&'static str),
    #[error("make_current failed: {0}")]
    MakeCurrent(String),
    #[error("dmabuf buffer access failed: {0}")]
    Dmabuf(String),
    #[error("shm import failed: {0}")]
    Import(#[from] GlesError),
    #[error("render failed: {0}")]
    Render(GlesError),
    #[error("swap failed: {0}")]
    Swap(String),
    #[error("surface attach failed: {0}")]
    Target(#[from] TargetError),
}

pub struct FrameStats {
    pub uploaded_bytes: u64,
    /// Total frame time (upload + draw + swap).
    pub render_ms: u64,
    /// Buffer acquisition + texture upload/import only.
    pub upload_ms: u64,
    /// FBO pass + blit (GPU flush) only.
    pub draw_ms: u64,
    /// eglSwapBuffers only.
    pub swap_ms: u64,
    /// L0 shm, L1 upload/transfer or L2 direct texture.
    pub path: BufferPath,
    /// Producer handoff for dmabuf frames, including shared_image; None for shm.
    pub acquire_mode: Option<&'static str>,
}
/// Drain state of a closing window's last-frame fence (polled from the
/// compositor pacing tick; never a blocking wait on the compositor thread).
#[derive(Debug, Clone, PartialEq)]
#[must_use = "drained buffers must be released by the compositor"]
pub enum DrainState {
    /// Fence not reached yet: poll again on the next tick.
    Pending,
    /// Fence reached (or no fence existed): these buffers are safe to
    /// release; the compositor dedups against its own current-buffer slot.
    Drained { buffers: Vec<WlBuffer> },
}

type AttachmentUse = FrameUse<SyncPoint>;

fn poll_attachment(egl: &crate::AndroidEgl, attachment: &mut AttachmentUse) -> bool {
    if attachment.needs_fence() && egl.ensure_current().is_ok() {
        // A failed finish may already have issued commands. Fence them in
        // the same context instead of inferring completion from an older sync.
        if let Ok(fence) = EGLFence::create(&egl.display) {
            crate::hardware::flush();
            let _ = attachment.finish(Ok::<_, ()>(fence.into()));
        }
    }
    attachment.drained(SyncPoint::is_reached)
}

/// Seam between the compositor and the concrete render path. [`EglBackend`]
/// carries both the L0 shm path and the L2 dmabuf import path.
pub trait RenderBackend {
    /// Attach a new Android Surface for `window`. Replaces an existing target
    /// (the old EGLSurface + ANativeWindow are dropped).
    fn attach(
        &mut self,
        env: &Env,
        window_id: &WindowId,
        surface: &JObject,
        handle: SurfaceHandle,
        width: i32,
        height: i32,
    ) -> Result<(), RenderError>;
    fn resize(&mut self, window_id: &WindowId, width: i32, height: i32) -> Result<(), RenderError>;
    /// Render one window's surface tree (toplevel + subsurfaces + popups).
    fn render_tree(&mut self, request: &TreeRenderRequest<'_>) -> Result<FrameStats, RenderError>;
    /// Detach the surface identified by `handle` (stale handles are ignored).
    fn detach(&mut self, window_id: &WindowId, handle: SurfaceHandle);

    /// Retire the current attachment's draws and copies exactly once. A new
    /// surface for the same window can render while older attachments drain.
    fn begin_window_close(&mut self, window_id: &WindowId);

    /// Non-blocking fence poll for a closing window (call from the pacing
    /// tick, never a blocking wait). No entry = `Drained` with no buffers.
    fn poll_window_drain(&mut self, window_id: &WindowId) -> DrainState;

    /// dmabuf formats/modifiers the host EGL can import as textures. Empty =
    /// no dmabuf import capability: the compositor must not advertise the
    /// dmabuf global.
    fn import_formats(&self) -> &[FormatInfo];

    /// Validate a dmabuf at buffer creation (DmabufHandler::dmabuf_imported):
    /// import it as an EGLImage and drop it. Failure must not panic and must
    /// not downgrade the surface here; the protocol layer decides the
    /// fallback (client falls back to shm on `notifier.failed()`).
    fn test_import_dmabuf(&mut self, buffer: &Dmabuf) -> Result<(), RenderError>;

    /// dmabuf formats/modifiers the host can CPU-mmap and upload (L1).
    /// Constant set on this device; structural+mmap feasibility is verified
    /// per buffer by [`RenderBackend::test_map_dmabuf`].
    fn cpu_mappable_formats(&self) -> Vec<FormatInfo>;

    /// Validate a dmabuf against the L1 set (structure + mmap feasibility).
    fn test_map_dmabuf(&mut self, buffer: &Dmabuf) -> Result<(), RenderError>;

    /// Request a one-shot pre-swap readback on the NEXT render of `window_id`
    /// (the only point where the framebuffer is guaranteed fresh: the draw
    /// just happened and the swap has not queued the buffer yet). Emits the
    /// `frame_readback_hash` INFO event from inside `render()`.
    fn request_readback(&mut self, window_id: &WindowId);
}

/// An attachment has no publishable pixels until a complete content frame swaps successfully.
struct ContentFbo {
    size: Size<i32, Physical>,
    texture: Option<GlesTexture>,
    certified: Option<PublishedContent>,
}

struct PublishedContent {
    layout: (Rectangle<i32, Physical>, i32),
    visible_rect: Rectangle<i32, Physical>,
    path: BufferPath,
    /// When present, this pinned layer is the content, not the scratch FBO.
    direct: Option<tree::DirectLayer>,
}

impl ContentFbo {
    /// A direct-only window needs no second full-size allocation. Once a
    /// multi-layer frame or a cold snapshot uses the scratch target, reuse it.
    fn storage<'a>(
        slot: &'a mut Option<GlesTexture>,
        size: Size<i32, Physical>,
        renderer: &mut smithay::backend::renderer::gles::GlesRenderer,
    ) -> Result<&'a mut GlesTexture, RenderError> {
        if let Some(texture) = slot {
            return Ok(texture);
        }
        let texture: GlesTexture = renderer.create_buffer(Fourcc::Argb8888, (size.w, size.h).into())?;
        // Offscreen allocations default to REPEAT, unlike imported textures.
        renderer.with_context(|gl| unsafe {
            use smithay::backend::renderer::gles::ffi as g;
            gl.BindTexture(g::TEXTURE_2D, texture.tex_id());
            gl.TexParameteri(g::TEXTURE_2D, g::TEXTURE_WRAP_S, g::CLAMP_TO_EDGE as i32);
            gl.TexParameteri(g::TEXTURE_2D, g::TEXTURE_WRAP_T, g::CLAMP_TO_EDGE as i32);
            gl.BindTexture(g::TEXTURE_2D, 0);
        })?;
        Ok(slot.insert(texture))
    }

    /// Effects and snapshots consume the original physical-size FBO. Populate
    /// it once, on demand, without re-importing a possibly newer client tree.
    fn materialize(
        &mut self,
        renderer: &mut smithay::backend::renderer::gles::GlesRenderer,
        cache: &mut L1TextureCache,
        attachment: &mut AttachmentUse,
    ) -> Result<(), RenderError> {
        let Some(content) = self.certified.as_mut() else {
            return Ok(());
        };
        let Some(layer) = &content.direct else {
            return Ok(());
        };
        let size = self.size;
        let full = Rectangle::from_size(size);
        let texture = Self::storage(&mut self.texture, size, renderer)?;
        let mut bound = renderer.bind(texture)?;
        let mut frame = renderer
            .render(&mut bound, size, Transform::Normal)
            .map_err(RenderError::Render)?;
        let drawn = frame.clear(Color32F::TRANSPARENT, &[full]).and_then(|()| {
            frame.render_texture_from_to(
                &layer.texture,
                layer.source,
                layer.destination,
                &[Rectangle::from_size(layer.destination.size)],
                &[],
                Transform::Normal,
                1.0,
                None,
                &[],
            )
        });
        let finished = frame.finish();
        layer.read_by(cache, finished.as_ref().ok());
        attachment.finish(finished).map_err(RenderError::Render)?;
        drawn.map_err(RenderError::Render)?;
        content.direct = None;
        Ok(())
    }
}

struct FeatherMask {
    width: i32,
    height: i32,
    current: Vec<crate::feather::ProjectedMask>,
    previous: Vec<crate::feather::ProjectedMask>,
    blend: f32,
}

impl FeatherMask {
    fn sample(&self, slot: usize) -> Option<&crate::feather::ProjectedMask> {
        if slot < 3 { self.current.get(slot) } else { self.previous.get(slot - 3) }
    }
}

// Keep sampler units distinct from the body (unit zero), even when disabled.
const MASK_UNIFORMS: [[&str; 5]; 6] = [
    ["mask0", "enabled0", "a0", "b0", "c0"],
    ["mask1", "enabled1", "a1", "b1", "c1"],
    ["mask2", "enabled2", "a2", "b2", "c2"],
    ["mask3", "enabled3", "a3", "b3", "c3"],
    ["mask4", "enabled4", "a4", "b4", "c4"],
    ["mask5", "enabled5", "a5", "b5", "c5"],
];

fn set_blit_uniforms(
    uniforms: &mut Vec<Uniform<'static>>, rect: [f32; 4], radius: f32, width: i32, height: i32,
    edge: Option<WindowEdgeFade>, mask: Option<&FeatherMask>,
) {
    uniforms.clear();
    uniforms.extend([
        Uniform::new("content_rect", rect),
        Uniform::new("corner_radius", radius),
        Uniform::new("target_width", width as f32),
        Uniform::new("target_height", height as f32),
        Uniform::new("mask_blend", mask.map_or(1.0, |m| m.blend)),
        Uniform::new("edge_left", if edge.is_some_and(|e| e.left) { 1f32 } else { 0f32 }),
        Uniform::new("edge_right", if edge.is_some_and(|e| e.right) { 1f32 } else { 0f32 }),
        Uniform::new("edge_top", if edge.is_some_and(|e| e.top) { 1f32 } else { 0f32 }),
        Uniform::new("edge_bottom", if edge.is_some_and(|e| e.bottom) { 1f32 } else { 0f32 }),
        Uniform::new("edge_fade", edge.map_or(0f32, |e| e.fraction.clamp(0f32, 1f32))),
    ]);
    for (index, [sampler, enabled, a, b, c]) in MASK_UNIFORMS.into_iter().enumerate() {
        let sample = mask.and_then(|m| m.sample(index));
        uniforms.push(Uniform::new(sampler, (index + 1) as i32));
        uniforms.push(Uniform::new(enabled, if sample.is_some() { 1f32 } else { 0f32 }));
        if let Some(sample) = sample {
            for (row, offset) in [(a, 0), (b, 3), (c, 6)] {
                let m = &sample.matrix;
                uniforms.push(Uniform::new(row, [m[offset], m[offset + 1], m[offset + 2]]));
            }
        }
    }
}

struct FrozenTarget {
    _target: WindowTarget,
    _surface: Global<JObject<'static>>,
    fence: smithay::backend::renderer::sync::SyncPoint,
}

struct FrozenFrameCopy {
    outputs: [FrozenTarget; 2],
    reply: std::sync::mpsc::SyncSender<bool>,
    deadline: std::time::Instant,
}

pub struct EglBackend {
    egl: crate::egl::AndroidEgl,
    targets: HashMap<WindowId, WindowTarget>,
    readback_enabled: bool,
    /// Last submitted draw and in-flight transfer leases of each active
    /// attachment. A deferred import is not a new submission.
    last_sync: HashMap<WindowId, AttachmentUse>,
    /// Per-window composition storage and the last successfully swapped content.
    fbo: HashMap<WindowId, ContentFbo>,
    /// Shared antialiased content mask, applied once during the final GPU blit.
    rounded_blit: GlesTexProgram,
    blit_uniforms: Vec<Uniform<'static>>,
    occlusion: HashMap<WindowId, FeatherMask>,
    mask_textures: crate::feather::MaskTextureCache,
    reap_textures: bool,
    /// L1 dmabuf texture-allocation cache (bounded, keyed by global ObjectId).
    /// Reused swapchain buffers update the cached texture every presentation.
    l1_cache: L1TextureCache,
    /// Geometry evidence is noisy at frame rate, so emit it only once for
    /// each L1-backed window.
    l1_geometry_logged: HashSet<WindowId>,
    /// L2-capable dmabuf formats (cached at init; empty on this device)
    l2_formats: Vec<FormatInfo>,
    /// one-shot readback flag (set by `request_readback`, consumed by `render_tree`)
    readback_on_next_render: Option<WindowId>,
    /// More than one generation may be draining for the same logical window.
    closing: HashMap<WindowId, Vec<AttachmentUse>>,
    frozen_frames: Vec<FrozenFrameCopy>,
}

impl EglBackend {
    /// Copy the certified FBO on its owning GL queue; no tree import or Guest configure.
    pub fn freeze_frame(&mut self, env: &Env, id: &WindowId, width: i32, height: i32,
        full: Global<JObject<'static>>, thumbnail: Global<JObject<'static>>, tw: i32, th: i32,
        reply: std::sync::mpsc::SyncSender<bool>) -> Result<(), RenderError> {
        let pixel_format = self.pixel_format();
        let fbo = self
            .fbo
            .get_mut(id)
            .ok_or(RenderError::FrameDeferred("no certified snapshot content"))?;
        let (rect, radius) = fbo
            .certified
            .as_ref()
            .map(|content| (content.visible_rect, content.layout.1))
            .ok_or(RenderError::FrameDeferred("no certified snapshot content"))?;
        if fbo.size != Size::from((width, height)) {
            return Err(RenderError::FrameDeferred("snapshot size changed"));
        }
        let attachment = self
            .last_sync
            .get_mut(id)
            .ok_or_else(|| RenderError::NoSurface(id.0.clone()))?;
        fbo.materialize(&mut self.egl.renderer, &mut self.l1_cache, attachment)?;
        let texture = fbo.texture.as_ref().expect("materialized snapshot");
        let mut copy = |surface: Global<JObject<'static>>, w: i32, h: i32| -> Result<FrozenTarget, RenderError> {
            let mut target = unsafe { WindowTarget::attach(env, &self.egl.display, pixel_format,
                self.egl.config, &surface, w, h, SurfaceHandle(0))? };
            let size = Size::from((w, h));
            let damage = [Rectangle::from_size(size)];
            let mut bound = self.egl.renderer.bind(target.egl_surface()).map_err(RenderError::Import)?;
            let mut frame = self.egl.renderer.render(&mut bound, size, Transform::Normal).map_err(RenderError::Render)?;
            let sx = w as f32 / width as f32;
            let sy = h as f32 / height as f32;
            // Snapshots carry content only; the live scene owns the focus fade and occlusion.
            set_blit_uniforms(&mut self.blit_uniforms,
                [rect.loc.x as f32*sx, rect.loc.y as f32*sy, rect.size.w as f32*sx, rect.size.h as f32*sy],
                radius as f32*sx.min(sy), w, h, None, None,
            );
            let drawn = frame.clear(Color32F::TRANSPARENT, &damage).and_then(|()| {
                frame.render_texture_from_to(
                    texture,
                    Rectangle::from_size(texture.size()).to_f64(),
                    Rectangle::from_size(size),
                    &damage,
                    &[],
                    Transform::Flipped180,
                    1f32,
                    Some(&self.rounded_blit),
                    &self.blit_uniforms,
                )
            });
            let fence = frame.finish().map_err(RenderError::Render)?;
            drawn.map_err(RenderError::Render)?;
            drop(bound);
            target.egl_surface().swap_buffers(None).map_err(|e| RenderError::Swap(format!("{e:?}")))?;
            Ok(FrozenTarget { _target: target, _surface: surface, fence })
        };
        let outputs = [copy(full, width, height)?, copy(thumbnail, tw, th)?];
        self.frozen_frames.push(FrozenFrameCopy { outputs, reply,
            deadline: std::time::Instant::now() + std::time::Duration::from_secs(1) });
        Ok(())
    }

    #[cfg(target_os = "android")]
    pub fn allocate_image(
        &mut self, width: u32, height: u32, format: u32,
    ) -> Option<(Dmabuf, GlesTexture)> {
        let layout = linear::plane_layout(width, height, format, 0, width.saturating_mul(4), 0).ok()?;
        self.prepare_offscreen().ok()?;
        self.l1_cache.images.allocate(&self.egl.renderer, layout)
    }

    #[cfg(target_os = "android")]
    pub fn register_image(&mut self, buffer: &WlBuffer, texture: GlesTexture, stride: u32) {
        use smithay::reexports::wayland_server::Resource;
        self.l1_cache.images.insert(buffer.id(), texture, stride);
    }

    pub fn buffer_destroyed(&mut self, buffer: &WlBuffer) {
        use smithay::reexports::wayland_server::Resource;
        self.reap_textures |= self.l1_cache.remove(&buffer.id());
    }

    pub fn surface_destroyed(&mut self) {
        // Smithay drops the surface's last L0/L1/L2 texture during this dispatch.
        self.reap_textures = true;
    }

    fn prepare_offscreen(&mut self) -> Result<(), EglInitError> {
        if std::mem::take(&mut self.reap_textures) {
            self.mask_textures.prune();
            if let Err(error) = self.egl.renderer.cleanup_texture_cache() {
                tracing::warn!(name: "renderer_cleanup_failed", %error);
            }
        }
        // Smithay's cleanup makes the context surfaceless. Leave a valid import anchor.
        self.egl.make_pbuffer_current()
    }

    /// Batch deferred GL deletes, including after the last window stops drawing.
    pub fn reap_retired_textures(&mut self) {
        #[cfg(target_os = "android")]
        {
            self.reap_textures |= self.l1_cache.reap();
            self.l1_cache.images.reap(&self.egl);
        }
        self.closing.retain(|_, retired| {
            retired.retain_mut(|attachment| !poll_attachment(&self.egl, attachment));
            !retired.is_empty()
        });
        if self.reap_textures {
            if let Err(error) = self.prepare_offscreen() {
                tracing::warn!(name: "renderer_cleanup_anchor_failed", %error);
            }
        }
    }

    /// Non-blocking completion on the existing pacing clock.
    pub fn poll_frozen_frames(&mut self) {
        if self.frozen_frames.is_empty() {
            return;
        }
        let now = std::time::Instant::now();
        self.frozen_frames.retain(|copy| {
            let ready = copy.outputs.iter().all(|out| out.fence.is_reached());
            if ready || now >= copy.deadline { let _ = copy.reply.send(ready); false } else { true }
        });
    }

    /// Bootstrap the backend. Emits the `egl_init` event on success (the
    /// Phase 3 device gate).
    pub fn init(readback_enabled: bool) -> Result<Self, RenderError> {
        let mut egl = crate::egl::init()?;
        let mut mask_uniforms = vec![
            UniformName::new("content_rect", UniformType::_4f),
            UniformName::new("corner_radius", UniformType::_1f),
            UniformName::new("target_height", UniformType::_1f),
            UniformName::new("target_width", UniformType::_1f),
            UniformName::new("mask_blend", UniformType::_1f),
            UniformName::new("edge_left", UniformType::_1f),
            UniformName::new("edge_right", UniformType::_1f),
            UniformName::new("edge_top", UniformType::_1f),
            UniformName::new("edge_bottom", UniformType::_1f),
            UniformName::new("edge_fade", UniformType::_1f),
        ];
        for [sampler, enabled, a, b, c] in MASK_UNIFORMS {
            mask_uniforms.push(UniformName::new(sampler, UniformType::_1i));
            mask_uniforms.push(UniformName::new(enabled, UniformType::_1f));
            for row in [a, b, c] {
                mask_uniforms.push(UniformName::new(row, UniformType::_3f));
            }
        }
        let rounded_blit = egl
            .renderer
            .compile_custom_texture_shader(include_str!("rounded_blit.frag"), &mask_uniforms)?;
        let l2_formats = egl
            .dmabuf_texture_formats()
            .iter()
            .map(|f| FormatInfo::new(f.code as u32, u64::from(f.modifier)))
            .collect();
        Ok(EglBackend {
            egl,
            targets: HashMap::new(),
            readback_enabled,
            last_sync: HashMap::new(),
            fbo: HashMap::new(),
            rounded_blit,
            occlusion: HashMap::new(),
            mask_textures: Default::default(),
            frozen_frames: Vec::new(),
            reap_textures: false,
            blit_uniforms: Vec::with_capacity(10 + 5 * MASK_UNIFORMS.len()),
            l1_cache: L1TextureCache::new(),
            l1_geometry_logged: HashSet::new(),
            l2_formats,
            readback_on_next_render: None,
            closing: HashMap::new(),
        })
    }
    /// Presentation-only transition; import descriptors only when their textures change.
    pub fn set_feather_mask(
        &mut self,
        id: &WindowId,
        width: i32,
        height: i32,
        buffer: Option<crate::FeatherBuffer>,
        previous: Option<crate::FeatherBuffer>,
        blend: f32,
    ) {
        if self
            .targets
            .get(id)
            .map(|target| (target.width(), target.height()))
            != Some((width, height))
        {
            return;
        }
        if buffer.is_none() && previous.is_none() {
            self.reap_textures |= self.occlusion.remove(id).is_some();
            return;
        }
        let imported = (|| {
            let texture = buffer
                .map(|b| crate::feather::MaskTexture::import(&mut self.egl, b))
                .transpose()?;
            let previous = previous
                .map(|b| crate::feather::MaskTexture::import(&mut self.egl, b))
                .transpose()?;
            Ok::<_, crate::RenderError>((texture, previous))
        })();
        match imported {
            Ok((texture, previous)) => {
                self.reap_textures |= self.occlusion.insert(
                    id.clone(),
                    FeatherMask {
                        width,
                        height,
                        current: texture
                            .into_iter()
                            .map(|texture| crate::feather::ProjectedMask {
                                texture,
                                matrix: crate::feather::IDENTITY,
                            })
                            .collect(),
                        previous: previous
                            .into_iter()
                            .map(|texture| crate::feather::ProjectedMask {
                                texture,
                                matrix: crate::feather::IDENTITY,
                            })
                            .collect(),
                        blend,
                    },
                ).is_some();
            }
            Err(error) => {
                tracing::error!(name: "feather_mask_import",window_id=id.0,error=%error);
            }
        }
    }
    /// Import once per shared producer generation; matrix-only changes reuse the same EGLImage.
    pub fn set_feather_contours(
        &mut self,
        id: &WindowId,
        width: i32,
        height: i32,
        samples: Vec<crate::FeatherSample>,
        current_count: usize,
        blend: f32,
    ) {
        if self.targets.get(id).map(|t| (t.width(), t.height())) != Some((width, height))
            || current_count > 3
            || current_count > samples.len()
            || samples.len() - current_count > 3
        {
            return;
        }
        if samples.is_empty() {
            self.reap_textures |= self.occlusion.remove(id).is_some();
            return;
        }
        let imported = samples
            .into_iter()
            .map(|sample| self.mask_textures.import(&mut self.egl, sample))
            .collect::<Result<Vec<_>, _>>();
        match imported {
            Ok(mut current) => {
                let previous = current.split_off(current_count);
                self.occlusion.insert(
                    id.clone(),
                    FeatherMask {
                        width,
                        height,
                        current,
                        previous,
                        blend,
                    },
                );
            }
            Err(error) => {
                tracing::error!(name:"feather_contour_import",window_id=id.0,error=%error)
            }
        }
        self.reap_textures |= self.mask_textures.prune();
    }

    pub fn set_feather_blend(&mut self, id: &WindowId, width: i32, height: i32, blend: f32) {
        if let Some(mask) = self.occlusion.get_mut(id) {
            if (mask.width, mask.height) == (width, height) {
                mask.blend = blend;
            }
        }
    }

    pub fn info(&self) -> &crate::EglInfo {
        &self.egl.info
    }

    /// Phase 4 GPU capability report (gpu_capability event + diagnostics
    /// export). `dmabuf_global_advertised` is filled in by the compositor
    pub fn capabilities(&self) -> buffer_bridge::GpuCapabilityReport {
        let kgsl = crate::device::kgsl_probe();
        buffer_bridge::GpuCapabilityReport {
            kgsl_open: kgsl.opened,
            kgsl_chip_id: kgsl.chip_id,
            egl_extensions: self.egl.egl_extensions().to_vec(),
            import_formats: self.import_formats().to_vec(),
            cpu_mappable_formats: self.cpu_mappable_formats(),
            native_fence_sync: self.egl.supports_native_fence_sync(),
            dmabuf_global_advertised: false,
            main_device: crate::device::kgsl_device_number(),
        }
    }

    fn retire_attachment(&mut self, id: &WindowId) {
        if let Some((key, attachment)) = self.last_sync.remove_entry(id) {
            self.closing.entry(key).or_default().push(attachment);
        }
    }

    /// Pixel format paired with the shared context's EGLConfig.
    pub fn pixel_format(&self) -> smithay::backend::egl::display::PixelFormat {
        self.egl.pixel_format
    }
}

impl RenderBackend for EglBackend {
    fn attach(
        &mut self,
        env: &Env,
        window_id: &WindowId,
        surface: &JObject,
        handle: SurfaceHandle,
        width: i32,
        height: i32,
    ) -> Result<(), RenderError> {
        let pf = self.pixel_format();
        // SAFETY: caller holds the Surface global reference on the compositor thread.
        let target = unsafe {
            WindowTarget::attach(
                env,
                &self.egl.display,
                pf,
                self.egl.config,
                surface,
                width,
                height,
                handle,
            )?
        };
        // A replacement may precede SurfaceGone. Retire only the generation
        // that was actually replaced, and leave any older drains intact.
        self.retire_attachment(window_id);
        self.last_sync
            .insert(window_id.clone(), AttachmentUse::default());
        self.targets.insert(window_id.clone(), target);
        if let Some(fbo) = self.fbo.get_mut(window_id) {
            fbo.certified = None;
            if fbo.size != Size::from((width, height)) {
                self.fbo.remove(window_id);
                self.reap_textures = true;
            }
        }
        self.reap_textures |= self.occlusion.remove(window_id).is_some();
        tracing::info!(name: "surface_attached", window_id = window_id.0);
        Ok(())
    }

    fn resize(&mut self, window_id: &WindowId, width: i32, height: i32) -> Result<(), RenderError> {
        let target = self
            .targets
            .get_mut(window_id)
            .ok_or_else(|| RenderError::NoSurface(window_id.0.clone()))?;
        target.resize(width, height)?;
        // Recreate lazily at the new dimensions on the next render.
        self.reap_textures |= self.fbo.remove(window_id).is_some();
        tracing::info!(name: "render_target_resized", window_id = window_id.0, width, height);
        Ok(())
    }

    fn detach(&mut self, window_id: &WindowId, handle: SurfaceHandle) {
        let remove = self
            .targets
            .get(window_id)
            .map(|t| t.handle() == handle)
            .unwrap_or(false);
        if remove {
            self.targets.remove(window_id);
            // Surface death alone does not complete the last frame or
            // release this generation's outstanding transfer leases.
            self.begin_window_close(window_id);
            tracing::info!(name: "surface_detached", window_id = window_id.0);
        }
        // stale detach callbacks (surface recreated in between) are ignored
    }

    fn begin_window_close(&mut self, window_id: &WindowId) {
        self.fbo.remove(window_id);
        self.occlusion.remove(window_id);
        self.l1_geometry_logged.remove(window_id);
        self.reap_textures = true;
        self.retire_attachment(window_id);
    }

    fn poll_window_drain(&mut self, window_id: &WindowId) -> DrainState {
        if let Some(retired) = self.closing.get_mut(window_id) {
            retired.retain_mut(|attachment| !poll_attachment(&self.egl, attachment));
            if !retired.is_empty() {
                return DrainState::Pending;
            }
            self.closing.remove(window_id);
        }
        // Smithay Buffer leases own their own release events. Do not send
        // another wl_buffer.release for them through the raw-buffer API.
        DrainState::Drained { buffers: Vec::new() }
    }

    fn render_tree(&mut self, request: &TreeRenderRequest<'_>) -> Result<FrameStats, RenderError> {
        let t0 = std::time::Instant::now();
        if self.targets.get(request.window_id).is_none() {
            return Err(RenderError::NoSurface(request.window_id.0.clone()));
        }
        let output_size = Size::from((request.width, request.height));
        let layout = (request.content_rect, request.content_corner_radius);
        let cached = self.fbo.get(request.window_id);
        let cached_size = cached.map(|fbo| fbo.size);
        let certified = cached.and_then(|fbo| fbo.certified.as_ref());
        let replay = certified.filter(|_| !request.repaint_content);
        let cached_path = replay.map(|content| content.path);
        let mut visible_rect = replay.map_or(request.content_rect, |content| content.visible_rect);
        if !request.repaint_content
            && (cached_size != Some(output_size)
                || certified.map(|content| content.layout) != Some(layout))
        {
            return Err(RenderError::FrameDeferred(
                "no matching certified content FBO",
            ));
        }
        // Renderer::wait may fall back to an unbounded CPU wait. Insert only
        // a GPU dependency, retaining the fence until a newer submission in
        // the same context actually covers it.
        if let Some(sync) = self
            .last_sync
            .get(request.window_id)
            .and_then(|use_| use_.last_sync.as_ref())
        {
            if sync.contains_fence() {
                self.egl.ensure_current()?;
                let ordered = sync
                    .get::<EGLFence>()
                    .is_some_and(|f| f.wait(&self.egl.display).is_ok());
                if !ordered && !sync.is_reached() {
                    return Err(RenderError::FrameDeferred("previous_frame_pending"));
                }
            }
        }
        let previous_sync_us = t0.elapsed().as_micros() as u64;

        // Surface reattachment can change dimensions without going through
        // resize(). Match the cached attachment to the actual render request,
        // including the transition from a loading Surface to natural size.
        if cached_size != Some(output_size) {
            // Release obsolete name(s) before requesting new storage, not on a later draw.
            self.reap_textures |= self.fbo.remove(request.window_id).is_some();
            self.prepare_offscreen()
                .map_err(|e| RenderError::MakeCurrent(format!("{e}")))?;
            self.fbo.insert(request.window_id.clone(), ContentFbo {
                size: output_size, texture: None, certified: None,
            });
        }

        let damage_phys = [Rectangle::from_size(output_size)];
        let mut stats = TreeUploadStats::default();
        let mut draw_ms: u64 = 0;
        let attachment = self
            .last_sync
            .get_mut(request.window_id)
            .ok_or_else(|| RenderError::NoSurface(request.window_id.0.clone()))?;

        let fbo = self
            .fbo
            .get_mut(request.window_id)
            .ok_or_else(|| RenderError::NoSurface(request.window_id.0.clone()))?;
        let mut direct = None;
        if request.repaint_content {
            #[cfg(target_os = "android")]
            {
                self.reap_textures |= self.l1_cache.reap();
            }
            let should_log_geometry = !self.l1_geometry_logged.contains(request.window_id);
            self.egl.ensure_current()?;
            let egl_display = self.egl.display.get_display_handle().handle;
            let native_fence_sync = self.egl.supports_native_fence_sync();
            let mut wrapper = L1ImportRenderer::new(
                &mut self.egl.renderer,
                &mut self.l1_cache,
                &self.l2_formats,
                egl_display,
                native_fence_sync,
                &mut stats,
                &request.window_id.0,
                #[cfg(target_os = "android")]
                &attachment.copies,
            );
            let mut elements = Vec::new();
            for tree in &request.trees {
                let child = tree::assemble_elements(
                    &mut elements,
                    &mut wrapper,
                    tree.surface,
                    tree.content_origin,
                    request.scale,
                );
                // Toplevels are stacked front to back; only the root (last)
                // defines the mask. Keep the configured rect for layout checks.
                if request.content_corner_radius > 0 {
                    visible_rect = child
                        .and_then(|rect| rect.intersection(request.content_rect))
                        .unwrap_or(request.content_rect);
                }
                // An incomplete tree cannot be swapped. Don't wait for more
                // windows in this target; retry the latest trees together.
                if let Some(reason) = wrapper.deferred() {
                    tracing::debug!(name: "frame_deferred", window_id = request.window_id.0, reason);
                    return Err(RenderError::FrameDeferred(reason));
                }
            }
            #[cfg(target_os = "android")]
            {
                wrapper.check_reads(&elements);
                if let Some(reason) = wrapper.deferred() {
                    return Err(RenderError::FrameDeferred(reason));
                }
            }
            let surface_geometry = if should_log_geometry {
                elements
                    .iter()
                    .enumerate()
                    .map(|(index, element)| {
                        let view = element.view();
                        let buffer = element.buffer_size();
                        (
                            index,
                            buffer.w,
                            buffer.h,
                            view.src.loc.x,
                            view.src.loc.y,
                            view.src.size.w,
                            view.src.size.h,
                            view.dst.w,
                            view.dst.h,
                        )
                    })
                    .collect::<Vec<_>>()
            } else {
                Vec::new()
            };
            let t_draw = std::time::Instant::now();
            direct = wrapper.single_layer(&elements, request.scale, damage_phys[0]);
            if direct.is_none() {
                let allocate = fbo.texture.is_none();
                let storage = ContentFbo::storage(&mut fbo.texture, output_size, wrapper.inner)?;
                if allocate {
                    tracing::info!(name: "render_fbo_allocated", window_id = request.window_id.0,
                        width = request.width, height = request.height,
                        previous_width = cached_size.map_or(0, |size| size.w),
                        previous_height = cached_size.map_or(0, |size| size.h));
                }
                let mut target = wrapper.bind(storage)?;
                let mut frame = wrapper
                    .render(&mut target, output_size, Transform::Normal)
                    .map_err(RenderError::Render)?;
                // Revoke before the first write. A deferred import above keeps the old content.
                fbo.certified = None;
                let drawn = frame
                    .clear(Color32F::TRANSPARENT, &damage_phys)
                    .and_then(|()| {
                        smithay::backend::renderer::utils::draw_render_elements(
                            &mut frame,
                            request.scale,
                            &elements,
                            &damage_phys,
                        )
                        .map(|_| ())
                    });
                // Never let Smithay's frame drop wait for a partial draw on this thread.
                let finished = frame.finish();
                #[cfg(target_os = "android")]
                wrapper.set_reads(&elements, finished.as_ref().ok());
                attachment.finish(finished).map_err(RenderError::Render)?;
                drawn.map_err(RenderError::Render)?;
            }
            draw_ms += t_draw.elapsed().as_millis() as u64;
            if should_log_geometry && self.l1_geometry_logged.insert(request.window_id.clone()) {
                for (index, buffer_w, buffer_h, src_x, src_y, src_w, src_h, dst_w, dst_h) in
                    surface_geometry
                {
                    tracing::info!(
                        name: "surface_element_geometry",
                        window_id = request.window_id.0,
                        index,
                        buffer_w,
                        buffer_h,
                        src_x,
                        src_y,
                        src_w,
                        src_h,
                        dst_w,
                        dst_h,
                    );
                }
            }
        } else {
            fbo.materialize(&mut self.egl.renderer, &mut self.l1_cache, attachment)?;
        }

        // Both sources use Smithay's upright texture coordinates. Flip exactly
        // once on the way to the Android window, including scaled copies.
        let (texture, source, destination) = if let Some(layer) = &direct {
            // Smithay uses top-left coordinates. Mirror the target placement
            // together with its samples, not the already cropped viewport.
            let mut dest = layer.destination;
            dest.loc.y = output_size.h - dest.loc.y - dest.size.h;
            (&layer.texture, layer.source, dest)
        } else {
            let texture = fbo.texture.as_ref().expect("composed window content");
            (texture, Rectangle::from_size(texture.size()).to_f64(), damage_phys[0])
        };
        let direct_content = direct.is_some();
        let occlusion = self
            .occlusion
            .get(request.window_id)
            .filter(|m| m.width == request.width && m.height == request.height);

        // The final clear, corner coverage and occlusion always apply to the whole target.
        let target = self
            .targets
            .get_mut(request.window_id)
            .ok_or_else(|| RenderError::NoSurface(request.window_id.0.clone()))?;
        {
            let surface = target.egl_surface();
            let mut gles_target = self
                .egl
                .renderer
                .bind(surface)
                .map_err(RenderError::Import)?;
            let t_draw = std::time::Instant::now();
            let mut frame = self
                .egl
                .renderer
                .render(&mut gles_target, output_size, Transform::Normal)
                .map_err(RenderError::Render)?;
            let blit = (|| -> Result<(), RenderError> {
                // The FBO contains transparent corners and may contain other
                // transparent content. Alpha blending must start from a cleared
                // swapchain buffer, never its preserved/undefined previous pixels.
                frame
                    .clear(Color32F::TRANSPARENT, &damage_phys)
                    .map_err(RenderError::Render)?;
                let program = if request.content_corner_radius > 0
                    || occlusion.is_some()
                    || request.edge.is_some()
                {
                    let rect = visible_rect;
                    set_blit_uniforms(
                        &mut self.blit_uniforms,
                        [
                            rect.loc.x as f32,
                            rect.loc.y as f32,
                            rect.size.w.max(0) as f32,
                            rect.size.h.max(0) as f32,
                        ],
                        request.content_corner_radius as f32,
                        request.width,
                        request.height,
                        request.edge,
                        occlusion,
                    );
                    Some(&self.rounded_blit)
                } else {
                    None
                };
                let previous = frame
                    .with_context(|gl| unsafe {
                        use smithay::backend::renderer::gles::ffi as g;
                        let mut active = 0;
                        let mut bindings = [None; 6];
                        gl.GetIntegerv(g::ACTIVE_TEXTURE, &mut active);
                        if let Some(mask) = occlusion {
                            for (index, binding) in bindings.iter_mut().enumerate() {
                                if let Some(sample) = mask.sample(index) {
                                    let mut old = 0;
                                    gl.ActiveTexture(g::TEXTURE0 + index as u32 + 1);
                                    gl.GetIntegerv(g::TEXTURE_BINDING_2D, &mut old);
                                    gl.BindTexture(g::TEXTURE_2D, sample.texture.id());
                                    *binding = Some(old as u32);
                                }
                            }
                        }
                        // Smithay selects unit zero for the body. No disabled unit was touched.
                        (active, bindings)
                    })
                    .map_err(RenderError::Import)?;
                let drawn = frame.render_texture_from_to(
                    texture,
                    source,
                    destination,
                    &[Rectangle::from_size(destination.size)],
                    &[],
                    Transform::Flipped180,
                    1.0,
                    program,
                    if program.is_some() {
                        &self.blit_uniforms
                    } else {
                        &[]
                    },
                );
                if occlusion.is_some()
                    || previous.0 as u32 != smithay::backend::renderer::gles::ffi::TEXTURE0
                {
                    frame
                        .with_context(|gl| unsafe {
                            use smithay::backend::renderer::gles::ffi as g;
                            for (index, &binding) in previous.1.iter().enumerate() {
                                if let Some(old) = binding {
                                    gl.ActiveTexture(g::TEXTURE0 + index as u32 + 1);
                                    gl.BindTexture(g::TEXTURE_2D, old);
                                }
                            }
                            // Smithay selects unit zero for the body. Restore nonzero entry state too.
                            gl.ActiveTexture(previous.0 as u32);
                        })
                        .map_err(RenderError::Import)?;
                }
                drawn.map_err(RenderError::Render)
            })();
            let finished = frame.finish();
            if let Some(layer) = &direct {
                layer.read_by(&mut self.l1_cache, finished.as_ref().ok());
            }
            attachment.finish(finished).map_err(RenderError::Render)?;
            blit?;
            // GlesFrame::finish has already drained Smithay's deferred GL deletion queue.
            if std::mem::take(&mut self.reap_textures) {
                self.mask_textures.prune();
            }
            draw_ms += t_draw.elapsed().as_millis() as u64;

            // One-shot READBACK: the only point where the framebuffer is
            // guaranteed fresh (draw finished, swap not yet queued).
            if self.readback_on_next_render.as_ref() == Some(request.window_id) {
                self.readback_on_next_render = None;
                if self.readback_enabled {
                    // SAFETY: context still current on the window surface
                    if let Some(hash) =
                        unsafe { readback::readback_hash(request.width, request.height) }
                    {
                        let p00 = unsafe { readback::readback_pixel(0, 0) };
                        let pct = unsafe { readback::readback_pixel(959, 539) };
                        // physical (200,200) = sub1/sub2 overlap in the
                        // subsurface probe (GL y flips: 1080-1-200 = 879)
                        let pov = unsafe { readback::readback_pixel(200, 879) };
                        tracing::info!(
                            name: "frame_readback_hash",
                            window_id = request.window_id.0,
                            hash = hash,
                            pixel_00 = format!("{p00:?}"),
                            pixel_center = format!("{pct:?}"),
                            pixel_overlap = format!("{pov:?}"),
                        );
                    }
                }
            }
        }

        // swap interval 0: present without vsync stall; frame pacing comes
        // from the client's frame callbacks, not the host.
        // SAFETY: context current on this thread
        unsafe {
            let _ = smithay::backend::egl::ffi::egl::SwapInterval(
                self.egl.display.get_display_handle().handle,
                0,
            );
        }
        let t_swap = std::time::Instant::now();
        target
            .egl_surface()
            .swap_buffers(None)
            .map_err(|e| RenderError::Swap(format!("{e:?}")))?;
        let swap_us = t_swap.elapsed().as_micros() as u64;
        let swap_ms = swap_us / 1000;

        let path = stats
            .path
            .or(cached_path)
            .or_else(|| {
                request
                    .trees
                    .first()
                    .and_then(|tree| tree::toplevel_buffer_path(tree.surface))
            })
            .unwrap_or(BufferPath::L0);
        if request.repaint_content {
            fbo.certified = Some(PublishedContent {
                layout,
                visible_rect,
                path,
                direct,
            });
        }
        let uploaded_bytes = if !request.repaint_content {
            0
        } else if path == BufferPath::L0 {
            // L0: smithay's shm import applies damage-limited partial
            // updates internally; report the full-frame upper bound.
            (request.width.max(0) as u64) * (request.height.max(0) as u64) * 4
        } else {
            stats.uploaded_bytes
        };
        let render_us = t0.elapsed().as_micros() as u64;
        let render_ms = render_us / 1000;
        tracing::debug!(
            name: "frame_presented",
            window_id = request.window_id.0,
            duration_ms = render_ms,
            duration_us = render_us,
            previous_sync_us,
            effect_only = !request.repaint_content,
            direct_content,
            upload_ms = stats.upload_ms,
            draw_ms = draw_ms,
            uploaded_bytes,
            gpu_copy_bytes = stats.gpu_copy_bytes,
            swap_ms = swap_ms,
            swap_us,
            l1_fence_wait_us = stats.l1_timings.fence_wait_us,
            l1_cpu_sync_us = stats.l1_timings.cpu_sync_us,
            l1_mmap_us = stats.l1_timings.mmap_us,
            l1_prepare_us = stats.l1_timings.prepare_us,
            l1_texture_us = stats.l1_timings.texture_us,
            l1_munmap_us = stats.l1_timings.munmap_us,
            l1_allocations = stats.l1_timings.allocations,
            l1_refreshes = stats.l1_timings.refreshes,
            path = ?path,
            acquire_mode = stats.acquire_mode,
        );
        if path == BufferPath::L0 {
            tracing::debug!(
                name: "frame_upload",
                window_id = request.window_id.0,
                bytes = uploaded_bytes,
            );
        }
        Ok(FrameStats {
            uploaded_bytes,
            render_ms,
            upload_ms: stats.upload_ms,
            draw_ms,
            swap_ms,
            path,
            acquire_mode: stats.acquire_mode,
        })
    }

    fn import_formats(&self) -> &[FormatInfo] {
        &self.l2_formats
    }

    fn cpu_mappable_formats(&self) -> Vec<FormatInfo> {
        buffer_bridge::linear_l1_formats().to_vec()
    }

    fn test_map_dmabuf(&mut self, buffer: &Dmabuf) -> Result<(), RenderError> {
        // structural + mmap feasibility only (no GL context needed)
        linear::validate(buffer).map(|_| ())
    }
    fn test_import_dmabuf(&mut self, buffer: &Dmabuf) -> Result<(), RenderError> {
        // glEGLImageTargetTexture2DOES needs a current context: anchor it on
        // the pbuffer, never on a window surface.
        self.egl.make_pbuffer_current()?;
        // Import (validates the EGLImage creation + format support) and drop;
        // smithay caches the texture per buffer.weak(), so the render path
        // reuses it on first use instead of importing twice.
        let texture = self.egl.renderer.import_dmabuf(buffer, None)?;
        drop(texture);
        Ok(())
    }

    fn request_readback(&mut self, window_id: &WindowId) {
        self.readback_on_next_render = Some(window_id.clone());
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[cfg(target_os = "android")]
    #[test]
    fn first_snapshot_preserves_cropped_source_and_destination_origin() {
        use smithay::backend::renderer::{ExportMem, ImportMem};
        use smithay::reexports::wayland_server::backend::ObjectId;

        let mut egl = crate::egl::init().unwrap();
        let renderer = &mut egl.renderer;
        let red = [230, 10, 8, 255];
        let green = [10, 216, 22, 255];
        let blue = [20, 32, 223, 255];
        let pixels = [blue, red, red, blue, blue, green, green, blue];
        let texture = renderer
            .import_memory(pixels.as_flattened(), Fourcc::Abgr8888, (4, 2).into(), false)
            .unwrap();
        let size = (4, 3).into();
        let mut fbo = ContentFbo {
            size,
            texture: None,
            certified: Some(PublishedContent {
                layout: (Rectangle::from_size(size), 0),
                visible_rect: Rectangle::from_size(size),
                path: BufferPath::L2,
                direct: Some(tree::DirectLayer {
                    texture,
                    source: Rectangle::new((1., 0.).into(), (2., 2.).into()),
                    destination: Rectangle::new((1, 1).into(), (2, 2).into()),
                    key: ObjectId::null(),
                    lease: None,
                }),
            }),
        };
        fbo.materialize(renderer, &mut L1TextureCache::default(), &mut AttachmentUse::default())
            .unwrap();
        let texture = fbo.texture.as_ref().unwrap();
        let mapped = renderer
            .copy_texture(texture, Rectangle::from_size(texture.size()), Fourcc::Abgr8888)
            .unwrap();
        let clear = [0; 4];
        let expected = [clear, clear, clear, clear, clear, red, red, clear, clear, green, green, clear];
        assert_eq!(renderer.map_texture(&mapped).unwrap(), expected.as_flattened());
    }

    #[cfg(target_os = "android")]
    #[test]
    fn scaled_snapshot_after_slot_eviction_preserves_alpha_and_orientation() {
        use smithay::backend::renderer::{ExportMem, ImportMem};
        use smithay::reexports::wayland_server::backend::ObjectId;

        let mut egl = crate::egl::init().unwrap();
        let renderer = &mut egl.renderer;
        let pixels = [0, 0, 0, 0, 25, 43, 92, 128, 5, 71, 201, 255, 95, 0, 24, 192];
        // Poison the two storage-only rows. Linear magnification must not
        // mix them into the bottom edge of the visible two-row image.
        let mut storage = [255; 2 * 4 * 4];
        storage[..pixels.len()].copy_from_slice(&pixels);
        let texture = renderer
            .import_memory(&storage, Fourcc::Abgr8888, (2, 4).into(), false)
            .unwrap()
            .with_visible_rows(2);
        // The old content must not leak through transparent areas. The
        // client's slot has already gone away before the first cold reader.
        let size = (6, 6).into();
        let mut fbo = ContentFbo {
            size,
            texture: Some(
                renderer
                    .import_memory(&[255; 6 * 6 * 4], Fourcc::Abgr8888, (6, 6).into(), false)
                    .unwrap(),
            ),
            certified: Some(PublishedContent {
                layout: (Rectangle::from_size(size), 0),
                visible_rect: Rectangle::from_size(size),
                path: BufferPath::L1,
                direct: Some(tree::DirectLayer {
                    texture,
                    source: Rectangle::from_size((2, 2).into()).to_f64(),
                    destination: Rectangle::from_size(size),
                    key: ObjectId::null(),
                    lease: None,
                }),
            }),
        };
        let mut cache = L1TextureCache::default();
        let mut attachment = AttachmentUse::default();
        fbo.materialize(renderer, &mut cache, &mut attachment)
            .unwrap();
        let texture = fbo.texture.as_ref().unwrap();
        let region = Rectangle::from_size(texture.size());
        let mapped = renderer
            .copy_texture(texture, region, Fourcc::Abgr8888)
            .unwrap();
        let data = renderer.map_texture(&mapped).unwrap();
        for (index, (x, y)) in [(1, 1), (4, 1), (1, 4), (4, 4)].into_iter().enumerate() {
            let offset = (y * 6 + x) * 4;
            assert_eq!(&data[offset..offset + 4], &pixels[4 * index..4 * index + 4]);
        }
        assert_eq!(&data[(5 * 6 + 1) * 4..(5 * 6 + 2) * 4], &pixels[8..12]);
        assert_eq!(&data[(5 * 6 + 4) * 4..(5 * 6 + 5) * 4], &pixels[12..16]);
        assert!(attachment.drained(SyncPoint::is_reached));
    }

    #[test]
    fn unmasked_blit_resets_all_enables_and_assigns_distinct_sampler_units() {
        let mut uniforms = vec![Uniform::new("enabled5", 1f32)];
        set_blit_uniforms(&mut uniforms, [0.0, 0.0, 64.0, 64.0], 8.0, 64, 64, None, None);
        assert!(!uniforms.contains(&Uniform::new("enabled5", 1f32)));
        for (index, [sampler, enabled, a, b, c]) in MASK_UNIFORMS.into_iter().enumerate() {
            assert!(uniforms.contains(&Uniform::new(sampler, (index + 1) as i32)));
            assert!(uniforms.contains(&Uniform::new(enabled, 0f32)));
            assert!(!uniforms.iter().any(|u| [a, b, c].contains(&u.name.as_ref())));
        }
    }
}
