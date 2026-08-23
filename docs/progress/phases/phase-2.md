# Phase 2：独立 PRoot、完整 Arch rootfs 与会话监管

## 目标

把已通过的 G0 最小探针产品化：在单个 release APK 中可靠安装官方 Arch Linux ARM AArch64 rootfs，使用不依赖 Termux App 的优化 PRoot 启动单一会话，并具备状态、日志、停止和恢复能力。

## 前置条件

- Phase 1 release 构建、日志和 PICO 主窗口闭环通过。
- G0 已在相同设备域证明：APK `nativeLibraryDir` 中 PRoot/loader 可执行，app 私有 rootfs 中 Arch glibc `true` 和 Bash 可运行。
- ptrace/seccomp selective trace 所需内核机制已通过；这只是优化前置，不替代产品会话回归。

## 任务

### 1. PRoot 来源、编译与打包

> 2026-08-15 状态：**完成**。termux/proot v5.1.107.90 + 4 项目补丁 O3+ThinLTO 构建，真机 banner `process_vm = yes, seccomp_filter = yes`（§12.1），打包进 release APK。**延期项**：O2/O3/LTO 与 seccomp 开关的 A/B 裁决移入性能 Gate（保留 O3LTO 为默认候选），本任务不因 A/B 未跑而视为未完成。

- 以 Termux 维护的 PRoot 分支为上游候选，记录 commit、补丁、构建容器和许可证；对比上游 PRoot，确认 Android loader、link2symlink、seccomp selective tracing 等实际采用内容。
- 从源码为 Android arm64 构建 PIE PRoot 和 loader；检查动态依赖，优先静态/最小依赖，但不为静态化牺牲许可证和可维护性。
- 将可执行物以合规 `.so` 名称打入 `jniLibs/arm64-v8a`，设置 `extractNativeLibs=true`，运行时从 `nativeLibraryDir` 定位。不得复制到 `filesDir` 再执行。
- 启动时校验 ELF build ID、hash、执行权限和版本；异常进入明确错误，不退回 Termux。
- 固定默认 selective seccomp tracing，提供 capability 探测和 `PROOT_NO_SECCOMP` 诊断回退；日志记录实际模式。

### 2. rootfs 获取与预处理

- 使用 `http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz` 作为用户指定源；构建/发布时把一次获取解析为带 SHA-256 和日期的不可变 manifest。
- 决定交付模式：基础 rootfs 作为 APK asset/安装包内分片，或首次启动下载。用户要求“全部打包为一个 APK”时，首选随 APK；若受应用商店大小限制改变，必须作为产品范围变更评审。
- 在构建机 staging 中预处理：DNS/hosts、项目用户/home、runtime 目录、Wayland/Mesa、Bash、foot/foot-terminfo、pacman/libalpm、locale/等宽字体、镜像源、项目版本文件和许可证；固定包版本与依赖清单。
- mirrorlist 不照搬 x86 Arch。最终配方已在大陆无 VPN 复测后冻结（Phase 3，device-validation
  §14.6）：`mirrors.nju.edu.cn`/`mirrors.bfsu.edu.cn`/`mirrors.hit.edu.cn` 三大陆源优先 +
  官方台湾 `tw`/`tw2` 回退；清华/科大 `archlinuxarm` 路径 403 不得使用。保持 pacman 签名验证。
- 暂不做 foot/foot-terminfo 与包预装（**已前移 Phase 6 离线 guest-base overlay**）；本阶段仅提供 post-extract 文件供给。

### 3. 原子安装与数据布局

- app 私有目录分为：不可变/可恢复 base rootfs、用户 home、应用数据、runtime socket/cache、日志、安装 staging。
- 首次安装前检查可用空间，显示解压进度；在 sibling staging 解压，校验 manifest、关键 ELF、软链接和剩余空间后原子切换。
- 中断、进程被杀、APK 升级时可识别 staging/旧版本并恢复；绝不在半安装 rootfs 上启动。
- 处理 PRoot link2symlink 元数据和 Android 不支持的节点/权限；禁止把设备文件或特权位当成真实能力。
- 用户 home 与基础 rootfs 分离，恢复基础系统不删除用户配置；迁移需版本化、可重试。

### 4. RuntimeSupervisor

- Android 侧用显式状态机：`Absent → Installing → Ready → Starting → Running → Stopping → Failed/Recovering`。
- 单 session 持有 session ID、PRoot pid、compositor pid/handle、guest child registry、控制 socket、rootfs/Mesa/PRoot 版本。
- 使用 argv 数组启动，不经 `sh -c`；构造干净 guest 环境，显式 PATH、HOME、USER、XDG_RUNTIME_DIR、WAYLAND_DISPLAY、GPU ICD、locale。
- 最小 bind：`/dev`、必要 `/proc`/`sys` 视图、应用私有 runtime 和经授权共享文件入口；不默认把整个 Android/Termux 目录暴露给 guest。
- 不启动 systemd；需要的音频/DBus 等服务由 supervisor 按阶段显式管理。
- 为 Phase 6 的 guest PackageService 预留独立受控 socket、进程身份、ALPM lock/generation 观测和恢复状态接口；本阶段不把 pacman 控制台文本当 IPC。
- 停止为有界流程：请求 guest 退出、超时后终止子进程、回收 socket/临时文件；幂等处理 Activity 重建和用户重复操作。
- 通过版本化 Unix socket/FD IPC 上报进程启动、exit、窗口归属和错误；校验 peer UID，协议不可依赖 stdout 文本。

### 5. 性能与边界回归

- 在完整 rootfs 上测试 fork/exec、线程、signal、Unix socket/FD passing、mmap、共享内存、poll/epoll、文件 rename/link/symlink、locale/fontconfig。
- 比较 selective seccomp 与禁用模式的终端冷启动、包数据库读取和文件遍历，确认优化实际生效且无兼容回归。
- 不把设备上编译 Mesa 作为常态性能目标；大型二进制在构建机交叉构建/预打包。
- 验证 Android 16 前后台、屏幕休眠、PICO 容器全部关闭、低内存和应用强停后的 supervisor 收敛。

## 验证

- release、非 debug、未安装/未调用 Termux 的 APK 首次安装完整 rootfs 并启动 `/usr/bin/bash`、`true`、动态链接查询。
- 模拟安装中断和低空间，重启后能继续/清理 staging，不损坏已安装版本。
- 对照 PATH/pkg-config：guest `command -v` 不能落入 `/data/data/com.termux/...`。这项由调研中真实污染事故转为回归测试。
- 镜像数据库与代表包在大陆无 VPN 网络下载、签名验证通过；失败则更新候选并记录实测，不能关闭签名。
  该判定已在设备上以 pacman -Sy 数据库同步达成（device-validation §13.5：修复 INTERNET 权限后
  exit 0）；完整代表性包下载与签名验证复测按此条继续。
- PRoot 异常退出、guest child 崩溃、App force-stop 后无残留不可恢复锁，诊断包含最后状态。
- 记录 rootfs 安装时间、磁盘占用、会话启动 P50/P95 和 selective tracing 收益。

## 退出条件

- 单 APK 的完整 Arch rootfs 安装、升级检测、恢复和独立 PRoot 会话可靠。
- 终端命令可由版本化控制接口启动和停止，日志可追踪 session/process。
- G0 在产品工程 release 包重复通过；无 Termux App/路径依赖。
- rootfs、PRoot 来源/hash/许可证/构建说明入库。

## 暂不做

- 不运行完整 Linux 桌面、systemd 或自动包更新。
- 不在本阶段接 PICO Surface/Wayland renderer。
- 不以 pacman 可运行就允许用户无保护滚动升级项目 Mesa。
- 不在本阶段实现应用商店 UI 或完整 libalpm 写事务，只冻结 ABI、文件布局、互斥与恢复边界。
- **foot/foot-terminfo 与包预装 → Phase 3**（终端与应用中心落地时一并处理）。
- **O2/O3/LTO 与 seccomp 开关 A/B → 性能 Gate**（裁决标准不变：≥5% 且无回归才换档；O3LTO 保留为候选默认）。

## 风险

- 单 APK 体积过大：先测压缩/安装空间，再决定 asset 分片；改变“一 APK”要求需用户决策。
- Arch ARM 镜像同步不一致：manifest 固定、多个官方候选、包签名和恢复运行时共同处理。
- PRoot 性能不足：用真机 workload 判断；若需要 PICO 特权/虚拟化才满足，不通过隐藏设置规避。

## 执行记录（2026-08-15）

### 执行记录（首次交付）

**任务 1 PRoot 来源/编译/打包**：完成。termux/proot v5.1.107.90（894e5789）+ talloc 2.4.3 + libandroid-shmem 0.7，4 个项目补丁 + talloc 构建机适配；NDK 29 clang，O3+ThinLTO 默认档；静态链接两库，loader 经 `PROOT_LOADER` 运行时定位。产物入 `app/build/nativeBinaries/arm64-v8a/` 并由 Gradle `preBuild` 链打包。当前默认配方为 `scripts/build-proot-linux.sh`；早期 Windows 构建坑只作为历史记录保存在 `docs/handoff/PRoot编译交接.md`。

**任务 2 rootfs 获取与预处理**：完成基线。官方 tarball 项目内 `downloads/archlinuxarm/` 缓存（含 AGENTS.md/gitignore，不提交）；`rootfs-transcode`（Rust）gzip→zstd-19 流式转码 + manifest（entryCount/totalBytes/顶层符号链接 bin→usr/bin, lib→usr/lib, sbin→usr/bin）；资产 Stored 入 APK。当前由 `scripts/fetch-rootfs-linux.sh` 在 Linux 主机构建；镜像源/locale/hosts/resolv.conf/版本文件/guest-init 仍由设备侧 post-extract 供给。

**任务 3 原子安装与数据布局**：完成。`:rootfs-manager` 纯 JVM 模块（12 单测）：空间检查→staging 全量解压（JNI→rootfs-extract 流式，进度/取消）→字节/条目/ELF(AArch64)/符号链接校验→供给→原子切换；中断恢复（force-stop 实测：staging 清理→ABSENT→重装成功）；`deleteTreeForced` 处理 tar 0555/000 目录残留（设备实测坑）；`install(manifest, force)` 支持强制重装。

**任务 4 RuntimeSupervisor**：完成。`:runtime-supervisor`（7 单测）：显式状态机（STOPPED/STARTING/RUNNING/STOPPING/FAILED + 持久化 + 强停恢复）；单会话 argv 数组启动（无 sh -c），环境白名单（PROOT_LOADER/PROOT_TMP_DIR 设备事实）；控制 socket 架构修正——**guest-init 在 guest 内 bind FILESYSTEM socket、supervisor 作客户端**（Android LocalServerSocket 仅 abstract，PRoot guest 不可见）；行式 JSON v2（hello/ack/launch/started/exit/event/shutdown/err，64KiB 上限）；有界停止（shutdown→10s→强杀）实测 1.6s 收敛无孤儿。

**任务 5 性能与边界回归**：完成基线。会话启动 P50 203ms/P95 204ms；会话内 true P50 12.6ms/P95 13.8ms（G0 冷 PRoot ≈101ms 的 ~1/8）；banner `process_vm = yes, seccomp_filter = yes` 真机确认；PATH/Termux 污染回归入 smoke；force-stop 收敛与安装中断恢复入 recovery smoke。O2/O3/LTO 与 seccomp 开关 A/B 待补（裁决标准不变：≥5% 且无回归才换档）。

**验证**：Debug smoke 50/50 ALL PASS；Recovery smoke 10/10 ALL PASS；release 包（573MB+，含资产）无 DEBUGGABLE、debug receiver 广播实测 no-op；release 全链路安装/会话启动需人工点击闭合 G0 产品 Gate。

### 执行记录（2026-08-15 稳定化迭代）

- **协议 v3 + 严格握手**：IpcVersion 3（4011 GUEST_INIT_VERSION_MISMATCH / 4012 ROOTFS_INSTALL_IN_PROGRESS），全部消息强制 `v` 字段；hello 5s 超时、版本不匹配 FAILED、握手前非 hello 回 4009；双端 golden fixtures 语义断言（`protocol/golden/`）。
- **Supervisor actor 化**：单线程 actor + Mutex 门；socket 读/协议处理分离；`launchCommand` 返回 `LaunchOutcome`；集中 failSession 完成全部 pending（SessionClosed）。真机失败注入验证：kill guest-init → 2s FAILED → 可恢复；pending `sleep 60` 中 STOP → SessionClosed + 无孤儿。
- **持久 HOME（P1-1）**：`-w /home/spatialdesktop` + HOME/USER=spatialdesktop + passwd/group 注入；marker 跨强制重装存活（smoke 断言）。
- **安装硬化**：install 单飞（4012）；extractor 路径防护（symlink 祖先禁写、hardlink 目标校验、绝对 symlink 目标作为数据）；problems 一律 fatal、hardlink 降级为良性 `degradedCopies` 计数（Android link(2) 受限真机事实）；staging→target backup-swap 可回滚；恢复路径 prev-version 与 backup 双覆盖（recovery smoke 14/14）。
- **P1-7/P2-3 修复**：span durationMs 纳秒→毫秒；JSONL 字节计数（UTF-8 + 重开以磁盘 size 初始化）；bench 口径修正后启动 P50 207ms / 会话内 true P50 14ms。
- **P2-5/P2-6**：三处静态单例移除，AppGraph 组合根 + `SpatialWindowHostProvider`；debug probe receiver 物理移入 debug 源集（release dumpsys 断言不存在）。
- **P1-6 构建**：`-ProotfsMode` 门（release 缺资产即失败）、原生任务 inputs/outputs；
  早期 `build.ps1` 的 Rust 质量门（fmt/test/NDK 版本）现由
  `scripts/build-linux.sh` 继承，NDK/adb 从 `local.properties` 推导。
- **网络权限真 bug**：manifest 缺 INTERNET → guest socket EPERM（§13.5）；已修复，pacman -Sy 大陆无 VPN exit 0。

**验证（稳定化后）**：Debug smoke **66/66 ALL PASS**；Recovery smoke **14/14 ALL PASS**；
Release smoke **23/23 ALL PASS**（含 release APK 含 rootfs 资产断言、probe receiver 物理缺失断言）。
release 全链路 UI 安装/会话启动仍待用户头显点击闭合 G0 产品 Gate；release 的 guest 命令执行入口
随 Phase 3 终端落地（Gate 调整为「APK 含 rootfs + 非 debug + UI 安装到 READY + UI 启动会话到
RUNNING（logcat 证据）」，命令执行不在 Phase 2 验收内）。

### 执行记录（2026-08-16 环境粘合轮）

用户真机报告两类终端故障：(1) `cat < <(...)` 报 `/dev/fd/63` 不存在；(2) `whoami` 为 root、makepkg 拒绝运行。对照规划：bind 补全属 Phase 2 任务 4「最小 bind：`/dev`、必要 `/proc`/`sys` 视图」的兑现；单会话 launch 级双身份与 root 密码/su 为本轮新规划（终端非 root 提前于 Phase 6 落地）。协议升 v6。

- **bind 补全（任务 4 兑现）**：argv 由 4 节点 bind 改为整 `/dev` + `/proc` + `/sys` + `<runtime>/devshm:/dev/shm` + `<runtime>/sysfs-selinux:/sys/fs/selinux`（proot-distro parity）。设备事实：host `/dev/fd`→`/proc/self/fd` 符号链接（bash 进程替换由此可用）；host 无 `/dev/shm`；app uid 读 `/sys` EACCES（selinuxfs 子树以空目录替代）；tarball `./dev/` 为空目录。
- **单会话 launch 级双身份（协议 v6）**：会话保持 `-0`；Launch 消息新增可选成对 `uid`/`gid`（不成对 → err 4009 + exit 127）；guest-init 子进程 fork 后 `PR_SET_KEEPCAPS→setgroups(0)→setresgid→setresuid→自校验` 降权；root 供 provision/pacman/GPU 探针，spatialdesktop(1000) 供终端。
- **su + root 密码（标准 Linux 提权）**：`/usr/local/bin/su`→`/sbin/guest-init`（argv[0] 分派 su 模式，musl crypt 校验 `/etc/shadow` root 行 `$6$`，成功后 setuid(0) 并 exec 目标 shell，支持 `su`/`su -`/`su -c CMD`）；`ensureIdentityDefaults`（provision + 每次会话启动幂等）：出厂随机 yescrypt `$y$`/锁定行替换为默认密码 `root` 的 sha512crypt（用户 `$6$`/`$5$`/`$1$` 不动），`/etc/pam.d/system-auth` 密码行加 `sha512`（保证 `passwd root` 仍写 `$6$`）。sudo 不补装（Arch base 不含，且 PRoot setuid 语义使 sudo 无法正确鉴权）。
- **安全语义（已写入 roadmap/AGENTS）**：PRoot 假身份共享同一真实 app uid，非 Android 级安全边界；root 密码是 su 交互 UX 门而非内核防护；降权保留 caps_active 意味着 guest 内程序技术上可自行 setuid(0)。
- **验证**：`scripts/smoke-phase2-env.ps1` **25/25 ALL PASS**（两次独立运行全绿）；smoke.ps1 Debug 64/64 ALL PASS（ipc_version=6）；smoke-phase4 37/37 ALL PASS（G3-A/G3-B 逐字节 hash + dual clients + foot 以 uid 1000 出图——整 /dev bind 与身份降权对 GPU 主路径零回归）。执行中发现并修复 `ensureSuSymlink` 宿主侧链接跟随判断缺陷（详见 device-validation-phase2 §14.2）。

### 执行记录（2026-08-18 guest hardlink / GCC 安装）

Phase 5 完成后、Phase 6 前：用户报告 `pacman -S gcc` 在 `/usr/bin` 一批文件 `Can't create` / `Permission denied`，其它包（GTK 等）正常。根因不是 GCC/ARM 或 pacman：Android SELinux 拒绝 `file:{link}`（真机 shell 域 `ln` 同样 `avc: denied { link }`）；GCC/binutils 包用 hard link 共享同一 inode 的多名字，普通文件/symlink 安装路径不受影响。规划（technical-route-analysis §5.4、本文件任务 3）已要求 `--link2symlink`，但 `RuntimeSupervisor.spawnSession` 未传该参数。

- **修复**：PRoot argv 增加 `--link2symlink`；会话启动前 `mkdir <rootfs>/.l2s`；env
  `PROOT_L2S_DIR=<rootfs>/.l2s`（宿主路径）；**并 `-b <rootfs>:<rootfs>`**——扩展写入的
  是宿主绝对 symlink 目标，本产品不 bind `/data`，否则 `ln` 成功但 `open`/`cat` ENOENT。
  host 侧 rootfs 提取器的 hardlink→copy 降级保持不变（提取走 JVM，不经 PRoot）。
- **验证**：`smoke-phase2-env.ps1` 新增组 8（`/usr/bin` `ln` + 内容可读）；2026-08-18
  Debug **ALL PASS**；同轮 `tar` hardlink 提取第二名字可读。完整 `pacman -S gcc` 未跑。
  详见 device-validation-phase2 §15。

### 执行记录（2026-08-24 guest-init exec-status pipe）

LibreOffice 现场性能采样发现 guest-init 在任一长驻 guest child 成功 exec 后持续占满一个
CPU 核心。exec-status pipe 的 child 写端带 `CLOEXEC`；成功 `execve` 会关闭写端，Linux
`poll(2)` 可只返回 `POLLHUP`。旧循环只处理 `POLLIN`，导致 HUP fd 永久留在 poll set 中
反复 level-trigger。

- **修复**：`POLLIN/POLLHUP/POLLERR/POLLNVAL` 任一出现都结束 exec-status 观察，读取
  失败标记或 EOF 后关闭 fd；HUP-only 语义加入 host Rust 单测。
- **主机验证**：guest-init 14/14 单测、Rust fmt 及 Linux 全量 Debug 451-task Gate 通过。
- **真机验证**：Debug 覆盖安装保留 rootfs/home；启动 `sleep 30` 后，guest-init 相隔
  3 秒的两次 `/proc/<pid>/stat` CPU tick 均为 0，两个 `top` 快照均为 0.0%；停止后
  supervisor 回到 `STOPPED`。该修复关闭 RuntimeSupervisor 性能缺陷，不代表同期 PICO
  WindowContainer 焦点故障已经解决。
