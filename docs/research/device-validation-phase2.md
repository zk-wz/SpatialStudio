# Phase 2 真机验证记录（2026-08-15）

> 设备：PICO Swan / B3110。母文档索引见 `device-validation.md`。

## 12. Phase 2 真机事实（2026-08-15，debug/release 包）

应用：`com.zkwz.spatialstudio`（Phase 2：独立 PRoot + Arch rootfs + RuntimeSupervisor）。
命令：`scripts/build.ps1` / `scripts/smoke.ps1` / `scripts/smoke-phase2-recovery.ps1` / `scripts/bench-phase2.ps1`。

### 12.1 构建与二进制

- termux/proot v5.1.107.90（commit 894e5789）+ 4 个项目补丁（含 **bionic process_vm syscall shim**），
  NDK 29 clang `-O3 -flto=thin`、talloc 2.4.3 + libandroid-shmem 0.7 静态链接；构建配方与 Windows
  专项适配（uv/waf、MSYS、PATH 转换）见 `docs/handoff/PRoot编译交接.md`。
- 产物：`libspatial_proot.so`（377,888B，DYN/PIE，动态依赖仅 Android 系统库）+
  `libspatial_proot_loader.so`（18,392B，静态 EXEC）。
- **真机 banner（nativeLibraryDir 域执行）**：`built-in accelerators: process_vm = yes,
  seccomp_filter = yes`——process_vm 补丁在 release 应用域生效（G0 旧探针为 no）。

### 12.2 rootfs 安装

- 官方 tarball 829,367,415 B，sha256 `42a4eeaa...b319`（与用户独立下载的副本逐字节一致）；
  zstd-19 转码后资产 572,823,445 B（Stored 入 APK，无二次压缩）。
- **真机安装耗时约 7.5s**（解压 2,112,939,831 B / 49,104 条目，约 280 MB/s）；首装 + 强制重装 +
  中断恢复（force-stop → staging 清理 → 重装）全部 READY。诊断：05 权限残留（tar 0555/000 目录）
  曾致重装失败，`deleteTreeForced`（递归 chmod 后再删）修复。

### 12.3 会话与命令性能（debug 包）

- 会话启动（PRoot+guest-init+握手）：**P50 203 ms、P95 204 ms**（5 次）。
- 会话内 `/usr/bin/true`：**P50 12.6 ms、P95 13.8 ms**（30 次，11.5–13.9 ms）。
  G0 基线（每命令冷 PRoot）≈101 ms → 持久会话快约 8 倍。
- 会话拓扑：单 PRoot（tracer）→ guest-init（会话根，静态 musl）→ fork 应用进程；
  **控制 socket 由 guest-init 在 guest 内 bind（FILESYSTEM namespace）**，Android 侧 supervisor
  以 LocalSocket 客户端连接（Android LocalServerSocket 只能建 abstract socket，PRoot guest 看不见——
  设备事实）。
- PRoot 需要 `PROOT_TMP_DIR` 指向 app 可写目录（Android 无 /tmp，否则 glue rootfs 创建失败）。

### 12.4 生命周期与收敛

- STOP_SESSION → 会话 1.6s 内 STOPPED、无残留 proot/guest-init 进程。
- force-stop（会话 RUNNING 中）→ 会话进程全灭；重启 → `supervisor_recovery` + rootfs 仍 READY
  （FR-005 不重装）→ 会话可重启、命令可跑。
- **phantom process 事实**：app 进程退到 cached 后，PRoot/guest-init 子进程被 Android
  phantom-process killer 杀死（ActivityManager 日志 `PhantomProcessRecord ... died`）；
  前台（头显窗口可见）时正常。产品会话必须依托前台 Activity 域；后台长驻策略待 PICO 渠道确认。

### 12.5 协议与环境

- 会话控制协议 **v3**（行式 JSON、64KiB 上限、8 种消息、全部强制 `v` 字段）四镜像一致
  （Kotlin/Rust runtime-ipc/Rust guest-init/文档），双端共享 golden fixtures 语义断言。
- guest PATH 恒为 `/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin`（smoke 断言）；
  `ldd /usr/bin/bash` 解析到 `/usr/lib/ld-linux-aarch64.so.1`；guest 内无 com.termux 引用。
- release 包：flags 无 DEBUGGABLE；debug-only 广播 receiver 全部 no-op（实测 0 事件）。
- release 全链路人工验收（2026-08-16，用户头显点击，修复后全绿；APK =
  Phase 4.2 收尾轮 release，versionCode 1，firstInstall 16:44）：
  1. 首次安装 rootfs：进度可见 → READY；
  2. 启动 PRoot 会话 → RUNNING；
  3. 首次启动终端（provision 下载 foot）→ 独立 Linux 空间窗口正常；
  4. PICO 窗口关闭按钮关闭终端 → 窗口消失；
  5. echo hello-spatialdesktop 输入/输出正常；
  6. 重启应用 → rootfs 不重装、会话可再次启动、终端可再次启动；
  7. 导出诊断包 → `spatialdesktop-diagnostics-20260816-165152.zip`
     （manifest：B3110/sdkInt 36/app 1.0/BOM 6.0.0/arm64-v8a，READY/RUNNING）。
  验收发现并修复两个真实缺陷（4.2 轮）：
  - **PICO 按钮关终端后无法再次启动**：`GuestAppLauncher.terminalActive`
    AtomicBoolean 无任何复位调用点（host 侧关闭不触发 onTerminalClosed）→
    第二次 launchTerminal 静默拒绝；修复 = 单飞改为 guest 注册表存活判断
    （与 GPU 探针同模式）。
  - **GPU provision 随 UI 组合销毁被取消**：终端启动链跑在 Compose
    `rememberCoroutineScope` 上，页面离开组合时协程被杀
    （实测 `rememberCoroutineScope left the composition`）→ GPU provision
    中断、marker 缺失且 release 无重试入口；修复 = 长任务迁到
    AppGraph 注入的 app-lifetime scope；GPU provision 从 foot provision
    链解耦，改为每次点终端幂等重试（marker 门控），终端可用性不再依赖
    GPU provision 完成。Debug 广播复现 + 用户 release 复验均通过。

### 12.6 smoke 结果

- Debug smoke：**50/50 ALL PASS**（Phase 1 36 项 + Phase 2 14 项：banner/安装/会话/bash marker
  exit 0/路径干净/ld-linux/停止收敛/重装幂等）。
- Recovery smoke：**10/10 ALL PASS**（强停收敛 + 安装中断恢复）。

## 13. Phase 2 稳定化（2026-08-15 下午，debug/release 包）

命令：`scripts/build.ps1`（新增 cargo fmt --check / cargo test --workspace / cargo-ndk 4.1.2 版本门、
NDK/adb 从 local.properties 推导）/ `scripts/smoke.ps1` / `scripts/smoke-phase2-recovery.ps1` /
`scripts/bench-phase2.ps1`。设备 `PB331XPGL6150029G`，LAN WiFi 10.40.92.0/24（网关 DNS 10.40.92.1）。

### 13.1 持久 HOME（P1-1）

- PRoot `-w /home/spatialdesktop` + env `HOME=/home/spatialdesktop`、`USER=spatialdesktop`；
  provision 向 guest `/etc/passwd`、`/etc/group` 注入 uid/gid 1000 条目。
- smoke 证据：guest `echo $HOME` = `/home/spatialdesktop`、`pwd` 同值；marker 文件
  （`~/.config/spatialdesktop/marker`）跨强制重装仍可 `cat` 出 `persisted-marker`。

### 13.2 严格握手与失败闭环

- 握手：连接后 5s 内 hello 且 `v==3` 才 ack；重复/乱序消息回 err 4009；版本不匹配 → err 4011 + FAILED。
- 失败注入（smoke 5b.8）：`run-as kill -9 guest-init pid` → 2s 内 `session_state fields=state=FAILED`
  （reason=guest control socket closed）→ START 可恢复 RUNNING。
- pending 停止（5b.9）：RUN_CMD `sleep 60` 中 STOP_SESSION → STOPPED + `launchOutcome=SessionClosed`，
  ps 无残留 proot/guest-init。

### 13.3 安装单飞与可回滚切换

- 残留 INSTALLING 状态 → install 拒绝（4012）；提取 problems 非空 → 安装失败。
- 切换为 staging→target backup-swap（失败自动回滚旧版本）；恢复路径两条真机验证：
  安装中断 → `previous_version_restored`（旧版本 READY 保留）；伪造 `backup-<v>` + INSTALLING →
  `backup_restored`（backup 移回 target 并清理）。
- **hardlink 真机事实**：Arch rootfs 内 `usr/share/man/man8` 等 hardlink 在 Android 上
  `link(2)` 受限（SELinux/fs），提取器降级为内容拷贝（`degradedCopies` 计数，良性非 fatal）——
  与旧实现一致，但旧实现把这些记进 problems 且旧校验放过；本次改为显式良性计数。

### 13.4 性能（durationMs 毫秒口径修正后）

- 修正 bug：`StructuredLog.span` 把纳秒差值直接写入 `durationMs`；现为 `ns/1e6`；
  `bench-phase2.ps1` 删除 `/1e6` 修正。
- 修正后基线：会话启动 **P50 207 ms、P95 211 ms**（5 次，与 §12.3 的 203 ms 同量级）；
  会话内 `/usr/bin/true` **P50 14 ms、P95 17 ms**（20 次）——G0 冷 PRoot ≈101 ms 的约 7 倍。

### 13.5 网络与 pacman 大陆无 VPN 探测

- **首次网络探测发现真 bug**：manifest 缺 `android.permission.INTERNET`，guest 内 socket()
  被 Android paranoid networking 拒绝（bash `/dev/udp` 报 Operation not permitted），
  pacman 所有镜像 "Could not resolve host"（DNS 查询本身也走 UDP socket）。
- 添加 `INTERNET` 权限后重测：`pacman -Sy --noconfirm` **exit 0**，core/extra/alarm/aur 四个
  数据库同步成功（provisioned resolv.conf 223.5.5.5/8.8.8.8 在此网络可达，设备侧 ping
  223.5.5.5 RTT ≈25 ms）。正式冻结前的完整镜像可达性复测仍按 §6.2 计划执行。

### 13.6 构建与隔离

- release 构建缺 rootfs 资产 → 失败（`-ProotfsMode=shell` 可绕过）；gradle 原生任务全部
  声明 inputs/outputs；`syncNativeJni` 依赖 `cargoBuildNative`。
- `RuntimeProbeReceiver`/`DevProbeReceiver` 物理移入 debug 源集：release dumpsys 中
  两 receiver 均不存在（smoke release 断言）。
- 静态单例（`RootfsManager.current`/`RuntimeSupervisor.current`/`SpatialWindowHost.instance`）
  全部移除，组合根 `AppGraph` 注入；UI 状态源合并为单个 `RootfsSnapshot`。
- Debug smoke **66/66 ALL PASS**（新增 ipc_version=3、HOME 两项、marker 跨重装、失败注入、
  pending 停止）；Recovery smoke **14/14 ALL PASS**；Release smoke **23/23 ALL PASS**
  （含 release APK 含 rootfs 资产断言）。
- release 全链路 UI 安装 + 会话启动仍待用户头显点击闭合（release 无广播驱动，见 §12.5）。

## 14. Phase 2 环境粘合轮（2026-08-16，debug 包）

命令：`scripts/smoke-phase2-env.ps1`（新）+ 既有 smoke 回归。设备 `PB331XPGL6150029G`。
动机：用户真机报告 `cat < <(...)` 报 `/dev/fd/63` 不存在、`whoami`=root 且 makepkg 拒绝运行。

### 14.1 设备事实（规划前只读探测）

| 编号 | 事实 | 证据 |
|---|---|---|
| F3 | host `/dev/fd`→`/proc/self/fd` 符号链接；`/dev/null`/`zero`/`urandom`/`random` 存在；**`/dev/shm` 不存在** | `adb shell ls -la /dev/fd ... /dev/shm` |
| F4 | app uid 可读 `/proc/self/fd`、`/proc/cpuinfo`；`ls /sys` = Permission denied（SELinux） | `run-as ... sh -c '...; ls /sys'` |
| F12 | 官方 tarball `/etc/shadow` root 行为**随机 yescrypt**（`$y$j9T$4VlRbyGksAjxC3yXMCFNG0$...`，用户无法知道密码） | `tar -xzO ... ./etc/shadow` |
| F13 | 已装 rootfs 中 `usr/bin/su`/`passwd`/`mount` 均 0755（setuid 被提取器剥掉）；tarball 无 `usr/bin/unix_chkpwd` → util-linux su 非 root 下必然认证失败 | `run-as ... ls -la` + tarball grep |
| F14 | `pam.d/passwd` = include system-auth；system-auth 密码行无 `sha512`（pam_unix 将写 yescrypt） | tarball 原文 |

### 14.2 smoke-phase2-env 断言组（13 组）

1. root 身份基线（`id -u`→0、whoami→root）
2. `--es user spatialdesktop` → uid/gid 1000、HOME=/home/spatialdesktop
3. `/dev/fd` bash 进程替换（`SPATIALDESKTOP_FD_OK`）
4. `/dev/null` 写读
5. `/dev/shm` 可写（runtime 目录 bind）
6. `/proc/self/status` 可读
7. `/sys/fs/selinux` 空 bind 目录存在
8. makepkg 以 root 运行 → `as root is not allowed`
9. makepkg 以 user 运行 → `PKGBUILD does not exist`（非 root 拒绝）
10. host 侧：`/usr/local/bin/su`→`/sbin/guest-init`；shadow root 行 `$6$`；system-auth 含 `sha512`
11. `echo root | su -c ...` → root 提权成功（默认密码 `root`）
12. 错误密码 → `authentication failure` 且不透传命令
13. 降权后 su 提权隔离（su 子进程 0/root）

**执行结果（2026-08-16，回填）**：**25/25 ALL PASS**（两次独立运行全绿：初次安装与重装覆盖安装后各一次）。要点：

- 组 2 证明 fake_id0 setresuid 仿真真实生效（1000/spatialdesktop/HOME 正确）；
- 组 3 证明用户报告的 `/dev/fd/63` 故障消失；
- 组 8/9 证明 makepkg 拒绝/放行语义正确（root → `as root is not allowed`；user → `PKGBUILD does not exist`）；
- 组 10-13 证明 su 默认密码提权（`SPATIALDESKTOP_SU_OK_0`）、错误密码拒绝（`authentication failure` 且无透传）、提权隔离语义；
- 执行中发现并修复一个真实缺陷：`ensureSuSymlink` 宿主侧 `File.exists()` 跟随符号链接（guest 绝对目标 `/sbin/guest-init` 宿主不可解析）→ 每次会话启动误判缺失 → `FileAlreadyExistsException` WARN；改 `Files.exists(path, NOFOLLOW_LINKS)` 后 WARN 消失（JSONL 无新增 `identity_defaults_failed`）。

### 14.3 su/root 密码机制

- 默认 root 密码 = `root`（sha512crypt 哈希固化在 `RootfsManager.DEFAULT_ROOT_PASSWD_HASH`）；
  `ensureIdentityDefaults`（provision + 每次会话启动）幂等替换出厂 yescrypt/锁定行，用户改密
  （`$6$`/`$5$`/`$1$`）不覆盖。
- `passwd root` 改密依赖 `pam.d/system-auth` 的 `sha512` 策略（musl crypt 不认 yescrypt）；
  若改密后 su 不可验证按 A5 降级 `chpasswd`。
- sudo 不补装：Arch base 不含 sudo；且 PRoot 下 exec setuid-root 二进制 = 重新 fake root（免密），
  sudo 无法正确鉴权。提权统一走 `/usr/local/bin/su`（guest-init argv[0] 分派，单二进制双角色）。
- **安全边界**：PRoot 假身份不是 Android 级安全边界（全部 guest 进程共享同一真实 app uid）；
  root 密码是 su 交互 UX 门，非内核防护；降权保留 caps_active（PR_SET_KEEPCAPS）意味着 guest 内
  程序技术上可自行 setuid(0)。

## 15. guest hardlink / GCC 安装（2026-08-18）

Phase 6 开启前用户报告：`pacman -S gcc` 失败，报 `/usr/bin` 下一批文件无法创建
（`Can't create` / `Permission denied`）；GTK/NSS 等包可装。此前 guest 内测过
`touch /usr/bin/proot-test` 与 `ln -s` 均成功，**未测 hard link**。

### 15.1 要回答的问题、成功证据、停止线

- 问题：guest 内 `link(2)` 是否被 Android SELinux 拒绝？这是否就是 GCC 独炸的原因？
  产品 PRoot 是否漏了 `--link2symlink`？
- 成功证据：宿主 `ln` 失败 + AVC；代码 spawn 无该参数；打开 `--link2symlink` 后
  guest `ln` 成功，且第二名字 **可读**（`cat`/`grep`，不是只 `ls`）。
- 停止线：hardlink 模拟后两名字都能读即视为根因闭合。完整 `pacman -S gcc` 是
  网络+体积大的一次性验证，不进日常 smoke。

### 15.2 已验证

- **代码缺口（已验证）**：`RuntimeSupervisor.spawnSession` 原先只有 `--kill-on-exit --sysvipc`。
  规划 `technical-route-analysis.md` §5.4 与 `phase-2.md` 任务 3 已要求 `--link2symlink`，
  会话启动未兑现。termux/proot v5.1.107.90（本仓库锁定 commit）**已编译**该扩展
  （`handle_option_link2symlink` → `link2symlink.c`），只需 CLI 打开。
- **宿主 SELinux（2026-08-18，PICO Swan / B3110）**：
  ```
  adb shell "touch /data/local/tmp/hl-a; ln /data/local/tmp/hl-a /data/local/tmp/hl-b"
  ln: cannot create hard link ... Permission denied
  avc: denied { link } for comm="ln" name="hl-a" dev="dm-58"
    scontext=u:r:shell:s0 tcontext=u:object_r:shell_data_file:s0 tclass=file permissive=0
  ```
  文件系统本身支持 nlink（同一 inode 可见），拒绝来自策略。`shell` 域已禁，
  `untrusted_app` 的 app 私有 rootfs 同样不可 `link(2)`。这与 Phase 2 提取器
  `degradedCopies`（host JVM `hard_link` 失败则拷贝）是同一条设备事实的两条路径：
  提取走 JVM，guest pacman 走 PRoot 转发的 `link(2)`。
- **为何偏偏 GCC**：GCC/binutils 把 `gcc`/`g++`/`c++`/`aarch64-*-gcc`/`gcc-ar` 等做成
  同一 inode 的 hard link；GTK 等包以 regular file + symlink 为主。`ln -s` 与 `touch`
  不能证明 `link(2)`。手动 `bsdtar` 解 hardlink 条目同样调用 `link(2)`，所以也会失败。
- **修复（产品代码）**：
  1. `--link2symlink` + 会话启动 `mkdir <rootfs>/.l2s` + env `PROOT_L2S_DIR=<rootfs>/.l2s`
     （**宿主**绝对路径；PRoot tracer 在 host 侧 `rename`/`symlink` 建 `.l2s.*` backing。
     目录不存在则模拟失败）。
  2. **额外 bind `-b <rootfs>:<rootfs>`**（同宿主路径）。扩展把 hard link 写成指向
     `/data/user/0/<pkg>/files/linux/<ver>/rootfs/.l2s/...` 的 symlink。Termux
     proot-distro 能 open 是因为默认 bind 了 `/data`；本产品禁止暴露 `/data`/`home`/`runtime`。
     缺这一条时：`ln` 返回 0、`ls -li` 显示 nlink=2 同 inode，但 `cat`/`grep`/`exec`
     报 `No such file or directory`（canonicalize 把宿主路径当 guest 路径，落到
     `rootfs/data/user/0/...` 不存在）。只 bind 该 rootfs 目录，guest 多一个与 `/`
     等价的 Android 私有路径别名，不暴露其它 app 数据。
- **smoke（2026-08-18 Debug）**：`scripts/smoke-phase2-env.ps1` **ALL PASS**（含组 8
  `SPATIALDESKTOP_HARDLINK_OK`）。组 8：guest `/usr/bin` 上 `echo payload > a` +
  `ln a b` + `grep payload b`。必须 `grep`/`cat` 内容，不能只断言 `ln` 退出码或 `ls`。
  不测 `test -ef`：link2symlink 对 `lstat` 会把 `st_ino` 改成 backing file，但对
  `statx` 只改 `stx_nlink`，bash `test -ef` 假阴性。同轮 guest `tar` 打包/解开
  hardlink 条目后第二名字可读（`SPATIALDESKTOP_TARHL_OK`）——覆盖 pacman/bsdtar 的
  `link(2)` 提取路径。

### 15.3 未证明 / 未解决

- 本轮为测 Debug 卸载了当时在机的 Release（签名冲突），用户侧 app 数据/rootfs 已清，
  需按下面命令重装 Release + rootfs。
- 完整 `pacman -S gcc` 本轮未跑（需 provision/keyring + 网络，不进日常 smoke）。
  已证明的是同一 syscall 路径：guest `ln` + `tar` hardlink 提取后第二名字可读。
  用户 provision 完成后在终端执行 `pacman -S gcc` 即可目视确认。
- `--link2symlink` 把 hard link 变成 symlink + `.l2s` 元数据：依赖 `st_nlink>1` 或
  不跟随 symlink 比 inode 的程序可能行为不同。Arch ARM + Termux PRoot 的既有路径
  以此安装 GCC；产品不把 `.l2s` 当安全边界。guest 会多一个与 `/` 等价的
  `/data/user/0/<pkg>/files/linux/<ver>/rootfs` 别名（仅该 rootfs，无 home/runtime）。
- host 侧 rootfs 提取器仍降级为内容拷贝（不经 PRoot），与 guest 内模拟是两条机制。


