# Runtime supervisor

`:runtime-supervisor` owns the single SRT session, control socket, guest registry, provisioning, and launcher. Depend on the runtime interfaces in [Android module boundaries](../AGENTS.md). `:rootfs-manager` owns rootfs installation and validation. The composition layer injects window permits. Do not handle rendering, windows, or Wayland here. Never parse stdout as a protocol.

- Serialize session mutations with a single actor and `Mutex`. Complete the control protocol v7 hello within 5 seconds of connecting. Update the protocol documentation, API, `runtime-ipc`, `guest-init`, and version together.
- Launch with structured argv, never `sh -c`. Ordinary apps and terminals run as guest UID 1000. Separate managed root commands from diagnostic entry points. Guest identity is not an Android security boundary.
- A timeout neither kills a process nor clears pending state, and it does not prove startup. Only actual exit releases the corresponding protection. Retain leases for unknown writers, old processes, and sessions. Terminal L0 does not depend on GPU provisioning. Never silently bypass GUI dependencies.
- Follow the [artifact validation rules](../../docs/guides/ARTIFACT-VALIDATION.md). Do not sign applications or verify their signatures. After download or cache reuse and before extraction, compare full archives and their volumes against service-provided SHA-256 values. Check patches against APK-pinned digests. Do not turn provenance records into digest gates for rootfs, fonts, scenes, or built-in components. Keep a single guest installation writer. Do not fetch missing packages online or upgrade the system.

Test entries define required evidence only. Run host or device tests only with explicit authorization in the current session. Select the smallest targeted check under the [device test and window budget](../../scripts/AGENTS.md#device-test-and-window-budget).

## References by task

| Task | Guide |
|---|---|
| SRT startup and shutdown, identity, IPC, command registration, leases, and disconnect protection | [Session, process, and maintenance exclusion](../../docs/engineering/runtime/SESSION.md) |
| Launcher, D-Bus, PipeWire, credentials, input methods, and file associations | [Application launch and shared services](../../docs/engineering/runtime/LAUNCH.md) |
| PackageService, guest files, GPU markers, initialization, and independent version chains | [Offline provisioning and patch execution](../../docs/engineering/runtime/PROVISION.md) |

[Engineering conventions](../../docs/engineering/README.md)
