//! `EglBackend`: the host EGL render backend. Phase 5 renders the smithay
//! surface tree (toplevel + subsurfaces + popups) into a per-window FBO via
//! the L1 wrapper ([`crate::tree::L1ImportRenderer`]) and blits the FBO to
//! the window surface (the proven Phase 4 `Flipped180` whole-window path).

use std::collections::{HashMap, HashSet};

use crate::egl::EglInitError;
use crate::linear;
use crate::readback;
use crate::tree::{
    self, full_damage, L1ImportRenderer, L1TextureCache, TreeRenderRequest, TreeUploadStats,
};
use crate::window::{SurfaceHandle, TargetError, WindowTarget};
use buffer_bridge::{BufferPath, FormatInfo};
use runtime_ipc::WindowId;
use smithay::backend::allocator::dmabuf::Dmabuf;
use smithay::backend::allocator::Fourcc;
use smithay::backend::renderer::gles::{
    GlesError, GlesTexProgram, GlesTexture, Uniform, UniformName, UniformType,
};
use smithay::backend::renderer::{
    Bind as _, Color32F, Frame as _, ImportDma, ImportMem, Renderer as _, Texture as _,
};
use smithay::reexports::wayland_server::protocol::wl_buffer::WlBuffer;
use smithay::utils::{Physical, Point, Rectangle, Size, Transform};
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
    /// L0 (shm) / L1 (CPU-mmap upload) / L2 (dmabuf EGLImage import).
    pub path: BufferPath,
    /// Acquire-fence mode for dmabuf frames ("egl_wait_sync"|"kernel_implicit"
    /// |"unavailable"|"cpu_mmap"); None for shm frames.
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

/// Resources retained for one closing window until the host GPU fence of
/// its last frame is reached.
#[derive(Debug, Default)]
struct ClosingResources {
    sync: Option<smithay::backend::renderer::sync::SyncPoint>,
    buffers: Vec<WlBuffer>,
}

/// Seam between the compositor and the concrete render path. [`EglBackend`]
/// carries both the L0 shm path and the L2 dmabuf import path.
pub trait RenderBackend {
    /// Attach a new Android Surface for `window`. Replaces an existing target
    /// (the old EGLSurface + ANativeWindow are dropped).
    fn attach(
        &mut self,
        env: &mut jni::JNIEnv,
        window_id: &WindowId,
        surface: &jni::objects::JObject,
        handle: SurfaceHandle,
        width: i32,
        height: i32,
    ) -> Result<(), RenderError>;
    fn resize(&mut self, window_id: &WindowId, width: i32, height: i32) -> Result<(), RenderError>;
    /// Render one window's surface tree (toplevel + subsurfaces + popups).
    fn render_tree(&mut self, request: &TreeRenderRequest<'_>) -> Result<FrameStats, RenderError>;
    /// Detach the surface identified by `handle` (stale handles are ignored).
    fn detach(&mut self, window_id: &WindowId, handle: SurfaceHandle);

    /// Begin closing `window`: moves the last-frame fence and the deferred
    /// dmabuf into the closing table. Idempotent (repeated calls merge;
    /// buffers are never duplicated). New renders must not be started for a
    /// window whose close has begun.
    fn begin_window_close(&mut self, window_id: &WindowId);

    /// Non-blocking fence poll for a closing window (call from the pacing
    /// tick, never a blocking wait). No entry = `Drained` with no buffers.
    fn poll_window_drain(&mut self, window_id: &WindowId) -> DrainState;

    /// Drop the closing-table entry without waiting (drain timeout path):
    /// the buffers return to the guest when its connection dies.
    fn forget_window(&mut self, window_id: &WindowId);

    /// dmabuf formats/modifiers the host EGL can import as textures. Empty =
    /// no dmabuf import capability: the compositor must not advertise the
    /// dmabuf global.
    fn import_formats(&self) -> Vec<FormatInfo>;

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

    /// Debug-only pixel hash of the window's current framebuffer (FNV-1a over
    /// the full RGBA readback). `None` when disabled or no surface attached.
    fn readback_hash(&mut self, window_id: &WindowId) -> Option<u64>;

    /// Request a one-shot pre-swap readback on the NEXT render of `window_id`
    /// (the only point where the framebuffer is guaranteed fresh: the draw
    /// just happened and the swap has not queued the buffer yet). Emits the
    /// `frame_readback_hash` INFO event from inside `render()`.
    fn request_readback(&mut self, window_id: &WindowId);
}

/// Host EGL render backend: shared EGL/GLES state + per-window targets.
#[derive(Clone)]
struct FeatherMask {
    width: i32,
    height: i32,
    current: Vec<crate::feather::ProjectedMask>,
    previous: Vec<crate::feather::ProjectedMask>,
    blend: f32,
}

struct FrozenFrameCopy {
    _targets: Vec<WindowTarget>,
    _surfaces: Vec<jni::objects::GlobalRef>,
    fences: Vec<smithay::backend::renderer::sync::SyncPoint>,
    reply: std::sync::mpsc::SyncSender<bool>,
    deadline: std::time::Instant,
}

pub struct EglBackend {
    egl: crate::egl::AndroidEgl,
    targets: HashMap<WindowId, WindowTarget>,
    readback_enabled: bool,
    /// fence of the previous frame per window: waited before that window's
    /// next render (one frame of CPU/GPU overlap per window, no cross-window
    /// serialization)
    last_sync: HashMap<WindowId, smithay::backend::renderer::sync::SyncPoint>,
    /// per-window render target FBO (the tree pass draws here; the blit pass
    /// copies it to the window surface with the proven Flipped180 transform)
    fbo: HashMap<WindowId, GlesTexture>,
    /// Shared antialiased content mask, applied once during the final GPU blit.
    rounded_blit: GlesTexProgram,
    occlusion: HashMap<WindowId, FeatherMask>,
    mask_textures: crate::feather::MaskTextureCache,
    composed: HashMap<WindowId, (i32, i32, Rectangle<i32, Physical>, i32)>,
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
    /// closing-window resources (last-frame fence), held until
    /// `poll_window_drain` reports the fence reached
    closing: HashMap<WindowId, ClosingResources>,
    frozen_frames: Vec<FrozenFrameCopy>,
}

fn gl_attrs() -> smithay::backend::egl::context::GlAttributes {
    smithay::backend::egl::context::GlAttributes {
        version: (3, 0),
        profile: None,
        debug: false,
        vsync: false,
    }
}

fn gl_reqs() -> smithay::backend::egl::context::PixelFormatRequirements {
    smithay::backend::egl::context::PixelFormatRequirements {
        hardware_accelerated: Some(true),
        color_bits: Some(24),
        float_color_buffer: false,
        alpha_bits: Some(8),
        depth_bits: Some(0),
        stencil_bits: Some(0),
        multisampling: Some(0),
    }
}

impl EglBackend {
    /// Copy the certified FBO on its owning GL queue; no tree import or Guest configure.
    pub fn freeze_frame(&mut self, env: &mut jni::JNIEnv, id: &WindowId, width: i32, height: i32,
        full: jni::objects::GlobalRef, thumbnail: jni::objects::GlobalRef, tw: i32, th: i32,
        reply: std::sync::mpsc::SyncSender<bool>) -> Result<(), RenderError> {
        let &(sw, sh, rect, radius) = self.composed.get(id)
            .ok_or(RenderError::FrameDeferred("no certified snapshot content"))?;
        if (sw, sh) != (width, height) { return Err(RenderError::FrameDeferred("snapshot size changed")); }
        let texture = self.fbo.get(id).cloned().ok_or_else(|| RenderError::NoSurface(id.0.clone()))?;
        let mut targets = Vec::with_capacity(2);
        let mut fences = Vec::with_capacity(2);
        for (surface, w, h) in [(&full, width, height), (&thumbnail, tw, th)] {
            let mut target = unsafe { WindowTarget::attach(env, &self.egl.display, self.pixel_format(),
                self.egl.config, surface.as_obj(), w, h, SurfaceHandle(0))? };
            let size = Size::from((w, h));
            let damage = [Rectangle::from_size(size)];
            let mut bound = self.egl.renderer.bind(target.egl_surface()).map_err(RenderError::Import)?;
            let mut frame = self.egl.renderer.render(&mut bound, size, Transform::Normal).map_err(RenderError::Render)?;
            frame.clear(Color32F::TRANSPARENT, &damage).map_err(RenderError::Render)?;
            let sx = w as f32 / width as f32;
            let sy = h as f32 / height as f32;
            let mut uniforms = vec![
                Uniform::new("content_rect", [rect.loc.x as f32*sx, rect.loc.y as f32*sy,
                    rect.size.w as f32*sx, rect.size.h as f32*sy]),
                Uniform::new("corner_radius", radius as f32*sx.min(sy)),
                Uniform::new("target_width", w as f32), Uniform::new("target_height", h as f32),
                Uniform::new("mask_blend", 1f32),
                // Snapshots carry content only; the live scene owns the focus fade.
                Uniform::new("edge_left", 0f32), Uniform::new("edge_right", 0f32),
                Uniform::new("edge_top", 0f32), Uniform::new("edge_bottom", 0f32),
                Uniform::new("edge_fade", 0f32),
            ];
            // Live spatial occlusion does not belong to the task's content image.
            for index in 0..6 {
                uniforms.push(Uniform::new(format!("enabled{index}"), 0f32));
                uniforms.push(Uniform::new(format!("mask{index}"), (index+1) as i32));
                for row in ["a", "b", "c"] { uniforms.push(Uniform::new(format!("{row}{index}"), [0f32; 3])); }
            }
            frame.override_default_tex_program(self.rounded_blit.clone(), uniforms);
            frame.render_texture_from_to(&texture, Rectangle::from_size(texture.size()).to_f64(),
                Rectangle::from_size(size), &damage, &[], Transform::Flipped180, 1f32, None, &[]).map_err(RenderError::Render)?;
            fences.push(frame.finish().map_err(|e| RenderError::Render(e.into()))?);
            drop(bound);
            target.egl_surface().swap_buffers(None).map_err(|e| RenderError::Swap(format!("{e:?}")))?;
            targets.push(target);
        }
        self.frozen_frames.push(FrozenFrameCopy { _targets: targets, _surfaces: vec![full, thumbnail], fences,
            reply, deadline: std::time::Instant::now()+std::time::Duration::from_secs(1) });
        Ok(())
    }

    /// Non-blocking completion on the existing pacing clock.
    pub fn poll_frozen_frames(&mut self) {
        let now = std::time::Instant::now();
        self.frozen_frames.retain(|copy| {
            let ready = copy.fences.iter().all(|fence| fence.is_reached());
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
        for index in 0..6 {
            mask_uniforms.push(UniformName::new(format!("mask{index}"), UniformType::_1i));
            mask_uniforms.push(UniformName::new(
                format!("enabled{index}"),
                UniformType::_1f,
            ));
            for row in ["a", "b", "c"] {
                mask_uniforms.push(UniformName::new(format!("{row}{index}"), UniformType::_3f));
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
            composed: HashMap::new(),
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
            self.occlusion.remove(id);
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
                self.occlusion.insert(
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
                );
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
            self.occlusion.remove(id);
            self.mask_textures.prune();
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
        self.mask_textures.prune();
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
            import_formats: self.import_formats(),
            cpu_mappable_formats: self.cpu_mappable_formats(),
            native_fence_sync: self.egl.supports_native_fence_sync(),
            dmabuf_global_advertised: false,
            main_device: crate::device::kgsl_device_number(),
        }
    }

    /// Pixel format of the shared config (drivers report it via the visual
    /// id; choose_config returns the canonical smithay pixel format).
    pub fn pixel_format(&self) -> smithay::backend::egl::display::PixelFormat {
        self.egl
            .display
            .choose_config(gl_attrs(), gl_reqs())
            .map(|(pf, _)| pf)
            .unwrap_or(smithay::backend::egl::display::PixelFormat {
                hardware_accelerated: true,
                color_bits: 24,
                alpha_bits: 8,
                depth_bits: 0,
                stencil_bits: 0,
                stereoscopy: false,
                multisampling: None,
                srgb: false,
            })
    }
}

impl RenderBackend for EglBackend {
    fn attach(
        &mut self,
        env: &mut jni::JNIEnv,
        window_id: &WindowId,
        surface: &jni::objects::JObject,
        handle: SurfaceHandle,
        width: i32,
        height: i32,
    ) -> Result<(), RenderError> {
        let pf = self.pixel_format();
        // SAFETY: caller guarantees a live Surface GlobalRef + compositor thread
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
        // replacing an existing target drops the old EGLSurface + ANativeWindow
        self.targets.insert(window_id.clone(), target);
        self.composed.remove(window_id);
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
        self.fbo.remove(window_id);
        self.composed.remove(window_id);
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
            self.occlusion.remove(window_id);
            self.composed.remove(window_id);
            // the last frame's fence + deferred dmabuf move to the closing
            // table: released only when the host GPU fence is reached
            // (poll_window_drain), never on surface death alone
            self.begin_window_close(window_id);
            tracing::info!(name: "surface_detached", window_id = window_id.0);
        }
        // stale detach callbacks (surface recreated in between) are ignored
    }

    fn begin_window_close(&mut self, window_id: &WindowId) {
        let entry = self.closing.entry(window_id.clone()).or_default();
        if let Some(sync) = self.last_sync.remove(window_id) {
            entry.sync = Some(sync);
        }
    }

    fn poll_window_drain(&mut self, window_id: &WindowId) -> DrainState {
        let Some(mut res) = self.closing.remove(window_id) else {
            return DrainState::Drained {
                buffers: Vec::new(),
            };
        };
        let reached = res
            .sync
            .as_ref()
            .map(smithay::backend::renderer::sync::SyncPoint::is_reached)
            .unwrap_or(true);
        if reached {
            DrainState::Drained {
                buffers: std::mem::take(&mut res.buffers),
            }
        } else {
            self.closing.insert(window_id.clone(), res);
            DrainState::Pending
        }
    }

    fn forget_window(&mut self, window_id: &WindowId) {
        self.closing.remove(window_id);
        self.occlusion.remove(window_id);
        self.composed.remove(window_id);
    }

    fn render_tree(&mut self, request: &TreeRenderRequest<'_>) -> Result<FrameStats, RenderError> {
        let t0 = std::time::Instant::now();
        let occlusion = self
            .occlusion
            .get(request.window_id)
            .filter(|m| m.width == request.width && m.height == request.height)
            .cloned();

        if self.targets.get(request.window_id).is_none() {
            return Err(RenderError::NoSurface(request.window_id.0.clone()));
        }
        let texture_size = Size::from((request.width, request.height));
        if !request.repaint_content
            && (self.composed.get(request.window_id)
                != Some(&(
                    request.width,
                    request.height,
                    request.content_rect,
                    request.content_corner_radius,
                ))
                || self.fbo.get(request.window_id).map(|t| t.size()) != Some(texture_size))
        {
            return Err(RenderError::FrameDeferred(
                "no matching certified content FBO",
            ));
        }
        // wait the previous frame's host GPU fence before touching the window
        if let Some(sync) = self.last_sync.remove(request.window_id) {
            let _ = self.egl.renderer.wait(&sync);
        }
        let previous_sync_us = t0.elapsed().as_micros() as u64;

        // Surface reattachment can change dimensions without going through
        // resize(). Match the cached attachment to the actual render request,
        // including the transition from a loading Surface to natural size.
        let cached_size = self
            .fbo
            .get(request.window_id)
            .map(|texture| texture.size());
        if cached_size != Some(texture_size) {
            self.egl
                .make_pbuffer_current()
                .map_err(|e| RenderError::MakeCurrent(format!("{e}")))?;
            let zeroed = vec![0u8; (request.width * request.height * 4) as usize];
            let tex = self
                .egl
                .renderer
                .import_memory(&zeroed, Fourcc::Argb8888, texture_size, false)
                .map_err(RenderError::Import)?;
            self.fbo.insert(request.window_id.clone(), tex);
            tracing::info!(name: "render_fbo_allocated", window_id = request.window_id.0,
                width = request.width, height = request.height,
                previous_width = cached_size.map_or(0, |size| size.w),
                previous_height = cached_size.map_or(0, |size| size.h));
        }

        let output_size = Size::from((request.width, request.height));
        let damage_phys = full_damage(request.width, request.height);
        let mut stats = TreeUploadStats::default();
        let mut draw_ms: u64 = 0;

        // FBO pass: assemble the surface-tree elements (imports run through
        // the L1 wrapper) and draw them into the per-window FBO.
        if request.repaint_content {
            let should_log_geometry = !self.l1_geometry_logged.contains(request.window_id);
            let fbo = self
                .fbo
                .get_mut(request.window_id)
                .ok_or_else(|| RenderError::NoSurface(request.window_id.0.clone()))?;
            let mut fbo_target = self.egl.renderer.bind(fbo).map_err(RenderError::Import)?;
            let l2_formats = self.l2_formats.clone();
            let egl_display = self.egl.display.get_display_handle().handle;
            let native_fence_sync = self.egl.supports_native_fence_sync();
            let mut wrapper = L1ImportRenderer::new(
                &mut self.egl.renderer,
                &mut self.l1_cache,
                &l2_formats,
                egl_display,
                native_fence_sync,
                &mut stats,
                &request.window_id.0,
            );
            let mut elements = Vec::new();
            for tree in &request.trees {
                elements.extend(tree::assemble_elements(
                    &mut wrapper,
                    &tree.surface,
                    tree.content_origin,
                    request.scale,
                ));
            }
            // Smithay omits elements whose import failed. Do not clear/blit
            // that incomplete tree: retain the Android target's previous frame.
            if let Some(reason) = wrapper.deferred() {
                tracing::debug!(name: "frame_deferred", window_id = request.window_id.0, reason);
                return Err(RenderError::FrameDeferred(reason));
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
            let mut frame = wrapper
                .render(&mut fbo_target, output_size, Transform::Normal)
                .map_err(RenderError::Render)?;
            frame
                .clear(Color32F::TRANSPARENT, &damage_phys)
                .map_err(RenderError::Render)?;
            let _ = smithay::backend::renderer::utils::draw_render_elements(
                &mut frame,
                request.scale,
                &elements,
                &damage_phys,
            )
            .map_err(RenderError::Render)?;
            let _ = frame.finish();
            draw_ms += t_draw.elapsed().as_millis() as u64;
            drop(elements);
            drop(wrapper);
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
        }

        // Blit pass: FBO -> window surface. The FBO holds the upright image
        // in logical space; this device presents the GL framebuffer with a
        // VERTICAL FLIP (headset-verified 2026-08-16: foot text reads upside
        // down with a Normal blit). The blit must therefore flip once.
        if request.repaint_content {
            self.composed.insert(
                request.window_id.clone(),
                (
                    request.width,
                    request.height,
                    request.content_rect,
                    request.content_corner_radius,
                ),
            );
        }
        let fbo_tex = self
            .fbo
            .get(request.window_id)
            .cloned()
            .ok_or_else(|| RenderError::NoSurface(request.window_id.0.clone()))?;
        {
            let target = self
                .targets
                .get_mut(request.window_id)
                .ok_or_else(|| RenderError::NoSurface(request.window_id.0.clone()))?;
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
            // The FBO contains transparent corners and may contain other
            // transparent content. Alpha blending must start from a cleared
            // swapchain buffer, never its preserved/undefined previous pixels.
            frame
                .clear(Color32F::TRANSPARENT, &damage_phys)
                .map_err(RenderError::Render)?;
            if request.content_corner_radius > 0 || occlusion.is_some() || request.edge.is_some() {
                let rect = request.content_rect;
                let edge = request.edge;
                let mut uniforms = vec![
                    Uniform::new(
                        "content_rect",
                        [
                            rect.loc.x as f32,
                            rect.loc.y as f32,
                            rect.size.w.max(0) as f32,
                            rect.size.h.max(0) as f32,
                        ],
                    ),
                    Uniform::new("corner_radius", request.content_corner_radius as f32),
                    Uniform::new("target_height", request.height as f32),
                    Uniform::new("target_width", request.width as f32),
                    Uniform::new("mask_blend", occlusion.as_ref().map_or(1f32, |m| m.blend)),
                    Uniform::new("edge_left", if edge.is_some_and(|e| e.left) { 1f32 } else { 0f32 }),
                    Uniform::new("edge_right", if edge.is_some_and(|e| e.right) { 1f32 } else { 0f32 }),
                    Uniform::new("edge_top", if edge.is_some_and(|e| e.top) { 1f32 } else { 0f32 }),
                    Uniform::new("edge_bottom", if edge.is_some_and(|e| e.bottom) { 1f32 } else { 0f32 }),
                    Uniform::new("edge_fade", edge.map_or(0f32, |e| e.fraction.clamp(0f32, 1f32))),
                ];
                for index in 0..6 {
                    let sample = occlusion.as_ref().and_then(|m| {
                        if index < 3 {
                            m.current.get(index)
                        } else {
                            m.previous.get(index - 3)
                        }
                    });
                    uniforms.push(Uniform::new(format!("mask{index}"), (index + 1) as i32));
                    uniforms.push(Uniform::new(
                        format!("enabled{index}"),
                        if sample.is_some() { 1f32 } else { 0f32 },
                    ));
                    let matrix = sample.map_or(crate::feather::IDENTITY, |s| s.matrix);
                    for (row, offset) in [("a", 0), ("b", 3), ("c", 6)] {
                        uniforms.push(Uniform::new(
                            format!("{row}{index}"),
                            [matrix[offset], matrix[offset + 1], matrix[offset + 2]],
                        ));
                    }
                }
                frame.override_default_tex_program(self.rounded_blit.clone(), uniforms);
            }
            let previous = frame
                .with_context(|gl| unsafe {
                    use smithay::backend::renderer::gles::ffi as g;
                    let mut active = 0;
                    let mut bindings = [0i32; 6];
                    gl.GetIntegerv(g::ACTIVE_TEXTURE, &mut active);
                    for (index, binding) in bindings.iter_mut().enumerate() {
                        gl.ActiveTexture(g::TEXTURE0 + index as u32 + 1);
                        gl.GetIntegerv(g::TEXTURE_BINDING_2D, binding);
                        let sample = occlusion.as_ref().and_then(|m| {
                            if index < 3 {
                                m.current.get(index)
                            } else {
                                m.previous.get(index - 3)
                            }
                        });
                        gl.BindTexture(g::TEXTURE_2D, sample.map_or(0, |s| s.texture.id()));
                    }
                    gl.ActiveTexture(active as u32);
                    (active, bindings)
                })
                .map_err(RenderError::Import)?;
            let drawn = frame.render_texture_at(
                &fbo_tex,
                Point::from((0, 0)),
                1,
                1.0,
                Transform::Flipped180,
                &damage_phys,
                &[],
                1.0,
            );
            frame
                .with_context(|gl| unsafe {
                    use smithay::backend::renderer::gles::ffi as g;
                    for (index, binding) in previous.1.iter().enumerate() {
                        gl.ActiveTexture(g::TEXTURE0 + index as u32 + 1);
                        gl.BindTexture(g::TEXTURE_2D, *binding as u32);
                    }
                    gl.ActiveTexture(previous.0 as u32);
                })
                .map_err(RenderError::Import)?;
            drawn.map_err(RenderError::Render)?;
            let sync = frame.finish().map_err(|e| RenderError::Render(e.into()))?;
            draw_ms += t_draw.elapsed().as_millis() as u64;
            self.last_sync.insert(request.window_id.clone(), sync);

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
        let target = self
            .targets
            .get_mut(request.window_id)
            .ok_or_else(|| RenderError::NoSurface(request.window_id.0.clone()))?;
        target
            .egl_surface()
            .swap_buffers(None)
            .map_err(|e| RenderError::Swap(format!("{e:?}")))?;
        let swap_ms = t_swap.elapsed().as_millis() as u64;
        let swap_us = t_swap.elapsed().as_micros() as u64;

        let path = stats
            .path
            .or_else(|| {
                request
                    .trees
                    .first()
                    .and_then(|tree| tree::toplevel_buffer_path(&tree.surface))
            })
            .unwrap_or(BufferPath::L0);
        let uploaded_bytes = if !request.repaint_content {
            0
        } else if path == BufferPath::L0 {
            // L0: smithay's shm import applies damage-limited partial
            // updates internally; report the full-frame upper bound.
            (request.width.max(0) as u64) * (request.height.max(0) as u64) * 4
        } else {
            stats.uploaded_bytes
        };
        let render_ms = t0.elapsed().as_millis() as u64;
        tracing::debug!(
            name: "frame_presented",
            window_id = request.window_id.0,
            duration_ms = render_ms,
            duration_us = t0.elapsed().as_micros() as u64,
            previous_sync_us,
            effect_only = !request.repaint_content,
            upload_ms = stats.upload_ms,
            draw_ms = draw_ms,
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

    fn import_formats(&self) -> Vec<FormatInfo> {
        self.l2_formats.clone()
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

    fn readback_hash(&mut self, window_id: &WindowId) -> Option<u64> {
        if !self.readback_enabled {
            return None;
        }
        {
            let target = self.targets.get_mut(window_id)?;
            let surface = target.egl_surface();
            // SAFETY: compositor thread, same-thread surface
            unsafe {
                self.egl.context().make_current_with_surface(surface).ok()?;
            }
        }
        let (w, h) = {
            let target = self.targets.get(window_id)?;
            (target.width(), target.height())
        };
        // SAFETY: context current (made so above); read happens before any swap
        unsafe { readback::readback_hash(w, h) }
    }

    fn request_readback(&mut self, window_id: &WindowId) {
        self.readback_on_next_render = Some(window_id.clone());
    }
}
