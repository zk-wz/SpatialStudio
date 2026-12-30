//! GPU-produced immutable HardwareBuffer masks. No dma-buf mapping or pixel readback.
use crate::hardware::{HardwareImage, HardwareImport};
use crate::{AndroidEgl, RenderError};
use ndk::hardware_buffer::{HardwareBuffer, HardwareBufferRef};
use smithay::backend::renderer::gles::{ffi as gl, GlesTexture};
use std::collections::HashMap;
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
    _image: HardwareImage,
    _buffer: HardwareBufferRef,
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
        let (texture, image) = HardwareImport::load()?.texture(
            &egl.renderer,
            &buffer,
            gl::RGBA16F,
            true,
            (256, 224).into(),
        )?;
        Ok(Self(Arc::new(Inner {
            texture,
            _image: image,
            _buffer: buffer,
        })))
    }
}
