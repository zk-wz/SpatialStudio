//! Import an Android hardware buffer into the current compositor context.
//! Do not call GlesRenderer::with_context here: it switches to EGL_NO_SURFACE.
use std::ffi::{c_char, c_void};
use std::sync::Arc;

use ndk::hardware_buffer::HardwareBuffer;
use ndk::hardware_buffer_format::HardwareBufferFormat;
use smithay::backend::allocator::Fourcc;
use smithay::backend::egl::{display::EGLDisplayHandle, ffi::egl};
use smithay::backend::renderer::gles::{ffi as gl, GlesRenderer, GlesTexture};
use smithay::utils::{Buffer, Size};

use crate::RenderError;

/// Both Android paths sample the same channel order. HAL BGRA (5) is
/// optional; never substitute RGBA for it or swizzle a premultiplied image.
pub(super) fn pixel_format(code: Fourcc) -> (HardwareBufferFormat, ash::vk::Format, u32, bool) {
    let opaque = matches!(code, Fourcc::Xrgb8888 | Fourcc::Xbgr8888);
    if matches!(code, Fourcc::Argb8888 | Fourcc::Xrgb8888) {
        (HardwareBufferFormat::from(5), ash::vk::Format::B8G8R8A8_UNORM, gl::BGRA_EXT, opaque)
    } else {
        (HardwareBufferFormat::R8G8B8A8_UNORM, ash::vk::Format::R8G8B8A8_UNORM, gl::RGBA8, opaque)
    }
}

#[link(name = "EGL")]
extern "C" {
    fn eglGetProcAddress(name: *const c_char) -> *const c_void;
}

#[link(name = "GLESv2")]
extern "C" {
    fn glGetIntegerv(pname: u32, value: *mut i32);
    fn glGenTextures(n: i32, textures: *mut u32);
    fn glBindTexture(target: u32, texture: u32);
    fn glTexParameteri(target: u32, pname: u32, value: i32);
    fn glGetError() -> u32;
    fn glDeleteTextures(n: i32, textures: *const u32);
    fn glFlush();
}

pub(crate) fn flush() {
    // SAFETY: the compositor inserted a fence in its current context.
    unsafe { glFlush() };
}

type NativeClient = unsafe extern "C" fn(*const c_void) -> *mut c_void;
type ImageTarget = unsafe extern "C" fn(u32, *const c_void);

pub(crate) struct HardwareImport {
    native_client: NativeClient,
    image_target: ImageTarget,
}

pub(crate) struct HardwareImage {
    display: Arc<EGLDisplayHandle>,
    image: egl::types::EGLImageKHR,
}

impl Drop for HardwareImage {
    fn drop(&mut self) {
        // SAFETY: this is the unique image handle, with its originating display.
        unsafe { egl::DestroyImageKHR(self.display.handle, self.image) };
    }
}

impl HardwareImport {
    pub fn load() -> Result<Self, RenderError> {
        // SAFETY: Android EGL exports these exact extension entry points with
        // the EGL_ANDROID_get_native_client_buffer and GL_OES_EGL_image ABIs.
        unsafe {
            let client = eglGetProcAddress(c"eglGetNativeClientBufferANDROID".as_ptr());
            if client.is_null() {
                return Err(RenderError::Dmabuf(
                    "AHardwareBuffer EGL client import unavailable".into(),
                ));
            }
            let target = eglGetProcAddress(c"glEGLImageTargetTexture2DOES".as_ptr());
            if target.is_null() {
                return Err(RenderError::Dmabuf(
                    "EGLImage texture target unavailable".into(),
                ));
            }
            Ok(Self {
                native_client: std::mem::transmute::<*const c_void, NativeClient>(client),
                image_target: std::mem::transmute::<*const c_void, ImageTarget>(target),
            })
        }
    }

    pub fn texture(
        &self,
        renderer: &GlesRenderer,
        buffer: &HardwareBuffer,
        format: u32,
        opaque: bool,
        size: Size<i32, Buffer>,
    ) -> Result<(GlesTexture, HardwareImage), RenderError> {
        // SAFETY: `buffer` stays borrowed until both GL and EGL own storage.
        let client = unsafe { (self.native_client)(buffer.as_ptr().cast()) };
        if client.is_null() {
            return Err(RenderError::Dmabuf("null HardwareBuffer client".into()));
        }
        let display = renderer.egl_context().display().get_display_handle();
        let attrs = [
            egl::IMAGE_PRESERVED_KHR as i32,
            egl::TRUE as i32,
            egl::NONE as i32,
        ];
        const EGL_NATIVE_BUFFER_ANDROID: u32 = 0x3140;
        // SAFETY: the renderer owns the initialized display and current context.
        let image = unsafe {
            egl::CreateImageKHR(
                display.handle,
                egl::NO_CONTEXT,
                EGL_NATIVE_BUFFER_ANDROID,
                client,
                attrs.as_ptr(),
            )
        };
        if image == egl::NO_IMAGE_KHR {
            return Err(RenderError::Dmabuf(
                "HardwareBuffer EGLImage import failed".into(),
            ));
        }
        let image = HardwareImage { image, display };
        // SAFETY: bind a fresh 2D name to the live EGLImage. Restore the
        // original binding on all paths and transfer the name exactly once.
        let texture = unsafe {
            let mut old = 0;
            let mut id = 0;
            glGetIntegerv(gl::TEXTURE_BINDING_2D, &mut old);
            glGenTextures(1, &mut id);
            if id != 0 {
                glBindTexture(gl::TEXTURE_2D, id);
                (self.image_target)(gl::TEXTURE_2D, image.image);
                glTexParameteri(gl::TEXTURE_2D, gl::TEXTURE_MIN_FILTER, gl::LINEAR as i32);
                glTexParameteri(gl::TEXTURE_2D, gl::TEXTURE_MAG_FILTER, gl::LINEAR as i32);
                glTexParameteri(gl::TEXTURE_2D, gl::TEXTURE_WRAP_S, gl::CLAMP_TO_EDGE as i32);
                glTexParameteri(gl::TEXTURE_2D, gl::TEXTURE_WRAP_T, gl::CLAMP_TO_EDGE as i32);
                glBindTexture(gl::TEXTURE_2D, old as u32);
            }
            if glGetError() != gl::NO_ERROR || id == 0 {
                glDeleteTextures(1, &id);
                return Err(RenderError::Dmabuf(
                    "HardwareBuffer texture binding failed".into(),
                ));
            }
            GlesTexture::from_raw(renderer, Some(format), opaque, id, size)
        };
        Ok((texture, image))
    }
}
