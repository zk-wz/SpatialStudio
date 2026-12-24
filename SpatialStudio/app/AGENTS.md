# Application shell

`:app` is the Android composition root. It coordinates the main window's Compose pages, settings, initialization, store and session operations. See [Android module boundaries](../AGENTS.md). Business modules must not depend on `:app`.

- `SpatialApplication` creates `AppGraph`. Activities and receivers do not use static singletons. Run long-lived work spanning pages in `graph.appScope`. Keep file and network I/O off the main thread. Switch spaces and release SDK objects on Main.
- Operate product windows through [SpatialWindowHost](../spatial-window-host/AGENTS.md), not the container DSL. The [environment diagnostic source set](src/environmentDemo/AGENTS.md) is for standalone Debug only. The catalog parses `.desktop` files. Delegate package transactions and guest launches to their respective services. Never run shell commands in the UI.
- Follow the [artifact validation rules](../../docs/guides/ARTIFACT-VALIDATION.md). Do not sign or verify app distributions. After download or cache reuse and before extraction, compare complete app archives and parts against service-provided SHA-256 values, and patches against APK-pinned digests. Do not turn provenance records into digest requirements for the rootfs, fonts, scenes or built-in components. The [resource cache](src/main/java/com/zkwz/spatialstudio/resourcecache/AGENTS.md) writes only to private directories. Preserve existing environments, user data and preferences across reinstalls, cleanup and space changes.
- Keep probes in the debug source set only. Test descriptions specify evidence, not permission. Only run host or device tests when explicitly authorized in this session. Choose the smallest relevant check under the [device test and window budget](../../scripts/AGENTS.md#device-test-and-window-budget).

## Reading by task

| Task | Guide |
|---|---|
| AppGraph, Shared Space home, switching spaces, settings, input and fonts | [Application wiring and management UI](../../docs/engineering/app/SHELL.md) |
| App identity, icons, OTA, launch feedback, install, uninstall and recovery | [Catalog, launches and package transactions](../../docs/engineering/app/STORE.md) |
| Download queue, resource cache, window identity, graceful close, stop authorization and debug scope | [Initialization, windows and exit](../../docs/engineering/app/LIFECYCLE.md) |

[Engineering conventions](../../docs/engineering/README.md)
