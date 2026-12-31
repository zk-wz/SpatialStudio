# SpatialStudio

**English** · [简体中文](README.zh-CN.md)

**Run Linux desktop apps directly on a PICO headset.** Put an editor in front of you, a browser to your left, and a terminal within reach. The apps run on the headset, next to your files. There’s no PC streaming a desktop to you.

[Website](https://spatialstudio.v50to.cc) · [Video tour](https://www.bilibili.com/video/BV1g2UfzdEeZ) · [Architecture](#architecture) · [Getting started](#getting-started) · [Design philosophy](PHILOSOPHY.md)

![A SpatialStudio workspace with Linux applications running side by side on PICO](docs/images/studio.jpg)

## Take your work with you

On first launch, create a Linux account while SpatialStudio downloads the environment. Once setup finishes, open the file manager and a terminal from Home. You can start browsing with Firefox, edit a file in Mousepad, or install more software from App Center. The initial download needs a network connection. Your home directory stays on the headset.

In **Spatial Window**, each Linux window sits alongside other PICO apps. Select the illustration on the right of Home to enter **Spatial Shell** with your open windows. When you leave, choose which ones to bring back. You don’t have to reopen the project or find your place in the file.

![An editor, a terminal, files, and a browser arranged across a curved workspace](docs/images/canopy.jpg)

### Arrange windows around the task

Open **Space Management** on the navigation orb to switch layouts while your applications keep running.

- **Freeform** — grab a title bar to move a window, or drag an edge or corner to resize it. Bring a reference image closer without moving the editor.
- **Curved Canopy** — spread windows along an arc. Keep code on one desk and reference material on another. Switch desks with `Ctrl + Alt + ← / →`.
- **Infinite Multi-track** — organize windows in three horizontal tracks. With the same modifiers, use left and right to move along a track and up and down to change tracks.

On a Mac keyboard, use `Control + Option` instead of `Ctrl + Alt`. If an app minimizes to the system tray, find it under **Windows → Background apps**.

### Keep your keyboard in sight

| Set up a room | See the desk you’re using |
| --- | --- |
| ![Application windows and a desk in a virtual room](docs/images/environment.jpg) | ![A passthrough opening revealing a physical keyboard below virtual windows](docs/images/passthrough.jpg) |
| Choose a scene in **Environment**. Place a desk, add a clock, or leave a note beside your work. | Draw a **Passthrough window** around your keyboard or desk. See just that part of the room without leaving the scene. |

More in the [user guide](docs/guides/desktop/README.md) (Chinese): [keyboard input](docs/guides/desktop/SHARED-SPACE-KEYBOARD.md), [pinning screenshots](docs/guides/desktop/DEVICE-APPS.md#截图编辑与空间贴图), [translation](docs/guides/desktop/SPATIAL-SHELL.md#翻译工具), and [saving environments](docs/guides/desktop/SPATIAL-ENVIRONMENTS.md).

## Version and compatibility

This source tree targets **PICO Space Pro** running **PICO OS 6.3 or later** (Android 16, ARM64). The [source version](versions/manifest.json) is **2.0.0**. The Spatial SDK version is a build dependency, not the headset firmware version. See the [changelog](docs/guides/CHANGELOG.md).

- In App Center, select **+** next to Refresh to import a trusted **ARM64 Type 2 AppImage** from Android storage or your Linux home directory. It must contain a usable desktop entry.
- Some Windows software can run through the optional Wine extension. Architecture, permissions, graphics, and input support vary. Check the [per-app notes](docs/work/apps/README.md) for tested versions and limitations.
- The APK, app catalog, and Linux environment update independently. If you defer an environment update, resume it from **Settings → About**. An upgrade should not require deleting your home directory or reinstalling Linux.

## Architecture

What keeps the editor alive when you switch spaces? SpatialStudio runs **one Linux session and one Smithay Wayland compositor**. A window can change where it appears and how it receives input without changing the process that owns the document.

![Four layers of SpatialStudio: applications, two ways to present windows, shared systems, and two foundations](docs/images/architecture.svg)

1. **Application Ecosystem (应用生态)** — office tools, browsers, development tools, graphics applications, and games. Native Linux packages, AppImages, and Wine applications take different routes to launch.
2. **Spatial Window (共享空间)** gives each top-level window a place in the shared system space. **Spatial Shell (沉浸空间)** arranges those same windows into a desktop with 3D scenes and widgets.
3. **Spatial Graphics (空间图形系统)** takes a frame from the Wayland client to a display surface. **Spatial Interaction (空间交互系统)** routes rays, gestures, keyboard, mouse, and input method events back to the right target. **Spatial Services (基础服务)** manages applications, files, audio, and environments.
4. **Spatial Runtime (Linux 运行底座)** loads and runs ARM64 Linux programs within Android app permissions. **PICO Spatial SDK (空间能力底座)** supplies spatial windows, 3D rendering, and spatial input.

[Follow an editor through the stack](docs/design/ARCHITECTURE.md#跟一次编辑器会话读源码) · [Desktop design](docs/design/desktop/README.md) · [How the runtime works](docs/design/platform/runtime/README.md)

## Getting started

You can build a Debug APK without a headset. For a first contribution, pick a visible behavior and follow it from the design to the code. Most detailed guides and research notes are in Simplified Chinese.

| If you want to… | Start with | Source |
| --- | --- | --- |
| Change window layout, hit testing, or resizing | [A window handoff](docs/design/ARCHITECTURE.md) | [Window host](SpatialStudio/spatial-window-host) |
| Bring a Linux app to App Center | [App attributes](AppCenterServer/apps/APP-ATTRIBUTES.md) | [Existing recipes](AppCenterServer/apps) |
| Trace a frame or an input event | [Cross-module contracts](docs/engineering/README.md) | [Compositor and renderer](native/crates) |
| Work on Linux execution or session lifetime | [Runtime design](docs/design/platform/runtime/README.md) | [Rust runtime](native/crates/spatial-runtime) · [Supervisor](SpatialStudio/runtime-supervisor) |

## First-time setup

Use Windows or x86-64 Linux with Git, Python 3.11.4 or later, and the [GitHub CLI](https://cli.github.com/). Sign in with `gh auth login` if needed. The first build downloads pinned ARM inputs from this repository’s GitHub Releases. Access to the source alone may not grant access to those assets.

```bash
git clone --recurse-submodules https://github.com/zk-wz/SpatialStudio.git
cd SpatialStudio
gh auth status
```

Stay at the repository root, **not** in the nested `SpatialStudio/` Android project. The included `sbk` launcher fetches the pinned [SpatialBuildKit](https://github.com/zk-wz/SpatialBuildKit) for you.

<a name="构建与验证"></a>

## Building and verifying

Choose one row. **For an existing setup, run the build command directly.** Docker is recommended: start an engine with `linux/amd64` containers and `volume-subpath` support. No host JDK, Android SDK or NDK is required with Docker.

| Environment | Build and check module boundaries | First-time setup only |
| --- | --- | --- |
| Windows + Docker (PowerShell) | `python sbk debug checkModuleBoundaries` | `python sbk init` |
| Linux + Docker (Bash) | `./sbk debug checkModuleBoundaries` | `./sbk init` |
| Native Linux (x86-64 Bash) | `./sbk --local debug checkModuleBoundaries` | Install the [host prerequisites](docs/guides/CONFIGURATION.md#全局编译工具链), then run `./sbk --local init` |

On Windows, use PowerShell directly, without entering WSL. With a uv-managed Python 3.12, use `& (uv python find 3.12) sbk debug checkModuleBoundaries`. Use the same prefix for other commands. `--local` is Linux-only.

Docker builds share `sbk-builder` and its caches. `debug` restarts a stopped builder. Run `init` only if the engine has no builder. On a version mismatch, compare `sbk status` with the [project pin](spatial-build.toml) before [switching versions](docs/guides/CONFIGURATION.md#docker-构建).

All three paths save the standard Debug APK as **`dist/apk/debug/SpatialStudio-debug-<versionName>.apk`**. The installer uses the same build at `tmp/sbk/app-debug.apk`. The version number appears only in the filename. These commands do not run unit tests or embed a Linux root filesystem in the APK. For custom paths and download issues see [configuration](docs/guides/CONFIGURATION.md) and [ARM build inputs](docs/guides/PATCH-AND-APK-BUILD.md#arm-编译输入).

### Installing on a headset

Install ADB on the host and connect a headset with developer debugging enabled. Check the target and install only after this build succeeds. Replace `SERIAL` with its device serial. See [ADB setup](docs/guides/CONFIGURATION.md#adb-连接) for WSL with Windows USB.

| Host | List devices | Install without launching |
| --- | --- | --- |
| Windows | `python sbk adb devices -l` | `python sbk adb -s SERIAL install -r tmp/sbk/app-debug.apk` |
| Linux | `./scripts/adb-linux.sh devices -l` | `./scripts/install-linux.sh --configuration Debug --no-launch` |

On the headset, open **空间工作台调试版** (`com.zkwz.spatialstudio.debug`). After setup, type in a terminal and switch spaces with it open. Debug and release builds have separate app data and Linux home directories. If Android reports a signing conflict, **do not uninstall** the app, as that would delete its data.

[Choosing checks](docs/guides/DEVELOPMENT.md) · [Current work](docs/progress/progress.md) · [Known issues](docs/work/README.md) · [Third-party materials and distribution](docs/guides/SOURCE-DISTRIBUTION.md) · [Documentation map](docs/README.md)
