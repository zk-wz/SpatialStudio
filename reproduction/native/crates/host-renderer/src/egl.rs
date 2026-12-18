//! Android EGL bootstrap: system `libEGL.so` (Smithay's Android loader)
//! display + one shared GLES3 context + one `GlesRenderer`.
//!
//! Follows the Smithay public API (`EGLDisplay::from_raw`,
//! `EGLContext::new_with_config`, `GlesRenderer::new`, the public
//! `EGLNativeSurface` trait). No private smithay internals are used.
//!
//! Android quirk: `eglMakeCurrent` with EGL_NO_SURFACE may fail with
//! `EGL_BAD_MATCH` on some vendor drivers (Local Desktop precedent). Fallback:
//! a 1x1 pbuffer stays current for the process lifetime.

use std::ffi::c_void;

use smithay::backend::egl::context::{GlAttributes, PixelFormatRequirements};
use smithay::backend::egl::native::EGLNativeSurface;
use smithay::backend::egl::{ffi, EGLContext, EGLDisplay, EGLSurface};
use smithay::backend::renderer::gles::ffi as glffi;
use smithay::backend::renderer::gles::GlesRenderer;

use thiserror::Error;

#[derive(Debug, Clone, PartialEq)]
pub struct EglInfo {
    pub egl_version: String,
    pub gl_renderer: String,
    pub gl_version: String,
    pub gl_vendor: String,
}

#[derive(Debug, Error)]
pub enum EglInitError {
    #[error("eglGetDisplay returned null")]
    NoDisplay,
    #[error("eglInitialize failed")]
    InitFailed,
    #[error("no RGBA8888 window config available")]
    NoConfig,
    #[error("EGLDisplay::from_raw failed: {0}")]
    DisplayFromRaw(#[from] smithay::backend::egl::Error),
    #[error("EGLContext creation failed: {0}")]
    Context(smithay::backend::egl::Error),
    #[error("pbuffer fallback surface failed")]
    Pbuffer,
    #[error("make_current failed: {0}")]
    MakeCurrent(String),
    #[error("GlesRenderer creation failed: {0}")]
    Renderer(#[from] smithay::backend::renderer::gles::GlesError),
}

/// Owns the shared EGL state for the whole compositor. Single instance on the
/// compositor thread; the `GlesRenderer` owns the single shared context.
pub struct AndroidEgl {
    pub display: EGLDisplay,
    pub renderer: GlesRenderer,
    /// the exact config used by the context (also used to create EGLSurfaces)
    pub config: ffi::egl::types::EGLConfig,
    pub pixel_format: smithay::backend::egl::display::PixelFormat,
    pub info: EglInfo,
    native_fence_sync: bool,
    /// 1x1 pbuffer: context anchor when no window surface exists (BAD_MATCH
    /// fallback) and the import anchor for dmabuf test-imports
    /// (glEGLImageTargetTexture2DOES requires a current context). Created
    /// unconditionally at init; dropped only at process exit.
    pbuffer: Option<EGLSurface>,
}

/// Raw ANativeWindow-backed surface (Android `Surface` attached by JNI).
pub struct AndroidWindow(pub *mut c_void);

// SAFETY: ANativeWindow is a refcounted opaque handle; the caller keeps the
// surface alive for the handle's lifetime (WindowTarget holds the jni ref).
unsafe impl Send for AndroidWindow {}

unsafe impl EGLNativeSurface for AndroidWindow {
    unsafe fn create(
        &self,
        display: &std::sync::Arc<smithay::backend::egl::display::EGLDisplayHandle>,
        config_id: ffi::egl::types::EGLConfig,
    ) -> Result<*const c_void, smithay::backend::egl::EGLError> {
        // SAFETY: display handle + config valid; window pointer valid for the call
        let s = unsafe {
            ffi::egl::CreateWindowSurface(
                display.handle,
                config_id,
                self.0 as ffi::egl::types::NativeWindowType,
                std::ptr::null(),
            )
        };
        if s == ffi::egl::NO_SURFACE {
            Err(smithay::backend::egl::EGLError::BadSurface)
        } else {
            Ok(s as *const c_void)
        }
    }

    fn identifier(&self) -> Option<String> {
        Some("AndroidWindow".into())
    }
}

/// 1x1 pbuffer surface (bootstrap fallback).
struct AndroidPbuffer {
    width: i32,
    height: i32,
}

unsafe impl EGLNativeSurface for AndroidPbuffer {
    unsafe fn create(
        &self,
        display: &std::sync::Arc<smithay::backend::egl::display::EGLDisplayHandle>,
        config_id: ffi::egl::types::EGLConfig,
    ) -> Result<*const c_void, smithay::backend::egl::EGLError> {
        let attribs: [ffi::EGLint; 5] = [
            ffi::egl::WIDTH as ffi::EGLint,
            self.width,
            ffi::egl::HEIGHT as ffi::EGLint,
            self.height,
            ffi::egl::NONE as ffi::EGLint,
        ];
        // SAFETY: display handle + config valid
        let s =
            unsafe { ffi::egl::CreatePbufferSurface(display.handle, config_id, attribs.as_ptr()) };
        if s == ffi::egl::NO_SURFACE {
            Err(smithay::backend::egl::EGLError::BadSurface)
        } else {
            Ok(s as *const c_void)
        }
    }

    fn identifier(&self) -> Option<String> {
        Some("AndroidPbuffer".into())
    }
}

fn egl_string(display: ffi::egl::types::EGLDisplay, name: ffi::EGLint) -> String {
    // SAFETY: display initialized; EGL_STRING attribute valid per spec
    let p = unsafe { ffi::egl::QueryString(display, name) };
    if p.is_null() {
        return String::new();
    }
    // SAFETY: EGL returns a NUL-terminated string for EGL_STRING attributes
    unsafe { std::ffi::CStr::from_ptr(p as *const std::os::raw::c_char) }
        .to_string_lossy()
        .into_owned()
}

// SAFETY helper: GL string pointer -> String
unsafe fn ptr_to_str(p: *const std::os::raw::c_uchar) -> Option<String> {
    if p.is_null() {
        return None;
    }
    // SAFETY: caller guarantees a NUL-terminated string
    Some(
        unsafe { std::ffi::CStr::from_ptr(p as *const std::os::raw::c_char) }
            .to_string_lossy()
            .into_owned(),
    )
}

/// Bootstrap: display + context + renderer, one-shot per process run.
pub fn init() -> Result<AndroidEgl, EglInitError> {
    // SAFETY: no preconditions; every raw call is checked for errors below.
    // Load the EGL bindings FIRST: the generated bindings panic on use before
    // smithay's lazy loader runs (raw GetDisplay below would trigger it).
    let _ = ffi::make_sure_egl_is_loaded().map_err(|_| EglInitError::NoDisplay)?;
    tracing::info!(name: "egl_progress", step = "get_display");
    let display_ptr = unsafe { ffi::egl::GetDisplay(ffi::egl::DEFAULT_DISPLAY) };
    if display_ptr.is_null() {
        return Err(EglInitError::NoDisplay);
    }
    let mut major: ffi::EGLint = 0;
    let mut minor: ffi::EGLint = 0;
    // SAFETY: display_ptr is the just-created default display
    if unsafe { ffi::egl::Initialize(display_ptr, &mut major, &mut minor) } == 0 {
        return Err(EglInitError::InitFailed);
    }

    let attribs: [ffi::EGLint; 15] = [
        ffi::egl::SURFACE_TYPE as ffi::EGLint,
        (ffi::egl::WINDOW_BIT | ffi::egl::PBUFFER_BIT) as ffi::EGLint,
        ffi::egl::RENDERABLE_TYPE as ffi::EGLint,
        ffi::egl::OPENGL_ES2_BIT as ffi::EGLint,
        ffi::egl::RED_SIZE as ffi::EGLint,
        8,
        ffi::egl::GREEN_SIZE as ffi::EGLint,
        8,
        ffi::egl::BLUE_SIZE as ffi::EGLint,
        8,
        ffi::egl::ALPHA_SIZE as ffi::EGLint,
        8,
        ffi::egl::DEPTH_SIZE as ffi::EGLint,
        0,
        ffi::egl::NONE as ffi::EGLint,
    ];
    let mut config: ffi::egl::types::EGLConfig = std::ptr::null();
    let mut n_configs: ffi::EGLint = 0;
    // SAFETY: display initialized; buffers valid for the call duration
    let ok = unsafe {
        ffi::egl::ChooseConfig(
            display_ptr,
            attribs.as_ptr(),
            &mut config as *mut _ as *mut ffi::egl::types::EGLConfig,
            1,
            &mut n_configs,
        )
    };
    if ok == 0 || n_configs == 0 || config.is_null() {
        return Err(EglInitError::NoConfig);
    }

    // SAFETY: display + config chosen above through the system libEGL.so
    tracing::info!(name: "egl_progress", step = "from_raw");
    let display = unsafe { EGLDisplay::from_raw(display_ptr, config) }?;

    let attrs = GlAttributes {
        version: (3, 0),
        profile: None,
        debug: cfg!(debug_assertions),
        vsync: false,
    };
    let reqs = PixelFormatRequirements {
        hardware_accelerated: Some(true),
        color_bits: Some(24),
        float_color_buffer: false,
        alpha_bits: Some(8),
        depth_bits: Some(0),
        stencil_bits: Some(0),
        multisampling: Some(0),
    };
    tracing::info!(name: "egl_progress", step = "context");
    let context = EGLContext::new_with_config(&display, attrs, reqs)?;
    let config = context.config_id();

    // BAD_MATCH fallback + dmabuf import anchor: some Android vendors refuse
    // makeCurrent without a surface; a 1x1 pbuffer keeps the context complete
    // for the process life and gives test_import_dmabuf a current context.
    let pixel_format = context.pixel_format().ok_or(EglInitError::NoConfig)?;
    // SAFETY: use the exact config and format of the shared context.
    let pbuf = unsafe {
        EGLSurface::new(
            &display,
            pixel_format,
            config,
            AndroidPbuffer {
                width: 1,
                height: 1,
            },
        )
    }
    .map_err(|_| EglInitError::Pbuffer)?;
    // SAFETY: fresh context, not current on any other thread
    tracing::info!(name: "egl_progress", step = "make_current");
    if unsafe { context.make_current() }.is_err() {
        // SAFETY: same thread, freshly created surface
        unsafe { context.make_current_with_surface(&pbuf) }
            .map_err(|e| EglInitError::MakeCurrent(format!("{e:?}")))?;
    }

    // SAFETY: context is now current on this thread (directly or via pbuffer)
    let mut info = EglInfo {
        egl_version: format!("{major}.{minor}"),
        gl_renderer: String::new(),
        gl_version: String::new(),
        gl_vendor: String::new(),
    };
    info.gl_vendor = egl_string(display_ptr, ffi::egl::VENDOR as ffi::EGLint);

    // Query the GL strings while the context is guaranteed current (before the
    // renderer takes over the context state).
    let gl = glffi::Gles2::load_with(|s| {
        // SAFETY: the context is current on this thread (see above)
        unsafe { smithay::backend::egl::get_proc_address(s) }
    });
    // SAFETY: GetString returns NUL-terminated static strings for these enums
    unsafe {
        info.gl_version = ptr_to_str(gl.GetString(glffi::VERSION)).unwrap_or_default();
        info.gl_renderer = ptr_to_str(gl.GetString(glffi::RENDERER)).unwrap_or_default();
        info.gl_vendor = ptr_to_str(gl.GetString(glffi::VENDOR)).unwrap_or(info.gl_vendor);
    }

    // SAFETY: context is now current on this thread (directly or via pbuffer)
    tracing::info!(name: "egl_progress", step = "renderer");
    let renderer = unsafe { GlesRenderer::new(context) }?;

    tracing::info!(
        name: "egl_init",
        egl_version = info.egl_version,
        gl_renderer = info.gl_renderer,
        gl_version = info.gl_version,
        gl_vendor = info.gl_vendor,
    );
    Ok(AndroidEgl {
        native_fence_sync: display.extensions().iter().any(|s| s == "EGL_ANDROID_native_fence_sync"),
        display,
        renderer,
        config,
        pixel_format,
        info,
        pbuffer: Some(pbuf),
    })
}

impl AndroidEgl {
    /// The shared context (owned by the renderer).
    pub fn context(&self) -> &EGLContext {
        self.renderer.egl_context()
    }
    /// Make the 1x1 pbuffer current: the import anchor for dmabuf
    /// test-imports (`glEGLImageTargetTexture2DOES` needs a current context).
    /// Compositor thread only.
    pub fn make_pbuffer_current(&self) -> Result<(), EglInitError> {
        let pbuf = self.pbuffer.as_ref().ok_or(EglInitError::Pbuffer)?;
        // SAFETY: compositor thread; surface created on this same thread
        unsafe { self.context().make_current_with_surface(pbuf) }
            .map_err(|e| EglInitError::MakeCurrent(format!("{e:?}")))
    }

    /// Texture import only needs our context current, not a different draw/read surface.
    /// Preserve an already-current window surface; use the anchor only when necessary.
    pub fn ensure_current(&self) -> Result<(), EglInitError> {
        if self.context().is_current() {
            Ok(())
        } else {
            self.make_pbuffer_current()
        }
    }

    /// EGL_ANDROID_native_fence_sync + EGL_KHR_fence_sync: the acquire-fence
    /// wait path is usable.
    pub fn supports_native_fence_sync(&self) -> bool {
        self.native_fence_sync
    }

    /// dmabuf formats/modifiers the host EGL can import as textures.
    pub fn dmabuf_texture_formats(&self) -> smithay::backend::allocator::format::FormatSet {
        self.display.dmabuf_texture_formats().clone()
    }

    /// Client extension strings of the display (diagnostic evidence for the
    /// gpu_capability report).
    pub fn egl_extensions(&self) -> &[String] {
        self.display.extensions()
    }
}
