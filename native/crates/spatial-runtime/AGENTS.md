# Spatial Runtime

Own ARM64 Linux loading, system call forwarding, identity, mounts, hard links, and session IPC. See the [runtime design](../../../docs/design/platform/runtime/README.md) for semantics. The product and standalone Runtime Lab use the same `libspatial_runtime.so`. `runtime-supervisor` and `guest-init` manage session lifecycle. Keep guest test programs in `SpatialStudio/runtime-lab`. Respect Android kernel permissions and propagate actual failures. Do not dispatch by application name or change existing guest data contracts.

Build the fixed-address static musl loader through `scripts/build-guest-rust.sh spatial-runtime`. After handoff the guest owns TLS: use raw kernel operations, not libc, heap allocation, unwinding or thread-local state. Keep signal contexts, executable addresses and per-task snapshots compatible across clone and exec.
