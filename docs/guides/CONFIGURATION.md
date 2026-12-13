# SpatialStudio 本机配置

所有命令从项目根目录的 WSL2/Linux Bash 执行，相对路径以项目根目录为基准。应用中心的地址、端口和证书配置见 [APP-CENTER.md](APP-CENTER.md)。

## 首次配置

首次使用时复制参考配置；已有 `spatialstudio.local.toml` 时直接编辑，避免覆盖本机设置。

```bash
cp spatialstudio.local.example.toml spatialstudio.local.toml
```

按下方场景修改后校验：

```bash
./scripts/config-linux.sh validate
```

脚本读取不提交的 `spatialstudio.local.toml`。设备操作统一通过 `scripts/adb-linux.sh`，本机差异不要写进公共脚本。

## 配置项

完整字段与默认值见[参考配置](../../spatialstudio.local.example.toml)，常用选项如下。

| 配置项 | 如何选择 |
|---|---|
| `device.serial` | 默认设备序列号；使用真机指南中的显式 `-s` 命令时必须填写 |
| `adb.mode` | USB 由 Windows 持有时用 `windows`，已附加到 WSL/Linux 时用 `local` |
| `adb.linux_executable` / `adb.windows_executable` | 对应平台的 adb 路径，示例路径按本机修改 |
| `adb.server_host` / `adb.server_port` | Windows 模式通常用 `auto` 取得 WSL 默认网关，端口通常为 `5037` |
| `windows.xserver.display` | `inherit` 优先用宿主 Wayland，否则复用 `DISPLAY`；`auto` 或固定地址选择 X11 |
| `windows.xserver.auto_start` | 是否自动启动配置的 X Server；默认 `false` |
| `timeouts.*` | 设备连接、应用开窗和媒体播放的等待时间，通常保留默认值 |
| `gitcode.owner` / `gitcode.repo` / `gitcode.token_file` | GitCode 目标仓库与项目内令牌文件路径；凭据、发布及清理统一见[GitCode 制品管理](GITCODE.md) |

## 全局编译工具链

Arch 与 Ubuntu 统一执行 `./scripts/bootstrap-linux.sh`。Android SDK 按可选 `toolchain.android_sdk`、`ANDROID_HOME`、`ANDROID_SDK_ROOT`、`android info sdk` 的顺序解析；没有 Android CLI 时尝试 `~/Android/Sdk`。NDK 优先使用可选 `toolchain.android_ndk` 或标准 NDK 环境变量，否则选 SDK 内最高数字版本的完整安装。JDK 使用可选 `toolchain.java_home`、`JAVA_HOME` 或 PATH 中 `javac` 所属安装。

默认复用 `~/.gradle` 中的 Wrapper、Android/PICO Maven 制品，以及全局 Rust/Cargo、Meson/Ninja 和 Zig；已有 `GRADLE_USER_HOME`、`CARGO_HOME`、`RUSTUP_HOME` 保持有效。项目 bootstrap 不安装 Android/PICO CLI 或局部 skill，不改全局 skill 配置；PICO CLI 及插件按下节单独准备。缺失 Zig 时将锁定版本安装到用户数据目录，并通过 `~/.local/bin/zig` 共享。Arch 复用全局交叉编译器和 pacman；Ubuntu 使用项目内固定 Arch 构建域。Linux 宿主工具 host-proot、签名目标包的独立 keyring/sysroot 与构建产物仍留在项目内。

需要覆盖自动发现时，在不提交的 `spatialstudio.local.toml` 添加所需字段；未覆盖的字段保持自动发现：

```toml
[toolchain]
android_sdk = "~/Android/Sdk"
gradle_user_home = "~/.gradle"
```

SDK 必须已安装 Platform 36、可用 Build Tools 和 NDK；缺包提示使用全局 `android sdk install` 补齐，不创建项目 SDK。初始化生成被忽略的 `SpatialStudio/local.properties`，记录所选 SDK/NDK。单独运行 Gradle 前，先加载环境：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio assembleDebug
```

## PICO CLI 与 Agent 插件

PICO CLI 使用全局 Node.js 20 或以上、npm 和 Git，安装到当前用户可写的 npm 全局目录；不使用 `sudo npm install`。完整说明见 [PICO 官方安装指南](https://developer.picoxr.com/document/pico-cli/quickstart-common/)。已安装时先检查版本和更新，不重复安装：

```bash
node --version
npm --version
git --version
pico-cli --version
pico-cli update --check --format json
```

仅在缺少 CLI 时安装；更新检查确实发现新版时使用 `pico-cli update`：

```bash
npm install -g @picoxr/pico-cli
```

执行 PICO 命令前加载项目已经选择的 SDK/NDK、JDK 和工具路径，避免 CLI 另装一套 Android SDK：

```bash
source scripts/lib/linux-common.sh
pico-cli setup --help
pico-cli doctor --help
pico-cli doctor --format json --platform spatial --agent-tool codex
```

CLI 0.6.1 内置 Primer 在 Linux 上实际返回 `Unsupported operating system: linux`，根 doctor 随之把 PICO_HOME、Android SDK 和 JAVA_HOME 报成缺失；即使加载有效路径也不能据此判断未安装。出现该结果时保留现有 SDK，不用 `doctor --fix` 重复安装；分别检查插件、性能依赖和知识库服务，当前验证范围见[开发环境记录](../research/development-environment.md#11-pico-cli-与插件补充安装)。仓库根目录也不是 Gradle 根，doctor 的 `no spatial project` 不能代替检查 `SpatialStudio/gradle/libs.versions.toml` 中的 BOM。

首次配置使用全局 scope，选择实际使用的 Agent Host；下面以 Codex、中国区 Spatial 开发为例。setup 会写入所选 Host 的配置，若已登记其它 Host，先检查其完整计划，保留仍需使用的 Host；Linux 的 Primer 限制未解除时不能把 setup 当作必然成功的修复入口。

```bash
pico-cli setup --scope global --agent-tool codex --platform spatial --region cn --project .
```

已有有效的全局 `.pico-env.json`、知识库版本和平台登记，仅缺 Codex 插件时，使用插件安装入口；项目旧的知识库本地指针若遮蔽全局状态，先确认其版本和 workspace 与全局相同并备份，再移除该指针，不复制全局插件到项目：

```bash
pico-cli plugin install --help
pico-cli plugin install --scope global --agent-tool codex --platform spatial --project .
pico-cli plugin doctor --help
pico-cli plugin doctor --scope global --agent-tool codex --platform spatial --format json
pico-cli project context doctor --help
pico-cli project context doctor --agent-tool codex --format json
```

插件安装会生成供代码助手读取的 context 指令，并在根目录 `AGENTS.md` 加入引用；安装或更新后，将生成的 `PICO-*.AGENTS.md` 移至 `docs/agent-context/`，同步根目录 `AGENTS.md` 的 Plugin Context 引用与 `.git/info/exclude` 中对应的本地排除路径。它们包含插件的 skill 路由和工具约束，由安装器管理，保留为本机接入内容；根目录不保留副本，也不放入 `docs/guides/` 或提交项目外插件副本。安装成功后完全退出并重新打开 Codex，再确认 skills 和 `pico-dev-knowledge` MCP 已加载；安装命令成功不代表当前会话已刷新。

性能工具缺少 Trace Processor 时只补这一项，ADB 继续使用现有 SDK 的 platform-tools：

```bash
pico-cli perf doctor install --help
pico-cli perf doctor install --tool tps
pico-cli perf doctor check --help
pico-cli perf doctor check
```

知识库跟随 Gradle 工程的 SDK 主次版本。当前 `SpatialStudio/gradle/libs.versions.toml` 中 BOM 为 `6.2.8`，在 **WSL 的 PICO CLI** 下载中国源 `6.2` 并设为用户默认，无需为项目再建一份知识库，也不经 Windows Editor 或 Emulator：

```bash
pico-cli knowledge pull 6.2 --source cn --projectRoot ./SpatialStudio --format json
pico-cli knowledge use 6.2 --user --format json
pico-cli project detect --project ./SpatialStudio --workspace-root . --format json
```

`project detect` 返回的 `knowledge.version` 应为 `6.2` 且 `graphExists` 为 `true`。磁盘选版不代表已启动的 MCP 已换库；通过插件的 `knowledge-query` 对该工作区执行 `graph_stats`、显式 `switch_workspace` 和一次 `query_graph`。只返回节点数不证明问题命中，也不要用 Unity 图或仅有的旧版 Spatial 图断言当前版本没有某项 API。Editor、Emulator 和 Android Studio 不是这条查询路径的前置条件。

## ADB 连接

按 USB 所在环境选择一份配置片段，路径替换为本机工具路径。

### Windows USB ADB

适用于 WSL2 NAT 网络、设备 USB 由 Windows 持有的环境。

```toml
[adb]
mode = "windows"
linux_executable = "~/Android/Sdk/platform-tools/adb"
windows_executable = "/mnt/c/Tools/platform-tools/adb.exe"
server_host = "auto"
server_port = 5037
```

脚本自动启动 Windows adb，必要时重启服务以允许 WSL 连接。Windows 防火墙只放行当前 WSL NAT 子网，配置方法见[开发环境说明](../research/development-environment.md#6-ide-与真机工具)。

### WSL/Linux USB ADB

适用于设备 USB 已附加到 WSL/Linux 的环境。

```toml
[adb]
mode = "local"
linux_executable = "~/Android/Sdk/platform-tools/adb"
server_port = 5037
```

### 检查连接

配置完成后检查设备：

```bash
./scripts/adb-linux.sh devices -l
```

列表为空时检查 USB 归属和连接配置；显示 `unauthorized` 时在设备上允许调试。

## 本地显示环境

仅使用[本地模拟器](LOCAL-EMULATOR.md)时需要。模拟器通过宿主 Wayland 或 X Server 显示桌面。

### 继承宿主显示

默认 `display="inherit"` 优先使用 WSLg Wayland，没有有效 Wayland 时复用 `DISPLAY`。不需要独立 Windows X Server 时，可删除整个 `[windows.xserver]` 配置表。

### 独立 Windows X Server

需要 X11 时可安装 [VcXsrv](https://sourceforge.net/projects/vcxsrv/)，并配置：

```toml
[windows.xserver]
auto_start = false
executable = "/mnt/c/Program Files/VcXsrv/xlaunch.exe"
arguments = []
display = "auto"
startup_wait_seconds = 5
```

`auto` 通过 WSL 默认网关连接，也可改为固定 X11 地址。默认需要手动启动 X Server；自动启动时将 `auto_start` 改为 `true`，并填写可无交互执行的 `executable` 和 `arguments`。配置完成后按模拟器指南启动桌面。
