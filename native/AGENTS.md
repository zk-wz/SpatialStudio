# Native Rust workspace

## Ownership and builds

- This workspace (`crates/*`) is the sole entry point for native Rust. Register each new crate and add it to workspace members. Commit `Cargo.lock`, never `target/`. Do not manually place `.so` files in the source tree.
- Do not hard-code Android or PICO dependencies in crates except at the `native-bridge` JNI boundary. JNI exports must match fully qualified Kotlin names exactly.
- `rust-toolchain.toml`: 1.100.1 with `aarch64-linux-android`, AArch64 GNU for dynamically linked Guest services and musl for static binaries. Release: `opt-level=3`, `lto=thin`, `codegen-units=1`, `panic=abort`, strip enabled.
- usvg uses a pinned archive and the shared CSS patch. Before standalone Cargo operations, run `bash scripts/prepare-usvg-linux.sh` to generate `upstream/build/usvg-0.51.0`. Gradle and full builds already depend on preparation. Never edit Cargo caches.
- Keep host tests portable. Isolate Unix-only imports and implementations with `cfg(unix)`.
- Default work covers static analysis, formatting checks, necessary compilation and packaging, and Debug installation only, without launching. Leave host unit tests and device tests to the user unless the current session explicitly authorizes agent testing. Module verification requirements define acceptance evidence, not permission to test. See [root testing and installation rules](../AGENTS.md#testing-and-installation).
- Check formatting separately with `cargo fmt --all -- --check`. Keep cargo-ndk 4.1.2. The opt-in Debug gate `scripts/build-linux.sh` runs tests, so it is not the default build entry point without test authorization. Its `cargo test --locked --workspace` excludes `wayland-core`, `host-renderer`, `native-bridge`, `guest-shm-client` and `guest-window-probe`.

## Protocol ownership

`runtime-ipc` owns session messages and `RUNTIME_IPC_VERSION=7`; `guest-init` owns transport and request dispatch. Keep Rust and Kotlin aligned with `protocol/golden/*.json` and the [error registry](../protocol/control-schema/v1.md). The [package protocol](../protocol/package-schema/v5.md) owns errors 7001-7009. Its version is independent of session IPC.

## Smithay vendoring

`upstream/smithay` is a Git submodule at tag `v0.7.0`, commit `96e0fa26`. `Cargo.toml` uses `[patch.crates-io]`. Keep patches in the submodule working tree; never commit them to the submodule.

- `upstream/patches/smithay/0001-egl-load-libegl-so-on-android.patch`: prefer `libEGL.so`.
- `upstream/patches/smithay/0002-text-input-editor-state.patch`: expose committed editor state for the compositor IME.
- `upstream/patches/smithay/0003-selection-source.patch`: expose `SelectionSource::send`.
- `upstream/patches/smithay/0004-gles-strided-memory-update.patch`: strided texture refresh with synchronization and format conversion preserved.
- `upstream/patches/smithay/0005-gles-strided-memory-import.patch`: handle padded rows on the initial upload.
- `upstream/patches/smithay/0006-gles-visible-rows.patch`: clamp filtered GLES reads above shared image tail padding, including custom texture shaders.
- `upstream/patches/smithay/0007-gles-shm-format-reuse.patch`: preserve shared-memory alpha across format changes and limit filtered reads to visible columns and rows.

## Crate invariants

- `rootfs-extract`: reject absolute paths and `..` in entries and hardlink targets. Never write through symlink ancestors. Treat symlink targets as data. Record benign hardlink copy fallback in `degraded_copies`.
- `guest-init`: only the parent writes protocol messages. After fork, children close the socket and report `execve` failures through a CLOEXEC pipe. Root defaults to `HOME=/root`, `USER=root`; the host supplies the actual account environment for ordinary processes. Resolve usernames by UID for supplementary groups.
- `execve` must receive the program name itself as `argv[0]`. A unit test covers this regression.
