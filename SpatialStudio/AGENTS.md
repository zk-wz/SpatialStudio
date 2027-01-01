# SpatialStudio Android project

This is SpatialStudio's only Android/PICO Gradle root. Use the [repository root build commands](../AGENTS.md#build-and-delivery) for the current host. Android Studio 2025.1.x is optional as an IDE and PICO plugin host.

## Module dependencies

Gradle enforces dependency direction at compile time through `checkModuleBoundaries`.

```text
:app -> :spatial-window-host, :diagnostics, :runtime-supervisor-api, :artifact-download, :rootfs-manager, :runtime-supervisor, :compositor-host, :app-catalog, :package-manager, :benchmark-kit, :media-bridge, :image-decoder, :codec-bridge
:spatial-window-host -> :file-manager, :media-bridge, :translation, :diagnostics, :runtime-supervisor-api, PICO core/platform/ui.foundation
:media-bridge -> :file-manager
:file-manager -> no project dependencies (shared file logic)
:translation -> no project dependencies (translation services, local OCR, encrypted credentials)
:compositor-host -> :spatial-window-host, :diagnostics, :runtime-supervisor-api
:app-catalog -> :runtime-supervisor-api
:package-manager -> :runtime-supervisor-api, :diagnostics, :artifact-download
:rootfs-manager -> :runtime-supervisor-api, :diagnostics, :artifact-download
:runtime-supervisor -> :runtime-supervisor-api, :diagnostics, :rootfs-manager
:artifact-download -> no project dependencies (pure Kotlin/JVM)
:debug-artifact-cache -> no project dependencies (optional read-only Debug preload APK; not required for normal installs or included in product Release)
spatial-runtime -> standalone native ARM64 runtime built by :app; :runtime-lab reuses the same binary
:runtime-lab -> :image-decoder, :compositor-host (Debug JNI only, no transitive window module permissions)
:diagnostics -> :runtime-supervisor-api
:runtime-supervisor-api -> no dependencies (pure Kotlin/JVM)
:image-decoder -> Android framework only, no project dependencies
:codec-bridge -> no project dependencies
:benchmark-kit -> no project dependencies
```

## Rules

- Only `:app` and `:spatial-window-host` may depend on `com.pico.spatial.*`. Keep PICO out of `:diagnostics` and `:runtime-supervisor-api`. Keep diagnostics logic platform-independent apart from its Android integration; `:runtime-supervisor-api` must not reference even `android.*`.
- No module may depend on `:app`. `gradlew checkModuleBoundaries` enforces this.
- Add dependencies through `gradle/libs.versions.toml`. `versions/manifest.json` points to the frozen versions. The base rootfs is permanently pinned. For the rootfs and selected final patches, package only download manifests with domestic mirrors in APK assets, never runtime payloads. Existing finished manifests do not trigger production or downloads. See [Patch production and APK builds](../docs/guides/PATCH-AND-APK-BUILD.md).
- `keystore/`, `keystore.properties` and `local.properties` are local, gitignored assets. Never commit them or hard-code their paths.
- Follow the [root testing and installation policy](../AGENTS.md#testing-and-installation). Use SBK with `checkModuleBoundaries` for [standard Debug builds](../README.md#building-and-verifying). Confirm SBK exported this build to `tmp/sbk/app-debug.apk` before installing without launch. For [direct native builds](../docs/guides/CONFIGURATION.md#原生脚本构建), pass this build's Gradle APK to the installer with `--apk`. The user tests manually. Module requirements for hardware and runtime evidence do not authorize agent testing.
- The full Debug gate, `./scripts/build-linux.sh`, includes host tests. Run it only with explicit authorization for agent testing in this session. Arch and Ubuntu share the bootstrap; pass `--skip-bootstrap` if tools are ready. Before invoking Gradle directly, source `scripts/lib/linux-common.sh` from the repository root to use the global SDK/NDK, Java and Gradle/PICO caches. Test tasks such as `test` and `testDebugUnitTest` also require authorization in this session.

## Module documentation

Each submodule must have an `AGENTS.md` covering responsibilities, exclusions, dependencies and conventions consistent with this file.
