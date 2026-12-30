#![cfg_attr(not(unix), allow(unused_imports, dead_code))] // extract_impl is Unix-only
//! JNI export surface of the SpatialDesktop native bridge.
//!
//! Symbol names MUST match the Kotlin full-qualified names exactly
//! (`com.zkwz.spatialstudio.NativeBridge`). Any rename requires updating the
//! Kotlin declaration in the same change. Contract single source:
//! `protocol/control-schema/v1.md`.

use jni::errors::LogErrorAndDefault;
use jni::objects::{JObject, JString};
use jni::sys::{jint, jlong, jstring};
use jni::{jni_sig, jni_str, Env, EnvUnowned};
use rootfs_extract::{ExtractError, ExtractEvent};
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

/// Streams a rootfs or patch from a borrowed fd into `destPath`. Poll the
/// supplied BooleanSupplier directly, independently of the rate-limited
/// onProgress(long, long, String) notifications. Returns a JSON result:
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
    cancel: JObject,
) -> jstring {
    with_caller_env(env, |env| {
        let payload = match extract_impl(
            env,
            fd,
            start_offset,
            &dest_path,
            expected_total,
            &listener,
            &cancel,
        ) {
            Ok(stats) => json!({
                "ok": true,
                "canceled": false,
                "wroteBytes": stats.wrote_bytes,
                "entryCount": stats.entry_count,
                "problems": stats.problems,
                "degradedCopies": stats.degraded_copies,
            }),
            Err(_) if env.exception_check() => return Ok(std::ptr::null_mut()),
            Err(ExtractError::Canceled) => {
                return JString::from_jni_str(env, jni_str!(r#"{"ok":false,"canceled":true}"#))
                    .map(JString::into_raw);
            }
            Err(
                ExtractError::Io(detail)
                | ExtractError::UnsafePath(detail)
                | ExtractError::UnsafeLink(detail),
            ) => {
                json!({ "ok": false, "canceled": false, "errorCode": -4002, "detail": detail })
            }
        };
        env.new_string(payload.to_string()).map(JString::into_raw)
    })
}

#[cfg(unix)]
fn extract_impl(
    env: &mut Env,
    fd: jint,
    start_offset: jlong,
    dest_path: &JString,
    expected_total: jlong,
    listener: &JObject,
    cancel: &JObject,
) -> Result<rootfs_extract::ExtractStats, ExtractError> {
    use std::os::fd::BorrowedFd;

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
        .get_object_class(cancel)
        .map_err(|e| ExtractError::Io(format!("cancel class: {e}")))?;
    let cancel_get = env
        .get_method_id(&cancel_class, jni_str!("getAsBoolean"), jni_sig!("()Z"))
        .map_err(|e| ExtractError::Io(format!("cancel method: {e}")))?;

    // SAFETY: Kotlin owns the ParcelFileDescriptor throughout this synchronous
    // call. Only this extraction reads or seeks it.
    let borrowed = unsafe { BorrowedFd::borrow_raw(fd) };
    rootfs_extract::extract_fd(
        borrowed,
        start_offset.max(0) as u64,
        &dest,
        (expected_total > 0).then_some(expected_total as u64),
        &mut |event| {
            use jni::signature::{Primitive, ReturnType};

            let callback_error = |e| ExtractError::Io(format!("extract callback: {e}"));
            match event {
                ExtractEvent::CheckCancel => {
                    // SAFETY: cached on this live supplier above, ()Z.
                    let canceled = unsafe {
                        env.call_method_unchecked(
                            cancel,
                            cancel_get,
                            ReturnType::Primitive(Primitive::Boolean),
                            &[],
                        )
                    }
                    .and_then(|value| value.z())
                    .map_err(callback_error)?;
                    if canceled {
                        return Err(ExtractError::Canceled);
                    }
                }
                ExtractEvent::Progress {
                    written,
                    total,
                    entry,
                } => {
                    let name = env.new_string(entry).map_err(callback_error)?;
                    let args = [
                        jni::sys::jvalue { j: written as i64 },
                        jni::sys::jvalue { j: total as i64 },
                        jni::sys::jvalue { l: name.as_raw() },
                    ];
                    // SAFETY: on_progress was resolved on this listener with
                    // (JJLjava/lang/String;)V. `name` lives through the call.
                    let result = unsafe {
                        env.call_method_unchecked(
                            listener,
                            on_progress,
                            ReturnType::Primitive(Primitive::Void),
                            &args,
                        )
                    };
                    env.delete_local_ref(name);
                    result.map_err(callback_error)?;
                }
            }
            Ok(())
        },
    )
}

#[cfg(not(unix))]
fn extract_impl(
    _env: &mut Env,
    _fd: jint,
    _start_offset: jlong,
    _dest_path: &JString,
    _expected_total: jlong,
    _listener: &JObject,
    _cancel: &JObject,
) -> Result<rootfs_extract::ExtractStats, ExtractError> {
    Err(ExtractError::Io(
        "rootfs extraction requires unix (Android)".into(),
    ))
}
