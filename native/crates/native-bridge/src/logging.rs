//! Native logging bridge: tracing → (a) Android logcat (INFO+), (b) private
//! rolling JSONL `files/logs/events-native-0.jsonl` (4 MiB x 5, schema-
//! compatible with the Kotlin diagnostics JSONL).
//!
//! Contract single source: `protocol/control-schema/v1.md` §native 组件与事件
//! 注册表. Device fact: PICO logcat drops DEBUG (`persist.log.tag=I`), so the
//! JSONL file is the only place DEBUG events survive.
//!
//! Frame-level metrics (frame_upload/frame_presented/input_event) are
//! rate-limited to one line per second per event name inside the JSONL layer.

use std::collections::HashMap;
use std::fs::{self, File, OpenOptions};
use std::io::Write;
use std::path::PathBuf;
use std::sync::{Mutex, OnceLock};
use std::time::{Instant, SystemTime, UNIX_EPOCH};

use serde_json::json;
use tracing::field::{Field, Visit};
use tracing::level_filters::LevelFilter;
use tracing::subscriber::Interest;
use tracing::{Event, Metadata, Subscriber};
use tracing_subscriber::layer::{Context, Layer};
use tracing_subscriber::prelude::*;
use tracing_subscriber::registry::LookupSpan;

pub const NATIVE_LOG_BASE: &str = "events-native";
pub const NATIVE_LOG_MAX_FILES: usize = 5;
pub const NATIVE_LOG_MAX_BYTES: u64 = 4 * 1024 * 1024;

/// Global marker: the global subscriber owns the layers for the process
/// lifetime; the marker makes `init` idempotent.
static LOG_INSTALLED: OnceLock<()> = OnceLock::new();

struct NativeJsonlLayer {
    dir: PathBuf,
    mono_start: Instant,
    state: Mutex<JsonlState>,
}

struct JsonlState {
    file: Option<File>,
    size: u64,
    rate: HashMap<String, Instant>,
}

impl NativeJsonlLayer {
    fn new(dir: PathBuf) -> Self {
        NativeJsonlLayer {
            dir,
            mono_start: Instant::now(),
            state: Mutex::new(JsonlState {
                file: None,
                size: 0,
                rate: HashMap::new(),
            }),
        }
    }

    fn open_current(state: &mut JsonlState, dir: &std::path::Path) -> Option<()> {
        if state.file.is_some() {
            return Some(());
        }
        let path = dir.join(format!("{NATIVE_LOG_BASE}-0.jsonl"));
        let f = OpenOptions::new()
            .create(true)
            .append(true)
            .open(path)
            .ok()?;
        let size = f.metadata().map(|m| m.len()).unwrap_or(0);
        state.file = Some(f);
        state.size = size;
        Some(())
    }

    fn rotate(state: &mut JsonlState, dir: &std::path::Path) {
        // Drop the handle first so host filesystems can rename the log.
        state.file = None;
        for i in (1..NATIVE_LOG_MAX_FILES).rev() {
            let from = dir.join(format!("{NATIVE_LOG_BASE}-{i}.jsonl"));
            let to = dir.join(format!("{NATIVE_LOG_BASE}-{}.jsonl", i + 1));
            if from.exists() {
                let _ = fs::rename(&from, &to);
            }
        }
        let cur = dir.join(format!("{NATIVE_LOG_BASE}-0.jsonl"));
        let first = dir.join(format!("{NATIVE_LOG_BASE}-1.jsonl"));
        if cur.exists() {
            let _ = fs::rename(&cur, &first);
        }
        state.size = 0;
        let _ = Self::open_current(state, dir);
    }

    fn write_line(&self, line: String) {
        let mut state = match self.state.lock() {
            Ok(s) => s,
            Err(_) => return,
        };
        if Self::open_current(&mut state, &self.dir).is_none() {
            return;
        }
        if state.size + line.len() as u64 > NATIVE_LOG_MAX_BYTES {
            Self::rotate(&mut state, &self.dir);
        }
        if let Some(f) = state.file.as_mut() {
            if f.write_all(line.as_bytes()).is_ok() {
                let _ = f.write_all(b"\n");
                let _ = f.flush();
                state.size += line.len() as u64 + 1;
            }
        }
    }
}

/// Events written at most once per second (high-volume auxiliaries; the
/// emitters aggregate, the layer only guards the file from flood).
/// NOTE: `frame_presented` is deliberately NOT throttled: it is the
/// per-frame measurement surface for bench-phase4 (P50/P95); the rolling
/// 1MiB rotation bounds the volume for short benchmarks.
fn is_rate_limited(event_name: &str) -> bool {
    matches!(event_name, "frame_upload" | "input_event")
}

impl<S> Layer<S> for NativeJsonlLayer
where
    S: Subscriber + for<'a> LookupSpan<'a>,
{
    fn register_callsite(&self, _meta: &'static Metadata<'static>) -> Interest {
        Interest::always()
    }

    fn on_event(&self, event: &Event<'_>, _ctx: Context<'_, S>) {
        let meta = event.metadata();
        let name = meta.name();
        if is_rate_limited(name) {
            let now = Instant::now();
            let mut state = match self.state.lock() {
                Ok(s) => s,
                Err(_) => return,
            };
            let allowed = state
                .rate
                .get(name)
                .map(|t| now.duration_since(*t).as_millis() >= 1000)
                .unwrap_or(true);
            if allowed {
                state.rate.insert(name.to_string(), now);
            } else {
                return;
            }
        }

        let mut visitor = JsonlVisitor::default();
        event.record(&mut visitor);
        let mut obj = visitor.map;

        obj.insert(
            "timestampMono".into(),
            json!(self.mono_start.elapsed().as_millis() as u64),
        );
        obj.insert(
            "timestampWall".into(),
            json!(SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .map(|d| d.as_millis() as u64)
                .unwrap_or(0)),
        );
        // schema top-level keys; everything else stays inside the event object
        let component = extract(&mut obj, "component");
        obj.insert("component".into(), json!(component));
        obj.insert("level".into(), json!(meta.level().as_str().to_lowercase()));
        obj.insert("event".into(), json!(name));

        let line = serde_json::to_string(&obj).unwrap_or_else(|_| "{}".into());
        self.write_line(line);
    }
}

/// Remove a key from the map (defaulting to ""), keeping schema keys flat.
fn extract(map: &mut serde_json::Map<String, serde_json::Value>, key: &str) -> String {
    match map.remove(key) {
        Some(serde_json::Value::String(s)) => s,
        Some(v) => v.to_string(),
        None => String::new(),
    }
}

#[derive(Default)]
struct JsonlVisitor {
    map: serde_json::Map<String, serde_json::Value>,
}

impl Visit for JsonlVisitor {
    fn record_debug(&mut self, field: &Field, value: &dyn std::fmt::Debug) {
        self.map
            .insert(field.name().into(), json!(format!("{value:?}")));
    }

    fn record_str(&mut self, field: &Field, value: &str) {
        self.map.insert(field.name().into(), json!(value));
    }

    fn record_i64(&mut self, field: &Field, value: i64) {
        self.map.insert(field.name().into(), json!(value));
    }

    fn record_u64(&mut self, field: &Field, value: u64) {
        self.map.insert(field.name().into(), json!(value));
    }

    fn record_bool(&mut self, field: &Field, value: bool) {
        self.map.insert(field.name().into(), json!(value));
    }
}

/// Initializes the global tracing subscriber: logcat (INFO+) + rolling JSONL.
/// Idempotent: subsequent calls are ignored. `min_level`: "debug" | "info".
pub fn init_native_logging(logs_dir: &str, min_level: &str) {
    if LOG_INSTALLED.get().is_some() {
        return;
    }
    let max_level = match min_level {
        "debug" => LevelFilter::DEBUG,
        _ => LevelFilter::INFO,
    };
    let _ = fs::create_dir_all(logs_dir);
    let jsonl = NativeJsonlLayer::new(PathBuf::from(logs_dir));

    // logcat layer: fixed android tag (non-user input)
    let logcat = match tracing_android::layer("SpatialNative") {
        Ok(l) => l,
        Err(_) => return,
    };

    let subscriber = tracing_subscriber::registry()
        .with(logcat.with_filter(max_level))
        .with(jsonl.with_filter(max_level));

    if tracing::subscriber::set_global_default(subscriber).is_ok() {
        let _ = LOG_INSTALLED.set(());
        // first line proves the bridge is alive (device smoke asserts this)
        tracing::info!(name: "native_logging_initialized", min_level = min_level);
    }
}

// ---------------------------------------------------------------------------
// JNI entry (symbol MUST match com.zkwz.spatialstudio.NativeBridge)
// ---------------------------------------------------------------------------

#[cfg(unix)]
pub fn jni_init_logging(
    mut env: jni::JNIEnv,
    logs_dir: &jni::objects::JString,
    min_level: &jni::objects::JString,
) {
    let dir: String = match env.get_string(logs_dir) {
        Ok(s) => s.into(),
        Err(_) => return,
    };
    let level: String = match env.get_string(min_level) {
        Ok(s) => s.into(),
        Err(_) => return,
    };
    init_native_logging(&dir, &level);
}

#[cfg(not(unix))]
pub fn jni_init_logging(
    _env: &jni::JNIEnv,
    _logs_dir: &jni::objects::JString,
    _min_level: &jni::objects::JString,
) {
}
