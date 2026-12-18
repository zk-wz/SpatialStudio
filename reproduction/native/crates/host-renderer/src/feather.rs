//! GPU-produced immutable HardwareBuffer masks. No dma-buf mapping or pixel readback.
use crate::{AndroidEgl, RenderError};
use ndk::hardware_buffer::{HardwareBuffer, HardwareBufferRef};
use smithay::backend::egl::{display::EGLDisplayHandle, ffi};
use smithay::backend::renderer::gles::{ffi as gl, GlesTexture};
use std::collections::HashMap;
use std::ffi::{c_char, c_void};
use std::sync::{Arc, Weak};

#[derive(Debug)]
pub struct FeatherBuffer(HardwareBufferRef);
// SAFETY: producer publishes immutable storage only after waiting its GPU fence. This owned
// AHardwareBuffer reference crosses once to the compositor and is never CPU-mapped or overwritten.
unsafe impl Send for FeatherBuffer {}

/// Acquire a Java buffer before posting to the compositor; it may be closed by the producer later.
/// # Safety
/// `env` and `object` must identify a live android.hardware.HardwareBuffer.
pub unsafe fn acquire_java_mask(
    env: *mut jni::sys::JNIEnv,
    object: jni::sys::jobject,
) -> Option<FeatherBuffer> {
    if object.is_null() {
        return None;
    }
    // ndk 0.9 forwards the same JNIEnv* to Android via jni-sys 0.3.
    let buffer = HardwareBuffer::from_jni(env.cast(), object);
    let desc = buffer.describe();
    if desc.width != 256 || desc.height != 224 || desc.layers != 1 || i32::from(desc.format) != 0x16
    {
        return None;
    }
    Some(FeatherBuffer(buffer.acquire()))
}

/// v5 producer-owned immutable caster and receiver-normalized projective rows.
#[derive(Debug)]
pub struct FeatherSample {
    pub buffer: FeatherBuffer,
    pub generation: u64,
    pub matrix: [f32; 9],
}

pub(crate) const IDENTITY: [f32; 9] = [1., 0., 0., 0., 1., 0., 0., 0., 1.];

/// Weak entries do not keep closed groups alive. Consumers hold strong leases through final draw.
#[derive(Default)]
pub(crate) struct MaskTextureCache(HashMap<u64, Weak<Inner>>);
impl MaskTextureCache {
    pub fn import(
        &mut self,
        egl: &mut AndroidEgl,
        sample: FeatherSample,
    ) -> Result<ProjectedMask, RenderError> {
        let texture = if let Some(live) = self.0.get(&sample.generation).and_then(Weak::upgrade) {
            MaskTexture(live)
        } else {
            let texture = MaskTexture::import(egl, sample.buffer)?;
            self.0.insert(sample.generation, Arc::downgrade(&texture.0));
            texture
        };
        Ok(ProjectedMask {
            texture,
            matrix: sample.matrix,
        })
    }
    pub fn prune(&mut self) -> bool {
        let before = self.0.len();
        self.0.retain(|_, value| value.strong_count() > 0);
        self.0.len() != before
    }
}
#[derive(Clone)]
pub(crate) struct ProjectedMask {
    pub texture: MaskTexture,
    pub matrix: [f32; 9],
}

#[derive(Clone)]
pub(crate) struct MaskTexture(Arc<Inner>);
struct Inner {
    texture: GlesTexture,
    image: ffi::egl::types::EGLImageKHR,
    display: Arc<EGLDisplayHandle>,
    _buffer: HardwareBufferRef,
}
impl Drop for Inner {
    fn drop(&mut self) {
        unsafe {
            ffi::egl::DestroyImageKHR(self.display.handle, self.image);
        }
    }
}
impl MaskTexture {
    pub fn id(&self) -> u32 {
        self.0.texture.tex_id()
    }
    pub fn import(egl: &mut AndroidEgl, buffer: FeatherBuffer) -> Result<Self, RenderError> {
        let buffer = buffer.0;
        // Producer has waited its SyncFence before crossing JNI. Storage is never overwritten/reused.
        egl.ensure_current()
            .map_err(|e| RenderError::MakeCurrent(e.to_string()))?;
        #[link(name = "EGL")]
        extern "C" {
            fn eglGetProcAddress(name: *const c_char) -> *const c_void;
        }
        type NativeClient = unsafe extern "C" fn(*const c_void) -> *mut c_void;
        let address = unsafe { eglGetProcAddress(c"eglGetNativeClientBufferANDROID".as_ptr()) };
        if address.is_null() {
            return Err(RenderError::Dmabuf(
                "AHardwareBuffer EGL client import unavailable".into(),
            ));
        }
        let native: NativeClient = unsafe { std::mem::transmute(address) };
        let client = unsafe { native(buffer.as_ptr().cast()) };
        if client.is_null() {
            return Err(RenderError::Dmabuf("null HardwareBuffer client".into()));
        }
        let display = egl.display.get_display_handle();
        let attrs = [
            ffi::egl::IMAGE_PRESERVED_KHR as i32,
            ffi::egl::TRUE as i32,
            ffi::egl::NONE as i32,
        ];
        let image = unsafe {
            ffi::egl::CreateImageKHR(
                display.handle,
                ffi::egl::NO_CONTEXT,
                0x3140,
                client,
                &attrs[0],
            )
        };
        if image == ffi::egl::NO_IMAGE_KHR {
            return Err(RenderError::Dmabuf(
                "HardwareBuffer EGLImage import failed".into(),
            ));
        }
        // GlesRenderer::with_context makes EGL_NO_SURFACE current, which violates this device's
        // proven anchor requirement. Preserve the current window/pbuffer and use core GLES calls.
        #[link(name = "GLESv2")]
        extern "C" {
            fn glGetIntegerv(pname: u32, value: *mut i32);
            fn glGenTextures(n: i32, textures: *mut u32);
            fn glBindTexture(target: u32, texture: u32);
            fn glTexParameteri(target: u32, pname: u32, value: i32);
            fn glGetError() -> u32;
            fn glDeleteTextures(n: i32, textures: *const u32);
        }
        type ImageTarget = unsafe extern "C" fn(u32, *const c_void);
        let image_target = unsafe { eglGetProcAddress(c"glEGLImageTargetTexture2DOES".as_ptr()) };
        if image_target.is_null() {
            unsafe {
                ffi::egl::DestroyImageKHR(display.handle, image);
            }
            return Err(RenderError::Dmabuf(
                "EGLImage texture target unavailable".into(),
            ));
        }
        let image_target: ImageTarget = unsafe { std::mem::transmute(image_target) };
        let id = unsafe {
            let mut old = 0;
            let mut id = 0;
            glGetIntegerv(gl::TEXTURE_BINDING_2D, &mut old);
            glGenTextures(1, &mut id);
            glBindTexture(gl::TEXTURE_2D, id);
            image_target(gl::TEXTURE_2D, image);
            glTexParameteri(gl::TEXTURE_2D, gl::TEXTURE_MIN_FILTER, gl::LINEAR as i32);
            glTexParameteri(gl::TEXTURE_2D, gl::TEXTURE_MAG_FILTER, gl::LINEAR as i32);
            glTexParameteri(gl::TEXTURE_2D, gl::TEXTURE_WRAP_S, gl::CLAMP_TO_EDGE as i32);
            glTexParameteri(gl::TEXTURE_2D, gl::TEXTURE_WRAP_T, gl::CLAMP_TO_EDGE as i32);
            let error = glGetError();
            glBindTexture(gl::TEXTURE_2D, old as u32);
            if error != gl::NO_ERROR {
                glDeleteTextures(1, &id);
                ffi::egl::DestroyImageKHR(display.handle, image);
                return Err(RenderError::Dmabuf("mask texture binding failed".into()));
            }
            id
        };
        let texture = unsafe {
            GlesTexture::from_raw(
                &egl.renderer,
                Some(gl::RGBA16F),
                true,
                id,
                (256, 224).into(),
            )
        };
        Ok(Self(Arc::new(Inner {
            texture,
            image,
            display,
            _buffer: buffer,
        })))
    }
}
