# SpatialStudio Android 工程模块约定

## 定位

本目录是 SpatialDesktop 唯一的 Android/PICO Gradle 根工程。默认从仓库根目录的
WSL/Linux Bash 管线构建；Android Studio 2025.1.x 仅作可选 IDE/PICO 插件宿主。

## 模块清单与依赖方向（编译期强制，`checkModuleBoundaries` 任务把关）

```
:app → :spatial-window-host, :diagnostics, :runtime-supervisor-api, :rootfs-manager, :runtime-supervisor, :compositor-host, :app-catalog, :package-manager
:spatial-window-host → :file-manager, :media-bridge, :diagnostics, :runtime-supervisor-api, PICO core/platform/ui.foundation
:media-bridge → :file-manager
:file-manager → （无项目依赖，共用文件逻辑）
:spatial-window-host → :translation
:translation → （无项目依赖，翻译服务、本地OCR和加密凭据）
:compositor-host → :spatial-window-host, :diagnostics, :runtime-supervisor-api
:app-catalog → :runtime-supervisor-api
:package-manager → :runtime-supervisor-api, :diagnostics, :artifact-download
:rootfs-manager → :runtime-supervisor-api, :diagnostics, :artifact-download
:artifact-download → （纯Kotlin/JVM，无项目依赖）
:debug-artifact-cache → （可选Debug只读预置APK，无项目依赖；普通安装不依赖，不进入产品Release）
spatial-runtime → 独立 ARM64 原生运行时，由 :app 构建，:runtime-lab 复用同一二进制
:runtime-lab → :image-decoder、:compositor-host（仅 Debug JNI 接口，不传递窗口模块权限）
:diagnostics → :runtime-supervisor-api
:runtime-supervisor-api → （无依赖，纯 Kotlin JVM）
:app → :image-decoder
:image-decoder → （Android框架，无项目依赖）
```

## 铁律

- 只有 `:app` 与 `:spatial-window-host` 允许依赖 `com.pico.spatial.*`；`:diagnostics` 与 `:runtime-supervisor-api` 禁止任何 PICO/Android 依赖（后者连 android.* 都禁止）。
- 禁止任何模块反向依赖 `:app`（`gradlew checkModuleBoundaries` 强制）。
- 新增依赖必须经gradle/libs.versions.toml；版本冻结指针为versions/manifest.json。基础rootfs永久固定，APK资产仅包含国内镜像及所选最终补丁的下载清单，不包含rootfs或补丁运行负载；已有成品清单不触发制作和下载，具体契约见[补丁制作与APK构建](../docs/guides/PATCH-AND-APK-BUILD.md)。
- `keystore/`、`keystore.properties`、`local.properties` 是本机 gitignored 资产，不得提交、不得写死路径。
- 默认遵循[根目录第 4 节](../AGENTS.md#4-修改安装与测试分工)：加载 `scripts/lib/linux-common.sh` 并配置 Java 代理后，运行 `bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries --console=plain`，再用 `./scripts/install-linux.sh --configuration Debug --no-launch` 仅安装，测试由用户手动进行；模块内真机或运行验证要求只定义证据标准，不构成 Agent 测试授权。
- 完整 Debug Gate：`./scripts/build-linux.sh`，包含主机测试，只有当前会话明确授权 Agent 测试时才执行；Arch 与 Ubuntu 共用同一 bootstrap，工具已就绪时可传 `--skip-bootstrap`。单独运行 Gradle 前从仓库根加载 `scripts/lib/linux-common.sh`，使用全局 SDK/NDK、Java 与 Gradle/PICO 缓存；`test`、`testDebugUnitTest` 等测试任务同样须有当前会话授权。

## 模块级文档

每个子模块目录必须有自己的 `AGENTS.md`（责任/不得承担/依赖/约定），与本文件不冲突。
