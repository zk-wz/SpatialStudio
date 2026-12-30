//! Shared buffer formats, path statistics and transfer plans. The renderer
//! selects a path from the actual buffer layout, import and synchronization.
//!
//! Path levels:
//! - L0: wl_shm, CPU upload to GL texture (existing path).
//! - L1: linear dma-buf copied to a host texture by upload or GPU transfer.
//! - L2: dmabuf imported as EGLImage, zero CPU pixel copy.

use serde::{Deserialize, Serialize};

pub mod transfer;

/// Buffer path level.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum BufferPath {
    L0,
    L1,
    L2,
}

/// Fourcc/modifier pair. Raw u32/u64 so it round-trips to drm_fourcc's
/// `DrmFourcc`/`DrmModifier` (both have lossless `From` impls) without this
/// crate depending on smithay/drm-fourcc.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct FormatInfo {
    pub fourcc: u32,
    pub modifier: u64,
}

impl FormatInfo {
    pub fn new(fourcc: u32, modifier: u64) -> Self {
        Self { fourcc, modifier }
    }
}

/// GPU capability report, produced at host EGL/KGSL init and whenever the
/// capability changes. Emitted as the `gpu_capability` event and packaged
/// verbatim into diagnostics exports.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct GpuCapabilityReport {
    /// /dev/kgsl-3d0 open succeeded.
    pub kgsl_open: bool,
    /// KGSL_PROP_DEVICE_INFO chip_id; device baseline: 0x44050a31.
    pub kgsl_chip_id: u32,
    /// Host EGL client extensions (diagnostic evidence).
    pub egl_extensions: Vec<String>,
    /// dmabuf formats/modifiers the host EGL can import as EGLImages (L2).
    pub import_formats: Vec<FormatInfo>,
    /// dmabuf formats/modifiers the host can CPU-mmap and upload (L1).
    /// Non-empty even without any EGL import extension.
    pub cpu_mappable_formats: Vec<FormatInfo>,
    /// EGL_ANDROID_native_fence_sync is usable (acquire-fence wait path).
    pub native_fence_sync: bool,
    /// The dmabuf global was created; feedback = import ∪ cpu-mappable.
    pub dmabuf_global_advertised: bool,
    /// dev_t of /dev/kgsl-3d0 (stat st_rdev), 0 on failure.
    pub main_device: u64,
}

/// Single-plane LINEAR ARGB/XRGB and ABGR/XBGR buffers.
/// `DRM_FORMAT_MOD_LINEAR` = 0.
pub fn linear_l1_formats() -> [FormatInfo; 4] {
    // ARGB8888 (LE 'AR24'), XRGB8888 ('XR24'), ABGR8888 ('AB24'), XBGR8888 ('XB24')
    [
        FormatInfo::new(0x3432_5241, 0),
        FormatInfo::new(0x3432_5258, 0),
        FormatInfo::new(0x3432_4241, 0),
        FormatInfo::new(0x3432_4258, 0),
    ]
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn format_info_json_roundtrip() {
        let f = FormatInfo::new(0x34325241, 0);
        let s = serde_json::to_string(&f).unwrap();
        assert_eq!(serde_json::from_str::<FormatInfo>(&s).unwrap(), f);
    }

    #[test]
    fn capability_report_json_roundtrip() {
        let mut r = GpuCapabilityReport::default();
        r.kgsl_open = true;
        r.kgsl_chip_id = 0x44050a31;
        r.egl_extensions = vec!["EGL_EXT_image_dma_buf_import".into()];
        r.import_formats = vec![FormatInfo::new(0x34325241, 0)];
        r.native_fence_sync = true;
        r.dmabuf_global_advertised = true;
        r.main_device = 0x10300;
        let s = serde_json::to_string(&r).unwrap();
        let back: GpuCapabilityReport = serde_json::from_str(&s).unwrap();
        assert_eq!(back, r);
    }
}
