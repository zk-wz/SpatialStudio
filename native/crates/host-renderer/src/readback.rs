//! Debug pixel readback: `glReadPixels` of the current window framebuffer,
//! hashed with FNV-1a. Smoke tests compare this against a host-side reference
//! computed from the probe's deterministic solid color (byte-exact hash).
//! Invoked ONLY via the explicit one-shot READBACK control; the render loop
//! never readbacks per frame (see backend_impl.rs).

use smithay::backend::renderer::gles::ffi as glffi;
/// Read the full RGBA framebuffer of the currently-bound surface and hash it.
///
/// # Safety
///
/// The shared context must be current on the calling thread with a drawable
/// bound; no swap may happen during the call (compositor thread sequentiality
/// guarantees this).
pub unsafe fn readback_hash(width: i32, height: i32) -> Option<u64> {
    let gl = glffi::Gles2::load_with(|s| {
        // SAFETY: caller guarantees the context is current on this thread
        unsafe { smithay::backend::egl::get_proc_address(s) }
    });

    let len = (width as usize)
        .saturating_mul(height as usize)
        .saturating_mul(4);
    if len == 0 {
        return None;
    }
    let mut pixels = vec![0u8; len];
    // SAFETY: pixels buffer sized exactly for the framebuffer read; context
    // current with the read framebuffer bound (see function contract)
    unsafe {
        gl.ReadPixels(
            0,
            0,
            width,
            height,
            glffi::RGBA,
            glffi::UNSIGNED_BYTE,
            pixels.as_mut_ptr() as *mut std::ffi::c_void,
        );
    }

    let mut hash: u64 = 0xcbf29ce484222325;
    for &b in &pixels {
        hash ^= b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    Some(hash)
}

/// Debug probe: reads a single pixel from the current framebuffer.
///
/// # Safety
///
/// The shared context must be current on the calling thread (see
/// [`readback_hash`] contract).
pub unsafe fn readback_pixel(x: i32, y: i32) -> Option<[u8; 4]> {
    let gl = glffi::Gles2::load_with(|s| {
        // SAFETY: caller guarantees the context is current on this thread
        unsafe { smithay::backend::egl::get_proc_address(s) }
    });
    let mut pixel = [0u8; 4];
    // SAFETY: 4-byte out buffer, RGBA/UNSIGNED_BYTE read, context current
    unsafe {
        gl.ReadPixels(
            x,
            y,
            1,
            1,
            glffi::RGBA,
            glffi::UNSIGNED_BYTE,
            pixel.as_mut_ptr() as *mut std::ffi::c_void,
        );
    }
    Some(pixel)
}
