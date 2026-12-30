#![forbid(unsafe_code)]
use super::*;
use crate::protocol::Query;
use serde_json::Value;
use std::{
    ffi::CString,
    fs::{File, FileTimes},
    io::{BufRead, BufReader, Read, Write},
    os::unix::{
        fs::{symlink, PermissionsExt},
        net::UnixStream,
    },
    thread,
    time::{Duration, Instant},
};
use tempfile::TempDir;

struct Fixture {
    service: Service,
    server: Server,
    base: PathBuf,
    _tmp: Option<TempDir>,
}
impl Fixture {
    fn from(base: &Path, db: &str) -> Self {
        let config = Config {
            root: base.join("root"),
            db: base.join(db),
            source: Some(CString::new(format!("file://{}/repo", base.display())).unwrap()),
            repo: c"fixture",
        };
        fs::create_dir_all(config.root.join("run/spatialdesktop")).unwrap();
        let server = Server::bind(&base.join(format!("{db}.sock"))).unwrap();
        let service = Service::new(config).unwrap();
        Self {
            service,
            server,
            base: base.to_owned(),
            _tmp: None,
        }
    }
    fn new() -> Self {
        let tmp = tempfile::tempdir().unwrap();
        let path = tmp.path();
        for dir in ["db/local", "root/etc/pacman.d", "root/usr/bin", "repo"] {
            fs::create_dir_all(path.join(dir)).unwrap();
        }
        fs::write(
            path.join("root/etc/pacman.conf"),
            "[options]\nArchitecture = aarch64\nIgnorePkg = user-managed-*\n",
        )
        .unwrap();
        fs::write(path.join("db/local/ALPM_DB_VERSION"), "9\n").unwrap();
        let mut f = Self::from(path, "db");
        f._tmp = Some(tmp);
        f
    }
    fn rpc(&mut self, id: &str, op: Op) -> Value {
        let (a, b) = UnixStream::pair().unwrap();
        a.set_nonblocking(true).unwrap();
        let request = Request { id: id.into(), op };
        self.service.serve(&self.server, &Peer(a), request);
        let mut terminal = None;
        for line in BufReader::new(b).lines() {
            let line = line.unwrap();
            assert!(line.len() <= protocol::BODY_LIMIT);
            let row: Value = serde_json::from_str(&line).unwrap();
            assert_eq!(row["id"], id);
            assert_eq!(row["v"], 5);
            assert!(terminal.is_none());
            if row["type"] == "event" {
                assert!(!row["tx"].as_str().unwrap().is_empty());
                assert!(row["percent"].is_null() || row["percent"].as_u64().unwrap() <= 100);
            } else {
                terminal = Some(row);
            }
        }
        terminal.unwrap()
    }
    fn read(&mut self, query: Query) -> Value {
        self.rpc("read", Op::Read(query, 0, None))
    }
    fn package(&self, name: &str, version: &str) -> PathBuf {
        let dir = self
            .service
            .db
            .config
            .db
            .join(format!("local/{name}-{version}"));
        fs::create_dir_all(&dir).unwrap();
        fs::write(dir.join("desc"),format!("%NAME%\n{name}\n\n%VERSION%\n{version}\n\n%DESC%\nNormal\n\n%FUTURE_KEY%\nvalue\n\n")).unwrap();
        fs::write(dir.join("files"), b"%FILES%\n\n").unwrap();
        dir
    }
    fn prepare(&mut self, id: &str, targets: Targets) -> Value {
        let db = &mut self.service.db;
        let state = &mut self.service.state;
        db.reconcile(state).unwrap();
        let generation = db.generation;
        let (mut lock, _) = db.transaction(state).unwrap();
        lock.prepare(&Monitor::resolving(&self.server, generation, &targets))
            .unwrap();
        let plan = Plan::capture(&lock, targets).unwrap();
        drop(lock);
        let page = plan.page(id, 0, generation).unwrap();
        *state = State::Awaiting(plan);
        serde_json::from_slice(&page).unwrap()
    }
    fn key(&self) -> Identity {
        let State::Awaiting(p) = &self.service.state else {
            panic!("missing confirmation")
        };
        Identity {
            tx: p.tx.clone(),
            generation: self.service.db.generation,
            hash: p.tx.clone(),
        }
    }
    fn next(&mut self, id: &str, op: Op, log: &mut File) -> Value {
        let row = self.rpc(id, op);
        write(log, &row);
        row
    }
    fn pages(&mut self, id: &str, mut page: Value, log: &mut File) {
        write(log, &page);
        while let Some(offset) = page["nextOffset"].as_u64() {
            page = self.next(id, Op::Page(self.key(), offset as usize), log);
        }
    }
}
fn details(name: &str) -> Query {
    Query::Details(name.into())
}
fn write(file: &mut File, row: &Value) {
    writeln!(file, "{row}").unwrap();
}
fn success(row: &Value) {
    assert_eq!(row["ok"], true, "{row}");
}
fn error(row: &Value, code: u16) {
    assert_eq!(row["errorCode"], code, "{row}");
}
fn fixture_dir() -> PathBuf {
    PathBuf::from(std::env::var_os("PACKAGE_FIXTURE").unwrap())
}

#[test]
#[ignore = "scripts/test-package-pages-linux.sh creates writer-owned databases"]
fn paging() {
    let base = fixture_dir();
    let mut log = File::create(base.join("pages.jsonl")).unwrap();
    let mut f = Fixture::from(&base, "db");
    for (id, name) in [
        ("page-test", ""),
        ("search-test", "fixture"),
        ("details-test", "fixture-0000"),
        ("empty-test", "absent"),
        ("details-empty", "fixture-0001"),
    ] {
        let mut offset = 0;
        let mut cursor = None;
        loop {
            let query = match id {
                "page-test" => Query::Installed,
                "search-test" | "empty-test" => Query::Search(name.into()),
                _ => details(name),
            };
            let row = f.next(id, Op::Read(query, offset, cursor), &mut log);
            success(&row);
            let Some(next) = row["nextOffset"].as_u64() else {
                break;
            };
            assert!(next > offset as u64);
            offset = next as usize;
            cursor = Some((
                row["generation"].as_i64().unwrap() as i32,
                row["epoch"].as_str().unwrap().to_owned(),
            ));
        }
    }
    let g = f.service.db.generation;
    let e = f.service.db.epoch.clone();
    for (id, query, offset, generation, epoch) in [
        ("stale", Query::Installed, 128, g + 1, &e),
        ("epoch", Query::Installed, 128, g, &"wrong".into()),
        (
            "details-invalid-epoch",
            details("fixture-0000"),
            128,
            g,
            &"changed".into(),
        ),
        (
            "details-invalid-generation",
            details("fixture-0000"),
            128,
            g + 1,
            &e,
        ),
        (
            "details-invalid-offset",
            details("fixture-0000"),
            1001,
            g,
            &e,
        ),
    ] {
        f.next(
            id,
            Op::Read(query, offset, Some((generation, epoch.clone()))),
            &mut log,
        );
    }
    let (writer, reader) = UnixStream::pair().unwrap();
    writeln!(
        &reader,
        "{}",
        json!({"v":2,"id":"old","op":"list_installed","offset":0})
    )
    .unwrap();
    Peer(writer).receive(Instant::now() + socket::TIMEOUT, 1, |_, _| {
        panic!("old protocol dispatched")
    });
    write(&mut log, &serde_json::from_reader(reader).unwrap());
    let files = base.join("db/local/fixture-0002-1.0-1/files");
    fs::remove_file(&files).unwrap();
    for kind in ["missing", "directory", "fifo"] {
        if kind == "directory" {
            fs::create_dir(&files).unwrap();
        }
        if kind == "fifo" {
            rustix::fs::mkfifoat(rustix::fs::CWD, &files, rustix::fs::Mode::RWXU).unwrap();
        }
        f.next(
            &format!("details-{kind}-files"),
            Op::Read(details("fixture-0002"), 0, None),
            &mut log,
        );
        if kind == "directory" {
            fs::remove_dir(&files).unwrap();
        }
        if kind == "fifo" {
            fs::remove_file(&files).unwrap();
        }
    }
    fs::write(&files, b"%FILES%\n\n").unwrap();
    for (i, body) in [
        "garbage\n\n",
        "%FILES%\nusr/share/applications/lost.desktop\n",
        "%FILES%\na",
        "%FILES%\n\n%FILES%\nb\n\n",
        "%FILES%\n\n%UNKNOWN%\nx\n\n",
        "%FILES%\na\0b\n\n",
        "",
        "%FILES%\n\n",
        "%BACKUP%\netc/a\t4\n\n",
        "%FILES%\nusr/share/applications/good.desktop\n\n%BACKUP%\netc/a\n\n",
    ]
    .into_iter()
    .enumerate()
    {
        fs::write(&files, body).unwrap();
        f.next(
            &format!("metadata-{i}"),
            Op::Read(details("fixture-0002"), 0, None),
            &mut log,
        );
    }
    fs::write(&files, b"").unwrap();
    let cached = f.service.db.current.local(c"fixture-0002").unwrap();
    let err = cached.files(&f.service.db.config.db).err().unwrap();
    log.write_all(&protocol::failure("metadata-cached-count", &err))
        .unwrap();
    writeln!(log).unwrap();
    fs::write(
        &files,
        "%FILES%\n%BACKUP%\nusr/share/applications/a\tb\r.desktop\n\n",
    )
    .unwrap();
    f.next(
        "metadata-filename-bytes",
        Op::Read(details("fixture-0002"), 0, None),
        &mut log,
    );
    for extra in 0..2 {
        fs::write(&files, format!("%FILES%\n{}\n\n", "x".repeat(1022 + extra))).unwrap();
        f.next(
            &format!("metadata-line-{extra}"),
            Op::Read(details("fixture-0002"), 0, None),
            &mut log,
        );
    }
    fs::write(&files, b"%FILES%\n\n").unwrap();
    let header = ok("reply-limit", json!({"value":""})).unwrap();
    let limit = ok(
        "reply-limit",
        json!({"value":"x".repeat(protocol::BODY_LIMIT-header.len())}),
    )
    .unwrap();
    let (a, mut b) = UnixStream::pair().unwrap();
    Peer(a).send(limit, false).unwrap();
    std::io::copy(&mut b, &mut log).unwrap();
    let start = f.prepare("upgrade-plan", Targets::Upgrade);
    f.pages("upgrade-plan", start, &mut log);
    for i in 0..4 {
        let mut key = f.key();
        let mut offset = 128;
        match i {
            0 => key.tx.clear(),
            1 => key.hash.clear(),
            2 => key.generation += 1,
            _ => offset = 2001,
        }
        f.next(
            &format!("invalid-plan-{i}"),
            Op::Page(key, offset),
            &mut log,
        );
    }
    let key = f.key();
    f.next("cancel-plan", Op::Cancel(key.tx.clone()), &mut log);
    f.next("invalid-plan-4", Op::Page(key, 128), &mut log);
    let names = || (0..1000).map(|n| format!("fixture-{n:04}")).collect();
    let start = f.prepare("remove-plan", Targets::Remove(names()));
    f.pages("remove-plan", start, &mut log);
    let mut empty = Fixture::from(&base, "db-empty");
    let start = empty.prepare("add-plan", Targets::Install(names()));
    empty.pages("add-plan", start, &mut log);
    let start = empty.prepare("empty-plan", Targets::Upgrade);
    empty.pages("empty-plan", start, &mut log);
}

#[test]
#[ignore = "uses an independent copy for external writer and contention cases"]
fn external_database() {
    let base = fixture_dir();
    let mut log = File::create(base.join("changes.jsonl")).unwrap();
    let mut f = Fixture::from(&base, "db-external");
    let db = f.service.db.config.db.clone();
    let local = db.join("local");
    let initial = f.next("db-initial", Op::Read(Query::Installed, 0, None), &mut log);
    success(&initial);
    let cursor = Some((f.service.db.generation, f.service.db.epoch.clone()));
    f.next(
        "db-unchanged",
        Op::Read(Query::Installed, 128, cursor.clone()),
        &mut log,
    );
    let detail = || Op::Read(details("fixture-1001"), 0, None);
    let dir = local.join("fixture-1001-1.0-1");
    let path = dir.join("files");
    f.next("db-empty-before", detail(), &mut log);
    fs::write(&path, "%FILES%\nusr/share/applications/first.desktop\n\n").unwrap();
    f.next("db-files-grown", detail(), &mut log);
    let stamp = fs::metadata(&path).unwrap().modified().unwrap();
    fs::write(&path, "%FILES%\nusr/share/applications/other.desktop\n\n").unwrap();
    File::open(&path)
        .unwrap()
        .set_times(FileTimes::new().set_modified(stamp))
        .unwrap();
    f.next("db-same-count-size-mtime", detail(), &mut log);
    for (name, q) in [
        ("list", Query::Installed),
        ("search", Query::Search("fixture".into())),
        ("details", details("fixture-0000")),
    ] {
        f.next(
            &format!("db-stale-{name}"),
            Op::Read(q, 128, cursor.clone()),
            &mut log,
        );
    }
    fs::write(dir.join("next"),"%NAME%\nfixture-1001\n\n%VERSION%\n1.0-1\n\n%DESC%\nExternal description\n\n%ARCH%\naarch64\n\n").unwrap();
    fs::rename(dir.join("next"), dir.join("desc")).unwrap();
    f.next("db-atomic-desc", detail(), &mut log);
    let search = || Op::Read(Query::Search("fixture-1002".into()), 0, None);
    assert_eq!(f.rpc("before", search())["packages"][0]["version"], "2.0-1");
    fs::rename(db.join("fixture-next.db"), db.join("sync/fixture.db")).unwrap();
    f.next("db-sync-replaced", search(), &mut log);
    let list = || Op::Read(Query::Installed, 0, None);
    let lock = db.join("db.lck");
    let pair = || {
        let (a, b) = UnixStream::pair().unwrap();
        a.set_nonblocking(true).unwrap();
        rustix::net::sockopt::set_socket_send_buffer_size(&a, 4096).unwrap();
        (Peer(a), b)
    };
    let (a, b) = pair();
    thread::scope(|s| {
        let response = s.spawn(|| {
            let mut reader = BufReader::new(b);
            let mut line = String::new();
            assert!(!reader.fill_buf().unwrap().is_empty());
            assert_eq!(
                File::create_new(&lock).unwrap_err().kind(),
                std::io::ErrorKind::AlreadyExists
            );
            reader.read_line(&mut line).unwrap();
            line
        });
        f.service.serve(
            &f.server,
            &a,
            Request {
                id: "db-concurrent-read".into(),
                op: list(),
            },
        );
        log.write_all(response.join().unwrap().as_bytes()).unwrap();
    });
    assert!(!lock.exists());
    fs::remove_dir_all(dir).unwrap();
    f.package("fixture-1001", "1.1-1");
    f.next("db-package-replaced", detail(), &mut log);
    fs::remove_dir_all(local.join("fixture-1001-1.1-1")).unwrap();
    success(&f.rpc("after-remove", list()));
    f.next(
        "db-package-removed",
        Op::Read(
            Query::Installed,
            1920,
            Some((f.service.db.generation, f.service.db.epoch.clone())),
        ),
        &mut log,
    );
    let added = f.package("fixture-added", "1.0-1");
    let desc = added.join("desc");
    fs::write(
        &desc,
        fs::read_to_string(&desc)
            .unwrap()
            .replace("Normal", "Added externally"),
    )
    .unwrap();
    f.next(
        "db-package-added",
        Op::Read(details("fixture-added"), 0, None),
        &mut log,
    );
    let plan = || Op::Plan(Targets::Remove(vec!["fixture-1002".into()]));
    success(&f.next("db-plan", plan(), &mut log));
    let key = f.key();
    fs::write(added.join("files"), "%FILES%\nusr/bin/changed\n\n").unwrap();
    f.next("db-stale-plan", Op::Page(f.key(), 0), &mut log);
    f.next("db-failed-tx", Op::Status, &mut log);
    f.next("db-stale-commit", Op::Commit(key, false), &mut log);
    success(&f.next("db-plan-late", plan(), &mut log));
    fs::write(added.join("files"), "%FILES%\nusr/bin/changed-again\n\n").unwrap();
    let err = f
        .service
        .db
        .transaction(&mut f.service.state)
        .err()
        .unwrap();
    log.write_all(&protocol::failure("db-late-commit", &err))
        .unwrap();
    writeln!(log).unwrap();
    success(&f.rpc("reload", list()));
    f.next("db-tx-after-reload", Op::Status, &mut log);
    let external = File::create_new(&lock).unwrap();
    f.next("db-locked-read", list(), &mut log);
    f.next("db-locked-status", Op::Status, &mut log);
    assert!(lock.exists());
    drop(external);
    fs::remove_file(&lock).unwrap();
    f.next("db-lock-released", list(), &mut log);
    fs::rename(db.join("sync"), db.join("moved")).unwrap();
    fs::write(db.join("sync"), b"bad").unwrap();
    f.next("db-scan-failed", search(), &mut log);
    fs::remove_file(db.join("sync")).unwrap();
    fs::rename(db.join("moved"), db.join("sync")).unwrap();
    f.next("db-scan-restored", search(), &mut log);
    let (silent, _receiver) = pair();
    let start = Instant::now();
    f.service.serve(
        &f.server,
        &silent,
        Request {
            id: "timeout".into(),
            op: list(),
        },
    );
    assert!(start.elapsed() >= socket::TIMEOUT);
    assert!(!lock.exists());
    f.next("db-after-send-timeout", list(), &mut log);
    let empty = f.prepare("db-empty-plan", Targets::Remove(vec![]));
    write(&mut log, &empty);
    let (lost, client) = pair();
    drop(client);
    let request = Request {
        id: "lost".into(),
        op: Op::Commit(f.key(), false),
    };
    f.service.serve(&f.server, &lost, request);
    f.next("db-empty-commit-known", Op::Status, &mut log);
    fs::write(
        added.join("files"),
        "%FILES%\nusr/bin/post-commit-external\n\n",
    )
    .unwrap();
    success(&f.rpc("reload", list()));
    f.next("db-completed-after-reload", Op::Status, &mut log);
    fs::rename(&local, db.join("hidden")).unwrap();
    f.next("db-local-missing", list(), &mut log);
    assert!(!local.exists());
    fs::rename(db.join("hidden"), local).unwrap();
    f.next("db-local-restored", list(), &mut log);
}

#[test]
#[ignore = "operates only on a private copy of host writer metadata"]
fn installed_writer_database() {
    let base = fixture_dir();
    let mut f = Fixture::from(&base, "host-writer-db");
    success(&f.read(Query::Installed));
    let mut count = 0;
    for pkg in f.service.db.current.installed().unwrap() {
        pkg.files(&f.service.db.config.db).unwrap().for_each(drop);
        count += 1;
    }
    assert!(count > 0);
}

#[test]
fn local_integrity_on_startup_and_reload() {
    let mut f = Fixture::new();
    let sample = f.package("sample", "1.0-1");
    let desc = sample.join("desc");
    let good = fs::read(&desc).unwrap();
    fs::write(&desc, b"").unwrap();
    f.service = Service::new(f.service.db.config.clone()).unwrap();
    let valid = |f: &mut Fixture| {
        fs::write(&desc, &good).unwrap();
        success(&f.read(Query::Installed));
    };
    let bad = |f: &mut Fixture| error(&f.read(Query::Installed), 7007);
    bad(&mut f);
    valid(&mut f);
    for text in [
        "",
        "%NAME%\nother\n\n%VERSION%\n1.0-1\n\n",
        "%NAME%\nsample\n\n%VERSION%\n2.0-1\n\n",
        "%DESC%\n",
        "%NAME%\nsample\n\n%VERSION%\n1.0-1\n\n%NAME%\nsample\n\n",
    ] {
        fs::write(&desc, text).unwrap();
        bad(&mut f);
        valid(&mut f);
    }
    let marker = f.service.db.config.db.join("local/ALPM_DB_VERSION");
    for file in [&desc, &marker] {
        let old = fs::read(file).unwrap();
        fs::remove_file(file).unwrap();
        bad(&mut f);
        fs::create_dir(file).unwrap();
        bad(&mut f);
        fs::remove_dir(file).unwrap();
        symlink(&marker.with_file_name("missing"), file).unwrap();
        bad(&mut f);
        fs::remove_file(file).unwrap();
        rustix::fs::mkfifoat(rustix::fs::CWD, file, rustix::fs::Mode::RWXU).unwrap();
        bad(&mut f);
        fs::remove_file(file).unwrap();
        fs::write(file, b"").unwrap();
        bad(&mut f);
        fs::write(file, old).unwrap();
        fs::set_permissions(file, fs::Permissions::from_mode(0)).unwrap();
        bad(&mut f);
        fs::set_permissions(file, fs::Permissions::from_mode(0o600)).unwrap();
        success(&f.read(Query::Installed));
    }
    let duplicate = f.package("sample", "2.0-1");
    bad(&mut f);
    fs::remove_dir_all(&duplicate).unwrap();
    valid(&mut f);
    let plan = f.rpc("prepare", Op::Plan(Targets::Remove(vec!["sample".into()])));
    success(&plan);
    fs::write(&desc, b"").unwrap();
    bad(&mut f);
    valid(&mut f);
    let state = f.rpc("last", Op::Status);
    assert_eq!(state["phase"], "Failed");
    assert_eq!(state["tx"], plan["tx"]);
    fs::remove_dir_all(&sample).unwrap();
    f.package("sample", "2.0-1");
    assert_eq!(f.read(details("sample"))["version"], "2.0-1");
    fs::remove_dir_all(duplicate).unwrap();
    assert_eq!(f.read(Query::Installed)["packages"], json!([]));
}
#[test]
fn controls_share_time_budget_and_reject_unrelated_requests() {
    let mut f = Fixture::new();
    f.package("sample", "1.0-1");
    let path = f.base.join("db.sock");
    let send = |op: Value| {
        let mut stream = UnixStream::connect(&path).unwrap();
        writeln!(stream, "{op}").unwrap();
        stream
    };
    let slow = UnixStream::connect(&path).unwrap();
    let also_slow = UnixStream::connect(&path).unwrap();
    let start = Instant::now();
    f.server.controls(|_, _| panic!("no complete frame"));
    assert!(start.elapsed() < Duration::from_millis(370));
    drop((slow, also_slow));
    let status = send(json!({"v":5,"id":"s","op":"get_tx"}));
    let busy = send(json!({"v":5,"id":"p","op":"plan_sysupgrade"}));
    let cancel = send(json!({"v":5,"id":"c","op":"cancel","tx":""}));
    error(
        &f.rpc("plan", Op::Plan(Targets::Remove(vec!["sample".into()]))),
        7008,
    );
    let read = |stream: UnixStream| serde_json::from_reader::<_, Value>(stream).unwrap();
    assert_eq!(read(status)["phase"], "Resolving");
    error(&read(busy), 7002);
    assert_eq!(read(cancel)["deferred"], false);
    success(&f.rpc("plan", Op::Plan(Targets::Remove(vec!["sample".into()]))));
    let key = f.key();
    for invalid in [
        json!({"op":"get_tx","name":"sample"}),
        json!({"op":"commit","tx":key.tx,"generation":key.generation}),
        json!({"op":"cancel"}),
        json!({"op":"plan_remove","packages":["foot",17]}),
        json!({"op":"plan_install"}),
        json!({"op":"plan_remove","packages":["中"]}),
        json!({"op":"plan_install","packages":vec!["test";17]}),
        json!({"op":"get_details","name":"a","offset":1}),
        json!({"op":"list_installed","offset":-1}),
        json!({"op":"plan_sysupgrade","packages":["bad"]}),
        json!({"op":"search","query":";","offset":0}),
        json!({"op":"cancel","tx":"x".repeat(64)}),
        json!({"op":"commit","generation":1.5,"tx":"t","planHash":"h"}),
        json!({"op":"get_plan_page","generation":1,"planHash":"h","tx":"t","offset":100001}),
        json!({"op":"get_recovery_state","generation":1}),
        json!({"op":"repair_lock","offset":0}),
    ] {
        let mut data = invalid;
        data["id"] = json!("invalid");
        data["v"] = json!(5);
        let stream = send(data);
        f.server.controls(|p, r| f.service.serve(&f.server, p, r));
        error(&read(stream), 7001);
        assert_eq!(f.key().tx, key.tx);
    }
    let stream = send(json!({"v":5,"op":"get_tx","id":"\\".repeat(79)}));
    f.server.controls(|p, r| f.service.serve(&f.server, p, r));
    assert_eq!(read(stream)["id"], "\\".repeat(79));
    f.server.uid += 1;
    let mut rejected = send(json!({"v":5,"op":"get_tx","id":"wrong-user"}));
    f.server.controls(|_, _| panic!("foreign uid accepted"));
    let mut buf = Vec::new();
    let _ = rejected.read_to_end(&mut buf);
    assert!(buf.is_empty());
}

fn tar_file(output: &mut tar::Builder<File>, name: &str, contents: &[u8]) {
    let mut header = tar::Header::new_gnu();
    header.set_mode(0o644);
    header.set_size(contents.len() as u64);
    header.set_cksum();
    output.append_data(&mut header, name, contents).unwrap();
}
fn repository(f: &Fixture) {
    let dir = f.base.join("repo");
    let filename = "tiny-1.0-1-any.pkg.tar.gz";
    let mut package = tar::Builder::new(File::create(dir.join(filename)).unwrap());
    tar_file(&mut package,".PKGINFO",b"pkgname = tiny\npkgbase = tiny\npkgver = 1.0-1\npkgdesc = fixture\nsize = 8\narch = any\n");
    tar_file(&mut package, "usr/bin/tiny", b"original");
    let size = package.into_inner().unwrap().metadata().unwrap().len();
    let mut db = tar::Builder::new(File::create(dir.join("fixture.db")).unwrap());
    let desc=format!("%NAME%\ntiny\n\n%VERSION%\n1.0-1\n\n%ARCH%\nany\n\n%FILENAME%\n{filename}\n\n%CSIZE%\n{size}\n\n%ISIZE%\n8\n\n%DESC%\nfixture\n\n");
    tar_file(&mut db, "tiny-1.0-1/desc", desc.as_bytes());
    db.finish().unwrap();
}
fn install() -> Op {
    Op::Plan(Targets::Install(vec!["tiny".into()]))
}

#[test]
fn real_commit_repairs_only_the_confirmed_interrupted_package() {
    let mut f = Fixture::new();
    repository(&f);
    let db = f.base.join("db");
    let root = f.base.join("root");
    let file = root.join("usr/bin/tiny");
    fs::write(&file, b"orig").unwrap();
    let record = db.join("local/tiny-1.0-1");
    fs::create_dir(&record).unwrap();
    fs::write(record.join("mtree"), b"metadata").unwrap();
    let extra = db.join("local/other-1.0-1");
    fs::create_dir(&extra).unwrap();
    error(&f.rpc("ambiguous", Op::RepairInstall), 7007);
    assert!(record.exists() && extra.exists());
    fs::remove_dir(extra).unwrap();
    success(&f.rpc("isolate", Op::RepairInstall));
    assert!(!record.exists());
    success(&f.rpc("plan", install()));
    let denied = f.rpc("conflict", Op::Commit(f.key(), false));
    error(&denied, 7009);
    assert_eq!(denied["detail"], "file_conflicts");
    assert_eq!(fs::read(&file).unwrap(), b"orig");
    fs::write(&file, b"user").unwrap();
    success(&f.rpc("plan", install()));
    error(&f.rpc("mismatch", Op::Commit(f.key(), true)), 7009);
    assert_eq!(fs::read(&file).unwrap(), b"user");
    fs::write(&file, b"orig").unwrap();
    success(&f.rpc("plan", install()));
    let managed = root.join("etc/pacman.d/spatialstudio-ignore.conf");
    fs::create_dir(&managed).unwrap();
    let tx = f.key().tx;
    error(&f.rpc("repair", Op::Commit(f.key(), true)), 7007);
    assert_eq!(fs::read(&file).unwrap(), b"original");
    assert!(!fs::read_dir(&db).unwrap().any(|entry| entry
        .unwrap()
        .file_name()
        .as_encoded_bytes()
        .starts_with(b"interrupted.")));
    assert_eq!(f.rpc("state", Op::Status)["phase"], "PostProcessingFailed");
    error(&f.rpc("wrong", Op::Retry("other".into())), 7003);
    fs::remove_dir(&managed).unwrap();
    success(&f.rpc("retry", Op::Retry(tx.clone())));
    let rules = fs::read_to_string(&managed).unwrap();
    assert!(rules.contains("IgnorePkg = tiny"));
    success(&f.rpc("repeat", Op::Retry(tx)));
    assert_eq!(fs::read_to_string(&managed).unwrap(), rules);
    assert!(f.service.db.current.local(c"tiny").unwrap().ignored());
    let remove = || Op::Plan(Targets::Remove(vec!["tiny".into()]));
    success(&f.rpc("remove", remove()));
    fs::write(&managed, "IgnorePkg = tiny more\n").unwrap();
    error(&f.rpc("stale", Op::Commit(f.key(), false)), 7003);
    assert!(file.exists());
    success(&f.rpc("remove", remove()));
    success(&f.rpc("commit", Op::Commit(f.key(), false)));
    assert!(!file.exists());
    assert_eq!(
        fs::read_to_string(&managed).unwrap(),
        "IgnorePkg = tiny more\n"
    );
    for name in [
        "pacman",
        "glibc",
        "filesystem",
        "bash",
        "archlinux-keyring",
        "archlinuxarm-keyring",
        "archlinux-appstream-data",
        "foot",
        "foot-terminfo",
    ] {
        let protected = f.rpc("protected", Op::Plan(Targets::Remove(vec![name.into()])));
        error(&protected, 7007);
        assert_eq!(protected["detail"], "protected");
    }
}

#[test]
fn restart_restore_is_no_replace_and_waits_for_lock_repair() {
    let mut f = Fixture::new();
    let db = f.base.join("db");
    let root = f.base.join("root");
    let saved = db.join("interrupted.earlier");
    fs::create_dir_all(saved.join("tiny-1.0-1")).unwrap();
    fs::create_dir_all(saved.join("usr/bin")).unwrap();
    fs::write(saved.join("usr/bin/early"), b"own").unwrap();
    symlink("early", saved.join("usr/bin/link")).unwrap();
    let lock = db.join("db.lck");
    let owned = File::create(&lock).unwrap();
    f.service = Service::new(f.service.db.config.clone()).unwrap();
    assert!(f.service.pending_restore && lock.exists());
    error(&f.rpc("in-use", Op::RepairLock), 7002);
    drop(owned);
    success(&f.rpc("unlock", Op::RepairLock));
    assert!(!lock.exists());
    assert_eq!(fs::read(root.join("usr/bin/early")).unwrap(), b"own");
    assert!(!saved.join("usr").exists());
    assert!(saved.join("tiny-1.0-1").is_dir());
    assert_eq!(
        fs::read_link(root.join("usr/bin/link")).unwrap(),
        Path::new("early")
    );
    fs::create_dir_all(saved.join("usr/bin")).unwrap();
    fs::write(saved.join("usr/bin/early"), b"prior").unwrap();
    f.service = Service::new(f.service.db.config.clone()).unwrap();
    assert_eq!(f.rpc("recovery", Op::Recovery)["recoveryRequired"], true);
    error(&f.rpc("blocked", install()), 7006);
    assert_eq!(fs::read(root.join("usr/bin/early")).unwrap(), b"own");
    assert_eq!(fs::read(saved.join("usr/bin/early")).unwrap(), b"prior");
}

#[test]
fn stage_requires_all_ownership_metadata_and_restores_the_matched_record() {
    let mut f = Fixture::new();
    repository(&f);
    let owner = f.package("owner", "1.0-1").join("files");
    let file = f.base.join("root/usr/bin/tiny");
    fs::write(&file, b"orig").unwrap();
    for tag in ["one", "two"] {
        fs::create_dir_all(f.base.join(format!("db/interrupted.{tag}/tiny-1.0-1"))).unwrap();
    }
    for body in ["bad\n", "%FILES%\nusr/bin/tiny\n\n", "%FILES%\n\n"] {
        fs::write(&owner, body).unwrap();
        success(&f.rpc("plan", install()));
        let mut lock = f.service.db.current.lock().unwrap();
        let targets = Targets::Install(vec!["tiny".into()]);
        lock.prepare(&Monitor::resolving(&f.server, 1, &targets))
            .unwrap();
        let saved = repair::Repairs::stage(&f.service.db.config, &lock);
        assert_eq!(file.exists(), body != "%FILES%\n\n");
        if let Some(repairs) = saved {
            repairs.finish(false).unwrap();
        }
        assert_eq!(fs::read(&file).unwrap(), b"orig");
    }
}
