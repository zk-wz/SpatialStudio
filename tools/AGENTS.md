# Local Linux toolchain

Keep project-specific Linux build dependencies and cross-compiled outputs here, including the ARM keyring, sysroot and target libraries. Use `scripts/run-arch-linux.sh` for supported host recipes. It uses the SpatialBuildKit worker or Docker, with an isolated `bwrap` option for selected WSL recipes without Docker. The host build environment is separate from Spatial Runtime (SRT), the sole on-device Linux runtime.

Use global installations for the Android SDK/NDK, Java, Gradle and PICO artifact caches, Rust/Cargo, Meson, Ninja and Zig. Do not duplicate Arch's host cross-compiler or pacman here.

- Do not commit toolchain contents. Both the root and local `.gitignore` exclude them, except for `AGENTS.md` and `.gitignore` itself.
- Download project dependencies into `downloads/`. Keep sources and outputs in their respective directories. The host environment manages global tools.
- Resolve tools through `scripts/lib/linux-common.sh`. Put local overrides only in the ignored `spatialstudio.local.toml`. Never commit machine-specific paths.
- When changing pinned tools or an isolated build environment, update versions, hashes and bootstrap logic, then run `scripts/bootstrap-linux.sh` and the affected builds.
- Never store credentials, private keys, signing material or source trees here. Use submodules for Git upstreams and `downloads/` or `upstream/` for tarball sources.
