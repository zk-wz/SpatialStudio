# Spatial Benchmark Kit

适用于 Arch Linux/Arch Linux ARM 的可移植性能基线。所有测试结果保存在本目录的
`results/`，工作文件在 `work/`，下载和编译缓存位于 `.cache/`。

## 安装

SpatialDesktop guest 默认没有可用的 sudo，请在终端执行：

```sh
cd /home/spatialdesktop/spatial-benchmarks
su -c './install.sh'
```

默认 root 密码为 `root`。普通 Arch 主机也可以执行 `sudo ./install.sh`。
安装会使用 `pacman -Syu --needed` 完成一次完整升级并安装依赖，不进行 partial upgrade。
全新 Arch Linux ARM rootfs 如果没有 pacman 公钥环，安装器会先执行
`pacman-key --init` 和 `pacman-key --populate archlinuxarm`。
若镜像启用了当前运行环境不支持的 pacman Landlock/下载用户沙箱，安装器会在 `.cache`
生成临时配置，改用 `DownloadUser=root` 和 `DisableSandbox`；仓库签名策略保持不变。
Zstd 1.6.0（资产使用 `.tgz` 后缀，避免 Android 构建时透明解压）与固定提交的
STREAM 源码已随套件提供并在使用前校验 SHA-256，设备无需
访问 GitHub 即可完成这两个源码基线的准备；Arch 软件包仍由签名仓库安装。
Zstd 源码包内含 BSD/GPL 许可证文件；STREAM 许可证声明保留在随包 `stream.c` 中。

## 运行

```sh
./run.sh list
./run.sh target compute/cpu-prime-single
./run.sh category compute
./run.sh all
```

可用 profile：`smoke`、`quick`、`standard`（默认）、`soak`：

```sh
BENCH_PROFILE=quick ./run.sh category io
```

每次运行生成 `summary.csv`、`summary.md`、`environment.txt` 和每个目标的原始输出。
比较机器时必须保持相同套件版本、profile、图形后端和分辨率。

新增目标时，在对应分类下新增 `<target>/run.sh`，用 `emit_metric` 输出指标，
并把目标名加入该分类的 `targets.txt`。重新部署后通过真机终端运行
`./run.sh target <category>/<target>`。

## 真机标准采样命令

应用内“部署性能基线”完成后，在 Linux 终端显式执行：

```sh
cd /home/spatialdesktop/spatial-benchmarks
su -c './install.sh'
./run.sh list
for sample in 1 2 3; do
    BENCH_PROFILE=standard ./run.sh all
done
```

也可以只跑新目标：

```sh
BENCH_PROFILE=standard ./run.sh target compute/cpu-prime-single
```

正式对比前还要记录其它 PICO 窗口是否共存，并目视确认 1920×1080 图形窗口确实出图；
命令成功或产生 score 本身不能替代这两项证据。

## 分类

- `compute/`：素数整数计算单核/多核、Zstd 真实冷编译单核/多核。
- `memory/`：STREAM Copy/Scale/Add/Triad 持续内存带宽。
- `io/`：顺序吞吐、4K 随机 IOPS/延迟、4K fsync 延迟。
- `graphics/`：GPU/驱动信息、Zink OpenGL、Turnip Vulkan。
- `system/`：环境快照、持续 CPU 压力（观察降频与稳定性）。

图形任务要求正在运行的 Wayland 会话。缺少显示、工具或目标后端时任务会明确标记
`SKIPPED`，不会用软件渲染分数冒充 GPU 成绩。I/O 默认尝试 direct I/O；不支持时会
记录 buffered fallback。
glmark2 与 vkmark 固定 1920×1080、FIFO present 和三场景子集，并使用 profile 时长；
FIFO 可避免无上限 mailbox 提交触发 compositor 的每客户端速率保护。
