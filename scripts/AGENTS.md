# scripts/ 命令行管线约定

## 默认入口（WSL/Linux Bash）

- `bootstrap-linux.sh`：WSL/Linux 项目内工具链初始化。固定 Linux Android
  command-line tools、SDK 36、Build Tools 35/36、NDK 29、Rust 1.88、
  cargo-ndk/cargo-zigbuild、Zig、Meson/Ninja、host PRoot 与 Arch 构建域；
  所有下载/生成项必须留在 `downloads/`、`tools/`，只允许额外生成 gitignored
  的 `SpatialStudio/local.properties`。Windows Android licenses 只能可选复制，
  Windows SDK/NDK/JDK 不是 Linux 构建输入。
- `build-linux.sh [--skip-bootstrap]`：WSL/Linux Debug 总 Gate；submodule patch、
  Rust fmt/test、`clean assembleDebug test testDebugUnitTest`、
  `checkModuleBoundaries`、AArch64/16K LOAD/JNI exports、APK arm64-only 与关键
  Linux 资产存在性必须全绿。
  日常可传 `--skip-bootstrap`；全新环境直接不带参数运行。
- Linux Gradle task 必须通过同名 `.sh` 生产资产。不得从 Linux Gradle 隐式调用
  `pwsh.exe` 或 Windows NDK。项目本地 Arch 共用
  pacman 数据库，Mesa、guest-base、PackageService 构建不得并发运行。

所有 Cargo 构建强制 `CARGO_TARGET_DIR=<repo>/native/target`，防 Cursor/CI 重定向
后 APK 误打旧产物。Android 模块的单测任务是 `testDebugUnitTest`，纯 JVM 模块
是 `test`，两个都必须进入总 Gate。

## 过渡真机脚本（从 WSL 显式调用 Windows PowerShell）

以下 `.ps1` 尚无 Bash 等价物，只用于 install/smoke/bench 过渡和复现历史证据；
它们不是编译入口。Windows 互操作不可用时应报告真机脚本未迁移，不得退回
Windows 编译 APK。

- `install.ps1 -Configuration Debug|Release`：安装 + `am start`；仅明确
  `UPDATE_INCOMPATIBLE`/证书冲突且调用方显式传 `-AllowDataReset` 才允许卸载重装；
  默认和其它失败都必须保留 app 数据并报错。Release 强制校验 `keystore.properties`。
- `smoke.ps1 -Configuration Debug|Release`：安装→启动→（Debug）broadcast 驱动→采集 logcat/dumpsys→断言→`tmp/smoke-<ts>/report.txt`；全部 PASS 才 exit 0。
- `gen-keystore.ps1`：幂等；keystore/keystore.properties 为 gitignored 本机资产。

## smoke 断言约定（后续 phase 扩 smoke 必须遵守）

- **只用 INFO+ 的 logcat 内容断言**：PICO OS `persist.log.tag=I` 丢弃 DEBUG 级 logcat 行；DEBUG 级事件查设备 JSONL（`run-as ... cat files/logs/events-0.jsonl`）。
- **事件顺序断言必须按真机实测顺序写**，不按计划愿望（例：`container_closed` 先于 `surface_destroyed`，framework 同步返回、Activity 异步销毁；见 device-validation §11.2）。
- 断言函数 `CheckContains`/`CheckAbsent`/`CheckOrdered` 已提供；新断言走它们，统一进 report。
- 设备 shell 怪癖：`adb shell ls` 返回**全路径**且行尾带 `\r`——取文件名要用 `-replace "`r|`n",""`，pull 时直接用 ls 返回的全路径（不要再拼 /sdcard 前缀）。

## Debug 测试钩子模式（Phase 2+ 复用）

- 任何需要 smoke 驱动的入口都用 **debug 源集 `BroadcastReceiver`**（release 物理不存在，manifest 移到 `src/debug/AndroidManifest.xml`）；release smoke 分支必须补**物理缺失断言**（dumpsys 不含 receiver 名）。
- **Release 真机由用户测**（根 `AGENTS.md` §1.4）：agent 默认只跑 Debug；Debug 全绿后在回复里给出 Release 构建/安装/smoke 命令。脚本 Release 分支只有静态项，头显目视（主窗/终端/多窗）不在脚本里。
- 诊断导出机器验证模式：debug 广播 → MediaStore.Downloads 落盘 → `adb pull` → 解包核对 manifest + 日志（同一 windowId 关联生命周期）。

## 已知工具坑

- cargo-ndk 4.x 平台参数是大写 `-P`（旧文档 `-p` 已废弃）。
- Cursor/sandbox 会把 `CARGO_TARGET_DIR` 指向临时目录；脚本/Gradle 若随后从
  `native/target` 拷贝，会静默打包旧 `.so`。生产者与消费者必须显式钉到仓库内同一路径。
- Linux 单独运行 Gradle 时先 bootstrap，再执行
  `cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew <task>`。
- `set -o pipefail` 下不要用 `llvm-readelf ... | grep -q` 做架构/动态依赖 Gate：
  `grep -q` 提前退出可能让生产者收到 SIGPIPE，把正确 ELF 误报为失败；先捕获输出再 grep。
- AGP 8.13：`jniLibs.useLegacyPackaging` 在 `android.packaging.jniLibs {}` 内，不在顶层。

## Phase 2 新增脚本

- `build-proot-linux.sh`：termux/proot + loader 的 Linux NDK arm64 交叉构建。
- `build-guest-rust.sh guest-init`：guest-init 静态 musl 构建。
- `fetch-rootfs-linux.sh`：固定 hash 的官方 rootfs 下载、zstd 转码与 manifest；
  缓存位于项目内 `downloads/archlinuxarm/`。
- `smoke-phase2-recovery.ps1`：force-stop 收敛 + 安装中断恢复（prev-version 保留）+ backup-swap 恢复（debug）。
- `smoke-phase2-env.ps1`：环境粘合轮（bind 补全 + 双身份 + su/root 密码 + **guest hardlink**）——14 组断言（身份/`/dev/fd` 进程替换/`/dev/null`/`/dev/shm`/`/proc`/`/sys/fs/selinux`/`/usr/bin` hardlink/`makepkg` 拒绝与放行/su 符号链接与 shadow `$6$`/su 默认密码提权/错误密码拒绝/提权隔离语义）；`--es user spatialdesktop` 钩子走 uid/gid 1000；su 密码经 stdin（非 tty 不提示）；真机事实：host `/dev/fd` 是符号链接、无 `/dev/shm`、app uid 读 `/sys` EACCES、ALARM 出厂 root 密码为随机 yescrypt、**SELinux 拒绝 `file:{link}`（shell 与 untrusted_app 均不可 hard link，PRoot 必须 `--link2symlink` + `PROOT_L2S_DIR=<rootfs>/.l2s` + `-b <rootfs>:<rootfs>`，否则 `ln` 成功但 `open` ENOENT）**。
- `bench-phase2.ps1 [-Starts N] [-Cmds N]`：会话启动/命令延迟 P50/P95。**每次等状态前必须先 `logcat -c`**（否则匹配到历史残留事件）；启动循环要求 span end 且 `state=RUNNING` 同时出现；durationMs 已是毫秒（勿再除 1e6）。
- smoke.ps1 Debug 分支 5b 节（Phase 2 稳定化）：**每小节广播前 `logcat -c` 防历史匹配**；`ipc_version=6`；持久 HOME（HOME=/home/spatialdesktop、pwd、marker 跨重装）；失败注入（`guestPid=` 取**最后**一次匹配后 `run-as kill -9`，FAILED 断言 needle 是 `fields=state=FAILED`——失败事件带 `code=` 前缀）；pending 停止（`launchOutcome=SessionClosed` + 无孤儿）。release 分支另有 rootfs 资产 APK 内容断言。

## Phase 3 新增脚本

- `sync-submodules.sh`：初始化 submodule 并幂等应用 Smithay 补丁。
- `bootstrap-linux.sh`：统一准备 Zig、cargo 工具和 Meson/Ninja，不再单独维护
  Windows fetch-tools 作为默认入口。
- `build-mesa-linux.sh`：获取并校验 Mesa 26.1.6，进入项目内 Arch 构建域。
- `build-xkbcommon-linux.sh`：libxkbcommon 1.7.0 Linux NDK 交叉编译。
- `build-guest-rust.sh guest-clients`：静态 musl guest clients。
- `fetch-xkbdata-linux.sh`：xkeyboard-config 固定版本到 xkb.tar.zst 资产。
- `smoke-phase3.ps1 [-Configuration Debug|Release] [-LoopCount N]`：Phase 3 e2e smoke
  （Debug 14 项：socket/egl_init/session/输入 receipt/checker 方向探针/关闭收敛/固体 hash/foot；
  Release 静态项：无 probe receiver、非 DEBUGGABLE）。**LoopCount 默认 0（跳过循环）**，
  100x 循环独立从 WSL 跑 `scripts/loop100.sh [N]`。
- `bench-phase3.ps1 [-Seconds N] [-Mode anim|damage]`：L0 CPU 帧基线（frame_presented
  duration_ms P50/P95 + frame_upload 字节），仅作 Phase 4 GPU 对照。
- 约定继承：JSONL 跨重启累积，断言必须按**段内增量**（NativeDelta/KotlinDelta 模式）；
  安装签名冲突（debug↔release keystore）时 uninstall 重装；安装命令 stderr 捕获需临时
  `$ErrorActionPreference="Continue"`（否则 2>&1 触发 NativeCommandError 中断）。
- **旧 PowerShell 真机脚本的引号铁律**：`adb shell "am broadcast ... --es cmd '...'"`——
  设备 sh 单引号包裹值，本地 PowerShell 用反引号转义 `$`（`` `$VAR ``）；该规则
  只描述尚未迁移的 `.ps1`。

- `bench-phase4.ps1 [-Seconds N]`：L1/L0 帧基线对照；`scripts/loop-gpu.sh [N]`：vk 探针
  开闭循环（WSL Bash）。**旧 PowerShell 脚本坑**：函数名勿撞内建别名（`Measure`→Measure-Object），
  native JSONL 字段是 snake_case（duration_ms/path/acquire_mode）。
- **真机事实（4.1 轮，勿回退）**：
  - frame_presented 必须逐帧（不参与 JSONL 1Hz 限流），否则 bench 采到的是
    秒级快照（初轮 119/129ms 即此假象 + 逐帧 readback 污染双重失真）。
  - `run-as` 不展开 `files/linux/*/` glob（设备 shell 按 `/` 展开）——先
    `ls files/linux/` 解析版本目录再拼接路径（smoke-phase4 已修）。
  - GPU provision marker 含修订号（gpu-rev-N）：新 Mesa artifact 必须 bump
    `GuestProvisioner.GPU_PROVISION_REV`，否则设备滞留旧驱动。
  - host Vulkan 探针：`HOST_VK_PROBE` 广播 → `files/linux/runtime/host-vk-probe.json`
    （L2 判定证据面；结论见 device-validation-phase4 §H）。
- Mesa 构建（`build-mesa-linux.sh`）：纯 KGSL Turnip 构建必须保留 libdrm
  （`system_has_kms_drm=true` 补丁 + meson-log 门），否则每个 dmabuf swapchain
  创建在 guest 侧 SIGBUS（§I.2）；ELF 白名单已含 libdrm/libudev。
- **smoke-phase4 真机教训（4.1 收尾轮，勿回退）**：
  - 探针启动必须轮询 `guest_cmd_launch`（Kotlin JSONL）再进断言窗口；单飞拒发
    **无事件**（超时即失败）；快速退出的探针（egl 受阻 ~100ms）发射的是
    error 变体（无 `mode` 字段）——egl 的轮询 pattern 只匹配 `"probe":"egl"`。
  - 进程退出事件的 mark 必须在 **CLOSE_WINDOW 广播之前** 取（探针在 close 后
    一帧内退出，落在 CloseWindowById 自己的 sleep 里；取在其后必然漏）。
  - JSONL 轮转（Kotlin 4MiB×5、native 4MiB×N）会在 60fps 段中途发生：
    NativeLog/KotlinLog 必须按 最旧→最新 拼接全部段（设备 shell 不展开
    run-as glob，显式列名），且 **delta 用哨兵行（sentinel）而不是字节
    offset**——轮转丢弃最旧段时整个拼接串位移，substring mark 会读出
    假空 delta（dual 段 count=0 实测）；哨兵 = 段起始时最后一行，delta =
    哨兵之后的内容（哨兵被轮转掉则整段兜底，宁多勿空）。
  - L1 路径断言 = frame_presented 的 `"path":"L1"`（buffer_path 事件无等级字段）。
  - G3-B 段（4.2 轮改为成功断言）：launcher env = `MESA_LOADER_DRIVER_OVERRIDE=zink`
    （无 GALLIUM_DRIVER、无 LIBGL_ALWAYS_SOFTWARE）；egl 探针以
    `--es color 16,32,48` 启动复用 `$VK_HASH`；断言 EGL_VENDOR=Mesa Project、
    GL_RENDERER=zink、`"path":"L1"`、READBACK hash、`egl-probe exit frames=`、
    guest_cmd_exit、exit 后无孤儿帧。
  - dual 段结束要数 ≥2 条 `guest_cmd_exit`（防 vk anim 探针孤儿烧 GPU）。
  - dual 的 vk anim 必须做两次 READBACK 且 hash 不同：`wl_buffer` 是复用的
    swapchain allocation，L1 texture cache 只缓存 allocation、不能缓存首帧像素。
  - 探针循环零无限等待（acquire 500ms 有界 + cb 先于 present arm + 退出只
    销毁 swapchain）——细节见 native/gpu-probes/AGENTS.md 与 device-validation-phase4 §L。

## Phase 4.2 收尾轮新增（G3-B fd-less Kopper + 关闭状态机）

- `build-mesa-linux.sh` 继承的内容门：fd-less Kopper 补丁
  `upstream/patches/mesa/0002-wayland-fdless-zink-kopper.patch`（幂等 `patch -N`，
  两条 grep 门：`disp->Options.Zink || disp->Options.ForceSoftware` 与
  `const bool fdless_kopper`）；vendor JSON 顶层+嵌套双键改写（glvnd 只读嵌套
  `ICD.library_path`）；`patchelf --set-rpath '$ORIGIN'` + readelf 门（meson 的
  c_link_args rpath 会被 install 清洗）。artifact sha 与 `GPU_PROVISION_REV`
  必须同轮 bump。
- `smoke-phase5-close.ps1 [-Configuration Debug|Release]`：关闭状态机六段矩阵
  （正常收敛 / ignore-close / SIGSTOP / dual stubborn 故障域 / 双 client 隔离 /
  200 轮开闭）。约定：
  - 断言事件名用**正则**走 `CheckMatches`（`CheckContains` 会 Escape needle，
    `.*` 全部失效——真实踩坑）；
  - escalation 等待循环直接 `-match`；退出事件与 escalation 分开断言
    （native 事件在 JSON 中 `event` 键在前、`stage` 在后）；
  - FD 采样先主机侧 `pidof`（PowerShell 不保留 `$(...)`，勿在 adb shell 串里
    写子 shell——真实踩坑）；单调性断言 = 预热上限（app ≤+60，EGL/import
    缓存稳态，实测 30 轮 233→234 平稳）+ 平台期（10s 两采样 |Δ|≤5）；
  - `pidof` 探测 guest 进程名（PRoot 子进程在宿主 ps 可见）。
- release 分支只做静态项（无 probe receiver、非 DEBUGGABLE）；Debug 分支的
  GPU_PROVISION 广播必须等 marker 落盘（rev 不匹配会触发重供给）。
- **smoke-phase4 时长档（4.2 轮）**：`-Quick` 开关把渲染驻留减半（12→6s、
  READBACK 5→3s、dual 20→10s），日常回归默认 `-Quick`；全量档留给
  Gate 变更。循环（`-LoopCount`）默认 0，独立跑。

## smoke 时长预算与分层（Phase 5+ 必须遵守；4.2 轮教训）

- **单条 smoke 目标 ≤ 10 分钟**；超过必须拆层，不许一条脚本串烧 40 分钟。
  （smoke-phase5-close 全量 200 轮实测 ~39 min——这是 Gate 全量档，不是
  日常档；日常回归必须用降采样档。）
- **重复循环参数化**：所有 N 轮开闭/稳定性循环必须带 `-LoopCount`（默认取
  日常档：10；Gate 变更/发布前才跑全量 100/200）。smoke-phase5-close 的
  100x 循环当前为硬编码，下次触碰时按本约定参数化（默认 10，全量显式传
  `-LoopCount 100`）。
- **长环节后置 + 可跳过**：把环节按耗时排序，快速断言在前（错误定位价值
  最高），长环节（网络 provision、全量循环、30min 稳定性）放最后且独立
  可跳过（独立脚本或开关），主 smoke 失败时不被长环节拖住。
- **fail-fast**：段内出现确定失败（探针未启动、收敛超时）立即失败退出，
  不要继续后续段的 20s×N 级联超时等待（4.2 轮真实教训：一个 stuck 探针
  曾拖出 3 段级联失败 + 数分钟空转）。
- **等待超时收紧**：事件等待上限 = 该事件设备实测预算 × 1.5（close 收敛
  实测 ~1s → 等 3s，不是 15s；escalation 实测 5.5s → 等 10s，不是 25s）。
  超时预算写在脚本注释里并附实测来源。
- **设备独占**：同一时刻只允许一个 smoke/bench 占用设备（后台并行运行会
  互相污染窗口/日志/单飞状态——4.2 轮实测教训）；长任务后台跑也必须
  显式设置超时（async wrapper 默认 300s 会掐断 38min 的矩阵）。
- **自报时长（4.2 轮起强制）**：每个 smoke 用 Stopwatch 记总时长，分段用
  `SectionStart/SectionEnd` 记秒数，报告末尾输出 `section <name>: N s`
  与 `TOTAL: N s (M min)`——时长预算按报告自查，不许靠外部掐表。
  （smoke-phase4/smoke-phase5/smoke-phase5-close 已带。）
- `smoke-phase5.ps1 [-Configuration Debug|Release] [-Quick] [-LoopCount N]`：
  G5 九段（orient/multi/two-proc/parent/popup/subsurface/visibility/cap/loop）。
  日常 `-Quick -LoopCount 3` ≈ 3–4 min；默认 LoopCount 10 ≈ 7 min。
  真机教训：NativeLog 只拼最新两段（昨天 4MiB×N 会截断 adb 输出）；
  NativeDelta 哨兵丢失时回落到最新一段，禁止回落全历史；
  静态 popup 只出一帧：configure 后不要 Reset-NativeDelta 再等 frame_presented；
  popup 元素必须画在全屏 toplevel 之前（top-first），否则 hash 停在裸 orient；
  RUN_CMD 单飞：关窗后 sleep 1s 再 LaunchProbe。
  `bench-phase5.ps1` 必须设备侧 grep 最新 native-0，禁止 cat 4MiB×N 进 PowerShell；
  分窗统计必须按本轮 window_id 过滤（未过滤会混入历史帧）。

## Phase 6

- `fetch-guest-base-linux.sh`：项目内 Arch 构建域生成离线 overlay（foot/字体/git/base-devel/pulse/yay），
  产物 `downloads/guest-base/guest-base.tar.zst` → `SpatialStudio/app/guest-base-asset/`（gitignored）。
  构建时必须记录 pacman 升级所移除的旧 ALPM 本地数据库目录，由宿主应用 overlay 后
  精确删除；tar 不能表达删除，禁止留下同名包的双版本数据库。禁止在设备上 Syu 再当产品镜像。
- `build-package-service-linux.sh`：guest glibc `package-service`（libalpm），进 guest-bin 资产。
- `smoke-phase6.ps1 [-Configuration Debug|Release]`：APK 含 overlay；Debug 在 rootfs READY 后断言
  `/usr/bin/foot` 与 `/usr/local/bin/yay`，且 provision 事件为 `offline-guest-base`（无 Syu）。
  Release 静态项（无 probe receiver、非 DEBUGGABLE）。头显 IME/剪贴板/音频目视交给用户。

- 新 smoke 立项时先在脚本头注释里写：分段清单 + 每段预算 + 总预算 +
  可跳过项，review 时对照本约定。
