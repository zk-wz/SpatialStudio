//! Streaming tar, tar.gz and tar.zst extractor for the on-device installer.
//!
//! Design goals (see docs/work/baseline.md, P2-002):
//! - streams from a borrowed fd/reader: no temp copy, no double buffering;
//! - preserves symlinks, hardlinks (fallback: copy), permission bits;
//! - strips setuid/setgid (Android privilege bits are meaningless in SRT);
//! - skips device nodes/fifos/sockets with a counter (never fails on them);
//! - progress callback every >=32 MiB or >=250 ms; cancellation flag checked
//!   every chunk;
//! - path traversal guard: entry and hardlink-target paths are rejected when
//!   absolute or containing ".."; symlink targets are stored as data (never
//!   resolved at extract time); no entry is written below a symlink ancestor.
//!
//! The input fd belongs to the caller for the entire extraction.

use std::fs::{self, File};
use std::io::{self, BufRead, BufReader, Read, Write};
use std::path::{Component, Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

#[cfg(unix)]
use std::os::fd::BorrowedFd;
#[cfg(unix)]
use std::os::unix::fs::PermissionsExt;

use serde::Serialize;

const COPY_CHUNK: usize = 256 * 1024;
const PROGRESS_BYTES: u64 = 32 * 1024 * 1024;
const PROGRESS_INTERVAL: Duration = Duration::from_millis(250);

#[derive(Debug, Clone, Default, Serialize)]
pub struct ExtractStats {
    pub wrote_bytes: u64,
    pub entry_count: u64,
    pub problems: Vec<String>,
    pub skipped_special: u64,
    /// Hardlinks degraded to content copies (device link(2) restrictions):
    /// benign and expected, never a problem.
    pub degraded_copies: u64,
}

#[derive(Debug)]
pub enum ExtractError {
    Io(String),
    Canceled,
    /// Entry path or one of its ancestors is a symlink (or the path itself is
    /// absolute / contains "..").
    UnsafePath(String),
    /// Hardlink target is absolute, contains "..", is a symlink, or missing.
    UnsafeLink(String),
}

impl std::fmt::Display for ExtractError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            ExtractError::Io(s) => write!(f, "io: {s}"),
            ExtractError::Canceled => write!(f, "canceled"),
            ExtractError::UnsafePath(s) => write!(f, "unsafe path: {s}"),
            ExtractError::UnsafeLink(s) => write!(f, "unsafe link: {s}"),
        }
    }
}

impl std::error::Error for ExtractError {}

/// The JNI downcall owns a single environment for both events. Polling must
/// not wait for (or allocate a Java string for) a progress notification.
pub enum ExtractEvent<'a> {
    CheckCancel,
    Progress {
        written: u64,
        total: u64,
        entry: &'a str,
    },
}

type Observer<'a> = dyn FnMut(ExtractEvent<'_>) -> Result<(), ExtractError> + 'a;

#[cfg(unix)]
struct FdReader<'fd>(BorrowedFd<'fd>);

#[cfg(unix)]
impl Read for FdReader<'_> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        Ok(rustix::io::read(self.0, buf)?)
    }
}

/// Read at the current position (including pipes), or seek to a nonzero
/// asset offset. The caller keeps the descriptor open and exclusively reads it.
#[cfg(unix)]
pub fn extract_fd(
    fd: BorrowedFd<'_>,
    start_offset: u64,
    dest: &Path,
    expected_total: Option<u64>,
    observe: &mut Observer<'_>,
) -> Result<ExtractStats, ExtractError> {
    if start_offset != 0 {
        rustix::fs::seek(fd, rustix::fs::SeekFrom::Start(start_offset))
            .map_err(|e| ExtractError::Io(format!("seek to {start_offset}: {e}")))?;
    }
    extract(FdReader(fd), dest, expected_total, observe)
}

/// Host reader with an atomic cancellation source.
pub fn extract_reader<R: Read>(
    reader: R,
    dest: &Path,
    expected_total: Option<u64>,
    on_progress: &mut dyn FnMut(u64, u64, &str),
    cancel: &AtomicBool,
) -> Result<ExtractStats, ExtractError> {
    extract(reader, dest, expected_total, &mut |event| {
        match event {
            ExtractEvent::CheckCancel if cancel.load(Ordering::Relaxed) => {
                return Err(ExtractError::Canceled);
            }
            ExtractEvent::CheckCancel => {}
            ExtractEvent::Progress {
                written,
                total,
                entry,
            } => on_progress(written, total, entry),
        }
        Ok(())
    })
}

fn extract(
    reader: impl Read,
    dest: &Path,
    expected_total: Option<u64>,
    observe: &mut Observer<'_>,
) -> Result<ExtractStats, ExtractError> {
    observe(ExtractEvent::CheckCancel)?;
    let mut buffered = BufReader::with_capacity(128 * 1024, reader);
    let prefix = buffered
        .fill_buf()
        .map_err(|e| ExtractError::Io(e.to_string()))?;
    // Use the decoder's own lookahead, never read and rewind the borrowed fd.
    let mut magic = [0u8; 4];
    let len = prefix.len().min(magic.len());
    magic[..len].copy_from_slice(&prefix[..len]);
    let decoder: Box<dyn Read + '_> = if prefix.starts_with(&[0x1f, 0x8b]) {
        Box::new(flate2::bufread::MultiGzDecoder::new(buffered))
    } else if prefix.starts_with(&[0x28, 0xb5, 0x2f, 0xfd]) {
        Box::new(
            zstd::stream::read::Decoder::with_buffer(buffered)
                .map_err(|e| ExtractError::Io(format!("zstd decoder: {e}")))?,
        )
    } else {
        Box::new(buffered)
    };
    let mut transfer = Transfer {
        observe,
        expected_total,
        buffer: vec![0; COPY_CHUNK],
        last_notify: Instant::now(),
        last_notified_bytes: 0,
    };
    unpack(decoder, dest, &mut transfer).map_err(|error| match error {
        ExtractError::Io(message) => {
            let [a, b, c, d] = magic;
            ExtractError::Io(format!("magic={a:02x}{b:02x}{c:02x}{d:02x} {message}"))
        }
        other => other,
    })
}

struct Transfer<'a, 'b> {
    observe: &'a mut Observer<'b>,
    expected_total: Option<u64>,
    buffer: Vec<u8>,
    last_notify: Instant,
    last_notified_bytes: u64,
}

impl Transfer<'_, '_> {
    fn check_cancel(&mut self) -> Result<(), ExtractError> {
        (self.observe)(ExtractEvent::CheckCancel)
    }

    fn notify(&mut self, written: u64, entry: &Path) -> Result<(), ExtractError> {
        (self.observe)(ExtractEvent::Progress {
            written,
            total: self.expected_total.unwrap_or(written),
            entry: &entry.to_string_lossy(),
        })?;
        self.check_cancel()
    }

    fn tick(
        &mut self,
        written: u64,
        entry: &tar::Entry<'_, impl Read>,
    ) -> Result<(), ExtractError> {
        let now = Instant::now();
        if written - self.last_notified_bytes >= PROGRESS_BYTES
            || now.duration_since(self.last_notify) >= PROGRESS_INTERVAL
        {
            let path = entry
                .path()
                .map_err(|e| ExtractError::Io(format!("tar path: {e}")))?;
            self.notify(written, &path)?;
            self.last_notified_bytes = written;
            self.last_notify = now;
        }
        Ok(())
    }
}

fn unpack(
    decoder: impl Read,
    dest: &Path,
    transfer: &mut Transfer<'_, '_>,
) -> Result<ExtractStats, ExtractError> {
    let mut archive = tar::Archive::new(decoder);
    let mut stats = ExtractStats::default();
    let mut dir_modes = Vec::new();

    let entries = archive
        .entries()
        .map_err(|e| ExtractError::Io(format!("tar entries: {e}")))?;

    for entry in entries {
        transfer.check_cancel()?;
        let mut entry = entry.map_err(|e| ExtractError::Io(format!("tar entry: {e}")))?;
        let entry_path = entry
            .path()
            .map_err(|e| ExtractError::Io(format!("tar path: {e}")))?;

        // traversal guard: reject absolute paths and ".." components
        if !validate_rel_path(&entry_path) {
            return Err(ExtractError::UnsafePath(format!(
                "unsafe entry path: {}",
                entry_path.display()
            )));
        }
        // symlink-ancestor guard: no entry may land below a symlink
        let target = checked_target(dest, &entry_path)?;
        let entry_type = entry.header().entry_type();
        let mode = || {
            entry
                .header()
                .mode()
                .map_err(|e| ExtractError::Io(format!("mode {}: {e}", entry_path.display())))
        };

        match entry_type {
            tar::EntryType::Directory => {
                let mode = mode()?;
                match existing_type(&target)? {
                    Some(kind) if kind.is_symlink() => {
                        return Err(ExtractError::UnsafePath(format!(
                            "symlink at dir path {}",
                            target.display()
                        )));
                    }
                    Some(kind) if kind.is_dir() => {}
                    _ => fs::create_dir_all(&target).map_err(|e| {
                        ExtractError::Io(format!("mkdir {}: {e}", target.display()))
                    })?,
                }
                dir_modes.push((target, mode));
            }
            tar::EntryType::Regular => {
                let mode = mode()?;
                // Unlike Header::size, this includes local PAX overrides.
                let expected_size = entry.size();
                // Replace the final inode instead of truncating it: package
                // overlays must handle readonly files without modifying an
                // old hardlink alias or following a final symlink.
                if existing_type(&target)?.is_some_and(|kind| kind.is_symlink() || kind.is_file()) {
                    std::fs::remove_file(&target).map_err(|e| {
                        ExtractError::Io(format!("replace file {}: {e}", target.display()))
                    })?;
                }
                let mut file = File::create_new(&target)
                    .map_err(|e| ExtractError::Io(format!("create {}: {e}", target.display())))?;
                let mut written = 0;
                while written < expected_size {
                    let take = (expected_size - written).min(COPY_CHUNK as u64) as usize;
                    let chunk = &mut transfer.buffer[..take];
                    entry
                        .read_exact(chunk)
                        .map_err(|e| ExtractError::Io(format!("read {}: {e}", target.display())))?;
                    file.write_all(chunk).map_err(|e| {
                        ExtractError::Io(format!("write {}: {e}", target.display()))
                    })?;
                    written += take as u64;
                    transfer.tick(stats.wrote_bytes + written, &entry)?;
                    if written < expected_size {
                        transfer.check_cancel()?;
                    }
                }
                set_mode(&file, mode)
                    .map_err(|e| ExtractError::Io(format!("chmod {}: {e}", target.display())))?;
                stats.wrote_bytes += written;
            }
            tar::EntryType::Symlink => {
                let link = entry
                    .link_name()
                    .map_err(|e| {
                        ExtractError::Io(format!("link name {}: {e}", entry_path.display()))
                    })?
                    .ok_or_else(|| {
                        ExtractError::Io(format!(
                            "symlink without target: {}",
                            entry_path.display()
                        ))
                    })?;
                // Absolute paths and ".." are legal symlink data resolved by
                // the guest. checked_target rejects writes through the link.
                let _ = std::fs::remove_file(&target);
                #[cfg(unix)]
                {
                    if let Err(e) = std::os::unix::fs::symlink(&link, &target) {
                        stats.problems.push(format!(
                            "symlink {} -> {}: {e}",
                            entry_path.display(),
                            link.display()
                        ));
                    }
                }
                #[cfg(not(unix))]
                {
                    stats.problems.push(format!(
                        "symlink (host skip): {} -> {}",
                        entry_path.display(),
                        link.display()
                    ));
                }
            }
            tar::EntryType::Link => {
                let link = entry
                    .link_name()
                    .map_err(|e| {
                        ExtractError::Io(format!("link name {}: {e}", entry_path.display()))
                    })?
                    .ok_or_else(|| {
                        ExtractError::Io(format!(
                            "hardlink without target: {}",
                            entry_path.display()
                        ))
                    })?;
                let link_rel = link.as_ref();
                if !validate_rel_path(link_rel) {
                    return Err(ExtractError::UnsafeLink(format!(
                        "unsafe hardlink target {} -> {}",
                        entry_path.display(),
                        link_rel.display()
                    )));
                }
                // Every component of the target (including the final one) must
                // already be a real, non-symlink path on the host filesystem.
                let link_target = checked_link_target(dest, link_rel)?;
                let mode = mode()?;
                let _ = fs::remove_file(&target);
                if std::fs::hard_link(&link_target, &target).is_err() {
                    // Device link(2) restrictions (SELinux/fs) are expected on
                    // Android: degrade to a content copy. Benign - the copy is
                    // byte-identical - so it is counted, never fatal.
                    match copy_hardlink_target(&link_target, &target, mode, transfer) {
                        Ok(()) => stats.degraded_copies += 1,
                        Err(CopyError::Observer(e)) => return Err(e),
                        Err(CopyError::Io(e)) => stats.problems.push(format!(
                            "hardlink copy failed: {} -> {}: {e}",
                            entry_path.display(),
                            link.display()
                        )),
                    }
                }
            }
            _ => {
                // fifo/char/block/socket and anything exotic: skip + count
                stats.skipped_special += 1;
            }
        }
        stats.entry_count += 1;
        if entry_type != tar::EntryType::Regular || entry.size() == 0 {
            transfer.tick(stats.wrote_bytes, &entry)?;
        }
    }

    // Children must be complete before restoring restrictive directory modes.
    // Descending paths also handle archives with children before their parents.
    dir_modes.sort_by(|(a, _), (b, _)| a.cmp(b));
    for (path, mode) in dir_modes.into_iter().rev() {
        transfer.check_cancel()?;
        #[cfg(unix)]
        fs::set_permissions(&path, fs::Permissions::from_mode(mode & 0o777))
            .map_err(|e| ExtractError::Io(format!("chmod {}: {e}", path.display())))?;
        #[cfg(not(unix))]
        let _ = (path, mode);
    }
    transfer.check_cancel()?;
    transfer.notify(stats.wrote_bytes, Path::new(""))?;
    Ok(stats)
}

#[derive(Debug)]
enum CopyError {
    Io(io::Error),
    Observer(ExtractError),
}

impl From<io::Error> for CopyError {
    fn from(error: io::Error) -> Self {
        Self::Io(error)
    }
}

/// Copy denied hardlinks without ever counting their contents as tar payload.
fn copy_hardlink_target(
    source: &Path,
    target: &Path,
    mode: u32,
    transfer: &mut Transfer<'_, '_>,
) -> Result<(), CopyError> {
    let mut input = File::open(source)?;
    let mut output = File::create_new(target)?;
    loop {
        transfer.check_cancel().map_err(CopyError::Observer)?;
        let n = input.read(&mut transfer.buffer)?;
        if n == 0 {
            break;
        }
        output.write_all(&transfer.buffer[..n])?;
    }
    set_mode(&output, mode)?;
    Ok(())
}

fn existing_type(path: &Path) -> Result<Option<fs::FileType>, ExtractError> {
    match path.symlink_metadata() {
        Ok(meta) => Ok(Some(meta.file_type())),
        Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(None),
        Err(e) => Err(ExtractError::Io(format!("stat {}: {e}", path.display()))),
    }
}

/// True when the archive-relative path has no absolute or ".." components.
fn validate_rel_path(p: &Path) -> bool {
    p.components()
        .all(|comp| matches!(comp, Component::Normal(_) | Component::CurDir))
}

/// Build the path while checking every parent. Rebuilding by component
/// prevents a trailing slash from making lstat follow a final directory link.
fn checked_target(dest: &Path, rel: &Path) -> Result<PathBuf, ExtractError> {
    let mut full = PathBuf::with_capacity(dest.as_os_str().len() + rel.as_os_str().len() + 1);
    full.push(dest);
    let mut comps = rel.components().peekable();
    while let Some(comp) = comps.next() {
        full.push(comp.as_os_str());
        if comps.peek().is_none() {
            break;
        }
        match existing_type(&full)? {
            Some(kind) => {
                if kind.is_symlink() {
                    return Err(ExtractError::UnsafePath(format!(
                        "symlink ancestor {}",
                        full.display()
                    )));
                }
                if !kind.is_dir() {
                    return Err(ExtractError::UnsafePath(format!(
                        "non-dir ancestor {}",
                        full.display()
                    )));
                }
            }
            None => {
                std::fs::create_dir(&full)
                    .map_err(|e| ExtractError::Io(format!("mkdir {}: {e}", full.display())))?;
            }
        }
    }
    Ok(full)
}

/// Walk every component (including the final one) of the hardlink target and
/// guarantee it exists as a real, non-symlink file whose ancestors are real
/// directories.
fn checked_link_target(dest: &Path, link_rel: &Path) -> Result<PathBuf, ExtractError> {
    let mut full = PathBuf::with_capacity(dest.as_os_str().len() + link_rel.as_os_str().len() + 1);
    full.push(dest);
    let mut comps = link_rel.components().peekable();
    while let Some(comp) = comps.next() {
        full.push(comp.as_os_str());
        let meta = std::fs::symlink_metadata(&full).map_err(|e| {
            ExtractError::UnsafeLink(format!("link target missing {}: {e}", full.display()))
        })?;
        if meta.file_type().is_symlink() {
            return Err(ExtractError::UnsafeLink(format!(
                "link target is symlink {}",
                full.display()
            )));
        }
        if comps.peek().is_none() {
            if !meta.file_type().is_file() {
                return Err(ExtractError::UnsafeLink(format!(
                    "link target not a regular file {}",
                    full.display()
                )));
            }
        } else if !meta.file_type().is_dir() {
            return Err(ExtractError::UnsafeLink(format!(
                "link ancestor not a dir {}",
                full.display()
            )));
        }
    }
    Ok(full)
}

#[cfg(unix)]
fn set_mode(file: &File, mode: u32) -> io::Result<()> {
    // Apply only rwx bits, to the inode we wrote, not a new name at its path.
    file.set_permissions(fs::Permissions::from_mode(mode & 0o777))
}

#[cfg(not(unix))]
fn set_mode(_file: &File, _mode: u32) -> io::Result<()> {
    Ok(())
}

#[cfg(all(test, unix))]
mod tests {
    use super::*;
    use std::os::unix::fs::PermissionsExt;

    #[test]
    fn hardlink_copy_fallback_preserves_executable_mode() {
        let dir = tempfile::tempdir().unwrap();
        let source = dir.path().join("compiler");
        let target = dir.path().join("cc");
        std::fs::write(&source, b"compiler").unwrap();
        std::fs::set_permissions(&source, std::fs::Permissions::from_mode(0o755)).unwrap();

        let mut transfer = Transfer {
            observe: &mut |_| Ok(()),
            expected_total: None,
            buffer: vec![0; COPY_CHUNK],
            last_notify: Instant::now(),
            last_notified_bytes: 0,
        };
        copy_hardlink_target(&source, &target, 0o6751, &mut transfer).unwrap();

        assert_eq!(std::fs::read(&target).unwrap(), b"compiler");
        assert_eq!(
            std::fs::metadata(&target).unwrap().permissions().mode() & 0o7777,
            0o751,
        );
    }

    #[test]
    fn cancellation_interrupts_a_degraded_copy() {
        let dir = tempfile::tempdir().unwrap();
        let source = dir.path().join("source");
        let target = dir.path().join("alias");
        File::create(&source).unwrap().set_len(1024).unwrap();
        let mut transfer = Transfer {
            observe: &mut |_| {
                if target.metadata().unwrap().len() > 0 {
                    Err(ExtractError::Canceled)
                } else {
                    Ok(())
                }
            },
            expected_total: None,
            buffer: vec![0; 256],
            last_notify: Instant::now(),
            last_notified_bytes: 0,
        };
        let result = copy_hardlink_target(&source, &target, 0o644, &mut transfer);
        assert!(matches!(
            result,
            Err(CopyError::Observer(ExtractError::Canceled))
        ));
        assert_eq!(target.metadata().unwrap().len(), 256);
        assert_eq!(source.metadata().unwrap().len(), 1024);
    }
}
