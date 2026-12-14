//! KGSL device probe (Android target only).
//!
//! Device facts (docs/research/device-validation-*.md): release untrusted_app
//! can open `/dev/kgsl-3d0` and run `KGSL_IOCTL_DEVICE_GETPROPERTY`
//! (chip_id baseline 0x44050a31, Adreno A8xx); `/dev/dri` render nodes are
//! SELinux-denied (EACCES) - KGSL is the only GPU device path.
//!
//! Non-Android targets return a neutral "not available" result so the crate
//! stays unit-testable on host platforms.

/// KGSL_IOCTL_DEVICE_GETPROPERTY = _IOWR(KGSL_IOC_TYPE, 0x2, struct
/// kgsl_device_getproperty); KGSL_IOC_TYPE = 0x09.
const KGSL_IOCTL_DEVICE_GETPROPERTY: libc::c_ulong = 0xC0180902;
/// KGSL_PROP_DEVICE_INFO = 0x1 (struct kgsl_devinfo).
const KGSL_PROP_DEVICE_INFO: u32 = 0x1;

#[derive(Debug, Clone, Copy, Default)]
pub struct KgslProbe {
    pub opened: bool,
    /// kgsl_devinfo.chip_id (0x44050a31 on the target device).
    pub chip_id: u32,
}

#[repr(C)]
#[derive(Clone, Copy, Default)]
struct KgslDevinfo {
    device_id: u32,
    chip_id: u32,
    mmu_enabled: u32,
    gmem_gpubaseaddr: u32,
    gmem_sizebytes: u32,
}

#[repr(C)]
#[derive(Clone, Copy)]
struct KgslDeviceGetproperty {
    type_: u32,
    value: *mut std::ffi::c_void,
    sizebytes: u32,
    _padding: u32,
}

#[cfg(target_os = "android")]
pub fn kgsl_probe() -> KgslProbe {
    let path = match std::ffi::CString::new("/dev/kgsl-3d0") {
        Ok(p) => p,
        Err(_) => return KgslProbe::default(),
    };
    // SAFETY: plain open of a literal path; fd checked before use.
    let fd = unsafe { libc::open(path.as_ptr(), libc::O_RDONLY | libc::O_CLOEXEC) };
    if fd < 0 {
        return KgslProbe::default();
    }
    let mut info = KgslDevinfo::default();
    let mut req = KgslDeviceGetproperty {
        type_: KGSL_PROP_DEVICE_INFO,
        value: &mut info as *mut KgslDevinfo as *mut std::ffi::c_void,
        sizebytes: std::mem::size_of::<KgslDevinfo>() as u32,
        _padding: 0,
    };
    // SAFETY: fd is open; req/value point to valid local memory sized by
    // sizebytes (the kernel copies min(sizebytes, sizeof(kgsl_devinfo))).
    let rc = unsafe { libc::ioctl(fd, KGSL_IOCTL_DEVICE_GETPROPERTY as _, &mut req) };
    // SAFETY: fd was opened above and is closed exactly once.
    unsafe { libc::close(fd) };
    if rc != 0 {
        return KgslProbe {
            opened: true,
            chip_id: 0,
        };
    }
    KgslProbe {
        opened: true,
        chip_id: info.chip_id,
    }
}

#[cfg(not(target_os = "android"))]
pub fn kgsl_probe() -> KgslProbe {
    KgslProbe::default()
}

/// dev_t of /dev/kgsl-3d0 (stat st_rdev); 0 when unavailable. Used as the
/// dmabuf feedback main_device (device the imported buffers live on).
#[cfg(target_os = "android")]
pub fn kgsl_device_number() -> libc::dev_t {
    let path = match std::ffi::CString::new("/dev/kgsl-3d0") {
        Ok(p) => p,
        Err(_) => return 0,
    };
    let mut st: libc::stat = unsafe { std::mem::zeroed() };
    // SAFETY: st is valid writable memory for the call.
    let rc = unsafe { libc::stat(path.as_ptr(), &mut st) };
    if rc != 0 {
        return 0;
    }
    st.st_rdev
}

#[cfg(not(target_os = "android"))]
pub fn kgsl_device_number() -> libc::dev_t {
    0
}
