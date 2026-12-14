//! Round-trip test: tar.gz -> zst (+manifest) -> decode -> same entries.
//! The fixture includes an all-zero payload file (must not be mistaken for
//! the end-of-archive marker) and a "./"-prefixed symlink (GNU tar style).

use std::io::Read;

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

#[test]
fn transcode_roundtrip() {
    let dir = tempfile::tempdir().unwrap();
    let gz = build_tar_gz();
    let gz_path = dir.path().join("in.tar.gz");
    std::fs::write(&gz_path, &gz).unwrap();

    let out = std::process::Command::new(env!("CARGO_BIN_EXE_rootfs-transcode"))
        .arg(&gz_path)
        .arg(dir.path().join("out.tar.zst"))
        .arg(dir.path().join("manifest.json"))
        .output()
        .unwrap();
    assert!(
        out.status.success(),
        "transcode failed: {}",
        String::from_utf8_lossy(&out.stderr)
    );

    let got = entry_set(&dir.path().join("out.tar.zst"));
    let mut want = vec![
        ("a.txt".to_string(), false, "4 bytes".to_string()),
        ("bin".to_string(), true, "usr/bin".to_string()),
        ("lib".to_string(), true, "usr/lib".to_string()),
        ("zeros.bin".to_string(), false, "2048 bytes".to_string()),
    ];
    want.sort();
    assert_eq!(got, want);

    let manifest: serde_json::Value =
        serde_json::from_str(&std::fs::read_to_string(dir.path().join("manifest.json")).unwrap())
            .unwrap();
    assert_eq!(manifest["entryCount"], 4);
    assert_eq!(manifest["totalBytes"], 4 + 2048);
    // both "bin" and the "./"-prefixed "./lib" normalize to top-level symlinks
    let links: Vec<Vec<String>> =
        serde_json::from_value(manifest["topLevelSymlinks"].clone()).unwrap();
    assert_eq!(links.len(), 2);
    assert!(links.contains(&vec!["bin".to_string(), "usr/bin".to_string()]));
    assert!(links.contains(&vec!["lib".to_string(), "usr/lib".to_string()]));
}
