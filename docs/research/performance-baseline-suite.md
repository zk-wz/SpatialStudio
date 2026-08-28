# 可移植 Arch 性能基线套件

> 调研/实现日期：2026-08-22；本地容器固化：2026-08-28。套件版本：1.0.4。

## 1. 问题、证据与停止线

要回答的问题：哪些固定工作负载能同时用于 PICO Swan guest、普通 AArch64 Arch
机器和 Arch 虚拟机，并区分单核、多核、内存、存储、图形与持续负载能力？

成功证据：工具在 Arch Linux ARM AArch64 官方仓库有包或源码可固定版本/hash；
每个目标输出数值、单位、方向、样本数和原始日志；可以运行单目标、整个分类或全套并
生成 CSV/Markdown；AArch64 QEMU/PRoot 环境通过安装器、命令路由、AArch64 源码构建
和报告格式验证。只有 rootfs 与 guest-base 两个 SHA 都匹配 manifest 时才称为同 APK；
任一资产漂移必须在 state 和报告中显式暴露。

停止线：模拟环境只证明脚本功能，不采信其性能数值；GPU、温度、PICO Surface、
Turnip/KGSL 和 Zink 结果必须在真机图形会话采集。网络吞吐需要受控对端，首版不加入
默认一键套件。

## 2. 工具选择

|类别|目标|工具/固定负载|主要指标|限制|
|---|---|---|---|---|
|计算|整数单核/多核|sysbench prime 20000|events/s、P95 ms|轻量，不能替代真实编译|
|计算|冷编译单核/多核|Zstd 1.5.7，`make -j1/-jN zstd`|wall seconds、peak RSS|固定源码/hash|
|内存|持续带宽|STREAM，array=10,000,000，NTIMES=10|Copy/Scale/Add/Triad MB/s|约占 229 MiB|
|I/O|顺序读写|fio 1 MiB psync|bytes/s|固定 home 路径，优先 direct I/O|
|I/O|4K 随机混合|fio randrw 70/30、iodepth=1|读写 IOPS、P95 clat|不以深队列夸大成绩|
|I/O|同步写|fio 4K `fsync=1`|IOPS、平均/P95 sync latency|代表配置与包管理写入|
|图形|环境核验|vulkaninfo/eglinfo/glxinfo|renderer/driver/backend|原始信息，不造综合分|
|图形|OpenGL|glmark2 1920×1080、Zink、FIFO、build/texture/shading|score|软件 renderer 明确跳过|
|图形|Vulkan|vkmark 1920×1080、Wayland/Turnip、FIFO、clear/texture/shading|score|保存设备、驱动和 winsys|
|系统|环境快照|uname/lscpu/meminfo/df/sysfs|CPU、内存、存储、频率/温度|PRoot 下 sysfs 可不可读|
|持续负载|CPU 稳态|stress-ng 全 CPU method|bogo-ops/s|需与真机温度/功耗配对|

fio 官方提供 JSON、带宽、IOPS 和延迟分位数；sysbench 官方提供 CPU/内存/线程测试
与延迟统计。glmark2 支持 OpenGL/ES 与 Wayland，vkmark 提供可选择 Vulkan 场景，
STREAM 是常用持续内存带宽基线。

2026-08-22 的 Arch Linux ARM AArch64 包版本为 fio 3.42-1、sysbench 1.0.20-2、
glmark2 2023.01-2、vkmark 2025.01-2、stress-ng 0.21.04-2。固定源码为：

- Zstd 1.5.7 SHA-256
  `eb33e51f49a15e023950cd7825ca74a4a2b43db8354825ac24fc1b7ee09e6fa3`；
- STREAM commit `6703f7504a38a8da96b353cadafa64d3c2d7a2d3` 的 `stream.c`
  SHA-256 `c388924eb140fda95f534cdb808ae7f1f8ebb18da41d8aec1b512a3c8d303c9b`。

套件不把第三方工具二进制打入 APK；用户明确运行安装器后由 Arch 仓库安装。固定的
Zstd 与 STREAM 源码随套件部署并在复制到 guest `.cache` 前校验 SHA-256，从而不把
GitHub 可达性作为设备安装 Gate；Zstd tarball 自带许可证，STREAM 许可声明保留在
源码头。上游许可证分别为 fio/sysbench/stress-ng GPL-2.0、glmark2
GPL-3.0、vkmark LGPL-2.1、STREAM 宽松许可、Zstd BSD-3-Clause 或 GPL-2.0。

## 3. 目录、命令与比较规则

APK 资产源在 `benchmarks/assets/benchmark-kit/`，按钮部署到
`/home/spatialdesktop/spatial-benchmarks/`。一级目录是 `compute/memory/io/graphics/system`，
二级目录是独立目标，每个目标有自己的 `run.sh`。

```bash
./run.sh list
./run.sh target compute/cpu-prime-single
./run.sh category compute
./run.sh all
BENCH_PROFILE=quick ./run.sh category io
```

`smoke/quick/standard/soak` 固定时长、重复次数和 fio 文件大小。每次运行生成
`environment.txt`、`raw/`、`metrics.tsv`、`summary.csv` 和 `summary.md`。只有 suite
version、profile、源码、线程策略、fio 模式/块大小、图形分辨率与 renderer/backend
相同才可横向比较。真机标准 profile 至少三个样本，并记录是否有其它 PICO 窗口共存。

## 4. 安装与权限边界

安装器使用 `pacman -Syu --needed`，不做 partial upgrade。当前 guest 的 sudo 元数据
不可信，且项目已有结构化 `su`，所以提示：

```bash
cd /home/spatialdesktop/spatial-benchmarks
su -c './install.sh'
```

默认 root 密码为 `root`。普通 Arch 上安装器把缓存、工作目录和结果目录所有权还给原
owner；SpatialDesktop 的 PRoot home 则显式还给 uid/gid 1000。
应用按钮只复制版本化资产并显示命令，不从 Android UI 执行 pacman 或 shell。

模拟器首次解析事务时失败于 pacman 7.1 的 Landlock：同步数据库前报告宿主内核不支持
filesystem sandbox，随后无法切换到 `alpm` 下载用户。排查确认镜像
`/etc/pacman.conf` 启用了 `DownloadUser = alpm`，而项目已有 PRoot 构建配置采用
`DownloadUser = root` 与 `DisableSandbox`。修复为安装器从系统配置生成 `.cache` 内
临时副本，只替换下载用户并禁用宿主不支持的沙箱；仓库、SigLevel 和系统配置不变。

## 5. 同镜像模拟验证

固定入口为 `scripts/benchmark-emulator-linux.sh`。它使用 APK 内
`rootfs-20260815.tar.zst` 加 `guest-base.tar.zst`，经项目 PRoot 和固定的静态
QEMU 10.2.1 user-mode 执行 AArch64 guest。QEMU deb、版本与 SHA 记录在
`versions/manifest.json`；模拟器完全位于 gitignored 的 `tmp/benchmark-emulator/`，
不提交镜像、home、缓存或结果。

```bash
./scripts/benchmark-emulator-linux.sh build
./scripts/benchmark-emulator-linux.sh smoke
BENCH_PROFILE=smoke ./scripts/benchmark-emulator-linux.sh run target system/system-info
```

2026-08-22 已验证 guest 为 Arch Linux ARM/AArch64，固定源码 hash 通过，STREAM 在
guest GCC 中编译，全套 smoke 能生成汇总且缺包/无 Wayland 项按预期为 `SKIPPED`。
QEMU 的 CPU、内核和存储来自 WSL 宿主，unsupported ioctl 也可见，故数字无比较意义；
图形目标未证明，留给 PICO 真机。

### 2026-08-28 持久入口构建结果

- **冻结 rootfs 已逐字节复现**：官方源 SHA
  `42a4eeaa...b319` 转码后得到 manifest 固定资产 SHA `4bfe94c2...319c`，49104 entries、
  2,112,939,831 bytes；容器 doctor 报告 `aarch64`、`Arch Linux ARM`、版本
  `20260815`。
- **冻结 guest-base 资产缺失，rolling 重建不能冒充**：当前签名仓库重建得到
  `4282b731...0d48`、24109 entries，而 APK manifest 冻结为
  `fbc4c758...b8494a`、24104 entries。默认严格模式已验证会拒绝；仅显式设置
  `BENCH_EMULATOR_ALLOW_REBUILT_GUEST_BASE=1` 才允许继续，生成的 state 固定记录
  `guestBaseMatchesApk=false`。因此本轮已构建环境是“同 rootfs 版本 + 当前重建 overlay”，
  不是逐字节同 APK；要闭合 exact 环境必须从已归档 APK/真机取回冻结 overlay，不能把
  manifest 更新为今天的 hash 来掩盖漂移。
- **失败与修复**：GNU tar 初轮在官方只读 CA 目录 header 后无法继续创建子项；加
  `--delay-directory-restore` 后完整展开，最终权限仍来自 tar。`system-info` 初轮在完全
  没有可读 thermal/cpufreq sysfs 时因循环末状态 1 被误报 FAILED；改为只把 sysfs 当
  可选证据，uname/lscpu/meminfo/df 仍为必需路径。
- **已验证**：离线 Zstd/STREAM 双 SHA、guest GCC/OpenMP 编译 STREAM、12 线程 STREAM
  运行与校验、13 个目标 routing-only 遍历、`system-info` 两个 OK 指标、CSV/Markdown
  生成、FAILED=0。最终报告位于
  `tmp/benchmark-emulator/rootfs/home/spatialdesktop/spatial-benchmarks/results/`
  下的 `emulator-smoke-20260827T193927Z/`。
- **停止线**：Zstd `-O3 -j1` 在 QEMU 中单个大源文件约需数分钟，完整冷编译已中止，
  不把模拟器耗时作为性能事实。默认 smoke 因此只实际完成安装器源码准备/STREAM 构建，
  其余工作负载做 routing-only；开发者可用 `run target ...` 显式执行新目标，最终数值和
  GPU/热/功耗仍只由真机或原生 AArch64 采集。

### 2026-08-28 本地 GUI 入口

`scripts/local-emulator-linux.sh` 在既有 V1 环境上增加 host-only Weston 显示适配器。
Weston 以 X11 backend + Pixman 在 XLaunch 中创建 1920×1080 桌面窗口，AArch64 foot
通过项目内共享 Wayland socket 连接；headless backend 提供无前台窗口的 `gui-smoke`。
Weston 不进入 guest，因此不改变 APK 软件集，也不构成 GPU 性能证据。

GUI 文件系统只由 `local-emulator-linux.sh import-apk [APK]` 显式导入。该命令从指定
Debug APK 逐字节提取 rootfs、guest-base 和 arm64 guest-init，记录 APK 与资产 SHA，
在 staging 验证成功后替换已有 rootfs 和持久 home；`test-cases/` 外部共享目录不受影响。
日常 `gui`/`shell`/`exec`/`root` 只使用已有文件系统，不读取 APK，所有客体修改保留到
下次显式导入。运行 GUI 期间，`gui-shell`/`gui-exec` 可从另一个 WSL 终端绑定同一
Wayland socket，使客体命令使用 WSL 终端输入而不依赖 X11 窗口内剪贴板。当前本地 APK
的 guest-base SHA 为 `4282b731...0d48`，与 APK
逐字节一致，但与 `versions/manifest.json` 冻结 SHA `fbc4c758...b8494a` 不一致，state
分别记录 `guestBaseMatchesApk=true`、`guestBaseMatchesManifest=false`，禁止合并措辞。
rootfs 后续供给复刻 Android 的 spatialdesktop 用户、foot/Chromium/mpv 配置与 guest-init，
持久 home 独立于 rootfs。项目 `test-cases/` 固定 bind 到
`/home/spatialdesktop/SpatialStudioTestCases`，本地测试用例无需 ADB 上传。

构建过程保留了三类失败和修复：APK 成员枚举最初因 `awk` 提前退出触发 pipefail/SIGPIPE
141，改为完整消费 ZIP 列表；旧 Arch CA 目录保持只读权限导致原子切换前无法删除旧
rootfs，改为只对两个绝对白名单临时树补 owner 目录写权限；Weston 最初运行在 PRoot 内
无法创建 Unix socket（AF_UNIX bind 返回 ENOENT），改为无特权 Bubblewrap mount
namespace，guest 仍使用 PRoot/QEMU。headless 首轮没有 seat，加入 Weston `--fake-seat`
后闭合。

最终本地证据：Weston 15.0.1-3 二进制 SHA
`92eb1efc...6ae3`；headless/Pixman 和 X11/Pixman 两条路径都创建 1920×1080 output，
AArch64 foot 1.27.0 完成 shm surface、字体加载和正常退出。共享 Writer 文件在 guest 内
SHA 为 `d69deb24...0804`；APK 初始包集核验 foot、git、base-devel、PulseAudio，确认
LibreOffice/Chromium/真实 `/usr/bin/mpv` 未预装。最终便携套件 smoke
重新导入后的 `emulator-smoke-20260828T120319Z` 生成 FAILED=0 汇总，结果在独立持久
home 下。
本地 user shell 的 PRoot `-i 1000:1000` 不保留 Android guest-init 降权链的 capability；
`setpriv`/`capsh --keep=1` 对照均在密码认证后得到 `su: setuid failed`。因此本地可选包安装
只由 host 入口的显式 `install-packages` 子命令执行完整签名 `Syu`，普通 GUI 应用仍以
uid 1000 启动；这项 V1 差异不得写成与真机 supervisor 完全等价。

用户首次按 Note 启动时又暴露了 APK 生命周期缺口：Gradle 清理或替换默认 Debug APK
期间，旧实现直接把 `unzip -p` 的空输出送给 Python，泄露无上下文的
`JSONDecodeError`；同时每次 `gui` 都重新进入资产校验，违背持久模拟器的启动语义。
现改为先对每个 APK 成员做非空提取与具名错误，再解析 manifest，并把导入彻底收敛到
显式 `import-apk`。启动不再依赖 APK 是否存在，也不覆盖已修改文件系统。X11 入口只
读取 WSL 标准 `DISPLAY`；用户以同一 shell 的 `xclock` 负责确认 XLaunch 前置条件。

2026-08-28 用户按旧 Note 运行 `/usr/bin/mpv` 后暴露出包装器存在、真实软件包缺失的
矛盾。首轮显式安装在 PRoot 内执行 `pacman-key --init` 时因 gpg-agent socket 不可用而
在事务前失败；修复只从项目内 Arch host 复制公开 `pubring.kbx`/`trustdb.gpg`，复制前
逐个确认 `archlinuxarm-trusted` 指纹具有 full/ultimate trust，不复制 private-keys-v1.d，
数据库与软件包签名策略保持 `Required DatabaseOptional`。随后
`install-packages mpv` 完整提交 rolling `Syu`：141 个包、下载 454.71 MiB、净增
498.33 MiB，pacman 与 14 个 post-transaction hook 最终 exit 0；PRoot 中 systemd/
udev hook 按“root 未启动”跳过，符号链接 chmod 警告不影响 `pacman -Qkk mpv` 的
86 个文件、0 altered。安装结果为 mpv 0.41.0、FFmpeg 9.0.1。

首次实际 GUI 播放又证明不能沿用真机 Zink 配置：本地没有 Android Turnip/KGSL Vulkan，
`vkCreateInstance` 返回 `VK_ERROR_INCOMPATIBLE_DRIVER`，mpv 无法创建 video_out。模拟器
托管包装器/配置现明确选择 llvmpipe + OpenGL/Wayland、`gpu-sw=yes`、`hwdec=no`；同一
固定 1920×1080@60 AVC 文件通过运行中 Weston socket 得到
`VO: [gpu-next] 1920x1080 yuv420p`，呈现 3 帧后 exit 0。QEMU 软件路径处理 3 帧约需
28 秒且出现预期的慢速/丢帧提示，因此只证明真实媒体的解码→OpenGL→Wayland 功能链，
任何帧率、GPU、音频同步或硬解结论仍必须在真机采集。完整升级后再次执行便携套件
routing-only smoke，`emulator-smoke-20260828T131330Z` 仍为 FAILED=0，证明升级没有破坏
已有 AArch64 编译、共享目录、目标路由与结果生成链。

同日继续验证可选 GUI 测试软件供给。初始 APK 只有配置/包装器而没有真实 mpv、
LibreOffice、Chromium 二进制，因此新增显式一次性入口
`scripts/provision-test-apps-linux.sh local|device`；普通 `gui`/应用启动不隐式安装。
本地首次完整签名 `Syu` 安装/升级 80 个包，下载 301.95 MiB、安装体积 1228.21 MiB，
实际版本为 mpv 0.41.0、Chromium 151.0.7922.137、LibreOffice 26.2.5.2。安装器只有在
包数据库、三个真实二进制、mpv/LibreOffice 包装器和受限 Glycin shim 全部存在后才写
marker；第二次运行返回 `already-ready`，未重入 pacman 事务。

headless Weston `test-apps-smoke` 以客户端 `WAYLAND_DEBUG` 的 `get_toplevel` 为后置条件，
mpv、LibreOffice Calc、Chromium 三项均通过。Chromium 初次在 PRoot 虚拟 `/tmp` 创建
ProcessSingleton socket 后无法回查并返回 `ENOENT`；最小 AF_UNIX 对照证明直接绑定的
`/dev/shm` 可创建/查询/删除 socket，本地运行域固定 `TMPDIR=/dev/shm` 后无需单进程等
额外参数即可出窗。这仍只证明本地 QEMU/llvmpipe Wayland 功能，不证明真机 Chromium GPU
或 PICO Surface 性能。

同日晚间 v2 把精选目录已有的原生 Wayland 图片查看器 imv 纳入固定软件集。本地增量完整
`Syu` 安装 imv 5.0.1 及 9 个依赖，下载 3.91 MiB、安装 13.74 MiB；headless Weston 的
mpv、imv、LibreOffice Calc、Chromium 四项 `get_toplevel` 均通过。此项仍是 GUI 客户端
功能 smoke，不把 QEMU/Pixman 数字当性能结果。

真机首次完整提交已进一步发现两个部署边界：APK 临时文件默认模式会让 guest 普通用户
不可读，现由部署器显式设置脚本 0755、普通资产 0644；设备访问 GitHub 超时会在 Arch
包已安装后阻断 Zstd/STREAM 准备，现把两个已锁 hash 的源码纳入套件资产。两项均保留
`results/work/.cache`，并由真机重复部署验证结果目录不被覆盖。

图形真机首跑还发现 Arch `vkmark` 会同时加载 display 与 Wayland winsys；前者向
KGSL Turnip 请求不支持的 `VK_KHR_display`，即使指定 Wayland 也会使设备枚举失败。
套件现把 `wayland.so` 复制到私有 winsys 目录并只从该目录加载。glmark2/vkmark 的
mailbox 默认可超过 compositor 的 600 commits/s 安全上限，现两者统一 FIFO present，
并固定三场景与 profile 时长，保证协议有效且跨机器比较口径一致。

## 6. 后续可选目标

- 网络：在另一台有线/无线受控主机上运行 iperf3 server，再记录单/多流吞吐、抖动和
  丢包；没有固定对端时不进默认全套。
- 能耗/热稳态：配对 Android/PICO 可读的温度、频率和功耗采样，报告长负载前后性能
  下降；guest 看不到可信 sysfs 时不得推测。
- 产品链路：Phase 9 另测 session/app 冷启动、Wayland commit→PICO Surface 帧延迟、
  多窗口共存和内存压力。这些不能用通用 Linux microbenchmark 替代。

## 7. 上游资料

- [fio 官方文档](https://fio.readthedocs.io/en/master/fio_doc.html)
- [sysbench 上游](https://github.com/akopytov/sysbench)
- [glmark2 上游](https://github.com/glmark2/glmark2)
- [vkmark 上游](https://github.com/vkmark/vkmark/blob/master/README.md)
- [STREAM 上游](https://github.com/jeffhammond/STREAM)
- [Zstandard 上游](https://github.com/facebook/zstd)
- [PRoot QEMU 手册](https://github.com/proot-me/proot/blob/master/doc/proot/manual.rst)
- [QEMU user-mode 文档](https://www.qemu.org/docs/master/user/)
- [Weston 官方运行文档](https://wayland.pages.freedesktop.org/weston/toc/running-weston.html)
- [Arch Linux ARM Generic AArch64](https://archlinuxarm.org/platforms/armv8/generic)
