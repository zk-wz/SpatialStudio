//! JNI surface for the compositor (class
//! `com.zkwz.spatialstudio.compositor.CompositorNative`).
//!
//! Control downcalls (Kotlin → Rust) are non-blocking sends.
//! The IO-only toplevel observation is the bounded request/reply exception. Upcalls
//! (Rust → Kotlin) run on the compositor thread through a cached GlobalRef of
//! the listener (Kotlin marshals to the main thread itself).

use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

use jni::objects::{
    GlobalRef, JByteArray, JFloatArray, JLongArray, JObject, JObjectArray, JString, JValue,
};
use jni::signature::{Primitive, ReturnType};
use jni::sys::{jboolean, jdouble, jfloat, jint, jlong, jstring};
use jni::JNIEnv;
use runtime_ipc::WindowId;
use serde_json::json;
use wayland_core::{CompositorCallbacks, CompositorConfig, ControlMsg, InputEvent};

use host_renderer::SurfaceHandle;

static COMPOSITOR: OnceLock<Mutex<Option<wayland_core::CompositorHandle>>> = OnceLock::new();
static STOP_TOKEN_SERIAL: AtomicU64 = AtomicU64::new(1);
static ACTIVE_STOP_TOKEN: AtomicU64 = AtomicU64::new(0);
static COMPOSITOR_GENERATION: AtomicU64 = AtomicU64::new(1);
static SURFACE_HANDLE_COUNTER: AtomicU64 = AtomicU64::new(1);
static JAVA_VM: OnceLock<Arc<jni::JavaVM>> = OnceLock::new();

fn compositor_lock() -> &'static Mutex<Option<wayland_core::CompositorHandle>> {
    COMPOSITOR.get_or_init(|| Mutex::new(None))
}

/// Run a JNI closure on the calling thread, attaching to the JVM as a daemon
/// when the thread is not attached yet (compositor upcall path).
fn with_env<F, T>(f: F) -> Option<T>
where
    F: FnOnce(&mut JNIEnv) -> jni::errors::Result<T>,
{
    let vm = JAVA_VM.get()?;
    match vm.get_env() {
        Ok(mut env) => f(&mut env).ok(),
        Err(_) => {
            // SAFETY: plain std thread (compositor), attaches as daemon
            let mut env = vm.attach_current_thread_as_daemon().ok()?;
            f(&mut env).ok()
        }
    }
}

/// Upcall implementation: cached method IDs + GlobalRef listener.
struct JniCompositorCallbacks {
    listener: GlobalRef,
    on_window_request: jni::objects::JMethodID,
    on_window_frame_submitted: jni::objects::JMethodID,
    on_window_resize_request: jni::objects::JMethodID,
    on_window_close: jni::objects::JMethodID,
    on_window_minimize_request: jni::objects::JMethodID,
    on_close_escalated: jni::objects::JMethodID,
    on_fatal: jni::objects::JMethodID,
    on_window_parent_changed: jni::objects::JMethodID,
    on_window_presentation_changed: jni::objects::JMethodID,
    on_window_metadata_changed: jni::objects::JMethodID,
    on_window_rejected: jni::objects::JMethodID,
    on_ime_enable: jni::objects::JMethodID,
    on_ime_disable: jni::objects::JMethodID,
    on_ime_cursor: jni::objects::JMethodID,
    on_guest_copy: jni::objects::JMethodID,
    on_drag_started: jni::objects::JMethodID,
    on_drag_ended: jni::objects::JMethodID,
    on_drag_icon: jni::objects::JMethodID,
}

impl JniCompositorCallbacks {}

impl CompositorCallbacks for JniCompositorCallbacks {
    fn on_window_request(
        &self,
        window_id: String,
        app_id: String,
        pid: u32,
        parent_id: Option<String>,
        width: i32,
        height: i32,
        min_width: i32,
        min_height: i32,
        max_width: i32,
        max_height: i32,
        presentation_revision: u32,
        preparing: bool,
    ) {
        let _ = with_env(|env| {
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
                JValue::Int(min_width).as_jni(),
                JValue::Int(min_height).as_jni(),
                JValue::Int(max_width).as_jni(),
                JValue::Int(max_height).as_jni(),
                JValue::Int(presentation_revision as i32).as_jni(),
                JValue::Bool(preparing as u8).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_request,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
    }

    fn on_window_frame_submitted(
        &self,
        window_id: String,
        handle: u64,
        revision: u32,
        content_rect: [i32; 4],
        render_rect: [i32; 4],
    ) {
        let _ = with_env(|env| {
            let wid: JObject = env.new_string(window_id)?.into();
            let args = [
                JValue::Object(&wid).as_jni(),
                JValue::Long(handle as i64).as_jni(),
                JValue::Int(revision as i32).as_jni(),
                JValue::Int(content_rect[0]).as_jni(),
                JValue::Int(content_rect[1]).as_jni(),
                JValue::Int(content_rect[2]).as_jni(),
                JValue::Int(content_rect[3]).as_jni(),
                JValue::Int(render_rect[0]).as_jni(),
                JValue::Int(render_rect[1]).as_jni(),
                JValue::Int(render_rect[2]).as_jni(),
                JValue::Int(render_rect[3]).as_jni(),
            ];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_frame_submitted,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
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
                JValue::Bool(if transient_overflow { 1 } else { 0 }).as_jni(),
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

    fn on_window_minimize_request(&self, window_id: String, presentation_revision: u32) {
        let _ = with_env(|env| {
            env.with_local_frame(4, |env| {
                let wid: JObject = env.new_string(window_id)?.into();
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
            })
        });
    }

    fn on_window_close(&self, window_id: String) {
        let _ = with_env(|env| {
            let wid = env.new_string(window_id)?;
            let wid_obj: JObject = wid.into();
            let args = [JValue::Object(&wid_obj).as_jni()];
            unsafe {
                env.call_method_unchecked(
                    &self.listener,
                    self.on_window_close,
                    ReturnType::Primitive(Primitive::Void),
                    &args,
                )
                .map(|_| ())
            }
        });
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
                JValue::Bool(u8::from(embedded)).as_jni(),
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
            let mut args = vec![JValue::Object(&wid).as_jni()];
            args.extend(bounds.into_iter().map(|v| JValue::Int(v).as_jni()));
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
            env.with_local_frame(2, |env| {
                let array: JObject = env.byte_array_from_slice(&bytes)?.into();
                drop(bytes);
                let mime: JObject = env.new_string(mime)?.into();
                let args = [
                    JValue::Object(&array).as_jni(),
                    JValue::Object(&mime).as_jni(),
                    JValue::Long(copied_at).as_jni(),
                    JValue::Bool(system.into()).as_jni(),
                    JValue::Bool(history.into()).as_jni(),
                ];
                unsafe {
                    env.call_method_unchecked(&self.listener, self.on_guest_copy,
                        ReturnType::Primitive(Primitive::Void), &args).map(|_| ())
                }
            })
        });
    }

    fn on_drag_started(&self, drag_id: String, window_id: String, button: u32) {
        let _ = with_env(|env| {
            env.with_local_frame(8, |env| {
                let drag: JObject = env.new_string(drag_id)?.into();
                let window: JObject = env.new_string(window_id)?.into();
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
            })
        });
    }

    fn on_drag_ended(&self, drag_id: String, accepted: bool) {
        let _ = with_env(|env| {
            env.with_local_frame(8, |env| {
                let drag: JObject = env.new_string(drag_id)?.into();
                let args = [
                    JValue::Object(&drag).as_jni(),
                    JValue::Bool(accepted as u8).as_jni(),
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
            })
        });
    }

    fn on_drag_icon(&self, drag_id: String, width: u32, height: u32, rgba: Vec<u8>) {
        let _ = with_env(|env| {
            env.with_local_frame(8, |env| {
                let drag: JObject = env.new_string(drag_id)?.into();
                let pixels: JObject = env.byte_array_from_slice(&rgba)?.into();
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
            })
        });
    }
}
// ---------------------------------------------------------------------------

fn err_json(code: i32, detail: &str) -> String {
    json!({ "ok": false, "errorCode": code, "detail": detail }).to_string()
}

fn to_jstring(env: &mut JNIEnv, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(v) => v.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn parse_window_id(env: &mut JNIEnv, s: &JString) -> Option<WindowId> {
    env.get_string(s).ok().map(|j| WindowId(j.into()))
}
fn load_methods(
    env: &mut JNIEnv,
    class: &jni::objects::JClass,
) -> Option<(
    jni::objects::JMethodID,
    jni::objects::JMethodID,
    jni::objects::JMethodID,
    jni::objects::JMethodID,
    jni::objects::JMethodID,
    jni::objects::JMethodID,
    jni::objects::JMethodID,
    jni::objects::JMethodID,
    jni::objects::JMethodID,
    jni::objects::JMethodID,
    jni::objects::JMethodID,
)> {
    Some((
        env.get_method_id(
            class,
            "onWindowRequest",
            "(Ljava/lang/String;Ljava/lang/String;ILjava/lang/String;IIIIIIIZ)V",
        )
        .ok()?,
        env.get_method_id(class, "onWindowResizeRequest", "(Ljava/lang/String;IIZ)V")
            .ok()?,
        env.get_method_id(class, "onWindowClose", "(Ljava/lang/String;)V")
            .ok()?,
        env.get_method_id(
            class,
            "onCloseEscalated",
            "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
        )
        .ok()?,
        env.get_method_id(class, "onFatal", "(ILjava/lang/String;)V")
            .ok()?,
        env.get_method_id(
            class,
            "onWindowParentChanged",
            "(Ljava/lang/String;Ljava/lang/String;)V",
        )
        .ok()?,
        env.get_method_id(
            class,
            "onWindowMetadataChanged",
            "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
        )
        .ok()?,
        env.get_method_id(
            class,
            "onWindowRejected",
            "(Ljava/lang/String;Ljava/lang/String;)V",
        )
        .ok()?,
        env.get_method_id(class, "onImeEnable", "(Ljava/lang/String;II)V")
            .ok()?,
        env.get_method_id(class, "onImeDisable", "(Ljava/lang/String;)V")
            .ok()?,
        env.get_method_id(class, "onGuestCopy", "([BLjava/lang/String;JZZ)V")
            .ok()?,
    ))
}
/// nativeStart(configJson: String, listener: CompositorListener): String
/// Returns `{"ok":true}` or `{"ok":false,"errorCode":5001,"detail":"..."}`.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeStart(
    mut env: JNIEnv,
    _this: JObject,
    config_json: JString,
    listener: JObject,
) -> jstring {
    tracing::info!(name: "native_start_progress", step = "config");
    let config_str: String = match env.get_string(&config_json) {
        Ok(s) => s.into(),
        Err(e) => return to_jstring(&mut env, &err_json(5001, &format!("{e}"))),
    };
    let config: CompositorConfig = match serde_json::from_str(&config_str) {
        Ok(c) => c,
        Err(e) => return to_jstring(&mut env, &err_json(5001, &format!("config parse: {e}"))),
    };

    tracing::info!(name: "native_start_progress", step = "vm");
    let vm = match env.get_java_vm() {
        Ok(vm) => vm,
        Err(e) => return to_jstring(&mut env, &err_json(5001, &format!("{e}"))),
    };
    // share ownership with the upcall path (compositor thread attaches later)
    let vm = Arc::new(vm);
    let _ = JAVA_VM.set(vm.clone());

    tracing::info!(name: "native_start_progress", step = "global_ref");
    let global_listener = match env.new_global_ref(listener) {
        Ok(g) => g,
        Err(e) => return to_jstring(&mut env, &err_json(5001, &format!("{e}"))),
    };

    let class = match env
        .find_class("com/zkwz/spatialstudio/compositor/CompositorNative$CompositorListener")
    {
        Ok(c) => c,
        Err(e) => return to_jstring(&mut env, &err_json(5001, &format!("{e}"))),
    };
    let Some((
        on_window_request,
        on_window_resize_request,
        on_window_close,
        on_close_escalated,
        on_fatal,
        on_window_parent_changed,
        on_window_metadata_changed,
        on_window_rejected,
        on_ime_enable,
        on_ime_disable,
        on_guest_copy,
    )) = load_methods(&mut env, &class)
    else {
        return to_jstring(&mut env, &err_json(5001, "listener methods missing"));
    };

    let callbacks = Arc::new(JniCompositorCallbacks {
        listener: global_listener,
        on_window_minimize_request: match env.get_method_id(
            &class,
            "onWindowMinimizeRequest",
            "(Ljava/lang/String;I)V",
        ) {
            Ok(method) => method,
            Err(_) => return to_jstring(&mut env, &err_json(5001, "minimize listener missing")),
        },
        on_window_request,
        on_window_frame_submitted: match env.get_method_id(
            &class,
            "onWindowFrameSubmitted",
            "(Ljava/lang/String;JIIIIIIIII)V",
        ) {
            Ok(method) => method,
            Err(_) => return to_jstring(&mut env, &err_json(5001, "frame listener missing")),
        },
        on_window_resize_request,
        on_window_close,
        on_close_escalated,
        on_fatal,
        on_window_parent_changed,
        on_window_metadata_changed,
        on_window_rejected,
        on_ime_enable,
        on_ime_disable,
        on_guest_copy,
        on_window_presentation_changed: match env.get_method_id(
            &class,
            "onWindowPresentationChanged",
            "(Ljava/lang/String;ZI)V",
        ) {
            Ok(method) => method,
            Err(_) => {
                return to_jstring(&mut env, &err_json(5001, "presentation listener missing"))
            }
        },
        on_ime_cursor: match env.get_method_id(&class, "onImeCursor", "(Ljava/lang/String;IIIIII)V")
        {
            Ok(method) => method,
            Err(_) => return to_jstring(&mut env, &err_json(5001, "IME cursor listener missing")),
        },
        on_drag_started: match env.get_method_id(
            &class,
            "onDragStarted",
            "(Ljava/lang/String;Ljava/lang/String;I)V",
        ) {
            Ok(method) => method,
            Err(_) => return to_jstring(&mut env, &err_json(5001, "drag listener missing")),
        },
        on_drag_ended: match env.get_method_id(&class, "onDragEnded", "(Ljava/lang/String;Z)V") {
            Ok(method) => method,
            Err(_) => return to_jstring(&mut env, &err_json(5001, "drag listener missing")),
        },
        on_drag_icon: match env.get_method_id(&class, "onDragIcon", "(Ljava/lang/String;II[B)V") {
            Ok(method) => method,
            Err(_) => return to_jstring(&mut env, &err_json(5001, "drag listener missing")),
        },
    });

    tracing::info!(name: "native_start_progress", step = "lock");
    let mut lock = compositor_lock().lock().unwrap();
    if ACTIVE_STOP_TOKEN.load(Ordering::SeqCst) != 0 {
        return to_jstring(&mut env, &err_json(5001, "session stop in progress"));
    }
    if lock.is_some() {
        return to_jstring(&mut env, &err_json(5001, "compositor already running"));
    }
    tracing::info!(name: "native_start_progress", step = "spawn");
    match wayland_core::start(config, vm.clone(), callbacks) {
        Ok(handle) => {
            COMPOSITOR_GENERATION.fetch_add(1, Ordering::SeqCst);
            *lock = Some(handle);
            to_jstring(&mut env, "{\"ok\":true}")
        }
        Err(e) => to_jstring(&mut env, &err_json(5001, &format!("{e}"))),
    }
}

/// nativeStop(): stops and joins the compositor thread.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeStop(
    _env: JNIEnv,
    _this: JObject,
) {
    tracing::info!(name: "native_start_progress", step = "lock");
    let mut lock = compositor_lock().lock().unwrap();
    if let Some(handle) = lock.take() {
        COMPOSITOR_GENERATION.fetch_add(1, Ordering::SeqCst);
        handle.stop();
    }
}

/// >0 is an owned stop permit; -1 means live shell roles; 0 means unknown/busy.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeBeginSessionStop(
    _env: JNIEnv,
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
        let Some(compositor) = lock.as_ref() else {
            return token as jlong;
        };
        sender = compositor.control_sender();
        generation = COMPOSITOR_GENERATION.load(Ordering::SeqCst);
    }
    let (reply, receive) = std::sync::mpsc::sync_channel(1);
    let _ = sender.send(ControlMsg::BeginSessionStop {
        token,
        discard_windows: discard_windows != 0,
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
    _env: JNIEnv,
    _this: JObject,
    token: jlong,
    stopped: jboolean,
) -> jboolean {
    if token <= 0 {
        return 0;
    }
    let token = token as u64;
    let mut lock = compositor_lock().lock().unwrap();
    if ACTIVE_STOP_TOKEN.load(Ordering::SeqCst) != token {
        return 0;
    }
    if stopped != 0 {
        if let Some(handle) = lock.take() {
            COMPOSITOR_GENERATION.fetch_add(1, Ordering::SeqCst);
            handle.stop();
        }
        ACTIVE_STOP_TOKEN.store(0, Ordering::SeqCst);
        return 1;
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
        (sent
            && matches!(
                receive.recv_timeout(std::time::Duration::from_millis(500)),
                Ok(true)
            )) as jboolean
    } else {
        ACTIVE_STOP_TOKEN.store(0, Ordering::SeqCst);
        1
    }
}

/// IO-only bounded query. -1 means unknown, never permission to stop.
/// Do not hold the lifecycle mutex while waiting: Surface/input downcalls use it too.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeCountToplevels(
    _env: JNIEnv,
    _this: JObject,
) -> jint {
    let (reply, receive) = std::sync::mpsc::sync_channel(1);
    let generation;
    {
        let Ok(lock) = compositor_lock().try_lock() else {
            return -1;
        };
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
    mut env: JNIEnv,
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
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return 0;
    };
    let Ok(global) = env.new_global_ref(surface) else {
        return 0;
    };
    let handle = SurfaceHandle(SURFACE_HANDLE_COUNTER.fetch_add(1, Ordering::Relaxed));
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::SurfaceReady {
            window_id,
            surface: global,
            handle,
            width,
            height,
            content_corner_radius,
            presentation_revision: presentation_revision as u32,
            render_width,
            render_height,
        });
        handle.0 as jlong
    } else {
        0
    }
}

/// IO-only: reply follows the GPU fences, not queue acceptance.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeFreezeFrame(
    mut env: JNIEnv,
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
    let Some(window_id) = parse_window_id(&mut env, &window_id) else { return 0 };
    if width <= 0 || height <= 0 || thumbnail_width <= 0 || thumbnail_height <= 0 ||
        thumbnail_width > 512 || thumbnail_height > 512 { return 0; }
    let (Ok(full), Ok(thumbnail)) = (env.new_global_ref(full), env.new_global_ref(thumbnail)) else { return 0 };
    let (reply, receive) = std::sync::mpsc::sync_channel(1);
    {
        let lock = compositor_lock().lock().unwrap();
        let Some(compositor) = lock.as_ref() else { return 0 };
        compositor.send(ControlMsg::FreezeFrame {
            window_id, handle: SurfaceHandle(handle as u64), revision: revision as u32,
            width, height, full, thumbnail, thumbnail_width, thumbnail_height, reply,
        });
    }
    matches!(receive.recv_timeout(std::time::Duration::from_secs(2)), Ok(true)) as jboolean
}

/// Both immutable buffers have completed producer fences. Acquire before queueing.
fn optional_mask(
    env: &mut JNIEnv,
    buffer: &JObject,
) -> Result<Option<host_renderer::FeatherBuffer>, ()> {
    if buffer.is_null() {
        return Ok(None);
    }
    if !env
        .is_instance_of(buffer, "android/hardware/HardwareBuffer")
        .unwrap_or(false)
        || env
            .call_method(buffer, "isClosed", "()Z", &[])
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
    mut env: JNIEnv,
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
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    let Ok(buffer) = optional_mask(&mut env, &buffer) else {
        return;
    };
    let Ok(previous) = optional_mask(&mut env, &previous) else {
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
    mut env: JNIEnv,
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
    let Ok(count) = env.get_array_length(&buffers) else {
        return;
    };
    if count < current_count
        || count - current_count > 3
        || env.get_array_length(&generations).ok() != Some(count)
        || env.get_array_length(&matrices).ok() != Some(count * 9)
    {
        return;
    }
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    let mut ids = [0i64; 6];
    let mut rows = [0f32; 6 * 9];
    let ids = &mut ids[..count as usize];
    let rows = &mut rows[..count as usize * 9];
    if env
        .get_long_array_region(&generations, 0, ids)
        .is_err()
        || env.get_float_array_region(&matrices, 0, rows).is_err()
        || ids.iter().any(|v| *v <= 0)
        || rows.iter().any(|v| !v.is_finite())
    {
        return;
    }
    let mut samples = Vec::with_capacity(count as usize);
    for index in 0..count {
        let Ok(object) = env.get_object_array_element(&buffers, index) else {
            return;
        };
        let Ok(Some(buffer)) = optional_mask(&mut env, &object) else {
            return;
        };
        let mut matrix = [0f32; 9];
        matrix.copy_from_slice(&rows[index as usize * 9..(index as usize + 1) * 9]);
        samples.push(host_renderer::FeatherSample {
            buffer,
            generation: ids[index as usize] as u64,
            matrix,
        });
    }
    if let Some(compositor) = compositor_lock().lock().unwrap().as_ref() {
        compositor.send(ControlMsg::FeatherContours {
            window_id,
            handle: SurfaceHandle(handle as u64),
            width,
            height,
            samples,
            current_count: current_count as usize,
            blend: blend.clamp(0., 1.),
        });
    }
}

/// Scalar-only progress, tied to the same target handle/size as its descriptor.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeFeatherBlend(
    mut env: JNIEnv,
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
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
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
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    width: jint,
    height: jint,
    render_width: jint,
    render_height: jint,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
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
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    left: jboolean,
    right: jboolean,
    top: jboolean,
    bottom: jboolean,
    fraction: jfloat,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::EdgeFade {
            window_id,
            left: left != 0,
            right: right != 0,
            top: top != 0,
            bottom: bottom != 0,
            fraction,
        });
    }
}

/// nativeSurfaceGone(windowId: String, handle: Long)
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeSurfaceGone(
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    handle: jlong,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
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

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativePointerMotion(
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    x: jdouble,
    y: jdouble,
    time_ms: jint,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    send_input(InputEvent::PointerMotion {
        window_id,
        x,
        y,
        time_ms: time_ms as u32,
    });
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativePointerButton(
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    button: jint,
    pressed: jboolean,
    time_ms: jint,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    send_input(InputEvent::PointerButton {
        window_id,
        button: button as u32,
        pressed: pressed != 0,
        time_ms: time_ms as u32,
    });
}

/// Request normal application close without destroying the PICO container.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeRequestApplicationClose(
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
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
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ForceStopApplication { window_id });
    }
}

/// nativeCloseWindow(windowId: String)
/// Host-side container close observed (PICO button or close API).
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeCloseWindow(
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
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
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    launch_id: JString,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    let Ok(launch_id) = env.get_string(&launch_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::SetLaunchId {
            window_id,
            launch_id: launch_id.into(),
        });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativePointerAxis(
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    vertical: jdouble,
    horizontal: jdouble,
    source: jint,
    time_ms: jint,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    send_input(InputEvent::PointerAxis {
        window_id,
        vertical,
        horizontal,
        source: if source == 1 {
            wayland_core::PointerAxisSource::Finger
        } else {
            wayland_core::PointerAxisSource::Wheel
        },
        time_ms: time_ms as u32,
    });
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativePointerFrame(
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    time_ms: jint,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    send_input(InputEvent::PointerFrame {
        window_id,
        time_ms: time_ms as u32,
    });
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeKey(
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    scan_code: jint,
    pressed: jboolean,
    time_ms: jint,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    send_input(InputEvent::Key {
        window_id,
        scan_code,
        pressed: pressed != 0,
        time_ms: time_ms as u32,
    });
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeFocus(
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    focused: jboolean,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::Focus {
            window_id,
            focused: focused != 0,
        });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeReadback(
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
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
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    level: jint,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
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
    _env: JNIEnv,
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
    _env: JNIEnv,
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
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
    level: jint,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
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
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
) {
    let Some(window_id) = parse_window_id(&mut env, &window_id) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::UnpinVisibility { window_id });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeImePreedit(
    mut env: JNIEnv,
    _this: JObject,
    text: JString,
    cursor_begin: jint,
    cursor_end: jint,
) {
    let Ok(j) = env.get_string(&text) else {
        return;
    };
    let text: String = j.into();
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
    mut env: JNIEnv,
    _this: JObject,
    text: JString,
) {
    let Ok(j) = env.get_string(&text) else {
        return;
    };
    let text: String = j.into();
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ImeCommit { text });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeImeDelete(
    _env: JNIEnv,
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
    mut env: JNIEnv,
    _this: JObject,
    window_id: JString,
) -> jstring {
    let Ok(id) = env.get_string(&window_id) else {
        return std::ptr::null_mut();
    };
    let window_id = WindowId(id.into());
    let (reply, receive) = std::sync::mpsc::channel();
    {
        let lock = compositor_lock().lock().unwrap();
        let Some(compositor) = lock.as_ref() else {
            return std::ptr::null_mut();
        };
        compositor.send(ControlMsg::ReadPrimarySelection { window_id, reply });
    }
    match receive
        .recv_timeout(std::time::Duration::from_millis(2000))
        .ok()
        .flatten()
    {
        Some(text) => env
            .new_string(text)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeClipboardSet(
    mut env: JNIEnv,
    _this: JObject,
    text: JString,
    copied_at: jlong,
) {
    let Ok(j) = env.get_string(&text) else {
        return;
    };
    let text: String = j.into();
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ClipboardSet { text, copied_at });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeClipboardSetImage(
    env: JNIEnv,
    _this: JObject,
    png: JByteArray,
) {
    let Ok(length) = env.get_array_length(&png) else {
        return;
    };
    if !(8..=16 * 1024 * 1024).contains(&length) {
        return;
    }
    let Ok(png) = env.convert_byte_array(&png) else {
        return;
    };
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::ClipboardSetImage { png });
    }
}

fn send_input(event: InputEvent) {
    let lock = compositor_lock().lock().unwrap();
    if let Some(compositor) = lock.as_ref() {
        compositor.send(ControlMsg::Input(event));
    }
}

/// nativeDragEvent: v1 opaque token routing, no file body and no blocking reply.
#[no_mangle]
pub extern "system" fn Java_com_zkwz_spatialstudio_compositor_CompositorNative_nativeDragEvent(
    mut env: JNIEnv,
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
    let Ok(id) = env.get_string(&drag_id) else {
        return;
    };
    let drag_id: String = id.into();
    if drag_id.len() != 36 {
        return;
    }
    let target = if target.is_null() {
        None
    } else {
        let Some(window) = parse_window_id(&mut env, &target) else {
            return;
        };
        if window.0.len() > 128 {
            return;
        }
        Some(window)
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
    mut env: JNIEnv,
    _this: JObject,
    fd: jint,
    dest_path: JString,
) -> jstring {
    #[cfg(unix)]
    {
        let dest: String = match env.get_string(&dest_path) {
            Ok(s) => s.into(),
            Err(e) => return to_jstring(&mut env, &err_json(4003, &format!("{e}"))),
        };
        let cancel = std::sync::atomic::AtomicBool::new(false);
        let mut progress = |_written: u64, _total: u64, _entry: &str| {};
        // SAFETY: fd is a valid open asset fd owned by the caller for the
        // duration of this call (borrowed, never closed here)
        let stats = unsafe {
            rootfs_extract::extract_fd(
                fd,
                std::path::Path::new(&dest),
                None,
                &mut progress,
                &cancel,
            )
        };
        match stats {
            Ok(s) => to_jstring(
                &mut env,
                &json!({
                    "ok": true,
                    "wroteBytes": s.wrote_bytes,
                    "entryCount": s.entry_count,
                    "problems": s.problems,
                })
                .to_string(),
            ),
            Err(e) => to_jstring(&mut env, &err_json(4003, &format!("{e}"))),
        }
    }
    #[cfg(not(unix))]
    {
        to_jstring(&mut env, &err_json(4003, "unix only"))
    }
}
