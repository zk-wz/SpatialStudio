# guest-shm-client

- Device verification client for Wayland rendering. Build statically against musl with cargo-zigbuild. Depend only on wayland-client (dlopen) and wayland-protocols (inline macro-generated bindings, no build.rs).
- Seven modes: checker/solid/damage/anim/stride/multibuf/resize. Use deterministic pixel patterns and fixed colors (checker A/B, solid RGB) so the host can precompute and compare readback hashes.
- No desktop dependencies: no dynamic linkage to libwayland, EGL or fonts. This is not a product component. Only `scripts/build-guest-rust.sh guest-clients` builds it into guest-bin assets.
- On xdg Close, set `running=false`, print `clean exit` and exit 0. Exit 1 for connection errors and 2 for protocol errors.
- Use little-endian ARGB8888 (B,G,R,A byte order). Allocate pools with memfd_create and fall back to shm_open for SRT compatibility.
- When changing patterns, update smoke hashes, probe assertions and benchmark baseline records together.
