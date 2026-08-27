//! Captures the rustc version at build time for the JNI version query, and
//! exposes the cross-compiled libxkbcommon (tools/xkbcommon-android) to the
//! linker for Android targets. The link directive itself comes from the
//! `xkbcommon` crate (smithay dependency); here we only add the search path.

fn main() {
    let rustc = std::process::Command::new("rustc")
        .arg("--version")
        .output()
        .map(|o| String::from_utf8_lossy(&o.stdout).trim().to_string())
        .unwrap_or_else(|_| "unknown".to_string());
    println!("cargo:rustc-env=RUSTC_VERSION={}", rustc);

    let target_os = std::env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();
    if target_os == "android" {
        // Repo-root-relative (native/crates/native-bridge -> ../../..).
        let lib_dir = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../../../tools/xkbcommon-android/lib");
        println!("cargo:rustc-link-search=native={}", lib_dir.display());

    }
}
