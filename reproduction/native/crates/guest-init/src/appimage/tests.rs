use super::*;
use backhand::{FilesystemWriter, NodeHeader};
use std::io::{Cursor, Write};

// A Type 2 container with a real SquashFS and a non-launchable desktop Exec.
// Installation must select AppRun, not execute or register that Exec verbatim.
fn package(home: &Path, name: &str) -> PathBuf {
    let path = home.join(".appimage-import.part");
    let mut file = File::create(&path).unwrap();
    let mut elf = [0u8; 128];
    elf[..11].copy_from_slice(b"\x7fELF\x02\x01\x01\0AI\x02");
    elf[16] = 3; // ELF64 AArch64 PIE with one section header
    elf[18] = 183;
    elf[20] = 1;
    elf[40] = 64;
    elf[52] = 64;
    elf[58] = 64;
    elf[60] = 1;
    file.write_all(&elf).unwrap();
    let mut payload = FilesystemWriter::default();
    let desktop = format!("[Desktop Entry]\nType=Application\nName={name}\nExec=not-the-program\n[Desktop Action Extra]\nName=Wrong\n");
    payload
        .push_file(
            Cursor::new(desktop),
            "org.example.Editor.desktop",
            NodeHeader::new(0o644, 0, 0, 0),
        )
        .unwrap();
    payload
        .push_file(
            Cursor::new(b"#!/bin/sh\nexit 0\n"),
            "AppRun",
            NodeHeader::new(0o755, 0, 0, 0),
        )
        .unwrap();
    payload.write_with_offset(file, 128).unwrap();
    path
}

#[test]
fn import_update_preserves_running_generation_and_data() {
    let dir = tempfile::tempdir().unwrap();
    let home = dir.path();
    let cache = Cache::open(home).unwrap();
    let image = home.join("Applications/org.example.Editor.AppImage");
    let desktop = home.join(".local/share/applications/org.example.Editor.desktop");
    let document = home.join("notes");
    fs::write(&document, "preserve").unwrap();
    install::import(&cache, home, &package(home, "Editor")).unwrap();
    let first = cache.prepare(&image).unwrap();
    let lease = File::open(&first).unwrap();
    lease.lock_shared().unwrap();
    let bad = home.join(".appimage-bad.part");
    fs::write(&bad, "invalid").unwrap();
    assert!(install::import(&cache, home, &bad).is_err());
    assert_eq!(cache.prepare(&image).unwrap(), first);
    let old = fs::read_to_string(&desktop).unwrap();
    assert!(old.contains("Name=Editor\n"));
    assert!(!old.contains("not-the-program") && !old.contains("Wrong"));
    install::import(&cache, home, &package(home, "New editor")).unwrap();
    let second = cache.prepare(&image).unwrap();
    assert_ne!(first, second);
    assert!(first.join("AppDir/AppRun").is_file());
    assert!(fs::read_to_string(&desktop)
        .unwrap()
        .contains("Name=New editor\n"));
    drop(lease);
    fs::rename(package(home, "Self-updated editor"), &image).unwrap();
    let updated = cache.prepare(&image).unwrap();
    assert!(install::refresh(home, &image, &updated).unwrap());
    assert!(fs::read_to_string(&desktop)
        .unwrap()
        .contains("Name=Self-updated editor\n"));
    assert!(!first.exists() && !second.exists());
    install::remove(&cache, home, OsStr::new("org.example.Editor")).unwrap();
    assert!(!image.exists() && !desktop.exists() && !updated.exists());
    assert_eq!(fs::read_to_string(&document).unwrap(), "preserve");
}

#[test]
fn neither_import_nor_remove_takes_over_a_third_party_installation() {
    let dir = tempfile::tempdir().unwrap();
    let home = dir.path();
    let cache = Cache::open(home).unwrap();
    let desktop = directory(home, ".local/share/applications")
        .unwrap()
        .join("org.example.Editor.desktop");
    let image = directory(home, "Applications")
        .unwrap()
        .join("org.example.Editor.AppImage");
    fs::write(&image, "original").unwrap();
    let foreign = format!(
        "[Desktop Entry]\nType=Application\nExec=\"{}\" %F\nTryExec={}\n[Desktop Action Extra]\nX-SpatialStudio-AppImage=true\n",
        image.display(), image.display()
    );
    fs::write(&desktop, &foreign).unwrap();
    let incoming = package(home, "Replacement");
    assert_eq!(
        install::import(&cache, home, &incoming).unwrap_err().kind(),
        ErrorKind::AlreadyExists
    );
    assert!(!install::refresh(home, &image, &cache.prepare(&incoming).unwrap()).unwrap());
    assert!(install::remove(&cache, home, OsStr::new("org.example.Editor")).is_err());
    assert!(install::remove(&cache, home, OsStr::new("../Editor")).is_err());
    assert_eq!(fs::read_to_string(image).unwrap(), "original");
    assert_eq!(fs::read_to_string(desktop).unwrap(), foreign);
}
