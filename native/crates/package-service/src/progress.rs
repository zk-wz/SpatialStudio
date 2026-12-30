use crate::{
    ffi::*,
    protocol::{ok, Error, Op, Result, Targets},
    socket::{Peer, Server},
};
use serde::Serialize;
use serde_json::json;
use std::{
    cell::Cell,
    ffi::{c_char, c_int, c_void, CStr, OsStr},
    fs,
    os::unix::ffi::OsStrExt,
    ptr::{self, NonNull},
    sync::{Arc, Mutex},
    thread::{self, JoinHandle},
    time::Duration,
};

#[derive(Clone, Copy, PartialEq, Eq, Serialize)]
pub enum Phase {
    Resolving,
    Downloading,
    Verifying,
    LoadingPackages,
    PreparingInstall,
    Committing,
    PostProcessing,
}

pub struct Monitor<'a> {
    server: &'a Server,
    generation: i32,
    tx: &'a str,
    pub targets: &'a Targets,
    phase: Cell<Phase>,
    cancel: Cell<bool>,
    writing: Cell<bool>,
    output: Option<Arc<Mutex<Output>>>,
}
impl<'a> Monitor<'a> {
    pub fn resolving(server: &'a Server, generation: i32, targets: &'a Targets) -> Self {
        Self {
            server,
            generation,
            tx: "",
            targets,
            phase: Cell::new(Phase::Resolving),
            cancel: Cell::new(false),
            writing: Cell::new(false),
            output: None,
        }
    }
    pub fn committing(
        server: &'a Server,
        generation: i32,
        targets: &'a Targets,
        tx: &'a str,
        peer: &Peer,
        id: &str,
    ) -> Self {
        let output = peer.0.try_clone().ok().map(|stream| {
            Arc::new(Mutex::new(Output {
                peer: Some(Peer(stream)),
                id: id.into(),
                tx: tx.into(),
                loading: None,
            }))
        });
        Self {
            tx,
            output,
            phase: Cell::new(Phase::Downloading),
            ..Self::resolving(server, generation, targets)
        }
    }
    pub fn cancelled(&self) -> bool {
        self.cancel.get()
            && !self.writing.get()
            && matches!(self.phase.get(), Phase::Resolving | Phase::Downloading)
    }
    pub fn writing(&self) -> bool {
        self.writing.get()
    }
    fn pump(&self, h: NonNull<alpm_handle_t>) {
        self.server.controls(|peer,r| {
            let id=&r.id;
            let result=match r.op {
                Op::Status=>ok(id,json!({"phase":self.phase.get(),"tx":self.tx,"busy":true,"cancelRequested":self.cancel.get(),"generation":self.generation})),
                Op::Recovery=>ok(id,json!({"recoveryRequired":false,"detail":"","generation":self.generation})),
                Op::Cancel(tx) if self.tx.is_empty() || tx==self.tx => {
                    self.cancel.set(true);
                    let immediate=self.cancelled();
                    if immediate {
                        // SAFETY: the only reentrant mutation allowed by libalpm;
                        // this is the live handle of the synchronous operation.
                        unsafe {alpm_trans_interrupt(h.as_ptr());}
                    }
                    ok(id,json!({"deferred":!immediate}))
                }
                Op::Cancel(_)=>Err(Error::new(7003,"tx mismatch")),
                _=>Err(Error::BUSY),
            };
            peer.reply(id,result);
        });
    }
}

struct Load {
    name: String,
    filename: Vec<u8>,
    size: i64,
    reported: i64,
}
struct Output {
    peer: Option<Peer>,
    id: String,
    tx: String,
    loading: Option<Load>,
}
impl Output {
    fn send(
        &mut self,
        phase: Phase,
        name: &str,
        percent: Option<i32>,
        bytes: i64,
        total: i64,
        optional: bool,
    ) -> bool {
        let Some(peer) = &self.peer else { return false };
        let phase = match phase {
            Phase::Resolving => return false,
            Phase::Downloading => "Downloading",
            Phase::Verifying => "Verifying",
            Phase::LoadingPackages => "LoadingPackages",
            Phase::PreparingInstall => "PreparingInstall",
            Phase::Committing => "Committing",
            Phase::PostProcessing => "Reindexing",
        };
        #[derive(Serialize)]
        #[serde(rename_all = "camelCase")]
        struct Event<'a> {
            v: u8,
            r#type: &'static str,
            id: &'a str,
            tx: &'a str,
            phase: &'static str,
            percent: Option<i32>,
            bytes: i64,
            total_bytes: i64,
            package: &'a str,
            message: &'static str,
        }
        let event = Event {
            v: 5,
            r#type: "event",
            id: &self.id,
            tx: &self.tx,
            phase,
            percent,
            bytes,
            total_bytes: total,
            package: name,
            message: "",
        };
        let line = serde_json::to_vec(&event).unwrap();
        match peer.send(line, optional) {
            Ok(sent) => sent,
            Err(_) => {
                self.peer = None;
                false
            }
        }
    }
    fn sample(&mut self) -> bool {
        let Some(mut load) = self.loading.take() else {
            return false;
        };
        if self.peer.is_none() {
            return false;
        }
        if let Some(offset) =
            position(&load).filter(|offset| *offset > load.reported && *offset <= load.size)
        {
            if self.send(
                Phase::LoadingPackages,
                &load.name,
                percentage(offset, load.size),
                offset,
                load.size,
                true,
            ) {
                load.reported = offset;
            }
        }
        self.loading = Some(load);
        true
    }
}
fn percentage(done: i64, total: i64) -> Option<i32> {
    (total > 0).then(|| ((i128::from(done) * 100 / i128::from(total)).clamp(0, 100)) as i32)
}
fn position(load: &Load) -> Option<i64> {
    for entry in fs::read_dir("/proc/self/fd").ok()?.flatten() {
        let Ok(path) = fs::read_link(entry.path()) else {
            continue;
        };
        if path.file_name() != Some(OsStr::from_bytes(&load.filename)) {
            continue;
        }
        let Ok(meta) = fs::metadata(entry.path()) else {
            continue;
        };
        if !meta.is_file() || meta.len() != load.size as u64 {
            continue;
        }
        // No borrowed descriptor can be constructed for a different thread's fd.
        let info =
            fs::read_to_string(std::path::Path::new("/proc/self/fdinfo").join(entry.file_name()))
                .ok()?;
        return info
            .lines()
            .find_map(|l| l.strip_prefix("pos:")?.trim().parse().ok());
    }
    None
}

// libalpm may call back while its package list is being consumed. The context
// exists for one synchronous operation. No callback ever borrows the service or
// an active &mut Handle. The sampler sees only an owned filename and byte count.
struct Context<'a> {
    h: NonNull<alpm_handle_t>,
    run: &'a Monitor<'a>,
    bytes: i64,
    total: i64,
    target: *mut alpm_list_t,
    index: usize,
    sampler: Option<JoinHandle<()>>,
}
impl Context<'_> {
    fn stop(&mut self) {
        if let Some(thread) = self.sampler.take() {
            if let Some(out) = &self.run.output {
                out.lock().unwrap().loading = None;
            }
            thread.thread().unpark();
            let _ = thread.join();
        }
        self.target = ptr::null_mut();
    }
    fn emit(&self, phase: Phase, name: &str, pct: Option<i32>) {
        if !self.run.tx.is_empty() {
            self.run.phase.set(phase);
            if let Some(out) = &self.run.output {
                out.lock()
                    .unwrap()
                    .send(phase, name, pct, self.bytes, self.total, false);
            }
        }
    }
    fn loading(&mut self, current: usize, count: usize) {
        if current >= count {
            return;
        }
        let Some(out) = &self.run.output else { return };
        // SAFETY: the load-event list is valid only from LOAD_START to LOAD_DONE.
        // Advance monotonically, copying strings before the callback returns.
        let (name, filename, size) = unsafe {
            while !self.target.is_null() && self.index < current {
                self.target = (*self.target).next;
                self.index += 1;
            }
            let Some(item) = self.target.as_ref() else {
                return;
            };
            let pkg = item.data.cast::<alpm_pkg_t>();
            let size = if alpm_pkg_get_origin(pkg) == ALPM_PKG_FROM_SYNCDB {
                alpm_pkg_get_size(pkg)
            } else {
                0
            };
            (
                text(alpm_pkg_get_name(pkg)).to_owned(),
                text(alpm_pkg_get_filename(pkg)).as_bytes().to_vec(),
                size,
            )
        };
        let mut state = out.lock().unwrap();
        state.send(Phase::LoadingPackages, &name, None, 0, 0, true);
        let active =
            state.peer.is_some() && size > 0 && !filename.is_empty() && filename.len() <= 255;
        state.loading = Some(Load {
            name,
            filename,
            size: if active { size } else { 0 },
            reported: 0,
        });
        drop(state);
        if !active {
            return;
        }
        if let Some(worker) = &self.sampler {
            worker.thread().unpark();
            return;
        }
        let out = Arc::clone(out);
        self.sampler = thread::Builder::new()
            .name("package-load".into())
            .spawn(move || {
                while out.lock().unwrap().sample() {
                    thread::park_timeout(Duration::from_millis(500));
                }
            })
            .ok();
    }
}
impl Drop for Context<'_> {
    fn drop(&mut self) {
        let h = self.h.as_ptr();
        // SAFETY: the handle outlives the callback registration, including setup errors.
        unsafe {
            alpm_option_set_eventcb(h, None, ptr::null_mut());
            alpm_option_set_progresscb(h, None, ptr::null_mut());
            alpm_option_set_dlcb(h, None, ptr::null_mut());
            alpm_option_set_questioncb(h, None, ptr::null_mut());
        }
        self.stop();
    }
}
pub fn observe<T>(
    handle: NonNull<alpm_handle_t>,
    run: &Monitor<'_>,
    operation: impl FnOnce() -> T,
) -> Result<T> {
    let mut ctx = Context {
        h: handle,
        run,
        bytes: 0,
        total: 0,
        target: ptr::null_mut(),
        index: 0,
        sampler: None,
    };
    let ptr = ptr::from_mut(&mut ctx).cast();
    let h = handle.as_ptr();
    // SAFETY: synchronous callbacks run serially on this thread. Context stays
    // in place until unregistering; no userdata or C reference reaches the sampler.
    unsafe {
        if alpm_option_set_eventcb(h, Some(event), ptr) != 0
            || alpm_option_set_progresscb(h, Some(progress), ptr) != 0
            || alpm_option_set_dlcb(h, Some(download), ptr) != 0
            || alpm_option_set_questioncb(h, Some(question), ptr) != 0
        {
            return Err(Error::DB);
        }
    }
    run.pump(handle);
    if run.cancelled() {
        return Err(Error::CANCEL);
    }
    Ok(operation())
}

unsafe fn text<'a>(ptr: *const c_char) -> &'a str {
    // SAFETY: only callback strings are passed, borrowed for the callback duration.
    if ptr.is_null() {
        ""
    } else {
        unsafe { CStr::from_ptr(ptr) }.to_str().unwrap_or_default()
    }
}
unsafe extern "C" fn question(ctx: *mut c_void, q: *mut alpm_question_t) {
    // SAFETY: the common tag selects the live member. The answer field immediately
    // follows it in every question variant, as specified by alpm_question_any_t.
    unsafe {
        let c = &*ctx.cast::<Context>();
        let Some(q) = q.as_mut() else { return };
        let explicit = |p| c.run.targets.explicit(text(alpm_pkg_get_name(p)));
        q.any.answer = match q.type_ {
            ALPM_QUESTION_INSTALL_IGNOREPKG => explicit(q.install_ignorepkg.pkg),
            ALPM_QUESTION_REPLACE_PKG => {
                alpm_pkg_should_ignore(c.h.as_ptr(), q.replace.oldpkg) == 0
                    || explicit(q.replace.oldpkg)
            }
            ALPM_QUESTION_CONFLICT_PKG => true,
            _ => false, // first provider; never import a key or drop an unresolved target
        } as i32;
    }
}
unsafe extern "C" fn event(ctx: *mut c_void, event: *mut alpm_event_t) {
    // SAFETY: only the tagged member of this synchronous event is accessed.
    unsafe {
        let c = &mut *ctx.cast::<Context>();
        if let Some(e) = event.as_ref().filter(|_| !c.run.tx.is_empty()) {
            let mut name = "";
            let phase = match e.type_ {
                ALPM_EVENT_DB_RETRIEVE_START
                | ALPM_EVENT_DB_RETRIEVE_DONE
                | ALPM_EVENT_DB_RETRIEVE_FAILED
                | ALPM_EVENT_PKG_RETRIEVE_START
                | ALPM_EVENT_PKG_RETRIEVE_DONE
                | ALPM_EVENT_PKG_RETRIEVE_FAILED => {
                    if e.type_ == ALPM_EVENT_PKG_RETRIEVE_START {
                        c.total = e.pkg_retrieve.total_size;
                    }
                    Some(Phase::Downloading)
                }
                ALPM_EVENT_INTEGRITY_START
                | ALPM_EVENT_INTEGRITY_DONE
                | ALPM_EVENT_KEYRING_START
                | ALPM_EVENT_KEYRING_DONE => Some(Phase::Verifying),
                ALPM_EVENT_LOAD_START => {
                    c.target = alpm_trans_get_add(c.h.as_ptr());
                    c.index = 0;
                    c.bytes = 0;
                    c.total = 0;
                    Some(Phase::LoadingPackages)
                }
                ALPM_EVENT_LOAD_DONE => {
                    c.stop();
                    Some(Phase::PreparingInstall)
                }
                ALPM_EVENT_HOOK_START | ALPM_EVENT_TRANSACTION_START => {
                    c.run.writing.set(true);
                    Some(
                        if e.type_ == ALPM_EVENT_HOOK_START
                            && e.hook.when == ALPM_HOOK_POST_TRANSACTION
                        {
                            Phase::PostProcessing
                        } else {
                            Phase::Committing
                        },
                    )
                }
                ALPM_EVENT_HOOK_DONE | ALPM_EVENT_TRANSACTION_DONE => Some(Phase::PostProcessing),
                ALPM_EVENT_PACKAGE_OPERATION_START => {
                    let op = e.package_operation;
                    let p = if op.newpkg.is_null() {
                        op.oldpkg
                    } else {
                        op.newpkg
                    };
                    if !p.is_null() {
                        name = text(alpm_pkg_get_name(p));
                    }
                    Some(c.run.phase.get())
                }
                _ => None,
            };
            if let Some(phase) = phase {
                c.emit(phase, name, None);
            }
        }
        c.run.pump(c.h);
    }
}
unsafe extern "C" fn progress(
    ctx: *mut c_void,
    kind: alpm_progress_t,
    pkg: *const c_char,
    percent: c_int,
    count: usize,
    current: usize,
) {
    // SAFETY: synchronous callback with a borrowed, nullable package name.
    unsafe {
        let c = &mut *ctx.cast::<Context>();
        if !c.run.tx.is_empty() {
            if kind == ALPM_PROGRESS_LOAD_START {
                c.loading(current, count);
            } else {
                let phase = match kind {
                    ALPM_PROGRESS_INTEGRITY_START | ALPM_PROGRESS_KEYRING_START => {
                        Some(Phase::Verifying)
                    }
                    _ => match c.run.phase.get() {
                        Phase::PreparingInstall => None,
                        p @ (Phase::Downloading | Phase::Verifying) => Some(p),
                        _ => {
                            c.run.writing.set(true);
                            Some(Phase::Committing)
                        }
                    },
                };
                if let Some(phase) = phase {
                    c.emit(
                        phase,
                        text(pkg),
                        (0..=100).contains(&percent).then_some(percent),
                    );
                }
            }
        }
        c.run.pump(c.h);
    }
}
unsafe extern "C" fn download(
    ctx: *mut c_void,
    file: *const c_char,
    kind: alpm_download_event_type_t,
    data: *mut c_void,
) {
    // SAFETY: data's dynamic type is given by the event tag; no pointer is retained.
    unsafe {
        let c = &mut *ctx.cast::<Context>();
        if !c.run.tx.is_empty() {
            let pct = match kind {
                ALPM_DOWNLOAD_PROGRESS if !data.is_null() => {
                    let p = &*data.cast::<alpm_download_event_progress_t>();
                    c.bytes = p.downloaded;
                    c.total = p.total;
                    percentage(c.bytes, c.total)
                }
                ALPM_DOWNLOAD_COMPLETED if !data.is_null() => {
                    let p = &*data.cast::<alpm_download_event_completed_t>();
                    if p.total > 0 {
                        c.total = p.total;
                    }
                    c.bytes = c.total;
                    Some(100)
                }
                _ => None,
            };
            c.emit(Phase::Downloading, text(file), pct);
        }
        c.run.pump(c.h);
    }
}
