//! buffer-bridge: buffer-path classification, capability report and fallback
//! policy for the guest-GPU -> host-renderer bridge.
//!
//! Pure types and policy only. This crate MUST NOT depend on smithay or hold
//! any EGL/GL context: mechanical import and rendering live in host-renderer;
//! protocol globals and feedback live in wayland-core. Keeping this crate
//! dependency-free keeps the policy unit-testable on host platforms.
//!
//! Path levels:
//! - L0: wl_shm, CPU upload to GL texture (existing path).
//! - L1: linear dmabuf with CPU mmap -> GL upload (Phase 4.1: implemented in
//!   host-renderer; the L1 format set lives here as `linear_l1_formats()`).
//! - L2: dmabuf imported as EGLImage, zero CPU pixel copy.

use serde::{Deserialize, Serialize};

/// Buffer path level.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum BufferPath {
    L0,
    L1,
    L2,
}

/// Why a surface ended up on its path.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum FallbackReason {
    /// dmabuf EGLImage import succeeded (L2).
    DirectImportOk,
    /// EGLImage import failed at buffer creation (client falls back to shm).
    DmabufImportFailed,
    /// Host EGL has no dmabuf import extension: global not advertised.
    NoImportExtension,
    /// Client never used the dmabuf global (legitimate L0).
    ClientFellBackToShm,
    /// Acquire-fence wait unavailable (recorded; not a downgrade).
    FenceUnavailable,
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

    pub fn to_tuple(self) -> (u32, u64) {
        (self.fourcc, self.modifier)
    }

    pub fn from_tuple(t: (u32, u64)) -> Self {
        Self::new(t.0, t.1)
    }
}

/// GPU capability report, produced at host EGL/KGSL init and whenever the
/// capability changes. Emitted as the `gpu_capability` event and packaged
/// verbatim into diagnostics exports.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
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

impl Default for GpuCapabilityReport {
    fn default() -> Self {
        Self {
            kgsl_open: false,
            kgsl_chip_id: 0,
            egl_extensions: Vec::new(),
            import_formats: Vec::new(),
            cpu_mappable_formats: Vec::new(),
            native_fence_sync: false,
            dmabuf_global_advertised: false,
            main_device: 0,
        }
    }
}

/// The Phase 4.1 L1 set: single-plane LINEAR ARGB/XRGB + ABGR/XBGR.
/// Mesa WSI maps B8G8R8A8 surfaces onto XBGR buffers without a swizzle;
/// advertising both families lets clients pick the byte-consistent fourcc.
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

/// Pure per-surface path decision.
///
/// `imported_ok` = the dmabuf EGLImage import succeeded at creation.
/// `reason_if_failed` is authoritative when `imported_ok` is false; the
/// `DirectImportOk` + `!imported_ok` combination is treated as success
/// (caller bug, resolved deterministically).
pub fn choose_path(
    imported_ok: bool,
    reason_if_failed: FallbackReason,
) -> (BufferPath, FallbackReason) {
    if imported_ok {
        return (BufferPath::L2, FallbackReason::DirectImportOk);
    }
    match reason_if_failed {
        FallbackReason::DirectImportOk => (BufferPath::L2, FallbackReason::DirectImportOk),
        FallbackReason::DmabufImportFailed => (BufferPath::L1, FallbackReason::DmabufImportFailed),
        FallbackReason::NoImportExtension => (BufferPath::L0, FallbackReason::NoImportExtension),
        FallbackReason::ClientFellBackToShm => {
            (BufferPath::L0, FallbackReason::ClientFellBackToShm)
        }
        FallbackReason::FenceUnavailable => (BufferPath::L2, FallbackReason::FenceUnavailable),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn choose_path_success_is_l2() {
        assert_eq!(
            choose_path(true, FallbackReason::FenceUnavailable),
            (BufferPath::L2, FallbackReason::DirectImportOk)
        );
    }

    #[test]
    fn choose_path_truth_table() {
        let cases = [
            (
                false,
                FallbackReason::DirectImportOk,
                BufferPath::L2,
                FallbackReason::DirectImportOk,
            ),
            (
                false,
                FallbackReason::DmabufImportFailed,
                BufferPath::L1,
                FallbackReason::DmabufImportFailed,
            ),
            (
                false,
                FallbackReason::NoImportExtension,
                BufferPath::L0,
                FallbackReason::NoImportExtension,
            ),
            (
                false,
                FallbackReason::ClientFellBackToShm,
                BufferPath::L0,
                FallbackReason::ClientFellBackToShm,
            ),
            (
                false,
                FallbackReason::FenceUnavailable,
                BufferPath::L2,
                FallbackReason::FenceUnavailable,
            ),
        ];
        for (imported, reason, want_path, want_reason) in cases {
            let (path, got_reason) = choose_path(imported, reason);
            assert_eq!(path, want_path, "reason={reason:?}");
            assert_eq!(got_reason, want_reason, "reason={reason:?}");
        }
    }

    #[test]
    fn format_info_tuple_roundtrip() {
        let f = FormatInfo::new(0x34325241, 0x00ffffff00000001);
        let t = f.to_tuple();
        assert_eq!(t, (0x34325241, 0x00ffffff00000001));
        assert_eq!(FormatInfo::from_tuple(t), f);
    }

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
