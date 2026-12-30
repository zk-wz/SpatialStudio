//! host-renderer: Android EGL bootstrap + per-window GLES render targets for
//! the Smithay compositor.
//!
//! Architecture (Phase 3): ONE shared EGL context + ONE `GlesRenderer` on the
//! dedicated compositor thread; per-window `WindowTarget` pairs an
//! `ANativeWindow` (from the Android `Surface`) with an `EGLSurface`.
//! [`RenderBackend`] is the seam Phase 4 swaps for the Turnip dma-buf import
//! path (and the contingency direct-GLES implementation).
//!
//! Threading contract: every method must run on the compositor thread; EGL and
//! ANativeWindow are not thread-safe. Callers (wayland-core) uphold this.

mod backend_impl;
pub mod device;
mod dmabuf_sync;
mod egl;
mod feather;
mod fence;
mod hardware;
pub use feather::{acquire_java_mask, FeatherBuffer, FeatherSample};
mod lifetime;
mod linear;
mod readback;
mod sync_wait;
#[cfg(target_os = "android")]
mod transfer;
mod tree;
mod window;
pub use backend_impl::{DrainState, EglBackend, FrameStats, RenderBackend, RenderError};
pub use egl::{AndroidEgl, EglInfo, EglInitError};
pub use tree::{popup_surface_offset, TreeRenderRequest, TreeSurface, WindowEdgeFade};

/// Debug-only single-pixel readback (smoke pixel evidence).
///
/// # Safety
///
/// The shared EGL context must be current on the calling thread with the
/// window surface bound (the compositor thread after
/// `RenderBackend::readback_hash`).
pub unsafe fn readback_probe_pixel(x: i32, y: i32) -> Option<[u8; 4]> {
    // SAFETY: caller contract above
    unsafe { crate::readback::readback_pixel(x, y) }
}
pub use window::{GenerationGuard, SurfaceHandle, TargetError, WindowTarget};
