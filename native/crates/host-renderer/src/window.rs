//! Per-window render target: ANativeWindow (from the Android `Surface`) +
//! EGLSurface, with a generation counter making attach/detach idempotent and
//! dropping stale callbacks safely.

use std::ffi::c_void;

use jni::objects::JObject;
use ndk::native_window::NativeWindow;
use smithay::backend::egl::{EGLDisplay, EGLSurface};

use thiserror::Error;

use crate::egl::AndroidWindow;

/// A handle that wayland-core passes back on detach; only a surface created
/// from the exact same `SurfaceHandle` may close a `WindowTarget`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SurfaceHandle(pub u64);

#[derive(Debug, Error)]
pub enum TargetError {
    #[error("EGLSurface creation failed: {0}")]
    Surface(#[from] smithay::backend::egl::EGLError),
    #[error("surface handle mismatch (stale detach callback)")]
    StaleHandle,
    #[error("set_buffers_geometry failed: {0}")]
    Geometry(String),
}

/// One Android Surface <-> EGLSurface pairing for a window.
///
/// Drop destroys the EGLSurface and releases the ANativeWindow reference.
pub struct WindowTarget {
    surface: EGLSurface,
    _native: NativeWindow,
    generation: u64,
    handle: SurfaceHandle,
    width: i32,
    height: i32,
}

impl WindowTarget {
    /// Attach a JNI `Surface` (android.view.Surface) to the shared display.
    ///
    /// # Safety
    ///
    /// - `surface` must be a live android.view.Surface JObject (the caller
    ///   holds a global reference until the NDK acquires the native window).
    /// - Must run on the compositor thread.
    pub unsafe fn attach(
        env: &jni::Env,
        display: &EGLDisplay,
        pixel_format: smithay::backend::egl::display::PixelFormat,
        config: smithay::backend::egl::ffi::egl::types::EGLConfig,
        surface: &JObject,
        width: i32,
        height: i32,
        handle: SurfaceHandle,
    ) -> Result<Self, TargetError> {
        // ndk 0.9 uses jni-sys 0.3's declaration of the same opaque JNIEnv*.
        let native = NativeWindow::from_surface(env.get_raw().cast(), surface.as_raw()).ok_or(
            TargetError::Geometry("ANativeWindow_fromSurface returned null".into()),
        )?;
        // The format matches the chosen RGBA8888 config.
        native
            .set_buffers_geometry(
                width,
                height,
                Some(ndk::hardware_buffer_format::HardwareBufferFormat::R8G8B8A8_UNORM),
            )
            .map_err(|e| TargetError::Geometry(e.to_string()))?;
        let anw = AndroidWindow(native.ptr().as_ptr() as *mut c_void);
        // SAFETY: native window handle valid for the EGLSurface's lifetime
        let surface = unsafe { EGLSurface::new(display, pixel_format, config, anw)? };
        Ok(WindowTarget {
            surface,
            _native: native,
            generation: 1,
            handle,
            width,
            height,
        })
    }

    /// The smithay EGLSurface (bind target for rendering).
    pub fn egl_surface(&mut self) -> &mut EGLSurface {
        &mut self.surface
    }

    pub fn handle(&self) -> SurfaceHandle {
        self.handle
    }

    pub fn generation(&self) -> u64 {
        self.generation
    }

    pub fn width(&self) -> i32 {
        self.width
    }

    pub fn height(&self) -> i32 {
        self.height
    }

    pub fn resize(&mut self, width: i32, height: i32) -> Result<(), TargetError> {
        if self.width == width && self.height == height {
            return Ok(());
        }
        self._native
            .set_buffers_geometry(
                width,
                height,
                Some(ndk::hardware_buffer_format::HardwareBufferFormat::R8G8B8A8_UNORM),
            )
            .map_err(|e| TargetError::Geometry(e.to_string()))?;
        self.width = width;
        self.height = height;
        self.generation = self.generation.wrapping_add(1);
        Ok(())
    }
}

/// Guard used by the compositor to verify a detach callback belongs to the
/// currently attached surface generation.
#[derive(Debug, Clone, Copy)]
pub struct GenerationGuard {
    pub handle: SurfaceHandle,
    pub generation: u64,
}

impl WindowTarget {
    pub fn guard(&self) -> GenerationGuard {
        GenerationGuard {
            handle: self.handle,
            generation: self.generation,
        }
    }
}
