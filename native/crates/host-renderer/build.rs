fn main() {
    println!("cargo:rerun-if-changed=src/transfer.c");
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") {
        cc::Build::new()
            .file("src/transfer.c")
            .std("c11")
            .compile("spatial_transfer");
        for lib in ["vulkan", "android", "EGL", "GLESv3"] {
            println!("cargo:rustc-link-lib={lib}");
        }
    }
}
