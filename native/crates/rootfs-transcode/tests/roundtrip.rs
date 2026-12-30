//! Round-trip test: tar.gz -> zst (+manifest) -> decode -> same entries.
//! The fixture includes an all-zero payload file (must not be mistaken for
//! the end-of-archive marker) and a "./"-prefixed symlink (GNU tar style).

use std::io::{Read, Write};
use std::path::Path;
use std::sync::atomic::AtomicBool;

use flate2::write::GzEncoder;
use flate2::Compression;
use tar::Builder;

fn build_tar_gz() -> Vec<u8> {
    let mut gz = GzEncoder::new(Vec::new(), Compression::default());
    {
        let mut tb = Builder::new(&mut gz);
        let mut h = tar::Header::new_gnu();
        h.set_size(4);
        h.set_mode(0o644);
        h.set_cksum();
        tb.append_data(&mut h, "a.txt", &b"1234"[..]).unwrap();
        let mut h = tar::Header::new_gnu();
        h.set_entry_type(tar::EntryType::Symlink);
        h.set_mode(0o777);
        h.set_size(0);
        h.set_cksum();
        tb.append_link(&mut h, "bin", "usr/bin").unwrap();
        let mut h = tar::Header::new_gnu();
        h.set_size(2048); // 4 zero blocks: must not be mistaken for EOF
        h.set_mode(0o644);
        h.set_cksum();
        tb.append_data(&mut h, "zeros.bin", &vec![0u8; 2048][..])
            .unwrap();
        let mut h = tar::Header::new_gnu();
        h.set_entry_type(tar::EntryType::Symlink);
        h.set_mode(0o777);
        h.set_size(0);
        h.set_cksum();
        tb.append_link(&mut h, "./lib", "usr/lib").unwrap(); // "./" prefix like Arch tarball
        tb.finish().unwrap();
    }
    gz.finish().unwrap()
}

fn entry_set(zst_path: &std::path::Path) -> Vec<(String, bool, String)> {
    let f = std::fs::File::open(zst_path).unwrap();
    let dec = zstd::stream::read::Decoder::new(f).unwrap();
    let mut ar = tar::Archive::new(dec);
    let mut out = Vec::new();
    for e in ar.entries().unwrap() {
        let mut e = e.unwrap();
        let name = e.path().unwrap().to_string_lossy().into_owned();
        let is_link = e.header().entry_type().is_symlink();
        let target = if is_link {
            e.link_name()
                .unwrap()
                .unwrap()
                .to_string_lossy()
                .into_owned()
        } else {
            let mut buf = Vec::new();
            e.read_to_end(&mut buf).unwrap();
            format!("{} bytes", buf.len())
        };
        out.push((name, is_link, target));
    }
    out.sort();
    out
}

fn transcode(dir: &Path, gz: &[u8]) -> serde_json::Value {
    let gz_path = dir.join("in.tar.gz");
    let out_path = dir.join("out.tar.zst");
    let manifest_path = dir.join("manifest.json");
    std::fs::write(&gz_path, gz).unwrap();

    let out = std::process::Command::new(env!("CARGO_BIN_EXE_rootfs-transcode"))
        .arg(&gz_path)
        .arg(&out_path)
        .arg(&manifest_path)
        .output()
        .unwrap();
    assert!(
        out.status.success(),
        "transcode failed: {}",
        String::from_utf8_lossy(&out.stderr)
    );
    let manifest: serde_json::Value =
        serde_json::from_slice(&std::fs::read(manifest_path).unwrap()).unwrap();
    assert_eq!(manifest["inBytes"], gz.len());
    assert_eq!(manifest["outBytes"], out_path.metadata().unwrap().len());
    manifest
}

#[test]
fn transcode_roundtrip() {
    let dir = tempfile::tempdir().unwrap();
    let manifest = transcode(dir.path(), &build_tar_gz());

    let got = entry_set(&dir.path().join("out.tar.zst"));
    let mut want = vec![
        ("a.txt".to_string(), false, "4 bytes".to_string()),
        ("bin".to_string(), true, "usr/bin".to_string()),
        ("lib".to_string(), true, "usr/lib".to_string()),
        ("zeros.bin".to_string(), false, "2048 bytes".to_string()),
    ];
    want.sort();
    assert_eq!(got, want);

    assert_eq!(manifest["entryCount"], 4);
    assert_eq!(manifest["totalBytes"], 4 + 2048);
    // both "bin" and the "./"-prefixed "./lib" normalize to top-level symlinks
    let links: Vec<Vec<String>> =
        serde_json::from_value(manifest["topLevelSymlinks"].clone()).unwrap();
    assert_eq!(links.len(), 2);
    assert!(links.contains(&vec!["bin".to_string(), "usr/bin".to_string()]));
    assert!(links.contains(&vec!["lib".to_string(), "usr/lib".to_string()]));
}

fn header(kind: tar::EntryType, size: u64) -> tar::Header {
    let mut header = tar::Header::new_gnu();
    header.set_mode(0o755);
    header.set_entry_type(kind);
    header.set_size(size);
    header
}

#[test]
fn extensions_match_extraction_without_rewriting_tar_bytes() {
    let dir = tempfile::tempdir().unwrap();
    let mut builder = Builder::new(Vec::new());
    let global = b"12 uname=me\n";
    builder
        .append_data(
            &mut header(tar::EntryType::XGlobalHeader, global.len() as u64),
            "GlobalHead",
            global.as_slice(),
        )
        .unwrap();
    builder
        .append_pax_extensions([("size", b"5".as_slice()), ("path", b"payload".as_slice())])
        .unwrap();
    builder
        .append_data(
            &mut header(tar::EntryType::Regular, 1),
            "short",
            b"hello".as_slice(),
        )
        .unwrap();
    builder
        .append_link(&mut header(tar::EntryType::Link, 0), "alias", "payload")
        .unwrap();
    let name = "symlink".repeat(18);
    let target = format!("usr/{}", "target".repeat(20));
    builder
        .append_link(&mut header(tar::EntryType::Symlink, 0), &name, &target)
        .unwrap();
    builder
        .append_pax_extensions([
            ("path", b"./lib64".as_slice()),
            ("linkpath", b"usr/lib".as_slice()),
        ])
        .unwrap();
    builder
        .append_link(&mut header(tar::EntryType::Symlink, 0), "other", "short")
        .unwrap();
    builder
        .append_link(&mut header(tar::EntryType::Symlink, 0), "bin", "usr/bin")
        .unwrap();
    let tar = builder.into_inner().unwrap();
    let mut gz = GzEncoder::new(Vec::new(), Compression::default());
    gz.write_all(&tar).unwrap();
    let manifest = transcode(dir.path(), &gz.finish().unwrap());
    let compressed = std::fs::read(dir.path().join("out.tar.zst")).unwrap();
    assert_eq!(
        zstd::stream::decode_all(compressed.as_slice()).unwrap(),
        tar
    );
    assert_eq!(
        manifest["topLevelSymlinks"],
        serde_json::json!([[name, target], ["lib64", "usr/lib"], ["bin", "usr/bin"]])
    );
    let dest = dir.path().join("tree");
    std::fs::create_dir(&dest).unwrap();
    let stats = rootfs_extract::extract_reader(
        compressed.as_slice(),
        &dest,
        None,
        &mut |_, _, _| {},
        &AtomicBool::new(false),
    )
    .unwrap();
    assert_eq!(stats.skipped_special, 1);
    assert_eq!((stats.entry_count, stats.wrote_bytes), (6, 5));
    assert_eq!(manifest["entryCount"], stats.entry_count);
    assert_eq!(manifest["totalBytes"], stats.wrote_bytes);
    assert_eq!(std::fs::read(dest.join("alias")).unwrap(), b"hello");
    #[cfg(unix)]
    assert!(stats.problems.is_empty(), "{:?}", stats.problems);
}

#[test]
fn xkb_output_contains_the_complete_last_file_and_trailer() {
    let dir = tempfile::tempdir().unwrap();
    for subdir in [
        "compat", "geometry", "keycodes", "rules", "symbols", "types",
    ] {
        std::fs::create_dir(dir.path().join(subdir)).unwrap();
    }
    let bytes = vec![0x5a; 65539];
    std::fs::write(dir.path().join("types/last"), &bytes).unwrap();
    let out = dir.path().join("xkb.tar.zst");
    let result = std::process::Command::new(env!("CARGO_BIN_EXE_rootfs-transcode"))
        .arg("--pack-xkb")
        .arg(dir.path())
        .arg(&out)
        .output()
        .unwrap();
    assert!(result.status.success(), "{:?}", result.stderr);
    let tar = zstd::stream::decode_all(std::fs::File::open(out).unwrap()).unwrap();
    assert!(tar.ends_with(&[0; 1024]));
    let mut archive = tar::Archive::new(tar.as_slice());
    let mut entry = archive.entries().unwrap().next().unwrap().unwrap();
    assert_eq!(entry.path().unwrap().as_ref(), Path::new("types/last"));
    let mut data = Vec::new();
    entry.read_to_end(&mut data).unwrap();
    assert_eq!(data, bytes);
}
