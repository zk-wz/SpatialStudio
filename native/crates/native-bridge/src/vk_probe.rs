//! Host Vulkan dma-buf import probe (Phase 4.1): JNI wrapper around the C
//! probe in `vk_host_probe.c`. Android-only: the C file is only compiled for
//! the android target, so the extern symbol must not be referenced elsewhere.
//!
//! The probe answers one question with device evidence: can the ANDROID
//! vendor Vulkan driver import a raw dma-buf (LINEAR modifier) as an image,
//! write to it on the GPU and let the host CPU read the result back? A
//! successful real import is the precondition for a Vulkan L2 backend; the
//! EGL importer absence (§B of device-validation-phase4) does not imply the
//! Vulkan importer absence.

#![cfg(target_os = "android")]

use jni::objects::JObject;
use jni::sys::jstring;
use jni::JNIEnv;

/// Mirrors `VkHostProbeResult` in vk_host_probe.c (POD, fixed arrays).
#[repr(C)]
#[derive(Clone, Copy)]
struct VkHostProbeResult {
    ok: i32,
    loader_error: [u8; 256],
    instance_api_version: u32,
    physical_device_count: u32,
    device_name: [u8; 256],
    device_api_version: u32,
    driver_version: u32,
    vendor_id: u32,
    device_id: u32,
    device_type: [u8; 64],
    instance_ext_surface: i32,
    instance_ext_android_surface: i32,
    dev_ext_external_memory_fd: i32,
    dev_ext_external_memory_dma_buf: i32,
    dev_ext_image_drm_format_modifier: i32,
    dev_ext_external_semaphore_fd: i32,
    dev_ext_swapchain: i32,
    fmt_rgba8_linear: i32,
    fmt_rgba8_optimal: i32,
    fmt_rgba8_mod_count: i32,
    fmt_rgba8_mods: [u64; 32],
    fmt_bgra8_linear: i32,
    fmt_bgra8_optimal: i32,
    fmt_bgra8_mod_count: i32,
    fmt_bgra8_mods: [u64; 32],
    import_query_rgba8_linear: i32,
    import_query_bgra8_linear: i32,
    dma_heap_open_ok: i32,
    dma_heap_alloc_ok: i32,
    import_attempted: i32,
    import_result: i32,
    import_error: [u8; 256],
    readback_hash: u64,
    expected_hash: u64,
    readback_ok: i32,
    opaque_attempted: i32,
    opaque_result: i32,
    opaque_error: [u8; 256],
    opaque_image_readback_ok: i32,
    opaque_image_hash: u64,
    opaque_image_expected_hash: u64,
    opaque_gpu_clear_ok: i32,
    opaque_gpu_clear_hash: u64,
    opaque_gpu_clear_expected_hash: u64,
    sync_export_result: i32,
    probe_ms: u32,
}

extern "C" {
    fn vk_host_probe_run(out: *mut VkHostProbeResult) -> i32;
}

fn cstr(bytes: &[u8]) -> String {
    let end = bytes.iter().position(|&b| b == 0).unwrap_or(bytes.len());
    String::from_utf8_lossy(&bytes[..end]).into_owned()
}

fn vk_result_name(code: i32) -> &'static str {
    match code {
        0 => "VK_SUCCESS",
        1 => "VK_NOT_READY",
        -1 => "VK_ERROR_OUT_OF_HOST_MEMORY",
        -2 => "VK_ERROR_OUT_OF_DEVICE_MEMORY",
        -3 => "VK_ERROR_INITIALIZATION_FAILED",
        -4 => "VK_ERROR_DEVICE_LOST",
        -5 => "VK_ERROR_MEMORY_MAP_FAILED",
        -6 => "VK_ERROR_LAYER_NOT_PRESENT",
        -7 => "VK_ERROR_EXTENSION_NOT_PRESENT",
        -8 => "VK_ERROR_FEATURE_NOT_PRESENT",
        -9 => "VK_ERROR_INCOMPATIBLE_DRIVER",
        -10 => "VK_ERROR_TOO_MANY_OBJECTS",
        -11 => "VK_ERROR_FORMAT_NOT_SUPPORTED",
        -12 => "VK_ERROR_FRAGMENTED_POOL",
        -13 => "VK_ERROR_UNKNOWN",
        _ => "VK_ERROR_OTHER",
    }
}

/// JNI entry: runs the one-shot host Vulkan probe and returns a JSON report.
/// Returns NULL only on JNI allocation failure (the probe itself cannot
/// fail at the process level).
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeHostVkProbe(
    env: JNIEnv,
    _this: JObject,
) -> jstring {
    // SAFETY: POD struct; the C probe memset()s it before writing fields.
    let mut r: VkHostProbeResult = unsafe { std::mem::zeroed() };
    // SAFETY: out pointer valid for the call duration; C never retains it.
    unsafe { vk_host_probe_run(&mut r) };
    let json = serde_json::json!({
        "ok": r.ok != 0,
        "loaderError": cstr(&r.loader_error),
        "instanceApiVersion": r.instance_api_version,
        "physicalDeviceCount": r.physical_device_count,
        "deviceName": cstr(&r.device_name),
        "deviceApiVersion": r.device_api_version,
        "deviceType": cstr(&r.device_type),
        "instanceExt": {
            "surface": r.instance_ext_surface != 0,
            "androidSurface": r.instance_ext_android_surface != 0,
        },
        "deviceExt": {
            "externalMemoryFd": r.dev_ext_external_memory_fd != 0,
            "externalMemoryDmaBuf": r.dev_ext_external_memory_dma_buf != 0,
            "imageDrmFormatModifier": r.dev_ext_image_drm_format_modifier != 0,
            "externalSemaphoreFd": r.dev_ext_external_semaphore_fd != 0,
            "swapchain": r.dev_ext_swapchain != 0,
        },
        "formatRgba8": {
            "linearUsable": r.fmt_rgba8_linear != 0,
            "optimalUsable": r.fmt_rgba8_optimal != 0,
            "modifiers": r.fmt_rgba8_mods[..r.fmt_rgba8_mod_count.max(0) as usize].to_vec(),
        },
        "formatBgra8": {
            "linearUsable": r.fmt_bgra8_linear != 0,
            "optimalUsable": r.fmt_bgra8_optimal != 0,
            "modifiers": r.fmt_bgra8_mods[..r.fmt_bgra8_mod_count.max(0) as usize].to_vec(),
        },
        "importQuery": {
            "rgba8Linear": vk_result_name(r.import_query_rgba8_linear),
            "bgra8Linear": vk_result_name(r.import_query_bgra8_linear),
        },
        "dmaHeap": {
            "open": r.dma_heap_open_ok != 0,
            "alloc": r.dma_heap_alloc_ok != 0,
        },
        "importTest": {
            "attempted": r.import_attempted != 0,
            "result": vk_result_name(r.import_result),
            "error": cstr(&r.import_error),
            "readbackOk": r.readback_ok != 0,
            "hash": r.readback_hash,
            "expectedHash": r.expected_hash,
        },
        "opaqueImportTest": {
            "attempted": r.opaque_attempted != 0,
            "result": vk_result_name(r.opaque_result),
            "error": cstr(&r.opaque_error),
            "imageReadbackOk": r.opaque_image_readback_ok != 0,
            "imageHash": r.opaque_image_hash,
            "imageExpectedHash": r.opaque_image_expected_hash,
            "gpuClearToCpuOk": r.opaque_gpu_clear_ok != 0,
            "gpuClearHash": r.opaque_gpu_clear_hash,
            "gpuClearExpectedHash": r.opaque_gpu_clear_expected_hash,
        },
        "syncFdExport": if r.sync_export_result == 1 {
            "skipped".to_string()
        } else {
            vk_result_name(r.sync_export_result).to_string()
        },
        "probeMs": r.probe_ms,
    });
    let s = json.to_string();
    match env.new_string(s) {
        Ok(j) => j.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}
