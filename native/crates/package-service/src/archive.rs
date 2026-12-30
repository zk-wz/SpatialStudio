//! libarchive owns the current header until the next `next_header` or close.
use crate::ffi::*;
use std::{
    ffi::{CStr, CString, OsStr},
    io::{self, Read},
    os::{fd::AsRawFd, unix::ffi::OsStrExt},
    path::Path,
    ptr::{self, NonNull},
};

const BAD: io::ErrorKind = io::ErrorKind::InvalidData;
fn complete(status: i32) -> io::Result<()> {
    if status == ARCHIVE_OK as i32 {
        Ok(())
    } else {
        Err(BAD.into())
    }
}

pub struct Reader(NonNull<archive>);
pub struct Entry<'a> {
    input: &'a mut Reader,
    header: NonNull<archive_entry>,
}
struct Writer(NonNull<archive>);
impl Drop for Reader {
    fn drop(&mut self) {
        // SAFETY: exactly one owner per archive_read_new allocation.
        unsafe {
            archive_read_free(self.0.as_ptr());
        }
    }
}
impl Drop for Writer {
    fn drop(&mut self) {
        // SAFETY: the output fd remains alive until after this object is dropped.
        unsafe {
            archive_write_free(self.0.as_ptr());
        }
    }
}
impl Reader {
    pub fn open(path: &Path) -> io::Result<Self> {
        let path = CString::new(path.as_os_str().as_bytes())?;
        // SAFETY: options precede opening. libarchive copies the filename.
        unsafe {
            let reader = Self(NonNull::new(archive_read_new()).ok_or(BAD)?);
            let raw = reader.0.as_ptr();
            archive_read_support_filter_all(raw);
            archive_read_support_format_tar(raw);
            complete(archive_read_open_filename(raw, path.as_ptr(), 65536))?;
            Ok(reader)
        }
    }
    pub fn next(&mut self) -> io::Result<Option<Entry<'_>>> {
        let mut entry = ptr::null_mut();
        // SAFETY: the exclusive borrow prevents header invalidation by another read.
        let status = unsafe { archive_read_next_header(self.0.as_ptr(), &mut entry) };
        if status == ARCHIVE_EOF as i32 {
            return Ok(None);
        }
        complete(status)?;
        Ok(Some(Entry {
            input: self,
            header: NonNull::new(entry).ok_or(BAD)?,
        }))
    }
}
impl Entry<'_> {
    pub fn path(&self) -> Option<&[u8]> {
        // SAFETY: header-owned strings live for this entry's borrow.
        unsafe {
            let p = archive_entry_pathname(self.header.as_ptr());
            (!p.is_null()).then(|| CStr::from_ptr(p).to_bytes())
        }
    }
    pub fn link(&self) -> Option<&[u8]> {
        // SAFETY: the target is nullable and owned by the same header.
        unsafe {
            let p = archive_entry_symlink(self.header.as_ptr());
            (!p.is_null()).then(|| CStr::from_ptr(p).to_bytes())
        }
    }
    pub fn kind(&self) -> u32 {
        // SAFETY: the reader cannot advance during the borrow.
        unsafe { archive_entry_filetype(self.header.as_ptr()) }
    }
    pub fn size(&self) -> i64 {
        // SAFETY: same live header as kind().
        unsafe { archive_entry_size(self.header.as_ptr()) }
    }
    pub fn hard_link(&self) -> bool {
        // SAFETY: only the presence of a hardlink matters.
        unsafe { !archive_entry_hardlink(self.header.as_ptr()).is_null() }
    }
}
impl Read for Entry<'_> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        // SAFETY: libarchive writes at most the supplied slice length.
        let n =
            unsafe { archive_read_data(self.input.0.as_ptr(), buf.as_mut_ptr().cast(), buf.len()) };
        usize::try_from(n).map_err(|_| BAD.into())
    }
}
impl Writer {
    fn data(&mut self, bytes: &[u8]) -> io::Result<()> {
        // SAFETY: the slice remains live through this synchronous write.
        let n = unsafe { archive_write_data(self.0.as_ptr(), bytes.as_ptr().cast(), bytes.len()) };
        if n != bytes.len() as isize {
            return Err(io::ErrorKind::WriteZero.into());
        }
        Ok(())
    }
}

fn strip_fields(body: &mut Vec<u8>) {
    let (mut pos, mut keep, mut omit) = (0, 0, false);
    while pos < body.len() {
        let end = body[pos..]
            .iter()
            .position(|b| *b == b'\n')
            .map_or(body.len(), |n| pos + n);
        let line = &body[pos..end];
        if line.len() >= 2 && line.starts_with(b"%") && line.ends_with(b"%") {
            omit = matches!(line, b"%SHA256SUM%" | b"%MD5SUM%" | b"%PGPSIG%");
        }
        let next = end + usize::from(end < body.len());
        if !omit {
            if pos != keep {
                body.copy_within(pos..next, keep);
            }
            keep += next - pos;
        }
        pos = next;
    }
    body.truncate(keep);
}

/// Only the private database copy is rewritten. The Host verifies the outer
/// artifact, not the internal pacman package or installed files.
pub fn prepare(path: &Path) -> io::Result<()> {
    if !path.as_os_str().as_bytes().ends_with(b".db") {
        return Ok(());
    }
    let mut input = Reader::open(path)?;
    let file = tempfile::NamedTempFile::new_in(path.parent().unwrap_or(Path::new(".")))?;
    // SAFETY: the writer borrows this fd through close and never owns the fd.
    let mut writer = unsafe {
        let w = Writer(NonNull::new(archive_write_new()).ok_or(BAD)?);
        let raw = w.0.as_ptr();
        complete(archive_write_set_format_pax_restricted(raw))?;
        complete(archive_write_add_filter_gzip(raw))?;
        complete(archive_write_open_fd(raw, file.as_raw_fd()))?;
        w
    };
    let mut body = Vec::new();
    let mut buf = vec![0; 65536];
    while let Some(mut entry) = input.next()? {
        let desc = entry.kind() == libc::S_IFREG
            && entry
                .path()
                .is_some_and(|p| p.len() > 5 && p.ends_with(b"/desc"));
        if desc {
            let size = entry.size();
            if !(0..=4 << 20).contains(&size) {
                return Err(BAD.into());
            }
            body.resize(size as usize, 0);
            entry.read_exact(&mut body)?;
            strip_fields(&mut body);
            // SAFETY: update the still-live header before passing it to the writer.
            unsafe { archive_entry_set_size(entry.header.as_ptr(), body.len() as i64) };
        }
        // SAFETY: write_header copies the current entry before the next reader call.
        unsafe {
            complete(archive_write_header(
                writer.0.as_ptr(),
                entry.header.as_ptr(),
            ))?;
        }
        if desc {
            writer.data(&body)?;
        } else {
            loop {
                let n = entry.read(&mut buf)?;
                if n == 0 {
                    break;
                }
                writer.data(&buf[..n])?;
            }
        }
        // SAFETY: the entry has been written in full.
        unsafe {
            complete(archive_write_finish_entry(writer.0.as_ptr()))?;
        }
    }
    // SAFETY: close reports any compressor and trailer failure; Drop frees both.
    unsafe {
        complete(archive_read_close(input.0.as_ptr()))?;
        complete(archive_write_close(writer.0.as_ptr()))?;
    }
    drop(writer);
    file.as_file().sync_all()?;
    let (out, tmp) = file.into_parts();
    drop(out);
    tmp.persist(path)?;
    Ok(())
}

pub fn fetch(url: &CStr, local: &CStr, force: bool) -> io::Result<i32> {
    // Only the fixed file:// repo is registered. Keep a copy outside the .l2s
    // store; linked package data would alias the caller's verified source.
    let source = url.to_bytes().strip_prefix(b"file://").ok_or(BAD)?;
    let source = Path::new(OsStr::from_bytes(source));
    let dest = Path::new(OsStr::from_bytes(local.to_bytes())).join(source.file_name().ok_or(BAD)?);
    if let Ok(m) = dest.symlink_metadata() {
        if m.is_symlink() {
            std::fs::remove_file(&dest)?;
        } else if !force && m.is_file() && m.len() > 0 {
            prepare(&dest)?;
            return Ok(1);
        }
    }
    if let Err(err) = std::fs::copy(source, &dest) {
        if source.as_os_str().as_bytes().ends_with(b".sig") {
            let _ = std::fs::remove_file(dest);
            return Ok(0);
        }
        return Err(err);
    }
    prepare(&dest)?;
    Ok(0)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn private_database_is_atomic_and_keeps_unknown_fields() {
        let tmp = tempfile::tempdir().unwrap();
        let path = tmp.path().join("fixture.db");
        std::fs::write(&path, b"bad archive").unwrap();
        assert!(prepare(&path).is_err());
        assert_eq!(std::fs::read(&path).unwrap(), b"bad archive");
        let mut tar = tar::Builder::new(std::fs::File::create(&path).unwrap());
        let original =
            b"%SHA256SUM%\nold\n\n%NAME%\nx\n\n%MD5SUM%\na\n\n%PGPSIG%\nb\n\n%OTHER%\nvalue";
        for name in ["x-1/desc", "x-1/files"] {
            let mut h = tar::Header::new_gnu();
            h.set_size(original.len() as u64);
            h.set_mode(0o644);
            h.set_cksum();
            tar.append_data(&mut h, name, original.as_slice()).unwrap();
        }
        drop(tar.into_inner().unwrap());
        prepare(&path).unwrap();
        let mut reader = tar::Archive::new(flate2::read::GzDecoder::new(
            std::fs::File::open(path).unwrap(),
        ));
        let mut files = reader.entries().unwrap();
        for expected in [b"%NAME%\nx\n\n%OTHER%\nvalue".as_slice(), original] {
            let mut bytes = Vec::new();
            files
                .next()
                .unwrap()
                .unwrap()
                .read_to_end(&mut bytes)
                .unwrap();
            assert_eq!(bytes, expected);
        }
        assert!(files.next().is_none());
    }
}
