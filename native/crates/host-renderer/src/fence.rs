//! Acquire-fence bridge for guest dmabuf buffers.
//!
//! Smithay has no implicit-fence wait for dmabuf (no EXPORT_SYNC_FILE or
//! DMA_BUF_IOCTL_SYNC anywhere), and its explicit-sync module requires a DRM
//! device fd that Android SELinux denies. This module implements the only
//! viable path: export the dmabuf's implicit acquire fence to a sync_file fd
//! and insert it into the host EGL command stream via
//! `EGL_ANDROID_native_fence_sync` + `eglWaitSyncKHR` (GPU-side wait, no CPU
//! stall).
//!
//! Direct import may rely on implicit fences. A separate Vulkan transfer
//! must instead defer sampling until its own fence signals if EGL cannot wait.
use std::os::fd::{AsRawFd, FromRawFd, IntoRawFd, OwnedFd};

use smithay::backend::allocator::dmabuf::Dmabuf;
use smithay::backend::egl::ffi;

use tracing::debug;

use crate::dmabuf_sync::{DmaBufExportSyncFile, DMA_BUF_IOCTL_EXPORT_SYNC_FILE};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AcquireMode {
    /// eglCreateSyncKHR(NATIVE_FENCE_FD) + eglWaitSyncKHR inserted.
    EglWaitSync,
    /// Wait skipped; rely on the kernel's implicit fencing at import.
    KernelImplicit,
    /// Native fence sync extension unavailable (never attempted).
    Unavailable,
}

#[derive(Debug, Clone, Copy)]
pub struct DmabufAcquire {
    pub mode: AcquireMode,
    pub export_ok: bool,
}

/// Insert an acquire-fence wait for `dmabuf` into the host EGL stream.
///
/// Requires the context to be current. `display` is the raw EGLDisplay
/// handle; `native_fence_ok` gates the EGL fence path
/// (`EGL_ANDROID_native_fence_sync` + `EGL_KHR_fence_sync`).
pub fn acquire_wait(
    display: ffi::egl::types::EGLDisplay,
    dmabuf: &Dmabuf,
    native_fence_ok: bool,
) -> DmabufAcquire {
    if !native_fence_ok {
        return DmabufAcquire {
            mode: AcquireMode::Unavailable,
            export_ok: false,
        };
    }
    let Some(plane0) = dmabuf.handles().next() else {
        debug!(name: "dmabuf_acquire", result = "no_planes");
        return DmabufAcquire {
            mode: AcquireMode::KernelImplicit,
            export_ok: false,
        };
    };
    let mut exp = DmaBufExportSyncFile::read_write();
    // SAFETY: plane0 is a live fd for the call; exp is a valid local struct.
    let rc = unsafe {
        libc::ioctl(
            plane0.as_raw_fd(),
            DMA_BUF_IOCTL_EXPORT_SYNC_FILE as _,
            &mut exp as *mut DmaBufExportSyncFile,
        )
    };
    if rc != 0 || exp.fd < 0 {
        debug!(
            name: "dmabuf_acquire",
            result = "export_failed",
            errno = std::io::Error::last_os_error().raw_os_error().unwrap_or(0),
        );
        return DmabufAcquire {
            mode: AcquireMode::KernelImplicit,
            export_ok: false,
        };
    }
    // SAFETY: EXPORT_SYNC_FILE returned a fresh sync_file descriptor.
    wait_native_fd(display, unsafe { OwnedFd::from_raw_fd(exp.fd) })
}

/// Consume an exported sync_file, including on EGL import failure.
pub(crate) fn wait_native_fd(display: ffi::egl::types::EGLDisplay, fd: OwnedFd) -> DmabufAcquire {
    // EGL_ANDROID_native_fence_sync issue 2: passing the fd transfers
    // ownership, not just creating a valid sync. It may already be reused
    // by another thread when eglCreateSyncKHR reports failure.
    let attribs: [ffi::egl::types::EGLint; 3] = [
        ffi::egl::SYNC_NATIVE_FENCE_FD_ANDROID as ffi::egl::types::EGLint,
        fd.into_raw_fd(),
        ffi::egl::NONE as ffi::egl::types::EGLint,
    ];
    // SAFETY: display handle from the loaded system libEGL; attribs is a
    // NONE-terminated attribute list valid for the call duration.
    let sync = unsafe {
        ffi::egl::CreateSyncKHR(
            display,
            ffi::egl::SYNC_NATIVE_FENCE_ANDROID,
            attribs.as_ptr(),
        )
    };
    if sync.is_null() {
        debug!(name: "dmabuf_acquire", result = "create_sync_failed");
        return DmabufAcquire {
            mode: AcquireMode::KernelImplicit,
            export_ok: false,
        };
    }
    // GPU-side wait: inserts the fence into the current command stream.
    // SAFETY: sync is a live EGLSync from CreateSyncKHR.
    let wait_ok = unsafe { ffi::egl::WaitSync(display, sync as ffi::egl::types::EGLSync, 0) != 0 };
    // SAFETY: sync is a live EGLSync; destroyed exactly once.
    unsafe {
        ffi::egl::DestroySyncKHR(display, sync);
    }
    if !wait_ok {
        debug!(name: "dmabuf_acquire", result = "wait_failed");
        return DmabufAcquire {
            mode: AcquireMode::KernelImplicit,
            export_ok: true,
        };
    }
    DmabufAcquire {
        mode: AcquireMode::EglWaitSync,
        export_ok: true,
    }
}
