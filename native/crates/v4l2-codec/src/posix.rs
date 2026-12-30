//! Opt-in libc diagnostic. A carrier is just an eventfd number. Registry entries
//! and in-flight calls share the same Session; only its last owner joins the pump.
use super::{errno, fail, sv4l2_mmap, Device, Hooks, Result};
use libc::{c_char, c_int, c_ulong, c_void, EBADF, EBUSY, EINVAL, EMFILE, EOPNOTSUPP};
use std::cell::RefCell;
use std::ffi::CStr;
use std::io::Write;
use std::os::fd::{AsRawFd, FromRawFd, IntoRawFd, OwnedFd, RawFd};
use std::sync::{Arc, Condvar, Mutex, MutexGuard, Weak};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};

const DEVICES: usize = 4;
const ALIASES: usize = 128;

#[derive(Default)]
struct Activity {
    stop: bool,
    paused: bool,
    busy: bool,
    reported: bool,
    diagnostics: u32,
    calls: u64,
    pumps: u64,
    wait: Duration,
    work: Duration,
}

struct Worker {
    codec: Box<Device>,
    lock: Mutex<Activity>,
    idle: Condvar,
}

// SAFETY: all Device access is serialized by lock. During a yield the single
// pump uses only its pinned packet/transport/frame. Callers can access queues
// then but control operations wait for busy=false; none can replace storage.
unsafe impl Send for Worker {}
unsafe impl Sync for Worker {}

struct Lease<'a> {
    lock: &'a Mutex<Activity>,
    guard: Option<MutexGuard<'a, Activity>>,
}

extern "C" fn unlock(context: *mut c_void) {
    // SAFETY: installed only around one synchronous poll on this worker's stack.
    let lease = unsafe { &mut *context.cast::<Lease<'_>>() };
    lease.guard.take();
}

extern "C" fn relock(context: *mut c_void) {
    // SAFETY: paired with unlock before poll returns or touches either queue.
    let lease = unsafe { &mut *context.cast::<Lease<'_>>() };
    lease.guard = Some(lease.lock.lock().unwrap());
}

impl Worker {
    fn enter(&self, control: bool) -> MutexGuard<'_, Activity> {
        let start = Instant::now();
        let mut guard = self.lock.lock().unwrap();
        guard.wait += start.elapsed();
        guard.calls += 1;
        self.idle
            .wait_while(guard, |s| s.paused || (control && s.busy))
            .unwrap()
    }

    fn identity(&self, state: &mut Activity) {
        let link = self.codec.link.borrow();
        if let Some(link) = link.as_ref() {
            if !state.reported && link.name[0] != 0 {
                let name = CStr::from_bytes_until_nul(&link.name).unwrap();
                let _ = writeln!(
                    std::io::stderr(),
                    "SPATIAL_V4L2_CODEC name={} dispatch=libc-diagnostic",
                    name.to_string_lossy()
                );
                state.reported = true;
            }
        } else {
            state.reported = false;
        }
    }

    fn run(&self) {
        loop {
            let guard = self.lock.lock().unwrap();
            let mut state = self.idle.wait_while(guard, |s| s.paused).unwrap();
            if state.stop {
                return;
            }
            if self.codec.active() {
                let start = Instant::now();
                state.busy = true;
                let mut lease = Lease {
                    lock: &self.lock,
                    guard: Some(state),
                };
                self.codec.hooks.set(Hooks {
                    unlock: Some(unlock),
                    lock: Some(relock),
                    context: (&raw mut lease).cast(),
                });
                // poll latches the original error for POLLERR and all later ioctls.
                let _ = self.codec.poll(0);
                self.codec.hooks.set(Hooks::default());
                state = lease.guard.take().unwrap();
                state.busy = false;
                state.work += start.elapsed();
                state.pumps += 1;
                self.idle.notify_all();
                self.identity(&mut state);
            }
            drop(state);
            thread::sleep(Duration::from_millis(1));
        }
    }
}

struct Session {
    worker: Arc<Worker>,
    thread: Option<JoinHandle<()>>,
}

impl Drop for Session {
    fn drop(&mut self) {
        self.worker.lock.lock().unwrap().stop = true;
        self.thread.take().unwrap().join().unwrap();
        let s = self.worker.lock.lock().unwrap();
        let _ = writeln!(
            std::io::stderr(),
            "SPATIAL_V4L2_TIMING callerWaitMs={:.3} workerMs={:.3} calls={} pumps={}",
            s.wait.as_secs_f64() * 1000.0,
            s.work.as_secs_f64() * 1000.0,
            s.calls,
            s.pumps
        );
    }
}

struct Entry {
    fd: RawFd,
    // Inherited carriers remain recognizable but cannot access vanished workers.
    session: Option<Arc<Session>>,
}

struct Registry {
    entries: [Option<Entry>; ALIASES],
    workers: [Weak<Worker>; DEVICES],
}

impl Registry {
    fn index(&self, fd: RawFd) -> Option<usize> {
        self.entries
            .iter()
            .position(|e| e.as_ref().is_some_and(|entry| entry.fd == fd))
    }

    fn vacant(&self) -> Result<usize> {
        self.entries.iter().position(Option::is_none).ok_or(EMFILE)
    }

    fn get(&self, fd: RawFd) -> Result<Option<Arc<Session>>> {
        self.index(fd)
            .map(|i| {
                self.entries[i]
                    .as_ref()
                    .unwrap()
                    .session
                    .clone()
                    .ok_or(EOPNOTSUPP)
            })
            .transpose()
    }
}

static TABLE: Mutex<Registry> = Mutex::new(Registry {
    entries: [const { None }; ALIASES],
    workers: [const { Weak::new() }; DEVICES],
});
static FORK: Mutex<()> = Mutex::new(());

// Never wait for a worker while holding TABLE: its poll/close can reenter libc.
// Keep the two guards on the forking thread through pthread_atfork's three hooks.
struct Frozen {
    table: MutexGuard<'static, Registry>,
    workers: [Option<Arc<Worker>>; DEVICES],
    gate: MutexGuard<'static, ()>,
}
thread_local! {
    static FROZEN: RefCell<Option<Frozen>> = const { RefCell::new(None) };
}

#[no_mangle]
extern "C" fn diagnostic_before_fork() {
    let gate = FORK.lock().unwrap();
    let workers = TABLE.lock().unwrap().workers.each_ref().map(Weak::upgrade);
    for worker in workers.iter().flatten() {
        let mut state = worker.lock.lock().unwrap();
        state.paused = true;
        drop(worker.idle.wait_while(state, |s| s.busy).unwrap());
    }
    FROZEN.with(|slot| {
        slot.replace(Some(Frozen {
            table: TABLE.lock().unwrap(),
            workers,
            gate,
        }))
    });
}

#[no_mangle]
extern "C" fn diagnostic_after_fork(child: bool) {
    let Frozen {
        mut table,
        workers,
        gate,
    } = FROZEN.with(|slot| slot.take().unwrap());
    if child {
        for worker in workers.iter().flatten() {
            worker.codec.child_detach();
        }
        // No allocator, joining or Drop on objects inherited from missing threads.
        for entry in table.entries.iter_mut().flatten() {
            std::mem::forget(entry.session.take());
        }
        for weak in &mut table.workers {
            std::mem::forget(std::mem::take(weak));
        }
        std::mem::forget(workers);
        drop(table);
    } else {
        drop(table);
        for worker in workers.iter().flatten() {
            worker.lock.lock().unwrap().paused = false;
            worker.idle.notify_all();
        }
    }
    drop(gate);
}

type Create = unsafe extern "C" fn(*const c_char, u32, u32) -> *mut Device;

#[no_mangle]
extern "C" fn diagnostic_open(
    name: *const c_char,
    uid: u32,
    flags: c_int,
    create: Create,
) -> RawFd {
    let _gate = FORK.lock().unwrap();
    let result = (|| {
        let slot = TABLE
            .lock()
            .unwrap()
            .workers
            .iter()
            .position(|w| w.strong_count() == 0)
            .ok_or(EBUSY)?;
        // SAFETY: C passes its sv4l2_create with a live endpoint. Take exclusive
        // ownership of the same Box otherwise reclaimed by sv4l2_destroy.
        let codec = unsafe { create(name, uid, 60) };
        if codec.is_null() {
            return Err(errno());
        }
        let codec = unsafe { Box::from_raw(codec) };
        let mode = libc::EFD_NONBLOCK | (flags & libc::O_CLOEXEC);
        // SAFETY: eventfd returns a fresh carrier which we retain until published.
        let raw = unsafe { libc::eventfd(0, mode) };
        if raw < 0 {
            return Err(errno());
        }
        let carrier = unsafe { OwnedFd::from_raw_fd(raw) };
        let index = TABLE.lock().unwrap().vacant()?;
        let worker = Arc::new(Worker {
            codec,
            lock: Mutex::default(),
            idle: Condvar::new(),
        });
        let pump = worker.clone();
        let thread = thread::Builder::new()
            .spawn(move || pump.run())
            .map_err(|e| e.raw_os_error().unwrap_or(libc::EAGAIN))?;
        let mut table = TABLE.lock().unwrap();
        table.workers[slot] = Arc::downgrade(&worker);
        table.entries[index] = Some(Entry {
            fd: carrier.as_raw_fd(),
            session: Some(Arc::new(Session {
                worker,
                thread: Some(thread),
            })),
        });
        Ok(carrier.into_raw_fd())
    })();
    result.unwrap_or_else(|e| fail(e, -1))
}

#[no_mangle]
extern "C" fn diagnostic_is_media(fd: RawFd) -> bool {
    TABLE.lock().unwrap().index(fd).is_some()
}

#[no_mangle]
extern "C" fn diagnostic_close(fd: RawFd) -> c_int {
    // Ordinary private descriptors can be closed by a worker while fork waits.
    let table = TABLE.lock().unwrap();
    if table.index(fd).is_none() {
        // SAFETY: forward an ordinary close without interposition recursion.
        return unsafe { libc::syscall(libc::SYS_close, fd) as c_int };
    }
    drop(table);
    let _gate = FORK.lock().unwrap();
    let mut table = TABLE.lock().unwrap();
    let removed = table.index(fd).and_then(|i| table.entries[i].take());
    // SAFETY: carrier removal and kernel close are serialized with alias changes.
    let result = unsafe { libc::syscall(libc::SYS_close, fd) as c_int };
    let saved = errno();
    drop(table);
    drop(removed);
    fail(saved, result)
}

#[no_mangle]
extern "C" fn diagnostic_in_range(first: u32, last: u32) -> c_int {
    TABLE
        .lock()
        .unwrap()
        .entries
        .iter()
        .flatten()
        .find(|e| (first..=last).contains(&(e.fd as u32)))
        .map_or(-1, |e| e.fd)
}

#[no_mangle]
extern "C" fn diagnostic_dup(fd: RawFd, command: c_int, arg: c_ulong) -> RawFd {
    let _gate = FORK.lock().unwrap();
    let mut table = TABLE.lock().unwrap();
    let session = match table.get(fd) {
        Ok(session) => session,
        Err(e) => return fail(e, -1),
    };
    // SAFETY: -1 selects dup, otherwise fcntl's F_DUPFD[_CLOEXEC] integer ABI.
    let newfd = unsafe {
        if command == -1 {
            libc::syscall(libc::SYS_dup, fd)
        } else {
            libc::syscall(libc::SYS_fcntl, fd, command, arg)
        }
    } as RawFd;
    if newfd >= 0 && session.is_some() {
        let Ok(index) = table.vacant() else {
            // SAFETY: never published, still our fresh duplicate.
            unsafe { libc::syscall(libc::SYS_close, newfd) };
            return fail(EMFILE, -1);
        };
        table.entries[index] = Some(Entry { fd: newfd, session });
    }
    newfd
}

#[no_mangle]
extern "C" fn diagnostic_replace(old: RawFd, new: RawFd, flags: c_int, three: bool) -> RawFd {
    if three && (old == new || flags & !libc::O_CLOEXEC != 0) {
        return fail(EINVAL, -1);
    }
    if old < 0 || new < 0 {
        return fail(EBADF, -1);
    }
    let _gate = FORK.lock().unwrap();
    let mut table = TABLE.lock().unwrap();
    let source = match table.get(old) {
        Ok(session) => session,
        Err(e) => return fail(e, -1),
    };
    if old == new {
        // SAFETY: dup2(fd, fd) only checks existence and must preserve CLOEXEC.
        return if unsafe { libc::syscall(libc::SYS_fcntl, old, libc::F_GETFD) } < 0 {
            -1
        } else {
            old
        };
    }
    let mut target = table.index(new);
    if source.is_some() && target.is_none() {
        target = table.vacant().ok();
        if target.is_none() {
            return fail(EMFILE, -1);
        }
    }
    // SAFETY: dup3 also implements dup2 for distinct fds and zero flags on both
    // x86_64 and AArch64. Publish only on kernel success, never close first.
    if unsafe { libc::syscall(libc::SYS_dup3, old, new, flags) } < 0 {
        return -1;
    }
    if let Some(index) = target {
        let entry = source.map(|session| Entry {
            fd: new,
            session: Some(session),
        });
        let displaced = std::mem::replace(&mut table.entries[index], entry);
        drop(table);
        drop(displaced);
    }
    new
}

#[no_mangle]
extern "C" fn diagnostic_fcntl(fd: RawFd, cmd: c_int, arg: c_ulong) -> c_int {
    if matches!(cmd, libc::F_DUPFD | libc::F_DUPFD_CLOEXEC) {
        return diagnostic_dup(fd, cmd, arg);
    }
    let table = TABLE.lock().unwrap();
    match table.get(fd) {
        Err(e) => return fail(e, -1),
        Ok(None) => drop(table),
        Ok(Some(_)) => {
            let allowed = (libc::O_NONBLOCK | libc::O_ACCMODE | libc::O_LARGEFILE) as c_ulong;
            match cmd {
                libc::F_GETFD | libc::F_SETFD | libc::F_GETFL => (),
                libc::F_SETFL if arg & libc::O_NONBLOCK as c_ulong != 0 && arg & !allowed == 0 => {
                    ()
                }
                _ => return fail(EOPNOTSUPP, -1),
            }
        }
    }
    // SAFETY: third register preserved verbatim by the libc wrapper.
    unsafe { libc::syscall(libc::SYS_fcntl, fd, cmd, arg) as c_int }
}

type Ioctl = extern "C" fn(&Device, c_ulong, *mut c_void) -> c_int;

#[no_mangle]
extern "C" fn diagnostic_ioctl(
    fd: RawFd,
    request: c_ulong,
    arg: *mut c_void,
    control: bool,
    stream_on: bool,
    ioctl: Ioctl,
    report: &mut bool,
) -> c_int {
    let session = TABLE.lock().unwrap().get(fd);
    let session = match session {
        Ok(Some(session)) => session,
        // SAFETY: preserve the raw register for all unrelated ioctls.
        Ok(None) => return unsafe { libc::syscall(libc::SYS_ioctl, fd, request, arg) as c_int },
        Err(e) => return fail(e, -1),
    };
    let worker = &session.worker;
    let mut state = worker.enter(control);
    let result = ioctl(&worker.codec, request, arg);
    let saved = errno();
    if result < 0 && saved != libc::EAGAIN && state.diagnostics < 16 {
        state.diagnostics += 1;
        *report = true;
    }
    if result == 0 && stream_on {
        worker.identity(&mut state);
    }
    drop(state);
    drop(session);
    fail(saved, result)
}

#[no_mangle]
extern "C" fn diagnostic_mmap(
    addr: *mut c_void,
    len: usize,
    prot: c_int,
    flags: c_int,
    fd: RawFd,
    offset: libc::off_t,
) -> *mut c_void {
    let session = TABLE.lock().unwrap().get(fd);
    let session = match session {
        Ok(Some(session)) => session,
        // SAFETY: forward unrelated mappings with their original flags and address.
        Ok(None) => {
            return unsafe {
                libc::syscall(libc::SYS_mmap, addr, len, prot, flags, fd, offset) as *mut c_void
            }
        }
        Err(e) => return fail(e, libc::MAP_FAILED),
    };
    if !addr.is_null() {
        return fail(EOPNOTSUPP, libc::MAP_FAILED);
    }
    let guard = session.worker.enter(false);
    let result = sv4l2_mmap(Some(&session.worker.codec), len, prot, flags, offset);
    let saved = errno();
    drop(guard);
    drop(session);
    fail(saved, result)
}

#[no_mangle]
extern "C" fn diagnostic_ready(fd: RawFd) -> c_int {
    let session = TABLE.lock().unwrap().get(fd);
    match session {
        Ok(Some(session)) => {
            let _guard = session.worker.enter(false);
            let ready = session.worker.codec.state.borrow().ready();
            ready
        }
        Err(_) => libc::POLLERR.into(),
        Ok(None) => -1,
    }
}
