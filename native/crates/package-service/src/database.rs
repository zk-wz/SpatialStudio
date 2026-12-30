//! Filesystem identity is independent of libalpm's lazy cache. Never hash package data.
use crate::protocol::{valid_name, Error, Result, MAX_ITEMS};
use rustix::fs::{self as fd, AtFlags, FileType, Mode, OFlags};
use std::{
    ffi::{CString, OsString},
    fs::{self, File, Metadata},
    io::{self, BufRead, BufReader, Read},
    os::{
        fd::AsFd,
        unix::fs::{MetadataExt, OpenOptionsExt},
    },
    path::Path,
};

const MAX_RECORDS: usize = 300_256;
const MAX_DESC: usize = 2 << 20;
const MAX_AUDIT: u64 = 128 << 20;
const INVALID: io::ErrorKind = io::ErrorKind::InvalidData;

#[derive(PartialEq, Eq)]
struct Stamp {
    identity: (u64, u64, u32, u32, u32),
    change: (u64, u64, i64, i64, i64, i64),
}
impl Stamp {
    fn new(m: &Metadata) -> Self {
        Self {
            identity: (m.dev(), m.ino(), m.mode(), m.uid(), m.gid()),
            change: (
                m.nlink(),
                m.size(),
                m.mtime(),
                m.mtime_nsec(),
                m.ctime(),
                m.ctime_nsec(),
            ),
        }
    }
    fn at(path: &Path) -> io::Result<Option<Self>> {
        match fs::metadata(path) {
            Ok(m) => Ok(Some(Self::new(&m))),
            Err(e)
                if matches!(
                    e.kind(),
                    io::ErrorKind::NotFound | io::ErrorKind::NotADirectory
                ) =>
            {
                Ok(None)
            }
            Err(e) => Err(e),
        }
    }
}

#[derive(PartialEq, Eq)]
struct Directory {
    node: Option<Stamp>,
    entries: Vec<(OsString, Option<Stamp>)>,
    // One key per package rather than allocating paths and sorting three times.
    metadata: Vec<(Option<Stamp>, Option<Stamp>)>,
}
impl Directory {
    fn scan(path: &Path, local: bool, remaining: &mut usize) -> io::Result<Self> {
        let node = Stamp::at(path)?;
        let mut entries = Vec::new();
        let mut metadata = Vec::new();
        if local || node.is_some() {
            for item in fs::read_dir(path)? {
                let item = item?;
                *remaining = remaining.checked_sub(1).ok_or(INVALID)?;
                entries.push((item.file_name(), Stamp::at(&item.path())?));
            }
            entries.sort_unstable_by(|a, b| a.0.cmp(&b.0));
            if local {
                metadata.reserve(entries.len());
                let mut package = path.to_owned();
                for (name, stamp) in &entries {
                    if stamp
                        .as_ref()
                        .is_some_and(|s| FileType::from_raw_mode(s.identity.2).is_dir())
                    {
                        *remaining = remaining.checked_sub(2).ok_or(INVALID)?;
                        package.push(name);
                        package.push("desc");
                        let desc = Stamp::at(&package)?;
                        package.set_file_name("files");
                        let files = Stamp::at(&package)?;
                        metadata.push((desc, files));
                        package.pop();
                        package.pop();
                    }
                }
            }
        }
        Ok(Self {
            node,
            entries,
            metadata,
        })
    }
}

#[derive(PartialEq, Eq)]
pub struct Snapshot {
    root: Stamp,
    local: Directory,
    sync: Directory,
}
impl Snapshot {
    pub fn take(db: &Path) -> Result<Self> {
        Self::scan(db).map_err(|_| Error::DB)
    }
    fn scan(db: &Path) -> io::Result<Self> {
        let mut root = Stamp::new(&fs::metadata(db)?);
        // Our own db.lck changes root timestamps, length and link count.
        root.change = Default::default();
        let mut capacity = MAX_RECORDS - 3;
        let local = Directory::scan(&db.join("local"), true, &mut capacity)?;
        let sync = Directory::scan(&db.join("sync"), false, &mut capacity)?;
        Ok(Self { root, local, sync })
    }
}

pub fn directory(base: &impl AsFd, name: impl rustix::path::Arg) -> io::Result<File> {
    Ok(fd::openat(
        base,
        name,
        OFlags::RDONLY | OFlags::DIRECTORY | OFlags::NOFOLLOW | OFlags::CLOEXEC,
        Mode::empty(),
    )?
    .into())
}
pub fn entries(dir: &File) -> io::Result<impl Iterator<Item = io::Result<CString>>> {
    Ok(fd::Dir::read_from(dir)?.filter_map(|result| match result {
        Ok(item) if matches!(item.file_name().to_bytes(), b"." | b"..") => None,
        other => Some(other.map(|e| e.file_name().to_owned()).map_err(Into::into)),
    }))
}
pub fn regular(base: &File, name: &str) -> io::Result<(File, Metadata)> {
    let file = File::from(fd::openat(
        base,
        name,
        OFlags::RDONLY | OFlags::NOFOLLOW | OFlags::NONBLOCK | OFlags::CLOEXEC,
        Mode::empty(),
    )?);
    let stat = file.metadata()?;
    if !stat.is_file() {
        return Err(INVALID.into());
    }
    Ok((file, stat))
}
fn version(local: &File) -> io::Result<()> {
    let (_, m) = regular(local, "ALPM_DB_VERSION")?;
    if !(1..=32).contains(&m.len()) {
        return Err(INVALID.into());
    }
    Ok(())
}
pub fn version_present(db: &Path) -> Result<()> {
    // alpm_initialize can create a missing marker, hiding an already damaged DB.
    File::open(db.join("local"))
        .and_then(|d| version(&d))
        .map_err(|_| Error::DB)
}

pub fn audit(db: &Path) -> io::Result<Vec<(CString, CString)>> {
    let local = directory(&fd::CWD, db.join("local"))?;
    version(&local)?;
    let mut identities = Vec::new();
    let mut total = 0;
    let mut bytes = Vec::new();
    for item in entries(&local)? {
        let item = item?;
        let stat = fd::statat(&local, &item, AtFlags::SYMLINK_NOFOLLOW)?;
        if FileType::from_raw_mode(stat.st_mode).is_file() {
            continue;
        }
        if identities.len() == MAX_ITEMS {
            return Err(INVALID.into());
        }
        let package = directory(&local, &item)?;
        let (file, meta) = regular(&package, "desc")?;
        if meta.len() > MAX_DESC as u64 || meta.len() > MAX_AUDIT - total {
            return Err(INVALID.into());
        }
        bytes.clear();
        file.take((MAX_DESC + 1) as u64).read_to_end(&mut bytes)?;
        total += bytes.len() as u64;
        let (name, version) = parse_desc(&bytes).ok_or(INVALID)?;
        if total > MAX_AUDIT
            || name.contains(&b'/')
            || version.contains(&b'/')
            || item
                .to_bytes()
                .strip_prefix(name)
                .and_then(|s| s.strip_prefix(b"-"))
                != Some(version)
        {
            return Err(INVALID.into());
        }
        identities.push((CString::new(name)?, CString::new(version)?));
    }
    Ok(identities)
}

// Check only the writer's framing and two required identities. Optional and future
// fields still belong to libalpm. The 1024-byte upstream buffer includes LF and NUL.
fn parse_desc(body: &[u8]) -> Option<(&[u8], &[u8])> {
    if body.len() > MAX_DESC || body.contains(&0) {
        return None;
    }
    let mut keys: [&[u8]; 64] = [&[]; 64];
    let mut count = 0;
    let mut lines = body.split_inclusive(|b| *b == b'\n');
    let (mut name, mut version) = (None, None);
    while let Some(line) = lines.next() {
        let key = line.strip_suffix(b"\n")?;
        if key.is_empty() {
            continue;
        }
        if !(3..64).contains(&key.len())
            || key[0] != b'%'
            || !key.ends_with(b"%")
            || !key[1..key.len() - 1]
                .iter()
                .all(|b| b.is_ascii_uppercase() || b.is_ascii_digit() || *b == b'_')
            || count == keys.len()
            || keys[..count].contains(&key)
        {
            return None;
        }
        keys[count] = key;
        count += 1;
        let mut value = None;
        loop {
            let line = lines.next()?.strip_suffix(b"\n")?;
            if line.is_empty() {
                break;
            }
            if line.len() > 1022 || value.is_some() && matches!(key, b"%NAME%" | b"%VERSION%") {
                return None;
            }
            value = Some(line);
        }
        match key {
            b"%NAME%" => name = value,
            b"%VERSION%" => version = value,
            _ => (),
        }
    }
    Some((name?, version?))
}

pub fn file_count(db: &Path, name: &str, version: &str) -> io::Result<usize> {
    if !valid_name(name) || version.contains('/') {
        return Err(INVALID.into());
    }
    let file = File::options()
        .read(true)
        .custom_flags(libc::O_NONBLOCK)
        .open(
            db.join("local")
                .join(format!("{name}-{version}"))
                .join("files"),
        )?;
    if !file.metadata()?.is_file() {
        return Err(INVALID.into());
    }
    count_files(BufReader::new(file))
}
fn count_files(mut reader: impl BufRead) -> io::Result<usize> {
    let mut line = Vec::with_capacity(1024);
    let mut seen = 0;
    let mut section = 0;
    let mut count = 0usize;
    loop {
        line.clear();
        let n = reader.by_ref().take(1024).read_until(b'\n', &mut line)?;
        if n == 0 && section == 0 {
            return Ok(count);
        }
        if n >= 1024 || line.pop() != Some(b'\n') || line.contains(&0) {
            return Err(INVALID.into());
        }
        if line.is_empty() {
            section = 0;
        } else if section == 0 {
            section = match line.as_slice() {
                b"%FILES%" => 1,
                b"%BACKUP%" => 2,
                _ => return Err(INVALID.into()),
            };
            if seen & section != 0 {
                return Err(INVALID.into());
            }
            seen |= section;
        } else if section == 1 {
            count = count.checked_add(1).ok_or(INVALID)?;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn descriptor_writer_limits_and_identities() {
        const GOOD: &str = "%NAME%\nsample\n\n%VERSION%\n1.0-1\n\n";
        for good in [
            GOOD,
            "%VERSION%\n1.0-1\n\n%NAME%\nsample\n\n%FUTURE_KEY%\nvalue\nother\n\n",
            &format!("{GOOD}%DESC%\n\n"),
            &format!("\n{GOOD}\n"),
        ] {
            assert_eq!(
                parse_desc(good.as_bytes()),
                Some((b"sample".as_slice(), b"1.0-1".as_slice()))
            );
        }
        for bad in [
            "",
            "%NAME%\nsample\n\n",
            "%VERSION%\n1.0-1\n\n",
            "%NAME%\n\n%VERSION%\n1.0-1\n\n",
            "%NAME%\nsample\nextra\n\n%VERSION%\n1.0-1\n\n",
            GOOD.trim_end(),
            &GOOD[..GOOD.len() - 1],
            "%NAME%\nsample\0tail\n\n%VERSION%\n1.0-1\n\n",
        ] {
            assert!(parse_desc(bad.as_bytes()).is_none());
        }
        for suffix in [
            "%NAME%\nsample\n\n",
            "%FUTURE%\nv\n\n%FUTURE%\nw\n\n",
            "junk\n\n",
            "%%\n\n",
            "%bad%\n\n",
            "%DESC%\n",
        ] {
            assert!(parse_desc(format!("{GOOD}{suffix}").as_bytes()).is_none());
        }
        for n in [1022, 1023] {
            assert_eq!(
                parse_desc(format!("{GOOD}%DESC%\n{}\n\n", "x".repeat(n)).as_bytes()).is_some(),
                n == 1022
            );
        }
        let mut s = GOOD.to_owned();
        for n in 0..62 {
            s += &format!("%FUTURE_{n}%\nvalue\n\n");
        }
        assert!(parse_desc(s.as_bytes()).is_some());
        s += "%EXTRA%\nvalue\n\n";
        assert!(parse_desc(s.as_bytes()).is_none());
        let mut body = GOOD.as_bytes().to_owned();
        body.resize(MAX_DESC + 1, b'\n');
        assert!(parse_desc(&body).is_none());
    }
    #[test]
    fn files_are_not_parsed_as_package_data() {
        for bad in [
            "bad\n\n",
            "%FILES%\na\n",
            "%FILES%\na",
            "%FILES%\n\n%FILES%\n\n",
            "%FILES%\n\n%UNKNOWN%\nvalue\n\n",
            "%FILES%\na\0b\n\n",
        ] {
            assert!(count_files(bad.as_bytes()).is_err());
        }
        for (body, n) in [
            ("", 0),
            ("%FILES%\n\n", 0),
            ("%BACKUP%\netc/conf\t0\n\n", 0),
            ("%FILES%\nfile\n\n%BACKUP%\nfile\n\n", 1),
            ("%FILES%\n%BACKUP%\na\tb\r\n\n", 2),
        ] {
            assert_eq!(count_files(body.as_bytes()).unwrap(), n);
        }
        for n in [1022, 1023] {
            assert_eq!(
                count_files(format!("%FILES%\n{}\n\n", "x".repeat(n)).as_bytes()).is_ok(),
                n == 1022
            );
        }
    }
}
