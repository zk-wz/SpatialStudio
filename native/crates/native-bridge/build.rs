//! Captures the rustc version at build time for the JNI version query, and
//! exposes the cross-compiled libxkbcommon (tools/xkbcommon-android) to the
//! linker for Android targets. The link directive itself comes from the
//! `xkbcommon` crate (smithay dependency); here we only add the search path.
//!
//! Android targets also compile the host Vulkan import probe
//! (src/vk_host_probe.c) via the `cc` crate; the NDK sysroot include dir is
//! derived from the cargo-ndk linker env var (fallback: ANDROID_NDK_HOME).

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

        let ndk_include = ndk_sysroot_include();
        cc::Build::new()
            .file("src/vk_host_probe.c")
            .flag_if_supported("-std=c11")
            .include(ndk_include)
            .warnings(false)
            .compile("vk_host_probe");
    }
}

/// Returns the NDK sysroot `usr/include` directory (which contains the
/// `vulkan/` headers). Sources tried in order:
/// 1. `CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER` (cargo-ndk sets the clang
///    path; sysroot is next to its bin dir).
/// 2. `ANDROID_NDK_HOME` / `ANDROID_NDK_ROOT` (conventional env vars).
/// 3. `SpatialStudio/local.properties` `sdk.dir` + `ndk/<version>` scan.
fn ndk_sysroot_include() -> std::path::PathBuf {
    let candidates: Vec<std::path::PathBuf> = {
        let mut v = Vec::new();
        if let Ok(linker) = std::env::var("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER") {
            if let Some(bin) = std::path::Path::new(&linker).parent() {
                v.push(bin.join("../sysroot/usr/include"));
            }
        }
        for key in ["ANDROID_NDK_HOME", "ANDROID_NDK_ROOT"] {
            if let Ok(root) = std::env::var(key) {
                push_ndk_prebuilt_includes(std::path::Path::new(&root), &mut v);
            }
        }
        // local.properties scan (repo root = ../../../.. from native-bridge)
        let local_props = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../../../../SpatialStudio/local.properties");
        if let Ok(text) = std::fs::read_to_string(&local_props) {
            for line in text.lines() {
                if let Some(dir) = line.strip_prefix("sdk.dir=") {
                    let dir = dir.replace('\\', "/");
                    let ndk_root = std::path::Path::new(&dir).join("ndk");
                    if let Ok(entries) = std::fs::read_dir(&ndk_root) {
                        for entry in entries.flatten() {
                            push_ndk_prebuilt_includes(&entry.path(), &mut v);
                        }
                    }
                }
            }
        }
        v
    };

    for c in candidates {
        if c.join("vulkan/vulkan.h").is_file() {
            return c;
        }
    }
    panic!(
        "NDK sysroot include dir with vulkan/vulkan.h not found; \
         run scripts/build-linux.sh or set ANDROID_NDK_HOME"
    );
}

fn push_ndk_prebuilt_includes(root: &std::path::Path, out: &mut Vec<std::path::PathBuf>) {
    let prebuilts = root.join("toolchains/llvm/prebuilt");
    if let Ok(entries) = std::fs::read_dir(prebuilts) {
        for entry in entries.flatten() {
            out.push(entry.path().join("sysroot/usr/include"));
        }
    }
}
