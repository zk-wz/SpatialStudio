# 环境迁移（Ubuntu WSL / Codex）

> **给 Collaborator 的 Agent：第一次看到本文件时，必须先完整执行本迁移，再开始任何项目工作。迁移并验证通过后，删除本文件和根 [AGENTS.md](AGENTS.md) 中的引用，单独提交；这是本次合并的退出条件。** 无法完成时保留本文件，报告具体阻塞，不要删除或伪造通过。

## 1. 目标与边界

本仓库已经从项目级工具链切换为复用宿主全局工具链和全局用户缓存。迁移目标是让 Ubuntu WSL 上的 Codex 使用同一套构建入口和全局缓存，而不是复制原维护者的 Arch 路径、项目级 SDK 或项目内 skill。

- 目标开发机：WSL2 Ubuntu，项目从 WSL 文件系统内的仓库根目录操作。
- 目标构建：PICO Spatial SDK BOM `6.1.9`，Debug 主路径，arm64-v8a；Release 只在用户当轮明确要求时处理。
- 统一构建入口：`scripts/bootstrap-linux.sh` 和 `scripts/build-linux.sh`，Arch 与 Ubuntu 共用。
- 项目级缓存、下载、构建产物和本机配置不进入 Git；本机差异只写入被忽略的 `spatialstudio.local.toml` 和 `SpatialStudio/local.properties`。
- 不复制原维护者的 `/home/zkwz/...` 路径、WSL 发行版名称或 Windows 互通脚本。

## 2. 先清理旧的项目级缓存

先确认没有 Gradle、Cargo、pacman、PRoot 或 Arch 构建进程仍在运行，再删除可重建的旧缓存。不要删除 `upstream/`、源码、`versions/`、已提交的资产清单或全局缓存。

需要检查并清理的典型项目内内容：

- `SpatialStudio/.gradle/`、`SpatialStudio/**/build/`、`SpatialStudio/**/.cxx/`；
- `native/target/`；
- `tools/arch-host/`、`tools/host-proot/`；
- `downloads/` 中的大文件、旧 bootstrap 归档和目标包下载缓存；
- `SpatialStudio/app/*-asset/` 下由构建生成、可重新生成的资产；
- 旧的项目内 `.agents/` skill、旧 `SpatialStudio/local.properties` 和 `tmp/` 中的临时文件；
- 任何从原维护者机器复制来的项目级 SDK、NDK、Gradle 缓存或 Arch 构建域副本。

不要删除 `~/.gradle`、`~/.cargo`、`~/.rustup`、全局 Android SDK/NDK、`~/.pico` 或 PICO 全局插件缓存；这些是本仓库要复用的共享环境。

## 3. Ubuntu 宿主准备

按发行版安装基础工具，建议先检查已有版本，不要重复安装或覆盖用户已有工具。需要 `bash`、`git`、`curl`、`unzip`、`tar`、`zstd`、`gpg`、`gcc`/`g++`、`make`、`pkg-config`、`python3`、`python3-venv`、`bison`、`m4`、`autoconf`、`automake`、`libtool`、`flock`、`meson`、`ninja-build`。需要安装或升级系统包时先向用户说明并取得批准，不要自行使用 `sudo` 修改无关配置。

还需要用户级安装或已存在的 Node.js 20+、npm、Rustup、Cargo，以及 JDK 21。Android SDK 必须包含 Platform 36、可用 Build Tools 和 side-by-side NDK；NDK 通过 `ANDROID_NDK_HOME` 或本机配置选择，不固定某个旧版本号。

不要把 Windows SDK/NDK 用于 WSL 编译。Windows adb 只作为可选的 USB transport；本项目不要求 WSL/Windows 互通 skill，也不要把它复制进项目。

## 4. 全局工具链与版本

本仓库复用以下全局环境，迁移时使用自己的路径，不提交机器路径：

| 项 | 目标 |
|---|---|
| Java | JDK 21，`JAVA_HOME` 或 PATH 中的 `javac` |
| Android SDK | 全局 Platform 36、Build Tools 与 NDK；`ANDROID_HOME`/`ANDROID_SDK_ROOT` 或本机配置 |
| Gradle | 全局 `GRADLE_USER_HOME`，默认 `~/.gradle`；复用 Android/PICO Maven 缓存 |
| Rust | Rustup 1.88.0 toolchain；全局 `CARGO_HOME`/`RUSTUP_HOME` |
| Cargo 工具 | `cargo-ndk` 4.1.2、`cargo-zigbuild` 0.23.0 |
| Zig | 0.16.0；bootstrap 缺失时安装到用户数据目录并通过 `~/.local/bin` 共享 |
| 构建 | Meson、Ninja、autotools、Python `mako`/`yaml`/`packaging`；Ubuntu 的 Arch 目标包构建域由脚本管理 |
| PICO SDK | BOM 6.1.9；版本在 `SpatialStudio/gradle/libs.versions.toml` 和 `versions/manifest.json` |

首次进入项目时创建本机配置：

```bash
cp spatialstudio.local.example.toml spatialstudio.local.toml
```

按需在 `[toolchain]` 填写 `android_sdk`、`android_ndk`、`java_home`、`gradle_user_home`。不要把这些路径写进已提交文件；`SpatialStudio/local.properties` 由构建脚本生成，保持忽略。

## 5. 构建入口与 Arch/Ubuntu 差异

Arch 和 Ubuntu 统一使用：

```bash
./scripts/bootstrap-linux.sh
./scripts/build-linux.sh
```

工具已经准备好时可跳过 bootstrap：

```bash
./scripts/build-linux.sh --skip-bootstrap
```

不要恢复或调用旧的分发行版包装入口（例如 `bootstrap-arch-linux.sh`、`bootstrap-ubuntu-linux.sh`、`build-arch-linux.sh`、`build-ubuntu-linux.sh`）；当前分支已经删除它们，统一由 `scripts/bootstrap-linux.sh` 和 `scripts/build-linux.sh` 分发。

Ubuntu 上，目标包和交叉库在项目内固定的 Arch 构建域中构建，Android SDK/NDK 仍显式使用全局安装；Arch 上直接复用全局交叉编译器和 pacman。**不要为了 Ubuntu 迁移修改 `scripts/run-arch-linux.sh`、`scripts/lib/arch-build-common.sh`、Arch 构建域的固定版本或原维护者的 Arch 路径。** Ubuntu 只调整自己的宿主工具和本机配置。

单独运行 Gradle 前必须加载同一环境：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio assembleDebug testDebugUnitTest checkModuleBoundaries
```

## 6. PICO CLI、知识库、Graphify 与 Codex 插件

本项目已删除项目内 `.agents` skill，改用全局 PICO CLI、知识库和 Agent Host 插件。不要重新把 skill 复制进仓库。原维护者使用 OhMyPI；本迁移只要求 Codex 的 marketplace/plugin 安装，不要把 OhMyPI 的本地 skill 或插件缓存复制到项目。

### 6.1 安装 PICO CLI

需要 Node.js 20+：

```bash
node --version
npm install -g @picoxr/pico-cli
pico-cli --version
```

当前目标 CLI 为 0.6.x 或更新版本；实际以安装后的 `pico-cli --help` 为准。

### 6.2 拉取 6.1 知识库

```bash
pico-cli knowledge pull 6.1 --platform spatial
pico-cli knowledge list
```

知识库应包含 `6.1/agent-vault/spatial`，并带 `graphify-out/graph.json`。`PICO_HOME` 如未自动配置，将它指向自己的知识库父目录，不要复制 `/home/zkwz/pico/toolbox`。

### 6.3 安装 Graphify

Graphify 是知识图谱索引工具，依赖 Python/uv。先检查：

```bash
uv --version
```

没有 uv 时按官方方式做用户级安装，然后：

```bash
uv tool install --system-certs graphify-vault
graphify --version
```

验收标准是 `graphify` 在 PATH 中可执行，知识库工作区存在 `graphify-out/graph.json`；不需要运行 `pico-cli doctor`。

### 6.4 安装 Codex 插件

官方插件仓库有三个插件：`pico-general-agentic-tools`（通用）、`pico-spatial-agentic-tools`（空间/Spatial，本项目使用的 special 插件）、`pico-unity-agentic-tools`（Unity）。本项目只安装 **general + spatial**，不安装 unity。

不要走交互式 `pico-cli setup` 引导；直接注册官方 marketplace 并安装两个插件：

```bash
git clone https://github.com/Pico-Developer/PICO-Intelligent-Plugins.git ~/.local/share/PICO-Intelligent-Plugins
codex plugin marketplace add ~/.local/share/PICO-Intelligent-Plugins
codex plugin add pico-spatial-agentic-tools@pico-xr
codex plugin add pico-general-agentic-tools@pico-xr
codex plugin list
```

如果本机 Codex 的 marketplace 命令要求显式指定 marketplace 或路径，先执行 `codex plugin marketplace add --help` 和 `codex plugin add --help`，按实际帮助调整；不要猜测参数。

PICO Spatial 插件声明了知识库和 Editor MCP。若 `codex mcp list` 没有出现 `pico-dev-knowledge`，在 `$CODEX_HOME/config.toml`（默认 `~/.codex/config.toml`）增加等价配置，而不是复制 `.mcp.json` 包装：

```toml
[mcp_servers.pico-dev-knowledge]
command = "npx"
args = ["-y", "@picoxr/pico-cli", "knowledge:server"]
startup_timeout_sec = 60
```

Editor MCP 是可选的，只有实际使用 Spatial Editor 时才需要；不要因为它缺失阻塞构建。

### 6.5 不要以 doctor 作为迁移门槛

`pico-cli doctor` 会检查一些非本项目必需的环境（模拟器、Editor、Windows 互通等），不能因为它报告 warning/skip 就认定迁移失败。迁移验收使用：`pico-cli knowledge list`、`graphify --version`、`codex plugin list`、实际 Debug 构建。不要执行 doctor 的自动修复或自动安装第二份 SDK。

## 7. 迁移验证

从项目根目录执行：

```bash
./scripts/build-linux.sh --skip-bootstrap
```

至少确认 Debug assemble、JVM 测试、模块边界和后置 Gate 通过；首次完整构建缺少项目专用源码时按脚本提示补齐。不要因为构建未完成就删除迁移文档。

同时检查：

```bash
pico-cli knowledge list
graphify --version
codex plugin list
```

确认没有新增项目级 `.agents`、项目级 SDK/NDK 或重复 Gradle 缓存；`spatialstudio.local.toml` 和 `SpatialStudio/local.properties` 仍被 Git 忽略。

## 8. 迁移完成后的强制清理

迁移和验证通过后，必须删除本文档，并删除根 `AGENTS.md` 中指向本文的引用，单独提交这次删除。不要保留临时迁移说明、旧项目级缓存、复制的 skill 或本机路径。

如果迁移失败，保留本文并报告失败的命令、错误和已尝试的修复；不要把未验证环境标记为完成。
