#[cfg(feature = "service")]
use std::{env, path::PathBuf};

#[cfg(not(feature = "service"))]
fn main() {}

#[cfg(feature = "service")]
fn main() {
    if env::var("CARGO_CFG_TARGET_OS").as_deref() != Ok("linux") {
        return;
    }
    println!("cargo:rerun-if-env-changed=ARCH_ARM_SYSROOT");
    let mut builder = bindgen::Builder::default();
    let include = if env::var("TARGET") != env::var("HOST") {
        let root = PathBuf::from(env::var_os("ARCH_ARM_SYSROOT").expect("Guest sysroot"));
        builder = builder.clang_arg("-isystem/usr/aarch64-linux-gnu/include");
        root.join("usr/include")
    } else {
        PathBuf::from("/usr/include")
    };
    for header in ["alpm.h", "alpm_list.h", "archive.h", "archive_entry.h"] {
        println!("cargo:rerun-if-changed={}", include.join(header).display());
    }
    builder
        .header_contents("guest.h", "#include <alpm.h>\n#include <archive_entry.h>")
        .clang_arg(format!("-I{}", include.display()))
        .allowlist_function("alpm_(initialize|release|errno|strerror|get_.*dbs?|register_syncdb|db_.*|option_.*|trans_.*|pkg_.*|sync_sysupgrade|add_pkg|remove_pkg|list_.*|.*_free)")
        .allowlist_function("archive_(read_.*|write_.*|entry_(pathname|hardlink|symlink|filetype|size|set_size))")
        .allowlist_type("alpm_(download_event_.*|siglevel_t|db_usage_t)")
        .allowlist_var("ALPM_.*|ARCHIVE_(OK|EOF)|AE_IF(REG|LNK)")
        .prepend_enum_name(false)
        .layout_tests(false)
        .generate_comments(false)
        .generate().expect("generate Guest ABI from public headers")
        .write_to_file(PathBuf::from(env::var_os("OUT_DIR").unwrap()).join("ffi.rs")).unwrap();
    println!("cargo:rustc-link-lib=alpm");
    println!("cargo:rustc-link-lib=archive");
}
