#![forbid(unsafe_code)]
//! All file moves are relative to open parents, without following a directory
//! link. A record is evidence for one package, never authority to delete a tree.
use crate::{
    alpm::{Config, Handle, Transaction},
    archive::{Entry, Reader},
    database::{directory, entries},
    protocol::{Error, Result},
};
use rustix::{
    fs::{self as fd, AtFlags, FileType, Mode, OFlags, RenameFlags},
    io::Errno,
};
use std::{
    collections::HashSet,
    ffi::{CStr, CString, OsStr},
    fs::{self, File},
    io::{self, Read},
    os::unix::ffi::OsStrExt,
    path::{Path, PathBuf},
};

fn empty_record(base: &File, name: &CStr) -> io::Result<bool> {
    let Ok(dir) = directory(base, name) else {
        return Ok(false);
    };
    for entry in entries(&dir)? {
        if entry?.as_c_str() != c"mtree"
            || !FileType::from_raw_mode(
                fd::statat(&dir, "mtree", AtFlags::SYMLINK_NOFOLLOW)?.st_mode,
            )
            .is_file()
        {
            return Ok(false);
        }
    }
    Ok(true)
}
fn move_file(from: &File, to: &File, name: &CStr) -> io::Result<()> {
    Ok(fd::renameat_with(
        from,
        name,
        to,
        name,
        RenameFlags::NOREPLACE,
    )?)
}
fn candidate(config: &Config, handle: &Handle, local: &File) -> io::Result<CString> {
    let bad = io::ErrorKind::InvalidData;
    let mut found = None;
    for item in entries(local)? {
        let name = item?;
        if !FileType::from_raw_mode(fd::statat(local, &name, AtFlags::SYMLINK_NOFOLLOW)?.st_mode)
            .is_dir()
        {
            continue;
        }
        let dir = directory(local, &name)?;
        match fd::statat(&dir, "desc", AtFlags::SYMLINK_NOFOLLOW) {
            Ok(_) => continue,
            Err(Errno::NOENT) if found.is_none() && empty_record(local, &name)? => {
                found = Some(name)
            }
            _ => return Err(bad.into()),
        }
    }
    let record = found.ok_or(bad)?;
    for item in fs::read_dir(config.repository().ok_or(bad)?)? {
        let item = item?;
        let name = item.file_name();
        let bytes = name.as_bytes();
        if bytes
            .strip_prefix(record.to_bytes())
            .is_some_and(|s| s.starts_with(b"-"))
            && bytes.windows(9).any(|s| s == b".pkg.tar.")
            && !bytes.ends_with(b".sig")
            && handle.matches_archive(&item.path(), &record)
        {
            return Ok(record);
        }
    }
    Err(bad.into())
}
pub fn reopen(config: &Config, lock: &Transaction<'_>) -> Result<Handle> {
    let open = || {
        let handle = Handle::open(config, lock.policy.clone())?;
        handle.validate(&config.db)?;
        Ok(handle)
    };
    if let Ok(handle) = open() {
        return Ok(handle);
    }
    let local = File::open(config.db.join("local")).map_err(|_| Error::DB)?;
    let record = candidate(config, lock, &local).map_err(|_| Error::DB)?;
    // Persist the directory before the rename. Neither unwinding nor a failed
    // audit may let a TempDir destructor delete the user's original record.
    let path = tempfile::Builder::new()
        .prefix("interrupted.")
        .tempdir_in(&config.db)
        .map_err(|_| Error::DB)?
        .keep();
    let backup = File::open(&path).map_err(|_| Error::DB)?;
    if move_file(&local, &backup, &record).is_err() {
        let _ = fs::remove_dir(path);
        return Err(Error::DB);
    }
    let result = open();
    if result.is_err() {
        move_file(&backup, &local, &record).map_err(|_| Error::RECOVERY)?;
        let _ = fs::remove_dir(path);
    }
    result
}

const INVALID: io::ErrorKind = io::ErrorKind::InvalidData;
fn parent(base: &File, path: &[u8], create: bool) -> io::Result<(File, CString)> {
    if !path.starts_with(b"usr/") || path.len() >= libc::PATH_MAX as usize {
        return Err(INVALID.into());
    }
    let mut at = base.try_clone()?;
    let mut parts = path.split(|&b| b == b'/').peekable();
    while let Some(part) = parts.next() {
        if part.is_empty() || part == b"." || part == b".." {
            return Err(INVALID.into());
        }
        if parts.peek().is_none() {
            return Ok((at, CString::new(part)?));
        }
        if create {
            match fd::mkdirat(&at, part, Mode::RWXU) {
                Ok(()) | Err(Errno::EXIST) => (),
                Err(e) => return Err(e.into()),
            }
        }
        at = directory(&at, part)?;
    }
    Err(INVALID.into())
}
fn compatible(
    at: &File,
    name: &CStr,
    before: &fd::Stat,
    entry: &mut Entry<'_>,
) -> io::Result<bool> {
    let ty = FileType::from_raw_mode(before.st_mode);
    if ty.is_symlink() && entry.kind() == libc::S_IFLNK {
        return Ok(entry.link() == Some(fd::readlinkat(at, name, Vec::new())?.as_bytes()));
    }
    if !ty.is_file()
        || entry.kind() != libc::S_IFREG
        || entry.hard_link()
        || before.st_nlink != 1
        || before.st_size > entry.size()
        || (before.st_size == 0 && entry.size() != 0)
    {
        return Ok(false);
    }
    let mut disk = File::from(fd::openat(
        at,
        name,
        OFlags::RDONLY | OFlags::NOFOLLOW | OFlags::CLOEXEC | OFlags::NONBLOCK,
        Mode::empty(),
    )?);
    let (mut stored, mut source) = ([0; 16384], [0; 16384]);
    let mut remaining = before.st_size;
    while remaining > 0 {
        let n = (remaining as usize).min(stored.len());
        disk.read_exact(&mut stored[..n])?;
        entry.read_exact(&mut source[..n])?;
        if stored[..n] != source[..n] {
            return Ok(false);
        }
        remaining -= n as i64;
    }
    Ok(true)
}

// Only remove empty staging ancestors. Never walk a replacement symlink or
// remove a sibling left by another record or a failed no-replace restore.
fn prune(mut path: &[u8], base: &File) {
    while let Some(end) = path.iter().rposition(|&b| b == b'/') {
        path = &path[..end];
        if path == b"usr" {
            let _ = fd::unlinkat(base, "usr", AtFlags::REMOVEDIR);
            break;
        }
        let Ok((at, name)) = parent(base, path, false) else {
            break;
        };
        if fd::unlinkat(&at, &name, AtFlags::REMOVEDIR).is_err() {
            break;
        }
    }
}

struct Saved {
    base: File,
    path: PathBuf,
    record: CString,
    files: Vec<Vec<u8>>,
}
impl Saved {
    fn stage(
        &mut self,
        root: &File,
        entry: &mut Entry<'_>,
        owned: &HashSet<&[u8]>,
    ) -> io::Result<()> {
        if !matches!(entry.kind(), libc::S_IFREG | libc::S_IFLNK) {
            return Ok(());
        }
        let name = entry.path().ok_or(INVALID)?;
        let path = name.strip_prefix(b"./").unwrap_or(name);
        if owned.contains(path) {
            return Ok(());
        }
        let (from, name) = parent(root, path, false)?;
        let stat = || fd::statat(&from, &name, AtFlags::SYMLINK_NOFOLLOW);
        let before = stat()?;
        let path = path.to_vec();
        if !compatible(&from, &name, &before, entry)? {
            return Ok(());
        }
        let (to, _) = parent(&self.base, &path, true)?;
        let identity = |s: fd::Stat| (s.st_dev, s.st_ino, s.st_ctime, s.st_ctime_nsec);
        if identity(before) == identity(stat()?) {
            move_file(&from, &to, &name)?;
            self.files.push(path);
        }
        Ok(())
    }
    fn finish(&self, root: &File, installed: bool) -> io::Result<()> {
        let mut result = Ok(());
        for path in self.files.iter().rev() {
            let restore = || -> io::Result<()> {
                let (from, name) = parent(&self.base, path, false)?;
                if installed {
                    fd::unlinkat(&from, &name, AtFlags::empty())?;
                } else {
                    move_file(&from, &parent(root, path, false)?.0, &name)?;
                }
                prune(path, &self.base);
                Ok(())
            };
            if let Err(e) = restore() {
                result = Err(e);
            }
        }
        if installed {
            if let Ok(dir) = directory(&self.base, &self.record) {
                let _ = fd::unlinkat(&dir, "mtree", AtFlags::empty());
                let _ = fd::unlinkat(&self.base, &self.record, AtFlags::REMOVEDIR);
                let _ = fs::remove_dir(&self.path);
            }
        }
        result
    }
}

fn owners<'a>(transaction: &'a Transaction<'_>, db: &Path) -> Result<HashSet<&'a [u8]>> {
    let mut owned = HashSet::new();
    for pkg in transaction.installed()? {
        owned.extend(pkg.files(db)?.map(CStr::to_bytes));
    }
    Ok(owned)
}
fn interrupted(db: &Path) -> io::Result<impl Iterator<Item = io::Result<(CString, File)>>> {
    let db = File::open(db)?;
    Ok(entries(&db)?.filter_map(move |name| match name {
        Ok(name) if name.to_bytes().starts_with(b"interrupted.") => {
            directory(&db, &name).ok().map(|dir| Ok((name, dir)))
        }
        Ok(_) => None,
        Err(e) => Some(Err(e)),
    }))
}

pub struct Repairs {
    root: File,
    saved: Vec<Saved>,
}
impl Repairs {
    pub fn stage(config: &Config, transaction: &Transaction<'_>) -> Option<Self> {
        let source = config.repository()?;
        let root = File::open(&config.root).ok()?;
        let mut saved = Vec::new();
        let mut owned = None;
        for (folder, base) in interrupted(&config.db).ok()?.flatten() {
            for pkg in transaction.additions() {
                let name = pkg.name();
                let filename = pkg.filename().to_bytes();
                if filename.contains(&b'/') || transaction.local(name).is_some() {
                    continue;
                }
                let record = [name.to_bytes(), b"-", pkg.version().to_bytes()].concat();
                if record.len() > 255 || record.contains(&b'/') {
                    continue;
                }
                let Ok(record) = CString::new(record) else {
                    continue;
                };
                if !empty_record(&base, &record).unwrap_or(false) {
                    continue;
                }
                let Ok(mut input) = Reader::open(&source.join(OsStr::from_bytes(filename))) else {
                    continue;
                };
                let files = match &owned {
                    Some(set) => set,
                    None => owned.insert(owners(transaction, &config.db).ok()?),
                };
                let mut repair = Saved {
                    base,
                    path: config.db.join(OsStr::from_bytes(folder.to_bytes())),
                    record,
                    files: Vec::new(),
                };
                while let Ok(Some(mut entry)) = input.next() {
                    // Unproven or inaccessible files stay put; ALPM, not the repair
                    // operation, reports any ensuing file conflict to the caller.
                    let _ = repair.stage(&root, &mut entry, files);
                }
                saved.push(repair);
                break;
            }
        }
        Some(Self { root, saved })
    }
    pub fn finish(self, installed: bool) -> Result<()> {
        let mut restored = true;
        for backup in self.saved.iter().rev() {
            restored &= backup.finish(&self.root, installed).is_ok();
        }
        if installed || restored {
            Ok(())
        } else {
            Err(Error::RECOVERY)
        }
    }
}

// Crash recovery reuses the exact same move primitive. No recursion through
// symlinks, overwrites or creation of missing directories in the live root.
fn restore(root: &File, backup: &File) -> io::Result<()> {
    let mut dirs = vec![b"usr".to_vec()];
    let mut restored = true;
    while let Some(path) = dirs.pop() {
        let dir = if path == b"usr" {
            directory(backup, "usr")?
        } else {
            let (at, name) = parent(backup, &path, false)?;
            directory(&at, &name)?
        };
        for entry in entries(&dir)? {
            let name = entry?;
            let file = [path.as_slice(), b"/", name.to_bytes()].concat();
            let ty = FileType::from_raw_mode(
                fd::statat(&dir, &name, AtFlags::SYMLINK_NOFOLLOW)?.st_mode,
            );
            if ty.is_dir() {
                dirs.push(file);
            } else if ty.is_symlink() || ty.is_file() {
                if parent(root, &file, false)
                    .and_then(|(to, name)| move_file(&dir, &to, &name))
                    .is_ok()
                {
                    prune(&file, backup);
                } else {
                    restored = false;
                }
            } else {
                restored = false;
            }
        }
    }
    if restored {
        Ok(())
    } else {
        Err(INVALID.into())
    }
}
pub fn resume(config: &Config, handle: &mut Handle) -> Result<()> {
    let mut pending = interrupted(&config.db).map_err(|_| Error::DB)?;
    for entry in pending.by_ref() {
        let (_, dir) = entry.map_err(|_| Error::DB)?;
        if directory(&dir, "usr").is_err() {
            continue;
        }
        let _lock = handle.lock()?;
        let root = File::open(&config.root).map_err(|_| Error::RECOVERY)?;
        let mut failed = restore_pending(&root, dir).is_err();
        for next in pending {
            failed |= next.and_then(|(_, d)| restore_pending(&root, d)).is_err();
        }
        return if failed { Err(Error::RECOVERY) } else { Ok(()) };
    }
    Ok(())
}
fn restore_pending(root: &File, dir: File) -> io::Result<()> {
    if directory(&dir, "usr").is_err() {
        return Ok(());
    }
    for name in entries(&dir)? {
        let name = name?;
        if name.as_c_str() != c"usr" && empty_record(&dir, &name)? {
            return restore(root, &dir);
        }
    }
    Ok(())
}
