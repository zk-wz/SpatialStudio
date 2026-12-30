//! The sole owner of libalpm objects. Package and file-list borrows cannot cross a
//! refresh, transaction release or handle replacement. No raw package enters a plan.
use crate::{
    archive, database,
    ffi::*,
    policy::{self, Policy},
    progress::{self, Monitor},
    protocol::{Error, Result, Targets},
};
use std::{
    ffi::{c_char, c_int, c_void, CStr, CString, OsStr},
    fs,
    ops::Deref,
    os::unix::ffi::OsStrExt,
    path::{Path, PathBuf},
    ptr::{self, NonNull},
};

const PROTECTED: &[&str] = &[
    "pacman",
    "glibc",
    "filesystem",
    "bash",
    "archlinux-keyring",
    "archlinuxarm-keyring",
    "archlinux-appstream-data",
    "foot",
    "foot-terminfo",
];
const DENIED: Error = Error::new(7007, "protected");

#[cfg_attr(test, derive(Clone))]
pub struct Config {
    pub root: PathBuf,
    pub db: PathBuf,
    pub source: Option<CString>,
    pub repo: &'static CStr,
}
impl Config {
    pub fn system() -> Result<Self> {
        Ok(Self {
            root: "/".into(),
            db: "/var/lib/pacman".into(),
            source: policy::source(Path::new("/etc/spatialdesktop/appcenter-source"))?,
            repo: c"spatial",
        })
    }
    pub fn repository(&self) -> Option<&Path> {
        Some(Path::new(OsStr::from_bytes(
            self.source.as_ref()?.as_bytes().strip_prefix(b"file://")?,
        )))
    }
}

pub struct Handle {
    raw: NonNull<alpm_handle_t>,
    local: NonNull<alpm_db_t>,
    sync: Option<NonNull<alpm_db_t>>,
    pub policy: Policy,
}
impl Drop for Handle {
    fn drop(&mut self) {
        // SAFETY: transactions and callback scopes both borrow this handle.
        unsafe {
            alpm_release(self.raw.as_ptr());
        }
    }
}

pub struct Transaction<'a>(&'a mut Handle);
impl Deref for Transaction<'_> {
    type Target = Handle;
    fn deref(&self) -> &Handle {
        self.0
    }
}
impl Drop for Transaction<'_> {
    fn drop(&mut self) {
        // SAFETY: only a successful trans_init constructs this guard.
        unsafe {
            alpm_trans_release(self.raw.as_ptr());
        }
    }
}

fn path_arg(path: &Path) -> Result<CString> {
    CString::new(path.as_os_str().as_bytes()).map_err(|_| Error::DB)
}
fn check(code: c_int) -> Result<()> {
    if code == 0 {
        Ok(())
    } else {
        Err(Error::DB)
    }
}
fn failure(code: alpm_errno_t, cancelled: bool) -> Error {
    let reason = match code {
        ALPM_ERR_HANDLE_LOCK => 7002,
        ALPM_ERR_PKG_INVALID_SIG
        | ALPM_ERR_PKG_MISSING_SIG
        | ALPM_ERR_SIG_MISSING
        | ALPM_ERR_SIG_INVALID
        | ALPM_ERR_PKG_INVALID_CHECKSUM => 7004,
        ALPM_ERR_DISK_SPACE => 7005,
        ALPM_ERR_FILE_CONFLICTS => return Error::new(7009, "file_conflicts"),
        ALPM_ERR_UNSATISFIED_DEPS | ALPM_ERR_CONFLICTING_DEPS => 7009,
        ALPM_ERR_TRANS_ABORT if cancelled => return Error::CANCEL,
        _ => 7007,
    };
    // SAFETY: libalpm returns the static error string for this error enum.
    let detail = unsafe { CStr::from_ptr(alpm_strerror(code)) }
        .to_string_lossy()
        .into_owned();
    Error(reason, detail.into())
}

unsafe extern "C" fn fetch(
    _: *mut c_void,
    url: *const c_char,
    local: *const c_char,
    force: c_int,
) -> c_int {
    // SAFETY: ALPM supplies the borrowed URL and directory only for this call.
    if url.is_null() || local.is_null() {
        return -1;
    }
    unsafe { archive::fetch(CStr::from_ptr(url), CStr::from_ptr(local), force != 0) }.unwrap_or(-1)
}

impl Handle {
    pub fn open(config: &Config, policy: Policy) -> Result<Self> {
        database::version_present(&config.db)?;
        let root = path_arg(&config.root)?;
        let db = path_arg(&config.db)?;
        let cache = path_arg(&config.root.join("var/cache/pacman/pkg/"))?;
        let log = path_arg(&config.root.join("run/spatialdesktop/package-service.log"))?;
        let gpg = path_arg(&config.root.join("etc/pacman.d/gnupg/"))?;
        let mut error = ALPM_ERR_OK;
        // SAFETY: all option strings are copied by the public API. One constructor
        // is used for startup and cache replacement, including the source policy.
        unsafe {
            let raw = NonNull::new(alpm_initialize(root.as_ptr(), db.as_ptr(), &mut error))
                .ok_or_else(|| failure(error, false))?;
            let h = raw.as_ptr();
            let Some(local) = NonNull::new(alpm_get_localdb(h)) else {
                alpm_release(h);
                return Err(Error::DB);
            };
            let mut owner = Self {
                raw,
                local,
                sync: None,
                policy: Policy::default(),
            };
            check(alpm_option_set_disable_sandbox_filesystem(h, 1))?;
            check(alpm_option_set_disable_sandbox_syscalls(h, 1))?;
            check(alpm_option_add_cachedir(h, cache.as_ptr()))?;
            check(alpm_option_set_gpgdir(h, gpg.as_ptr()))?;
            check(alpm_option_set_logfile(h, log.as_ptr()))?;
            check(alpm_option_set_default_siglevel(h, 0))?;
            check(alpm_option_set_checkspace(h, 1))?;
            check(alpm_option_set_fetchcb(h, Some(fetch), ptr::null_mut()))?;
            owner.apply_policy(policy)?;
            if let Some(url) = &config.source {
                let sync = NonNull::new(alpm_register_syncdb(
                    h,
                    config.repo.as_ptr(),
                    ALPM_SIG_USE_DEFAULT as c_int,
                ))
                .ok_or(Error::DB)?;
                check(alpm_db_add_server(sync.as_ptr(), url.as_ptr()))?;
                owner.sync = Some(sync);
            }
            Ok(owner)
        }
    }
    pub fn validate(&self, db: &Path) -> Result<()> {
        let entries = database::audit(db).map_err(|_| Error::DB)?;
        // SAFETY: the local DB is owned by self. Preflight every descriptor before
        // the first lazy cache read so a truncated database can't look empty.
        unsafe {
            check(alpm_db_get_valid(self.local.as_ptr()))?;
        }
        if self.installed()?.count() != entries.len() {
            return Err(Error::DB);
        }
        for (name, version) in entries {
            if self
                .local(&name)
                .is_none_or(|p| p.version().to_bytes() != version.as_bytes())
            {
                return Err(Error::DB);
            }
        }
        Ok(())
    }
    pub fn apply_policy(&mut self, policy: Policy) -> Result<()> {
        let h = self.raw.as_ptr();
        // SAFETY: option_add_* copies each CString. No package survives a mutable borrow.
        unsafe {
            check(alpm_option_set_ignorepkgs(h, ptr::null_mut()))?;
            check(alpm_option_set_ignoregroups(h, ptr::null_mut()))?;
            for name in &policy.packages {
                check(alpm_option_add_ignorepkg(h, name.as_ptr()))?;
            }
            for group in &policy.groups {
                check(alpm_option_add_ignoregroup(h, group.as_ptr()))?;
            }
        }
        self.policy = policy;
        Ok(())
    }
    pub fn lock(&mut self) -> Result<Transaction<'_>> {
        // SAFETY: this exclusive borrow prevents a second transaction on the same handle.
        unsafe {
            if alpm_trans_init(self.raw.as_ptr(), 0) != 0 {
                return Err(self.error(false));
            }
        }
        Ok(Transaction(self))
    }
    pub fn lock_path(&self) -> &Path {
        // SAFETY: the lock path belongs to the handle until release.
        let name = unsafe { CStr::from_ptr(alpm_option_get_lockfile(self.raw.as_ptr())) };
        Path::new(OsStr::from_bytes(name.to_bytes()))
    }
    fn error(&self, cancelled: bool) -> Error {
        // SAFETY: last error of this live, single-threaded handle.
        failure(unsafe { alpm_errno(self.raw.as_ptr()) }, cancelled)
    }
    pub fn refresh(&mut self, db: &Path, monitor: &Monitor<'_>) -> Result<()> {
        let sync = self.sync.ok_or(Error::new(7007, "sync db update failed"))?;
        if let Ok(entries) = fs::read_dir(db.join("sync")) {
            for f in entries.flatten() {
                let name = f.file_name();
                let bytes = name.as_bytes();
                if !bytes.starts_with(b".")
                    && [b".db".as_slice(), b".db.sig", b".db.part", b".db.sig.part"]
                        .iter()
                        .any(|tail| bytes.ends_with(tail))
                {
                    let _ = fs::remove_file(f.path());
                }
            }
        }
        let mut dbs = List::default();
        dbs.push(sync.as_ptr().cast())?;
        let h = self.raw.as_ptr();
        // SAFETY: update may replace sync package pointers; &mut excludes all borrows.
        let status =
            progress::observe(self.raw, monitor, || unsafe { alpm_db_update(h, dbs.0, 1) })?;
        if monitor.cancelled() {
            return Err(Error::CANCEL);
        }
        if status < 0 {
            return Err(Error::new(7007, "sync db update failed"));
        }
        Ok(())
    }
    pub fn local(&self, name: &CStr) -> Option<Package<'_>> {
        self.lookup(self.local, name)
    }
    pub fn sync(&self, name: &CStr) -> Option<Package<'_>> {
        self.lookup(self.sync?, name)
    }
    fn lookup(&self, db: NonNull<alpm_db_t>, name: &CStr) -> Option<Package<'_>> {
        // SAFETY: both DB pointers are registered on this handle.
        NonNull::new(unsafe { alpm_db_get_pkg(db.as_ptr(), name.as_ptr()) })
            .map(|raw| Package { owner: self, raw })
    }
    pub fn installed(&self) -> Result<Packages<'_>> {
        // SAFETY: the DB owns both the list and the package data.
        let list = unsafe { alpm_db_get_pkgcache(self.local.as_ptr()) };
        if list.is_null() && unsafe { alpm_errno(self.raw.as_ptr()) } != ALPM_ERR_OK {
            return Err(Error::DB);
        }
        Ok(Packages::borrow(self, list))
    }
    pub fn search(&self, query: &CStr) -> Result<Packages<'_>> {
        let mut hits = List::default();
        if let Some(db) = self.sync {
            let mut needles = List::default();
            needles.push(query.as_ptr().cast_mut().cast())?;
            // SAFETY: search borrows the needle and allocates list nodes only. The
            // packages still belong to the DB, so page directly from the result.
            if unsafe { alpm_db_search(db.as_ptr(), needles.0, &mut hits.0) } != 0 {
                return Ok(Packages::borrow(self, ptr::null_mut()));
            }
        }
        Ok(Packages {
            owner: self,
            next: hits.0,
            _nodes: hits,
        })
    }
    pub fn matches_archive(&self, path: &Path, record: &CStr) -> bool {
        let Ok(path) = path_arg(path) else {
            return false;
        };
        let mut pkg = ptr::null_mut();
        // SAFETY: pkg_load returns a caller-owned temporary package, not a cache entry.
        unsafe {
            if alpm_pkg_load(self.raw.as_ptr(), path.as_ptr(), 0, 0, &mut pkg) != 0 {
                return false;
            }
            let name = CStr::from_ptr(alpm_pkg_get_name(pkg));
            let version = CStr::from_ptr(alpm_pkg_get_version(pkg));
            let matched = record
                .to_bytes()
                .strip_prefix(name.to_bytes())
                .and_then(|s| s.strip_prefix(b"-"))
                == Some(version.to_bytes());
            alpm_pkg_free(pkg);
            matched
        }
    }
}

#[derive(Default)]
struct List(*mut alpm_list_t);
impl List {
    fn push(&mut self, value: *mut c_void) -> Result<()> {
        // SAFETY: this wrapper owns only the list nodes; callers retain all payloads.
        if unsafe { alpm_list_append(&mut self.0, value) }.is_null() {
            return Err(Error::DB);
        }
        Ok(())
    }
}
impl Drop for List {
    fn drop(&mut self) {
        // SAFETY: owned list nodes, or NULL for a borrowed package list.
        unsafe {
            alpm_list_free(self.0);
        }
    }
}
pub struct Packages<'a> {
    owner: &'a Handle,
    next: *mut alpm_list_t,
    _nodes: List,
}
impl<'a> Packages<'a> {
    fn borrow(owner: &'a Handle, next: *mut alpm_list_t) -> Self {
        Self {
            owner,
            next,
            _nodes: List::default(),
        }
    }
}
impl<'a> Iterator for Packages<'a> {
    type Item = Package<'a>;
    fn next(&mut self) -> Option<Self::Item> {
        // SAFETY: the DB/transaction or `_nodes` keeps the cursor valid; data is
        // a non-null package in each libalpm package list, never a list-owned value.
        let item = unsafe { self.next.as_ref()? };
        self.next = item.next;
        Some(Package {
            owner: self.owner,
            raw: NonNull::new(item.data.cast()).unwrap(),
        })
    }
}

#[derive(Clone, Copy)]
pub struct Package<'a> {
    owner: &'a Handle,
    raw: NonNull<alpm_pkg_t>,
}
impl<'a> Package<'a> {
    fn string(self, get: unsafe extern "C" fn(*mut alpm_pkg_t) -> *const c_char) -> &'a CStr {
        // SAFETY: only package-owned string getters are passed. The DB or transaction
        // remains borrowed until every package and string has expired.
        unsafe {
            let p = get(self.raw.as_ptr());
            if p.is_null() {
                c""
            } else {
                CStr::from_ptr(p)
            }
        }
    }
    pub fn name(self) -> &'a CStr {
        self.string(alpm_pkg_get_name)
    }
    pub fn version(self) -> &'a CStr {
        self.string(alpm_pkg_get_version)
    }
    pub fn description(self) -> &'a CStr {
        self.string(alpm_pkg_get_desc)
    }
    pub fn arch(self) -> &'a CStr {
        self.string(alpm_pkg_get_arch)
    }
    pub fn filename(self) -> &'a CStr {
        self.string(alpm_pkg_get_filename)
    }
    pub fn repo(self) -> &'a CStr {
        // SAFETY: the DB name shares the lifetime of the borrowed package.
        unsafe {
            let db = alpm_pkg_get_db(self.raw.as_ptr());
            if db.is_null() {
                c""
            } else {
                CStr::from_ptr(alpm_db_get_name(db))
            }
        }
    }
    pub fn sizes(self) -> (i64, i64) {
        // SAFETY: size getters do not invalidate any package data.
        unsafe {
            (
                alpm_pkg_download_size(self.raw.as_ptr()),
                alpm_pkg_get_isize(self.raw.as_ptr()),
            )
        }
    }
    pub fn ignored(self) -> bool {
        // SAFETY: the package and policy belong to the same live handle.
        unsafe { alpm_pkg_should_ignore(self.owner.raw.as_ptr(), self.raw.as_ptr()) != 0 }
    }
    pub fn files(self, db: &Path) -> Result<impl Iterator<Item = &'a CStr>> {
        const BAD: Error = Error::new(7007, "package file metadata unreadable");
        // SAFETY: package pointers only originate from this borrowed ALPM handle.
        let local = unsafe { alpm_pkg_get_origin(self.raw.as_ptr()) == ALPM_PKG_FROM_LOCALDB };
        let expected = if local {
            Some(
                database::file_count(
                    db,
                    self.name().to_str().map_err(|_| BAD)?,
                    self.version().to_str().map_err(|_| BAD)?,
                )
                .map_err(|_| BAD)?,
            )
        } else {
            None
        };
        // SAFETY: libalpm owns the contiguous file array and its names. Never
        // construct a slice from the allowed NULL pointer of an empty array.
        unsafe {
            let files = alpm_pkg_get_files(self.raw.as_ptr()).as_ref().ok_or(BAD)?;
            if expected.is_some_and(|size| size != files.count)
                || (files.count != 0 && files.files.is_null())
            {
                return Err(BAD);
            }
            let entries = if files.count == 0 {
                &[]
            } else {
                std::slice::from_raw_parts(files.files, files.count)
            };
            Ok(entries
                .iter()
                .filter_map(|f| (!f.name.is_null()).then(|| CStr::from_ptr(f.name))))
        }
    }
}

impl Transaction<'_> {
    pub fn additions(&self) -> Packages<'_> {
        // SAFETY: this borrow cannot outlive the prepared transaction.
        Packages::borrow(self, unsafe { alpm_trans_get_add(self.raw.as_ptr()) })
    }
    pub fn removals(&self) -> Packages<'_> {
        // SAFETY: this borrow cannot outlive the prepared transaction.
        Packages::borrow(self, unsafe { alpm_trans_get_remove(self.raw.as_ptr()) })
    }
    pub fn record(&mut self, root: &Path, targets: &[String]) -> Result<()> {
        let mut missing = Vec::with_capacity(targets.len());
        for name in targets {
            let key = CString::new(name.as_str()).map_err(|_| Error::POST)?;
            if !self.local(&key).ok_or(Error::POST)?.ignored() && !missing.contains(&name.as_str())
            {
                missing.push(name.as_str());
            }
        }
        policy::record(root, &missing).map_err(|_| Error::POST)?;
        self.0
            .apply_policy(Policy::load(root).map_err(|_| Error::POST)?)
            .map_err(|_| Error::POST)
    }
    pub fn prepare(&mut self, monitor: &Monitor<'_>) -> Result<()> {
        let h = self.raw;
        progress::observe(h, monitor, || {
            let targets = monitor.targets;
            // SAFETY: input names were decoded in full. These operations use only
            // cache packages belonging to this exclusive transaction.
            unsafe {
                if !matches!(targets, Targets::Remove(_))
                    && alpm_sync_sysupgrade(h.as_ptr(), 0) != 0
                {
                    return Err(self.error(monitor.cancelled()));
                }
                match targets {
                    Targets::Install(names) => {
                        for name in names {
                            let key = CString::new(name.as_str()).map_err(|_| Error::BAD)?;
                            let p = self
                                .sync(&key)
                                .ok_or(Error::new(7007, "package not found"))?;
                            if alpm_add_pkg(h.as_ptr(), p.raw.as_ptr()) != 0
                                && alpm_errno(h.as_ptr()) != ALPM_ERR_TRANS_DUP_TARGET
                            {
                                return Err(self.error(monitor.cancelled()));
                            }
                        }
                    }
                    Targets::Remove(names) => {
                        for name in names {
                            if PROTECTED.contains(&name.as_str()) {
                                return Err(DENIED);
                            }
                            let key = CString::new(name.as_str()).map_err(|_| Error::BAD)?;
                            let p = self
                                .local(&key)
                                .ok_or(Error::new(7007, "package not installed"))?;
                            if alpm_remove_pkg(h.as_ptr(), p.raw.as_ptr()) != 0 {
                                return Err(self.error(monitor.cancelled()));
                            }
                        }
                    }
                    Targets::Upgrade => (),
                }
            }
            self.execute(alpm_trans_prepare, monitor)?;
            if monitor.cancelled() {
                return Err(Error::CANCEL);
            }
            if matches!(targets, Targets::Remove(_)) {
                if self
                    .removals()
                    .any(|p| PROTECTED.contains(&p.name().to_str().unwrap_or_default()))
                {
                    return Err(DENIED);
                }
            } else {
                for pkg in self.additions().chain(self.removals()) {
                    if self.local(pkg.name()).is_some_and(Package::ignored)
                        && !targets.explicit(pkg.name().to_str().unwrap_or_default())
                    {
                        return Err(Error::new(
                            7009,
                            "transaction would change another ignored application",
                        ));
                    }
                }
            }
            Ok(())
        })?
    }
    pub fn commit(&mut self, monitor: &Monitor<'_>) -> Result<()> {
        // libalpm doesn't enter PREPARED for a no-op. Never commit that state.
        if self.additions().next().is_none() && self.removals().next().is_none() {
            return Ok(());
        }
        progress::observe(self.raw, monitor, || {
            self.execute(alpm_trans_commit, monitor)
        })?
    }
    fn execute(
        &mut self,
        op: unsafe extern "C" fn(*mut alpm_handle_t, *mut *mut alpm_list_t) -> c_int,
        monitor: &Monitor<'_>,
    ) -> Result<()> {
        let mut details = List::default();
        let h = self.raw.as_ptr();
        // SAFETY: the two transaction APIs return different owned detail types by
        // error code. Free each with its designated destructor, then the list nodes.
        unsafe {
            if op(h, &mut details.0) == 0 {
                return Ok(());
            }
            let code = alpm_errno(h);
            let mut entry = details.0;
            while let Some(node) = entry.as_ref() {
                match code {
                    ALPM_ERR_UNSATISFIED_DEPS => alpm_depmissing_free(node.data.cast()),
                    ALPM_ERR_CONFLICTING_DEPS => alpm_conflict_free(node.data.cast()),
                    ALPM_ERR_FILE_CONFLICTS => alpm_fileconflict_free(node.data.cast()),
                    ALPM_ERR_PKG_INVALID
                    | ALPM_ERR_PKG_INVALID_CHECKSUM
                    | ALPM_ERR_PKG_INVALID_SIG
                    | ALPM_ERR_PKG_INVALID_ARCH => libc::free(node.data),
                    _ => (),
                }
                entry = node.next;
            }
            Err(failure(code, monitor.cancelled()))
        }
    }
}
