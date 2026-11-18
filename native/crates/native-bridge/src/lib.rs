#![cfg_attr(not(unix), allow(unused_imports, dead_code))] // extract_impl is Unix-only
//! JNI export surface of the SpatialDesktop native bridge.
//!
//! Symbol names MUST match the Kotlin full-qualified names exactly
//! (`com.zkwz.spatialstudio.NativeBridge`). Any rename requires updating the
//! Kotlin declaration in the same change. Contract single source:
//! `protocol/control-schema/v1.md`.

use std::sync::atomic::{AtomicBool, Ordering};

use jni::objects::{JObject, JString};
use jni::sys::{jint, jlong, jstring};
use jni::JNIEnv;
use serde_json::json;

mod compositor_jni;
mod image_jni;
mod logging;
/// Initializes the native tracing bridge: logcat (INFO+) + rolling JSONL.
/// Idempotent. `minLevel`: "debug" | "info" (release passes "info").
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeInitLogging(
    env: JNIEnv,
    _this: JObject,
    logs_dir: JString,
    min_level: JString,
) {
    logging::jni_init_logging(env, &logs_dir, &min_level);
}

/// Returns an opaque version string: `spatial_native=<ver> runtime_ipc=<ver>
/// ipc_version=<n> rustc=<rustc --version>`. Never parsed for control flow.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeVersion(
    env: JNIEnv,
    _this: JObject,
) -> jstring {
    let version = format!(
        "spatial_native={} runtime_ipc={} ipc_version={} rustc={}",
        env!("CARGO_PKG_VERSION"),
        runtime_ipc::CRATE_VERSION,
        runtime_ipc::RUNTIME_IPC_VERSION,
        env!("RUSTC_VERSION"),
    );
    match env.new_string(version) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// Reads Android's persistent override for phantom process monitoring.
#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeChildProcessLimitingEnabled(
    _env: JNIEnv,
    _this: JObject,
) -> jni::sys::jboolean {
    let key = c"persist.sys.fflag.override.settings_enable_monitor_phantom_procs";
    let mut value = [0 as libc::c_char; libc::PROP_VALUE_MAX as usize];
    unsafe { libc::__system_property_get(key.as_ptr(), value.as_mut_ptr()) };
    let value = unsafe { std::ffi::CStr::from_ptr(value.as_ptr()) }.to_bytes();
    if value.is_empty() {
        // On the target firmware this property is in system_prop. A missing override
        // uses the enabled default only when that area is readable.
        let area = c"/dev/__properties__/u:object_r:system_prop:s0";
        return u8::from(unsafe { libc::access(area.as_ptr(), libc::R_OK) } == 0);
    }
    u8::from(value.eq_ignore_ascii_case(b"true"))
}

/// Extracts a tar.zst rootfs asset (streamed from a borrowed fd) into
/// `destPath`. Progress is reported through `listener.onProgress(long,long,
/// String)`; cancellation is polled on `cancelFlag.get()` (AtomicBoolean)
/// from the progress callback (fires every >=32 MiB or >=250 ms, plus one
/// final tick). Returns a JSON result string:
///   {"ok":true,"wroteBytes":N,"entryCount":N,"problems":[...]}
///   {"ok":false,"canceled":true}
///   {"ok":false,"errorCode":-4002,"detail":"..."}
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeExtractRootfs(
    mut env: JNIEnv,
    _this: JObject,
    fd: jint,
    start_offset: jlong,
    dest_path: JString,
    expected_total: jlong,
    listener: JObject,
    cancel_flag: JObject,
) -> jstring {
    match extract_impl(
        &mut env,
        fd,
        start_offset,
        &dest_path,
        expected_total,
        &listener,
        &cancel_flag,
    ) {
        Ok(stats) => {
            let payload = json!({
                "ok": true,
                "canceled": false,
                "wroteBytes": stats.wrote_bytes,
                "entryCount": stats.entry_count,
                "problems": stats.problems,
                "degradedCopies": stats.degraded_copies,
            });
            to_jstring(&env, &payload.to_string())
        }
        Err(ExtractError::Canceled) => to_jstring(&env, r#"{"ok":false,"canceled":true}"#),
        Err(ExtractError::Io(detail)) => {
            let payload =
                json!({ "ok": false, "canceled": false, "errorCode": -4002, "detail": detail });
            to_jstring(&env, &payload.to_string())
        }
    }
}

enum ExtractError {
    Io(String),
    Canceled,
}

fn to_jstring(env: &JNIEnv, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(j) => j.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn kotlin_canceled(
    env: &mut JNIEnv,
    cancel_flag: &JObject,
    get_id: jni::objects::JMethodID,
) -> bool {
    unsafe {
        env.call_method_unchecked(
            cancel_flag,
            get_id,
            jni::signature::ReturnType::Primitive(jni::signature::Primitive::Boolean),
            &[],
        )
    }
    .ok()
    .and_then(|v| v.z().ok())
    .unwrap_or(false)
}

#[cfg(unix)]
fn extract_impl(
    env: &mut JNIEnv,
    fd: jint,
    start_offset: jlong,
    dest_path: &JString,
    expected_total: jlong,
    listener: &JObject,
    cancel_flag: &JObject,
) -> Result<rootfs_extract::ExtractStats, ExtractError> {
    use rootfs_extract::ExtractError as RootfsError;

    if start_offset > 0 {
        unsafe {
            libc::lseek(
                fd as std::os::unix::io::RawFd,
                start_offset as libc::off_t,
                libc::SEEK_SET,
            )
        };
    }

    let dest: String = env
        .get_string(dest_path)
        .map_err(|e| ExtractError::Io(format!("dest path: {e}")))?
        .into();
    let dest = std::path::PathBuf::from(dest);

    let listener_class = env
        .get_object_class(listener)
        .map_err(|e| ExtractError::Io(format!("listener class: {e}")))?;
    let on_progress = env
        .get_method_id(&listener_class, "onProgress", "(JJLjava/lang/String;)V")
        .map_err(|e| ExtractError::Io(format!("listener method: {e}")))?;

    let cancel_class = env
        .get_object_class(cancel_flag)
        .map_err(|e| ExtractError::Io(format!("cancel class: {e}")))?;
    let cancel_get = env
        .get_method_id(&cancel_class, "get", "()Z")
        .map_err(|e| ExtractError::Io(format!("cancel method: {e}")))?;

    // The extractor checks this flag every chunk; the JNI progress callback
    // (>=32 MiB or >=250 ms apart) keeps it in sync with the Kotlin
    // AtomicBoolean, so a UI cancel propagates within <=250 ms.
    let cancel = AtomicBool::new(false);
    let mut progress_cb = |bytes: u64, total: u64, name: &str| {
        cancel.store(
            kotlin_canceled(env, cancel_flag, cancel_get),
            Ordering::Relaxed,
        );
        if env
            .is_same_object(listener, JObject::null())
            .unwrap_or(true)
        {
            return;
        }
        let name_j = env
            .new_string(name)
            .unwrap_or_else(|_| JString::from(env.new_string("").unwrap()));
        let obj: JObject = name_j.into();
        let raw = obj.as_raw();
        let args: [jni::sys::jvalue; 3] = [
            jni::sys::jvalue { j: bytes as i64 },
            jni::sys::jvalue { j: total as i64 },
            jni::sys::jvalue { l: raw },
        ];
        let _ = unsafe {
            env.call_method_unchecked(
                listener,
                on_progress,
                jni::signature::ReturnType::Primitive(jni::signature::Primitive::Void),
                &args,
            )
        };
    };

    // diagnostics: peek the first 4 bytes so a wrong-position fd is visible
    let mut magic = [0u8; 4];
    let magic_read = unsafe {
        libc::read(
            fd as std::os::unix::io::RawFd,
            magic.as_mut_ptr() as *mut libc::c_void,
            4,
        )
    };
    if magic_read == 4 {
        unsafe { libc::lseek(fd as std::os::unix::io::RawFd, -4, libc::SEEK_CUR) };
    }
    let magic_hex: String = magic.iter().map(|b| format!("{b:02x}")).collect();

    let result = unsafe {
        rootfs_extract::extract_fd(
            fd as std::os::unix::io::RawFd,
            &dest,
            if expected_total > 0 {
                Some(expected_total as u64)
            } else {
                None
            },
            &mut progress_cb,
            &cancel,
        )
    };
    // fold the final Kotlin flag: a cancel that landed after the last chunk
    // still wins over a just-completed extraction
    let kotlin_canceled = kotlin_canceled(env, cancel_flag, cancel_get);

    match result {
        Ok(_) if kotlin_canceled => Err(ExtractError::Canceled),
        Ok(stats) => Ok(stats),
        Err(RootfsError::Canceled) => Err(ExtractError::Canceled),
        Err(RootfsError::Io(s)) => Err(ExtractError::Io(format!("magic={magic_hex} {s}"))),
        Err(RootfsError::UnsafePath(s)) | Err(RootfsError::UnsafeLink(s)) => {
            // malicious/unsafe archive: fatal, surfaced to the Kotlin layer as
            // a rootfs install failure with the offending path in the detail
            Err(ExtractError::Io(format!("magic={magic_hex} {s}")))
        }
    }
}

#[cfg(not(unix))]
fn extract_impl(
    _env: &mut JNIEnv,
    _fd: jint,
    _start_offset: jlong,
    _dest_path: &JString,
    _expected_total: jlong,
    _listener: &JObject,
    _cancel_flag: &JObject,
) -> Result<rootfs_extract::ExtractStats, ExtractError> {
    Err(ExtractError::Io(
        "rootfs extraction requires unix (Android)".into(),
    ))
}
