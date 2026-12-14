//! Host tests for the streaming extractor. Non-Unix host runs exercise the
//! same code paths as Android (symlink/hardlink creation is host-skipped on
//! non-unix; problems list records it).

use std::io::Write;
#[cfg(unix)]
use std::os::unix::fs::PermissionsExt;
#[cfg(unix)]
use std::path::Path;
use std::sync::atomic::AtomicBool;

use rootfs_extract::{extract_reader, ExtractError};
use tar::Builder;

fn fixture_tar() -> Vec<u8> {
    let mut tb = Builder::new(Vec::new());
    let mut h = tar::Header::new_gnu();
    h.set_size(5);
    h.set_mode(0o644);
    h.set_cksum();
    tb.append_data(&mut h, "dir/file.txt", &b"hello"[..])
        .unwrap();
    let mut h = tar::Header::new_gnu();
    h.set_entry_type(tar::EntryType::Symlink);
    h.set_size(0);
    h.set_mode(0o777);
    h.set_cksum();
    tb.append_link(&mut h, "dir/link", "file.txt").unwrap();
    let mut h = tar::Header::new_gnu();
    h.set_entry_type(tar::EntryType::Link);
    h.set_size(0);
    h.set_mode(0o644);
    h.set_cksum();
    tb.append_link(&mut h, "dir/hard", "dir/file.txt").unwrap();
    let mut h = tar::Header::new_gnu();
    h.set_entry_type(tar::EntryType::Fifo);
    h.set_size(0);
    h.set_mode(0o644);
    h.set_cksum();
    tb.append_data(&mut h, "dev/fifo0", &[][..]).unwrap();
    let mut h = tar::Header::new_gnu();
    h.set_size(13);
    h.set_mode(0o4755); // setuid: must be stripped
    h.set_cksum();
    tb.append_data(&mut h, "suid.bin", &b"suid-content!"[..])
        .unwrap();
    tb.finish().unwrap();
    tb.into_inner().unwrap()
}

/// Hand-crafted GNU tar entry (the tar crate refuses to build ".." paths).
fn raw_regular_entry(name: &str, data: &[u8]) -> Vec<u8> {
    assert!(name.len() <= 100);
    let mut block = [0u8; 512];
    block[..name.len()].copy_from_slice(name.as_bytes());
    block[100..108].copy_from_slice(b"0000644\0");
    let size_str = format!("{:011o}\0", data.len());
    block[124..136].copy_from_slice(size_str.as_bytes());
    block[156] = b'0'; // typeflag: regular
    for b in block[148..156].iter_mut() {
        *b = b' ';
    }
    let sum: u32 = block.iter().map(|&b| b as u32).sum();
    let cksum = format!("{:06o}\0 ", sum);
    block[148..156].copy_from_slice(cksum.as_bytes());
    let mut out = block.to_vec();
    out.extend_from_slice(data);
    let pad = (512 - data.len() % 512) % 512;
    out.extend(std::iter::repeat(0u8).take(pad));
    out
}

/// Hand-crafted GNU hardlink entry: name[0..100], typeflag '1', linkname[157..257].
fn raw_link_entry(name: &str, linkname: &str) -> Vec<u8> {
    assert!(name.len() <= 100);
    assert!(linkname.len() <= 100);
    let mut block = [0u8; 512];
    block[..name.len()].copy_from_slice(name.as_bytes());
    block[100..108].copy_from_slice(b"0000644\0");
    block[124..136].copy_from_slice(b"00000000000\0");
    block[136..148].copy_from_slice(b"00000000000\0");
    block[156] = b'1';
    block[157..157 + linkname.len()].copy_from_slice(linkname.as_bytes());
    for b in block[148..156].iter_mut() {
        *b = b' ';
    }
    let sum: u32 = block.iter().map(|&b| b as u32).sum();
    let cksum = format!("{:06o}\0 ", sum);
    block[148..156].copy_from_slice(cksum.as_bytes());
    block.to_vec()
}

/// Concatenated raw entries + the mandatory two-zero-block EOF marker.
fn tar_with_eof(entries: Vec<Vec<u8>>) -> Vec<u8> {
    let mut out = Vec::new();
    for e in entries {
        out.extend_from_slice(&e);
    }
    out.extend(std::iter::repeat(0u8).take(1024));
    out
}

fn zst_of(tar: &[u8]) -> Vec<u8> {
    let mut enc = zstd::stream::write::Encoder::new(Vec::new(), 3).unwrap();
    enc.write_all(tar).unwrap();
    enc.finish().unwrap()
}

#[test]
fn extracts_files_symlinks_hardlinks_and_skips_special() {
    let dir = tempfile::tempdir().unwrap();
    let tar = fixture_tar();
    let zst = zst_of(&tar);

    let mut progress = Vec::new();
    let cancel = AtomicBool::new(false);
    let stats = extract_reader(
        zst.as_slice(),
        dir.path(),
        Some(5 + 13),
        &mut |w, t, name| progress.push((w, t, name.to_string())),
        &cancel,
    )
    .unwrap();

    assert_eq!(stats.entry_count, 5);
    assert_eq!(stats.skipped_special, 1);
    assert_eq!(stats.wrote_bytes, 5 + 13);
    assert!(dir.path().join("dir/file.txt").exists());
    assert_eq!(
        std::fs::read_to_string(dir.path().join("dir/file.txt")).unwrap(),
        "hello"
    );
    assert!(!dir.path().join("dev/fifo0").exists());
    assert!(!progress.is_empty());

    #[cfg(unix)]
    {
        let l = std::fs::read_link(dir.path().join("dir/link")).unwrap();
        assert_eq!(l, Path::new("file.txt"));
        let meta = std::fs::metadata(dir.path().join("dir/hard")).unwrap();
        assert_eq!(meta.len(), 5);
        // setuid stripped: mode has no 0o4000 bit
        let mode = std::fs::metadata(dir.path().join("suid.bin"))
            .unwrap()
            .permissions()
            .mode();
        assert_eq!(mode & 0o4000, 0);
        assert_eq!(mode & 0o777, 0o755);
    }
}

#[test]
fn traversal_entry_is_rejected() {
    let dir = tempfile::tempdir().unwrap();
    let tar = tar_with_eof(vec![raw_regular_entry("../escape.txt", b"evil")]);
    let zst = zst_of(&tar);
    let cancel = AtomicBool::new(false);
    let err =
        extract_reader(zst.as_slice(), dir.path(), None, &mut |_, _, _| {}, &cancel).unwrap_err();
    assert!(matches!(err, ExtractError::UnsafePath(_)), "{err:?}");
    assert!(!dir.path().join("escape.txt").exists());
    assert!(!dir.path().parent().unwrap().join("escape.txt").exists());
}

#[test]
fn cancel_stops_extraction() {
    let dir = tempfile::tempdir().unwrap();
    let tar = fixture_tar();
    let zst = zst_of(&tar);
    let cancel = AtomicBool::new(true); // cancel before the first byte
    let err =
        extract_reader(zst.as_slice(), dir.path(), None, &mut |_, _, _| {}, &cancel).unwrap_err();
    assert!(matches!(err, ExtractError::Canceled));
}

#[test]
fn truncated_stream_fails_cleanly() {
    let dir = tempfile::tempdir().unwrap();
    let cancel = AtomicBool::new(false);
    let err = extract_reader(
        &b"\x28\xb5\x2f\xfd garbage"[..],
        dir.path(),
        None,
        &mut |_, _, _| {},
        &cancel,
    );
    assert!(err.is_err());
}

#[test]
fn hardlink_missing_target_is_rejected() {
    let dir = tempfile::tempdir().unwrap();
    let mut tb = Builder::new(Vec::new());
    let mut h = tar::Header::new_gnu();
    h.set_entry_type(tar::EntryType::Link);
    h.set_size(0);
    h.set_mode(0o644);
    h.set_cksum();
    tb.append_link(&mut h, "orphan-hard", "does-not-exist")
        .unwrap();
    tb.finish().unwrap();
    let tar = tb.into_inner().unwrap();
    let zst = zst_of(&tar);
    let cancel = AtomicBool::new(false);
    let err =
        extract_reader(zst.as_slice(), dir.path(), None, &mut |_, _, _| {}, &cancel).unwrap_err();
    assert!(matches!(err, ExtractError::UnsafeLink(_)), "{err:?}");
}

#[test]
fn hardlink_target_traversal_is_rejected() {
    for linkname in ["../../outside", "/abs/outside"] {
        let dir = tempfile::tempdir().unwrap();
        let tar = tar_with_eof(vec![raw_link_entry("evil-hard", linkname)]);
        let zst = zst_of(&tar);
        let cancel = AtomicBool::new(false);
        let err = extract_reader(zst.as_slice(), dir.path(), None, &mut |_, _, _| {}, &cancel)
            .unwrap_err();
        assert!(
            matches!(err, ExtractError::UnsafeLink(_)),
            "linkname {linkname}: {err:?}"
        );
        assert!(!dir.path().join("evil-hard").exists());
    }
}

#[cfg(unix)]
#[test]
fn symlink_ancestor_blocks_child_write() {
    let dir = tempfile::tempdir().unwrap();
    let mut tb = Builder::new(Vec::new());
    let mut h = tar::Header::new_gnu();
    h.set_entry_type(tar::EntryType::Symlink);
    h.set_size(0);
    h.set_mode(0o777);
    h.set_cksum();
    tb.append_link(&mut h, "a", "/tmp/spatialdesktop-outside")
        .unwrap();
    let mut h = tar::Header::new_gnu();
    h.set_size(4);
    h.set_mode(0o644);
    h.set_cksum();
    tb.append_data(&mut h, "a/b", &b"evil"[..]).unwrap();
    tb.finish().unwrap();
    let zst = zst_of(&tb.into_inner().unwrap());
    let cancel = AtomicBool::new(false);
    let err =
        extract_reader(zst.as_slice(), dir.path(), None, &mut |_, _, _| {}, &cancel).unwrap_err();
    assert!(matches!(err, ExtractError::UnsafePath(_)), "{err:?}");
    assert!(!dir.path().join("a/b").exists());
    // The symlink entry itself was written before the child was rejected.
    assert_eq!(
        std::fs::read_link(dir.path().join("a")).unwrap(),
        Path::new("/tmp/spatialdesktop-outside")
    );
}

#[cfg(unix)]
#[test]
fn absolute_symlink_target_stored_as_data() {
    let dir = tempfile::tempdir().unwrap();
    let mut tb = Builder::new(Vec::new());
    let mut h = tar::Header::new_gnu();
    h.set_entry_type(tar::EntryType::Symlink);
    h.set_size(0);
    h.set_mode(0o777);
    h.set_cksum();
    tb.append_link(&mut h, "var/run", "/run").unwrap();
    tb.finish().unwrap();
    let zst = zst_of(&tb.into_inner().unwrap());
    let cancel = AtomicBool::new(false);
    let stats =
        extract_reader(zst.as_slice(), dir.path(), None, &mut |_, _, _| {}, &cancel).unwrap();
    assert!(stats.problems.is_empty(), "{:?}", stats.problems);
    assert_eq!(
        std::fs::read_link(dir.path().join("var/run")).unwrap(),
        Path::new("/run")
    );
}

#[cfg(unix)]
#[test]
fn regular_entry_replaces_symlink() {
    let dir = tempfile::tempdir().unwrap();
    let mut tb = Builder::new(Vec::new());
    let mut h = tar::Header::new_gnu();
    h.set_entry_type(tar::EntryType::Symlink);
    h.set_size(0);
    h.set_mode(0o777);
    h.set_cksum();
    tb.append_link(&mut h, "x", "outside-target").unwrap();
    let mut h = tar::Header::new_gnu();
    h.set_size(4);
    h.set_mode(0o644);
    h.set_cksum();
    tb.append_data(&mut h, "x", &b"data"[..]).unwrap();
    tb.finish().unwrap();
    let zst = zst_of(&tb.into_inner().unwrap());
    let cancel = AtomicBool::new(false);
    let stats =
        extract_reader(zst.as_slice(), dir.path(), None, &mut |_, _, _| {}, &cancel).unwrap();
    assert!(stats.problems.is_empty(), "{:?}", stats.problems);
    let meta = std::fs::symlink_metadata(dir.path().join("x")).unwrap();
    assert!(meta.file_type().is_file());
    assert_eq!(
        std::fs::read_to_string(dir.path().join("x")).unwrap(),
        "data"
    );
}

#[cfg(unix)]
#[test]
fn overlay_replaces_readonly_file_without_changing_its_old_hardlink() {
    let dir = tempfile::tempdir().unwrap();
    let cancel = AtomicBool::new(false);
    let mut base = Builder::new(Vec::new());
    let mut header = tar::Header::new_gnu();
    header.set_size(3);
    header.set_mode(0o555);
    header.set_cksum();
    base.append_data(&mut header, "bin/tool", &b"old"[..])
        .unwrap();
    let mut header = tar::Header::new_gnu();
    header.set_entry_type(tar::EntryType::Link);
    header.set_size(0);
    header.set_mode(0o555);
    header.set_cksum();
    base.append_link(&mut header, "bin/alias", "bin/tool")
        .unwrap();
    base.finish().unwrap();
    let base = zst_of(&base.into_inner().unwrap());
    extract_reader(
        base.as_slice(),
        dir.path(),
        None,
        &mut |_, _, _| {},
        &cancel,
    )
    .unwrap();

    let mut overlay = Builder::new(Vec::new());
    let mut header = tar::Header::new_gnu();
    header.set_size(3);
    header.set_mode(0o555);
    header.set_cksum();
    overlay
        .append_data(&mut header, "bin/tool", &b"new"[..])
        .unwrap();
    overlay.finish().unwrap();
    let overlay = zst_of(&overlay.into_inner().unwrap());
    let stats = extract_reader(
        overlay.as_slice(),
        dir.path(),
        None,
        &mut |_, _, _| {},
        &cancel,
    )
    .unwrap();
    assert!(stats.problems.is_empty());
    assert_eq!(std::fs::read(dir.path().join("bin/tool")).unwrap(), b"new");
    assert_eq!(std::fs::read(dir.path().join("bin/alias")).unwrap(), b"old");
    assert_eq!(
        std::fs::metadata(dir.path().join("bin/tool"))
            .unwrap()
            .permissions()
            .mode()
            & 0o777,
        0o555
    );
}
