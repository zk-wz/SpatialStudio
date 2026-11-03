//! Streaming tar.zst extractor for the on-device rootfs installer.
//!
//! Design goals (see docs/progress/phases/phase-2.md task 3 / plan Stage D):
//! - streams from a borrowed fd/reader: no temp copy, no double buffering;
//! - preserves symlinks, hardlinks (fallback: copy), permission bits;
//! - strips setuid/setgid (Android privilege bits are meaningless in PRoot);
//! - skips device nodes/fifos/sockets with a counter (never fails on them);
//! - progress callback every >=32 MiB or >=250 ms; cancellation flag checked
//!   every chunk;
//! - path traversal guard: entry and hardlink-target paths are rejected when
//!   absolute or containing ".."; symlink targets are stored as data (never
//!   resolved at extract time); no entry is written below a symlink ancestor.
//!
//! The extractor never takes ownership of the input fd: the caller (JNI)
//! closes it after extraction (single-owner rule).

use std::io::{BufWriter, Read, Write};
use std::path::{Component, Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

#[cfg(unix)]
use std::os::unix::fs::PermissionsExt;
#[cfg(unix)]
use std::os::unix::io::RawFd;

use serde::Serialize;

const COPY_CHUNK: usize = 256 * 1024;
const PROGRESS_BYTES: u64 = 32 * 1024 * 1024;
const PROGRESS_INTERVAL: Duration = Duration::from_millis(250);

#[derive(Debug, Clone, Serialize)]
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

/// Reader over a borrowed fd (no ownership, no close on drop).
#[cfg(unix)]
struct BorrowedFdReader {
    fd: RawFd,
}

#[cfg(unix)]
impl Read for BorrowedFdReader {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        let n = unsafe { libc::read(self.fd, buf.as_mut_ptr() as *mut libc::c_void, buf.len()) };
        if n < 0 {
            Err(std::io::Error::last_os_error())
        } else {
            Ok(n as usize)
        }
    }
}

/// Extract from a borrowed raw fd (Android JNI path). The fd stays open and
/// owned by the caller.
#[cfg(unix)]
pub unsafe fn extract_fd(
    fd: RawFd,
    dest: &Path,
    expected_total: Option<u64>,
    on_progress: &mut dyn FnMut(u64, u64, &str),
    cancel: &AtomicBool,
) -> Result<ExtractStats, ExtractError> {
    extract_reader(
        BorrowedFdReader { fd },
        dest,
        expected_total,
        on_progress,
        cancel,
    )
}

/// Extract from any reader (host tests use a File). All logic lives here.
pub fn extract_reader<R: Read>(
    reader: R,
    dest: &Path,
    expected_total: Option<u64>,
    on_progress: &mut dyn FnMut(u64, u64, &str),
    cancel: &AtomicBool,
) -> Result<ExtractStats, ExtractError> {
    use std::io::BufRead;
    let mut buffered = std::io::BufReader::new(reader);
    let prefix = buffered
        .fill_buf()
        .map_err(|e| ExtractError::Io(e.to_string()))?;
    let decoder: Box<dyn Read + '_> = if prefix.starts_with(&[0x1f, 0x8b]) {
        Box::new(flate2::read::MultiGzDecoder::new(buffered))
    } else if prefix.starts_with(&[0x28, 0xb5, 0x2f, 0xfd]) {
        Box::new(
            zstd::stream::read::Decoder::new(buffered)
                .map_err(|e| ExtractError::Io(format!("zstd decoder: {e}")))?,
        )
    } else {
        Box::new(buffered)
    };
    let mut archive = tar::Archive::new(decoder);

    let mut stats = ExtractStats {
        wrote_bytes: 0,
        entry_count: 0,
        problems: Vec::new(),
        skipped_special: 0,
        degraded_copies: 0,
    };
    let mut dir_modes: Vec<(PathBuf, u32)> = Vec::new();
    let mut last_notify = Instant::now();
    let mut last_notified_bytes = 0u64;

    let entries = archive
        .entries()
        .map_err(|e| ExtractError::Io(format!("tar entries: {e}")))?;

    for entry in entries {
        if cancel.load(Ordering::Relaxed) {
            return Err(ExtractError::Canceled);
        }
        let mut entry = entry.map_err(|e| ExtractError::Io(format!("tar entry: {e}")))?;
        let entry_path = entry
            .path()
            .map_err(|e| ExtractError::Io(format!("tar path: {e}")))?
            .into_owned();

        // traversal guard: reject absolute paths and ".." components
        if !validate_rel_path(&entry_path) {
            return Err(ExtractError::UnsafePath(format!(
                "unsafe entry path: {}",
                entry_path.display()
            )));
        }
        // symlink-ancestor guard: no entry may land below a symlink
        ensure_safe_ancestors(dest, &entry_path)?;

        let target = dest.join(&entry_path);
        let entry_type = entry.header().entry_type();
        let mode = entry.header().mode().unwrap_or(0);

        match entry_type {
            tar::EntryType::Directory => {
                // create_dir_all follows a symlink at the final component:
                // reject it explicitly.
                if target
                    .symlink_metadata()
                    .map(|m| m.file_type().is_symlink())
                    .unwrap_or(false)
                {
                    return Err(ExtractError::UnsafePath(format!(
                        "symlink at dir path {}",
                        target.display()
                    )));
                }
                match std::fs::create_dir_all(&target) {
                    Ok(()) => dir_modes.push((target.clone(), mode)),
                    Err(_) if target.exists() => {}
                    Err(e) => {
                        return Err(ExtractError::Io(format!("mkdir {}: {e}", target.display())))
                    }
                }
                stats.entry_count += 1;
            }
            tar::EntryType::Regular => {
                // Parents are guaranteed real dirs by ensure_safe_ancestors.
                // Replace the final inode instead of truncating it: package
                // overlays must handle readonly files without modifying an
                // old hardlink alias or following a final symlink.
                if target
                    .symlink_metadata()
                    .map(|m| m.file_type().is_symlink() || m.file_type().is_file())
                    .unwrap_or(false)
                {
                    std::fs::remove_file(&target).map_err(|e| {
                        ExtractError::Io(format!("replace file {}: {e}", target.display()))
                    })?;
                }
                let file = std::fs::File::create(&target).map_err(|e| {
                    let parent_state = target.parent().map(|p| {
                        format!(
                            "parent file={} dir={} symlink={}",
                            p.is_file(),
                            p.is_dir(),
                            p.symlink_metadata()
                                .map(|m| m.file_type().is_symlink())
                                .unwrap_or(false)
                        )
                    });
                    ExtractError::Io(format!(
                        "create {}: {e} [{}]",
                        target.display(),
                        parent_state.unwrap_or_default()
                    ))
                })?;
                let mut writer = BufWriter::with_capacity(COPY_CHUNK, file);
                let mut buf = vec![0u8; COPY_CHUNK];
                let expected_size = entry.header().size().unwrap_or(0);
                let mut written: u64 = 0;
                loop {
                    if cancel.load(Ordering::Relaxed) {
                        return Err(ExtractError::Canceled);
                    }
                    let n = entry
                        .read(&mut buf)
                        .map_err(|e| ExtractError::Io(format!("read {}: {e}", target.display())))?;
                    if n == 0 {
                        break;
                    }
                    writer.write_all(&buf[..n]).map_err(|e| {
                        ExtractError::Io(format!("write {}: {e}", target.display()))
                    })?;
                    written += n as u64;
                    let now = Instant::now();
                    if stats.wrote_bytes.saturating_sub(last_notified_bytes) >= PROGRESS_BYTES
                        || now.duration_since(last_notify) >= PROGRESS_INTERVAL
                    {
                        let total = expected_total.unwrap_or(stats.wrote_bytes);
                        on_progress(stats.wrote_bytes, total, &entry_path.to_string_lossy());
                        last_notify = now;
                        last_notified_bytes = stats.wrote_bytes;
                    }
                }
                writer
                    .flush()
                    .map_err(|e| ExtractError::Io(format!("flush {}: {e}", target.display())))?;
                if written != expected_size {
                    return Err(ExtractError::Io(format!(
                        "short read {}: got {written} want {expected_size}",
                        target.display()
                    )));
                }
                // count header size (same metric as the transcode manifest):
                // hardlink-copy degradation writes the same bytes without
                // changing the manifest totalBytes contract
                stats.wrote_bytes += expected_size;
                set_mode(&target, mode);
                stats.entry_count += 1;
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
                // Symlink targets are stored as data: absolute paths and ".."
                // are legal rootfs content (resolved inside the guest at run
                // time). Safety comes from ensure_safe_ancestors rejecting any
                // later entry below a symlink ancestor.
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
                stats.entry_count += 1;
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
                let link_rel = link_to_path(&link);
                if !validate_rel_path(&link_rel) {
                    return Err(ExtractError::UnsafeLink(format!(
                        "unsafe hardlink target {} -> {}",
                        entry_path.display(),
                        link_rel.display()
                    )));
                }
                // Every component of the target (including the final one) must
                // already be a real, non-symlink path on the host filesystem.
                ensure_safe_link_target(dest, &link_rel)?;
                let link_target = dest.join(&link_rel);
                let _ = std::fs::remove_file(&target);
                if std::fs::hard_link(&link_target, &target).is_err() {
                    // Device link(2) restrictions (SELinux/fs) are expected on
                    // Android: degrade to a content copy. Benign - the copy is
                    // byte-identical - so it is counted, never fatal.
                    match copy_hardlink_target(&link_target, &target, mode) {
                        Ok(copied) => {
                            // hardlink entries carry size=0 in the manifest metric;
                            // the degraded copy must not inflate wrote_bytes
                            let _ = copied;
                            stats.degraded_copies += 1;
                        }
                        Err(e) => stats.problems.push(format!(
                            "hardlink copy failed: {} -> {}: {e}",
                            entry_path.display(),
                            link.display()
                        )),
                    }
                }
                stats.entry_count += 1;
            }
            _ => {
                // fifo/char/block/socket and anything exotic: skip + count
                stats.skipped_special += 1;
                stats.entry_count += 1;
            }
        }
    }

    // final completion tick so callers observe 100% even for small archives
    {
        let total = expected_total.unwrap_or(stats.wrote_bytes);
        on_progress(stats.wrote_bytes, total, "");
    }

    // apply directory modes after all children exist (writes would fail otherwise)
    for (path, mode) in dir_modes.into_iter().rev() {
        set_mode(&path, mode);
    }
    Ok(stats)
}

/** Copy fallback for Android's denied link(2), including the tar mode. */
fn copy_hardlink_target(source: &Path, target: &Path, mode: u32) -> std::io::Result<u64> {
    let copied = std::fs::copy(source, target)?;
    set_mode(target, mode);
    Ok(copied)
}

/// True when the archive-relative path has no absolute or ".." components.
fn validate_rel_path(p: &Path) -> bool {
    p.components()
        .all(|comp| matches!(comp, Component::Normal(_) | Component::CurDir))
}

/// Walk every component prefix of `rel` under `dest` and guarantee that no
/// existing component is a symlink. Missing intermediate components are
/// Walk every component prefix of `rel` under `dest` and guarantee that no
/// existing *intermediate* component is a symlink. Missing intermediate
/// components are created as real directories; the final component is left to
/// the caller (Regular overwrites a symlink there, Directory rejects it).
fn ensure_safe_ancestors(dest: &Path, rel: &Path) -> Result<(), ExtractError> {
    let mut prefix = PathBuf::new();
    let mut comps = rel.components().peekable();
    while let Some(comp) = comps.next() {
        prefix.push(comp.as_os_str());
        let full = dest.join(&prefix);
        let is_last = comps.peek().is_none();
        if is_last {
            continue;
        }
        match std::fs::symlink_metadata(&full) {
            Ok(meta) => {
                if meta.file_type().is_symlink() {
                    return Err(ExtractError::UnsafePath(format!(
                        "symlink ancestor {}",
                        full.display()
                    )));
                }
                if !meta.file_type().is_dir() {
                    return Err(ExtractError::UnsafePath(format!(
                        "non-dir ancestor {}",
                        full.display()
                    )));
                }
            }
            Err(_) => {
                std::fs::create_dir(&full)
                    .map_err(|e| ExtractError::Io(format!("mkdir {}: {e}", full.display())))?;
            }
        }
    }
    Ok(())
}

/// Walk every component (including the final one) of the hardlink target and
/// guarantee it exists as a real, non-symlink file whose ancestors are real
/// directories.
fn ensure_safe_link_target(dest: &Path, link_rel: &Path) -> Result<(), ExtractError> {
    let mut prefix = PathBuf::new();
    let mut comps = link_rel.components().peekable();
    while let Some(comp) = comps.next() {
        prefix.push(comp.as_os_str());
        let full = dest.join(&prefix);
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
    Ok(())
}

fn link_to_path(link: &std::path::Path) -> PathBuf {
    // GNU hardlink names are archive-relative; normalize a leading "./".
    if let Ok(stripped) = link.strip_prefix("./") {
        stripped.to_path_buf()
    } else {
        link.to_path_buf()
    }
}

#[cfg(unix)]
fn set_mode(path: &Path, mode: u32) {
    // strip setuid/setgid (Android privilege bits are meaningless in PRoot)
    if let Ok(perms) = std::fs::metadata(path) {
        let mut p = perms.permissions();
        p.set_mode(mode & 0o777);
        let _ = std::fs::set_permissions(path, p);
    }
}

#[cfg(not(unix))]
fn set_mode(_path: &Path, _mode: u32) {}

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

        copy_hardlink_target(&source, &target, 0o4755).unwrap();

        assert_eq!(std::fs::read(&target).unwrap(), b"compiler");
        assert_eq!(
            std::fs::metadata(&target).unwrap().permissions().mode() & 0o7777,
            0o755,
        );
    }
}
