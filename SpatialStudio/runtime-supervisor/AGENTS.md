# :runtime-supervisor 模块约定
## 责任
单一 PRoot 会话：状态机、spawn（argv 数组，绝不 sh -c）、控制 socket 客户端连接、guest 注册表、
命令启停（LaunchOutcome，`launchCommand(argv, env, timeoutMs=60_000)`，**超时不杀进程
也不删 pending 条目**——TimedOut 仅表示等待 Exit 超时，不证明已 Started/exec 成功或仍存活，pending 保留到 Exit 消息，`stopLaunch`
对长驻 launch 才有效（4.2 轮真实缺陷：超时删 pending 曾致升级 TERM 永远空转））、
`stopLaunch(launchId)`（kill 消息，幂等，返回是否已发出）、有界停止（shutdown→10s→强杀）、输出有界
轮转、强停恢复；`GuestProvisioner`（**离线** `/usr/bin/foot` 即 Ready，禁止设备侧 `pacman -Syu`/`pacman -S foot`；
只 stage guest-bin / package-service；foot/mpv/Chromium 配置单一来源在
`:rootfs-manager.ensureIdentityDefaults`。**GPU 配方
ensureGpuProvisioned：Kotlin 先删 rootfs `var/lib/pacman/sync` 陈旧 db，再完整签名 `pacman -Syu --needed --noconfirm --noprogressbar --disable-download-timeout` 装 vulkan 包 + /opt/spatial-gpu Mesa 前缀解包 + gpu-provision-v1
marker，`gpuMutex` 单飞，失败不阻塞 L0 线**；**GPU provision 与 foot 链解耦（4.2 轮）**：只在
app-lifetime scope 上幂等重试（marker 门控），终端可用性不依赖 GPU provision
完成；catalog GUI 必须等 GPU marker 成功后才 launch）、`GuestAppLauncher`（**每次点击新 launchId**，禁止 foot 单飞拒发；
`ensurePackageService` 只启 package-service（root）；普通用户终端/应用统一在
`GuestAppLauncher` 内先单飞尝试确保 pulseaudio；失败只记录可观测降级，绝不能阻止应用启动，
调用方不得自行编排或绕过；launch 带
Turnip ICD + `XDG_SESSION_TYPE=wayland` + `MESA_LOADER_DRIVER_OVERRIDE=zink`
（子进程继承；不设 `DISPLAY`）。Zink override 是 Phase 4.2 fd-less Kopper
真机通过的产品入口，不能回退系统 Mesa/DRM。Chromium GUI 启动的 `--no-sandbox` 在
`:app-catalog` `ChromiumLaunch`，不在本模块。launchGpuProbe 按
launch 存活单飞 + VK_DRIVER_FILES/__EGL_VENDOR_LIBRARY_FILENAMES 显式分派 + egl 探针与
real-app 附 `MESA_LOADER_DRIVER_OVERRIDE=zink`（fd-less Kopper 入口；**禁用
LIBGL_ALWAYS_SOFTWARE**——zink 会强制 CPU pdev 并失败），不设
LD_LIBRARY_PATH）。
诊断用 Wayland/GPU/SHM 探针走命名明确的 probe 入口，不触发普通应用的音频前置条件。
Pulse 运行态属于单次 PRoot session：新 session 必须删除 `runtime/pulse.sock` 与
`runtime/pulse/pid`，daemon 使用 `--use-pid-file=no`，禁止让旧 PID/socket 使 Chromium
静默回退到不可用的 ALSA。
## 并发模型（不可回退）
单 actor 线程（`IO.limitedParallelism(1)`）+ `Mutex` 门；socket 阻塞读在独立 IO 协程，消息经
Channel 交 actor。严格握手：连接后 5s 内 hello 且 **v==6** 才 ack/RUNNING；v 不匹配 → err 4011 +
FAILED；握手前非 hello → err 4009；断线 → FAILED + pending 全 SessionClosed。
## 不得承担
不做 rootfs 安装/校验（归 :rootfs-manager）；不接渲染/窗口/Wayland；不解析 guest stdout 当协议。
## 约定
- 错误码段 4006-4011；`runtime/supervisor-state.json` 原子写。
- PRoot argv：`-0 -r <rootfs> -b <runtime>:/run/spatialdesktop -b <home>:/home/spatialdesktop
  -b /dev -b /proc -b /sys -b <runtime>/devshm:/dev/shm -b <runtime>/sysfs-selinux:/sys/fs/selinux
  -b <rootfs>:<rootfs> -w /home/spatialdesktop --link2symlink --kill-on-exit --sysvipc
  /sbin/guest-init /run/spatialdesktop/control.sock`（整 /dev 覆盖 pts/ptmx/kgsl-3d0/dma_heap/system
  与 null/zero/urandom/random、/dev/fd→/proc/self/fd；/dev/dri 可见但打开被 SELinux 拒绝；
  /dev/shm 与 /sys/fs/selinux 由 runtime 目录提供——设备事实：host 无 /dev/shm、app uid 读 /sys EACCES）；
  env 显式重建（HOME/USER=spatialdesktop，`PROOT_L2S_DIR=<rootfs>/.l2s` 宿主路径，会话启动前 mkdir），
  LD_*/Termux 变量不得继承。`--link2symlink` 不可省略：Android SELinux 拒绝 `file:{link}`，
  GCC/binutils 等包的 hard link 名会 `Permission denied`。扩展把 hard link 写成指向
  **宿主绝对路径** 的 symlink；Termux 靠 bind `/data` 才能 open，本产品禁止暴露 `/data`，
  因此只把该 rootfs 目录 bind 到同一宿主路径（guest 可见 `/data/user/0/<pkg>/.../rootfs`，
  等价于 `/`，不暴露 home/runtime）。详见 device-validation-phase2 §15。
- **launch 级双身份**：`launchCommand(..., uid: Int? = null, gid: Int? = null)`，uid/gid 必须成对；
  launch 默认 root（provision/pacman/GPU 探针）；终端 launch 带 uid/gid=1000（GuestIdentity，Phase 6
  「终端不自动 root」提前落地）；降权保留 caps_active（PR_SET_KEEPCAPS）供 su 提权；PRoot 假身份
  非 Android 级安全边界（guest 全进程共享同一真实 app uid），root 密码是 su 交互 UX 门。
- **会话启动责任**：`prepareStartLocked` 调用 `RootfsManager.ensureIdentityDefaults(rootfsDir)`
  （幂等；已装 rootfs 无需重装）。
- **guest-init 版本一致性**：session 启动前（prepareStartLocked）host 侧幂等重 stage
  `libspatial_guestinit.so` → `rootfs/sbin/guest-init`；App 更新后旧 rootfs 不得滞留旧协议
  （4011 缺陷已修）。
- 协议变更同步 protocol 文档 + api + runtime-ipc + guest-init 四处并升 IpcVersion。
- provision 配方：**禁止**为开终端跑 `pacman -Syu`。foot/yay/字体/base-devel 来自 APK
  guest-base overlay（产品 overlay 不得携带 pacman sync db）。`ensureKeyringReady()` 在开终端/商店事务/GPU pacman 前以 root
  跑 `pacman-key --init/--populate`（认 pubring 文件，不只认 gnupg 目录；秒级、无
  `-Syu`；失败不把 foot provision 标 Failed）。GPU 在线 loader 走完整 `pacman -Syu --needed`，禁止单独 `-Sy`。
- 前置：`/etc/mtab` 静态文件。SigLevel 保持 Required DatabaseOptional。
- **GPU_PROVISION_REV**：Mesa artifact 或 GPU provision 配方变化必须上调
  `GuestProvisioner.GPU_PROVISION_REV`，否则 marker 命中后 guest 仍用旧
  `/opt/spatial-gpu`。Mesa 源码补丁流程见 `upstream/AGENTS.md`。
- **镜像列表单一事实**：`GuestProvisioner.ensureMirrorlist()`（大陆三源优先 + 台湾回退，
  配方见 device-validation §14.6）必须与 :rootfs-manager post-extract mirrorlist
  保持一致；改镜像两处同改。
## 测试
JVM 单测：SessionStateMachine；需要验证 runtime/compositor/GPU 改动时显式运行
`scripts/smoke-device-linux.sh --full`，默认 smoke 不创建窗口。

- 普通应用提供 launchTerminalResult/launchAppResult 保留 LaunchOutcome；零退出码不证明窗口或单实例复用，TimedOut 不证明 Started。旧 LaunchId? 适配入口仅兼容现有调用，不得拿非空值通过窗口 Gate；协程取消必须继续传播。

- guest 注册表只接收本 session 已登记请求的 Started；相同 id/pid 重复幂等，未知请求、
  非正 PID、同 id 改 PID、活跃 PID 争用不得污染 guests。Exit 已登记 PID 必须一致，
  未 Started 的 pid=0 前置失败可收敛，重复/未知 Exit 不生成成功事件。写失败与 session
  关闭清登记；等待超时不清登记。该表不是子进程或 Wayland 连接生命周期证明。
