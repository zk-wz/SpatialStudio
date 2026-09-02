# SpatialStudio Android 工程模块约定

## 定位

本目录是 SpatialDesktop 唯一的 Android/PICO Gradle 根工程。默认从仓库根目录的
WSL/Linux Bash 管线构建；Android Studio 2025.1.x 仅作可选 IDE/PICO 插件宿主。

## 模块清单与依赖方向（编译期强制，`checkModuleBoundaries` 任务把关）

```
:app → :spatial-window-host, :diagnostics, :runtime-supervisor-api, :rootfs-manager, :runtime-supervisor, :compositor-host, :app-catalog, :package-manager
:spatial-window-host → :diagnostics, :runtime-supervisor-api, PICO core/platform/ui.foundation
:compositor-host → :spatial-window-host, :diagnostics, :runtime-supervisor-api
:app-catalog → :runtime-supervisor-api
:package-manager → :runtime-supervisor-api, :diagnostics
:diagnostics → :runtime-supervisor-api
:runtime-supervisor-api → （无依赖，纯 Kotlin JVM）
（`:editor-asset` 模板模块已于 Phase 1 移除：planar 应用不需要 3D 预览资产，且移除了构建对 spatial.tools.dir 的依赖）
```

## 铁律

- 只有 `:app` 与 `:spatial-window-host` 允许依赖 `com.pico.spatial.*`；`:diagnostics` 与 `:runtime-supervisor-api` 禁止任何 PICO/Android 依赖（后者连 android.* 都禁止）。
- 禁止任何模块反向依赖 `:app`（`gradlew checkModuleBoundaries` 强制）。
- 新增依赖必须经 `gradle/libs.versions.toml`；版本冻结指针 = repo 根 `versions/manifest.json`。
- `keystore/`、`keystore.properties`、`local.properties` 是本机 gitignored 资产，不得提交、不得写死路径。
- 完整 Debug Gate：`./scripts/build-linux.sh`；工具已就绪时可传
  `--skip-bootstrap`。Arch WSL 用 `./scripts/build-arch-linux.sh`，不要无参数跑
  `build-linux.sh`（会进 Ubuntu bootstrap）。单独运行 Gradle 时使用
  `cd SpatialStudio && ./gradlew <task>`；常用任务为
  `assembleDebug test testDebugUnitTest checkModuleBoundaries`。

## 模块级文档

每个子模块目录必须有自己的 `AGENTS.md`（责任/不得承担/依赖/约定），与本文件不冲突。
