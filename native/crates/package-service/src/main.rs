#![deny(unsafe_op_in_unsafe_fn)]
mod alpm;
mod archive;
mod database;
mod identity;
mod pages;
mod policy;
mod progress;
mod protocol;
mod repair;
mod socket;
#[allow(
    non_camel_case_types,
    non_snake_case,
    non_upper_case_globals,
    dead_code,
    unused_imports,
    unsafe_op_in_unsafe_fn,
    clippy::all
)]
mod ffi {
    include!(concat!(env!("OUT_DIR"), "/ffi.rs"));
}

use alpm::{Config, Handle, Transaction};
use database::Snapshot;
use pages::Plan;
use policy::Policy;
use progress::Monitor;
use protocol::{ok, Error, Identity, Op, Reply, Request, Result, Targets};
use serde_json::json;
use socket::{Peer, Server};
use std::{
    fs, mem,
    path::{Path, PathBuf},
    process::ExitCode,
};

enum State {
    Idle,
    Awaiting(Plan),
    Completed(String),
    Cancelled(String),
    Failed(String),
    PostFailed(String, Vec<String>),
    Recovery(String, Error),
}
impl State {
    fn status(&self, id: &str, generation: i32) -> Reply {
        let (phase, tx) = match self {
            Self::Idle => ("Idle", ""),
            Self::Awaiting(p) => ("AwaitingConfirmation", p.tx.as_str()),
            Self::Completed(tx) => ("Completed", tx.as_str()),
            Self::Cancelled(tx) => ("Cancelled", tx.as_str()),
            Self::Failed(tx) => ("Failed", tx.as_str()),
            Self::PostFailed(tx, _) => ("PostProcessingFailed", tx.as_str()),
            Self::Recovery(tx, _) if tx.is_empty() => ("Idle", ""),
            Self::Recovery(tx, _) => ("RecoveryRequired", tx.as_str()),
        };
        ok(
            id,
            json!({"tx":tx,"phase":phase,"cancelRequested":false,"busy":false,"generation":generation}),
        )
    }
    fn plan(&self, key: &Identity, generation: i32) -> Result<&Plan> {
        match self {
            Self::Awaiting(p) if p.matches(key, generation) => Ok(p),
            _ => Err(Error::STALE),
        }
    }
    fn invalidate(&mut self) {
        if let Self::Awaiting(p) = self {
            *self = Self::Failed(mem::take(&mut p.tx));
        }
    }
}

struct Database {
    config: Config,
    current: Handle,
    observed: Snapshot,
    verified: bool,
    generation: i32,
    epoch: String,
}
impl Database {
    fn open(config: Config) -> Result<Self> {
        fs::create_dir_all(config.root.join("var/cache/pacman/pkg")).map_err(|_| Error::DB)?;
        let current = Handle::open(&config, Policy::load(&config.root)?)?;
        let observed = Snapshot::take(&config.db)?;
        Ok(Self {
            config,
            current,
            observed,
            verified: false,
            generation: 1,
            epoch: identity::token()?,
        })
    }
    fn changed(&mut self, state: &mut State) {
        self.generation += 1;
        state.invalidate();
        self.verified = false;
    }
    // A reader sends its reply before unlocking. If the cache needs replacement,
    // the original handle keeps the same lock until the new one has been checked.
    fn access<T>(
        &mut self,
        state: &mut State,
        run: impl FnOnce(&Handle, &Path, i32, &str, &mut State) -> T,
    ) -> Result<T> {
        let lock = self.current.lock()?;
        let before = Snapshot::take(&self.config.db)?;
        let replacement = if before != self.observed {
            state.invalidate();
            self.generation += 1;
            self.verified = false;
            Some(Handle::open(&self.config, lock.policy.clone())?)
        } else {
            None
        };
        let handle = replacement.as_ref().unwrap_or(&lock);
        if !self.verified {
            handle.validate(&self.config.db)?;
            if before != Snapshot::take(&self.config.db)? {
                state.invalidate();
                return Err(Error::STALE);
            }
            self.observed = before;
            self.verified = true;
        }
        let result = run(handle, &self.config.db, self.generation, &self.epoch, state);
        drop(lock);
        if let Some(handle) = replacement {
            self.current = handle;
        }
        Ok(result)
    }
    fn reconcile(&mut self, state: &mut State) -> Result<()> {
        self.access(state, |_, _, _, _, _| ())
    }
    fn transaction(&mut self, state: &mut State) -> Result<(Transaction<'_>, &Config)> {
        let lock = self.current.lock()?;
        if Snapshot::take(&self.config.db)? != self.observed {
            self.generation += 1;
            state.invalidate();
            self.verified = false;
            return Err(Error::STALE);
        }
        Ok((lock, &self.config))
    }
    fn repair(&mut self, state: &mut State) -> Result<()> {
        let lock = self.current.lock()?;
        let handle = repair::reopen(&self.config, &lock)?;
        let snapshot = Snapshot::take(&self.config.db)?;
        drop(lock);
        self.current = handle;
        self.observed = snapshot;
        self.changed(state);
        self.verified = true;
        Ok(())
    }
}

struct Service {
    db: Database,
    state: State,
    pending_restore: bool,
}
impl Service {
    fn new(config: Config) -> Result<Self> {
        let mut service = Self {
            db: Database::open(config)?,
            state: State::Idle,
            pending_restore: true,
        };
        // An external lock defers crash recovery, never releases it implicitly.
        let _ = service.resume();
        Ok(service)
    }
    fn resume(&mut self) -> Result<()> {
        if let State::Recovery(_, e) = &self.state {
            return Err(e.clone());
        }
        if self.pending_restore {
            let result = repair::resume(&self.db.config, &mut self.db.current);
            if result == Err(Error::RECOVERY) {
                self.state = State::Recovery(String::new(), Error::RECOVERY);
            }
            result?;
            self.pending_restore = false;
        }
        Ok(())
    }
    fn serve(&mut self, server: &Server, peer: &Peer, request: Request) {
        let Request { id, op } = request;
        if matches!(op, Op::Read(..) | Op::Page(..))
            || (matches!(op, Op::Status) && matches!(self.state, State::Awaiting(_)))
        {
            let result = self
                .db
                .access(&mut self.state, |handle, db, generation, epoch, state| {
                    let reply = match op {
                        Op::Read(query, offset, cursor) => {
                            if offset != 0
                                && !cursor.is_some_and(|(g, e)| g == generation && e == epoch)
                            {
                                Err(Error::new(7003, "page snapshot changed"))
                            } else {
                                pages::read(handle, db, &id, &query, offset, generation, epoch)
                            }
                        }
                        Op::Page(key, offset) => state
                            .plan(&key, generation)
                            .and_then(|p| p.page(&id, offset, generation)),
                        Op::Status => state.status(&id, generation),
                        _ => unreachable!(),
                    };
                    peer.reply(&id, reply);
                });
            if let Err(e) = result {
                peer.reply(&id, Err(e));
            }
        } else {
            let result = self.dispatch(server, peer, &id, op);
            if matches!(&result, Err(Error(7006, _))) && !matches!(self.state, State::Recovery(..))
            {
                self.state = State::Recovery(String::new(), Error::RECOVERY);
            }
            peer.reply(&id, result);
        }
    }
    fn dispatch(&mut self, server: &Server, peer: &Peer, id: &str, op: Op) -> Reply {
        match op {
            Op::Read(..) | Op::Page(..) => unreachable!(),
            Op::Status => self.state.status(id, self.db.generation),
            Op::Recovery => {
                let error = if let State::Recovery(_, e) = &self.state {
                    Some(e.1.as_ref())
                } else {
                    None
                };
                ok(
                    id,
                    json!({"recoveryRequired":error.is_some(),"detail":error.unwrap_or_default(),"generation":self.db.generation}),
                )
            }
            Op::Cancel(tx) => {
                if !matches!(&self.state,State::Awaiting(p) if p.tx==tx) {
                    return Err(Error::new(7003, "tx mismatch"));
                }
                self.state = State::Cancelled(tx);
                ok(id, json!({"deferred":false}))
            }
            Op::RepairLock => {
                if let State::Recovery(_, e) = &self.state {
                    return Err(e.clone());
                }
                identity::release_unused_lock(self.db.current.lock_path(), server.uid)?;
                self.db.changed(&mut self.state);
                self.resume()?;
                ok(id, json!({}))
            }
            Op::RepairInstall => {
                self.resume()?;
                self.db.repair(&mut self.state)?;
                ok(id, json!({}))
            }
            Op::Plan(targets) => {
                self.resume()?;
                self.db.reconcile(&mut self.state)?;
                self.state = State::Idle;
                if !matches!(targets, Targets::Remove(_)) {
                    let monitor = Monitor::resolving(server, self.db.generation, &targets);
                    self.db.current.refresh(&self.db.config.db, &monitor)?;
                    self.db.changed(&mut self.state);
                    self.db.reconcile(&mut self.state)?;
                }
                self.db
                    .current
                    .apply_policy(Policy::load(&self.db.config.root)?)?;
                let generation = self.db.generation;
                let plan = {
                    let (mut lock, _) = self.db.transaction(&mut self.state)?;
                    lock.prepare(&Monitor::resolving(server, generation, &targets))?;
                    Plan::capture(&lock, targets)?
                };
                let result = plan.page(id, 0, generation);
                self.state = State::Awaiting(plan);
                result
            }
            Op::Commit(key, repair) => self.commit(server, peer, id, key, repair),
            Op::Retry(tx) => {
                match &self.state {
                    State::Completed(token) if token == &tx => return ok(id, json!({})),
                    State::PostFailed(token, _) if token == &tx => (),
                    _ => {
                        return Err(Error::new(
                            7003,
                            "postprocessing record unavailable; packages may already be installed",
                        ))
                    }
                }
                self.db.reconcile(&mut self.state)?;
                self.db
                    .current
                    .apply_policy(Policy::load(&self.db.config.root).map_err(|_| Error::POST)?)?;
                let mut lock = self.db.current.lock()?;
                if let State::PostFailed(_, names) = &self.state {
                    lock.record(&self.db.config.root, names)?;
                }
                self.db.generation += 1;
                self.state = State::Completed(tx);
                ok(id, json!({}))
            }
        }
    }
    fn commit(
        &mut self,
        server: &Server,
        peer: &Peer,
        id: &str,
        key: Identity,
        repair: bool,
    ) -> Reply {
        self.resume()?;
        self.db.reconcile(&mut self.state)?;
        self.state.plan(&key, self.db.generation)?;
        if Policy::load(&self.db.config.root)? != self.db.current.policy {
            self.state.invalidate();
            return Err(Error::new(
                7003,
                "upgrade exclusions changed after planning",
            ));
        }
        let db = &mut self.db;
        let generation = db.generation;
        let (mut lock, config) = db.transaction(&mut self.state)?;
        let State::Awaiting(Plan { tx, targets, .. }) = mem::replace(&mut self.state, State::Idle)
        else {
            unreachable!()
        };
        let monitor = Monitor::committing(server, generation, &targets, &tx, peer, id);
        let result = commit_locked(&mut lock, config, &monitor, repair);
        drop(monitor);
        drop(lock);
        if result.is_ok() || result == Err(Error::POST) {
            db.generation += 1;
            db.verified = false;
        }
        self.state = match (&result, targets) {
            (Ok(()), _) => State::Completed(tx),
            (Err(Error(7008, _)), _) => State::Cancelled(tx),
            (Err(e @ Error(7006, _)), _) => State::Recovery(tx, e.clone()),
            (Err(e), Targets::Install(names)) if e == &Error::POST => State::PostFailed(tx, names),
            _ => State::Failed(tx),
        };
        result?;
        ok(id, json!({"generation":db.generation}))
    }
}

fn commit_locked(
    lock: &mut Transaction<'_>,
    config: &Config,
    monitor: &Monitor<'_>,
    repair: bool,
) -> Result<()> {
    lock.prepare(monitor)?;
    let saved = if repair && matches!(monitor.targets, Targets::Install(_)) {
        repair::Repairs::stage(config, lock)
    } else {
        None
    };
    let result = lock.commit(monitor);
    if let Some(saved) = saved {
        saved.finish(result.is_ok())?;
    }
    if let Err(error) = result {
        if !monitor.writing()
            && (matches!(error.0, 7004 | 7005 | 7008) || error.1 == "file_conflicts")
        {
            return Err(error);
        }
        return Err(Error(7006, error.1));
    }
    if let Targets::Install(names) = monitor.targets {
        lock.record(&config.root, names)?;
    }
    Ok(())
}

fn main() -> ExitCode {
    // SAFETY: process-wide character locale is established before any worker or
    // foreign library starts. libarchive uses it for non-ASCII entry names.
    unsafe {
        libc::setlocale(libc::LC_CTYPE, c"C.UTF-8".as_ptr());
    }
    let mut args = std::env::args_os().skip(1);
    let path = args
        .next()
        .map(PathBuf::from)
        .unwrap_or_else(|| "/run/spatialdesktop/package.sock".into());
    if path == Path::new("--prepare-repository") && args.len() == 1 {
        return if archive::prepare(Path::new(&args.next().unwrap())).is_ok() {
            ExitCode::SUCCESS
        } else {
            ExitCode::FAILURE
        };
    }
    rustix::process::umask(rustix::fs::Mode::from_raw_mode(0o077));
    let Ok(server) = Server::bind(&path) else {
        return ExitCode::from(2);
    };
    let mut service = match Config::system().and_then(Service::new) {
        Ok(value) => value,
        Err(e) => {
            eprintln!("package-service initialization failed: {}", e.0);
            return ExitCode::from(4);
        }
    };
    match server.run(|peer, request| service.serve(&server, peer, request)) {
        Ok(()) => ExitCode::SUCCESS,
        Err(_) => ExitCode::FAILURE,
    }
}

#[cfg(test)]
mod tests;
