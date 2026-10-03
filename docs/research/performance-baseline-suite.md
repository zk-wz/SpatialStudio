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

## 5. 验证范围

同镜像验证必须同时核对 APK rootfs 与 overlay SHA；漂移在 state/report 显式报告。
安装器、命令路由、源码/hash 和报告格式已有功能验证。本地 QEMU/PRoot/Weston 仅证明
脚本可运行，结果不能作为 PICO、Turnip/Zink、温度或 Surface 性能。
设备测试必须使用实际图形会话，并记录其它 PICO 窗口/环境共存及固定 profile/样本。
工具在用户显式授权的独立测试环境安装，不作为正式应用中心的旁路下载入口。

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
