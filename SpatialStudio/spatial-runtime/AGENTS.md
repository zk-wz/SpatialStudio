# Spatial Runtime

Own ARM64 Linux loading, system call forwarding, identity, mounts, hard links, and session IPC. See the [runtime design](../../docs/design/platform/runtime/README.md) for semantics. The product and standalone Runtime Lab use the same `libspatial_runtime.so`. `runtime-supervisor` and `guest-init` manage session lifecycle. Keep test programs in `runtime-lab`. Respect Android kernel permissions and propagate actual failures. Do not dispatch by application name or change existing guest data contracts.
