//! Manual structure inspection for the packaged rootfs asset (ignored by
//! default; run on the build machine to debug entry types/modes):
//!   cargo test -p rootfs-extract --test inspect -- --ignored --nocapture

#[test]
#[ignore]
fn inspect_cadir_entries() {
    let zst_path = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../../SpatialStudio/app/rootfs-asset/rootfs/rootfs-20260815.tar.zst");
    if !zst_path.exists() {
        eprintln!("asset not found: {}", zst_path.display());
        return;
    }
    let f = std::fs::File::open(&zst_path).unwrap();
    let dec = zstd::stream::read::Decoder::new(f).unwrap();
    let mut ar = tar::Archive::new(dec);
    let interesting = [
        "./etc",
        "./etc/ca-certificates",
        "./etc/ca-certificates/extracted",
        "./etc/ca-certificates/extracted/cadir",
        "./etc/ca-certificates/extracted/cadir/",
        "./etc/ca-certificates/extracted/cadir/Amazon_Root_CA_3.pem",
    ];
    for e in ar.entries().unwrap() {
        let e = e.unwrap();
        let name = e.path().unwrap().to_string_lossy().into_owned();
        if interesting.contains(&name.as_str()) {
            println!(
                "ENTRY {:?} mode={:o} type={:?} link={:?}",
                name,
                e.header().mode().unwrap_or(0),
                e.header().entry_type(),
                e.link_name().ok().flatten(),
            );
        }
    }
    println!("scan done");
}
