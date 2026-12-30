//! JNI surface for the compositor (class
//! `com.zkwz.spatialstudio.compositor.CompositorNative`).
//!
//! Control downcalls (Kotlin → Rust) are non-blocking sends.
//! The IO-only toplevel observation is the bounded request/reply exception. Upcalls
//! (Rust → Kotlin) run on the compositor thread through a global reference to
//! the listener (Kotlin marshals to the main thread itself).

use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Condvar, Mutex, MutexGuard};

use crate::with_caller_env;
use jni::ids::JMethodID;
use jni::objects::{JByteArray, JClass, JFloatArray, JLongArray, JObject, JObjectArray, JString};
use jni::refs::{Global, Reference};
use jni::signature::{Primitive, ReturnType};
use jni::sys::{jboolean, jdouble, jfloat, jint, jlong, jstring};
use jni::{jni_sig, jni_str, Env, EnvUnowned, JValue, JavaVM};
use runtime_ipc::WindowId;
use serde_json::json;
use wayland_core::{CompositorCallbacks, CompositorConfig, CompositorSlot, ControlMsg, InputEvent, PointerAxisSource};

use host_renderer::SurfaceHandle;

type Slot = CompositorSlot<wayland_core::CompositorHandle>;
static COMPOSITOR: Mutex<Slot> = Mutex::new(CompositorSlot::Vacant);
static LIFECYCLE_CHANGED: Condvar = Condvar::new();
static STOP_TOKEN_SERIAL: AtomicU64 = AtomicU64::new(1);
static ACTIVE_STOP_TOKEN: AtomicU64 = AtomicU64::new(0);
static COMPOSITOR_GENERATION: AtomicU64 = AtomicU64::new(1);

fn compositor_lock() -> &'static Mutex<Slot> {
    &COMPOSITOR
}

/// Reuse the compositor thread's attachment until it exits. Each upcall gets
/// its own local frame, including error paths and reentrant Java callbacks.
fn with_env<T>(f: impl FnOnce(&mut Env) -> jni::errors::Result<T>) -> jni::errors::Result<T> {
    JavaVM::singleton()?.attach_current_thread(f)
}

/// No Java caller is waiting on this native thread to catch a listener
/// exception. Clear it before attempting any subsequent receipt.
fn post_receipt<T: Default>(f: impl FnOnce(&mut Env) -> jni::errors::Result<T>) -> T {
    with_env(|env| {
        let result = f(env);
        if result.is_err() && env.exception_check() {
            env.exception_clear();
        }
        result
    }).unwrap_or_else(|error| {
        tracing::warn!(name: "window_receipt_failed", detail = %error);
        T::default()
    })
}

/// The global reference keeps the listener and its cached method IDs live.
struct JniCompositorCallbacks {
    listener: Global<JObject<'static>>,
    on_window_request: JMethodID,
    on_window_surface_attach_failed: JMethodID,
    on_window_frame_submitted: JMethodID,
    on_window_resize_request: JMethodID,
    on_window_close: JMethodID,
    on_window_unmapped: JMethodID,
    on_window_minimize_request: JMethodID,
    on_close_escalated: JMethodID,
    on_fatal: JMethodID,
    on_window_parent_changed: JMethodID,
    on_window_presentation_changed: JMethodID,
    on_window_metadata_changed: JMethodID,
    on_window_rejected: JMethodID,
    on_ime_enable: JMethodID,
    on_ime_disable: JMethodID,
    on_ime_cursor: JMethodID,
    on_guest_copy: JMethodID,
    on_drag_started: JMethodID,
    on_drag_ended: JMethodID,
    on_drag_icon: JMethodID,
}

impl CompositorCallbacks for JniCompositorCallbacks {
    fn on_window_request(
        &self,
        window_id: String,
        app_id: String,
        pid: u32,
        parent_id: Option<String>,
        width: i32,
        height: i32,
        natural: (i32, i32),
        min_width: i32,
        min_height: i32,
        max_width: i32,
        max_height: i32,
        presentation_revision: u32,
        preparing: bool,
    ) -> Option<bool> {
        post_receipt(|env| {
            let wid = env.new_string(window_id)?;
            let aid = env.new_string(app_id)?;
            let wid_obj: JObject = wid.into();
            let aid_obj: JObject = aid.into();
            let parent_obj: JObject = match parent_id {
                Some(id) => {
                    let s = env.new_string(id)?;
                    s.into()
                }
                None => JObject::null(),
            };
            let args = [
                JValue::Object(&wid_obj).as_jni(),
                JValue::Object(&aid_obj).as_jni(),
                JValue::Int(pid as i32).as_jni(),
                JValue::Object(&parent_obj).as_jni(),
                JValue::Int(width).as_jni(),
                JValue::Int(height).as_jni(),
                JValue::Int(natural.0).as_jni(),
                JValue::Int(natural.1).as_jni(),
                JValue::Int(min_width).as_jni(),
                JValue::Int(min_height).as_jni(),
                JValue::Int(max_width).as_jni(),
                JValue::Int(max_height).as_jni(),
                JValue::Int(presentation_revision as i32).as_jni(),
                JValue::Bool(preparing).as_jni(),
            ];
            // SAFETY: load() verifies the listener's request signature. Int
            // separates queue rejection from an accepted dynamic raster.
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_request,
                    ReturnType::Primitive(Primitive::Int),
                    &args,
                )
                .and_then(|value| value.i())
                .map(|policy| match policy {
                    0 => Some(false),
                    1 => Some(true),
                    _ => None,
                })
            }
        })
    }

    fn on_window_surface_attach_failed(&self, window_id: &str, handle: u64, revision: u32) -> bool {
        post_receipt(|env| {
            let wid = env.new_string(window_id)?;
            let args = [
                JValue::Object(&wid).as_jni(),
                JValue::Long(handle as i64).as_jni(),
                JValue::Int(revision as i32).as_jni(),
            ];
            // SAFETY: the cached method is (String, long, int) -> boolean.
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_surface_attach_failed,
                    ReturnType::Primitive(Primitive::Boolean),
                    &args,
                )?.z()
            }
        })
    }

    fn on_window_frame_submitted(
        &self,
        window_id: &str,
        handle: u64,
        revision: u32,
        serial: u64,
        content_rect: [i32; 4],
        render_rect: [i32; 4],
    ) -> bool {
        post_receipt(|env| {
            let wid: JObject = env.new_string(window_id)?.into();
            let args = [
                JValue::Object(&wid).as_jni(),
                JValue::Long(handle as i64).as_jni(),
                JValue::Int(revision as i32).as_jni(),
                JValue::Long(serial as i64).as_jni(),
                JValue::Int(content_rect[0]).as_jni(),
                JValue::Int(content_rect[1]).as_jni(),
                JValue::Int(content_rect[2]).as_jni(),
                JValue::Int(content_rect[3]).as_jni(),
                JValue::Int(render_rect[0]).as_jni(),
                JValue::Int(render_rect[1]).as_jni(),
                JValue::Int(render_rect[2]).as_jni(),
                JValue::Int(render_rect[3]).as_jni(),
            ];
            // SAFETY: matches the checked String, handle, revision, serial
            // and two four-int rects in load(). The boolean acknowledges post only.
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_frame_submitted,
                    ReturnType::Primitive(Primitive::Boolean),
                    &args,
                )?.z()
            }
        })
    }

    fn on_window_resize_request(
        &self,
        window_id: String,
        width: i32,
        height: i32,
        transient_overflow: bool,
    ) {
        let _ = with_env(|env| {
            let wid = env.new_string(window_id)?;
            let wid_obj: JObject = wid.into();
            let args = [
                JValue::Object(&wid_obj).as_jni(),
                JValue::Int(width).as_jni(),
                JValue::Int(height).as_jni(),
                JValue::Bool(transient_overflow).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_resize_request,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_window_unmapped(&self, window_id: String, presentation_revision: u32) {
        let _ = with_env(|env| {
            let wid = env.new_string(window_id)?;
            let args = [
                JValue::Object(&wid).as_jni(),
                JValue::Int(presentation_revision as i32).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_unmapped,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_window_minimize_request(&self, window_id: String, presentation_revision: u32) {
        let _ = with_env(|env| {
            let wid = env.new_string(window_id)?;
            let args = [
                JValue::Object(&wid).as_jni(),
                JValue::Int(presentation_revision as i32).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_minimize_request,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_window_close(&self, window_id: String) -> bool {
        post_receipt(|env| {
            let wid = env.new_string(window_id)?;
            let wid_obj: JObject = wid.into();
            let args = [JValue::Object(&wid_obj).as_jni()];
            // SAFETY: load() checks (String) -> boolean on this listener.
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_close,
                    ReturnType::Primitive(Primitive::Boolean),
                    &args,
                )?.z()
            }
        })
    }

    fn on_close_escalated(&self, window_id: String, launch_id: Option<String>, stage: String) {
        let _ = with_env(|env| {
            let wid = env.new_string(window_id)?;
            let wid_obj: JObject = wid.into();
            let launch_obj: JObject = match launch_id {
                Some(id) => {
                    let s = env.new_string(id)?;
                    s.into()
                }
                None => JObject::null(),
            };
            let stage_s = env.new_string(stage)?;
            let stage_obj: JObject = stage_s.into();
            let args = [
                JValue::Object(&wid_obj).as_jni(),
                JValue::Object(&launch_obj).as_jni(),
                JValue::Object(&stage_obj).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_close_escalated,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_fatal(&self, error_code: i32, detail: String) {
        let _ = with_env(|env| {
            let d = env.new_string(detail)?;
            let d_obj: JObject = d.into();
            let args = [
                JValue::Int(error_code).as_jni(),
                JValue::Object(&d_obj).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_fatal,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_window_parent_changed(&self, window_id: String, parent_id: Option<String>) {
        let _ = with_env(|env| {
            let wid = env.new_string(window_id)?;
            let wid_obj: JObject = wid.into();
            let parent_obj: JObject = match parent_id {
                Some(id) => {
                    let s = env.new_string(id)?;
                    s.into()
                }
                None => JObject::null(),
            };
            let args = [
                JValue::Object(&wid_obj).as_jni(),
                JValue::Object(&parent_obj).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_parent_changed,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }
    fn on_window_presentation_changed(&self, window_id: String, embedded: bool, revision: u32) {
        let _ = with_env(|env| {
            let wid: JObject = env.new_string(window_id)?.into();
            let args = [
                JValue::Object(&wid).as_jni(),
                JValue::Bool(embedded).as_jni(),
                JValue::Int(revision as i32).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_presentation_changed,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }
    fn on_window_metadata_changed(&self, window_id: String, app_id: String, title: String) {
        let _ = with_env(|env| {
            let wid = env.new_string(window_id)?;
            let a = env.new_string(app_id)?;
            let t = env.new_string(title)?;
            let wid_obj: JObject = wid.into();
            let a_obj: JObject = a.into();
            let t_obj: JObject = t.into();
            let args = [
                JValue::Object(&wid_obj).as_jni(),
                JValue::Object(&a_obj).as_jni(),
                JValue::Object(&t_obj).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_metadata_changed,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_window_rejected(&self, window_id: String, reason: String) {
        let _ = with_env(|env| {
            let wid = env.new_string(window_id)?;
            let r = env.new_string(reason)?;
            let wid_obj: JObject = wid.into();
            let r_obj: JObject = r.into();
            let args = [
                JValue::Object(&wid_obj).as_jni(),
                JValue::Object(&r_obj).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_rejected,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_ime_enable(&self, window_id: String, purpose: u32, hint: u32) {
        let _ = with_env(|env| {
            let wid = env.new_string(window_id)?;
            let wid_obj: JObject = wid.into();
            let args = [
                JValue::Object(&wid_obj).as_jni(),
                JValue::Int(purpose as i32).as_jni(),
                JValue::Int(hint as i32).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_ime_enable,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_ime_disable(&self, window_id: String) {
        let _ = with_env(|env| {
            let wid = env.new_string(window_id)?;
            let wid_obj: JObject = wid.into();
            let args = [JValue::Object(&wid_obj).as_jni()];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_ime_disable,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_ime_cursor(&self, window_id: String, bounds: [i32; 6]) {
        let _ = with_env(|env| {
            let wid: JObject = env.new_string(window_id)?.into();
            let args = [
                JValue::Object(&wid).as_jni(),
                JValue::Int(bounds[0]).as_jni(),
                JValue::Int(bounds[1]).as_jni(),
                JValue::Int(bounds[2]).as_jni(),
                JValue::Int(bounds[3]).as_jni(),
                JValue::Int(bounds[4]).as_jni(),
                JValue::Int(bounds[5]).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_ime_cursor,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_guest_copy(&self, bytes: Vec<u8>, mime: &'static str, copied_at: i64, system: bool, history: bool) {
        let _ = with_env(|env| {
            let array = env.byte_array_from_slice(&bytes)?;
            drop(bytes);
            let mime = env.new_string(mime)?;
            let args = [
                JValue::Object(&array).as_jni(),
                JValue::Object(&mime).as_jni(),
                JValue::Long(copied_at).as_jni(),
                JValue::Bool(system).as_jni(),
                JValue::Bool(history).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_guest_copy,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_drag_started(&self, drag_id: String, window_id: String, button: u32) {
        let _ = with_env(|env| {
            let drag = env.new_string(drag_id)?;
            let window = env.new_string(window_id)?;
            let args = [
                JValue::Object(&drag).as_jni(),
                JValue::Object(&window).as_jni(),
                JValue::Int(button as i32).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_drag_started,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_drag_ended(&self, drag_id: String, accepted: bool) {
        let _ = with_env(|env| {
            let drag = env.new_string(drag_id)?;
            let args = [
                JValue::Object(&drag).as_jni(),
                JValue::Bool(accepted).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_drag_ended,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_drag_icon(&self, drag_id: String, width: u32, height: u32, rgba: Vec<u8>) {
        let _ = with_env(|env| {
            let drag = env.new_string(drag_id)?;
            let pixels = env.byte_array_from_slice(&rgba)?;
            let args = [
                JValue::Object(&drag).as_jni(),
                JValue::Int(width as i32).as_jni(),
                JValue::Int(height as i32).as_jni(),
                JValue::Object(&pixels).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_drag_icon,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }
}
// ---------------------------------------------------------------------------

fn err_json(code: i32, detail: &str) -> String {
    json!({ "ok": false, "errorCode": code, "detail": detail }).to_string()
}

fn read_string(env: EnvUnowned, s: &JString) -> Option<String> {
    with_caller_env(env, |env| s.try_to_string(env).map(Some))
}

fn parse_window_id(env: EnvUnowned, s: &JString) -> Option<WindowId> {
    read_string(env, s).map(WindowId)
}

impl JniCompositorCallbacks {
    fn load(
        env: &mut Env,
        class: &JClass,
        listener: Global<JObject<'static>>,
    ) -> Result<Self, &'static str> {
        let missing = |_| "listener methods missing";
        Ok(Self {
            listener,
            on_window_request: env
                .get_method_id(
                    class,
                    jni_str!("onWindowRequest"),
                    jni_sig!("(Ljava/lang/String;Ljava/lang/String;ILjava/lang/String;IIIIIIIIIZ)I"),
                )
                .map_err(missing)?,
            on_window_resize_request: env
                .get_method_id(
                    class,
                    jni_str!("onWindowResizeRequest"),
                    jni_sig!("(Ljava/lang/String;IIZ)V"),
                )
                .map_err(missing)?,
            on_window_close: env
                .get_method_id(class, jni_str!("onWindowClose"), jni_sig!("(Ljava/lang/String;)Z"))
                .map_err(missing)?,
            on_close_escalated: env
                .get_method_id(
                    class,
                    jni_str!("onCloseEscalated"),
                    jni_sig!("(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"),
                )
                .map_err(missing)?,
            on_fatal: env
                .get_method_id(class, jni_str!("onFatal"), jni_sig!("(ILjava/lang/String;)V"))
                .map_err(missing)?,
            on_window_parent_changed: env
                .get_method_id(
                    class,
                    jni_str!("onWindowParentChanged"),
                    jni_sig!("(Ljava/lang/String;Ljava/lang/String;)V"),
                )
                .map_err(missing)?,
            on_window_metadata_changed: env
                .get_method_id(
                    class,
                    jni_str!("onWindowMetadataChanged"),
                    jni_sig!("(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"),
                )
                .map_err(missing)?,
            on_window_rejected: env
                .get_method_id(
                    class,
                    jni_str!("onWindowRejected"),
                    jni_sig!("(Ljava/lang/String;Ljava/lang/String;)V"),
                )
                .map_err(missing)?,
            on_ime_enable: env
                .get_method_id(class, jni_str!("onImeEnable"), jni_sig!("(Ljava/lang/String;II)V"))
                .map_err(missing)?,
            on_ime_disable: env
                .get_method_id(class, jni_str!("onImeDisable"), jni_sig!("(Ljava/lang/String;)V"))
                .map_err(missing)?,
            on_guest_copy: env
                .get_method_id(
                    class,
                    jni_str!("onGuestCopy"),
                    jni_sig!("([BLjava/lang/String;JZZ)V"),
                )
                .map_err(missing)?,
            on_window_unmapped: env
                .get_method_id(
                    class,
                    jni_str!("onWindowUnmapped"),
                    jni_sig!("(Ljava/lang/String;I)V"),
                )
                .map_err(|_| "unmap listener missing")?,
            on_window_minimize_request: env
                .get_method_id(
                    class,
                    jni_str!("onWindowMinimizeRequest"),
                    jni_sig!("(Ljava/lang/String;I)V"),
                )
                .map_err(|_| "minimize listener missing")?,
            on_window_surface_attach_failed: env
                .get_method_id(
                    class,
                    jni_str!("onWindowSurfaceAttachFailed"),
                    jni_sig!("(Ljava/lang/String;JI)Z"),
                )
                .map_err(|_| "surface failure listener missing")?,
            on_window_frame_submitted: env
                .get_method_id(
                    class,
                    jni_str!("onWindowFrameSubmitted"),
                    jni_sig!("(Ljava/lang/String;JIJIIIIIIII)Z"),
                )
                .map_err(|_| "frame listener missing")?,
            on_window_presentation_changed: env
                .get_method_id(
                    class,
                    jni_str!("onWindowPresentationChanged"),
                    jni_sig!("(Ljava/lang/String;ZI)V"),
                )
                .map_err(|_| "presentation listener missing")?,
            on_ime_cursor: env
                .get_method_id(
                    class,
                    jni_str!("onImeCursor"),
                    jni_sig!("(Ljava/lang/String;IIIIII)V"),
                )
                .map_err(|_| "IME cursor listener missing")?,
            on_drag_started: env
                .get_method_id(
                    class,
                    jni_str!("onDragStarted"),
                    jni_sig!("(Ljava/lang/String;Ljava/lang/String;I)V"),
                )
                .map_err(|_| "drag listener missing")?,
            on_drag_ended: env
                .get_method_id(class, jni_str!("onDragEnded"), jni_sig!("(Ljava/lang/String;Z)V"))
                .map_err(|_| "drag listener missing")?,
            on_drag_icon: env
                .get_method_id(class, jni_str!("onDragIcon"), jni_sig!("(Ljava/lang/String;II[B)V"))
                .map_err(|_| "drag listener missing")?,
        })
    }
}

/// nativeStart(configJson: String, listener: CompositorListener): String
/// Returns `{"ok":true}` or `{"ok":false,"errorCode":5001,"detail":"..."}`.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeStart(
    env: EnvUnowned,
    _this: JObject,
    config_json: JString,
    listener: JObject,
) -> jstring {
    with_caller_env(env, |env| {
        match start(env, &config_json, listener) {
            Ok(()) => JString::from_jni_str(env, jni_str!(r#"{"ok":true}"#)),
            Err(detail) => env.new_string(err_json(5001, &detail)),
        }
        .map(JString::into_raw)
    })
}

fn start(env: &mut Env, config_json: &JString, listener: JObject) -> Result<(), String> {
    tracing::info!(name: "native_start_progress", step = "config");
    let config_str = config_json.try_to_string(env).map_err(|e| e.to_string())?;
    let config: CompositorConfig = serde_json::from_str(&config_str)
        .map_err(|e| format!("config parse: {e}"))?;

    tracing::info!(name: "native_start_progress", step = "vm");
    let vm = env.get_java_vm().map_err(|e| e.to_string())?;

    tracing::info!(name: "native_start_progress", step = "global_ref");
    let listener = env.new_global_ref(listener).map_err(|e| e.to_string())?;
    let class = env
        .find_class(jni_str!("com/zkwz/spatialstudio/compositor/CompositorNative$CompositorListener"))
        .map_err(|e| e.to_string())?;
    let callbacks = Arc::new(JniCompositorCallbacks::load(env, &class, listener)?);

    tracing::info!(name: "native_start_progress", step = "lock");
    let mut lock = compositor_lock().lock().unwrap();
    if ACTIVE_STOP_TOKEN.load(Ordering::SeqCst) != 0 {
        return Err("session stop in progress".into());
    }
    if !lock.reserve_start() {
        return Err("compositor already running or changing state".into());
    }
    drop(lock);
    tracing::info!(name: "native_start_progress", step = "spawn");
    let started = wayland_core::start(config, vm, callbacks);
    let mut lock = compositor_lock().lock().unwrap();
    let result = match started {
        Ok(handle) => {
            COMPOSITOR_GENERATION.fetch_add(1, Ordering::SeqCst);
            *lock = CompositorSlot::Running(handle);
            Ok(())
        }
        Err(error) => {
            *lock = CompositorSlot::Vacant;
            Err(error.to_string())
        }
    };
    LIFECYCLE_CHANGED.notify_all();
    result
}

fn stop_compositor(mut lock: MutexGuard<'_, Slot>) {
    // Only IO lifecycle callers wait. Surface/input lookups see no owner
    // during either transition and never wait behind EGL shutdown.
    while matches!(*lock, CompositorSlot::Starting) {
        lock = LIFECYCLE_CHANGED.wait(lock).unwrap();
    }
    if matches!(*lock, CompositorSlot::Stopping) {
        drop(LIFECYCLE_CHANGED.wait_while(lock, |slot| matches!(slot, CompositorSlot::Stopping)).unwrap());
        return;
    }
    let Some(handle) = lock.take_for_stop() else { return };
    COMPOSITOR_GENERATION.fetch_add(1, Ordering::SeqCst);
    drop(lock);
    handle.stop();
    *compositor_lock().lock().unwrap() = CompositorSlot::Vacant;
    LIFECYCLE_CHANGED.notify_all();
}

/// nativeStop(): stops and joins the compositor thread.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeStop(
    _env: EnvUnowned,
    _this: JObject,
) {
    stop_compositor(compositor_lock().lock().unwrap());
}

/// >0 is an owned stop permit; -1 means live shell roles; 0 means unknown/busy.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeBeginSessionStop(
    _env: EnvUnowned,
    _this: JObject,
    discard_windows: jboolean,
) -> jlong {
    let token = STOP_TOKEN_SERIAL.fetch_add(1, Ordering::SeqCst);
    if token == 0
        || token > i64::MAX as u64
        || ACTIVE_STOP_TOKEN
            .compare_exchange(0, token, Ordering::SeqCst, Ordering::SeqCst)
            .is_err()
    {
        return 0;
    }
    let fail = || {
        let _ = ACTIVE_STOP_TOKEN.compare_exchange(token, 0, Ordering::SeqCst, Ordering::SeqCst);
    };
    let sender;
    let generation;
    {
        let Ok(lock) = compositor_lock().try_lock() else {
            fail();
            return 0;
        };
        if lock.changing() {
            fail();
            return 0;
        }
        let Some(compositor) = lock.as_ref() else {
            return token as jlong;
        };
        sender = compositor.control_sender();
        generation = COMPOSITOR_GENERATION.load(Ordering::SeqCst);
    }
    let (reply, receive) = std::sync::mpsc::sync_channel(1);
    let _ = sender.send(ControlMsg::BeginSessionStop {
        token,
        discard_windows,
        reply,
    });
    let response = receive.recv_timeout(std::time::Duration::from_millis(500));
    if matches!(response, Ok(0)) && COMPOSITOR_GENERATION.load(Ordering::SeqCst) == generation {
        return token as jlong;
    }
    // Cleanup is sent to the original instance, even if it was replaced or the reply was late.
    let (reply, _) = std::sync::mpsc::sync_channel(1);
    let _ = sender.send(ControlMsg::CancelSessionStop { token, reply });
    fail();
    if matches!(response, Ok(1)) {
        -1
    } else {
        0
    }
}

/// Finish only the matching permit. Success discards queued guest requests by stopping the
/// old compositor; failure resumes its exact display source instead of replaying a shutdown.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeFinishSessionStop(
    _env: EnvUnowned,
    _this: JObject,
    token: jlong,
    stopped: jboolean,
) -> jboolean {
    if token <= 0 {
        return false;
    }
    let token = token as u64;
    let lock = compositor_lock().lock().unwrap();
    if ACTIVE_STOP_TOKEN.load(Ordering::SeqCst) != token {
        return false;
    }
    if stopped {
        ACTIVE_STOP_TOKEN.store(0, Ordering::SeqCst);
        stop_compositor(lock);
        return true;
    }
    let sender = lock.as_ref().map(|c| c.control_sender());
    let (reply, receive) = std::sync::mpsc::sync_channel(1);
    if let Some(sender) = sender {
        let sent = sender
            .send(ControlMsg::CancelSessionStop { token, reply })
            .is_ok();
        // A later acquisition is enqueued after this cancellation, never before it.
        ACTIVE_STOP_TOKEN.store(0, Ordering::SeqCst);
        drop(lock);
        sent && matches!(
            receive.recv_timeout(std::time::Duration::from_millis(500)),
            Ok(true)
        )
    } else {
        ACTIVE_STOP_TOKEN.store(0, Ordering::SeqCst);
        true
    }
}

/// IO-only bounded query. -1 means unknown, never permission to stop.
/// Do not hold the lifecycle mutex while waiting: Surface/input downcalls use it too.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeCountToplevels(
    _env: EnvUnowned,
    _this: JObject,
) -> jint {
    let (reply, receive) = std::sync::mpsc::sync_channel(1);
    let generation;
    {
        let Ok(lock) = compositor_lock().try_lock() else {
            return -1;
        };
        if lock.changing() {
            return -1;
        }
        let Some(compositor) = lock.as_ref() else {
            return 0;
        };
        generation = COMPOSITOR_GENERATION.load(Ordering::SeqCst);
        compositor.send(ControlMsg::CountToplevels { reply });
    }
    let Ok(count) = receive.recv_timeout(std::time::Duration::from_millis(500)) else {
        return -1;
    };
    let Ok(_lock) = compositor_lock().try_lock() else {
        return -1;
    };
    if COMPOSITOR_GENERATION.load(Ordering::SeqCst) != generation {
        return -1;
    }
    jint::try_from(count).unwrap_or(jint::MAX)
}

/// nativeSurfaceReady(windowId: String, surface: Surface, width: Int, height: Int,
/// contentCornerRadiusPx: Int, presentationRevision: Int, renderWidth: Int, renderHeight: Int): Long
/// Returns the SurfaceHandle (or 0 on failure).
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeSurfaceReady(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    surface: JObject,
    width: jint,
    height: jint,
    content_corner_radius: jint,
    presentation_revision: jint,
    render_width: jint,
    render_height: jint,
) -> jlong {
    let Some((window_id, surface)) = with_caller_env(env, |env| {
        let window_id = WindowId(window_id.try_to_string(env)?);
        Ok(Some((window_id, env.new_global_ref(surface)?)))
    }) else {
        return 0;
    };
    let lock = compositor_lock().lock().unwrap();
    let Some(compositor) = lock.as_ref() else { return 0 };
    wayland_core::enqueue_surface(|handle| {
        compositor.send(ControlMsg::SurfaceReady {
            window_id,
            surface,
            handle: SurfaceHandle(handle),
            width,
            height,
            content_corner_radius,
            presentation_revision: presentation_revision as u32,
            render_width,
            render_height,
        })
    }) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeFramePresented(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    handle: jlong,
    serial: jlong,
    accepted: jboolean,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else { return };
    if let Some(compositor) = compositor_lock().lock().unwrap().as_ref() {
        compositor.send(ControlMsg::FramePresented {
            window_id,
            handle: handle as u64,
            serial: serial as u64,
            accepted,
        });
    }
}

/// IO-only: reply follows the GPU fences, not queue acceptance.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeFreezeFrame(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    handle: jlong,
    revision: jint,
    width: jint,
    height: jint,
    full: JObject,
    thumbnail: JObject,
    thumbnail_width: jint,
    thumbnail_height: jint,
) -> jboolean {
    if width <= 0 || height <= 0 || thumbnail_width <= 0 || thumbnail_height <= 0 ||
        thumbnail_width > 512 || thumbnail_height > 512 { return false; }
    let Some((window_id, full, thumbnail)) = with_caller_env(env, |env| {
        let window_id = WindowId(window_id.try_to_string(env)?);
        let full = env.new_global_ref(full)?;
        Ok(Some((window_id, full, env.new_global_ref(thumbnail)?)))
    }) else {
        return false;
    };
    let (reply, receive) = std::sync::mpsc::sync_channel(1);
    {
        let lock = compositor_lock().lock().unwrap();
        let Some(compositor) = lock.as_ref() else { return false };
        compositor.send(ControlMsg::FreezeFrame {
            window_id, handle: SurfaceHandle(handle as u64), revision: revision as u32,
            width, height, full, thumbnail, thumbnail_width, thumbnail_height, reply,
        });
    }
    matches!(receive.recv_timeout(std::time::Duration::from_secs(2)), Ok(true))
}

/// Both immutable buffers have completed producer fences. Acquire before queueing.
fn optional_mask(
    env: &mut Env,
    buffer: &JObject,
) -> Result<Option<host_renderer::FeatherBuffer>, ()> {
    if buffer.is_null() {
        return Ok(None);
    }
    if !env
        .is_instance_of(buffer, jni_str!("android/hardware/HardwareBuffer"))
        .unwrap_or(false)
        || env
            .call_method(buffer, jni_str!("isClosed"), jni_sig!("()Z"), &[])
            .and_then(|v| v.z())
            .unwrap_or(true)
    {
        return Err(());
    }
    unsafe { host_renderer::acquire_java_mask(env.get_raw(), buffer.as_raw()) }
        .map(Some)
        .ok_or(())
}

/// v4 descriptor update; ordinary fade frames use nativeFeatherBlend instead.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeFeatherMask(
    env: EnvUnowned,
    _this: JObject,
    version: jint,
    window_id: JString,
    handle: jlong,
    width: jint,
    height: jint,
    buffer: JObject,
    previous: JObject,
    blend: jfloat,
) {
    if version != 4
        || handle <= 0
        || !(1..=16384).contains(&width)
        || !(1..=16384).contains(&height)
        || !blend.is_finite()
    {
        return;
    }
    let Some((window_id, buffer, previous)) = with_caller_env(env, |env| {
        let window_id = WindowId(window_id.try_to_string(env)?);
        let Ok(buffer) = optional_mask(env, &buffer) else {
            return Ok(None);
        };
        let Ok(previous) = optional_mask(env, &previous) else {
            return Ok(None);
        };
        Ok(Some((window_id, buffer, previous)))
    }) else {
        return;
    };
    if let Some(compositor) = compositor_lock().lock().unwrap().as_ref() {
        compositor.send(ControlMsg::FeatherMask {
            window_id,
            handle: SurfaceHandle(handle as u64),
            width,
            height,
            buffer,
            previous,
            blend: blend.clamp(0., 1.),
        });
    }
}

/// v5 immutable shared sources. Validate the complete bounded descriptor before enqueueing.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeFeatherContours(
    env: EnvUnowned,
    _this: JObject,
    version: jint,
    window_id: JString,
    handle: jlong,
    width: jint,
    height: jint,
    current_count: jint,
    buffers: JObjectArray,
    generations: JLongArray,
    matrices: JFloatArray,
    blend: jfloat,
) {
    if version != 5
        || handle <= 0
        || !(1..=16384).contains(&width)
        || !(1..=16384).contains(&height)
        || !blend.is_finite()
        || !(0..=3).contains(&current_count)
        || buffers.is_null()
        || generations.is_null()
        || matrices.is_null()
    {
        return;
    }
    let current_count = current_count as usize;
    let Some((window_id, samples)) = with_caller_env(env, |env| {
        let count = buffers.len(env)?;
        if count < current_count
            || count - current_count > 3
            || generations.len(env)? != count
            || matrices.len(env)? != count * 9
        {
            return Ok(None);
        }
        let window_id = WindowId(window_id.try_to_string(env)?);
        let mut ids = [0i64; 6];
        let mut rows = [0f32; 6 * 9];
        let ids = &mut ids[..count];
        let rows = &mut rows[..count * 9];
        generations.get_region(env, 0, ids)?;
        matrices.get_region(env, 0, rows)?;
        if ids.iter().any(|v| *v <= 0) || rows.iter().any(|v| !v.is_finite()) {
            return Ok(None);
        }
        let mut samples = Vec::with_capacity(count);
        for index in 0..count {
            let object = buffers.get_element(env, index)?;
            let Ok(Some(buffer)) = optional_mask(env, &object) else {
                return Ok(None);
            };
            let mut matrix = [0f32; 9];
            matrix.copy_from_slice(&rows[index * 9..(index + 1) * 9]);
            samples.push(host_renderer::FeatherSample {
                buffer,
                generation: ids[index] as u64,
                matrix,
            });
        }
        Ok(Some((window_id, samples)))
    }) else {
        return;
    };
    if let Some(compositor) = compositor_lock().lock().unwrap().as_ref() {
        compositor.send(ControlMsg::FeatherContours {
            window_id,
            handle: SurfaceHandle(handle as u64),
            width,
            height,
            samples,
            current_count,
            blend: blend.clamp(0., 1.),
        });
    }
}

/// Scalar-only progress, tied to the same target handle/size as its descriptor.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeFeatherBlend(
    env: EnvUnowned,
    _this: JObject,
    version: jint,
    window_id: JString,
    handle: jlong,
    width: jint,
    height: jint,
    blend: jfloat,
) {
    if version != 4
        || handle <= 0
        || !(1..=16384).contains(&width)
        || !(1..=16384).contains(&height)
        || !blend.is_finite()
    {
        return;
    }
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    if let Some(compositor) = compositor_lock().lock().unwrap().as_ref() {
        compositor.send(ControlMsg::FeatherBlend {
            window_id,
            handle: SurfaceHandle(handle as u64),
            width,
            height,
            blend: blend.clamp(0., 1.),
        });
    }
}

/// nativeResizeWindow(windowId: String, width: Int, height: Int, renderWidth: Int, renderHeight: Int)
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeResizeWindow(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    width: jint,
    height: jint,
    render_width: jint,
    render_height: jint,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    if width <= 0 || height <= 0 {
        return;
    }
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ResizeWindow {
            window_id,
            width,
            height,
            render_width,
            render_height,
        });
    }
}

/// nativeEdgeFade(windowId: String, left: Boolean, right: Boolean, top: Boolean, bottom: Boolean, fraction: Float)
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeEdgeFade(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    left: jboolean,
    right: jboolean,
    top: jboolean,
    bottom: jboolean,
    fraction: jfloat,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::EdgeFade {
            window_id,
            left,
            right,
            top,
            bottom,
            fraction,
        });
    }
}

/// nativeSurfaceGone(windowId: String, handle: Long)
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeSurfaceGone(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    handle: jlong,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::SurfaceGone {
            window_id,
            handle: SurfaceHandle(handle as u64),
        });
    }
}

fn axis_source(source: jint) -> PointerAxisSource {
    if source == 1 { PointerAxisSource::Finger } else { PointerAxisSource::Wheel }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativePointerAt(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    time_ms: jint,
    motion: jboolean,
    x: jdouble,
    y: jdouble,
    vertical: jdouble,
    horizontal: jdouble,
    source: jint,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else { return; };
    send_input(ControlMsg::PointerAt {
        window_id,
        time_ms: time_ms as u32,
        motion: motion.then_some((x, y)),
        axis: (source != -1).then(|| (vertical, horizontal, axis_source(source))),
    });
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativePointerMotion(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    x: jdouble,
    y: jdouble,
    time_ms: jint,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    send_input(ControlMsg::Input {
        window_id,
        time_ms: time_ms as u32,
        event: InputEvent::PointerMotion { x, y },
    });
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativePointerButton(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    button: jint,
    pressed: jboolean,
    time_ms: jint,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    send_input(ControlMsg::Input {
        window_id,
        time_ms: time_ms as u32,
        event: InputEvent::PointerButton { button: button as u32, pressed },
    });
}

/// Request normal application close without destroying the PICO container.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeRequestApplicationClose(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::RequestApplicationClose { window_id });
    }
}

/// Explicit instance stop: independent of container loss and normal close.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeForceStopApplication(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ForceStopApplication { window_id });
    }
}

/// nativeCloseWindow(windowId: String)
/// Terminal container receipt; never permission to force-stop the client.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeCloseWindow(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::CloseWindow { window_id });
    }
}

/// nativeSetLaunchId(windowId: String, launchId: String)
/// Host-side launch registry association (peer pid lookup result).
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeSetLaunchId(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    launch_id: JString,
) {
    let Some((window_id, launch_id)) = with_caller_env(env, |env| {
        let window_id = WindowId(window_id.try_to_string(env)?);
        Ok(Some((window_id, launch_id.try_to_string(env)?)))
    }) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::SetLaunchId {
            window_id,
            launch_id,
        });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativePointerAxis(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    vertical: jdouble,
    horizontal: jdouble,
    source: jint,
    time_ms: jint,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    send_input(ControlMsg::Input {
        window_id,
        time_ms: time_ms as u32,
        event: InputEvent::PointerAxis { vertical, horizontal, source: axis_source(source) },
    });
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativePointerFrame(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    time_ms: jint,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    send_input(ControlMsg::Input {
        window_id,
        time_ms: time_ms as u32,
        event: InputEvent::PointerFrame,
    });
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeKey(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    scan_code: jint,
    pressed: jboolean,
    time_ms: jint,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    send_input(ControlMsg::Input {
        window_id,
        time_ms: time_ms as u32,
        event: InputEvent::Key { scan_code, pressed },
    });
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeFocus(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    focused: jboolean,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::Focus {
            window_id,
            focused,
        });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeReadback(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::Readback { window_id });
    }
}

/// nativeSetWindowVisibility(windowId: String, level: Int)
/// PICO container visibility tier: 0 hidden / 1 visible / 2 focused.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeSetWindowVisibility(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    level: jint,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::Visibility {
            window_id,
            level: (level as u32).min(2) as u8,
        });
    }
}

/// nativeDumpTopology(): diagnostics dump of all window models.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeDumpTopology(
    _env: EnvUnowned,
    _this: JObject,
) {
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::TopologyDump);
    }
}

/// nativeSetMaxWindows(max: Int)
/// Debug override of the concurrent toplevel cap.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeSetMaxWindows(
    _env: EnvUnowned,
    _this: JObject,
    max: jint,
) {
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::SetMaxWindows {
            max: max.max(0) as usize,
        });
    }
}

/// nativePinVisibility(windowId: String, level: Int)
/// Debug: pin the visibility tier (activity updates ignored until unpin).
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativePinVisibility(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
    level: jint,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::PinVisibility {
            window_id,
            level: (level as u32).min(2) as u8,
        });
    }
}

/// nativeUnpinVisibility(windowId: String)
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeUnpinVisibility(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
) {
    let Some(window_id) = parse_window_id(env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::UnpinVisibility { window_id });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeImePreedit(
    env: EnvUnowned,
    _this: JObject,
    text: JString,
    cursor_begin: jint,
    cursor_end: jint,
) {
    let Some(text) = read_string(env, &text) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ImePreedit {
            text,
            cursor_begin,
            cursor_end,
        });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeImeCommit(
    env: EnvUnowned,
    _this: JObject,
    text: JString,
) {
    let Some(text) = read_string(env, &text) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ImeCommit { text });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeImeDelete(
    _env: EnvUnowned,
    _this: JObject,
    before: jint,
    after: jint,
) {
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ImeDelete {
            before: before.max(0) as u32,
            after: after.max(0) as u32,
        });
    }
}

/// Bounded request/reply, IO thread only; never hold COMPOSITOR while awaiting guest IO.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeReadPrimarySelection(
    env: EnvUnowned,
    _this: JObject,
    window_id: JString,
) -> jstring {
    with_caller_env(env, |env| {
        let window_id = WindowId(window_id.try_to_string(env)?);
        let (reply, receive) = std::sync::mpsc::channel();
        {
            let lock = compositor_lock().lock().unwrap();
            let Some(compositor) = lock.as_ref() else {
                return Ok(std::ptr::null_mut());
            };
            compositor.send(ControlMsg::ReadPrimarySelection { window_id, reply });
        }
        match receive
            .recv_timeout(std::time::Duration::from_millis(2000))
            .ok()
            .flatten()
        {
            Some(text) => env.new_string(text).map(JString::into_raw),
            None => Ok(std::ptr::null_mut()),
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeClipboardSet(
    env: EnvUnowned,
    _this: JObject,
    text: JString,
    copied_at: jlong,
) {
    let Some(text) = read_string(env, &text) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ClipboardSet { text, copied_at });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeClipboardSetImage(
    env: EnvUnowned,
    _this: JObject,
    png: JByteArray,
) {
    let Some(png) = with_caller_env(env, |env| {
        if !(8..=16 * 1024 * 1024).contains(&png.len(env)?) {
            return Ok(None);
        }
        env.convert_byte_array(&png).map(Some)
    }) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ClipboardSetImage { png });
    }
}

fn send_input(event: ControlMsg) {
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(event);
    }
}

/// nativeDragEvent: v1 opaque token routing, no file body and no blocking reply.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeDragEvent(
    env: EnvUnowned,
    _this: JObject,
    version: jint,
    drag_id: JString,
    target: JString,
    action: jint,
    x: jdouble,
    y: jdouble,
    time_ms: jint,
) {
    if version != 1 || !(0..=3).contains(&action) || !x.is_finite() || !y.is_finite() {
        return;
    }
    let Some((drag_id, target)) = with_caller_env(env, |env| {
        let drag_id = drag_id.try_to_string(env)?;
        if drag_id.len() != 36 {
            return Ok(None);
        }
        let target = if target.is_null() {
            None
        } else {
            let window = WindowId(target.try_to_string(env)?);
            if window.0.len() > 128 {
                return Ok(None);
            }
            Some(window)
        };
        Ok(Some((drag_id, target)))
    }) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::DragEvent {
            drag_id,
            target,
            action: action as u8,
            x,
            y,
            time_ms: time_ms as u32,
        });
    }
}

/// nativeExtractXkb(fd: Int, destPath: String): String
/// Extracts the xkeyboard-config asset (tar.zst) into destPath. The fd is
/// borrowed: the caller closes it.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeExtractXkb(
    env: EnvUnowned,
    _this: JObject,
    fd: jint,
    dest_path: JString,
) -> jstring {
    with_caller_env(env, |env| {
        #[cfg(unix)]
        let payload = match dest_path.try_to_string(env) {
            Ok(dest) => {
                // SAFETY: the caller keeps the borrowed asset fd open for this call.
                let borrowed = unsafe { std::os::fd::BorrowedFd::borrow_raw(fd) };
                let stats = rootfs_extract::extract_fd(
                    borrowed,
                    0,
                    std::path::Path::new(&dest),
                    None,
                    &mut |_| Ok(()),
                );
                match stats {
                    Ok(s) => json!({
                        "ok": true,
                        "wroteBytes": s.wrote_bytes,
                        "entryCount": s.entry_count,
                        "problems": s.problems,
                    })
                    .to_string(),
                    Err(e) => err_json(4003, &e.to_string()),
                }
            }
            Err(e) => err_json(4003, &e.to_string()),
        };
        #[cfg(not(unix))]
        let payload = err_json(4003, "unix only");
        env.new_string(payload).map(JString::into_raw)
    })
}
