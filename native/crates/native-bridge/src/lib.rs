#![cfg_attr(not(unix), allow(unused_imports, dead_code))] // extract_impl is Unix-only
//! JNI export surface of the SpatialDesktop native bridge.
//!
//! Symbol names MUST match the Kotlin full-qualified names exactly
//! (`com.zkwz.spatialstudio.NativeBridge`). Any rename requires updating the
//! Kotlin declaration in the same change. Contract single source:
//! `protocol/control-schema/v1.md`.

use std::sync::atomic::{AtomicBool, Ordering};

use jni::errors::LogErrorAndDefault;
use jni::ids::JMethodID;
use jni::objects::{JObject, JString};
use jni::sys::{jint, jlong, jstring};
use jni::{jni_sig, jni_str, Env, EnvUnowned};
use serde_json::json;

mod compositor_jni;
mod image_jni;
mod logging;

/// Downcalls borrow the JVM's current frame. Preserve pending Java exceptions
/// and the existing null/false/zero results for JNI failures. Calls with a
/// different failure sentinel (e.g. an FD) return an Option from the closure.
fn with_caller_env<'local, T: Default>(
    mut caller: EnvUnowned<'local>,
    f: impl FnOnce(&mut Env<'local>) -> jni::errors::Result<T>,
) -> T {
    caller.with_env(f).resolve::<LogErrorAndDefault>()
}

/// Initializes the native tracing bridge: logcat (INFO+) + rolling JSONL.
/// Idempotent. `minLevel`: "debug" | "info" (release passes "info").
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeInitLogging(
    env: EnvUnowned,
    _this: JObject,
    logs_dir: JString,
    min_level: JString,
) {
    with_caller_env(env, |env| logging::jni_init_logging(env, &logs_dir, &min_level));
}

/// Returns an opaque version string: `spatial_native=<ver> runtime_ipc=<ver>
/// ipc_version=<n> rustc=<rustc --version>`. Never parsed for control flow.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeVersion(
    env: EnvUnowned,
    _this: JObject,
) -> jstring {
    let version = format!(
        "spatial_native={} runtime_ipc={} ipc_version={} rustc={}",
        env!("CARGO_PKG_VERSION"),
        runtime_ipc::CRATE_VERSION,
        runtime_ipc::RUNTIME_IPC_VERSION,
        env!("RUSTC_VERSION"),
    );
    with_caller_env(env, |env| env.new_string(version).map(JString::into_raw))
}

/// Reads Android's persistent override for phantom process monitoring.
#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_NativeBridge_nativeChildProcessLimitingEnabled(
    _env: EnvUnowned,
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
        return unsafe { libc::access(area.as_ptr(), libc::R_OK) } == 0;
    }
    value.eq_ignore_ascii_case(b"true")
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
    env: EnvUnowned,
    _this: JObject,
    fd: jint,
    start_offset: jlong,
    dest_path: JString,
    expected_total: jlong,
    listener: JObject,
    cancel_flag: JObject,
) -> jstring {
    with_caller_env(env, |env| {
        let payload = match extract_impl(
            env,
            fd,
            start_offset,
            &dest_path,
            expected_total,
            &listener,
            &cancel_flag,
        ) {
            Ok(stats) => json!({
                "ok": true,
                "canceled": false,
                "wroteBytes": stats.wrote_bytes,
                "entryCount": stats.entry_count,
                "problems": stats.problems,
                "degradedCopies": stats.degraded_copies,
            }),
            Err(ExtractError::Canceled) => {
                return JString::from_jni_str(env, jni_str!(r#"{"ok":false,"canceled":true}"#))
                    .map(JString::into_raw);
            }
            Err(ExtractError::Io(detail)) => {
                json!({ "ok": false, "canceled": false, "errorCode": -4002, "detail": detail })
            }
        };
        env.new_string(payload.to_string()).map(JString::into_raw)
    })
}

enum ExtractError {
    Io(String),
    Canceled,
}

fn kotlin_canceled(env: &mut Env, cancel_flag: &JObject, get_id: JMethodID) -> bool {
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
    env: &mut Env,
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

    let dest = dest_path
        .try_to_string(env)
        .map_err(|e| ExtractError::Io(format!("dest path: {e}")))?;
    let dest = std::path::PathBuf::from(dest);

    let listener_class = env
        .get_object_class(listener)
        .map_err(|e| ExtractError::Io(format!("listener class: {e}")))?;
    let on_progress = env
        .get_method_id(
            &listener_class,
            jni_str!("onProgress"),
            jni_sig!("(JJLjava/lang/String;)V"),
        )
        .map_err(|e| ExtractError::Io(format!("listener method: {e}")))?;

    let cancel_class = env
        .get_object_class(cancel_flag)
        .map_err(|e| ExtractError::Io(format!("cancel class: {e}")))?;
    let cancel_get = env
        .get_method_id(&cancel_class, jni_str!("get"), jni_sig!("()Z"))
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
        let Ok(name_j) = env
            .new_string(name)
            .or_else(|_| JString::from_jni_str(env, jni_str!("")))
        else {
            return;
        };
        let args: [jni::sys::jvalue; 3] = [
            jni::sys::jvalue { j: bytes as i64 },
            jni::sys::jvalue { j: total as i64 },
            jni::sys::jvalue { l: name_j.as_raw() },
        ];
        let _ = unsafe {
            env.call_method_unchecked(
                listener,
                on_progress,
                jni::signature::ReturnType::Primitive(jni::signature::Primitive::Void),
                &args,
            )
        };
        // All progress callbacks share the extraction downcall's local frame.
        env.delete_local_ref(name_j);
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
    _env: &mut Env,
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
