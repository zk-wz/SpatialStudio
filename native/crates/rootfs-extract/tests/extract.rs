//! Host tests for the streaming extractor. Non-Unix host runs exercise the
//! same code paths as Android (symlink/hardlink creation is host-skipped on
//! non-unix; problems list records it).

use std::io::{Read, Write};
#[cfg(unix)]
use std::os::unix::fs::{MetadataExt, PermissionsExt};
#[cfg(unix)]
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};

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
    assert_eq!(progress.last(), Some(&(18, 18, String::new())));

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
    let original = std::fs::File::open(dir.path().join("bin/tool")).unwrap();
    let alias = std::fs::metadata(dir.path().join("bin/alias")).unwrap();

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
    let new = std::fs::metadata(dir.path().join("bin/tool")).unwrap();
    assert_ne!(original.metadata().unwrap().ino(), new.ino());
    assert_eq!(
        std::fs::metadata(dir.path().join("bin/alias"))
            .unwrap()
            .ino(),
        alias.ino()
    );
    assert_eq!(
        std::fs::metadata(dir.path().join("bin/tool"))
            .unwrap()
            .permissions()
            .mode()
            & 0o777,
        0o555
    );
}

fn large_entry(size: u64) -> impl Read {
    let mut header = tar::Header::new_gnu();
    header.set_path("large").unwrap();
    header.set_mode(0o644);
    header.set_size(size);
    header.set_cksum();
    std::io::Cursor::new(*header.as_bytes())
        .chain(std::io::repeat(0).take(size.next_multiple_of(512) + 1024))
}

#[test]
fn progress_includes_the_current_write_without_double_counting_it() {
    let dir = tempfile::tempdir().unwrap();
    let size = 33 * 1024 * 1024 + 17;
    let archive =
        std::io::Cursor::new(raw_regular_entry("first", b"hello")).chain(large_entry(size));
    let mut partial = false;
    let mut last = 0;
    let mut final_tick = None;
    let stats = extract_reader(
        archive,
        dir.path(),
        Some(5 + size),
        &mut |written, total, name| {
            assert_eq!(total, 5 + size);
            assert!((last..=total).contains(&written));
            last = written;
            if name == "large" {
                let length = dir.path().join(name).metadata().unwrap().len();
                assert_eq!(written, 5 + length);
                partial |= written > 5 && written < total;
            } else if name.is_empty() {
                final_tick = Some(written);
            }
        },
        &AtomicBool::new(false),
    )
    .unwrap();
    assert!(partial);
    assert_eq!(stats.wrote_bytes, 5 + size);
    assert_eq!(final_tick, Some(stats.wrote_bytes));
}

#[test]
fn cancel_from_progress_stops_before_the_next_write() {
    let dir = tempfile::tempdir().unwrap();
    let size = 33 * 1024 * 1024;
    let cancel = AtomicBool::new(false);
    let mut stopped_at = 0;
    let result = extract_reader(
        large_entry(size),
        dir.path(),
        None,
        &mut |written, total, name| {
            assert_eq!(name, "large");
            assert_eq!(written, total);
            stopped_at = written;
            cancel.store(true, Ordering::Relaxed);
        },
        &cancel,
    );
    assert!(matches!(result, Err(ExtractError::Canceled)));
    assert!((1..size).contains(&stopped_at));
    assert_eq!(
        dir.path().join("large").metadata().unwrap().len(),
        stopped_at
    );
}

#[test]
fn cancel_from_final_tick_wins_over_completion() {
    let dir = tempfile::tempdir().unwrap();
    let cancel = AtomicBool::new(false);
    let result = extract_reader(
        large_entry(7),
        dir.path(),
        None,
        &mut |written, total, name| {
            if name.is_empty() {
                assert_eq!((written, total), (7, 7));
                cancel.store(true, Ordering::Relaxed);
            }
        },
        &cancel,
    );
    assert!(matches!(result, Err(ExtractError::Canceled)));
}

#[cfg(unix)]
#[test]
fn borrowed_fd_seeks_and_polls_even_between_progress_events() {
    use rootfs_extract::{extract_fd, ExtractEvent};
    use std::os::fd::AsFd;

    let dir = tempfile::tempdir().unwrap();
    let mut file = tempfile::tempfile().unwrap();
    file.write_all(b"prefix").unwrap();
    let size = 1024 * 1024;
    std::io::copy(&mut large_entry(size), &mut file).unwrap();
    let path = dir.path().join("large");
    let result = extract_fd(file.as_fd(), 6, dir.path(), None, &mut |event| {
        if matches!(event, ExtractEvent::CheckCancel) && path.metadata().is_ok_and(|m| m.len() > 0)
        {
            return Err(ExtractError::Canceled);
        }
        Ok(())
    });
    assert!(matches!(result, Err(ExtractError::Canceled)));
    assert!((1..size).contains(&path.metadata().unwrap().len()));
    let stats = extract_fd(file.as_fd(), 6, dir.path(), None, &mut |_| Ok(())).unwrap();
    assert_eq!(stats.wrote_bytes, size);
    assert_eq!(path.metadata().unwrap().len(), size);
    assert!(file.metadata().unwrap().len() > size);
}

fn empty_header(kind: tar::EntryType, name: &str) -> tar::Header {
    let mut header = tar::Header::new_gnu();
    header.set_entry_type(kind);
    header.set_path(name).unwrap();
    header.set_mode(0o6750);
    header.set_size(0);
    header.set_cksum();
    header
}

#[test]
fn corrupt_mode_does_not_replace_an_existing_inode() {
    let dir = tempfile::tempdir().unwrap();
    let target = dir.path().join("file");
    std::fs::write(&target, b"old").unwrap();
    let mut header = empty_header(tar::EntryType::Regular, "file");
    header.as_mut_bytes()[100..108].copy_from_slice(b"not-mode");
    header.set_cksum();
    let archive = tar_with_eof(vec![header.as_bytes().to_vec()]);
    let result = extract_reader(
        archive.as_slice(),
        dir.path(),
        None,
        &mut |_, _, _| {},
        &AtomicBool::new(false),
    );
    assert!(matches!(result, Err(ExtractError::Io(message)) if message.contains("mode")));
    assert_eq!(std::fs::read(&target).unwrap(), b"old");
}

#[test]
fn directory_entry_cannot_succeed_over_a_file() {
    let dir = tempfile::tempdir().unwrap();
    std::fs::write(dir.path().join("collision"), b"old").unwrap();
    let header = empty_header(tar::EntryType::Directory, "collision");
    let archive = tar_with_eof(vec![header.as_bytes().to_vec()]);
    let result = extract_reader(
        archive.as_slice(),
        dir.path(),
        None,
        &mut |_, _, _| {},
        &AtomicBool::new(false),
    );
    assert!(matches!(result, Err(ExtractError::Io(_))));
    assert_eq!(std::fs::read(dir.path().join("collision")).unwrap(), b"old");
}

#[cfg(unix)]
#[test]
fn trailing_slash_does_not_hide_a_directory_symlink() {
    let dir = tempfile::tempdir().unwrap();
    let outside = tempfile::tempdir().unwrap();
    std::os::unix::fs::symlink(outside.path(), dir.path().join("link")).unwrap();
    let mut header = empty_header(tar::EntryType::Directory, "link");
    header.as_mut_bytes()[4] = b'/';
    header.set_cksum();
    let archive = tar_with_eof(vec![header.as_bytes().to_vec()]);
    let result = extract_reader(
        archive.as_slice(),
        dir.path(),
        None,
        &mut |_, _, _| {},
        &AtomicBool::new(false),
    );
    assert!(matches!(result, Err(ExtractError::UnsafePath(_))));
}

#[cfg(unix)]
#[test]
fn final_notification_follows_directory_mode_restoration() {
    use rootfs_extract::{extract_fd, ExtractEvent};
    use std::os::fd::AsFd;

    let dir = tempfile::tempdir().unwrap();
    let target = dir.path().join("child");
    let mut file = tempfile::tempfile().unwrap();
    let header = empty_header(tar::EntryType::Directory, "child");
    file.write_all(b"_").unwrap();
    file.write_all(&tar_with_eof(vec![header.as_bytes().to_vec()]))
        .unwrap();
    let mut completed = false;
    let result = extract_fd(file.as_fd(), 1, dir.path(), None, &mut |event| {
        match event {
            ExtractEvent::CheckCancel if target.exists() => std::fs::remove_dir(&target).unwrap(),
            ExtractEvent::Progress { entry: "", .. } => completed = true,
            _ => {}
        }
        Ok(())
    });
    assert!(matches!(result, Err(ExtractError::Io(_))));
    assert!(!completed);
    extract_fd(file.as_fd(), 1, dir.path(), None, &mut |event| {
        if let ExtractEvent::Progress { entry: "", .. } = event {
            assert_eq!(target.metadata().unwrap().mode() & 0o7777, 0o750);
            completed = true;
        }
        Ok(())
    })
    .unwrap();
    assert!(completed);
}

#[test]
fn failed_hardlink_copy_is_not_a_degradation_or_extra_payload() {
    let dir = tempfile::tempdir().unwrap();
    std::fs::create_dir(dir.path().join("occupied")).unwrap();
    let archive = tar_with_eof(vec![
        raw_regular_entry("source", b"content"),
        raw_link_entry("occupied", "./source"),
    ]);
    let stats = extract_reader(
        archive.as_slice(),
        dir.path(),
        None,
        &mut |_, _, _| {},
        &AtomicBool::new(false),
    )
    .unwrap();
    assert_eq!(stats.entry_count, 2);
    assert_eq!(stats.wrote_bytes, 7);
    assert_eq!(stats.degraded_copies, 0);
    assert_eq!(stats.problems.len(), 1);
    assert!(dir.path().join("occupied").is_dir());
}

#[test]
fn alternating_small_files_and_empty_entries_keep_distinct_contents() {
    let dir = tempfile::tempdir().unwrap();
    let mut builder = Builder::new(Vec::new());
    let mut total = 0;
    for index in 0..256u32 {
        let length = index % 4 * 257;
        let mut header = tar::Header::new_gnu();
        header.set_mode(0o644);
        header.set_size(u64::from(length));
        builder
            .append_data(
                &mut header,
                format!("data/{index}"),
                std::io::repeat(index as u8).take(u64::from(length)),
            )
            .unwrap();
        total += u64::from(length);
    }
    let tar = builder.into_inner().unwrap();
    let stats = extract_reader(
        tar.as_slice(),
        dir.path(),
        Some(total),
        &mut |_, _, _| {},
        &AtomicBool::new(false),
    )
    .unwrap();
    assert_eq!((stats.entry_count, stats.wrote_bytes), (256, total));
    for index in 0..256usize {
        let data = std::fs::read(dir.path().join(format!("data/{index}"))).unwrap();
        assert_eq!(data.len(), index % 4 * 257);
        assert!(data.iter().all(|&byte| byte == index as u8));
    }
}
